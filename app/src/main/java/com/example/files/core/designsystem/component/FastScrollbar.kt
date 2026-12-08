package com.example.files.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.files.core.designsystem.FilesTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * CompositionLocal callback notified when a scrollable list/grid wants to auto-hide (`true`)
 * or reveal (`false`) the floating bottom dock.
 */
val LocalBottomBarScrollListener = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/**
 * Attaches a [NestedScrollConnection] that notifies [LocalBottomBarScrollListener] to hide
 * the bottom dock when scrolling down and reveal it when scrolling up or after scroll stops.
 */
fun Modifier.autoHideBottomBarOnScroll(
    enabled: Boolean,
    canScrollForward: () -> Boolean = { true }
): Modifier = composed {
    val listener by rememberUpdatedState(LocalBottomBarScrollListener.current)
    val canForwardState by rememberUpdatedState(canScrollForward)
    var scrollActivityTick by remember { mutableIntStateOf(0) }
    var currentlyHidden by remember { mutableStateOf(false) }

    LaunchedEffect(enabled, scrollActivityTick, currentlyHidden) {
        if (!enabled) {
            currentlyHidden = false
            listener(false)
            return@LaunchedEffect
        }
        if (currentlyHidden) {
            delay(350)
            currentlyHidden = false
            listener(false)
        }
    }

    DisposableEffect(enabled) {
        if (!enabled) listener(false)
        onDispose { listener(false) }
    }

    if (!enabled) return@composed this

    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    if (available.y < -6f && canForwardState()) {
                        currentlyHidden = true
                        scrollActivityTick++
                        listener(true)
                    } else if (available.y > 6f) {
                        currentlyHidden = false
                        listener(false)
                    }
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (currentlyHidden && consumed.y != 0f) {
                    scrollActivityTick++
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (currentlyHidden) {
                    scrollActivityTick++
                }
                return Velocity.Zero
            }
        }
    }
    this.nestedScroll(connection)
}

/**
 * Aves-styled draggable capsule fast scrollbar for [LazyListState].
 */
@Composable
fun FastScrollbar(
    state: LazyListState,
    itemCount: Int,
    contentPadding: PaddingValues = PaddingValues(),
    labelForIndex: (Int) -> String = { "" },
    externalScrollTick: Int = 0,
    modifier: Modifier = Modifier
) {
    if (itemCount <= 1) return

    var cachedItemStridePx by remember(state) { mutableFloatStateOf(0f) }

    fun resolveStride(): Float {
        val visible = state.layoutInfo.visibleItemsInfo
        val measured = if (visible.size >= 2) {
            val idxDiff = (visible.last().index - visible.first().index).coerceAtLeast(1)
            ((visible.last().offset - visible.first().offset).toFloat() / idxDiff).coerceAtLeast(1f)
        } else {
            visible.firstOrNull()?.size?.toFloat()?.coerceAtLeast(1f) ?: 0f
        }
        if (measured > 0f) cachedItemStridePx = measured
        return if (cachedItemStridePx > 0f) cachedItemStridePx else 120f
    }

    val scrollProgressState = remember(state, itemCount) {
        derivedStateOf {
            if (!state.canScrollForward && state.canScrollBackward) {
                1f
            } else if (!state.canScrollBackward && state.firstVisibleItemScrollOffset <= 0) {
                0f
            } else {
                val layoutInfo = state.layoutInfo
                val totalItems = layoutInfo.totalItemsCount.coerceAtLeast(1)
                val visible = layoutInfo.visibleItemsInfo
                val stride = resolveStride()
                val firstItemSize = visible.firstOrNull()?.size?.toFloat()?.coerceAtLeast(1f) ?: stride
                val currentPos = state.firstVisibleItemIndex +
                    (state.firstVisibleItemScrollOffset.toFloat() / firstItemSize).coerceIn(0f, 1f)
                val contentPx = totalItems * stride + layoutInfo.beforeContentPadding + layoutInfo.afterContentPadding
                val estimatedMaxPos = ((contentPx - layoutInfo.viewportSize.height) / stride).coerceAtLeast(1f)
                val lastVisible = visible.lastOrNull()
                val maxPos = if (lastVisible != null && lastVisible.index == totalItems - 1) {
                    val remainingPx = (lastVisible.offset + lastVisible.size + layoutInfo.afterContentPadding - layoutInfo.viewportEndOffset)
                        .toFloat()
                        .coerceAtLeast(0f)
                    val exactMaxPos = (currentPos + remainingPx / stride).coerceAtLeast(1f)
                    val blend = ((layoutInfo.viewportEndOffset - lastVisible.offset).toFloat() / lastVisible.size.coerceAtLeast(1))
                        .coerceIn(0f, 1f)
                    estimatedMaxPos + (exactMaxPos - estimatedMaxPos) * blend
                } else {
                    estimatedMaxPos
                }
                (currentPos / maxPos.coerceAtLeast(1f)).coerceIn(0f, 1f)
            }
        }
    }
    val canScrollState = remember(state) {
        derivedStateOf { state.canScrollForward || state.canScrollBackward }
    }
    val isScrollingState = remember(state) {
        derivedStateOf { state.isScrollInProgress }
    }

    FastScrollbarCore(
        totalSteps = itemCount,
        scrollProgressState = scrollProgressState,
        isScrollInProgressState = isScrollingState,
        canScrollState = canScrollState,
        contentPadding = contentPadding,
        labelForStep = labelForIndex,
        externalScrollTick = externalScrollTick,
        onSeekProgress = { p ->
            val layoutInfo = state.layoutInfo
            val totalItems = layoutInfo.totalItemsCount.coerceAtLeast(1)
            val stride = resolveStride()
            val contentPx = totalItems * stride + layoutInfo.beforeContentPadding + layoutInfo.afterContentPadding
            val maxScrollPx = (contentPx - layoutInfo.viewportSize.height).coerceAtLeast(1f)
            val targetPx = (p.coerceIn(0f, 1f) * maxScrollPx).coerceAtLeast(0f)
            val idx = (targetPx / stride).toInt().coerceIn(0, totalItems - 1)
            val offsetPx = (targetPx - idx * stride).toInt().coerceAtLeast(0)
            state.scrollToItem(idx, offsetPx)
        },
        modifier = modifier
    )
}

/**
 * Aves-styled draggable capsule fast scrollbar for [LazyGridState].
 */
@Composable
fun FastScrollbar(
    state: LazyGridState,
    itemCount: Int,
    columns: Int,
    contentPadding: PaddingValues = PaddingValues(),
    labelForIndex: (Int) -> String = { "" },
    externalScrollTick: Int = 0,
    modifier: Modifier = Modifier
) {
    val cols = columns.coerceAtLeast(1)
    if (itemCount <= cols) return

    var cachedRowStridePx by remember(state, cols) { mutableFloatStateOf(0f) }

    fun resolveRowStride(): Float {
        val visible = state.layoutInfo.visibleItemsInfo
        val distinctRowItems = visible.distinctBy { it.row }.sortedBy { it.row }
        val measured = if (distinctRowItems.size >= 2) {
            val rowDiff = (distinctRowItems.last().row - distinctRowItems.first().row).coerceAtLeast(1)
            ((distinctRowItems.last().offset.y - distinctRowItems.first().offset.y).toFloat() / rowDiff).coerceAtLeast(1f)
        } else {
            visible.firstOrNull()?.size?.height?.toFloat()?.coerceAtLeast(1f) ?: 0f
        }
        if (measured > 0f) cachedRowStridePx = measured
        return if (cachedRowStridePx > 0f) cachedRowStridePx else 160f
    }

    val scrollProgressState = remember(state, itemCount, cols) {
        derivedStateOf {
            if (!state.canScrollForward && state.canScrollBackward) {
                1f
            } else if (!state.canScrollBackward && state.firstVisibleItemScrollOffset <= 0) {
                0f
            } else {
                val layoutInfo = state.layoutInfo
                val totalItems = layoutInfo.totalItemsCount.coerceAtLeast(1)
                val totalRows = ((totalItems + cols - 1) / cols).coerceAtLeast(1)
                val visible = layoutInfo.visibleItemsInfo
                val rowStride = resolveRowStride()
                val firstRowSize = visible.firstOrNull()?.size?.height?.toFloat()?.coerceAtLeast(1f) ?: rowStride
                val firstRow = state.firstVisibleItemIndex / cols
                val currentRowPos = firstRow +
                    (state.firstVisibleItemScrollOffset.toFloat() / firstRowSize).coerceIn(0f, 1f)
                val contentPx = totalRows * rowStride + layoutInfo.beforeContentPadding + layoutInfo.afterContentPadding
                val estimatedMaxRowPos = ((contentPx - layoutInfo.viewportSize.height) / rowStride).coerceAtLeast(1f)
                val lastVisible = visible.lastOrNull()
                val maxRowPos = if (lastVisible != null && lastVisible.index == totalItems - 1) {
                    val remainingPx = (lastVisible.offset.y + lastVisible.size.height + layoutInfo.afterContentPadding - layoutInfo.viewportEndOffset)
                        .toFloat()
                        .coerceAtLeast(0f)
                    val exactMaxRowPos = (currentRowPos + remainingPx / rowStride).coerceAtLeast(1f)
                    val blend = ((layoutInfo.viewportEndOffset - lastVisible.offset.y).toFloat() / lastVisible.size.height.coerceAtLeast(1))
                        .coerceIn(0f, 1f)
                    estimatedMaxRowPos + (exactMaxRowPos - estimatedMaxRowPos) * blend
                } else {
                    estimatedMaxRowPos
                }
                (currentRowPos / maxRowPos.coerceAtLeast(1f)).coerceIn(0f, 1f)
            }
        }
    }
    val canScrollState = remember(state) {
        derivedStateOf { state.canScrollForward || state.canScrollBackward }
    }
    val isScrollingState = remember(state) {
        derivedStateOf { state.isScrollInProgress }
    }

    FastScrollbarCore(
        totalSteps = itemCount,
        scrollProgressState = scrollProgressState,
        isScrollInProgressState = isScrollingState,
        canScrollState = canScrollState,
        contentPadding = contentPadding,
        labelForStep = labelForIndex,
        externalScrollTick = externalScrollTick,
        onSeekProgress = { p ->
            val layoutInfo = state.layoutInfo
            val totalItems = layoutInfo.totalItemsCount.coerceAtLeast(1)
            val totalRows = ((totalItems + cols - 1) / cols).coerceAtLeast(1)
            val rowStride = resolveRowStride()
            val contentPx = totalRows * rowStride + layoutInfo.beforeContentPadding + layoutInfo.afterContentPadding
            val maxScrollPx = (contentPx - layoutInfo.viewportSize.height).coerceAtLeast(1f)
            val targetPx = (p.coerceIn(0f, 1f) * maxScrollPx).coerceAtLeast(0f)
            val rowIdx = (targetPx / rowStride).toInt().coerceIn(0, totalRows - 1)
            val offsetPx = (targetPx - rowIdx * rowStride).toInt().coerceAtLeast(0)
            val itemIdx = (rowIdx * cols).coerceIn(0, totalItems - 1)
            state.scrollToItem(itemIdx, offsetPx)
        },
        modifier = modifier
    )
}

@Composable
private fun FastScrollbarCore(
    totalSteps: Int,
    scrollProgressState: androidx.compose.runtime.State<Float>,
    isScrollInProgressState: androidx.compose.runtime.State<Boolean>,
    canScrollState: androidx.compose.runtime.State<Boolean>,
    contentPadding: PaddingValues,
    labelForStep: (Int) -> String,
    externalScrollTick: Int = 0,
    onSeekProgress: suspend (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    if (totalSteps <= 1 || !canScrollState.value) return

    val density = LocalDensity.current
    val accentColor = FilesTheme.colors.accent
    val thumbHeightDp = 48.dp
    val thumbWidthDp = 12.dp
    val thumbHeightPx = with(density) { thumbHeightDp.toPx() }

    var isDragging by remember { mutableStateOf(false) }
    var dragStartThumbY by remember { mutableFloatStateOf(0f) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    var bubbleLabel by remember { mutableStateOf("") }
    var bubbleHeightPx by remember { mutableIntStateOf(0) }
    var targetProgress by remember { mutableFloatStateOf(-1f) }
    var thumbVisibleTarget by remember { mutableStateOf(false) }

    val isScrolling = isScrollInProgressState.value
    LaunchedEffect(isScrolling, isDragging, externalScrollTick) {
        if (isScrolling || isDragging || externalScrollTick > 0) {
            thumbVisibleTarget = true
        }
        if (!isScrolling && !isDragging) {
            delay(1200)
            if (!isScrollInProgressState.value && !isDragging) {
                thumbVisibleTarget = false
            }
        }
    }

    LaunchedEffect(isDragging) {
        if (!isDragging) return@LaunchedEffect
        var lastApplied = -1f
        while (isDragging) {
            withFrameMillis { }
            val next = targetProgress
            if (next >= 0f && next != lastApplied) {
                lastApplied = next
                onSeekProgress(next)
            }
        }
    }

    val thumbAlphaState = animateFloatAsState(
        targetValue = if (thumbVisibleTarget || isDragging) 1f else 0f,
        animationSpec = tween(durationMillis = if (thumbVisibleTarget || isDragging) 120 else 320, easing = FastOutSlowInEasing),
        label = "fastScrollbarAlpha"
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .zIndex(10f)
    ) {
        val containerHeightPx = constraints.maxHeight.toFloat()
        val topPaddingPx = with(density) { contentPadding.calculateTopPadding().toPx() }
        val bottomPaddingPx = with(density) { contentPadding.calculateBottomPadding().toPx() }
        val availableTrackHeight = (containerHeightPx - topPaddingPx - bottomPaddingPx).coerceAtLeast(0f)
        val maxThumbOffset = (availableTrackHeight - thumbHeightPx).coerceAtLeast(0f)
        if (maxThumbOffset <= 0f) return@BoxWithConstraints

        fun currentThumbOffset(): Float {
            val p = if (isDragging) dragProgress else scrollProgressState.value
            return topPaddingPx + (p.coerceIn(0f, 1f) * maxThumbOffset)
        }

        AnimatedVisibility(
            visible = isDragging && bubbleLabel.isNotBlank(),
            enter = fadeIn(tween(100)) + scaleIn(initialScale = 0.85f, animationSpec = tween(100, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.85f, animationSpec = tween(150)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = thumbWidthDp + 18.dp)
                .graphicsLayer {
                    val thumbY = currentThumbOffset()
                    val centeredY = (thumbY + thumbHeightPx / 2f - bubbleHeightPx / 2f)
                        .coerceIn(topPaddingPx, (topPaddingPx + availableTrackHeight - bubbleHeightPx).coerceAtLeast(topPaddingPx))
                    translationY = centeredY
                }
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.White,
                shadowElevation = 6.dp,
                modifier = Modifier.onSizeChanged { bubbleHeightPx = it.height }
            ) {
                Text(
                    text = bubbleLabel,
                    color = Color(0xFF181818),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        // Thumb Visual: GPU translated via graphicsLayer for zero recomposition jank
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 3.dp)
                .graphicsLayer {
                    translationY = currentThumbOffset()
                    alpha = thumbAlphaState.value
                }
        ) {
            AvesThumbVisual(
                widthDp = thumbWidthDp,
                heightDp = thumbHeightDp,
                accentColor = accentColor
            )
        }

        // Non-interfering gesture detector: tightly wraps the thumb and locks during drag
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .width(48.dp)
                .height(thumbHeightDp + 40.dp)
                .offset {
                    val yPos = if (isDragging) dragStartThumbY else (currentThumbOffset() - 20.dp.toPx())
                    IntOffset(x = 0, y = yPos.roundToInt())
                }
                .pointerInput(totalSteps, maxThumbOffset, topPaddingPx, labelForStep) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (thumbAlphaState.value < 0.1f) return@awaitEachGesture

                        down.consume()
                        val initialThumbY = currentThumbOffset()
                        dragStartThumbY = initialThumbY - with(density) { 20.dp.toPx() }
                        var accumulatedOffset = (initialThumbY - topPaddingPx).coerceIn(0f, maxThumbOffset)
                        val initialP = (accumulatedOffset / maxThumbOffset).coerceIn(0f, 1f)
                        dragProgress = initialP
                        targetProgress = initialP
                        val initialIdx = (initialP * (totalSteps - 1)).roundToInt().coerceIn(0, totalSteps - 1)
                        bubbleLabel = labelForStep(initialIdx)

                        isDragging = true
                        thumbVisibleTarget = true

                        var lastY = down.position.y
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            val dy = change.position.y - lastY
                            lastY = change.position.y
                            if (dy != 0f) {
                                change.consume()
                                accumulatedOffset = (accumulatedOffset + dy).coerceIn(0f, maxThumbOffset)
                                val p = (accumulatedOffset / maxThumbOffset).coerceIn(0f, 1f)
                                dragProgress = p
                                targetProgress = p
                                val idx = (p * (totalSteps - 1)).roundToInt().coerceIn(0, totalSteps - 1)
                                bubbleLabel = labelForStep(idx)
                            }
                        }
                        isDragging = false
                    }
                }
        )
    }
}

@Composable
private fun AvesThumbVisual(
    widthDp: Dp,
    heightDp: Dp,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val isLightAccent = accentColor.luminance() > 0.5f
    val chevronColor = if (isLightAccent) Color(0xFF1E1E1E) else Color.White

    Box(
        modifier = modifier
            .size(width = widthDp, height = heightDp)
            .shadow(elevation = 4.dp, shape = RoundedCornerShape(6.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pillCornerRadius = 6.dp.toPx()
            drawRoundRect(
                color = accentColor,
                cornerRadius = CornerRadius(pillCornerRadius, pillCornerRadius)
            )

            val centerX = size.width / 2f
            val centerY = size.height / 2f
            val arrowWidthPx = 4.5.dp.toPx()
            val arrowHeightPx = 2.8.dp.toPx()
            val arrowStrokePx = 1.6.dp.toPx()

            val topArrowCenterY = centerY - 3.2.dp.toPx()
            val upArrowPath = Path().apply {
                moveTo(centerX - arrowWidthPx / 2f, topArrowCenterY + arrowHeightPx / 2f)
                lineTo(centerX, topArrowCenterY - arrowHeightPx / 2f)
                lineTo(centerX + arrowWidthPx / 2f, topArrowCenterY + arrowHeightPx / 2f)
            }
            drawPath(
                path = upArrowPath,
                color = chevronColor,
                style = Stroke(width = arrowStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            val bottomArrowCenterY = centerY + 3.2.dp.toPx()
            val downArrowPath = Path().apply {
                moveTo(centerX - arrowWidthPx / 2f, bottomArrowCenterY - arrowHeightPx / 2f)
                lineTo(centerX, bottomArrowCenterY + arrowHeightPx / 2f)
                lineTo(centerX + arrowWidthPx / 2f, bottomArrowCenterY - arrowHeightPx / 2f)
            }
            drawPath(
                path = downArrowPath,
                color = chevronColor,
                style = Stroke(width = arrowStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}
