package com.example.files.feature.home

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.FilesWavyLinearProgressIndicator
import com.example.files.core.designsystem.component.LocalBottomSheetDismiss
import com.example.files.core.designsystem.component.PillButtonStyle
import com.example.files.core.designsystem.component.absorbSheetInnerOverscroll
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.zIndex
import com.example.files.domain.model.HomeCardId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import com.example.files.BuildConfig
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.component.FileTypeIconOrThumbnail
import com.example.files.core.designsystem.component.FilesAnchoredPopupMenu
import com.example.files.core.designsystem.component.PopupMenuAction
import com.example.files.core.designsystem.m3Card
import com.example.files.core.designsystem.pressScale
import com.example.files.core.designsystem.rememberHaptics
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.StorageBreakdown
import com.example.files.feature.fileops.FileActionCallbacks
import com.example.files.feature.fileops.FileMenuBuilder
import java.text.NumberFormat

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    hasAllFilesAccess: Boolean,
    fileActionCallbacks: FileActionCallbacks,
    onGrantAllFilesAccess: () -> Unit,
    onOpenCleaner: () -> Unit,
    onOpenManageStorage: () -> Unit = onOpenCleaner,
    onOpenCategory: (FileCategory) -> Unit,
    onOpenRecents: () -> Unit,
    onOpenApps: () -> Unit,
    onOpenInternalStorage: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
    onOpenTrash: () -> Unit = {},
    onOpenVault: () -> Unit = {},
    onOpenRoot: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onShowToast: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HomeScreen(
        uiState = uiState,
        hasAllFilesAccess = hasAllFilesAccess,
        fileActionCallbacks = fileActionCallbacks,
        onRefresh = { viewModel.refresh() },
        onGrantAllFilesAccess = onGrantAllFilesAccess,
        onOpenCleaner = onOpenCleaner,
        onOpenManageStorage = onOpenManageStorage,
        onOpenCategory = onOpenCategory,
        onOpenRecents = onOpenRecents,
        onOpenApps = onOpenApps,
        onOpenInternalStorage = onOpenInternalStorage,
        onOpenFavorites = onOpenFavorites,
        onOpenTrash = onOpenTrash,
        onOpenVault = onOpenVault,
        onOpenRoot = onOpenRoot,
        onOpenSearch = onOpenSearch,
        onOpenSettings = onOpenSettings,
        onToggleShowHiddenFiles = viewModel::toggleShowHiddenFiles,
        onUpdateHomeCardOrder = viewModel::updateHomeCardOrder,
        onShowToast = onShowToast,
        modifier = modifier
    )
}

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    hasAllFilesAccess: Boolean,
    fileActionCallbacks: FileActionCallbacks,
    onRefresh: () -> Unit,
    onGrantAllFilesAccess: () -> Unit,
    onOpenCleaner: () -> Unit,
    onOpenManageStorage: () -> Unit = onOpenCleaner,
    onOpenCategory: (FileCategory) -> Unit,
    onOpenRecents: () -> Unit = {},
    onOpenApps: () -> Unit,
    onOpenInternalStorage: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
    onOpenTrash: () -> Unit = {},
    onOpenVault: () -> Unit = {},
    onOpenRoot: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onToggleShowHiddenFiles: () -> Unit = {},
    onUpdateHomeCardOrder: (List<HomeCardId>) -> Unit = {},
    onShowToast: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val haptics = rememberHaptics()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = 1)
    var topMenuOpen by remember { mutableStateOf(false) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<AppUpdateRelease?>(null) }
    var isReordering by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!hasAutoCheckedUpdateThisSession) {
            hasAutoCheckedUpdateThisSession = true
            delay(700L)
            val update = fetchLatestGithubUpdate()
            if (update != null) {
                availableUpdate = update
            }
        }
    }
    val savedOrder = remember(uiState.settings.homeCardOrder) {
        HomeCardId.normalizeOrder(uiState.settings.homeCardOrder)
    }
    var draftOrder by remember { mutableStateOf(savedOrder) }
    var pendingCommittedOrder by remember { mutableStateOf<List<HomeCardId>?>(null) }
    LaunchedEffect(savedOrder) {
        if (pendingCommittedOrder == savedOrder) {
            pendingCommittedOrder = null
        }
    }
    val displayedOrder = when {
        isReordering -> draftOrder
        pendingCommittedOrder != null -> pendingCommittedOrder!!
        else -> savedOrder
    }
    var draggingCardId by remember { mutableStateOf<HomeCardId?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val cardHeights = remember { mutableStateMapOf<HomeCardId, Int>() }
    val reorderSpacingPx = with(density) { 14.dp.toPx() }
    val currentDraftOrder by rememberUpdatedState(draftOrder)

    BackHandler(enabled = isReordering) {
        draggingCardId = null
        dragOffsetY = 0f
        pendingCommittedOrder = draftOrder
        isReordering = false
        onUpdateHomeCardOrder(draftOrder)
    }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val rubberBandY = remember { Animatable(0f) }
    val maxRubberBandPx = with(density) { 28.dp.toPx() }
    var startedBelowHeader by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress) {
        if (!listState.isScrollInProgress) {
            startedBelowHeader = listState.firstVisibleItemIndex > 1 ||
                (listState.firstVisibleItemIndex == 1 && listState.firstVisibleItemScrollOffset > 0)
            if (rubberBandY.value > 0f) {
                rubberBandY.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 380f))
            }
        }
    }

    val headerStopConnection = remember(listState, maxRubberBandPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0f && startedBelowHeader) {
                    val idx = listState.firstVisibleItemIndex
                    val off = listState.firstVisibleItemScrollOffset
                    if (idx == 0 || (idx == 1 && off == 0)) {
                        val next = (rubberBandY.value + available.y * 0.25f).coerceIn(0f, maxRubberBandPx)
                        scope.launch { rubberBandY.snapTo(next) }
                        return available
                    }
                    if (idx == 1 && available.y > off.toFloat()) {
                        val excess = available.y - off.toFloat()
                        val next = (rubberBandY.value + excess * 0.25f).coerceIn(0f, maxRubberBandPx)
                        scope.launch { rubberBandY.snapTo(next) }
                        return Offset(0f, excess)
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (rubberBandY.value > 0f) {
                    scope.launch {
                        rubberBandY.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 380f))
                    }
                }
                if (available.y < -200f && listState.firstVisibleItemIndex == 0) {
                    scope.launch {
                        listState.animateScrollToItem(1)
                    }
                    return available
                }
                if (available.y > 200f && listState.firstVisibleItemIndex == 0) {
                    scope.launch {
                        listState.animateScrollToItem(0)
                    }
                    return available
                }
                if (available.y > 0f && startedBelowHeader) {
                    if (listState.firstVisibleItemIndex > 1 ||
                        (listState.firstVisibleItemIndex == 1 && listState.firstVisibleItemScrollOffset > 0)
                    ) {
                        scope.launch {
                            listState.animateScrollToItem(1)
                        }
                    }
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val largeHeaderHeightDp = 210.dp
    val largeHeaderHeightPx = with(density) { largeHeaderHeightDp.toPx() }.coerceAtLeast(1f)
    val headerFraction by remember(largeHeaderHeightPx) {
        derivedStateOf {
            when {
                listState.firstVisibleItemIndex > 0 -> 0f
                else -> (1f - (listState.firstVisibleItemScrollOffset / largeHeaderHeightPx)).coerceIn(0f, 1f)
            }
        }
    }
    val expandedTitleAlpha = ((headerFraction - 0.50f) / 0.50f).coerceIn(0f, 1f)
    val collapsedTitleAlpha = ((0.45f - headerFraction) / 0.45f).coerceIn(0f, 1f)

    LaunchedEffect(listState.isScrollInProgress) {
        if (!listState.isScrollInProgress &&
            listState.firstVisibleItemIndex == 0 &&
            listState.firstVisibleItemScrollOffset > 4 &&
            listState.firstVisibleItemScrollOffset < (largeHeaderHeightPx.toInt() - 4)
        ) {
            val targetIndex = if (headerFraction > 0.45f) 0 else 1
            if (targetIndex == 0 || listState.canScrollForward) {
                listState.animateScrollToItem(targetIndex)
            }
        }
    }

    val topRecents = remember(uiState.recentFiles) {
        uiState.recentFiles.take(12)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bg)
                .statusBarsPadding()
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
        ) {
            val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val toolbarHeightDp = 45.dp
            val bottomPad = (if (isLandscape) 40.dp else 68.dp) + navBarBottom
            val minCardsHeight = (maxHeight - toolbarHeightDp - bottomPad).coerceAtLeast(0.dp)

            val reorderSpacing by animateDpAsState(
                targetValue = if (isReordering) 14.dp else 0.dp,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "homeReorderSpacing"
            )
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(reorderSpacing),
                contentPadding = PaddingValues(
                    start = 18.dp,
                    end = 18.dp,
                    top = 0.dp,
                    bottom = bottomPad
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(headerStopConnection)
            ) {
                item(key = "oneui_large_header") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(largeHeaderHeightDp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = FilesTypography.headlineLarge.copy(
                                fontSize = 36.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp
                            ),
                            color = colors.ink.copy(alpha = expandedTitleAlpha),
                            modifier = Modifier.graphicsLayer {
                                val s = 0.92f + 0.08f * expandedTitleAlpha
                                scaleX = s
                                scaleY = s
                            }
                        )
                    }
                }

                item(key = "oneui_toolbar_spacer") {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(toolbarHeightDp)
                    )
                }

                item(key = "home_top_controls") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { translationY = rubberBandY.value }
                            .padding(top = 6.dp)
                    ) {
                        if (!hasAllFilesAccess) {
                            AllFilesPermissionBanner(onGrantClick = onGrantAllFilesAccess)
                            Spacer(Modifier.height(14.dp))
                        }
                        AnimatedVisibility(
                            visible = isReordering,
                            enter = fadeIn() + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                            exit = fadeOut() + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp)
                                    .m3Card(FilesShapes.ListCard)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Reorder cards",
                                        style = FilesTypography.titleMedium.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
                                        color = colors.ink
                                    )
                                    Text(
                                        text = "Press & hold any card to move it",
                                        style = FilesTypography.bodySmall.copy(fontSize = 12.sp),
                                        color = colors.mute
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .height(34.dp)
                                        .pressScale(0.96f)
                                        .clip(FilesShapes.Pill)
                                        .background(colors.track)
                                        .clickable(role = Role.Button) {
                                            haptics.selectionTick()
                                            val defaultOrder = HomeCardId.entries.toList()
                                            draftOrder = defaultOrder
                                            onUpdateHomeCardOrder(defaultOrder)
                                        }
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Reset",
                                        style = FilesTypography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.ink
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .height(34.dp)
                                        .pressScale(0.96f)
                                        .clip(FilesShapes.Pill)
                                        .background(colors.accent)
                                        .clickable(role = Role.Button) {
                                            haptics.selectionTick()
                                            draggingCardId = null
                                            dragOffsetY = 0f
                                            pendingCommittedOrder = draftOrder
                                            isReordering = false
                                            onUpdateHomeCardOrder(draftOrder)
                                        }
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Done",
                                        style = FilesTypography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = colors.accentInk
                                    )
                                }
                            }
                        }
                    }
                }

                if (uiState.isInitialLoading) {
                    item(key = "home_loading_spacer") {
                        Spacer(Modifier.height(minCardsHeight))
                    }
                }

                items(
                    items = if (uiState.isInitialLoading) emptyList() else displayedOrder,
                    key = { it.name }
                ) { cardId ->
                    val index = displayedOrder.indexOf(cardId)
                    val isDragging = draggingCardId == cardId
                    val dragScale by animateFloatAsState(
                        targetValue = if (isDragging) 1.03f else 1f,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "homeCardDragScale"
                    )
                    val baseModifier = if (isDragging) {
                        Modifier.zIndex(1f)
                    } else {
                        Modifier.animateItem(
                            fadeInSpec = null,
                            fadeOutSpec = null,
                            placementSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    }

                    val reorderBorderAlpha by animateFloatAsState(
                        targetValue = if (isReordering) 1f else 0f,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "homeReorderBorderAlpha"
                    )
                    Box(
                        modifier = baseModifier
                            .fillMaxWidth()
                            .onSizeChanged {
                                if (isReordering) {
                                    cardHeights[cardId] = it.height
                                }
                            }
                            .graphicsLayer {
                                translationY = rubberBandY.value + if (isDragging) dragOffsetY else 0f
                                scaleX = dragScale
                                scaleY = dragScale
                                shadowElevation = if (isDragging) 16f else 0f
                            }
                            .border(
                                width = if (isDragging) 2.dp else 1.dp,
                                color = (if (isDragging) colors.accent else colors.line.copy(alpha = 0.45f))
                                    .copy(alpha = (if (isDragging) 1f else 0.45f) * reorderBorderAlpha),
                                shape = FilesShapes.ListCard
                            )
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            when (cardId) {
                                HomeCardId.RECENT_FILES -> {
                                    AnimatedVisibility(
                                        visible = !isReordering && index > 0,
                                        enter = fadeIn() + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                                        exit = fadeOut() + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
                                    ) {
                                        Spacer(Modifier.height(20.dp))
                                    }
                                    RecentFilesCard(
                                        items = topRecents,
                                        isLoading = uiState.isInitialLoading,
                                        favoritePaths = uiState.favoritePaths,
                                        clipboard = uiState.clipboard,
                                        fileActionCallbacks = fileActionCallbacks,
                                        onOpenAllRecents = onOpenRecents
                                    )
                                }
                                HomeCardId.CATEGORIES -> {
                                    AnimatedVisibility(
                                        visible = !isReordering,
                                        enter = fadeIn() + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                                        exit = fadeOut() + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
                                    ) {
                                        SectionLabel("Categories", topPadding = if (index == 0) 0.dp else 20.dp)
                                    }
                                    CategoriesGridCard(
                                        categoryCounts = uiState.categoryCounts,
                                        userAppsCount = uiState.userAppsCount,
                                        onOpenCategory = onOpenCategory,
                                        onOpenApps = onOpenApps
                                    )
                                }
                                HomeCardId.STORAGE -> {
                                    AnimatedVisibility(
                                        visible = !isReordering,
                                        enter = fadeIn() + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                                        exit = fadeOut() + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
                                    ) {
                                        SectionLabel("Storage", topPadding = if (index == 0) 0.dp else 20.dp)
                                    }
                                    StorageSummaryCard(
                                        uiState = uiState,
                                        onOpenInternalStorage = onOpenInternalStorage,
                                        onOpenManageStorage = onOpenManageStorage
                                    )
                                }
                                HomeCardId.UTILITIES -> {
                                    AnimatedVisibility(
                                        visible = !isReordering,
                                        enter = fadeIn() + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                                        exit = fadeOut() + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
                                    ) {
                                        SectionLabel("Utilities", topPadding = if (index == 0) 0.dp else 20.dp)
                                    }
                                    UtilitiesGrid(
                                        uiState = uiState,
                                        onOpenFavorites = onOpenFavorites,
                                        onOpenTrash = onOpenTrash,
                                        onOpenVault = onOpenVault,
                                        onOpenRoot = onOpenRoot
                                    )
                                }
                            }
                        }
                        if (isReordering) {
                            // Long-press anywhere on the card to drag freely; short swipes still scroll the LazyColumn
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .pointerInput(cardId) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                draggingCardId = cardId
                                                dragOffsetY = 0f
                                                haptics.longPressStart()
                                            },
                                            onDragEnd = {
                                                draggingCardId = null
                                                dragOffsetY = 0f
                                            },
                                            onDragCancel = {
                                                draggingCardId = null
                                                dragOffsetY = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffsetY += dragAmount.y
                                                val orderNow = currentDraftOrder
                                                val currentIdx = orderNow.indexOf(cardId)
                                                if (currentIdx != -1) {
                                                    if (dragOffsetY > 0f && currentIdx < orderNow.lastIndex) {
                                                        val nextId = orderNow[currentIdx + 1]
                                                        val step = (cardHeights[nextId] ?: 220).toFloat() + reorderSpacingPx
                                                        if (dragOffsetY > step * 0.5f) {
                                                            draftOrder = orderNow.toMutableList().apply {
                                                                add(currentIdx + 1, removeAt(currentIdx))
                                                            }
                                                            dragOffsetY -= step
                                                            haptics.selectionTick()
                                                        }
                                                    } else if (dragOffsetY < 0f && currentIdx > 0) {
                                                        val prevId = orderNow[currentIdx - 1]
                                                        val step = (cardHeights[prevId] ?: 220).toFloat() + reorderSpacingPx
                                                        if (dragOffsetY < -step * 0.5f) {
                                                            draftOrder = orderNow.toMutableList().apply {
                                                                add(currentIdx - 1, removeAt(currentIdx))
                                                            }
                                                            dragOffsetY += step
                                                            haptics.selectionTick()
                                                        }
                                                    }
                                                }
                                            }
                                        )
                                    }
                            )
                        }
                    }
                }

                item(key = "home_bottom_spacer") {
                    Spacer(Modifier.height(minCardsHeight.coerceAtMost(24.dp)))
                }
            }

            // OneUI action bar: pushed down below the large title when expanded, slides up and pins at top when collapsed
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, (largeHeaderHeightPx * headerFraction).roundToInt()) }
                    .height(toolbarHeightDp)
                    .background(colors.bg)
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = FilesTypography.headlineLarge.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    ),
                    color = colors.ink.copy(alpha = collapsedTitleAlpha)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onOpenSearch),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search files",
                            tint = colors.ink,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Box {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) { topMenuOpen = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.cd_more_options),
                                tint = colors.ink,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        FilesAnchoredPopupMenu(
                            expanded = topMenuOpen,
                            onDismissRequest = { topMenuOpen = false },
                            actions = listOf(
                                PopupMenuAction("Settings") { onOpenSettings() },
                                PopupMenuAction("Reorder") {
                                    draftOrder = pendingCommittedOrder ?: savedOrder
                                    isReordering = true
                                },
                                PopupMenuAction(stringResource(R.string.action_refresh)) { onRefresh() },
                                PopupMenuAction(if (isCheckingUpdate) "Checking…" else "Check for Updates") {
                                    if (!isCheckingUpdate) {
                                        isCheckingUpdate = true
                                        scope.launch {
                                            val update = fetchLatestGithubUpdate()
                                            isCheckingUpdate = false
                                            if (update != null) {
                                                availableUpdate = update
                                            } else {
                                                onShowToast("You are on the latest version")
                                            }
                                        }
                                    }
                                }
                            )
                        )
                    }
                }
            }

            com.example.files.core.designsystem.component.FilesRefreshSpinnerOverlay(
                visible = uiState.isRefreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
            )
        }
    }

    AppUpdateBottomSheet(
        update = availableUpdate,
        onDismiss = { availableUpdate = null },
        onShowToast = onShowToast
    )
}

@Composable
private fun SectionLabel(text: String, topPadding: Dp = 20.dp) {
    val colors = FilesTheme.colors
    Text(
        text = text,
        style = FilesTypography.labelLarge.copy(
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        ),
        color = colors.mute,
        modifier = Modifier.padding(start = 6.dp, top = topPadding, bottom = 9.dp)
    )
}

@Composable
private fun AllFilesPermissionBanner(onGrantClick: () -> Unit) {
    val colors = FilesTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .m3Card(shape = RoundedCornerShape(22.dp), elevation = 3.dp)
            .clickable(role = Role.Button, onClick = onGrantClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = FilesIcons.Folder,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Allow access to manage all files",
                style = FilesTypography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.ink
            )
            Text(
                text = "Tap to grant storage permission",
                style = FilesTypography.bodySmall,
                color = colors.mute
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.mute
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun RecentFilesCard(
    items: List<FileItem>,
    isLoading: Boolean,
    favoritePaths: Set<String>,
    clipboard: com.example.files.domain.model.ClipboardPayload?,
    fileActionCallbacks: FileActionCallbacks,
    onOpenAllRecents: () -> Unit
) {
    val colors = FilesTheme.colors
    val haptics = rememberHaptics()
    val cardShape = RoundedCornerShape(26.dp)
    val innerTileColor = if (colors.isDark) colors.track else colors.bg

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .m3Card(shape = cardShape, elevation = 3.dp, containerColor = colors.surface)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val recentHeaderInteraction = remember { MutableInteractionSource() }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pressScale(interactionSource = recentHeaderInteraction, pressedScale = 0.94f)
                .clickable(
                    interactionSource = recentHeaderInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = onOpenAllRecents
                )
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Recent files",
                style = FilesTypography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = colors.ink
            )
            Text(
                text = "See all",
                style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.seeAllAccent,
                modifier = Modifier
                    .clip(FilesShapes.Pill)
                    .background(innerTileColor)
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(innerTileColor)
                .padding(8.dp)
        ) {
        if (items.isEmpty() && isLoading) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                repeat(4) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.track.copy(alpha = 0.5f))
                    )
                }
            }
        } else if (items.isEmpty()) {
            Text(
                text = "No recent files yet",
                style = FilesTypography.bodySmall,
                color = colors.mute,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 22.dp),
                textAlign = TextAlign.Center
            )
        } else {
            val pages = remember(items) { items.chunked(4) }
            val pagerState = rememberPagerState(pageCount = { pages.size })
            HorizontalPager(
                state = pagerState,
                pageSpacing = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) { pageIndex ->
                val pageItems = pages[pageIndex]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (i in 0 until 4) {
                        val item = pageItems.getOrNull(i)
                        if (item == null) {
                            Spacer(modifier = Modifier.weight(1f))
                        } else {
                            var menuOpen by remember(item.path) { mutableStateOf(false) }
                            val interactionSource = remember { MutableInteractionSource() }
                            val ext = item.name.substringAfterLast('.', "FILE")
                                .uppercase()
                                .take(5)
                                .ifBlank { "FILE" }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f / 1.05f)
                                    .pressScale(0.94f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(colors.track)
                                    .combinedClickable(
                                        interactionSource = interactionSource,
                                        indication = null,
                                        onClick = { fileActionCallbacks.onOpenItem(item) },
                                        onLongClick = {
                                            haptics.longPressStart()
                                            menuOpen = true
                                        }
                                    )
                            ) {
                                FileTypeIconOrThumbnail(
                                    item = item,
                                    fillContainer = true,
                                    modifier = Modifier.fillMaxSize()
                                )

                                Box(
                                    modifier = Modifier
                                        .padding(top = 7.dp, start = 7.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.42f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = ext,
                                        style = FilesTypography.labelSmall.copy(
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = 0.3.sp
                                        ),
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color.Transparent,
                                                    Color.Black.copy(alpha = 0.78f)
                                                )
                                            )
                                        )
                                        .padding(start = 6.dp, end = 6.dp, top = 16.dp, bottom = 6.dp)
                                ) {
                                    Text(
                                        text = item.name,
                                        style = FilesTypography.labelSmall.copy(
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                FilesAnchoredPopupMenu(
                                    expanded = menuOpen,
                                    onDismissRequest = { menuOpen = false },
                                    actions = FileMenuBuilder.buildRowMenuActions(
                                        item = item,
                                        isBookmarked = item.path in favoritePaths,
                                        clipboard = clipboard,
                                        callbacks = fileActionCallbacks
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun CategoriesGridCard(
    categoryCounts: Map<FileCategory, Int>,
    userAppsCount: Int,
    onOpenCategory: (FileCategory) -> Unit,
    onOpenApps: () -> Unit
) {
    val colors = FilesTheme.colors
    val numberFormat = remember { NumberFormat.getIntegerInstance() }
    val cardShape = RoundedCornerShape(26.dp)

    data class CatEntry(
        val label: String,
        val count: Int,
        val icon: ImageVector,
        val tint: Color,
        val badgeShape: androidx.compose.ui.graphics.Shape,
        val onClick: () -> Unit
    )

    val entries = listOf(
        CatEntry("Images", categoryCounts[FileCategory.IMAGES] ?: 0, FilesIcons.Images, colors.c3Blue, com.example.files.core.designsystem.component.ExpressivePolygonShape(lobes = 8, amplitudeFraction = 0.09f)) {
            onOpenCategory(FileCategory.IMAGES)
        },
        CatEntry("Videos", categoryCounts[FileCategory.VIDEOS] ?: 0, FilesIcons.Videos, colors.c4Red, com.example.files.core.designsystem.component.ExpressivePolygonShape(lobes = 4, amplitudeFraction = 0.10f, rotationDeg = 45f)) {
            onOpenCategory(FileCategory.VIDEOS)
        },
        CatEntry("Audio", categoryCounts[FileCategory.AUDIO] ?: 0, FilesIcons.Audio, colors.c5Purple, com.example.files.core.designsystem.component.ExpressivePolygonShape(lobes = 6, amplitudeFraction = 0.10f)) {
            onOpenCategory(FileCategory.AUDIO)
        },
        CatEntry("Documents", categoryCounts[FileCategory.DOCUMENTS] ?: 0, FilesIcons.Documents, colors.c2Amber, com.example.files.core.designsystem.component.ExpressivePolygonShape(lobes = 4, amplitudeFraction = 0.09f)) {
            onOpenCategory(FileCategory.DOCUMENTS)
        },
        CatEntry("Downloads", categoryCounts[FileCategory.DOWNLOADS] ?: 0, FilesIcons.Downloads, colors.c1Green, com.example.files.core.designsystem.component.ExpressivePolygonShape(lobes = 7, amplitudeFraction = 0.09f)) {
            onOpenCategory(FileCategory.DOWNLOADS)
        },
        CatEntry("Apps", userAppsCount, FilesIcons.Apps, colors.appsTeal, com.example.files.core.designsystem.component.ExpressivePolygonShape(lobes = 5, amplitudeFraction = 0.09f), onOpenApps)
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .m3Card(shape = cardShape, elevation = 3.dp)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        entries.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { entry ->
                    val entryInteraction = remember { MutableInteractionSource() }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .pressScale(0.94f)
                            .clickable(
                                interactionSource = entryInteraction,
                                indication = null,
                                role = Role.Button,
                                onClick = entry.onClick
                            )
                            .m3Card(
                                shape = RoundedCornerShape(18.dp),
                                elevation = 0.dp,
                                containerColor = if (colors.isDark) colors.track else colors.bg,
                                borderColor = Color.Transparent
                            )
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(FilesShapes.IconTile)
                                .background(entry.tint),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = entry.icon,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.label,
                                style = FilesTypography.bodyMedium.copy(
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = numberFormat.format(entry.count),
                                style = FilesTypography.bodySmall.copy(fontSize = 11.5.sp),
                                color = colors.mute,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageSummaryCard(
    uiState: HomeUiState,
    onOpenInternalStorage: () -> Unit,
    onOpenManageStorage: () -> Unit
) {
    val colors = FilesTheme.colors
    val cardShape = RoundedCornerShape(26.dp)
    val breakdown = uiState.breakdown
    val total = breakdown.totalBytes.coerceAtLeast(1L)
    val used = breakdown.usedBytes.coerceIn(0L, total)
    val pct = ((used.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)

    val ramUsed = uiState.memory.usedBytes
    val ramTotal = uiState.memory.totalBytes
    val manageSub = buildString {
        if (uiState.cleanableBytes > 0L) {
            append("${FileFormatters.formatBytes(uiState.cleanableBytes)} can be freed")
            if (ramTotal > 0L) append(" · ")
        }
        if (ramTotal > 0L) {
            append("RAM ${FileFormatters.formatBytes(ramUsed)} / ${FileFormatters.formatBytes(ramTotal)}")
        } else if (isEmpty()) {
            append("Cleanup, memory & APKs")
        }
    }

    val storageInteraction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .m3Card(shape = cardShape, elevation = 3.dp)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pressScale(0.94f)
                .clip(RoundedCornerShape(18.dp))
                .background(if (colors.isDark) colors.track else colors.bg)
                .clickable(
                    interactionSource = storageInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = onOpenInternalStorage
                )
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(FilesShapes.IconTile)
                        .background(colors.c3Blue),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhoneAndroid,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(21.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Internal storage",
                        style = FilesTypography.emphasized.titleMedium,
                        color = colors.ink,
                        maxLines = 1
                    )
                    Text(
                        text = "$pct% used",
                        style = FilesTypography.emphasized.bodySmall,
                        color = colors.accent,
                        maxLines = 1
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${FileFormatters.formatBytes(used)} / ${FileFormatters.formatBytes(breakdown.totalBytes)}",
                        style = FilesTypography.bodySmall.copy(
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = colors.ink,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(7.dp))
                    SegmentedStorageBar(
                        breakdown = breakdown,
                        trackColor = if (colors.isDark) colors.ink.copy(alpha = 0.16f) else colors.track,
                        modifier = Modifier
                            .width(108.dp)
                            .height(7.dp)
                    )
                }
            }
        }

        val manageInteraction = remember { MutableInteractionSource() }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pressScale(0.94f)
                .clip(RoundedCornerShape(18.dp))
                .background(if (colors.isDark) colors.track else colors.bg)
                .clickable(
                    interactionSource = manageInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = onOpenManageStorage
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(FilesShapes.IconTile)
                    .background(colors.c1Green),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CleaningServices,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Manage storage",
                    style = FilesTypography.bodyLarge.copy(
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = colors.ink,
                    maxLines = 1
                )
                Text(
                    text = manageSub,
                    style = FilesTypography.bodySmall.copy(fontSize = 12.sp),
                    color = colors.mute,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.mute,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
internal fun SegmentedStorageBar(
    breakdown: StorageBreakdown,
    modifier: Modifier = Modifier,
    trackColor: Color = FilesTheme.colors.track
) {
    val colors = FilesTheme.colors
    val total = breakdown.totalBytes.coerceAtLeast(1L).toFloat()
    val usedFrac = (breakdown.usedBytes.coerceAtLeast(0L) / total).coerceIn(0f, 1f)
    val freeFrac = (1f - usedFrac).coerceAtLeast(0f)

    Row(
        modifier = modifier
            .clip(FilesShapes.Pill)
            .background(trackColor)
    ) {
        if (usedFrac > 0.002f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(usedFrac)
                    .clip(FilesShapes.Pill)
                    .background(colors.accent)
            )
        }
        if (freeFrac > 0.002f) {
            Spacer(modifier = Modifier.weight(freeFrac))
        }
    }
}

@Composable
private fun UtilitiesGrid(
    uiState: HomeUiState,
    onOpenFavorites: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenRoot: () -> Unit
) {
    val colors = FilesTheme.colors

    data class UtilTile(
        val title: String,
        val icon: ImageVector,
        val tint: Color,
        val badgeShape: androidx.compose.ui.graphics.Shape,
        val onClick: () -> Unit
    )

    val tiles = buildList {
        add(UtilTile("Favorites", FilesIcons.StarFilled, colors.c2Amber, com.example.files.core.designsystem.component.ExpressivePolygonShape(lobes = 8, amplitudeFraction = 0.09f), onOpenFavorites))
        add(UtilTile("Recycle bin", FilesIcons.Trash, colors.danger, com.example.files.core.designsystem.component.ExpressivePolygonShape(lobes = 6, amplitudeFraction = 0.09f), onOpenTrash))
        if (uiState.settings.vaultEnabled) {
            add(UtilTile("Vault", Icons.Rounded.Lock, colors.c5Purple, com.example.files.core.designsystem.component.ExpressivePolygonShape(lobes = 4, amplitudeFraction = 0.10f, rotationDeg = 45f), onOpenVault))
        }
        if (uiState.settings.rootAccess) {
            add(UtilTile("Root", Icons.Rounded.Security, Color(0xFF5B6B78), com.example.files.core.designsystem.component.ExpressivePolygonShape(lobes = 5, amplitudeFraction = 0.09f), onOpenRoot))
        }
    }

    val isHorizontalTwoUp = tiles.size <= 2
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .m3Card(shape = RoundedCornerShape(22.dp), elevation = 3.dp)
            .padding(horizontal = 9.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        tiles.forEach { tile ->
            val tileInteraction = remember { MutableInteractionSource() }
            if (isHorizontalTwoUp) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .pressScale(0.94f)
                        .clip(RoundedCornerShape(15.dp))
                        .background(if (colors.isDark) colors.track else colors.bg)
                        .clickable(
                            interactionSource = tileInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = tile.onClick
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(33.dp)
                            .clip(FilesShapes.IconTile)
                            .background(tile.tint),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = tile.icon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Text(
                        text = tile.title,
                        style = FilesTypography.emphasized.bodyMedium.copy(fontSize = 13.sp),
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .pressScale(0.94f)
                        .clip(RoundedCornerShape(15.dp))
                        .background(if (colors.isDark) colors.track else colors.bg)
                        .clickable(
                            interactionSource = tileInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = tile.onClick
                        )
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(33.dp)
                            .clip(FilesShapes.IconTile)
                            .background(tile.tint),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = tile.icon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Text(
                        text = tile.title,
                        style = FilesTypography.bodyMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private var hasAutoCheckedUpdateThisSession = false

private data class AppUpdateRelease(
    val tagName: String,
    val changelog: String,
    val apkUrl: String?,
    val apkSizeBytes: Long,
    val htmlUrl: String
)

internal fun isRemoteVersionNewer(remoteTag: String, localVersion: String): Boolean {
    val remoteParts = remoteTag.trimStart('v', 'V').substringBefore('-').split('.').mapNotNull { it.toIntOrNull() }
    val localParts = localVersion.trimStart('v', 'V').substringBefore('-').split('.').mapNotNull { it.toIntOrNull() }
    if (remoteParts.isEmpty() || localParts.isEmpty()) return false
    val maxLen = maxOf(remoteParts.size, localParts.size)
    for (i in 0 until maxLen) {
        val r = remoteParts.getOrElse(i) { 0 }
        val l = localParts.getOrElse(i) { 0 }
        if (r > l) return true
        if (r < l) return false
    }
    return false
}

private suspend fun fetchLatestGithubUpdate(): AppUpdateRelease? = withContext(Dispatchers.IO) {
    try {
        val conn = (URL("https://api.github.com/repos/RiderX9/Gorilla-Files/releases/latest").openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (conn.responseCode != 200) return@withContext null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.optString("tag_name").takeIf { it.isNotBlank() } ?: return@withContext null
            if (!isRemoteVersionNewer(tag, BuildConfig.VERSION_NAME)) return@withContext null
            val body = json.optString("body").trim()
                .replace(Regex("^#{1,6}\\s*", RegexOption.MULTILINE), "")
                .replace("**", "")
                .ifBlank { "Bug fixes and improvements." }
            val htmlUrl = json.optString("html_url").ifBlank {
                "https://github.com/RiderX9/Gorilla-Files/releases/tag/$tag"
            }
            var apkUrl: String? = null
            var apkSize = 0L
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                        apkSize = asset.optLong("size", 0L)
                        break
                    }
                }
            }
            AppUpdateRelease(
                tagName = tag,
                changelog = body,
                apkUrl = apkUrl,
                apkSizeBytes = apkSize,
                htmlUrl = htmlUrl
            )
        } finally {
            conn.disconnect()
        }
    } catch (ce: kotlinx.coroutines.CancellationException) {
        throw ce
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun AppUpdateBottomSheet(
    update: AppUpdateRelease?,
    onDismiss: () -> Unit,
    onShowToast: (String) -> Unit
) {
    val colors = FilesTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    var isDownloading by remember(update?.tagName) { mutableStateOf(false) }
    var downloadProgress by remember(update?.tagName) { mutableFloatStateOf(0f) }
    var downloadedBytes by remember(update?.tagName) { mutableStateOf(0L) }
    var totalBytes by remember(update?.tagName) { mutableStateOf(update?.apkSizeBytes ?: 0L) }
    var downloadedFile by remember(update?.tagName) { mutableStateOf<File?>(null) }
    var downloadJob by remember(update?.tagName) { mutableStateOf<Job?>(null) }

    FilesBottomSheet(
        visible = update != null,
        onDismissRequest = {
            if (!isDownloading) onDismiss()
        }
    ) {
        update?.let { release ->
            val animatedDismiss = LocalBottomSheetDismiss.current ?: onDismiss
            val currentVer = "v${BuildConfig.VERSION_NAME.substringBefore('-')}"

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Update available",
                    style = FilesTypography.titleLarge,
                    color = colors.ink
                )
                Box(
                    modifier = Modifier
                        .clip(FilesShapes.Pill)
                        .background(colors.accent.copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "$currentVer → ${release.tagName}",
                        style = FilesTypography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.seeAllAccent
                    )
                }
            }

            if (release.apkSizeBytes > 0L) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "APK size · ${FileFormatters.formatBytes(release.apkSizeBytes)}",
                    style = FilesTypography.bodySmall,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            Spacer(Modifier.height(12.dp))
            val changelogScroll = rememberScrollState()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (colors.isDark) colors.track else colors.bg)
                    .padding(14.dp)
                    .absorbSheetInnerOverscroll(
                        canScrollBackward = { changelogScroll.canScrollBackward },
                        canScrollForward = { changelogScroll.canScrollForward }
                    )
                    .verticalScroll(
                        state = changelogScroll,
                        overscrollEffect = null
                    )
            ) {
                Text(
                    text = release.changelog,
                    style = FilesTypography.bodyMedium,
                    color = colors.ink
                )
            }

            Spacer(Modifier.height(14.dp))

            when {
                isDownloading -> {
                    val clamped = downloadProgress.coerceIn(0f, 1f)
                    val pct = (clamped * 100f).roundToInt()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val sizeText = if (totalBytes > 0L) {
                            "${FileFormatters.formatBytes(downloadedBytes)} / ${FileFormatters.formatBytes(totalBytes)}"
                        } else {
                            FileFormatters.formatBytes(downloadedBytes)
                        }
                        Text(
                            text = "Downloading… $sizeText",
                            style = FilesTypography.bodyMedium,
                            color = colors.mute
                        )
                        Text(
                            text = "$pct%",
                            style = FilesTypography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = colors.seeAllAccent
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    FilesWavyLinearProgressIndicator(
                        progress = clamped,
                        color = colors.accent,
                        trackColor = colors.track,
                        strokeWidth = 6.dp,
                        waveAmplitude = 2.5.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    FilesPillButton(
                        text = stringResource(R.string.action_cancel),
                        style = PillButtonStyle.GHOST,
                        onClick = {
                            downloadJob?.cancel()
                            downloadJob = null
                            isDownloading = false
                            downloadProgress = 0f
                        }
                    )
                }

                downloadedFile != null -> {
                    val apkFile = downloadedFile!!
                    Text(
                        text = "Ready to install · Downloads/${apkFile.name}",
                        style = FilesTypography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = colors.seeAllAccent,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    FilesPillButton(
                        text = "Install",
                        style = PillButtonStyle.ACCENT,
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                                !context.packageManager.canRequestPackageInstalls()
                            ) {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                            Uri.parse("package:${context.packageName}")
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                                onShowToast("Allow installing unknown apps, then tap Install")
                                return@FilesPillButton
                            }
                            runCatching {
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    BuildConfig.FILE_PROVIDER_AUTHORITY,
                                    apkFile
                                )
                                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "application/vnd.android.package-archive")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(installIntent)
                            }.onFailure {
                                onShowToast("Could not launch installer")
                            }
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                    FilesPillButton(
                        text = stringResource(R.string.action_close),
                        style = PillButtonStyle.GHOST,
                        onClick = animatedDismiss
                    )
                }

                else -> {
                    FilesPillButton(
                        text = if (release.apkUrl != null) "Download" else "View on GitHub",
                        style = PillButtonStyle.ACCENT,
                        onClick = {
                            val url = release.apkUrl
                            if (url == null) {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                                animatedDismiss()
                                return@FilesPillButton
                            }
                            isDownloading = true
                            downloadProgress = 0f
                            downloadedBytes = 0L
                            totalBytes = release.apkSizeBytes
                            downloadJob = scope.launch {
                                val resultFile = try {
                                    withContext(Dispatchers.IO) {
                                        val updatesDir = File(context.cacheDir, "updates")
                                        updatesDir.mkdirs()
                                        val safeTag = release.tagName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                                        val target = File(updatesDir, "GorillaFiles-$safeTag.apk")
                                        val tmp = File(updatesDir, "GorillaFiles-$safeTag.apk.tmp")
                                        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                                            connectTimeout = 15_000
                                            readTimeout = 30_000
                                            instanceFollowRedirects = true
                                        }
                                        try {
                                            if (conn.responseCode !in 200..299) return@withContext null
                                            val contentLen = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                                            if (contentLen > 0L) {
                                                withContext(Dispatchers.Main) {
                                                    totalBytes = contentLen
                                                }
                                            }
                                            var copied = 0L
                                            var lastProgressUpdateMs = 0L
                                            val buf = ByteArray(16_384)
                                            conn.inputStream.use { input ->
                                                FileOutputStream(tmp).use { output ->
                                                    while (true) {
                                                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                                        val n = input.read(buf)
                                                        if (n <= 0) break
                                                        output.write(buf, 0, n)
                                                        copied += n
                                                        val now = android.os.SystemClock.uptimeMillis()
                                                        if (now - lastProgressUpdateMs >= 64L || (contentLen > 0L && copied >= contentLen)) {
                                                            lastProgressUpdateMs = now
                                                            val prog = if (contentLen > 0L) (copied.toFloat() / contentLen.toFloat()).coerceIn(0f, 1f) else 0f
                                                            val snapshotCopied = copied
                                                            withContext(Dispatchers.Main) {
                                                                downloadedBytes = snapshotCopied
                                                                if (contentLen > 0L) {
                                                                    downloadProgress = prog
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            if (target.exists()) target.delete()
                                            if (tmp.renameTo(target)) {
                                                target
                                            } else {
                                                tmp.delete()
                                                null
                                            }
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            tmp.delete()
                                            throw e
                                        } catch (_: Exception) {
                                            tmp.delete()
                                            null
                                        } finally {
                                            conn.disconnect()
                                        }
                                    }
                                } catch (ce: kotlinx.coroutines.CancellationException) {
                                    isDownloading = false
                                    throw ce
                                }
                                isDownloading = false
                                if (resultFile != null && resultFile.exists()) {
                                    downloadProgress = 1f
                                    downloadedFile = resultFile
                                } else {
                                    onShowToast("Download failed")
                                }
                            }
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                    FilesPillButton(
                        text = "Later",
                        style = PillButtonStyle.GHOST,
                        onClick = animatedDismiss
                    )
                }
            }
        }
    }
}
