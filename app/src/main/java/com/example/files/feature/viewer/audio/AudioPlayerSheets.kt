package com.example.files.feature.viewer.audio

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.delay
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.component.FileTypeIconOrThumbnail
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.LocalBottomSheetDismiss
import com.example.files.core.designsystem.component.absorbSheetInnerOverscroll
import com.example.files.core.designsystem.pressScale
import com.example.files.core.designsystem.rememberHaptics
import com.example.files.domain.model.AudioPlaybackState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import com.example.files.service.AudioPlaybackController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// -------------------------------------------------------------------------------------------------
// 1. UP NEXT QUEUE SHEET (1:1 with GorillaMusic)
// -------------------------------------------------------------------------------------------------

@Composable
fun QueueSheet(
    controller: AudioPlaybackController,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = FilesTheme.colors
    val haptics = rememberHaptics()
    val state by controller.playbackState.collectAsStateWithLifecycle()
    val preloadedDurations by controller.queueDurations.collectAsStateWithLifecycle()
    val queue = state.queue
    val currentIndex = state.currentIndex
    val currentTrack = if (currentIndex in queue.indices) queue[currentIndex] else state.currentItem
    val upcomingTracks = remember(queue, currentIndex) {
        if (currentIndex in queue.indices && currentIndex + 1 < queue.size) {
            queue.subList(currentIndex + 1, queue.size)
        } else {
            emptyList()
        }
    }

    val upcomingDurationCache = remember { mutableStateMapOf<String, Long>() }
    val upcomingArtCache = remember { mutableStateMapOf<String, ImageBitmap?>() }

    LaunchedEffect(upcomingTracks) {
        if (upcomingTracks.isEmpty()) return@LaunchedEffect
        // Let the bottom sheet enter animation settle before running metadata & bitmap decoding
        delay(260)
        withContext(Dispatchers.IO) {
            val pendingArt = mutableMapOf<String, ImageBitmap?>()
            val pendingDur = mutableMapOf<String, Long>()
            for (track in upcomingTracks) {
                if (!upcomingArtCache.containsKey(track.path)) {
                    var art: ByteArray? = controller.getCachedArtwork(track.id)
                    if (art == null) {
                        val mmr = MediaMetadataRetriever()
                        try {
                            val f = File(track.path)
                            if (f.exists()) {
                                mmr.setDataSource(f.absolutePath)
                            } else if (!track.uriString.isNullOrBlank()) {
                                mmr.setDataSource(context, Uri.parse(track.uriString))
                            }
                            art = mmr.embeddedPicture
                        } catch (_: Exception) {
                        } finally {
                            runCatching { mmr.release() }
                        }
                    }
                    val decoded = art?.let { bytes ->
                        runCatching {
                            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                            var sample = 1
                            while (opts.outWidth / sample > 128 || opts.outHeight / sample > 128) {
                                sample *= 2
                            }
                            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)?.asImageBitmap()
                        }.getOrNull()
                    }
                    pendingArt[track.path] = decoded
                }

                if (!upcomingDurationCache.containsKey(track.path)) {
                    var duration: Long? = null
                    if (track.path.startsWith("/")) {
                        val projection = arrayOf(MediaStore.Audio.Media.DURATION)
                        val selection = "${MediaStore.Audio.Media.DATA} = ?"
                        val selectionArgs = arrayOf(track.path)
                        try {
                            context.contentResolver.query(
                                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                projection,
                                selection,
                                selectionArgs,
                                null
                            )?.use { c ->
                                if (c.moveToFirst()) {
                                    val durIdx = c.getColumnIndex(MediaStore.Audio.Media.DURATION)
                                    if (durIdx >= 0 && !c.isNull(durIdx)) {
                                        duration = c.getLong(durIdx)
                                    }
                                }
                            }
                        } catch (_: Exception) {}
                    }
                    val currentDur = duration
                    if (currentDur == null || currentDur <= 0L) {
                        val mmr = MediaMetadataRetriever()
                        try {
                            val f = File(track.path)
                            if (f.exists()) {
                                mmr.setDataSource(f.absolutePath)
                            } else if (!track.uriString.isNullOrBlank()) {
                                mmr.setDataSource(context, Uri.parse(track.uriString))
                            }
                            val durStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            duration = durStr?.toLongOrNull()
                        } catch (_: Exception) {
                        } finally {
                            runCatching { mmr.release() }
                        }
                    }
                    val resolved = duration ?: (if (track.sizeBytes > 0) (track.sizeBytes * 8000L / 192000L).coerceAtLeast(30_000L) else 180_000L)
                    pendingDur[track.path] = resolved
                }

                if (pendingArt.size >= 6 || pendingDur.size >= 6) {
                    val artBatch = pendingArt.toMap()
                    val durBatch = pendingDur.toMap()
                    pendingArt.clear()
                    pendingDur.clear()
                    withContext(Dispatchers.Main) {
                        upcomingArtCache.putAll(artBatch)
                        upcomingDurationCache.putAll(durBatch)
                    }
                }
            }
            if (pendingArt.isNotEmpty() || pendingDur.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    upcomingArtCache.putAll(pendingArt)
                    upcomingDurationCache.putAll(pendingDur)
                }
            }
        }
    }

    FilesBottomSheet(
        visible = true,
        onDismissRequest = onDismiss,
        scrollable = false
    ) {
        val dismissSheet = LocalBottomSheetDismiss.current ?: onDismiss
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(540.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "PLAYING QUEUE",
                        color = colors.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Text(
                        text = "Up Next (${queue.size})",
                        color = colors.ink,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                Box(
                    modifier = Modifier
                        .pressScale(0.92f)
                        .clip(CircleShape)
                        .background(colors.track)
                        .clickable(role = Role.Button) {
                            haptics.selectionTick()
                            if (queue.size > 1) {
                                controller.clearQueue()
                            }
                            dismissSheet()
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear",
                            tint = colors.ink,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Clear",
                            color = colors.ink,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.line.copy(alpha = 0.5f))
            )
            Spacer(Modifier.height(12.dp))

            // Queue Content
            val queueListState = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(
                state = queueListState,
                overscrollEffect = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .absorbSheetInnerOverscroll(
                        canScrollBackward = { queueListState.canScrollBackward },
                        canScrollForward = { queueListState.canScrollForward }
                    ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // 1. NOW PLAYING Card
                if (currentTrack != null) {
                    item(key = "now_playing_section") {
                        Text(
                            text = "NOW PLAYING",
                            color = colors.mute,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(72.dp)
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            colors.accent.copy(alpha = 0.22f),
                                            colors.accent.copy(alpha = 0.05f)
                                        )
                                    ),
                                    RoundedCornerShape(22.dp)
                                )
                                .border(1.dp, colors.accent.copy(alpha = 0.40f), RoundedCornerShape(22.dp))
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                val nowArtBytes = state.embeddedArt ?: controller.getCachedArtwork(currentTrack.id)
                                val nowArtBitmap = upcomingArtCache[currentTrack.path] ?: remember(nowArtBytes) {
                                    nowArtBytes?.let { bytes ->
                                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                    }
                                }
                                if (nowArtBitmap != null) {
                                    Image(
                                        bitmap = nowArtBitmap,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    FileTypeIconOrThumbnail(
                                        item = currentTrack,
                                        width = 48.dp,
                                        height = 48.dp,
                                        cornerRadiusShape = RoundedCornerShape(14.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = currentTrack.name,
                                    color = if (state.isPlaying) colors.accent else colors.ink,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.basicMarquee(
                                        iterations = Int.MAX_VALUE,
                                        repeatDelayMillis = 10000,
                                        initialDelayMillis = 1200
                                    )
                                )
                                val dur = if (state.durationMs > 0L) {
                                    FileFormatters.formatDurationMmSs(state.durationMs)
                                } else {
                                    FileFormatters.formatBytes(currentTrack.sizeBytes)
                                }
                                Text(
                                    text = "${currentTrack.parentDisplayName.ifEmpty { "Audio File" }} • $dur",
                                    color = colors.mute,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .basicMarquee(
                                            iterations = Int.MAX_VALUE,
                                            repeatDelayMillis = 10000,
                                            initialDelayMillis = 1200
                                        )
                                )
                            }

                            Spacer(Modifier.width(10.dp))

                            Box(
                                modifier = Modifier
                                    .pressScale(0.92f)
                                    .size(34.dp)
                                    .background(
                                        if (state.isPlaying) colors.accent else colors.surface,
                                        CircleShape
                                    )
                                    .border(
                                        1.dp,
                                        if (state.isPlaying) Color.Transparent else colors.line,
                                        CircleShape
                                    )
                                    .clickable(role = Role.Button) {
                                        haptics.selectionTick()
                                        controller.togglePlayPause()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = "Play/Pause",
                                    tint = if (state.isPlaying) colors.accentInk else colors.ink,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                    }
                }

                // 2. NEXT IN QUEUE Header & List
                if (upcomingTracks.isNotEmpty()) {
                    item(key = "next_in_queue_header") {
                        val totalRemainingMs = upcomingTracks.sumOf { track ->
                            preloadedDurations[track.path]
                                ?: controller.getCachedDuration(track.path)
                                ?: upcomingDurationCache[track.path]
                                ?: (if (track.sizeBytes > 0) (track.sizeBytes * 8000L / 192000L).coerceAtLeast(30_000L) else 180_000L)
                        }
                        val minutes = totalRemainingMs / 60000
                        val seconds = (totalRemainingMs % 60000) / 1000
                        val durationText = "${minutes}m ${seconds}s"

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp, bottom = 8.dp, end = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "NEXT IN QUEUE (${upcomingTracks.size} TRACKS)",
                                color = colors.mute,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            )
                            Text(
                                text = durationText,
                                color = colors.mute,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            )
                        }
                    }

                    itemsIndexed(upcomingTracks, key = { index, item -> "${item.id}_${currentIndex + 1 + index}" }) { index, item ->
                        val queueTargetIndex = currentIndex + 1 + index
                        val trackDurationMs = preloadedDurations[item.path]
                            ?: controller.getCachedDuration(item.path)
                            ?: upcomingDurationCache[item.path]
                        val timeText = if (trackDurationMs != null && trackDurationMs > 0L) {
                            FileFormatters.formatDurationMmSs(trackDurationMs)
                        } else {
                            "--:--"
                        }
                        val subtitleText = "$timeText • ${FileFormatters.formatBytes(item.sizeBytes)}"

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressScale(0.97f)
                                .height(64.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(colors.track)
                                .clickable(role = Role.Button) {
                                    haptics.selectionTick()
                                    controller.seekToQueueIndex(queueTargetIndex)
                                }
                                .padding(start = 10.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                val cachedThumb = upcomingArtCache[item.path]
                                val trackArtBitmap = cachedThumb ?: remember(item.id) {
                                    controller.getCachedArtwork(item.id)?.let { bytes ->
                                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                    }
                                }
                                if (trackArtBitmap != null) {
                                    Image(
                                        bitmap = trackArtBitmap,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    FileTypeIconOrThumbnail(
                                        item = item,
                                        width = 44.dp,
                                        height = 44.dp,
                                        cornerRadiusShape = RoundedCornerShape(12.dp)
                                    )
                                }
                            }

                            Spacer(Modifier.width(12.dp))

                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    color = colors.ink,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = subtitleText,
                                    color = colors.mute,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }

                            Spacer(Modifier.width(6.dp))

                            Box(
                                modifier = Modifier
                                    .pressScale(0.92f)
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) {
                                        haptics.selectionTick()
                                        controller.removeQueueItem(queueTargetIndex)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove",
                                    tint = colors.mute,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                } else if (currentTrack == null) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Queue is empty",
                                color = colors.mute,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// 2. SLEEP TIMER SHEET (1:1 with GorillaMusic)
// -------------------------------------------------------------------------------------------------

@Composable
fun SleepTimerSheet(
    controller: AudioPlaybackController,
    onDismiss: () -> Unit
) {
    val colors = FilesTheme.colors
    val haptics = rememberHaptics()
    val timerEnd by controller.sleepTimerEndMs.collectAsStateWithLifecycle()

    val initialMinutes = remember {
        timerEnd?.let {
            ((it - System.currentTimeMillis()).coerceAtLeast(0L) / 60_000f).roundToInt()
        }?.coerceIn(5, 120) ?: 30
    }
    var selectedMinutes by remember { mutableFloatStateOf(initialMinutes.toFloat()) }
    var endOfSong by remember { mutableStateOf(false) }

    FilesBottomSheet(
        visible = true,
        onDismissRequest = onDismiss,
        scrollable = false
    ) {
        val dismissSheet = LocalBottomSheetDismiss.current ?: onDismiss
        val sleepScrollState = rememberScrollState()
        val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .absorbSheetInnerOverscroll(
                    canScrollBackward = { sleepScrollState.canScrollBackward },
                    canScrollForward = { sleepScrollState.canScrollForward }
                )
                .verticalScroll(sleepScrollState, overscrollEffect = null)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.accent.copy(alpha = 0.15f))
                            .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Sleep Timer",
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.ink
                        )
                        Text(
                            text = "Stop playback automatically",
                            fontSize = 12.sp,
                            color = colors.mute
                        )
                    }
                }

                if (timerEnd != null) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.c1Green.copy(alpha = 0.16f))
                            .border(1.dp, colors.c1Green.copy(alpha = 0.40f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "ACTIVE",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.c1Green
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // Preset Chips
            Text(
                text = "QUICK PRESETS",
                color = colors.mute,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(15, 30, 45, 60).forEach { mins ->
                    val isSelected = !endOfSong && selectedMinutes.roundToInt() == mins
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .pressScale(0.92f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) colors.accent else colors.track)
                            .clickable(role = Role.Button) {
                                haptics.selectionTick()
                                endOfSong = false
                                selectedMinutes = mins.toFloat()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$mins m",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isSelected) colors.accentInk else colors.ink
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // Custom Slider Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.track)
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Custom Duration",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.ink
                    )
                    Text(
                        text = "${selectedMinutes.roundToInt()} min",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.accent
                    )
                }

                CompactM3Slider(
                    value = selectedMinutes,
                    onValueChange = {
                        endOfSong = false
                        selectedMinutes = (it / 5f).roundToInt() * 5f
                    },
                    valueRange = 5f..120f,
                    steps = 22,
                    modifier = Modifier.padding(top = 4.dp)
                )

                val targetTime = Date(System.currentTimeMillis() + selectedMinutes.roundToInt() * 60_000L)
                val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(targetTime)
                Text(
                    text = "Stops at approximately $timeStr",
                    fontSize = 11.5.sp,
                    color = colors.mute
                )
            }

            Spacer(Modifier.height(14.dp))

            // Stop at End of Current Track Toggle Card (1:1 with GorillaMusic)
            val toggleCardShape = RoundedCornerShape(16.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScale(0.97f)
                    .clip(toggleCardShape)
                    .background(colors.track)
                    .clickable(role = Role.Switch) {
                        haptics.selectionTick()
                        endOfSong = !endOfSong
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (endOfSong) colors.accent.copy(alpha = 0.15f)
                                else colors.ink.copy(alpha = 0.08f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = null,
                            tint = if (endOfSong) colors.accent else colors.ink,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "End of current track",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.ink
                        )
                        Text(
                            text = "Finish active song before stopping",
                            fontSize = 11.5.sp,
                            color = colors.mute
                        )
                    }
                }
                com.example.files.core.designsystem.component.FilesSwitch(
                    checked = endOfSong,
                    onCheckedChange = {
                        haptics.selectionTick()
                        endOfSong = it
                    }
                )
            }

            Spacer(Modifier.height(20.dp))

            // Action Buttons (Start / Turn Off / Reset)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val isTimerActive = timerEnd != null
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .pressScale(0.94f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.track)
                        .clickable(role = Role.Button) {
                            haptics.selectionTick()
                            controller.cancelSleepTimer()
                            selectedMinutes = 30f
                            endOfSong = false
                            if (isTimerActive) dismissSheet()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isTimerActive) "Turn Off" else "Reset",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isTimerActive) colors.c4Red else colors.ink
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1.5f)
                        .pressScale(0.94f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.accent)
                        .clickable(role = Role.Button) {
                            haptics.selectionTick()
                            if (endOfSong) {
                                controller.setSleepTimerEndOfSong()
                            } else {
                                controller.setSleepTimer(selectedMinutes.roundToInt())
                            }
                            dismissSheet()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isTimerActive) "Update Timer" else "Start Timer",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.accentInk
                    )
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// 3. CONNECTED AUDIO DEVICES SHEET (1:1 with GorillaMusic)
// -------------------------------------------------------------------------------------------------

data class AudioOutputDeviceItem(
    val id: Int,
    val name: String,
    val subtext: String,
    val typeTag: String,
    val icon: ImageVector,
    val isCurrent: Boolean,
)

@Composable
fun AudioDevicesSheet(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = FilesTheme.colors
    val haptics = rememberHaptics()
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    var currentVolume by remember {
        mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
    }
    val maxVolume = remember {
        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }

    val devices = remember { mutableStateListOf<AudioOutputDeviceItem>() }

    fun refreshDevices() {
        devices.clear()
        val availableOutputs = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull() ?: emptyArray()

        val internalDevice = availableOutputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
                it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
        }
        val btDevice = availableOutputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
        }

        devices.add(
            AudioOutputDeviceItem(
                id = internalDevice?.id ?: -1,
                name = "This Device",
                subtext = "Internal Speaker",
                typeTag = "System",
                icon = Icons.Rounded.PhoneAndroid,
                isCurrent = btDevice == null
            )
        )

        availableOutputs.forEach { dev ->
            val (icon, typeTag) = when (dev.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER -> Icons.Rounded.Bluetooth to "Bluetooth"
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_USB_HEADSET -> Icons.Rounded.Headset to "Wired"
                else -> null
            } ?: return@forEach

            val name = dev.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Audio Accessory"
            devices.add(
                AudioOutputDeviceItem(
                    id = dev.id,
                    name = name,
                    subtext = typeTag,
                    typeTag = typeTag,
                    icon = icon,
                    isCurrent = true
                )
            )
        }
    }

    LaunchedEffect(Unit) {
        refreshDevices()
    }

    FilesBottomSheet(
        visible = true,
        onDismissRequest = onDismiss,
        scrollable = false
    ) {
        val dismissSheet = LocalBottomSheetDismiss.current ?: onDismiss
        val sleepScrollState = rememberScrollState()
        val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .absorbSheetInnerOverscroll(
                    canScrollBackward = { sleepScrollState.canScrollBackward },
                    canScrollForward = { sleepScrollState.canScrollForward }
                )
                .verticalScroll(sleepScrollState, overscrollEffect = null)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.accent.copy(alpha = 0.15f))
                            .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speaker,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Connected Devices",
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.ink
                        )
                        Text(
                            text = "Audio output destination & volume",
                            fontSize = 12.sp,
                            color = colors.mute
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // Volume Control Slider Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.track)
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Media Volume",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.ink
                    )
                    Text(
                        text = "${((currentVolume.toFloat() / maxVolume) * 100).roundToInt()}%",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.accent
                    )
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeDown,
                        contentDescription = "Volume Down",
                        tint = colors.mute,
                        modifier = Modifier.size(20.dp)
                    )

                    CompactM3Slider(
                        value = currentVolume.toFloat(),
                        onValueChange = {
                            currentVolume = it.roundToInt()
                            runCatching {
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, currentVolume, 0)
                            }
                        },
                        valueRange = 0f..maxVolume.toFloat(),
                        modifier = Modifier.weight(1f)
                    )

                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "Volume Up",
                        tint = colors.mute,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            // Available Devices Section
            Text(
                text = "AVAILABLE OUTPUTS",
                color = colors.mute,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.track)
            ) {
                devices.forEachIndexed { idx, dev ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (dev.isCurrent) colors.accent.copy(alpha = 0.16f) else colors.surface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = dev.icon,
                                contentDescription = null,
                                tint = if (dev.isCurrent) colors.accent else colors.ink,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(Modifier.weight(1f)) {
                            Text(
                                text = dev.name,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = dev.subtext,
                                fontSize = 12.sp,
                                color = colors.mute,
                                maxLines = 1
                            )
                        }

                        if (dev.isCurrent) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.accent.copy(alpha = 0.15f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "Active",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.accent
                                )
                            }
                        }
                    }

                    if (idx < devices.lastIndex) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(colors.line.copy(alpha = 0.5f))
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Open Bluetooth Settings Button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScale(0.95f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.track)
                    .clickable(role = Role.Button) {
                        haptics.selectionTick()
                        runCatching {
                            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                            context.startActivity(intent)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Bluetooth,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Bluetooth Settings",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.ink
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactM3Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0
) {
    val colors = FilesTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val sliderColors = SliderDefaults.colors(
        thumbColor = colors.accent,
        activeTrackColor = colors.accent,
        inactiveTrackColor = colors.surface,
        activeTickColor = colors.accentInk.copy(alpha = 0.6f),
        inactiveTickColor = colors.mute.copy(alpha = 0.45f)
    )
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        steps = steps,
        interactionSource = interactionSource,
        colors = sliderColors,
        thumb = {
            SliderDefaults.Thumb(
                interactionSource = interactionSource,
                colors = sliderColors,
                thumbSize = DpSize(4.dp, 34.dp)
            )
        },
        track = { sliderState ->
            SliderDefaults.Track(
                sliderState = sliderState,
                colors = sliderColors,
                modifier = Modifier.height(12.dp)
            )
        },
        modifier = modifier
    )
}
