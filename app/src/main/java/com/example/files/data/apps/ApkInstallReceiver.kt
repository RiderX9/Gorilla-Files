package com.example.files.data.apps

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class ApkInstallReceiver : BroadcastReceiver() {

    @Inject
    lateinit var apkInstallerRepository: ApkInstallerRepositoryImpl

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ApkInstallerRepositoryImpl.ACTION_APK_INSTALL_STATUS &&
            !intent.hasExtra(PackageInstaller.EXTRA_STATUS)
        ) {
            return
        }

        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        val sessionId = intent.getIntExtra(
            PackageInstaller.EXTRA_SESSION_ID,
            intent.getIntExtra(ApkInstallerRepositoryImpl.EXTRA_EXPECTED_SESSION_ID, -1)
        )
        val statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT) as? Intent
        }

        apkInstallerRepository.onInstallStatusReceived(
            sessionId = sessionId,
            status = status,
            statusMessage = statusMessage,
            confirmIntent = confirmIntent
        )
    }
}
