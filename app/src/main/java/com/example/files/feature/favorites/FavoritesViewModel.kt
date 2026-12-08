package com.example.files.feature.favorites

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.NaturalOrderComparator
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.domain.model.AppSettings
import com.example.files.domain.model.FavoriteItem
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.FolderViewMode
import com.example.files.domain.model.SortField
import com.example.files.domain.repository.FavoritesRepository
import com.example.files.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

@Immutable
data class FavoritesUiState(
    val allItems: List<FavoriteItem> = emptyList(),
    val filteredItems: List<FavoriteItem> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val isSearchOpen: Boolean = false,
    val inScreenQuery: String = "",
    val selectedPaths: Set<String> = emptySet(),
    val isInitialLoading: Boolean = true
)

@HiltViewModel
class FavoritesViewModel @Inject constructor(
    private val favoritesRepository: FavoritesRepository,
    private val settingsRepository: SettingsRepository,
    private val dispatcherProvider: DispatcherProvider
) : ViewModel() {

    val listScrollPosition = PersistedScrollPosition()
    val gridScrollPosition = PersistedScrollPosition()

    private val isSearchOpenFlow = MutableStateFlow(false)
    private val inScreenQueryFlow = MutableStateFlow("")
    private val selectedPathsFlow = MutableStateFlow<Set<String>>(emptySet())

    private val _userMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val userMessage: SharedFlow<String> = _userMessage.asSharedFlow()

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

    val uiState: StateFlow<FavoritesUiState> = combine(
        favoritesRepository.observeFavorites(),
        effectiveSettingsFlow,
        isSearchOpenFlow,
        inScreenQueryFlow,
        selectedPathsFlow
    ) { items, settings, isSearchOpen, query, selected ->
        val filtered = sortAndFilter(items, settings, query)
        FavoritesUiState(
            allItems = items,
            filteredItems = filtered,
            settings = settings,
            isSearchOpen = isSearchOpen,
            inScreenQuery = query,
            selectedPaths = selected,
            isInitialLoading = false
        )
    }.flowOn(dispatcherProvider.default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = FavoritesUiState()
        )

    private fun sortAndFilter(
        items: List<FavoriteItem>,
        settings: AppSettings,
        query: String
    ): List<FavoriteItem> {
        val trimmed = query.trim()
        val base = if (trimmed.isEmpty()) {
            items
        } else {
            items.filter { item ->
                item.displayName.contains(trimmed, ignoreCase = true) ||
                    item.path.contains(trimmed, ignoreCase = true)
            }
        }

        return base.sortedWith { a, b ->
            if (settings.foldersFirst && a.isDirectory != b.isDirectory) {
                return@sortedWith if (a.isDirectory) -1 else 1
            }
            when (settings.sortBy) {
                SortField.NAME -> NaturalOrderComparator.compare(a.displayName, b.displayName)
                SortField.NAME_DESC -> NaturalOrderComparator.compare(b.displayName, a.displayName)
                SortField.DATE_MODIFIED -> b.addedAtMs.compareTo(a.addedAtMs)
                SortField.DATE_OLDEST -> a.addedAtMs.compareTo(b.addedAtMs)
                SortField.SIZE -> (b.resolvedItem?.sizeBytes ?: 0L).compareTo(a.resolvedItem?.sizeBytes ?: 0L)
                SortField.SIZE_SMALLEST -> (a.resolvedItem?.sizeBytes ?: 0L).compareTo(b.resolvedItem?.sizeBytes ?: 0L)
            }
        }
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

    fun enterSelection(path: String) {
        selectedPathsFlow.update { setOf(path) }
    }

    fun toggleSelection(path: String) {
        selectedPathsFlow.update { current ->
            if (current.contains(path)) current - path else current + path
        }
    }

    fun selectAll() {
        val all = uiState.value.filteredItems.map { it.path }.toSet()
        selectedPathsFlow.update { cur ->
            if (all.isNotEmpty() && cur.containsAll(all)) emptySet() else all
        }
    }

    fun clearSelection() {
        selectedPathsFlow.value = emptySet()
    }

    fun removeFavorite(path: String) {
        viewModelScope.launch(dispatcherProvider.io) {
            favoritesRepository.removeFavorites(listOf(path))
            selectedPathsFlow.update { it - path }
            _userMessage.tryEmit("Removed from favorites")
        }
    }

    fun removeSelectedFavorites() {
        val targets = selectedPathsFlow.value.toList()
        if (targets.isEmpty()) return
        viewModelScope.launch(dispatcherProvider.io) {
            favoritesRepository.removeFavorites(targets)
            clearSelection()
            _userMessage.tryEmit("Removed ${targets.size} bookmark${if (targets.size == 1) "" else "s"}")
        }
    }

    fun setFolderView(mode: FolderViewMode) {
        viewModelScope.launch(dispatcherProvider.io) {
            settingsRepository.setScopedFolderView(SCOPE_KEY, mode)
        }
    }

    fun setSortBy(field: SortField) {
        viewModelScope.launch(dispatcherProvider.io) {
            settingsRepository.setScopedSortBy(SCOPE_KEY, field)
        }
    }

    private companion object {
        const val SCOPE_KEY = "favorites"
    }
}
