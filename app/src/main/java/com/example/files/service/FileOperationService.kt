package com.example.files.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.example.files.R
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileFormatters
import com.example.files.core.common.PermissionHelper
import com.example.files.domain.model.FileOperationProgress
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class FileOperationService : Service() {

    @Inject
    lateinit var operationManager: FileOperationManagerImpl

    @Inject
    lateinit var dispatchers: DispatcherProvider

    private var serviceScope: CoroutineScope? = null
    private var observerJob: Job? = null
    private var runnerJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val scope = CoroutineScope(SupervisorJob() + dispatchers.main)
        serviceScope = scope

        observerJob = scope.launch {
            operationManager.activeOperation.collectLatest { progress ->
                if (progress != null && progress.isRunning) {
                    postProgressNotification(progress)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                operationManager.cancelActiveOperation()
                if (!operationManager.hasPendingOrActiveWork()) {
                    stopForegroundAndSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                operationManager.togglePause()
                operationManager.activeOperation.value?.let { postProgressNotification(it) }
                return START_NOT_STICKY
            }
        }

        val initialProgress = operationManager.activeOperation.value
        val initialNotification = buildNotification(initialProgress)
        startForegroundCompat(initialNotification)

        val scope = serviceScope ?: CoroutineScope(SupervisorJob() + dispatchers.main).also {
            serviceScope = it
        }

        if (runnerJob?.isActive != true) {
            runnerJob = scope.launch(dispatchers.io) {
                try {
                    operationManager.processQueue()
                } finally {
                    if (!operationManager.hasPendingOrActiveWork()) {
                        launch(dispatchers.main) {
                            stopForegroundAndSelf()
                        }
                    }
                }
            }
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope?.cancel()
        serviceScope = null
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundAndSelf() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    @SuppressLint("MissingPermission")
    private fun postProgressNotification(progress: FileOperationProgress) {
        if (!PermissionHelper.hasNotificationPermission(this)) return
        val notification = buildNotification(progress)
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(progress: FileOperationProgress?): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                REQUEST_CODE_OPEN_APP,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val cancelIntent = Intent(this, FileOperationService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_CANCEL,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = Intent(this, FileOperationService::class.java).apply {
            action = ACTION_TOGGLE_PAUSE
        }
        val pausePendingIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_PAUSE,
            pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when {
            progress == null -> getString(R.string.app_name)
            progress.conflictRequest != null -> "Action required · ${progress.title}"
            progress.isPaused -> "Paused · ${progress.title}"
            else -> progress.title
        }

        val bodyText = buildSubtitle(progress)
        val indeterminate = progress == null || (progress.totalBytes <= 0L && progress.totalItems <= 0)
        val scaledProgress = ((progress?.fraction ?: 0f) * 1000f).toInt().coerceIn(0, 1000)
        val pauseLabel = if (progress?.isPaused == true) "Resume" else "Pause"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(1000, scaledProgress, indeterminate)
            .addAction(0, pauseLabel, pausePendingIntent)
            .addAction(0, getString(R.string.action_cancel), cancelPendingIntent)
            .build()
    }

    private fun buildSubtitle(progress: FileOperationProgress?): String {
        if (progress == null) return "Preparing file operation…"
        if (progress.conflictRequest != null) {
            return "\"${progress.conflictRequest.sourceName}\" already exists. Tap to resolve."
        }

        val parts = ArrayList<String>(3)
        if (progress.totalBytes > 0L) {
            val doneStr = FileFormatters.formatBytes(progress.processedBytes)
            val totalStr = FileFormatters.formatBytes(progress.totalBytes)
            parts += "$doneStr / $totalStr"
        } else if (progress.totalItems > 0) {
            parts += "${progress.processedItems} / ${progress.totalItems} items"
        }

        if (!progress.isPaused && progress.bytesPerSecond > 0L) {
            parts += "${FileFormatters.formatBytes(progress.bytesPerSecond)}/s"
        }

        if (progress.currentFileName.isNotBlank()) {
            parts += progress.currentFileName
        }

        return parts.joinToString(" · ").ifBlank { "Working…" }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "File operations",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Live progress and controls for copying, moving, deleting, and archiving files"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "file_operations"
        const val NOTIFICATION_ID = 4101
        const val ACTION_PROCESS_QUEUE = "com.example.files.service.action.PROCESS_QUEUE"
        const val ACTION_CANCEL = "com.example.files.service.action.CANCEL"
        const val ACTION_TOGGLE_PAUSE = "com.example.files.service.action.TOGGLE_PAUSE"

        private const val REQUEST_CODE_OPEN_APP = 101
        private const val REQUEST_CODE_CANCEL = 102
        private const val REQUEST_CODE_PAUSE = 103
    }
}
