package com.example.files.core.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.files.R
import com.example.files.core.designsystem.*

enum class PillButtonStyle { ACCENT, DANGER, GHOST }

@Composable
fun FilesPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PillButtonStyle = PillButtonStyle.ACCENT,
    enabled: Boolean = true
) {
    val colors = FilesTheme.colors
    val bgColor = when (style) {
        PillButtonStyle.ACCENT -> colors.accent
        PillButtonStyle.DANGER -> colors.danger
        PillButtonStyle.GHOST -> colors.track
    }
    val contentColor = when (style) {
        PillButtonStyle.ACCENT -> colors.accentInk
        PillButtonStyle.DANGER -> Color.White
        PillButtonStyle.GHOST -> colors.ink
    }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 400f),
        label = "btnScale"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .alpha(if (enabled) 1f else 0.4f)
            .clip(FilesShapes.Pill)
            .background(bgColor)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = FilesTypography.titleMedium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun FilesSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = FilesTheme.colors
    val uncheckedTrack = if (colors.isDark) colors.surface else colors.track
    val trackColor by animateColorAsState(
        targetValue = if (checked) colors.accent else uncheckedTrack,
        animationSpec = tween(200),
        label = "switchTrack"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = FilesMotion.snappySpring(),
        label = "switchThumb"
    )

    val clickableMod = if (onCheckedChange != null && enabled) {
        Modifier.clickable(
            role = Role.Switch,
            onClick = { onCheckedChange(!checked) }
        )
    } else Modifier

    Box(
        modifier = modifier
            .width(50.dp)
            .height(30.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(FilesShapes.Pill)
            .background(trackColor)
            .then(
                if (!checked) Modifier.border(1.dp, colors.mute.copy(alpha = 0.35f), FilesShapes.Pill)
                else Modifier
            )
            .then(clickableMod)
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(24.dp)
                .shadow(2.dp, FilesShapes.Pill)
                .background(Color.White, FilesShapes.Pill)
        )
    }
}

@Composable
fun CircularCheckbox(
    checked: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val bg by animateColorAsState(
        targetValue = if (checked) colors.accent else Color.Transparent,
        animationSpec = tween(160),
        label = "cbBg"
    )
    val border by animateColorAsState(
        targetValue = if (checked) colors.accent else colors.mute,
        animationSpec = tween(160),
        label = "cbBorder"
    )
    Box(
        modifier = modifier
            .size(26.dp)
            .clip(FilesShapes.Pill)
            .background(bg)
            .border(2.dp, border, FilesShapes.Pill),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                imageVector = FilesIcons.Check,
                contentDescription = null,
                tint = colors.accentInk,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
fun FilesPromptField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    height: Dp = 52.dp,
    focusRequester: FocusRequester? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    val colors = FilesTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = if (focused) colors.accent else colors.line,
        animationSpec = tween(160),
        label = "fieldBorder"
    )

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        textStyle = FilesTypography.titleMedium.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.accent),
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clip(FilesShapes.PromptField)
            .background(colors.track)
            .border(1.dp, borderColor, FilesShapes.PromptField)
            .padding(horizontal = 16.dp, vertical = if (singleLine) 0.dp else 14.dp),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart
            ) {
                if (value.text.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = FilesTypography.titleMedium,
                        color = colors.mute
                    )
                }
                innerTextField()
            }
        }
    )
}

/**
 * Shared sticky header bar matching `.fbar` + `.fhero` + `.fact` in `files-home.html`.
 */
@Composable
fun StickyScreenTopBar(
    title: String,
    subtitle: String?,
    heroTintColor: Color,
    isScrolled: Boolean,
    isSelectionMode: Boolean = false,
    heroKey: String = title,
    wrapActionsInPill: Boolean = true,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    actionsContent: @Composable RowScope.() -> Unit
) {
    val colors = FilesTheme.colors
    val reducedMotion = rememberReducedMotion()

    val barBg = Color.Transparent
    val borderBottom = Color.Transparent

    val enterProgress = remember(heroKey) { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(heroKey, reducedMotion) {
        if (!reducedMotion) {
            enterProgress.snapTo(0f)
            enterProgress.animateTo(
                1f,
                spring(dampingRatio = 0.72f, stiffness = 320f)
            )
        } else {
            enterProgress.snapTo(1f)
        }
    }

    val heroStartColor = if (isSelectionMode) {
        lerp(colors.surface, colors.accent, 0.16f)
    } else {
        colors.surface
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(barBg)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left `.fhero` pill (48dp height, 38dp inner round back button)
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(end = 10.dp)
                    .height(48.dp)
                    .pressScale(0.92f)
                    .clickable(
                        role = Role.Button,
                        onClick = onBackClick
                    )
                    .graphicsLayer {
                        val p = enterProgress.value
                        alpha = p.coerceIn(0f, 1f)
                        val s = 0.86f + 0.14f * p
                        scaleX = s
                        scaleY = s
                        translationX = (1f - p) * (-36.dp.toPx())
                    }
                    .shadow(
                        elevation = 4.dp,
                        shape = FilesShapes.Pill,
                        ambientColor = Color.Black.copy(alpha = 0.12f),
                        spotColor = Color.Black.copy(alpha = 0.18f)
                    )
                    .clip(FilesShapes.Pill)
                    .background(
                        Brush.horizontalGradient(
                            0.0f to heroStartColor,
                            0.85f to colors.surface
                        )
                    )
                    .border(1.dp, colors.line.copy(alpha = 0.55f), FilesShapes.Pill)
                    .padding(start = 5.dp, end = 20.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(FilesShapes.Pill)
                        .background(colors.accent),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = isSelectionMode,
                        transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) },
                        label = "backIconCrossfade"
                    ) { sel ->
                        Icon(
                            imageVector = if (sel) FilesIcons.Close else FilesIcons.ChevronLeft,
                            contentDescription = stringResource(
                                if (sel) R.string.cd_exit_selection else R.string.cd_back
                            ),
                            tint = colors.accentInk,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f, fill = false)) {
                    AnimatedContent(
                        targetState = title,
                        transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(160)) },
                        label = "heroTitleCrossfade"
                    ) { targetTitle ->
                        Text(
                            text = targetTitle,
                            style = FilesTypography.titleMedium.copy(
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                fontSize = 16.sp,
                                lineHeight = 18.sp
                            ),
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!subtitle.isNullOrBlank() && !isSelectionMode) {
                        Text(
                            text = subtitle,
                            style = FilesTypography.labelSmall.copy(fontSize = 11.5.sp),
                            color = colors.mute,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Right `.fact` actions pill (48dp height, 40dp inner icon buttons)
            Row(
                modifier = if (wrapActionsInPill) {
                    Modifier
                        .height(48.dp)
                        .shadow(
                            elevation = 2.dp,
                            shape = FilesShapes.Pill,
                            ambientColor = Color.Black.copy(alpha = 0.06f),
                            spotColor = Color.Black.copy(alpha = 0.08f)
                        )
                        .clip(FilesShapes.Pill)
                        .background(colors.surface)
                        .border(1.dp, colors.line.copy(alpha = 0.55f), FilesShapes.Pill)
                        .padding(horizontal = 3.dp)
                } else {
                    Modifier.height(48.dp)
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                content = actionsContent
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(borderBottom)
        )
    }
}

@Composable
fun TopBarActionIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = FilesTheme.colors
    Box(
        modifier = modifier
            .size(48.dp) // 48dp accessible touch target inside 48dp pill
            .alpha(if (enabled) 1f else 0.35f)
            .clip(FilesShapes.Pill)
            .pressScale(0.90f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = colors.ink,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * In-screen search bar matching `.fsb` in `files-home.html` (Section 0.7 & 1.15):
 * Slides down from behind the top pills (translateY -46dp -> 0, height 0 -> 64dp, opacity 0 -> 1, 300ms).
 */
@Composable
fun InScreenSearchBar(
    visible: Boolean,
    query: String,
    placeholder: String,
    isParentStuck: Boolean,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val reducedMotion = rememberReducedMotion()
    val focusRequester = remember { FocusRequester() }

    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = FilesMotion.searchBarSpec(reducedMotion),
        label = "inScreenSearchProgress"
    )

    LaunchedEffect(visible) {
        if (visible) {
            kotlinx.coroutines.delay(if (reducedMotion) 20L else 180L)
            runCatching { focusRequester.requestFocus() }
        }
    }

    var localValue by remember {
        mutableStateOf(TextFieldValue(query, TextRange(query.length)))
    }
    LaunchedEffect(query) {
        if (query != localValue.text) {
            localValue = TextFieldValue(query, TextRange(query.length))
        }
    }

    if (progress > 0.001f) {
        val containerHeight = (64f * progress).dp
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(containerHeight)
                .clipToBounds()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp)
                    .height(48.dp)
                    .graphicsLayer {
                        alpha = progress
                        translationY = (1f - progress) * (-46.dp.toPx())
                    }
                    .m3Card(shape = FilesShapes.Pill, elevation = 3.dp)
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = FilesIcons.Search,
                    contentDescription = null,
                    tint = colors.mute,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = localValue,
                    onValueChange = { newVal ->
                        localValue = newVal
                        if (newVal.text != query) {
                            onQueryChange(newVal.text)
                        }
                    },
                    singleLine = true,
                    textStyle = FilesTypography.titleMedium.copy(color = colors.ink),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (localValue.text.isEmpty()) {
                                Text(
                                    text = placeholder,
                                    style = FilesTypography.titleMedium,
                                    color = colors.mute,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            inner()
                        }
                    }
                )
                if (localValue.text.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(FilesShapes.Pill)
                            .clickable(role = Role.Button, onClick = {
                                localValue = TextFieldValue("")
                                onClear()
                            }),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = FilesIcons.Close,
                            contentDescription = stringResource(R.string.cd_clear_search),
                            tint = colors.ink,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(FilesShapes.Pill)
                        .background(colors.track)
                        .clickable(role = Role.Button, onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = FilesIcons.ChevronUp,
                        contentDescription = stringResource(R.string.cd_close_search),
                        tint = colors.ink,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * Helper to create a `TextFieldValue` with the stem (before file extension) pre-selected,
 * matching `askRename` / `askNew` in `files-home.html`.
 */
fun stemSelectedTextFieldValue(name: String, isDirectory: Boolean): TextFieldValue {
    val dot = if (isDirectory) -1 else name.lastIndexOf('.')
    val end = if (dot > 0) dot else name.length
    return TextFieldValue(text = name, selection = TextRange(0, end))
}
