package com.example.files.core.designsystem

import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Material 3 Expressive motion physics scheme using official ExpressiveMotionTokens
 * (spatial specs allow subtle overshoot/bounce; effects specs settle without overshoot).
 */
object FilesMotionScheme {
    fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 0.6f, stiffness = 800f)

    fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 0.8f, stiffness = 380f)

    fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 0.8f, stiffness = 200f)

    fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 1.0f, stiffness = 3800f)

    fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 1.0f, stiffness = 1600f)

    fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 1.0f, stiffness = 800f)
}

val LocalFilesMotionScheme = staticCompositionLocalOf { FilesMotionScheme }

object FilesMotion {
    /** Exact prototype cubic-bezier(.2, .8, .2, 1) */
    val PrototypeEasing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    val StandardEasing = CubicBezierEasing(0.4f, 0.0f, 0.2f, 1f)

    fun <T> heroSpec(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(0) else FilesMotionScheme.slowSpatialSpec()

    fun <T> fhInSpec(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(0) else FilesMotionScheme.defaultSpatialSpec()

    fun <T> searchBarSpec(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(0) else FilesMotionScheme.fastSpatialSpec()

    fun <T> stickyBarSpec(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(0) else FilesMotionScheme.fastEffectsSpec()

    fun <T> snappySpring() = FilesMotionScheme.fastSpatialSpec<T>()

    fun <T> bouncyCheckSpring() = spring<T>(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium
    )
}

/**
 * Shared animation specs — iOS-style spring physics ported 1:1 from GorillaGallery.
 */
object SpringSpecs {
    /** Snappy press feedback for buttons / scale. */
    val Press: SpringSpec<Float> = spring(dampingRatio = 0.7f, stiffness = 400f)

    /** Standard UI element settle (alpha, small offsets). */
    val Standard: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 380f)

    /** Chip / tab / nav selection. */
    val Bouncy: SpringSpec<Float> = spring(dampingRatio = 0.5f, stiffness = 300f)

    /** Sheet / large surface motion. */
    val Sheet: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 380f)

    /** Gentle continuous values like blur radius. */
    val Smooth: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 380f)

    /** Slide / placement offsets (action bars, animateItem). */
    val OffsetSpring: FiniteAnimationSpec<IntOffset> =
        spring(dampingRatio = 0.82f, stiffness = 380f, visibilityThreshold = IntOffset.VisibilityThreshold)

    /** Bouncy placement offsets (grid changes). */
    val BouncyOffsetSpring: FiniteAnimationSpec<IntOffset> =
        spring(dampingRatio = 0.5f, stiffness = 300f, visibilityThreshold = IntOffset.VisibilityThreshold)

    /** Dimension animations. */
    val DpSpring: SpringSpec<Dp> =
        spring(dampingRatio = 0.82f, stiffness = 380f, visibilityThreshold = Dp.VisibilityThreshold)

    /** Color crossfades — high damping so palette changes settle without an ugly overshoot. */
    val ColorSpring: SpringSpec<Color> = spring(dampingRatio = 0.9f, stiffness = 200f)
}

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        }.getOrDefault(1f)
        scale == 0f
    }
}

/**
 * Glass surface matching `.glass` in `files-home.html`:
 * `backdrop-filter: blur(22px) saturate(1.6); -webkit-backdrop-filter: blur(22px) saturate(1.6);`
 * `box-shadow: 0 8px 30px rgba(0,0,0,.18); border: 1px solid var(--line);`
 *
 * Implemented with multi-stop frosted specular gradient, high-elevation ambient + spot drop shadow,
 * and top-lit specular highlight border so content sliding underneath is diffused with authentic glassmorphism.
 */
@Composable
fun Modifier.glassPill(
    shape: Shape = FilesShapes.Pill,
    elevation: Dp = 16.dp,
    borderColor: Color = Color.Unspecified,
    containerColor: Color = Color.Unspecified
): Modifier {
    val colors = FilesTheme.colors
    val effectiveBorder = if (borderColor != Color.Unspecified) borderColor else colors.line.copy(alpha = 0.55f)
    val effectiveContainer = if (containerColor != Color.Unspecified) containerColor else colors.glass

    val frostedGradient = Brush.verticalGradient(
        colors = listOf(
            effectiveContainer.copy(alpha = 0.94f),
            effectiveContainer.copy(alpha = 0.82f),
            effectiveContainer.copy(alpha = 0.88f)
        )
    )

    val specularBorder = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.55f),
            effectiveBorder,
            effectiveBorder.copy(alpha = 0.35f)
        )
    )

    return this
        .shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = 0.16f),
            spotColor = Color.Black.copy(alpha = 0.22f)
        )
        .clip(shape)
        .background(frostedGradient, shape)
        .border(1.dp, specularBorder, shape)
}

/**
 * Material 3 elevated card surface styling with subtle elevation shadow,
 * smooth rounded shape, and soft outline replacing flat 0dp borders.
 */
@Composable
fun Modifier.m3Card(
    shape: Shape = FilesShapes.LocationCard,
    elevation: Dp = 3.5.dp,
    containerColor: Color = FilesTheme.colors.surface,
    borderColor: Color = Color.Transparent
): Modifier = this
    .shadow(
        elevation = elevation,
        shape = shape,
        ambientColor = Color.Black.copy(alpha = 0.14f),
        spotColor = Color.Black.copy(alpha = 0.22f)
    )
    .clip(shape)
    .background(containerColor, shape)
    .then(
        if (borderColor != Color.Transparent) Modifier.border(1.dp, borderColor, shape) else Modifier
    )

class HapticsHelper(private val view: android.view.View) {
    fun selectionTick() {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(constant)
    }

    fun longPressStart() {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    fun confirmDestructive() {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(constant)
    }
}

@Composable
fun rememberHaptics(): HapticsHelper {
    val view = LocalView.current
    return remember(view) { HapticsHelper(view) }
}

/**
 * Micro-animation touch-down scale effect ported from GorillaGallery.
 * Uses pointer-level touch interceptors with bouncy spring physics
 * (dampingRatio = 0.68, stiffness = 400), guaranteeing immediate tactile bounce
 * on every touched button, card, row, and tile across the entire app.
 */
@Composable
fun Modifier.pressScale(
    scale: Float = 0.94f,
    enabled: Boolean = true,
    targetScale: Float = scale
): Modifier {
    val finalScale = if (targetScale != 0.94f) targetScale else scale
    var isPressed by remember { mutableStateOf(false) }
    val animatedScale by animateFloatAsState(
        targetValue = if (isPressed && enabled) finalScale else 1f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 400f),
        label = "pressScale"
    )
    return this
        .graphicsLayer {
            scaleX = animatedScale
            scaleY = animatedScale
        }
        .pointerInput(enabled) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                if (enabled) isPressed = true
                waitForUpOrCancellation()
                isPressed = false
            }
        }
}

fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.94f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    var holdPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isPressed) {
        if (isPressed) {
            holdPressed = true
        } else if (holdPressed) {
            kotlinx.coroutines.delay(110)
            holdPressed = false
        }
    }
    val scale by animateFloatAsState(
        targetValue = if (isPressed || holdPressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 400f),
        label = "pressScale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Smooth 150ms LinearOutSlowInEasing press-scale matching GorillaMusic's Now Playing controls.
 */
fun Modifier.playerPressClickable(
    pressedScale: Float = 0.94f,
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = tween(durationMillis = 150, easing = LinearOutSlowInEasing),
        label = "playerPressScale",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = androidx.compose.ui.semantics.Role.Button,
            onClick = onClick,
        )
}

/**
 * 0ms instant touch-scale interaction matching GorillaMusic 1:1.
 * Reacts on pointer touch-down with bouncy spring and haptic feedback.
 */
fun Modifier.instantClickable(
    pressedScale: Float = 0.90f,
    enabled: Boolean = true,
    minHoldMs: Long = 60L,
    onClick: () -> Unit,
): Modifier = composed {
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessHigh,
        ),
        label = "instantClickableScale",
    )
    val haptics = rememberHaptics()

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .pointerInput(enabled, onClick) {
            if (!enabled) return@pointerInput
            detectTapGestures(
                onPress = {
                    isPressed = true
                    val startTime = System.currentTimeMillis()
                    try {
                        awaitRelease()
                    } finally {
                        val elapsed = System.currentTimeMillis() - startTime
                        if (elapsed < minHoldMs) {
                            delay(minHoldMs - elapsed)
                        }
                        isPressed = false
                    }
                },
                onTap = {
                    haptics.selectionTick()
                    onClick()
                },
            )
        }
}

/**
 * System-wide Material 3 segmented list card container for items in a list.
 * Gives top item rounded top corners, bottom item rounded bottom corners,
 * and single item all rounded corners, with M3 ambient + spot elevation.
 */
@Composable
fun Modifier.m3ListCardItem(
    index: Int,
    totalCount: Int,
    elevation: Dp = 2.dp,
    containerColor: Color = if (FilesTheme.colors.isDark) FilesTheme.colors.track else FilesTheme.colors.surface,
    borderColor: Color = Color.Transparent,
    cornerRadius: Dp = 24.dp,
    innerCornerRadius: Dp = 6.dp
): Modifier {
    val shape = when {
        totalCount <= 1 -> androidx.compose.foundation.shape.RoundedCornerShape(cornerRadius)
        index == 0 -> androidx.compose.foundation.shape.RoundedCornerShape(
            topStart = cornerRadius,
            topEnd = cornerRadius,
            bottomStart = innerCornerRadius,
            bottomEnd = innerCornerRadius
        )
        index == totalCount - 1 -> androidx.compose.foundation.shape.RoundedCornerShape(
            topStart = innerCornerRadius,
            topEnd = innerCornerRadius,
            bottomStart = cornerRadius,
            bottomEnd = cornerRadius
        )
        else -> androidx.compose.foundation.shape.RoundedCornerShape(innerCornerRadius)
    }
    return this
        .padding(bottom = if (index < totalCount - 1) 2.5.dp else 0.dp)
        .m3Card(
            shape = shape,
            elevation = elevation,
            containerColor = containerColor,
            borderColor = borderColor
        )
}

/**
 * Global bouncy spring indication replacing the Android sparkle ripple effect.
 * Smoothly scales elements down to 0.94 on press with Gorilla spring physics
 * (dampingRatio = 0.68, stiffness = 400) and releases with tactile bouncy overshoot.
 */
object BouncySpringIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode {
        return BouncySpringIndicationNode(interactionSource)
    }

    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = 31
}

private class BouncySpringIndicationNode(
    private val interactionSource: InteractionSource
) : Modifier.Node(), LayoutModifierNode {
    private val scaleAnimatable = Animatable(1f)

    override fun onAttach() {
        coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        scaleAnimatable.animateTo(
                            targetValue = 0.94f,
                            animationSpec = spring(dampingRatio = 0.68f, stiffness = 400f)
                        )
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        scaleAnimatable.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.68f, stiffness = 400f)
                        )
                    }
                }
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scaleAnimatable.value
                scaleX = s
                scaleY = s
            }
        }
    }
}
