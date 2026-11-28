package com.example.files.feature.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.files.R
import com.example.files.core.common.PermissionHelper
import com.example.files.core.designsystem.*
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.PillButtonStyle
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val pagerState = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()

    var hasAllFiles by remember { mutableStateOf(PermissionHelper.hasAllFilesAccess(context)) }
    var hasNotifications by remember { mutableStateOf(PermissionHelper.hasNotificationPermission(context)) }
    var hasUsageStats by remember { mutableStateOf(PermissionHelper.hasUsageStatsPermission(context)) }
    var canInstallApks by remember { mutableStateOf(PermissionHelper.canRequestPackageInstalls(context)) }

    fun refreshPermissions() {
        hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
        hasNotifications = PermissionHelper.hasNotificationPermission(context)
        hasUsageStats = PermissionHelper.hasUsageStatsPermission(context)
        canInstallApks = PermissionHelper.canRequestPackageInstalls(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val legacyStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshPermissions() }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { refreshPermissions() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { page ->
            when (page) {
                0 -> OnboardingHeroPage(
                    icon = FilesIcons.Folder,
                    iconBg = colors.accent,
                    title = stringResource(R.string.onboard_title_1),
                    body = stringResource(R.string.onboard_body_1)
                )
                1 -> OnboardingHeroPage(
                    icon = FilesIcons.LockClosed,
                    iconBg = colors.c5Purple,
                    title = stringResource(R.string.onboard_title_2),
                    body = stringResource(R.string.onboard_body_2)
                )
                else -> PermissionsSetupPage(
                    hasAllFiles = hasAllFiles,
                    hasNotifications = hasNotifications,
                    hasUsageStats = hasUsageStats,
                    canInstallApks = canInstallApks,
                    onGrantAllFiles = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            runCatching {
                                context.startActivity(PermissionHelper.buildAllFilesAccessIntent(context))
                            }.onFailure {
                                context.startActivity(PermissionHelper.buildAllFilesFallbackIntent())
                            }
                        } else {
                            legacyStorageLauncher.launch(
                                arrayOf(
                                    Manifest.permission.READ_EXTERNAL_STORAGE,
                                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                                )
                            )
                        }
                    },
                    onGrantNotifications = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            context.startActivity(PermissionHelper.buildAppDetailsIntent(context.packageName))
                        }
                    },
                    onGrantUsageStats = {
                        runCatching {
                            context.startActivity(PermissionHelper.buildUsageAccessIntent(context))
                        }.onFailure {
                            context.startActivity(PermissionHelper.buildUsageAccessFallbackIntent())
                        }
                    },
                    onGrantInstallApks = {
                        runCatching {
                            context.startActivity(PermissionHelper.buildUnknownSourcesIntent(context))
                        }.onFailure {
                            context.startActivity(PermissionHelper.buildAppDetailsIntent(context.packageName))
                        }
                    }
                )
            }
        }

        // Page indicator dots
        Row(
            modifier = Modifier.padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(3) { index ->
                val active = pagerState.currentPage == index
                val width by animateDpAsState(if (active) 26.dp else 10.dp, label = "dotW")
                val dotColor by animateColorAsState(
                    targetValue = if (active) colors.accent else colors.line,
                    animationSpec = tween(200),
                    label = "dotColor"
                )
                Box(
                    modifier = Modifier
                        .width(width)
                        .height(10.dp)
                        .clip(FilesShapes.Pill)
                        .background(dotColor)
                )
            }
        }

        if (pagerState.currentPage < 2) {
            FilesPillButton(
                text = stringResource(R.string.onboard_next),
                onClick = {
                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                },
                modifier = Modifier.widthIn(max = 400.dp)
            )
        } else {
            Column(
                modifier = Modifier.widthIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilesPillButton(
                    text = if (hasAllFiles) {
                        stringResource(R.string.onboard_get_started)
                    } else {
                        stringResource(R.string.perm_all_files_title)
                    },
                    onClick = {
                        if (hasAllFiles) {
                            onComplete()
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            runCatching {
                                context.startActivity(PermissionHelper.buildAllFilesAccessIntent(context))
                            }.onFailure {
                                context.startActivity(PermissionHelper.buildAllFilesFallbackIntent())
                            }
                        } else {
                            legacyStorageLauncher.launch(
                                arrayOf(
                                    Manifest.permission.READ_EXTERNAL_STORAGE,
                                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                                )
                            )
                        }
                    },
                    style = PillButtonStyle.ACCENT
                )

                if (!hasAllFiles) {
                    FilesPillButton(
                        text = stringResource(R.string.onboard_continue_limited),
                        onClick = onComplete,
                        style = PillButtonStyle.GHOST
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingHeroPage(
    icon: ImageVector,
    iconBg: Color,
    title: String,
    body: String
) {
    val colors = FilesTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(FilesShapes.StorageCard)
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(42.dp)
            )
        }
        Spacer(Modifier.height(28.dp))
        Text(
            text = title,
            style = FilesTypography.headlineMedium,
            color = colors.ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = body,
            style = FilesTypography.bodyMedium,
            color = colors.mute,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp)
        )
    }
}

@Composable
private fun PermissionsSetupPage(
    hasAllFiles: Boolean,
    hasNotifications: Boolean,
    hasUsageStats: Boolean,
    canInstallApks: Boolean,
    onGrantAllFiles: () -> Unit,
    onGrantNotifications: () -> Unit,
    onGrantUsageStats: () -> Unit,
    onGrantInstallApks: () -> Unit
) {
    val colors = FilesTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.onboard_title_3),
            style = FilesTypography.headlineMedium,
            color = colors.ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.onboard_body_3),
            style = FilesTypography.bodyMedium,
            color = colors.mute,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 380.dp)
        )
        Spacer(Modifier.height(20.dp))

        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .m3Card(shape = FilesShapes.ListCard, elevation = 3.5.dp)
        ) {
            PermissionRow(
                icon = FilesIcons.Folder,
                iconTintBg = colors.c1Green,
                title = stringResource(R.string.perm_all_files_title),
                description = stringResource(R.string.perm_all_files_desc),
                granted = hasAllFiles,
                showDivider = true,
                onClick = onGrantAllFiles
            )
            PermissionRow(
                icon = FilesIcons.Audio,
                iconTintBg = colors.c3Blue,
                title = stringResource(R.string.perm_notifications_title),
                description = stringResource(R.string.perm_notifications_desc),
                granted = hasNotifications,
                showDivider = true,
                onClick = onGrantNotifications
            )
            PermissionRow(
                icon = FilesIcons.Apps,
                iconTintBg = colors.appsTeal,
                title = stringResource(R.string.perm_usage_title),
                description = stringResource(R.string.perm_usage_desc),
                granted = hasUsageStats,
                showDivider = true,
                onClick = onGrantUsageStats
            )
            PermissionRow(
                icon = FilesIcons.Downloads,
                iconTintBg = colors.c2Amber,
                title = stringResource(R.string.perm_install_title),
                description = stringResource(R.string.perm_install_desc),
                granted = canInstallApks,
                showDivider = false,
                onClick = onGrantInstallApks
            )
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    iconTintBg: Color,
    title: String,
    description: String,
    granted: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    val colors = FilesTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !granted, role = Role.Button, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(FilesShapes.IconTile)
                    .background(iconTintBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(21.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = FilesTypography.bodyLarge, color = colors.ink)
                Spacer(Modifier.height(2.dp))
                Text(text = description, style = FilesTypography.bodySmall, color = colors.mute)
            }
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(FilesShapes.Pill)
                    .background(if (granted) colors.track else colors.accent)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                if (granted) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = FilesIcons.Check,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.perm_granted),
                            style = FilesTypography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = colors.ink
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.perm_grant),
                        style = FilesTypography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.accentInk
                    )
                }
            }
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.line)
            )
        }
    }
}
