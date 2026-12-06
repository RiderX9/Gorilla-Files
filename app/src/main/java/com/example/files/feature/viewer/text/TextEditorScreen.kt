package com.example.files.feature.viewer.text

import android.content.Intent
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.*
import com.example.files.core.designsystem.component.*
import com.example.files.domain.model.FileItem
import kotlinx.coroutines.launch
import java.text.NumberFormat

@Composable
fun TextEditorScreen(
    item: FileItem,
    showFileExtensions: Boolean,
    onClose: () -> Unit,
    onShowToast: (String) -> Unit,
    viewModel: TextEditorViewModel = hiltViewModel()
) {
    val colors = FilesTheme.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showUnsavedSheet by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val vScrollState = rememberScrollState()
    val isEditorScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > 8 ||
                vScrollState.value > 8
        }
    }

    LaunchedEffect(item.path, item.vaultId) {
        viewModel.loadFile(item)
    }

    val handleBackAttempt = {
        if (state.isDirty) {
            showUnsavedSheet = true
        } else {
            onClose()
        }
    }

    val isHtmlFile = remember(item.name) {
        item.name.endsWith(".html", ignoreCase = true) || item.name.endsWith(".htm", ignoreCase = true)
    }
    var showHtmlPreview by remember(item.path) { mutableStateOf(false) }

    BackHandler {
        if (showHtmlPreview) {
            showHtmlPreview = false
        } else {
            handleBackAttempt()
        }
    }

    val lineCount = remember(state.textFieldValue.text) {
        state.textFieldValue.text.count { it == '\n' } + 1
    }

    val (cursorLine, cursorCol) = remember(state.textFieldValue.text, state.textFieldValue.selection) {
        val text = state.textFieldValue.text
        val pos = state.textFieldValue.selection.start.coerceIn(0, text.length)
        var ln = 1
        var lastNl = -1
        for (i in 0 until pos) {
            if (text[i] == '\n') {
                ln++
                lastNl = i
            }
        }
        val col = pos - lastNl
        ln to col
    }

    val subtitle = remember(state.byteLength, state.isDirty, state.isReadOnly) {
        val sizeStr = FileFormatters.formatBytes(state.byteLength)
        when {
            state.isDirty -> "$sizeStr · Edited"
            state.isReadOnly -> "$sizeStr · Read-only"
            else -> sizeStr
        }
    }

    val chunks = remember { mutableStateListOf<TextChunk>() }
    var lastSyncedFullText by remember { mutableStateOf<String?>(null) }
    var activeChunkIndex by remember { mutableIntStateOf(-1) }
    var activeLocalValue by remember { mutableStateOf(TextFieldValue("")) }

    if (state.textFieldValue.text !== lastSyncedFullText) {
        chunks.clear()
        chunks.addAll(buildTextChunks(state.textFieldValue.text))
        lastSyncedFullText = state.textFieldValue.text
        if (activeChunkIndex in chunks.indices) {
            val active = chunks[activeChunkIndex]
            val selStart = (state.textFieldValue.selection.start - active.startOffset).coerceIn(0, active.displayText.length)
            val selEnd = (state.textFieldValue.selection.end - active.startOffset).coerceIn(0, active.displayText.length)
            activeLocalValue = TextFieldValue(active.displayText, TextRange(selStart, selEnd))
        } else {
            activeChunkIndex = -1
        }
    }

    val scrollToLine: (Int) -> Unit = { lineZeroBased ->
        if (!(chunks.size == 1 && !state.isReadOnly)) {
            val targetLine = lineZeroBased + 1
            val lineHeightPx = with(density) { (state.fontSizeSp * 1.55f).sp.toPx() }
            val chunkIdx = chunks.indexOfFirst { targetLine in it.startLine until (it.startLine + it.lineCount) }
                .takeIf { it >= 0 } ?: 0
            val chunk = chunks.getOrNull(chunkIdx)
            val lineInChunk = if (chunk != null) (targetLine - chunk.startLine).coerceAtLeast(0) else 0
            val viewportH = listState.layoutInfo.viewportSize.height.toFloat()
            val offsetPx = (lineInChunk * lineHeightPx - viewportH / 3f).roundToInt().coerceAtLeast(0)
            scope.launch {
                listState.animateScrollToItem(chunkIdx, offsetPx)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .imePadding()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown) {
                    if ((keyEvent.isCtrlPressed || keyEvent.isMetaPressed) && keyEvent.key == Key.S) {
                        if (state.isDirty) {
                            viewModel.saveChanges { _, msg -> onShowToast(msg) }
                        }
                        true
                    } else if (keyEvent.key == Key.Tab) {
                        viewModel.insertTabSpaces()
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
    ) {
        StickyScreenTopBar(
            title = FileFormatters.displayName(item.name, false, showFileExtensions),
            subtitle = subtitle,
            heroTintColor = colors.c1Green,
            isScrolled = isEditorScrolled,
            onBackClick = handleBackAttempt
        ) {
            TopBarActionIconButton(
                icon = FilesIcons.Check,
                contentDescription = stringResource(R.string.action_save),
                enabled = state.isDirty && !state.isReadOnly,
                position = com.example.files.core.designsystem.component.TopBarActionPosition.FIRST,
                onClick = {
                    viewModel.saveChanges { _, msg -> onShowToast(msg) }
                }
            )
            TopBarActionIconButton(
                icon = FilesIcons.Search,
                contentDescription = "Find and replace",
                position = com.example.files.core.designsystem.component.TopBarActionPosition.MIDDLE,
                onClick = { viewModel.toggleFindBar() }
            )
            EditorMoreMenuButton(
                isHtmlFile = isHtmlFile,
                showHtmlPreview = showHtmlPreview,
                onToggleHtmlPreview = { showHtmlPreview = !showHtmlPreview },
                isReadOnly = state.isReadOnly,
                isFindOpen = state.isFindOpen,
                wordWrap = state.wordWrap,
                onUndo = { viewModel.undo() },
                onRedo = { viewModel.redo() },
                onToggleFindBar = { viewModel.toggleFindBar() },
                onToggleWordWrap = { viewModel.toggleWordWrap() },
                onLargerText = { viewModel.adjustFontSize(1f) },
                onSmallerText = { viewModel.adjustFontSize(-1f) },
                onGoToTop = {
                    viewModel.moveCursorToTop()
                    scope.launch {
                        if (chunks.size == 1 && !state.isReadOnly) {
                            vScrollState.animateScrollTo(0)
                        } else {
                            listState.animateScrollToItem(0)
                        }
                    }
                },
                onGoToBottom = {
                    viewModel.moveCursorToBottom()
                    scope.launch {
                        if (chunks.size == 1 && !state.isReadOnly) {
                            vScrollState.animateScrollTo(vScrollState.maxValue)
                        } else {
                            val lastIdx = (chunks.size - 1).coerceAtLeast(0)
                            listState.animateScrollToItem(lastIdx)
                        }
                    }
                },
                onShareText = {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, item.name)
                        putExtra(Intent.EXTRA_TEXT, state.textFieldValue.text)
                    }
                    runCatching {
                        context.startActivity(
                            Intent.createChooser(sendIntent, "Share ${item.name}")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.onFailure {
                        onShowToast("No app available to share text")
                    }
                },
                onSaveCopy = { viewModel.saveACopy(onShowToast) }
            )
        }

        when {
            state.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    com.example.files.core.designsystem.component.FilesLoadingIndicator(
                        color = colors.accent,
                        modifier = Modifier.size(44.dp)
                    )
                }
            }

            state.errorMessage != null -> {
                FilesEmptyState(
                    icon = FilesIcons.TextFile,
                    title = "Couldn’t open text file",
                    subtitle = state.errorMessage!!
                )
            }

            showHtmlPreview && isHtmlFile -> {
                val htmlContent = state.textFieldValue.text
                val baseUrl = remember(item.path) {
                    java.io.File(item.path).parentFile?.let { "file://${it.absolutePath}/" }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.dp, colors.line.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                        .background(Color.White)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = true
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.loadWithOverviewMode = true
                                settings.useWideViewPort = true
                                webViewClient = WebViewClient()
                                loadDataWithBaseURL(baseUrl, htmlContent, "text/html", "UTF-8", null)
                            }
                        },
                        update = { webView ->
                            if (webView.tag != htmlContent) {
                                webView.tag = htmlContent
                                webView.loadDataWithBaseURL(baseUrl, htmlContent, "text/html", "UTF-8", null)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(start = 18.dp, end = 18.dp, bottom = 12.dp)
                ) {
                    if (state.readOnlyBanner != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(colors.c2Amber.copy(alpha = 0.16f))
                                .border(1.dp, colors.c2Amber.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                                .padding(horizontal = 14.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = state.readOnlyBanner!!,
                                style = FilesTypography.labelLarge,
                                color = colors.ink
                            )
                        }
                    }

                    // Collapsible `.edfb` Find & Replace card (`files-home.html` line 558)
                    AnimatedVisibility(visible = state.isFindOpen) {
                        FindReplaceCard(
                            findQuery = state.findQuery,
                            replaceQuery = state.replaceQuery,
                            matchCount = state.matchIndices.size,
                            activeMatchIndex = state.activeMatchPos,
                            isReadOnly = state.isReadOnly,
                            onFindChange = viewModel::onFindQueryChange,
                            onReplaceChange = viewModel::onReplaceQueryChange,
                            onPrev = {
                                viewModel.findNext(forward = false)?.let(scrollToLine)
                            },
                            onNext = {
                                viewModel.findNext(forward = true)?.let(scrollToLine)
                            },
                            onReplaceAll = { viewModel.replaceAll(onShowToast) },
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }

                    // `.edwrap` synchronized `.edg` gutter + `.edt` monospace text editor
                    val monoStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = state.fontSizeSp.sp,
                        lineHeight = (state.fontSizeSp * 1.55f).sp
                    )

                    TextEditorBody(
                        chunks = chunks,
                        activeChunkIndex = activeChunkIndex,
                        activeLocalValue = activeLocalValue,
                        onActivateChunk = { chunkIndex, tapOffset ->
                            val target = chunks.getOrNull(chunkIndex)
                            if (target != null && !state.isReadOnly) {
                                activeChunkIndex = chunkIndex
                                val safePos = tapOffset.coerceIn(0, target.displayText.length)
                                activeLocalValue = TextFieldValue(target.displayText, TextRange(safePos, safePos))
                                val fullLen = (lastSyncedFullText ?: state.textFieldValue.text).length
                                val gPos = (target.startOffset + safePos).coerceIn(0, fullLen)
                                viewModel.onSelectionChange(TextRange(gPos, gPos))
                            }
                        },
                        onActiveLocalValueChange = { newLocalValue ->
                            val prevText = activeLocalValue.text
                            activeLocalValue = newLocalValue
                            val targetChunk = chunks.getOrNull(activeChunkIndex)
                            if (targetChunk != null) {
                                if (newLocalValue.text != prevText) {
                                    val full = lastSyncedFullText ?: state.textFieldValue.text
                                    val start = targetChunk.startOffset.coerceIn(0, full.length)
                                    val end = targetChunk.endOffset.coerceIn(start, full.length)
                                    val prefix = full.substring(0, start)
                                    val suffix = full.substring(end)
                                    val replacement = if (targetChunk.hasTrailingNewline) "${newLocalValue.text}\n" else newLocalValue.text
                                    val nextFull = prefix + replacement + suffix
                                    val deltaLen = replacement.length - (end - start)
                                    val newLineCount = newLocalValue.text.count { it == '\n' } + 1
                                    val deltaLines = newLineCount - targetChunk.lineCount
                                    chunks[activeChunkIndex] = targetChunk.copy(
                                        endOffset = end + deltaLen,
                                        lineCount = newLineCount,
                                        displayText = newLocalValue.text
                                    )
                                    for (j in (activeChunkIndex + 1) until chunks.size) {
                                        val c = chunks[j]
                                        chunks[j] = c.copy(
                                            startOffset = c.startOffset + deltaLen,
                                            endOffset = c.endOffset + deltaLen,
                                            startLine = c.startLine + deltaLines
                                        )
                                    }
                                    val gStart = (start + newLocalValue.selection.start).coerceIn(0, nextFull.length)
                                    val gEnd = (start + newLocalValue.selection.end).coerceIn(0, nextFull.length)
                                    lastSyncedFullText = nextFull
                                    viewModel.onValueChange(TextFieldValue(nextFull, TextRange(gStart, gEnd)))
                                } else {
                                    val fullLen = (lastSyncedFullText ?: state.textFieldValue.text).length
                                    val gStart = (targetChunk.startOffset + newLocalValue.selection.start).coerceIn(0, fullLen)
                                    val gEnd = (targetChunk.startOffset + newLocalValue.selection.end).coerceIn(0, fullLen)
                                    viewModel.onSelectionChange(TextRange(gStart, gEnd))
                                }
                            }
                        },
                        isReadOnly = state.isReadOnly,
                        wordWrap = state.wordWrap,
                        monoStyle = monoStyle,
                        listState = listState,
                        vScrollState = vScrollState,
                        findQuery = state.findQuery,
                        activeMatchGlobalOffset = state.matchIndices.getOrNull(state.activeMatchPos),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )

                    // `.edstat` bottom status bar (`Ln X, Col Y · N chars` + Undo / Redo)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 6.dp, end = 2.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val charsFormatted = NumberFormat.getIntegerInstance().format(state.textFieldValue.text.length)
                        Text(
                            text = "Ln $cursorLine, Col $cursorCol · $charsFormatted chars",
                            style = FilesTypography.bodySmall,
                            color = colors.mute
                        )

                        if (!state.isReadOnly) {
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .alpha(if (state.canUndo) 1f else 0.35f)
                                        .clip(FilesShapes.Pill)
                                        .clickable(enabled = state.canUndo, role = Role.Button) { viewModel.undo() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = FilesIcons.Undo,
                                        contentDescription = stringResource(R.string.action_undo),
                                        tint = colors.ink,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .alpha(if (state.canRedo) 1f else 0.35f)
                                        .clip(FilesShapes.Pill)
                                        .clickable(enabled = state.canRedo, role = Role.Button) { viewModel.redo() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = FilesIcons.Redo,
                                        contentDescription = "Redo",
                                        tint = colors.ink,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Unsaved changes confirmation sheet (`edBack` in `files-home.html` line 1384)
    FilesBottomSheet(
        visible = showUnsavedSheet,
        onDismissRequest = { showUnsavedSheet = false }
    ) {
        Text(
            text = "Save changes?",
            style = FilesTypography.titleLarge,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "“${FileFormatters.displayName(item.name, false, showFileExtensions)}” has changes that aren’t saved yet.",
            style = FilesTypography.bodyMedium,
            color = colors.mute,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(14.dp))
        FilesPillButton(
            text = stringResource(R.string.action_save),
            style = PillButtonStyle.ACCENT,
            onClick = {
                showUnsavedSheet = false
                viewModel.saveChanges { ok, msg ->
                    onShowToast(msg)
                    if (ok) onClose()
                }
            }
        )
        Spacer(Modifier.height(8.dp))
        FilesPillButton(
            text = stringResource(R.string.action_discard),
            style = PillButtonStyle.DANGER,
            onClick = {
                showUnsavedSheet = false
                onClose()
            }
        )
        Spacer(Modifier.height(8.dp))
        FilesPillButton(
            text = "Keep editing",
            style = PillButtonStyle.GHOST,
            onClick = { showUnsavedSheet = false }
        )
    }
}

@Composable
private fun FindReplaceCard(
    findQuery: String,
    replaceQuery: String,
    matchCount: Int,
    activeMatchIndex: Int,
    isReadOnly: Boolean,
    onFindChange: (String) -> Unit,
    onReplaceChange: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onReplaceAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(FilesShapes.CategoryTile)
            .background(colors.surface)
            .border(1.dp, colors.line, FilesShapes.CategoryTile)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BasicTextField(
                value = findQuery,
                onValueChange = onFindChange,
                singleLine = true,
                textStyle = FilesTypography.bodyLarge.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onNext() }),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(FilesShapes.Pill)
                    .background(colors.track)
                    .border(1.dp, colors.line, FilesShapes.Pill)
                    .padding(horizontal = 16.dp),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (findQuery.isEmpty()) {
                            Text("Find", style = FilesTypography.bodyLarge, color = colors.mute)
                        }
                        inner()
                    }
                }
            )
            FindCardIconButton(
                icon = FilesIcons.ChevronUp,
                contentDescription = "Previous match",
                enabled = matchCount > 0,
                onClick = onPrev
            )
            FindCardIconButton(
                icon = FilesIcons.ChevronDown,
                contentDescription = "Next match",
                enabled = matchCount > 0,
                onClick = onNext
            )
        }

        if (!isReadOnly) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BasicTextField(
                    value = replaceQuery,
                    onValueChange = onReplaceChange,
                    singleLine = true,
                    textStyle = FilesTypography.bodyLarge.copy(color = colors.ink),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(FilesShapes.Pill)
                        .background(colors.track)
                        .border(1.dp, colors.line, FilesShapes.Pill)
                        .padding(horizontal = 16.dp),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (replaceQuery.isEmpty()) {
                                Text("Replace with", style = FilesTypography.bodyLarge, color = colors.mute)
                            }
                            inner()
                        }
                    }
                )
                val replaceInteraction = remember { MutableInteractionSource() }
                val replacePressed by replaceInteraction.collectIsPressedAsState()
                val replaceScale by animateFloatAsState(
                    targetValue = if (replacePressed && findQuery.isNotEmpty()) 0.94f else 1f,
                    animationSpec = FilesMotionScheme.fastSpatialSpec(),
                    label = "replaceScale"
                )
                val replaceCorner by animateDpAsState(
                    targetValue = if (replacePressed && findQuery.isNotEmpty()) 12.dp else 22.dp,
                    animationSpec = FilesMotionScheme.fastSpatialSpec(),
                    label = "replaceCorner"
                )
                val replaceShape = RoundedCornerShape(replaceCorner)
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .graphicsLayer {
                            scaleX = replaceScale
                            scaleY = replaceScale
                        }
                        .clip(replaceShape)
                        .background(colors.accent)
                        .clickable(
                            interactionSource = replaceInteraction,
                            indication = ripple(),
                            enabled = findQuery.isNotEmpty(),
                            role = Role.Button,
                            onClick = onReplaceAll
                        )
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Replace all",
                        style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = colors.accentInk
                    )
                }
            }
        }

        if (findQuery.isNotEmpty()) {
            val statusText = if (matchCount == 0) {
                "No matches"
            } else {
                "${activeMatchIndex + 1} of $matchCount ${if (matchCount == 1) "match" else "matches"}"
            }
            Text(
                text = statusText,
                style = FilesTypography.bodySmall,
                color = colors.mute,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }
    }
}

@Composable
private fun FindCardIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val colors = FilesTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.92f else 1f,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "findBtnScale"
    )
    val corner by animateDpAsState(
        targetValue = if (pressed && enabled) 12.dp else 22.dp,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "findBtnCorner"
    )
    val shape = RoundedCornerShape(corner)
    Box(
        modifier = Modifier
            .size(44.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(colors.track)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = colors.ink,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun EditorMoreMenuButton(
    isHtmlFile: Boolean,
    showHtmlPreview: Boolean,
    onToggleHtmlPreview: () -> Unit,
    isReadOnly: Boolean,
    isFindOpen: Boolean,
    wordWrap: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleFindBar: () -> Unit,
    onToggleWordWrap: () -> Unit,
    onLargerText: () -> Unit,
    onSmallerText: () -> Unit,
    onGoToTop: () -> Unit,
    onGoToBottom: () -> Unit,
    onShareText: () -> Unit,
    onSaveCopy: () -> Unit
) {
    var moreMenuOpen by remember { mutableStateOf(false) }
    Box {
        TopBarActionIconButton(
            icon = FilesIcons.MoreVertical,
            contentDescription = stringResource(R.string.cd_more_options),
            position = com.example.files.core.designsystem.component.TopBarActionPosition.LAST,
            onClick = { moreMenuOpen = true }
        )
        FilesAnchoredPopupMenu(
            expanded = moreMenuOpen,
            onDismissRequest = { moreMenuOpen = false },
            actions = buildList {
                if (isHtmlFile) {
                    add(
                        PopupMenuAction(
                            if (showHtmlPreview) "View code" else "Run HTML",
                            isChecked = showHtmlPreview,
                            onClick = onToggleHtmlPreview
                        )
                    )
                }
                if (!isReadOnly) {
                    add(PopupMenuAction("Undo", onClick = onUndo))
                    add(PopupMenuAction("Redo", onClick = onRedo))
                }
                add(PopupMenuAction("Find and replace", isChecked = isFindOpen, onClick = onToggleFindBar))
                add(PopupMenuAction("Word wrap", isChecked = wordWrap, onClick = onToggleWordWrap))
                add(PopupMenuAction("Larger text", onClick = onLargerText))
                add(PopupMenuAction("Smaller text", onClick = onSmallerText))
                add(PopupMenuAction("Go to top", onClick = onGoToTop))
                add(PopupMenuAction("Go to bottom", onClick = onGoToBottom))
                add(PopupMenuAction("Share text", onClick = onShareText))
                add(PopupMenuAction("Save a copy", onClick = onSaveCopy))
            }
        )
    }
}

private data class TextChunk(
    val startOffset: Int,
    val endOffset: Int,
    val startLine: Int,
    val lineCount: Int,
    val displayText: String,
    val hasTrailingNewline: Boolean
)

private fun buildTextChunks(
    text: String,
    maxLinesPerChunk: Int = 400,
    maxCharsPerChunk: Int = 24_000
): List<TextChunk> {
    if (text.isEmpty()) {
        return listOf(TextChunk(0, 0, 1, 1, "", false))
    }
    val result = ArrayList<TextChunk>((text.length / 1500) + 1)
    var chunkStart = 0
    var chunkStartLine = 1
    var linesInChunk = 0
    var i = 0
    val n = text.length
    while (i < n) {
        val ch = text[i]
        val isNewline = ch == '\n'
        if (isNewline) linesInChunk++
        val chunkLen = (i + 1) - chunkStart
        val shouldSplit = (isNewline && (linesInChunk >= maxLinesPerChunk || chunkLen >= maxCharsPerChunk)) ||
            (!isNewline && chunkLen >= maxCharsPerChunk)
        if (shouldSplit) {
            val endOffset = i + 1
            val hasNl = isNewline
            val displayEnd = if (hasNl) i else endOffset
            val lc = if (linesInChunk > 0) linesInChunk else 1
            result.add(
                TextChunk(
                    startOffset = chunkStart,
                    endOffset = endOffset,
                    startLine = chunkStartLine,
                    lineCount = lc,
                    displayText = text.substring(chunkStart, displayEnd),
                    hasTrailingNewline = hasNl
                )
            )
            chunkStart = endOffset
            chunkStartLine += linesInChunk
            linesInChunk = 0
        }
        i++
    }
    if (chunkStart < n) {
        val lc = if (linesInChunk > 0) linesInChunk else 1
        result.add(
            TextChunk(
                startOffset = chunkStart,
                endOffset = n,
                startLine = chunkStartLine,
                lineCount = lc,
                displayText = text.substring(chunkStart, n),
                hasTrailingNewline = false
            )
        )
    }
    return result
}

private fun buildSearchHighlightedText(
    text: String,
    chunkStartOffset: Int,
    findQuery: String,
    activeMatchGlobalOffset: Int?,
    accentColor: Color,
    accentInk: Color
): AnnotatedString {
    if (findQuery.isEmpty() || text.isEmpty()) {
        return AnnotatedString(text)
    }
    return buildAnnotatedString {
        append(text)
        var searchFrom = 0
        while (searchFrom < text.length) {
            val idx = text.indexOf(findQuery, startIndex = searchFrom, ignoreCase = true)
            if (idx < 0) break
            val end = (idx + findQuery.length).coerceAtMost(text.length)
            val isActive = activeMatchGlobalOffset != null && (chunkStartOffset + idx) == activeMatchGlobalOffset
            addStyle(
                style = if (isActive) {
                    SpanStyle(
                        background = accentColor,
                        color = accentInk,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    SpanStyle(
                        background = accentColor.copy(alpha = 0.28f)
                    )
                },
                start = idx,
                end = end
            )
            searchFrom = (idx + findQuery.length).coerceAtLeast(idx + 1)
        }
    }
}

@Composable
private fun TextEditorBody(
    chunks: List<TextChunk>,
    activeChunkIndex: Int,
    activeLocalValue: TextFieldValue,
    onActivateChunk: (chunkIndex: Int, tapOffset: Int) -> Unit,
    onActiveLocalValueChange: (TextFieldValue) -> Unit,
    isReadOnly: Boolean,
    wordWrap: Boolean,
    monoStyle: TextStyle,
    listState: LazyListState,
    vScrollState: ScrollState = rememberScrollState(),
    findQuery: String = "",
    activeMatchGlobalOffset: Int? = null,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val hScrollState = rememberScrollState()
    val textStyle = remember(monoStyle, colors.ink) { monoStyle.copy(color = colors.ink) }
    val gutterStyle = remember(monoStyle, colors.mute) { monoStyle.copy(color = colors.mute) }
    var userActivatedChunk by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .clip(FilesShapes.CategoryTile)
            .background(colors.surface)
            .border(1.dp, colors.line, FilesShapes.CategoryTile)
    ) {
        val viewportHeight = maxHeight
        if (chunks.size == 1 && !isReadOnly) {
            val density = LocalDensity.current
            val viewportHeightPx = with(density) { viewportHeight.toPx() }
            val edgeMarginPx = with(density) { 48.dp.toPx() }
            val scrollStepPx = with(density) { 12.dp.toPx() }
            val padPx = with(density) { 14.dp.toPx() }
            val focusRequester = remember { FocusRequester() }
            var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
            var activePointerPos by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
            val currentLocalValue by rememberUpdatedState(activeLocalValue)

            LaunchedEffect(activeMatchGlobalOffset) {
                val offset = activeMatchGlobalOffset ?: return@LaunchedEffect
                val res = snapshotFlow { layoutResult }.filterNotNull().first()
                val localOffset = (offset - chunks[0].startOffset).coerceIn(0, res.layoutInput.text.length)
                val box = runCatching { res.getBoundingBox(localOffset) }.getOrNull() ?: return@LaunchedEffect
                val targetY = (box.top + padPx - viewportHeightPx / 2f).roundToInt()
                    .coerceIn(0, vScrollState.maxValue)
                vScrollState.animateScrollTo(targetY)
                if (!wordWrap) {
                    val targetX = (box.left - 80f).roundToInt()
                        .coerceIn(0, hScrollState.maxValue)
                    hScrollState.animateScrollTo(targetX)
                }
            }

            LaunchedEffect(activeChunkIndex) {
                if (activeChunkIndex != 0) {
                    onActivateChunk(0, chunks[0].displayText.length)
                }
            }

            LaunchedEffect(activePointerPos != null) {
                if (activePointerPos == null) return@LaunchedEffect
                while (true) {
                    val pos = activePointerPos ?: break
                    val res = layoutResult
                    val delta = when {
                        pos.y > viewportHeightPx - edgeMarginPx && vScrollState.value < vScrollState.maxValue -> scrollStepPx
                        pos.y < edgeMarginPx && vScrollState.value > 0 -> -scrollStepPx
                        else -> 0f
                    }
                    if (delta != 0f) {
                        vScrollState.dispatchRawDelta(delta)
                        if (res != null) {
                            val textOffset = res.getOffsetForPosition(
                                androidx.compose.ui.geometry.Offset(
                                    x = (pos.x - padPx).coerceAtLeast(0f),
                                    y = (vScrollState.value + pos.y - padPx).coerceAtLeast(0f)
                                )
                            ).coerceIn(0, currentLocalValue.text.length)
                            if (textOffset != currentLocalValue.selection.end) {
                                onActiveLocalValueChange(currentLocalValue.copy(selection = TextRange(textOffset)))
                            }
                        }
                    }
                    kotlinx.coroutines.delay(16L)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                val pressed = event.changes.firstOrNull { it.pressed }
                                activePointerPos = pressed?.position
                            }
                        }
                    }
                    .verticalScroll(vScrollState)
                    .padding(vertical = 14.dp)
            ) {
                val chunk = chunks[0]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    if (!wordWrap) {
                        val gutterText = remember(chunk.startLine, chunk.lineCount) {
                            buildString(chunk.lineCount * 5) {
                                for (i in 0 until chunk.lineCount) {
                                    append(chunk.startLine + i)
                                    if (i < chunk.lineCount - 1) append('\n')
                                }
                            }
                        }
                        Text(
                            text = gutterText,
                            style = gutterStyle,
                            textAlign = TextAlign.End,
                            modifier = Modifier
                                .widthIn(min = 42.dp)
                                .fillMaxHeight()
                                .background(colors.track)
                                .padding(start = 12.dp, end = 8.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .then(if (wordWrap) Modifier else Modifier.horizontalScroll(hScrollState))
                            .padding(horizontal = 14.dp)
                    ) {
                        val singleHighlightTransformation = remember(
                            findQuery,
                            activeMatchGlobalOffset,
                            colors.accent,
                            colors.accentInk
                        ) {
                            if (findQuery.isEmpty()) {
                                VisualTransformation.None
                            } else {
                                VisualTransformation { transformedInput ->
                                    TransformedText(
                                        text = buildSearchHighlightedText(
                                            text = transformedInput.text,
                                            chunkStartOffset = chunks.firstOrNull()?.startOffset ?: 0,
                                            findQuery = findQuery,
                                            activeMatchGlobalOffset = activeMatchGlobalOffset,
                                            accentColor = colors.accent,
                                            accentInk = colors.accentInk
                                        ),
                                        offsetMapping = OffsetMapping.Identity
                                    )
                                }
                            }
                        }
                        BasicTextField(
                            value = activeLocalValue,
                            onValueChange = onActiveLocalValueChange,
                            textStyle = textStyle,
                            cursorBrush = SolidColor(colors.accent),
                            visualTransformation = singleHighlightTransformation,
                            onTextLayout = { layoutResult = it },
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Text
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = (viewportHeight - 28.dp).coerceAtLeast(180.dp))
                                .focusRequester(focusRequester)
                        )
                    }
                }
            }
        } else {
            val density = LocalDensity.current
            val viewportHeightPx = with(density) { viewportHeight.toPx() }
            LaunchedEffect(activeMatchGlobalOffset, chunks.size) {
                val offset = activeMatchGlobalOffset ?: return@LaunchedEffect
                val chunkIdx = chunks.indexOfFirst { offset in it.startOffset until it.endOffset }
                    .takeIf { it >= 0 } ?: return@LaunchedEffect
                val isVisible = listState.layoutInfo.visibleItemsInfo.any { it.index == chunkIdx }
                if (!isVisible) {
                    listState.scrollToItem(chunkIdx)
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                itemsIndexed(
                    items = chunks,
                    key = { index, _ -> index }
                ) { chunkIndex, chunk ->
                    val isActive = (chunkIndex == activeChunkIndex) && !isReadOnly
                    TextChunkRow(
                        chunk = chunk,
                        isActive = isActive,
                        activeLocalValue = if (isActive) activeLocalValue else null,
                        isReadOnly = isReadOnly,
                        wordWrap = wordWrap,
                        hScrollState = hScrollState,
                        textStyle = textStyle,
                        gutterStyle = gutterStyle,
                        gutterBg = colors.track,
                        cursorColor = colors.accent,
                        findQuery = findQuery,
                        activeMatchGlobalOffset = activeMatchGlobalOffset,
                        accentInk = colors.accentInk,
                        requestFocusOnActivate = userActivatedChunk,
                        onActivateChunk = { tapOffset ->
                            userActivatedChunk = true
                            onActivateChunk(chunkIndex, tapOffset)
                        },
                        onActiveLocalValueChange = onActiveLocalValueChange,
                        onMatchBoundingBox = { box ->
                            val targetOffset = (box.top - viewportHeightPx / 3f).roundToInt().coerceAtLeast(0)
                            listState.animateScrollToItem(chunkIndex, targetOffset)
                            if (!wordWrap) {
                                val targetX = (box.left - 80f).roundToInt()
                                    .coerceIn(0, hScrollState.maxValue)
                                hScrollState.animateScrollTo(targetX)
                            }
                        }
                    )
                }

                if (!isReadOnly && chunks.isNotEmpty()) {
                    item(key = "bottom_tap_spacer") {
                        val lastIdx = chunks.lastIndex
                        val lastLen = chunks[lastIdx].displayText.length
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(viewportHeight.coerceAtLeast(220.dp))
                                .pointerInput(lastIdx, lastLen) {
                                    detectTapGestures {
                                        onActivateChunk(lastIdx, lastLen)
                                    }
                                }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TextChunkRow(
    chunk: TextChunk,
    isActive: Boolean,
    activeLocalValue: TextFieldValue?,
    isReadOnly: Boolean,
    wordWrap: Boolean,
    hScrollState: ScrollState,
    textStyle: TextStyle,
    gutterStyle: TextStyle,
    gutterBg: Color,
    cursorColor: Color,
    findQuery: String = "",
    activeMatchGlobalOffset: Int? = null,
    accentInk: Color = Color.White,
    requestFocusOnActivate: Boolean = false,
    onActivateChunk: (Int) -> Unit,
    onActiveLocalValueChange: (TextFieldValue) -> Unit,
    onMatchBoundingBox: (suspend (Rect) -> Unit)? = null,
    minEditorHeight: androidx.compose.ui.unit.Dp = 0.dp
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        if (!wordWrap) {
            val gutterText = remember(chunk.startLine, chunk.lineCount) {
                buildString(chunk.lineCount * 5) {
                    for (i in 0 until chunk.lineCount) {
                        append(chunk.startLine + i)
                        if (i < chunk.lineCount - 1) append('\n')
                    }
                }
            }
            Text(
                text = gutterText,
                style = gutterStyle,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .widthIn(min = 42.dp)
                    .fillMaxHeight()
                    .background(gutterBg)
                    .padding(start = 12.dp, end = 8.dp)
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .then(if (wordWrap) Modifier else Modifier.horizontalScroll(hScrollState))
                .padding(horizontal = 14.dp)
        ) {
            if (isActive && activeLocalValue != null) {
                val focusRequester = remember { FocusRequester() }
                val bringIntoViewRequester = remember { BringIntoViewRequester() }
                var editLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
                val density = LocalDensity.current
                val imeBottomPx = WindowInsets.ime.getBottom(density)
                var prevImeBottomPx by remember { mutableIntStateOf(imeBottomPx) }

                LaunchedEffect(requestFocusOnActivate) {
                    if (requestFocusOnActivate) {
                        focusRequester.requestFocus()
                    }
                }
                LaunchedEffect(imeBottomPx, activeLocalValue.selection) {
                    val rect = editLayoutResult?.getCursorRect(
                        activeLocalValue.selection.end.coerceIn(0, activeLocalValue.text.length)
                    )
                    if (rect != null) {
                        val padPx = with(density) { 28.dp.toPx() }
                        bringIntoViewRequester.bringIntoView(
                            Rect(
                                left = rect.left,
                                top = (rect.top - padPx).coerceAtLeast(0f),
                                right = rect.right,
                                bottom = rect.bottom + padPx
                            )
                        )
                    }
                    prevImeBottomPx = imeBottomPx
                }

                val chunkHighlightTransformation = remember(
                    findQuery,
                    chunk.startOffset,
                    activeMatchGlobalOffset,
                    cursorColor,
                    accentInk
                ) {
                    if (findQuery.isEmpty()) {
                        VisualTransformation.None
                    } else {
                        VisualTransformation { transformedInput ->
                            TransformedText(
                                text = buildSearchHighlightedText(
                                    text = transformedInput.text,
                                    chunkStartOffset = chunk.startOffset,
                                    findQuery = findQuery,
                                    activeMatchGlobalOffset = activeMatchGlobalOffset,
                                    accentColor = cursorColor,
                                    accentInk = accentInk
                                ),
                                offsetMapping = OffsetMapping.Identity
                            )
                        }
                    }
                }
                BasicTextField(
                    value = activeLocalValue,
                    onValueChange = onActiveLocalValueChange,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(cursorColor),
                    visualTransformation = chunkHighlightTransformation,
                    onTextLayout = { editLayoutResult = it },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Text
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (minEditorHeight > 0.dp) Modifier.heightIn(min = minEditorHeight) else Modifier)
                        .bringIntoViewRequester(bringIntoViewRequester)
                        .focusRequester(focusRequester)
                )
                LaunchedEffect(activeMatchGlobalOffset) {
                    val offset = activeMatchGlobalOffset ?: return@LaunchedEffect
                    if (offset !in chunk.startOffset until chunk.endOffset) return@LaunchedEffect
                    val res = snapshotFlow { editLayoutResult }.filterNotNull().first()
                    val localOffset = (offset - chunk.startOffset).coerceIn(0, res.layoutInput.text.length)
                    val box = runCatching { res.getBoundingBox(localOffset) }.getOrNull() ?: return@LaunchedEffect
                    onMatchBoundingBox?.invoke(box)
                }
            } else {
                var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
                LaunchedEffect(activeMatchGlobalOffset) {
                    val offset = activeMatchGlobalOffset ?: return@LaunchedEffect
                    if (offset !in chunk.startOffset until chunk.endOffset) return@LaunchedEffect
                    val res = snapshotFlow { layoutResult }.filterNotNull().first()
                    val localOffset = (offset - chunk.startOffset).coerceIn(0, res.layoutInput.text.length)
                    val box = runCatching { res.getBoundingBox(localOffset) }.getOrNull() ?: return@LaunchedEffect
                    onMatchBoundingBox?.invoke(box)
                }
                val highlightedChunkText = remember(
                    chunk.displayText,
                    chunk.startOffset,
                    findQuery,
                    activeMatchGlobalOffset,
                    cursorColor,
                    accentInk
                ) {
                    buildSearchHighlightedText(
                        text = chunk.displayText.ifEmpty { " " },
                        chunkStartOffset = chunk.startOffset,
                        findQuery = findQuery,
                        activeMatchGlobalOffset = activeMatchGlobalOffset,
                        accentColor = cursorColor,
                        accentInk = accentInk
                    )
                }
                Text(
                    text = highlightedChunkText,
                    style = textStyle,
                    softWrap = wordWrap,
                    onTextLayout = { layoutResult = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (!isReadOnly) {
                                Modifier.pointerInput(chunk.displayText) {
                                    detectTapGestures { offset ->
                                        val charIdx = layoutResult?.getOffsetForPosition(offset) ?: 0
                                        onActivateChunk(charIdx.coerceIn(0, chunk.displayText.length))
                                    }
                                }
                            } else {
                                Modifier
                            }
                        )
                )
            }
        }
    }
}
