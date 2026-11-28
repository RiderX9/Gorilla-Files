package com.example.files.feature.search

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.domain.model.AppSettings
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.FavoritesRepository
import com.example.files.domain.repository.SearchIndexRepository
import com.example.files.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class SearchUiState(
    val query: String = "",
    val selectedCategory: FileCategory? = null,
    val availableCategories: Set<FileCategory> = emptySet(),
    val recentSearches: List<String> = emptyList(),
    val results: List<FileItem> = emptyList(),
    val isSearching: Boolean = false,
    val isIndexing: Boolean = false,
    val favoritePaths: Set<String> = emptySet(),
    val settings: AppSettings = AppSettings()
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val searchIndexRepository: SearchIndexRepository,
    private val favoritesRepository: FavoritesRepository,
    private val settingsRepository: SettingsRepository,
    private val dispatcherProvider: DispatcherProvider
) : ViewModel() {

    val discoveryScrollPosition = PersistedScrollPosition()
    val resultsScrollPosition = PersistedScrollPosition()

    private val queryFlow = MutableStateFlow("")
    private val selectedCategoryFlow = MutableStateFlow<FileCategory?>(null)

    private val searchResultsFlow = queryFlow
        .debounce(200)
        .distinctUntilChanged()
        .flatMapLatest { query ->
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                flowOf(emptyList())
            } else {
                searchIndexRepository.search(trimmed, null)
            }
        }
        .flowOn(dispatcherProvider.io)

    private data class SearchInputs(
        val query: String,
        val category: FileCategory?,
        val recents: List<String>
    )

    private val inputsFlow = combine(
        queryFlow,
        selectedCategoryFlow,
        searchIndexRepository.observeRecentSearches(5)
    ) { query, category, recents ->
        SearchInputs(query, category, recents)
    }

    val uiState: StateFlow<SearchUiState> = combine(
        inputsFlow,
        searchResultsFlow,
        searchIndexRepository.isIndexing,
        favoritesRepository.observeFavoritePaths(),
        settingsRepository.settings
    ) { inputs, allResults, isIndexing, favPaths, settings ->
        val available = allResults.map { it.category }.toSet()
        val effectiveCategory = inputs.category?.takeIf { it in available }
        val filteredResults = if (effectiveCategory == null) {
            allResults
        } else {
            allResults.filter { it.category == effectiveCategory }
        }
        SearchUiState(
            query = inputs.query,
            selectedCategory = effectiveCategory,
            availableCategories = available,
            recentSearches = inputs.recents,
            results = filteredResults,
            isSearching = inputs.query.trim().isNotEmpty(),
            isIndexing = isIndexing,
            favoritePaths = favPaths,
            settings = settings
        )
    }.flowOn(dispatcherProvider.default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = SearchUiState()
        )

    fun onQueryChange(query: String) {
        queryFlow.value = query
    }

    fun onSelectCategory(category: FileCategory?) {
        selectedCategoryFlow.value = category
    }

    fun onSubmitSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            viewModelScope.launch(dispatcherProvider.io) {
                searchIndexRepository.saveRecentSearch(trimmed)
            }
        }
    }

    fun onSelectRecentSearch(query: String) {
        queryFlow.value = query
        onSubmitSearch(query)
    }

    fun onRemoveRecentSearch(query: String) {
        viewModelScope.launch(dispatcherProvider.io) {
            searchIndexRepository.removeRecentSearch(query)
        }
    }

    fun onClearRecentSearches() {
        viewModelScope.launch(dispatcherProvider.io) {
            searchIndexRepository.clearRecentSearches()
        }
    }
}
