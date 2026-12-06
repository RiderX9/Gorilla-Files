package com.example.files.feature.root

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.NaturalOrderComparator
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.domain.model.AppSettings
import com.example.files.domain.model.FileDetails
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.FolderViewMode
import com.example.files.domain.model.SortField
import com.example.files.domain.repository.RootRepository
import com.example.files.domain.repository.SettingsRepository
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@Immutable
data class RootExplorerUiState(
    val currentPath: String = "/",
    val allItems: List<FileItem> = emptyList(),
    val filteredItems: List<FileItem> = emptyList(),
    val isSystemMountedRw: Boolean = false,
    val isCurrentPathWritable: Boolean = false,
    val isRootGranted: Boolean = false,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isSearchOpen: Boolean = false,
    val inScreenQuery: String = "",
    val inspectDetails: FileDetails? = null,
    val settings: AppSettings = AppSettings()
)

@HiltViewModel
class RootExplorerViewModel @Inject constructor(
    private val rootRepository: RootRepository,
    private val settingsRepository: SettingsRepository,
    private val dispatcherProvider: DispatcherProvider
) : ViewModel() {

    private val listScrollPositions = mutableMapOf<String, PersistedScrollPosition>()
    private val gridScrollPositions = mutableMapOf<String, PersistedScrollPosition>()

    fun listScrollPositionFor(path: String): PersistedScrollPosition =
        listScrollPositions.getOrPut(path) { PersistedScrollPosition() }

    fun gridScrollPositionFor(path: String): PersistedScrollPosition =
        gridScrollPositions.getOrPut(path) { PersistedScrollPosition() }

    private val currentPathFlow = MutableStateFlow("/")
    private val rawItemsFlow = MutableStateFlow<List<FileItem>>(emptyList())
    private val isLoadingFlow = MutableStateFlow(false)
    private val isRefreshingFlow = MutableStateFlow(false)
    private val isSearchOpenFlow = MutableStateFlow(false)
    private val inScreenQueryFlow = MutableStateFlow("")
    private val inspectDetailsFlow = MutableStateFlow<FileDetails?>(null)

    private val _userMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val userMessage: SharedFlow<String> = _userMessage.asSharedFlow()

    private data class RootStatus(
        val path: String,
        val items: List<FileItem>,
        val loading: Boolean,
        val refreshing: Boolean,
        val details: FileDetails?
    )

    private val statusFlow = combine(
        currentPathFlow,
        rawItemsFlow,
        isLoadingFlow,
        isRefreshingFlow,
        inspectDetailsFlow
    ) { path, items, loading, refreshing, details ->
        RootStatus(path, items, loading, refreshing, details)
    }

    private val isCurrentPathWritableFlow = MutableStateFlow(false)

    private data class RootUiControls(
        val searchOpen: Boolean,
        val query: String,
        val mountedRw: Boolean,
        val pathWritable: Boolean,
        val rootAvail: Boolean
    )

    private val controlsFlow = combine(
        isSearchOpenFlow,
        inScreenQueryFlow,
        rootRepository.isSystemMountedRw,
        isCurrentPathWritableFlow,
        rootRepository.isRootAvailable
    ) { searchOpen, query, mountedRw, pathWritable, rootAvail ->
        RootUiControls(searchOpen, query, mountedRw, pathWritable, rootAvail)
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

    val uiState: StateFlow<RootExplorerUiState> = combine(
        statusFlow,
        controlsFlow,
        effectiveSettingsFlow
    ) { status, controls, settings ->
        val filtered = sortAndFilter(status.items, settings, controls.query)
        RootExplorerUiState(
            currentPath = status.path,
            allItems = status.items,
            filteredItems = filtered,
            isSystemMountedRw = controls.mountedRw,
            isCurrentPathWritable = controls.pathWritable,
            isRootGranted = controls.rootAvail,
            isLoading = status.loading,
            isRefreshing = status.refreshing,
            isSearchOpen = controls.searchOpen,
            inScreenQuery = controls.query,
            inspectDetails = status.details,
            settings = settings
        )
    }.flowOn(dispatcherProvider.default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = RootExplorerUiState()
        )

    init {
        viewModelScope.launch(dispatcherProvider.io) {
            rootRepository.requestAndVerifyRoot()
        }
        loadDirectory("/")
    }

    fun requestRootAccess() {
        isLoadingFlow.value = true
        viewModelScope.launch(dispatcherProvider.io) {
            when (val res = rootRepository.requestAndVerifyRoot()) {
                is AppResult.Success -> {
                    if (res.data) {
                        _userMessage.tryEmit("Root access granted")
                        loadDirectory(currentPathFlow.value)
                    } else {
                        _userMessage.tryEmit("Root access was not granted by su")
                    }
                }
                is AppResult.Error -> {
                    _userMessage.tryEmit(res.message)
                }
            }
            isLoadingFlow.value = false
        }
    }

    fun loadDirectory(path: String) {
        currentPathFlow.value = path
        isSearchOpenFlow.value = false
        inScreenQueryFlow.value = ""
        val cached = rootRepository.getCachedDirectory(path)
        if (cached != null && cached.isNotEmpty()) {
            rawItemsFlow.value = cached
            isLoadingFlow.value = false
        } else {
            isLoadingFlow.value = true
        }
        viewModelScope.launch(dispatcherProvider.io) {
            isCurrentPathWritableFlow.value = runCatching { rootRepository.checkMountState(path) }.getOrDefault(false)
            when (val res = rootRepository.listRootDirectory(path)) {
                is AppResult.Success -> {
                    rawItemsFlow.value = res.data
                }
                is AppResult.Error -> {
                    if (cached == null || cached.isEmpty()) {
                        rawItemsFlow.value = emptyList()
                    }
                    _userMessage.tryEmit(res.message)
                }
            }
            isLoadingFlow.value = false
        }
    }

    fun refresh() {
        val path = currentPathFlow.value
        if (isRefreshingFlow.value) return
        viewModelScope.launch(dispatcherProvider.io) {
            isRefreshingFlow.value = true
            try {
                isCurrentPathWritableFlow.value = runCatching { rootRepository.checkMountState(path) }.getOrDefault(false)
                when (val res = rootRepository.listRootDirectory(path)) {
                    is AppResult.Success -> rawItemsFlow.value = res.data
                    is AppResult.Error -> _userMessage.tryEmit(res.message)
                }
            } finally {
                isRefreshingFlow.value = false
            }
        }
    }

    fun navigateUp() {
        val cur = currentPathFlow.value
        if (cur == "/" || cur.isEmpty()) return
        isSearchOpenFlow.value = false
        inScreenQueryFlow.value = ""
        val parent = File(cur).parent ?: "/"
        loadDirectory(parent)
    }

    fun toggleSearch() {
        isSearchOpenFlow.update { !it }
        if (!isSearchOpenFlow.value) {
            inScreenQueryFlow.value = ""
        }
    }

    fun closeSearch() {
        isSearchOpenFlow.value = false
        inScreenQueryFlow.value = ""
    }

    fun onSearchQueryChange(query: String) {
        inScreenQueryFlow.value = query
    }

    fun toggleMountRw() {
        viewModelScope.launch(dispatcherProvider.io) {
            val targetRw = !rootRepository.isSystemMountedRw.value
            when (val res = rootRepository.setSystemMountReadWrite(targetRw)) {
                is AppResult.Success -> {
                    isCurrentPathWritableFlow.value = runCatching {
                        rootRepository.checkMountState(currentPathFlow.value)
                    }.getOrDefault(targetRw)
                    _userMessage.tryEmit(if (targetRw) "/system mounted Read-Write" else "/system mounted Read-Only")
                }
                is AppResult.Error -> {
                    _userMessage.tryEmit(res.message)
                }
            }
        }
    }

    fun createFolder(name: String) {
        viewModelScope.launch(dispatcherProvider.io) {
            when (val res = rootRepository.createRootDirectory(currentPathFlow.value, name)) {
                is AppResult.Success -> {
                    _userMessage.tryEmit("Created folder $name")
                    refresh()
                }
                is AppResult.Error -> {
                    _userMessage.tryEmit(res.message)
                }
            }
        }
    }

    fun createFile(name: String) {
        viewModelScope.launch(dispatcherProvider.io) {
            when (val res = rootRepository.createRootFile(currentPathFlow.value, name)) {
                is AppResult.Success -> {
                    _userMessage.tryEmit("Created file $name")
                    refresh()
                }
                is AppResult.Error -> {
                    _userMessage.tryEmit(res.message)
                }
            }
        }
    }

    fun renameItem(item: FileItem, newName: String) {
        viewModelScope.launch(dispatcherProvider.io) {
            when (val res = rootRepository.renameRootPath(item.path, newName)) {
                is AppResult.Success -> {
                    _userMessage.tryEmit("Renamed to $newName")
                    refresh()
                }
                is AppResult.Error -> {
                    _userMessage.tryEmit("Rename failed: ${res.message}")
                }
            }
        }
    }

    fun deleteItem(item: FileItem) {
        viewModelScope.launch(dispatcherProvider.io) {
            when (val res = rootRepository.deleteRootPath(item.path)) {
                is AppResult.Success -> {
                    _userMessage.tryEmit("Deleted ${item.name}")
                    refresh()
                }
                is AppResult.Error -> {
                    _userMessage.tryEmit("Delete failed: ${res.message}")
                }
            }
        }
    }

    fun inspectItem(item: FileItem) {
        inspectDetailsFlow.value = FileDetails(item = item)
        viewModelScope.launch(dispatcherProvider.io) {
            when (val res = rootRepository.getRootStatDetails(item.path)) {
                is AppResult.Success -> {
                    inspectDetailsFlow.value = res.data
                }
                is AppResult.Error -> {
                    _userMessage.tryEmit("Stat failed: ${res.message}")
                }
            }
        }
    }

    fun dismissInspect() {
        inspectDetailsFlow.value = null
    }

    fun setSortBy(field: SortField) {
        viewModelScope.launch(dispatcherProvider.io) {
            settingsRepository.setScopedSortBy(SCOPE_KEY, field)
        }
    }

    fun setFolderView(mode: FolderViewMode) {
        viewModelScope.launch(dispatcherProvider.io) {
            settingsRepository.setScopedFolderView(SCOPE_KEY, mode)
        }
    }

    private companion object {
        const val SCOPE_KEY = "root"
    }

    private fun sortAndFilter(
        items: List<FileItem>,
        settings: AppSettings,
        query: String
    ): List<FileItem> {
        val trimmed = query.trim()
        val base = if (trimmed.isEmpty()) {
            items
        } else {
            items.filter { item ->
                item.name.contains(trimmed, ignoreCase = true)
            }
        }

        return base.sortedWith { a, b ->
            if (settings.foldersFirst && a.isDirectory != b.isDirectory) {
                return@sortedWith if (a.isDirectory) -1 else 1
            }
            when (settings.sortBy) {
                SortField.NAME -> NaturalOrderComparator.compare(a.name, b.name)
                SortField.NAME_DESC -> NaturalOrderComparator.compare(b.name, a.name)
                SortField.DATE_MODIFIED -> b.lastModifiedMs.compareTo(a.lastModifiedMs)
                SortField.DATE_OLDEST -> a.lastModifiedMs.compareTo(b.lastModifiedMs)
                SortField.SIZE -> b.sizeBytes.compareTo(a.sizeBytes)
                SortField.SIZE_SMALLEST -> a.sizeBytes.compareTo(b.sizeBytes)
            }
        }
    }
}
