package com.example.files.feature.viewer.video

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.NaturalOrderComparator
import com.example.files.data.crypto.VaultMediaDataSourceFactory
import com.example.files.data.db.VideoPositionDao
import com.example.files.data.db.VideoPositionEntity
import com.example.files.domain.model.AppSettings
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileDetails
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.SortField
import com.example.files.domain.repository.FavoritesRepository
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.TrashRepository
import com.example.files.domain.repository.VaultRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject

enum class VideoAspectRatio(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    SIXTEEN_NINE("16:9"),
    FOUR_THREE("4:3")
}

@Immutable
data class TrackInfo(
    val id: String,
    val name: String,
    val isSelected: Boolean,
    val groupIndex: Int,
    val trackIndex: Int
)

@Immutable
data class VideoViewerUiState(
    val filePath: String = "",
    val fileName: String = "",
    val fileSizeBytes: Long = 0L,
    val isPlaying: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isRepeatEnabled: Boolean = false,
    val aspectRatio: VideoAspectRatio = VideoAspectRatio.FIT,
    val areControlsVisible: Boolean = true,
    val audioTracks: List<TrackInfo> = emptyList(),
    val subtitleTracks: List<TrackInfo> = emptyList(),
    val resumePositionAvailableMs: Long? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val isFrameReady: Boolean = false,
    val isVaultItem: Boolean = false,
    val siblingVideos: List<FileItem> = emptyList(),
    val currentSiblingIndex: Int = 0
)

@HiltViewModel
@OptIn(UnstableApi::class)
class VideoViewerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val videoPositionDao: VideoPositionDao,
    private val dispatcherProvider: DispatcherProvider,
    private val vaultMediaDataSourceFactory: VaultMediaDataSourceFactory,
    private val favoritesRepository: FavoritesRepository,
    private val storageRepository: StorageRepository,
    private val trashRepository: TrashRepository,
    private val vaultRepository: VaultRepository,
    private val settingsRepository: SettingsRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    val appSettings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    private val initialPath: String = runCatching {
        val raw = savedStateHandle.get<String>("filePath").orEmpty()
        URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
    }.getOrDefault(savedStateHandle.get<String>("filePath").orEmpty())
    private fun buildExoPlayer(): ExoPlayer = ExoPlayer.Builder(
        context,
        DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableAudioTrackPlaybackParams(true)
    )
        .setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder()
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .build(),
            /* handleAudioFocus = */ true
        )
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                vaultMediaDataSourceFactory,
                androidx.media3.extractor.DefaultExtractorsFactory().apply {
                    setConstantBitrateSeekingEnabled(true)
                }
            )
        )
        .build().apply {
            trackSelectionParameters = trackSelectionParameters
                .buildUpon()
                .setAudioOffloadPreferences(
                    TrackSelectionParameters.AudioOffloadPreferences.Builder()
                        .setAudioOffloadMode(TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
                        .build()
                )
                .build()
        }

    private val defaultPlayer: ExoPlayer = buildExoPlayer()
    var player: ExoPlayer = defaultPlayer
        private set

    val favoritePaths: StateFlow<Set<String>> = favoritesRepository.observeFavoritePaths()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun toggleBookmark(onFeedback: (String) -> Unit) {
        val path = _uiState.value.filePath
        if (path.isEmpty()) return
        viewModelScope.launch {
            val file = File(path)
            val item = FileItem(
                id = path,
                name = file.name,
                path = path,
                parentPath = file.parent ?: "",
                parentDisplayName = file.parentFile?.name ?: "Storage",
                isDirectory = false,
                sizeBytes = file.length(),
                lastModifiedMs = file.lastModified(),
                mimeType = "video/*"
            )
            val nowFav = favoritesRepository.toggleFavorite(item)
            onFeedback(if (nowFav) "Added to Favorites" else "Removed from Favorites")
        }
    }

    suspend fun loadDetails(): FileDetails? {
        val path = _uiState.value.filePath
        if (path.isEmpty()) return null
        val file = File(path)
        val item = FileItem(
            id = path,
            name = file.name,
            path = path,
            parentPath = file.parent ?: "",
            parentDisplayName = file.parentFile?.name ?: "Storage",
            isDirectory = false,
            sizeBytes = file.length(),
            lastModifiedMs = file.lastModified(),
            mimeType = "video/*"
        )
        return when (val res = storageRepository.getFileDetails(item)) {
            is AppResult.Success -> res.data
            is AppResult.Error -> null
        }
    }

    fun restoreFromVault(onRestored: (String) -> Unit, onError: (String) -> Unit) {
        val path = _uiState.value.filePath
        if (!path.startsWith("vault://")) return
        val vaultId = path.removePrefix("vault://").toLongOrNull()
        if (vaultId == null) {
            onError("Invalid vault item")
            return
        }
        viewModelScope.launch {
            val vaultItem = vaultRepository.observeVaultItems().first().firstOrNull { it.id == vaultId }
            if (vaultItem == null) {
                onError("Item not found in vault")
                return@launch
            }
            player.pause()
            when (val res = vaultRepository.exportFromVault(vaultItem, destinationDirPath = null)) {
                is AppResult.Success -> onRestored("Restored to original folder")
                is AppResult.Error -> onError(res.message)
            }
        }
    }

    fun deleteVideo(onDeleted: (String) -> Unit, onError: (String) -> Unit) {
        val path = _uiState.value.filePath
        if (path.isEmpty()) return
        viewModelScope.launch {
            val file = File(path)
            val item = FileItem(
                id = path,
                name = file.name,
                path = path,
                parentPath = file.parent ?: "",
                parentDisplayName = file.parentFile?.name ?: "Storage",
                isDirectory = false,
                sizeBytes = file.length(),
                lastModifiedMs = file.lastModified(),
                mimeType = "video/*"
            )
            val moveToTrash = settingsRepository.getSnapshot().moveToRecycleBin
            if (moveToTrash) {
                when (val res = trashRepository.moveToTrash(listOf(item))) {
                    is AppResult.Success -> {
                        storageRepository.notifyPathsChanged(item.path, item.parentPath)
                        onDeleted("Moved to recycle bin")
                    }
                    is AppResult.Error -> onError(res.message)
                }
            } else {
                val deleted = kotlinx.coroutines.withContext(dispatcherProvider.io) {
                    file.delete()
                }
                if (deleted || !file.exists()) {
                    storageRepository.notifyPathsChanged(item.path, item.parentPath)
                    onDeleted("Deleted permanently")
                } else {
                    onError("Could not delete video")
                }
            }
        }
    }

    private val _uiState = MutableStateFlow(
        VideoViewerUiState(
            filePath = initialPath,
            fileName = initialPath.substringAfterLast('/'),
            fileSizeBytes = if (initialPath.isNotEmpty()) File(initialPath).length() else 0L
        )
    )
    val uiState: StateFlow<VideoViewerUiState> = _uiState.asStateFlow()

    private var progressJob: Job? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                startProgressPolling()
            } else {
                stopProgressPolling()
                savePosition()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                _uiState.update { it.copy(durationMs = player.duration.coerceAtLeast(0L)) }
            } else if (playbackState == Player.STATE_ENDED) {
                _uiState.update { it.copy(isPlaying = false) }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            updateAvailableTracks(tracks)
        }

        override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
            _uiState.update {
                it.copy(
                    videoWidth = videoSize.width,
                    videoHeight = videoSize.height
                )
            }
        }

        override fun onRenderedFirstFrame() {
            _uiState.update { it.copy(isFrameReady = true) }
        }
    }

    init {
        defaultPlayer.addListener(playerListener)
        viewModelScope.launch {
            settingsRepository.settings.collect { s ->
                val loop = s.loopVideos
                player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                _uiState.update { it.copy(isRepeatEnabled = loop) }
            }
        }
        if (initialPath.isNotEmpty()) {
            val queued = com.example.files.feature.fileops.MediaViewerQueue.consumeFor(initialPath)
            if (queued != null && queued.first.isNotEmpty()) {
                val target = queued.first[queued.second]
                _uiState.update {
                    it.copy(
                        siblingVideos = queued.first,
                        currentSiblingIndex = queued.second,
                        filePath = if (target.isVaultItem && target.vaultId != null) "vault://${target.vaultId}" else target.path,
                        fileName = target.name,
                        fileSizeBytes = target.sizeBytes,
                        isVaultItem = target.isVaultItem
                    )
                }
                if (queued.first.size <= 1) {
                    loadVideo(initialPath)
                }
            } else {
                loadVideo(initialPath)
                viewModelScope.launch(dispatcherProvider.io) {
                    loadSiblingVideos(initialPath)
                }
            }
        }
    }

    fun createPagePlayer(item: FileItem): ExoPlayer {
        val targetPath = if (item.isVaultItem && item.vaultId != null) {
            "vault://${item.vaultId}"
        } else {
            item.path
        }
        val uri = if (targetPath.startsWith("content://") || targetPath.startsWith("vault://")) {
            Uri.parse(targetPath)
        } else {
            Uri.fromFile(File(targetPath))
        }
        return buildExoPlayer().apply {
            repeatMode = if (_uiState.value.isRepeatEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
        }
    }

    fun bindActivePlayer(pagePlayer: ExoPlayer, item: FileItem, index: Int) {
        if (defaultPlayer !== pagePlayer && defaultPlayer.isPlaying) {
            defaultPlayer.pause()
            defaultPlayer.clearMediaItems()
        }
        if (player !== pagePlayer) {
            savePosition()
            player.removeListener(playerListener)
            player = pagePlayer
            pagePlayer.addListener(playerListener)
        }
        pagePlayer.repeatMode = if (_uiState.value.isRepeatEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        val targetPath = if (item.isVaultItem && item.vaultId != null) {
            "vault://${item.vaultId}"
        } else {
            item.path
        }
        _uiState.update {
            it.copy(
                filePath = targetPath,
                fileName = item.name,
                fileSizeBytes = item.sizeBytes,
                isVaultItem = item.isVaultItem,
                currentSiblingIndex = index,
                isPlaying = pagePlayer.isPlaying,
                currentPositionMs = pagePlayer.currentPosition.coerceAtLeast(0L),
                durationMs = pagePlayer.duration.coerceAtLeast(0L),
                videoWidth = pagePlayer.videoSize.width,
                videoHeight = pagePlayer.videoSize.height,
                resumePositionAvailableMs = null
            )
        }
        updateAvailableTracks(pagePlayer.currentTracks)
        if (pagePlayer.isPlaying) {
            startProgressPolling()
        } else {
            stopProgressPolling()
        }
        viewModelScope.launch(dispatcherProvider.io) {
            val savedPos = videoPositionDao.getPosition(targetPath)
            if (savedPos != null && savedPos.positionMs > 5_000L && savedPos.positionMs < savedPos.durationMs - 5_000L) {
                _uiState.update { it.copy(resumePositionAvailableMs = savedPos.positionMs) }
            }
        }
    }

    private suspend fun loadSiblingVideos(rawPath: String) {
        val decodedPath = runCatching {
            URLDecoder.decode(rawPath, StandardCharsets.UTF_8.name())
        }.getOrDefault(rawPath)

        if (decodedPath.startsWith("vault://")) {
            val vaultId = decodedPath.removePrefix("vault://").substringBefore("/").toLongOrNull()
            val vaultVideos = vaultRepository.observeVaultItems()
                .first()
                .map { it.toFileItem() }
                .filter { !it.isDirectory && it.category == FileCategory.VIDEOS }
            val idx = vaultVideos.indexOfFirst {
                (vaultId != null && it.vaultId == vaultId) || it.path == decodedPath
            }
            if (vaultVideos.isNotEmpty() && idx >= 0) {
                _uiState.update {
                    it.copy(siblingVideos = vaultVideos, currentSiblingIndex = idx)
                }
            }
            return
        }

        val parentPath = File(decodedPath).parent.orEmpty()
        if (parentPath.isBlank()) return
        val dirResult = storageRepository.observeDirectory(parentPath).first()
        val sortField = settingsRepository.observeScopedSortBy("dir:$parentPath").first()
            ?: settingsRepository.getSnapshot().sortBy
        val rawSiblings = (dirResult as? AppResult.Success)?.data
            .orEmpty()
            .filter { !it.isDirectory && it.category == FileCategory.VIDEOS }
        val siblings = sortVideoSiblings(rawSiblings, sortField)
        val idx = siblings.indexOfFirst { it.path == decodedPath }
        if (siblings.isNotEmpty() && idx >= 0) {
            _uiState.update {
                it.copy(siblingVideos = siblings, currentSiblingIndex = idx)
            }
        }
    }

    private fun sortVideoSiblings(items: List<FileItem>, sortBy: SortField): List<FileItem> {
        val comparator = when (sortBy) {
            SortField.NAME -> Comparator<FileItem> { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
            SortField.NAME_DESC -> Comparator<FileItem> { a, b -> NaturalOrderComparator.compare(b.name, a.name) }
            SortField.DATE_MODIFIED -> compareByDescending<FileItem> { it.lastModifiedMs }
                .thenComparator { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
            SortField.DATE_OLDEST -> compareBy<FileItem> { it.lastModifiedMs }
                .thenComparator { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
            SortField.SIZE -> compareByDescending<FileItem> { it.sizeBytes }
                .thenComparator { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
            SortField.SIZE_SMALLEST -> compareBy<FileItem> { it.sizeBytes }
                .thenComparator { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
        }
        return items.sortedWith(comparator)
    }

    fun switchToVideo(index: Int) {
        val target = _uiState.value.siblingVideos.getOrNull(index) ?: return
        if (index == _uiState.value.currentSiblingIndex) return
        savePosition()
        _uiState.update {
            it.copy(
                currentSiblingIndex = index,
                resumePositionAvailableMs = null,
                isFrameReady = false
            )
        }
        val targetPath = if (target.isVaultItem && target.vaultId != null) {
            "vault://${target.vaultId}"
        } else {
            target.path
        }
        loadVideo(targetPath)
    }

    fun loadVideo(path: String) {
        val decodedPath = runCatching {
            URLDecoder.decode(path, StandardCharsets.UTF_8.name())
        }.getOrDefault(path)
        val file = File(decodedPath)
        val uri = if (decodedPath.startsWith("content://") || decodedPath.startsWith("vault://")) {
            Uri.parse(decodedPath)
        } else {
            Uri.fromFile(file)
        }

        val mediaItem = MediaItem.fromUri(uri)
        player.setMediaItem(mediaItem)
        player.prepare()

        viewModelScope.launch {
            val loopVideos = settingsRepository.getSnapshot().loopVideos
            player.repeatMode = if (loopVideos) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            _uiState.update { it.copy(isRepeatEnabled = loopVideos) }
        }

        viewModelScope.launch(dispatcherProvider.io) {
            val savedPos = videoPositionDao.getPosition(decodedPath)
            if (savedPos != null && savedPos.positionMs > 5_000L && savedPos.positionMs < savedPos.durationMs - 5_000L) {
                _uiState.update { it.copy(resumePositionAvailableMs = savedPos.positionMs) }
            }
            launch(dispatcherProvider.main) {
                player.play()
            }
        }

        val isVault = decodedPath.startsWith("vault://")
        _uiState.update {
            it.copy(
                filePath = decodedPath,
                fileName = if (isVault) it.fileName else file.name,
                fileSizeBytes = if (isVault) it.fileSizeBytes else file.length(),
                isVaultItem = isVault
            )
        }
        if (isVault) {
            val vaultId = decodedPath.removePrefix("vault://").toLongOrNull()
            if (vaultId != null) {
                viewModelScope.launch(dispatcherProvider.io) {
                    val vaultItem = vaultRepository.observeVaultItems().first().firstOrNull { it.id == vaultId }
                    if (vaultItem != null) {
                        _uiState.update {
                            it.copy(
                                fileName = vaultItem.decryptedName,
                                fileSizeBytes = vaultItem.sizeBytes
                            )
                        }
                    }
                }
            }
        }
    }

    fun resumeAtSavedPosition() {
        val resumeMs = _uiState.value.resumePositionAvailableMs ?: return
        player.seekTo(resumeMs)
        player.play()
        _uiState.update { it.copy(resumePositionAvailableMs = null) }
    }

    fun dismissResume() {
        _uiState.update { it.copy(resumePositionAvailableMs = null) }
        player.play()
    }

    fun togglePlayPause() {
        val isAtEnd = player.playbackState == Player.STATE_ENDED ||
            (player.duration > 0L && player.currentPosition >= player.duration - 200L)
        if (isAtEnd) {
            player.seekTo(0L)
            player.play()
        } else if (player.isPlaying) {
            player.pause()
        } else {
            player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, player.duration.coerceAtLeast(0L))
        player.seekTo(clamped)
        _uiState.update { it.copy(currentPositionMs = clamped) }
    }

    fun jumpForward10() {
        seekTo(player.currentPosition + 10_000L)
    }

    fun jumpBackward10() {
        seekTo(player.currentPosition - 10_000L)
    }

    fun setPlaybackSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        player.playbackParameters = PlaybackParameters(speed, 1.0f)
        _uiState.update { it.copy(playbackSpeed = speed) }
    }

    fun toggleRepeat() {
        val nextRepeat = !_uiState.value.isRepeatEnabled
        player.repeatMode = if (nextRepeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        _uiState.update { it.copy(isRepeatEnabled = nextRepeat) }
    }

    fun cycleAspectRatio() {
        val next = when (_uiState.value.aspectRatio) {
            VideoAspectRatio.FIT -> VideoAspectRatio.FILL
            VideoAspectRatio.FILL -> VideoAspectRatio.SIXTEEN_NINE
            VideoAspectRatio.SIXTEEN_NINE -> VideoAspectRatio.FOUR_THREE
            VideoAspectRatio.FOUR_THREE -> VideoAspectRatio.FIT
        }
        _uiState.update { it.copy(aspectRatio = next) }
    }

    fun toggleControlsVisibility() {
        _uiState.update { it.copy(areControlsVisible = !it.areControlsVisible) }
    }

    fun setControlsVisible(visible: Boolean) {
        _uiState.update { it.copy(areControlsVisible = visible) }
    }

    fun selectAudioTrack(track: TrackInfo) {
        val trackGroups = player.currentTracks.groups
        if (track.groupIndex in trackGroups.indices) {
            val group = trackGroups[track.groupIndex]
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, track.trackIndex))
                .build()
        }
    }

    fun selectSubtitleTrack(track: TrackInfo?) {
        if (track == null) {
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        } else {
            val trackGroups = player.currentTracks.groups
            if (track.groupIndex in trackGroups.indices) {
                val group = trackGroups[track.groupIndex]
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, track.trackIndex))
                    .build()
            }
        }
    }

    private fun updateAvailableTracks(tracks: Tracks) {
        val audioList = mutableListOf<TrackInfo>()
        val subtitleList = mutableListOf<TrackInfo>()

        for (gIndex in tracks.groups.indices) {
            val group = tracks.groups[gIndex]
            val type = group.type
            for (tIndex in 0 until group.length) {
                val format = group.getTrackFormat(tIndex)
                val label = format.label ?: format.language ?: "Track ${tIndex + 1}"
                val isSelected = group.isTrackSelected(tIndex)
                val info = TrackInfo(
                    id = format.id ?: "$gIndex:$tIndex",
                    name = label,
                    isSelected = isSelected,
                    groupIndex = gIndex,
                    trackIndex = tIndex
                )
                if (type == C.TRACK_TYPE_AUDIO) {
                    audioList.add(info)
                } else if (type == C.TRACK_TYPE_TEXT) {
                    subtitleList.add(info)
                }
            }
        }

        _uiState.update {
            it.copy(
                audioTracks = audioList,
                subtitleTracks = subtitleList
            )
        }
    }

    private fun startProgressPolling() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch(dispatcherProvider.main) {
            while (isActive) {
                _uiState.update {
                    it.copy(
                        currentPositionMs = player.currentPosition,
                        durationMs = player.duration.coerceAtLeast(0L)
                    )
                }
                delay(250)
            }
        }
    }

    private fun stopProgressPolling() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun savePosition() {
        val path = _uiState.value.filePath
        if (path.isEmpty()) return
        val pos = player.currentPosition
        val dur = player.duration
        if (dur > 0L) {
            viewModelScope.launch(dispatcherProvider.io) {
                videoPositionDao.upsert(
                    VideoPositionEntity(
                        path = path,
                        positionMs = pos,
                        durationMs = dur,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        savePosition()
        player.removeListener(playerListener)
        defaultPlayer.release()
    }
}
