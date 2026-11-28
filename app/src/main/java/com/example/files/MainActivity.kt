package com.example.files

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.core.common.PermissionHelper
import com.example.files.core.designsystem.FilesAppTheme
import com.example.files.core.designsystem.FilesTheme
import com.example.files.domain.model.AppSettings
import com.example.files.domain.repository.ApkInstallerRepository
import com.example.files.domain.repository.CleanerRepository
import com.example.files.domain.repository.FavoritesRepository
import com.example.files.domain.repository.FileOperationManager
import com.example.files.domain.repository.RootRepository
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.TrashRepository
import com.example.files.domain.repository.VaultRepository
import com.example.files.feature.applock.AppLockOverlay
import com.example.files.feature.applock.PrivacyCoverOverlay
import com.example.files.navigation.FilesNavHost
import com.example.files.service.AudioPlaybackController
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivityDefault : MainActivity()

@AndroidEntryPoint
class MainActivityBlue : MainActivity()

@AndroidEntryPoint
class MainActivityYellow : MainActivity()

@AndroidEntryPoint
open class MainActivity : FragmentActivity() {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var storageRepository: StorageRepository

    @Inject
    lateinit var trashRepository: TrashRepository

    @Inject
    lateinit var favoritesRepository: FavoritesRepository

    @Inject
    lateinit var fileOperationManager: FileOperationManager

    @Inject
    lateinit var vaultRepository: VaultRepository

    @Inject
    lateinit var apkInstallerRepository: ApkInstallerRepository

    @Inject
    lateinit var rootRepository: RootRepository

    @Inject
    lateinit var cleanerRepository: CleanerRepository

    @Inject
    lateinit var audioPlaybackController: AudioPlaybackController

    private val incomingIntentState = mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        when (com.example.files.core.common.AppIconManager.getActiveIconPack(this)) {
            com.example.files.domain.model.AppIconPack.DEFAULT -> setTheme(R.style.Theme_Files_Starting)
            com.example.files.domain.model.AppIconPack.BLUE -> setTheme(R.style.Theme_Files_Starting_Blue)
            com.example.files.domain.model.AppIconPack.YELLOW -> setTheme(R.style.Theme_Files_Starting_Yellow)
        }
        val splashScreen = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        incomingIntentState.value = intent

        setContent {
            val settingsState = settingsRepository.settings.collectAsStateWithLifecycle(null)
            val settings = settingsState.value
            val homeViewModel: com.example.files.feature.home.HomeViewModel =
                androidx.hilt.navigation.compose.hiltViewModel()
            val homeUiState by homeViewModel.uiState.collectAsStateWithLifecycle()
            var splashTimedOut by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(1200)
                splashTimedOut = true
            }

            val isHomeReady = !homeUiState.isInitialLoading &&
                homeUiState.breakdown.totalBytes > 0L &&
                homeUiState.userAppsCount > 0
            splashScreen.setKeepOnScreenCondition {
                settings == null || (!isHomeReady && !splashTimedOut)
            }

            if (settings == null) {
                return@setContent
            }

            var hasStoragePermission by remember { mutableStateOf(checkStoragePermission()) }
            var isAppLocked by remember(settings.lockApp) { mutableStateOf(settings.lockApp) }
            var isPrivacyCoverVisible by remember { mutableStateOf(false) }
            val incomingIntent by incomingIntentState

            LaunchedEffect(settings.lockApp) {
                if (settings.lockApp) {
                    isAppLocked = true
                }
            }

            // Apply FLAG_SECURE if Hide Preview in Recents is enabled
            DisposableEffect(settings.hidePreviewInRecents) {
                if (settings.hidePreviewInRecents) {
                    window.setFlags(
                        WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE
                    )
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                onDispose {}
            }

            // Lifecycle observer for App Lock and Privacy Cover
            DisposableEffect(this) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> {
                            val hadPermission = hasStoragePermission
                            val nowHasPermission = checkStoragePermission()
                            hasStoragePermission = nowHasPermission
                            if (!hadPermission && nowHasPermission) {
                                storageRepository.notifyStoragePermissionGranted()
                                homeViewModel.refresh()
                            }
                            if (settings.lockApp) {
                                isAppLocked = true
                            }
                            isPrivacyCoverVisible = false
                        }
                        Lifecycle.Event.ON_STOP -> {
                            if (settings.hidePreviewInRecents) {
                                isPrivacyCoverVisible = true
                            }
                            vaultRepository.lockVault()
                        }
                        else -> Unit
                    }
                }
                lifecycle.addObserver(observer)
                onDispose {
                    lifecycle.removeObserver(observer)
                }
            }

            FilesAppTheme(
                themeMode = settings.theme,
                accentChoice = settings.accent,
                fontStyle = settings.fontStyle
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(FilesTheme.colors.bg)
                ) {
                    FilesNavHost(
                        settingsRepository = settingsRepository,
                        storageRepository = storageRepository,
                        trashRepository = trashRepository,
                        favoritesRepository = favoritesRepository,
                        fileOperationManager = fileOperationManager,
                        vaultRepository = vaultRepository,
                        apkInstallerRepository = apkInstallerRepository,
                        rootRepository = rootRepository,
                        cleanerRepository = cleanerRepository,
                        audioPlaybackController = audioPlaybackController,
                        hasAllFilesAccess = hasStoragePermission,
                        onGrantAllFilesAccess = { requestStoragePermission() },
                        incomingIntent = incomingIntent,
                        homeViewModel = homeViewModel
                    )

                    // App Lock Overlay
                    if (isAppLocked && settings.lockApp) {
                        AppLockOverlay(
                            vaultRepository = vaultRepository,
                            onUnlocked = { isAppLocked = false }
                        )
                    }

                    // Privacy Cover Overlay in Recents
                    if (isPrivacyCoverVisible && settings.hidePreviewInRecents) {
                        PrivacyCoverOverlay(
                            visible = true,
                            onDismissOnTap = { isPrivacyCoverVisible = false }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vaultRepository.onUserInteraction()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingIntentState.value = intent
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        vaultRepository.onUserInteraction()
    }

    private fun checkStoragePermission(): Boolean {
        return PermissionHelper.hasAllFilesAccess(this)
    }

    private fun requestStoragePermission() {
        val intent = PermissionHelper.buildAllFilesAccessIntent(this)
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(PermissionHelper.buildAllFilesFallbackIntent()) }
        }
    }
}
