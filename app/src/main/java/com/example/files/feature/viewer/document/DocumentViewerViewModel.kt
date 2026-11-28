package com.example.files.feature.viewer.document

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.files.core.common.AppResult
import com.example.files.data.document.DocumentContent
import com.example.files.data.document.OfficeAndMarkdownParser
import com.example.files.data.document.PdfDocumentSession
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.StorageRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DocumentViewerUiState(
    val item: FileItem? = null,
    val isLoading: Boolean = true,
    val content: DocumentContent? = null,
    val errorMessage: String? = null,
    val zoomScale: Float = 1f,
    val selectedSheetIndex: Int = 0,
    val selectedCell: Pair<Int, Int> = 0 to 0,
    val sheetFontSizeSp: Float = 13f
)

@HiltViewModel
class DocumentViewerViewModel @Inject constructor(
    private val parser: OfficeAndMarkdownParser,
    private val storageRepository: StorageRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DocumentViewerUiState())
    val uiState: StateFlow<DocumentViewerUiState> = _uiState.asStateFlow()

    private var activePdfSession: PdfDocumentSession? = null
    private var loadJob: Job? = null

    fun loadDocument(item: FileItem, pdfPassword: String? = null) {
        val current = _uiState.value
        if (pdfPassword == null && current.item?.path == item.path && current.content != null && !current.isLoading) {
            return
        }

        loadJob?.cancel()
        closeActivePdfSession()

        _uiState.update {
            it.copy(
                item = item,
                isLoading = true,
                content = null,
                errorMessage = null,
                zoomScale = 1f,
                selectedSheetIndex = 0,
                selectedCell = 0 to 0
            )
        }

        loadJob = viewModelScope.launch {
            if (!item.isVaultItem) {
                runCatching { storageRepository.recordFileOpened(item) }
            }
            when (val res = parser.parseDocument(item, pdfPassword)) {
                is AppResult.Success -> {
                    val data = res.data
                    if (data is DocumentContent.Pdf) {
                        activePdfSession = data.session
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            content = data,
                            errorMessage = null
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            content = null,
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    fun setZoom(scale: Float) {
        _uiState.update { it.copy(zoomScale = scale.coerceIn(0.6f, 3.2f)) }
    }

    fun selectSheet(index: Int) {
        _uiState.update {
            it.copy(
                selectedSheetIndex = index.coerceAtLeast(0),
                selectedCell = 0 to 0
            )
        }
    }

    fun selectCell(row: Int, col: Int) {
        _uiState.update { it.copy(selectedCell = row to col) }
    }

    fun adjustSheetFontSize(deltaSp: Float) {
        _uiState.update {
            it.copy(sheetFontSizeSp = (it.sheetFontSizeSp + deltaSp).coerceIn(9f, 22f))
        }
    }

    private fun closeActivePdfSession() {
        activePdfSession?.close()
        activePdfSession = null
    }

    override fun onCleared() {
        closeActivePdfSession()
        super.onCleared()
    }
}
