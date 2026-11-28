package com.example.files.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.files.core.common.AppResult
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.TrashRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class TrashPurgeWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val settingsRepository: SettingsRepository,
    private val trashRepository: TrashRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val retentionDays = settingsRepository.getSnapshot().keepDeletedDays.days
            when (trashRepository.purgeOlderThan(retentionDays)) {
                is AppResult.Success -> Result.success()
                is AppResult.Error -> {
                    if (runAttemptCount < 3) Result.retry() else Result.failure()
                }
            }
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val UNIQUE_PERIODIC_WORK_NAME = "files_trash_purge_periodic"
        const val UNIQUE_IMMEDIATE_WORK_NAME = "files_trash_purge_immediate"

        fun enqueuePeriodicAndImmediate(context: Context) {
            enqueuePeriodic(context)
            enqueueImmediate(context)
        }

        fun enqueuePeriodic(context: Context) {
            val periodicRequest = PeriodicWorkRequestBuilder<TrashPurgeWorker>(24, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                periodicRequest
            )
        }

        fun enqueueImmediate(context: Context) {
            val immediateRequest = OneTimeWorkRequestBuilder<TrashPurgeWorker>()
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                immediateRequest
            )
        }
    }
}
