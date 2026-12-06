package com.example.files.core.designsystem.component

import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.composed
import com.example.files.core.designsystem.m3ListCardItem
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.example.files.R
import com.example.files.core.designsystem.*
import com.example.files.domain.model.UndoToken
import kotlinx.coroutines.delay

data class PopupMenuAction(
    val label: String,
    val isDestructive: Boolean = false,
    val isChecked: Boolean = false,
    val onClick: () -> Unit
)

@Composable
fun FilesAnchoredPopupMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    actions: List<PopupMenuAction>,
    modifier: Modifier = Modifier
) {
    val expandedState = remember { MutableTransitionState(false) }
    expandedState.targetState = expanded

    if (!expandedState.currentState && !expandedState.targetState) return

    val colors = FilesTheme.colors
    val density = LocalDensity.current
    val marginPx = with(density) { 8.dp.roundToPx() }
    val anchorGapPx = with(density) { 7.dp.roundToPx() }
    val dockClearancePx = with(density) { 96.dp.roundToPx() }
    var isOpeningAbove by remember { mutableStateOf(false) }

    val positionProvider = remember(marginPx, anchorGapPx, dockClearancePx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize
            ): IntOffset {
                val x = (anchorBounds.right - popupContentSize.width)
                    .coerceIn(marginPx, (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx))
                val below = anchorBounds.bottom + anchorGapPx
                val fitsBelow = below + popupContentSize.height <= windowSize.height - dockClearancePx
                isOpeningAbove = !fitsBelow
                val y = if (fitsBelow) {
                    below
                } else {
                    val above = anchorBounds.top - popupContentSize.height - anchorGapPx
                    if (above >= marginPx) above
                    else (windowSize.height - dockClearancePx - popupContentSize.height).coerceAtLeast(marginPx)
                }
                return IntOffset(x, y)
            }
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true)
    ) {
        val transition = rememberTransition(expandedState, label = "PopupMenuTransition")
        val scale by transition.animateFloat(
            transitionSpec = { FilesMotionScheme.fastSpatialSpec() },
            label = "popupScale"
        ) { if (it) 1f else 0.90f }
        val alpha by transition.animateFloat(
            transitionSpec = { FilesMotionScheme.fastEffectsSpec() },
            label = "popupAlpha"
        ) { if (it) 1f else 0f }

        val popupBg = colors.surface
        val popupBorder = colors.line

        Column(
            modifier = modifier
                .width(236.dp)
                .heightIn(max = 420.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                    transformOrigin = TransformOrigin(1f, if (isOpeningAbove) 1f else 0f)
                }
                .m3Card(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                    elevation = 10.dp,
                    containerColor = popupBg,
                    borderColor = popupBorder
                )
                .verticalScroll(rememberScrollState())
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            actions.forEach { action ->
                val itemBg = if (action.isChecked) {
                    colors.accent.copy(alpha = 0.16f)
                } else {
                    colors.track.copy(alpha = 0.72f)
                }
                val itemFg = when {
                    action.isDestructive -> colors.danger
                    action.isChecked -> colors.accent
                    else -> colors.ink
                }
                val itemInteraction = remember { MutableInteractionSource() }
                val itemPressed by itemInteraction.collectIsPressedAsState()
                val itemScale by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (itemPressed) 0.96f else 1f,
                    animationSpec = FilesMotionScheme.fastSpatialSpec(),
                    label = "popupItemScale"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 46.dp)
                        .graphicsLayer {
                            scaleX = itemScale
                            scaleY = itemScale
                        }
                        .clip(FilesShapes.PopupItem)
                        .background(itemBg)
                        .clickable(
                            interactionSource = itemInteraction,
                            indication = null,
                            role = Role.Button
                        ) {
                            onDismissRequest()
                            action.onClick()
                        }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = action.label,
                        style = FilesTypography.emphasized.bodyMedium,
                        color = itemFg,
                        modifier = Modifier.weight(1f)
                    )
                    if (action.isChecked) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(FilesShapes.Pill)
                                .background(colors.accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = FilesIcons.Check,
                                contentDescription = null,
                                tint = colors.accentInk,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Bottom sheet matching Material Design 3 and GorillaGallery:
 * Smooth spring physics, grab handle, 28dp top corners, max-width 440dp, clean borderless container.
 */
@OptIn(ExperimentalMaterial3Api::class)
val LocalBottomSheetExpanded = compositionLocalOf { true }

val LocalBottomSheetDismiss = compositionLocalOf<(() -> Unit)?> { null }

@Composable
fun FilesBottomSheet(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    centerContent: Boolean = false,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    if (!visible) return
    val colors = FilesTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val animatedDismiss: () -> Unit = {
        scope.launch {
            sheetState.hide()
        }.invokeOnCompletion {
            if (!sheetState.isVisible) {
                onDismissRequest()
            }
        }
    }

    val sheetBg = colors.surface
    val innerScroll = rememberScrollState()

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = FilesShapes.SheetTop,
        containerColor = sheetBg,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        dragHandle = null,
        sheetMaxWidth = Dp.Unspecified,
        modifier = modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = 10.dp, bottom = 12.dp)
                .width(44.dp)
                .height(4.dp)
                .clip(FilesShapes.Pill)
                .background(colors.line)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (scrollable) {
                        Modifier
                            .absorbSheetInnerOverscroll(
                                canScrollBackward = { innerScroll.canScrollBackward },
                                canScrollForward = { innerScroll.canScrollForward }
                            )
                            .verticalScroll(
                                state = innerScroll,
                                overscrollEffect = null
                            )
                    } else {
                        Modifier
                    }
                )
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            horizontalAlignment = if (centerContent) Alignment.CenterHorizontally else Alignment.Start,
            content = {
                CompositionLocalProvider(
                    LocalBottomSheetExpanded provides (sheetState.currentValue == SheetValue.Expanded),
                    LocalBottomSheetDismiss provides animatedDismiss
                ) {
                    content()
                }
            }
        )
    }
}

fun Modifier.absorbSheetInnerOverscroll(
    canScrollBackward: () -> Boolean,
    canScrollForward: () -> Boolean = { true }
): Modifier = composed {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val maxOverscrollPx = with(density) { 120.dp.toPx() }
    var overscrollPx by remember { mutableFloatStateOf(0f) }
    var absorbedThisGesture by remember { mutableStateOf(false) }
    var snapBackJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun startSnapBack(initialVelocity: Float = 0f) {
        if (overscrollPx == 0f && abs(initialVelocity) <= 200f) return
        snapBackJob?.cancel()
        val startVal = if (overscrollPx != 0f) {
            overscrollPx
        } else {
            (initialVelocity * 0.012f).coerceIn(-maxOverscrollPx * 0.45f, maxOverscrollPx * 0.45f)
        }
        snapBackJob = scope.launch {
            androidx.compose.animation.core.animate(
                initialValue = startVal,
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                    stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                )
            ) { value, _ ->
                overscrollPx = value
            }
        }
    }

    val connection = remember(maxOverscrollPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && !absorbedThisGesture && canScrollBackward()) {
                    absorbedThisGesture = true
                }
                if (overscrollPx != 0f && source == NestedScrollSource.UserInput) {
                    if (overscrollPx < 0f && available.y > 0f && !canScrollBackward()) {
                        snapBackJob?.cancel()
                        overscrollPx = 0f
                        return Offset.Zero
                    }
                    if ((overscrollPx < 0f && available.y > 0f) || (overscrollPx > 0f && available.y < 0f)) {
                        snapBackJob?.cancel()
                        val prev = overscrollPx
                        val next = if (prev < 0f) {
                            (prev + available.y).coerceAtMost(0f)
                        } else {
                            (prev + available.y).coerceAtLeast(0f)
                        }
                        overscrollPx = next
                        return Offset(0f, next - prev)
                    }
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                val hasScrollableContent = canScrollBackward() || canScrollForward()
                if (!hasScrollableContent) {
                    // Keep non-scrollable sheets static: block upward drag/jump while allowing downward dismiss.
                    return if (available.y < 0f) Offset(0f, available.y) else Offset.Zero
                }
                val shouldAbsorb = available.y < 0f ||
                    (available.y > 0f && (absorbedThisGesture || canScrollBackward()))
                if (!shouldAbsorb) return Offset.Zero
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    snapBackJob?.cancel()
                    val resistance = (1f - (abs(overscrollPx) / maxOverscrollPx)).coerceIn(0.12f, 1f)
                    overscrollPx = (overscrollPx + available.y * 0.55f * resistance)
                        .coerceIn(-maxOverscrollPx, maxOverscrollPx)
                }
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (available.y > 0f && !canScrollBackward()) {
                    snapBackJob?.cancel()
                    overscrollPx = 0f
                    absorbedThisGesture = false
                    return Velocity.Zero
                }
                if (overscrollPx != 0f) {
                    startSnapBack()
                    return Velocity(0f, available.y)
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val hasScrollableContent = canScrollBackward() || canScrollForward()
                if (!hasScrollableContent) {
                    absorbedThisGesture = false
                    return if (available.y < 0f) Velocity(0f, available.y) else Velocity.Zero
                }
                if (available.y > 0f && !canScrollBackward()) {
                    absorbedThisGesture = false
                    return Velocity.Zero
                }
                val shouldAbsorb = available.y < 0f ||
                    (available.y > 0f && (absorbedThisGesture || canScrollBackward() || consumed.y > 0f))
                if (overscrollPx != 0f || (shouldAbsorb && abs(available.y) > 200f)) {
                    startSnapBack(if (shouldAbsorb) available.y else 0f)
                }
                absorbedThisGesture = false
                return if (shouldAbsorb) Velocity(0f, available.y) else Velocity.Zero
            }
        }
    }

    this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    when {
                        event.type == PointerEventType.Press -> {
                            absorbedThisGesture = false
                            snapBackJob?.cancel()
                        }
                        event.type == PointerEventType.Release && event.changes.none { it.pressed } -> {
                            if (overscrollPx != 0f) {
                                startSnapBack()
                            }
                        }
                    }
                }
            }
        }
        .clipToBounds()
        .nestedScroll(connection)
        .graphicsLayer {
            if (overscrollPx != 0f) {
                val stretch = (abs(overscrollPx) / maxOverscrollPx).coerceIn(0f, 1f) * 0.09f
                scaleY = 1f + stretch
                transformOrigin = if (overscrollPx < 0f) {
                    TransformOrigin(0.5f, 1f)
                } else {
                    TransformOrigin(0.5f, 0f)
                }
            }
        }
}

@Composable
fun FilesPickerSheetContent(
    title: String,
    options: List<String>,
    selectedOption: String,
    onSelect: (String) -> Unit
) {
    val colors = FilesTheme.colors
    Text(
        text = title,
        style = FilesTypography.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
    Spacer(Modifier.height(10.dp))
    options.forEachIndexed { idx, option ->
        val isSelected = option == selectedOption
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .m3ListCardItem(
                    index = idx,
                    totalCount = options.size,
                    containerColor = if (isSelected) {
                        colors.accent.copy(alpha = if (colors.isDark) 0.16f else 0.12f)
                    } else {
                        if (colors.isDark) colors.track else colors.surface
                    }
                )
                .clickable(role = Role.RadioButton) { onSelect(option) }
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = option,
                style = FilesTypography.titleMedium.copy(
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (isSelected) colors.accent else colors.ink
            )
            if (isSelected) {
                Icon(
                    imageVector = FilesIcons.Check,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun KeyValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.line)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Text(
                text = label,
                style = FilesTypography.bodyLarge.copy(fontWeight = FontWeight.Normal),
                color = colors.mute
            )
            Spacer(Modifier.width(16.dp))
            Text(
                text = value,
                style = FilesTypography.bodyLarge,
                color = colors.ink,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Immutable
data class GroupedPropertyRow(
    val label: String,
    val value: String,
    val onClick: (() -> Unit)? = null
)

/**
 * Renders a list of label/value property rows as a Material 3 Expressive grouped card.
 */
@Composable
fun GroupedPropertyRows(
    rows: List<GroupedPropertyRow>,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        rows.forEachIndexed { idx, row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .m3ListCardItem(
                        index = idx,
                        totalCount = rows.size
                    )
                    .then(if (row.onClick != null) Modifier.clickable(onClick = row.onClick) else Modifier)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = row.label,
                    style = FilesTypography.bodyMedium,
                    color = colors.mute
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    text = row.value,
                    style = FilesTypography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
        }
    }
}

data class ToastMessage(
    val id: Long = System.nanoTime(),
    val text: String,
    val undoToken: UndoToken? = null,
    val onUndo: (() -> Unit)? = null
)

@Stable
class FilesToastState {
    var currentToast by mutableStateOf<ToastMessage?>(null)
        private set

    fun show(message: String, undoToken: UndoToken? = null, onUndo: (() -> Unit)? = null) {
        currentToast = ToastMessage(text = message, undoToken = undoToken, onUndo = onUndo)
    }

    fun dismiss() {
        currentToast = null
    }
}

@Composable
fun rememberFilesToastState(): FilesToastState = remember { FilesToastState() }

@Composable
fun FilesToastHost(
    state: FilesToastState,
    hasExtraBottomBar: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val toast = state.currentToast

    LaunchedEffect(toast?.id) {
        if (toast != null) {
            val timeout = if (toast.onUndo != null || toast.undoToken != null) 5_000L else 2_400L
            delay(timeout)
            if (state.currentToast?.id == toast.id) {
                state.dismiss()
            }
        }
    }

    val bottomPadding by animateDpAsState(
        targetValue = if (hasExtraBottomBar) 92.dp else 16.dp,
        animationSpec = FilesMotion.snappySpring(),
        label = "toastBottomPad"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(bottom = bottomPadding, start = 20.dp, end = 20.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = toast != null,
            enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 2 },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { it / 2 }
        ) {
            toast?.let { msg ->
                Row(
                    modifier = Modifier
                        .shadow(12.dp, FilesShapes.Pill)
                        .clip(FilesShapes.Pill)
                        .background(colors.ink)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = msg.text,
                        style = FilesTypography.labelLarge,
                        color = colors.bg
                    )
                    if (msg.onUndo != null) {
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = stringResource(R.string.action_undo),
                            style = FilesTypography.labelLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                textDecoration = TextDecoration.Underline
                            ),
                            color = colors.bg,
                            modifier = Modifier.clickable(role = Role.Button) {
                                state.dismiss()
                                msg.onUndo.invoke()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FilesRefreshSpinnerOverlay(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)) + slideInVertically(initialOffsetY = { -it }),
        exit = fadeOut(tween(180)) + slideOutVertically(targetOffsetY = { -it }),
        modifier = modifier
    ) {
        androidx.compose.material3.Surface(
            shape = androidx.compose.foundation.shape.CircleShape,
            color = if (colors.isDark) colors.track else colors.surface,
            border = androidx.compose.foundation.BorderStroke(1.dp, colors.line),
            shadowElevation = 8.dp
        ) {
            Box(
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center
            ) {
                FilesLoadingIndicator(
                    modifier = Modifier.size(22.dp),
                    color = colors.accent
                )
            }
        }
    }
}
