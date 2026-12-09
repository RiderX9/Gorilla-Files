package com.example.files.feature.folder

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileItemSorter
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.domain.model.AppSettings
import com.example.files.domain.model.ClipboardMode
import com.example.files.domain.model.ClipboardPayload
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.FolderViewMode
import com.example.files.domain.model.SortField
import com.example.files.domain.repository.FavoritesRepository
import com.example.files.domain.repository.FileOperationManager
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.StorageRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject

@Immutable
sealed interface FolderMode {
    data class Directory(val path: String) : FolderMode
    data class Category(val category: FileCategory) : FolderMode
    data object Recent : FolderMode
}

@Immutable
data class CategoryFolderFilter(
    val path: String,
    val label: String,
    val count: Int
)

@Immutable
data class FolderUiState(
    val mode: FolderMode? = null,
    val rawItems: List<FileItem> = emptyList(),
    val allSortedItems: List<FileItem> = emptyList(),
    val sortedItems: List<FileItem> = emptyList(),
    val folderFilters: List<CategoryFolderFilter> = emptyList(),
    val selectedFolderFilterPath: String? = null,
    val visibleTotalCount: Int = 0,
    val computedTotalBytes: Long? = null,
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val inScreenQuery: String = "",
    val isSearchOpen: Boolean = false,
    val selectedPaths: Set<String> = emptySet(),
    val selectedItems: List<FileItem> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val favoritePaths: Set<String> = emptySet(),
    val clipboard: ClipboardPayload? = null,
    val isRefreshing: Boolean = false
)

@HiltViewModel
class FolderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val storageRepository: StorageRepository,
    private val settingsRepository: SettingsRepository,
    favoritesRepository: FavoritesRepository,
    private val fileOperationManager: FileOperationManager,
    private val dispatcherProvider: DispatcherProvider
) : ViewModel() {

    companion object {
        private val memorySnapshotCache = java.util.concurrent.ConcurrentHashMap<String, List<FileItem>>()
        private val sortedSnapshotCache = java.util.concurrent.ConcurrentHashMap<String, List<FileItem>>()

        fun setCachedItems(category: FileCategory, items: List<FileItem>) {
            memorySnapshotCache["cat_${category.name}"] = items
        }

        fun setCachedRecent(items: List<FileItem>) {
            memorySnapshotCache["recent"] = items
        }

        fun setCachedDirectory(path: String, items: List<FileItem>) {
            memorySnapshotCache["dir_$path"] = items
        }

        private fun modeKey(mode: FolderMode?): String? = when (mode) {
            is FolderMode.Category -> "cat_${mode.category.name}"
            is FolderMode.Directory -> "dir_${mode.path}"
            FolderMode.Recent -> "recent"
            null -> null
        }

        private fun resolveInitialMode(savedStateHandle: SavedStateHandle): FolderMode? {
            val pathArg = savedStateHandle.get<String>("path")
            if (!pathArg.isNullOrBlank()) {
                val decoded = runCatching { URLDecoder.decode(pathArg, StandardCharsets.UTF_8.name()) }.getOrDefault(pathArg)
                return FolderMode.Directory(decoded)
            }
            val categoryArg = savedStateHandle.get<Any>("category")
            when (categoryArg) {
                is FileCategory -> return FolderMode.Category(categoryArg)
                is String -> {
                    if (categoryArg.equals("RECENT", ignoreCase = true)) {
                        return FolderMode.Recent
                    }
                    val parsed = FileCategory.entries.firstOrNull {
                        it.name.equals(categoryArg, ignoreCase = true) ||
                            it.displayName.equals(categoryArg, ignoreCase = true)
                    }
                    if (parsed != null) return FolderMode.Category(parsed)
                }
            }
            return null
        }
    }

    val listScrollPosition = PersistedScrollPosition()
    val gridScrollPosition = PersistedScrollPosition()
    private val _scrollResetVersion = MutableStateFlow(0)
    val scrollResetVersion: StateFlow<Int> = _scrollResetVersion.asStateFlow()

    private val initialTargetMode = resolveInitialMode(savedStateHandle)
    private val _mode = MutableStateFlow<FolderMode?>(initialTargetMode)
    val mode: StateFlow<FolderMode?> = _mode.asStateFlow()

    private val _inScreenQuery = MutableStateFlow("")
    val inScreenQuery: StateFlow<String> = _inScreenQuery.asStateFlow()

    private val _isSearchOpen = MutableStateFlow(false)
    val isSearchOpen: StateFlow<Boolean> = _isSearchOpen.asStateFlow()

    private val _selectedPaths = MutableStateFlow<Set<String>>(emptySet())
    val selectedPaths: StateFlow<Set<String>> = _selectedPaths.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _userSelectedSort = MutableStateFlow<SortField?>(null)
    private val _computedTotalBytes = MutableStateFlow<Long?>(null)
    private val _selectedFolderFilterPath = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch(dispatcherProvider.io) {
            _mode.collect { currentMode ->
                if (currentMode is FolderMode.Directory) {
                    val internalRoot = android.os.Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
                    val normalized = currentMode.path.trimEnd('/')
                    if (normalized == internalRoot) {
                        val breakdown = runCatching { storageRepository.observeStorageBreakdown().first() }.getOrNull()
                        _computedTotalBytes.value = breakdown?.usedBytes
                    } else {
                        _computedTotalBytes.value = null
                        val computed = runCatching {
                            java.io.File(currentMode.path).walkTopDown()
                                .filter { it.isFile }
                                .sumOf { it.length() }
                        }.getOrNull()
                        if (_mode.value == currentMode) {
                            _computedTotalBytes.value = computed
                        }
                    }
                } else {
                    _computedTotalBytes.value = null
                }
            }
        }
    }

    private sealed interface SourceLoadState {
        data object Loading : SourceLoadState
        data class Ready(val result: AppResult<List<FileItem>>) : SourceLoadState
    }

    private data class InteractiveControls(
        val query: String,
        val searchOpen: Boolean,
        val selectedPaths: Set<String>,
        val isRefreshing: Boolean,
        val selectedFolderFilterPath: String?
    )

    private data class EnvironmentSnapshot(
        val settings: AppSettings,
        val favoritePaths: Set<String>,
        val clipboard: ClipboardPayload?
    )

    private var lastKnownItems: List<FileItem> = modeKey(initialTargetMode)?.let { memorySnapshotCache[it] } ?: emptyList()

    private val sourceStateFlow = _mode.flatMapLatest { targetMode ->
        val key = modeKey(targetMode)
        val cached = key?.let { memorySnapshotCache[it] }
        when (targetMode) {
            null -> flowOf<SourceLoadState>(SourceLoadState.Loading)
            is FolderMode.Directory -> storageRepository.observeDirectory(targetMode.path)
                .map<AppResult<List<FileItem>>, SourceLoadState> {
                    if (it is AppResult.Success) {
                        setCachedDirectory(targetMode.path, it.data)
                    }
                    SourceLoadState.Ready(it)
                }
                .let { flow ->
                    if (!cached.isNullOrEmpty()) {
                        flow.onStart { emit(SourceLoadState.Ready(AppResult.Success(cached))) }
                    } else {
                        flow.onStart { emit(SourceLoadState.Loading) }
                    }
                }
            is FolderMode.Category -> storageRepository.observeCategoryFiles(targetMode.category)
                .map<AppResult<List<FileItem>>, SourceLoadState> { SourceLoadState.Ready(it) }
                .let { flow ->
                    if (!cached.isNullOrEmpty()) {
                        flow.onStart { emit(SourceLoadState.Ready(AppResult.Success(cached))) }
                    } else {
                        flow.onStart { emit(SourceLoadState.Loading) }
                    }
                }
            FolderMode.Recent -> storageRepository.observeRecentFiles(limit = 100)
                .map<List<FileItem>, SourceLoadState> { SourceLoadState.Ready(AppResult.Success(it)) }
                .let { flow ->
                    if (!cached.isNullOrEmpty()) {
                        flow.onStart { emit(SourceLoadState.Ready(AppResult.Success(cached))) }
                    } else {
                        flow.onStart { emit(SourceLoadState.Loading) }
                    }
                }
        }
    }.flowOn(dispatcherProvider.io)

    private val controlsFlow = combine(
        _inScreenQuery,
        _isSearchOpen,
        _selectedPaths,
        _isRefreshing,
        _selectedFolderFilterPath
    ) { query, searchOpen, selected, refreshing, folderFilterPath ->
        InteractiveControls(
            query = query,
            searchOpen = searchOpen,
            selectedPaths = selected,
            isRefreshing = refreshing,
            selectedFolderFilterPath = folderFilterPath
        )
    }

    private val scopedOverridesFlow = _mode.flatMapLatest { m ->
        val key = modeKey(m)
        if (key == null) {
            flowOf(null to null)
        } else {
            combine(
                settingsRepository.observeScopedFolderView(key),
                settingsRepository.observeScopedSortBy(key)
            ) { v, s -> v to s }
        }
    }

    private val environmentFlow = combine(
        _mode,
        settingsRepository.settings,
        favoritesRepository.observeFavoritePaths(),
        fileOperationManager.clipboard,
        scopedOverridesFlow
    ) { currentMode, settings, favoritePaths, clipboard, (scopedView, scopedSort) ->
        EnvironmentSnapshot(
            settings = settings.copy(
                folderView = scopedView ?: settings.folderView,
                sortBy = scopedSort ?: defaultSortFor(currentMode, settings.sortBy)
            ),
            favoritePaths = favoritePaths,
            clipboard = clipboard
        )
    }

    val uiState: StateFlow<FolderUiState> = combine(
        _mode,
        sourceStateFlow,
        controlsFlow,
        environmentFlow,
        combine(_userSelectedSort, _computedTotalBytes) { sort, bytes -> sort to bytes }
    ) { currentMode, sourceState, controls, env, (userSort, computedBytes) ->
        val rawItems: List<FileItem>
        val loading: Boolean
        val error: String?

        when (sourceState) {
            SourceLoadState.Loading -> {
                rawItems = lastKnownItems
                loading = lastKnownItems.isEmpty()
                error = null
            }
            is SourceLoadState.Ready -> {
                when (val res = sourceState.result) {
                    is AppResult.Success -> {
                        rawItems = res.data
                        lastKnownItems = res.data
                        modeKey(currentMode)?.let { memorySnapshotCache[it] = res.data }
                        loading = false
                        error = null
                    }
                    is AppResult.Error -> {
                        rawItems = lastKnownItems
                        loading = false
                        error = res.message
                    }
                }
            }
        }

        val effectiveSortBy = userSort ?: env.settings.sortBy

        val folderFilters = computeCategoryFolderFilters(
            mode = currentMode,
            rawItems = rawItems,
            showHiddenFiles = env.settings.showHiddenFiles
        )

        val activeFolderFilterPath = if (
            currentMode is FolderMode.Category &&
            controls.selectedFolderFilterPath != null &&
            folderFilters.any { it.path == controls.selectedFolderFilterPath }
        ) {
            controls.selectedFolderFilterPath
        } else {
            null
        }

        val itemsForFilter = if (activeFolderFilterPath != null) {
            rawItems.filter { it.parentPath == activeFolderFilterPath }
        } else {
            rawItems
        }

        val visibleTotal = itemsForFilter.count { env.settings.showHiddenFiles || !it.isHidden }
        val allSorted = FileItemSorter.sortAndFilter(
            items = rawItems,
            sortBy = effectiveSortBy,
            foldersFirst = env.settings.foldersFirst,
            showHidden = env.settings.showHiddenFiles,
            inScreenQuery = if (controls.searchOpen) controls.query else "",
            showExtensions = env.settings.showFileExtensions
        )
        val sorted = if (activeFolderFilterPath != null) {
            allSorted.filter { it.parentPath == activeFolderFilterPath }
        } else {
            allSorted
        }
        if (!controls.searchOpen || controls.query.isBlank()) {
            modeKey(currentMode)?.let { sortedSnapshotCache[it] = allSorted }
        }

        val validPaths = sorted.mapTo(HashSet(sorted.size)) { it.path }
        val activeSelectedPaths = controls.selectedPaths.intersect(validPaths)
        val activeSelectedItems = if (activeSelectedPaths.isEmpty()) {
            emptyList()
        } else {
            sorted.filter { it.path in activeSelectedPaths }
        }

        FolderUiState(
            mode = currentMode,
            rawItems = rawItems,
            allSortedItems = allSorted,
            sortedItems = sorted,
            folderFilters = folderFilters,
            selectedFolderFilterPath = activeFolderFilterPath,
            visibleTotalCount = visibleTotal,
            computedTotalBytes = computedBytes,
            isLoading = loading,
            errorMessage = error,
            inScreenQuery = controls.query,
            isSearchOpen = controls.searchOpen,
            selectedPaths = activeSelectedPaths,
            selectedItems = activeSelectedItems,
            settings = env.settings.copy(sortBy = effectiveSortBy),
            favoritePaths = env.favoritePaths,
            clipboard = env.clipboard,
            isRefreshing = controls.isRefreshing
        )
    }
        .flowOn(dispatcherProvider.default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = run {
                val defaultSettings = AppSettings()
                val initialSort = defaultSortFor(initialTargetMode, defaultSettings.sortBy)
                val initialSorted = modeKey(initialTargetMode)?.let { sortedSnapshotCache[it] }
                    ?: if (lastKnownItems.isEmpty()) {
                        emptyList()
                    } else {
                        FileItemSorter.sortAndFilter(
                            items = lastKnownItems,
                            sortBy = initialSort,
                            foldersFirst = defaultSettings.foldersFirst,
                            showHidden = defaultSettings.showHiddenFiles,
                            inScreenQuery = "",
                            showExtensions = defaultSettings.showFileExtensions
                        )
                    }
                val initialFolderFilters = computeCategoryFolderFilters(
                    mode = initialTargetMode,
                    rawItems = lastKnownItems,
                    showHiddenFiles = defaultSettings.showHiddenFiles
                )
                FolderUiState(
                    mode = initialTargetMode,
                    rawItems = lastKnownItems,
                    allSortedItems = initialSorted,
                    sortedItems = initialSorted,
                    folderFilters = initialFolderFilters,
                    visibleTotalCount = initialSorted.size,
                    isLoading = lastKnownItems.isEmpty(),
                    settings = defaultSettings.copy(sortBy = initialSort)
                )
            }
        )

    private fun computeCategoryFolderFilters(
        mode: FolderMode?,
        rawItems: List<FileItem>,
        showHiddenFiles: Boolean
    ): List<CategoryFolderFilter> {
        if (mode !is FolderMode.Category || rawItems.isEmpty()) return emptyList()
        return rawItems
            .asSequence()
            .filter { showHiddenFiles || !it.isHidden }
            .groupBy { it.parentPath }
            .map { (parentPath, group) ->
                val label = java.io.File(parentPath).name
                    .ifBlank { group.firstOrNull()?.parentDisplayName.orEmpty() }
                    .ifBlank { "Internal storage" }
                CategoryFolderFilter(
                    path = parentPath,
                    label = label,
                    count = group.size
                )
            }
            .sortedWith(
                compareByDescending<CategoryFolderFilter> { it.count }
                    .thenBy { it.label.lowercase() }
            )
    }

    private fun defaultSortFor(mode: FolderMode?, fallback: SortField): SortField = when (mode) {
        is FolderMode.Category -> when (mode.category) {
            FileCategory.IMAGES,
            FileCategory.VIDEOS,
            FileCategory.AUDIO,
            FileCategory.DOCUMENTS,
            FileCategory.DOWNLOADS -> SortField.DATE_MODIFIED
            else -> fallback
        }
        FolderMode.Recent -> SortField.DATE_MODIFIED
        else -> fallback
    }

    val selectedItems: StateFlow<List<FileItem>> = uiState
        .map { it.selectedItems }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    fun bindTarget(path: String?, category: FileCategory?) {
        val nextMode = when {
            !path.isNullOrBlank() -> FolderMode.Directory(path)
            category != null -> FolderMode.Category(category)
            else -> return
        }
        if (_mode.value != nextMode) {
            _mode.value = nextMode
            _selectedPaths.value = emptySet()
            _selectedFolderFilterPath.value = null
            _isSearchOpen.value = false
            _inScreenQuery.value = ""
        }
    }

    fun selectFolderFilter(path: String?) {
        _selectedFolderFilterPath.value = path
    }

    fun loadTarget(path: String?, category: FileCategory?) {
        bindTarget(path = path, category = category)
    }

    fun enterSelection(item: FileItem) {
        _selectedPaths.value = setOf(item.path)
    }

    fun toggleSelection(item: FileItem) {
        _selectedPaths.update { current ->
            if (item.path in current) current - item.path else current + item.path
        }
    }

    fun toggleGroupSelection(items: List<FileItem>) {
        val groupPaths = items.mapTo(LinkedHashSet()) { it.path }
        if (groupPaths.isEmpty()) return
        _selectedPaths.update { current ->
            if (current.containsAll(groupPaths)) current - groupPaths else current + groupPaths
        }
    }

    fun selectAll() {
        val allPaths = uiState.value.sortedItems.mapTo(LinkedHashSet()) { it.path }
        _selectedPaths.update { current ->
            if (allPaths.isNotEmpty() && current.containsAll(allPaths)) emptySet() else allPaths
        }
    }

    fun clearSelection() {
        _selectedPaths.value = emptySet()
    }

    fun openSearch() {
        _isSearchOpen.value = true
    }

    fun closeSearch() {
        _isSearchOpen.value = false
        _inScreenQuery.value = ""
    }

    fun toggleSearch() {
        if (_isSearchOpen.value) {
            closeSearch()
        } else {
            openSearch()
        }
    }

    fun onSearchQueryChange(query: String) {
        _inScreenQuery.value = query
    }

    fun refresh(onFinished: (() -> Unit)? = null) {
        if (_isRefreshing.value) return
        viewModelScope.launch(dispatcherProvider.io) {
            _isRefreshing.value = true
            try {
                when (val currentMode = _mode.value) {
                    is FolderMode.Directory -> storageRepository.notifyPathsChanged(currentMode.path)
                    is FolderMode.Category -> {
                        runCatching { storageRepository.refreshStorageBreakdown() }
                        storageRepository.notifyPathsChanged()
                    }
                    FolderMode.Recent -> storageRepository.notifyPathsChanged()
                    null -> Unit
                }
                delay(450L)
            } finally {
                _isRefreshing.value = false
                onFinished?.let { callback ->
                    kotlinx.coroutines.withContext(dispatcherProvider.main) {
                        callback()
                    }
                }
            }
        }
    }

    fun setSortBy(field: SortField) {
        if (_userSelectedSort.value != field) {
            listScrollPosition.reset()
            gridScrollPosition.reset()
            _scrollResetVersion.update { it + 1 }
        }
        _userSelectedSort.value = field
        viewModelScope.launch(dispatcherProvider.io) {
            modeKey(_mode.value)?.let { key ->
                settingsRepository.setScopedSortBy(key, field)
            }
        }
    }

    fun toggleViewMode() {
        viewModelScope.launch(dispatcherProvider.io) {
            val current = uiState.value.settings.folderView
            val next = if (current == FolderViewMode.GRID) FolderViewMode.LIST else FolderViewMode.GRID
            modeKey(_mode.value)?.let { key ->
                settingsRepository.setScopedFolderView(key, next)
            }
        }
    }

    fun toggleShowHiddenFiles() {
        viewModelScope.launch(dispatcherProvider.io) {
            settingsRepository.setShowHiddenFiles(!uiState.value.settings.showHiddenFiles)
        }
    }

    fun pasteHere() {
        val dirMode = _mode.value as? FolderMode.Directory ?: return
        val clip = fileOperationManager.clipboard.value ?: return
        if (clip.items.isEmpty()) return
        val isMove = clip.mode == ClipboardMode.CUT
        fileOperationManager.enqueueCopyOrMove(
            items = clip.items,
            destinationDirPath = dirMode.path,
            isMove = isMove
        )
        if (isMove) {
            fileOperationManager.clearClipboard()
        }
    }
}
