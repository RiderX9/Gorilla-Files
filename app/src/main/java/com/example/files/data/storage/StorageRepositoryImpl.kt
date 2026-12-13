package com.example.files.data.storage

import android.app.usage.StorageStatsManager
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.FileObserver
import android.os.Handler
import android.os.HandlerThread
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.PermissionHelper
import com.example.files.data.db.RecentHistoryDao
import com.example.files.data.db.RecentHistoryEntity
import com.example.files.data.db.StorageCacheDao
import com.example.files.data.db.StorageCacheEntity
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileDetails
import com.example.files.domain.model.FileHashes
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.StorageBreakdown
import com.example.files.domain.model.StorageVolumeInfo
import com.example.files.domain.repository.RootRepository
import com.example.files.domain.repository.StorageRepository
import com.topjohnwu.superuser.Shell
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

@Singleton
class StorageRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: DispatcherProvider,
    private val storageCacheDao: StorageCacheDao,
    private val recentHistoryDao: RecentHistoryDao,
    private val rootRepositoryProvider: Provider<RootRepository>
) : StorageRepository {

    private companion object {
        const val STORAGE_CACHE_STALE_MS = 120_000L
        const val LARGE_FILE_THRESHOLD_BYTES = 100_000_000L
        val QUICK_JUNK_EXTENSIONS = setOf("tmp", "temp", "apk", "apks", "xapk", "apkm", "log")
        val STANDARD_MEDIA_DIRS = listOf(
            Environment.DIRECTORY_DCIM,
            Environment.DIRECTORY_PICTURES,
            Environment.DIRECTORY_MOVIES,
            Environment.DIRECTORY_MUSIC,
            Environment.DIRECTORY_DOWNLOADS,
            Environment.DIRECTORY_PODCASTS,
            Environment.DIRECTORY_RINGTONES,
            Environment.DIRECTORY_ALARMS,
            Environment.DIRECTORY_NOTIFICATIONS
        )
    }

    private val repoScope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val refreshMutex = Mutex()
    private val contentObserverRegistered = AtomicBoolean(false)

    private val _fileSystemEvents = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val fileSystemEvents: Flow<String> = _fileSystemEvents.asSharedFlow()

    private val _volumesRefreshEvents = MutableSharedFlow<Unit>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private val observerThread = HandlerThread("FilesMediaContentObserver").apply {
        isDaemon = true
        start()
    }
    private val observerHandler = Handler(observerThread.looper)

    private val mediaContentObserver = object : ContentObserver(observerHandler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            _fileSystemEvents.tryEmit(uri?.toString() ?: "mediastore://external")
        }
    }

    private val categoryCache = ConcurrentHashMap<FileCategory, List<FileItem>>()

    init {
        ensureContentObserverRegistered()
        repoScope.launch {
            _fileSystemEvents
                .debounce(1_500L)
                .collect {
                    if (!refreshMutex.isLocked) {
                        runCatching { refreshStorageBreakdown() }
                    }
                }
        }
    }

    private fun ensureContentObserverRegistered() {
        if (contentObserverRegistered.compareAndSet(false, true)) {
            val ok = runCatching {
                context.contentResolver.registerContentObserver(
                    MediaStore.Files.getContentUri("external"),
                    true,
                    mediaContentObserver
                )
                true
            }.getOrDefault(false)
            if (!ok) {
                contentObserverRegistered.set(false)
            }
        }
    }

    override fun notifyPathsChanged(vararg paths: String) {
        if (paths.isEmpty()) {
            _fileSystemEvents.tryEmit("*")
        } else {
            for (path in paths) {
                _fileSystemEvents.tryEmit(path)
            }
        }
    }

    override fun observeStorageBreakdown(): Flow<StorageBreakdown> =
        storageCacheDao.observe()
            .map { cached ->
                ensureContentObserverRegistered()
                val now = System.currentTimeMillis()
                if (cached == null || (now - cached.updatedAtMs) > STORAGE_CACHE_STALE_MS) {
                    repoScope.launch {
                        if (!refreshMutex.isLocked) {
                            runCatching { refreshStorageBreakdown() }
                        }
                    }
                }
                val (statFsTotal, _, _) = StoragePathsAndSafHelper.queryStatFsCapacity(
                    StoragePathsAndSafHelper.primaryRootPath()
                )
                if (cached != null) {
                    val systemBytes = (cached.totalBytes - statFsTotal).coerceAtLeast(0L)
                    StorageBreakdown(
                        totalBytes = cached.totalBytes,
                        usedBytes = cached.usedBytes,
                        freeBytes = cached.freeBytes,
                        imagesBytes = cached.imagesBytes,
                        videosBytes = cached.videosBytes,
                        audioBytes = cached.audioBytes,
                        documentsBytes = cached.documentsBytes,
                        appsBytes = cached.appsBytes,
                        systemBytes = systemBytes,
                        otherBytes = (cached.otherBytes - systemBytes).coerceAtLeast(0L),
                        cleanableCount = cached.cleanableCount,
                        cleanableBytes = cached.cleanableBytes
                    )
                } else {
                    val (total, used, free) = StoragePathsAndSafHelper.queryPrimaryCapacity(context)
                    val systemBytes = (total - statFsTotal).coerceAtLeast(0L)
                    StorageBreakdown(
                        totalBytes = total,
                        usedBytes = used,
                        freeBytes = free,
                        systemBytes = systemBytes,
                        otherBytes = (used - systemBytes).coerceAtLeast(0L)
                    )
                }
            }
            .distinctUntilChanged()
            .flowOn(dispatchers.io)

    override fun notifyStoragePermissionGranted() {
        _fileSystemEvents.tryEmit(StoragePathsAndSafHelper.primaryRootPath())
        _volumesRefreshEvents.tryEmit(Unit)
    }

    override suspend fun refreshStorageBreakdown() {
        withContext(dispatchers.io) {
            refreshMutex.withLock {
                ensureContentObserverRegistered()
                val (totalBytes, usedBytes, freeBytes) = StoragePathsAndSafHelper.queryPrimaryCapacity(context)

                var imagesBytes = sumMediaStoreBytes(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
                var videosBytes = sumMediaStoreBytes(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                var audioBytes = sumMediaStoreBytes(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
                var documentsBytes = 0L

                val existingCache = storageCacheDao.observe().firstOrNull()
                var cleanableCount = existingCache?.cleanableCount ?: 0
                var cleanableBytes = existingCache?.cleanableBytes ?: 0L

                val hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
                if (hasAllFiles) {
                    val root = File(StoragePathsAndSafHelper.primaryRootPath())
                    val downloadsPath = Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS
                    ).absolutePath
                    var walkedImages = 0L
                    var walkedVideos = 0L
                    var walkedAudio = 0L

                    walkLocalFiles(root) { file ->
                        val len = runCatching { file.length() }.getOrDefault(0L).coerceAtLeast(0L)
                        val name = file.name
                        val cat = FileCategoryClassifier.classify(name, null, false)
                        when (cat) {
                            FileCategory.DOCUMENTS, FileCategory.TEXT, FileCategory.ARCHIVES -> {
                                documentsBytes += len
                            }
                            FileCategory.IMAGES -> walkedImages += len
                            FileCategory.VIDEOS -> walkedVideos += len
                            FileCategory.AUDIO -> walkedAudio += len
                            else -> Unit
                        }
                    }

                    if (walkedImages > imagesBytes) imagesBytes = walkedImages
                    if (walkedVideos > videosBytes) videosBytes = walkedVideos
                    if (walkedAudio > audioBytes) audioBytes = walkedAudio
                } else {
                    val (docSum, _, _) = scanMediaStoreFilesForDocsAndCleanable()
                    documentsBytes = docSum
                }

                val appsBytes = computeInstalledAppsBytes()
                val categorizedSum = imagesBytes + videosBytes + audioBytes + documentsBytes + appsBytes
                val otherBytes = (usedBytes - categorizedSum).coerceAtLeast(0L)

                storageCacheDao.save(
                    StorageCacheEntity(
                        id = 1,
                        totalBytes = totalBytes,
                        usedBytes = usedBytes,
                        freeBytes = freeBytes,
                        imagesBytes = imagesBytes,
                        videosBytes = videosBytes,
                        audioBytes = audioBytes,
                        documentsBytes = documentsBytes,
                        appsBytes = appsBytes,
                        otherBytes = otherBytes,
                        cleanableCount = cleanableCount,
                        cleanableBytes = cleanableBytes,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    override fun observeCategoryCounts(): Flow<Map<FileCategory, Int>> =
        coalescedEventsFlow(debounceMs = 220L) {
            computeCategoryCountsSnapshot()
        }
            .distinctUntilChanged()
            .flowOn(dispatchers.io)

    override fun observeVolumes(): Flow<List<StorageVolumeInfo>> {
        val mountBroadcasts = callbackFlow {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    trySend(Unit)
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_MEDIA_MOUNTED)
                addAction(Intent.ACTION_MEDIA_UNMOUNTED)
                addAction(Intent.ACTION_MEDIA_EJECT)
                addAction(Intent.ACTION_MEDIA_REMOVED)
                addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
                addDataScheme("file")
            }
            runCatching {
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            }
            trySend(Unit)
            awaitClose {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }

        return channelFlow {
            val trigger = Channel<Unit>(Channel.CONFLATED)
            val j1 = launch { mountBroadcasts.collect { trigger.trySend(Unit) } }
            val j2 = launch { _volumesRefreshEvents.collect { trigger.trySend(Unit) } }
            val j3 = launch { _fileSystemEvents.debounce(600L).collect { trigger.trySend(Unit) } }
            try {
                send(StoragePathsAndSafHelper.enumerateVolumes(context))
                for (unit in trigger) {
                    delay(80L)
                    while (trigger.tryReceive().isSuccess) {
                        // Drain burst volume signals
                    }
                    send(StoragePathsAndSafHelper.enumerateVolumes(context))
                }
            } finally {
                j1.cancel()
                j2.cancel()
                j3.cancel()
            }
        }
            .distinctUntilChanged()
            .flowOn(dispatchers.io)
    }

    override suspend fun persistSafTreePermission(treeUri: Uri) {
        withContext(dispatchers.io) {
            StoragePathsAndSafHelper.persistSafTree(context, treeUri)
            _volumesRefreshEvents.tryEmit(Unit)
            notifyPathsChanged(treeUri.toString())
        }
    }

    override fun observeDirectory(path: String): Flow<AppResult<List<FileItem>>> =
        channelFlow {
            ensureContentObserverRegistered()
            val trigger = Channel<Unit>(Channel.CONFLATED)
            val localObserver = startLocalDirectoryObserver(path) {
                trigger.trySend(Unit)
            }
            val globalEventsJob = launch {
                _fileSystemEvents.collect {
                    trigger.trySend(Unit)
                }
            }
            try {
                send(readDirectorySnapshot(path))
                for (unit in trigger) {
                    delay(100L)
                    while (trigger.tryReceive().isSuccess) {
                        // Coalesce burst file events
                    }
                    send(readDirectorySnapshot(path))
                }
            } finally {
                globalEventsJob.cancel()
                runCatching { localObserver?.stopWatching() }
            }
        }.flowOn(dispatchers.io)

    override fun observeCategoryFiles(category: FileCategory): Flow<AppResult<List<FileItem>>> =
        flow {
            categoryCache[category]?.let { cached ->
                emit(AppResult.Success(cached))
            }
            emitAll(
                coalescedEventsFlow(debounceMs = 180L) {
                    val res = readCategoryFilesSnapshot(category)
                    if (res is AppResult.Success) {
                        categoryCache[category] = res.data
                        com.example.files.feature.folder.FolderViewModel.setCachedItems(category, res.data)
                    }
                    res
                }
            )
        }.flowOn(dispatchers.io)

    override fun observeRecentFiles(limit: Int): Flow<List<FileItem>> {
        val fsTicks = coalescedEventsFlow(debounceMs = 250L) { System.nanoTime() }
        val fetchLimit = (limit * 2).coerceAtLeast(30)
        return combine(
            recentHistoryDao.observeRecent(fetchLimit),
            fsTicks
        ) { historyRows, _ ->
            buildRecentFilesSnapshot(historyRows, limit.coerceAtLeast(0))
        }
            .distinctUntilChanged()
            .flowOn(dispatchers.io)
    }

    override suspend fun recordFileOpened(item: FileItem) {
        if (item.isVaultItem || item.vaultId != null || item.isDirectory) return
        if (StoragePathsAndSafHelper.isTrashPath(item.path)) return
        if (item.path.startsWith(context.filesDir.absolutePath)) return
        if (StoragePathsAndSafHelper.isIgnoredCacheOrAttachment(item.path, item.name)) return

        withContext(dispatchers.io) {
            recentHistoryDao.upsert(
                RecentHistoryEntity(
                    path = item.path,
                    name = item.name,
                    parentLabel = item.parentDisplayName,
                    sizeBytes = item.sizeBytes,
                    mimeType = item.mimeType,
                    categoryName = item.category.name,
                    openedAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    override suspend fun createDirectory(
        parentPath: String,
        requestedName: String
    ): AppResult<FileItem> = withContext(dispatchers.io) {
        val validName = when (val v = StoragePathsAndSafHelper.validateEntryName(requestedName)) {
            is AppResult.Success -> v.data
            is AppResult.Error -> return@withContext v
        }

        try {
            if (parentPath.startsWith("content://")) {
                if (StoragePathsAndSafHelper.safChildExists(context, parentPath, validName)) {
                    return@withContext AppResult.Error("That name is already used")
                }
                val parentDocUri = StoragePathsAndSafHelper.buildSafParentDocumentUri(context, parentPath)
                val createdUri = DocumentsContract.createDocument(
                    context.contentResolver,
                    parentDocUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    validName
                ) ?: return@withContext AppResult.Error("Could not create folder")

                val createdItem = StoragePathsAndSafHelper.safDocumentToFileItem(
                    context = context,
                    docUri = createdUri,
                    parentSafUri = parentPath,
                    fallbackName = validName,
                    isDirectory = true
                )
                notifyPathsChanged(parentPath, createdItem.path)
                AppResult.Success(createdItem)
            } else {
                val parentDir = File(parentPath)
                val target = File(parentDir, validName)
                val isRestricted = StoragePathsAndSafHelper.isRestrictedAndroidSubtree(parentDir.absolutePath)
                val rootRepo = rootRepositoryProvider.get()
                val hasRoot = rootRepo.isRootAvailable.value || Shell.getCachedShell()?.isRoot == true

                if (isRestricted && hasRoot) {
                    return@withContext when (val rootRes = rootRepo.createRootDirectory(parentDir.absolutePath, validName)) {
                        is AppResult.Success -> {
                            notifyPathsChanged(parentDir.absolutePath, target.absolutePath)
                            AppResult.Success(
                                FileItem(
                                    id = target.absolutePath,
                                    path = target.absolutePath,
                                    name = validName,
                                    isDirectory = true,
                                    sizeBytes = 0L,
                                    lastModifiedMs = System.currentTimeMillis(),
                                    mimeType = FileCategoryClassifier.mimeTypeForName(validName, isDirectory = true),
                                    category = FileCategoryClassifier.classify(validName, "", isDirectory = true),
                                    isHidden = validName.startsWith(".")
                                )
                            )
                        }
                        is AppResult.Error -> rootRes
                    }
                }

                if (!parentDir.exists() || !parentDir.isDirectory) {
                    if (hasRoot) {
                        return@withContext when (val rootRes = rootRepo.createRootDirectory(parentDir.absolutePath, validName)) {
                            is AppResult.Success -> {
                                notifyPathsChanged(parentDir.absolutePath, target.absolutePath)
                                AppResult.Success(
                                    FileItem(
                                        id = target.absolutePath,
                                        path = target.absolutePath,
                                        name = validName,
                                        isDirectory = true,
                                        sizeBytes = 0L,
                                        lastModifiedMs = System.currentTimeMillis(),
                                        mimeType = FileCategoryClassifier.mimeTypeForName(validName, isDirectory = true),
                                        category = FileCategoryClassifier.classify(validName, "", isDirectory = true),
                                        isHidden = validName.startsWith(".")
                                    )
                                )
                            }
                            is AppResult.Error -> rootRes
                        }
                    }
                    return@withContext AppResult.Error("Destination folder does not exist")
                }
                if (target.exists() || hasSiblingCollisionCaseInsensitive(parentDir, validName, null)) {
                    return@withContext AppResult.Error("That name is already used")
                }

                val created = runCatching {
                    Files.createDirectory(target.toPath())
                    true
                }.getOrElse { target.mkdir() }

                if (!created || !target.exists()) {
                    if (hasRoot) {
                        return@withContext when (val rootRes = rootRepo.createRootDirectory(parentDir.absolutePath, validName)) {
                            is AppResult.Success -> {
                                notifyPathsChanged(parentDir.absolutePath, target.absolutePath)
                                AppResult.Success(
                                    FileItem(
                                        id = target.absolutePath,
                                        path = target.absolutePath,
                                        name = validName,
                                        isDirectory = true,
                                        sizeBytes = 0L,
                                        lastModifiedMs = System.currentTimeMillis(),
                                        mimeType = FileCategoryClassifier.mimeTypeForName(validName, isDirectory = true),
                                        category = FileCategoryClassifier.classify(validName, "", isDirectory = true),
                                        isHidden = validName.startsWith(".")
                                    )
                                )
                            }
                            is AppResult.Error -> rootRes
                        }
                    }
                    return@withContext AppResult.Error("Permission denied creating folder")
                }

                scanMediaPaths(target.absolutePath)
                notifyPathsChanged(parentDir.absolutePath, target.absolutePath)
                AppResult.Success(StoragePathsAndSafHelper.fileToFileItem(target))
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Exception) {
            AppResult.Error(t.message ?: "Could not create folder", t)
        }
    }

    override suspend fun createEmptyFile(
        parentPath: String,
        requestedName: String
    ): AppResult<FileItem> = withContext(dispatchers.io) {
        val validName = when (val v = StoragePathsAndSafHelper.validateEntryName(requestedName)) {
            is AppResult.Success -> v.data
            is AppResult.Error -> return@withContext v
        }

        try {
            if (parentPath.startsWith("content://")) {
                if (StoragePathsAndSafHelper.safChildExists(context, parentPath, validName)) {
                    return@withContext AppResult.Error("That name is already used")
                }
                val mime = FileCategoryClassifier.mimeTypeForName(validName, isDirectory = false)
                val parentDocUri = StoragePathsAndSafHelper.buildSafParentDocumentUri(context, parentPath)
                val createdUri = DocumentsContract.createDocument(
                    context.contentResolver,
                    parentDocUri,
                    mime,
                    validName
                ) ?: return@withContext AppResult.Error("Could not create file")

                val createdItem = StoragePathsAndSafHelper.safDocumentToFileItem(
                    context = context,
                    docUri = createdUri,
                    parentSafUri = parentPath,
                    fallbackName = validName,
                    isDirectory = false
                )
                notifyPathsChanged(parentPath, createdItem.path)
                AppResult.Success(createdItem)
            } else {
                val parentDir = File(parentPath)
                val target = File(parentDir, validName)
                val isRestricted = StoragePathsAndSafHelper.isRestrictedAndroidSubtree(parentDir.absolutePath)
                val rootRepo = rootRepositoryProvider.get()
                val hasRoot = rootRepo.isRootAvailable.value || Shell.getCachedShell()?.isRoot == true
                val mime = FileCategoryClassifier.mimeTypeForName(validName, isDirectory = false)

                if (isRestricted && hasRoot) {
                    return@withContext when (val rootRes = rootRepo.createRootFile(parentDir.absolutePath, validName)) {
                        is AppResult.Success -> {
                            notifyPathsChanged(parentDir.absolutePath, target.absolutePath)
                            AppResult.Success(
                                FileItem(
                                    id = target.absolutePath,
                                    path = target.absolutePath,
                                    name = validName,
                                    isDirectory = false,
                                    sizeBytes = 0L,
                                    lastModifiedMs = System.currentTimeMillis(),
                                    mimeType = mime,
                                    category = FileCategoryClassifier.classify(validName, mime, isDirectory = false),
                                    isHidden = validName.startsWith(".")
                                )
                            )
                        }
                        is AppResult.Error -> rootRes
                    }
                }

                if (!parentDir.exists() || !parentDir.isDirectory) {
                    if (hasRoot) {
                        return@withContext when (val rootRes = rootRepo.createRootFile(parentDir.absolutePath, validName)) {
                            is AppResult.Success -> {
                                notifyPathsChanged(parentDir.absolutePath, target.absolutePath)
                                AppResult.Success(
                                    FileItem(
                                        id = target.absolutePath,
                                        path = target.absolutePath,
                                        name = validName,
                                        isDirectory = false,
                                        sizeBytes = 0L,
                                        lastModifiedMs = System.currentTimeMillis(),
                                        mimeType = mime,
                                        category = FileCategoryClassifier.classify(validName, mime, isDirectory = false),
                                        isHidden = validName.startsWith(".")
                                    )
                                )
                            }
                            is AppResult.Error -> rootRes
                        }
                    }
                    return@withContext AppResult.Error("Destination folder does not exist")
                }
                if (target.exists() || hasSiblingCollisionCaseInsensitive(parentDir, validName, null)) {
                    return@withContext AppResult.Error("That name is already used")
                }

                val created = runCatching {
                    Files.createFile(target.toPath())
                    true
                }.getOrElse { target.createNewFile() }

                if (!created || !target.exists()) {
                    if (hasRoot) {
                        return@withContext when (val rootRes = rootRepo.createRootFile(parentDir.absolutePath, validName)) {
                            is AppResult.Success -> {
                                notifyPathsChanged(parentDir.absolutePath, target.absolutePath)
                                AppResult.Success(
                                    FileItem(
                                        id = target.absolutePath,
                                        path = target.absolutePath,
                                        name = validName,
                                        isDirectory = false,
                                        sizeBytes = 0L,
                                        lastModifiedMs = System.currentTimeMillis(),
                                        mimeType = mime,
                                        category = FileCategoryClassifier.classify(validName, mime, isDirectory = false),
                                        isHidden = validName.startsWith(".")
                                    )
                                )
                            }
                            is AppResult.Error -> rootRes
                        }
                    }
                    return@withContext AppResult.Error("Permission denied creating file")
                }

                scanMediaPaths(target.absolutePath)
                notifyPathsChanged(parentDir.absolutePath, target.absolutePath)
                AppResult.Success(StoragePathsAndSafHelper.fileToFileItem(target))
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Exception) {
            AppResult.Error(t.message ?: "Could not create file", t)
        }
    }

    override suspend fun renameItem(
        item: FileItem,
        newName: String
    ): AppResult<FileItem> = withContext(dispatchers.io) {
        val validName = when (val v = StoragePathsAndSafHelper.validateEntryName(newName)) {
            is AppResult.Success -> v.data
            is AppResult.Error -> return@withContext v
        }
        if (validName == item.name) {
            return@withContext AppResult.Success(item)
        }

        try {
            if (item.path.startsWith("content://")) {
                if (item.parentPath.isNotBlank() &&
                    StoragePathsAndSafHelper.safChildExists(context, item.parentPath, validName, excludeUri = item.path)
                ) {
                    return@withContext AppResult.Error("That name is already used")
                }
                val sourceUri = Uri.parse(item.path)
                val renamedUri = DocumentsContract.renameDocument(
                    context.contentResolver,
                    sourceUri,
                    validName
                ) ?: return@withContext AppResult.Error("Could not rename item")

                val updatedItem = StoragePathsAndSafHelper.safDocumentToFileItem(
                    context = context,
                    docUri = renamedUri,
                    parentSafUri = item.parentPath,
                    fallbackName = validName,
                    isDirectory = item.isDirectory
                )
                recentHistoryDao.remapPath(item.path, updatedItem.path, validName)
                notifyPathsChanged(item.parentPath, item.path, updatedItem.path)
                AppResult.Success(updatedItem)
            } else {
                val source = File(item.path)
                val parent = source.parentFile
                    ?: return@withContext AppResult.Error("Cannot rename storage root")
                val target = File(parent, validName)
                val isRestricted = StoragePathsAndSafHelper.isRestrictedAndroidSubtree(item.path) ||
                    StoragePathsAndSafHelper.isRestrictedAndroidSubtree(parent.absolutePath)
                val rootRepo = rootRepositoryProvider.get()
                val hasRoot = rootRepo.isRootAvailable.value || Shell.getCachedShell()?.isRoot == true

                if (isRestricted && hasRoot) {
                    return@withContext when (val rootRes = rootRepo.renameRootPath(item.path, validName)) {
                        is AppResult.Success -> {
                            recentHistoryDao.remapPath(source.absolutePath, target.absolutePath, validName)
                            notifyPathsChanged(parent.absolutePath, source.absolutePath, target.absolutePath)
                            AppResult.Success(item.copy(id = target.absolutePath, path = target.absolutePath, name = validName))
                        }
                        is AppResult.Error -> rootRes
                    }
                }

                if (!source.exists()) {
                    if (hasRoot) {
                        return@withContext when (val rootRes = rootRepo.renameRootPath(item.path, validName)) {
                            is AppResult.Success -> {
                                recentHistoryDao.remapPath(source.absolutePath, target.absolutePath, validName)
                                notifyPathsChanged(parent.absolutePath, source.absolutePath, target.absolutePath)
                                AppResult.Success(item.copy(id = target.absolutePath, path = target.absolutePath, name = validName))
                            }
                            is AppResult.Error -> rootRes
                        }
                    }
                    return@withContext AppResult.Error("Item no longer exists")
                }

                val isCaseOnlyChange = validName.equals(item.name, ignoreCase = true)
                if (!isCaseOnlyChange && hasSiblingCollisionCaseInsensitive(parent, validName, source.name)) {
                    return@withContext AppResult.Error("That name is already used")
                }

                if (!isCaseOnlyChange && target.exists()) {
                    return@withContext AppResult.Error("That name is already used")
                }

                val movedOk = if (isCaseOnlyChange) {
                    val temp = File(parent, ".rename_${System.nanoTime()}_$validName")
                    val step1 = moveFileCompat(source, temp)
                    if (step1) {
                        val step2 = moveFileCompat(temp, target)
                        if (!step2 && temp.exists()) {
                            moveFileCompat(temp, source)
                        }
                        step2
                    } else {
                        false
                    }
                } else {
                    moveFileCompat(source, target)
                }

                if (!movedOk || !target.exists()) {
                    if (hasRoot) {
                        return@withContext when (val rootRes = rootRepo.renameRootPath(item.path, validName)) {
                            is AppResult.Success -> {
                                recentHistoryDao.remapPath(source.absolutePath, target.absolutePath, validName)
                                notifyPathsChanged(parent.absolutePath, source.absolutePath, target.absolutePath)
                                AppResult.Success(item.copy(id = target.absolutePath, path = target.absolutePath, name = validName))
                            }
                            is AppResult.Error -> rootRes
                        }
                    }
                    return@withContext AppResult.Error("Could not rename item")
                }

                recentHistoryDao.remapPath(source.absolutePath, target.absolutePath, validName)
                scanMediaPaths(source.absolutePath, target.absolutePath)
                notifyPathsChanged(parent.absolutePath, source.absolutePath, target.absolutePath)
                AppResult.Success(StoragePathsAndSafHelper.fileToFileItem(target))
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Exception) {
            AppResult.Error(t.message ?: "Could not rename item", t)
        }
    }

    override suspend fun getFileDetails(item: FileItem): AppResult<FileDetails> {
        val isRestricted = StoragePathsAndSafHelper.isRestrictedAndroidSubtree(item.path)
        val rootRepo = rootRepositoryProvider.get()
        val hasRoot = rootRepo.isRootAvailable.value || Shell.getCachedShell()?.isRoot == true
        if (isRestricted && hasRoot) {
            val rootRes = rootRepo.getRootStatDetails(item.path)
            if (rootRes is AppResult.Success) return rootRes
        }
        return FileDetailsInspector.inspectDetails(context, item, dispatchers)
    }

    override fun computeHashesWithProgress(
        item: FileItem,
        onProgress: (Float) -> Unit
    ): Flow<AppResult<FileHashes>> =
        FileDetailsInspector.computeHashesWithProgress(context, item, dispatchers, onProgress)

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    private fun <T> coalescedEventsFlow(
        debounceMs: Long,
        producer: suspend () -> T
    ): Flow<T> = channelFlow {
        ensureContentObserverRegistered()
        val trigger = Channel<Unit>(Channel.CONFLATED)
        val eventsJob = launch {
            _fileSystemEvents.collect { trigger.trySend(Unit) }
        }
        try {
            send(producer())
            for (unit in trigger) {
                delay(debounceMs)
                while (trigger.tryReceive().isSuccess) {
                    // Drain rapid consecutive notifications
                }
                send(producer())
            }
        } finally {
            eventsJob.cancel()
        }
    }

    private fun startLocalDirectoryObserver(path: String, onEvent: () -> Unit): FileObserver? {
        if (path.startsWith("content://")) return null
        val dir = File(path)
        if (!dir.exists() || !dir.isDirectory) return null

        val mask = FileObserver.CREATE or
            FileObserver.DELETE or
            FileObserver.MOVED_FROM or
            FileObserver.MOVED_TO or
            FileObserver.CLOSE_WRITE or
            FileObserver.ATTRIB or
            FileObserver.DELETE_SELF or
            FileObserver.MOVE_SELF

        val observer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            object : FileObserver(dir, mask) {
                override fun onEvent(event: Int, childPath: String?) {
                    if ((event and mask) != 0) {
                        onEvent()
                    }
                }
            }
        } else {
            @Suppress("DEPRECATION")
            object : FileObserver(dir.absolutePath, mask) {
                override fun onEvent(event: Int, childPath: String?) {
                    if ((event and mask) != 0) {
                        onEvent()
                    }
                }
            }
        }
        runCatching { observer.startWatching() }
        return observer
    }

    private suspend fun readDirectorySnapshot(path: String): AppResult<List<FileItem>> {
        if (path.startsWith("content://")) {
            return StoragePathsAndSafHelper.listSafDirectory(context, path)
        }

        val dir = File(path)
        val isRestricted = StoragePathsAndSafHelper.isRestrictedAndroidSubtree(dir.absolutePath)

        if (isRestricted) {
            val rootRepo = rootRepositoryProvider.get()
            if (rootRepo.isRootAvailable.value || Shell.getCachedShell()?.isRoot == true) {
                val rootRes = rootRepo.listRootDirectory(dir.absolutePath)
                if (rootRes is AppResult.Success) {
                    return rootRes
                }
            }
            return AppResult.Error(
                "Android restricts direct access to ${dir.name}. Grant folder permission via SAF if supported, or enable Root access."
            )
        }

        if (!dir.exists() || !dir.isDirectory) {
            val rootRepo = rootRepositoryProvider.get()
            if (rootRepo.isRootAvailable.value || Shell.getCachedShell()?.isRoot == true) {
                val rootRes = rootRepo.listRootDirectory(path)
                if (rootRes is AppResult.Success) {
                    return rootRes
                }
            }
            if (!dir.exists()) {
                return AppResult.Error("Folder not found")
            }
            return AppResult.Error("Path is not a folder")
        }

        val primaryRoot = StoragePathsAndSafHelper.primaryRootPath()
        val hasAllFiles = PermissionHelper.hasAllFilesAccess(context)

        val directResult = runCatching {
            StoragePathsAndSafHelper.listDirectFileSystemEntries(dir, primaryRoot)
        }

        if (directResult.isSuccess) {
            val items = directResult.getOrThrow()
            if (hasAllFiles) {
                return AppResult.Success(items)
            }
            // In scoped-storage fallback mode, merge MediaStore files located directly inside `dir`
            val mergedByPath = LinkedHashMap<String, FileItem>(items.size)
            for (item in items) {
                mergedByPath[item.path] = item
            }
            for (mediaItem in queryMediaStoreDirectChildren(dir.absolutePath, primaryRoot)) {
                if (!mergedByPath.containsKey(mediaItem.path)) {
                    mergedByPath[mediaItem.path] = mediaItem
                }
            }
            return AppResult.Success(mergedByPath.values.toList())
        }

        // Direct NIO listing failed (e.g. Android 11+ scoped storage restriction or root/protected directory)
        val rootRepo = rootRepositoryProvider.get()
        if (rootRepo.isRootAvailable.value || Shell.getCachedShell()?.isRoot == true) {
            val rootRes = rootRepo.listRootDirectory(dir.absolutePath)
            if (rootRes is AppResult.Success) {
                return rootRes
            }
        }

        if (!hasAllFiles && dir.absolutePath.startsWith(primaryRoot)) {
            val fallbackItems = queryMediaStoreDirectChildren(dir.absolutePath, primaryRoot)
            return AppResult.Success(fallbackItems)
        }

        val err = directResult.exceptionOrNull()
        return AppResult.Error(err?.message ?: "Unable to read folder ${dir.name}", err)
    }

    @Suppress("DEPRECATION")
    private fun queryMediaStoreDirectChildren(dirPath: String, primaryRoot: String): List<FileItem> {
        val normalizedDir = dirPath.trimEnd('/')
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MIME_TYPE
        )
        val selection = "${MediaStore.Files.FileColumns.DATA} LIKE ? AND ${MediaStore.Files.FileColumns.DATA} NOT LIKE ?"
        val selectionArgs = arrayOf("$normalizedDir/%", "$normalizedDir/%/%")
        val results = ArrayList<FileItem>()

        runCatching {
            context.contentResolver.query(uri, projection, selection, selectionArgs, null)?.use { c ->
                val idIdx = c.getColumnIndex(MediaStore.Files.FileColumns._ID)
                val nameIdx = c.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val dataIdx = c.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val sizeIdx = c.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val modIdx = c.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val mimeIdx = c.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)

                while (c.moveToNext()) {
                    val id = if (idIdx >= 0) c.getLong(idIdx) else -1L
                    val dataPath = if (dataIdx >= 0 && !c.isNull(dataIdx)) c.getString(dataIdx) else null
                    if (dataPath.isNullOrBlank() || StoragePathsAndSafHelper.isTrashPath(dataPath)) continue
                    val fileObj = File(dataPath)
                    val parent = fileObj.parent?.trimEnd('/') ?: continue
                    if (parent != normalizedDir) continue

                    val name = (if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else null)
                        ?: fileObj.name
                    if (name == TRASH_DIR_NAME) continue
                    val rawMime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else null
                    val isDir = rawMime == DocumentsContract.Document.MIME_TYPE_DIR || fileObj.isDirectory
                    val size = if (!isDir && sizeIdx >= 0 && !c.isNull(sizeIdx)) {
                        c.getLong(sizeIdx).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    val modRaw = if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx) else 0L
                    val modifiedMs = normalizeMediaTimestamp(modRaw)
                    val contentUri = if (id >= 0L) ContentUris.withAppendedId(uri, id).toString() else null
                    val resolvedMime = rawMime ?: FileCategoryClassifier.mimeTypeForName(name, isDir)

                    results.add(
                        FileItem(
                            id = dataPath,
                            name = name,
                            path = dataPath,
                            uriString = contentUri,
                            parentPath = normalizedDir,
                            parentDisplayName = StoragePathsAndSafHelper.parentDisplayNameFor(normalizedDir, primaryRoot),
                            isDirectory = isDir,
                            sizeBytes = size,
                            lastModifiedMs = modifiedMs,
                            mimeType = resolvedMime,
                            category = FileCategoryClassifier.classify(name, resolvedMime, isDir),
                            childCount = null,
                            isHidden = name.startsWith("."),
                            volumeId = StoragePathsAndSafHelper.resolveVolumeId(dataPath, primaryRoot)
                        )
                    )
                }
            }
        }
        return results
    }

    private suspend fun readCategoryFilesSnapshot(category: FileCategory): AppResult<List<FileItem>> {
        return try {
            val hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
            val primaryRoot = StoragePathsAndSafHelper.primaryRootPath()

            val items: List<FileItem> = when (category) {
                FileCategory.IMAGES -> queryMediaCollectionWithFallback(
                    collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    category = FileCategory.IMAGES,
                    hasAllFiles = hasAllFiles,
                    primaryRoot = primaryRoot
                )
                FileCategory.VIDEOS -> queryMediaCollectionWithFallback(
                    collectionUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    category = FileCategory.VIDEOS,
                    hasAllFiles = hasAllFiles,
                    primaryRoot = primaryRoot
                )
                FileCategory.AUDIO -> queryMediaCollectionWithFallback(
                    collectionUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    category = FileCategory.AUDIO,
                    hasAllFiles = hasAllFiles,
                    primaryRoot = primaryRoot
                )
                FileCategory.DOWNLOADS -> {
                    if (hasAllFiles) {
                        val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        val list = ArrayList<FileItem>()
                        if (dlDir.exists() && dlDir.isDirectory) {
                            walkLocalFiles(dlDir) { file ->
                                list.add(
                                    StoragePathsAndSafHelper.fileToFileItem(
                                        file = file,
                                        primaryRoot = primaryRoot,
                                        computeChildCount = false
                                    )
                                )
                            }
                        }
                        list
                    } else {
                        queryDownloadsFromMediaStore(primaryRoot)
                    }
                }
                FileCategory.DOCUMENTS,
                FileCategory.ARCHIVES,
                FileCategory.APPS,
                FileCategory.TEXT,
                FileCategory.OTHER -> {
                    if (hasAllFiles) {
                        val list = ArrayList<FileItem>()
                        for (rootDir in mountedReadableLocalRoots()) {
                            walkLocalFiles(rootDir) { file ->
                                val classified = FileCategoryClassifier.classify(file.name, null, false)
                                val matches = classified == category
                                if (matches) {
                                    list.add(
                                        StoragePathsAndSafHelper.fileToFileItem(
                                            file = file,
                                            primaryRoot = primaryRoot,
                                            computeChildCount = false
                                        )
                                    )
                                }
                            }
                        }
                        list
                    } else {
                        queryClassifiedMediaStoreFiles(category, primaryRoot)
                    }
                }
            }

            AppResult.Success(items)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Error(t.message ?: "Unable to load ${category.displayName}", t)
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun queryMediaCollectionWithFallback(
        collectionUri: Uri,
        category: FileCategory,
        hasAllFiles: Boolean,
        primaryRoot: String
    ): List<FileItem> {
        val byPath = LinkedHashMap<String, FileItem>()
        val projection = buildMediaProjection()
        val selection = buildPendingTrashExclusionSelection()

        runCatching {
            context.contentResolver.query(
                collectionUri,
                projection,
                selection,
                null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val idIdx = c.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val dataIdx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val mimeIdx = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val relIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                } else {
                    -1
                }

                while (c.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val id = if (idIdx >= 0) c.getLong(idIdx) else continue
                    val contentUri = ContentUris.withAppendedId(collectionUri, id).toString()
                    val rawData = if (dataIdx >= 0 && !c.isNull(dataIdx)) c.getString(dataIdx) else null
                    val rawName = if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else null
                    val relPath = if (relIdx >= 0 && !c.isNull(relIdx)) c.getString(relIdx) else null

                    val resolvedPath = when {
                        !rawData.isNullOrBlank() -> rawData
                        !relPath.isNullOrBlank() && !rawName.isNullOrBlank() ->
                            "${primaryRoot.trimEnd('/')}/${relPath.trim('/')}/$rawName"
                        else -> contentUri
                    }
                    if (StoragePathsAndSafHelper.isTrashPath(resolvedPath)) continue

                    if (hasAllFiles && resolvedPath.startsWith("/")) {
                        val f = File(resolvedPath)
                        if (!f.exists() || !f.isFile) continue
                    }

                    val name = rawName?.takeIf { it.isNotBlank() }
                        ?: resolvedPath.substringAfterLast('/')
                    if (name.isBlank() || name == TRASH_DIR_NAME) continue
                    if (StoragePathsAndSafHelper.isIgnoredCacheOrAttachment(resolvedPath, name)) continue

                    val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) {
                        c.getLong(sizeIdx).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    val modMs = normalizeMediaTimestamp(
                        if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx) else 0L
                    )
                    val mime = (if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else null)
                        ?: FileCategoryClassifier.mimeTypeForName(name, false)
                    val parentPath = if (resolvedPath.startsWith("/")) {
                        File(resolvedPath).parent ?: primaryRoot
                    } else {
                        primaryRoot
                    }

                    byPath[resolvedPath] = FileItem(
                        id = resolvedPath,
                        name = name,
                        path = resolvedPath,
                        uriString = contentUri,
                        parentPath = parentPath,
                        parentDisplayName = StoragePathsAndSafHelper.parentDisplayNameFor(parentPath, primaryRoot),
                        isDirectory = false,
                        sizeBytes = size,
                        lastModifiedMs = modMs,
                        mimeType = mime,
                        category = category,
                        childCount = null,
                        isHidden = name.startsWith("."),
                        volumeId = StoragePathsAndSafHelper.resolveVolumeId(resolvedPath, primaryRoot)
                    )
                }
            }
        }

        // Supplement with standard media directories when All Files Access is granted so newly
        // pushed/created files appear immediately even before MediaScanner indexes them.
        if (hasAllFiles) {
            for (dirType in STANDARD_MEDIA_DIRS) {
                val dir = Environment.getExternalStoragePublicDirectory(dirType)
                if (!dir.exists() || !dir.isDirectory) continue
                walkLocalFiles(dir) { file ->
                    val abs = file.absolutePath
                    if (!byPath.containsKey(abs)) {
                        val classified = FileCategoryClassifier.classify(file.name, null, false)
                        if (classified == category) {
                            byPath[abs] = StoragePathsAndSafHelper.fileToFileItem(
                                file = file,
                                primaryRoot = primaryRoot,
                                computeChildCount = false
                            )
                        }
                    }
                }
            }
        }

        return byPath.values.toList()
    }

    @Suppress("DEPRECATION")
    private suspend fun queryDownloadsFromMediaStore(primaryRoot: String): List<FileItem> {
        val list = ArrayList<FileItem>()
        val collectionUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val projection = buildMediaProjection()
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            buildPendingTrashExclusionSelection()
        } else {
            "${MediaStore.Files.FileColumns.DATA} LIKE ?"
        }
        val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            null
        } else {
            arrayOf("%/Download/%")
        }

        runCatching {
            context.contentResolver.query(
                collectionUri,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val idIdx = c.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val dataIdx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val mimeIdx = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)

                while (c.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val id = if (idIdx >= 0) c.getLong(idIdx) else continue
                    val contentUri = ContentUris.withAppendedId(collectionUri, id).toString()
                    val rawData = if (dataIdx >= 0 && !c.isNull(dataIdx)) c.getString(dataIdx) else null
                    val rawName = if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else null
                    val resolvedPath = rawData?.takeIf { it.isNotBlank() } ?: contentUri
                    if (StoragePathsAndSafHelper.isTrashPath(resolvedPath)) continue
                    val rawMime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else null
                    if (rawMime == DocumentsContract.Document.MIME_TYPE_DIR) continue

                    val name = rawName?.takeIf { it.isNotBlank() }
                        ?: resolvedPath.substringAfterLast('/')
                    if (name.isBlank() || name == TRASH_DIR_NAME) continue
                    if (StoragePathsAndSafHelper.isIgnoredCacheOrAttachment(resolvedPath, name)) continue
                    val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                    val modMs = normalizeMediaTimestamp(if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx) else 0L)
                    val mime = rawMime ?: FileCategoryClassifier.mimeTypeForName(name, false)
                    val parentPath = if (resolvedPath.startsWith("/")) {
                        File(resolvedPath).parent ?: "$primaryRoot/Download"
                    } else {
                        "$primaryRoot/Download"
                    }

                    list.add(
                        FileItem(
                            id = resolvedPath,
                            name = name,
                            path = resolvedPath,
                            uriString = contentUri,
                            parentPath = parentPath,
                            parentDisplayName = StoragePathsAndSafHelper.parentDisplayNameFor(parentPath, primaryRoot),
                            isDirectory = false,
                            sizeBytes = size,
                            lastModifiedMs = modMs,
                            mimeType = mime,
                            category = FileCategoryClassifier.classify(name, mime, false),
                            childCount = null,
                            isHidden = name.startsWith("."),
                            volumeId = StoragePathsAndSafHelper.resolveVolumeId(resolvedPath, primaryRoot)
                        )
                    )
                }
            }
        }
        return list
    }

    @Suppress("DEPRECATION")
    private suspend fun queryClassifiedMediaStoreFiles(
        targetCategory: FileCategory,
        primaryRoot: String
    ): List<FileItem> {
        val list = ArrayList<FileItem>()
        val collectionUri = MediaStore.Files.getContentUri("external")
        val projection = buildMediaProjection()
        val selection = buildPendingTrashExclusionSelection()

        runCatching {
            context.contentResolver.query(
                collectionUri,
                projection,
                selection,
                null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val idIdx = c.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val dataIdx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val mimeIdx = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)

                while (c.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val id = if (idIdx >= 0) c.getLong(idIdx) else continue
                    val rawData = if (dataIdx >= 0 && !c.isNull(dataIdx)) c.getString(dataIdx) else null
                    val rawName = if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else null
                    val rawMime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else null
                    if (rawMime == DocumentsContract.Document.MIME_TYPE_DIR) continue

                    val contentUri = ContentUris.withAppendedId(collectionUri, id).toString()
                    val resolvedPath = rawData?.takeIf { it.isNotBlank() } ?: contentUri
                    if (StoragePathsAndSafHelper.isTrashPath(resolvedPath)) continue
                    if (resolvedPath.startsWith("/") && File(resolvedPath).isDirectory) continue

                    val name = rawName?.takeIf { it.isNotBlank() }
                        ?: resolvedPath.substringAfterLast('/')
                    if (name.isBlank() || name == TRASH_DIR_NAME) continue
                    if (StoragePathsAndSafHelper.isIgnoredCacheOrAttachment(resolvedPath, name)) continue

                    val classified = FileCategoryClassifier.classify(name, rawMime, false)
                    val matches = classified == targetCategory
                    if (!matches) continue

                    val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                    val modMs = normalizeMediaTimestamp(if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx) else 0L)
                    val mime = rawMime ?: FileCategoryClassifier.mimeTypeForName(name, false)
                    val parentPath = if (resolvedPath.startsWith("/")) {
                        File(resolvedPath).parent ?: primaryRoot
                    } else {
                        primaryRoot
                    }

                    list.add(
                        FileItem(
                            id = resolvedPath,
                            name = name,
                            path = resolvedPath,
                            uriString = contentUri,
                            parentPath = parentPath,
                            parentDisplayName = StoragePathsAndSafHelper.parentDisplayNameFor(parentPath, primaryRoot),
                            isDirectory = false,
                            sizeBytes = size,
                            lastModifiedMs = modMs,
                            mimeType = mime,
                            category = classified,
                            childCount = null,
                            isHidden = name.startsWith("."),
                            volumeId = StoragePathsAndSafHelper.resolveVolumeId(resolvedPath, primaryRoot)
                        )
                    )
                }
            }
        }
        return list
    }

    private suspend fun computeCategoryCountsSnapshot(): Map<FileCategory, Int> {
        val hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
        val imagesCount = countMediaCollectionWithFallback(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            FileCategory.IMAGES,
            hasAllFiles
        )
        val videosCount = countMediaCollectionWithFallback(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            FileCategory.VIDEOS,
            hasAllFiles
        )
        val audioCount = countMediaCollectionWithFallback(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            FileCategory.AUDIO,
            hasAllFiles
        )

        val downloadsCount = if (hasAllFiles) {
            val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            var count = 0
            if (dlDir.exists() && dlDir.isDirectory) {
                walkLocalFiles(dlDir) { file ->
                    if (!file.name.startsWith(".")) count++
                }
            }
            count
        } else {
            queryDownloadsFromMediaStore(StoragePathsAndSafHelper.primaryRootPath())
                .count { !it.isHidden }
        }

        var documentsCount = 0
        var archivesCount = 0
        if (hasAllFiles) {
            for (rootDir in mountedReadableLocalRoots()) {
                walkLocalFiles(rootDir) { file ->
                    val name = file.name
                    if (!name.startsWith(".")) {
                        when (FileCategoryClassifier.classify(name, null, false)) {
                            FileCategory.DOCUMENTS -> documentsCount++
                            FileCategory.ARCHIVES -> archivesCount++
                            else -> Unit
                        }
                    }
                }
            }
        } else {
            documentsCount = queryClassifiedMediaStoreFiles(
                FileCategory.DOCUMENTS,
                StoragePathsAndSafHelper.primaryRootPath()
            ).count { !it.isHidden }
            archivesCount = queryClassifiedMediaStoreFiles(
                FileCategory.ARCHIVES,
                StoragePathsAndSafHelper.primaryRootPath()
            ).count { !it.isHidden }
        }

        val userAppsCount = runCatching {
            getInstalledApplicationsCompat(context.packageManager)
                .count { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
        }.getOrDefault(0)

        return mapOf(
            FileCategory.IMAGES to imagesCount,
            FileCategory.VIDEOS to videosCount,
            FileCategory.AUDIO to audioCount,
            FileCategory.DOCUMENTS to documentsCount,
            FileCategory.DOWNLOADS to downloadsCount,
            FileCategory.APPS to userAppsCount,
            FileCategory.ARCHIVES to archivesCount
        )
    }

    @Suppress("DEPRECATION")
    private suspend fun countMediaCollectionWithFallback(
        collectionUri: Uri,
        category: FileCategory,
        hasAllFiles: Boolean
    ): Int {
        val seenPaths = HashSet<String>()
        var nonPathCount = 0
        val projection = arrayOf(
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DISPLAY_NAME
        )
        val selection = buildPendingTrashExclusionSelection()

        runCatching {
            context.contentResolver.query(collectionUri, projection, selection, null, null)?.use { c ->
                val dataIdx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                while (c.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val dataPath = if (dataIdx >= 0 && !c.isNull(dataIdx)) c.getString(dataIdx) else null
                    val name = (if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else null)
                        ?: dataPath?.substringAfterLast('/')
                    if (!name.isNullOrBlank() && name.startsWith(".")) continue
                    if (!dataPath.isNullOrBlank()) {
                        if (StoragePathsAndSafHelper.isTrashPath(dataPath)) continue
                        if (hasAllFiles && !File(dataPath).exists()) continue
                        seenPaths.add(dataPath)
                    } else {
                        nonPathCount++
                    }
                }
            }
        }

        if (hasAllFiles) {
            for (dirType in STANDARD_MEDIA_DIRS) {
                val dir = Environment.getExternalStoragePublicDirectory(dirType)
                if (!dir.exists() || !dir.isDirectory) continue
                walkLocalFiles(dir) { file ->
                    if (!file.name.startsWith(".") && !seenPaths.contains(file.absolutePath)) {
                        if (FileCategoryClassifier.classify(file.name, null, false) == category) {
                            seenPaths.add(file.absolutePath)
                        }
                    }
                }
            }
        }

        return seenPaths.size + nonPathCount
    }

    private data class RankedFileCandidate(
        val item: FileItem,
        val effectiveTimeMs: Long
    )

    @Suppress("DEPRECATION")
    private suspend fun buildRecentFilesSnapshot(
        historyRows: List<RecentHistoryEntity>,
        limit: Int
    ): List<FileItem> {
        if (limit <= 0) return emptyList()
        val primaryRoot = StoragePathsAndSafHelper.primaryRootPath()
        val hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
        val vaultPrefix = context.filesDir.absolutePath

        val deduped = LinkedHashMap<String, RankedFileCandidate>()

        fun mergeCandidate(item: FileItem, effectiveTimeMs: Long) {
            if (item.isVaultItem || item.vaultId != null || item.isDirectory) return
            if (StoragePathsAndSafHelper.isTrashPath(item.path)) return
            if (item.path.startsWith(vaultPrefix)) return
            if (StoragePathsAndSafHelper.isRestrictedAndroidSubtree(item.path)) return
            if (StoragePathsAndSafHelper.isIgnoredCacheOrAttachment(item.path, item.name)) return

            val key = canonicalKey(item.path)
            val existing = deduped[key]
            if (existing == null) {
                deduped[key] = RankedFileCandidate(item, effectiveTimeMs)
            } else {
                val bestTime = maxOf(existing.effectiveTimeMs, effectiveTimeMs)
                val mergedItem = if (existing.item.uriString == null && item.uriString != null) {
                    existing.item.copy(uriString = item.uriString)
                } else {
                    existing.item
                }
                deduped[key] = RankedFileCandidate(mergedItem, bestTime)
            }
        }

        // 1. Opened history from Room
        for (row in historyRows) {
            currentCoroutineContext().ensureActive()
            if (StoragePathsAndSafHelper.isTrashPath(row.path) ||
                row.path.startsWith(vaultPrefix) ||
                StoragePathsAndSafHelper.isIgnoredCacheOrAttachment(row.path, row.name)
            ) {
                continue
            }
            if (row.path.startsWith("content://")) {
                val uri = Uri.parse(row.path)
                val exists = runCatching {
                    context.contentResolver.query(
                        uri,
                        arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                        null,
                        null,
                        null
                    )?.use { it.moveToFirst() } == true
                }.getOrDefault(false)
                if (!exists) continue
                val cat = runCatching { FileCategory.valueOf(row.categoryName) }
                    .getOrElse { FileCategoryClassifier.classify(row.name, row.mimeType, false) }
                val item = FileItem(
                    id = row.path,
                    name = row.name,
                    path = row.path,
                    uriString = row.path,
                    parentPath = "",
                    parentDisplayName = row.parentLabel,
                    isDirectory = false,
                    sizeBytes = row.sizeBytes,
                    lastModifiedMs = row.openedAtMs,
                    mimeType = row.mimeType,
                    category = cat,
                    isHidden = row.name.startsWith(".")
                )
                mergeCandidate(item, item.lastModifiedMs)
            } else {
                val f = File(row.path)
                if (!f.exists() || !f.isFile) continue
                val item = StoragePathsAndSafHelper.fileToFileItem(
                    file = f,
                    primaryRoot = primaryRoot,
                    computeChildCount = false
                )
                mergeCandidate(item, item.lastModifiedMs)
            }
        }

        // 2. Recently added and modified files from MediaStore
        val collectionUri = MediaStore.Files.getContentUri("external")
        val projection = buildMediaProjection()
        val selection = buildPendingTrashExclusionSelection()
        val maxScan = (limit * 4).coerceAtLeast(80)

        runCatching {
            context.contentResolver.query(
                collectionUri,
                projection,
                selection,
                null,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC, ${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val idIdx = c.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val dataIdx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val mimeIdx = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)

                var collected = 0
                while (c.moveToNext() && collected < maxScan) {
                    currentCoroutineContext().ensureActive()
                    val id = if (idIdx >= 0) c.getLong(idIdx) else continue
                    val rawMime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else null
                    if (rawMime == DocumentsContract.Document.MIME_TYPE_DIR) continue

                    val rawData = if (dataIdx >= 0 && !c.isNull(dataIdx)) c.getString(dataIdx) else null
                    val rawName = if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else null
                    val contentUri = ContentUris.withAppendedId(collectionUri, id).toString()
                    val resolvedPath = rawData?.takeIf { it.isNotBlank() } ?: contentUri

                    val name = rawName?.takeIf { it.isNotBlank() }
                        ?: resolvedPath.substringAfterLast('/')
                    if (name.isBlank() || name == TRASH_DIR_NAME) continue
                    if (StoragePathsAndSafHelper.isIgnoredCacheOrAttachment(resolvedPath, name)) continue

                    if (StoragePathsAndSafHelper.isTrashPath(resolvedPath)) continue
                    if (StoragePathsAndSafHelper.isRestrictedAndroidSubtree(resolvedPath)) continue
                    if (StoragePathsAndSafHelper.isIgnoredCacheOrAttachment(resolvedPath, name)) continue

                    if (resolvedPath.startsWith("/")) {
                        val f = File(resolvedPath)
                        if (hasAllFiles && (!f.exists() || !f.isFile)) continue
                        if (f.exists() && f.isDirectory) continue
                    }

                    // Skip zero-byte MediaStore folder placeholders (rows with null mime and 0 size that are folders)
                    val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                    if (rawMime == null && size == 0L && !name.contains('.')) continue

                    val modMs = normalizeMediaTimestamp(if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx) else 0L)
                    val mime = rawMime ?: FileCategoryClassifier.mimeTypeForName(name, false)
                    val parentPath = if (resolvedPath.startsWith("/")) {
                        File(resolvedPath).parent ?: primaryRoot
                    } else {
                        primaryRoot
                    }

                    val item = FileItem(
                        id = resolvedPath,
                        name = name,
                        path = resolvedPath,
                        uriString = contentUri,
                        parentPath = parentPath,
                        parentDisplayName = StoragePathsAndSafHelper.parentDisplayNameFor(parentPath, primaryRoot),
                        isDirectory = false,
                        sizeBytes = size,
                        lastModifiedMs = modMs,
                        mimeType = mime,
                        category = FileCategoryClassifier.classify(name, mime, false),
                        childCount = null,
                        isHidden = name.startsWith("."),
                        volumeId = StoragePathsAndSafHelper.resolveVolumeId(resolvedPath, primaryRoot)
                    )
                    mergeCandidate(item, modMs)
                    collected++
                }
            }
        }

        // 3. Also check Download directory directly when All Files Access is granted
        if (hasAllFiles) {
            val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (dlDir.exists() && dlDir.isDirectory) {
                val dlFiles = ArrayList<File>()
                walkLocalFiles(dlDir) { f -> dlFiles.add(f) }
                dlFiles.sortByDescending { it.lastModified() }
                for (f in dlFiles.take(limit * 2)) {
                    if (StoragePathsAndSafHelper.isIgnoredCacheOrAttachment(f.absolutePath, f.name)) continue
                    val item = StoragePathsAndSafHelper.fileToFileItem(
                        file = f,
                        primaryRoot = primaryRoot,
                        computeChildCount = false
                    )
                    mergeCandidate(item, item.lastModifiedMs)
                }
            }
        }

        return deduped.values
            .sortedByDescending { it.effectiveTimeMs }
            .take(limit)
            .map { it.item }
    }

    @Suppress("DEPRECATION")
    private fun sumMediaStoreBytes(collectionUri: Uri): Long {
        var total = 0L
        val projection = arrayOf(
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATA
        )
        val selection = buildPendingTrashExclusionSelection()
        runCatching {
            context.contentResolver.query(collectionUri, projection, selection, null, null)?.use { c ->
                val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val dataIdx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                while (c.moveToNext()) {
                    val path = if (dataIdx >= 0 && !c.isNull(dataIdx)) c.getString(dataIdx) else null
                    if (path != null && StoragePathsAndSafHelper.isTrashPath(path)) continue
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) {
                        total += c.getLong(sizeIdx).coerceAtLeast(0L)
                    }
                }
            }
        }
        return total
    }

    @Suppress("DEPRECATION")
    private fun scanMediaStoreFilesForDocsAndCleanable(): Triple<Long, Int, Long> {
        var docsBytes = 0L
        var cleanCount = 0
        var cleanBytes = 0L
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATA
        )
        val selection = buildPendingTrashExclusionSelection()
        runCatching {
            context.contentResolver.query(uri, projection, selection, null, null)?.use { c ->
                val nameIdx = c.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val mimeIdx = c.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                val sizeIdx = c.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val dataIdx = c.getColumnIndex(MediaStore.Files.FileColumns.DATA)

                while (c.moveToNext()) {
                    val path = if (dataIdx >= 0 && !c.isNull(dataIdx)) c.getString(dataIdx) else null
                    if (path != null && StoragePathsAndSafHelper.isTrashPath(path)) continue
                    val rawMime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else null
                    if (rawMime == DocumentsContract.Document.MIME_TYPE_DIR) continue

                    val name = (if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else null)
                        ?: path?.substringAfterLast('/') ?: continue
                    val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx).coerceAtLeast(0L) else 0L

                    when (FileCategoryClassifier.classify(name, rawMime, false)) {
                        FileCategory.DOCUMENTS, FileCategory.TEXT, FileCategory.ARCHIVES -> {
                            docsBytes += size
                        }
                        else -> Unit
                    }

                    val inDownload = path?.contains("/Download/", ignoreCase = true) == true
                    val ext = FileCategoryClassifier.extensionOf(name)
                    if (size >= LARGE_FILE_THRESHOLD_BYTES || (inDownload && ext in QUICK_JUNK_EXTENSIONS)) {
                        cleanCount++
                        cleanBytes += size
                    }
                }
            }
        }
        return Triple(docsBytes, cleanCount, cleanBytes)
    }

    private fun computeInstalledAppsBytes(): Long {
        val pm = context.packageManager
        val apps = runCatching { getInstalledApplicationsCompat(pm) }.getOrDefault(emptyList())
        if (apps.isEmpty()) return 0L

        val hasUsageStats = PermissionHelper.hasUsageStatsPermission(context)
        val statsManager = context.getSystemService(StorageStatsManager::class.java)

        if (hasUsageStats && statsManager != null) {
            val seenUidKeys = HashSet<String>()
            var sum = 0L
            for (app in apps) {
                val uuid = app.storageUuid
                val uidKey = "${uuid}:${app.uid}"
                if (!seenUidKeys.add(uidKey)) continue
                val uidBytes = runCatching {
                    val st = statsManager.queryStatsForUid(uuid, app.uid)
                    (st.appBytes + st.dataBytes).coerceAtLeast(0L)
                }.getOrElse {
                    apkLengthsForApp(app)
                }
                sum += uidBytes
            }
            return sum
        }

        // Fallback when Usage Access is not granted: sum APK sizes on /data/app (user + updated system apps)
        var fallbackSum = 0L
        for (app in apps) {
            val isSystemOnly = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            if (!isSystemOnly) {
                fallbackSum += apkLengthsForApp(app)
            }
        }
        return fallbackSum
    }

    private fun apkLengthsForApp(app: ApplicationInfo): Long {
        var bytes = 0L
        app.sourceDir?.let { src ->
            bytes += runCatching { File(src).length() }.getOrDefault(0L).coerceAtLeast(0L)
        }
        app.splitSourceDirs?.forEach { split ->
            bytes += runCatching { File(split).length() }.getOrDefault(0L).coerceAtLeast(0L)
        }
        return bytes
    }

    private fun getInstalledApplicationsCompat(pm: PackageManager): List<ApplicationInfo> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }
    }

    private fun mountedReadableLocalRoots(): List<File> {
        val roots = LinkedHashSet<String>()
        val primary = StoragePathsAndSafHelper.primaryRootPath()
        roots.add(primary)
        for (vol in StoragePathsAndSafHelper.enumerateVolumes(context)) {
            val rp = vol.rootPath
            if (vol.isMounted && !rp.isNullOrBlank()) {
                roots.add(rp)
            }
        }
        return roots.map { File(it) }.filter { it.exists() && it.isDirectory }
    }

    private suspend inline fun walkLocalFiles(rootDir: File, crossinline onFile: (File) -> Unit) {
        val stack = ArrayDeque<File>()
        stack.add(rootDir)
        while (stack.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val dir = stack.removeLast()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                val name = child.name
                if (name == TRASH_DIR_NAME) continue
                val abs = child.absolutePath
                if (StoragePathsAndSafHelper.isRestrictedAndroidSubtree(abs)) continue
                if (StoragePathsAndSafHelper.isIgnoredCacheOrAttachment(abs, name)) continue
                if (child.isDirectory) {
                    val isSymlink = runCatching { Files.isSymbolicLink(child.toPath()) }.getOrDefault(false)
                    if (!isSymlink) {
                        stack.add(child)
                    }
                } else if (child.isFile) {
                    onFile(child)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun buildMediaProjection(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.RELATIVE_PATH
            )
        } else {
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.MIME_TYPE
            )
        }
    }

    private fun buildPendingTrashExclusionSelection(): String? {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                "${MediaStore.MediaColumns.IS_PENDING} = 0 AND ${MediaStore.MediaColumns.IS_TRASHED} = 0"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                "${MediaStore.MediaColumns.IS_PENDING} = 0"
            else -> null
        }
    }

    private fun normalizeMediaTimestamp(rawValue: Long): Long {
        if (rawValue <= 0L) return 0L
        return if (rawValue > 1_000_000_000_000L) rawValue else rawValue * 1000L
    }

    private fun canonicalKey(path: String): String {
        if (path.startsWith("content://")) return path
        return runCatching { File(path).canonicalPath }.getOrElse {
            File(path).absolutePath.lowercase(Locale.ROOT)
        }
    }

    private fun hasSiblingCollisionCaseInsensitive(
        parentDir: File,
        candidateName: String,
        excludeExactName: String?
    ): Boolean {
        val names = runCatching { parentDir.list() }.getOrNull() ?: return false
        return names.any { sibling ->
            sibling != excludeExactName && sibling.equals(candidateName, ignoreCase = true)
        }
    }

    private fun moveFileCompat(source: File, target: File): Boolean {
        return runCatching {
            Files.move(source.toPath(), target.toPath())
            true
        }.getOrElse {
            source.renameTo(target)
        }
    }

    private fun scanMediaPaths(vararg paths: String) {
        if (paths.isEmpty()) return
        runCatching {
            MediaScannerConnection.scanFile(context, paths, null, null)
        }
    }
}
