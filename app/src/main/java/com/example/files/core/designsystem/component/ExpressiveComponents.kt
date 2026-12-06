package com.example.files.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.DisposableEffect
import com.example.files.core.designsystem.FilesIcons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.files.core.designsystem.FilesMotionScheme
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.m3Card
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Material 3 Expressive organic polygon shape (clover, cookie, squircle-flower)
 * inspired by M3E's 35-shape library.
 */
class ExpressivePolygonShape(
    private val lobes: Int,
    private val amplitudeFraction: Float = 0.12f,
    private val rotationDeg: Float = 0f
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val baseRadius = size.minDimension * 0.44f
        val amp = baseRadius * amplitudeFraction
        val rotRad = rotationDeg * (PI.toFloat() / 180f)
        val steps = 72
        val path = Path()
        for (i in 0..steps) {
            val theta = (i.toFloat() / steps) * (2f * PI.toFloat())
            val r = baseRadius + amp * cos(lobes * theta)
            val x = cx + r * cos(theta + rotRad)
            val y = cy + r * sin(theta + rotRad)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

/**
 * Material 3 Expressive shape-morphing loading indicator for quick (<5s) operations.
 * Smoothly morphs a 6-lobed organic polygon between rounded-clover and circle while rotating.
 */
@Composable
fun FilesLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = FilesTheme.colors.accent,
    containerColor: Color = Color.Transparent
) {
    val infiniteTransition = rememberInfiniteTransition(label = "m3eLoader")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "loaderRot"
    )
    val morph by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100),
            repeatMode = RepeatMode.Reverse
        ),
        label = "loaderMorph"
    )

    val boxModifier = if (containerColor != Color.Transparent) {
        modifier
            .clip(FilesShapes.Pill)
            .background(containerColor)
            .padding(8.dp)
    } else {
        modifier
    }

    Canvas(modifier = boxModifier.size(36.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val baseRadius = size.minDimension * 0.38f
        val lobes = 6
        val amplitude = baseRadius * (0.06f + 0.16f * morph)
        val steps = 72
        val path = Path()
        for (i in 0..steps) {
            val theta = (i.toFloat() / steps) * (2f * PI.toFloat())
            val r = baseRadius + amplitude * cos(lobes * theta)
            val x = cx + r * cos(theta)
            val y = cy + r * sin(theta)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        rotate(degrees = rotation, pivot = Offset(cx, cy)) {
            drawPath(path = path, color = color)
        }
    }
}

/**
 * Material 3 Expressive wavy linear progress indicator.
 * Supports both determinate (0f..1f) and indeterminate modes.
 */
@Composable
fun FilesWavyLinearProgressIndicator(
    modifier: Modifier = Modifier,
    progress: Float? = null,
    color: Color = FilesTheme.colors.accent,
    trackColor: Color = FilesTheme.colors.track,
    strokeWidth: Dp = 4.dp,
    waveAmplitude: Dp = 2.5.dp,
    waveLength: Dp = 18.dp
) {
    val infiniteTransition = rememberInfiniteTransition(label = "m3eWavyProgress")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * PI.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )
    val indeterminatePos by infiniteTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "indeterminateSweep"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(strokeWidth + waveAmplitude * 2 + 2.dp)
    ) {
        val strokePx = strokeWidth.toPx()
        val ampPx = waveAmplitude.toPx()
        val waveLenPx = waveLength.toPx().coerceAtLeast(8f)
        val cy = size.height / 2f

        val startFrac: Float
        val endFrac: Float
        if (progress != null) {
            startFrac = 0f
            endFrac = progress.coerceIn(0f, 1f)
        } else {
            startFrac = indeterminatePos.coerceIn(0f, 1f)
            endFrac = (indeterminatePos + 0.35f).coerceIn(0f, 1f)
        }

        // Inactive track segments (flat rounded line)
        if (startFrac > 0.01f) {
            drawLine(
                color = trackColor,
                start = Offset(strokePx / 2f, cy),
                end = Offset((size.width * startFrac - strokePx).coerceAtLeast(strokePx / 2f), cy),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
        }
        if (endFrac < 0.99f) {
            val trackStart = if (endFrac > 0f) (size.width * endFrac + strokePx).coerceAtMost(size.width) else strokePx / 2f
            drawLine(
                color = trackColor,
                start = Offset(trackStart, cy),
                end = Offset(size.width - strokePx / 2f, cy),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
        }

        // Active wavy segment
        val activeStartX = (size.width * startFrac).coerceIn(strokePx / 2f, size.width - strokePx / 2f)
        val activeEndX = (size.width * endFrac).coerceIn(strokePx / 2f, size.width - strokePx / 2f)
        val span = activeEndX - activeStartX
        if (span > 2f) {
            val path = Path()
            val stepPx = 3f
            var x = activeStartX
            var first = true
            while (x <= activeEndX) {
                val y = cy + ampPx * sin(((x - activeStartX) / waveLenPx) * (2f * PI.toFloat()) - phase)
                if (first) {
                    path.moveTo(x, y)
                    first = false
                } else {
                    path.lineTo(x, y)
                }
                x += stepPx
            }
            val endY = cy + ampPx * sin(((activeEndX - activeStartX) / waveLenPx) * (2f * PI.toFloat()) - phase)
            path.lineTo(activeEndX, endY)
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

/**
 * Material 3 Expressive slider with thick rounded track, detached pill thumb, and stop indicator.
 */
@Composable
fun FilesExpressiveSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    activeTrackColor: Color = FilesTheme.colors.accent,
    inactiveTrackColor: Color = FilesTheme.colors.track,
    thumbColor: Color = FilesTheme.colors.accent
) {
    val activeTickColor = FilesTheme.colors.accentInk.copy(alpha = 0.72f)
    var widthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }

    val thumbWidth by animateDpAsState(
        targetValue = if (isDragging) 3.dp else 5.dp,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "sliderThumbW"
    )
    val thumbHeight by animateDpAsState(
        targetValue = if (isDragging) 28.dp else 24.dp,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "sliderThumbH"
    )

    val minVal = valueRange.start
    val maxVal = valueRange.endInclusive
    val span = (maxVal - minVal).coerceAtLeast(1e-5f)
    val fraction = ((value - minVal) / span).coerceIn(0f, 1f)

    fun updateFromX(x: Float) {
        val rawF = (x / widthPx).coerceIn(0f, 1f)
        val snappedF = if (steps > 0) {
            val segments = steps + 1
            kotlin.math.round(rawF * segments) / segments.toFloat()
        } else {
            rawF
        }
        onValueChange(minVal + snappedF * span)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(minVal, maxVal) {
                detectTapGestures { offset ->
                    updateFromX(offset.x)
                    onValueChangeFinished?.invoke()
                }
            }
            .pointerInput(minVal, maxVal) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        updateFromX(offset.x)
                    },
                    onDragEnd = {
                        isDragging = false
                        onValueChangeFinished?.invoke()
                    },
                    onDragCancel = {
                        isDragging = false
                        onValueChangeFinished?.invoke()
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        updateFromX(change.position.x)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(36.dp)) {
            val trackHeight = 10.dp.toPx()
            val gapPx = 5.dp.toPx()
            val thumbWPx = thumbWidth.toPx()
            val thumbHPx = thumbHeight.toPx()
            val cy = size.height / 2f
            val thumbCenterX = (fraction * size.width).coerceIn(thumbWPx / 2f, size.width - thumbWPx / 2f)

            // Active track
            val activeEnd = (thumbCenterX - thumbWPx / 2f - gapPx).coerceAtLeast(0f)
            if (activeEnd > 2f) {
                drawRoundRect(
                    color = activeTrackColor,
                    topLeft = Offset(0f, cy - trackHeight / 2f),
                    size = Size(activeEnd, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                )
            }

            // Inactive track
            val inactiveStart = (thumbCenterX + thumbWPx / 2f + gapPx).coerceAtMost(size.width)
            if (size.width - inactiveStart > 2f) {
                drawRoundRect(
                    color = inactiveTrackColor,
                    topLeft = Offset(inactiveStart, cy - trackHeight / 2f),
                    size = Size(size.width - inactiveStart, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                )
                // Stop indicator dot
                drawCircle(
                    color = activeTrackColor.copy(alpha = 0.55f),
                    radius = 2.dp.toPx(),
                    center = Offset(size.width - trackHeight / 2f, cy)
                )
            }

            // Step tick dots (for discrete sliders like Sleep Timer)
            if (steps > 0) {
                val segments = steps + 1
                val dotRadius = 2.dp.toPx()
                val usableWidth = (size.width - trackHeight).coerceAtLeast(1f)
                for (i in 0..segments) {
                    val dotX = trackHeight / 2f + (i.toFloat() / segments) * usableWidth
                    if (dotX < activeEnd - dotRadius) {
                        drawCircle(
                            color = activeTickColor,
                            radius = dotRadius,
                            center = Offset(dotX, cy)
                        )
                    } else if (dotX > inactiveStart + dotRadius) {
                        drawCircle(
                            color = activeTrackColor.copy(alpha = 0.55f),
                            radius = dotRadius,
                            center = Offset(dotX, cy)
                        )
                    }
                }
            }

            // Detached vertical pill thumb
            drawRoundRect(
                color = thumbColor,
                topLeft = Offset(thumbCenterX - thumbWPx / 2f, cy - thumbHPx / 2f),
                size = Size(thumbWPx, thumbHPx),
                cornerRadius = CornerRadius(thumbWPx / 2f, thumbWPx / 2f)
            )
        }
    }
}

/**
 * Material 3 Expressive Split Button combining a primary action pill with a connected
 * shape-morphing menu trigger.
 */
@Composable
fun FilesSplitButton(
    text: String,
    onPrimaryClick: () -> Unit,
    menuExpanded: Boolean,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val trailingCorner by animateDpAsState(
        targetValue = if (menuExpanded) 22.dp else 10.dp,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "splitCorner"
    )
    val chevronRot by animateFloatAsState(
        targetValue = if (menuExpanded) 180f else 0f,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "splitRot"
    )

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .height(44.dp)
                .clip(RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp, topEnd = 8.dp, bottomEnd = 8.dp))
                .background(colors.accent)
                .clickable(role = Role.Button, onClick = onPrimaryClick)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.accentInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 8.dp,
                        bottomStart = 8.dp,
                        topEnd = trailingCorner,
                        bottomEnd = trailingCorner
                    )
                )
                .background(colors.accent)
                .clickable(role = Role.Button, onClick = onMenuClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = colors.accentInk,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = chevronRot }
            )
        }
    }
}

/**
 * Material 3 Expressive Button Group container with connected spacing.
 */
@Composable
fun FilesButtonGroup(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/**
 * Material 3 Expressive confirmation dialog with 28dp rounded container and pill action buttons.
 */
@Composable
fun FilesExpressiveConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String,
    onDismissAction: () -> Unit,
    onDismissRequest: () -> Unit,
    isDestructiveDismiss: Boolean = false
) {
    val colors = FilesTheme.colors
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .m3Card(
                    shape = FilesShapes.StorageCard,
                    elevation = 16.dp,
                    containerColor = colors.surface,
                    borderColor = colors.line
                )
                .padding(22.dp)
        ) {
            Text(
                text = title,
                style = FilesTypography.emphasized.titleLarge,
                color = colors.ink
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = message,
                style = FilesTypography.bodyMedium,
                color = colors.mute
            )
            Spacer(Modifier.height(20.dp))
            FilesPillButton(
                text = confirmLabel,
                onClick = onConfirm,
                style = PillButtonStyle.ACCENT
            )
            Spacer(Modifier.height(8.dp))
            FilesPillButton(
                text = dismissLabel,
                onClick = onDismissAction,
                style = if (isDestructiveDismiss) PillButtonStyle.DANGER else PillButtonStyle.GHOST
            )
        }
    }
}

/**
 * Material 3 Expressive floating selection toolbar with vibrant tonal container fill,
 * 24dp rounded toolbar silhouette, and accent-tinted border.
 */
/**
 * Material 3 Expressive floating selection toolbar using FilesTheme.colors surface/line
 * tokens with 64dp pill silhouette and squircle action chips inside.
 */
@Composable
fun FilesFloatingSelectionToolbar(
    modifier: Modifier = Modifier,
    onDelete: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit
) {
    val colors = FilesTheme.colors
    val baseSurface = if (colors.isDark) colors.track else colors.surface
    val containerBg = lerp(baseSurface, colors.accent, 0.22f)
    val shape = FilesShapes.Pill
    Row(
        modifier = modifier.wrapContentWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .wrapContentWidth()
                .height(60.dp)
                .shadow(
                    elevation = 12.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.18f),
                    spotColor = Color.Black.copy(alpha = 0.26f)
                )
                .clip(shape)
                .background(containerBg)
                .border(1.dp, colors.accent.copy(alpha = 0.25f), shape)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            content = content
        )

        if (onDelete != null) {
            val delInteraction = remember { MutableInteractionSource() }
            val delPressed by delInteraction.collectIsPressedAsState()
            val delCorner by animateDpAsState(
                targetValue = if (delPressed) 16.dp else 28.dp,
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "selDeleteCorner"
            )
            val delScale by animateFloatAsState(
                targetValue = if (delPressed) 0.92f else 1f,
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "selDeleteScale"
            )
            val delShape = RoundedCornerShape(delCorner)
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .graphicsLayer {
                        scaleX = delScale
                        scaleY = delScale
                    }
                    .shadow(
                        elevation = 12.dp,
                        shape = delShape,
                        ambientColor = Color.Black.copy(alpha = 0.18f),
                        spotColor = Color.Black.copy(alpha = 0.26f)
                    )
                    .clip(delShape)
                    .background(colors.accent)
                    .clickable(
                        interactionSource = delInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onDelete
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = FilesIcons.Trash,
                    contentDescription = "Delete",
                    tint = colors.accentInk,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

/**
 * Material 3 Expressive floating toolbar connected pill action matching the top-right
 * Sort/Grid/3-dots pill (`26.dp` outer ends, `6.dp` inner edges, `fastSpatialSpec()` press).
 */
@Composable
fun FilesFloatingSelectionAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false,
    position: TopBarActionPosition = TopBarActionPosition.SINGLE
) {
    val colors = FilesTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "selActScale"
    )
    val baseSurface = if (colors.isDark) colors.track else colors.surface
    val containerBg = lerp(baseSurface, colors.accent, 0.22f)
    val restBg = if (colors.isDark) {
        lerp(containerBg, colors.bg, 0.42f)
    } else {
        lerp(containerBg, colors.accent, 0.14f)
    }
    val shape = when (position) {
        TopBarActionPosition.SINGLE -> FilesShapes.Pill
        TopBarActionPosition.FIRST -> RoundedCornerShape(
            topStart = 26.dp,
            bottomStart = 26.dp,
            topEnd = 6.dp,
            bottomEnd = 6.dp
        )
        TopBarActionPosition.MIDDLE -> RoundedCornerShape(6.dp)
        TopBarActionPosition.LAST -> RoundedCornerShape(
            topStart = 6.dp,
            bottomStart = 6.dp,
            topEnd = 26.dp,
            bottomEnd = 26.dp
        )
    }
    Column(
        modifier = modifier
            .widthIn(min = 64.dp)
            .height(52.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(restBg)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            style = FilesTypography.emphasized.labelSmall.copy(fontSize = 10.5.sp),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

