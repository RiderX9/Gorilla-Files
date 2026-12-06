package com.example.files.feature.apk

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.files.R
import com.example.files.core.designsystem.m3ListCardItem
import com.example.files.core.common.FileFormatters
import com.example.files.core.common.PermissionHelper
import com.example.files.core.designsystem.*
import com.example.files.core.designsystem.component.*
import com.example.files.domain.model.ApkInstallScenario
import com.example.files.domain.model.ApkInstallState
import com.example.files.domain.model.ApkPackageDetails
import com.example.files.domain.model.AppSettings
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.ApkInstallerRepository
import com.example.files.domain.repository.RootRepository
import com.example.files.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile
import javax.inject.Inject

@HiltViewModel
class ApkInstallSheetViewModel @Inject constructor(
    val apkInstallerRepository: ApkInstallerRepository,
    settingsRepository: SettingsRepository,
    rootRepository: RootRepository
) : ViewModel() {

    val installState: StateFlow<ApkInstallState> = apkInstallerRepository.installState

    val settings: StateFlow<AppSettings> = settingsRepository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    val isRootAvailable: StateFlow<Boolean> = rootRepository.isRootAvailable

    fun startInstall(details: ApkPackageDetails, useRootForDowngrade: Boolean) {
        viewModelScope.launch {
            apkInstallerRepository.startInstallSession(
                details = details,
                useRootForDowngrade = useRootForDowngrade
            )
        }
    }

    fun recheckPrepareInstall(file: FileItem) {
        viewModelScope.launch {
            apkInstallerRepository.prepareInstall(file)
        }
    }

    fun toggleDeleteApk(checked: Boolean) {
        apkInstallerRepository.toggleDeleteApkAfterInstall(checked)
    }

    fun finishAndDismiss(deleteApkToTrash: Boolean) {
        viewModelScope.launch {
            apkInstallerRepository.finishAndDismiss(deleteApkToTrash)
        }
    }

    fun dismissSheet() {
        apkInstallerRepository.dismissSheet()
    }
}

@Composable
fun ApkInstallSheetHost(
    modifier: Modifier = Modifier,
    onShowToast: (String) -> Unit = {},
    viewModel: ApkInstallSheetViewModel = hiltViewModel()
) {
    val state by viewModel.installState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isRootAvailable by viewModel.isRootAvailable.collectAsStateWithLifecycle()

    ApkInstallSheetBody(
        installState = state,
        rootAccessEnabled = settings.rootAccess,
        isRootAvailable = isRootAvailable,
        onStartInstall = viewModel::startInstall,
        onRecheckApk = viewModel::recheckPrepareInstall,
        onToggleDeleteApk = viewModel::toggleDeleteApk,
        onFinishAndDismiss = viewModel::finishAndDismiss,
        onDismissSheet = viewModel::dismissSheet,
        onShowToast = onShowToast,
        modifier = modifier
    )
}

@Composable
fun ApkInstallSheetHost(
    apkInstallerRepository: ApkInstallerRepository,
    rootAccessEnabled: Boolean,
    isRootAvailable: Boolean,
    modifier: Modifier = Modifier,
    onShowToast: (String) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val state by apkInstallerRepository.installState.collectAsStateWithLifecycle()

    ApkInstallSheetBody(
        installState = state,
        rootAccessEnabled = rootAccessEnabled,
        isRootAvailable = isRootAvailable,
        onStartInstall = { details, useRoot ->
            scope.launch {
                apkInstallerRepository.startInstallSession(details, useRoot)
            }
        },
        onRecheckApk = { file ->
            scope.launch {
                apkInstallerRepository.prepareInstall(file)
            }
        },
        onToggleDeleteApk = apkInstallerRepository::toggleDeleteApkAfterInstall,
        onFinishAndDismiss = { deleteToTrash ->
            scope.launch {
                apkInstallerRepository.finishAndDismiss(deleteToTrash)
            }
        },
        onDismissSheet = apkInstallerRepository::dismissSheet,
        onShowToast = onShowToast,
        modifier = modifier
    )
}

@Composable
private fun ApkInstallSheetBody(
    installState: ApkInstallState,
    rootAccessEnabled: Boolean,
    isRootAvailable: Boolean,
    onStartInstall: (ApkPackageDetails, Boolean) -> Unit,
    onRecheckApk: (FileItem) -> Unit,
    onToggleDeleteApk: (Boolean) -> Unit,
    onFinishAndDismiss: (Boolean) -> Unit,
    onDismissSheet: () -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var retainedState by remember { mutableStateOf<ApkInstallState>(ApkInstallState.Idle) }
    if (installState !is ApkInstallState.Idle) {
        retainedState = installState
    }

    val isVisible = installState !is ApkInstallState.Idle
    val displayState = if (isVisible) installState else retainedState

    FilesBottomSheet(
        visible = isVisible,
        onDismissRequest = onDismissSheet,
        scrollable = true,
        modifier = modifier
    ) {
        val animatedDismiss = LocalBottomSheetDismiss.current ?: onDismissSheet
        when (val s = displayState) {
            ApkInstallState.Idle -> Unit

            is ApkInstallState.Confirm -> {
                ConfirmApkInstallContent(
                    state = s,
                    canUseRoot = rootAccessEnabled && isRootAvailable,
                    onStartInstall = onStartInstall,
                    onRecheckApk = onRecheckApk,
                    onDismiss = animatedDismiss,
                    onShowToast = onShowToast
                )
            }

            is ApkInstallState.Installing -> {
                InstallingApkContent(
                    details = s.details,
                    progress = s.progress,
                    onDismiss = animatedDismiss
                )
            }

            is ApkInstallState.PendingUserConfirmation -> {
                PendingUserConfirmationContent(
                    details = s.details,
                    confirmIntent = s.confirmIntent,
                    onDismiss = animatedDismiss,
                    onShowToast = onShowToast
                )
            }

            is ApkInstallState.Succeeded -> {
                SucceededApkInstallContent(
                    details = s.details,
                    deleteApkChecked = s.deleteApkChecked,
                    onToggleDeleteApk = onToggleDeleteApk,
                    onFinishAndDismiss = onFinishAndDismiss,
                    onShowToast = onShowToast
                )
            }

            is ApkInstallState.Failed -> {
                FailedApkInstallContent(
                    details = s.details,
                    message = s.message,
                    onDismiss = animatedDismiss
                )
            }
        }
    }
}

@Composable
private fun ConfirmApkInstallContent(
    state: ApkInstallState.Confirm,
    canUseRoot: Boolean,
    onStartInstall: (ApkPackageDetails, Boolean) -> Unit,
    onRecheckApk: (FileItem) -> Unit,
    onDismiss: () -> Unit,
    onShowToast: (String) -> Unit
) {
    val colors = FilesTheme.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val details = state.details

    var canInstallUnknownApps by remember(state) {
        mutableStateOf(!state.needsUnknownSourcesPermission && PermissionHelper.canRequestPackageInstalls(context))
    }
    var permissionsExpanded by remember(details.file.path) { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, details.packageName, details.scenario) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canInstallUnknownApps = PermissionHelper.canRequestPackageInstalls(context)
                // If user uninstalled the current app during a DOWNGRADE prompt, re-inspect into INSTALL!
                if (details.scenario == ApkInstallScenario.DOWNGRADE &&
                    !isPackageCurrentlyInstalled(context, details.packageName)
                ) {
                    onRecheckApk(details.file)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val needsUnknownSources = !canInstallUnknownApps

    val scenarioTitle = when (details.scenario) {
        ApkInstallScenario.INSTALL -> "Install app?"
        ApkInstallScenario.UPDATE -> "Update app?"
        ApkInstallScenario.REINSTALL -> "Reinstall app?"
        ApkInstallScenario.DOWNGRADE -> "Downgrade app?"
    }

    val versionTransition = when (details.scenario) {
        ApkInstallScenario.UPDATE ->
            "v${details.installedVersionName ?: "?"} → v${details.versionName}"
        ApkInstallScenario.REINSTALL ->
            "v${details.versionName} (already installed)"
        ApkInstallScenario.DOWNGRADE ->
            "v${details.installedVersionName ?: "?"} → v${details.versionName} (Downgrade)"
        ApkInstallScenario.INSTALL ->
            "v${details.versionName}"
    }

    val scenarioNote = when (details.scenario) {
        ApkInstallScenario.INSTALL ->
            "Do you want to install this application on your device?"
        ApkInstallScenario.UPDATE ->
            "Do you want to install this update? Your existing app data will be preserved."
        ApkInstallScenario.REINSTALL ->
            "This version is already installed. Reinstalling keeps your app data."
        ApkInstallScenario.DOWNGRADE ->
            "This package is older than the installed version. Stock Android blocks downgrades unless the current version is uninstalled first."
    }

    ApkHeaderBlock(details = details)

    Spacer(Modifier.height(6.dp))
    Text(
        text = scenarioTitle,
        style = FilesTypography.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(4.dp))
    Text(
        text = scenarioNote,
        style = FilesTypography.bodyMedium,
        color = if (details.scenario == ApkInstallScenario.DOWNGRADE) colors.danger else colors.mute,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(8.dp))

    val detailsScrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 260.dp)
            .absorbSheetInnerOverscroll(
                canScrollBackward = { detailsScrollState.canScrollBackward },
                canScrollForward = { detailsScrollState.canScrollForward }
            )
            .verticalScroll(
                state = detailsScrollState,
                overscrollEffect = null
            )
    ) {
        val topRows = listOf(
            "Version" to versionTransition,
            "Size" to FileFormatters.formatBytes(details.file.sizeBytes)
        )
        val totalGroupedRows = if (details.isSplitBundle) 2 else 3
        topRows.forEachIndexed { idx, (label, value) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .m3ListCardItem(index = idx, totalCount = totalGroupedRows)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = label,
                    style = FilesTypography.bodyMedium,
                    color = colors.mute
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    text = value,
                    style = FilesTypography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
        }

        if (details.isSplitBundle) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(FilesShapes.PopupItem)
                    .background(colors.appsTeal.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = FilesIcons.Archives,
                    contentDescription = null,
                    tint = colors.appsTeal,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Split APK bundle · All split packages inside ${details.file.name} will be installed together.",
                    style = FilesTypography.bodySmall,
                    color = colors.ink
                )
            }
            Spacer(Modifier.height(6.dp))
        }

        // Expandable Requested Permissions
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .m3ListCardItem(
                    index = if (details.isSplitBundle) 0 else 2,
                    totalCount = if (details.isSplitBundle) 1 else 3
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = details.requestedPermissions.isNotEmpty(), role = Role.Button) {
                        permissionsExpanded = !permissionsExpanded
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Permissions",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (details.requestedPermissions.isEmpty()) {
                            "None requested"
                        } else {
                            "${details.requestedPermissions.size} requested"
                        },
                        style = FilesTypography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.ink
                    )
                    if (details.requestedPermissions.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = if (permissionsExpanded) FilesIcons.ChevronUp else FilesIcons.ChevronDown,
                            contentDescription = null,
                            tint = colors.mute,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            AnimatedVisibility(visible = permissionsExpanded && details.requestedPermissions.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    details.requestedPermissions.forEach { permLabel ->
                        Text(
                            text = "• $permLabel",
                            style = FilesTypography.bodySmall,
                            color = colors.ink
                        )
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(10.dp))

    // Unknown Sources Permission Prompt if not yet granted
    if (needsUnknownSources && !(details.scenario == ApkInstallScenario.DOWNGRADE && canUseRoot)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(FilesShapes.LocationCard)
                .background(colors.track)
                .border(1.dp, colors.line, FilesShapes.LocationCard)
                .padding(12.dp)
        ) {
            Text(
                text = "Allow installing unknown apps from Files in Android settings to continue.",
                style = FilesTypography.bodySmall,
                color = colors.ink
            )
            Spacer(Modifier.height(10.dp))
            FilesPillButton(
                text = "Allow from this source",
                style = PillButtonStyle.ACCENT,
                onClick = { launchUnknownSourcesSettings(context, onShowToast) }
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    if (details.scenario == ApkInstallScenario.DOWNGRADE) {
        if (canUseRoot) {
            FilesPillButton(
                text = "Downgrade with Root (pm install -r -d)",
                style = PillButtonStyle.DANGER,
                onClick = { onStartInstall(details, true) }
            )
            Spacer(Modifier.height(8.dp))
        }
        FilesPillButton(
            text = "Uninstall current app",
            style = if (canUseRoot) PillButtonStyle.GHOST else PillButtonStyle.DANGER,
            onClick = {
                val intent = Intent(
                    Intent.ACTION_DELETE,
                    Uri.parse("package:${details.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }
                    .onFailure { onShowToast("Could not open system uninstaller") }
            }
        )
        if (!canUseRoot && !needsUnknownSources) {
            Spacer(Modifier.height(8.dp))
            FilesPillButton(
                text = "Try install anyway",
                style = PillButtonStyle.GHOST,
                onClick = { onStartInstall(details, false) }
            )
        }
    } else {
        val primaryLabel = when (details.scenario) {
            ApkInstallScenario.INSTALL -> "Install"
            ApkInstallScenario.UPDATE -> "Update"
            ApkInstallScenario.REINSTALL -> "Reinstall"
            ApkInstallScenario.DOWNGRADE -> "Install anyway"
        }
        FilesPillButton(
            text = primaryLabel,
            style = PillButtonStyle.ACCENT,
            enabled = !needsUnknownSources,
            onClick = { onStartInstall(details, false) }
        )
    }

    Spacer(Modifier.height(8.dp))
    FilesPillButton(
        text = stringResource(R.string.action_cancel),
        style = PillButtonStyle.GHOST,
        onClick = onDismiss
    )
}

@Composable
private fun InstallingApkContent(
    details: ApkPackageDetails,
    progress: Float,
    onDismiss: () -> Unit
) {
    val colors = FilesTheme.colors
    val clamped = progress.coerceIn(0f, 1f)
    val pct = (clamped * 100f).toInt()

    ApkHeaderBlock(details = details)

    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Installing ${details.appLabel}…",
            style = FilesTypography.titleMedium,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = "$pct%",
            style = FilesTypography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = colors.seeAllAccent
        )
    }

    Spacer(Modifier.height(12.dp))
    com.example.files.core.designsystem.component.FilesWavyLinearProgressIndicator(
        progress = clamped,
        color = colors.accent,
        trackColor = colors.track,
        strokeWidth = 6.dp,
        waveAmplitude = 2.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
    )

    Spacer(Modifier.height(10.dp))
    Text(
        text = "Dismissing continues installation in the background.",
        style = FilesTypography.bodySmall,
        color = colors.mute,
        modifier = Modifier.padding(horizontal = 4.dp)
    )

    Spacer(Modifier.height(14.dp))
    FilesPillButton(
        text = "Run in background",
        style = PillButtonStyle.GHOST,
        onClick = onDismiss
    )
}

@Composable
private fun PendingUserConfirmationContent(
    details: ApkPackageDetails,
    confirmIntent: Intent,
    onDismiss: () -> Unit,
    onShowToast: (String) -> Unit
) {
    val colors = FilesTheme.colors
    val context = LocalContext.current

    LaunchedEffect(details.packageName, confirmIntent) {
        runCatching {
            context.startActivity(confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            onShowToast("Tap Continue installation to open Android installer")
        }
    }

    ApkHeaderBlock(details = details)

    Spacer(Modifier.height(10.dp))
    Text(
        text = "Confirm in Android installer",
        style = FilesTypography.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = "Approve the installation prompt from Android Package Installer to finish installing ${details.appLabel}.",
        style = FilesTypography.bodyMedium,
        color = colors.mute,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(14.dp))
    FilesPillButton(
        text = "Continue installation",
        style = PillButtonStyle.ACCENT,
        onClick = {
            runCatching {
                context.startActivity(confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure {
                onShowToast("Could not launch Android installer dialog")
            }
        }
    )
    Spacer(Modifier.height(8.dp))
    FilesPillButton(
        text = stringResource(R.string.action_cancel),
        style = PillButtonStyle.GHOST,
        onClick = onDismiss
    )
}

@Composable
private fun SucceededApkInstallContent(
    details: ApkPackageDetails,
    deleteApkChecked: Boolean,
    onToggleDeleteApk: (Boolean) -> Unit,
    onFinishAndDismiss: (Boolean) -> Unit,
    onShowToast: (String) -> Unit
) {
    val colors = FilesTheme.colors
    val context = LocalContext.current
    val launchIntent = remember(details.packageName) {
        context.packageManager.getLaunchIntentForPackage(details.packageName)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp, bottom = 12.dp)
                .size(60.dp)
                .clip(FilesShapes.Pill)
                .background(colors.accent),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = FilesIcons.Check,
                contentDescription = null,
                tint = colors.accentInk,
                modifier = Modifier.size(30.dp)
            )
        }

        Text(
            text = "${details.appLabel} installed",
            style = FilesTypography.titleLarge,
            color = colors.ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "v${details.versionName} is ready to use.",
            style = FilesTypography.bodyMedium,
            color = colors.mute,
            textAlign = TextAlign.Center
        )
    }

    Spacer(Modifier.height(14.dp))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(colors.line)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onToggleDeleteApk(!deleteApkChecked) }
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Delete APK file to free ${FileFormatters.formatBytes(details.file.sizeBytes)}",
                style = FilesTypography.bodyLarge,
                color = colors.ink
            )
            Text(
                text = "Moves installer to Recycle bin",
                style = FilesTypography.labelSmall,
                color = colors.mute
            )
        }
        Spacer(Modifier.width(12.dp))
        FilesSwitch(
            checked = deleteApkChecked,
            onCheckedChange = null
        )
    }

    Spacer(Modifier.height(8.dp))
    if (launchIntent != null) {
        FilesPillButton(
            text = stringResource(R.string.action_open),
            style = PillButtonStyle.ACCENT,
            onClick = {
                onFinishAndDismiss(deleteApkChecked)
                runCatching {
                    context.startActivity(launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure {
                    onShowToast("Could not open ${details.appLabel}")
                }
            }
        )
        Spacer(Modifier.height(8.dp))
    }

    FilesPillButton(
        text = stringResource(R.string.action_done),
        style = if (launchIntent != null) PillButtonStyle.GHOST else PillButtonStyle.ACCENT,
        onClick = { onFinishAndDismiss(deleteApkChecked) }
    )
}

@Composable
private fun FailedApkInstallContent(
    details: ApkPackageDetails?,
    message: String,
    onDismiss: () -> Unit
) {
    val colors = FilesTheme.colors

    if (details != null) {
        ApkHeaderBlock(details = details)
        Spacer(Modifier.height(8.dp))
    }

    Text(
        text = "Installation failed",
        style = FilesTypography.titleLarge,
        color = colors.danger,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = message,
        style = FilesTypography.bodyMedium,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(16.dp))
    FilesPillButton(
        text = stringResource(R.string.action_close),
        style = PillButtonStyle.GHOST,
        onClick = onDismiss
    )
}

@Composable
private fun ApkHeaderBlock(details: ApkPackageDetails) {
    val colors = FilesTheme.colors
    val context = LocalContext.current

    val iconBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = details.file.path,
        key2 = details.isSplitBundle
    ) {
        value = withContext(Dispatchers.IO) {
            loadApkArchiveIcon(context, details)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(FilesShapes.RecentIconTile)
                .background(if (iconBitmap != null) Color.Transparent else colors.appsTeal),
            contentAlignment = Alignment.Center
        ) {
            val bmp = iconBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = FilesIcons.Apps,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = details.appLabel,
                style = FilesTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = details.packageName,
                style = FilesTypography.bodySmall,
                color = colors.mute,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun loadApkArchiveIcon(
    context: Context,
    details: ApkPackageDetails
): ImageBitmap? {
    val pm = context.packageManager
    val cacheDir = File(context.cacheDir, "apk_sheet_icons").apply { mkdirs() }
    var tempFile: File? = null

    try {
        val archivePath: String? = when {
            !details.isSplitBundle && File(details.file.path).canRead() -> {
                details.file.path
            }
            details.isSplitBundle && File(details.file.path).canRead() -> {
                val extracted = File(cacheDir, "icon_${UUID.randomUUID()}.apk")
                tempFile = extracted
                val ok = runCatching {
                    ZipFile(File(details.file.path)).use { zip ->
                        val entries = zip.entries().asSequence()
                            .filter { !it.isDirectory && it.name.endsWith(".apk", ignoreCase = true) && !it.name.startsWith("__MACOSX") }
                            .toList()
                        val baseEntry = entries.firstOrNull {
                            val n = File(it.name).name.lowercase()
                            n == "base.apk" || n == "base-master.apk" || n == "${details.packageName}.apk"
                        } ?: entries.maxByOrNull { it.size }
                        if (baseEntry != null) {
                            zip.getInputStream(baseEntry).use { inp ->
                                extracted.outputStream().use { out -> inp.copyTo(out) }
                            }
                            true
                        } else {
                            false
                        }
                    }
                }.getOrDefault(false)
                if (ok) extracted.absolutePath else null
            }
            !details.file.uriString.isNullOrBlank() -> {
                val copied = File(cacheDir, "uri_${UUID.randomUUID()}.apk")
                tempFile = copied
                val ok = runCatching {
                    context.contentResolver.openInputStream(Uri.parse(details.file.uriString))?.use { inp ->
                        copied.outputStream().use { out -> inp.copyTo(out) }
                        true
                    } ?: false
                }.getOrDefault(false)
                if (ok) copied.absolutePath else null
            }
            else -> null
        }

        if (archivePath != null) {
            val pkgInfo: PackageInfo? = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(archivePath, 0)
                }
            }.getOrNull()

            val appInfo = pkgInfo?.applicationInfo
            if (appInfo != null) {
                appInfo.sourceDir = archivePath
                appInfo.publicSourceDir = archivePath
                val archiveDrawable = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()
                if (archiveDrawable != null) {
                    return archiveDrawable
                        .toBitmap(width = 168, height = 168, config = Bitmap.Config.ARGB_8888)
                        .asImageBitmap()
                }
            }
        }

        // Fallback to installed package icon if updating/reinstalling/downgrading
        if (details.installedVersionCode != null) {
            val installedDrawable = runCatching { pm.getApplicationIcon(details.packageName) }.getOrNull()
            if (installedDrawable != null) {
                return installedDrawable
                    .toBitmap(width = 168, height = 168, config = Bitmap.Config.ARGB_8888)
                    .asImageBitmap()
            }
        }
    } catch (_: Exception) {
        return null
    } finally {
        tempFile?.delete()
    }
    return null
}

private fun isPackageCurrentlyInstalled(context: Context, packageName: String): Boolean {
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(packageName, PackageManager.MATCH_DISABLED_COMPONENTS)
        }
        true
    }.getOrDefault(false)
}

private fun launchUnknownSourcesSettings(context: Context, onShowToast: (String) -> Unit) {
    runCatching {
        context.startActivity(
            PermissionHelper.buildUnknownSourcesIntent(context)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.recoverCatching {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        onShowToast("Could not open Install unknown apps settings")
    }
}
