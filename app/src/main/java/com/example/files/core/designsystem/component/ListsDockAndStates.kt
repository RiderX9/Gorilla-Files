package com.example.files.core.designsystem.component

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.*
import com.example.files.core.designsystem.dock.FloatingBottomBar
import com.example.files.core.designsystem.dock.FloatingBottomBarItem
import com.example.files.core.designsystem.dock.FloatingSideBar
import com.example.files.core.designsystem.dock.FloatingSideBarItem
import com.example.files.core.designsystem.dock.GlassIconPill
import com.example.files.core.designsystem.dock.m3ExpressivePillBackdrop
import com.example.files.domain.model.BottomBarStyle
import android.graphics.BitmapFactory
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import kotlin.math.abs
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import com.example.files.domain.model.AudioPlaybackState
import com.example.files.domain.model.ClipboardMode
import com.example.files.domain.model.ClipboardPayload
import com.example.files.domain.model.FileItem

data class BreadcrumbCrumb(
    val label: String,
    val isCurrent: Boolean,
    val onClick: () -> Unit
)

@Composable
fun BreadcrumbTrail(
    crumbs: List<BreadcrumbCrumb>,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val scrollState = rememberScrollState()

    LaunchedEffect(crumbs.size, crumbs.lastOrNull()?.label) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(horizontal = 18.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        crumbs.forEachIndexed { index, crumb ->
            if (index > 0) {
                Icon(
                    imageVector = FilesIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.mute,
                    modifier = Modifier.size(14.dp)
                )
            }
            val crumbInteraction = remember { MutableInteractionSource() }
            val crumbPressed by crumbInteraction.collectIsPressedAsState()
            val crumbCorner by animateDpAsState(
                targetValue = if (crumbPressed && !crumb.isCurrent) 10.dp else 19.dp,
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "crumbCorner"
            )
            val crumbShape = androidx.compose.foundation.shape.RoundedCornerShape(crumbCorner)
            Box(
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .clip(crumbShape)
                    .background(if (crumb.isCurrent) colors.track else Color.Transparent)
                    .clickable(
                        interactionSource = crumbInteraction,
                        indication = null,
                        enabled = !crumb.isCurrent,
                        role = Role.Button,
                        onClick = crumb.onClick
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = crumb.label,
                    style = if (crumb.isCurrent) FilesTypography.emphasized.labelLarge else FilesTypography.labelLarge,
                    color = if (crumb.isCurrent) colors.ink else colors.mute,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun FilesSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    if (options.isEmpty()) return
    val clampedIndex = selectedIndex.coerceIn(0, options.lastIndex)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(FilesShapes.Pill)
            .background(colors.track)
            .padding(3.dp)
    ) {
        val slotWidth = maxWidth / options.size
        val indicatorOffset by animateDpAsState(
            targetValue = slotWidth * clampedIndex,
            animationSpec = FilesMotionScheme.fastSpatialSpec(),
            label = "segOffset"
        )
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(slotWidth)
                .height(38.dp)
                .clip(FilesShapes.Pill)
                .background(colors.surface)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEachIndexed { index, label ->
                val selected = index == clampedIndex
                val textColor by animateColorAsState(
                    targetValue = if (selected) colors.ink else colors.mute,
                    animationSpec = FilesMotionScheme.fastEffectsSpec(),
                    label = "segText"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(FilesShapes.Pill)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab
                        ) { onSelectIndex(index) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = textColor
                    )
                }
            }
        }
    }
}

@Composable
fun FilesFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 42.dp,
    showBorder: Boolean = true
) {
    val colors = FilesTheme.colors
    val unselectedBg = if (showBorder) colors.glass else colors.track
    val container by animateColorAsState(
        targetValue = if (selected) colors.accent else unselectedBg,
        animationSpec = FilesMotionScheme.fastEffectsSpec(),
        label = "chipBg"
    )
    val content by animateColorAsState(
        targetValue = if (selected) colors.accentInk else colors.ink,
        animationSpec = FilesMotionScheme.fastEffectsSpec(),
        label = "chipFg"
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (selected) 12.dp else (height / 2f),
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "chipCorner"
    )
    val chipShape = androidx.compose.foundation.shape.RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .pressScale(0.94f)
            .height(height)
            .clip(chipShape)
            .background(container)
            .then(
                if (showBorder) {
                    Modifier.border(
                        width = 1.dp,
                        color = if (selected) Color.Transparent else colors.line,
                        shape = chipShape
                    )
                } else {
                    Modifier
                }
            )
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = FilesTypography.labelLarge,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private class CachedFolderAppIcon(val bitmap: ImageBitmap?)

private val folderAppIconCache = ConcurrentHashMap<String, CachedFolderAppIcon>()

@Composable
private fun rememberFolderAppBadge(
    item: FileItem,
    badgeSizePx: Int
): ImageBitmap? {
    val packageName = remember(item.isDirectory, item.name) {
        if (item.isDirectory && item.name.contains('.') && !item.name.startsWith('.')) {
            item.name
        } else {
            null
        }
    } ?: return null

    val context = LocalContext.current
    val iconState by produceState<ImageBitmap?>(
        initialValue = folderAppIconCache[packageName]?.bitmap,
        key1 = packageName
    ) {
        val cached = folderAppIconCache[packageName]
        if (cached != null) {
            value = cached.bitmap
            return@produceState
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                val size = badgeSizePx.coerceAtLeast(48)
                drawable.toBitmap(width = size, height = size).asImageBitmap()
            }.getOrNull()
        }
        folderAppIconCache[packageName] = CachedFolderAppIcon(loaded)
        value = loaded
    }
    return iconState
}

@Composable
fun FileTypeIconOrThumbnail(
    item: FileItem,
    width: Dp = 40.dp,
    height: Dp = 40.dp,
    cornerRadiusShape: androidx.compose.ui.graphics.Shape = FilesShapes.IconTile,
    modifier: Modifier = Modifier,
    fillContainer: Boolean = false
) {
    val colors = FilesTheme.colors
    val isAudio = item.category == com.example.files.domain.model.FileCategory.AUDIO ||
        item.mimeType.startsWith("audio/") ||
        item.name.endsWith(".mp3", ignoreCase = true) ||
        item.name.endsWith(".flac", ignoreCase = true) ||
        item.name.endsWith(".m4a", ignoreCase = true) ||
        item.name.endsWith(".wav", ignoreCase = true) ||
        item.name.endsWith(".ogg", ignoreCase = true) ||
        item.name.endsWith(".opus", ignoreCase = true)
    val effectiveCategory = if (isAudio) com.example.files.domain.model.FileCategory.AUDIO else item.category
    val tileColor = if (item.isDirectory) colors.folderColor else colors.colorForCategory(effectiveCategory)
    val fallbackIcon = if (item.isDirectory) FilesIcons.Folder else FilesIcons.iconForCategory(effectiveCategory)
    val supportsThumb = !item.isDirectory && (effectiveCategory in setOf(
        com.example.files.domain.model.FileCategory.IMAGES,
        com.example.files.domain.model.FileCategory.VIDEOS,
        com.example.files.domain.model.FileCategory.APPS,
        com.example.files.domain.model.FileCategory.AUDIO
    ) || item.name.endsWith(".pdf", ignoreCase = true))

    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = with(density) { width.roundToPx().coerceAtLeast(1) }
    val heightPx = with(density) { height.roundToPx().coerceAtLeast(1) }
    val decodeWidthPx = widthPx.coerceAtLeast(480)
    val decodeHeightPx = heightPx.coerceAtLeast(480)

    if (supportsThumb) {
        val request = remember(item.path, item.lastModifiedMs, item.sizeBytes, decodeWidthPx, decodeHeightPx) {
            ImageRequest.Builder(context)
                .data(item)
                .size(decodeWidthPx, decodeHeightPx)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .crossfade(180)
                .build()
        }
        val painter = rememberAsyncImagePainter(model = request)
        val painterState by painter.state.collectAsState()
        val isSuccess = painterState is AsyncImagePainter.State.Success
        val isError = painterState is AsyncImagePainter.State.Error
        val boxBg = when {
            isError -> tileColor
            !isSuccess -> colors.track
            effectiveCategory == com.example.files.domain.model.FileCategory.APPS -> colors.surface
            else -> Color.Transparent
        }
        Box(
            modifier = modifier
                .then(if (fillContainer) Modifier.fillMaxSize() else Modifier.width(width).height(height))
                .clip(cornerRadiusShape)
                .background(boxBg),
            contentAlignment = Alignment.Center
        ) {
            if (isError) {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(
                        when {
                            height < 40.dp -> 20.dp
                            height >= 52.dp -> 26.dp
                            else -> 22.dp
                        }
                    )
                )
            }
            Image(
                painter = painter,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    } else {
        val badgeSizeDp = when {
            height < 40.dp -> 15.dp
            height >= 52.dp -> 22.dp
            else -> 18.dp
        }
        val badgeSizePx = with(density) { badgeSizeDp.roundToPx().coerceAtLeast(1) }
        val appBadge = rememberFolderAppBadge(item = item, badgeSizePx = badgeSizePx)

        Box(
            modifier = modifier
                .then(if (fillContainer) Modifier.fillMaxSize() else Modifier.width(width).height(height)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(cornerRadiusShape)
                    .background(tileColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(
                        when {
                            height < 40.dp -> 20.dp
                            height >= 52.dp -> 26.dp
                            else -> 22.dp
                        }
                    )
                )
            }
            if (appBadge != null) {
                Image(
                    bitmap = appBadge,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 3.dp, y = 3.dp)
                        .size(badgeSizeDp)
                        .clip(CircleShape)
                )
            }
        }
    }
}

@Immutable
data class PlayingAudioState(
    val playingPath: String? = null,
    val isPlaying: Boolean = false
)

val LocalPlayingAudioState = compositionLocalOf { PlayingAudioState() }

@Composable
fun EqualizerBars(
    isPlaying: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "eq")
    val h1 by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(450, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "h1"
    )
    val h2 by transition.animateFloat(
        initialValue = 0.8f,
        targetValue = 0.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(380, delayMillis = 100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "h2"
    )
    val h3 by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(520, delayMillis = 200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "h3"
    )
    Row(
        modifier = modifier.size(width = 16.dp, height = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        val bar1 = if (isPlaying) h1 else 0.4f
        val bar2 = if (isPlaying) h2 else 0.7f
        val bar3 = if (isPlaying) h3 else 0.3f
        listOf(bar1, bar2, bar3).forEach { fraction ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(fraction)
                    .clip(FilesShapes.Pill)
                    .background(tint)
            )
        }
    }
}

/**
 * Tonal circular 3-dot menu pill with an immediate, bouncy scale animation on both
 * quick light taps and long presses inside scrollable lists.
 */
@Composable
fun ThreeDotMenuPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val scope = rememberCoroutineScope()
    val pillScale = remember { Animatable(1f) }
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .size(48.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    scope.launch {
                        pillScale.animateTo(0.80f, tween(durationMillis = 65))
                    }
                    waitForUpOrCancellation()
                    scope.launch {
                        if (pillScale.value > 0.85f) {
                            pillScale.animateTo(0.80f, tween(durationMillis = 65))
                        }
                        pillScale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 500f))
                    }
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .graphicsLayer {
                    scaleX = pillScale.value
                    scaleY = pillScale.value
                }
                .clip(CircleShape)
                .background(colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = FilesIcons.MoreVertical,
                contentDescription = stringResource(R.string.cd_more_options),
                tint = colors.accent,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun FileListRow(
    item: FileItem,
    title: String,
    subtitle: String,
    showDivider: Boolean,
    isSelected: Boolean = false,
    isSelectionMode: Boolean = false,
    wideRecentIcon: Boolean = false,
    highlightedTitle: AnnotatedString? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    menuActions: List<PopupMenuAction> = emptyList(),
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    var menuOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (item.isHidden) 0.55f else 1f)
            .background(
                if (isSelected) colors.accent.copy(alpha = if (colors.isDark) 0.16f else 0.12f)
                else Color.Transparent
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 76.dp)
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick
                    )
                    .pressScale(0.96f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FileTypeIconOrThumbnail(
                    item = item,
                    width = if (wideRecentIcon) 104.dp else 56.dp,
                    height = if (wideRecentIcon) 44.dp else 56.dp,
                    cornerRadiusShape = if (wideRecentIcon) FilesShapes.RecentIconTile else FilesShapes.SmallIconTile
                )

                Spacer(Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    if (highlightedTitle != null) {
                        Text(
                            text = highlightedTitle,
                            style = FilesTypography.bodyLarge,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = title,
                            style = FilesTypography.bodyLarge,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = subtitle,
                        style = FilesTypography.bodySmall,
                        color = colors.mute,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            AnimatedContent(
                targetState = isSelectionMode,
                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) },
                label = "rowRightCrossfade"
            ) { selMode ->
                if (selMode) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Checkbox,
                                onClick = onClick
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularCheckbox(checked = isSelected)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val playingAudio = LocalPlayingAudioState.current
                        if (playingAudio.playingPath == item.path && playingAudio.isPlaying) {
                            Box(
                                modifier = Modifier
                                    .size(width = 20.dp, height = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                EqualizerBars(
                                    isPlaying = true,
                                    tint = colors.accent
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        if (menuActions.isNotEmpty()) {
                            Box {
                                ThreeDotMenuPillButton(onClick = { menuOpen = true })
                                FilesAnchoredPopupMenu(
                                    expanded = menuOpen,
                                    onDismissRequest = { menuOpen = false },
                                    actions = menuActions
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.line)
            )
        }
    }
}

@Composable
fun FileGridCard(
    item: FileItem,
    title: String,
    subtitle: String,
    isSelected: Boolean = false,
    isSelectionMode: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp)
            .pressScale(0.94f)
            .alpha(if (item.isHidden) 0.55f else 1f)
            .m3Card(
                shape = FilesShapes.CategoryTile,
                elevation = if (isSelected) 4.5.dp else 3.5.dp,
                containerColor = if (colors.isDark) colors.track else colors.surface,
                borderColor = if (isSelected) colors.accent else Color.Transparent
            )
            .combinedClickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelectionMode) {
            CircularCheckbox(checked = isSelected)
        } else {
            FileTypeIconOrThumbnail(
                item = item,
                width = 56.dp,
                height = 56.dp,
                cornerRadiusShape = FilesShapes.SmallIconTile
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = FilesTypography.bodyLarge,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = FilesTypography.bodySmall,
                color = colors.mute,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

enum class MainDockTab(val labelRes: Int) {
    HOME(R.string.nav_home),
    BROWSE(R.string.nav_browse),
    SETTINGS(R.string.nav_settings)
}

data class SelectionBarAction(
    val label: String,
    val icon: ImageVector,
    val isDestructive: Boolean = false,
    val onClick: () -> Unit
)

@Composable
fun FloatingPasteBar(
    clipboardPayload: ClipboardPayload,
    onPasteHere: () -> Unit,
    onClearClipboard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val baseSurface = if (colors.isDark) colors.track else colors.surface
    val containerBg = androidx.compose.ui.graphics.lerp(baseSurface, colors.accent, 0.22f)
    val restPillBg = if (colors.isDark) {
        androidx.compose.ui.graphics.lerp(containerBg, colors.bg, 0.58f)
    } else {
        androidx.compose.ui.graphics.lerp(containerBg, Color.Black, 0.06f)
    }
    val count = clipboardPayload.items.size
    val countText = pluralStringResource(R.plurals.count_items, count, count)
    val isCut = clipboardPayload.mode == ClipboardMode.CUT
    val verb = if (isCut) "Move" else "Paste"

    val pasteInteraction = remember { MutableInteractionSource() }
    val pastePressed by pasteInteraction.collectIsPressedAsState()
    val pasteScale by animateFloatAsState(
        targetValue = if (pastePressed) 0.94f else 1f,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "pastePillScale"
    )

    val closeInteraction = remember { MutableInteractionSource() }
    val closePressed by closeInteraction.collectIsPressedAsState()
    val closeCorner by animateDpAsState(
        targetValue = if (closePressed) 16.dp else 28.dp,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "pasteCloseCorner"
    )
    val closeScale by animateFloatAsState(
        targetValue = if (closePressed) 0.92f else 1f,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "pasteCloseScale"
    )
    val closeShape = RoundedCornerShape(closeCorner)

    Row(
        modifier = modifier.wrapContentWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .height(60.dp)
                .shadow(
                    elevation = 12.dp,
                    shape = FilesShapes.Pill,
                    ambientColor = Color.Black.copy(alpha = 0.18f),
                    spotColor = Color.Black.copy(alpha = 0.26f)
                )
                .clip(FilesShapes.Pill)
                .background(containerBg)
                .border(1.dp, colors.accent.copy(alpha = 0.25f), FilesShapes.Pill)
                .padding(4.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .height(52.dp)
                    .graphicsLayer {
                        scaleX = pasteScale
                        scaleY = pasteScale
                    }
                    .clip(FilesShapes.Pill)
                    .background(restPillBg)
                    .clickable(
                        interactionSource = pasteInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onPasteHere
                    )
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isCut) FilesIcons.Cut else FilesIcons.Copy,
                    contentDescription = null,
                    tint = colors.ink,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = "$verb $countText here",
                    style = FilesTypography.emphasized.labelLarge.copy(fontSize = 14.sp),
                    color = colors.ink,
                    maxLines = 1
                )
            }
        }

        Box(
            modifier = Modifier
                .size(56.dp)
                .graphicsLayer {
                    scaleX = closeScale
                    scaleY = closeScale
                }
                .shadow(
                    elevation = 12.dp,
                    shape = closeShape,
                    ambientColor = Color.Black.copy(alpha = 0.18f),
                    spotColor = Color.Black.copy(alpha = 0.26f)
                )
                .clip(closeShape)
                .background(colors.accent)
                .clickable(
                    interactionSource = closeInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = onClearClipboard
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = FilesIcons.Close,
                contentDescription = "Clear clipboard",
                tint = colors.accentInk,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun FloatingBottomDock(
    selectedTab: MainDockTab,
    isSearchMode: Boolean,
    searchQuery: String,
    searchFilterChips: List<String>,
    selectedSearchChip: String,
    selectionActions: List<SelectionBarAction>,
    moreSelectionMenuActions: List<PopupMenuAction>,
    clipboardPayload: ClipboardPayload?,
    showPasteBar: Boolean,
    miniPlayerState: AudioPlaybackState?,
    onSelectTab: (MainDockTab) -> Unit,
    onEnterSearch: () -> Unit,
    onExitSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onSelectSearchChip: (String) -> Unit,
    onPasteHere: () -> Unit,
    onClearClipboard: () -> Unit,
    onMiniPlayerTogglePlay: () -> Unit,
    onMiniPlayerOpen: () -> Unit,
    onMiniPlayerClose: () -> Unit,
    onMiniPlayerNext: () -> Unit = {},
    onMiniPlayerPrevious: () -> Unit = {},
    modifier: Modifier = Modifier,
    isSearchSelected: Boolean = false,
    showHighlight: Boolean = true,
    bottomBarStyle: BottomBarStyle = BottomBarStyle.SPLIT
) {
    val colors = FilesTheme.colors
    val focusRequester = remember { FocusRequester() }
    var moreMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(isSearchMode) {
        if (isSearchMode) {
            kotlinx.coroutines.delay(100)
            runCatching { focusRequester.requestFocus() }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(
            modifier = Modifier.widthIn(max = 412.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Clipboard Paste Bar (`#pastebar`) — sits above Mini-Player when audio is playing
            val isPasteBarVisible = !isSearchMode && selectionActions.isEmpty() && showPasteBar && clipboardPayload != null
            var cachedClipboard by remember { mutableStateOf(clipboardPayload) }
            if (clipboardPayload != null) {
                cachedClipboard = clipboardPayload
            }
            AnimatedVisibility(
                visible = isPasteBarVisible,
                enter = expandVertically(
                    expandFrom = Alignment.Bottom,
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                ) + slideInVertically(
                    initialOffsetY = { it / 2 },
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                ) + fadeIn(tween(240)),
                exit = shrinkVertically(
                    shrinkTowards = Alignment.Bottom,
                    animationSpec = tween(220, easing = FilesMotion.PrototypeEasing)
                ) + slideOutVertically(
                    targetOffsetY = { it / 2 },
                    animationSpec = tween(220, easing = FilesMotion.PrototypeEasing)
                ) + fadeOut(tween(180))
            ) {
                val activeClipboard = clipboardPayload ?: cachedClipboard
                if (activeClipboard != null) {
                    FloatingPasteBar(
                        clipboardPayload = activeClipboard,
                        onPasteHere = onPasteHere,
                        onClearClipboard = onClearClipboard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                    )
                }
            }

            // Audio Mini-Player on Home/Browse while audio plays with 1:1 GorillaMusic liquid glass & gestures
            if (!isSearchMode && selectionActions.isEmpty() && miniPlayerState?.currentItem != null) {
                FilesMiniPlayer(
                    state = miniPlayerState,
                    onExpand = onMiniPlayerOpen,
                    onPlayPause = onMiniPlayerTogglePlay,
                    onNext = onMiniPlayerNext,
                    onPrevious = onMiniPlayerPrevious,
                    onClose = onMiniPlayerClose,
                )
            }

            // Search Type Filter Chips (`#chips`)
            if (isSearchMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    searchFilterChips.forEach { chip ->
                        FilesFilterChip(
                            label = chip,
                            selected = chip == selectedSearchChip,
                            onClick = { onSelectSearchChip(chip) }
                        )
                    }
                }
            }

            // Selection Action Bar (`#selbar`)
            if (!isSearchMode && selectionActions.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .height(58.dp)
                        .glassPill()
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    selectionActions.forEach { act ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(FilesShapes.Pill)
                                .clickable(role = Role.Button, onClick = act.onClick),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = act.icon,
                                contentDescription = act.label,
                                tint = if (act.isDestructive) colors.danger else colors.ink,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = act.label,
                                style = FilesTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (act.isDestructive) colors.danger else colors.ink,
                                maxLines = 1
                            )
                        }
                    }
                    if (moreSelectionMenuActions.isNotEmpty()) {
                        Box(modifier = Modifier.weight(1f)) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .clip(FilesShapes.Pill)
                                    .clickable(role = Role.Button) { moreMenuOpen = true },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = FilesIcons.MoreVertical,
                                    contentDescription = stringResource(R.string.cd_more_options),
                                    tint = colors.ink,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "More",
                                    style = FilesTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.ink,
                                    maxLines = 1
                                )
                            }
                            FilesAnchoredPopupMenu(
                                expanded = moreMenuOpen,
                                onDismissRequest = { moreMenuOpen = false },
                                actions = moreSelectionMenuActions
                            )
                        }
                    }
                }
            }

            // Primary Dock Row: either Search Bar (`#sbar`) or `<nav>` + `.search` button
            if (isSearchMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .height(64.dp)
                        .glassPill()
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(FilesShapes.Pill)
                            .background(colors.track)
                            .clickable(role = Role.Button, onClick = onExitSearch),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = FilesIcons.ChevronLeft,
                            contentDescription = stringResource(R.string.cd_close_search),
                            tint = colors.ink,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 6.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = FilesIcons.Search,
                            contentDescription = null,
                            tint = colors.mute,
                            modifier = Modifier.size(20.dp)
                        )
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = FilesTypography.titleMedium.copy(color = colors.ink),
                            cursorBrush = SolidColor(colors.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequester),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.search_placeholder),
                                            style = FilesTypography.titleMedium,
                                            color = colors.mute
                                        )
                                    }
                                    inner()
                                }
                            }
                        )
                        if (searchQuery.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(FilesShapes.Pill)
                                    .background(colors.track)
                                    .clickable(role = Role.Button) { onSearchQueryChange("") },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = FilesIcons.Close,
                                    contentDescription = stringResource(R.string.cd_clear_search),
                                    tint = colors.ink,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                val tabs = MainDockTab.entries
                val haptics = rememberHaptics()
                if (bottomBarStyle == BottomBarStyle.FULL) {
                    val fullTabsCount = tabs.size + 1
                    val selectedIndex = if (isSearchSelected) {
                        tabs.size
                    } else {
                        tabs.indexOf(selectedTab).coerceAtLeast(0)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        FloatingBottomBar(
                            selectedIndex = selectedIndex,
                            onSelected = { index ->
                                if (index == tabs.size) {
                                    if (!isSearchSelected) haptics.selectionTick()
                                    onEnterSearch()
                                } else {
                                    tabs.getOrNull(index)?.let { tab ->
                                        if (tab != selectedTab || isSearchSelected) haptics.selectionTick()
                                        onSelectTab(tab)
                                    }
                                }
                            },
                            tabsCount = fullTabsCount,
                            showHighlight = true
                        ) {
                            tabs.forEach { tab ->
                                val isSelected = !isSearchSelected && tab == selectedTab
                                val icon = when (tab) {
                                    MainDockTab.HOME -> Icons.Rounded.Home
                                    MainDockTab.BROWSE -> Icons.Rounded.Folder
                                    MainDockTab.SETTINGS -> FilesIcons.Settings
                                }
                                val label = stringResource(tab.labelRes)
                                val tint = if (isSelected) colors.accent else colors.mute
                                val labelFontSize = when {
                                    label.length >= 12 -> 9.5.sp
                                    label.length >= 10 -> 10.sp
                                    else -> 11.sp
                                }
                                val labelLetterSpacing = if (label.length >= 10) (-0.2).sp else 0.sp

                                FloatingBottomBarItem(
                                    onClick = {
                                        if (!isSelected) haptics.selectionTick()
                                        onSelectTab(tab)
                                    },
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 76.dp)
                                        .padding(horizontal = 6.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = label,
                                        tint = tint,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = label,
                                        style = FilesTypography.labelSmall.copy(
                                            fontSize = labelFontSize,
                                            letterSpacing = labelLetterSpacing,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                        ),
                                        color = tint,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            val searchTint = if (isSearchSelected) colors.accent else colors.mute
                            FloatingBottomBarItem(
                                onClick = {
                                    if (!isSearchSelected) haptics.selectionTick()
                                    onEnterSearch()
                                },
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 76.dp)
                                    .padding(horizontal = 6.dp)
                            ) {
                                Icon(
                                    imageVector = FilesIcons.Search,
                                    contentDescription = stringResource(R.string.cd_search_files),
                                    tint = searchTint,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Search",
                                    style = FilesTypography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = if (isSearchSelected) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = searchTint,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                    ) {
                        val selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0)

                        Box(modifier = Modifier.align(Alignment.CenterStart)) {
                            FloatingBottomBar(
                                selectedIndex = selectedIndex,
                                onSelected = { index ->
                                    tabs.getOrNull(index)?.let { tab ->
                                        if (tab != selectedTab) haptics.selectionTick()
                                        onSelectTab(tab)
                                    }
                                },
                                tabsCount = tabs.size,
                                showHighlight = showHighlight
                            ) {
                                tabs.forEach { tab ->
                                    val isSelected = showHighlight && tab == selectedTab
                                    val icon = when (tab) {
                                        MainDockTab.HOME -> Icons.Rounded.Home
                                        MainDockTab.BROWSE -> Icons.Rounded.Folder
                                        MainDockTab.SETTINGS -> FilesIcons.Settings
                                    }
                                    val label = stringResource(tab.labelRes)
                                    val tint = if (isSelected) colors.accent else colors.mute
                                    val itemMinWidth = if (tabs.size <= 3) 84.dp else 76.dp
                                    val labelFontSize = when {
                                        label.length >= 12 -> 9.5.sp
                                        label.length >= 10 -> 10.sp
                                        else -> 11.sp
                                    }
                                    val labelLetterSpacing = if (label.length >= 10) (-0.2).sp else 0.sp

                                    FloatingBottomBarItem(
                                        onClick = {
                                            if (!isSelected) haptics.selectionTick()
                                            onSelectTab(tab)
                                        },
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = itemMinWidth)
                                            .padding(horizontal = 6.dp)
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = label,
                                            tint = tint,
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = label,
                                            style = FilesTypography.labelSmall.copy(
                                                fontSize = labelFontSize,
                                                letterSpacing = labelLetterSpacing,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = tint,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                            GlassIconPill(
                                icon = FilesIcons.Search,
                                contentDescription = stringResource(R.string.cd_search_files),
                                size = 64.dp,
                                iconSize = 24.dp,
                                tint = if (isSearchSelected) colors.accent else colors.ink,
                                isSelected = isSearchSelected,
                                onClick = onEnterSearch
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FloatingSideDock(
    selectedTab: MainDockTab,
    isSearchSelected: Boolean,
    showHighlight: Boolean,
    onSelectTab: (MainDockTab) -> Unit,
    onEnterSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FilesTheme.colors
    val haptics = rememberHaptics()

    // 4 items 1:1 with GorillaGallery: Home (0), Browse (1), Settings (2), Search (3)
    val selectedIndex = when {
        isSearchSelected -> 3
        selectedTab == MainDockTab.HOME -> 0
        selectedTab == MainDockTab.BROWSE -> 1
        selectedTab == MainDockTab.SETTINGS -> 2
        else -> 0
    }

    val shouldShowHighlight = showHighlight || isSearchSelected

    FloatingSideBar(
        selectedIndex = selectedIndex,
        onSelected = { index ->
            haptics.selectionTick()
            when (index) {
                0 -> onSelectTab(MainDockTab.HOME)
                1 -> onSelectTab(MainDockTab.BROWSE)
                2 -> onSelectTab(MainDockTab.SETTINGS)
                3 -> onEnterSearch()
            }
        },
        tabsCount = 4,
        showHighlight = shouldShowHighlight,
        modifier = modifier
    ) {
        // Tab 0: Home
        val isHomeSelected = shouldShowHighlight && !isSearchSelected && selectedTab == MainDockTab.HOME
        FloatingSideBarItem(
            onClick = {
                if (!isHomeSelected) haptics.selectionTick()
                onSelectTab(MainDockTab.HOME)
            },
            modifier = Modifier.defaultMinSize(minHeight = 68.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Home,
                contentDescription = stringResource(MainDockTab.HOME.labelRes),
                tint = if (isHomeSelected) colors.accent else colors.mute,
                modifier = Modifier.size(24.dp)
            )
        }

        // Tab 1: Browse
        val isBrowseSelected = shouldShowHighlight && !isSearchSelected && selectedTab == MainDockTab.BROWSE
        FloatingSideBarItem(
            onClick = {
                if (!isBrowseSelected) haptics.selectionTick()
                onSelectTab(MainDockTab.BROWSE)
            },
            modifier = Modifier.defaultMinSize(minHeight = 68.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = stringResource(MainDockTab.BROWSE.labelRes),
                tint = if (isBrowseSelected) colors.accent else colors.mute,
                modifier = Modifier.size(24.dp)
            )
        }

        // Tab 2: Settings
        val isSettingsSelected = shouldShowHighlight && !isSearchSelected && selectedTab == MainDockTab.SETTINGS
        FloatingSideBarItem(
            onClick = {
                if (!isSettingsSelected) haptics.selectionTick()
                onSelectTab(MainDockTab.SETTINGS)
            },
            modifier = Modifier.defaultMinSize(minHeight = 68.dp)
        ) {
            Icon(
                imageVector = FilesIcons.Settings,
                contentDescription = stringResource(MainDockTab.SETTINGS.labelRes),
                tint = if (isSettingsSelected) colors.accent else colors.mute,
                modifier = Modifier.size(24.dp)
            )
        }

        // Tab 3: Search
        val isSearchTabSelected = shouldShowHighlight && isSearchSelected
        FloatingSideBarItem(
            onClick = {
                if (!isSearchTabSelected) haptics.selectionTick()
                onEnterSearch()
            },
            modifier = Modifier.defaultMinSize(minHeight = 68.dp)
        ) {
            Icon(
                imageVector = FilesIcons.Search,
                contentDescription = stringResource(R.string.cd_search_files),
                tint = if (isSearchTabSelected) colors.accent else colors.mute,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
fun FilesEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionButtonText: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    val colors = FilesTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 56.dp),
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
                imageVector = icon,
                contentDescription = null,
                tint = colors.mute,
                modifier = Modifier.size(34.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = FilesTypography.titleLarge,
            color = colors.ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = FilesTypography.bodyMedium,
            color = colors.mute,
            textAlign = TextAlign.Center
        )
        if (actionButtonText != null && onActionClick != null) {
            Spacer(Modifier.height(18.dp))
            FilesPillButton(
                text = actionButtonText,
                onClick = onActionClick,
                modifier = Modifier.widthIn(max = 260.dp)
            )
        }
    }
}

@Composable
fun FilesSkeletonList(
    rowCount: Int = 6,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val infinite = rememberInfiniteTransition(label = "skeletonPulse")
    val alpha by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
        label = "skeletonAlpha"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .m3Card(shape = FilesShapes.ListCard, elevation = 3.5.dp)
    ) {
        repeat(rowCount) { idx ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp)
                    .padding(start = 16.dp, end = 14.dp)
                    .alpha(alpha),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(FilesShapes.SmallIconTile)
                        .background(colors.track)
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.58f)
                            .height(14.dp)
                            .clip(FilesShapes.Pill)
                            .background(colors.line)
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.36f)
                            .height(10.dp)
                            .clip(FilesShapes.Pill)
                            .background(colors.track)
                    )
                }
            }
            if (idx < rowCount - 1) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colors.line)
                )
            }
        }
    }
}

/**
 * 1:1 Port of GorillaMusic's MiniPlayer:
 * 64dp capsule with liquid glass backdrop, CircularArtwork live progress arc,
 * horizontal drag gestures with swipe next/prev and peeking arrows, marquee title,
 * artist/folder subtitle, and tactile play/pause, next, and close controls.
 */
@Composable
fun FilesMiniPlayer(
    state: AudioPlaybackState,
    onExpand: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val haptics = rememberHaptics()
    val isDark = colors.isDark
    val currentItem = state.currentItem ?: return

    val coroutineScope = rememberCoroutineScope()
    val layoutDirection = LocalLayoutDirection.current
    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(0f) }
    var dragStartedAt by remember { mutableLongStateOf(0L) }
    var draggedDistanceX by remember { mutableFloatStateOf(0f) }
    var draggedDistanceY by remember { mutableFloatStateOf(0f) }
    var isHorizontalDrag by remember { mutableStateOf<Boolean?>(null) }
    val swipeSpring = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
        )
    }

    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val outlineBrush = remember(isDark) {
        Brush.linearGradient(
            colors = if (isDark) {
                listOf(Color.White.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.20f))
            } else {
                listOf(Color.White.copy(alpha = 0.90f), Color.Black.copy(alpha = 0.16f))
            }
        )
    }

    val pillInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .height(64.dp)
            .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
            .graphicsLayer {
                alpha = (1f - (offsetY.value / 120f)).coerceIn(0f, 1f)
            }
            .pointerInput(currentItem.id, layoutDirection) {
                detectDragGestures(
                    onDragStart = {
                        dragStartedAt = System.currentTimeMillis()
                        draggedDistanceX = 0f
                        draggedDistanceY = 0f
                        isHorizontalDrag = null
                    },
                    onDragCancel = {
                        coroutineScope.launch {
                            offsetX.animateTo(0f, swipeSpring)
                            offsetY.animateTo(0f, swipeSpring)
                        }
                    },
                    onDrag = { change, dragAmount ->
                        if (isHorizontalDrag == null) {
                            if (abs(dragAmount.x) > abs(dragAmount.y) && abs(dragAmount.x) > 3f) {
                                isHorizontalDrag = true
                            } else if (dragAmount.y > 3f) {
                                isHorizontalDrag = false
                            }
                        }

                        when (isHorizontalDrag) {
                            true -> {
                                val adjusted = if (layoutDirection == LayoutDirection.Rtl) -dragAmount.x else dragAmount.x
                                draggedDistanceX += abs(adjusted)
                                coroutineScope.launch {
                                    offsetX.snapTo((offsetX.value + adjusted).coerceIn(-220f, 220f))
                                }
                                change.consume()
                            }
                            false -> {
                                if (dragAmount.y > 0 || offsetY.value > 0) {
                                    draggedDistanceY += dragAmount.y
                                    coroutineScope.launch {
                                        offsetY.snapTo((offsetY.value + dragAmount.y).coerceAtLeast(0f))
                                    }
                                    change.consume()
                                }
                            }
                            null -> {}
                        }
                    },
                    onDragEnd = {
                        when (isHorizontalDrag) {
                            true -> {
                                val duration = (System.currentTimeMillis() - dragStartedAt).coerceAtLeast(1L)
                                val velocity = draggedDistanceX / duration
                                val shouldSkip = abs(offsetX.value) > 72f || velocity > 1.15f
                                if (shouldSkip) {
                                    haptics.selectionTick()
                                    if (offsetX.value > 0f) onPrevious() else onNext()
                                }
                                coroutineScope.launch { offsetX.animateTo(0f, swipeSpring) }
                            }
                            false -> {
                                if (offsetY.value > 45f || draggedDistanceY > 80f) {
                                    haptics.selectionTick()
                                    onClose()
                                }
                                coroutineScope.launch { offsetY.animateTo(0f, swipeSpring) }
                            }
                            null -> {
                                coroutineScope.launch {
                                    offsetX.animateTo(0f, swipeSpring)
                                    offsetY.animateTo(0f, swipeSpring)
                                }
                            }
                        }
                    }
                )
            }
            .pressScale(pillInteraction, pressedScale = 0.96f)
            .m3ExpressivePillBackdrop(shape = CircleShape)
            .clickable(
                interactionSource = pillInteraction,
                indication = androidx.compose.material3.ripple(bounded = true, color = colors.ink.copy(alpha = 0.12f)),
                onClick = {
                    haptics.selectionTick()
                    onExpand()
                }
            )
            .padding(horizontal = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Circular Artwork with live progress ring matching GorillaMusic
            MiniCircularArtwork(
                item = currentItem,
                embeddedArt = state.embeddedArt,
                progress = progress,
                accent = colors.accent,
                contentColor = colors.ink,
                size = 48.dp,
                innerSize = 40.dp
            )

            // Title & Subtitle with marquee
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = currentItem.name,
                    color = colors.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.basicMarquee(
                        iterations = Int.MAX_VALUE,
                        initialDelayMillis = 2000,
                        velocity = 30.dp
                    )
                )
                Text(
                    text = currentItem.parentDisplayName.ifEmpty { "Audio File" },
                    color = colors.ink.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Play / Pause Button
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .pressScale(0.90f)
                    .clickable(role = Role.Button) {
                        haptics.selectionTick()
                        onPlayPause()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    tint = colors.ink,
                    modifier = Modifier.size(24.dp)
                )
            }

            // Next Button
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .pressScale(0.90f)
                    .clickable(role = Role.Button) {
                        haptics.selectionTick()
                        onNext()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    tint = colors.ink,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Swipe Skip Direction Indicators
        if (abs(offsetX.value) > 48f) {
            Icon(
                imageVector = if (offsetX.value > 0f) Icons.Rounded.SkipPrevious else Icons.Rounded.SkipNext,
                contentDescription = null,
                tint = colors.ink.copy(alpha = (abs(offsetX.value) / 120f).coerceIn(0f, 1f)),
                modifier = Modifier
                    .align(if (offsetX.value > 0f) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 14.dp)
            )
        }
    }
}

@Composable
private fun MiniCircularArtwork(
    item: FileItem,
    embeddedArt: ByteArray?,
    progress: Float,
    accent: Color,
    contentColor: Color,
    size: Dp,
    innerSize: Dp
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 280f),
        label = "miniArtworkProgress"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .drawWithContent {
                drawContent()
                val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                val diameter = this.size.minDimension
                val topLeft = Offset(
                    x = (this.size.width - diameter) / 2f,
                    y = (this.size.height - diameter) / 2f
                )
                // Inactive track circle
                drawArc(
                    color = contentColor.copy(alpha = 0.20f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = Size(diameter, diameter),
                    style = stroke
                )
                // Active progress arc
                drawArc(
                    color = accent,
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    topLeft = topLeft,
                    size = Size(diameter, diameter),
                    style = stroke
                )
            }
    ) {
        val bitmap = remember(embeddedArt) {
            embeddedArt?.let { bytes ->
                runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
            }
        }
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(innerSize)
                    .clip(CircleShape)
            )
        } else {
            FileTypeIconOrThumbnail(
                item = item,
                width = innerSize,
                height = innerSize,
                cornerRadiusShape = CircleShape
            )
        }
    }
}

/**
 * Floating morphing music pill (bottom-start mirror of the `+` create pill):
 * Default state is a `56.dp` round pill with album art and a live circular progress ring;
 * tapping once morphs it into an expanded pill with song title and playback controls.
 */
@Composable
fun FloatingMusicPill(
    state: AudioPlaybackState,
    onOpenPlayer: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onExpandedChange: (Boolean) -> Unit = {}
) {
    val currentItem = state.currentItem ?: return
    val colors = FilesTheme.colors
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val isCreatePillExpanded = com.example.files.core.designsystem.LocalCreatePillExpanded.current
    var expanded by remember { mutableStateOf(false) }

    DisposableEffect(expanded) {
        onExpandedChange(expanded)
        onDispose { onExpandedChange(false) }
    }

    BackHandler(enabled = expanded) {
        expanded = false
    }

    val offsetY = remember { Animatable(0f) }
    val swipeSpring = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        )
    }

    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    var artPalette by remember { mutableStateOf<AlbumArtPillPalette?>(null) }
    LaunchedEffect(state.embeddedArt) {
        val bytes = state.embeddedArt
        artPalette = if (bytes == null) {
            null
        } else {
            withContext(Dispatchers.Default) {
                extractAlbumArtPalette(bytes)
            }
        }
    }
    val hasArtPalette = artPalette != null
    val fallbackBg = androidx.compose.ui.graphics.lerp(
        if (colors.isDark) colors.track else colors.surface,
        colors.accent,
        0.18f
    )
    val animPrimary by animateColorAsState(
        targetValue = artPalette?.primary ?: fallbackBg,
        animationSpec = tween(420),
        label = "musicPillPrimary"
    )
    val animSecondary by animateColorAsState(
        targetValue = artPalette?.secondary ?: fallbackBg,
        animationSpec = tween(420),
        label = "musicPillSecondary"
    )
    val animBackground by animateColorAsState(
        targetValue = artPalette?.background ?: fallbackBg,
        animationSpec = tween(420),
        label = "musicPillBackground"
    )
    val pillAccent by animateColorAsState(
        targetValue = if (hasArtPalette) Color.White else colors.accent,
        animationSpec = tween(320),
        label = "musicPillAccent"
    )
    val pillOnAccent by animateColorAsState(
        targetValue = if (hasArtPalette) Color(0xFF141414) else colors.accentInk,
        animationSpec = tween(320),
        label = "musicPillOnAccent"
    )
    val pillOnBg by animateColorAsState(
        targetValue = if (hasArtPalette) Color.White else colors.ink,
        animationSpec = tween(320),
        label = "musicPillOnBg"
    )
    val pillBorderColor by animateColorAsState(
        targetValue = if (hasArtPalette) Color.White.copy(alpha = 0.22f) else colors.accent.copy(alpha = 0.28f),
        animationSpec = tween(320),
        label = "musicPillBorder"
    )

    Box(
        modifier = modifier
            .offset { IntOffset(0, offsetY.value.roundToInt()) }
            .graphicsLayer {
                alpha = (1f - (offsetY.value / 140f)).coerceIn(0f, 1f)
            }
            .pointerInput(currentItem.id) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (offsetY.value > 70f) {
                                haptics.selectionTick()
                                offsetY.animateTo(180f, swipeSpring)
                                onClose()
                                offsetY.snapTo(0f)
                            } else {
                                offsetY.animateTo(0f, swipeSpring)
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch { offsetY.animateTo(0f, swipeSpring) }
                    },
                    onVerticalDrag = { change, dragAmount ->
                        if (dragAmount > 0f || offsetY.value > 0f) {
                            change.consume()
                            scope.launch {
                                offsetY.snapTo((offsetY.value + dragAmount).coerceIn(0f, 180f))
                            }
                        }
                    }
                )
            }
            .clip(CircleShape)
            .background(
                Brush.horizontalGradient(
                    listOf(animPrimary, animSecondary, animBackground)
                )
            )
            .then(
                if (hasArtPalette) {
                    Modifier.background(Color.Black.copy(alpha = 0.34f))
                } else {
                    Modifier
                }
            )
            .border(1.dp, pillBorderColor, CircleShape)
            .animateContentSize(
                animationSpec = FilesMotionScheme.defaultSpatialSpec()
            )
    ) {
        if (!expanded) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = !isCreatePillExpanded,
                        role = Role.Button
                    ) {
                        if (!isCreatePillExpanded) expanded = true
                    },
                contentAlignment = Alignment.Center
            ) {
                MiniCircularArtwork(
                    item = currentItem,
                    embeddedArt = state.embeddedArt,
                    progress = progress,
                    accent = pillAccent,
                    contentColor = pillOnBg,
                    size = 42.dp,
                    innerSize = 34.dp
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .height(56.dp)
                    .widthIn(max = 264.dp)
                    .padding(start = 4.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button
                        ) { expanded = false },
                    contentAlignment = Alignment.Center
                ) {
                    MiniCircularArtwork(
                        item = currentItem,
                        embeddedArt = state.embeddedArt,
                        progress = progress,
                        accent = pillAccent,
                        contentColor = pillOnBg,
                        size = 42.dp,
                        innerSize = 34.dp
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) {
                            expanded = false
                            onOpenPlayer()
                        }
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = currentItem.name.substringBeforeLast('.').ifBlank { currentItem.name },
                        style = FilesTypography.emphasized.labelLarge.copy(fontSize = 13.sp),
                        color = pillOnBg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = 88.dp)
                            .basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 800)
                    )
                }

                FloatingMusicIconBtn(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous",
                    tint = pillOnBg,
                    onClick = onPrevious
                )
                FloatingMusicIconBtn(
                    icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    tint = pillOnAccent,
                    containerColor = pillAccent,
                    onClick = onPlayPause
                )
                FloatingMusicIconBtn(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    tint = pillOnBg,
                    onClick = onNext
                )
            }
        }
    }
}

private data class AlbumArtPillPalette(
    val primary: Color,
    val secondary: Color,
    val background: Color
)

private fun extractAlbumArtPalette(bytes: ByteArray): AlbumArtPillPalette? = runCatching {
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val scaled = if (decoded.width > 24 || decoded.height > 24) {
        android.graphics.Bitmap.createScaledBitmap(decoded, 24, 24, true).also {
            if (it !== decoded) decoded.recycle()
        }
    } else {
        decoded
    }
    val pixels = IntArray(scaled.width * scaled.height)
    scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
    scaled.recycle()

    val counts = HashMap<Int, Int>(64)
    for (argb in pixels) {
        if (((argb ushr 24) and 0xFF) < 128) continue
        val quantized = argb and 0xFFF0F0F0.toInt()
        counts[quantized] = (counts[quantized] ?: 0) + 1
    }
    if (counts.isEmpty()) return null

    data class Swatch(val argb: Int, val count: Int, val hue: Float, val sat: Float, val value: Float)
    val hsv = FloatArray(3)
    val swatches = counts.entries.map { (argb, count) ->
        android.graphics.Color.colorToHSV(argb, hsv)
        Swatch(argb, count, hsv[0], hsv[1], hsv[2])
    }

    val dominant = swatches.maxByOrNull { it.count }!!
    val primarySwatch = swatches
        .filter { it.sat >= 0.22f && it.value in 0.18f..0.95f }
        .maxByOrNull { it.count * (0.4f + it.sat * 1.8f) }
        ?: dominant

    val secondarySwatch = swatches
        .filter { candidate ->
            val hueDiff = kotlin.math.abs(candidate.hue - primarySwatch.hue).let { d ->
                kotlin.math.min(d, 360f - d)
            }
            hueDiff >= 28f && candidate.value >= 0.22f
        }
        .maxByOrNull { it.count * (0.5f + it.sat) }
        ?: swatches
            .filter { it.argb != primarySwatch.argb }
            .maxByOrNull { it.count }
        ?: primarySwatch

    val darkSource = swatches
        .filter { it.value <= 0.48f }
        .maxByOrNull { it.count }
        ?: dominant
    val bgColor = Color(darkSource.argb).let { c ->
        Color(
            red = c.red * 0.45f,
            green = c.green * 0.45f,
            blue = c.blue * 0.45f,
            alpha = 1f
        )
    }

    AlbumArtPillPalette(
        primary = Color(primarySwatch.argb),
        secondary = Color(secondarySwatch.argb),
        background = bgColor
    )
}.getOrNull()

@Composable
private fun FloatingMusicIconBtn(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    containerColor: Color = Color.Transparent,
    iconSize: Dp = 20.dp
) {
    Box(
        modifier = Modifier
            .pressScale(targetScale = 0.90f)
            .size(34.dp)
            .clip(CircleShape)
            .then(if (containerColor != Color.Transparent) Modifier.background(containerColor) else Modifier)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}
