package com.example.files.service

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.files.R
import com.example.files.core.common.DispatcherProvider
import com.example.files.data.crypto.VaultMediaDataSource
import com.example.files.data.crypto.VaultMediaDataSourceFactory
import com.example.files.domain.repository.VaultRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(UnstableApi::class)
@AndroidEntryPoint
class MediaPlaybackService : MediaSessionService() {

    @Inject
    lateinit var vaultMediaDataSourceFactory: VaultMediaDataSourceFactory

    @Inject
    lateinit var vaultRepository: VaultRepository

    @Inject
    lateinit var dispatchers: DispatcherProvider

    private var exoPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var serviceScope: CoroutineScope? = null

    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val renderersFactory = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(SEEK_INCREMENT_MS)
            .setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
            .setMediaSourceFactory(DefaultMediaSourceFactory(vaultMediaDataSourceFactory))
            .build()
        exoPlayer = player

        val sessionBuilder = MediaSession.Builder(this, player)
        createSessionActivityPendingIntent()?.let(sessionBuilder::setSessionActivity)
        mediaSession = sessionBuilder.build()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_music_note_notification)
            }
        setMediaNotificationProvider(notificationProvider)

        val scope = CoroutineScope(SupervisorJob() + dispatchers.main)
        serviceScope = scope
        scope.launch {
            vaultRepository.isVaultUnlocked.collect { unlocked ->
                if (!unlocked) {
                    purgeVaultItemsFromActivePlayer()
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null ||
            !player.playWhenReady ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceScope?.cancel()
        serviceScope = null
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        exoPlayer = null
        super.onDestroy()
    }

    private fun purgeVaultItemsFromActivePlayer() {
        val player = exoPlayer ?: return
        var containsVaultTrack = false
        for (index in 0 until player.mediaItemCount) {
            val scheme = player.getMediaItemAt(index).localConfiguration?.uri?.scheme
            if (scheme.equals(VaultMediaDataSource.VAULT_SCHEME, ignoreCase = true)) {
                containsVaultTrack = true
                break
            }
        }
        if (containsVaultTrack) {
            player.stop()
            player.clearMediaItems()
        }
    }

    private fun createSessionActivityPendingIntent(): PendingIntent? =
        runCatching {
            val launchIntent = (packageManager.getLaunchIntentForPackage(packageName)
                ?: Intent().setClassName(this, "$packageName.MainActivity")).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_AUDIO_PLAYER, true)
            }
            PendingIntent.getActivity(
                this,
                SESSION_ACTIVITY_REQUEST_CODE,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }.getOrNull()

    companion object {
        const val EXTRA_OPEN_AUDIO_PLAYER = "com.example.files.OPEN_AUDIO_PLAYER"
        private const val SEEK_INCREMENT_MS: Long = 10_000L
        private const val SESSION_ACTIVITY_REQUEST_CODE: Int = 4102
    }
}
