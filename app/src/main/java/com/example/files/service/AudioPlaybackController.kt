package com.example.files.service

import android.content.ComponentName
import android.content.Context
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.NaturalOrderComparator
import com.example.files.data.crypto.SeekableDecryptingInputStream
import com.example.files.data.crypto.VaultMediaDataSource
import com.example.files.domain.model.AudioPlaybackState
import com.example.files.domain.model.AudioTechInfo
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.VaultRepository
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AudioPlaybackController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: DispatcherProvider,
    private val storageRepository: StorageRepository,
    private val vaultRepository: VaultRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatchers.main)

    private val _playbackState = MutableStateFlow(AudioPlaybackState())
    val playbackState: StateFlow<AudioPlaybackState> = _playbackState.asStateFlow()

    private val _sleepTimerEndMs = MutableStateFlow<Long?>(null)
    val sleepTimerEndMs: StateFlow<Long?> = _sleepTimerEndMs.asStateFlow()
    private var sleepTimerJob: Job? = null
    private var pauseAtEndOfSong: Boolean = false

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private val pendingControllerActions = ArrayList<(MediaController) -> Unit>()

    private var activeQueue: List<FileItem> = emptyList()
    private var positionTickerJob: Job? = null
    private var artworkLoadJob: Job? = null
    private var lastArtworkItemId: String? = null

    private val artworkCache = object : LruCache<String, ByteArray>(ARTWORK_CACHE_MAX_BYTES) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size.coerceAtLeast(1)
    }

    private val durationCache = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val _queueDurations = MutableStateFlow<Map<String, Long>>(emptyMap())
    val queueDurations: StateFlow<Map<String, Long>> = _queueDurations.asStateFlow()
    private var durationPreloadJob: Job? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncPlayerState()
            if (isPlaying) {
                startPositionTicker()
            } else {
                stopPositionTicker()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (pauseAtEndOfSong && playbackState == Player.STATE_ENDED) {
                pauseAtEndOfSong = false
                _sleepTimerEndMs.value = null
            }
            syncPlayerState()
            if (mediaController?.isPlaying == true) {
                startPositionTicker()
            } else {
                stopPositionTicker()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (pauseAtEndOfSong && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                pauseAtEndOfSong = false
                _sleepTimerEndMs.value = null
                mediaController?.pause()
            }
            syncPlayerState()
            val currentItem = _playbackState.value.currentItem
            if (currentItem != null) {
                loadEmbeddedArtworkForCurrentItem(currentItem)
                loadTechInfoForCurrentItem(currentItem)
                if (!currentItem.isVaultItem) {
                    scope.launch(dispatchers.io) {
                        runCatching { storageRepository.recordFileOpened(currentItem) }
                    }
                }
            }
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            val streamArt = mediaMetadata.artworkData
            if (streamArt != null && _playbackState.value.embeddedArt == null) {
                val currentId = _playbackState.value.currentItem?.id
                if (currentId != null) {
                    artworkCache.put(currentId, streamArt)
                }
                _playbackState.update { state ->
                    if (state.currentItem != null && state.embeddedArt == null) {
                        state.copy(embeddedArt = streamArt)
                    } else {
                        state
                    }
                }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            syncPlayerState()
        }
    }

    init {
        scope.launch {
            vaultRepository.isVaultUnlocked.collect { unlocked ->
                if (!unlocked) {
                    val currentState = _playbackState.value
                    if (currentState.currentItem?.isVaultItem == true ||
                        currentState.queue.any { it.isVaultItem }
                    ) {
                        stopAndClose()
                    }
                }
            }
        }
    }

    fun playQueue(items: List<FileItem>, startIndex: Int = 0) {
        if (items.isEmpty()) return

        val initialItem = items.getOrElse(startIndex.coerceIn(0, items.lastIndex)) { items.first() }

        val resolvedItems = if (items.size == 1 && !initialItem.isVaultItem && initialItem.path.isNotBlank()) {
            val parent = File(initialItem.path).parentFile
            if (parent != null && parent.isDirectory) {
                val siblings = parent.listFiles { f ->
                    f.isFile && !f.name.startsWith(".") &&
                        FileCategoryClassifier.classify(f.name) == FileCategory.AUDIO
                }?.sortedWith { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
                if (!siblings.isNullOrEmpty() && siblings.size > 1) {
                    siblings.map { file ->
                        FileItem(
                            id = file.absolutePath,
                            path = file.absolutePath,
                            name = file.name,
                            sizeBytes = file.length(),
                            lastModifiedMs = file.lastModified(),
                            isDirectory = false,
                            mimeType = FileCategoryClassifier.mimeTypeForName(file.name, false),
                            category = FileCategory.AUDIO,
                            parentPath = parent.absolutePath,
                            parentDisplayName = parent.name
                        )
                    }
                } else {
                    items
                }
            } else {
                items
            }
        } else {
            items
        }

        val safeIndex = if (resolvedItems !== items) {
            resolvedItems.indexOfFirst { it.path == initialItem.path }.coerceAtLeast(0)
        } else {
            startIndex.coerceIn(0, resolvedItems.lastIndex)
        }

        scope.launch {
            activeQueue = resolvedItems
            val cachedArt = artworkCache.get(initialItem.id)
            lastArtworkItemId = null

            _playbackState.value = AudioPlaybackState(
                isPlaying = true,
                currentItem = initialItem,
                queue = resolvedItems,
                currentIndex = safeIndex,
                positionMs = 0L,
                durationMs = 0L,
                embeddedArt = cachedArt
            )

            if (!initialItem.isVaultItem) {
                launch(dispatchers.io) {
                    runCatching { storageRepository.recordFileOpened(initialItem) }
                }
            }

            preloadQueueDurations(resolvedItems)

            val initialArt = cachedArt ?: withContext(dispatchers.io) {
                extractEmbeddedArtwork(initialItem)?.also { bytes ->
                    artworkCache.put(initialItem.id, bytes)
                }
            }
            if (initialArt != null && _playbackState.value.currentItem?.id == initialItem.id) {
                lastArtworkItemId = initialItem.id
                _playbackState.update { it.copy(embeddedArt = initialArt) }
            }

            val mediaItems = resolvedItems.mapIndexed { idx, fileItem ->
                val artForItem = if (idx == safeIndex) {
                    initialArt
                } else {
                    artworkCache.get(fileItem.id)
                }
                buildMediaItem(fileItem, artForItem)
            }

            withController { controller ->
                if (_playbackState.value.queue !== resolvedItems) return@withController
                controller.setMediaItems(mediaItems, safeIndex, 0L)
                controller.prepare()
                controller.play()
                syncPlayerState()
                startPositionTicker()
            }
        }
    }

    fun togglePlayPause() {
        scope.launch {
            withController { controller ->
                if (controller.mediaItemCount == 0) return@withController
                if (controller.isPlaying) {
                    controller.pause()
                } else {
                    if (controller.playbackState == Player.STATE_ENDED) {
                        controller.seekTo(controller.currentMediaItemIndex.coerceAtLeast(0), 0L)
                    }
                    if (controller.playbackState == Player.STATE_IDLE) {
                        controller.prepare()
                    }
                    controller.play()
                }
                syncPlayerState()
            }
        }
    }

    fun pause() {
        scope.launch {
            withController { controller ->
                if (controller.isPlaying) {
                    controller.pause()
                    syncPlayerState()
                }
            }
        }
    }

    private var pendingSeekTargetMs: Long? = null
    private var pendingSeekUntilMs: Long = 0L

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        val maxDur = _playbackState.value.durationMs
        val optimisticTarget = if (maxDur > 0L) clamped.coerceAtMost(maxDur) else clamped
        pendingSeekTargetMs = optimisticTarget
        pendingSeekUntilMs = android.os.SystemClock.elapsedRealtime() + 450L
        _playbackState.update { state ->
            state.copy(positionMs = optimisticTarget)
        }
        scope.launch {
            withController { controller ->
                if (controller.mediaItemCount == 0) return@withController
                val duration = controller.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                val target = if (duration != null) clamped.coerceAtMost(duration) else clamped
                pendingSeekTargetMs = target
                pendingSeekUntilMs = android.os.SystemClock.elapsedRealtime() + 450L
                controller.seekTo(target)
                syncPlayerState()
            }
        }
    }

    fun seekBy(deltaMs: Long) {
        scope.launch {
            withController { controller ->
                if (controller.mediaItemCount == 0) return@withController
                val currentPos = controller.currentPosition.coerceAtLeast(0L)
                val duration = controller.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                val rawTarget = (currentPos + deltaMs).coerceAtLeast(0L)
                val target = if (duration != null) rawTarget.coerceAtMost(duration) else rawTarget
                controller.seekTo(target)
                syncPlayerState()
            }
        }
    }

    fun skipPrevious() {
        scope.launch {
            withController { controller ->
                if (controller.mediaItemCount == 0) return@withController
                if (controller.currentPosition > RESTART_THRESHOLD_MS) {
                    controller.seekTo(0L)
                } else if (controller.hasPreviousMediaItem()) {
                    controller.seekToPreviousMediaItem()
                } else if (controller.mediaItemCount > 1 && controller.repeatMode == Player.REPEAT_MODE_ALL) {
                    controller.seekTo(controller.mediaItemCount - 1, 0L)
                } else {
                    controller.seekTo(0L)
                }
                syncPlayerState()
            }
        }
    }

    fun skipNext() {
        scope.launch {
            withController { controller ->
                if (controller.mediaItemCount == 0) return@withController
                if (controller.hasNextMediaItem()) {
                    controller.seekToNextMediaItem()
                } else if (controller.mediaItemCount > 1 && controller.repeatMode == Player.REPEAT_MODE_ALL) {
                    controller.seekTo(0, 0L)
                }
                syncPlayerState()
            }
        }
    }

    fun seekToQueueIndex(index: Int) {
        scope.launch {
            withController { controller ->
                if (index in 0 until controller.mediaItemCount) {
                    controller.seekTo(index, 0L)
                    controller.play()
                    syncPlayerState()
                }
            }
        }
    }

    fun removeQueueItem(index: Int) {
        scope.launch {
            withController { controller ->
                if (index in 0 until controller.mediaItemCount && index in activeQueue.indices) {
                    controller.removeMediaItem(index)
                    activeQueue = activeQueue.toMutableList().also { it.removeAt(index) }
                    syncPlayerState()
                }
            }
        }
    }

    fun getCachedArtwork(itemId: String): ByteArray? = artworkCache.get(itemId)

    fun getCachedDuration(path: String): Long? = durationCache[path]

    private fun preloadQueueDurations(items: List<FileItem>) {
        durationPreloadJob?.cancel()
        durationPreloadJob = scope.launch(dispatchers.io) {
            val resolvedMap = LinkedHashMap<String, Long>(items.size)
            for (item in items) {
                val cached = durationCache[item.path]
                if (cached != null && cached > 0L) {
                    resolvedMap[item.path] = cached
                    continue
                }
                var duration: Long? = null
                if (item.path.startsWith("/")) {
                    runCatching {
                        val projection = arrayOf(android.provider.MediaStore.Audio.Media.DURATION)
                        val selection = "${android.provider.MediaStore.Audio.Media.DATA} = ?"
                        val selectionArgs = arrayOf(item.path)
                        context.contentResolver.query(
                            android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            projection,
                            selection,
                            selectionArgs,
                            null
                        )?.use { c ->
                            if (c.moveToFirst()) {
                                val durIdx = c.getColumnIndex(android.provider.MediaStore.Audio.Media.DURATION)
                                if (durIdx >= 0 && !c.isNull(durIdx)) {
                                    duration = c.getLong(durIdx)
                                }
                            }
                        }
                    }
                }
                if (duration == null || duration!! <= 0L) {
                    val mmr = MediaMetadataRetriever()
                    runCatching {
                        val f = File(item.path)
                        if (f.exists()) {
                            mmr.setDataSource(f.absolutePath)
                        } else if (!item.uriString.isNullOrBlank()) {
                            mmr.setDataSource(context, Uri.parse(item.uriString))
                        }
                        duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    }
                    runCatching { mmr.release() }
                }
                val finalDuration = duration?.takeIf { it > 0L }
                    ?: (if (item.sizeBytes > 0L) (item.sizeBytes * 8000L / 192000L).coerceAtLeast(30_000L) else 180_000L)
                durationCache[item.path] = finalDuration
                resolvedMap[item.path] = finalDuration
            }
            _queueDurations.value = durationCache.toMap()
        }
    }

    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        pauseAtEndOfSong = false
        if (minutes <= 0) {
            _sleepTimerEndMs.value = null
            return
        }
        val targetMs = System.currentTimeMillis() + minutes * 60_000L
        _sleepTimerEndMs.value = targetMs
        sleepTimerJob = scope.launch {
            delay(minutes * 60_000L)
            _sleepTimerEndMs.value = null
            withController { controller ->
                controller.pause()
                syncPlayerState()
            }
        }
    }

    fun setSleepTimerEndOfSong() {
        sleepTimerJob?.cancel()
        pauseAtEndOfSong = true
        _sleepTimerEndMs.value = System.currentTimeMillis() + 60_000L
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        pauseAtEndOfSong = false
        _sleepTimerEndMs.value = null
    }

    fun clearQueue() {
        scope.launch {
            withController { controller ->
                val count = controller.mediaItemCount
                val currentIdx = controller.currentMediaItemIndex
                if (count > 1 && currentIdx in 0 until count) {
                    val currentItem = activeQueue.getOrNull(currentIdx)
                    if (currentItem != null) {
                        activeQueue = listOf(currentItem)
                    }
                    if (currentIdx + 1 < count) {
                        controller.removeMediaItems(currentIdx + 1, count)
                    }
                    if (currentIdx > 0) {
                        controller.removeMediaItems(0, currentIdx)
                    }
                    syncPlayerState()
                }
            }
        }
    }

    fun toggleShuffle() {
        scope.launch {
            withController { controller ->
                controller.shuffleModeEnabled = !controller.shuffleModeEnabled
                syncPlayerState()
            }
        }
    }

    fun cycleRepeat() {
        scope.launch {
            withController { controller ->
                val next = when (controller.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                controller.repeatMode = next
                syncPlayerState()
            }
        }
    }

    fun stopAndClose() {
        scope.launch {
            stopPositionTicker()
            artworkLoadJob?.cancel()
            artworkLoadJob = null
            lastArtworkItemId = null
            activeQueue = emptyList()
            _playbackState.value = AudioPlaybackState()

            mediaController?.let { controller ->
                controller.stop()
                controller.clearMediaItems()
            }
        }
    }

    private fun withController(action: (MediaController) -> Unit) {
        val existing = mediaController
        if (existing != null && existing.isConnected) {
            action(existing)
            return
        }

        pendingControllerActions.add(action)
        if (controllerFuture != null) return

        val sessionToken = SessionToken(
            context,
            ComponentName(context, MediaPlaybackService::class.java)
        )
        val future = MediaController.Builder(context, sessionToken)
            .setListener(
                object : MediaController.Listener {
                    override fun onDisconnected(controller: MediaController) {
                        scope.launch {
                            if (mediaController === controller) {
                                mediaController = null
                                controllerFuture = null
                                stopPositionTicker()
                            }
                        }
                    }
                }
            )
            .buildAsync()
        controllerFuture = future

        future.addListener(
            {
                try {
                    val controller = future.get()
                    mediaController = controller
                    controller.removeListener(playerListener)
                    controller.addListener(playerListener)
                    val actionsToRun = ArrayList(pendingControllerActions)
                    pendingControllerActions.clear()
                    actionsToRun.forEach { it(controller) }
                } catch (_: Exception) {
                    controllerFuture = null
                    pendingControllerActions.clear()
                    _playbackState.update { it.copy(isPlaying = false) }
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    private fun syncPlayerState() {
        val controller = mediaController ?: return
        if (activeQueue.isEmpty() || controller.mediaItemCount == 0) return

        val idx = controller.currentMediaItemIndex.coerceIn(0, activeQueue.lastIndex)
        val item = activeQueue.getOrNull(idx) ?: return
        val rawDuration = controller.duration
        val resolvedDuration = if (rawDuration != C.TIME_UNSET && rawDuration > 0L) {
            rawDuration
        } else {
            _playbackState.value.durationMs.takeIf { _playbackState.value.currentItem?.id == item.id } ?: 0L
        }
        val rawPosition = controller.currentPosition.coerceAtLeast(0L)
        val pendingTarget = pendingSeekTargetMs
        val effectiveRawPosition = if (pendingTarget != null) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (kotlin.math.abs(rawPosition - pendingTarget) <= 1000L || now >= pendingSeekUntilMs) {
                pendingSeekTargetMs = null
                rawPosition
            } else {
                pendingTarget
            }
        } else {
            rawPosition
        }
        val resolvedPosition = if (resolvedDuration > 0L) {
            effectiveRawPosition.coerceAtMost(resolvedDuration)
        } else {
            effectiveRawPosition
        }
        val art = artworkCache.get(item.id)
            ?: controller.mediaMetadata.artworkData
            ?: _playbackState.value.embeddedArt.takeIf { _playbackState.value.currentItem?.id == item.id }

        _playbackState.value = AudioPlaybackState(
            isPlaying = controller.isPlaying,
            currentItem = item,
            queue = activeQueue,
            currentIndex = idx,
            positionMs = resolvedPosition,
            durationMs = resolvedDuration,
            embeddedArt = art,
            shuffle = controller.shuffleModeEnabled,
            repeatMode = controller.repeatMode,
            techInfo = _playbackState.value.techInfo.takeIf { _playbackState.value.currentItem?.id == item.id }
        )
    }

    private fun loadTechInfoForCurrentItem(item: FileItem) {
        scope.launch(dispatchers.io) {
            val retriever = MediaMetadataRetriever()
            var bitrate = 0
            var bitDepth = 0
            try {
                val localFile = File(item.path)
                if (localFile.exists()) {
                    retriever.setDataSource(localFile.absolutePath)
                } else if (!item.uriString.isNullOrBlank()) {
                    retriever.setDataSource(context, Uri.parse(item.uriString))
                }
                bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                    ?.toIntOrNull()?.div(1000) ?: 0
                bitDepth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)
                    ?.toIntOrNull() ?: 0
            } catch (_: Exception) {
            } finally {
                runCatching { retriever.release() }
            }

            var sampleRate = 0
            var channels = 0
            var encoding = "—"
            var codec = "—"
            val extractor = MediaExtractor()
            try {
                val localFile = File(item.path)
                if (localFile.exists()) {
                    extractor.setDataSource(localFile.absolutePath)
                } else if (!item.uriString.isNullOrBlank()) {
                    extractor.setDataSource(context, Uri.parse(item.uriString), null)
                }
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (!mime.startsWith("audio/")) continue
                    if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    encoding = mime.substringAfter('/').uppercase()
                    codec = when {
                        mime.contains("flac", ignoreCase = true) -> "FLAC"
                        mime.contains("mp4a", ignoreCase = true) || mime.contains("aac", ignoreCase = true) -> "AAC"
                        mime.contains("mpeg", ignoreCase = true) || mime.contains("mp3", ignoreCase = true) -> "MP3"
                        mime.contains("opus", ignoreCase = true) -> "Opus"
                        mime.contains("vorbis", ignoreCase = true) -> "Vorbis"
                        mime.contains("alac", ignoreCase = true) -> "ALAC"
                        mime.contains("raw", ignoreCase = true) || mime.contains("pcm", ignoreCase = true) -> "PCM"
                        else -> mime.substringAfter('/').uppercase()
                    }
                    if (bitrate == 0 && fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        bitrate = fmt.getInteger(MediaFormat.KEY_BIT_RATE) / 1000
                    }
                    if (bitDepth == 0 && fmt.containsKey("bits-per-sample")) {
                        bitDepth = fmt.getInteger("bits-per-sample")
                    }
                    break
                }
            } catch (_: Exception) {
            } finally {
                runCatching { extractor.release() }
            }

            val ext = item.name.substringAfterLast('.', "").uppercase()
            val format = ext.ifBlank { codec }
            val isLossless = format in setOf("FLAC", "ALAC", "WAV", "AIFF", "PCM", "APE", "DSD") ||
                codec in setOf("FLAC", "ALAC", "PCM", "RAW")

            val tech = AudioTechInfo(
                format = format,
                codec = codec,
                encoding = encoding,
                bitrateKbps = bitrate,
                bitDepth = bitDepth,
                sampleRateHz = sampleRate,
                channels = channels,
                isLossless = isLossless
            )

            _playbackState.update { state ->
                if (state.currentItem?.id == item.id) {
                    state.copy(techInfo = tech)
                } else {
                    state
                }
            }
        }
    }

    private fun startPositionTicker() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (true) {
                val controller = mediaController
                if (controller == null || !controller.isConnected || !controller.isPlaying) {
                    syncPlayerState()
                    break
                }
                syncPlayerState()
                delay(POSITION_UPDATE_INTERVAL_MS)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    private fun loadEmbeddedArtworkForCurrentItem(item: FileItem) {
        if (lastArtworkItemId == item.id && _playbackState.value.embeddedArt != null) return
        lastArtworkItemId = item.id

        val cached = artworkCache.get(item.id)
        if (cached != null) {
            _playbackState.update { state ->
                if (state.currentItem?.id == item.id) state.copy(embeddedArt = cached) else state
            }
            return
        }

        artworkLoadJob?.cancel()
        artworkLoadJob = scope.launch {
            val extracted = withContext(dispatchers.io) {
                extractEmbeddedArtwork(item)
            }
            if (extracted != null) {
                artworkCache.put(item.id, extracted)
            }
            _playbackState.update { state ->
                if (state.currentItem?.id == item.id) {
                    state.copy(embeddedArt = extracted ?: state.embeddedArt)
                } else {
                    state
                }
            }
        }
    }

    private suspend fun extractEmbeddedArtwork(item: FileItem): ByteArray? {
        if (item.isVaultItem) {
            val vaultId = item.vaultId ?: return null
            val streamResult = vaultRepository.openDecryptedStream(vaultId)
            val stream = (streamResult as? AppResult.Success)?.data ?: return null
            if (stream !is SeekableDecryptingInputStream) {
                runCatching { stream.close() }
                return null
            }
            val retriever = MediaMetadataRetriever()
            val dataSource = SeekableVaultRetrieverDataSource(stream)
            return try {
                retriever.setDataSource(dataSource)
                retriever.embeddedPicture
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
                runCatching { dataSource.close() }
            }
        }

        val retriever = MediaMetadataRetriever()
        return try {
            val localFile = item.path.takeIf { it.isNotBlank() }?.let(::File)
            when {
                localFile != null && localFile.exists() && localFile.canRead() -> {
                    retriever.setDataSource(localFile.absolutePath)
                }
                !item.uriString.isNullOrBlank() -> {
                    retriever.setDataSource(context, Uri.parse(item.uriString))
                }
                else -> return null
            }
            retriever.embeddedPicture
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun buildMediaItem(item: FileItem, artworkBytes: ByteArray?): MediaItem {
        val mediaUri = when {
            item.isVaultItem && item.vaultId != null -> {
                VaultMediaDataSource.buildVaultUri(item.vaultId)
            }
            !item.uriString.isNullOrBlank() -> {
                Uri.parse(item.uriString)
            }
            else -> {
                Uri.fromFile(File(item.path))
            }
        }

        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(item.name)
            .setSubtitle(item.parentDisplayName)
            .setArtist(item.parentDisplayName)
            .setIsPlayable(true)

        if (artworkBytes != null && !item.isVaultItem) {
            metadataBuilder.setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }

        val builder = MediaItem.Builder()
            .setMediaId(item.id)
            .setUri(mediaUri)
            .setMediaMetadata(metadataBuilder.build())

        if (item.mimeType.isNotBlank() && item.mimeType != "application/octet-stream") {
            builder.setMimeType(item.mimeType)
        }
        return builder.build()
    }

    private class SeekableVaultRetrieverDataSource(
        private val stream: SeekableDecryptingInputStream
    ) : MediaDataSource() {

        @Synchronized
        @Throws(IOException::class)
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (size == 0) return 0
            if (position < 0L || position >= stream.plaintextSize) return -1
            stream.seekTo(position)
            return stream.read(buffer, offset, size)
        }

        @Synchronized
        @Throws(IOException::class)
        override fun getSize(): Long = stream.plaintextSize

        @Synchronized
        @Throws(IOException::class)
        override fun close() {
            stream.close()
        }
    }

    companion object {
        private const val POSITION_UPDATE_INTERVAL_MS: Long = 250L
        private const val RESTART_THRESHOLD_MS: Long = 3_000L
        private const val ARTWORK_CACHE_MAX_BYTES: Int = 8 * 1024 * 1024
    }
}
