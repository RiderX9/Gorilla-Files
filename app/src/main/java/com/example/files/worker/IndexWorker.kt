package com.example.files.worker

import android.content.ContentUris
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.PermissionHelper
import com.example.files.data.db.FileIndexDao
import com.example.files.data.db.FileIndexEntity
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

@HiltWorker
class IndexWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val fileIndexDao: FileIndexDao,
    private val dispatchers: DispatcherProvider
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(dispatchers.io) {
        try {
            performDirectIndexPass(
                context = applicationContext,
                fileIndexDao = fileIndexDao,
                isCancelled = { isStopped }
            )
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "files_storage_index_immediate"
        const val UNIQUE_PERIODIC_WORK_NAME = "files_storage_index_periodic"
        private const val BATCH_SIZE = 500

        fun enqueueOneTime(context: Context) {
            val request = OneTimeWorkRequestBuilder<IndexWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        fun enqueuePeriodic(context: Context) {
            val periodic = PeriodicWorkRequestBuilder<IndexWorker>(6, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                periodic
            )
        }

        internal suspend fun performDirectIndexPass(
            context: Context,
            fileIndexDao: FileIndexDao,
            isCancelled: () -> Boolean = { false }
        ) {
            if (PermissionHelper.hasAllFilesAccess(context)) {
                crawlStorageVolumes(context, fileIndexDao, isCancelled)
            } else {
                crawlMediaStore(context, fileIndexDao, isCancelled)
            }
        }

        private suspend fun crawlStorageVolumes(
            context: Context,
            fileIndexDao: FileIndexDao,
            isCancelled: () -> Boolean
        ) {
            val primaryRoot = runCatching {
                Environment.getExternalStorageDirectory()
            }.getOrNull()

            val rootsToScan = LinkedHashSet<File>()
            if (primaryRoot != null && primaryRoot.exists() && primaryRoot.canRead()) {
                rootsToScan += primaryRoot
            }

            // Discover any mounted secondary / removable storage volumes
            runCatching {
                context.getExternalFilesDirs(null)
                    ?.filterNotNull()
                    ?.forEach { extDir ->
                        val abs = extDir.absolutePath
                        val androidIdx = abs.indexOf("/Android/")
                        if (androidIdx > 0) {
                            val volRoot = File(abs.substring(0, androidIdx))
                            if (volRoot.exists() && volRoot.canRead()) {
                                rootsToScan += volRoot
                            }
                        }
                    }
            }

            val primaryRootPath = primaryRoot?.absolutePath ?: "/storage/emulated/0"
            val visitedCanonicalDirs = HashSet<String>()
            val buffer = ArrayList<FileIndexEntity>(BATCH_SIZE)
            val queue = ArrayDeque<Pair<File, Boolean>>()

            for (root in rootsToScan) {
                queue.addLast(root to false)
            }

            while (queue.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                if (isCancelled()) return

                val (dir, ancestorHidden) = queue.removeFirst()
                val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
                if (!visitedCanonicalDirs.add(canonical)) continue

                val children = dir.listFiles() ?: continue
                for (child in children) {
                    if (isCancelled()) return
                    val name = child.name
                    if (name == ".files_trash") continue

                    val absPath = child.absolutePath
                    if (shouldSkipPath(absPath)) continue

                    val isDir = child.isDirectory
                    val isHidden = ancestorHidden || name.startsWith(".")
                    if (isDir) {
                        queue.addLast(child to isHidden)
                    }

                    val mime = FileCategoryClassifier.mimeTypeForName(name, isDir)
                    val category = FileCategoryClassifier.classify(name, mime, isDir)
                    val parentPath = child.parent ?: primaryRootPath
                    val parentLabel = formatParentLabel(parentPath, primaryRootPath)

                    buffer += FileIndexEntity(
                        name = name,
                        path = absPath,
                        parentLabel = parentLabel,
                        isDirectory = isDir,
                        sizeBytes = if (isDir) 0L else child.length().coerceAtLeast(0L),
                        lastModifiedMs = child.lastModified(),
                        mimeType = mime,
                        categoryName = category.name,
                        isHidden = isHidden
                    )

                    if (buffer.size >= BATCH_SIZE) {
                        fileIndexDao.upsertAll(buffer.toList())
                        buffer.clear()
                    }
                }
            }

            if (buffer.isNotEmpty() && !isCancelled()) {
                fileIndexDao.upsertAll(buffer)
                buffer.clear()
            }
        }

        private suspend fun crawlMediaStore(
            context: Context,
            fileIndexDao: FileIndexDao,
            isCancelled: () -> Boolean
        ) {
            val uri = MediaStore.Files.getContentUri("external")
            val projection = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                @Suppress("DEPRECATION") MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MIME_TYPE
            )
            val primaryRootPath = runCatching {
                Environment.getExternalStorageDirectory().absolutePath
            }.getOrDefault("/storage/emulated/0")

            val buffer = ArrayList<FileIndexEntity>(BATCH_SIZE)

            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                @Suppress("DEPRECATION")
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val modCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)

                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    if (isCancelled()) return

                    val id = cursor.getLong(idCol)
                    val rawPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val name = cursor.getString(nameCol)
                        ?: rawPath?.let { File(it).name }
                        ?: continue
                    if (name.isBlank()) continue

                    val path = rawPath ?: ContentUris.withAppendedId(uri, id).toString()
                    if (shouldSkipPath(path)) continue

                    val rawMime = cursor.getString(mimeCol)
                    val isDir = rawMime == "vnd.android.document/directory"
                    val mime = rawMime ?: FileCategoryClassifier.mimeTypeForName(name, isDir)
                    val category = FileCategoryClassifier.classify(name, mime, isDir)
                    val sizeBytes = if (isDir) 0L else cursor.getLong(sizeCol).coerceAtLeast(0L)
                    val modifiedMs = cursor.getLong(modCol).coerceAtLeast(0L) * 1000L
                    val isHidden = name.startsWith(".") || path.contains("/.")

                    val parentPath = rawPath?.let { File(it).parent }.orEmpty()
                    val parentLabel = formatParentLabel(parentPath, primaryRootPath)

                    buffer += FileIndexEntity(
                        name = name,
                        path = path,
                        parentLabel = parentLabel,
                        isDirectory = isDir,
                        sizeBytes = sizeBytes,
                        lastModifiedMs = modifiedMs,
                        mimeType = mime,
                        categoryName = category.name,
                        isHidden = isHidden
                    )

                    if (buffer.size >= BATCH_SIZE) {
                        fileIndexDao.upsertAll(buffer.toList())
                        buffer.clear()
                    }
                }
            }

            if (buffer.isNotEmpty() && !isCancelled()) {
                fileIndexDao.upsertAll(buffer)
                buffer.clear()
            }
        }

        private fun shouldSkipPath(path: String): Boolean {
            return path.contains("/.files_trash") ||
                path.endsWith("/Android/data") ||
                path.contains("/Android/data/") ||
                path.endsWith("/Android/obb") ||
                path.contains("/Android/obb/")
        }

        private fun formatParentLabel(parentPath: String, primaryRootPath: String): String {
            return when {
                parentPath.isEmpty() || parentPath == primaryRootPath -> "Internal storage"
                parentPath.startsWith("$primaryRootPath/") -> parentPath.removePrefix("$primaryRootPath/")
                else -> File(parentPath).name.ifBlank { "Internal storage" }
            }
        }
    }
}
