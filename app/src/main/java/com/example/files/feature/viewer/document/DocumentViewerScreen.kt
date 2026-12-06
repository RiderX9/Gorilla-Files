package com.example.files.feature.viewer.document

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.*
import com.example.files.core.designsystem.component.*
import com.example.files.core.designsystem.dock.m3ExpressivePillBackdrop
import com.example.files.data.document.*
import com.example.files.domain.model.FileItem
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun DocumentViewerScreen(
    item: FileItem,
    showFileExtensions: Boolean,
    onBack: () -> Unit,
    onShare: (FileItem) -> Unit,
    onOpenWith: (FileItem) -> Unit,
    onEditAsText: ((FileItem) -> Unit)? = null,
    onShowProperties: (FileItem) -> Unit,
    viewModel: DocumentViewerViewModel = hiltViewModel()
) {
    val colors = FilesTheme.colors
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var moreMenuOpen by remember { mutableStateOf(false) }
    var showGoToPageSheet by remember { mutableStateOf(false) }

    LaunchedEffect(item.path, item.vaultId) {
        viewModel.loadDocument(item)
    }

    val pdfListState = rememberLazyListState()
    val slideListState = rememberLazyListState()
    val flowScrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val docBackdrop = rememberLayerBackdrop()

    var isFindOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var findMatches by remember { mutableStateOf<List<com.example.files.data.document.PdfSearchMatch>>(emptyList()) }
    var findMatchIndex by remember { mutableIntStateOf(0) }
    var isSearchingPdf by remember { mutableStateOf(false) }

    val isMoving = pdfListState.isScrollInProgress || slideListState.isScrollInProgress || flowScrollState.isScrollInProgress
    var interactionTick by remember { mutableIntStateOf(0) }
    var controlsVisible by remember { mutableStateOf(true) }

    LaunchedEffect(isMoving) {
        if (isMoving) controlsVisible = true
    }
    LaunchedEffect(state.zoomScale) {
        controlsVisible = true
        interactionTick++
    }
    LaunchedEffect(isMoving, interactionTick, state.content) {
        if (!isMoving) {
            delay(1200L)
            controlsVisible = false
        }
    }

    LaunchedEffect(findQuery, state.content) {
        val pdfContent = state.content as? DocumentContent.Pdf
        if (pdfContent == null || findQuery.isBlank()) {
            findMatches = emptyList()
            findMatchIndex = 0
            isSearchingPdf = false
            return@LaunchedEffect
        }
        isSearchingPdf = true
        delay(220L)
        val matches = pdfContent.session.searchText(findQuery)
        findMatches = matches
        findMatchIndex = 0
        isSearchingPdf = false
        if (matches.isNotEmpty()) {
            val match = matches.first()
            pdfListState.animateScrollToItem(match.pageIndex)
            val rectTop = match.normalizedRects.firstOrNull()?.top
            val pageSize = pdfListState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == match.pageIndex }?.size
            val viewportH = pdfListState.layoutInfo.viewportSize.height
            if (rectTop != null && pageSize != null && pageSize > 0) {
                val offsetPx = (rectTop * pageSize - viewportH / 3f).toInt().coerceAtLeast(0)
                pdfListState.animateScrollToItem(match.pageIndex, offsetPx)
            }
        }
    }

    LaunchedEffect(findMatchIndex, findMatches) {
        val match = findMatches.getOrNull(findMatchIndex) ?: return@LaunchedEffect
        pdfListState.animateScrollToItem(match.pageIndex)
        val rectTop = match.normalizedRects.firstOrNull()?.top ?: return@LaunchedEffect
        val pageSize = pdfListState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.index == match.pageIndex }?.size ?: return@LaunchedEffect
        if (pageSize > 0) {
            val viewportH = pdfListState.layoutInfo.viewportSize.height
            val offsetPx = (rectTop * pageSize - viewportH / 3f).toInt().coerceAtLeast(0)
            pdfListState.animateScrollToItem(match.pageIndex, offsetPx)
        }
    }

    val isScrolled by remember(state.content) {
        derivedStateOf {
            when (state.content) {
                is DocumentContent.Pdf -> pdfListState.firstVisibleItemIndex > 0 || pdfListState.firstVisibleItemScrollOffset > 12
                is DocumentContent.Presentation -> slideListState.firstVisibleItemIndex > 0 || slideListState.firstVisibleItemScrollOffset > 12
                is DocumentContent.PagedFlowDocument -> flowScrollState.value > 12
                else -> false
            }
        }
    }

    val subtitle = remember(state.content, item.sizeBytes) {
        val sizePart = FileFormatters.formatBytes(item.sizeBytes)
        when (val c = state.content) {
            is DocumentContent.Pdf -> "${c.pageCount} ${if (c.pageCount == 1) "page" else "pages"} · $sizePart"
            is DocumentContent.Spreadsheet -> "${c.sheets.size} ${if (c.sheets.size == 1) "sheet" else "sheets"} · $sizePart"
            is DocumentContent.Presentation -> "${c.slides.size} ${if (c.slides.size == 1) "slide" else "slides"} · $sizePart"
            is DocumentContent.PagedFlowDocument -> "${c.formatLabel} · $sizePart"
            else -> sizePart
        }
    }

    val currentPageNumber by remember(state.content) {
        derivedStateOf {
            when (val c = state.content) {
                is DocumentContent.Pdf -> (pdfListState.firstVisibleItemIndex + 1).coerceIn(1, c.pageCount.coerceAtLeast(1))
                is DocumentContent.Presentation -> (slideListState.firstVisibleItemIndex + 1).coerceIn(1, c.slides.size.coerceAtLeast(1))
                else -> 1
            }
        }
    }

    val totalPages = when (val c = state.content) {
        is DocumentContent.Pdf -> c.pageCount
        is DocumentContent.Presentation -> c.slides.size
        else -> 0
    }

    val canEditText = remember(item.name, item.mimeType) {
        FileCategoryClassifier.isEditableTextFile(item.name, item.mimeType) && onEditAsText != null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            StickyScreenTopBar(
                title = FileFormatters.displayName(item.name, false, showFileExtensions),
                subtitle = subtitle,
                heroTintColor = colors.c2Amber,
                isScrolled = isScrolled,
                onBackClick = onBack,
                modifier = Modifier.zIndex(1f)
            ) {
                TopBarActionIconButton(
                    icon = FilesIcons.Share,
                    contentDescription = "Share",
                    position = com.example.files.core.designsystem.component.TopBarActionPosition.FIRST,
                    onClick = { onShare(item) }
                )
                if (state.content is DocumentContent.Pdf) {
                    TopBarActionIconButton(
                        icon = FilesIcons.Search,
                        contentDescription = "Find in PDF",
                        position = com.example.files.core.designsystem.component.TopBarActionPosition.MIDDLE,
                        onClick = {
                            if (isFindOpen) {
                                isFindOpen = false
                                findQuery = ""
                                findMatches = emptyList()
                            } else {
                                isFindOpen = true
                            }
                        }
                    )
                }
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
                            if (state.content is DocumentContent.Pdf) {
                                add(PopupMenuAction("Find in PDF") {
                                    isFindOpen = true
                                })
                            }
                            if (canEditText) {
                                add(PopupMenuAction("Edit text") { onEditAsText?.invoke(item) })
                            }
                            add(PopupMenuAction("Open with") { onOpenWith(item) })
                            add(PopupMenuAction("Share") { onShare(item) })
                            add(PopupMenuAction("Properties") { onShowProperties(item) })
                        }
                    )
                }
            }

            AnimatedVisibility(visible = isFindOpen && state.content is DocumentContent.Pdf) {
                PdfFindBar(
                    query = findQuery,
                    isSearching = isSearchingPdf,
                    matchCount = findMatches.size,
                    currentMatchIndex = findMatchIndex,
                    onQueryChange = { findQuery = it },
                    onPrevMatch = {
                        if (findMatches.isNotEmpty()) {
                            findMatchIndex = (findMatchIndex - 1 + findMatches.size) % findMatches.size
                        }
                    },
                    onNextMatch = {
                        if (findMatches.isNotEmpty()) {
                            findMatchIndex = (findMatchIndex + 1) % findMatches.size
                        }
                    },
                    onClose = {
                        isFindOpen = false
                        findQuery = ""
                        findMatches = emptyList()
                    }
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .layerBackdrop(docBackdrop)
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = {
                            controlsVisible = !controlsVisible
                            if (controlsVisible) interactionTick++
                        })
                    }
            ) {
            when {
                state.isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            com.example.files.core.designsystem.component.FilesLoadingIndicator(
                                color = colors.accent,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "Loading document…",
                                style = FilesTypography.bodyMedium,
                                color = colors.mute
                            )
                        }
                    }
                }

                state.errorMessage != null -> {
                    FilesEmptyState(
                        icon = FilesIcons.Documents,
                        title = "Couldn’t preview document",
                        subtitle = state.errorMessage!!,
                        actionButtonText = "Open with",
                        onActionClick = { onOpenWith(item) }
                    )
                }

                else -> {
                    when (val content = state.content) {
                        is DocumentContent.PdfPasswordRequired -> {
                            PdfPasswordPromptSection(
                                item = item,
                                state = content,
                                onUnlock = { pw -> viewModel.loadDocument(item, pdfPassword = pw) },
                                onOpenWith = { onOpenWith(item) }
                            )
                        }

                        is DocumentContent.Pdf -> {
                            PdfContinuousView(
                                session = content.session,
                                pageCount = content.pageCount,
                                zoomScale = state.zoomScale,
                                listState = pdfListState,
                                findMatches = findMatches,
                                activeMatchIndex = findMatchIndex,
                                externalScrollTick = interactionTick,
                                onZoomPanInteraction = {
                                    controlsVisible = true
                                    interactionTick++
                                },
                                onZoomChange = viewModel::setZoom
                            )
                        }

                        is DocumentContent.PagedFlowDocument -> {
                            FlowDocumentView(
                                doc = content,
                                zoomScale = state.zoomScale,
                                scrollState = flowScrollState,
                                onZoomChange = viewModel::setZoom
                            )
                        }

                        is DocumentContent.Spreadsheet -> {
                            SpreadsheetView(
                                spreadsheet = content,
                                selectedSheetIndex = state.selectedSheetIndex,
                                selectedCell = state.selectedCell,
                                fontSizeSp = state.sheetFontSizeSp,
                                onSelectSheet = viewModel::selectSheet,
                                onSelectCell = viewModel::selectCell
                            )
                        }

                        is DocumentContent.Presentation -> {
                            PresentationSlidesView(
                                presentation = content,
                                zoomScale = state.zoomScale,
                                listState = slideListState,
                                onZoomChange = viewModel::setZoom
                            )
                        }

                        null -> Unit
                    }
                }
            }
            }
        }

        // Floating `.dctl` zoom / page control pill with liquid glass + auto-hide when idle
        val pillSpec = remember(state.content, totalPages, currentPageNumber, state.zoomScale) {
            when (val c = state.content) {
                is DocumentContent.Pdf, is DocumentContent.Presentation -> if (totalPages > 0) {
                    Triple("$currentPageNumber / $totalPages", totalPages > 1, 0)
                } else null
                is DocumentContent.PagedFlowDocument -> Triple("${(state.zoomScale * 100).roundToInt()}%", true, 1)
                is DocumentContent.Spreadsheet -> Triple(
                    if (c.sheets.size == 1) "1 sheet" else "${c.sheets.size} sheets",
                    false,
                    2
                )
                else -> null
            }
        }
        AnimatedVisibility(
            visible = pillSpec != null && controlsVisible,
            enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 2 }, animationSpec = tween(320)) + fadeOut(tween(320)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            if (pillSpec != null) {
                val (centerLabel, centerClickable, kind) = pillSpec
                FloatingDocControlPill(
                    centerLabel = centerLabel,
                    centerClickable = centerClickable,
                    backdrop = docBackdrop,
                    onMinus = {
                        interactionTick++
                        when (kind) {
                            0 -> viewModel.setZoom(state.zoomScale / 1.25f)
                            1 -> viewModel.setZoom(state.zoomScale / 1.2f)
                            2 -> viewModel.adjustSheetFontSize(-1.5f)
                        }
                    },
                    onCenterClick = {
                        interactionTick++
                        when (kind) {
                            0 -> showGoToPageSheet = true
                            1 -> viewModel.setZoom(1f)
                        }
                    },
                    onPlus = {
                        interactionTick++
                        when (kind) {
                            0 -> viewModel.setZoom(state.zoomScale * 1.25f)
                            1 -> viewModel.setZoom(state.zoomScale * 1.2f)
                            2 -> viewModel.adjustSheetFontSize(1.5f)
                        }
                    }
                )
            }
        }

        // Go-to-page bottom sheet (`#dpgGo` in `files-home.html`)
        FilesBottomSheet(
            visible = showGoToPageSheet && totalPages > 0,
            onDismissRequest = { showGoToPageSheet = false }
        ) {
            var pageField by remember(currentPageNumber) {
                mutableStateOf(stemSelectedTextFieldValue(currentPageNumber.toString(), true))
            }
            Text(
                text = "Go to page",
                style = FilesTypography.titleLarge,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Enter a page number between 1 and $totalPages",
                style = FilesTypography.bodySmall,
                color = colors.mute,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(10.dp))
            val submitGo: () -> Unit = {
                val target = pageField.text.trim().toIntOrNull()?.coerceIn(1, totalPages)
                showGoToPageSheet = false
                if (target != null) {
                    scope.launch {
                        when (state.content) {
                            is DocumentContent.Pdf -> pdfListState.animateScrollToItem(target - 1)
                            is DocumentContent.Presentation -> slideListState.animateScrollToItem(target - 1)
                            else -> Unit
                        }
                    }
                }
            }
            FilesPromptField(
                value = pageField,
                onValueChange = { pageField = it },
                placeholder = "1 – $totalPages",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submitGo() })
            )
            Spacer(Modifier.height(12.dp))
            FilesPillButton(text = "Go", onClick = submitGo)
            Spacer(Modifier.height(8.dp))
            val dismissGoTo = LocalBottomSheetDismiss.current ?: { showGoToPageSheet = false }
            FilesPillButton(
                text = stringResource(R.string.action_cancel),
                style = PillButtonStyle.GHOST,
                onClick = dismissGoTo
            )
        }
    }
}

@Composable
private fun FloatingDocControlPill(
    centerLabel: String,
    centerClickable: Boolean,
    backdrop: Backdrop,
    onMinus: () -> Unit,
    onCenterClick: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val isDark = colors.isDark
    val outlineBrush = Brush.linearGradient(
        colors = if (isDark) {
            listOf(Color.White.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.20f))
        } else {
            listOf(Color.White.copy(alpha = 0.90f), Color.Black.copy(alpha = 0.16f))
        }
    )
    Row(
        modifier = modifier
            .m3ExpressivePillBackdrop(
                shape = CircleShape,
                backdrop = backdrop
            )
            .padding(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .pressScale(0.9f)
                .size(40.dp)
                .clip(FilesShapes.Pill)
                .clickable(role = Role.Button, onClick = onMinus),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = FilesIcons.Minus,
                contentDescription = "Zoom out",
                tint = colors.ink,
                modifier = Modifier.size(20.dp)
            )
        }
        Box(
            modifier = Modifier
                .then(if (centerClickable) Modifier.pressScale(0.94f) else Modifier)
                .height(40.dp)
                .widthIn(min = 76.dp)
                .m3ExpressivePillBackdrop(shape = CircleShape, backdrop = backdrop)
                .then(
                    if (centerClickable) Modifier.clickable(role = Role.Button, onClick = onCenterClick)
                    else Modifier
                )
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = centerLabel,
                style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.ink
            )
        }
        Box(
            modifier = Modifier
                .pressScale(0.9f)
                .size(40.dp)
                .clip(FilesShapes.Pill)
                .clickable(role = Role.Button, onClick = onPlus),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = FilesIcons.Plus,
                contentDescription = "Zoom in",
                tint = colors.ink,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun PdfFindBar(
    query: String,
    isSearching: Boolean,
    matchCount: Int,
    currentMatchIndex: Int,
    onQueryChange: (String) -> Unit,
    onPrevMatch: () -> Unit,
    onNextMatch: () -> Unit,
    onClose: () -> Unit
) {
    val colors = FilesTheme.colors
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }
    var localValue by remember {
        mutableStateOf(TextFieldValue(query, androidx.compose.ui.text.TextRange(query.length)))
    }
    LaunchedEffect(query) {
        if (query != localValue.text) {
            localValue = TextFieldValue(query, androidx.compose.ui.text.TextRange(query.length))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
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
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(FilesShapes.Pill)
                    .background(colors.track)
                    .border(1.dp, colors.line, FilesShapes.Pill)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = FilesIcons.Search,
                    contentDescription = null,
                    tint = colors.mute,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = localValue,
                    onValueChange = {
                        localValue = it
                        onQueryChange(it.text)
                    },
                    singleLine = true,
                    textStyle = FilesTypography.bodyLarge.copy(color = colors.ink),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onNextMatch() }),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (localValue.text.isEmpty()) {
                                Text(
                                    text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                                        "Find in PDF…"
                                    } else {
                                        "Requires Android 15+"
                                    },
                                    style = FilesTypography.bodyLarge,
                                    color = colors.mute,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                )
            }

            PdfFinderIconButton(
                icon = FilesIcons.ChevronUp,
                contentDescription = "Previous match",
                tint = colors.ink,
                enabled = matchCount > 0,
                onClick = onPrevMatch
            )
            PdfFinderIconButton(
                icon = FilesIcons.ChevronDown,
                contentDescription = "Next match",
                tint = colors.ink,
                enabled = matchCount > 0,
                onClick = onNextMatch
            )
            PdfFinderIconButton(
                icon = FilesIcons.Close,
                contentDescription = "Close finder",
                tint = colors.ink,
                enabled = true,
                onClick = onClose
            )
        }

        if (query.isNotBlank()) {
            val statusText = when {
                isSearching -> "Searching…"
                matchCount == 0 -> "No matches"
                else -> "${currentMatchIndex + 1} of $matchCount ${if (matchCount == 1) "match" else "matches"}"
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
private fun PdfFinderIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val colors = FilesTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.92f else 1f,
        animationSpec = com.example.files.core.designsystem.FilesMotionScheme.fastSpatialSpec(),
        label = "pdfFindBtnScale"
    )
    val corner by animateDpAsState(
        targetValue = if (pressed && enabled) 12.dp else 22.dp,
        animationSpec = com.example.files.core.designsystem.FilesMotionScheme.fastSpatialSpec(),
        label = "pdfFindBtnCorner"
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
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun PdfPasswordPromptSection(
    item: FileItem,
    state: DocumentContent.PdfPasswordRequired,
    onUnlock: (String) -> Unit,
    onOpenWith: () -> Unit
) {
    val colors = FilesTheme.colors
    var pwValue by remember { mutableStateOf(TextFieldValue("")) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(FilesShapes.EmptyIcon)
                .background(colors.track),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = FilesIcons.LockClosed,
                contentDescription = null,
                tint = colors.c2Amber,
                modifier = Modifier.size(34.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Password-protected PDF",
            style = FilesTypography.titleLarge,
            color = colors.ink
        )
        Spacer(Modifier.height(6.dp))
        if (state.supportsNativeUnlock) {
            Text(
                text = "Enter the password to unlock “${item.name}”.",
                style = FilesTypography.bodyMedium,
                color = colors.mute,
                textAlign = TextAlign.Center
            )
            if (state.wrongPasswordAttempted) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Incorrect password. Try again.",
                    style = FilesTypography.bodySmall,
                    color = colors.danger
                )
            }
            Spacer(Modifier.height(16.dp))
            FilesPromptField(
                value = pwValue,
                onValueChange = { pwValue = it },
                placeholder = "PDF password",
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (pwValue.text.isNotEmpty()) onUnlock(pwValue.text)
                }),
                modifier = Modifier.widthIn(max = 360.dp)
            )
            Spacer(Modifier.height(12.dp))
            FilesPillButton(
                text = "Unlock PDF",
                enabled = pwValue.text.isNotEmpty(),
                onClick = { onUnlock(pwValue.text) },
                modifier = Modifier.widthIn(max = 360.dp)
            )
        } else {
            Text(
                text = "Android’s built-in PDF engine supports password unlocking starting on Android 15. Open this PDF in an external PDF reader to enter its password.",
                style = FilesTypography.bodyMedium,
                color = colors.mute,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            FilesPillButton(
                text = "Open with another app",
                onClick = onOpenWith,
                modifier = Modifier.widthIn(max = 320.dp)
            )
        }
    }
}

@Composable
private fun PdfContinuousView(
    session: PdfDocumentSession,
    pageCount: Int,
    zoomScale: Float,
    listState: androidx.compose.foundation.lazy.LazyListState,
    findMatches: List<com.example.files.data.document.PdfSearchMatch>,
    activeMatchIndex: Int,
    externalScrollTick: Int = 0,
    onZoomPanInteraction: () -> Unit = {},
    onZoomChange: (Float) -> Unit
) {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val baseWidthDp = (configuration.screenWidthDp - 24).coerceAtLeast(240).dp
    val baseWidthPx = with(density) { baseWidthDp.roundToPx() }
    var settledZoom by remember { mutableFloatStateOf(zoomScale) }
    LaunchedEffect(zoomScale) {
        delay(150L)
        settledZoom = zoomScale
    }
    val requestedWidthPx = (baseWidthPx * settledZoom.coerceIn(1f, 3f)).toInt()

    val currentZoom by rememberUpdatedState(zoomScale)
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var prevAppliedZoom by remember { mutableFloatStateOf(zoomScale) }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    val activeMatch = findMatches.getOrNull(activeMatchIndex)
    val matchesByPage = remember(findMatches) { findMatches.groupBy { it.pageIndex } }
    val flingScope = rememberCoroutineScope()
    var flingJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun applyZoomedPanDelta(deltaX: Float, deltaY: Float, zoom: Float) {
        val minPanX = -(viewportWidthPx * (zoom - 1f)).coerceAtLeast(0f)
        val minPanY = -(viewportHeightPx * (zoom - 1f)).coerceAtLeast(0f)
        panX = (panX + deltaX).coerceIn(minPanX, 0f)
        val rawY = panY + deltaY
        val clampedY = rawY.coerceIn(minPanY, 0f)
        val excessY = rawY - clampedY
        panY = clampedY
        if (excessY != 0f) {
            listState.dispatchRawDelta(-excessY / zoom)
            onZoomPanInteraction()
        } else if (deltaY != 0f) {
            onZoomPanInteraction()
        }
    }

    fun applyZoomAt(newZoomRaw: Float, focal: androidx.compose.ui.geometry.Offset, panDelta: androidx.compose.ui.geometry.Offset) {
        val oldZoom = prevAppliedZoom.coerceIn(1f, 3.2f)
        val newZoom = newZoomRaw.coerceIn(1f, 3.2f)
        val ratio = newZoom / oldZoom
        val minPanX = -(viewportWidthPx * (newZoom - 1f)).coerceAtLeast(0f)
        val minPanY = -(viewportHeightPx * (newZoom - 1f)).coerceAtLeast(0f)

        val rawPanX = focal.x - (focal.x - panX) * ratio + panDelta.x
        val rawPanY = focal.y - (focal.y - panY) * ratio + panDelta.y
        val clampedPanX = rawPanX.coerceIn(minPanX, 0f)
        val clampedPanY = rawPanY.coerceIn(minPanY, 0f)
        val excessY = rawPanY - clampedPanY

        panX = clampedPanX
        panY = clampedPanY
        prevAppliedZoom = newZoom
        onZoomChange(newZoom)
        if (excessY != 0f) {
            listState.dispatchRawDelta(-excessY / newZoom)
        }
    }

    // Keep pan clamped / centered when zoom changes via + / - pill buttons
    LaunchedEffect(zoomScale) {
        val oldZoom = prevAppliedZoom.coerceAtLeast(1f)
        if (zoomScale != oldZoom) {
            val ratio = zoomScale / oldZoom
            val cx = viewportWidthPx / 2f
            val cy = viewportHeightPx / 2f
            val minPanX = -(viewportWidthPx * (zoomScale - 1f)).coerceAtLeast(0f)
            val minPanY = -(viewportHeightPx * (zoomScale - 1f)).coerceAtLeast(0f)
            panX = (cx - (cx - panX) * ratio).coerceIn(minPanX, 0f)
            panY = (cy - (cy - panY) * ratio).coerceIn(minPanY, 0f)
            prevAppliedZoom = zoomScale
        }
        if (zoomScale <= 1.01f) {
            panX = 0f
            panY = 0f
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                viewportWidthPx = size.width
                viewportHeightPx = size.height
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    var lastSinglePos: androidx.compose.ui.geometry.Offset? = null
                    var velocityTracker: VelocityTracker? = null
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isNotEmpty()) {
                            flingJob?.cancel()
                        }
                        if (pressed.size >= 2) {
                            lastSinglePos = null
                            velocityTracker = null
                            val zoomFactor = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (zoomFactor != 1f || pan != androidx.compose.ui.geometry.Offset.Zero) {
                                val focal = if (centroid != androidx.compose.ui.geometry.Offset.Unspecified) {
                                    centroid
                                } else {
                                    androidx.compose.ui.geometry.Offset(viewportWidthPx / 2f, viewportHeightPx / 2f)
                                }
                                applyZoomAt(prevAppliedZoom * zoomFactor, focal, pan)
                                event.changes.forEach { it.consume() }
                            }
                        } else if (pressed.size == 1 && currentZoom > 1.02f) {
                            val change = pressed.first()
                            val tracker = velocityTracker ?: VelocityTracker().also { velocityTracker = it }
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val prev = lastSinglePos
                            if (prev != null) {
                                val delta = change.position - prev
                                applyZoomedPanDelta(delta.x, delta.y, currentZoom)
                                change.consume()
                            }
                            lastSinglePos = change.position
                        } else {
                            if (pressed.isEmpty() && velocityTracker != null && currentZoom > 1.02f) {
                                val vel = velocityTracker!!.calculateVelocity()
                                if (kotlin.math.abs(vel.x) > 150f || kotlin.math.abs(vel.y) > 150f) {
                                    val zoomAtRelease = currentZoom
                                    flingJob = flingScope.launch {
                                        val decay = exponentialDecay<Float>(frictionMultiplier = 1.0f)
                                        launch {
                                            var prevX = 0f
                                            AnimationState(initialValue = 0f, initialVelocity = vel.x).animateDecay(decay) {
                                                val dx = value - prevX
                                                prevX = value
                                                applyZoomedPanDelta(dx, 0f, zoomAtRelease)
                                            }
                                        }
                                        launch {
                                            var prevY = 0f
                                            AnimationState(initialValue = 0f, initialVelocity = vel.y).animateDecay(decay) {
                                                val dy = value - prevY
                                                prevY = value
                                                applyZoomedPanDelta(0f, dy, zoomAtRelease)
                                            }
                                        }
                                    }
                                }
                            }
                            lastSinglePos = null
                            velocityTracker = null
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        val target = if (prevAppliedZoom > 1.2f) 1f else 2f
                        applyZoomAt(target, tapOffset, androidx.compose.ui.geometry.Offset.Zero)
                    }
                )
            }
    ) {
        LazyColumn(
            state = listState,
            userScrollEnabled = zoomScale <= 1.02f,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panX
                    translationY = panY
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            items(count = pageCount, key = { it }) { pageIndex ->
                PdfSinglePageCard(
                    session = session,
                    pageIndex = pageIndex,
                    pageCount = pageCount,
                    widthDp = baseWidthDp,
                    requestedWidthPx = requestedWidthPx,
                    pageMatches = matchesByPage[pageIndex].orEmpty(),
                    activeMatch = activeMatch?.takeIf { it.pageIndex == pageIndex }
                )
            }
            item { Spacer(Modifier.height(92.dp)) }
        }

        if (pageCount > 1) {
            FastScrollbar(
                state = listState,
                itemCount = pageCount,
                contentPadding = PaddingValues(top = 10.dp, bottom = 92.dp),
                labelForIndex = { idx -> "Page ${idx + 1} / $pageCount" },
                externalScrollTick = externalScrollTick
            )
        }
    }
}

@Composable
private fun PdfSinglePageCard(
    session: PdfDocumentSession,
    pageIndex: Int,
    pageCount: Int,
    widthDp: Dp,
    requestedWidthPx: Int,
    pageMatches: List<com.example.files.data.document.PdfSearchMatch>,
    activeMatch: com.example.files.data.document.PdfSearchMatch?
) {
    var ratio by remember(session, pageIndex) { mutableFloatStateOf(1f / 1.414f) }
    var bitmap by remember(session, pageIndex) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(session, pageIndex) {
        ratio = session.getPageWidthToHeightRatio(pageIndex)
    }

    LaunchedEffect(session, pageIndex, requestedWidthPx) {
        val rendered = session.renderPage(pageIndex, requestedWidthPx)
        if (rendered != null) {
            bitmap = rendered
        }
    }

    val heightDp = widthDp / ratio.coerceAtLeast(0.2f)
    Box(
        modifier = Modifier
            .width(widthDp)
            .height(heightDp)
            .shadow(8.dp, RoundedCornerShape(6.dp))
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Page ${pageIndex + 1} of $pageCount",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
            if (pageMatches.isNotEmpty()) {
                val accentColor = FilesTheme.colors.accent
                androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                    for (match in pageMatches) {
                        val isActive = match === activeMatch
                        val fillColor = if (isActive) {
                            accentColor.copy(alpha = 0.48f)
                        } else {
                            accentColor.copy(alpha = 0.24f)
                        }
                        for (rect in match.normalizedRects) {
                            val left = rect.left * size.width
                            val top = rect.top * size.height
                            val w = (rect.right - rect.left) * size.width
                            val h = (rect.bottom - rect.top) * size.height
                            drawRect(
                                color = fillColor,
                                topLeft = androidx.compose.ui.geometry.Offset(left, top),
                                size = androidx.compose.ui.geometry.Size(w, h)
                            )
                            if (isActive) {
                                drawRect(
                                    color = accentColor,
                                    topLeft = androidx.compose.ui.geometry.Offset(left, top),
                                    size = androidx.compose.ui.geometry.Size(w, h),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Text(
                text = "Page ${pageIndex + 1}",
                style = FilesTypography.labelMedium,
                color = Color(0xFF8A948E)
            )
        }
    }
}

@Composable
private fun FlowDocumentView(
    doc: DocumentContent.PagedFlowDocument,
    zoomScale: Float,
    scrollState: ScrollState,
    onZoomChange: (Float) -> Unit
) {
    val currentZoom by rememberUpdatedState(zoomScale)
    val baseBodySp = (14f * zoomScale).coerceIn(10f, 28f)
    val pageTextColor = Color(0xFF1B1F1D)
    val pageMuteColor = Color(0xFF6A746E)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.changes.size >= 2) {
                            val z = ev.calculateZoom()
                            if (z != 1f) {
                                onZoomChange(currentZoom * z)
                                ev.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 100.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .shadow(8.dp, RoundedCornerShape(6.dp))
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White)
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (doc.blocks.isEmpty()) {
                    Text(
                        text = "(Empty document)",
                        fontSize = baseBodySp.sp,
                        color = pageMuteColor
                    )
                }
                doc.blocks.forEach { block ->
                    when (block) {
                        is DocBlock.Heading -> {
                            val scale = when (block.level) {
                                1 -> 1.75f
                                2 -> 1.38f
                                3 -> 1.18f
                                else -> 1.06f
                            }
                            Text(
                                text = block.text,
                                fontFamily = BricolageGrotesqueFamily,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = (baseBodySp * scale).sp,
                                lineHeight = (baseBodySp * scale * 1.22f).sp,
                                color = pageTextColor,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                            )
                        }

                        is DocBlock.Paragraph -> {
                            Text(
                                text = block.text,
                                fontFamily = if (block.isMonospace) FontFamily.Monospace else BricolageGrotesqueFamily,
                                fontWeight = if (block.isBold) FontWeight.Bold else FontWeight.Normal,
                                fontStyle = if (block.isItalic) FontStyle.Italic else FontStyle.Normal,
                                fontSize = baseBodySp.sp,
                                lineHeight = (baseBodySp * 1.5f).sp,
                                color = pageTextColor
                            )
                        }

                        is DocBlock.BulletItem -> {
                            Row(
                                modifier = Modifier.padding(start = (block.indentLevel * 14).dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                if (block.checkedState != null) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 3.dp, end = 8.dp)
                                            .size(15.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(if (block.checkedState) Color(0xFF1F9D5C) else Color.Transparent)
                                            .border(
                                                1.5.dp,
                                                if (block.checkedState) Color(0xFF1F9D5C) else pageMuteColor,
                                                RoundedCornerShape(3.dp)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (block.checkedState) {
                                            Icon(
                                                imageVector = FilesIcons.Check,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(10.dp)
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "•  ",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = baseBodySp.sp,
                                        color = pageTextColor
                                    )
                                }
                                Text(
                                    text = block.text,
                                    fontFamily = BricolageGrotesqueFamily,
                                    fontSize = baseBodySp.sp,
                                    lineHeight = (baseBodySp * 1.45f).sp,
                                    color = pageTextColor,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        is DocBlock.CodeFence -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFFF2F5F3))
                                    .border(1.dp, Color(0xFFDCE3DE), RoundedCornerShape(10.dp))
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = block.code,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = (baseBodySp * 0.9f).sp,
                                    lineHeight = (baseBodySp * 1.4f).sp,
                                    color = pageTextColor
                                )
                            }
                        }

                        is DocBlock.Quote -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .heightIn(min = 24.dp)
                                        .background(Color(0xFF1F9D5C))
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = block.text,
                                    fontStyle = FontStyle.Italic,
                                    fontSize = baseBodySp.sp,
                                    color = pageMuteColor
                                )
                            }
                        }

                        is DocBlock.Table -> {
                            DocInlineTable(
                                table = block,
                                fontSizeSp = (baseBodySp * 0.92f)
                            )
                        }

                        is DocBlock.EmbeddedImage -> {
                            if (!block.bitmap.isRecycled) {
                                Image(
                                    bitmap = block.bitmap.asImageBitmap(),
                                    contentDescription = block.caption,
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                )
                            }
                        }

                        DocBlock.HorizontalDivider -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                                    .height(1.dp)
                                    .background(Color(0xFFDFE4E0))
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DocInlineTable(
    table: DocBlock.Table,
    fontSizeSp: Float
) {
    val hScroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(hScroll)
            .border(1.dp, Color(0xFFDFE4E0), RoundedCornerShape(6.dp))
    ) {
        if (table.headers.isNotEmpty()) {
            Row(modifier = Modifier.background(Color(0xFFF3F6F4))) {
                table.headers.forEach { header ->
                    Text(
                        text = header,
                        fontWeight = FontWeight.Bold,
                        fontSize = fontSizeSp.sp,
                        color = Color(0xFF1B1F1D),
                        modifier = Modifier
                            .widthIn(min = 92.dp, max = 220.dp)
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .background(Color(0xFF1B1F1D))
            )
        }
        table.rows.forEach { row ->
            Row {
                row.forEach { cell ->
                    Text(
                        text = cell,
                        fontSize = fontSizeSp.sp,
                        color = Color(0xFF1B1F1D),
                        modifier = Modifier
                            .widthIn(min = 92.dp, max = 220.dp)
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0xFFDFE4E0))
            )
        }
    }
}

@Composable
private fun SpreadsheetView(
    spreadsheet: DocumentContent.Spreadsheet,
    selectedSheetIndex: Int,
    selectedCell: Pair<Int, Int>,
    fontSizeSp: Float,
    onSelectSheet: (Int) -> Unit,
    onSelectCell: (Int, Int) -> Unit
) {
    val colors = FilesTheme.colors
    if (spreadsheet.sheets.isEmpty()) {
        FilesEmptyState(
            icon = FilesIcons.Documents,
            title = "Workbook has no sheets",
            subtitle = "This spreadsheet contains no readable rows."
        )
        return
    }

    val safeIndex = selectedSheetIndex.coerceIn(0, spreadsheet.sheets.lastIndex)
    val sheet = spreadsheet.sheets[safeIndex]
    val colCount = sheet.columnCount.coerceAtLeast(1)
    val (selRow, selCol) = selectedCell
    val activeCell = sheet.rows.getOrNull(selRow)?.getOrNull(selCol)
    val cellAddress = "${SpreadsheetSheet.columnLabel(selCol)}${selRow + 1}"
    val formulaOrVal = when {
        activeCell == null -> ""
        !activeCell.formula.isNullOrBlank() -> "=${activeCell.formula}  →  ${activeCell.displayValue}"
        else -> activeCell.displayValue
    }

    val sharedHScroll = rememberScrollState()
    val cellWidth = (fontSizeSp * 7.4f).dp.coerceIn(84.dp, 168.dp)
    val rowNumWidth = 44.dp
    val rowHeight = (fontSizeSp * 2.8f).dp.coerceIn(36.dp, 54.dp)

    Column(modifier = Modifier.fillMaxSize()) {
        // `.stabs` sheet tabs
        if (spreadsheet.sheets.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                spreadsheet.sheets.forEachIndexed { idx, s ->
                    val on = idx == safeIndex
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(FilesShapes.Pill)
                            .background(if (on) colors.accent else colors.surface)
                            .border(
                                1.dp,
                                if (on) Color.Transparent else colors.line,
                                FilesShapes.Pill
                            )
                            .clickable(role = Role.Tab) { onSelectSheet(idx) }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = s.name,
                            style = FilesTypography.labelLarge,
                            color = if (on) colors.accentInk else colors.ink
                        )
                    }
                }
            }
        }

        // `.sfx` formula bar matching `files-home.html` line 457
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 6.dp)
                .clip(FilesShapes.FormulaBar)
                .background(colors.surface)
                .border(1.dp, colors.line, FilesShapes.FormulaBar)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = cellAddress,
                style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.accent,
                modifier = Modifier.widthIn(min = 38.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = formulaOrVal.ifEmpty { "Empty cell" },
                style = FilesTypography.bodyMedium,
                color = if (formulaOrVal.isEmpty()) colors.mute else colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        if (spreadsheet.truncatedRowNotice != null) {
            Text(
                text = spreadsheet.truncatedRowNotice,
                style = FilesTypography.labelSmall,
                color = colors.mute,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
            )
        }

        // Sticky column letters row (`A`, `B`, `C`...)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.track)
                .border(1.dp, colors.line)
        ) {
            Box(
                modifier = Modifier
                    .width(rowNumWidth)
                    .height(34.dp)
                    .background(colors.track)
                    .border(0.5.dp, colors.line),
                contentAlignment = Alignment.Center
            ) {
                Text(text = "", fontSize = 11.sp, color = colors.mute)
            }
            Row(modifier = Modifier.horizontalScroll(sharedHScroll)) {
                for (c in 0 until colCount) {
                    Box(
                        modifier = Modifier
                            .width(cellWidth)
                            .height(34.dp)
                            .border(0.5.dp, colors.line),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = SpreadsheetSheet.columnLabel(c),
                            fontSize = (fontSizeSp * 0.85f).sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.mute
                        )
                    }
                }
            }
        }

        // Virtualized `.sgrid` rows
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.surface),
            contentPadding = PaddingValues(bottom = 96.dp)
        ) {
            itemsIndexed(sheet.rows, key = { idx, _ -> idx }) { rIdx, rowCells ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    // Sticky left row number (`1`, `2`, `3`...)
                    Box(
                        modifier = Modifier
                            .width(rowNumWidth)
                            .height(rowHeight)
                            .background(colors.track)
                            .border(0.5.dp, colors.line),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${rIdx + 1}",
                            fontSize = (fontSizeSp * 0.85f).sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.mute
                        )
                    }
                    Row(modifier = Modifier.horizontalScroll(sharedHScroll)) {
                        for (cIdx in 0 until colCount) {
                            val cell = rowCells.getOrNull(cIdx)
                            val isSelected = rIdx == selRow && cIdx == selCol
                            val bg = when {
                                cell?.isHeader == true -> colors.accent.copy(alpha = 0.10f)
                                else -> colors.surface
                            }
                            Box(
                                modifier = Modifier
                                    .width(cellWidth)
                                    .height(rowHeight)
                                    .background(bg)
                                    .then(
                                        if (isSelected) Modifier.border(2.dp, colors.accent)
                                        else Modifier.border(0.5.dp, colors.line)
                                    )
                                    .clickable { onSelectCell(rIdx, cIdx) }
                                    .padding(horizontal = 8.dp),
                                contentAlignment = if (cell?.isNumeric == true) Alignment.CenterEnd else Alignment.CenterStart
                            ) {
                                Text(
                                    text = cell?.displayValue.orEmpty(),
                                    fontSize = fontSizeSp.sp,
                                    fontWeight = if (cell?.isHeader == true) FontWeight.Bold else FontWeight.Normal,
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PresentationSlidesView(
    presentation: DocumentContent.Presentation,
    zoomScale: Float,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onZoomChange: (Float) -> Unit
) {
    val configuration = LocalConfiguration.current
    val baseWidthDp = (configuration.screenWidthDp - 24).coerceAtLeast(240).dp
    val scaledWidthDp = baseWidthDp * zoomScale
    val hScroll = rememberScrollState()
    val currentZoom by rememberUpdatedState(zoomScale)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.changes.size >= 2) {
                            val z = ev.calculateZoom()
                            if (z != 1f) {
                                onZoomChange(currentZoom * z)
                                ev.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
            }
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .then(if (zoomScale > 1.02f) Modifier.horizontalScroll(hScroll) else Modifier),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            itemsIndexed(presentation.slides, key = { _, s -> s.slideNumber }) { _, slide ->
                val bgColor = slide.backgroundArgb?.let { Color(it) } ?: Color.White
                val lum = (0.299f * bgColor.red + 0.587f * bgColor.green + 0.114f * bgColor.blue)
                val fgColor = if (lum < 0.45f) Color.White else Color(0xFF1B1F1D)
                val mutedFg = fgColor.copy(alpha = 0.68f)

                Box(
                    modifier = Modifier
                        .width(scaledWidthDp)
                        .heightIn(min = scaledWidthDp * 9f / 16f)
                        .shadow(8.dp, RoundedCornerShape(8.dp))
                        .clip(RoundedCornerShape(8.dp))
                        .background(bgColor)
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!slide.title.isNullOrBlank()) {
                            Text(
                                text = slide.title,
                                fontFamily = BricolageGrotesqueFamily,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = (18f * zoomScale).sp,
                                color = fgColor
                            )
                        }
                        slide.bodyLines.forEach { line ->
                            Text(
                                text = "•  $line",
                                fontFamily = BricolageGrotesqueFamily,
                                fontSize = (13.5f * zoomScale).sp,
                                lineHeight = (18.5f * zoomScale).sp,
                                color = fgColor
                            )
                        }
                        slide.images.forEach { bmp ->
                            if (!bmp.isRecycled) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = (150f * zoomScale).dp)
                                        .clip(RoundedCornerShape(6.dp))
                                )
                            }
                        }
                        slide.tables.forEach { tbl ->
                            DocInlineTable(table = tbl, fontSizeSp = 12f * zoomScale)
                        }
                        if (!slide.unsupportedElementsNotice.isNullOrBlank()) {
                            Text(
                                text = slide.unsupportedElementsNotice,
                                fontSize = (11.5f * zoomScale).sp,
                                fontStyle = FontStyle.Italic,
                                color = mutedFg
                            )
                        }
                        if (slide.title.isNullOrBlank() && slide.bodyLines.isEmpty() &&
                            slide.images.isEmpty() && slide.tables.isEmpty() && slide.unsupportedElementsNotice.isNullOrBlank()
                        ) {
                            Text(
                                text = "(Blank slide)",
                                fontSize = 12.sp,
                                color = mutedFg
                            )
                        }
                        Text(
                            text = "${slide.slideNumber}",
                            fontSize = 11.sp,
                            color = mutedFg,
                            modifier = Modifier.align(Alignment.End)
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(92.dp)) }
        }

        val slideCount = presentation.slides.size
        if (slideCount > 1) {
            FastScrollbar(
                state = listState,
                itemCount = slideCount,
                contentPadding = PaddingValues(top = 10.dp, bottom = 92.dp),
                labelForIndex = { idx -> "Slide ${idx + 1} / $slideCount" }
            )
        }
    }
}
