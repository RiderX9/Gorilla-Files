package com.example.files.feature.cleaner

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.domain.model.CleanerCandidate
import com.example.files.domain.model.CleanerCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.StorageBreakdown
import com.example.files.domain.repository.CleanerRepository
import com.example.files.domain.repository.StorageRepository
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
import javax.inject.Inject

@Immutable
data class CleanerUiState(
    val isScanning: Boolean = false,
    val progressFraction: Float = 0f,
    val stageLabel: String = "",
    val candidates: List<CleanerCandidate> = emptyList(),
    val selectedPaths: Set<String> = emptySet(),
    val totalSelectedBytes: Long = 0L,
    val isCleaning: Boolean = false,
    val storageBreakdown: StorageBreakdown? = null
)

@HiltViewModel
class CleanerViewModel @Inject constructor(
    private val cleanerRepository: CleanerRepository,
    private val storageRepository: StorageRepository,
    private val dispatcherProvider: DispatcherProvider
) : ViewModel() {

    val listScrollPosition = PersistedScrollPosition()

    private val selectedPathsFlow = MutableStateFlow<Set<String>>(emptySet())
    private val isCleaningFlow = MutableStateFlow(false)

    private val _userMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val userMessage: SharedFlow<String> = _userMessage.asSharedFlow()

    val uiState: StateFlow<CleanerUiState> = combine(
        cleanerRepository.scanState,
        selectedPathsFlow,
        isCleaningFlow,
        storageRepository.observeStorageBreakdown()
    ) { scanState, selectedPaths, isCleaning, breakdown ->
        val candidateMap = scanState.candidates.associateBy { it.file.path }
        val selectedBytes = selectedPaths.sumOf { path -> candidateMap[path]?.file?.sizeBytes ?: 0L }

        CleanerUiState(
            isScanning = scanState.isScanning,
            progressFraction = scanState.progressFraction,
            stageLabel = scanState.stageLabel,
            candidates = scanState.candidates,
            selectedPaths = selectedPaths,
            totalSelectedBytes = selectedBytes,
            isCleaning = isCleaning,
            storageBreakdown = breakdown
        )
    }.flowOn(dispatcherProvider.default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = CleanerUiState()
        )

    init {
        startScan()
    }

    fun startScan() {
        viewModelScope.launch(dispatcherProvider.io) {
            cleanerRepository.runScan()
            // Auto-select items that are marked defaultSelected
            val autoSelected = cleanerRepository.scanState.value.candidates
                .filter { it.defaultSelected }
                .map { it.file.path }
                .toSet()
            selectedPathsFlow.value = autoSelected
        }
    }

    fun toggleCandidate(path: String) {
        selectedPathsFlow.update { current ->
            if (current.contains(path)) current - path else current + path
        }
    }

    fun toggleCategory(category: CleanerCategory) {
        val catCandidates = uiState.value.candidates.filter { it.category == category }
        val catPaths = catCandidates.map { it.file.path }.toSet()
        val allSelected = catPaths.all { selectedPathsFlow.value.contains(it) }

        selectedPathsFlow.update { current ->
            if (allSelected) current - catPaths else current + catPaths
        }
    }

    fun selectAll() {
        val all = uiState.value.candidates.filter { !it.isOriginalInGroup }.map { it.file.path }.toSet()
        selectedPathsFlow.value = all
    }

    fun clearSelection() {
        selectedPathsFlow.value = emptySet()
    }

    fun cleanSelected(moveToTrash: Boolean) {
        val selectedPaths = selectedPathsFlow.value
        if (selectedPaths.isEmpty()) return

        val candidateMap = uiState.value.candidates.associateBy { it.file.path }
        val filesToClean: List<FileItem> = selectedPaths.mapNotNull { candidateMap[it]?.file }

        isCleaningFlow.value = true
        viewModelScope.launch(dispatcherProvider.io) {
            when (val res = cleanerRepository.cleanSelected(filesToClean, moveToTrash)) {
                is AppResult.Success -> {
                    val freedMb = res.data / (1024 * 1024)
                    _userMessage.tryEmit("Cleaned $freedMb MB")
                    selectedPathsFlow.value = emptySet()
                    cleanerRepository.runScan()
                    storageRepository.refreshStorageBreakdown()
                }
                is AppResult.Error -> {
                    _userMessage.tryEmit("Cleanup error: ${res.message}")
                }
            }
            isCleaningFlow.value = false
        }
    }

    fun cleanItems(items: List<FileItem>, moveToTrash: Boolean = false, onDone: (String) -> Unit) {
        if (items.isEmpty()) return
        isCleaningFlow.value = true
        viewModelScope.launch(dispatcherProvider.io) {
            val msg = when (val res = cleanerRepository.cleanSelected(items, moveToTrash)) {
                is AppResult.Success -> {
                    cleanerRepository.runScan()
                    storageRepository.refreshStorageBreakdown()
                    "Deleted ${items.size} ${if (items.size == 1) "file" else "files"}"
                }
                is AppResult.Error -> "Cleanup error: ${res.message}"
            }
            isCleaningFlow.value = false
            kotlinx.coroutines.withContext(dispatcherProvider.main) {
                onDone(msg)
            }
        }
    }
}
