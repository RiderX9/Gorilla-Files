package com.example.files.data.repository

import android.content.ContentUris
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.PermissionHelper
import com.example.files.data.db.FileIndexDao
import com.example.files.data.db.FileIndexEntity
import com.example.files.data.db.RecentSearchDao
import com.example.files.data.db.RecentSearchEntity
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.SearchIndexRepository
import com.example.files.domain.repository.SettingsRepository
import com.example.files.worker.IndexWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SearchIndexRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val recentSearchDao: RecentSearchDao,
    private val fileIndexDao: FileIndexDao,
    private val settingsRepository: SettingsRepository,
    private val dispatchers: DispatcherProvider
) : SearchIndexRepository {

    private val repoScope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val manualIndexing = MutableStateFlow(false)

    override val isIndexing: StateFlow<Boolean> = run {
        val workFlow = runCatching {
            WorkManager.getInstance(context)
                .getWorkInfosForUniqueWorkFlow(IndexWorker.UNIQUE_WORK_NAME)
                .map { infos -> infos.any { it.state == WorkInfo.State.RUNNING } }
        }.getOrNull()

        if (workFlow != null) {
            combine(manualIndexing, workFlow) { manual, workerRunning ->
                manual || workerRunning
            }.stateIn(repoScope, SharingStarted.Eagerly, false)
        } else {
            manualIndexing
        }
    }

    override fun observeRecentSearches(limit: Int): Flow<List<String>> =
        recentSearchDao.observeRecent(limit).flowOn(dispatchers.io)

    override suspend fun saveRecentSearch(query: String) =
        withContext(dispatchers.io) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext
            recentSearchDao.upsert(
                RecentSearchEntity(
                    query = trimmed,
                    searchedAtMs = System.currentTimeMillis()
                )
            )
            recentSearchDao.trimTo(MAX_RECENT_SEARCHES)
        }

    override suspend fun removeRecentSearch(query: String) =
        withContext(dispatchers.io) {
            recentSearchDao.deleteByQuery(query)
        }

    override suspend fun clearRecentSearches() =
        withContext(dispatchers.io) {
            recentSearchDao.clearAll()
        }

    override suspend fun triggerIncrementalIndex() {
        withContext(dispatchers.io) {
            val scheduled = runCatching {
                IndexWorker.enqueueOneTime(context)
                IndexWorker.enqueuePeriodic(context)
                true
            }.getOrDefault(false)

            if (!scheduled && manualIndexing.compareAndSet(expect = false, update = true)) {
                try {
                    IndexWorker.performDirectIndexPass(context, fileIndexDao)
                } finally {
                    manualIndexing.value = false
                }
            }
        }
    }

    override fun search(query: String, categoryFilter: FileCategory?): Flow<List<FileItem>> {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty() && categoryFilter == null) {
            return flowOf(emptyList())
        }

        return settingsRepository.settings
            .map { it.showHiddenFiles }
            .distinctUntilChanged()
            .flatMapLatest { showHidden ->
                flow {
                    val indexedCount = fileIndexDao.count()
                    if (indexedCount == 0) {
                        triggerIncrementalIndex()
                        val liveItems = performLiveFallbackSearch(
                            query = trimmedQuery,
                            categoryFilter = categoryFilter,
                            includeHidden = showHidden
                        )
                        emit(liveItems)
                    }

                    val daoCategoryParam = if (categoryFilter == FileCategory.DOWNLOADS) {
                        null
                    } else {
                        categoryFilter?.name
                    }

                    val ftsQuery = buildSafeFtsPrefixQuery(trimmedQuery)
                    val dbFlow: Flow<List<FileIndexEntity>> = if (ftsQuery != null) {
                        fileIndexDao.searchFts(
                            ftsQuery = ftsQuery,
                            includeHidden = showHidden,
                            category = daoCategoryParam
                        ).flatMapLatest { ftsMatches ->
                            if (ftsMatches.isNotEmpty()) {
                                flowOf(ftsMatches)
                            } else {
                                fileIndexDao.searchSubstring(
                                    query = trimmedQuery,
                                    includeHidden = showHidden,
                                    category = daoCategoryParam
                                )
                            }
                        }
                    } else {
                        fileIndexDao.searchSubstring(
                            query = trimmedQuery,
                            includeHidden = showHidden,
                            category = daoCategoryParam
                        )
                    }

                    emitAll(
                        dbFlow.map { entities ->
                            val filtered = if (categoryFilter == FileCategory.DOWNLOADS) {
                                entities.filter { entity ->
                                    entity.categoryName == FileCategory.DOWNLOADS.name ||
                                        isInDownloadsDirectory(entity.path)
                                }
                            } else {
                                entities
                            }
                            if (filtered.isEmpty() && indexedCount == 0) {
                                // Keep live fallback visible until background worker finishes first batch
                                performLiveFallbackSearch(trimmedQuery, categoryFilter, showHidden)
                            } else {
                                filtered.map { it.toFileItem() }
                            }
                        }
                    )
                }
            }
            .flowOn(dispatchers.io)
    }

    internal fun buildSafeFtsPrefixQuery(rawQuery: String): String? {
        if (rawQuery.isBlank()) return null
        // If user starts query with a dot (e.g. ".nomedia" or ".pdf"), prefer exact substring LIKE
        if (rawQuery.startsWith(".")) return null

        val tokens = ftsTokenRegex.findAll(rawQuery.lowercase(Locale.ROOT))
            .map { it.value.replace("\"", "\"\"") }
            .filter { it.isNotEmpty() && it !in ftsReservedKeywords }
            .toList()

        if (tokens.isEmpty()) return null
        // Very short single-character punctuation-heavy queries fall back to substring
        if (tokens.size == 1 && tokens[0].length == 1 && rawQuery.length > 1) return null

        return tokens.joinToString(separator = " ") { token -> "$token*" }
    }

    private suspend fun performLiveFallbackSearch(
        query: String,
        categoryFilter: FileCategory?,
        includeHidden: Boolean
    ): List<FileItem> {
        return if (PermissionHelper.hasAllFilesAccess(context)) {
            crawlFileSystemLive(query, categoryFilter, includeHidden)
        } else {
            queryMediaStoreLive(query, categoryFilter, includeHidden)
        }
    }

    private suspend fun crawlFileSystemLive(
        query: String,
        categoryFilter: FileCategory?,
        includeHidden: Boolean
    ): List<FileItem> {
        val root = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
            ?: return emptyList()
        if (!root.exists() || !root.canRead()) return emptyList()

        val primaryPath = root.absolutePath
        val lowerQuery = query.lowercase(Locale.ROOT)
        val results = ArrayList<FileItem>(MAX_SEARCH_RESULTS)
        val queue = ArrayDeque<Pair<File, Boolean>>()
        val visited = HashSet<String>()
        queue.addLast(root to false)

        while (queue.isNotEmpty() && results.size < MAX_SEARCH_RESULTS) {
            currentCoroutineContext().ensureActive()
            val (dir, parentHidden) = queue.removeFirst()
            val canon = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visited.add(canon)) continue

            val children = dir.listFiles() ?: continue
            for (child in children) {
                val name = child.name
                if (name == ".files_trash") continue
                val absPath = child.absolutePath
                if (absPath.endsWith("/Android/data") || absPath.endsWith("/Android/obb")) continue

                val isHidden = parentHidden || name.startsWith(".")
                if (!includeHidden && isHidden) continue

                val isDir = child.isDirectory
                if (isDir) {
                    queue.addLast(child to isHidden)
                }

                val matchesQuery = lowerQuery.isEmpty() || name.lowercase(Locale.ROOT).contains(lowerQuery)
                if (!matchesQuery) continue

                val mime = FileCategoryClassifier.mimeTypeForName(name, isDir)
                val cat = FileCategoryClassifier.classify(name, mime, isDir)
                val matchesCategory = when (categoryFilter) {
                    null -> true
                    FileCategory.DOWNLOADS -> !isDir && isInDownloadsDirectory(absPath)
                    else -> !isDir && cat == categoryFilter
                }
                if (!matchesCategory) continue

                val parentPath = child.parent ?: primaryPath
                val parentLabel = when {
                    parentPath == primaryPath -> "Internal storage"
                    parentPath.startsWith("$primaryPath/") -> parentPath.removePrefix("$primaryPath/")
                    else -> File(parentPath).name.ifBlank { "Internal storage" }
                }
                results += FileItem(
                    id = absPath,
                    name = name,
                    path = absPath,
                    parentPath = parentPath,
                    parentDisplayName = parentLabel,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else child.length().coerceAtLeast(0L),
                    lastModifiedMs = child.lastModified(),
                    mimeType = mime,
                    category = cat,
                    isHidden = isHidden
                )
                if (results.size >= MAX_SEARCH_RESULTS) break
            }
        }
        return results.sortedByDescending { it.lastModifiedMs }
    }

    private suspend fun queryMediaStoreLive(
        query: String,
        categoryFilter: FileCategory?,
        includeHidden: Boolean
    ): List<FileItem> {
        val results = ArrayList<FileItem>(MAX_SEARCH_RESULTS)
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            @Suppress("DEPRECATION") MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MIME_TYPE
        )
        val selection = if (query.isNotEmpty()) {
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
        } else {
            null
        }
        val selectionArgs = if (query.isNotEmpty()) arrayOf("%$query%") else null
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        val primaryRoot = runCatching {
            Environment.getExternalStorageDirectory().absolutePath
        }.getOrDefault("/storage/emulated/0")

        runCatching {
            context.contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                @Suppress("DEPRECATION")
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val modCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)

                while (cursor.moveToNext() && results.size < MAX_SEARCH_RESULTS) {
                    currentCoroutineContext().ensureActive()
                    val id = cursor.getLong(idCol)
                    val rawPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val name = cursor.getString(nameCol)
                        ?: rawPath?.let { File(it).name }
                        ?: continue
                    val path = rawPath ?: ContentUris.withAppendedId(uri, id).toString()
                    if (path.contains("/.files_trash/")) continue

                    val isHidden = name.startsWith(".") || path.contains("/.")
                    if (!includeHidden && isHidden) continue

                    val sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L)
                    val modifiedSec = cursor.getLong(modCol)
                    val rawMime = cursor.getString(mimeCol)
                    val isDir = rawMime == "vnd.android.document/directory"
                    val mime = rawMime ?: FileCategoryClassifier.mimeTypeForName(name, isDir)
                    val cat = FileCategoryClassifier.classify(name, mime, isDir)

                    val matchesCategory = when (categoryFilter) {
                        null -> true
                        FileCategory.DOWNLOADS -> !isDir && isInDownloadsDirectory(path)
                        else -> !isDir && cat == categoryFilter
                    }
                    if (!matchesCategory) continue

                    val parentPath = rawPath?.let { File(it).parent }.orEmpty()
                    val parentLabel = when {
                        parentPath.isEmpty() || parentPath == primaryRoot -> "Internal storage"
                        parentPath.startsWith("$primaryRoot/") -> parentPath.removePrefix("$primaryRoot/")
                        else -> File(parentPath).name.ifBlank { "Internal storage" }
                    }

                    results += FileItem(
                        id = path,
                        name = name,
                        path = path,
                        uriString = ContentUris.withAppendedId(uri, id).toString(),
                        parentPath = parentPath,
                        parentDisplayName = parentLabel,
                        isDirectory = isDir,
                        sizeBytes = sizeBytes,
                        lastModifiedMs = modifiedSec * 1000L,
                        mimeType = mime,
                        category = cat,
                        isHidden = isHidden
                    )
                }
            }
        }
        return results
    }

    private fun isInDownloadsDirectory(path: String): Boolean {
        val normalized = path.lowercase(Locale.ROOT)
        return normalized.contains("/download/") || normalized.contains("/downloads/")
    }

    private fun FileIndexEntity.toFileItem(): FileItem {
        val parentPath = File(path).parent ?: ""
        val category = runCatching { FileCategory.valueOf(categoryName) }.getOrDefault(FileCategory.OTHER)
        return FileItem(
            id = path,
            name = name,
            path = path,
            parentPath = parentPath,
            parentDisplayName = parentLabel,
            isDirectory = isDirectory,
            sizeBytes = sizeBytes,
            lastModifiedMs = lastModifiedMs,
            mimeType = mimeType,
            category = category,
            isHidden = isHidden
        )
    }

    private companion object {
        const val MAX_RECENT_SEARCHES = 5
        const val MAX_SEARCH_RESULTS = 250
        val ftsTokenRegex = Regex("""[\p{L}\p{N}]+""")
        val ftsReservedKeywords = setOf("and", "or", "not", "near")
    }
}
