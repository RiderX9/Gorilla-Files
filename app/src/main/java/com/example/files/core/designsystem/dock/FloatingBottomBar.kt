package com.example.files.core.designsystem.dock

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.dock.animation.DampedDragAnimation
import com.example.files.core.designsystem.dock.animation.InteractiveHighlight
import com.example.files.core.designsystem.pressScale
import com.example.files.core.designsystem.rememberHaptics
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

val LocalFloatingBottomBarTabScale = staticCompositionLocalOf { { 1f } }
val LocalLiquidGlassBackdrop = staticCompositionLocalOf<Backdrop?> { null }
val LocalLiquidGlassContentBackdrop = staticCompositionLocalOf<Backdrop?> { null }

@Composable
fun RowScope.FloatingBottomBarItem(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val scale = LocalFloatingBottomBarTabScale.current
    Column(
        modifier
            .clickable(
                interactionSource = null,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .fillMaxHeight()
            .weight(1f)
            .graphicsLayer {
                val s = scale()
                scaleX = s
                scaleY = s
            },
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content
    )
}

@Composable
fun FloatingBottomBar(
    selectedIndex: Int,
    onSelected: (index: Int) -> Unit,
    tabsCount: Int,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    isBlurEnabled: Boolean = true,
    showHighlight: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val effectiveBackdrop = backdrop ?: LocalLiquidGlassContentBackdrop.current ?: rememberLayerBackdrop()
    val colors = FilesTheme.colors
    val isInLightTheme = !colors.isDark
    val accentColor = colors.accent
    val tabsBackdrop = rememberLayerBackdrop()
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val animationScope = rememberCoroutineScope()

    val blurScale = 0.625f
    val surfaceOpacity = 0.4f
    val containerColor = if (isBlurEnabled) {
        colors.surface.copy(alpha = surfaceOpacity)
    } else {
        colors.surface
    }

    var tabWidthPx by remember { mutableFloatStateOf(0f) }
    var totalWidthPx by remember { mutableFloatStateOf(0f) }

    val offsetAnimation = remember { Animatable(0f) }
    val panelOffset by remember(density) {
        derivedStateOf {
            if (totalWidthPx == 0f) 0f else {
                val fraction = (offsetAnimation.value / totalWidthPx).fastCoerceIn(-1f, 1f)
                with(density) {
                    4f.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction))
                }
            }
        }
    }

    var currentIndex by remember { mutableIntStateOf(selectedIndex) }
    val highlightAlphaState by animateFloatAsState(
        targetValue = if (showHighlight) 1f else 0f,
        label = "highlightAlpha"
    )
    val currentOnSelected by rememberUpdatedState(onSelected)

    class DampedDragAnimationHolder {
        var instance: DampedDragAnimation? = null
    }

    val holder = remember { DampedDragAnimationHolder() }

    val dampedDragAnimation = remember(animationScope, tabsCount, density, isLtr) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = selectedIndex.toFloat(),
            valueRange = 0f..(tabsCount - 1).coerceAtLeast(0).toFloat(),
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 78f / 56f,
            canDrag = { offset ->
                val anim = holder.instance ?: return@DampedDragAnimation true
                if (tabWidthPx == 0f) return@DampedDragAnimation false

                val currentValue = anim.value
                val indicatorX = currentValue * tabWidthPx
                val padding = with(density) { 4.dp.toPx() }
                val globalTouchX = if (isLtr) {
                    val touchX = indicatorX + offset.x
                    padding + touchX
                } else {
                    totalWidthPx - padding - tabWidthPx - indicatorX + offset.x
                }
                globalTouchX in 0f..totalWidthPx
            },
            onDragStarted = {},
            onDragStopped = {
                val targetIndex = targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                currentOnSelected(targetIndex)
                currentIndex = targetIndex
                animateToValue(targetIndex.toFloat())
                animationScope.launch {
                    offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                }
            },
            onDrag = { _, dragAmount ->
                if (tabWidthPx > 0) {
                    updateValue(
                        (targetValue + dragAmount.x / tabWidthPx * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, (tabsCount - 1).coerceAtLeast(0).toFloat())
                    )
                    animationScope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                    }
                }
            }
        ).also { holder.instance = it }
    }

    LaunchedEffect(selectedIndex) {
        currentIndex = selectedIndex
    }

    LaunchedEffect(dampedDragAnimation) {
        snapshotFlow { currentIndex }.drop(1).collectLatest { index ->
            dampedDragAnimation.animateToValue(index.toFloat())
        }
    }

    val interactiveHighlight = remember(animationScope, tabWidthPx) {
        InteractiveHighlight(
            animationScope = animationScope,
            position = { size, _ ->
                Offset(
                    if (isLtr) (dampedDragAnimation.value + 0.5f) * tabWidthPx + panelOffset
                    else size.width - (dampedDragAnimation.value + 0.5f) * tabWidthPx + panelOffset,
                    size.height / 2f
                )
            }
        )
    }

    Box(
        modifier = modifier.width(IntrinsicSize.Min),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            Modifier
                .onGloballyPositioned { coords ->
                    totalWidthPx = coords.size.width.toFloat()
                    val contentWidthPx = totalWidthPx - with(density) { 8.dp.toPx() }
                    tabWidthPx = if (tabsCount > 0) contentWidthPx / tabsCount else 0f
                }
                .graphicsLayer { translationX = panelOffset }
                .drawBackdrop(
                    backdrop = effectiveBackdrop,
                    shape = { CircleShape },
                    effects = {
                        if (isBlurEnabled) {
                            vibrancy()
                            blur(8f.dp.toPx() * blurScale)
                            lens(24f.dp.toPx(), 24f.dp.toPx(), depthEffect = true, chromaticAberration = true)
                        }
                    },
                    highlight = {
                        Highlight.Default.copy(alpha = if (isBlurEnabled) 1f else 0f)
                    },
                    shadow = { null },
                    layerBlock = {
                        if (isBlurEnabled) {
                            val progress = dampedDragAnimation.pressProgress
                            val scale = lerp(1f, 1f + 16f.dp.toPx() / size.width, progress)
                            scaleX = scale
                            scaleY = scale
                        }
                    },
                    onDrawSurface = {
                        drawRect(containerColor)
                        if (accentColor != Color.Unspecified) {
                            val tintAlpha = if (isInLightTheme) 0.034f else 0.052f
                            drawRect(accentColor.copy(alpha = tintAlpha), blendMode = BlendMode.Hue)
                        }
                    }
                )
                .then(if (isBlurEnabled) interactiveHighlight.modifier else Modifier)
                .height(64.dp)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )

        CompositionLocalProvider(
            LocalFloatingBottomBarTabScale provides {
                if (isBlurEnabled) lerp(1f, 1.2f, dampedDragAnimation.pressProgress)
                else 1f
            }
        ) {
            Row(
                Modifier
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .layerBackdrop(tabsBackdrop)
                    .graphicsLayer { translationX = panelOffset }
                    .drawBackdrop(
                        backdrop = effectiveBackdrop,
                        shape = { CircleShape },
                        effects = {
                            if (isBlurEnabled) {
                                val progress = dampedDragAnimation.pressProgress
                                vibrancy()
                                blur(8f.dp.toPx())
                                lens(24f.dp.toPx() * progress, 24f.dp.toPx() * progress, depthEffect = true, chromaticAberration = true)
                            }
                        },
                        highlight = {
                            Highlight.Default.copy(alpha = if (isBlurEnabled) dampedDragAnimation.pressProgress else 0f)
                        },
                        onDrawSurface = {
                            drawRect(containerColor)
                            if (accentColor != Color.Unspecified) {
                                val tintAlpha = if (isInLightTheme) 0.034f else 0.052f
                                drawRect(accentColor.copy(alpha = tintAlpha), blendMode = BlendMode.Hue)
                            }
                        }
                    )
                    .then(if (isBlurEnabled) interactiveHighlight.modifier else Modifier)
                    .height(56.dp)
                    .padding(horizontal = 4.dp)
                    .graphicsLayer(colorFilter = ColorFilter.tint(accentColor)),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }

        if (tabWidthPx > 0f) {
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .alpha(highlightAlphaState)
                    .graphicsLayer {
                        val contentWidth = totalWidthPx - with(density) { 8.dp.toPx() }
                        val singleTabWidth = if (tabsCount > 0) contentWidth / tabsCount else 0f

                        val progressOffset = dampedDragAnimation.value * singleTabWidth

                        translationX = if (isLtr) {
                            progressOffset + panelOffset
                        } else {
                            -progressOffset + panelOffset
                        }
                    }
                    .then(if (isBlurEnabled && showHighlight) interactiveHighlight.gestureModifier else Modifier)
                    .then(if (showHighlight) dampedDragAnimation.modifier else Modifier)
                    .drawBackdrop(
                        backdrop = rememberCombinedBackdrop(effectiveBackdrop, tabsBackdrop),
                        shape = { CircleShape },
                        effects = {
                            if (isBlurEnabled) {
                                val progress = dampedDragAnimation.pressProgress
                                lens(10f.dp.toPx() * progress, 14f.dp.toPx() * progress, true)
                            }
                        },
                        highlight = {
                            Highlight.Default.copy(alpha = if (isBlurEnabled) dampedDragAnimation.pressProgress else 0f)
                        },
                        shadow = { Shadow(alpha = if (isBlurEnabled) dampedDragAnimation.pressProgress else 0f) },
                        innerShadow = {
                            InnerShadow(
                                radius = 8f.dp * dampedDragAnimation.pressProgress,
                                alpha = if (isBlurEnabled) dampedDragAnimation.pressProgress else 0f
                            )
                        },
                        layerBlock = {
                            if (isBlurEnabled) {
                                scaleX = dampedDragAnimation.scaleX
                                scaleY = dampedDragAnimation.scaleY
                                val velocity = dampedDragAnimation.velocity / 10f
                                scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                                scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                            }
                        },
                        onDrawSurface = {
                            val progress = if (isBlurEnabled) dampedDragAnimation.pressProgress else 0f
                            drawRect(
                                color = if (isInLightTheme) {
                                    Color.Black.copy(0.1f)
                                } else {
                                    Color.White.copy(0.1f)
                                },
                                alpha = 1f - progress
                            )
                            drawRect(
                                Color.Black.copy(alpha = 0.03f * progress)
                            )
                        }
                    )
                    .height(56.dp)
                    .width(with(density) { ((totalWidthPx - 8.dp.toPx()) / tabsCount.coerceAtLeast(1)).toDp() })
            )
        }
    }
}

/**
 * Real Liquid Glass backdrop modifier ported 1:1 from GorillaGallery.
 * Renders live blur, lens refraction, chromatic aberration, vibrancy, and specular highlights
 * using the Kyant backdrop engine. Dynamically themed by FilesTheme.
 */
@Composable
fun Modifier.kernelSuGlassBackdrop(
    shape: Shape = CircleShape,
    backdrop: Backdrop? = LocalLiquidGlassContentBackdrop.current ?: LocalLiquidGlassBackdrop.current,
    isBlurEnabled: Boolean = true,
    enableLens: Boolean = true,
    tint: Color = FilesTheme.colors.accent,
    surfaceAlphaOverride: Float? = null
): Modifier {
    val colors = FilesTheme.colors
    val isInLightTheme = !colors.isDark
    val blurScale = 0.625f
    val surfaceOpacity = surfaceAlphaOverride ?: 0.4f
    val containerColor = if (isBlurEnabled) {
        colors.surface.copy(alpha = surfaceOpacity)
    } else {
        colors.surface
    }
    val tintAlpha = if (isInLightTheme) 0.034f else 0.052f

    if (backdrop == null) {
        return this
            .background(containerColor, shape)
            .background(tint.copy(alpha = tintAlpha), shape)
    }

    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            if (isBlurEnabled) {
                vibrancy()
                blur(8f.dp.toPx() * blurScale)
                if (enableLens) {
                    lens(24f.dp.toPx(), 24f.dp.toPx(), depthEffect = true, chromaticAberration = true)
                }
            }
        },
        highlight = {
            Highlight.Default.copy(alpha = if (isBlurEnabled) 1f else 0f)
        },
        shadow = { null },
        onDrawSurface = {
            drawRect(containerColor)
            if (tint != Color.Unspecified) {
                drawRect(tint.copy(alpha = tintAlpha), blendMode = BlendMode.Hue)
            }
        }
    )
}

/**
 * Material 3 Expressive floating pill surface with subtle backdrop blur,
 * elevated surface fill, and clean hairline border (no liquid-glass lens/refraction).
 */
@Composable
fun Modifier.m3ExpressivePillBackdrop(
    shape: Shape = CircleShape,
    backdrop: Backdrop? = LocalLiquidGlassContentBackdrop.current,
    elevation: Dp = 8.dp
): Modifier {
    val colors = FilesTheme.colors
    val surfaceColor = colors.surface.copy(alpha = if (backdrop != null) 0.86f else 0.96f)
    val borderColor = colors.line.copy(alpha = if (colors.isDark) 0.75f else 0.55f)
    val base = this
        .shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = if (colors.isDark) 0.35f else 0.14f),
            spotColor = Color.Black.copy(alpha = if (colors.isDark) 0.45f else 0.20f)
        )
        .clip(shape)
    val blurred = if (backdrop != null) {
        base.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                blur(10f.dp.toPx())
            },
            highlight = { Highlight.Default.copy(alpha = 0f) },
            shadow = { null },
            onDrawSurface = {
                drawRect(surfaceColor)
            }
        )
    } else {
        base.background(surfaceColor, shape)
    }
    return blurred.border(1.dp, borderColor, shape)
}

/**
 * Circular liquid-glass action pill matching GorillaGallery's GlassIconPill / TimelineCirclePill.
 * Shares the identical 64dp size, 24dp icon size, specular highlight border, and backdrop refraction.
 */
@Composable
fun GlassIconPill(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    iconSize: Dp = 24.dp,
    tint: Color = Color.Unspecified,
    isSelected: Boolean = false,
    backdrop: Backdrop? = null,
    surfaceAlphaOverride: Float? = null,
) {
    val colors = FilesTheme.colors
    val isDark = colors.isDark
    val shape = CircleShape
    val haptics = rememberHaptics()
    val effectiveTint = if (tint != Color.Unspecified) tint else (if (isSelected) colors.accent else colors.ink)
    val effectiveBackdrop = backdrop ?: LocalLiquidGlassContentBackdrop.current ?: LocalLiquidGlassBackdrop.current

    val outlineBrush = Brush.linearGradient(
        colors = if (isDark) {
            listOf(Color.White.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.20f))
        } else {
            listOf(Color.White.copy(alpha = 0.90f), Color.Black.copy(alpha = 0.16f))
        }
    )
    val indicatorColor = if (isDark) {
        colors.accent.copy(alpha = 0.20f)
    } else {
        colors.accent.copy(alpha = 0.14f)
    }

    Box(
        modifier = modifier
            .pressScale(scale = 0.88f)
            .kernelSuGlassBackdrop(
                shape = shape,
                backdrop = effectiveBackdrop,
                tint = colors.accent,
                surfaceAlphaOverride = surfaceAlphaOverride
            )
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(shape)
                .then(if (isSelected) Modifier.background(indicatorColor) else Modifier)
                .border(1.dp, outlineBrush, shape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClick = {
                        haptics.selectionTick()
                        onClick()
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = effectiveTint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}
