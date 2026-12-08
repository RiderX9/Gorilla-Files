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
        targetValue = if (pressed && enabled) 0.94f else 1f,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "btnScale"
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (pressed && enabled) 14.dp else 27.dp,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "btnCorner"
    )
    val morphShape = androidx.compose.foundation.shape.RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .alpha(if (enabled) 1f else 0.4f)
            .clip(morphShape)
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
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val uncheckedTrack = if (colors.isDark) colors.surface else colors.track
    val trackColor by animateColorAsState(
        targetValue = if (checked) colors.accent else uncheckedTrack,
        animationSpec = FilesMotionScheme.fastEffectsSpec(),
        label = "switchTrack"
    )
    val thumbWidth by animateDpAsState(
        targetValue = when {
            pressed && enabled -> 28.dp
            checked -> 24.dp
            else -> 20.dp
        },
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "switchThumbW"
    )
    val thumbHeight by animateDpAsState(
        targetValue = if (checked || pressed) 24.dp else 20.dp,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "switchThumbH"
    )
    val thumbOffset by animateDpAsState(
        targetValue = when {
            checked && pressed -> 16.dp
            checked -> 20.dp
            else -> 2.dp
        },
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "switchThumb"
    )

    val clickableMod = if (onCheckedChange != null && enabled) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            role = Role.Switch,
            onClick = { onCheckedChange(!checked) }
        )
    } else Modifier

    val checkScale by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "switchCheckScale"
    )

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
                .width(thumbWidth)
                .height(thumbHeight)
                .shadow(2.dp, FilesShapes.Pill)
                .background(if (checked) Color.White else colors.mute.copy(alpha = 0.85f), FilesShapes.Pill),
            contentAlignment = Alignment.Center
        ) {
            if (checkScale > 0.05f) {
                Icon(
                    imageVector = FilesIcons.Check,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier
                        .size(13.dp)
                        .graphicsLayer {
                            scaleX = checkScale
                            scaleY = checkScale
                        }
                )
            }
        }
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
        animationSpec = FilesMotionScheme.fastEffectsSpec(),
        label = "cbBg"
    )
    val border by animateColorAsState(
        targetValue = if (checked) colors.accent else colors.mute,
        animationSpec = FilesMotionScheme.fastEffectsSpec(),
        label = "cbBorder"
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (checked) 9.dp else 13.dp,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "cbCorner"
    )
    val checkScale by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "cbCheckScale"
    )
    val morphShape = androidx.compose.foundation.shape.RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(26.dp)
            .clip(morphShape)
            .background(bg)
            .border(2.dp, border, morphShape),
        contentAlignment = Alignment.Center
    ) {
        if (checkScale > 0.02f) {
            Icon(
                imageVector = FilesIcons.Check,
                contentDescription = null,
                tint = colors.accentInk,
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer {
                        scaleX = checkScale
                        scaleY = checkScale
                    }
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
        animationSpec = FilesMotionScheme.fastEffectsSpec(),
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

    val pillSurface = if (colors.isDark) colors.track else colors.surface
    val backBadgeBg = colors.accent
    val backBadgeFg = colors.accentInk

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
            // Left `.fhero` pill (48dp height, M3E shape-morphing press + organic polygon back badge)
            val heroInteraction = remember { MutableInteractionSource() }
            val heroPressed by heroInteraction.collectIsPressedAsState()
            val heroCorner by animateDpAsState(
                targetValue = if (heroPressed) 14.dp else 24.dp,
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "heroPillCorner"
            )
            val heroShape = androidx.compose.foundation.shape.RoundedCornerShape(heroCorner)
            val backBadgeShape = remember { ExpressivePolygonShape(lobes = 8, amplitudeFraction = 0.08f) }

            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(end = 10.dp)
                    .height(48.dp)
                    .pressScale(0.94f)
                    .clickable(
                        interactionSource = heroInteraction,
                        indication = null,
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
                        shape = heroShape,
                        ambientColor = Color.Black.copy(alpha = 0.12f),
                        spotColor = Color.Black.copy(alpha = 0.18f)
                    )
                    .clip(heroShape)
                    .background(pillSurface)
                    .border(1.dp, colors.line.copy(alpha = 0.55f), heroShape)
                    .padding(start = 5.dp, end = 20.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(FilesShapes.Pill)
                        .background(backBadgeBg),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = isSelectionMode,
                        transitionSpec = {
                            fadeIn(FilesMotionScheme.fastEffectsSpec()) togetherWith
                                fadeOut(FilesMotionScheme.fastEffectsSpec())
                        },
                        label = "backIconCrossfade"
                    ) { sel ->
                        Icon(
                            imageVector = if (sel) FilesIcons.Close else FilesIcons.ChevronLeft,
                            contentDescription = stringResource(
                                if (sel) R.string.cd_exit_selection else R.string.cd_back
                            ),
                            tint = backBadgeFg,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f, fill = false)) {
                    AnimatedContent(
                        targetState = title,
                        transitionSpec = {
                            fadeIn(FilesMotionScheme.fastEffectsSpec()) togetherWith
                                fadeOut(FilesMotionScheme.fastEffectsSpec())
                        },
                        label = "heroTitleCrossfade"
                    ) { targetTitle ->
                        Text(
                            text = targetTitle,
                            style = FilesTypography.emphasized.titleMedium.copy(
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

            // Right `.fact` outer pill surrounding connected action segments (matching GorillaGallery AlbumHeader)
            Row(
                modifier = if (wrapActionsInPill) {
                    Modifier
                        .height(46.dp)
                        .shadow(
                            elevation = 2.dp,
                            shape = FilesShapes.Pill,
                            ambientColor = Color.Black.copy(alpha = 0.06f),
                            spotColor = Color.Black.copy(alpha = 0.08f)
                        )
                        .clip(FilesShapes.Pill)
                        .background(if (colors.isDark) colors.surface else colors.track)
                        .border(1.dp, colors.line.copy(alpha = 0.55f), FilesShapes.Pill)
                        .padding(horizontal = 4.dp)
                } else {
                    Modifier.height(46.dp)
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (wrapActionsInPill) 2.dp else 4.dp),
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

enum class TopBarActionPosition { SINGLE, FIRST, MIDDLE, LAST }

@Composable
fun TopBarActionIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    position: TopBarActionPosition = TopBarActionPosition.SINGLE
) {
    val colors = FilesTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.92f else 1f,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "actionBtnScale"
    )
    val restBtnBg = if (colors.isDark) colors.track else colors.surface
    val shape = when (position) {
        TopBarActionPosition.SINGLE -> FilesShapes.Pill
        TopBarActionPosition.FIRST -> androidx.compose.foundation.shape.RoundedCornerShape(
            topStart = 19.dp, bottomStart = 19.dp, topEnd = 6.dp, bottomEnd = 6.dp
        )
        TopBarActionPosition.MIDDLE -> androidx.compose.foundation.shape.RoundedCornerShape(6.dp)
        TopBarActionPosition.LAST -> androidx.compose.foundation.shape.RoundedCornerShape(
            topStart = 6.dp, bottomStart = 6.dp, topEnd = 19.dp, bottomEnd = 19.dp
        )
    }
    Box(
        modifier = modifier
            .size(38.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(restBtnBg)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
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
        val containerHeight = (68f * progress).dp
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(containerHeight)
                .clipToBounds()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 2.dp, bottom = 10.dp)
                    .height(56.dp)
                    .graphicsLayer {
                        alpha = progress
                        translationY = (1f - progress) * (-46.dp.toPx())
                    }
                    .m3Card(
                        shape = FilesShapes.Pill,
                        elevation = 3.dp,
                        containerColor = if (colors.isDark) colors.track else colors.surface,
                        borderColor = colors.line.copy(alpha = 0.55f)
                    )
                    .padding(start = 18.dp, end = 8.dp),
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
                            .pressScale(0.90f)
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
                val closeInteraction = remember { MutableInteractionSource() }
                val closePressed by closeInteraction.collectIsPressedAsState()
                val closeCorner by animateDpAsState(
                    targetValue = if (closePressed) 10.dp else 18.dp,
                    animationSpec = FilesMotionScheme.fastSpatialSpec(),
                    label = "searchCloseCorner"
                )
                val closeScale by animateFloatAsState(
                    targetValue = if (closePressed) 0.92f else 1f,
                    animationSpec = FilesMotionScheme.fastSpatialSpec(),
                    label = "searchCloseScale"
                )
                val closeShape = androidx.compose.foundation.shape.RoundedCornerShape(closeCorner)
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .graphicsLayer {
                            scaleX = closeScale
                            scaleY = closeScale
                        }
                        .clip(closeShape)
                        .background(
                            lerp(
                                if (colors.isDark) colors.track else colors.surface,
                                colors.accent,
                                0.22f
                            )
                        )
                        .clickable(
                            interactionSource = closeInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = onClose
                        ),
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
