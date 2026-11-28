package com.example.files.service

import android.content.Context
import android.content.Intent
import android.os.Environment
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.core.content.ContextCompat
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.data.archive.ArchiveEngine
import com.example.files.data.db.FileIndexDao
import com.example.files.data.db.FileIndexEntity
import com.example.files.data.db.RecentHistoryDao
import com.example.files.data.repository.ConflictNameResolver
import com.example.files.domain.model.ArchiveFormat
import com.example.files.domain.model.ClipboardMode
import com.example.files.domain.model.ClipboardPayload
import com.example.files.domain.model.ConflictAction
import com.example.files.domain.model.ConflictDecision
import com.example.files.domain.model.ConflictRequest
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.FileOperationProgress
import com.example.files.domain.model.FileOperationType
import com.example.files.domain.model.UndoToken
import com.example.files.domain.repository.FavoritesRepository
import com.example.files.domain.repository.FileOperationManager
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.TrashRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileOperationManagerImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trashRepository: TrashRepository,
    private val favoritesRepository: FavoritesRepository,
    private val storageRepository: StorageRepository,
    private val archiveEngine: ArchiveEngine,
    private val fileIndexDao: FileIndexDao,
    private val recentHistoryDao: RecentHistoryDao,
    private val dispatchers: DispatcherProvider
) : FileOperationManager {

    private sealed interface QueuedOperation {
        val opId: String

        data class CopyOrMove(
            override val opId: String,
            val items: List<FileItem>,
            val destinationDirPath: String,
            val isMove: Boolean
        ) : QueuedOperation

        data class Trash(
            override val opId: String,
            val items: List<FileItem>
        ) : QueuedOperation

        data class PermanentDelete(
            override val opId: String,
            val items: List<FileItem>
        ) : QueuedOperation

        data class Compress(
            override val opId: String,
            val items: List<FileItem>,
            val destinationDirPath: String,
            val archiveBaseName: String,
            val format: ArchiveFormat,
            val password: String?
        ) : QueuedOperation

        data class Extract(
            override val opId: String,
            val archiveItem: FileItem,
            val destinationDirPath: String,
            val selectedEntryPaths: Set<String>?,
            val password: String?
        ) : QueuedOperation
    }

    private class OperationAbortException : CancellationException("File operation cancelled by user")

    private data class SubtreeScanStats(
        val totalBytes: Long,
        val totalItems: Int
    )

    private val managerScope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val queue = ConcurrentLinkedQueue<QueuedOperation>()
    private val runnerMutex = Mutex()

    private val _activeOperation = MutableStateFlow<FileOperationProgress?>(null)
    override val activeOperation: StateFlow<FileOperationProgress?> = _activeOperation.asStateFlow()

    private val _clipboard = MutableStateFlow<ClipboardPayload?>(null)
    override val clipboard: StateFlow<ClipboardPayload?> = _clipboard.asStateFlow()

    private val _operationCompletedEvents = MutableSharedFlow<FileOperationProgress>(extraBufferCapacity = 16)
    override val operationCompletedEvents: Flow<FileOperationProgress> = _operationCompletedEvents.asSharedFlow()

    private val pausedFlow = MutableStateFlow(false)
    private val cancelRequested = AtomicBoolean(false)

    @Volatile
    private var pendingConflictDeferred: CompletableDeferred<ConflictDecision>? = null

    @Volatile
    private var stickyConflictAction: ConflictAction? = null

    override fun setClipboard(mode: ClipboardMode, items: List<FileItem>) {
        if (items.isEmpty()) {
            _clipboard.value = null
        } else {
            _clipboard.value = ClipboardPayload(mode = mode, items = items.toList())
        }
    }

    override fun clearClipboard() {
        _clipboard.value = null
    }

    override fun enqueueCopyOrMove(
        items: List<FileItem>,
        destinationDirPath: String,
        isMove: Boolean
    ) {
        if (items.isEmpty()) return
        if (isMove && _clipboard.value?.mode == ClipboardMode.CUT) {
            _clipboard.value = null
        }
        enqueueInternal(
            QueuedOperation.CopyOrMove(
                opId = UUID.randomUUID().toString(),
                items = items.toList(),
                destinationDirPath = destinationDirPath,
                isMove = isMove
            )
        )
    }

    override fun enqueueTrash(items: List<FileItem>) {
        if (items.isEmpty()) return
        enqueueInternal(
            QueuedOperation.Trash(
                opId = UUID.randomUUID().toString(),
                items = items.toList()
            )
        )
    }

    override fun enqueuePermanentDelete(items: List<FileItem>) {
        if (items.isEmpty()) return
        enqueueInternal(
            QueuedOperation.PermanentDelete(
                opId = UUID.randomUUID().toString(),
                items = items.toList()
            )
        )
    }

    override fun enqueueCompress(
        items: List<FileItem>,
        destinationDirPath: String,
        archiveBaseName: String,
        format: ArchiveFormat,
        password: String?
    ) {
        if (items.isEmpty()) return
        enqueueInternal(
            QueuedOperation.Compress(
                opId = UUID.randomUUID().toString(),
                items = items.toList(),
                destinationDirPath = destinationDirPath,
                archiveBaseName = archiveBaseName,
                format = format,
                password = password
            )
        )
    }

    override fun enqueueExtract(
        archiveItem: FileItem,
        destinationDirPath: String,
        selectedEntryPaths: Set<String>?,
        password: String?
    ) {
        enqueueInternal(
            QueuedOperation.Extract(
                opId = UUID.randomUUID().toString(),
                archiveItem = archiveItem,
                destinationDirPath = destinationDirPath,
                selectedEntryPaths = selectedEntryPaths,
                password = password
            )
        )
    }

    override fun resolveConflict(decision: ConflictDecision) {
        if (decision.applyToAll) {
            stickyConflictAction = decision.action
        }
        pendingConflictDeferred?.complete(decision)
    }

    override fun togglePause() {
        val currentOp = _activeOperation.value ?: return
        if (!currentOp.isRunning) return
        val nextPaused = !pausedFlow.value
        pausedFlow.value = nextPaused
        _activeOperation.update { op ->
            op?.copy(isPaused = nextPaused)
        }
    }

    override fun cancelActiveOperation() {
        cancelRequested.set(true)
        pausedFlow.value = false
        pendingConflictDeferred?.completeExceptionally(OperationAbortException())
    }

    override fun dismissCompletedBanner() {
        _activeOperation.update { op ->
            if (op != null && !op.isRunning) null else op
        }
    }

    override suspend fun performUndo(token: UndoToken): AppResult<String> =
        withContext(dispatchers.io) {
            val affectedPaths = LinkedHashSet<String>()
            try {
                // 1. Restore trashed items
                if (token.trashIds.isNotEmpty()) {
                    when (
                        val restoreRes = trashRepository.restoreItems(token.trashIds) {
                            ConflictDecision(ConflictAction.KEEP_BOTH, applyToAll = true)
                        }
                    ) {
                        is AppResult.Error -> return@withContext AppResult.Error(restoreRes.message, restoreRes.cause)
                        is AppResult.Success -> Unit
                    }
                }

                // 2. Move back relocated files/folders in reverse order
                for ((originalPath, currentPath) in token.movedPairs.asReversed()) {
                    val currentFile = File(currentPath)
                    if (!currentFile.exists()) continue

                    var targetBack = File(originalPath)
                    val targetParent = targetBack.parentFile
                    targetParent?.mkdirs()

                    if (targetBack.exists() && targetParent != null) {
                        val altName = ConflictNameResolver.uniqueName(
                            existingNames = targetParent.list()?.toList().orEmpty(),
                            originalName = targetBack.name,
                            isDirectory = currentFile.isDirectory
                        )
                        targetBack = File(targetParent, altName)
                    }

                    moveOrCopyThenDeleteBlocking(currentFile, targetBack)

                    favoritesRepository.remapPath(currentPath, targetBack.absolutePath)
                    runCatching {
                        recentHistoryDao.remapPath(currentPath, targetBack.absolutePath, targetBack.name)
                        fileIndexDao.deleteSubtree(currentPath)
                        indexSubtree(targetBack)
                    }

                    currentFile.parent?.let { affectedPaths += it }
                    targetBack.parent?.let { affectedPaths += it }
                }

                // 3. Delete files/folders created by Copy, Compress, or Extract
                for (createdPath in token.createdPaths.asReversed()) {
                    val createdFile = File(createdPath)
                    if (createdFile.exists()) {
                        val parent = createdFile.parent
                        deleteRecursivelyPlain(createdFile)
                        runCatching { fileIndexDao.deleteSubtree(createdPath) }
                        if (!parent.isNullOrEmpty()) {
                            affectedPaths += parent
                        }
                    }
                }

                if (affectedPaths.isNotEmpty()) {
                    storageRepository.notifyPathsChanged(*affectedPaths.toTypedArray())
                }
                runCatching { storageRepository.refreshStorageBreakdown() }

                _activeOperation.update { op ->
                    if (op?.undoToken?.id == token.id) null else op
                }

                AppResult.Success("Undone")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppResult.Error(mapIoError(e, "Failed to undo operation"), e)
            }
        }

    internal fun hasPendingOrActiveWork(): Boolean {
        return queue.isNotEmpty() || (_activeOperation.value?.isRunning == true)
    }

    private fun enqueueInternal(op: QueuedOperation) {
        queue.offer(op)
        val startedService = runCatching {
            val intent = Intent(context, FileOperationService::class.java).apply {
                action = FileOperationService.ACTION_PROCESS_QUEUE
            }
            ContextCompat.startForegroundService(context, intent) != null
        }.getOrDefault(false)

        if (!startedService) {
            managerScope.launch {
                processQueue()
            }
        }
    }

    internal suspend fun processQueue() {
        runnerMutex.withLock {
            withContext(dispatchers.io) {
                while (true) {
                    val nextOp = queue.poll() ?: break
                    resetPerOperationControls()
                    executeOperation(nextOp)
                }
            }
        }
    }

    private fun resetPerOperationControls() {
        cancelRequested.set(false)
        pausedFlow.value = false
        stickyConflictAction = null
        pendingConflictDeferred = null
    }

    private suspend fun waitIfPaused() {
        if (cancelRequested.get()) throw OperationAbortException()
        if (pausedFlow.value) {
            pausedFlow.first { !it }
        }
        if (cancelRequested.get()) throw OperationAbortException()
    }

    private suspend fun requestConflict(request: ConflictRequest): ConflictDecision {
        if (cancelRequested.get()) throw OperationAbortException()
        stickyConflictAction?.let { sticky ->
            return ConflictDecision(action = sticky, applyToAll = true)
        }

        val deferred = CompletableDeferred<ConflictDecision>()
        pendingConflictDeferred = deferred
        _activeOperation.update { op ->
            op?.copy(conflictRequest = request)
        }

        return try {
            val decision = deferred.await()
            if (decision.applyToAll) {
                stickyConflictAction = decision.action
            }
            decision
        } finally {
            pendingConflictDeferred = null
            _activeOperation.update { op ->
                op?.copy(conflictRequest = null)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Individual Operation Runners
    // -------------------------------------------------------------------------

    private suspend fun executeOperation(op: QueuedOperation) {
        when (op) {
            is QueuedOperation.CopyOrMove -> runCopyOrMove(op)
            is QueuedOperation.Trash -> runMoveToTrash(op)
            is QueuedOperation.PermanentDelete -> runPermanentDelete(op)
            is QueuedOperation.Compress -> runCompress(op)
            is QueuedOperation.Extract -> runExtract(op)
        }
    }

    private suspend fun runCopyOrMove(op: QueuedOperation.CopyOrMove) {
        val opType = if (op.isMove) FileOperationType.MOVE else FileOperationType.COPY
        val verb = if (op.isMove) "Moving" else "Copying"
        val pastVerb = if (op.isMove) "Moved" else "Copied"
        val itemCountLabel = formatItemCount(op.items.size)
        val title = "$verb $itemCountLabel"

        val destDir = File(op.destinationDirPath)
        if (!destDir.exists() && !destDir.mkdirs()) {
            publishFinished(
                FileOperationProgress(
                    opId = op.opId,
                    type = opType,
                    title = title,
                    isRunning = false,
                    errorMessage = "Unable to create destination folder: ${destDir.name}"
                )
            )
            return
        }

        val destDirCanon = runCatching { destDir.canonicalFile }.getOrElse { destDir.absoluteFile }

        // Guard against copying/moving a folder into itself or its own subfolder
        for (item in op.items) {
            val srcFile = File(item.path)
            if (!srcFile.exists()) continue
            val srcCanon = runCatching { srcFile.canonicalFile }.getOrElse { srcFile.absoluteFile }
            if (srcFile.isDirectory &&
                (destDirCanon == srcCanon || destDirCanon.path.startsWith(srcCanon.path + File.separator))
            ) {
                publishFinished(
                    FileOperationProgress(
                        opId = op.opId,
                        type = opType,
                        title = title,
                        isRunning = false,
                        errorMessage = "Cannot ${if (op.isMove) "move" else "copy"} \"${srcFile.name}\" into itself"
                    )
                )
                return
            }
        }

        val stats = scanTotalSubtreeStats(op.items)
        val speedMeter = SpeedTracker()
        _activeOperation.value = FileOperationProgress(
            opId = op.opId,
            type = opType,
            title = title,
            currentFileName = op.items.firstOrNull()?.name.orEmpty(),
            processedBytes = 0L,
            totalBytes = stats.totalBytes,
            processedItems = 0,
            totalItems = stats.totalItems.coerceAtLeast(op.items.size),
            bytesPerSecond = 0L,
            isPaused = false,
            isRunning = true
        )

        var processedBytes = 0L
        var processedItems = 0
        val createdTopLevelPaths = ArrayList<String>()
        val movedPairs = ArrayList<Pair<String, String>>()
        val affectedPaths = LinkedHashSet<String>().apply { add(destDir.absolutePath) }

        fun emitProgress(currentName: String, force: Boolean = false) {
            val speed = speedMeter.sample(processedBytes, pausedFlow.value, force) ?: return
            _activeOperation.update { cur ->
                cur?.copy(
                    currentFileName = currentName,
                    processedBytes = processedBytes,
                    processedItems = processedItems,
                    bytesPerSecond = speed,
                    isPaused = pausedFlow.value
                )
            }
        }

        suspend fun transferNode(
            src: File,
            targetDir: File,
            isTopLevel: Boolean,
            sameVolumeMoveAllowed: Boolean
        ) {
            if (cancelRequested.get()) throw OperationAbortException()
            waitIfPaused()
            if (!src.exists()) return

            var targetFile = File(targetDir, src.name)
            val srcCanon = runCatching { src.canonicalFile }.getOrElse { src.absoluteFile }
            val initialTargetCanon = runCatching { targetFile.canonicalFile }.getOrElse { targetFile.absoluteFile }

            // Moving a file onto its exact self is a safe no-op; copying onto self uses Keep Both
            if (srcCanon == initialTargetCanon) {
                if (op.isMove) {
                    val selfStats = scanSingleFileOrDir(src)
                    processedBytes += selfStats.totalBytes
                    processedItems += selfStats.totalItems
                    emitProgress(src.name, force = true)
                    return
                } else {
                    val altName = ConflictNameResolver.uniqueName(
                        existingNames = targetDir.list()?.toList().orEmpty(),
                        originalName = src.name,
                        isDirectory = src.isDirectory
                    )
                    targetFile = File(targetDir, altName)
                }
            } else if (targetFile.exists()) {
                val decision = requestConflict(
                    ConflictRequest(
                        id = UUID.randomUUID().toString(),
                        sourceName = src.name,
                        destinationPath = targetFile.absolutePath,
                        isDirectory = src.isDirectory
                    )
                )
                when (decision.action) {
                    ConflictAction.SKIP -> {
                        val skippedStats = scanSingleFileOrDir(src)
                        processedBytes += skippedStats.totalBytes
                        processedItems += skippedStats.totalItems
                        emitProgress(src.name, force = true)
                        return
                    }
                    ConflictAction.KEEP_BOTH -> {
                        val altName = ConflictNameResolver.uniqueName(
                            existingNames = targetDir.list()?.toList().orEmpty(),
                            originalName = src.name,
                            isDirectory = src.isDirectory
                        )
                        targetFile = File(targetDir, altName)
                    }
                    ConflictAction.REPLACE -> {
                        if (src.isDirectory && targetFile.isDirectory) {
                            // Merge directory contents recursively into existing directory
                            src.parent?.let { if (op.isMove) affectedPaths += it }
                            val children = src.listFiles().orEmpty()
                            for (child in children) {
                                transferNode(
                                    src = child,
                                    targetDir = targetFile,
                                    isTopLevel = false,
                                    sameVolumeMoveAllowed = sameVolumeMoveAllowed
                                )
                            }
                            processedItems += 1
                            if (op.isMove && src.list().isNullOrEmpty()) {
                                src.delete()
                                favoritesRepository.remapPath(src.absolutePath, targetFile.absolutePath)
                                runCatching { fileIndexDao.deleteSubtree(src.absolutePath) }
                            }
                            emitProgress(src.name, force = true)
                            return
                        } else {
                            if (!deleteRecursivelyPlain(targetFile)) {
                                throw IOException("Unable to replace existing \"${targetFile.name}\"")
                            }
                        }
                    }
                }
            }

            // Fast path: atomic same-volume rename when moving and targetFile does not exist
            if (op.isMove && sameVolumeMoveAllowed && !targetFile.exists()) {
                val subtreeStats = scanSingleFileOrDir(src)
                if (src.renameTo(targetFile)) {
                    processedBytes += subtreeStats.totalBytes
                    processedItems += subtreeStats.totalItems
                    if (isTopLevel) {
                        movedPairs += (src.absolutePath to targetFile.absolutePath)
                    }
                    src.parent?.let { affectedPaths += it }
                    favoritesRepository.remapPath(src.absolutePath, targetFile.absolutePath)
                    runCatching {
                        recentHistoryDao.remapPath(src.absolutePath, targetFile.absolutePath, targetFile.name)
                        fileIndexDao.deleteSubtree(src.absolutePath)
                        indexSubtree(targetFile)
                    }
                    emitProgress(targetFile.name, force = true)
                    return
                }
            }

            if (src.isDirectory) {
                val newlyCreatedDir = !targetFile.exists()
                if (!targetFile.exists() && !targetFile.mkdirs()) {
                    throw IOException("Unable to create folder \"${targetFile.name}\"")
                }
                if (isTopLevel && !op.isMove && newlyCreatedDir) {
                    createdTopLevelPaths += targetFile.absolutePath
                }

                val children = src.listFiles().orEmpty()
                for (child in children) {
                    transferNode(
                        src = child,
                        targetDir = targetFile,
                        isTopLevel = false,
                        sameVolumeMoveAllowed = false
                    )
                }

                runCatching { targetFile.setLastModified(src.lastModified()) }
                processedItems += 1

                if (op.isMove) {
                    src.parent?.let { affectedPaths += it }
                    if (src.list().isNullOrEmpty()) {
                        src.delete()
                    }
                    if (isTopLevel) {
                        movedPairs += (src.absolutePath to targetFile.absolutePath)
                    }
                    favoritesRepository.remapPath(src.absolutePath, targetFile.absolutePath)
                    runCatching {
                        fileIndexDao.deleteSubtree(src.absolutePath)
                        indexSubtree(targetFile)
                    }
                } else if (isTopLevel) {
                    runCatching { indexSubtree(targetFile) }
                }
                emitProgress(targetFile.name, force = true)
            } else {
                val expectedLength = src.length().coerceAtLeast(0L)
                val srcModified = src.lastModified()
                val buffer = ByteArray(COPY_BUFFER_SIZE)

                try {
                    FileInputStream(src).use { input ->
                        FileOutputStream(targetFile).use { output ->
                            while (true) {
                                if (cancelRequested.get()) throw OperationAbortException()
                                waitIfPaused()
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                processedBytes += read
                                emitProgress(src.name, force = false)
                            }
                            output.fd.sync()
                        }
                    }
                } catch (t: Throwable) {
                    // Delete partial destination file on error or cancellation
                    runCatching { targetFile.delete() }
                    throw t
                }

                runCatching { targetFile.setLastModified(srcModified) }
                processedItems += 1

                if (op.isMove) {
                    // Cross-volume verification: verify byte length before deleting source
                    if (!targetFile.exists() || targetFile.length() != expectedLength) {
                        runCatching { targetFile.delete() }
                        throw IOException("Size verification failed while moving \"${src.name}\"")
                    }
                    if (!src.delete()) {
                        throw IOException("Copied \"${src.name}\", but could not remove source file")
                    }
                    src.parent?.let { affectedPaths += it }
                    if (isTopLevel) {
                        movedPairs += (src.absolutePath to targetFile.absolutePath)
                    }
                    favoritesRepository.remapPath(src.absolutePath, targetFile.absolutePath)
                    runCatching {
                        recentHistoryDao.remapPath(src.absolutePath, targetFile.absolutePath, targetFile.name)
                        fileIndexDao.deleteSubtree(src.absolutePath)
                        indexSingleFile(targetFile)
                    }
                } else {
                    if (isTopLevel) {
                        createdTopLevelPaths += targetFile.absolutePath
                    }
                    runCatching { indexSingleFile(targetFile) }
                }

                emitProgress(targetFile.name, force = true)
            }
        }

        try {
            for (item in op.items) {
                val src = File(item.path)
                if (!src.exists()) continue
                val sameVol = op.isMove && isSameFilesystem(src, destDir)
                transferNode(
                    src = src,
                    targetDir = destDir,
                    isTopLevel = true,
                    sameVolumeMoveAllowed = sameVol
                )
            }

            storageRepository.notifyPathsChanged(*affectedPaths.toTypedArray())
            runCatching { storageRepository.refreshStorageBreakdown() }

            val affectedCount = if (op.isMove) movedPairs.size else createdTopLevelPaths.size
            val completedMsg = "$pastVerb ${formatItemCount(affectedCount.coerceAtLeast(1))}"
            val undoToken = if (movedPairs.isNotEmpty() || createdTopLevelPaths.isNotEmpty()) {
                UndoToken(
                    id = op.opId,
                    message = completedMsg,
                    createdPaths = createdTopLevelPaths,
                    movedPairs = movedPairs
                )
            } else {
                null
            }

            publishFinished(
                FileOperationProgress(
                    opId = op.opId,
                    type = opType,
                    title = title,
                    processedBytes = processedBytes,
                    totalBytes = maxOf(stats.totalBytes, processedBytes),
                    processedItems = processedItems,
                    totalItems = maxOf(stats.totalItems, processedItems),
                    isRunning = false,
                    completedMessage = completedMsg,
                    undoToken = undoToken
                )
            )
        } catch (_: OperationAbortException) {
            storageRepository.notifyPathsChanged(*affectedPaths.toTypedArray())
            publishFinished(
                FileOperationProgress(
                    opId = op.opId,
                    type = opType,
                    title = title,
                    processedBytes = processedBytes,
                    totalBytes = stats.totalBytes,
                    processedItems = processedItems,
                    totalItems = stats.totalItems,
                    isRunning = false,
                    errorMessage = "${if (op.isMove) "Move" else "Copy"} cancelled"
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            storageRepository.notifyPathsChanged(*affectedPaths.toTypedArray())
            publishFinished(
                FileOperationProgress(
                    opId = op.opId,
                    type = opType,
                    title = title,
                    processedBytes = processedBytes,
                    totalBytes = stats.totalBytes,
                    processedItems = processedItems,
                    totalItems = stats.totalItems,
                    isRunning = false,
                    errorMessage = mapIoError(e, "Failed to ${if (op.isMove) "move" else "copy"} items")
                )
            )
        }
    }

    private suspend fun runMoveToTrash(op: QueuedOperation.Trash) {
        val title = "Moving ${formatItemCount(op.items.size)} to Recycle bin"
        _activeOperation.value = FileOperationProgress(
            opId = op.opId,
            type = FileOperationType.DELETE_TO_TRASH,
            title = title,
            currentFileName = op.items.firstOrNull()?.name.orEmpty(),
            totalItems = op.items.size,
            isRunning = true
        )

        when (val result = trashRepository.moveToTrash(op.items)) {
            is AppResult.Success -> {
                val movedIds = result.data
                val msg = "Moved ${formatItemCount(movedIds.size)} to Recycle bin"
                val token = if (movedIds.isNotEmpty()) {
                    UndoToken(
                        id = op.opId,
                        message = msg,
                        trashIds = movedIds
                    )
                } else {
                    null
                }
                publishFinished(
                    FileOperationProgress(
                        opId = op.opId,
                        type = FileOperationType.DELETE_TO_TRASH,
                        title = title,
                        processedItems = movedIds.size,
                        totalItems = op.items.size,
                        isRunning = false,
                        completedMessage = msg,
                        undoToken = token
                    )
                )
            }
            is AppResult.Error -> {
                publishFinished(
                    FileOperationProgress(
                        opId = op.opId,
                        type = FileOperationType.DELETE_TO_TRASH,
                        title = title,
                        totalItems = op.items.size,
                        isRunning = false,
                        errorMessage = result.message
                    )
                )
            }
        }
    }

    private suspend fun runPermanentDelete(op: QueuedOperation.PermanentDelete) {
        val title = "Deleting ${formatItemCount(op.items.size)}"
        val stats = scanTotalSubtreeStats(op.items)
        val speedMeter = SpeedTracker()

        _activeOperation.value = FileOperationProgress(
            opId = op.opId,
            type = FileOperationType.DELETE_PERMANENT,
            title = title,
            currentFileName = op.items.firstOrNull()?.name.orEmpty(),
            totalBytes = stats.totalBytes,
            totalItems = stats.totalItems.coerceAtLeast(op.items.size),
            isRunning = true
        )

        var processedBytes = 0L
        var processedItems = 0
        val affectedParents = LinkedHashSet<String>()
        val deletedRootPaths = ArrayList<String>()

        suspend fun deleteNodeWithProgress(target: File) {
            if (cancelRequested.get()) throw OperationAbortException()
            waitIfPaused()
            if (!target.exists()) return

            if (target.isDirectory) {
                target.listFiles()?.forEach { child ->
                    deleteNodeWithProgress(child)
                }
                if (!target.delete() && target.exists()) {
                    throw IOException("Unable to delete folder \"${target.name}\"")
                }
                processedItems += 1
            } else {
                val len = target.length().coerceAtLeast(0L)
                if (!target.delete() && target.exists()) {
                    throw IOException("Unable to delete file \"${target.name}\"")
                }
                processedBytes += len
                processedItems += 1
            }

            val speed = speedMeter.sample(processedBytes, pausedFlow.value, force = false)
            if (speed != null) {
                _activeOperation.update { cur ->
                    cur?.copy(
                        currentFileName = target.name,
                        processedBytes = processedBytes,
                        processedItems = processedItems,
                        bytesPerSecond = speed,
                        isPaused = pausedFlow.value
                    )
                }
            }
        }

        try {
            for (item in op.items) {
                val f = File(item.path)
                if (!f.exists()) continue
                f.parent?.let { affectedParents += it }
                deleteNodeWithProgress(f)
                deletedRootPaths += f.absolutePath
                runCatching {
                    fileIndexDao.deleteSubtree(f.absolutePath)
                    recentHistoryDao.deleteByPath(f.absolutePath)
                }
            }

            if (deletedRootPaths.isNotEmpty()) {
                favoritesRepository.removeFavorites(deletedRootPaths)
            }
            if (affectedParents.isNotEmpty()) {
                storageRepository.notifyPathsChanged(*affectedParents.toTypedArray())
            }
            runCatching { storageRepository.refreshStorageBreakdown() }

            val msg = "Permanently deleted ${formatItemCount(deletedRootPaths.size.coerceAtLeast(1))}"
            publishFinished(
                FileOperationProgress(
                    opId = op.opId,
                    type = FileOperationType.DELETE_PERMANENT,
                    title = title,
                    processedBytes = processedBytes,
                    totalBytes = maxOf(stats.totalBytes, processedBytes),
                    processedItems = processedItems,
                    totalItems = maxOf(stats.totalItems, processedItems),
                    isRunning = false,
                    completedMessage = msg
                )
            )
        } catch (_: OperationAbortException) {
            if (affectedParents.isNotEmpty()) {
                storageRepository.notifyPathsChanged(*affectedParents.toTypedArray())
            }
            publishFinished(
                FileOperationProgress(
                    opId = op.opId,
                    type = FileOperationType.DELETE_PERMANENT,
                    title = title,
                    processedBytes = processedBytes,
                    totalBytes = stats.totalBytes,
                    processedItems = processedItems,
                    totalItems = stats.totalItems,
                    isRunning = false,
                    errorMessage = "Deletion cancelled"
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (affectedParents.isNotEmpty()) {
                storageRepository.notifyPathsChanged(*affectedParents.toTypedArray())
            }
            publishFinished(
                FileOperationProgress(
                    opId = op.opId,
                    type = FileOperationType.DELETE_PERMANENT,
                    title = title,
                    processedBytes = processedBytes,
                    totalBytes = stats.totalBytes,
                    processedItems = processedItems,
                    totalItems = stats.totalItems,
                    isRunning = false,
                    errorMessage = mapIoError(e, "Failed to delete items")
                )
            )
        }
    }

    private suspend fun runCompress(op: QueuedOperation.Compress) {
        val destDir = File(op.destinationDirPath)
        if (!destDir.exists() && !destDir.mkdirs()) {
            publishFinished(
                FileOperationProgress(
                    opId = op.opId,
                    type = FileOperationType.COMPRESS,
                    title = "Compressing",
                    isRunning = false,
                    errorMessage = "Unable to create destination folder"
                )
            )
            return
        }

        val cleanStem = stripArchiveExtension(op.archiveBaseName.trim().ifEmpty { "Archive" }, op.format)
        val desiredFileName = "$cleanStem${op.format.extension}"
        val uniqueArchiveName = ConflictNameResolver.uniqueName(
            existingNames = destDir.list()?.toList().orEmpty(),
            originalName = desiredFileName,
            isDirectory = false
        )
        val destinationArchive = File(destDir, uniqueArchiveName)
        val title = "Compressing to ${destinationArchive.name}"
        val speedMeter = SpeedTracker()

        _activeOperation.value = FileOperationProgress(
            opId = op.opId,
            type = FileOperationType.COMPRESS,
            title = title,
            currentFileName = op.items.firstOrNull()?.name.orEmpty(),
            totalItems = op.items.size,
            isRunning = true
        )

        val result = archiveEngine.compress(
            items = op.items,
            destinationFile = destinationArchive,
            format = op.format,
            password = op.password,
            isCancelled = { cancelRequested.get() },
            waitIfPaused = ::waitIfPaused,
            onProgress = { processed, total, currentName ->
                val speed = speedMeter.sample(processed, pausedFlow.value, force = processed >= total)
                if (speed != null) {
                    _activeOperation.update { cur ->
                        cur?.copy(
                            currentFileName = currentName,
                            processedBytes = processed,
                            totalBytes = total,
                            bytesPerSecond = speed,
                            isPaused = pausedFlow.value
                        )
                    }
                }
            }
        )

        when (result) {
            is AppResult.Success -> {
                val createdFile = result.data
                runCatching { indexSingleFile(createdFile) }
                runCatching {
                    val mime = FileCategoryClassifier.mimeTypeForName(createdFile.name, false)
                    storageRepository.recordFileOpened(
                        FileItem(
                            id = createdFile.absolutePath,
                            name = createdFile.name,
                            path = createdFile.absolutePath,
                            parentPath = destDir.absolutePath,
                            parentDisplayName = destDir.name,
                            isDirectory = false,
                            sizeBytes = createdFile.length(),
                            lastModifiedMs = createdFile.lastModified(),
                            mimeType = mime,
                            category = FileCategoryClassifier.classify(createdFile.name, mime, false),
                            isHidden = createdFile.name.startsWith(".")
                        )
                    )
                }
                android.media.MediaScannerConnection.scanFile(
                    context,
                    arrayOf(createdFile.absolutePath),
                    null
                ) { _, _ ->
                    storageRepository.notifyPathsChanged(createdFile.absolutePath, destDir.absolutePath)
                }
                storageRepository.notifyPathsChanged(createdFile.absolutePath, destDir.absolutePath)
                runCatching { storageRepository.refreshStorageBreakdown() }

                val msg = "Created ${createdFile.name}"
                publishFinished(
                    FileOperationProgress(
                        opId = op.opId,
                        type = FileOperationType.COMPRESS,
                        title = title,
                        processedBytes = createdFile.length(),
                        totalBytes = createdFile.length(),
                        processedItems = op.items.size,
                        totalItems = op.items.size,
                        isRunning = false,
                        completedMessage = msg,
                        undoToken = UndoToken(
                            id = op.opId,
                            message = msg,
                            createdPaths = listOf(createdFile.absolutePath)
                        )
                    )
                )
            }
            is AppResult.Error -> {
                publishFinished(
                    FileOperationProgress(
                        opId = op.opId,
                        type = FileOperationType.COMPRESS,
                        title = title,
                        isRunning = false,
                        errorMessage = result.message
                    )
                )
            }
        }
    }

    private suspend fun runExtract(op: QueuedOperation.Extract) {
        val archiveFile = File(op.archiveItem.path)
        val destDir = File(op.destinationDirPath)
        val title = "Extracting ${op.archiveItem.name}"
        val speedMeter = SpeedTracker()

        _activeOperation.value = FileOperationProgress(
            opId = op.opId,
            type = FileOperationType.EXTRACT,
            title = title,
            currentFileName = op.archiveItem.name,
            isRunning = true
        )

        val result = archiveEngine.extract(
            archiveFile = archiveFile,
            destinationDir = destDir,
            selectedEntries = op.selectedEntryPaths,
            password = op.password,
            isCancelled = { cancelRequested.get() },
            waitIfPaused = ::waitIfPaused,
            onConflict = ::requestConflict,
            onProgress = { processed, total, currentName ->
                val speed = speedMeter.sample(processed, pausedFlow.value, force = total > 0L && processed >= total)
                if (speed != null) {
                    _activeOperation.update { cur ->
                        cur?.copy(
                            currentFileName = currentName,
                            processedBytes = processed,
                            totalBytes = total,
                            bytesPerSecond = speed,
                            isPaused = pausedFlow.value
                        )
                    }
                }
            }
        )

        when (result) {
            is AppResult.Success -> {
                val createdPaths = result.data
                runCatching {
                    createdPaths.forEach { path -> indexSubtree(File(path)) }
                }
                storageRepository.notifyPathsChanged(destDir.absolutePath)
                runCatching { storageRepository.refreshStorageBreakdown() }

                val msg = "Extracted ${op.archiveItem.name}"
                publishFinished(
                    FileOperationProgress(
                        opId = op.opId,
                        type = FileOperationType.EXTRACT,
                        title = title,
                        processedBytes = _activeOperation.value?.totalBytes ?: 1L,
                        totalBytes = _activeOperation.value?.totalBytes ?: 1L,
                        isRunning = false,
                        completedMessage = msg,
                        undoToken = if (createdPaths.isNotEmpty()) {
                            UndoToken(
                                id = op.opId,
                                message = msg,
                                createdPaths = createdPaths
                            )
                        } else {
                            null
                        }
                    )
                )
            }
            is AppResult.Error -> {
                publishFinished(
                    FileOperationProgress(
                        opId = op.opId,
                        type = FileOperationType.EXTRACT,
                        title = title,
                        isRunning = false,
                        errorMessage = result.message
                    )
                )
            }
        }
    }

    private fun publishFinished(finalState: FileOperationProgress) {
        _activeOperation.value = finalState
        _operationCompletedEvents.tryEmit(finalState)
    }

    // -------------------------------------------------------------------------
    // EWMA Byte Speed Tracker & File Helpers
    // -------------------------------------------------------------------------

    private class SpeedTracker {
        private var lastUpdateNs: Long = System.nanoTime()
        private var lastBytes: Long = 0L
        private var ewmaBytesPerSec: Double = 0.0
        private var wasPaused: Boolean = false

        fun sample(currentBytes: Long, isPaused: Boolean, force: Boolean): Long? {
            val nowNs = System.nanoTime()
            if (isPaused) {
                wasPaused = true
                return if (force) ewmaBytesPerSec.toLong().coerceAtLeast(0L) else null
            }
            if (wasPaused) {
                wasPaused = false
                lastUpdateNs = nowNs
                lastBytes = currentBytes
                return ewmaBytesPerSec.toLong().coerceAtLeast(0L)
            }

            val elapsedNs = nowNs - lastUpdateNs
            if (!force && elapsedNs < PROGRESS_EMIT_INTERVAL_NS) {
                return null
            }

            if (elapsedNs >= 50_000_000L) {
                val deltaBytes = (currentBytes - lastBytes).coerceAtLeast(0L)
                val dtSeconds = elapsedNs / 1_000_000_000.0
                val instantRate = deltaBytes / dtSeconds
                ewmaBytesPerSec = if (ewmaBytesPerSec <= 0.0) {
                    instantRate
                } else {
                    EWMA_ALPHA * instantRate + (1.0 - EWMA_ALPHA) * ewmaBytesPerSec
                }
                lastUpdateNs = nowNs
                lastBytes = currentBytes
            }
            return ewmaBytesPerSec.toLong().coerceAtLeast(0L)
        }
    }

    private fun isSameFilesystem(source: File, destinationDir: File): Boolean {
        val osSameDev = runCatching {
            val srcStat = Os.stat(source.absolutePath)
            val dstStat = Os.stat(destinationDir.absolutePath)
            srcStat.st_dev == dstStat.st_dev
        }.getOrNull()
        if (osSameDev != null) return osSameDev

        val primaryRoot = runCatching {
            Environment.getExternalStorageDirectory().absolutePath
        }.getOrDefault("/storage/emulated/0")
        val srcInPrimary = source.absolutePath.startsWith(primaryRoot)
        val dstInPrimary = destinationDir.absolutePath.startsWith(primaryRoot)
        return srcInPrimary && dstInPrimary
    }

    private fun scanTotalSubtreeStats(items: List<FileItem>): SubtreeScanStats {
        var bytes = 0L
        var count = 0
        for (item in items) {
            val stats = scanSingleFileOrDir(File(item.path))
            bytes += stats.totalBytes
            count += stats.totalItems
        }
        return SubtreeScanStats(bytes, count)
    }

    private fun scanSingleFileOrDir(root: File): SubtreeScanStats {
        if (!root.exists()) return SubtreeScanStats(0L, 0)
        if (root.isFile) return SubtreeScanStats(root.length().coerceAtLeast(0L), 1)

        var totalBytes = 0L
        var totalItems = 0
        val stack = ArrayDeque<File>()
        val visited = HashSet<String>()
        stack.addLast(root)

        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val canon = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visited.add(canon)) continue
            totalItems++

            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    stack.addLast(child)
                } else {
                    totalBytes += child.length().coerceAtLeast(0L)
                    totalItems++
                }
            }
        }
        return SubtreeScanStats(totalBytes, totalItems)
    }

    private fun moveOrCopyThenDeleteBlocking(src: File, dst: File) {
        dst.parentFile?.mkdirs()
        if (src.renameTo(dst)) return

        val expected = scanSingleFileOrDir(src).totalBytes
        copyRecursivelyBlocking(src, dst)
        val actual = scanSingleFileOrDir(dst).totalBytes
        if (!dst.exists() || actual != expected) {
            deleteRecursivelyPlain(dst)
            throw IOException("Failed to verify restored data for \"${src.name}\"")
        }
        if (!deleteRecursivelyPlain(src)) {
            throw IOException("Restored \"${src.name}\", but could not remove temporary copy")
        }
    }

    private fun copyRecursivelyBlocking(src: File, dst: File) {
        if (src.isDirectory) {
            if (!dst.exists() && !dst.mkdirs()) {
                throw IOException("Unable to create folder: ${dst.path}")
            }
            src.listFiles()?.forEach { child ->
                copyRecursivelyBlocking(child, File(dst, child.name))
            }
            runCatching { dst.setLastModified(src.lastModified()) }
        } else {
            val buf = ByteArray(COPY_BUFFER_SIZE)
            FileInputStream(src).use { input ->
                FileOutputStream(dst).use { output ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                    }
                    output.fd.sync()
                }
            }
            runCatching { dst.setLastModified(src.lastModified()) }
        }
    }

    private fun deleteRecursivelyPlain(target: File): Boolean {
        if (!target.exists()) return true
        if (target.isDirectory) {
            target.listFiles()?.forEach { child ->
                deleteRecursivelyPlain(child)
            }
        }
        return target.delete()
    }

    private suspend fun indexSingleFile(file: File) {
        if (!file.exists()) return
        val isDir = file.isDirectory
        val mime = FileCategoryClassifier.mimeTypeForName(file.name, isDir)
        val cat = FileCategoryClassifier.classify(file.name, mime, isDir)
        val primaryRoot = runCatching {
            Environment.getExternalStorageDirectory().absolutePath
        }.getOrDefault("/storage/emulated/0")
        val parent = file.parent.orEmpty()
        val parentLabel = when {
            parent.isEmpty() || parent == primaryRoot -> "Internal storage"
            parent.startsWith("$primaryRoot/") -> parent.removePrefix("$primaryRoot/")
            else -> File(parent).name.ifBlank { "Internal storage" }
        }
        fileIndexDao.upsertAll(
            listOf(
                FileIndexEntity(
                    name = file.name,
                    path = file.absolutePath,
                    parentLabel = parentLabel,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else file.length().coerceAtLeast(0L),
                    lastModifiedMs = file.lastModified(),
                    mimeType = mime,
                    categoryName = cat.name,
                    isHidden = file.path.contains("/.")
                )
            )
        )
    }

    private suspend fun indexSubtree(root: File) {
        if (!root.exists()) return
        if (root.isFile) {
            indexSingleFile(root)
            return
        }
        val primaryRoot = runCatching {
            Environment.getExternalStorageDirectory().absolutePath
        }.getOrDefault("/storage/emulated/0")
        val batch = ArrayList<FileIndexEntity>(256)
        val stack = ArrayDeque<File>()
        stack.addLast(root)

        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()
            if (!cur.exists()) continue
            val isDir = cur.isDirectory
            val mime = FileCategoryClassifier.mimeTypeForName(cur.name, isDir)
            val cat = FileCategoryClassifier.classify(cur.name, mime, isDir)
            val parent = cur.parent.orEmpty()
            val parentLabel = when {
                parent.isEmpty() || parent == primaryRoot -> "Internal storage"
                parent.startsWith("$primaryRoot/") -> parent.removePrefix("$primaryRoot/")
                else -> File(parent).name.ifBlank { "Internal storage" }
            }
            batch += FileIndexEntity(
                name = cur.name,
                path = cur.absolutePath,
                parentLabel = parentLabel,
                isDirectory = isDir,
                sizeBytes = if (isDir) 0L else cur.length().coerceAtLeast(0L),
                lastModifiedMs = cur.lastModified(),
                mimeType = mime,
                categoryName = cat.name,
                isHidden = cur.path.contains("/.")
            )
            if (batch.size >= 500) {
                fileIndexDao.upsertAll(batch.toList())
                batch.clear()
            }
            if (isDir) {
                cur.listFiles()?.forEach { stack.addLast(it) }
            }
        }
        if (batch.isNotEmpty()) {
            fileIndexDao.upsertAll(batch)
        }
    }

    private fun stripArchiveExtension(baseName: String, format: ArchiveFormat): String {
        val lower = baseName.lowercase(Locale.ROOT)
        return if (lower.endsWith(format.extension)) {
            baseName.substring(0, baseName.length - format.extension.length).ifBlank { "Archive" }
        } else {
            baseName
        }
    }

    private fun formatItemCount(count: Int): String =
        if (count == 1) "1 item" else "$count items"

    private fun mapIoError(throwable: Throwable, fallback: String): String {
        val errno = findErrnoException(throwable)?.errno
        if (errno != null) {
            when (errno) {
                OsConstants.ENOSPC -> return "Not enough storage space to complete operation"
                OsConstants.EROFS -> return "Destination is on a read-only filesystem"
                OsConstants.EACCES, OsConstants.EPERM -> return "Permission denied while accessing storage"
            }
        }

        val msg = throwable.message.orEmpty()
        return when {
            throwable is SecurityException && msg.contains("Zip-Slip", ignoreCase = true) -> msg
            throwable is AccessDeniedException || throwable is SecurityException ||
                msg.contains("Permission denied", ignoreCase = true) ||
                msg.contains("EACCES", ignoreCase = true) ->
                "Permission denied while accessing storage"
            msg.contains("ENOSPC", ignoreCase = true) ||
                msg.contains("No space left", ignoreCase = true) ->
                "Not enough storage space to complete operation"
            msg.contains("EROFS", ignoreCase = true) ||
                msg.contains("Read-only file system", ignoreCase = true) ->
                "Destination is on a read-only filesystem"
            throwable is FileNotFoundException ->
                "File or destination folder could not be found"
            msg.isNotBlank() -> msg
            else -> fallback
        }
    }

    private fun findErrnoException(throwable: Throwable?): ErrnoException? {
        var cur = throwable
        while (cur != null) {
            if (cur is ErrnoException) return cur
            cur = cur.cause
        }
        return null
    }

    private companion object {
        const val COPY_BUFFER_SIZE = 64 * 1024
        const val PROGRESS_EMIT_INTERVAL_NS = 180_000_000L
        const val EWMA_ALPHA = 0.35
    }
}
