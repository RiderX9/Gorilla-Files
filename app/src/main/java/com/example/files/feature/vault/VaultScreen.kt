package com.example.files.feature.vault

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Environment
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.BuildConfig
import com.example.files.R
import com.example.files.core.common.AppResult
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.FileFormatters
import com.example.files.core.common.FileItemSorter
import com.example.files.core.designsystem.*
import com.example.files.core.designsystem.component.*
import com.example.files.core.designsystem.dock.m3ExpressivePillBackdrop
import com.example.files.feature.folder.folderListCardItem
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.example.files.domain.model.AppSettings
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.FolderViewMode
import com.example.files.domain.model.SortField
import com.example.files.domain.model.VaultAutoLock
import com.example.files.domain.model.VaultItem
import com.example.files.domain.model.VaultUnlockMethod
import com.example.files.domain.repository.StorageRepository
import com.example.files.feature.fileops.FileSystemActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface ActiveVaultDialog {
    data object SortPicker : ActiveVaultDialog
    data object VaultSettings : ActiveVaultDialog
    data class Rename(val item: VaultItem) : ActiveVaultDialog
    data class MoveOutChoice(val item: VaultItem) : ActiveVaultDialog
    data class MoveOutFolderPicker(val item: VaultItem) : ActiveVaultDialog
    data class ConfirmDeleteForever(val item: VaultItem) : ActiveVaultDialog
    data class Properties(val item: VaultItem) : ActiveVaultDialog
    data class ConfirmExternalWarning(
        val item: VaultItem,
        val mode: ExternalVaultActionMode
    ) : ActiveVaultDialog
    data class RestoreMultiple(val items: List<VaultItem>) : ActiveVaultDialog
    data class MoveOutFolderPickerMultiple(val items: List<VaultItem>) : ActiveVaultDialog
    data class ConfirmDeleteMultiple(val items: List<VaultItem>) : ActiveVaultDialog
    data class ConfirmExternalShareMultiple(val items: List<VaultItem>) : ActiveVaultDialog
}

@Composable
fun VaultScreen(
    onBackClick: () -> Unit,
    onOpenVaultItem: (VaultItem) -> Unit,
    modifier: Modifier = Modifier,
    onLockedExit: () -> Unit = onBackClick,
    onShowToast: ((String) -> Unit)? = null,
    viewModel: VaultViewModel = hiltViewModel()
) {
    val colors = FilesTheme.colors
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberHaptics()

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val fallbackToastState = rememberFilesToastState()

    fun emitToast(message: String) {
        if (onShowToast != null) {
            onShowToast(message)
        } else {
            fallbackToastState.show(message)
        }
    }

    var showAddFilesSheet by remember { mutableStateOf(false) }
    var showChangePinSheet by remember { mutableStateOf(false) }
    var activeDialog by remember { mutableStateOf<ActiveVaultDialog?>(null) }
    var topMenuOpen by remember { mutableStateOf(false) }

    var hadUnlockedInSession by remember { mutableStateOf(uiState.isVaultUnlocked) }
    var gateDismissedWithoutUnlock by remember { mutableStateOf(false) }

    // Enforce FLAG_SECURE while VaultScreen is composed; restore previous flag state on dispose
    val keepSecureOnDispose by rememberUpdatedState(uiState.settings.hidePreviewInRecents)
    DisposableEffect(activity) {
        val window = activity?.window
        val hadSecureBefore = window != null &&
            (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            if (!hadSecureBefore && !keepSecureOnDispose) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    // Lock immediately when app goes to background (Activity ON_STOP), not on in-app viewer navigation
    val currentAutoLock by rememberUpdatedState(uiState.settings.vaultAutoLock)
    DisposableEffect(activity) {
        val activityLifecycle = (activity as? LifecycleOwner)?.lifecycle
            ?: return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP &&
                activity.isChangingConfigurations != true &&
                currentAutoLock == VaultAutoLock.IMMEDIATELY
            ) {
                viewModel.lockVault()
            }
        }
        activityLifecycle.addObserver(observer)
        onDispose {
            activityLifecycle.removeObserver(observer)
        }
    }

    // Track transitions between locked and unlocked states
    LaunchedEffect(uiState.isVaultUnlocked) {
        if (uiState.isVaultUnlocked) {
            hadUnlockedInSession = true
            gateDismissedWithoutUnlock = false
            viewModel.onUserInteraction()
        } else if (hadUnlockedInSession) {
            showAddFilesSheet = false
            showChangePinSheet = false
            activeDialog = null
            topMenuOpen = false
            onLockedExit()
        }
    }

    // Handle one-off ViewModel effects (toasts & ephemeral Open-With / Share launches)
    LaunchedEffect(viewModel) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                is VaultUiEffect.ShowToast -> emitToast(effect.message)
                is VaultUiEffect.LaunchExternalFile -> {
                    when (effect.mode) {
                        ExternalVaultActionMode.SHARE -> {
                            FileSystemActions.shareEphemeralFile(
                                context = context,
                                file = effect.tempFile,
                                mimeType = effect.item.mimeType,
                                displayName = effect.item.decryptedName,
                                onMessage = ::emitToast
                            )
                        }
                        ExternalVaultActionMode.OPEN_WITH -> {
                            launchEphemeralOpenWithChooser(
                                context = context,
                                file = effect.tempFile,
                                item = effect.item,
                                onError = ::emitToast
                            )
                        }
                    }
                }
                is VaultUiEffect.LaunchExternalShareMultiple -> {
                    FileSystemActions.shareEphemeralFiles(
                        context = context,
                        files = effect.tempFiles,
                        mimeTypes = effect.items.map { it.mimeType },
                        onMessage = ::emitToast
                    )
                }
            }
        }
    }

    val isSelectionMode = uiState.selectedIds.isNotEmpty()
    val selectedItems = remember(uiState.allItems, uiState.selectedIds) {
        uiState.allItems.filter { it.id in uiState.selectedIds }
    }
    var moreSelectionMenuExpanded by remember { mutableStateOf(false) }

    fun handleBackNavigation() {
        when {
            moreSelectionMenuExpanded -> moreSelectionMenuExpanded = false
            topMenuOpen -> topMenuOpen = false
            activeDialog != null -> activeDialog = null
            showAddFilesSheet -> showAddFilesSheet = false
            showChangePinSheet -> showChangePinSheet = false
            isSelectionMode -> viewModel.clearSelection()
            uiState.isSearchOpen -> viewModel.closeSearch()
            else -> {
                viewModel.lockVault()
                onBackClick()
            }
        }
    }

    BackHandler(enabled = true) {
        handleBackNavigation()
    }

    val hasVaultItems = uiState.isVaultUnlocked && !uiState.isLoading && uiState.filteredItems.isNotEmpty()
    val isGridView = uiState.settings.folderView == FolderViewMode.GRID
    val listState = rememberPersistedLazyListState(
        saved = viewModel.listScrollPosition,
        hasItems = hasVaultItems && !isGridView
    )
    val gridState = rememberPersistedLazyGridState(
        saved = viewModel.gridScrollPosition,
        hasItems = hasVaultItems && isGridView
    )

    // If entered while locked, block content and present VaultGateSheet
    if (!uiState.isVaultUnlocked) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(colors.bg)
        ) {
            if (!hadUnlockedInSession && !gateDismissedWithoutUnlock) {
                VaultGateSheet(
                    visible = true,
                    vaultRepository = viewModel.vaultRepository,
                    unlockMethod = uiState.settings.vaultUnlockMethod,
                    onUnlocked = {
                        hadUnlockedInSession = true
                        viewModel.onUserInteraction()
                    },
                    onDismissRequest = {
                        gateDismissedWithoutUnlock = true
                        onLockedExit()
                    }
                )
            }
        }
        return
    }

    val isGrid = uiState.settings.folderView == FolderViewMode.GRID

    val isScrolled by remember(isGrid) {
        derivedStateOf {
            if (isGrid) {
                gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 8
            } else {
                listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 8
            }
        }
    }

    @Composable
    fun buildItemMenuActions(item: VaultItem): List<PopupMenuAction> = listOf(
        PopupMenuAction(
            label = "Select",
            onClick = { viewModel.toggleSelection(item.id) }
        ),
        PopupMenuAction(
            label = stringResource(R.string.action_open),
            onClick = { onOpenVaultItem(item) }
        ),
        PopupMenuAction(
            label = stringResource(R.string.action_open_with),
            onClick = {
                activeDialog = ActiveVaultDialog.ConfirmExternalWarning(
                    item = item,
                    mode = ExternalVaultActionMode.OPEN_WITH
                )
            }
        ),
        PopupMenuAction(
            label = stringResource(R.string.action_share),
            onClick = {
                activeDialog = ActiveVaultDialog.ConfirmExternalWarning(
                    item = item,
                    mode = ExternalVaultActionMode.SHARE
                )
            }
        ),
        PopupMenuAction(
            label = stringResource(R.string.action_rename),
            onClick = { activeDialog = ActiveVaultDialog.Rename(item) }
        ),
        PopupMenuAction(
            label = stringResource(R.string.action_move_out_of_vault),
            onClick = { activeDialog = ActiveVaultDialog.MoveOutChoice(item) }
        ),
        PopupMenuAction(
            label = stringResource(R.string.action_properties),
            onClick = { activeDialog = ActiveVaultDialog.Properties(item) }
        ),
        PopupMenuAction(
            label = stringResource(R.string.action_delete),
            isDestructive = true,
            onClick = { activeDialog = ActiveVaultDialog.ConfirmDeleteForever(item) }
        )
    )

    val subtitleCount = uiState.allItems.size
    val topSubtitle = "$subtitleCount encrypted ${if (subtitleCount == 1) "item" else "items"}"

    val listBackdrop = rememberLayerBackdrop()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        viewModel.onUserInteraction()
                    }
                }
            }
    ) {
        Column(modifier = Modifier.fillMaxSize().layerBackdrop(listBackdrop)) {
            StickyScreenTopBar(
                title = if (isSelectionMode) {
                    "${uiState.selectedIds.size} selected"
                } else {
                    stringResource(R.string.browse_private_vault)
                },
                subtitle = topSubtitle,
                heroTintColor = colors.c5Purple,
                isScrolled = isScrolled,
                isSelectionMode = isSelectionMode,
                heroKey = "private_vault",
                onBackClick = ::handleBackNavigation
            ) {
                TopBarActionIconButton(
                    icon = FilesIcons.Plus,
                    contentDescription = "Add files",
                    position = com.example.files.core.designsystem.component.TopBarActionPosition.FIRST,
                    onClick = { showAddFilesSheet = true }
                )
                TopBarActionIconButton(
                    icon = FilesIcons.LockClosed,
                    contentDescription = "Lock vault",
                    position = com.example.files.core.designsystem.component.TopBarActionPosition.MIDDLE,
                    onClick = {
                        viewModel.lockVault()
                        onLockedExit()
                    }
                )
                Box {
                    TopBarActionIconButton(
                        icon = FilesIcons.MoreVertical,
                        contentDescription = stringResource(R.string.cd_more_options),
                        position = com.example.files.core.designsystem.component.TopBarActionPosition.LAST,
                        onClick = { topMenuOpen = true }
                    )
                    FilesAnchoredPopupMenu(
                        expanded = topMenuOpen,
                        onDismissRequest = { topMenuOpen = false },
                        actions = buildList {
                            if (uiState.filteredItems.isNotEmpty()) {
                                add(
                                    PopupMenuAction(
                                        label = if (isSelectionMode) "Deselect all" else "Select all",
                                        onClick = {
                                            if (isSelectionMode) viewModel.clearSelection() else viewModel.selectAll()
                                        }
                                    )
                                )
                            }
                            add(
                                PopupMenuAction(
                                    label = stringResource(
                                        if (uiState.isSearchOpen) R.string.action_close_search else R.string.action_search
                                    ),
                                    onClick = { viewModel.toggleSearch() }
                                )
                            )
                            add(
                                PopupMenuAction(
                                    label = "Add files",
                                    onClick = { showAddFilesSheet = true }
                                )
                            )
                            add(
                                PopupMenuAction(
                                    label = "Lock vault",
                                    onClick = {
                                        viewModel.lockVault()
                                        onLockedExit()
                                    }
                                )
                            )
                            add(
                                PopupMenuAction(
                                    label = stringResource(R.string.settings_change_pin),
                                    onClick = { showChangePinSheet = true }
                                )
                            )
                            add(
                                PopupMenuAction(
                                    label = stringResource(R.string.settings_sort_by),
                                    onClick = { activeDialog = ActiveVaultDialog.SortPicker }
                                )
                            )
                            add(
                                PopupMenuAction(
                                    label = if (isGrid) "List view" else "Grid view",
                                    onClick = { viewModel.toggleViewMode() }
                                )
                            )
                            add(
                                PopupMenuAction(
                                    label = "Vault settings",
                                    onClick = { activeDialog = ActiveVaultDialog.VaultSettings }
                                )
                            )
                        }
                    )
                }
            }

            InScreenSearchBar(
                visible = uiState.isSearchOpen,
                query = uiState.inScreenQuery,
                placeholder = "Search the vault",
                isParentStuck = isScrolled,
                onQueryChange = viewModel::setSearchQuery,
                onClear = viewModel::clearSearchQuery,
                onClose = viewModel::closeSearch
            )

            BreadcrumbTrail(
                crumbs = listOf(
                    BreadcrumbCrumb(
                        label = "Home",
                        isCurrent = false,
                        onClick = ::handleBackNavigation
                    ),
                    BreadcrumbCrumb(
                        label = stringResource(R.string.browse_private_vault),
                        isCurrent = true,
                        onClick = {}
                    )
                ),
                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
            )

            when {
                uiState.isLoading -> {
                    FilesSkeletonList(
                        rowCount = 5,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                    )
                }

                uiState.allItems.isEmpty() -> {
                    FilesEmptyState(
                        icon = FilesIcons.ShieldCheck,
                        title = "Vault is empty",
                        subtitle = "Files moved here are encrypted with AES-256-GCM",
                        actionButtonText = "Add files",
                        onActionClick = { showAddFilesSheet = true }
                    )
                }

                uiState.filteredItems.isEmpty() && uiState.inScreenQuery.isNotBlank() -> {
                    FilesEmptyState(
                        icon = FilesIcons.Search,
                        title = stringResource(R.string.search_no_results),
                        subtitle = "Nothing matches “${uiState.inScreenQuery}”."
                    )
                }

                isGrid -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 164.dp),
                            state = gridState,
                            contentPadding = PaddingValues(
                                start = 18.dp,
                                end = 18.dp,
                                top = 8.dp,
                                bottom = 68.dp + androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                            ),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                        items(
                            items = uiState.filteredItems,
                            key = { it.id }
                        ) { vaultItem ->
                            val fileItem = remember(vaultItem) { vaultItem.toFileItem() }
                            val displayTitle = FileFormatters.displayName(
                                rawName = vaultItem.decryptedName,
                                isDirectory = false,
                                showExtensions = uiState.settings.showFileExtensions
                            )
                            val rowSubtitle = "${FileFormatters.formatBytes(vaultItem.sizeBytes)} · Encrypted"
                            var cardMenuOpen by remember { mutableStateOf(false) }
                            val isSelected = vaultItem.id in uiState.selectedIds

                            Box(modifier = Modifier.animateItem()) {
                                FileGridCard(
                                    item = fileItem,
                                    title = displayTitle,
                                    subtitle = rowSubtitle,
                                    isSelected = isSelected,
                                    isSelectionMode = isSelectionMode,
                                    onClick = {
                                        if (isSelectionMode) {
                                            haptics.selectionTick()
                                            viewModel.toggleSelection(vaultItem.id)
                                        } else {
                                            onOpenVaultItem(vaultItem)
                                        }
                                    },
                                    onLongClick = {
                                        if (!isSelectionMode) {
                                            haptics.longPressStart()
                                        } else {
                                            haptics.selectionTick()
                                        }
                                        viewModel.toggleSelection(vaultItem.id)
                                    }
                                )
                                FilesAnchoredPopupMenu(
                                    expanded = cardMenuOpen && !isSelectionMode,
                                    onDismissRequest = { cardMenuOpen = false },
                                    actions = buildItemMenuActions(vaultItem)
                                )
                            }
                        }

                        if (uiState.filteredItems.size < uiState.allItems.size) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = "Showing ${uiState.filteredItems.size} of ${uiState.allItems.size} items",
                                    style = FilesTypography.bodySmall,
                                    color = colors.mute,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }
                    if (uiState.settings.showScrollbar) {
                        com.example.files.core.designsystem.component.FastScrollbar(
                            state = gridState,
                            itemCount = uiState.filteredItems.size,
                            columns = 2,
                            contentPadding = PaddingValues(
                                top = 8.dp,
                                bottom = 68.dp + androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                            )
                        )
                    }
                    }
                }

                else -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(
                                start = 18.dp,
                                end = 18.dp,
                                top = 8.dp,
                                bottom = 68.dp + androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                            ),
                            modifier = Modifier.fillMaxSize()
                        ) {
                        itemsIndexed(
                            items = uiState.filteredItems,
                            key = { _, it -> it.id }
                        ) { index, vaultItem ->
                            val fileItem = remember(vaultItem) { vaultItem.toFileItem() }
                            val displayTitle = FileFormatters.displayName(
                                rawName = vaultItem.decryptedName,
                                isDirectory = false,
                                showExtensions = uiState.settings.showFileExtensions
                            )
                            val rowSubtitle = "${FileFormatters.formatBytes(vaultItem.sizeBytes)} · Encrypted"
                            val isSelected = vaultItem.id in uiState.selectedIds

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem()
                                    .folderListCardItem(
                                        index = index,
                                        totalCount = uiState.filteredItems.size,
                                        surfaceColor = if (colors.isDark) colors.track else colors.surface,
                                        borderColor = colors.line
                                    )
                            ) {
                                FileListRow(
                                    item = fileItem,
                                    title = displayTitle,
                                    subtitle = rowSubtitle,
                                    showDivider = false,
                                    isSelected = isSelected,
                                    isSelectionMode = isSelectionMode,
                                    onClick = {
                                        if (isSelectionMode) {
                                            haptics.selectionTick()
                                            viewModel.toggleSelection(vaultItem.id)
                                        } else {
                                            onOpenVaultItem(vaultItem)
                                        }
                                    },
                                    onLongClick = {
                                        if (!isSelectionMode) {
                                            haptics.longPressStart()
                                        } else {
                                            haptics.selectionTick()
                                        }
                                        viewModel.toggleSelection(vaultItem.id)
                                    },
                                    menuActions = if (isSelectionMode) emptyList() else buildItemMenuActions(vaultItem)
                                )
                            }
                        }

                        if (uiState.filteredItems.size < uiState.allItems.size) {
                            item {
                                Text(
                                    text = "Showing ${uiState.filteredItems.size} of ${uiState.allItems.size} items",
                                    style = FilesTypography.bodySmall,
                                    color = colors.mute,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 14.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }
                    if (uiState.settings.showScrollbar) {
                        com.example.files.core.designsystem.component.FastScrollbar(
                            state = listState,
                            itemCount = uiState.filteredItems.size,
                            contentPadding = PaddingValues(
                                top = 8.dp,
                                bottom = 68.dp + androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                            )
                        )
                    }
                    }
                }
            }
        }

        // Floating Liquid-Glass Selection Action Bar
        val setSelectionBarVisible = com.example.files.core.designsystem.LocalSetSelectionBarVisible.current
        DisposableEffect(isSelectionMode) {
            setSelectionBarVisible(isSelectionMode)
            onDispose { setSelectionBarVisible(false) }
        }
        val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        val isMiniPlayerVisible = LocalMiniPlayerVisible.current
        val selectionBarBottomPadding by androidx.compose.animation.core.animateDpAsState(
            targetValue = when {
                isLandscape -> 16.dp
                isMiniPlayerVisible -> 158.dp
                else -> 82.dp
            },
            label = "vaultSelectionBarBottomPadding"
        )
        AnimatedVisibility(
            visible = isSelectionMode,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = spring(0.85f, Spring.StiffnessMediumLow)
            ) + fadeIn(tween(200)),
            exit = slideOutVertically(
                targetOffsetY = { it },
                animationSpec = spring(0.85f, Spring.StiffnessMediumLow)
            ) + fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            val isDark = colors.isDark
            val outlineBrush = Brush.linearGradient(
                colors = if (isDark) {
                    listOf(Color.White.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.20f))
                } else {
                    listOf(Color.White.copy(alpha = 0.90f), Color.Black.copy(alpha = 0.16f))
                }
            )
            val allSelected = uiState.filteredItems.isNotEmpty() &&
                uiState.filteredItems.all { it.id in uiState.selectedIds }
            val moreSelectionActions = buildList {
                add(
                    PopupMenuAction(
                        label = if (allSelected) "Deselect all" else "Select all"
                    ) {
                        if (allSelected) viewModel.clearSelection() else viewModel.selectAll()
                    }
                )
                add(
                    PopupMenuAction("Move to folder…") {
                        activeDialog = ActiveVaultDialog.MoveOutFolderPickerMultiple(selectedItems)
                    }
                )
                if (selectedItems.size == 1) {
                    val single = selectedItems.first()
                    add(
                        PopupMenuAction(stringResource(R.string.action_rename)) {
                            activeDialog = ActiveVaultDialog.Rename(single)
                        }
                    )
                    add(
                        PopupMenuAction(stringResource(R.string.action_properties)) {
                            activeDialog = ActiveVaultDialog.Properties(single)
                        }
                    )
                }
            }

            com.example.files.core.designsystem.component.FilesFloatingSelectionToolbar(
                onDelete = {
                    activeDialog = ActiveVaultDialog.ConfirmDeleteMultiple(selectedItems)
                }
            ) {
                VaultSelectionBarAction(
                    icon = FilesIcons.Share,
                    label = stringResource(R.string.action_share),
                    tint = colors.ink,
                    position = com.example.files.core.designsystem.component.TopBarActionPosition.FIRST,
                    onClick = {
                        activeDialog = ActiveVaultDialog.ConfirmExternalShareMultiple(selectedItems)
                    }
                )
                VaultSelectionBarAction(
                    icon = FilesIcons.RestoreFromTrash,
                    label = "Restore",
                    tint = colors.ink,
                    position = com.example.files.core.designsystem.component.TopBarActionPosition.MIDDLE,
                    onClick = {
                        activeDialog = ActiveVaultDialog.RestoreMultiple(selectedItems)
                    }
                )
                Box(modifier = Modifier.wrapContentWidth()) {
                    VaultSelectionBarAction(
                        icon = FilesIcons.MoreVertical,
                        label = "More",
                        tint = colors.ink,
                        position = com.example.files.core.designsystem.component.TopBarActionPosition.LAST,
                        onClick = { moreSelectionMenuExpanded = true }
                    )
                    FilesAnchoredPopupMenu(
                        expanded = moreSelectionMenuExpanded,
                        onDismissRequest = { moreSelectionMenuExpanded = false },
                        actions = moreSelectionActions
                    )
                }
            }
        }

        if (onShowToast == null) {
            FilesToastHost(
                state = fallbackToastState,
                hasExtraBottomBar = isSelectionMode
            )
        }
    }

    // Add files multi-select browser sheet
    AddFilesToVaultSheet(
        visible = showAddFilesSheet,
        storageRepository = viewModel.storageRepository,
        settings = uiState.settings,
        onDismissRequest = { showAddFilesSheet = false },
        onImportSelected = { selectedFiles ->
            showAddFilesSheet = false
            viewModel.importFiles(selectedFiles)
        }
    )

    // 3-step Change PIN sheet
    ChangePinSheet(
        visible = showChangePinSheet,
        vaultRepository = viewModel.vaultRepository,
        onDismissRequest = { showChangePinSheet = false },
        onSuccess = {
            showChangePinSheet = false
        },
        onMessage = ::emitToast
    )

    // Contextual item & screen dialogs
    FilesBottomSheet(
        visible = activeDialog != null,
        onDismissRequest = { activeDialog = null }
    ) {
        when (val dlg = activeDialog) {
            ActiveVaultDialog.SortPicker -> {
                FilesPickerSheetContent(
                    title = stringResource(R.string.settings_sort_by),
                    options = SortField.entries.map { it.label },
                    selectedOption = uiState.settings.sortBy.label,
                    onSelect = { chosen ->
                        activeDialog = null
                        viewModel.setSortBy(SortField.fromLabel(chosen))
                    }
                )
            }

            ActiveVaultDialog.VaultSettings -> {
                VaultSettingsSheetContent(
                    settings = uiState.settings,
                    onSelectUnlockMethod = { viewModel.setVaultUnlockMethod(it) },
                    onSelectAutoLock = { viewModel.setVaultAutoLock(it) },
                    onOpenChangePin = {
                        activeDialog = null
                        showChangePinSheet = true
                    },
                    onClose = { activeDialog = null }
                )
            }

            is ActiveVaultDialog.Rename -> {
                VaultRenameSheetContent(
                    initialName = dlg.item.decryptedName,
                    onConfirm = { newName ->
                        val target = dlg.item
                        activeDialog = null
                        viewModel.renameItem(target, newName)
                    },
                    onCancel = { activeDialog = null }
                )
            }

            is ActiveVaultDialog.MoveOutChoice -> {
                val origParent = remember(dlg.item.originalPath) {
                    File(dlg.item.originalPath).parent?.takeIf { it.isNotBlank() }
                        ?: Environment.getExternalStorageDirectory().absolutePath
                }
                val rootPath = remember { Environment.getExternalStorageDirectory().absolutePath }
                val readableOrig = remember(origParent, rootPath) {
                    if (origParent == rootPath) {
                        "Internal storage"
                    } else if (origParent.startsWith("$rootPath/")) {
                        "Internal storage/${origParent.removePrefix("$rootPath/")}"
                    } else {
                        origParent
                    }
                }
                Text(
                    text = stringResource(R.string.action_move_out_of_vault),
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "“${dlg.item.decryptedName}” will be decrypted and moved back to regular storage.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(10.dp))
                KeyValueRow(
                    label = "Original folder",
                    value = readableOrig
                )
                Spacer(Modifier.height(12.dp))
                FilesPillButton(
                    text = "Restore to original folder",
                    style = PillButtonStyle.ACCENT,
                    onClick = {
                        val target = dlg.item
                        activeDialog = null
                        viewModel.exportItem(target, destDir = null)
                    }
                )
                Spacer(Modifier.height(8.dp))
                FilesPillButton(
                    text = "Choose another folder…",
                    style = PillButtonStyle.GHOST,
                    onClick = {
                        activeDialog = ActiveVaultDialog.MoveOutFolderPicker(dlg.item)
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissDialog = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { activeDialog = null }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissDialog
                )
            }

            is ActiveVaultDialog.MoveOutFolderPicker -> {
                VaultFolderDestinationSheetContent(
                    title = "Move out to folder",
                    initialPath = File(dlg.item.originalPath).parent
                        ?: Environment.getExternalStorageDirectory().absolutePath,
                    onChosen = { chosenPath ->
                        val target = dlg.item
                        activeDialog = null
                        viewModel.exportItem(target, destDir = chosenPath)
                    },
                    onCancel = { activeDialog = null }
                )
            }

            is ActiveVaultDialog.ConfirmDeleteForever -> {
                val displayName = FileFormatters.displayName(
                    rawName = dlg.item.decryptedName,
                    isDirectory = false,
                    showExtensions = uiState.settings.showFileExtensions
                )
                Text(
                    text = "Delete permanently?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "“$displayName” (${FileFormatters.formatBytes(dlg.item.sizeBytes)}) will be deleted forever. This can’t be undone.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = stringResource(R.string.action_delete_forever),
                    style = PillButtonStyle.DANGER,
                    onClick = {
                        haptics.confirmDestructive()
                        val target = dlg.item
                        activeDialog = null
                        viewModel.deleteItemForever(target)
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissDialog = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { activeDialog = null }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissDialog
                )
            }

            is ActiveVaultDialog.Properties -> {
                VaultPropertiesSheetContent(
                    item = dlg.item,
                    onClose = { activeDialog = null }
                )
            }

            is ActiveVaultDialog.ConfirmExternalWarning -> {
                val isShare = dlg.mode == ExternalVaultActionMode.SHARE
                Text(
                    text = if (isShare) "Share decrypted copy?" else "Open outside Files?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Opening or sharing “${dlg.item.decryptedName}” outside Files temporarily writes a decrypted copy so the external app can read it. External apps may keep their own copy.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = if (isShare) "Decrypt & share" else "Decrypt & open with…",
                    style = PillButtonStyle.DANGER,
                    onClick = {
                        val target = dlg.item
                        val actionMode = dlg.mode
                        activeDialog = null
                        viewModel.prepareExternalFile(target, actionMode)
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissDialog = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { activeDialog = null }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissDialog
                )
            }

            is ActiveVaultDialog.RestoreMultiple -> {
                val count = dlg.items.size
                val totalBytes = remember(dlg.items) { dlg.items.sumOf { it.sizeBytes } }
                val countText = pluralStringResource(R.plurals.count_items, count, count)
                Text(
                    text = "Restore $countText?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "$countText (${FileFormatters.formatBytes(totalBytes)}) will be decrypted and moved back to their original folders.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = "Restore to original folders",
                    style = PillButtonStyle.ACCENT,
                    onClick = {
                        val targets = dlg.items
                        activeDialog = null
                        viewModel.exportItems(targets, destDir = null)
                    }
                )
                Spacer(Modifier.height(8.dp))
                FilesPillButton(
                    text = "Choose another folder…",
                    style = PillButtonStyle.GHOST,
                    onClick = {
                        activeDialog = ActiveVaultDialog.MoveOutFolderPickerMultiple(dlg.items)
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissDialog = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { activeDialog = null }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissDialog
                )
            }

            is ActiveVaultDialog.MoveOutFolderPickerMultiple -> {
                VaultFolderDestinationSheetContent(
                    title = "Move ${dlg.items.size} items to folder",
                    initialPath = Environment.getExternalStorageDirectory().absolutePath,
                    onChosen = { chosenPath ->
                        val targets = dlg.items
                        activeDialog = null
                        viewModel.exportItems(targets, destDir = chosenPath)
                    },
                    onCancel = { activeDialog = null }
                )
            }

            is ActiveVaultDialog.ConfirmDeleteMultiple -> {
                val count = dlg.items.size
                val totalBytes = remember(dlg.items) { dlg.items.sumOf { it.sizeBytes } }
                val countText = pluralStringResource(R.plurals.count_items, count, count)
                Text(
                    text = "Delete forever?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "$countText (${FileFormatters.formatBytes(totalBytes)}) will be deleted forever. This can’t be undone.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = stringResource(R.string.action_delete_forever),
                    style = PillButtonStyle.DANGER,
                    onClick = {
                        haptics.confirmDestructive()
                        val targets = dlg.items
                        activeDialog = null
                        viewModel.deleteItemsForever(targets)
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissDialog = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { activeDialog = null }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissDialog
                )
            }

            is ActiveVaultDialog.ConfirmExternalShareMultiple -> {
                val count = dlg.items.size
                val countText = pluralStringResource(R.plurals.count_items, count, count)
                Text(
                    text = "Share decrypted copies?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Sharing $countText outside Files temporarily writes decrypted copies so the external app can read them. External apps may keep their own copies.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = "Decrypt & share",
                    style = PillButtonStyle.DANGER,
                    onClick = {
                        val targets = dlg.items
                        activeDialog = null
                        viewModel.prepareExternalShareMultiple(targets)
                    }
                )
                Spacer(Modifier.height(8.dp))
                val dismissDialog = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { activeDialog = null }
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = dismissDialog
                )
            }

            null -> Unit
        }
    }
}

@Composable
private fun VaultSelectionBarAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    isDestructive: Boolean = false,
    position: com.example.files.core.designsystem.component.TopBarActionPosition = com.example.files.core.designsystem.component.TopBarActionPosition.SINGLE
) {
    com.example.files.core.designsystem.component.FilesFloatingSelectionAction(
        icon = icon,
        label = label,
        tint = tint,
        isDestructive = isDestructive,
        position = position,
        onClick = onClick
    )
}

private fun launchEphemeralOpenWithChooser(
    context: Context,
    file: File,
    item: VaultItem,
    onError: (String) -> Unit
) {
    val uri = runCatching {
        FileProvider.getUriForFile(context, BuildConfig.FILE_PROVIDER_AUTHORITY, file)
    }.getOrElse {
        onError("Could not prepare encrypted file for external app")
        return
    }
    val resolvedMime = item.mimeType.ifBlank {
        FileCategoryClassifier.mimeTypeForName(item.decryptedName)
    }
    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, resolvedMime)
        clipData = ClipData.newRawUri(item.decryptedName, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        val chooser = Intent.createChooser(viewIntent, "Open ${item.decryptedName}")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }.onFailure {
        onError("No app installed to open this file type")
    }
}

@Composable
private fun VaultImportProgressCard(
    progress: VaultImportProgress,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .m3Card(shape = FilesShapes.LocationCard, elevation = 2.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Encrypting with AES-256-GCM…",
                style = FilesTypography.labelLarge,
                color = colors.ink
            )
            Text(
                text = "${progress.processed} / ${progress.total}",
                style = FilesTypography.labelMedium,
                color = colors.accent
            )
        }
        Spacer(Modifier.height(8.dp))
        com.example.files.core.designsystem.component.FilesWavyLinearProgressIndicator(
            progress = progress.fraction,
            color = colors.accent,
            trackColor = colors.track,
            strokeWidth = 5.dp,
            waveAmplitude = 2.dp,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * Multi-select file browser bottom sheet matching `openVaultAdd()` / `drawVaultAdd()` in `files-home.html`
 * and Prompt Section 1.8: browses device folders starting at `Environment.getExternalStorageDirectory()`,
 * navigates folders, checks multiple files with [CircularCheckbox], and imports them into the vault.
 */
@Composable
fun AddFilesToVaultSheet(
    visible: Boolean,
    storageRepository: StorageRepository,
    settings: AppSettings,
    onDismissRequest: () -> Unit,
    onImportSelected: (List<FileItem>) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val haptics = rememberHaptics()
    val defaultRoot = remember { Environment.getExternalStorageDirectory().absolutePath }

    var activeRoot by remember { mutableStateOf(defaultRoot) }
    var currentDir by remember { mutableStateOf(defaultRoot) }
    val selectedFiles = remember { mutableStateMapOf<String, FileItem>() }

    val volumes by storageRepository.observeVolumes()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val browsableVolumes = remember(volumes, defaultRoot) {
        volumes.filter { it.isMounted && !it.rootPath.isNullOrBlank() }
    }

    var dirItems by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var isLoadingDir by remember { mutableStateOf(true) }
    var dirError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(visible) {
        if (visible) {
            activeRoot = defaultRoot
            currentDir = defaultRoot
            selectedFiles.clear()
        } else {
            selectedFiles.clear()
        }
    }

    LaunchedEffect(visible, currentDir, settings.showHiddenFiles, settings.sortBy) {
        if (!visible) return@LaunchedEffect
        isLoadingDir = true
        dirError = null
        storageRepository.observeDirectory(currentDir).collectLatest { res ->
            isLoadingDir = false
            when (res) {
                is AppResult.Success -> {
                    dirItems = FileItemSorter.sortAndFilter(
                        items = res.data.filter { !it.isVaultItem && it.name != ".files_trash" },
                        sortBy = settings.sortBy,
                        foldersFirst = true,
                        showHidden = settings.showHiddenFiles,
                        showExtensions = settings.showFileExtensions
                    )
                    dirError = null
                }
                is AppResult.Error -> {
                    dirItems = emptyList()
                    dirError = res.message
                }
            }
        }
    }

    FilesBottomSheet(
        visible = visible,
        onDismissRequest = onDismissRequest,
        scrollable = false,
        modifier = modifier
    ) {
        Text(
            text = "Add to vault",
            style = FilesTypography.titleLarge,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Selected files are encrypted with AES-256-GCM and moved into your private vault.",
            style = FilesTypography.bodyMedium,
            color = colors.mute,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(10.dp))

        if (browsableVolumes.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                browsableVolumes.forEach { vol ->
                    val volPath = vol.rootPath ?: return@forEach
                    FilesFilterChip(
                        label = vol.name,
                        selected = activeRoot == volPath,
                        showBorder = false,
                        height = 36.dp,
                        onClick = {
                            activeRoot = volPath
                            currentDir = volPath
                        }
                    )
                }
            }
        }

        // Folder navigation header
        val canStepUp = currentDir != activeRoot && File(currentDir).parent != null
        val rootDisplayLabel = browsableVolumes.firstOrNull { it.rootPath == activeRoot }?.name
            ?: stringResource(R.string.browse_internal_storage)
        val pathBadgeText = if (currentDir == activeRoot) {
            rootDisplayLabel
        } else {
            "$rootDisplayLabel/${currentDir.removePrefix("$activeRoot/")}"
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canStepUp) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(FilesShapes.Pill)
                        .background(colors.track)
                        .clickable(role = Role.Button) {
                            val parent = File(currentDir).parent ?: activeRoot
                            currentDir = if (parent.startsWith(activeRoot)) parent else activeRoot
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = FilesIcons.ChevronLeft,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = colors.ink,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = pathBadgeText,
                style = FilesTypography.labelLarge,
                color = colors.mute,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (selectedFiles.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${selectedFiles.size} selected",
                    style = FilesTypography.labelMedium,
                    color = colors.accent
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        when {
            isLoadingDir -> {
                FilesSkeletonList(
                    rowCount = 4,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }

            dirError != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = dirError ?: "Unable to read folder",
                        style = FilesTypography.bodyMedium,
                        color = colors.danger
                    )
                }
            }

            dirItems.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.folder_empty_title),
                        style = FilesTypography.bodyMedium,
                        color = colors.mute
                    )
                }
            }

            else -> {
                val pickerListState = rememberLazyListState()
                LazyColumn(
                    state = pickerListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 320.dp)
                        .absorbSheetInnerOverscroll(
                            canScrollBackward = { pickerListState.canScrollBackward },
                            canScrollForward = { pickerListState.canScrollForward }
                        )
                ) {
                    items(dirItems, key = { it.path }) { item ->
                        val isChecked = selectedFiles.containsKey(item.path)
                        val dispName = FileFormatters.displayName(
                            rawName = item.name,
                            isDirectory = item.isDirectory,
                            showExtensions = settings.showFileExtensions
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = if (item.isDirectory) Role.Button else Role.Checkbox) {
                                    if (item.isDirectory) {
                                        currentDir = item.path
                                    } else {
                                        haptics.selectionTick()
                                        if (isChecked) {
                                            selectedFiles.remove(item.path)
                                        } else {
                                            selectedFiles[item.path] = item
                                        }
                                    }
                                }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(colors.line)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 58.dp)
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (!item.isDirectory) {
                                    CircularCheckbox(checked = isChecked)
                                    Spacer(Modifier.width(12.dp))
                                }

                                FileTypeIconOrThumbnail(
                                    item = item,
                                    width = 36.dp,
                                    height = 36.dp,
                                    cornerRadiusShape = FilesShapes.SmallIconTile
                                )

                                Spacer(Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = dispName,
                                        style = FilesTypography.bodyLarge,
                                        color = colors.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = if (item.isDirectory) {
                                        val cnt = item.childCount
                                        if (cnt != null) {
                                            pluralStringResource(R.plurals.count_items, cnt, cnt)
                                        } else {
                                            "Folder"
                                        }
                                    } else {
                                        FileFormatters.formatBytes(item.sizeBytes)
                                    }
                                    Text(
                                        text = sub,
                                        style = FilesTypography.bodySmall,
                                        color = colors.mute,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (item.isDirectory) {
                                    Icon(
                                        imageVector = FilesIcons.ChevronRight,
                                        contentDescription = null,
                                        tint = colors.mute,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        val selectedCount = selectedFiles.size
        val primaryButtonText = if (selectedCount == 0) {
            "Select files"
        } else {
            val pluralFiles = pluralStringResource(R.plurals.count_files, selectedCount, selectedCount)
            "Move $pluralFiles to vault"
        }

        FilesPillButton(
            text = primaryButtonText,
            enabled = selectedCount > 0,
            style = PillButtonStyle.ACCENT,
            onClick = {
                val chosen = selectedFiles.values.toList()
                onImportSelected(chosen)
            }
        )
        Spacer(Modifier.height(8.dp))
        FilesPillButton(
            text = stringResource(R.string.action_cancel),
            style = PillButtonStyle.GHOST,
            onClick = onDismissRequest
        )
    }
}

@Composable
private fun VaultRenameSheetContent(
    initialName: String,
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit
) {
    val colors = FilesTheme.colors
    val focusRequester = remember { FocusRequester() }
    var textValue by remember(initialName) {
        mutableStateOf(stemSelectedTextFieldValue(initialName, isDirectory = false))
    }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(120L)
        runCatching { focusRequester.requestFocus() }
    }

    val trimmed = textValue.text.trim()
    val valid = trimmed.isNotEmpty() && !trimmed.contains('/') && !trimmed.contains('\\')

    Text(
        text = stringResource(R.string.action_rename),
        style = FilesTypography.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(10.dp))
    FilesPromptField(
        value = textValue,
        onValueChange = { textValue = it },
        placeholder = "File name",
        focusRequester = focusRequester,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(
            onDone = { if (valid) onConfirm(trimmed) }
        )
    )
    Spacer(Modifier.height(12.dp))
    FilesPillButton(
        text = stringResource(R.string.action_rename),
        enabled = valid,
        style = PillButtonStyle.ACCENT,
        onClick = { if (valid) onConfirm(trimmed) }
    )
    Spacer(Modifier.height(8.dp))
    FilesPillButton(
        text = stringResource(R.string.action_cancel),
        style = PillButtonStyle.GHOST,
        onClick = onCancel
    )
}

@Composable
private fun VaultFolderDestinationSheetContent(
    title: String,
    initialPath: String,
    onChosen: (String) -> Unit,
    onCancel: () -> Unit
) {
    val colors = FilesTheme.colors
    val rootDir = remember { Environment.getExternalStorageDirectory().absolutePath }
    var currentDir by remember(initialPath) {
        val candidate = File(initialPath)
        mutableStateOf(if (candidate.exists() && candidate.isDirectory) candidate.absolutePath else rootDir)
    }
    var subFolders by remember { mutableStateOf<List<File>>(emptyList()) }

    LaunchedEffect(currentDir) {
        subFolders = withContext(Dispatchers.IO) {
            File(currentDir).listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith(".") && it.name != ".files_trash" }
                ?.sortedBy { it.name.lowercase() }
                ?: emptyList()
        }
    }

    Text(
        text = title,
        style = FilesTypography.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(6.dp))

    val displayCurrent = if (currentDir == rootDir) {
        stringResource(R.string.browse_internal_storage)
    } else {
        currentDir.removePrefix("$rootDir/")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (currentDir != rootDir && File(currentDir).parent != null) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(FilesShapes.Pill)
                    .background(colors.track)
                    .clickable(role = Role.Button) {
                        val parent = File(currentDir).parent ?: rootDir
                        currentDir = if (parent.startsWith(rootDir)) parent else rootDir
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = FilesIcons.ChevronLeft,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = colors.ink,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = displayCurrent,
            style = FilesTypography.labelLarge,
            color = colors.mute,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }

    val vaultPickerListState = rememberLazyListState()
    val maxListHeight = (LocalConfiguration.current.screenHeightDp * 0.45f).dp.coerceIn(180.dp, 420.dp)
    LazyColumn(
        state = vaultPickerListState,
        overscrollEffect = null,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp, max = maxListHeight)
            .absorbSheetInnerOverscroll(
                canScrollBackward = { vaultPickerListState.canScrollBackward },
                canScrollForward = { vaultPickerListState.canScrollForward }
            )
    ) {
        items(subFolders, key = { it.absolutePath }) { folder ->
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colors.line)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { currentDir = folder.absolutePath }
                        .heightIn(min = 76.dp)
                        .padding(horizontal = 6.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(FilesShapes.SmallIconTile)
                            .background(colors.folderColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = FilesIcons.Folder,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    Text(
                        text = folder.name,
                        style = FilesTypography.bodyLarge,
                        color = colors.ink,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = FilesIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.mute,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    val folderDisplayName = if (currentDir == rootDir) "Internal storage" else File(currentDir).name
    FilesPillButton(
        text = "Move to “$folderDisplayName”",
        style = PillButtonStyle.ACCENT,
        onClick = { onChosen(currentDir) }
    )
    Spacer(Modifier.height(8.dp))
    FilesPillButton(
        text = stringResource(R.string.action_cancel),
        style = PillButtonStyle.GHOST,
        onClick = onCancel
    )
}

@Composable
private fun VaultPropertiesSheetContent(
    item: VaultItem,
    onClose: () -> Unit
) {
    val colors = FilesTheme.colors
    val ext = FileCategoryClassifier.extensionOf(item.decryptedName).uppercase()
    val typeValue = if (ext.isNotEmpty()) {
        "$ext · ${item.category.displayName}"
    } else {
        item.category.displayName
    }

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
            .heightIn(max = 400.dp)
            .verticalScroll(rememberScrollState())
    ) {
        GroupedPropertyRows(
            rows = listOf(
                GroupedPropertyRow(label = "Name", value = item.decryptedName),
                GroupedPropertyRow(label = "Type", value = typeValue),
                GroupedPropertyRow(
                    label = "Size",
                    value = "${FileFormatters.formatBytes(item.sizeBytes)} (${item.sizeBytes} B)"
                ),
                GroupedPropertyRow(label = "Location", value = "Private vault"),
                GroupedPropertyRow(
                    label = "Original location",
                    value = item.originalPath.ifBlank { "Internal storage" }
                ),
                GroupedPropertyRow(label = "Added", value = FileFormatters.formatFullDateTime(item.addedAtMs)),
                GroupedPropertyRow(label = "Encryption", value = "AES-256-GCM · Encrypted")
            )
        )
    }

    Spacer(Modifier.height(10.dp))
    val dismissSheet = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: onClose
    FilesPillButton(
        text = stringResource(R.string.action_close),
        style = PillButtonStyle.GHOST,
        onClick = dismissSheet
    )
}

@Composable
private fun VaultSettingsSheetContent(
    settings: AppSettings,
    onSelectUnlockMethod: (VaultUnlockMethod) -> Unit,
    onSelectAutoLock: (VaultAutoLock) -> Unit,
    onOpenChangePin: () -> Unit,
    onClose: () -> Unit
) {
    val colors = FilesTheme.colors

    Text(
        text = "Vault settings",
        style = FilesTypography.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(12.dp))

    Text(
        text = stringResource(R.string.settings_vault_method),
        style = FilesTypography.labelLarge,
        color = colors.mute,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
    FilesSegmentedControl(
        options = VaultUnlockMethod.entries.map { it.label },
        selectedIndex = VaultUnlockMethod.entries.indexOf(settings.vaultUnlockMethod).coerceAtLeast(0),
        onSelectIndex = { idx -> onSelectUnlockMethod(VaultUnlockMethod.entries[idx]) }
    )

    Spacer(Modifier.height(14.dp))

    Text(
        text = stringResource(R.string.settings_vault_autolock),
        style = FilesTypography.labelLarge,
        color = colors.mute,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
    FilesSegmentedControl(
        options = VaultAutoLock.entries.map { it.label },
        selectedIndex = VaultAutoLock.entries.indexOf(settings.vaultAutoLock).coerceAtLeast(0),
        onSelectIndex = { idx -> onSelectAutoLock(VaultAutoLock.entries[idx]) }
    )

    Spacer(Modifier.height(16.dp))
    FilesPillButton(
        text = stringResource(R.string.settings_change_pin),
        style = PillButtonStyle.ACCENT,
        onClick = onOpenChangePin
    )
    Spacer(Modifier.height(8.dp))
    FilesPillButton(
        text = stringResource(R.string.action_done),
        style = PillButtonStyle.GHOST,
        onClick = onClose
    )
}
