package com.example.files.feature.settings

import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.files.BuildConfig
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.*
import com.example.files.core.designsystem.component.*
import com.example.files.domain.model.*
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.util.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private enum class ActiveSettingsSheet {
    NONE,
    THEME,
    FONT_STYLE,
    ICON_PACK,
    BOTTOM_BAR_STYLE,
    FOLDER_VIEW,
    SORT_BY,
    KEEP_DAYS,
    KEEP_DAYS_PURGE_CONFIRM,
    EMPTY_BIN_CONFIRM,
    VAULT_METHOD,
    VAULT_AUTOLOCK,
    ROOT_ENABLE_CONFIRM,
    LICENSES,
    FEEDBACK
}

@Composable
fun SettingsScreen(
    settings: AppSettings,
    trashItems: List<TrashItem>,
    cleanableCount: Int,
    cleanableBytes: Long,
    onSetTheme: (ThemeMode) -> Unit,
    onSetAccent: (AccentChoice) -> Unit = {},
    onSetFontStyle: (AppFontStyle) -> Unit = {},
    onSetIconPack: (AppIconPack) -> Unit = {},
    onSetBottomBarStyle: (BottomBarStyle) -> Unit = {},
    onSetFolderView: (FolderViewMode) -> Unit,
    onSetShowHidden: (Boolean) -> Unit,
    onSetSortBy: (SortField) -> Unit,
    onSetFoldersFirst: (Boolean) -> Unit,
    onSetShowExtensions: (Boolean) -> Unit,
    onSetLoopVideos: (Boolean) -> Unit = {},
    onSetMoveToRecycleBin: (Boolean) -> Unit = {},
    onSetEnablePipMode: (Boolean) -> Unit = {},
    onSetShowScrollbar: (Boolean) -> Unit = {},
    onSetAutoHideBottomBar: (Boolean) -> Unit = {},
    onSetShowBottomScrim: (Boolean) -> Unit = {},
    onSetShowCreatePill: (Boolean) -> Unit = {},
    onConfirmKeepDays: (TrashRetentionDays, Boolean) -> Unit,
    onEmptyRecycleBin: () -> Unit,
    onOpenCleaner: () -> Unit,
    onSetShowSizesRecent: (Boolean) -> Unit,
    onToggleLockApp: (Boolean) -> Unit,
    onSetHidePreview: (Boolean) -> Unit,
    onSetVaultEnabled: (Boolean) -> Unit = {},
    onSetVaultMethod: (VaultUnlockMethod) -> Unit,
    onSetVaultAutoLock: (VaultAutoLock) -> Unit,
    onStartChangePin: () -> Unit,
    isPinConfigured: Boolean = false,
    onRequestEnableRoot: () -> Unit,
    onDisableRoot: () -> Unit,
    onShowToast: (String) -> Unit,
    onBackClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var activeSheet by remember { mutableStateOf(ActiveSettingsSheet.NONE) }
    var pendingKeepDays by remember { mutableStateOf(settings.keepDeletedDays) }
    var feedbackText by remember { mutableStateOf(TextFieldValue("")) }
    var isCheckingUpdate by remember { mutableStateOf(false) }

    val trashTotalBytes = remember(trashItems) { trashItems.sumOf { it.sizeBytes } }
    val expiredForPendingKeep = remember(trashItems, pendingKeepDays) {
        trashItems.filter { it.daysElapsed() >= pendingKeepDays.days }
    }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        com.example.files.core.designsystem.component.StickyScreenTopBar(
            title = stringResource(R.string.nav_settings),
            subtitle = null,
            heroTintColor = colors.accent,
            isScrolled = false,
            wrapActionsInPill = false,
            onBackClick = onBackClick,
            actionsContent = {}
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds(),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 4.dp,
                bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            )
        ) {

        // 1. Appearance
        item {
            SettingsSectionTitle(stringResource(R.string.settings_sec_appearance), topMargin = 8.dp)
            SettingsCard {
                SettingsPickerRow(
                    title = stringResource(R.string.settings_theme),
                    value = "${settings.theme.label} • ${settings.accent.label}",
                    showDivider = true,
                    onClick = { activeSheet = ActiveSettingsSheet.THEME }
                )
                SettingsPickerRow(
                    title = "Font style",
                    value = settings.fontStyle.label,
                    showDivider = true,
                    onClick = { activeSheet = ActiveSettingsSheet.FONT_STYLE }
                )
                SettingsPickerRow(
                    title = "Icon pack",
                    value = settings.iconPack.label,
                    showDivider = true,
                    onClick = { activeSheet = ActiveSettingsSheet.ICON_PACK }
                )
                SettingsSwitchRow(
                    title = "Bottom fade scrim",
                    subtitle = "Soft gradient fade at the bottom of the screen",
                    checked = settings.showBottomScrim,
                    showDivider = true,
                    onCheckedChange = onSetShowBottomScrim
                )
                SettingsSwitchRow(
                    title = "Floating create pill",
                    subtitle = "Show New folder / New file pill in folders",
                    checked = settings.showCreatePill,
                    showDivider = true,
                    onCheckedChange = onSetShowCreatePill
                )
                SettingsPickerRow(
                    title = stringResource(R.string.settings_folder_view),
                    value = settings.folderView.label,
                    showDivider = true,
                    onClick = { activeSheet = ActiveSettingsSheet.FOLDER_VIEW }
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_show_hidden),
                    checked = settings.showHiddenFiles,
                    showDivider = false,
                    onCheckedChange = onSetShowHidden
                )
            }
        }

        // 2. Browsing
        item {
            SettingsSectionTitle(stringResource(R.string.settings_sec_browsing))
            SettingsCard {
                SettingsPickerRow(
                    title = stringResource(R.string.settings_sort_by),
                    value = settings.sortBy.label,
                    showDivider = true,
                    onClick = { activeSheet = ActiveSettingsSheet.SORT_BY }
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_folders_first),
                    checked = settings.foldersFirst,
                    showDivider = true,
                    onCheckedChange = onSetFoldersFirst
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_show_extensions),
                    checked = settings.showFileExtensions,
                    showDivider = true,
                    onCheckedChange = onSetShowExtensions
                )
                SettingsSwitchRow(
                    title = "Fast scrollbar",
                    subtitle = "Show a draggable scroll thumb in folders",
                    checked = settings.showScrollbar,
                    showDivider = true,
                    onCheckedChange = onSetShowScrollbar
                )
                SettingsSwitchRow(
                    title = "Loop videos",
                    subtitle = "Automatically replay videos when they end",
                    checked = settings.loopVideos,
                    showDivider = true,
                    onCheckedChange = onSetLoopVideos
                )
                SettingsSwitchRow(
                    title = "Picture-in-Picture",
                    subtitle = "Continue playing videos in a mini window when leaving",
                    checked = settings.enablePipMode,
                    showDivider = false,
                    onCheckedChange = onSetEnablePipMode
                )
            }
        }

        // 3. Recycle bin
        item {
            SettingsSectionTitle(stringResource(R.string.settings_sec_recycle_bin))
            SettingsCard {
                SettingsSwitchRow(
                    title = "Move to recycle bin",
                    subtitle = "Move deleted items to trash instead of permanent deletion",
                    checked = settings.moveToRecycleBin,
                    showDivider = true,
                    onCheckedChange = onSetMoveToRecycleBin
                )
                SettingsPickerRow(
                    title = stringResource(R.string.settings_keep_deleted),
                    value = settings.keepDeletedDays.label,
                    showDivider = true,
                    onClick = { activeSheet = ActiveSettingsSheet.KEEP_DAYS }
                )
                val binEmpty = trashItems.isEmpty()
                val binSub = if (binEmpty) {
                    stringResource(R.string.settings_bin_empty_sub)
                } else {
                    val itemPlural = pluralStringResource(R.plurals.count_items, trashItems.size, trashItems.size)
                    "Permanently delete $itemPlural (${FileFormatters.formatBytes(trashTotalBytes)})"
                }
                SettingsDangerRow(
                    title = stringResource(R.string.settings_empty_bin_now),
                    subtitle = binSub,
                    enabled = !binEmpty,
                    showDivider = false,
                    onClick = { activeSheet = ActiveSettingsSheet.EMPTY_BIN_CONFIRM }
                )
            }
        }

        // 4. Storage
        item {
            SettingsSectionTitle(stringResource(R.string.settings_sec_storage))
            SettingsCard {
                val cleanerSub = if (cleanableCount > 0) {
                    val filePlural = pluralStringResource(R.plurals.count_files, cleanableCount, cleanableCount)
                    "$filePlural · ${FileFormatters.formatBytes(cleanableBytes)} can be freed"
                } else {
                    stringResource(R.string.settings_nothing_to_clean)
                }
                SettingsNavigationRow(
                    title = stringResource(R.string.settings_free_up_space),
                    subtitle = cleanerSub,
                    showDivider = true,
                    onClick = onOpenCleaner
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_show_sizes_recent),
                    checked = settings.showSizesInRecent,
                    showDivider = false,
                    onCheckedChange = onSetShowSizesRecent
                )
            }
        }

        // 5. Privacy and security
        item {
            SettingsSectionTitle(stringResource(R.string.settings_sec_privacy))
            SettingsCard {
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_lock_app),
                    subtitle = stringResource(R.string.settings_lock_app_sub),
                    checked = settings.lockApp,
                    showDivider = true,
                    onCheckedChange = onToggleLockApp
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_hide_preview),
                    checked = settings.hidePreviewInRecents,
                    showDivider = false,
                    onCheckedChange = { enabled ->
                        onSetHidePreview(enabled)
                        if (enabled) onShowToast("Preview hidden in app switcher")
                    }
                )
            }
        }

        // 6. Private vault
        item {
            SettingsSectionTitle(stringResource(R.string.settings_sec_vault))
            SettingsCard {
                SettingsSwitchRow(
                    title = "Enable private vault",
                    subtitle = "Show Private vault in Browse and enable vault protection",
                    checked = settings.vaultEnabled,
                    showDivider = settings.vaultEnabled,
                    onCheckedChange = onSetVaultEnabled
                )
                if (settings.vaultEnabled) {
                    SettingsPickerRow(
                        title = stringResource(R.string.settings_vault_method),
                        value = settings.vaultUnlockMethod.label,
                        showDivider = true,
                        onClick = { activeSheet = ActiveSettingsSheet.VAULT_METHOD }
                    )
                    SettingsPickerRow(
                        title = stringResource(R.string.settings_vault_autolock),
                        value = settings.vaultAutoLock.label,
                        showDivider = true,
                        onClick = { activeSheet = ActiveSettingsSheet.VAULT_AUTOLOCK }
                    )
                    SettingsNavigationRow(
                        title = if (isPinConfigured) stringResource(R.string.settings_change_pin) else "Set up PIN",
                        showDivider = false,
                        onClick = onStartChangePin
                    )
                }
            }
        }

        // 7. Root
        item {
            SettingsSectionTitle(stringResource(R.string.settings_sec_root))
            SettingsCard {
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_root_access),
                    subtitle = if (settings.rootAccess) {
                        stringResource(R.string.settings_root_enabled_sub)
                    } else {
                        stringResource(R.string.settings_root_access_sub)
                    },
                    checked = settings.rootAccess,
                    showDivider = false,
                    onCheckedChange = { wantEnabled ->
                        if (wantEnabled) activeSheet = ActiveSettingsSheet.ROOT_ENABLE_CONFIRM
                        else onDisableRoot()
                    }
                )
            }
        }

        // 8. About (matching GorillaGallery AboutSection)
        item {
            SettingsSectionTitle(stringResource(R.string.settings_sec_about))
            SettingsCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (colors.isDark) colors.track else colors.surface)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = FilesTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = colors.ink
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "V${BuildConfig.VERSION_NAME} Build ${BuildConfig.VERSION_CODE}",
                        style = FilesTypography.bodySmall,
                        color = colors.mute
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "A fast, clean local file manager.",
                        style = FilesTypography.bodySmall,
                        color = colors.mute
                    )
                }
                SettingsHairline()
                SettingsNavigationRow(
                    title = "GitHub Repository",
                    showDivider = true,
                    onClick = {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RiderX9/Gorilla-Files"))
                        )
                    }
                )
                SettingsNavigationRow(
                    title = "Developer",
                    showDivider = true,
                    onClick = {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://riderx9.github.io/Developer/"))
                        )
                    }
                )
                SettingsNavigationRow(
                    title = stringResource(R.string.settings_licenses),
                    showDivider = true,
                    onClick = { activeSheet = ActiveSettingsSheet.LICENSES }
                )
                SettingsNavigationRow(
                    title = if (isCheckingUpdate) "Checking…" else "Check for Updates",
                    showDivider = true,
                    onClick = {
                        if (!isCheckingUpdate) {
                            isCheckingUpdate = true
                            coroutineScope.launch {
                                val latestTag = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val conn = (URL("https://api.github.com/repos/RiderX9/Gorilla-Files/releases/latest").openConnection() as HttpURLConnection).apply {
                                            connectTimeout = 5000
                                            readTimeout = 5000
                                            setRequestProperty("Accept", "application/vnd.github+json")
                                        }
                                        try {
                                            if (conn.responseCode == 200) {
                                                val json = conn.inputStream.bufferedReader().use { it.readText() }
                                                JSONObject(json).optString("tag_name").takeIf { it.isNotBlank() }
                                            } else null
                                        } finally {
                                            conn.disconnect()
                                        }
                                    }.getOrNull()
                                }
                                isCheckingUpdate = false
                                if (latestTag != null && com.example.files.feature.home.isRemoteVersionNewer(latestTag, BuildConfig.VERSION_NAME)) {
                                    onShowToast("Update available: $latestTag")
                                } else {
                                    onShowToast("You are on the latest version")
                                }
                            }
                        }
                    }
                )
                SettingsNavigationRow(
                    title = stringResource(R.string.settings_feedback),
                    showDivider = false,
                    onClick = {
                        feedbackText = TextFieldValue("")
                        activeSheet = ActiveSettingsSheet.FEEDBACK
                    }
                )
            }
        }
    }
    }

    // Bottom Sheets for Settings
    FilesBottomSheet(
        visible = activeSheet != ActiveSettingsSheet.NONE,
        onDismissRequest = { activeSheet = ActiveSettingsSheet.NONE }
    ) {
        when (activeSheet) {
            ActiveSettingsSheet.THEME -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column {
                        Text(
                            text = "Theme & Appearance",
                            style = FilesTypography.titleLarge,
                            color = colors.ink
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Choose theme mode and accent color presets",
                            style = FilesTypography.bodySmall,
                            color = colors.mute
                        )
                    }

                    ThemeModeGrid(
                        selected = settings.theme,
                        onSelect = onSetTheme
                    )

                    Column {
                        Text(
                            text = "Accent preset",
                            style = FilesTypography.titleMedium,
                            color = colors.ink
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = settings.accent.label,
                            style = FilesTypography.bodySmall,
                            color = colors.accent
                        )
                    }

                    ColorSwatchRow(
                        choices = AccentChoice.entries,
                        selectedChoice = settings.accent,
                        onPick = onSetAccent,
                        isDark = colors.isDark
                    )

                    Spacer(Modifier.height(8.dp))
                    val dismissSheet = LocalBottomSheetDismiss.current ?: { activeSheet = ActiveSettingsSheet.NONE }
                    FilesPillButton(
                        text = "Done",
                        style = PillButtonStyle.ACCENT,
                        onClick = dismissSheet
                    )
                }
            }

            ActiveSettingsSheet.FONT_STYLE -> {
                FilesPickerSheetContent(
                    title = "Font style",
                    options = AppFontStyle.entries.map { it.label },
                    selectedOption = settings.fontStyle.label,
                    onSelect = { label ->
                        val chosen = AppFontStyle.entries.firstOrNull { it.label == label }
                            ?: AppFontStyle.DEFAULT
                        onSetFontStyle(chosen)
                        activeSheet = ActiveSettingsSheet.NONE
                    }
                )
            }

            ActiveSettingsSheet.ICON_PACK -> {
                val dismissSheet = LocalBottomSheetDismiss.current ?: { activeSheet = ActiveSettingsSheet.NONE }
                Text(
                    text = "Icon pack",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
                Spacer(Modifier.height(10.dp))
                AppIconPack.entries.forEachIndexed { idx, pack ->
                    val isSelected = pack == settings.iconPack
                    val previewRes = when (pack) {
                        AppIconPack.DEFAULT -> R.drawable.ic_icon_pack_default
                        AppIconPack.BLUE -> R.drawable.ic_icon_pack_blue
                        AppIconPack.YELLOW -> R.drawable.ic_icon_pack_yellow
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .m3ListCardItem(
                                index = idx,
                                totalCount = AppIconPack.entries.size,
                                containerColor = if (isSelected) {
                                    colors.accent.copy(alpha = if (colors.isDark) 0.16f else 0.12f)
                                } else {
                                    if (colors.isDark) colors.track else colors.surface
                                }
                            )
                            .clickable(role = Role.RadioButton) {
                                onSetIconPack(pack)
                                dismissSheet()
                            }
                            .heightIn(min = 66.dp)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(id = previewRes),
                            contentDescription = pack.label,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFF8F5F0))
                        )
                        Text(
                            text = pack.label,
                            style = FilesTypography.titleMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isSelected) colors.accent else colors.ink,
                            modifier = Modifier.weight(1f)
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = FilesIcons.Check,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            ActiveSettingsSheet.BOTTOM_BAR_STYLE -> Unit

            ActiveSettingsSheet.FOLDER_VIEW -> {
                FilesPickerSheetContent(
                    title = stringResource(R.string.settings_folder_view),
                    options = FolderViewMode.entries.map { it.label },
                    selectedOption = settings.folderView.label,
                    onSelect = { label ->
                        onSetFolderView(FolderViewMode.fromLabel(label))
                        activeSheet = ActiveSettingsSheet.NONE
                    }
                )
            }

            ActiveSettingsSheet.SORT_BY -> {
                FilesPickerSheetContent(
                    title = stringResource(R.string.settings_sort_by),
                    options = SortField.entries.map { it.label },
                    selectedOption = settings.sortBy.label,
                    onSelect = { label ->
                        onSetSortBy(SortField.fromLabel(label))
                        activeSheet = ActiveSettingsSheet.NONE
                    }
                )
            }

            ActiveSettingsSheet.KEEP_DAYS -> {
                FilesPickerSheetContent(
                    title = stringResource(R.string.settings_keep_deleted),
                    options = TrashRetentionDays.entries.map { it.label },
                    selectedOption = settings.keepDeletedDays.label,
                    onSelect = { label ->
                        val chosen = TrashRetentionDays.entries.first { it.label == label }
                        if (chosen == settings.keepDeletedDays) {
                            activeSheet = ActiveSettingsSheet.NONE
                        } else {
                            val wouldPurge = trashItems.filter { it.daysElapsed() >= chosen.days }
                            if (wouldPurge.isNotEmpty()) {
                                pendingKeepDays = chosen
                                activeSheet = ActiveSettingsSheet.KEEP_DAYS_PURGE_CONFIRM
                            } else {
                                onConfirmKeepDays(chosen, false)
                                activeSheet = ActiveSettingsSheet.NONE
                            }
                        }
                    }
                )
            }

            ActiveSettingsSheet.KEEP_DAYS_PURGE_CONFIRM -> {
                val count = expiredForPendingKeep.size
                val bytes = expiredForPendingKeep.sumOf { it.sizeBytes }
                val itemPlural = pluralStringResource(R.plurals.count_items, count, count)
                val verb = if (count == 1) "is" else "are"
                Text(
                    text = "Delete older items?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "$itemPlural (${FileFormatters.formatBytes(bytes)}) in the recycle bin $verb older than ${pendingKeepDays.days} days and will be permanently deleted. This can’t be undone.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = "Delete and keep ${pendingKeepDays.days} days",
                    style = PillButtonStyle.DANGER,
                    onClick = {
                        onConfirmKeepDays(pendingKeepDays, true)
                        activeSheet = ActiveSettingsSheet.NONE
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissSheet = LocalBottomSheetDismiss.current ?: { activeSheet = ActiveSettingsSheet.NONE }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissSheet
                )
            }

            ActiveSettingsSheet.EMPTY_BIN_CONFIRM -> {
                val itemPlural = pluralStringResource(R.plurals.count_items, trashItems.size, trashItems.size)
                Text(
                    text = "Empty recycle bin?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "$itemPlural (${FileFormatters.formatBytes(trashTotalBytes)}) will be permanently deleted. This can’t be undone.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = "Empty recycle bin",
                    style = PillButtonStyle.DANGER,
                    onClick = {
                        activeSheet = ActiveSettingsSheet.NONE
                        onEmptyRecycleBin()
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissSheet = LocalBottomSheetDismiss.current ?: { activeSheet = ActiveSettingsSheet.NONE }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissSheet
                )
            }

            ActiveSettingsSheet.VAULT_METHOD -> {
                FilesPickerSheetContent(
                    title = stringResource(R.string.settings_vault_method),
                    options = VaultUnlockMethod.entries.map { it.label },
                    selectedOption = settings.vaultUnlockMethod.label,
                    onSelect = { label ->
                        onSetVaultMethod(VaultUnlockMethod.fromLabel(label))
                        activeSheet = ActiveSettingsSheet.NONE
                    }
                )
            }

            ActiveSettingsSheet.VAULT_AUTOLOCK -> {
                FilesPickerSheetContent(
                    title = stringResource(R.string.settings_vault_autolock),
                    options = VaultAutoLock.entries.map { it.label },
                    selectedOption = settings.vaultAutoLock.label,
                    onSelect = { label ->
                        val chosen = VaultAutoLock.entries.first { it.label == label }
                        onSetVaultAutoLock(chosen)
                        activeSheet = ActiveSettingsSheet.NONE
                    }
                )
            }

            ActiveSettingsSheet.ROOT_ENABLE_CONFIRM -> {
                Text(
                    text = "Enable root access?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Files will request superuser permission so it can browse and change protected system files. Changing the wrong file can break your device.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = "Grant root access",
                    style = PillButtonStyle.DANGER,
                    onClick = {
                        activeSheet = ActiveSettingsSheet.NONE
                        onRequestEnableRoot()
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissSheet = LocalBottomSheetDismiss.current ?: { activeSheet = ActiveSettingsSheet.NONE }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissSheet
                )
            }

            ActiveSettingsSheet.LICENSES -> {
                OpenSourceLicensesSheetContent(
                    onClose = { activeSheet = ActiveSettingsSheet.NONE }
                )
            }

            ActiveSettingsSheet.FEEDBACK -> {
                Text(
                    text = stringResource(R.string.settings_feedback),
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Tell us what works and what doesn’t.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(12.dp))
                FilesPromptField(
                    value = feedbackText,
                    onValueChange = { feedbackText = it },
                    placeholder = "Your feedback",
                    singleLine = false,
                    height = 120.dp
                )
                Spacer(Modifier.height(10.dp))
                FilesPillButton(
                    text = "Send",
                    style = PillButtonStyle.ACCENT,
                    onClick = {
                        val bodyMsg = feedbackText.text.trim()
                        val deviceInfo = "\n\n—\nGorilla Files ${BuildConfig.VERSION_NAME}\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nDevice: ${Build.MANUFACTURER} ${Build.MODEL}"
                        val subject = Uri.encode("Gorilla Files feedback (${BuildConfig.VERSION_NAME})")
                        val fullBody = Uri.encode(if (bodyMsg.isNotEmpty()) "$bodyMsg$deviceInfo" else deviceInfo.trimStart())
                        val mailUri = Uri.parse("mailto:feedback@example.com?subject=$subject&body=$fullBody")
                        val intent = Intent(Intent.ACTION_SENDTO, mailUri)
                        activeSheet = ActiveSettingsSheet.NONE
                        runCatching {
                            context.startActivity(Intent.createChooser(intent, "Send feedback"))
                        }.onFailure {
                            onShowToast("No email app installed on this device")
                        }
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissSheet = LocalBottomSheetDismiss.current ?: { activeSheet = ActiveSettingsSheet.NONE }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissSheet
                )
            }

            ActiveSettingsSheet.NONE -> Unit
        }
    }
}

@Composable
private fun OpenSourceLicensesSheetContent(onClose: () -> Unit) {
    val colors = FilesTheme.colors
    val context = LocalContext.current
    val libraries = remember(context) {
        runCatching { Libs.Builder().withContext(context).build().libraries }
            .getOrDefault(emptyList())
    }

    Text(
        text = stringResource(R.string.settings_licenses),
        style = FilesTypography.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
    Spacer(Modifier.height(6.dp))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 380.dp)
            .verticalScroll(rememberScrollState())
    ) {
        // Bundled Bricolage Grotesque font license + all Gradle open-source libraries
        LicenseItemBlock(
            name = "Bricolage Grotesque",
            licenseName = "SIL Open Font License 1.1",
            summary = "Copyright 2022 The Bricolage Grotesque Project Authors. Licensed under the SIL Open Font License, Version 1.1."
        )
        libraries.forEach { lib ->
            val licNames = lib.licenses.joinToString(", ") { it.name }.ifBlank { "Open Source License" }
            val desc = lib.developers.joinToString(", ") { it.name ?: "" }.trim(',').trim()
            LicenseItemBlock(
                name = "${lib.name} (${lib.artifactVersion ?: ""})".trim(),
                licenseName = licNames,
                summary = if (desc.isNotBlank()) "By $desc · ${lib.uniqueId}" else lib.uniqueId
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    val dismissLicenses = LocalBottomSheetDismiss.current ?: onClose
    FilesPillButton(
        text = stringResource(R.string.action_close),
        style = PillButtonStyle.GHOST,
        onClick = dismissLicenses
    )
}

@Composable
private fun LicenseItemBlock(
    name: String,
    licenseName: String,
    summary: String
) {
    val colors = FilesTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.line)
        )
        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 12.dp)) {
            Text(text = name, style = FilesTypography.bodyLarge, color = colors.ink)
            Spacer(Modifier.height(2.dp))
            Text(text = licenseName, style = FilesTypography.bodySmall, color = colors.mute)
            if (summary.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(text = summary, style = FilesTypography.bodySmall, color = colors.ink)
            }
        }
    }
}

@Composable
private fun SettingsSectionTitle(title: String, topMargin: Dp = 28.dp) {
    Text(
        text = title,
        style = FilesTypography.titleLarge,
        color = FilesTheme.colors.accent,
        modifier = Modifier.padding(start = 2.dp, top = topMargin, bottom = 12.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(FilesTheme.colors.bg),
        content = content
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    showDivider: Boolean,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = FilesTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(if (colors.isDark) colors.track else colors.surface)
                .pressScale(0.97f)
                .clickable(role = Role.Switch) { onCheckedChange(!checked) }
                .heightIn(min = 60.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = FilesTypography.bodyLarge, color = colors.ink)
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Text(text = subtitle, style = FilesTypography.bodySmall, color = colors.mute)
                }
            }
            Spacer(Modifier.width(10.dp))
            FilesSwitch(checked = checked, onCheckedChange = null)
        }
        if (showDivider) SettingsHairline()
    }
}

@Composable
private fun SettingsPickerRow(
    title: String,
    value: String,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    val colors = FilesTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(if (colors.isDark) colors.track else colors.surface)
                .pressScale(0.97f)
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 60.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = FilesTypography.bodyLarge,
                color = colors.ink,
                modifier = Modifier.weight(1f)
            )
            Text(text = value, style = FilesTypography.bodyMedium, color = colors.mute)
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = FilesIcons.ChevronRight,
                contentDescription = null,
                tint = colors.mute,
                modifier = Modifier.size(18.dp)
            )
        }
        if (showDivider) SettingsHairline()
    }
}

@Composable
private fun SettingsNavigationRow(
    title: String,
    showDivider: Boolean,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    val colors = FilesTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(if (colors.isDark) colors.track else colors.surface)
                .pressScale(0.97f)
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 60.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = FilesTypography.bodyLarge, color = colors.ink)
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Text(text = subtitle, style = FilesTypography.bodySmall, color = colors.mute)
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = FilesIcons.ChevronRight,
                contentDescription = null,
                tint = colors.mute,
                modifier = Modifier.size(18.dp)
            )
        }
        if (showDivider) SettingsHairline()
    }
}

@Composable
private fun SettingsDangerRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    val colors = FilesTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(if (colors.isDark) colors.track else colors.surface)
                .pressScale(0.97f, enabled = enabled)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .heightIn(min = 60.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = FilesTypography.bodyLarge,
                    color = if (enabled) colors.danger else colors.mute
                )
                Spacer(Modifier.height(1.dp))
                Text(text = subtitle, style = FilesTypography.bodySmall, color = colors.mute)
            }
        }
        if (showDivider) SettingsHairline()
    }
}

@Composable
private fun SettingsInfoRow(
    title: String,
    value: String,
    showDivider: Boolean
) {
    val colors = FilesTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(if (colors.isDark) colors.track else colors.surface)
                .heightIn(min = 60.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = FilesTypography.bodyLarge,
                color = colors.ink,
                modifier = Modifier.weight(1f)
            )
            Text(text = value, style = FilesTypography.bodyMedium, color = colors.mute)
        }
        if (showDivider) SettingsHairline()
    }
}

@Composable
private fun SettingsHairline() {
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.5.dp)
            .background(FilesTheme.colors.bg)
    )
}

private data class ThemeModeOption(
    val mode: ThemeMode,
    val label: String,
    val icon: ImageVector
)

@Composable
fun ThemeModeGrid(
    selected: ThemeMode,
    onSelect: (ThemeMode) -> Unit
) {
    val entries = listOf(
        ThemeModeOption(ThemeMode.SYSTEM, "System", Icons.Outlined.BrightnessAuto),
        ThemeModeOption(ThemeMode.LIGHT, "Light", Icons.Outlined.LightMode),
        ThemeModeOption(ThemeMode.DARK, "Dark", Icons.Outlined.DarkMode),
        ThemeModeOption(ThemeMode.AMOLED, "AMOLED", Icons.Outlined.Contrast)
    )
    val colors = FilesTheme.colors
    val trackShape = RoundedCornerShape(22.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(trackShape)
            .background(colors.track)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        entries.forEach { item ->
            val isSel = item.mode == selected
            val optionShape = RoundedCornerShape(18.dp)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .pressScale(0.95f)
                    .clip(optionShape)
                    .background(if (isSel) colors.accent else Color.Transparent)
                    .clickable { onSelect(item.mode) }
                    .padding(vertical = 10.dp, horizontal = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                val contentColor = if (isSel) colors.accentInk else colors.mute

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = contentColor,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = item.label,
                        color = contentColor,
                        fontSize = 11.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun ColorSwatchRow(
    choices: List<AccentChoice>,
    selectedChoice: AccentChoice,
    onPick: (AccentChoice) -> Unit,
    isDark: Boolean,
    enabled: Boolean = true
) {
    val colors = FilesTheme.colors

    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier else Modifier.alpha(0.4f))
    ) {
        choices.chunked(5).forEach { rowChoices ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (i in 0 until 5) {
                    if (i < rowChoices.size) {
                        val choice = rowChoices[i]
                        key(choice) {
                            val selected = enabled && choice == selectedChoice
                            val scale by animateFloatAsState(
                                targetValue = if (selected) 1.08f else 1f,
                                animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
                                label = "swatchScale"
                            )
                            val outlineWidth by animateDpAsState(
                                targetValue = if (selected) 3.dp else 1.5.dp,
                                animationSpec = spring(dampingRatio = 0.7f, stiffness = 400f),
                                label = "swatchOutlineWidth"
                            )
                            val outlineColor by animateColorAsState(
                                targetValue = if (selected) colors.ink else colors.line,
                                animationSpec = spring(dampingRatio = 0.7f, stiffness = 400f),
                                label = "swatchOutlineColor"
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(enabled = enabled) { onPick(choice) },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .graphicsLayer {
                                            scaleX = scale
                                            scaleY = scale
                                        }
                                        .pressScale(0.92f)
                                        .clip(CircleShape)
                                        .background(choice.resolveColor(isDark))
                                        .border(width = outlineWidth, color = outlineColor, shape = CircleShape)
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
