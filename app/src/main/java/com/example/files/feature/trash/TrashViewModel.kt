package com.example.files.feature.trash

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileFormatters
import com.example.files.core.common.NaturalOrderComparator
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.core.designsystem.component.PopupMenuAction
import com.example.files.core.designsystem.component.SelectionBarAction
import com.example.files.domain.model.AppSettings
import com.example.files.domain.model.ConflictAction
import com.example.files.domain.model.ConflictDecision
import com.example.files.domain.model.ConflictRequest
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.FolderViewMode
import com.example.files.domain.model.SortField
import com.example.files.domain.model.TrashItem
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.TrashRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

fun TrashItem.toFileItem(): FileItem = FileItem(
    id = "trash:$id",
    name = name,
    path = trashPath,
    parentPath = originalPath.substringBeforeLast('/', ""),
    parentDisplayName = originalParentLabel,
    isDirectory = isDirectory,
    sizeBytes = sizeBytes,
    lastModifiedMs = deletedAtMs,
    mimeType = mimeType,
    category = category,
    isHidden = name.startsWith("."),
    volumeId = volumeId
)

@Immutable
data class TrashUiState(
    val allItems: List<TrashItem> = emptyList(),
    val filteredItems: List<TrashItem> = emptyList(),
    val totalBytes: Long = 0L,
    val settings: AppSettings = AppSettings(),
    val isSearchOpen: Boolean = false,
    val inScreenQuery: String = "",
    val selectedIds: Set<Long> = emptySet(),
    val activeConflict: ConflictRequest? = null,
    val pendingDeleteIds: List<Long>? = null,
    val isEmptyTrashConfirmOpen: Boolean = false,
    val isWorking: Boolean = false,
    val isInitialLoading: Boolean = true
)

@HiltViewModel
class TrashViewModel @Inject constructor(
    private val trashRepository: TrashRepository,
    private val settingsRepository: SettingsRepository,
    private val dispatcherProvider: DispatcherProvider
) : ViewModel() {

    val listScrollPosition = PersistedScrollPosition()
    val gridScrollPosition = PersistedScrollPosition()

    private data class PendingConflictState(
        val request: ConflictRequest,
        val deferred: CompletableDeferred<ConflictDecision>
    )

    private data class ScreenControls(
        val isSearchOpen: Boolean,
        val query: String,
        val selectedIds: Set<Long>,
        val isWorking: Boolean
    )

    private data class DialogControls(
        val pendingConflict: PendingConflictState?,
        val pendingDeleteIds: List<Long>?,
        val isEmptyTrashConfirmOpen: Boolean
    )

    private val _isSearchOpen = MutableStateFlow(false)
    val isSearchOpen: StateFlow<Boolean> = _isSearchOpen.asStateFlow()

    private val _inScreenQuery = MutableStateFlow("")
    val inScreenQuery: StateFlow<String> = _inScreenQuery.asStateFlow()

    private val _selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedIds: StateFlow<Set<Long>> = _selectedIds.asStateFlow()

    private val _pendingConflict = MutableStateFlow<PendingConflictState?>(null)
    private val _pendingDeleteIds = MutableStateFlow<List<Long>?>(null)
    private val _isEmptyTrashConfirmOpen = MutableStateFlow(false)
    private val _isWorking = MutableStateFlow(false)

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private val screenControlsFlow = combine(
        _isSearchOpen,
        _inScreenQuery,
        _selectedIds,
        _isWorking
    ) { searchOpen, query, selected, working ->
        ScreenControls(
            isSearchOpen = searchOpen,
            query = query,
            selectedIds = selected,
            isWorking = working
        )
    }

    private val dialogControlsFlow = combine(
        _pendingConflict,
        _pendingDeleteIds,
        _isEmptyTrashConfirmOpen
    ) { conflict, deleteIds, emptyConfirm ->
        DialogControls(
            pendingConflict = conflict,
            pendingDeleteIds = deleteIds,
            isEmptyTrashConfirmOpen = emptyConfirm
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

    val uiState: StateFlow<TrashUiState> = combine(
        trashRepository.observeTrashItems(),
        effectiveSettingsFlow,
        screenControlsFlow,
        dialogControlsFlow
    ) { items, settings, controls, dialogs ->
        val queryTrimmed = if (controls.isSearchOpen) {
            controls.query.trim().lowercase(Locale.ROOT)
        } else {
            ""
        }

        val comparator = Comparator<TrashItem> { a, b ->
            if (settings.foldersFirst && a.isDirectory != b.isDirectory) {
                return@Comparator if (a.isDirectory) -1 else 1
            }
            val primary = when (settings.sortBy) {
                SortField.SIZE -> b.sizeBytes.compareTo(a.sizeBytes)
                SortField.SIZE_SMALLEST -> a.sizeBytes.compareTo(b.sizeBytes)
                SortField.DATE_MODIFIED -> b.deletedAtMs.compareTo(a.deletedAtMs)
                SortField.DATE_OLDEST -> a.deletedAtMs.compareTo(b.deletedAtMs)
                SortField.NAME -> NaturalOrderComparator.compare(a.name, b.name)
                SortField.NAME_DESC -> NaturalOrderComparator.compare(b.name, a.name)
            }
            if (primary != 0) primary else NaturalOrderComparator.compare(a.name, b.name)
        }

        val filtered = items.asSequence()
            .filter { settings.showHiddenFiles || !it.name.startsWith(".") }
            .filter { item ->
                if (queryTrimmed.isEmpty()) {
                    true
                } else {
                    val disp = FileFormatters.displayName(
                        rawName = item.name,
                        isDirectory = item.isDirectory,
                        showExtensions = settings.showFileExtensions
                    ).lowercase(Locale.ROOT)
                    disp.contains(queryTrimmed) || item.name.lowercase(Locale.ROOT).contains(queryTrimmed)
                }
            }
            .sortedWith(comparator)
            .toList()

        val validIds = filtered.mapTo(HashSet(filtered.size)) { it.id }
        val activeSelectedIds = controls.selectedIds.intersect(validIds)

        TrashUiState(
            allItems = items,
            filteredItems = filtered,
            totalBytes = items.sumOf { it.sizeBytes },
            settings = settings,
            isSearchOpen = controls.isSearchOpen,
            inScreenQuery = controls.query,
            selectedIds = activeSelectedIds,
            activeConflict = dialogs.pendingConflict?.request,
            pendingDeleteIds = dialogs.pendingDeleteIds,
            isEmptyTrashConfirmOpen = dialogs.isEmptyTrashConfirmOpen,
            isWorking = controls.isWorking,
            isInitialLoading = false
        )
    }
        .flowOn(dispatcherProvider.default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = TrashUiState()
        )

    val selectionBarActions: StateFlow<List<SelectionBarAction>> = uiState
        .map { state ->
            if (state.selectedIds.isEmpty()) {
                emptyList()
            } else {
                val ids = state.selectedIds.toList()
                listOf(
                    SelectionBarAction(
                        label = "Restore",
                        icon = FilesIcons.Restore,
                        onClick = { restoreItems(ids) }
                    ),
                    SelectionBarAction(
                        label = "Delete forever",
                        icon = FilesIcons.Trash,
                        isDestructive = true,
                        onClick = { requestDeleteForever(ids) }
                    )
                )
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val moreSelectionMenuActions: StateFlow<List<PopupMenuAction>> = uiState
        .map { state ->
            if (state.selectedIds.isEmpty()) {
                emptyList()
            } else {
                val allSelected = state.filteredItems.isNotEmpty() &&
                    state.selectedIds.size == state.filteredItems.size
                listOf(
                    PopupMenuAction(
                        label = if (allSelected) "Deselect all" else "Select all",
                        onClick = ::selectAll
                    )
                )
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    fun openSearch() {
        _isSearchOpen.value = true
    }

    fun closeSearch() {
        _isSearchOpen.value = false
        _inScreenQuery.value = ""
    }

    fun toggleSearch() {
        if (_isSearchOpen.value) closeSearch() else openSearch()
    }

    fun onSearchQueryChange(query: String) {
        _inScreenQuery.value = query
    }

    fun enterSelection(id: Long) {
        _selectedIds.value = setOf(id)
    }

    fun toggleSelection(id: Long) {
        _selectedIds.update { current ->
            if (id in current) current - id else current + id
        }
    }

    fun selectAll() {
        val allIds = uiState.value.filteredItems.mapTo(LinkedHashSet()) { it.id }
        _selectedIds.update { current ->
            if (allIds.isNotEmpty() && current.containsAll(allIds)) emptySet() else allIds
        }
    }

    fun clearSelection() {
        _selectedIds.value = emptySet()
    }

    fun toggleViewMode() {
        viewModelScope.launch(dispatcherProvider.io) {
            val current = uiState.value.settings.folderView
            val next = if (current == FolderViewMode.GRID) FolderViewMode.LIST else FolderViewMode.GRID
            settingsRepository.setScopedFolderView(SCOPE_KEY, next)
        }
    }

    fun setSortBy(field: SortField) {
        viewModelScope.launch(dispatcherProvider.io) {
            settingsRepository.setScopedSortBy(SCOPE_KEY, field)
        }
    }

    private companion object {
        const val SCOPE_KEY = "trash"
    }

    fun requestDeleteForever(ids: List<Long>) {
        if (ids.isEmpty()) return
        _pendingDeleteIds.value = ids
    }

    fun dismissDeleteConfirmation() {
        _pendingDeleteIds.value = null
    }

    fun requestEmptyTrash() {
        if (uiState.value.allItems.isEmpty()) return
        _isEmptyTrashConfirmOpen.value = true
    }

    fun dismissEmptyTrashConfirmation() {
        _isEmptyTrashConfirmOpen.value = false
    }

    fun resolveConflict(decision: ConflictDecision) {
        _pendingConflict.value?.deferred?.complete(decision)
    }

    fun cancelConflictAsSkip() {
        _pendingConflict.value?.deferred?.complete(
            ConflictDecision(action = ConflictAction.SKIP, applyToAll = false)
        )
    }

    fun restoreItems(ids: List<Long>) {
        if (ids.isEmpty() || _isWorking.value) return
        viewModelScope.launch(dispatcherProvider.io) {
            _isWorking.value = true
            var stickyDecision: ConflictDecision? = null
            try {
                val result = trashRepository.restoreItems(ids) { conflictReq ->
                    val existing = stickyDecision
                    if (existing != null) {
                        existing
                    } else {
                        val deferred = CompletableDeferred<ConflictDecision>()
                        _pendingConflict.value = PendingConflictState(conflictReq, deferred)
                        try {
                            val chosen = deferred.await()
                            if (chosen.applyToAll) {
                                stickyDecision = chosen
                            }
                            chosen
                        } finally {
                            _pendingConflict.value = null
                        }
                    }
                }
                _selectedIds.value = emptySet()
                when (result) {
                    is AppResult.Success -> {
                        val restoredCount = result.data
                        val msg = when {
                            restoredCount <= 0 -> "Skipped existing items"
                            restoredCount == 1 -> "1 item restored"
                            else -> "$restoredCount items restored"
                        }
                        _toastEvents.tryEmit(msg)
                    }
                    is AppResult.Error -> {
                        _toastEvents.tryEmit(result.message)
                    }
                }
            } finally {
                _pendingConflict.value = null
                _isWorking.value = false
            }
        }
    }

    fun restoreAll() {
        val allIds = uiState.value.allItems.map { it.id }
        restoreItems(allIds)
    }

    fun deleteForever(ids: List<Long>) {
        if (ids.isEmpty() || _isWorking.value) return
        _pendingDeleteIds.value = null
        viewModelScope.launch(dispatcherProvider.io) {
            _isWorking.value = true
            try {
                when (val result = trashRepository.deleteForever(ids)) {
                    is AppResult.Success -> {
                        _selectedIds.update { it - ids.toSet() }
                        _toastEvents.tryEmit("Deleted forever")
                    }
                    is AppResult.Error -> {
                        _toastEvents.tryEmit(result.message)
                    }
                }
            } finally {
                _isWorking.value = false
            }
        }
    }

    fun emptyTrash() {
        if (_isWorking.value) return
        _isEmptyTrashConfirmOpen.value = false
        viewModelScope.launch(dispatcherProvider.io) {
            _isWorking.value = true
            try {
                when (val result = trashRepository.emptyTrash()) {
                    is AppResult.Success -> {
                        _selectedIds.value = emptySet()
                        _toastEvents.tryEmit("Recycle bin emptied")
                    }
                    is AppResult.Error -> {
                        _toastEvents.tryEmit(result.message)
                    }
                }
            } finally {
                _isWorking.value = false
            }
        }
    }
}
