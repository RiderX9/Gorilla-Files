package com.example.files.feature.viewer.audio

import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Speaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.FilesMotionScheme
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.component.FileTypeIconOrThumbnail
import com.example.files.core.designsystem.component.FilesAnchoredPopupMenu
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.LocalBottomSheetDismiss
import com.example.files.core.designsystem.component.absorbSheetInnerOverscroll
import com.example.files.core.designsystem.component.PopupMenuAction
import com.example.files.core.designsystem.playerPressClickable
import com.example.files.core.designsystem.pressScale
import android.media.MediaMetadataRetriever
import com.example.files.core.designsystem.rememberHaptics
import com.example.files.domain.model.AudioPlaybackState
import com.example.files.domain.model.AudioTechInfo
import com.example.files.domain.model.FileItem
import com.example.files.service.AudioPlaybackController
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun AudioPlayerScreen(
    controller: AudioPlaybackController,
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    moreMenuActions: List<PopupMenuAction> = emptyList(),
    onOpenFileMenu: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onDragProgress: ((Float) -> Unit)? = null,
    onDraggingChange: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val state by controller.playbackState.collectAsStateWithLifecycle()
    val timerEndMs by controller.sleepTimerEndMs.collectAsStateWithLifecycle()
    AudioPlayerScreen(
        state = state,
        controller = controller,
        timerEndMs = timerEndMs,
        isFavorite = isFavorite,
        onToggleFavorite = onToggleFavorite,
        moreMenuActions = moreMenuActions,
        onOpenFileMenu = onOpenFileMenu,
        onDismiss = onDismiss,
        onDragProgress = onDragProgress,
        onDraggingChange = onDraggingChange,
        onTogglePlayPause = controller::togglePlayPause,
        onSeekTo = controller::seekTo,
        onSeekBy = controller::seekBy,
        onSkipPrevious = controller::skipPrevious,
        onSkipNext = controller::skipNext,
        onToggleShuffle = controller::toggleShuffle,
        onCycleRepeat = controller::cycleRepeat,
        onStopAndClose = {
            controller.stopAndClose()
            onDismiss()
        },
        modifier = modifier
    )
}

@Composable
fun AudioPlayerScreen(
    state: AudioPlaybackState,
    controller: AudioPlaybackController? = null,
    timerEndMs: Long? = null,
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    moreMenuActions: List<PopupMenuAction> = emptyList(),
    onOpenFileMenu: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onDragProgress: ((Float) -> Unit)? = null,
    onDraggingChange: ((Boolean) -> Unit)? = null,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onStopAndClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val haptics = rememberHaptics()
    val currentItem = state.currentItem
    var showFileInfoSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showAudioDevicesSheet by remember { mutableStateOf(false) }
    var showInlineLyrics by remember { mutableStateOf(false) }

    // BackHandler for sheets & lyrics
    BackHandler(enabled = showFileInfoSheet || showQueueSheet || showSleepTimerSheet || showAudioDevicesSheet || showInlineLyrics) {
        when {
            showAudioDevicesSheet -> showAudioDevicesSheet = false
            showSleepTimerSheet -> showSleepTimerSheet = false
            showQueueSheet -> showQueueSheet = false
            showFileInfoSheet -> showFileInfoSheet = false
            else -> showInlineLyrics = false
        }
    }

    // GorillaMusic 1:1 Swipe down to minimize player gesture
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var playerHeightPx by remember { mutableIntStateOf(0) }
    var collapsing by remember { mutableStateOf(false) }

    val animatedOffsetY by animateFloatAsState(
        targetValue = dragOffsetY,
        animationSpec = when {
            isDragging -> tween(0)
            collapsing -> tween(260, easing = FastOutLinearInEasing)
            else -> spring(dampingRatio = 1f, stiffness = 280f)
        },
        label = "dragAnim"
    )

    LaunchedEffect(animatedOffsetY, playerHeightPx) {
        val span = if (playerHeightPx > 0) playerHeightPx * 0.87f else 1f
        onDragProgress?.invoke((animatedOffsetY / span).coerceIn(0f, 1f))
    }
    LaunchedEffect(isDragging) {
        onDraggingChange?.invoke(isDragging)
    }

    val dragFraction = if (playerHeightPx > 0) {
        (animatedOffsetY / playerHeightPx).coerceIn(0f, 1f)
    } else {
        0f
    }
    val backgroundAlpha = 1f - ((dragFraction - 0.5f) * 2f).coerceIn(0f, 1f)

    val anySheetOpen = showFileInfoSheet || showQueueSheet || showSleepTimerSheet || showAudioDevicesSheet || showInlineLyrics
    val dragModifier = if (!anySheetOpen) {
        Modifier.pointerInput(Unit) {
            val velocityTracker = VelocityTracker()
            detectVerticalDragGestures(
                onDragStart = { isDragging = true },
                onDragEnd = {
                    isDragging = false
                    val velocity = velocityTracker.calculateVelocity().y
                    velocityTracker.resetTracking()
                    if (dragOffsetY > size.height * 0.08f || velocity > 250f) {
                        collapsing = true
                        dragOffsetY = size.height.toFloat()
                        onDismiss()
                    } else {
                        dragOffsetY = 0f
                    }
                },
                onDragCancel = {
                    isDragging = false
                    velocityTracker.resetTracking()
                    dragOffsetY = 0f
                },
                onVerticalDrag = { change, dragAmount ->
                    if (dragAmount > 0 || dragOffsetY > 0) {
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                        change.consume()
                    }
                }
            )
        }
    } else Modifier

    val albumArtBitmap = remember(state.embeddedArt) {
        state.embeddedArt?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }
    var stableAlbumArt by remember { mutableStateOf(albumArtBitmap) }
    LaunchedEffect(currentItem?.path, albumArtBitmap) {
        if (albumArtBitmap != null) {
            stableAlbumArt = albumArtBitmap
        } else {
            kotlinx.coroutines.delay(250)
            if (albumArtBitmap == null) {
                stableAlbumArt = null
            }
        }
    }

    // Breathing album art animation matching GorillaMusic
    val artScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1f else 0.96f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 280f),
        label = "artBreathe"
    )

    val bgTop = androidx.compose.ui.graphics.lerp(colors.bg, colors.accent, 0.10f)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0.0f to bgTop,
                    0.45f to colors.bg,
                    1.0f to colors.bg
                )
            )
            .graphicsLayer { alpha = backgroundAlpha }
            .onSizeChanged { playerHeightPx = it.height }
            .then(dragModifier)
    ) {
        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = animatedOffsetY
                    }
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left Column: drag handle + centered artwork card / synced lyrics
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier
                            .padding(top = 2.dp, bottom = 6.dp)
                            .width(48.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(colors.mute.copy(alpha = 0.35f))
                            .clickable(role = Role.Button) {
                                haptics.selectionTick()
                                onDismiss()
                            }
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = showInlineLyrics,
                            transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(200)) },
                            label = "landscapeLyricsArtworkTransition"
                        ) { showLyrics ->
                            if (showLyrics) {
                                val lyricsBoxBg = if (colors.isDark) colors.track else colors.surface
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(lyricsBoxBg)
                                        .border(1.dp, colors.line.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                                        .padding(8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppleInlineLyrics(
                                        currentItem = currentItem,
                                        positionMs = state.positionMs,
                                        onSeekTo = onSeekTo,
                                        accentColor = colors.accent
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .aspectRatio(1f)
                                        .graphicsLayer {
                                            scaleX = artScale
                                            scaleY = artScale
                                        }
                                        .shadow(elevation = 20.dp, shape = RoundedCornerShape(20.dp), spotColor = Color.Black.copy(alpha = 0.65f))
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(Color(0xFF1E1E22))
                                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (albumArtBitmap != null) {
                                        Image(
                                            bitmap = albumArtBitmap,
                                            contentDescription = "Album Art",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else if (currentItem != null) {
                                        FileTypeIconOrThumbnail(
                                            item = currentItem,
                                            width = 140.dp,
                                            height = 140.dp,
                                            cornerRadiusShape = RoundedCornerShape(20.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = FilesIcons.Audio,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.35f),
                                            modifier = Modifier.size(80.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Right Column: Info + Fav/More/Close + SeekBar + Controls + BottomActionBar
                Column(
                    modifier = Modifier
                        .weight(1.15f)
                        .fillMaxHeight()
                        .padding(start = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = currentItem?.name ?: "Unknown Title",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1000)
                            )
                            Text(
                                text = currentItem?.parentDisplayName ?: currentItem?.parentPath ?: "Audio File",
                                fontSize = 13.5.sp,
                                color = colors.mute,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1000)
                            )
                            QualityPill(
                                techInfo = state.techInfo,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        Spacer(Modifier.width(12.dp))

                        FavoriteGlassButton(
                            isFavorite = isFavorite,
                            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 6.dp, bottomEnd = 6.dp, bottomStart = 22.dp),
                            onClick = onToggleFavorite
                        )

                        Spacer(Modifier.width(2.dp))

                        var showMoreMenuLandscape by remember { mutableStateOf(false) }
                        Box {
                            MoreOptionsGlassButton(
                                shape = RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 6.dp),
                                onClick = {
                                    haptics.selectionTick()
                                    showMoreMenuLandscape = true
                                }
                            )

                            val audioFileActions = remember(moreMenuActions) {
                                val items = moreMenuActions.map { action ->
                                    if (action.label.equals("Properties", ignoreCase = true)) {
                                        PopupMenuAction(
                                            label = "File info",
                                            onClick = {
                                                haptics.selectionTick()
                                                showFileInfoSheet = true
                                            }
                                        )
                                    } else {
                                        action
                                    }
                                }.toMutableList()
                                if (items.none { it.label == "File info" }) {
                                    items.add(
                                        PopupMenuAction(
                                            label = "File info",
                                            onClick = {
                                                haptics.selectionTick()
                                                showFileInfoSheet = true
                                            }
                                        )
                                    )
                                }
                                items
                            }

                            if (audioFileActions.isNotEmpty()) {
                                FilesAnchoredPopupMenu(
                                    expanded = showMoreMenuLandscape,
                                    onDismissRequest = { showMoreMenuLandscape = false },
                                    actions = audioFileActions
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    val totalDuration = state.durationMs.coerceAtLeast(1L)
                    SeekBar(
                        positionMs = state.positionMs,
                        durationMs = totalDuration,
                        onSeek = onSeekTo,
                        accent = colors.accent,
                        isPlaying = state.isPlaying,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))

                    MainControlsCard(
                        playback = state,
                        onToggleShuffle = {
                            haptics.selectionTick()
                            onToggleShuffle()
                        },
                        onSkipPrevious = {
                            haptics.selectionTick()
                            onSkipPrevious()
                        },
                        onTogglePlayPause = {
                            haptics.selectionTick()
                            onTogglePlayPause()
                        },
                        onSkipNext = {
                            haptics.selectionTick()
                            onSkipNext()
                        },
                        onCycleRepeat = {
                            haptics.selectionTick()
                            onCycleRepeat()
                        },
                        accent = colors.accent,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))

                    BottomActionBar(
                        isLyricsActive = showInlineLyrics,
                        isDevicesActive = showAudioDevicesSheet,
                        isTimerActive = showSleepTimerSheet || (timerEndMs != null),
                        isQueueActive = showQueueSheet,
                        onToggleLyrics = { showInlineLyrics = !showInlineLyrics },
                        onOpenDevices = { showAudioDevicesSheet = true },
                        onOpenTimer = { showSleepTimerSheet = true },
                        onOpenQueue = { showQueueSheet = true },
                        accentColor = colors.accent,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = animatedOffsetY
                    }
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Drag handle / collapse pill matching GorillaMusic 1:1
                Box(
                    Modifier
                        .padding(top = 4.dp, bottom = 8.dp)
                        .width(48.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.line)
                        .clickable(role = Role.Button) {
                            haptics.selectionTick()
                            onDismiss()
                        }
                )

                // Top Header Row with ExpandMore, "NOW PLAYING" / Queue status, and Close 'X' pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayerTopCirclePill(
                        icon = Icons.Rounded.ExpandMore,
                        contentDescription = "Collapse",
                        iconSize = 24.dp,
                        onClick = onDismiss
                    )

                    Spacer(Modifier.width(12.dp))

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "NOW PLAYING",
                            style = FilesTypography.emphasized.labelSmall,
                            letterSpacing = 1.2.sp,
                            color = colors.mute
                        )
                        val queueSize = state.queue.size
                        if (queueSize > 0) {
                            Text(
                                text = "Song ${state.currentIndex + 1} of $queueSize",
                                style = FilesTypography.labelSmall,
                                color = colors.mute.copy(alpha = 0.8f)
                            )
                        }
                    }

                    Spacer(Modifier.width(12.dp))

                    PlayerTopCirclePill(
                        icon = FilesIcons.Close,
                        contentDescription = "Close",
                        iconSize = 18.dp,
                        onClick = onStopAndClose
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Center Album Art Card or Inline Synced Lyrics (1:1 full available height)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = showInlineLyrics,
                        transitionSpec = {
                            (fadeIn(tween(250)) togetherWith fadeOut(tween(200)))
                                .using(androidx.compose.animation.SizeTransform(clip = false))
                        },
                        contentAlignment = Alignment.Center,
                        label = "lyricsArtworkTransition"
                    ) { showLyrics ->
                        if (showLyrics) {
                            val lyricsBoxBg = if (colors.isDark) colors.track else colors.surface
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(lyricsBoxBg)
                                    .border(1.dp, colors.line.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                                    .padding(8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                AppleInlineLyrics(
                                    currentItem = currentItem,
                                    positionMs = state.positionMs,
                                    onSeekTo = onSeekTo,
                                    accentColor = colors.accent
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .aspectRatio(1f)
                                    .graphicsLayer {
                                        scaleX = artScale
                                        scaleY = artScale
                                    }
                                    .shadow(
                                        elevation = 12.dp,
                                        shape = RoundedCornerShape(20.dp),
                                        ambientColor = Color.Black.copy(alpha = 0.22f),
                                        spotColor = Color.Black.copy(alpha = 0.30f)
                                    )
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color(0xFF1E1E22))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                androidx.compose.animation.Crossfade(
                                    targetState = stableAlbumArt,
                                    animationSpec = tween(300),
                                    label = "appleArtworkCrossfade"
                                ) { art ->
                                    if (art != null) {
                                        Image(
                                            bitmap = art,
                                            contentDescription = "Album Art",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else if (currentItem != null) {
                                        FileTypeIconOrThumbnail(
                                            item = currentItem,
                                            width = 140.dp,
                                            height = 140.dp,
                                            cornerRadiusShape = RoundedCornerShape(20.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = FilesIcons.Audio,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.35f),
                                            modifier = Modifier.size(80.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Track details row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        AnimatedContent(
                            targetState = Triple(
                                currentItem?.path,
                                currentItem?.name ?: "Unknown Title",
                                currentItem?.parentDisplayName ?: currentItem?.parentPath ?: "Audio File"
                            ),
                            transitionSpec = {
                                fadeIn(tween(220, delayMillis = 100)) togetherWith fadeOut(tween(100))
                            },
                            label = "appleMetadataTransition"
                        ) { (_, title, subtitle) ->
                            Column {
                                Text(
                                    text = title,
                                    style = FilesTypography.emphasized.titleLarge.copy(fontSize = 20.sp),
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1000)
                                )
                                Text(
                                    text = subtitle,
                                    style = FilesTypography.bodyMedium,
                                    color = colors.mute,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1000)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .height(24.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            androidx.compose.animation.Crossfade(
                                targetState = state.techInfo,
                                animationSpec = tween(220),
                                label = "qualityPillCrossfade"
                            ) { tech ->
                                QualityPill(techInfo = tech)
                            }
                        }
                    }

                    Spacer(Modifier.width(12.dp))

                    // 1:1 Joined Favorite & 3-Dot Options Capsule from GorillaMusic
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FavoriteGlassButton(
                            isFavorite = isFavorite,
                            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 6.dp, bottomEnd = 6.dp, bottomStart = 22.dp),
                            onClick = onToggleFavorite
                        )

                        Spacer(Modifier.width(2.dp))

                        var showMoreMenu by remember { mutableStateOf(false) }
                        Box {
                            MoreOptionsGlassButton(
                                shape = RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 6.dp),
                                onClick = {
                                    haptics.selectionTick()
                                    showMoreMenu = true
                                }
                            )

                            val audioFileActions = remember(moreMenuActions) {
                                val items = moreMenuActions.map { action ->
                                    if (action.label.equals("Properties", ignoreCase = true)) {
                                        PopupMenuAction(
                                            label = "File info",
                                            onClick = {
                                                haptics.selectionTick()
                                                showFileInfoSheet = true
                                            }
                                        )
                                    } else {
                                        action
                                    }
                                }.toMutableList()
                                if (items.none { it.label == "File info" }) {
                                    items.add(
                                        PopupMenuAction(
                                            label = "File info",
                                            onClick = {
                                                haptics.selectionTick()
                                                showFileInfoSheet = true
                                            }
                                        )
                                    )
                                }
                                items
                            }

                            if (audioFileActions.isNotEmpty()) {
                                FilesAnchoredPopupMenu(
                                    expanded = showMoreMenu,
                                    onDismissRequest = { showMoreMenu = false },
                                    actions = audioFileActions
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // 1:1 Squiggly Animated Seek Bar + Timestamps
                val totalDuration = state.durationMs.coerceAtLeast(1L)
                SeekBar(
                    positionMs = state.positionMs,
                    durationMs = totalDuration,
                    onSeek = onSeekTo,
                    accent = colors.accent,
                    isPlaying = state.isPlaying,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )

                Spacer(Modifier.height(14.dp))

                // Main Controls Card (Frosted Glass Rounded Rectangle border-radius 24dp)
                MainControlsCard(
                    playback = state,
                    onToggleShuffle = {
                        haptics.selectionTick()
                        onToggleShuffle()
                    },
                    onSkipPrevious = {
                        haptics.selectionTick()
                        onSkipPrevious()
                    },
                    onTogglePlayPause = {
                        haptics.selectionTick()
                        onTogglePlayPause()
                    },
                    onSkipNext = {
                        haptics.selectionTick()
                        onSkipNext()
                    },
                    onCycleRepeat = {
                        haptics.selectionTick()
                        onCycleRepeat()
                    },
                    accent = colors.accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )

                Spacer(Modifier.height(12.dp))

                // Bottom Action Bar (4 animated expanding buttons matching GorillaMusic 1:1)
                BottomActionBar(
                    isLyricsActive = showInlineLyrics,
                    isDevicesActive = showAudioDevicesSheet,
                    isTimerActive = showSleepTimerSheet || (timerEndMs != null),
                    isQueueActive = showQueueSheet,
                    onToggleLyrics = { showInlineLyrics = !showInlineLyrics },
                    onOpenDevices = { showAudioDevicesSheet = true },
                    onOpenTimer = { showSleepTimerSheet = true },
                    onOpenQueue = { showQueueSheet = true },
                    accentColor = colors.accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )

                Spacer(Modifier.height(6.dp))
            }
        }
    }

    // Up Next Queue Sheet
    if (showQueueSheet && controller != null) {
        QueueSheet(
            controller = controller,
            onDismiss = { showQueueSheet = false }
        )
    }

    // Sleep Timer Sheet
    if (showSleepTimerSheet && controller != null) {
        SleepTimerSheet(
            controller = controller,
            onDismiss = { showSleepTimerSheet = false }
        )
    }

    // Connected Devices Sheet
    if (showAudioDevicesSheet) {
        AudioDevicesSheet(
            onDismiss = { showAudioDevicesSheet = false }
        )
    }

    // Detailed Track Info Sheet (no edit tags per user instruction)
    if (showFileInfoSheet && currentItem != null) {
        TrackInfoSheet(
            item = currentItem,
            techInfo = state.techInfo,
            durationMs = state.durationMs,
            albumArt = albumArtBitmap,
            onDismiss = { showFileInfoSheet = false }
        )
    }
}

@Composable
private fun BlurredArtworkBackground(
    bitmap: ImageBitmap?,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    Box(modifier = modifier.fillMaxSize().background(Color(0xFF0F0F12))) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.35f
                        scaleY = 1.35f
                    }
                    .blur(64.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                    .alpha(0.52f)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                colors.accent.copy(alpha = 0.32f),
                                colors.c1Green.copy(alpha = 0.16f),
                                Color(0xFF0F0F12)
                            ),
                            radius = 1200f
                        )
                    )
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.35f),
                            Color.Black.copy(alpha = 0.20f),
                            Color.Black.copy(alpha = 0.85f)
                        )
                    )
                )
        )
    }
}

@Composable
private fun QualityPill(
    techInfo: AudioTechInfo?,
    modifier: Modifier = Modifier
) {
    val segments = buildList {
        if (techInfo != null) {
            val fmt = techInfo.format.ifBlank { "AUDIO" }.uppercase()
            if (techInfo.bitDepth > 0) {
                add("${techInfo.bitDepth}-bit $fmt")
            } else {
                add(fmt)
            }
            if (techInfo.bitrateKbps > 0) {
                add("${techInfo.bitrateKbps} kbps")
            }
        }
    }.joinToString(" · ")

    if (segments.isNotBlank()) {
        val colors = FilesTheme.colors
        val pillSurface = if (colors.isDark) colors.track else colors.surface
        Box(
            modifier = modifier
                .pressScale(scale = 0.94f)
                .clip(CircleShape)
                .background(pillSurface)
                .border(1.dp, colors.line.copy(alpha = 0.55f), CircleShape)
                .padding(horizontal = 10.dp, vertical = 3.dp)
        ) {
            Text(
                text = segments,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = colors.mute
            )
        }
    }
}

@Composable
private fun PlayerTopCirclePill(
    icon: ImageVector,
    contentDescription: String,
    iconSize: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val pillSurface = if (colors.isDark) colors.track else colors.surface
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "topPillScale"
    )
    val corner by animateDpAsState(
        targetValue = if (pressed) 12.dp else 20.dp,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "topPillCorner"
    )
    val pillShape = RoundedCornerShape(corner)
    Box(
        modifier = modifier
            .size(40.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(pillShape)
            .background(pillSurface)
            .border(1.dp, colors.line.copy(alpha = 0.55f), pillShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = colors.ink,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
private fun FavoriteGlassButton(
    isFavorite: Boolean,
    onClick: () -> Unit,
    shape: RoundedCornerShape = RoundedCornerShape(percent = 50),
    modifier: Modifier = Modifier
) {
    val scale = remember { Animatable(1f) }
    var isFirstLaunch by remember { mutableStateOf(true) }

    LaunchedEffect(isFavorite) {
        if (isFirstLaunch) {
            isFirstLaunch = false
            return@LaunchedEffect
        }
        scale.animateTo(
            targetValue = 1.25f,
            animationSpec = FilesMotionScheme.fastSpatialSpec()
        )
        scale.animateTo(
            targetValue = 1f,
            animationSpec = FilesMotionScheme.defaultSpatialSpec()
        )
    }

    val colors = FilesTheme.colors
    val pillSurface = if (colors.isDark) colors.track else colors.surface
    Box(
        modifier = modifier
            .size(44.dp)
            .playerPressClickable() {
                onClick()
            }
            .clip(shape)
            .background(pillSurface)
            .border(1.dp, colors.line.copy(alpha = 0.55f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = "Favorite",
            tint = if (isFavorite) colors.danger else colors.ink,
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
        )
    }
}

@Composable
private fun MoreOptionsGlassButton(
    onClick: () -> Unit,
    shape: RoundedCornerShape = RoundedCornerShape(percent = 50),
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val pillSurface = if (colors.isDark) colors.track else colors.surface
    Box(
        modifier = modifier
            .size(44.dp)
            .playerPressClickable() {
                onClick()
            }
            .clip(shape)
            .background(pillSurface)
            .border(1.dp, colors.line.copy(alpha = 0.55f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.MoreVert,
            contentDescription = "More options",
            tint = colors.ink,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    accent: Color,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableFloatStateOf(0f) }
    var pendingSeekMs by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(pendingSeekMs, positionMs) {
        val target = pendingSeekMs ?: return@LaunchedEffect
        if (kotlin.math.abs(positionMs - target) <= 1000L) {
            pendingSeekMs = null
        } else {
            delay(600L)
            if (pendingSeekMs == target) {
                pendingSeekMs = null
            }
        }
    }

    val dur = durationMs.coerceAtLeast(1L).toFloat()
    val effectivePositionMs = when {
        isScrubbing -> scrubPositionMs.toLong()
        pendingSeekMs != null -> pendingSeekMs!!
        else -> positionMs
    }

    val colors = FilesTheme.colors
    Column(modifier) {
        SquigglySlider(
            value = effectivePositionMs.toFloat(),
            onValueChange = {
                isScrubbing = true
                pendingSeekMs = null
                scrubPositionMs = it
            },
            onValueChangeFinished = {
                val targetMs = it.toLong()
                isScrubbing = false
                pendingSeekMs = targetMs
                onSeek(targetMs)
            },
            valueRange = 0f..dur,
            colors = SliderDefaults.colors(
                activeTrackColor = accent,
                inactiveTrackColor = colors.track,
            ),
            isPlaying = isPlaying,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, start = 4.dp, end = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = FileFormatters.formatDurationMmSs(effectivePositionMs),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.mute,
            )
            Text(
                text = FileFormatters.formatDurationMmSs(durationMs),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.mute,
            )
        }
    }
}

@Composable
fun SquigglySlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: ((Float) -> Unit)? = null,
    colors: SliderColors = SliderDefaults.colors(),
    isPlaying: Boolean = true,
) {
    val primaryColor = colors.activeTrackColor
    val inactiveColor = colors.inactiveTrackColor

    var isDragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(value) }

    val currentValue = if (isDragging) dragPosition else value
    val duration = valueRange.endInclusive - valueRange.start
    val position = currentValue - valueRange.start

    var phaseOffset by remember { mutableFloatStateOf(0f) }
    var heightFraction by remember { mutableFloatStateOf(if (isPlaying) 1f else 0f) }

    val scope = rememberCoroutineScope()

    val waveLength = 80f
    val lineAmplitude = 6f
    val phaseSpeed = 24f
    val transitionPeriods = 1.5f
    val minWaveEndpoint = 0f
    val matchedWaveEndpoint = 1f
    val transitionEnabled = true

    LaunchedEffect(isPlaying, isDragging) {
        scope.launch {
            val shouldFlatten = !isPlaying || isDragging
            val targetHeight = if (shouldFlatten) 0f else 1f
            val animDuration = if (shouldFlatten) 150 else 200
            val startDelay = if (shouldFlatten) 0L else 30L

            delay(startDelay)

            val animator = Animatable(heightFraction)
            animator.animateTo(
                targetValue = targetHeight,
                animationSpec = tween(
                    durationMillis = animDuration,
                    easing = LinearEasing,
                ),
            ) {
                heightFraction = this.value
            }
        }
    }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect

        var lastFrameTime = withFrameMillis { it }
        while (isActive) {
            withFrameMillis { frameTimeMillis ->
                val deltaTime = (frameTimeMillis - lastFrameTime) / 1000f
                phaseOffset += deltaTime * phaseSpeed
                phaseOffset %= waveLength
                lastFrameTime = frameTimeMillis
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .then(
                if (enabled) {
                    Modifier
                        .pointerInput(valueRange) {
                            detectTapGestures { offset ->
                                val newPosition = (offset.x / size.width) * duration
                                val mappedValue = valueRange.start + newPosition.coerceIn(0f, duration)
                                onValueChange(mappedValue)
                                onValueChangeFinished?.invoke(mappedValue)
                            }
                        }
                        .pointerInput(valueRange) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    isDragging = true
                                    val newPosition = (offset.x / size.width) * duration
                                    dragPosition = valueRange.start + newPosition.coerceIn(0f, duration)
                                    onValueChange(dragPosition)
                                },
                                onDragEnd = {
                                    isDragging = false
                                    onValueChangeFinished?.invoke(dragPosition)
                                },
                                onDragCancel = {
                                    isDragging = false
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val newPosition = (change.position.x / size.width) * duration
                                    dragPosition = valueRange.start + newPosition.coerceIn(0f, duration)
                                    onValueChange(dragPosition)
                                },
                            )
                        }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp),
        ) {
            val strokeWidth = 5.dp.toPx()
            val progress = if (duration > 0f) (position / duration).coerceIn(0f, 1f) else 0f
            val totalWidth = size.width
            val totalProgressPx = totalWidth * progress
            val centerY = size.height / 2f

            val waveProgressPx = if (!transitionEnabled || progress > matchedWaveEndpoint) {
                totalWidth * progress
            } else {
                val t = (progress / matchedWaveEndpoint).coerceIn(0f, 1f)
                totalWidth * (minWaveEndpoint + (matchedWaveEndpoint - minWaveEndpoint) * t)
            }

            fun computeAmplitude(x: Float, sign: Float): Float {
                return if (transitionEnabled) {
                    val length = transitionPeriods * waveLength
                    val coeff = ((waveProgressPx + length / 2f - x) / length).coerceIn(0f, 1f)
                    sign * heightFraction * lineAmplitude * coeff
                } else {
                    sign * heightFraction * lineAmplitude
                }
            }

            val path = Path()
            val waveStart = -phaseOffset - waveLength / 2f
            val waveEnd = if (transitionEnabled) totalWidth else waveProgressPx

            path.moveTo(waveStart, centerY)

            var currentX = waveStart
            var waveSign = 1f
            var currentAmp = computeAmplitude(currentX, waveSign)
            val dist = waveLength / 2f

            while (currentX < waveEnd) {
                waveSign = -waveSign
                val nextX = currentX + dist
                val midX = currentX + dist / 2f
                val nextAmp = computeAmplitude(nextX, waveSign)

                path.cubicTo(
                    midX,
                    centerY + currentAmp,
                    midX,
                    centerY + nextAmp,
                    nextX,
                    centerY + nextAmp,
                )

                currentAmp = nextAmp
                currentX = nextX
            }

            val clipTop = lineAmplitude + strokeWidth
            val capRadius = strokeWidth / 2f

            fun drawPathSegment(startX: Float, endX: Float, color: Color) {
                if (endX <= startX) return
                clipRect(
                    left = startX,
                    top = centerY - clipTop,
                    right = endX,
                    bottom = centerY + clipTop,
                ) {
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                }
            }

            drawPathSegment(0f, totalProgressPx, primaryColor)
            drawPathSegment(totalProgressPx, totalWidth, inactiveColor)

            fun getWaveY(x: Float): Float {
                val phase = (x - waveStart) / waveLength
                val waveCycle = phase - kotlin.math.floor(phase)
                val waveValue = kotlin.math.cos(waveCycle * 2f * kotlin.math.PI.toFloat())

                val ampCoeff = if (transitionEnabled) {
                    val length = transitionPeriods * waveLength
                    ((waveProgressPx + length / 2f - x) / length).coerceIn(0f, 1f)
                } else {
                    1f
                }

                return centerY + waveValue * lineAmplitude * heightFraction * ampCoeff
            }

            drawCircle(
                color = primaryColor,
                radius = capRadius,
                center = Offset(0f, getWaveY(0f)),
            )

            val endWaveY = getWaveY(totalWidth)
            clipRect(
                left = totalWidth,
                top = centerY - clipTop,
                right = totalWidth + capRadius,
                bottom = centerY + clipTop,
            ) {
                drawCircle(
                    color = inactiveColor,
                    radius = capRadius,
                    center = Offset(totalWidth, endWaveY),
                )
            }

            val barHalfHeight = (lineAmplitude + strokeWidth)
            val barWidth = 5.dp.toPx()

            if (barHalfHeight > 0.5f) {
                drawLine(
                    color = primaryColor,
                    start = Offset(totalProgressPx, centerY - barHalfHeight),
                    end = Offset(totalProgressPx, centerY + barHalfHeight),
                    strokeWidth = barWidth,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun MainControlsCard(
    playback: AudioPlaybackState,
    onToggleShuffle: () -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onCycleRepeat: () -> Unit,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val pillSurface = if (colors.isDark) colors.track else colors.surface
    val skipBtnBg = if (colors.isDark) colors.surface else colors.track
    val shape = FilesShapes.StorageCard
    Box(
        modifier = modifier
            .clip(shape)
            .background(pillSurface)
            .border(1.dp, colors.line.copy(alpha = 0.55f), shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 18.dp, bottom = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Shuffle (M3E active squircle container + press morph)
            val shuffleActive = playback.shuffle
            val shuffleInteraction = remember { MutableInteractionSource() }
            val shufflePressed by shuffleInteraction.collectIsPressedAsState()
            val shuffleScale by animateFloatAsState(
                targetValue = if (shufflePressed) 0.90f else 1f,
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "shuffleScale"
            )
            val shuffleCorner by animateDpAsState(
                targetValue = when {
                    shufflePressed -> 12.dp
                    shuffleActive -> 14.dp
                    else -> 22.dp
                },
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "shuffleCorner"
            )
            val shuffleShape = RoundedCornerShape(shuffleCorner)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .graphicsLayer {
                        scaleX = shuffleScale
                        scaleY = shuffleScale
                    }
                    .clip(shuffleShape)
                    .background(if (shuffleActive) accent.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable(
                        interactionSource = shuffleInteraction,
                        indication = ripple(),
                        role = Role.Button,
                        onClick = onToggleShuffle
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = "Shuffle",
                    tint = if (shuffleActive) accent else colors.mute,
                    modifier = Modifier.size(22.dp)
                )
            }

            // Previous (M3E shape-morphing + spring press)
            val canSkipPrevious = playback.currentIndex > 0 || playback.repeatMode == Player.REPEAT_MODE_ALL
            val prevInteraction = remember { MutableInteractionSource() }
            val prevPressed by prevInteraction.collectIsPressedAsState()
            val prevScale by animateFloatAsState(
                targetValue = if (prevPressed && canSkipPrevious) 0.92f else 1f,
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "prevScale"
            )
            val prevCorner by animateDpAsState(
                targetValue = if (prevPressed && canSkipPrevious) 14.dp else 26.dp,
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "prevCorner"
            )
            val prevShape = RoundedCornerShape(prevCorner)
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .graphicsLayer {
                        scaleX = prevScale
                        scaleY = prevScale
                    }
                    .clip(prevShape)
                    .background(skipBtnBg)
                    .clickable(
                        interactionSource = prevInteraction,
                        indication = ripple(),
                        enabled = canSkipPrevious,
                        role = Role.Button,
                        onClick = onSkipPrevious
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous",
                    tint = if (canSkipPrevious) colors.ink else colors.mute.copy(alpha = 0.45f),
                    modifier = Modifier.size(28.dp)
                )
            }

            // Play/Pause Hero (M3E shape-morphing Circle <-> Squircle + spring press)
            val playInteraction = remember { MutableInteractionSource() }
            val playPressed by playInteraction.collectIsPressedAsState()
            val playScale by animateFloatAsState(
                targetValue = if (playPressed) 0.94f else 1f,
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "playScale"
            )
            val playCorner by animateDpAsState(
                targetValue = when {
                    playPressed -> 14.dp
                    playback.isPlaying -> 20.dp
                    else -> 32.dp
                },
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "playCorner"
            )
            val playWidth by animateDpAsState(
                targetValue = if (playback.isPlaying) 74.dp else 64.dp,
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "playWidth"
            )
            val playShape = RoundedCornerShape(playCorner)
            Box(
                modifier = Modifier
                    .width(playWidth)
                    .height(64.dp)
                    .graphicsLayer {
                        scaleX = playScale
                        scaleY = playScale
                    }
                    .clip(playShape)
                    .background(accent)
                    .clickable(
                        interactionSource = playInteraction,
                        indication = ripple(),
                        role = Role.Button,
                        onClick = onTogglePlayPause
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playback.isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(32.dp)
                )
            }

            // Next (M3E shape-morphing + spring press)
            val canSkipNext = playback.queue.isEmpty() || playback.currentIndex < playback.queue.lastIndex
            val nextInteraction = remember { MutableInteractionSource() }
            val nextPressed by nextInteraction.collectIsPressedAsState()
            val nextScale by animateFloatAsState(
                targetValue = if (nextPressed && canSkipNext) 0.92f else 1f,
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "nextScale"
            )
            val nextCorner by animateDpAsState(
                targetValue = if (nextPressed && canSkipNext) 14.dp else 26.dp,
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "nextCorner"
            )
            val nextShape = RoundedCornerShape(nextCorner)
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .graphicsLayer {
                        scaleX = nextScale
                        scaleY = nextScale
                    }
                    .clip(nextShape)
                    .background(skipBtnBg)
                    .clickable(
                        interactionSource = nextInteraction,
                        indication = ripple(),
                        enabled = canSkipNext,
                        role = Role.Button,
                        onClick = onSkipNext
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    tint = if (canSkipNext) colors.ink else colors.mute.copy(alpha = 0.45f),
                    modifier = Modifier.size(28.dp)
                )
            }

            // Repeat (M3E active squircle container + press morph)
            val repeatIcon = if (playback.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat
            val repeatActive = playback.repeatMode != Player.REPEAT_MODE_OFF
            val repeatInteraction = remember { MutableInteractionSource() }
            val repeatPressed by repeatInteraction.collectIsPressedAsState()
            val repeatScale by animateFloatAsState(
                targetValue = if (repeatPressed) 0.90f else 1f,
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "repeatScale"
            )
            val repeatCorner by animateDpAsState(
                targetValue = when {
                    repeatPressed -> 12.dp
                    repeatActive -> 14.dp
                    else -> 22.dp
                },
                animationSpec = FilesMotionScheme.fastSpatialSpec(),
                label = "repeatCorner"
            )
            val repeatShape = RoundedCornerShape(repeatCorner)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .graphicsLayer {
                        scaleX = repeatScale
                        scaleY = repeatScale
                    }
                    .clip(repeatShape)
                    .background(if (repeatActive) accent.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable(
                        interactionSource = repeatInteraction,
                        indication = ripple(),
                        role = Role.Button,
                        onClick = onCycleRepeat
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = repeatIcon,
                    contentDescription = "Repeat",
                    tint = if (repeatActive) accent else colors.mute,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun BottomActionBar(
    isLyricsActive: Boolean,
    isDevicesActive: Boolean,
    isTimerActive: Boolean,
    isQueueActive: Boolean,
    onToggleLyrics: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenTimer: () -> Unit,
    onOpenQueue: () -> Unit,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val pillSurface = if (colors.isDark) colors.track else colors.surface
    val haptics = rememberHaptics()
    val inactiveColor = colors.mute
    val barShape = RoundedCornerShape(34.dp)

    Box(
        modifier = modifier
            .height(66.dp)
            .clip(barShape)
            .background(pillSurface)
            .border(1.dp, colors.line.copy(alpha = 0.55f), barShape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(7.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 1. Up Next
            BottomExpandingActionButton(
                label = "Up Next",
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                isActive = isQueueActive,
                accentColor = accentColor,
                inactiveColor = inactiveColor,
                onClick = {
                    haptics.selectionTick()
                    onOpenQueue()
                }
            )

            // 2. Connected Devices
            BottomExpandingActionButton(
                label = "Connected Devices",
                icon = Icons.Rounded.Speaker,
                isActive = isDevicesActive,
                accentColor = accentColor,
                inactiveColor = inactiveColor,
                onClick = {
                    haptics.selectionTick()
                    onOpenDevices()
                }
            )

            // 3. Sleep Timer
            BottomExpandingActionButton(
                label = "Sleep Timer",
                icon = Icons.Rounded.Schedule,
                isActive = isTimerActive,
                accentColor = accentColor,
                inactiveColor = inactiveColor,
                onClick = {
                    haptics.selectionTick()
                    onOpenTimer()
                }
            )

            // 4. Lyrics
            BottomExpandingActionButton(
                label = "Lyrics",
                icon = Icons.Rounded.Lyrics,
                isActive = isLyricsActive,
                accentColor = accentColor,
                inactiveColor = inactiveColor,
                onClick = {
                    haptics.selectionTick()
                    onToggleLyrics()
                }
            )
        }
    }
}

@Composable
private fun RowScope.BottomExpandingActionButton(
    label: String,
    icon: ImageVector,
    isActive: Boolean,
    accentColor: Color,
    inactiveColor: Color,
    onClick: () -> Unit
) {
    val weight by animateFloatAsState(
        targetValue = if (isActive) 3.6f else 1f,
        animationSpec = FilesMotionScheme.defaultSpatialSpec(),
        label = "segWeight_$label"
    )
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "segPressScale_$label"
    )
    val buttonCorner by animateDpAsState(
        targetValue = if (pressed) 14.dp else 26.dp,
        animationSpec = FilesMotionScheme.fastSpatialSpec(),
        label = "segCorner_$label"
    )
    val buttonShape = RoundedCornerShape(buttonCorner)
    val tint = if (isActive) accentColor else inactiveColor
    val backgroundColor = if (isActive) accentColor.copy(alpha = 0.16f) else Color.Transparent
    val borderColor = if (isActive) accentColor.copy(alpha = 0.40f) else Color.Transparent
    Box(
        modifier = Modifier
            .weight(weight)
            .fillMaxHeight()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(buttonShape)
            .background(backgroundColor)
            .border(1.dp, borderColor, buttonShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
            AnimatedVisibility(
                visible = isActive,
                enter = fadeIn(tween(250, delayMillis = 60)) + androidx.compose.animation.expandHorizontally(
                    animationSpec = tween(350, easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)),
                    expandFrom = Alignment.Start
                ),
                exit = fadeOut(tween(150)) + androidx.compose.animation.shrinkHorizontally(
                    animationSpec = tween(250, easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)),
                    shrinkTowards = Alignment.Start
                )
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = label,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.SansSerif,
                        color = tint,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip
                    )
                }
            }
        }
    }
}

private val onlineLyricsCache = ConcurrentHashMap<String, String>()

private fun cleanTrackTitle(title: String, artist: String): String {
    var t = title
    val a = artist.trim()
    if (a.isNotEmpty() && t.startsWith(a, ignoreCase = true)) {
        t = t.substring(a.length).trim()
        if (t.startsWith("-") || t.startsWith("–") || t.startsWith(":")) {
            t = t.substring(1).trim()
        }
    }
    return t
        .replace(Regex("^\\d+\\s*[-–.]?\\s*"), "")
        .replace(Regex("\\(.*?\\)"), "")
        .replace(Regex("\\[.*?\\]"), "")
        .trim()
}

private fun cleanArtistName(artist: String): String {
    return artist
        .replace(Regex(",.*"), "")
        .replace(Regex("/.*"), "")
        .trim()
}

private fun httpGet(urlStr: String, timeoutMs: Int = 6000): String? {
    return runCatching {
        val url = URL(urlStr)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile)")
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
        }
        try {
            if (conn.responseCode == 200) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}

private fun tryLrcLibExact(artist: String, title: String, album: String, durationSec: Int): String? {
    if (durationSec <= 0 || title.isBlank()) return null
    val encArtist = URLEncoder.encode(artist, StandardCharsets.UTF_8.name())
    val encTitle = URLEncoder.encode(title, StandardCharsets.UTF_8.name())
    val encAlbum = URLEncoder.encode(album, StandardCharsets.UTF_8.name())
    val durations = listOf(durationSec, durationSec + 3, durationSec - 3)
    for (dur in durations) {
        val urlStr = "https://lrclib.net/api/get?artist_name=$encArtist&track_name=$encTitle&album_name=$encAlbum&duration=$dur"
        val body = httpGet(urlStr, timeoutMs = 4000) ?: continue
        val json = runCatching { JSONObject(body) }.getOrNull() ?: continue
        val synced = json.optString("syncedLyrics", "")
        if (synced.isNotBlank() && synced != "null") return synced
        val plain = json.optString("plainLyrics", "")
        if (plain.isNotBlank() && plain != "null") return plain
    }
    return null
}

private fun tryYouLyPlus(title: String, artist: String, durationSec: Int): String? {
    if (title.isBlank()) return null
    val encTitle = URLEncoder.encode(title, StandardCharsets.UTF_8.name())
    val encArtist = URLEncoder.encode(artist, StandardCharsets.UTF_8.name())
    val servers = listOf(
        "https://lyricsplus.prjktla.my.id",
        "https://lyricsplus.atomix.one",
        "https://lyricsplus.binimum.org"
    )
    for (server in servers) {
        val urlStr = "$server/v2/lyrics/get?title=$encTitle&artist=$encArtist&duration=$durationSec"
        val body = httpGet(urlStr, timeoutMs = 2500) ?: continue
        val json = runCatching { JSONObject(body) }.getOrNull() ?: continue
        val lyrics = json.optString("lyrics", "")
        if (lyrics.isNotBlank() && lyrics != "null") return lyrics
        val synced = json.optString("synced", "")
        if (synced.isNotBlank() && synced != "null") return synced
    }
    return null
}

private fun tryLrcLibSearch(query: String): String? {
    if (query.isBlank()) return null
    val encQuery = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
    val urlStr = "https://lrclib.net/api/search?q=$encQuery"
    val body = httpGet(urlStr, timeoutMs = 5000) ?: return null
    val array = runCatching { JSONArray(body) }.getOrNull() ?: return null
    for (i in 0 until array.length()) {
        val item = array.getJSONObject(i)
        val synced = item.optString("syncedLyrics", "")
        if (synced.isNotBlank() && synced != "null") return synced
        val plain = item.optString("plainLyrics", "")
        if (plain.isNotBlank() && plain != "null") return plain
    }
    return null
}

private fun fetchOnlineLyrics(rawTitle: String, rawArtist: String, rawAlbum: String, durationSec: Int): String? {
    val cleanArtist = cleanArtistName(rawArtist)
    val cleanTitle = cleanTrackTitle(rawTitle, cleanArtist)
    val cacheKey = "$cleanArtist|$cleanTitle|$durationSec"
    val cached = onlineLyricsCache[cacheKey]
    if (cached != null) return cached.ifBlank { null }

    // 1. Try LRCLIB exact match with duration
    val exact = tryLrcLibExact(cleanArtist, cleanTitle, rawAlbum, durationSec)
    if (!exact.isNullOrBlank()) {
        onlineLyricsCache[cacheKey] = exact
        return exact
    }

    // 2. Try LRCLIB search directly (fastest and most reliable online provider)
    val searchQuery = if (cleanArtist.isNotBlank()) "$cleanArtist $cleanTitle" else cleanTitle
    val searchResult = tryLrcLibSearch(searchQuery)
    if (!searchResult.isNullOrBlank()) {
        onlineLyricsCache[cacheKey] = searchResult
        return searchResult
    }

    // 3. Fallback: LRCLIB search with title only
    if (cleanArtist.isNotBlank()) {
        val titleOnlyResult = tryLrcLibSearch(cleanTitle)
        if (!titleOnlyResult.isNullOrBlank()) {
            onlineLyricsCache[cacheKey] = titleOnlyResult
            return titleOnlyResult
        }
    }

    // 4. Try YouLyPlus KPoe multi-server API (matches GorillaMusic) with short timeout
    val youLy = tryYouLyPlus(cleanTitle, cleanArtist, durationSec)
    if (!youLy.isNullOrBlank()) {
        onlineLyricsCache[cacheKey] = youLy
        return youLy
    }

    onlineLyricsCache[cacheKey] = ""
    return null
}

@Composable
private fun AppleInlineLyrics(
    currentItem: FileItem?,
    positionMs: Long,
    onSeekTo: (Long) -> Unit,
    accentColor: Color
) {
    val haptics = rememberHaptics()
    var parsedLyrics by remember { mutableStateOf<List<LyricsEntry>>(emptyList()) }
    var rawTextLyrics by remember { mutableStateOf<String?>(null) }
    var isLoadingLyrics by remember { mutableStateOf(false) }
    var loadedPath by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(currentItem?.path) {
        val path = currentItem?.path ?: return@LaunchedEffect
        if (loadedPath == path) return@LaunchedEffect
        loadedPath = path
        isLoadingLyrics = true
        try {
            val lrcText = withContext(Dispatchers.IO) {
                val file = File(path)
                val baseWithoutExt = file.name.substringBeforeLast('.')
                val candidateLrc = File(file.parentFile, "$baseWithoutExt.lrc")
                val candidateLrc2 = File(file.parentFile, "${file.name}.lrc")
                val candidateTxt = File(file.parentFile, "$baseWithoutExt.txt")
                val localLrc = when {
                    candidateLrc.exists() && candidateLrc.canRead() -> candidateLrc.readText()
                    candidateLrc2.exists() && candidateLrc2.canRead() -> candidateLrc2.readText()
                    candidateTxt.exists() && candidateTxt.canRead() -> candidateTxt.readText()
                    else -> null
                }
                if (!localLrc.isNullOrBlank()) {
                    return@withContext localLrc
                }

                var embeddedLyrics: String? = null
                var tagTitle: String? = null
                var tagArtist: String? = null
                var tagAlbum: String? = null
                var durationSec = 0

                runCatching {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(path)
                        tagTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                        tagArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        tagAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                        val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        durationSec = (durMs / 1000L).toInt()
                    } finally {
                        runCatching { retriever.release() }
                    }
                }

                runCatching {
                    val extractor = android.media.MediaExtractor()
                    extractor.setDataSource(path)
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        for (key in listOf("lyrics", "lyric", "com.apple.iTunes.LYRICS")) {
                            if (fmt.containsKey(key)) {
                                val str = fmt.getString(key)
                                if (!str.isNullOrBlank()) {
                                    embeddedLyrics = str
                                    break
                                }
                            }
                        }
                        if (!embeddedLyrics.isNullOrBlank()) break
                    }
                    extractor.release()
                }

                if (!embeddedLyrics.isNullOrBlank()) {
                    return@withContext embeddedLyrics
                }

                val finalTitle = if (!tagTitle.isNullOrBlank()) {
                    tagTitle
                } else if (baseWithoutExt.contains(" - ")) {
                    baseWithoutExt.substringAfter(" - ").trim()
                } else {
                    baseWithoutExt
                }

                val finalArtist = if (!tagArtist.isNullOrBlank()) {
                    tagArtist
                } else if (baseWithoutExt.contains(" - ")) {
                    baseWithoutExt.substringBefore(" - ").trim()
                } else {
                    ""
                }

                fetchOnlineLyrics(
                    rawTitle = finalTitle,
                    rawArtist = finalArtist,
                    rawAlbum = tagAlbum.orEmpty(),
                    durationSec = durationSec
                )
            }
            if (!lrcText.isNullOrBlank()) {
                val entries = LyricsParser.parseLyrics(lrcText)
                if (entries.isNotEmpty()) {
                    parsedLyrics = entries
                    rawTextLyrics = null
                } else {
                    parsedLyrics = emptyList()
                    rawTextLyrics = lrcText
                }
            } else {
                parsedLyrics = emptyList()
                rawTextLyrics = null
            }
        } finally {
            isLoadingLyrics = false
        }
    }

    when {
        isLoadingLyrics -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    com.example.files.core.designsystem.component.FilesLoadingIndicator(
                        color = accentColor,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Searching lyrics…",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.70f)
                    )
                }
            }
        }
        parsedLyrics.isNotEmpty() -> {
            AppleLyrics(
                entries = parsedLyrics,
                positionMs = positionMs,
                onSeekTo = onSeekTo,
                accentColor = accentColor
            )
        }
        !rawTextLyrics.isNullOrBlank() -> {
            ApplePlainLyrics(
                text = rawTextLyrics.orEmpty(),
                accent = accentColor
            )
        }
        else -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.35f),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "No lyrics found",
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                    Text(
                        text = "Searched local files & online lyrics",
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.35f),
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

/** Top+bottom transparency fade matching GorillaMusic / Apple Music */
private fun Modifier.lyricsFadingEdge(vertical: Dp) = graphicsLayer(alpha = 0.99f)
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color.Black),
                startY = 0f,
                endY = vertical.toPx(),
            ),
            blendMode = BlendMode.DstIn,
        )
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Black, Color.Transparent),
                startY = size.height - vertical.toPx(),
                endY = size.height,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

/**
 * 1:1 Port of GorillaMusic's AppleLyrics synced lyrics renderer
 */
@Composable
private fun AppleLyrics(
    entries: List<LyricsEntry>,
    positionMs: Long,
    onSeekTo: (Long) -> Unit,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val haptics = rememberHaptics()
    val lazyListState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val activeIndex = remember(positionMs, entries) {
        val idx = entries.indexOfLast { it.timeMs <= positionMs }
        if (idx >= 0) idx else 0
    }

    LaunchedEffect(activeIndex) {
        if (activeIndex in entries.indices) {
            val itemInfo = lazyListState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex }
            if (itemInfo != null) {
                val viewportHeight = lazyListState.layoutInfo.viewportEndOffset - lazyListState.layoutInfo.viewportStartOffset
                val center = lazyListState.layoutInfo.viewportStartOffset + (viewportHeight / 2)
                val itemCenter = itemInfo.offset + itemInfo.size / 2
                val offset = itemCenter - center
                if (kotlin.math.abs(offset) > 10) {
                    lazyListState.animateScrollBy(
                        value = offset.toFloat(),
                        animationSpec = tween(durationMillis = 1000)
                    )
                }
            } else {
                lazyListState.animateScrollToItem(activeIndex)
            }
        }
    }

    BoxWithConstraints(
        contentAlignment = Alignment.TopCenter,
        modifier = modifier
            .fillMaxSize()
            .padding(bottom = 8.dp)
    ) {
        val listHeight = maxHeight
        LazyColumn(
            state = lazyListState,
            contentPadding = PaddingValues(top = listHeight / 3, bottom = listHeight / 2),
            modifier = Modifier
                .fillMaxSize()
                .lyricsFadingEdge(vertical = 48.dp)
        ) {
            itemsIndexed(
                items = entries,
                key = { index, item -> "$index-${item.timeMs}" }
            ) { index, item ->
                val isActive = index == activeIndex
                AppleLyricsLine(
                    entry = item,
                    isActive = isActive,
                    distanceFromCurrent = kotlin.math.abs(index - activeIndex),
                    accentColor = accentColor,
                    onClick = {
                        haptics.selectionTick()
                        onSeekTo(item.timeMs)
                        scope.launch {
                            val itemInfo = lazyListState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                            if (itemInfo != null) {
                                val viewportHeight = lazyListState.layoutInfo.viewportEndOffset - lazyListState.layoutInfo.viewportStartOffset
                                val center = lazyListState.layoutInfo.viewportStartOffset + (viewportHeight / 2)
                                val itemCenter = itemInfo.offset + itemInfo.size / 2
                                val offset = itemCenter - center
                                if (kotlin.math.abs(offset) > 10) {
                                    lazyListState.animateScrollBy(
                                        value = offset.toFloat(),
                                        animationSpec = tween(durationMillis = 1000)
                                    )
                                }
                            } else {
                                lazyListState.animateScrollToItem(index)
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun AppleLyricsLine(
    entry: LyricsEntry,
    isActive: Boolean,
    distanceFromCurrent: Int,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val targetAlpha = when {
        isActive -> 1f
        distanceFromCurrent == 1 -> 0.65f
        distanceFromCurrent == 2 -> 0.45f
        else -> 0.35f
    }
    val animatedAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(durationMillis = 300),
        label = "lineAlpha"
    )
    val scale by animateFloatAsState(
        targetValue = if (isActive) 1.05f else 1f,
        animationSpec = tween(durationMillis = 400),
        label = "lineScale"
    )
    val targetBlur = when (distanceFromCurrent) {
        0, 1, 2 -> 0f
        3 -> 2f
        4 -> 4f
        else -> 6f
    }
    val animatedBlur by animateFloatAsState(
        targetValue = targetBlur,
        animationSpec = tween(durationMillis = 600),
        label = "blur"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = animatedAlpha
                scaleX = scale
                scaleY = scale
            }
            .blur(animatedBlur.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 12.dp)
    ) {
        Text(
            text = entry.text,
            fontSize = 24.sp,
            fontFamily = FontFamily.SansSerif,
            lineHeight = 31.2.sp,
            fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Bold,
            color = if (isActive) accentColor else Color.White
        )
    }
}

/** Plain unsynced lyrics fallback matching GorillaMusic ApplePlainLyrics */
@Composable
private fun ApplePlainLyrics(
    text: String,
    modifier: Modifier = Modifier,
    accent: Color = Color.White
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 32.dp, horizontal = 16.dp)
    ) {
        Text(
            text = text,
            color = accent,
            fontSize = 24.sp,
            fontFamily = FontFamily.SansSerif,
            lineHeight = 31.2.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(80.dp))
    }
}

/**
 * 1:1 Port of GorillaMusic's TrackInfoSheet:
 * Displays Header with thumbnail, Grouped Spec Cards (Format, Codec, Bit Depth/Bitrate, Sample Rate, Channels, File Size & Duration),
 * File Location monospace card, and Done button (no edit tags per user instruction).
 */
@Composable
private fun TrackInfoSheet(
    item: FileItem,
    techInfo: AudioTechInfo?,
    durationMs: Long,
    albumArt: ImageBitmap?,
    onDismiss: () -> Unit
) {
    val colors = FilesTheme.colors
    FilesBottomSheet(
        visible = true,
        onDismissRequest = onDismiss,
        scrollable = false
    ) {
        val dismiss = LocalBottomSheetDismiss.current ?: onDismiss
        val detailsScrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .absorbSheetInnerOverscroll(
                    canScrollBackward = { detailsScrollState.canScrollBackward },
                    canScrollForward = { detailsScrollState.canScrollForward }
                )
                .verticalScroll(detailsScrollState, overscrollEffect = null)
                .padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            // Header: Album Art + Title + Subtitle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.surface)
                        .border(1.dp, colors.line, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (albumArt != null) {
                        Image(
                            bitmap = albumArt,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        FileTypeIconOrThumbnail(
                            item = item,
                            width = 36.dp,
                            height = 36.dp,
                            cornerRadiusShape = RoundedCornerShape(10.dp)
                        )
                    }
                }

                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        color = colors.ink,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.parentDisplayName.ifEmpty { "Local Audio" },
                        color = colors.mute,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            val format = techInfo?.format?.ifBlank { item.name.substringAfterLast('.', "").uppercase() } ?: "AUDIO"
            val codecAndEncoding = techInfo?.let {
                if (it.codec.isNotBlank() && it.encoding.isNotBlank()) "${it.codec} (${it.encoding})"
                else it.codec.ifBlank { it.encoding.ifBlank { "—" } }
            } ?: "—"

            val bitDepthAndBitrate = buildList {
                if (techInfo != null && techInfo.bitDepth > 0) add("${techInfo.bitDepth}-bit")
                if (techInfo != null && techInfo.bitrateKbps > 0) add("${techInfo.bitrateKbps} kbps")
            }.joinToString(" · ").ifBlank { "—" }

            val sampleRateStr = if (techInfo != null && techInfo.sampleRateHz > 0) {
                "${"%.1f".format(techInfo.sampleRateHz / 1000f)} kHz"
            } else {
                "—"
            }

            val channelsStr = when (techInfo?.channels) {
                1 -> "Mono (1 ch)"
                2 -> "Stereo (2 ch)"
                in 3..8 -> "${techInfo?.channels} Channels"
                else -> "—"
            }

            val fileSizeAndDuration = "${FileFormatters.formatBytes(item.sizeBytes)} • ${FileFormatters.formatDurationMmSs(durationMs)}"

            val specRows = listOf(
                TrackSpec("Format", format, badge = if (techInfo?.isLossless == true) "Lossless" else null),
                TrackSpec("Codec & Encoding", codecAndEncoding),
                TrackSpec("Bit Depth / Bitrate", bitDepthAndBitrate),
                TrackSpec("Sample Rate", sampleRateStr),
                TrackSpec("Channels", channelsStr),
                TrackSpec("File Size & Duration", fileSizeAndDuration)
            )

            SpecGroup(specRows)

            Spacer(Modifier.height(14.dp))

            // File Location monospace card
            FileLocationCard(path = item.path)

            Spacer(Modifier.height(20.dp))

            // Done Button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .pressScale(0.95f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.accent)
                    .clickable(role = Role.Button, onClick = dismiss),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Done",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.accentInk
                )
            }
        }
    }
}

private data class TrackSpec(
    val label: String,
    val value: String,
    val badge: String? = null
)

@Composable
private fun SpecGroup(rows: List<TrackSpec>) {
    val colors = FilesTheme.colors
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (colors.isDark) colors.track else colors.bg)
            .padding(horizontal = 16.dp, vertical = 2.dp)
    ) {
        rows.forEachIndexed { index, row ->
            SpecRow(row)
            if (index < rows.lastIndex) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colors.line.copy(alpha = 0.5f))
                )
            }
        }
    }
}

@Composable
private fun SpecRow(row: TrackSpec) {
    val colors = FilesTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = row.label,
            color = colors.mute,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Row(
            modifier = Modifier.weight(1.3f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)
        ) {
            Text(
                text = row.value,
                color = colors.ink,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            row.badge?.let {
                LosslessBadge(it)
            }
        }
    }
}

@Composable
private fun LosslessBadge(label: String) {
    val colors = FilesTheme.colors
    Text(
        text = label,
        color = colors.accent,
        fontSize = 10.sp,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.accent.copy(alpha = 0.16f))
            .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    )
}

@Composable
private fun FileLocationCard(path: String) {
    val colors = FilesTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (colors.isDark) colors.track else colors.bg)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = "FILE LOCATION",
            color = colors.mute,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )
        Text(
            text = path.ifBlank { "Location unavailable" },
            color = colors.ink,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}
