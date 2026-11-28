package com.example.files.feature.viewer.photo

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.files.core.designsystem.dock.kernelSuGlassBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import coil3.size.Size
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.*
import com.example.files.core.designsystem.component.*
import com.example.files.domain.model.FileDetails
import com.example.files.domain.model.FileItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

@Composable
fun PhotoViewerScreen(
    initialSiblings: List<FileItem>,
    initialIndex: Int,
    showFileExtensions: Boolean,
    keepDeletedDays: Int,
    onClose: () -> Unit,
    onShare: (FileItem) -> Unit,
    onOpenWith: (FileItem) -> Unit,
    onShowToast: (String) -> Unit,
    viewModel: PhotoViewerViewModel = hiltViewModel()
) {
    val colors = FilesTheme.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val favoritePaths by viewModel.favoritePaths.collectAsStateWithLifecycle()

    var items by remember(initialSiblings) {
        mutableStateOf(initialSiblings.ifEmpty { emptyList() })
    }
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, items.lastIndex),
        pageCount = { items.size }
    )
    LaunchedEffect(initialSiblings) {
        if (initialSiblings.size == 1) {
            val anchor = initialSiblings.first()
            val (siblings, resolvedIdx) = viewModel.loadSiblingImages(anchor)
            if (siblings.size > 1) {
                items = siblings
                pagerState.scrollToPage(resolvedIdx.coerceIn(0, siblings.lastIndex))
            }
        }
    }
    val currentPage = pagerState.currentPage.coerceIn(0, items.lastIndex)
    val currentItem = items[currentPage]

    var chromeVisible by remember { mutableStateOf(true) }
    var slideshowActive by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }
    var showInfoSheet by remember { mutableStateOf(false) }
    var showDeleteConfirmSheet by remember { mutableStateOf(false) }
    var transientTag by remember { mutableStateOf<String?>(null) }

    // Per-page transform state
    var zoomScale by remember(currentItem.id) { mutableFloatStateOf(1f) }
    var panOffset by remember(currentItem.id) { mutableStateOf(Offset.Zero) }
    var rotationDeg by remember(currentItem.id) { mutableIntStateOf(0) }
    var dismissDragY by remember(currentItem.id) { mutableFloatStateOf(0f) }
    var exifRefreshGeneration by remember(currentItem.id) { mutableIntStateOf(0) }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(currentItem.path) {
        viewModel.recordOpened(currentItem)
    }

    LaunchedEffect(transientTag) {
        if (transientTag != null) {
            delay(1_250L)
            transientTag = null
        }
    }

    LaunchedEffect(slideshowActive, items.size) {
        if (slideshowActive && items.size > 1) {
            while (slideshowActive && items.size > 1) {
                delay(3_000L)
                val next = (pagerState.currentPage + 1) % items.size
                pagerState.animateScrollToPage(next)
            }
        }
    }

    val shouldInterceptBack = showInfoSheet || showDeleteConfirmSheet || moreMenuOpen || zoomScale > 1.02f
    BackHandler(enabled = shouldInterceptBack) {
        when {
            showInfoSheet -> showInfoSheet = false
            showDeleteConfirmSheet -> showDeleteConfirmSheet = false
            moreMenuOpen -> moreMenuOpen = false
            zoomScale > 1.02f -> {
                val startZoom = zoomScale
                val startPan = panOffset
                scope.launch {
                    animate(
                        initialValue = 0f,
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                    ) { progress, _ ->
                        zoomScale = androidx.compose.ui.util.lerp(startZoom, 1f, progress)
                        panOffset = Offset(
                            x = androidx.compose.ui.util.lerp(startPan.x, 0f, progress),
                            y = androidx.compose.ui.util.lerp(startPan.y, 0f, progress)
                        )
                    }
                }
            }
        }
    }

    val dismissProgress = (abs(dismissDragY) / with(density) { 260.dp.toPx() }).coerceIn(0f, 1f)
    val backgroundAlpha = (1f - dismissProgress * 0.65f).coerceIn(0.25f, 1f)
    val viewerBackdrop = rememberLayerBackdrop()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = backgroundAlpha))
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.Escape -> {
                            onClose()
                            true
                        }
                        Key.DirectionRight -> {
                            if (currentPage < items.lastIndex) {
                                scope.launch { pagerState.animateScrollToPage(currentPage + 1) }
                            }
                            true
                        }
                        Key.DirectionLeft -> {
                            if (currentPage > 0) {
                                scope.launch { pagerState.animateScrollToPage(currentPage - 1) }
                            }
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = zoomScale <= 1.02f && abs(dismissDragY) < 8f,
            key = { idx -> items[idx].id },
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(viewerBackdrop)
        ) { pageIdx ->
            val pageItem = items[pageIdx]
            val isActivePage = pageIdx == currentPage
            val pageZoom = if (isActivePage) zoomScale else 1f
            val pagePan = if (isActivePage) panOffset else Offset.Zero
            val pageRot = if (isActivePage) rotationDeg else 0
            val pageDismissY = if (isActivePage) dismissDragY else 0f
            val pageOffset = pagerState.getOffsetDistanceInPages(pageIdx)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (pageOffset <= 0f) 1f else 0f)
                    .graphicsLayer {
                        when {
                            pageOffset < -1f || pageOffset > 1f -> {
                                alpha = 0f
                            }
                            pageOffset <= 0f -> {
                                alpha = 1f
                                translationX = 0f
                                scaleX = 1f
                                scaleY = 1f
                            }
                            else -> {
                                alpha = (1f - pageOffset).coerceIn(0f, 1f)
                                translationX = size.width * -pageOffset
                                val scale = 0.75f + (1f - 0.75f) * (1f - abs(pageOffset))
                                scaleX = scale
                                scaleY = scale
                            }
                        }
                    }
            ) {
                ZoomablePhotoStage(
                    item = pageItem,
                    refreshKey = if (isActivePage) exifRefreshGeneration else 0,
                    zoomScale = pageZoom,
                    panOffset = pagePan,
                    rotationDegrees = pageRot,
                    dismissOffsetY = pageDismissY,
                    onTransformUpdate = { newZoom, newPan ->
                        if (isActivePage) {
                            zoomScale = newZoom
                            panOffset = newPan
                        }
                    },
                    onSingleTap = { chromeVisible = !chromeVisible },
                    onVerticalDismissDrag = { dy ->
                        if (isActivePage) dismissDragY = dy
                    },
                    onDismissTriggered = onClose
                )
            }
        }

        val badgeText = transientTag

        AnimatedVisibility(
            visible = badgeText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 74.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(FilesShapes.Pill)
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = badgeText.orEmpty(),
                    style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
            }
        }

        // `"Save rotation"` floating button when a writable JPEG is rotated
        val showSaveRotationPill = rotationDeg % 360 != 0 && viewModel.canSaveExifRotation(currentItem)
        AnimatedVisibility(
            visible = showSaveRotationPill && chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 96.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(FilesShapes.Pill)
                    .background(colors.accent)
                    .clickable(role = Role.Button) {
                        val delta = rotationDeg
                        viewModel.saveExifRotation(currentItem, delta) { ok, msg ->
                            if (ok) {
                                context.imageLoader.memoryCache?.apply {
                                    remove(MemoryCache.Key(currentItem.path))
                                    currentItem.uriString?.let { remove(MemoryCache.Key(it)) }
                                }
                                runCatching {
                                    context.imageLoader.diskCache?.remove(currentItem.path)
                                    currentItem.uriString?.let { context.imageLoader.diskCache?.remove(it) }
                                }
                                rotationDeg = 0
                                exifRefreshGeneration++
                                transientTag = msg
                            } else {
                                onShowToast(msg)
                            }
                        }
                    }
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Save rotation",
                    style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.accentInk
                )
            }
        }

        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        // Top Bar — GorillaGallery Liquid Glass
        AnimatedVisibility(
            visible = chromeVisible,
            enter = slideInVertically(animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)) { -it } + fadeIn(animationSpec = tween(durationMillis = 200, easing = LinearEasing)),
            exit = slideOutVertically(animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing)) { -it } + fadeOut(animationSpec = tween(durationMillis = 140, easing = LinearEasing)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isLandscape) {
                    // Joined Back + Title/Counter capsule for landscape mode
                    Box(
                        modifier = Modifier
                            .height(52.dp)
                            .wrapContentWidth()
                            .clip(FilesShapes.Pill)
                            .pressScale(0.94f)
                            .kernelSuGlassBackdrop(
                                backdrop = viewerBackdrop,
                                shape = FilesShapes.Pill
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onClose
                            )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxHeight().padding(start = 8.dp, end = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = FilesIcons.ChevronLeft,
                                    contentDescription = stringResource(R.string.cd_back),
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = FileFormatters.displayName(currentItem.name, false, showFileExtensions),
                                    style = FilesTypography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 13.5.sp),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val countPrefix = if (items.size > 1) "${currentPage + 1} of ${items.size} · " else ""
                                Text(
                                    text = "$countPrefix${FileFormatters.formatBytes(currentItem.sizeBytes)}",
                                    style = FilesTypography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                } else {
                    // Back button — 48dp liquid glass circle
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .pressScale(0.88f)
                            .kernelSuGlassBackdrop(
                                backdrop = viewerBackdrop,
                                shape = CircleShape
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onClose
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = FilesIcons.ChevronLeft,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    // Center info pill — Liquid glass capsule displaying name & counter
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = 10.dp)
                            .wrapContentWidth()
                            .pressScale(0.94f)
                            .kernelSuGlassBackdrop(
                                backdrop = viewerBackdrop,
                                shape = FilesShapes.Pill
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { showInfoSheet = true }
                            )
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = FileFormatters.displayName(currentItem.name, false, showFileExtensions),
                                style = FilesTypography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 13.5.sp),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val countPrefix = if (items.size > 1) "${currentPage + 1} of ${items.size} · " else ""
                            Text(
                                text = "$countPrefix${FileFormatters.formatBytes(currentItem.sizeBytes)}",
                                style = FilesTypography.labelSmall.copy(fontSize = 10.5.sp),
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // More menu button — 48dp liquid glass circle
                Box {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .pressScale(0.88f)
                            .kernelSuGlassBackdrop(
                                backdrop = viewerBackdrop,
                                shape = CircleShape
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { moreMenuOpen = true }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = FilesIcons.MoreVertical,
                            contentDescription = stringResource(R.string.cd_more_options),
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    FilesAnchoredPopupMenu(
                        expanded = moreMenuOpen,
                        onDismissRequest = { moreMenuOpen = false },
                        actions = buildList {
                            if (items.size > 1) {
                                add(
                                    PopupMenuAction("Slideshow", isChecked = slideshowActive) {
                                        slideshowActive = !slideshowActive
                                        transientTag = if (slideshowActive) "Slideshow on" else "Slideshow off"
                                    }
                                )
                            }
                            if (showSaveRotationPill) {
                                add(
                                    PopupMenuAction("Save rotation") {
                                        viewModel.saveExifRotation(currentItem, rotationDeg) { ok, msg ->
                                            if (ok) {
                                                context.imageLoader.memoryCache?.apply {
                                                    remove(MemoryCache.Key(currentItem.path))
                                                    currentItem.uriString?.let { remove(MemoryCache.Key(it)) }
                                                }
                                                runCatching {
                                                    context.imageLoader.diskCache?.remove(currentItem.path)
                                                    currentItem.uriString?.let { context.imageLoader.diskCache?.remove(it) }
                                                }
                                                rotationDeg = 0
                                                exifRefreshGeneration++
                                                transientTag = msg
                                            } else {
                                                onShowToast(msg)
                                            }
                                        }
                                    }
                                )
                            }
                            add(PopupMenuAction("Details") { showInfoSheet = true })
                            add(PopupMenuAction("Open with") { onOpenWith(currentItem) })
                            add(PopupMenuAction("Share") { onShare(currentItem) })
                            if (currentItem.isVaultItem) {
                                add(
                                    PopupMenuAction("Restore") {
                                        val target = currentItem
                                        viewModel.restoreFromVault(
                                            item = target,
                                            onRestored = { msg ->
                                                onShowToast(msg)
                                                val updated = items.filterNot { it.id == target.id }
                                                if (updated.isEmpty()) onClose() else items = updated
                                            },
                                            onError = { err -> onShowToast(err) }
                                        )
                                    }
                                )
                            }
                            add(PopupMenuAction("Delete", isDestructive = true) { showDeleteConfirmSheet = true })
                        }
                    )
                }
            }
        }

        // Bottom Bar — GorillaGallery Floating Liquid Glass Capsule
        AnimatedVisibility(
            visible = chromeVisible,
            enter = slideInVertically(animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)) { it } + fadeIn(animationSpec = tween(durationMillis = 200, easing = LinearEasing)),
            exit = slideOutVertically(animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing)) { it } + fadeOut(animationSpec = tween(durationMillis = 140, easing = LinearEasing)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            val isBookmarked = currentItem.path in favoritePaths
            Box(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
                    .kernelSuGlassBackdrop(
                        backdrop = viewerBackdrop,
                        shape = FilesShapes.Pill
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (currentItem.isVaultItem) {
                        ViewerLiquidGlassAction(
                            icon = FilesIcons.RestoreFromTrash,
                            contentDescription = "Restore",
                            onClick = {
                                val target = currentItem
                                viewModel.restoreFromVault(
                                    item = target,
                                    onRestored = { msg ->
                                        onShowToast(msg)
                                        val updated = items.filterNot { it.id == target.id }
                                        if (updated.isEmpty()) onClose() else items = updated
                                    },
                                    onError = { err -> onShowToast(err) }
                                )
                            }
                        )
                    } else {
                        ViewerLiquidGlassAction(
                            icon = if (isBookmarked) FilesIcons.StarFilled else FilesIcons.Star,
                            tint = if (isBookmarked) colors.starGold else Color.White,
                            contentDescription = if (isBookmarked) "Starred" else "Star",
                            onClick = {
                                viewModel.toggleBookmark(currentItem) { msg -> transientTag = msg }
                            }
                        )
                    }
                    ViewerLiquidGlassAction(
                        icon = FilesIcons.Share,
                        contentDescription = stringResource(R.string.action_share),
                        onClick = { onShare(currentItem) }
                    )
                    ViewerLiquidGlassAction(
                        icon = FilesIcons.RotateRight,
                        contentDescription = "Rotate",
                        onClick = {
                            rotationDeg = (rotationDeg + 90) % 360
                            zoomScale = 1f
                            panOffset = Offset.Zero
                        }
                    )
                    ViewerLiquidGlassAction(
                        icon = FilesIcons.Info,
                        contentDescription = "Info",
                        onClick = { showInfoSheet = true }
                    )
                    ViewerLiquidGlassAction(
                        icon = FilesIcons.Trash,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = Color(0xFFE53935),
                        onClick = { showDeleteConfirmSheet = true }
                    )
                }
            }
        }

        // Photo EXIF Details Sheet (`vwInfo` in `files-home.html` line 1513 + Prompt 1.9)
        FilesBottomSheet(
            visible = showInfoSheet,
            onDismissRequest = { showInfoSheet = false },
            scrollable = false
        ) {
            var exifDetails by remember(currentItem.path, exifRefreshGeneration) { mutableStateOf<FileDetails?>(null) }
            LaunchedEffect(currentItem.path, exifRefreshGeneration) {
                exifDetails = viewModel.loadExifDetails(currentItem)
            }
            Text(
                text = "Details",
                style = FilesTypography.titleLarge,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(6.dp))
            val detailsScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .absorbSheetInnerOverscroll(
                        canScrollBackward = { detailsScrollState.canScrollBackward },
                        canScrollForward = { detailsScrollState.canScrollForward }
                    )
                    .verticalScroll(detailsScrollState, overscrollEffect = null)
            ) {
                val photoRows = buildList {
                    add(com.example.files.core.designsystem.component.GroupedPropertyRow("Name", currentItem.name))
                    val ext = currentItem.name.substringAfterLast('.', "").uppercase()
                    add(com.example.files.core.designsystem.component.GroupedPropertyRow("Type", if (ext.isNotEmpty()) "$ext · ${currentItem.mimeType}" else currentItem.mimeType))
                    add(com.example.files.core.designsystem.component.GroupedPropertyRow("Size", "${FileFormatters.formatBytes(currentItem.sizeBytes)} (${currentItem.sizeBytes} B)"))
                    exifDetails?.let { d ->
                        if (d.imageWidth != null && d.imageHeight != null && d.imageWidth > 0 && d.imageHeight > 0) {
                            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Resolution", "${d.imageWidth} × ${d.imageHeight} px"))
                        }
                        d.cameraMakeModel?.takeIf { it.isNotBlank() }?.let {
                            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Camera", it))
                        }
                        d.dateTaken?.takeIf { it.isNotBlank() }?.let {
                            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Date taken", it))
                        }
                        d.apertureIsoExposure?.takeIf { it.isNotBlank() }?.let {
                            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Exposure", it))
                        }
                        d.gpsCoordinates?.takeIf { it.isNotBlank() }?.let {
                            add(com.example.files.core.designsystem.component.GroupedPropertyRow("GPS", it))
                        }
                    }
                    add(com.example.files.core.designsystem.component.GroupedPropertyRow("Modified", FileFormatters.formatFullDateTime(currentItem.lastModifiedMs)))
                    add(com.example.files.core.designsystem.component.GroupedPropertyRow("Location", if (currentItem.isVaultItem) "Private vault" else currentItem.path))
                }
                com.example.files.core.designsystem.component.GroupedPropertyRows(rows = photoRows)
            }
            Spacer(Modifier.height(12.dp))
            val dismissInfo = LocalBottomSheetDismiss.current ?: { showInfoSheet = false }
            FilesPillButton(
                text = stringResource(R.string.action_close),
                style = PillButtonStyle.GHOST,
                onClick = dismissInfo
            )
        }

        // Delete Photo Confirmation Sheet (moves to Recycle bin, then advances to next image!)
        FilesBottomSheet(
            visible = showDeleteConfirmSheet,
            onDismissRequest = { showDeleteConfirmSheet = false }
        ) {
            val isVault = currentItem.isVaultItem
            Text(
                text = if (isVault) "Delete permanently?" else "Move to recycle bin?",
                style = FilesTypography.titleLarge,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (isVault) {
                    "“${currentItem.name}” will be permanently deleted from your encrypted vault."
                } else {
                    "“${currentItem.name}” will be moved to the recycle bin and kept for $keepDeletedDays days."
                },
                style = FilesTypography.bodyMedium,
                color = colors.mute,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(14.dp))
            FilesPillButton(
                text = if (isVault) stringResource(R.string.action_delete_forever) else "Move to recycle bin",
                style = PillButtonStyle.DANGER,
                onClick = {
                    val target = currentItem
                    showDeleteConfirmSheet = false
                    viewModel.deletePhoto(
                        item = target,
                        onDeleted = { msg ->
                            onShowToast(msg)
                            val updated = items.filterNot { it.id == target.id }
                            if (updated.isEmpty()) {
                                onClose()
                            } else {
                                items = updated
                            }
                        },
                        onError = { err -> onShowToast(err) }
                    )
                }
            )
            Spacer(Modifier.height(8.dp))
            val dismissDelete = LocalBottomSheetDismiss.current ?: { showDeleteConfirmSheet = false }
            FilesPillButton(
                text = stringResource(R.string.action_cancel),
                style = PillButtonStyle.GHOST,
                onClick = dismissDelete
            )
        }
    }
}

@Composable
private fun ZoomablePhotoStage(
    item: FileItem,
    refreshKey: Int,
    zoomScale: Float,
    panOffset: Offset,
    rotationDegrees: Int,
    dismissOffsetY: Float,
    onTransformUpdate: (Float, Offset) -> Unit,
    onSingleTap: () -> Unit,
    onVerticalDismissDrag: (Float) -> Unit,
    onDismissTriggered: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var doubleTapJob by remember { mutableStateOf<Job?>(null) }
    var stageSize by remember { mutableStateOf(IntSize.Zero) }

    val currentZoom by rememberUpdatedState(zoomScale)
    val currentPan by rememberUpdatedState(panOffset)

    fun clampOffset(scale: Float, raw: Offset): Offset {
        if (scale <= 1f || stageSize.width <= 0 || stageSize.height <= 0) return Offset.Zero
        val maxX = (stageSize.width * (scale - 1f)) / 2f
        val maxY = (stageSize.height * (scale - 1f)) / 2f
        return Offset(
            x = raw.x.coerceIn(-maxX, maxX),
            y = raw.y.coerceIn(-maxY, maxY)
        )
    }

    val imageRequest = remember(item.id, item.lastModifiedMs, refreshKey) {
        val canReadDirect = !item.path.startsWith("content://") && java.io.File(item.path).canRead()
        val imageModel: Any = when {
            item.isVaultItem -> if (refreshKey == 0) item else item.copy(lastModifiedMs = item.lastModifiedMs + refreshKey)
            refreshKey > 0 && canReadDirect -> java.io.File(item.path)
            item.path.startsWith("content://") -> android.net.Uri.parse(item.path)
            !item.uriString.isNullOrBlank() -> android.net.Uri.parse(item.uriString)
            canReadDirect -> java.io.File(item.path)
            else -> if (refreshKey == 0) item else item.copy(lastModifiedMs = item.lastModifiedMs + refreshKey)
        }
        ImageRequest.Builder(context)
            .data(imageModel)
            .size(Size(2048, 2048))
            .apply {
                if (refreshKey > 0) {
                    memoryCacheKey("${item.id}_rot_$refreshKey")
                    memoryCachePolicy(CachePolicy.WRITE_ONLY)
                    diskCachePolicy(CachePolicy.DISABLED)
                }
            }
            .build()
    }

    val dismissThresholdPx = with(density) { 115.dp.toPx() }
    val dismissScale = (1f - (abs(dismissOffsetY) / with(density) { 900.dp.toPx() })).coerceIn(0.82f, 1f)

    var imageLoadFailed by remember(item.id, refreshKey) { mutableStateOf(false) }
    var imageLoading by remember(item.id, refreshKey) { mutableStateOf(true) }
    var refreshedBitmap by remember(item.id, refreshKey) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(item.path, refreshKey) {
        if (refreshKey > 0 && !item.isVaultItem && !item.path.startsWith("content://") && java.io.File(item.path).canRead()) {
            imageLoading = true
            imageLoadFailed = false
            val decoded = withContext(Dispatchers.IO) {
                decodeRotatedFileBitmap(java.io.File(item.path), 2048)
            }
            if (decoded != null) {
                refreshedBitmap = decoded
                imageLoading = false
            } else {
                imageLoadFailed = true
                imageLoading = false
            }
        }
    }

    val flingScope = rememberCoroutineScope()
    var flingJob by remember(item.id) { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { stageSize = it }
            // Desktop / Chromebook mouse-wheel zoom
            .pointerInput(item.id) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.type == PointerEventType.Scroll) {
                            val delta = ev.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                            if (delta != 0f) {
                                val factor = if (delta < 0f) 1.15f else (1f / 1.15f)
                                val nextZoom = (currentZoom * factor).coerceIn(1f, 6f)
                                onTransformUpdate(nextZoom, clampOffset(nextZoom, currentPan))
                                ev.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
            }
            // Tap & focal-point double-tap zoom with smooth animation
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapPos ->
                        doubleTapJob?.cancel()
                        doubleTapJob = scope.launch {
                            val startZoom = currentZoom
                            val startPan = currentPan
                            val (targetZoom, targetPan) = if (currentZoom > 1.04f) {
                                1f to Offset.Zero
                            } else {
                                val targetScale = 2.5f
                                val cx = stageSize.width / 2f
                                val cy = stageSize.height / 2f
                                val focalOffset = clampOffset(
                                    targetScale,
                                    Offset(
                                        x = -(tapPos.x - cx) * (targetScale - 1f),
                                        y = -(tapPos.y - cy) * (targetScale - 1f)
                                    )
                                )
                                targetScale to focalOffset
                            }

                            animate(
                                initialValue = 0f,
                                targetValue = 1f,
                                animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                            ) { progress, _ ->
                                val z = androidx.compose.ui.util.lerp(startZoom, targetZoom, progress)
                                val px = androidx.compose.ui.util.lerp(startPan.x, targetPan.x, progress)
                                val py = androidx.compose.ui.util.lerp(startPan.y, targetPan.y, progress)
                                onTransformUpdate(z, Offset(px, py))
                            }
                        }
                    }
                )
            }
            // Multi-touch pinch-zoom + zoomed pan with velocity fling
            .pointerInput(item.id) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    flingJob?.cancel()
                    flingJob = null
                    val velocityTracker = VelocityTracker()
                    velocityTracker.addPosition(firstDown.uptimeMillis, firstDown.position)
                    var didPinch = false
                    var didPan = false
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2) {
                            didPinch = true
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                val nextZoom = (currentZoom * zoomChange).coerceIn(1f, 6f)
                                val nextPan = clampOffset(nextZoom, currentPan + panChange)
                                onTransformUpdate(nextZoom, nextPan)
                                event.changes.forEach { it.consume() }
                            }
                        } else if (pressedCount == 1 && currentZoom > 1.02f) {
                            val activeChange = event.changes.firstOrNull { it.pressed }
                            if (activeChange != null) {
                                velocityTracker.addPosition(activeChange.uptimeMillis, activeChange.position)
                            }
                            val panChange = event.calculatePan()
                            if (panChange != Offset.Zero) {
                                didPan = true
                                val nextPan = clampOffset(currentZoom, currentPan + panChange)
                                onTransformUpdate(currentZoom, nextPan)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (!didPinch && didPan && currentZoom > 1.02f) {
                        val velocity = velocityTracker.calculateVelocity()
                        if (kotlin.math.hypot(velocity.x.toDouble(), velocity.y.toDouble()) > 150.0) {
                            val startPan = currentPan
                            val zoomAtLift = currentZoom
                            flingJob = flingScope.launch {
                                val anim = Animatable(startPan, Offset.VectorConverter)
                                anim.animateDecay(
                                    initialVelocity = Offset(velocity.x, velocity.y),
                                    animationSpec = exponentialDecay(frictionMultiplier = 2.0f)
                                ) {
                                    val clamped = clampOffset(zoomAtLift, value)
                                    onTransformUpdate(zoomAtLift, clamped)
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val isQuarterTurn = (rotationDegrees % 180) != 0
        val imageBoxModifier = if (isQuarterTurn && stageSize.width > 0 && stageSize.height > 0) {
            with(density) {
                Modifier.requiredSize(
                    width = stageSize.height.toDp(),
                    height = stageSize.width.toDp()
                )
            }
        } else {
            Modifier.fillMaxSize()
        }

        val directBitmap = refreshedBitmap
        if (directBitmap != null) {
            Image(
                bitmap = directBitmap,
                contentDescription = item.name,
                contentScale = ContentScale.Fit,
                modifier = imageBoxModifier
                    .graphicsLayer {
                        scaleX = zoomScale * dismissScale
                        scaleY = zoomScale * dismissScale
                        translationX = panOffset.x
                        translationY = panOffset.y + dismissOffsetY
                        rotationZ = rotationDegrees.toFloat()
                    }
            )
        } else {
            key(item.id, refreshKey) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = item.name,
                    contentScale = ContentScale.Fit,
                    onLoading = { imageLoading = true; imageLoadFailed = false },
                    onSuccess = { imageLoading = false; imageLoadFailed = false },
                    onError = { imageLoading = false; imageLoadFailed = true },
                    modifier = imageBoxModifier
                        .graphicsLayer {
                            scaleX = zoomScale * dismissScale
                            scaleY = zoomScale * dismissScale
                            translationX = panOffset.x
                            translationY = panOffset.y + dismissOffsetY
                            rotationZ = rotationDegrees.toFloat()
                        }
                )
            }
        }

        if (imageLoading && !imageLoadFailed) {
            androidx.compose.material3.CircularProgressIndicator(
                color = FilesTheme.colors.accent,
                strokeWidth = 2.dp,
                modifier = Modifier.size(36.dp)
            )
        }

        if (imageLoadFailed) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = FilesIcons.Images,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.4f),
                    modifier = Modifier.size(54.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Unable to preview image",
                    style = FilesTypography.titleMedium,
                    color = Color.White
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = item.name,
                    style = FilesTypography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun ViewerRoundButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(42.dp)
            .clip(FilesShapes.Pill)
            .background(Color.White.copy(alpha = 0.14f))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ViewerLiquidGlassAction(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .pressScale(0.88f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun ViewerBottomAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(FilesShapes.Pill)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = label,
            style = FilesTypography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = tint,
            maxLines = 1
        )
    }
}

private fun decodeRotatedFileBitmap(file: java.io.File, targetPx: Int): ImageBitmap? = runCatching {
    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
    val srcW = boundsOpts.outWidth
    val srcH = boundsOpts.outHeight
    if (srcW <= 0 || srcH <= 0) return null

    var sampleSize = 1
    while ((srcW / (sampleSize * 2)) >= targetPx && (srcH / (sampleSize * 2)) >= targetPx) {
        sampleSize *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null
    val exif = ExifInterface(file)
    val rotation = exif.rotationDegrees
    val isFlipped = exif.isFlipped
    if (rotation == 0 && !isFlipped) {
        return decoded.asImageBitmap()
    }
    val matrix = Matrix()
    if (isFlipped) matrix.postScale(-1f, 1f)
    if (rotation != 0) matrix.postRotate(rotation.toFloat())
    val transformed = android.graphics.Bitmap.createBitmap(
        decoded, 0, 0, decoded.width, decoded.height, matrix, true
    )
    if (transformed !== decoded) decoded.recycle()
    transformed.asImageBitmap()
}.getOrNull()
