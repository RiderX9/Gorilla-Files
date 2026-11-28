package com.example.files.data.repository

import android.content.Context
import android.os.Environment
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.data.db.FileIndexDao
import com.example.files.data.db.FileIndexEntity
import com.example.files.data.db.RecentHistoryDao
import com.example.files.data.db.TrashDao
import com.example.files.data.db.TrashItemEntity
import com.example.files.domain.model.ConflictAction
import com.example.files.domain.model.ConflictDecision
import com.example.files.domain.model.ConflictRequest
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.TrashItem
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.TrashRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TrashRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trashDao: TrashDao,
    private val fileIndexDao: FileIndexDao,
    private val recentHistoryDao: RecentHistoryDao,
    private val storageRepository: StorageRepository,
    private val dispatchers: DispatcherProvider
) : TrashRepository {

    override fun observeTrashItems(): Flow<List<TrashItem>> =
        trashDao.observeAll()
            .map { entities -> entities.map { it.toDomain() } }
            .flowOn(dispatchers.io)

    override suspend fun getTrashItemsSnapshot(): List<TrashItem> =
        withContext(dispatchers.io) {
            trashDao.getAll().map { it.toDomain() }
        }

    override suspend fun getExpiredItems(olderThanDays: Int): List<TrashItem> =
        withContext(dispatchers.io) {
            val cutoffMs = System.currentTimeMillis() - olderThanDays.coerceAtLeast(0).toLong() * DAY_MS + 1L
            trashDao.getOlderThan(cutoffMs).map { it.toDomain() }
        }

    override suspend fun moveToTrash(items: List<FileItem>): AppResult<List<Long>> =
        withContext(dispatchers.io) {
            if (items.isEmpty()) return@withContext AppResult.Success(emptyList())

            val insertedIds = ArrayList<Long>(items.size)
            val affectedParents = LinkedHashSet<String>()
            var lastError: String? = null

            for (item in items) {
                try {
                    val src = File(item.path)
                    if (!src.exists()) {
                        lastError = "File no longer exists: ${item.name}"
                        continue
                    }

                    val isDir = src.isDirectory
                    val sizeBytes = if (item.sizeBytes > 0L && !isDir) {
                        item.sizeBytes
                    } else {
                        computeSizeBytes(src)
                    }

                    val trashDir = resolveTrashDirectoryForPath(src.absolutePath)
                    val nowMs = System.currentTimeMillis()
                    val safeLeaf = sanitizeStoredFileName(src.name)
                    val storedName = "${nowMs}_${UUID.randomUUID().toString().take(8)}_$safeLeaf"
                    val trashTarget = File(trashDir, storedName)

                    moveFileOrDirectory(src, trashTarget)

                    val parentPath = src.parent
                    if (!parentPath.isNullOrEmpty()) {
                        affectedParents += parentPath
                    }

                    val parentLabel = item.parentDisplayName.ifBlank {
                        buildParentDisplayLabel(parentPath)
                    }
                    val mimeType = item.mimeType.ifBlank {
                        FileCategoryClassifier.mimeTypeForName(src.name, isDir)
                    }
                    val category = if (item.category == FileCategory.OTHER && !isDir) {
                        FileCategoryClassifier.classify(src.name, mimeType, isDir)
                    } else {
                        item.category
                    }

                    val id = trashDao.insert(
                        TrashItemEntity(
                            name = src.name,
                            originalPath = src.absolutePath,
                            trashPath = trashTarget.absolutePath,
                            originalParentLabel = parentLabel,
                            isDirectory = isDir,
                            sizeBytes = sizeBytes,
                            deletedAtMs = nowMs,
                            mimeType = mimeType,
                            categoryName = category.name,
                            volumeId = item.volumeId.ifBlank { resolveVolumeId(src.absolutePath) }
                        )
                    )
                    insertedIds += id

                    runCatching { fileIndexDao.deleteSubtree(src.absolutePath) }
                    runCatching { recentHistoryDao.deleteByPath(src.absolutePath) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e.message ?: "Failed to move ${item.name} to Recycle bin"
                }
            }

            if (affectedParents.isNotEmpty()) {
                storageRepository.notifyPathsChanged(*affectedParents.toTypedArray())
            }
            runCatching { storageRepository.refreshStorageBreakdown() }

            if (insertedIds.isEmpty() && lastError != null) {
                AppResult.Error(lastError!!)
            } else {
                AppResult.Success(insertedIds)
            }
        }

    override suspend fun restoreItems(
        ids: List<Long>,
        onConflict: suspend (ConflictRequest) -> ConflictDecision
    ): AppResult<Int> = withContext(dispatchers.io) {
        if (ids.isEmpty()) return@withContext AppResult.Success(0)

        val entities = ids.chunked(500).flatMap { trashDao.getByIds(it) }
        var restoredCount = 0
        var stickyAction: ConflictAction? = null
        val affectedPaths = LinkedHashSet<String>()
        var lastError: String? = null

        for (entity in entities) {
            try {
                val trashFile = File(entity.trashPath)
                if (!trashFile.exists()) {
                    trashDao.deleteByIds(listOf(entity.id))
                    lastError = "Trashed item missing from storage: ${entity.name}"
                    continue
                }

                var targetFile = File(entity.originalPath)
                var parentDir = targetFile.parentFile

                // Recreate missing parent directories; fall back to Primary Download/Restored if SD unmounted
                if (parentDir == null || (!parentDir.exists() && !parentDir.mkdirs()) || !parentDir.canWrite()) {
                    val fallbackParent = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "Restored"
                    )
                    if (!fallbackParent.exists() && !fallbackParent.mkdirs()) {
                        lastError = "Cannot restore \"${entity.name}\": original volume is unavailable"
                        continue
                    }
                    parentDir = fallbackParent
                    targetFile = File(parentDir, entity.name)
                }

                if (targetFile.exists()) {
                    val action = stickyAction ?: run {
                        val decision = onConflict(
                            ConflictRequest(
                                id = "trash_restore_${entity.id}",
                                sourceName = entity.name,
                                destinationPath = targetFile.absolutePath,
                                isDirectory = entity.isDirectory
                            )
                        )
                        if (decision.applyToAll) {
                            stickyAction = decision.action
                        }
                        decision.action
                    }

                    when (action) {
                        ConflictAction.SKIP -> continue
                        ConflictAction.REPLACE -> {
                            if (!deleteRecursivelySafe(targetFile)) {
                                lastError = "Unable to replace existing \"${targetFile.name}\""
                                continue
                            }
                        }
                        ConflictAction.KEEP_BOTH -> {
                            val existingNames = parentDir.list()?.toList().orEmpty()
                            val uniqueName = ConflictNameResolver.uniqueName(
                                existingNames = existingNames,
                                originalName = targetFile.name,
                                isDirectory = entity.isDirectory
                            )
                            targetFile = File(parentDir, uniqueName)
                        }
                    }
                }

                moveFileOrDirectory(trashFile, targetFile)
                trashDao.deleteByIds(listOf(entity.id))
                restoredCount++

                affectedPaths += parentDir.absolutePath
                runCatching { reindexRestoredSubtree(targetFile) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e.message ?: "Failed to restore ${entity.name}"
            }
        }

        if (affectedPaths.isNotEmpty()) {
            storageRepository.notifyPathsChanged(*affectedPaths.toTypedArray())
        }
        runCatching { storageRepository.refreshStorageBreakdown() }

        if (restoredCount == 0 && lastError != null && entities.isNotEmpty()) {
            AppResult.Error(lastError!!)
        } else {
            AppResult.Success(restoredCount)
        }
    }

    override suspend fun deleteForever(ids: List<Long>): AppResult<Int> =
        withContext(dispatchers.io) {
            if (ids.isEmpty()) return@withContext AppResult.Success(0)
            try {
                val entities = ids.chunked(500).flatMap { trashDao.getByIds(it) }
                val deletedIds = ArrayList<Long>(entities.size)

                for (entity in entities) {
                    val trashFile = File(entity.trashPath)
                    if (!trashFile.exists() || deleteRecursivelySafe(trashFile)) {
                        deletedIds += entity.id
                    }
                }

                deletedIds.chunked(500).forEach { chunk ->
                    trashDao.deleteByIds(chunk)
                }
                runCatching { storageRepository.refreshStorageBreakdown() }
                AppResult.Success(deletedIds.size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppResult.Error(e.message ?: "Failed to permanently delete items", e)
            }
        }

    override suspend fun emptyTrash(onProgress: (Int, Int) -> Unit): AppResult<Long> =
        withContext(dispatchers.io) {
            try {
                val all = trashDao.getAll()
                val total = all.size
                var freedBytes = 0L

                all.forEachIndexed { index, entity ->
                    val trashFile = File(entity.trashPath)
                    val physicalBytes = if (trashFile.exists()) computeSizeBytes(trashFile) else entity.sizeBytes
                    if (!trashFile.exists() || deleteRecursivelySafe(trashFile)) {
                        freedBytes += maxOf(physicalBytes, entity.sizeBytes)
                        trashDao.deleteByIds(listOf(entity.id))
                    }
                    onProgress(index + 1, total)
                }

                // Clean up any orphaned physical files left in trash directories
                cleanupOrphanedTrashFiles()
                runCatching { storageRepository.refreshStorageBreakdown() }
                AppResult.Success(freedBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppResult.Error(e.message ?: "Failed to empty Recycle bin", e)
            }
        }

    override suspend fun purgeOlderThan(days: Int): AppResult<Pair<Int, Long>> =
        withContext(dispatchers.io) {
            try {
                val cutoffMs = System.currentTimeMillis() - days.coerceAtLeast(0).toLong() * DAY_MS + 1L
                val expired = trashDao.getOlderThan(cutoffMs)
                if (expired.isEmpty()) {
                    return@withContext AppResult.Success(0 to 0L)
                }

                var purgedCount = 0
                var freedBytes = 0L
                val deletedIds = ArrayList<Long>(expired.size)

                for (entity in expired) {
                    val trashFile = File(entity.trashPath)
                    if (!trashFile.exists() || deleteRecursivelySafe(trashFile)) {
                        purgedCount++
                        freedBytes += entity.sizeBytes.coerceAtLeast(0L)
                        deletedIds += entity.id
                    }
                }

                deletedIds.chunked(500).forEach { chunk ->
                    trashDao.deleteByIds(chunk)
                }
                runCatching { storageRepository.refreshStorageBreakdown() }
                AppResult.Success(purgedCount to freedBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppResult.Error(e.message ?: "Failed to purge expired Recycle bin items", e)
            }
        }

    // -------------------------------------------------------------------------
    // Internal Storage & Filesystem Helpers
    // -------------------------------------------------------------------------

    private fun resolveTrashDirectoryForPath(sourcePath: String): File {
        val primaryRoot = runCatching {
            Environment.getExternalStorageDirectory().absolutePath
        }.getOrDefault("/storage/emulated/0")

        if (sourcePath.startsWith(primaryRoot)) {
            val primaryTrash = File(primaryRoot, TRASH_DIR_NAME)
            if (ensureWritableTrashDir(primaryTrash)) {
                return primaryTrash
            }
        } else if (sourcePath.startsWith("/storage/")) {
            val parts = sourcePath.removePrefix("/storage/").split('/')
            val volumeName = parts.firstOrNull()
            if (!volumeName.isNullOrEmpty() && volumeName != "emulated" && volumeName != "self") {
                val volumeRoot = "/storage/$volumeName"
                val volumeTrash = File(volumeRoot, TRASH_DIR_NAME)
                if (ensureWritableTrashDir(volumeTrash)) {
                    return volumeTrash
                }
                // Try app-specific external files directory on that same secondary volume
                val appExtDirs = runCatching { context.getExternalFilesDirs(null) }.getOrNull()
                val matchingExt = appExtDirs?.firstOrNull { dir ->
                    dir != null && dir.absolutePath.startsWith("$volumeRoot/")
                }
                if (matchingExt != null) {
                    val extTrash = File(matchingExt, TRASH_DIR_NAME)
                    if (ensureWritableTrashDir(extTrash)) {
                        return extTrash
                    }
                }
            }
        }

        // Fallback to app-internal filesDir/trash when scoped storage blocks root .files_trash
        return context.filesDir.resolve("trash").apply { mkdirs() }
    }

    private fun ensureWritableTrashDir(dir: File): Boolean {
        return try {
            if (!dir.exists() && !dir.mkdirs()) return false
            if (!dir.isDirectory || !dir.canWrite()) return false
            val nomedia = File(dir, ".nomedia")
            if (!nomedia.exists()) {
                runCatching { nomedia.createNewFile() }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun cleanupOrphanedTrashFiles() {
        val remainingPaths = runCatching {
            trashDao.getAll().mapTo(HashSet()) { it.trashPath }
        }.getOrDefault(emptySet())

        val candidateDirs = buildList {
            val primaryRoot = runCatching {
                Environment.getExternalStorageDirectory().absolutePath
            }.getOrDefault("/storage/emulated/0")
            add(File(primaryRoot, TRASH_DIR_NAME))
            add(context.filesDir.resolve("trash"))
            runCatching { context.getExternalFilesDirs(null) }.getOrNull()
                ?.filterNotNull()
                ?.forEach { add(File(it, TRASH_DIR_NAME)) }
        }

        for (dir in candidateDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            dir.listFiles()?.forEach { child ->
                if (child.name != ".nomedia" && child.absolutePath !in remainingPaths) {
                    deleteRecursivelySafe(child)
                }
            }
        }
    }

    private fun moveFileOrDirectory(source: File, destination: File) {
        destination.parentFile?.mkdirs()
        // Same-volume atomic rename fast path
        if (source.renameTo(destination)) {
            return
        }

        // Cross-filesystem fallback: recursive copy + size verification + delete original
        val expectedBytes = computeSizeBytes(source)
        copyRecursivelyWithTimestamps(source, destination)
        val copiedBytes = computeSizeBytes(destination)
        if (!destination.exists() || copiedBytes != expectedBytes) {
            deleteRecursivelySafe(destination)
            throw IOException("Failed to verify moved data for \"${source.name}\"")
        }
        if (!deleteRecursivelySafe(source)) {
            throw IOException("Copied \"${source.name}\" to Recycle bin, but could not remove original")
        }
    }

    private fun copyRecursivelyWithTimestamps(src: File, dst: File) {
        if (src.isDirectory) {
            if (!dst.exists() && !dst.mkdirs()) {
                throw IOException("Failed to create folder: ${dst.path}")
            }
            src.listFiles()?.forEach { child ->
                copyRecursivelyWithTimestamps(child, File(dst, child.name))
            }
            runCatching { dst.setLastModified(src.lastModified()) }
        } else {
            val buffer = ByteArray(64 * 1024)
            FileInputStream(src).use { input ->
                FileOutputStream(dst).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            }
            runCatching { dst.setLastModified(src.lastModified()) }
        }
    }

    private fun deleteRecursivelySafe(target: File): Boolean {
        if (!target.exists()) return true
        if (target.isDirectory) {
            target.listFiles()?.forEach { child ->
                deleteRecursivelySafe(child)
            }
        }
        return target.delete()
    }

    private fun computeSizeBytes(target: File): Long {
        if (!target.exists()) return 0L
        if (target.isFile) return target.length().coerceAtLeast(0L)
        var sum = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(target)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    stack.addLast(child)
                } else {
                    sum += child.length().coerceAtLeast(0L)
                }
            }
        }
        return sum
    }

    private suspend fun reindexRestoredSubtree(root: File) {
        val batch = ArrayList<FileIndexEntity>(128)
        val stack = ArrayDeque<Pair<File, Boolean>>()
        val rootHidden = root.path.split('/').any { it.startsWith(".") && it.length > 1 }
        stack.addLast(root to rootHidden)

        while (stack.isNotEmpty()) {
            val (cur, hidden) = stack.removeLast()
            if (!cur.exists()) continue
            val isDir = cur.isDirectory
            val mime = FileCategoryClassifier.mimeTypeForName(cur.name, isDir)
            val cat = FileCategoryClassifier.classify(cur.name, mime, isDir)
            batch += FileIndexEntity(
                name = cur.name,
                path = cur.absolutePath,
                parentLabel = buildParentDisplayLabel(cur.parent),
                isDirectory = isDir,
                sizeBytes = if (isDir) 0L else cur.length().coerceAtLeast(0L),
                lastModifiedMs = cur.lastModified(),
                mimeType = mime,
                categoryName = cat.name,
                isHidden = hidden || cur.name.startsWith(".")
            )
            if (batch.size >= 500) {
                fileIndexDao.upsertAll(batch.toList())
                batch.clear()
            }
            if (isDir) {
                cur.listFiles()?.forEach { child ->
                    stack.addLast(child to (hidden || child.name.startsWith(".")))
                }
            }
        }
        if (batch.isNotEmpty()) {
            fileIndexDao.upsertAll(batch)
        }
    }

    private fun sanitizeStoredFileName(name: String): String =
        name.replace('/', '_').replace('\u0000', '_').take(120)

    private fun buildParentDisplayLabel(parentPath: String?): String {
        if (parentPath.isNullOrBlank()) return "Internal storage"
        val primaryRoot = runCatching {
            Environment.getExternalStorageDirectory().absolutePath
        }.getOrDefault("/storage/emulated/0")
        return when {
            parentPath == primaryRoot -> "Internal storage"
            parentPath.startsWith("$primaryRoot/") -> parentPath.removePrefix("$primaryRoot/")
            else -> File(parentPath).name.ifBlank { parentPath }
        }
    }

    private fun resolveVolumeId(path: String): String {
        val primaryRoot = runCatching {
            Environment.getExternalStorageDirectory().absolutePath
        }.getOrDefault("/storage/emulated/0")
        if (path.startsWith(primaryRoot)) return "primary"
        if (path.startsWith("/storage/")) {
            val vol = path.removePrefix("/storage/").substringBefore('/')
            if (vol.isNotEmpty() && vol != "emulated") return vol
        }
        return "primary"
    }

    private fun TrashItemEntity.toDomain(): TrashItem {
        val cat = runCatching { FileCategory.valueOf(categoryName) }.getOrDefault(FileCategory.OTHER)
        return TrashItem(
            id = id,
            name = name,
            originalPath = originalPath,
            trashPath = trashPath,
            originalParentLabel = originalParentLabel,
            isDirectory = isDirectory,
            sizeBytes = sizeBytes,
            deletedAtMs = deletedAtMs,
            mimeType = mimeType,
            category = cat,
            volumeId = volumeId
        )
    }

    private companion object {
        const val TRASH_DIR_NAME = ".files_trash"
        const val DAY_MS = 86_400_000L
    }
}
