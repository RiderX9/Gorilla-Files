package com.example.files.feature.apps

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.common.PermissionHelper
import com.example.files.core.designsystem.*
import com.example.files.core.designsystem.component.*
import com.example.files.domain.model.*
import com.example.files.feature.fileops.FileSystemActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface ActiveAppsSheet {
    data object SortPicker : ActiveAppsSheet
    data object ConfirmClearAllCachesRoot : ActiveAppsSheet
    data class ConfirmClearAppDataRoot(val app: InstalledAppInfo) : ActiveAppsSheet
    data class ConfirmDisableSystemAppRoot(val app: InstalledAppInfo) : ActiveAppsSheet
    data class ConfirmDeleteApkToTrash(val apkFile: FileItem) : ActiveAppsSheet
    data class ApkProperties(val apkFile: FileItem) : ActiveAppsSheet
}

@Composable
fun AppsScreen(
    onBack: () -> Unit,
    onShowToast: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: AppsViewModel = hiltViewModel()
) {
    val colors = FilesTheme.colors
    val openSettings = com.example.files.core.designsystem.LocalOpenSettings.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val hasAppsItems = !uiState.isLoading && (uiState.visibleApps.isNotEmpty() || uiState.visibleApkFiles.isNotEmpty())
    val listState = rememberPersistedLazyListState(
        saved = viewModel.listScrollPosition,
        hasItems = hasAppsItems
    )
    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 8
        }
    }

    var topMenuExpanded by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf<ActiveAppsSheet?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onLifecycleResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = uiState.isSearchOpen) {
        viewModel.closeSearch()
    }

    val topSubtitle = remember(
        uiState.selectedChip,
        uiState.visibleApps,
        uiState.visibleApkFiles,
        uiState.isLoading
    ) {
        if (uiState.isLoading) {
            "Loading apps…"
        } else if (uiState.selectedChip == AppFilterChip.APKS) {
            val count = uiState.visibleApkFiles.size
            val bytes = uiState.visibleApkFiles.sumOf { it.sizeBytes }
            val noun = if (count == 1) "APK" else "APKs"
            "$count $noun · ${FileFormatters.formatBytes(bytes)}"
        } else {
            val count = uiState.visibleApps.size
            val bytes = uiState.visibleApps.sumOf { it.totalBytes }
            val noun = if (count == 1) "app" else "apps"
            "$count $noun · ${FileFormatters.formatBytes(bytes)}"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        StickyScreenTopBar(
            title = stringResource(R.string.cat_apps),
            subtitle = topSubtitle,
            heroTintColor = colors.appsTeal,
            isScrolled = isScrolled,
            heroKey = "apps:${uiState.segment.name}",
            onBackClick = {
                if (uiState.isSearchOpen) {
                    viewModel.closeSearch()
                } else {
                    onBack()
                }
            }
        ) {
            TopBarActionIconButton(
                icon = FilesIcons.Sort,
                contentDescription = stringResource(R.string.cd_sort),
                position = com.example.files.core.designsystem.component.TopBarActionPosition.FIRST,
                onClick = { activeSheet = ActiveAppsSheet.SortPicker }
            )

            TopBarActionIconButton(
                icon = if (uiState.folderViewMode == FolderViewMode.LIST) {
                    FilesIcons.Grid
                } else {
                    FilesIcons.ListRows
                },
                contentDescription = stringResource(
                    if (uiState.folderViewMode == FolderViewMode.LIST) {
                        R.string.cd_switch_grid
                    } else {
                        R.string.cd_switch_list
                    }
                ),
                position = com.example.files.core.designsystem.component.TopBarActionPosition.MIDDLE,
                onClick = viewModel::toggleFolderViewMode
            )

            Box {
                TopBarActionIconButton(
                    icon = FilesIcons.MoreVertical,
                    contentDescription = stringResource(R.string.cd_more_options),
                    position = com.example.files.core.designsystem.component.TopBarActionPosition.LAST,
                    onClick = { topMenuExpanded = true }
                )
                FilesAnchoredPopupMenu(
                    expanded = topMenuExpanded,
                    onDismissRequest = { topMenuExpanded = false },
                    actions = listOf(
                        PopupMenuAction(
                            label = stringResource(
                                if (uiState.isSearchOpen) R.string.action_close_search else R.string.action_search
                            ),
                            onClick = viewModel::toggleSearch
                        ),
                        PopupMenuAction(
                            label = stringResource(R.string.action_refresh),
                            onClick = { viewModel.refresh() }
                        ),
                        PopupMenuAction(
                            label = "System storage settings",
                            onClick = { launchSystemStorageSettings(context, onShowToast) }
                        ),
                        PopupMenuAction(
                            label = "Settings",
                            onClick = openSettings
                        )
                    )
                )
            }
        }

        InScreenSearchBar(
            visible = uiState.isSearchOpen,
            query = uiState.inScreenQuery,
            placeholder = if (uiState.selectedChip == AppFilterChip.APKS) {
                "Search APK files"
            } else {
                "Search apps"
            },
            isParentStuck = isScrolled,
            onQueryChange = viewModel::updateSearchQuery,
            onClear = { viewModel.updateSearchQuery("") },
            onClose = viewModel::closeSearch
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 140.dp)
            ) {
            // Usage Access Permission Banner when missing
            if (!uiState.hasUsageAccess) {
                item(key = "usage_access_banner") {
                    UsageAccessBanner(
                        onGrantClick = { launchUsageAccessSettings(context, onShowToast) },
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }
            }

            // Segmented Control: Installed / System
            item(key = "apps_segment") {
                FilesSegmentedControl(
                    options = listOf(AppSegment.USER.label, AppSegment.SYSTEM.label),
                    selectedIndex = uiState.segment.ordinal,
                    onSelectIndex = { idx ->
                        val target = AppSegment.entries.getOrElse(idx) { AppSegment.USER }
                        viewModel.selectSegment(target)
                    },
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            // Filter Chips Row (.achips)
            item(key = "apps_chips") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilesFilterChip(
                        label = "Large",
                        selected = uiState.selectedChip == AppFilterChip.LARGE,
                        onClick = { viewModel.toggleFilterChip(AppFilterChip.LARGE) },
                        modifier = Modifier.weight(1f),
                        height = 40.dp,
                        showBorder = false
                    )
                    FilesFilterChip(
                        label = "Unused",
                        selected = uiState.selectedChip == AppFilterChip.UNUSED,
                        onClick = { viewModel.toggleFilterChip(AppFilterChip.UNUSED) },
                        modifier = Modifier.weight(1f),
                        height = 40.dp,
                        showBorder = false
                    )
                    FilesFilterChip(
                        label = "Games",
                        selected = uiState.selectedChip == AppFilterChip.GAMES,
                        onClick = { viewModel.toggleFilterChip(AppFilterChip.GAMES) },
                        modifier = Modifier.weight(1f),
                        height = 40.dp,
                        showBorder = false
                    )
                    if (uiState.segment == AppSegment.USER) {
                        FilesFilterChip(
                            label = "APKs",
                            selected = uiState.selectedChip == AppFilterChip.APKS,
                            onClick = { viewModel.toggleFilterChip(AppFilterChip.APKS) },
                            modifier = Modifier.weight(1f),
                            height = 40.dp,
                            showBorder = false
                        )
                    }
                }
            }

            // Animated #aclw Cache Banner
            item(key = "apps_cache_banner") {
                val showCacheBanner = uiState.totalCacheBytes > 0L &&
                    uiState.selectedChip != AppFilterChip.APKS
                androidx.compose.animation.AnimatedVisibility(
                    visible = showCacheBanner,
                    enter = expandVertically(tween(280, easing = FilesMotion.StandardEasing)) + fadeIn(tween(220)),
                    exit = shrinkVertically(tween(260, easing = FilesMotion.StandardEasing)) + fadeOut(tween(180))
                ) {
                    CacheActionBanner(
                        totalCacheBytes = uiState.totalCacheBytes,
                        canUseRoot = uiState.canUseRoot,
                        enabled = !uiState.isActionRunning,
                        onActionClick = {
                            if (uiState.canUseRoot) {
                                activeSheet = ActiveAppsSheet.ConfirmClearAllCachesRoot
                            } else {
                                onShowToast("Stock Android clears cross-app cache in System Storage settings")
                                launchSystemStorageSettings(context, onShowToast)
                            }
                        },
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }
            }

            // Content: Loading / APKs / Apps
            when {
                uiState.isLoading -> {
                    item(key = "apps_skeleton") {
                        FilesSkeletonList(rowCount = 7)
                    }
                }

                uiState.selectedChip == AppFilterChip.APKS -> {
                    val apks = uiState.visibleApkFiles
                    if (apks.isEmpty()) {
                        item(key = "apks_empty") {
                            FilesEmptyState(
                                icon = FilesIcons.Apps,
                                title = if (uiState.inScreenQuery.isNotBlank()) {
                                    stringResource(R.string.search_no_results)
                                } else {
                                    "No APK files"
                                },
                                subtitle = if (uiState.inScreenQuery.isNotBlank()) {
                                    "No APK files match “${uiState.inScreenQuery}”."
                                } else {
                                    "Downloaded .apk, .apks, .apkm, and .xapk installer packages will show up here."
                                }
                            )
                        }
                    } else if (uiState.folderViewMode == FolderViewMode.LIST) {
                        itemsIndexed(
                            items = apks,
                            key = { _, item -> "apk:${item.path}" }
                        ) { index, apkItem ->
                            val isFirst = index == 0
                            val isLast = index == apks.lastIndex
                            val dispName = FileFormatters.displayName(
                                rawName = apkItem.name,
                                isDirectory = false,
                                showExtensions = uiState.showFileExtensions
                            )
                            val sub = "${apkItem.parentDisplayName} · ${FileFormatters.formatBytes(apkItem.sizeBytes)} · ${FileFormatters.formatRelativeTime(apkItem.lastModifiedMs)}"
                            Box(
                                modifier = Modifier.appsCardSlice(
                                    isFirst = isFirst,
                                    isLast = isLast,
                                    surfaceColor = if (colors.isDark) colors.track else colors.surface,
                                    borderColor = Color.Transparent
                                )
                            ) {
                                FileListRow(
                                    item = apkItem,
                                    title = dispName,
                                    subtitle = sub,
                                    showDivider = false,
                                    onClick = { viewModel.prepareInstallApk(apkItem) },
                                    menuActions = buildApkMenuActions(
                                        context = context,
                                        apkItem = apkItem,
                                        onInstall = { viewModel.prepareInstallApk(apkItem) },
                                        onDelete = { activeSheet = ActiveAppsSheet.ConfirmDeleteApkToTrash(apkItem) },
                                        onProperties = { activeSheet = ActiveAppsSheet.ApkProperties(apkItem) },
                                        onShowToast = onShowToast
                                    )
                                )
                            }
                        }
                    } else {
                        val rows = apks.chunked(2)
                        itemsIndexed(
                            items = rows,
                            key = { idx, pair -> "apk_grid:$idx:${pair.first().path}" }
                        ) { rowIdx, pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = if (rowIdx < rows.lastIndex) 10.dp else 0.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                pair.forEach { apkItem ->
                                    val dispName = FileFormatters.displayName(
                                        rawName = apkItem.name,
                                        isDirectory = false,
                                        showExtensions = uiState.showFileExtensions
                                    )
                                    FileGridCard(
                                        item = apkItem,
                                        title = dispName,
                                        subtitle = FileFormatters.formatBytes(apkItem.sizeBytes),
                                        onClick = { viewModel.prepareInstallApk(apkItem) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                else -> {
                    val apps = uiState.visibleApps
                    if (apps.isEmpty()) {
                        item(key = "apps_empty") {
                            val missingUsageOnUnused = uiState.selectedChip == AppFilterChip.UNUSED &&
                                !uiState.hasUsageAccess
                            FilesEmptyState(
                                icon = FilesIcons.Apps,
                                title = when {
                                    missingUsageOnUnused -> "Usage access required"
                                    uiState.inScreenQuery.isNotBlank() -> stringResource(R.string.search_no_results)
                                    else -> "No apps match this filter"
                                },
                                subtitle = when {
                                    missingUsageOnUnused ->
                                        "Grant Usage access so Files can see which apps haven’t been opened in 30+ days."
                                    uiState.inScreenQuery.isNotBlank() ->
                                        "Nothing matches “${uiState.inScreenQuery}”."
                                    uiState.selectedChip == AppFilterChip.LARGE ->
                                        "Apps using 100 MB or more of storage will appear here."
                                    uiState.selectedChip == AppFilterChip.UNUSED ->
                                        "All apps in this section were used within the last 30 days."
                                    else ->
                                        "Try clearing your filter or switching tabs."
                                },
                                actionButtonText = if (missingUsageOnUnused) "Grant Usage access" else null,
                                onActionClick = if (missingUsageOnUnused) {
                                    { launchUsageAccessSettings(context, onShowToast) }
                                } else null
                            )
                        }
                    } else if (uiState.folderViewMode == FolderViewMode.LIST) {
                        itemsIndexed(
                            items = apps,
                            key = { _, app -> "app:${app.packageName}" }
                        ) { index, app ->
                            val isFirst = index == 0
                            val isLast = index == apps.lastIndex
                            Box(
                                modifier = Modifier.appsCardSlice(
                                    isFirst = isFirst,
                                    isLast = isLast,
                                    surfaceColor = if (colors.isDark) colors.track else colors.surface,
                                    borderColor = Color.Transparent
                                )
                            ) {
                                InstalledAppListRow(
                                    app = app,
                                    showDivider = false,
                                    onClick = { viewModel.openAppDetails(app) },
                                    menuActions = buildAppMenuActions(
                                        context = context,
                                        app = app,
                                        canUseRoot = uiState.canUseRoot,
                                        viewModel = viewModel,
                                        onRequestClearDataRoot = {
                                            activeSheet = ActiveAppsSheet.ConfirmClearAppDataRoot(app)
                                        },
                                        onRequestDisableSystemRoot = {
                                            activeSheet = ActiveAppsSheet.ConfirmDisableSystemAppRoot(app)
                                        },
                                        onShowToast = onShowToast
                                    )
                                )
                            }
                        }
                    } else {
                        val rows = apps.chunked(2)
                        itemsIndexed(
                            items = rows,
                            key = { idx, pair -> "app_grid:$idx:${pair.first().packageName}" }
                        ) { rowIdx, pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = if (rowIdx < rows.lastIndex) 10.dp else 0.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                pair.forEach { app ->
                                    InstalledAppGridCard(
                                        app = app,
                                        onClick = { viewModel.openAppDetails(app) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
            val activeScrollItemCount = when {
                uiState.isLoading -> 0
                uiState.selectedChip == AppFilterChip.APKS -> {
                    val count = uiState.visibleApkFiles.size
                    if (uiState.folderViewMode == FolderViewMode.LIST) count else (count + 1) / 2
                }
                else -> {
                    val count = uiState.visibleApps.size
                    if (uiState.folderViewMode == FolderViewMode.LIST) count else (count + 1) / 2
                }
            }
            if (uiState.showScrollbar && activeScrollItemCount > 0) {
                val showCacheBanner = uiState.totalCacheBytes > 0L &&
                    uiState.selectedChip != AppFilterChip.APKS
                val scrollbarTopPadding = 6.dp + 54.dp + 52.dp +
                    (if (!uiState.hasUsageAccess) 82.dp else 0.dp) +
                    (if (showCacheBanner) 82.dp else 0.dp)
                FastScrollbar(
                    state = listState,
                    itemCount = activeScrollItemCount,
                    contentPadding = PaddingValues(top = scrollbarTopPadding, bottom = 140.dp),
                    labelForIndex = { idx ->
                        val itemIndex = if (uiState.folderViewMode == FolderViewMode.LIST) idx else idx * 2
                        val name = if (uiState.selectedChip == AppFilterChip.APKS) {
                            uiState.visibleApkFiles.getOrNull(itemIndex)?.name
                        } else {
                            uiState.visibleApps.getOrNull(itemIndex)?.label
                        }
                        name?.firstOrNull()?.uppercaseChar()?.toString() ?: ""
                    }
                )
            }
            com.example.files.core.designsystem.component.FilesRefreshSpinnerOverlay(
                visible = uiState.isRefreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
            )
        }
    }

    // App Details Bottom Sheet (.ahead + KeyValueRows + 2x3 .agrid)
    val selectedApp = uiState.selectedAppForDetails
    var lastSelectedApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    if (selectedApp != null) {
        lastSelectedApp = selectedApp
    }

    val sheetToastState = com.example.files.core.designsystem.component.rememberFilesToastState()
    val showSheetToast: (String) -> Unit = { msg ->
        sheetToastState.show(msg)
        onShowToast(msg)
    }

    FilesBottomSheet(
        visible = selectedApp != null && activeSheet == null,
        onDismissRequest = viewModel::dismissAppDetails,
        scrollable = false
    ) {
        val app = selectedApp ?: lastSelectedApp
        if (app != null) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    AppDetailsSheetContent(
                    app = app,
                    hasUsageAccess = uiState.hasUsageAccess,
                    canUseRoot = uiState.canUseRoot,
                    isActionRunning = uiState.isActionRunning,
                    onOpenOrEnable = {
                        if (app.isEnabled) {
                            launchAppByPackage(context, app, onShowToast)
                            viewModel.dismissAppDetails()
                        } else if (uiState.canUseRoot) {
                            viewModel.setSystemAppEnabledWithRoot(app, enabled = true, onResult = showSheetToast)
                        } else {
                            showSheetToast("Enable ${app.label} in Android App info")
                            launchAppDetailsSettings(context, app.packageName, onShowToast)
                        }
                    },
                    onAppSettings = {
                        viewModel.dismissAppDetails()
                        launchAppDetailsSettings(context, app.packageName, onShowToast)
                    },
                    onClearCache = {
                        if (uiState.canUseRoot) {
                            viewModel.clearAppCacheWithRoot(app, showSheetToast)
                        } else {
                            showSheetToast("Tap Storage & cache → Clear cache in App info")
                            launchAppDetailsSettings(context, app.packageName, onShowToast)
                        }
                    },
                    onClearData = {
                        if (uiState.canUseRoot) {
                            activeSheet = ActiveAppsSheet.ConfirmClearAppDataRoot(app)
                        } else {
                            showSheetToast("Tap Storage & cache → Clear storage in App info")
                            launchAppDetailsSettings(context, app.packageName, onShowToast)
                        }
                    },
                    onForceStop = {
                        if (uiState.canUseRoot) {
                            viewModel.forceStopWithRoot(app, showSheetToast)
                        } else {
                            showSheetToast("Tap Force stop in Android App info")
                            launchAppDetailsSettings(context, app.packageName, onShowToast)
                        }
                    },
                    onUninstallOrDisable = {
                        if (!app.isSystemApp) {
                            viewModel.dismissAppDetails()
                            launchSystemUninstall(context, app.packageName, onShowToast)
                        } else if (!app.isEnabled) {
                            if (uiState.canUseRoot) {
                                viewModel.setSystemAppEnabledWithRoot(app, enabled = true, onResult = showSheetToast)
                            } else {
                                showSheetToast("Enable ${app.label} in Android App info")
                                launchAppDetailsSettings(context, app.packageName, onShowToast)
                            }
                        } else {
                            if (uiState.canUseRoot) {
                                activeSheet = ActiveAppsSheet.ConfirmDisableSystemAppRoot(app)
                            } else {
                                showSheetToast("Tap Disable in Android App info")
                                launchAppDetailsSettings(context, app.packageName, onShowToast)
                            }
                        }
                    },
                    onExportApk = {
                        viewModel.exportAppApkToDownloads(app, showSheetToast)
                    }
                )
                }
                com.example.files.core.designsystem.component.FilesToastHost(
                    state = sheetToastState,
                    hasExtraBottomBar = false,
                    modifier = Modifier.matchParentSize()
                )
            }
        }
    }

    // Auxiliary Confirmation / Sort / APK Properties Sheets
    var lastAuxSheet by remember { mutableStateOf<ActiveAppsSheet?>(null) }
    if (activeSheet != null) {
        lastAuxSheet = activeSheet
    }
    FilesBottomSheet(
        visible = activeSheet != null,
        onDismissRequest = { activeSheet = null }
    ) {
        when (val sheet = activeSheet ?: lastAuxSheet) {
            ActiveAppsSheet.SortPicker -> {
                FilesPickerSheetContent(
                    title = stringResource(R.string.settings_sort_by),
                    options = AppSortOption.entries.map { it.label },
                    selectedOption = uiState.sortBy.label,
                    onSelect = { chosen ->
                        viewModel.setSortBy(AppSortOption.fromLabel(chosen))
                        activeSheet = null
                    }
                )
            }

            ActiveAppsSheet.ConfirmClearAllCachesRoot -> {
                Text(
                    text = "Clear all app caches?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Files will use root access to clear ${FileFormatters.formatBytes(uiState.totalCacheBytes)} of cached temporary files across installed apps. Accounts and user data are kept.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = "Clear all (Root)",
                    style = PillButtonStyle.ACCENT,
                    onClick = {
                        activeSheet = null
                        viewModel.clearAllCachesWithRoot(onShowToast)
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissSheet = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { activeSheet = null }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissSheet
                )
            }

            is ActiveAppsSheet.ConfirmClearAppDataRoot -> {
                Text(
                    text = "Clear data for “${sheet.app.label}”?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "All data for “${sheet.app.label}”, including accounts, databases, files, and settings, will be permanently deleted using root access.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = "Clear data",
                    style = PillButtonStyle.DANGER,
                    onClick = {
                        val target = sheet.app
                        activeSheet = null
                        viewModel.clearAppDataWithRoot(target, onShowToast)
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissSheet = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { activeSheet = null }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissSheet
                )
            }

            is ActiveAppsSheet.ConfirmDisableSystemAppRoot -> {
                Text(
                    text = "Manage “${sheet.app.label}”?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Uninstall removes this system app for user 0 via root (reversible via adb/package re-install), while Disable keeps it installed but hidden.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = "Uninstall (Root)",
                    style = PillButtonStyle.DANGER,
                    onClick = {
                        val target = sheet.app
                        activeSheet = null
                        viewModel.uninstallSystemAppWithRoot(target, onResult = onShowToast)
                    }
                )
                Spacer(Modifier.height(8.dp))
                FilesPillButton(
                    text = "Disable",
                    style = PillButtonStyle.GHOST,
                    onClick = {
                        val target = sheet.app
                        activeSheet = null
                        viewModel.setSystemAppEnabledWithRoot(target, enabled = false, onResult = onShowToast)
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissSheet = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { activeSheet = null }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissSheet
                )
            }

            is ActiveAppsSheet.ConfirmDeleteApkToTrash -> {
                Text(
                    text = "Move APK to recycle bin?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "“${sheet.apkFile.name}” (${FileFormatters.formatBytes(sheet.apkFile.sizeBytes)}) will be moved to the recycle bin and kept for ${uiState.keepDeletedDays} days.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = "Move to recycle bin",
                    style = PillButtonStyle.DANGER,
                    onClick = {
                        val target = sheet.apkFile
                        activeSheet = null
                        viewModel.deleteApkToTrash(target, onShowToast)
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissSheet = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { activeSheet = null }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissSheet
                )
            }

            is ActiveAppsSheet.ApkProperties -> {
                ApkFilePropertiesSheetContent(
                    apkFile = sheet.apkFile,
                    viewModel = viewModel,
                    onInstall = {
                        val target = sheet.apkFile
                        activeSheet = null
                        viewModel.prepareInstallApk(target)
                    },
                    onClose = { activeSheet = null }
                )
            }

            null -> Unit
        }
    }
}

@Composable
private fun UsageAccessBanner(
    onGrantClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .m3Card(shape = FilesShapes.LocationCard, elevation = 3.5.dp, borderColor = Color.Transparent)
            .clickable(role = Role.Button, onClick = onGrantClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(FilesShapes.SmallIconTile)
                .background(colors.appsTeal.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = FilesIcons.Info,
                contentDescription = null,
                tint = colors.appsTeal,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = "Grant Usage access to see exact app, data & cache sizes and unused apps",
            style = FilesTypography.bodySmall.copy(color = colors.ink, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .height(32.dp)
                .clip(FilesShapes.Pill)
                .background(colors.accent)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.perm_grant),
                style = FilesTypography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.accentInk
            )
        }
    }
}

@Composable
private fun CacheActionBanner(
    totalCacheBytes: Long,
    canUseRoot: Boolean,
    enabled: Boolean,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(FilesShapes.Pill)
            .background(colors.accent.copy(alpha = 0.16f))
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${FileFormatters.formatBytes(totalCacheBytes)} of app cache",
                style = FilesTypography.labelLarge,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!canUseRoot) {
                Text(
                    text = "Managed in Android Storage settings",
                    style = FilesTypography.labelSmall,
                    color = colors.mute,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .height(34.dp)
                .pressScale(0.96f, enabled = enabled)
                .clip(FilesShapes.Pill)
                .background(colors.accent)
                .clickable(enabled = enabled, role = Role.Button, onClick = onActionClick)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (canUseRoot) "Clear all (Root)" else "Storage settings",
                style = FilesTypography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.accentInk,
                maxLines = 1
            )
        }
    }
}

private val appIconMemoryCache = android.util.LruCache<String, ImageBitmap>(250)

@Composable
internal fun InstalledAppIconTile(
    packageName: String,
    label: String,
    size: Dp,
    cornerShape: androidx.compose.ui.graphics.Shape,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val openSettings = com.example.files.core.designsystem.LocalOpenSettings.current
    val context = LocalContext.current
    val cached = remember(packageName) { appIconMemoryCache.get(packageName) }
    val iconBitmap by produceState<ImageBitmap?>(initialValue = cached, key1 = packageName) {
        if (value != null) return@produceState
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                drawable.toBitmap(width = 160, height = 160, config = Bitmap.Config.ARGB_8888)
                    .asImageBitmap()
            }.getOrNull()
        }
        if (loaded != null) {
            appIconMemoryCache.put(packageName, loaded)
        }
        value = loaded
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(cornerShape)
            .background(if (iconBitmap != null) Color.Transparent else colors.track),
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
        }
    }
}

@Composable
private fun InstalledAppListRow(
    app: InstalledAppInfo,
    onClick: () -> Unit,
    menuActions: List<PopupMenuAction>,
    showDivider: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    var menuOpen by remember { mutableStateOf(false) }

    val subtitle = buildString {
        append(app.versionName)
        append(" · ")
        append(FileFormatters.formatBytes(app.totalBytes))
        if (!app.isEnabled) {
            append(" · Disabled")
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (app.isEnabled) 1f else 0.58f)
                .heightIn(min = 76.dp)
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(role = Role.Button, onClick = onClick),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InstalledAppIconTile(
                    packageName = app.packageName,
                    label = app.label,
                    size = 56.dp,
                    cornerShape = FilesShapes.SmallIconTile
                )

                Spacer(Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        style = FilesTypography.bodyLarge,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = FilesTypography.bodySmall,
                        color = colors.mute,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            Box {
                com.example.files.core.designsystem.component.ThreeDotMenuPillButton(
                    onClick = { menuOpen = true }
                )
                FilesAnchoredPopupMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    actions = menuActions
                )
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

@Composable
private fun InstalledAppGridCard(
    app: InstalledAppInfo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "appGridScale")

    val subtitle = buildString {
        append(app.versionName)
        append(" · ")
        append(FileFormatters.formatBytes(app.totalBytes))
        if (!app.isEnabled) append(" · Disabled")
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp)
            .scale(scale)
            .alpha(if (app.isEnabled) 1f else 0.58f)
            .m3Card(
                shape = FilesShapes.CategoryTile,
                elevation = 3.5.dp,
                containerColor = if (colors.isDark) colors.track else colors.surface,
                borderColor = Color.Transparent
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        InstalledAppIconTile(
            packageName = app.packageName,
            label = app.label,
            size = 56.dp,
            cornerShape = FilesShapes.SmallIconTile
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.label,
                style = FilesTypography.titleMedium.copy(fontSize = 14.5.sp),
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = FilesTypography.labelSmall,
                color = colors.mute,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AppDetailsSheetContent(
    app: InstalledAppInfo,
    hasUsageAccess: Boolean,
    canUseRoot: Boolean,
    isActionRunning: Boolean,
    onOpenOrEnable: () -> Unit,
    onAppSettings: () -> Unit,
    onClearCache: () -> Unit,
    onClearData: () -> Unit,
    onForceStop: () -> Unit,
    onUninstallOrDisable: () -> Unit,
    onExportApk: () -> Unit
) {
    val colors = FilesTheme.colors
    val openSettings = com.example.files.core.designsystem.LocalOpenSettings.current
    val context = LocalContext.current
    var permissionsExpanded by remember(app.packageName) { mutableStateOf(false) }

    val canLaunch = remember(app.packageName, app.isEnabled) {
        app.isEnabled && context.packageManager.getLaunchIntentForPackage(app.packageName) != null
    }

    // .ahead header: 52dp app icon, label, packageName, version + API
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        InstalledAppIconTile(
            packageName = app.packageName,
            label = app.label,
            size = 52.dp,
            cornerShape = FilesShapes.RecentIconTile
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.label,
                style = FilesTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = app.packageName,
                style = FilesTypography.bodySmall,
                color = colors.mute
            )
            Text(
                text = "v${app.versionName} (${app.versionCode}) · API ${app.targetSdk}",
                style = FilesTypography.labelSmall,
                color = colors.mute
            )
        }
    }

    Spacer(Modifier.height(8.dp))

    val innerScrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 310.dp)
            .absorbSheetInnerOverscroll(
                canScrollBackward = { innerScrollState.canScrollBackward },
                canScrollForward = { innerScrollState.canScrollForward }
            )
            .verticalScroll(innerScrollState, overscrollEffect = null)
    ) {
        val appDetailRows = buildList {
            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Total size", FileFormatters.formatBytes(app.totalBytes)))
            add(com.example.files.core.designsystem.component.GroupedPropertyRow("App size", FileFormatters.formatBytes(app.appBytes)))
            add(
                com.example.files.core.designsystem.component.GroupedPropertyRow(
                    label = "User data",
                    value = if (hasUsageAccess || app.dataBytes > 0L) {
                        FileFormatters.formatBytes(app.dataBytes)
                    } else {
                        "Grant Usage access"
                    }
                )
            )
            add(
                com.example.files.core.designsystem.component.GroupedPropertyRow(
                    label = "Cache",
                    value = if (hasUsageAccess || app.cacheBytes > 0L) {
                        FileFormatters.formatBytes(app.cacheBytes)
                    } else {
                        "Grant Usage access"
                    }
                )
            )
            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Installed", FileFormatters.formatFullDateTime(app.firstInstallMs)))
            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Updated", FileFormatters.formatFullDateTime(app.lastUpdateMs)))
            if (hasUsageAccess) {
                add(
                    com.example.files.core.designsystem.component.GroupedPropertyRow(
                        label = "Last used",
                        value = if (app.lastUsedMs > 0L) {
                            FileFormatters.formatRelativeTime(app.lastUsedMs)
                        } else {
                            "Not opened recently"
                        }
                    )
                )
            }
        }
        val hasExportApk = !app.sourceApkPath.isNullOrBlank()
        val totalDetailCardRows = appDetailRows.size + 1 + if (hasExportApk) 1 else 0
        appDetailRows.forEachIndexed { idx, row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .m3ListCardItem(
                        index = idx,
                        totalCount = totalDetailCardRows
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = row.label,
                    style = FilesTypography.bodyMedium,
                    color = colors.mute
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    text = row.value,
                    style = FilesTypography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
        }

        // Expandable Permissions Row
        val grantedCount = app.permissions.count { it.isGranted }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .m3ListCardItem(
                    index = appDetailRows.size,
                    totalCount = totalDetailCardRows
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScale(0.98f, enabled = app.permissions.isNotEmpty())
                    .clickable(enabled = app.permissions.isNotEmpty(), role = Role.Button) {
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
                        text = if (app.permissions.isEmpty()) {
                            "None requested"
                        } else {
                            "$grantedCount of ${app.permissions.size} granted"
                        },
                        style = FilesTypography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.ink
                    )
                    if (app.permissions.isNotEmpty()) {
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
            AnimatedVisibility(visible = permissionsExpanded && app.permissions.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    app.permissions.forEach { perm ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = perm.readableName,
                                style = FilesTypography.bodySmall,
                                color = colors.ink,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (perm.isGranted) "Granted" else "Denied",
                                style = FilesTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (perm.isGranted) colors.seeAllAccent else colors.mute
                            )
                        }
                    }
                }
            }
        }

        // Export APK action row when sourceApkPath is available
        if (hasExportApk) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .m3ListCardItem(
                        index = appDetailRows.size + 1,
                        totalCount = totalDetailCardRows
                    )
                    .pressScale(0.98f, enabled = !isActionRunning)
                    .clickable(enabled = !isActionRunning, role = Role.Button, onClick = onExportApk)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Export APK",
                    style = FilesTypography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.seeAllAccent
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Save to Downloads",
                        style = FilesTypography.bodySmall,
                        color = colors.mute
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = FilesIcons.Downloads,
                        contentDescription = null,
                        tint = colors.seeAllAccent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))

    // 2x3 .agrid action buttons
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GridActionPillButton(
                text = if (app.isEnabled) stringResource(R.string.action_open) else "Enable",
                style = PillButtonStyle.ACCENT,
                enabled = !isActionRunning && (!app.isEnabled || canLaunch),
                onClick = onOpenOrEnable,
                modifier = Modifier.weight(1f)
            )
            GridActionPillButton(
                text = "App settings",
                style = PillButtonStyle.GHOST,
                enabled = !isActionRunning,
                onClick = onAppSettings,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GridActionPillButton(
                text = if (canUseRoot) "Clear cache" else "Clear cache",
                style = PillButtonStyle.GHOST,
                enabled = !isActionRunning,
                onClick = onClearCache,
                modifier = Modifier.weight(1f)
            )
            GridActionPillButton(
                text = "Clear data",
                style = PillButtonStyle.GHOST,
                enabled = !isActionRunning,
                onClick = onClearData,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GridActionPillButton(
                text = "Force stop",
                style = PillButtonStyle.GHOST,
                enabled = !isActionRunning,
                onClick = onForceStop,
                modifier = Modifier.weight(1f)
            )
            val sixthLabel = when {
                !app.isSystemApp -> "Uninstall"
                !app.isEnabled -> "Enable"
                else -> "Disable"
            }
            val sixthStyle = if (app.isSystemApp && !app.isEnabled) {
                PillButtonStyle.ACCENT
            } else {
                PillButtonStyle.DANGER
            }
            GridActionPillButton(
                text = sixthLabel,
                style = sixthStyle,
                enabled = !isActionRunning,
                onClick = onUninstallOrDisable,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun GridActionPillButton(
    text: String,
    style: PillButtonStyle,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val bgColor = when (style) {
        PillButtonStyle.ACCENT -> colors.accent
        PillButtonStyle.DANGER -> colors.danger
        PillButtonStyle.GHOST -> colors.track
    }
    val fgColor = when (style) {
        PillButtonStyle.ACCENT -> colors.accentInk
        PillButtonStyle.DANGER -> Color.White
        PillButtonStyle.GHOST -> colors.ink
    }
    Box(
        modifier = modifier
            .pressScale(enabled = enabled)
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(FilesShapes.Pill)
            .background(bgColor)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = FilesTypography.bodyLarge,
            color = fgColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ApkFilePropertiesSheetContent(
    apkFile: FileItem,
    viewModel: AppsViewModel,
    onInstall: () -> Unit,
    onClose: () -> Unit
) {
    val colors = FilesTheme.colors
    var inspected by remember(apkFile.path) {
        mutableStateOf<Pair<FileDetails?, ApkPackageDetails?>?>(null)
    }

    LaunchedEffect(apkFile.path) {
        inspected = viewModel.inspectApkFileProperties(apkFile)
    }

    val pkg = inspected?.second
    Text(
        text = stringResource(R.string.action_properties),
        style = FilesTypography.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    )
    Spacer(Modifier.height(6.dp))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 380.dp)
            .verticalScroll(rememberScrollState())
    ) {
        val apkRows = buildList {
            add(com.example.files.core.designsystem.component.GroupedPropertyRow("File name", apkFile.name))
            if (pkg != null) {
                add(com.example.files.core.designsystem.component.GroupedPropertyRow("App", pkg.appLabel))
                add(com.example.files.core.designsystem.component.GroupedPropertyRow("Package", pkg.packageName))
                add(com.example.files.core.designsystem.component.GroupedPropertyRow("Version", "v${pkg.versionName} (${pkg.versionCode})"))
                val statusLabel = when {
                    pkg.installedVersionName != null -> "Installed · v${pkg.installedVersionName}"
                    else -> "Not installed"
                }
                add(com.example.files.core.designsystem.component.GroupedPropertyRow("Status", statusLabel))
            }
            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Size", "${FileFormatters.formatBytes(apkFile.sizeBytes)} (${apkFile.sizeBytes} B)"))
            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Path", apkFile.path))
            add(com.example.files.core.designsystem.component.GroupedPropertyRow("Modified", FileFormatters.formatFullDateTime(apkFile.lastModifiedMs)))
        }
        com.example.files.core.designsystem.component.GroupedPropertyRows(rows = apkRows)
    }

    Spacer(Modifier.height(12.dp))
    FilesPillButton(
        text = if (pkg?.installedVersionName != null) "Update / Reinstall" else "Install",
        style = PillButtonStyle.ACCENT,
        onClick = onInstall
    )
    Spacer(Modifier.height(8.dp))
    val dismissSheet = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: onClose
    FilesPillButton(
        text = stringResource(R.string.action_close),
        style = PillButtonStyle.GHOST,
        onClick = dismissSheet
    )
}

private fun buildAppMenuActions(
    context: Context,
    app: InstalledAppInfo,
    canUseRoot: Boolean,
    viewModel: AppsViewModel,
    onRequestClearDataRoot: () -> Unit,
    onRequestDisableSystemRoot: () -> Unit,
    onShowToast: (String) -> Unit
): List<PopupMenuAction> = buildList {
    if (app.isEnabled) {
        val canLaunch = context.packageManager.getLaunchIntentForPackage(app.packageName) != null
        if (canLaunch) {
            add(
                PopupMenuAction("Open") {
                    launchAppByPackage(context, app, onShowToast)
                }
            )
        }
    } else {
        add(
            PopupMenuAction("Enable") {
                if (canUseRoot) {
                    viewModel.setSystemAppEnabledWithRoot(app, enabled = true, onResult = onShowToast)
                } else {
                    onShowToast("Enable ${app.label} in Android App info")
                    launchAppDetailsSettings(context, app.packageName, onShowToast)
                }
            }
        )
    }

    add(
        PopupMenuAction("App settings") {
            launchAppDetailsSettings(context, app.packageName, onShowToast)
        }
    )

    add(
        PopupMenuAction("Clear cache") {
            if (canUseRoot) {
                viewModel.clearAppCacheWithRoot(app, onShowToast)
            } else {
                onShowToast("Tap Storage & cache → Clear cache in App info")
                launchAppDetailsSettings(context, app.packageName, onShowToast)
            }
        }
    )

    add(
        PopupMenuAction("Clear data") {
            if (canUseRoot) {
                onRequestClearDataRoot()
            } else {
                onShowToast("Tap Storage & cache → Clear storage in App info")
                launchAppDetailsSettings(context, app.packageName, onShowToast)
            }
        }
    )

    add(
        PopupMenuAction("Force stop") {
            if (canUseRoot) {
                viewModel.forceStopWithRoot(app, onShowToast)
            } else {
                onShowToast("Tap Force stop in Android App info")
                launchAppDetailsSettings(context, app.packageName, onShowToast)
            }
        }
    )

    if (!app.supportExportPath().isNullOrBlank()) {
        add(
            PopupMenuAction("Export APK") {
                viewModel.exportAppApkToDownloads(app, onShowToast)
            }
        )
    }

    if (!app.isSystemApp) {
        add(
            PopupMenuAction("Uninstall", isDestructive = true) {
                launchSystemUninstall(context, app.packageName, onShowToast)
            }
        )
    } else if (canUseRoot) {
        add(
            PopupMenuAction("Uninstall (Root)", isDestructive = true) {
                onRequestDisableSystemRoot()
            }
        )
        if (app.isEnabled) {
            add(
                PopupMenuAction("Disable", isDestructive = true) {
                    onRequestDisableSystemRoot()
                }
            )
        }
    } else if (app.isEnabled) {
        add(
            PopupMenuAction("Disable", isDestructive = true) {
                onShowToast("Tap Disable in Android App info")
                launchAppDetailsSettings(context, app.packageName, onShowToast)
            }
        )
    }

    add(
        PopupMenuAction("App details") {
            viewModel.openAppDetails(app)
        }
    )
}

private fun InstalledAppInfo.supportExportPath(): String? = sourceApkPath

private fun buildApkMenuActions(
    context: Context,
    apkItem: FileItem,
    onInstall: () -> Unit,
    onDelete: () -> Unit,
    onProperties: () -> Unit,
    onShowToast: (String) -> Unit
): List<PopupMenuAction> = listOf(
    PopupMenuAction("Install", onClick = onInstall),
    PopupMenuAction("Share") {
        FileSystemActions.shareItems(context, listOf(apkItem), onShowToast)
    },
    PopupMenuAction("Copy path") {
        FileSystemActions.copyTextToClipboard(
            context = context,
            label = "Path",
            text = apkItem.path,
            toastText = "Path copied",
            onMessage = onShowToast
        )
    },
    PopupMenuAction("Delete", isDestructive = true, onClick = onDelete),
    PopupMenuAction("Properties", onClick = onProperties)
)

private fun launchUsageAccessSettings(context: Context, onShowToast: (String) -> Unit) {
    runCatching {
        context.startActivity(
            PermissionHelper.buildUsageAccessIntent(context)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.recoverCatching {
        context.startActivity(
            PermissionHelper.buildUsageAccessFallbackIntent()
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        onShowToast("Could not open Usage access settings")
    }
}

private fun launchSystemStorageSettings(context: Context, onShowToast: (String) -> Unit) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.recoverCatching {
        context.startActivity(
            Intent(Settings.ACTION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        onShowToast("Could not open System Storage settings")
    }
}

private fun launchAppDetailsSettings(
    context: Context,
    packageName: String,
    onShowToast: (String) -> Unit
) {
    runCatching {
        context.startActivity(PermissionHelper.buildAppDetailsIntent(packageName))
    }.onFailure {
        onShowToast("Could not open App info")
    }
}

private fun launchAppByPackage(
    context: Context,
    app: InstalledAppInfo,
    onShowToast: (String) -> Unit
) {
    val launchIntent = context.packageManager.getLaunchIntentForPackage(app.packageName)
    if (launchIntent == null) {
        onShowToast("${app.label} has no launchable activity")
        return
    }
    runCatching {
        context.startActivity(launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        onShowToast("Could not open ${app.label}")
    }
}

private fun launchSystemUninstall(
    context: Context,
    packageName: String,
    onShowToast: (String) -> Unit
) {
    val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        onShowToast("Could not launch uninstaller")
    }
}

/**
 * Renders a virtualized `LazyColumn` item as part of a continuous `26.dp` rounded `ListCard`
 * without composing all items eagerly.
 */
@Composable
private fun Modifier.appsCardSlice(
    isFirst: Boolean,
    isLast: Boolean,
    surfaceColor: Color,
    borderColor: Color = Color.Transparent
): Modifier {
    val radius = 24.dp
    val innerRadius = 6.dp
    val shape = when {
        isFirst && isLast -> RoundedCornerShape(radius)
        isFirst -> RoundedCornerShape(
            topStart = radius,
            topEnd = radius,
            bottomStart = innerRadius,
            bottomEnd = innerRadius
        )
        isLast -> RoundedCornerShape(
            topStart = innerRadius,
            topEnd = innerRadius,
            bottomStart = radius,
            bottomEnd = radius
        )
        else -> RoundedCornerShape(innerRadius)
    }
    return this
        .padding(bottom = if (!isLast) 2.5.dp else 0.dp)
        .m3Card(
            shape = shape,
            elevation = 2.dp,
            containerColor = surfaceColor,
            borderColor = borderColor
        )
}
