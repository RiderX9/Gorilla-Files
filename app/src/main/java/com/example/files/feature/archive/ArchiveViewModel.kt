package com.example.files.feature.archive

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.data.archive.ArchiveEngine
import com.example.files.domain.model.ArchiveEntryItem
import com.example.files.domain.model.ArchiveSummary
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.FileOperationManager
import com.example.files.domain.repository.VaultRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@Immutable
data class ArchiveUiState(
    val archivePath: String = "",
    val archiveName: String = "",
    val currentPrefix: String = "",
    val summary: ArchiveSummary? = null,
    val visibleEntries: List<ArchiveEntryItem> = emptyList(),
    val selectedEntryPaths: Set<String> = emptySet(),
    val selectedBytes: Long = 0L,
    val totalUnpackedBytes: Long = 0L,
    val packedBytes: Long = 0L,
    val isLoading: Boolean = false,
    val needsPasswordPrompt: Boolean = false,
    val errorMessage: String? = null
)

@HiltViewModel
class ArchiveViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val archiveEngine: ArchiveEngine,
    private val fileOperationManager: FileOperationManager,
    private val vaultRepository: VaultRepository,
    private val dispatcherProvider: DispatcherProvider,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val initialPath: String = savedStateHandle.get<String>("filePath").orEmpty()
    private val resolvedPathFlow = MutableStateFlow(initialPath)
    private val displayNameFlow = MutableStateFlow(initialPath.substringAfterLast('/'))
    private var vaultTempFile: File? = null

    private val currentPrefixFlow = MutableStateFlow("")
    private val summaryFlow = MutableStateFlow<ArchiveSummary?>(null)
    private val selectedEntriesFlow = MutableStateFlow<Set<String>>(emptySet())
    private val isLoadingFlow = MutableStateFlow(false)
    private val needsPasswordFlow = MutableStateFlow(false)
    private val errorMessageFlow = MutableStateFlow<String?>(null)

    private val _userMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val userMessage: SharedFlow<String> = _userMessage.asSharedFlow()

    private var currentPassword: String? = null

    private data class Status(val loading: Boolean, val needsPwd: Boolean, val error: String?)

    private val statusFlow = combine(isLoadingFlow, needsPasswordFlow, errorMessageFlow) { loading, needsPwd, error ->
        Status(loading, needsPwd, error)
    }

    val uiState: StateFlow<ArchiveUiState> = combine(
        currentPrefixFlow,
        summaryFlow,
        selectedEntriesFlow,
        statusFlow,
        combine(resolvedPathFlow, displayNameFlow) { p, n -> p to n }
    ) { prefix, summary, selected, status, (resolvedPath, displayName) ->
        val entries = summary?.entries.orEmpty()
        val visible = if (summary != null) {
            filterDirectChildren(entries, prefix)
        } else {
            emptyList()
        }
        val totalUnpacked = entries.asSequence().filter { !it.isDirectory }.sumOf { it.uncompressedSize }
        val selectedSize = if (selected.isEmpty()) {
            0L
        } else {
            entries.asSequence()
                .filter { entry ->
                    !entry.isDirectory && selected.any { sel ->
                        entry.entryPath == sel || entry.entryPath.startsWith("$sel/")
                    }
                }
                .sumOf { it.uncompressedSize }
        }
        val packed = File(resolvedPath).let { if (it.exists()) it.length() else 0L }

        ArchiveUiState(
            archivePath = resolvedPath,
            archiveName = displayName,
            currentPrefix = prefix,
            summary = summary,
            visibleEntries = visible,
            selectedEntryPaths = selected,
            selectedBytes = selectedSize,
            totalUnpackedBytes = totalUnpacked,
            packedBytes = packed,
            isLoading = status.loading,
            needsPasswordPrompt = status.needsPwd,
            errorMessage = status.error
        )
    }.flowOn(dispatcherProvider.default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ArchiveUiState(
                archivePath = initialPath,
                archiveName = initialPath.substringAfterLast('/')
            )
        )

    init {
        if (initialPath.isNotEmpty()) {
            loadArchive(initialPath)
        }
    }

    override fun onCleared() {
        super.onCleared()
        vaultTempFile?.delete()
    }

    fun openArchive(path: String) {
        if (path.isBlank()) return
        vaultTempFile?.delete()
        vaultTempFile = null
        currentPrefixFlow.value = ""
        selectedEntriesFlow.value = emptySet()
        summaryFlow.value = null
        needsPasswordFlow.value = false
        errorMessageFlow.value = null
        resolvedPathFlow.value = path
        displayNameFlow.value = path.substringAfterLast('/')
        loadArchive(path)
    }

    fun loadArchive(path: String, password: String? = null) {
        isLoadingFlow.value = true
        errorMessageFlow.value = null
        currentPassword = password

        viewModelScope.launch(dispatcherProvider.io) {
            val actualPath: String = if (path.startsWith("vault://")) {
                val existing = vaultTempFile
                if (existing != null && existing.exists()) {
                    existing.absolutePath
                } else {
                    val vaultId = path.removePrefix("vault://").toLongOrNull()
                    if (vaultId == null) {
                        errorMessageFlow.value = "Invalid vault archive."
                        isLoadingFlow.value = false
                        return@launch
                    }
                    val vaultItem = vaultRepository.observeVaultItems().first().firstOrNull { it.id == vaultId }
                    val name = vaultItem?.decryptedName ?: "archive.zip"
                    displayNameFlow.value = name
                    val cacheDir = File(context.cacheDir, "vault_archive_cache").apply { mkdirs() }
                    val tempFile = File(cacheDir, "${vaultId}_${name.replace('/', '_')}")
                    when (val streamRes = vaultRepository.openDecryptedStream(vaultId)) {
                        is AppResult.Success -> {
                            streamRes.data.use { inp ->
                                tempFile.outputStream().use { out -> inp.copyTo(out) }
                            }
                            vaultTempFile = tempFile
                            resolvedPathFlow.value = tempFile.absolutePath
                            tempFile.absolutePath
                        }
                        is AppResult.Error -> {
                            errorMessageFlow.value = streamRes.message
                            isLoadingFlow.value = false
                            return@launch
                        }
                    }
                }
            } else {
                path
            }

            when (val res = archiveEngine.inspectArchive(File(actualPath), password)) {
                is AppResult.Success -> {
                    summaryFlow.value = res.data
                    needsPasswordFlow.value = false
                }
                is AppResult.Error -> {
                    if (res.message.contains("password", ignoreCase = true) ||
                        res.message.contains("encrypted", ignoreCase = true)
                    ) {
                        needsPasswordFlow.value = true
                    } else {
                        errorMessageFlow.value = res.message
                    }
                }
            }
            isLoadingFlow.value = false
        }
    }

    fun submitPassword(password: String) {
        loadArchive(resolvedPathFlow.value, password)
    }

    fun navigateToPrefix(prefix: String) {
        currentPrefixFlow.value = prefix.trim('/')
        selectedEntriesFlow.value = emptySet()
    }

    fun navigateUp() {
        val cur = currentPrefixFlow.value
        if (cur.isEmpty()) return
        val parent = cur.substringBeforeLast('/', "")
        currentPrefixFlow.value = parent
        selectedEntriesFlow.value = emptySet()
    }

    fun toggleSelection(entryPath: String) {
        selectedEntriesFlow.update { current ->
            if (current.contains(entryPath)) current - entryPath else current + entryPath
        }
    }

    fun selectAllVisible() {
        val visiblePaths = uiState.value.visibleEntries.map { it.entryPath }.toSet()
        if (visiblePaths.isEmpty()) return
        val current = selectedEntriesFlow.value
        if (visiblePaths.all { it in current }) {
            selectedEntriesFlow.value = current - visiblePaths
        } else {
            selectedEntriesFlow.value = current + visiblePaths
        }
    }

    fun clearSelection() {
        selectedEntriesFlow.value = emptySet()
    }

    fun extractWithOptions(
        destinationDirPath: String,
        putInNewFolder: Boolean
    ): String? {
        val archivePath = resolvedPathFlow.value
        val archiveFile = File(archivePath)
        val baseParent = destinationDirPath.ifBlank { archiveFile.parent ?: return null }
        val baseName = archiveFile.name.replace(Regex("\\.(tar\\.gz|[^.]+)$", RegexOption.IGNORE_CASE), "")
            .ifBlank { "Extracted" }
        val targetDir = if (putInNewFolder) {
            var candidate = File(baseParent, baseName)
            var idx = 2
            while (candidate.exists()) {
                candidate = File(baseParent, "$baseName ($idx)")
                idx++
            }
            candidate.absolutePath
        } else {
            baseParent
        }
        val item = FileItem(
            id = archivePath,
            path = archivePath,
            name = archiveFile.name,
            isDirectory = false,
            sizeBytes = archiveFile.length(),
            lastModifiedMs = archiveFile.lastModified()
        )
        val selected = selectedEntriesFlow.value.takeIf { it.isNotEmpty() }
        fileOperationManager.enqueueExtract(
            archiveItem = item,
            destinationDirPath = targetDir,
            selectedEntryPaths = selected,
            password = currentPassword
        )
        val msg = if (selected != null) {
            "Extracting ${selected.size} items to ${File(targetDir).name}…"
        } else {
            "Extracting to ${File(targetDir).name}…"
        }
        _userMessage.tryEmit(msg)
        clearSelection()
        return targetDir
    }

    fun extractHere() {
        val archivePath = resolvedPathFlow.value
        val archiveFile = File(archivePath)
        val destDir = archiveFile.parentFile ?: return
        val item = FileItem(
            id = archivePath,
            path = archivePath,
            name = archiveFile.name,
            isDirectory = false,
            sizeBytes = archiveFile.length(),
            lastModifiedMs = archiveFile.lastModified()
        )
        fileOperationManager.enqueueExtract(
            archiveItem = item,
            destinationDirPath = destDir.absolutePath,
            selectedEntryPaths = null,
            password = currentPassword
        )
        _userMessage.tryEmit("Extracting to ${destDir.name}…")
    }

    fun extractSelected() {
        val selected = selectedEntriesFlow.value
        if (selected.isEmpty()) return
        val archivePath = resolvedPathFlow.value
        val archiveFile = File(archivePath)
        val destDir = archiveFile.parentFile ?: return
        val item = FileItem(
            id = archivePath,
            path = archivePath,
            name = archiveFile.name,
            isDirectory = false,
            sizeBytes = archiveFile.length(),
            lastModifiedMs = archiveFile.lastModified()
        )
        fileOperationManager.enqueueExtract(
            archiveItem = item,
            destinationDirPath = destDir.absolutePath,
            selectedEntryPaths = selected,
            password = currentPassword
        )
        _userMessage.tryEmit("Extracting ${selected.size} items…")
        clearSelection()
    }

    private fun filterDirectChildren(
        allEntries: List<ArchiveEntryItem>,
        prefix: String
    ): List<ArchiveEntryItem> {
        val normalizedPrefix = if (prefix.isEmpty()) "" else prefix.trim('/') + "/"
        val map = linkedMapOf<String, ArchiveEntryItem>()

        for (entry in allEntries) {
            val cleanPath = entry.entryPath.trimStart('/')
            if (normalizedPrefix.isNotEmpty() && !cleanPath.startsWith(normalizedPrefix)) {
                continue
            }

            val relative = if (normalizedPrefix.isEmpty()) cleanPath else cleanPath.removePrefix(normalizedPrefix)
            val firstSegment = relative.substringBefore('/')
            val isFolder = relative.contains('/') || entry.isDirectory

            if (!map.containsKey(firstSegment)) {
                map[firstSegment] = ArchiveEntryItem(
                    entryPath = if (normalizedPrefix.isEmpty()) firstSegment else "$normalizedPrefix$firstSegment",
                    name = firstSegment,
                    parentEntryPath = prefix,
                    isDirectory = isFolder,
                    uncompressedSize = if (isFolder) 0L else entry.uncompressedSize,
                    compressedSize = if (isFolder) 0L else entry.compressedSize,
                    lastModifiedMs = entry.lastModifiedMs,
                    isEncrypted = entry.isEncrypted
                )
            }
        }
        return map.values.sortedWith { a, b ->
            if (a.isDirectory != b.isDirectory) {
                if (a.isDirectory) -1 else 1
            } else {
                a.name.compareTo(b.name, ignoreCase = true)
            }
        }
    }
}
