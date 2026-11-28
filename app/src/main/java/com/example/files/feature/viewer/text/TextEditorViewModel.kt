package com.example.files.feature.viewer.text

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.VaultRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import javax.inject.Inject

data class DetectedTextEncoding(
    val charset: Charset = StandardCharsets.UTF_8,
    val bomBytes: ByteArray = ByteArray(0),
    val useCrLf: Boolean = false
)

data class TextEditorUiState(
    val item: FileItem? = null,
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val textFieldValue: TextFieldValue = TextFieldValue(""),
    val savedText: String = "",
    val isReadOnly: Boolean = false,
    val readOnlyBanner: String? = null,
    val wordWrap: Boolean = true,
    val fontSizeSp: Float = 13f,
    val isFindOpen: Boolean = false,
    val findQuery: String = "",
    val replaceQuery: String = "",
    val matchIndices: List<Int> = emptyList(),
    val activeMatchPos: Int = -1,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val byteLength: Long = 0L
) {
    val isDirty: Boolean
        get() = !isReadOnly && textFieldValue.text != savedText
}

@HiltViewModel
class TextEditorViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storageRepository: StorageRepository,
    private val vaultRepository: VaultRepository,
    private val dispatchers: DispatcherProvider
) : ViewModel() {

    companion object {
        const val LARGE_FILE_READ_ONLY_BYTES = 5L * 1024L * 1024L // 5 MB per Prompt Section 1.9
        private const val STREAM_PREVIEW_MAX_BYTES = 512 * 1024 // 512 KB preview window for > 5 MB files
        private const val MAX_UNDO_HISTORY = 100
    }

    private val _uiState = MutableStateFlow(TextEditorUiState())
    val uiState: StateFlow<TextEditorUiState> = _uiState.asStateFlow()

    private var detectedEncoding = DetectedTextEncoding()
    private val undoStack = ArrayDeque<TextFieldValue>()
    private val redoStack = ArrayDeque<TextFieldValue>()
    private var lastSnapshotTimeMs = 0L

    fun loadFile(item: FileItem) {
        if (_uiState.value.item?.path == item.path && !_uiState.value.isLoading) return

        undoStack.clear()
        redoStack.clear()
        _uiState.update {
            TextEditorUiState(
                item = item,
                isLoading = true
            )
        }

        viewModelScope.launch {
            if (!item.isVaultItem) {
                runCatching { storageRepository.recordFileOpened(item) }
            }

            val loadResult = withContext(dispatchers.io) {
                runCatching { readTextWithEncoding(item) }
            }

            loadResult.fold(
                onSuccess = { loaded ->
                    detectedEncoding = loaded.encoding
                    val tfv = TextFieldValue(loaded.content, TextRange.Zero)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            textFieldValue = tfv,
                            savedText = loaded.content,
                            isReadOnly = loaded.isReadOnly,
                            readOnlyBanner = loaded.bannerMessage,
                            byteLength = loaded.rawByteSize,
                            canUndo = false,
                            canRedo = false
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to read this text file."
                        )
                    }
                }
            )
        }
    }

    fun onValueChange(newValue: TextFieldValue) {
        val cur = _uiState.value
        if (cur.isReadOnly) return

        val textChanged = newValue.text !== cur.textFieldValue.text && newValue.text != cur.textFieldValue.text
        if (textChanged) {
            val now = System.currentTimeMillis()
            if (undoStack.isEmpty() || now - lastSnapshotTimeMs > 450L || kotlin.math.abs(newValue.text.length - cur.textFieldValue.text.length) > 1) {
                undoStack.addLast(cur.textFieldValue)
                if (undoStack.size > MAX_UNDO_HISTORY) undoStack.removeFirst()
                lastSnapshotTimeMs = now
            }
            redoStack.clear()
        }

        val matches = if (textChanged && cur.isFindOpen && cur.findQuery.isNotEmpty()) {
            computeMatches(newValue.text, cur.findQuery)
        } else {
            cur.matchIndices
        }
        val nextByteLength = if (textChanged) {
            newValue.text.length.toLong()
        } else {
            cur.byteLength
        }
        _uiState.update {
            it.copy(
                textFieldValue = newValue,
                byteLength = nextByteLength,
                matchIndices = matches,
                activeMatchPos = if (matches.isEmpty()) -1 else it.activeMatchPos.coerceIn(0, matches.lastIndex),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
    }

    fun onSelectionChange(selection: TextRange) {
        val cur = _uiState.value
        if (cur.textFieldValue.selection == selection) return
        _uiState.update {
            it.copy(textFieldValue = it.textFieldValue.copy(selection = selection))
        }
    }

    fun insertTabSpaces() {
        val cur = _uiState.value
        if (cur.isReadOnly) return
        val sel = cur.textFieldValue.selection
        val t = cur.textFieldValue.text
        val start = sel.min.coerceIn(0, t.length)
        val end = sel.max.coerceIn(0, t.length)
        val updated = t.substring(0, start) + "  " + t.substring(end)
        onValueChange(TextFieldValue(updated, TextRange(start + 2)))
    }

    fun undo() {
        val cur = _uiState.value
        if (cur.isReadOnly || undoStack.isEmpty()) return
        val prev = undoStack.removeLast()
        redoStack.addLast(cur.textFieldValue)
        val matches = computeMatches(prev.text, cur.findQuery)
        _uiState.update {
            it.copy(
                textFieldValue = prev,
                byteLength = prev.text.toByteArray(detectedEncoding.charset).size.toLong(),
                matchIndices = matches,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
    }

    fun redo() {
        val cur = _uiState.value
        if (cur.isReadOnly || redoStack.isEmpty()) return
        val next = redoStack.removeLast()
        undoStack.addLast(cur.textFieldValue)
        val matches = computeMatches(next.text, cur.findQuery)
        _uiState.update {
            it.copy(
                textFieldValue = next,
                byteLength = next.text.toByteArray(detectedEncoding.charset).size.toLong(),
                matchIndices = matches,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
    }

    fun toggleFindBar() {
        _uiState.update { state ->
            val nextOpen = !state.isFindOpen
            val matches = if (nextOpen) computeMatches(state.textFieldValue.text, state.findQuery) else emptyList()
            state.copy(
                isFindOpen = nextOpen,
                matchIndices = matches,
                activeMatchPos = if (matches.isNotEmpty()) 0 else -1
            )
        }
    }

    fun onFindQueryChange(query: String) {
        val cur = _uiState.value
        val matches = computeMatches(cur.textFieldValue.text, query)
        val firstMatchIdx = matches.firstOrNull()
        val updatedField = if (firstMatchIdx != null && query.isNotEmpty()) {
            cur.textFieldValue.copy(selection = TextRange(firstMatchIdx, firstMatchIdx + query.length))
        } else {
            cur.textFieldValue
        }
        _uiState.update {
            it.copy(
                findQuery = query,
                textFieldValue = updatedField,
                matchIndices = matches,
                activeMatchPos = if (matches.isNotEmpty()) 0 else -1
            )
        }
    }

    fun onReplaceQueryChange(replacement: String) {
        _uiState.update { it.copy(replaceQuery = replacement) }
    }

    fun findNext(forward: Boolean): Int? {
        val cur = _uiState.value
        val matches = cur.matchIndices
        if (matches.isEmpty() || cur.findQuery.isEmpty()) return null
        val nextPos = if (forward) {
            (cur.activeMatchPos + 1) % matches.size
        } else {
            if (cur.activeMatchPos <= 0) matches.lastIndex else cur.activeMatchPos - 1
        }
        val charIdx = matches[nextPos]
        _uiState.update {
            it.copy(
                activeMatchPos = nextPos,
                textFieldValue = it.textFieldValue.copy(
                    selection = TextRange(charIdx, charIdx + it.findQuery.length)
                )
            )
        }
        return cur.textFieldValue.text.substring(0, charIdx).count { it == '\n' }
    }

    fun replaceAll(onFeedback: (String) -> Unit) {
        val cur = _uiState.value
        if (cur.isReadOnly || cur.findQuery.isEmpty()) return
        val regex = Regex(Regex.escape(cur.findQuery), RegexOption.IGNORE_CASE)
        val count = regex.findAll(cur.textFieldValue.text).count()
        if (count == 0) {
            onFeedback("No matches")
            return
        }
        val replaced = regex.replace(cur.textFieldValue.text) { cur.replaceQuery }
        onValueChange(TextFieldValue(replaced, TextRange.Zero))
        onFeedback("$count ${if (count == 1) "replacement" else "replacements"}")
    }

    fun toggleWordWrap() {
        _uiState.update { it.copy(wordWrap = !it.wordWrap) }
    }

    fun adjustFontSize(deltaSp: Float) {
        _uiState.update { it.copy(fontSizeSp = (it.fontSizeSp + deltaSp).coerceIn(10f, 22f)) }
    }

    fun moveCursorToTop() {
        _uiState.update {
            it.copy(textFieldValue = it.textFieldValue.copy(selection = TextRange.Zero))
        }
    }

    fun moveCursorToBottom() {
        _uiState.update {
            val end = it.textFieldValue.text.length
            it.copy(textFieldValue = it.textFieldValue.copy(selection = TextRange(end)))
        }
    }

    fun saveChanges(onComplete: (Boolean, String) -> Unit) {
        val cur = _uiState.value
        val item = cur.item ?: return
        if (cur.isReadOnly) {
            onComplete(false, "This file is opened in read-only mode")
            return
        }

        viewModelScope.launch {
            val res = withContext(dispatchers.io) {
                runCatching {
                    val normalized = if (detectedEncoding.useCrLf) {
                        cur.textFieldValue.text.replace("\r\n", "\n").replace("\n", "\r\n")
                    } else {
                        cur.textFieldValue.text
                    }
                    val bodyBytes = normalized.toByteArray(detectedEncoding.charset)
                    if (item.isVaultItem && item.vaultId != null) {
                        val fullBytes = if (detectedEncoding.bomBytes.isNotEmpty()) {
                            detectedEncoding.bomBytes + bodyBytes
                        } else {
                            bodyBytes
                        }
                        when (val vaultRes = vaultRepository.updateVaultItemContent(item.vaultId, fullBytes)) {
                            is AppResult.Success -> vaultRes.data
                            is AppResult.Error -> error(vaultRes.message)
                        }
                    } else {
                        if (!item.uriString.isNullOrBlank() && item.uriString.startsWith("content://") && !File(item.path).canWrite()) {
                            context.contentResolver.openOutputStream(Uri.parse(item.uriString), "wt")?.use { out ->
                                if (detectedEncoding.bomBytes.isNotEmpty()) out.write(detectedEncoding.bomBytes)
                                out.write(bodyBytes)
                                out.flush()
                            } ?: error("Cannot open output stream for URI")
                        } else {
                            val target = File(item.path)
                            FileOutputStream(target, false).use { out ->
                                if (detectedEncoding.bomBytes.isNotEmpty()) out.write(detectedEncoding.bomBytes)
                                out.write(bodyBytes)
                                out.fd.sync()
                            }
                        }
                        bodyBytes.size.toLong() + detectedEncoding.bomBytes.size
                    }
                }
            }

            res.fold(
                onSuccess = { writtenBytes ->
                    storageRepository.notifyPathsChanged(item.path, item.parentPath)
                    _uiState.update {
                        it.copy(
                            savedText = cur.textFieldValue.text,
                            byteLength = writtenBytes
                        )
                    }
                    onComplete(true, "Saved")
                },
                onFailure = { err ->
                    onComplete(false, err.message ?: "Failed to save file")
                }
            )
        }
    }

    fun saveACopy(onFeedback: (String) -> Unit) {
        val cur = _uiState.value
        val item = cur.item ?: return
        viewModelScope.launch {
            val result = withContext(dispatchers.io) {
                runCatching {
                    val parentDir = if (item.isVaultItem) {
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).apply { mkdirs() }
                    } else {
                        val origParent = File(item.path).parentFile
                        if (origParent != null && origParent.canWrite()) origParent
                        else Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).apply { mkdirs() }
                    }

                    val dot = item.name.lastIndexOf('.')
                    val stem = if (dot > 0) item.name.substring(0, dot) else item.name
                    val ext = if (dot > 0) item.name.substring(dot) else ""
                    var candidateName = "$stem (copy)$ext"
                    var counter = 2
                    while (File(parentDir, candidateName).exists()) {
                        candidateName = "$stem (copy $counter)$ext"
                        counter++
                    }

                    val copyFile = File(parentDir, candidateName)
                    val normalized = if (detectedEncoding.useCrLf) {
                        cur.textFieldValue.text.replace("\r\n", "\n").replace("\n", "\r\n")
                    } else {
                        cur.textFieldValue.text
                    }
                    FileOutputStream(copyFile).use { out ->
                        if (detectedEncoding.bomBytes.isNotEmpty()) out.write(detectedEncoding.bomBytes)
                        out.write(normalized.toByteArray(detectedEncoding.charset))
                        out.fd.sync()
                    }
                    storageRepository.notifyPathsChanged(parentDir.absolutePath, copyFile.absolutePath)
                    candidateName
                }
            }
            result.fold(
                onSuccess = { copyName -> onFeedback("Saved as $copyName") },
                onFailure = { err -> onFeedback(err.message ?: "Could not save copy") }
            )
        }
    }

    private fun computeMatches(text: String, query: String): List<Int> {
        if (query.isEmpty() || text.isEmpty()) return emptyList()
        val out = ArrayList<Int>()
        val lowerText = text.lowercase()
        val lowerQuery = query.lowercase()
        var idx = lowerText.indexOf(lowerQuery, 0)
        while (idx >= 0) {
            out.add(idx)
            idx = lowerText.indexOf(lowerQuery, idx + lowerQuery.length.coerceAtLeast(1))
            if (out.size >= 5_000) break
        }
        return out
    }

    private data class LoadedTextPayload(
        val content: String,
        val encoding: DetectedTextEncoding,
        val isReadOnly: Boolean,
        val bannerMessage: String?,
        val rawByteSize: Long
    )

    private suspend fun readTextWithEncoding(item: FileItem): LoadedTextPayload {
        val isLargeFile = item.sizeBytes > LARGE_FILE_READ_ONLY_BYTES
        val maxRead = if (isLargeFile) STREAM_PREVIEW_MAX_BYTES else (LARGE_FILE_READ_ONLY_BYTES.toInt() + 1)

        val rawBytes: ByteArray = openSourceStream(item).use { input ->
            readUpToBytes(input, maxRead)
        }

        val (charset, bom) = detectCharsetAndBom(rawBytes)
        val payloadSlice = rawBytes.copyOfRange(bom.size, rawBytes.size)
        val decodedRaw = String(payloadSlice, charset)
        val hasCrLf = decodedRaw.contains("\r\n")
        val normalized = decodedRaw.replace("\r\n", "\n")

        val readOnly = isLargeFile || (!item.isVaultItem && item.uriString == null && !File(item.path).canWrite())
        val banner = when {
            isLargeFile -> "Large file (${com.example.files.core.common.FileFormatters.formatBytes(item.sizeBytes)}) · Showing first 512 KB in read-only mode"
            readOnly -> "Read-only file"
            else -> null
        }

        return LoadedTextPayload(
            content = normalized,
            encoding = DetectedTextEncoding(charset = charset, bomBytes = bom, useCrLf = hasCrLf),
            isReadOnly = readOnly,
            bannerMessage = banner,
            rawByteSize = item.sizeBytes.takeIf { it > 0L } ?: rawBytes.size.toLong()
        )
    }

    private suspend fun openSourceStream(item: FileItem): InputStream {
        if (item.isVaultItem && item.vaultId != null) {
            return when (val res = vaultRepository.openDecryptedStream(item.vaultId)) {
                is AppResult.Success -> res.data
                is AppResult.Error -> throw IllegalStateException(res.message)
            }
        }
        if (!item.uriString.isNullOrBlank() && item.uriString.startsWith("content://")) {
            val stream = context.contentResolver.openInputStream(Uri.parse(item.uriString))
            if (stream != null) return stream
        }
        return FileInputStream(File(item.path))
    }

    private fun readUpToBytes(input: InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(limit.coerceAtMost(64 * 1024))
        val buf = ByteArray(16 * 1024)
        var remaining = limit
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size, remaining))
            if (n <= 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
        return out.toByteArray()
    }

    private fun detectCharsetAndBom(bytes: ByteArray): Pair<Charset, ByteArray> {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return StandardCharsets.UTF_8 to byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return StandardCharsets.UTF_16LE to byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return StandardCharsets.UTF_16BE to byteArrayOf(0xFE.toByte(), 0xFF.toByte())
        }

        val strictUtf8 = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            strictUtf8.decode(ByteBuffer.wrap(bytes))
            StandardCharsets.UTF_8 to ByteArray(0)
        } catch (_: CharacterCodingException) {
            StandardCharsets.ISO_8859_1 to ByteArray(0)
        }
    }
}
