package com.example.files.feature.vault

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileFormatters
import com.example.files.core.common.NaturalOrderComparator
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.domain.model.AppSettings
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.FolderViewMode
import com.example.files.domain.model.SortField
import com.example.files.domain.model.VaultAutoLock
import com.example.files.domain.model.VaultItem
import com.example.files.domain.model.VaultUnlockMethod
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.VaultRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

enum class ExternalVaultActionMode {
    OPEN_WITH,
    SHARE
}

data class VaultImportProgress(
    val processed: Int,
    val total: Int,
    val isRunning: Boolean
) {
    val fraction: Float
        get() = if (total <= 0) 0f else (processed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

data class VaultUiState(
    val isLoading: Boolean = true,
    val isVaultUnlocked: Boolean = false,
    val isPinConfigured: Boolean = false,
    val lockoutRemainingSeconds: Int = 0,
    val settings: AppSettings = AppSettings(),
    val allItems: List<VaultItem> = emptyList(),
    val filteredItems: List<VaultItem> = emptyList(),
    val isSearchOpen: Boolean = false,
    val inScreenQuery: String = "",
    val importProgress: VaultImportProgress? = null,
    val isBusy: Boolean = false,
    val selectedIds: Set<Long> = emptySet()
)

sealed interface VaultUiEffect {
    data class ShowToast(val message: String) : VaultUiEffect
    data class LaunchExternalFile(
        val tempFile: File,
        val item: VaultItem,
        val mode: ExternalVaultActionMode
    ) : VaultUiEffect
    data class LaunchExternalShareMultiple(
        val tempFiles: List<File>,
        val items: List<VaultItem>
    ) : VaultUiEffect
}

private data class CoreVaultSnapshot(
    val isUnlocked: Boolean,
    val isPinConfigured: Boolean,
    val lockoutSeconds: Int,
    val items: List<VaultItem>
)

private data class LocalVaultControls(
    val isSearchOpen: Boolean,
    val inScreenQuery: String,
    val importProgress: VaultImportProgress?,
    val isBusy: Boolean,
    val selectedIds: Set<Long>
)

@HiltViewModel
class VaultViewModel @Inject constructor(
    val vaultRepository: VaultRepository,
    val storageRepository: StorageRepository,
    private val settingsRepository: SettingsRepository,
    private val dispatchers: DispatcherProvider
) : ViewModel() {

    val listScrollPosition = PersistedScrollPosition()
    val gridScrollPosition = PersistedScrollPosition()

    private val isSearchOpenFlow = MutableStateFlow(false)
    private val inScreenQueryFlow = MutableStateFlow("")
    private val importProgressFlow = MutableStateFlow<VaultImportProgress?>(null)
    private val isBusyFlow = MutableStateFlow(false)
    private val selectedIdsFlow = MutableStateFlow<Set<Long>>(emptySet())

    private val _effects = MutableSharedFlow<VaultUiEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<VaultUiEffect> = _effects.asSharedFlow()

    private val lastInteractionTickMs = AtomicLong(0L)

    private val coreVaultFlow = combine(
        vaultRepository.isVaultUnlocked,
        vaultRepository.isPinConfigured,
        vaultRepository.lockoutRemainingSeconds,
        vaultRepository.observeVaultItems()
    ) { unlocked, pinConfigured, lockoutSec, items ->
        CoreVaultSnapshot(
            isUnlocked = unlocked,
            isPinConfigured = pinConfigured,
            lockoutSeconds = lockoutSec,
            items = if (unlocked) items else emptyList()
        )
    }

    private val localControlsFlow = combine(
        isSearchOpenFlow,
        inScreenQueryFlow,
        importProgressFlow,
        isBusyFlow,
        selectedIdsFlow
    ) { searchOpen, query, importProg, busy, selected ->
        LocalVaultControls(
            isSearchOpen = searchOpen,
            inScreenQuery = query,
            importProgress = importProg,
            isBusy = busy,
            selectedIds = selected
        )
    }

    private val effectiveSettingsFlow = combine(
        settingsRepository.settings,
        settingsRepository.observeScopedFolderView(SCOPE_KEY),
        settingsRepository.observeScopedSortBy(SCOPE_KEY)
    ) { settings, scopedView, scopedSort ->
        settings.copy(
            folderView = scopedView ?: settings.folderView,
            sortBy = scopedSort ?: settings.sortBy
        )
    }

    val uiState: StateFlow<VaultUiState> = combine(
        coreVaultFlow,
        effectiveSettingsFlow,
        localControlsFlow
    ) { core, settings, controls ->
        val sortedAndFiltered = sortAndFilterVaultItems(
            items = core.items,
            sortBy = settings.sortBy,
            showExtensions = settings.showFileExtensions,
            query = if (controls.isSearchOpen) controls.inScreenQuery else ""
        )
        val validIds = core.items.mapTo(HashSet(core.items.size)) { it.id }
        VaultUiState(
            isLoading = false,
            isVaultUnlocked = core.isUnlocked,
            isPinConfigured = core.isPinConfigured,
            lockoutRemainingSeconds = core.lockoutSeconds,
            settings = settings,
            allItems = core.items,
            filteredItems = sortedAndFiltered,
            isSearchOpen = controls.isSearchOpen,
            inScreenQuery = controls.inScreenQuery,
            importProgress = controls.importProgress,
            isBusy = controls.isBusy,
            selectedIds = controls.selectedIds.filterTo(LinkedHashSet()) { it in validIds }
        )
    }
        .flowOn(dispatchers.default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = VaultUiState(
                isLoading = true,
                isVaultUnlocked = vaultRepository.isVaultUnlocked.value,
                lockoutRemainingSeconds = vaultRepository.lockoutRemainingSeconds.value
            )
        )

    fun toggleSearch() {
        if (isSearchOpenFlow.value) {
            closeSearch()
        } else {
            isSearchOpenFlow.value = true
        }
    }

    fun closeSearch() {
        isSearchOpenFlow.value = false
        inScreenQueryFlow.value = ""
    }

    fun setSearchQuery(query: String) {
        inScreenQueryFlow.value = query
    }

    fun clearSearchQuery() {
        inScreenQueryFlow.value = ""
    }

    fun toggleViewMode() {
        viewModelScope.launch {
            val current = uiState.value.settings.folderView
            val next = if (current == FolderViewMode.GRID) FolderViewMode.LIST else FolderViewMode.GRID
            settingsRepository.setScopedFolderView(SCOPE_KEY, next)
        }
    }

    fun setSortBy(field: SortField) {
        viewModelScope.launch {
            settingsRepository.setScopedSortBy(SCOPE_KEY, field)
        }
    }

    private companion object {
        const val SCOPE_KEY = "vault"
    }

    fun setVaultUnlockMethod(method: VaultUnlockMethod) {
        viewModelScope.launch {
            settingsRepository.setVaultUnlockMethod(method)
        }
    }

    fun setVaultAutoLock(autoLock: VaultAutoLock) {
        viewModelScope.launch {
            settingsRepository.setVaultAutoLock(autoLock)
        }
    }

    fun importFiles(items: List<FileItem>) {
        val validFiles = items.filter { !it.isDirectory }
        if (validFiles.isEmpty()) {
            _effects.tryEmit(VaultUiEffect.ShowToast("Select at least one file to move into the vault"))
            return
        }
        viewModelScope.launch {
            importProgressFlow.value = VaultImportProgress(
                processed = 0,
                total = validFiles.size,
                isRunning = true
            )
            val result = vaultRepository.importFilesToVault(validFiles) { done, total ->
                importProgressFlow.value = VaultImportProgress(
                    processed = done,
                    total = total,
                    isRunning = true
                )
            }
            importProgressFlow.value = null

            when (result) {
                is AppResult.Success -> {
                    val count = result.data
                    val touchedParents = validFiles.map { it.parentPath }.filter { it.isNotBlank() }.distinct()
                    if (touchedParents.isNotEmpty()) {
                        storageRepository.notifyPathsChanged(*touchedParents.toTypedArray())
                    } else {
                        storageRepository.notifyPathsChanged()
                    }
                    val noun = if (count == 1) "file" else "files"
                    _effects.tryEmit(VaultUiEffect.ShowToast("$count $noun moved to the vault"))
                }
                is AppResult.Error -> {
                    _effects.tryEmit(VaultUiEffect.ShowToast(result.message))
                }
            }
        }
    }

    fun toggleSelection(id: Long) {
        val current = selectedIdsFlow.value
        selectedIdsFlow.value = if (id in current) current - id else current + id
    }

    fun selectAll() {
        selectedIdsFlow.value = uiState.value.filteredItems.mapTo(LinkedHashSet()) { it.id }
    }

    fun clearSelection() {
        selectedIdsFlow.value = emptySet()
    }

    fun exportItem(item: VaultItem, destDir: String? = null) {
        viewModelScope.launch {
            isBusyFlow.value = true
            val result = vaultRepository.exportFromVault(item, destDir)
            isBusyFlow.value = false
            when (result) {
                is AppResult.Success -> {
                    val exported = result.data
                    if (exported.parentPath.isNotBlank()) {
                        storageRepository.notifyPathsChanged(exported.parentPath)
                    } else {
                        storageRepository.notifyPathsChanged()
                    }
                    _effects.tryEmit(VaultUiEffect.ShowToast("Moved out of the vault"))
                }
                is AppResult.Error -> {
                    _effects.tryEmit(VaultUiEffect.ShowToast(result.message))
                }
            }
        }
    }

    fun renameItem(item: VaultItem, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            _effects.tryEmit(VaultUiEffect.ShowToast("Enter a valid name"))
            return
        }
        if (trimmed == item.decryptedName) return

        val collision = uiState.value.allItems.any {
            it.id != item.id && it.decryptedName.equals(trimmed, ignoreCase = true)
        }
        if (collision) {
            _effects.tryEmit(VaultUiEffect.ShowToast("That name is already used"))
            return
        }

        viewModelScope.launch {
            isBusyFlow.value = true
            val result = vaultRepository.renameVaultItem(item, trimmed)
            isBusyFlow.value = false
            when (result) {
                is AppResult.Success -> _effects.tryEmit(VaultUiEffect.ShowToast("Renamed"))
                is AppResult.Error -> _effects.tryEmit(VaultUiEffect.ShowToast(result.message))
            }
        }
    }

    fun deleteItemForever(item: VaultItem) {
        viewModelScope.launch {
            isBusyFlow.value = true
            val result = vaultRepository.deleteVaultItemPermanently(item)
            isBusyFlow.value = false
            when (result) {
                is AppResult.Success -> _effects.tryEmit(VaultUiEffect.ShowToast("Deleted forever"))
                is AppResult.Error -> _effects.tryEmit(VaultUiEffect.ShowToast(result.message))
            }
        }
    }

    fun prepareExternalFile(item: VaultItem, mode: ExternalVaultActionMode) {
        viewModelScope.launch {
            isBusyFlow.value = true
            val result = vaultRepository.createEphemeralShareFile(item)
            isBusyFlow.value = false
            when (result) {
                is AppResult.Success -> {
                    _effects.tryEmit(
                        VaultUiEffect.LaunchExternalFile(
                            tempFile = result.data,
                            item = item,
                            mode = mode
                        )
                    )
                }
                is AppResult.Error -> {
                    _effects.tryEmit(VaultUiEffect.ShowToast(result.message))
                }
            }
        }
    }

    fun exportItems(items: List<VaultItem>, destDir: String? = null) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            isBusyFlow.value = true
            var successCount = 0
            var lastError: String? = null
            val changedParents = LinkedHashSet<String>()
            for (item in items) {
                when (val result = vaultRepository.exportFromVault(item, destDir)) {
                    is AppResult.Success -> {
                        successCount++
                        if (result.data.parentPath.isNotBlank()) {
                            changedParents += result.data.parentPath
                        }
                    }
                    is AppResult.Error -> lastError = result.message
                }
            }
            isBusyFlow.value = false
            clearSelection()
            if (changedParents.isNotEmpty()) {
                storageRepository.notifyPathsChanged(*changedParents.toTypedArray())
            } else if (successCount > 0) {
                storageRepository.notifyPathsChanged()
            }
            val msg = when {
                successCount == items.size -> if (destDir == null) {
                    "Restored $successCount ${if (successCount == 1) "item" else "items"}"
                } else {
                    "Moved $successCount ${if (successCount == 1) "item" else "items"} out of the vault"
                }
                successCount > 0 -> "Restored $successCount of ${items.size} items"
                else -> lastError ?: "Failed to restore items"
            }
            _effects.tryEmit(VaultUiEffect.ShowToast(msg))
        }
    }

    fun deleteItemsForever(items: List<VaultItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            isBusyFlow.value = true
            var successCount = 0
            var lastError: String? = null
            for (item in items) {
                when (val result = vaultRepository.deleteVaultItemPermanently(item)) {
                    is AppResult.Success -> successCount++
                    is AppResult.Error -> lastError = result.message
                }
            }
            isBusyFlow.value = false
            clearSelection()
            val msg = when {
                successCount == items.size -> "Deleted $successCount ${if (successCount == 1) "item" else "items"}"
                successCount > 0 -> "Deleted $successCount of ${items.size} items"
                else -> lastError ?: "Failed to delete items"
            }
            _effects.tryEmit(VaultUiEffect.ShowToast(msg))
        }
    }

    fun prepareExternalShareMultiple(items: List<VaultItem>) {
        if (items.isEmpty()) return
        if (items.size == 1) {
            prepareExternalFile(items.first(), ExternalVaultActionMode.SHARE)
            clearSelection()
            return
        }
        viewModelScope.launch {
            isBusyFlow.value = true
            val tempFiles = ArrayList<File>(items.size)
            val succeededItems = ArrayList<VaultItem>(items.size)
            var lastError: String? = null
            items.forEachIndexed { idx, item ->
                when (val result = vaultRepository.createEphemeralShareFile(item, wipePrevious = idx == 0)) {
                    is AppResult.Success -> {
                        tempFiles += result.data
                        succeededItems += item
                    }
                    is AppResult.Error -> lastError = result.message
                }
            }
            isBusyFlow.value = false
            clearSelection()
            if (tempFiles.isNotEmpty()) {
                _effects.tryEmit(
                    VaultUiEffect.LaunchExternalShareMultiple(
                        tempFiles = tempFiles,
                        items = succeededItems
                    )
                )
            } else {
                _effects.tryEmit(VaultUiEffect.ShowToast(lastError ?: "Could not prepare files"))
            }
        }
    }

    fun lockVault() {
        clearSelection()
        closeSearch()
        vaultRepository.lockVault()
    }

    fun onUserInteraction() {
        val now = SystemClock.elapsedRealtime()
        val prev = lastInteractionTickMs.get()
        if (now - prev >= 250L && lastInteractionTickMs.compareAndSet(prev, now)) {
            vaultRepository.onUserInteraction()
        }
    }

    private fun sortAndFilterVaultItems(
        items: List<VaultItem>,
        sortBy: SortField,
        showExtensions: Boolean,
        query: String
    ): List<VaultItem> {
        val trimmedQuery = query.trim().lowercase(Locale.ROOT)
        val comparator = Comparator<VaultItem> { a, b ->
            val primary = when (sortBy) {
                SortField.SIZE -> b.sizeBytes.compareTo(a.sizeBytes)
                SortField.SIZE_SMALLEST -> a.sizeBytes.compareTo(b.sizeBytes)
                SortField.DATE_MODIFIED -> b.addedAtMs.compareTo(a.addedAtMs)
                SortField.DATE_OLDEST -> a.addedAtMs.compareTo(b.addedAtMs)
                SortField.NAME -> NaturalOrderComparator.compare(a.decryptedName, b.decryptedName)
                SortField.NAME_DESC -> NaturalOrderComparator.compare(b.decryptedName, a.decryptedName)
            }
            if (primary != 0) primary else NaturalOrderComparator.compare(a.decryptedName, b.decryptedName)
        }

        return items.asSequence()
            .filter { item ->
                if (trimmedQuery.isEmpty()) {
                    true
                } else {
                    val display = FileFormatters.displayName(
                        rawName = item.decryptedName,
                        isDirectory = false,
                        showExtensions = showExtensions
                    ).lowercase(Locale.ROOT)
                    display.contains(trimmedQuery) ||
                        item.decryptedName.lowercase(Locale.ROOT).contains(trimmedQuery)
                }
            }
            .sortedWith(comparator)
            .toList()
    }
}
