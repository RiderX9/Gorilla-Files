package com.example.files.feature.viewer.video

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon as AndroidIcon
import android.os.Build
import android.util.Rational
import androidx.core.content.ContextCompat
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.example.files.R
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.LocalBottomSheetDismiss
import com.example.files.core.designsystem.component.absorbSheetInnerOverscroll
import com.example.files.core.designsystem.component.KeyValueRow
import com.example.files.core.designsystem.component.PillButtonStyle
import com.example.files.domain.model.FileDetails
import com.example.files.domain.model.FileItem
import kotlin.math.abs
import java.io.File
import androidx.compose.material3.Icon
import androidx.compose.runtime.rememberUpdatedState
import com.example.files.core.designsystem.dock.kernelSuGlassBackdrop
import com.example.files.core.designsystem.pressScale
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableContentLocation
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.component.FilesAnchoredPopupMenu
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.PopupMenuAction
import com.example.files.core.designsystem.component.TopBarActionIconButton
import com.example.files.core.designsystem.glassPill

@Composable
fun VideoViewerScreen(
    viewModel: VideoViewerViewModel,
    keepDeletedDays: Int = 30,
    onBackClick: () -> Unit,
    onShare: (String) -> Unit = {},
    onShowToast: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val favoritePaths by viewModel.favoritePaths.collectAsStateWithLifecycle()
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    VideoViewerScreen(
        uiState = uiState,
        player = viewModel.player,
        isFavorite = uiState.filePath in favoritePaths,
        keepDeletedDays = keepDeletedDays,
        enablePipMode = appSettings.enablePipMode,
        onBackClick = onBackClick,
        onTogglePlayPause = viewModel::togglePlayPause,
        onSeekTo = viewModel::seekTo,
        onJumpForward10 = viewModel::jumpForward10,
        onJumpBackward10 = viewModel::jumpBackward10,
        onCycleAspectRatio = viewModel::cycleAspectRatio,
        onSetPlaybackSpeed = viewModel::setPlaybackSpeed,
        onToggleRepeat = viewModel::toggleRepeat,
        onToggleControls = viewModel::toggleControlsVisibility,
        onSelectAudioTrack = viewModel::selectAudioTrack,
        onSelectSubtitleTrack = viewModel::selectSubtitleTrack,
        onResumeSaved = viewModel::resumeAtSavedPosition,
        onDismissResume = viewModel::dismissResume,
        onToggleBookmark = { viewModel.toggleBookmark { msg -> onShowToast(msg) } },
        onShare = { onShare(uiState.filePath) },
        onRestoreFromVault = {
            viewModel.restoreFromVault(
                onRestored = { msg ->
                    onShowToast(msg)
                    onBackClick()
                },
                onError = { err -> onShowToast(err) }
            )
        },
        onDeleteConfirmed = {
            viewModel.deleteVideo(
                onDeleted = { msg ->
                    onShowToast(msg)
                    onBackClick()
                },
                onError = { err -> onShowToast(err) }
            )
        },
        onLoadDetails = { viewModel.loadDetails() },
        onCreatePagePlayer = viewModel::createPagePlayer,
        onBindActivePlayer = viewModel::bindActivePlayer,
        modifier = modifier
    )
}

@OptIn(UnstableApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun VideoViewerScreen(
    uiState: VideoViewerUiState,
    player: androidx.media3.exoplayer.ExoPlayer,
    isFavorite: Boolean = false,
    keepDeletedDays: Int = 30,
    enablePipMode: Boolean = false,
    onBackClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onJumpForward10: () -> Unit,
    onJumpBackward10: () -> Unit,
    onCycleAspectRatio: () -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleControls: () -> Unit,
    onSelectAudioTrack: (TrackInfo) -> Unit,
    onSelectSubtitleTrack: (TrackInfo?) -> Unit,
    onResumeSaved: () -> Unit,
    onDismissResume: () -> Unit,
    onToggleBookmark: () -> Unit = {},
    onShare: () -> Unit = {},
    onRestoreFromVault: () -> Unit = {},
    onDeleteConfirmed: () -> Unit = {},
    onLoadDetails: suspend () -> FileDetails? = { null },
    onCreatePagePlayer: ((FileItem) -> androidx.media3.exoplayer.ExoPlayer)? = null,
    onBindActivePlayer: (androidx.media3.exoplayer.ExoPlayer, FileItem, Int) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val colors = FilesTheme.colors

    var moreMenuOpen by remember { mutableStateOf(false) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var audioMenuOpen by remember { mutableStateOf(false) }
    var subMenuOpen by remember { mutableStateOf(false) }
    var showInfoSheet by remember { mutableStateOf(false) }
    var showDeleteConfirmSheet by remember { mutableStateOf(false) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableLongStateOf(0L) }
    var wasPlayingBeforeScrub by remember { mutableStateOf(false) }
    var osdMessage by remember { mutableStateOf<String?>(null) }

    var inPip by remember { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    DisposableEffect(activity, player) {
        val act = activity as? ComponentActivity
        val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
            inPip = info.isInPictureInPictureMode
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && player.isPlaying) {
                player.pause()
            }
        }
        act?.addOnPictureInPictureModeChangedListener(pipListener)
        act?.lifecycle?.addObserver(lifecycleObserver)
        onDispose {
            act?.removeOnPictureInPictureModeChangedListener(pipListener)
            act?.lifecycle?.removeObserver(lifecycleObserver)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    var pipNavigationRequest by remember { mutableIntStateOf(0) }
    var pipNavigationToken by remember { mutableIntStateOf(0) }

    val buildPipParams: () -> PictureInPictureParams? = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val builder = PictureInPictureParams.Builder()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setAutoEnterEnabled(enablePipMode && uiState.isPlaying)
            }
            if (uiState.videoWidth > 0 && uiState.videoHeight > 0) {
                val ratio = (uiState.videoWidth.toFloat() / uiState.videoHeight.toFloat()).coerceIn(18f / 43f, 43f / 18f)
                val w = (ratio * 10000).toInt()
                val h = 10000
                builder.setAspectRatio(Rational(w, h))
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val prevIntent = PendingIntent.getBroadcast(
                context,
                101,
                Intent(ACTION_PIP_PREV).setPackage(context.packageName),
                flags
            )
            val toggleIntent = PendingIntent.getBroadcast(
                context,
                102,
                Intent(ACTION_PIP_TOGGLE).setPackage(context.packageName),
                flags
            )
            val nextIntent = PendingIntent.getBroadcast(
                context,
                103,
                Intent(ACTION_PIP_NEXT).setPackage(context.packageName),
                flags
            )
            val prevAction = RemoteAction(
                AndroidIcon.createWithResource(context, android.R.drawable.ic_media_previous),
                "Previous",
                "Previous",
                prevIntent
            )
            val playPauseAction = RemoteAction(
                AndroidIcon.createWithResource(
                    context,
                    if (uiState.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                ),
                if (uiState.isPlaying) "Pause" else "Play",
                if (uiState.isPlaying) "Pause" else "Play",
                toggleIntent
            )
            val nextAction = RemoteAction(
                AndroidIcon.createWithResource(context, android.R.drawable.ic_media_next),
                "Next",
                "Next",
                nextIntent
            )
            builder.setActions(listOf(prevAction, playPauseAction, nextAction))
            builder.build()
        } else {
            null
        }
    }

    val latestTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val latestJumpBack by rememberUpdatedState(onJumpBackward10)
    val latestJumpForward by rememberUpdatedState(onJumpForward10)
    val latestSiblingCount by rememberUpdatedState(uiState.siblingVideos.size)

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    ACTION_PIP_TOGGLE -> latestTogglePlayPause()
                    ACTION_PIP_PREV -> {
                        if (latestSiblingCount > 1) {
                            pipNavigationRequest = -1
                            pipNavigationToken++
                        } else {
                            latestJumpBack()
                        }
                    }
                    ACTION_PIP_NEXT -> {
                        if (latestSiblingCount > 1) {
                            pipNavigationRequest = 1
                            pipNavigationToken++
                        } else {
                            latestJumpForward()
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(ACTION_PIP_PREV)
            addAction(ACTION_PIP_TOGGLE)
            addAction(ACTION_PIP_NEXT)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(
        enablePipMode,
        inPip,
        uiState.isPlaying,
        uiState.videoWidth,
        uiState.videoHeight,
        uiState.currentSiblingIndex,
        uiState.siblingVideos.size,
        activity
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S || inPip) {
                runCatching {
                    buildPipParams()?.let { activity.setPictureInPictureParams(it) }
                }
            }
        }
    }

    DisposableEffect(activity) {
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && activity != null) {
                try {
                    val params = PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()
                    activity.setPictureInPictureParams(params)
                } catch (e: Exception) {}
            }
        }
    }

    val zoomableState = rememberZoomableState(zoomSpec = ZoomSpec(maxZoomFactor = 8f)).apply {
        contentScale = ContentScale.None
    }
    val coroutineScope = rememberCoroutineScope()
    val isZoomedIn by remember {
        derivedStateOf { (zoomableState.zoomFraction ?: 0f) > 0.01f }
    }
    val zoomAnimSpec = remember {
        tween<Float>(durationMillis = 300, easing = FastOutSlowInEasing)
    }

    BackHandler(enabled = isZoomedIn) {
        coroutineScope.launch {
            zoomableState.resetZoom(animationSpec = zoomAnimSpec)
        }
    }

    LaunchedEffect(uiState.videoWidth, uiState.videoHeight) {
        if (uiState.videoWidth > 0 && uiState.videoHeight > 0) {
            zoomableState.setContentLocation(
                ZoomableContentLocation.scaledToFitAndCenterAligned(
                    Size(uiState.videoWidth.toFloat(), uiState.videoHeight.toFloat())
                )
            )
        }
    }

    // Frame invalidation loop so layerBackdrop samples live TextureView frames for liquid glass pills
    var frameTrigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(uiState.isPlaying) {
        while (uiState.isPlaying) {
            withFrameNanos { }
            frameTrigger++
        }
    }

    // Keep screen on while playing video
    DisposableEffect(uiState.isPlaying) {
        if (uiState.isPlaying) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val videoBackdrop = rememberLayerBackdrop()

    val zoomModifier = Modifier.zoomable(
        state = zoomableState,
        onClick = { if (!inPip) onToggleControls() },
        onDoubleClick = { state, centroid ->
            val currentlyZoomed = (state.zoomFraction ?: 0f) > 0.01f
            if (currentlyZoomed) {
                state.resetZoom(animationSpec = zoomAnimSpec)
            } else {
                state.zoomTo(
                    zoomFactor = 2.5f,
                    centroid = centroid,
                    animationSpec = zoomAnimSpec
                )
            }
        }
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clipToBounds()
    ) {
        // Hardware video player in TextureView — GorillaGallery-style per-page ExoPlayer + HorizontalPager
        val siblingVideos = uiState.siblingVideos
        if (siblingVideos.size > 1 && onCreatePagePlayer != null) {
            val pagerState = rememberPagerState(
                initialPage = uiState.currentSiblingIndex.coerceIn(0, siblingVideos.lastIndex),
                pageCount = { siblingVideos.size }
            )

            LaunchedEffect(pipNavigationToken) {
                if (pipNavigationToken > 0 && pipNavigationRequest != 0) {
                    val target = (pagerState.currentPage + pipNavigationRequest)
                        .coerceIn(0, siblingVideos.lastIndex)
                    if (target != pagerState.currentPage) {
                        pagerState.animateScrollToPage(target)
                    }
                    pipNavigationRequest = 0
                }
            }

            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                pageSpacing = 16.dp,
                userScrollEnabled = !isZoomedIn && !inPip && !isDraggingSlider,
                key = { idx -> siblingVideos[idx].id },
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(videoBackdrop)
            ) { pageIdx ->
                val pageItem = siblingVideos[pageIdx]
                val isCurrentPage = pageIdx == pagerState.currentPage
                val pageExo = remember(pageItem.path) { onCreatePagePlayer(pageItem) }
                var isFirstFrameRendered by remember(pageExo) { mutableStateOf(false) }
                var hasVideoSize by remember(pageExo) {
                    mutableStateOf(pageExo.videoSize.width > 0 && pageExo.videoSize.height > 0)
                }

                DisposableEffect(pageExo) {
                    val listener = object : androidx.media3.common.Player.Listener {
                        override fun onRenderedFirstFrame() {
                            isFirstFrameRendered = true
                        }
                        override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                            if (videoSize.width > 0 && videoSize.height > 0) {
                                hasVideoSize = true
                            }
                        }
                    }
                    pageExo.addListener(listener)
                    onDispose {
                        pageExo.removeListener(listener)
                        pageExo.clearVideoSurface()
                        pageExo.release()
                    }
                }

                LaunchedEffect(pageExo, isCurrentPage) {
                    if (isCurrentPage) {
                        onBindActivePlayer(pageExo, pageItem, pageIdx)
                        pageExo.playWhenReady = true
                        pageExo.play()
                    } else {
                        pageExo.playWhenReady = false
                        pageExo.pause()
                        pageExo.seekTo(maxOf(0L, pageExo.currentPosition))
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .then(if (isCurrentPage) zoomModifier else Modifier),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            .graphicsLayer {
                                if (isCurrentPage) {
                                    val trigger = frameTrigger
                                }
                                alpha = 1f
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                (android.view.LayoutInflater.from(ctx)
                                    .inflate(R.layout.video_player_texture, null) as PlayerView).apply {
                                    this.player = pageExo
                                    useController = false
                                    isClickable = false
                                    isFocusable = false
                                    clipChildren = true
                                    clipToPadding = true
                                    clipToOutline = true
                                    setOnTouchListener { _, _ -> false }
                                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                }
                            },
                            update = { playerView ->
                                if (playerView.player !== pageExo) {
                                    playerView.player = pageExo
                                }
                                playerView.alpha = if (isFirstFrameRendered && hasVideoSize) 1f else 0f
                                playerView.resizeMode = when (uiState.aspectRatio) {
                                    VideoAspectRatio.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    VideoAspectRatio.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    VideoAspectRatio.SIXTEEN_NINE -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
                                    VideoAspectRatio.FOUR_THREE -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
                                }
                            },
                            onRelease = { playerView ->
                                playerView.player = null
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .clipToBounds()
                        )
                    }

                    val isVideoReady = isFirstFrameRendered && hasVideoSize
                    val thumbAlpha by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (isVideoReady) 0f else 1f,
                        animationSpec = tween(durationMillis = 250),
                        label = "videoThumbAlpha"
                    )
                    if (thumbAlpha > 0f) {
                        AsyncImage(
                            model = pageItem,
                            contentDescription = pageItem.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = thumbAlpha))
                                .graphicsLayer { alpha = thumbAlpha }
                        )
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .graphicsLayer {
                        // Invalidate Compose layer on every frame while playing
                        val trigger = frameTrigger
                        alpha = 1f
                    }
                    .layerBackdrop(videoBackdrop),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .then(zoomModifier),
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            (android.view.LayoutInflater.from(ctx)
                                .inflate(R.layout.video_player_texture, null) as PlayerView).apply {
                                this.player = player
                                useController = false
                                isClickable = false
                                isFocusable = false
                                clipChildren = true
                                clipToPadding = true
                                clipToOutline = true
                                setOnTouchListener { _, _ -> false }
                                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        },
                        update = { playerView ->
                            playerView.alpha = if (uiState.isFrameReady && uiState.videoWidth > 0 && uiState.videoHeight > 0) 1f else 0f
                            playerView.resizeMode = when (uiState.aspectRatio) {
                                VideoAspectRatio.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                VideoAspectRatio.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                VideoAspectRatio.SIXTEEN_NINE -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
                                VideoAspectRatio.FOUR_THREE -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                    )

                    val isSingleVideoReady = uiState.isFrameReady && uiState.videoWidth > 0 && uiState.videoHeight > 0
                    val thumbAlpha by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (isSingleVideoReady) 0f else 1f,
                        animationSpec = tween(durationMillis = 250),
                        label = "singleVideoThumbAlpha"
                    )
                    val thumbModel: Any? = uiState.siblingVideos.firstOrNull()
                        ?: uiState.filePath.takeIf { it.isNotBlank() }?.let { File(it) }
                    if (thumbAlpha > 0f && thumbModel != null) {
                        AsyncImage(
                            model = thumbModel,
                            contentDescription = uiState.fileName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = thumbAlpha))
                                .graphicsLayer { alpha = thumbAlpha }
                        )
                    }
                }
            }
        }

        // OSD message overlay
        if (osdMessage != null && !inPip) {
            val msg = osdMessage.orEmpty()
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .glassPill()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = msg,
                    style = FilesTypography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Resume Prompt Pill — GorillaGallery Liquid Glass (auto-dismisses after 5 seconds)
        LaunchedEffect(uiState.resumePositionAvailableMs) {
            if (uiState.resumePositionAvailableMs != null) {
                kotlinx.coroutines.delay(5_000L)
                onDismissResume()
            }
        }

        AnimatedVisibility(
            visible = uiState.resumePositionAvailableMs != null && uiState.areControlsVisible && !inPip,
            enter = slideInVertically(animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)) { -it } + fadeIn(animationSpec = tween(durationMillis = 200, easing = LinearEasing)),
            exit = slideOutVertically(animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing)) { -it } + fadeOut(animationSpec = tween(durationMillis = 140, easing = LinearEasing)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 70.dp)
        ) {
            val resumeMs = uiState.resumePositionAvailableMs
            if (resumeMs != null) {
                val formattedTime = FileFormatters.formatDurationMmSs(resumeMs)
                Box(
                    modifier = Modifier
                        .wrapContentWidth()
                        .kernelSuGlassBackdrop(
                            backdrop = videoBackdrop,
                            shape = FilesShapes.Pill
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Resume from $formattedTime?",
                            style = FilesTypography.bodyMedium,
                            color = Color.White
                        )
                        Text(
                            text = "Resume",
                            style = FilesTypography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                            color = colors.accent,
                            modifier = Modifier
                                .clip(FilesShapes.Pill)
                                .clickable { onResumeSaved() }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                        Text(
                            text = "Restart",
                            style = FilesTypography.bodyMedium,
                            color = Color.LightGray,
                            modifier = Modifier
                                .clip(FilesShapes.Pill)
                                .clickable { onDismissResume() }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        // Top Controls Bar — GorillaGallery Liquid Glass
        AnimatedVisibility(
            visible = uiState.areControlsVisible && !inPip,
            enter = slideInVertically(animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)) { -it } + fadeIn(animationSpec = tween(durationMillis = 200, easing = LinearEasing)),
            exit = slideOutVertically(animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing)) { -it } + fadeOut(animationSpec = tween(durationMillis = 140, easing = LinearEasing)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isLandscape) {
                    // Joined Back + Title/Size pill
                    Box(
                        modifier = Modifier
                            .height(52.dp)
                            .wrapContentWidth()
                            .clip(FilesShapes.Pill)
                            .pressScale(0.94f)
                            .kernelSuGlassBackdrop(
                                backdrop = videoBackdrop,
                                shape = FilesShapes.Pill
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onBackClick
                            )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxHeight().padding(start = 8.dp, end = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = FilesIcons.ChevronLeft,
                                    contentDescription = "Back",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = uiState.fileName,
                                    style = FilesTypography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 13.5.sp),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val sizeBytes = if (uiState.fileSizeBytes > 0L) {
                                    uiState.fileSizeBytes
                                } else {
                                    val f = File(uiState.filePath)
                                    if (f.exists()) f.length() else 0L
                                }
                                val countPrefix = if (uiState.siblingVideos.size > 1) {
                                    "${uiState.currentSiblingIndex + 1} of ${uiState.siblingVideos.size}"
                                } else {
                                    ""
                                }
                                val sizeLabel = if (sizeBytes > 0L) FileFormatters.formatBytes(sizeBytes) else ""
                                val subtitleText = listOf(countPrefix, sizeLabel).filter { it.isNotEmpty() }.joinToString(" · ")
                                if (subtitleText.isNotEmpty()) {
                                    Text(
                                        text = subtitleText,
                                        style = FilesTypography.labelSmall.copy(fontSize = 10.5.sp),
                                        color = Color.White.copy(alpha = 0.72f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Back button — 48dp liquid glass circle
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .pressScale(0.88f)
                            .kernelSuGlassBackdrop(
                                backdrop = videoBackdrop,
                                shape = CircleShape
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onBackClick
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = FilesIcons.ChevronLeft,
                            contentDescription = "Back",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    // Center Title Pill — Liquid glass capsule displaying name & file size
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = 8.dp)
                            .wrapContentWidth()
                            .pressScale(0.94f)
                            .kernelSuGlassBackdrop(
                                backdrop = videoBackdrop,
                                shape = FilesShapes.Pill
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { showInfoSheet = true }
                            )
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = uiState.fileName,
                                style = FilesTypography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 13.5.sp),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sizeBytes = if (uiState.fileSizeBytes > 0L) {
                                uiState.fileSizeBytes
                            } else {
                                val f = File(uiState.filePath)
                                if (f.exists()) f.length() else 0L
                            }
                            val countPrefix = if (uiState.siblingVideos.size > 1) {
                                "${uiState.currentSiblingIndex + 1} of ${uiState.siblingVideos.size}"
                            } else {
                                ""
                            }
                            val sizeLabel = if (sizeBytes > 0L) FileFormatters.formatBytes(sizeBytes) else ""
                            val subtitleText = listOf(countPrefix, sizeLabel).filter { it.isNotEmpty() }.joinToString(" · ")
                            if (subtitleText.isNotEmpty()) {
                                Text(
                                    text = subtitleText,
                                    style = FilesTypography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // More menu button / landscape joined action pill
                Box {
                    if (isLandscape) {
                        Box(
                            modifier = Modifier
                                .height(52.dp)
                                .kernelSuGlassBackdrop(
                                    backdrop = videoBackdrop,
                                    shape = FilesShapes.Pill
                                )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxHeight().padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (uiState.isVaultItem) {
                                    ViewerLiquidGlassAction(
                                        icon = FilesIcons.RestoreFromTrash,
                                        contentDescription = "Restore",
                                        onClick = onRestoreFromVault
                                    )
                                } else {
                                    ViewerLiquidGlassAction(
                                        icon = if (isFavorite) FilesIcons.StarFilled else FilesIcons.Star,
                                        tint = if (isFavorite) colors.starGold else Color.White,
                                        contentDescription = if (isFavorite) "Starred" else "Star",
                                        onClick = onToggleBookmark
                                    )
                                }
                                ViewerLiquidGlassAction(
                                    icon = FilesIcons.Share,
                                    contentDescription = stringResource(R.string.action_share),
                                    onClick = onShare
                                )
                                ViewerLiquidGlassAction(
                                    icon = Icons.Rounded.ScreenRotation,
                                    contentDescription = if (isLandscape) "Portrait" else "Landscape",
                                    tint = Color.White,
                                    onClick = {
                                        activity?.requestedOrientation = if (isLandscape) {
                                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                        } else {
                                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        }
                                    }
                                )
                                ViewerLiquidGlassAction(
                                    icon = FilesIcons.Info,
                                    contentDescription = "Info",
                                    onClick = { showInfoSheet = true }
                                )
                                ViewerLiquidGlassAction(
                                    icon = FilesIcons.Trash,
                                    contentDescription = stringResource(R.string.action_delete),
                                    tint = Color(0xFFE53935),
                                    onClick = { showDeleteConfirmSheet = true }
                                )
                                ViewerLiquidGlassAction(
                                    icon = FilesIcons.MoreVertical,
                                    contentDescription = stringResource(R.string.cd_more_options),
                                    onClick = { moreMenuOpen = true }
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .pressScale(0.88f)
                                .kernelSuGlassBackdrop(
                                    backdrop = videoBackdrop,
                                    shape = CircleShape
                                )
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { moreMenuOpen = true }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = FilesIcons.MoreVertical,
                                contentDescription = stringResource(R.string.cd_more_options),
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    FilesAnchoredPopupMenu(
                        expanded = moreMenuOpen,
                        onDismissRequest = { moreMenuOpen = false },
                        actions = buildList {
                            add(
                                PopupMenuAction("Aspect ratio: ${uiState.aspectRatio.label}") {
                                    moreMenuOpen = false
                                    onCycleAspectRatio()
                                }
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                                activity?.packageManager?.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) == true
                            ) {
                                add(
                                    PopupMenuAction("Picture-in-Picture") {
                                        moreMenuOpen = false
                                        val params = buildPipParams() ?: PictureInPictureParams.Builder().build()
                                        activity.enterPictureInPictureMode(params)
                                    }
                                )
                            }
                            if (uiState.subtitleTracks.isNotEmpty()) {
                                add(
                                    PopupMenuAction(
                                        label = if (uiState.subtitleTracks.any { it.isSelected }) "Subtitles: On" else "Subtitles: Off"
                                    ) {
                                        moreMenuOpen = false
                                        subMenuOpen = true
                                    }
                                )
                            }
                            if (uiState.audioTracks.size > 1) {
                                add(
                                    PopupMenuAction("Audio tracks (${uiState.audioTracks.size})") {
                                        moreMenuOpen = false
                                        audioMenuOpen = true
                                    }
                                )
                            }
                            add(
                                PopupMenuAction("Speed: ${uiState.playbackSpeed}x") {
                                    moreMenuOpen = false
                                    speedMenuOpen = true
                                }
                            )
                            add(
                                PopupMenuAction("Details") {
                                    moreMenuOpen = false
                                    showInfoSheet = true
                                }
                            )
                            add(
                                PopupMenuAction("Share") {
                                    moreMenuOpen = false
                                    onShare()
                                }
                            )
                            if (uiState.isVaultItem) {
                                add(
                                    PopupMenuAction("Restore") {
                                        moreMenuOpen = false
                                        onRestoreFromVault()
                                    }
                                )
                            }
                            add(
                                PopupMenuAction("Delete", isDestructive = true) {
                                    moreMenuOpen = false
                                    showDeleteConfirmSheet = true
                                }
                            )
                        }
                    )

                    // Submenu popups anchored to the same pill
                    FilesAnchoredPopupMenu(
                        expanded = speedMenuOpen,
                        onDismissRequest = { speedMenuOpen = false },
                        actions = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).map { spd ->
                            val label = if (spd == 1.0f) "Speed: 1.0x (Normal)" else "Speed: ${spd}x"
                            PopupMenuAction(
                                label = if (uiState.playbackSpeed == spd) "✓ $label" else label,
                                onClick = {
                                    speedMenuOpen = false
                                    onSetPlaybackSpeed(spd)
                                }
                            )
                        }
                    )

                    if (uiState.subtitleTracks.isNotEmpty()) {
                        FilesAnchoredPopupMenu(
                            expanded = subMenuOpen,
                            onDismissRequest = { subMenuOpen = false },
                            actions = listOf(
                                PopupMenuAction(
                                    label = if (uiState.subtitleTracks.none { it.isSelected }) "✓ Off" else "Off",
                                    onClick = {
                                        subMenuOpen = false
                                        onSelectSubtitleTrack(null)
                                    }
                                )
                            ) + uiState.subtitleTracks.map { track ->
                                PopupMenuAction(
                                    label = if (track.isSelected) "✓ ${track.name}" else track.name,
                                    onClick = {
                                        subMenuOpen = false
                                        onSelectSubtitleTrack(track)
                                    }
                                )
                            }
                        )
                    }

                    if (uiState.audioTracks.size > 1) {
                        FilesAnchoredPopupMenu(
                            expanded = audioMenuOpen,
                            onDismissRequest = { audioMenuOpen = false },
                            actions = uiState.audioTracks.map { track ->
                                PopupMenuAction(
                                    label = if (track.isSelected) "✓ ${track.name}" else track.name,
                                    onClick = {
                                        audioMenuOpen = false
                                        onSelectAudioTrack(track)
                                    }
                                )
                            }
                        )
                    }
                }
            }
        }

        // Center Controls (Play/Pause, Seek ±10s) — hidden in landscape!
        if (!isLandscape) {
            AnimatedVisibility(
                visible = uiState.areControlsVisible && !inPip,
                enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.85f),
                exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.85f),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(32.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .pressScale(0.88f)
                            .kernelSuGlassBackdrop(
                                backdrop = videoBackdrop,
                                shape = CircleShape
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onJumpBackward10
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = FilesIcons.Rewind10,
                            contentDescription = "Back 10s",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .pressScale(0.92f)
                            .kernelSuGlassBackdrop(
                                backdrop = videoBackdrop,
                                shape = CircleShape,
                                tint = colors.accent
                            )
                            .background(colors.accent.copy(alpha = 0.35f), CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onTogglePlayPause
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (uiState.isPlaying) FilesIcons.PauseFilled else FilesIcons.PlayFilled,
                            contentDescription = if (uiState.isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .pressScale(0.88f)
                            .kernelSuGlassBackdrop(
                                backdrop = videoBackdrop,
                                shape = CircleShape
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onJumpForward10
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = FilesIcons.Forward10,
                            contentDescription = "Forward 10s",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
        }

        // Bottom Controls Bar (Scrubber + Action Capsule) — GorillaGallery Liquid Glass
        AnimatedVisibility(
            visible = uiState.areControlsVisible && !inPip,
            enter = slideInVertically(animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)) { it } + fadeIn(animationSpec = tween(durationMillis = 200, easing = LinearEasing)),
            exit = slideOutVertically(animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing)) { it } + fadeOut(animationSpec = tween(durationMillis = 140, easing = LinearEasing)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            val currentMs = if (isDraggingSlider) dragPositionMs else uiState.currentPositionMs
            val durationMs = uiState.durationMs.coerceAtLeast(1L)
            val sliderValue = (currentMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            val timeTextWidth = if (durationMs >= 3600_000L) 58.dp else 42.dp

            if (isLandscape) {
                // Sleek single 52dp bottom bar matching GorillaGallery 1:1:
                // Replay5 + accented Play/Pause circle + Forward5 + current time + Seekbar + duration + Mute
                var isMuted by remember(player) { mutableStateOf(player.volume == 0f) }
                val chromeSecondaryTint = Color.White.copy(alpha = 0.85f)

                Column(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 740.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(52.dp)
                            .kernelSuGlassBackdrop(
                                backdrop = videoBackdrop,
                                shape = FilesShapes.Pill
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight()
                                .padding(start = 10.dp, end = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .pressScale(0.88f)
                                        .clip(CircleShape)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = onJumpBackward10
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Replay10,
                                        contentDescription = "Back 10s",
                                        tint = chromeSecondaryTint,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .pressScale(0.88f)
                                        .clip(CircleShape)
                                        .background(colors.accent.copy(alpha = 0.16f))
                                        .border(1.dp, colors.accent.copy(alpha = 0.35f), CircleShape)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = onTogglePlayPause
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (uiState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (uiState.isPlaying) "Pause" else "Play",
                                        tint = colors.accent,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .pressScale(0.88f)
                                        .clip(CircleShape)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = onJumpForward10
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Forward10,
                                        contentDescription = "Forward 10s",
                                        tint = chromeSecondaryTint,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(2.dp))

                            Text(
                                text = FileFormatters.formatDurationMmSs(currentMs),
                                style = FilesTypography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.5.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = chromeSecondaryTint,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier
                                    .widthIn(min = 28.dp)
                                    .offset(y = 1.dp)
                            )

                            Spacer(modifier = Modifier.width(8.dp))

                            Slider(
                                value = sliderValue,
                                onValueChange = { frac ->
                                    if (!isDraggingSlider) {
                                        wasPlayingBeforeScrub = player.isPlaying
                                        player.pause()
                                        isDraggingSlider = true
                                    }
                                    val scrubMs = (frac * durationMs).toLong().coerceIn(0L, durationMs)
                                    dragPositionMs = scrubMs
                                    player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                                    player.seekTo(scrubMs)
                                },
                                onValueChangeFinished = {
                                    val targetPos = dragPositionMs.coerceIn(0L, durationMs)
                                    player.setSeekParameters(SeekParameters.EXACT)
                                    onSeekTo(targetPos)
                                    isDraggingSlider = false
                                    if (wasPlayingBeforeScrub && targetPos < durationMs - 200L) {
                                        player.play()
                                    } else {
                                        player.pause()
                                    }
                                },
                                thumb = {
                                    SliderDefaults.Thumb(
                                        interactionSource = remember { MutableInteractionSource() },
                                        thumbSize = DpSize(4.dp, 36.dp),
                                        colors = SliderDefaults.colors(
                                            thumbColor = colors.accent
                                        )
                                    )
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = colors.accent,
                                    activeTrackColor = colors.accent,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.24f)
                                ),
                                track = { sliderState ->
                                    val gap = (currentMs.toFloat() / 1000f * 6f).coerceIn(0f, 6f).dp
                                    SliderDefaults.Track(
                                        sliderState = sliderState,
                                        colors = SliderDefaults.colors(
                                            thumbColor = colors.accent,
                                            activeTrackColor = colors.accent,
                                            inactiveTrackColor = Color.White.copy(alpha = 0.24f)
                                        ),
                                        thumbTrackGapSize = gap
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                            )

                            Spacer(modifier = Modifier.width(8.dp))

                            Text(
                                text = FileFormatters.formatDurationMmSs(durationMs),
                                style = FilesTypography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.5.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = chromeSecondaryTint,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier
                                    .widthIn(min = 28.dp)
                                    .offset(y = 1.dp)
                            )

                            Spacer(modifier = Modifier.width(1.dp))

                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .pressScale(0.88f)
                                    .clip(CircleShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {
                                            isMuted = !isMuted
                                            player.volume = if (isMuted) 0f else 1f
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = if (isMuted) "Unmute" else "Mute",
                                    tint = chromeSecondaryTint,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Floating liquid glass scrubber bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(54.dp)
                            .kernelSuGlassBackdrop(
                                backdrop = videoBackdrop,
                                shape = FilesShapes.Pill
                            )
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = FileFormatters.formatDurationMmSs(currentMs),
                                style = FilesTypography.labelSmall.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = Color.White,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(timeTextWidth)
                            )

                            Slider(
                                value = sliderValue,
                                onValueChange = { frac ->
                                    if (!isDraggingSlider) {
                                        wasPlayingBeforeScrub = player.isPlaying
                                        player.pause()
                                        isDraggingSlider = true
                                    }
                                    val scrubMs = (frac * durationMs).toLong().coerceIn(0L, durationMs)
                                    dragPositionMs = scrubMs
                                    player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                                    player.seekTo(scrubMs)
                                },
                                onValueChangeFinished = {
                                    val targetPos = dragPositionMs.coerceIn(0L, durationMs)
                                    player.setSeekParameters(SeekParameters.EXACT)
                                    onSeekTo(targetPos)
                                    isDraggingSlider = false
                                    if (wasPlayingBeforeScrub && targetPos < durationMs - 200L) {
                                        player.play()
                                    } else {
                                        player.pause()
                                    }
                                },
                                thumb = {
                                    SliderDefaults.Thumb(
                                        interactionSource = remember { MutableInteractionSource() },
                                        thumbSize = DpSize(4.dp, 36.dp),
                                        colors = SliderDefaults.colors(
                                            thumbColor = colors.accent
                                        )
                                    )
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = colors.accent,
                                    activeTrackColor = colors.accent,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.24f)
                                ),
                                track = { sliderState ->
                                    val gap = (currentMs.toFloat() / 1000f * 6f).coerceIn(0f, 6f).dp
                                    SliderDefaults.Track(
                                        sliderState = sliderState,
                                        colors = SliderDefaults.colors(
                                            thumbColor = colors.accent,
                                            activeTrackColor = colors.accent,
                                            inactiveTrackColor = Color.White.copy(alpha = 0.24f)
                                        ),
                                        thumbTrackGapSize = gap
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                            )

                            Text(
                                text = FileFormatters.formatDurationMmSs(durationMs),
                                style = FilesTypography.labelSmall.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = Color.White.copy(alpha = 0.72f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(timeTextWidth)
                            )
                        }
                    }

                    // Floating liquid glass action capsule
                    Box(
                        modifier = Modifier
                            .kernelSuGlassBackdrop(
                                backdrop = videoBackdrop,
                                shape = FilesShapes.Pill
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (uiState.isVaultItem) {
                                ViewerLiquidGlassAction(
                                    icon = FilesIcons.RestoreFromTrash,
                                    contentDescription = "Restore",
                                    onClick = onRestoreFromVault
                                )
                            } else {
                                ViewerLiquidGlassAction(
                                    icon = if (isFavorite) FilesIcons.StarFilled else FilesIcons.Star,
                                    tint = if (isFavorite) colors.starGold else Color.White,
                                    contentDescription = if (isFavorite) "Starred" else "Star",
                                    onClick = onToggleBookmark
                                )
                            }
                            ViewerLiquidGlassAction(
                                icon = FilesIcons.Share,
                                contentDescription = stringResource(R.string.action_share),
                                onClick = onShare
                            )
                            ViewerLiquidGlassAction(
                                icon = Icons.Rounded.ScreenRotation,
                                contentDescription = if (isLandscape) "Portrait" else "Landscape",
                                tint = Color.White,
                                onClick = {
                                    activity?.requestedOrientation = if (isLandscape) {
                                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                    } else {
                                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    }
                                }
                            )
                            ViewerLiquidGlassAction(
                                icon = FilesIcons.Info,
                                contentDescription = "Info",
                                onClick = { showInfoSheet = true }
                            )
                            ViewerLiquidGlassAction(
                                icon = FilesIcons.Trash,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = Color(0xFFE53935),
                                onClick = { showDeleteConfirmSheet = true }
                            )
                        }
                    }
                }
            }
        }

        // Video Details Sheet
        FilesBottomSheet(
            visible = showInfoSheet,
            onDismissRequest = { showInfoSheet = false },
            scrollable = false
        ) {
            var videoDetails by remember(uiState.filePath) { mutableStateOf<FileDetails?>(null) }
            LaunchedEffect(uiState.filePath) {
                videoDetails = onLoadDetails()
            }
            Text(
                text = "Details",
                style = FilesTypography.titleLarge,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(6.dp))
            val detailsScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .absorbSheetInnerOverscroll(
                        canScrollBackward = { detailsScrollState.canScrollBackward },
                        canScrollForward = { detailsScrollState.canScrollForward }
                    )
                    .verticalScroll(detailsScrollState, overscrollEffect = null)
            ) {
                val file = File(uiState.filePath)
                val ext = uiState.fileName.substringAfterLast('.', "").uppercase()
                val videoRows = buildList {
                    add(com.example.files.core.designsystem.component.GroupedPropertyRow("Name", uiState.fileName))
                    add(com.example.files.core.designsystem.component.GroupedPropertyRow("Type", if (ext.isNotEmpty()) "$ext · Video" else "Video"))
                    if (file.exists()) {
                        add(com.example.files.core.designsystem.component.GroupedPropertyRow("Size", "${FileFormatters.formatBytes(file.length())} (${file.length()} B)"))
                    }
                    if (uiState.durationMs > 0L) {
                        add(com.example.files.core.designsystem.component.GroupedPropertyRow("Duration", FileFormatters.formatDurationMmSs(uiState.durationMs)))
                    }
                    videoDetails?.let { d ->
                        if (d.imageWidth != null && d.imageHeight != null && d.imageWidth > 0 && d.imageHeight > 0) {
                            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Resolution", "${d.imageWidth} × ${d.imageHeight} px"))
                        }
                        d.videoCodec?.takeIf { it.isNotBlank() }?.let {
                            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Video codec", it))
                        }
                        d.audioCodec?.takeIf { it.isNotBlank() }?.let {
                            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Audio codec", it))
                        }
                        d.bitrateKbps?.takeIf { it > 0 }?.let {
                            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Bitrate", "$it kbps"))
                        }
                    }
                    if (file.exists()) {
                        add(com.example.files.core.designsystem.component.GroupedPropertyRow("Modified", FileFormatters.formatFullDateTime(file.lastModified())))
                    }
                    add(com.example.files.core.designsystem.component.GroupedPropertyRow("Location", uiState.filePath))
                }
                com.example.files.core.designsystem.component.GroupedPropertyRows(rows = videoRows)
            }
            Spacer(Modifier.height(12.dp))
            val dismissInfo = LocalBottomSheetDismiss.current ?: { showInfoSheet = false }
            FilesPillButton(
                text = stringResource(R.string.action_close),
                style = PillButtonStyle.GHOST,
                onClick = dismissInfo
            )
        }

        // Delete Video Confirmation Sheet
        FilesBottomSheet(
            visible = showDeleteConfirmSheet,
            onDismissRequest = { showDeleteConfirmSheet = false }
        ) {
            Text(
                text = "Move to recycle bin?",
                style = FilesTypography.titleLarge,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "“${uiState.fileName}” will be moved to the recycle bin and kept for $keepDeletedDays days.",
                style = FilesTypography.bodyMedium,
                color = colors.mute,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(14.dp))
            FilesPillButton(
                text = "Move to recycle bin",
                style = PillButtonStyle.DANGER,
                onClick = {
                    showDeleteConfirmSheet = false
                    onDeleteConfirmed()
                }
            )
            Spacer(Modifier.height(8.dp))
            val dismissDelete = LocalBottomSheetDismiss.current ?: { showDeleteConfirmSheet = false }
            FilesPillButton(
                text = stringResource(R.string.action_cancel),
                style = PillButtonStyle.GHOST,
                onClick = dismissDelete
            )
        }
    }
}

@Composable
private fun ViewerLiquidGlassAction(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .pressScale(0.88f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
    }
}

private const val ACTION_PIP_PREV = "com.example.files.PIP_PREV"
private const val ACTION_PIP_TOGGLE = "com.example.files.PIP_TOGGLE"
private const val ACTION_PIP_NEXT = "com.example.files.PIP_NEXT"
