package com.example.files.feature.root

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.m3ListCardItem
import com.example.files.core.designsystem.pressScale
import com.example.files.core.designsystem.rememberHaptics
import com.example.files.core.designsystem.component.BreadcrumbCrumb
import com.example.files.core.designsystem.component.BreadcrumbTrail
import com.example.files.core.designsystem.component.FileGridCard
import com.example.files.core.designsystem.component.FileListRow
import com.example.files.core.designsystem.component.FilesAnchoredPopupMenu
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.FilesEmptyState
import com.example.files.core.designsystem.component.FastScrollbar
import com.example.files.core.designsystem.component.FilesPickerSheetContent
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.FilesPromptField
import com.example.files.core.designsystem.component.FilesSkeletonList
import com.example.files.core.designsystem.component.InScreenSearchBar
import com.example.files.core.designsystem.component.KeyValueRow
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.core.designsystem.component.PillButtonStyle
import com.example.files.core.designsystem.component.PopupMenuAction
import com.example.files.core.designsystem.component.StickyScreenTopBar
import com.example.files.core.designsystem.component.TopBarActionIconButton
import com.example.files.core.designsystem.component.rememberPersistedLazyGridState
import com.example.files.core.designsystem.component.rememberPersistedLazyListState
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.FolderViewMode
import com.example.files.domain.model.SortField
import com.example.files.feature.fileops.FileActionCallbacks
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RootExplorerScreen(
    viewModel: RootExplorerViewModel,
    fileActionCallbacks: FileActionCallbacks,
    onBackClick: () -> Unit,
    onNavigateHome: () -> Unit = {},
    clipboardCount: Int = 0,
    onPasteHere: () -> Unit = fileActionCallbacks::onPasteHere,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    RootExplorerScreen(
        uiState = uiState,
        fileActionCallbacks = fileActionCallbacks,
        onBackClick = onBackClick,
        onNavigateHome = onNavigateHome,
        clipboardCount = clipboardCount,
        onPasteHere = onPasteHere,
        onNavigateDirectory = viewModel::loadDirectory,
        onNavigateUp = viewModel::navigateUp,
        onRefresh = viewModel::refresh,
        onToggleMountRw = viewModel::toggleMountRw,
        onToggleSearch = viewModel::toggleSearch,
        onCloseSearch = viewModel::closeSearch,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onRenameItem = viewModel::renameItem,
        onDeleteItem = viewModel::deleteItem,
        onDeleteItems = viewModel::deleteItems,
        onEnterSelection = viewModel::enterSelection,
        onToggleSelection = viewModel::toggleSelection,
        onSelectAllToggle = viewModel::selectAll,
        onClearSelection = viewModel::clearSelection,
        onCreateFolder = viewModel::createFolder,
        onCreateFile = viewModel::createFile,
        onInspectItem = viewModel::inspectItem,
        onDismissInspect = viewModel::dismissInspect,
        onSetSortBy = viewModel::setSortBy,
        onSetFolderView = viewModel::setFolderView,
        onRequestRootAccess = viewModel::requestRootAccess,
        listScrollPositionFor = viewModel::listScrollPositionFor,
        gridScrollPositionFor = viewModel::gridScrollPositionFor,
        modifier = modifier
    )
}

@Composable
fun RootExplorerScreen(
    uiState: RootExplorerUiState,
    fileActionCallbacks: FileActionCallbacks,
    onBackClick: () -> Unit,
    onNavigateHome: () -> Unit = {},
    clipboardCount: Int = 0,
    onPasteHere: () -> Unit = fileActionCallbacks::onPasteHere,
    onNavigateDirectory: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onRefresh: () -> Unit,
    onToggleMountRw: () -> Unit,
    onToggleSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRenameItem: (FileItem, String) -> Unit,
    onDeleteItem: (FileItem) -> Unit,
    onDeleteItems: (List<FileItem>) -> Unit = { items -> items.firstOrNull()?.let(onDeleteItem) },
    onEnterSelection: (FileItem) -> Unit = {},
    onToggleSelection: (FileItem) -> Unit = {},
    onSelectAllToggle: () -> Unit = {},
    onClearSelection: () -> Unit = {},
    onCreateFolder: (String) -> Unit = {},
    onCreateFile: (String) -> Unit = {},
    onInspectItem: (FileItem) -> Unit,
    onDismissInspect: () -> Unit,
    onSetSortBy: (SortField) -> Unit,
    onSetFolderView: (FolderViewMode) -> Unit,
    onRequestRootAccess: () -> Unit = {},
    listScrollPositionFor: (String) -> PersistedScrollPosition = { PersistedScrollPosition() },
    gridScrollPositionFor: (String) -> PersistedScrollPosition = { PersistedScrollPosition() },
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val openSettings = com.example.files.core.designsystem.LocalOpenSettings.current
    val haptics = rememberHaptics()
    val isRoot = uiState.currentPath == "/" || uiState.currentPath.isEmpty()
    val isSelectionMode = uiState.selectedItems.isNotEmpty()
    val allSelected = uiState.filteredItems.isNotEmpty() &&
        uiState.selectedPaths.size == uiState.filteredItems.size

    BackHandler {
        when {
            isSelectionMode -> onClearSelection()
            uiState.isSearchOpen -> onCloseSearch()
            !isRoot -> onNavigateUp()
            else -> onBackClick()
        }
    }

    var sortSheetOpen by remember { mutableStateOf(false) }
    var screenMenuOpen by remember { mutableStateOf(false) }
    var itemToRename by remember { mutableStateOf<FileItem?>(null) }
    var itemsToDelete by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var renameInput by remember { mutableStateOf(TextFieldValue("")) }
    var createMode by remember { mutableStateOf<Boolean?>(null) } // true = folder, false = file
    var createInput by remember { mutableStateOf(TextFieldValue("")) }
    var createPillExpanded by remember(uiState.currentPath) { mutableStateOf(false) }
    val setCreatePillExpanded = com.example.files.core.designsystem.LocalSetCreatePillExpanded.current
    val isMusicPillExpanded = com.example.files.core.designsystem.LocalMusicPillExpanded.current
    DisposableEffect(createPillExpanded) {
        setCreatePillExpanded(createPillExpanded)
        onDispose { setCreatePillExpanded(false) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
    ) {
        val isWritable = uiState.isCurrentPathWritable || uiState.isSystemMountedRw
        StickyScreenTopBar(
            title = if (isSelectionMode) {
                "${uiState.selectedItems.size} selected"
            } else if (isRoot) {
                "Root directory"
            } else {
                uiState.currentPath.substringAfterLast('/')
            },
            subtitle = if (isSelectionMode) null else "${uiState.filteredItems.size} items · ${if (isWritable) "Read-Write" else "Read-Only"}",
            heroTintColor = colors.rootSlate,
            isScrolled = false,
            isSelectionMode = isSelectionMode,
            onBackClick = {
                when {
                    isSelectionMode -> onClearSelection()
                    uiState.isSearchOpen -> onCloseSearch()
                    !isRoot -> onNavigateUp()
                    else -> onBackClick()
                }
            },
            actionsContent = {
                TopBarActionIconButton(
                    icon = FilesIcons.Sort,
                    contentDescription = stringResource(R.string.cd_sort),
                    position = com.example.files.core.designsystem.component.TopBarActionPosition.FIRST,
                    onClick = { sortSheetOpen = true }
                )

                TopBarActionIconButton(
                    icon = if (uiState.settings.folderView == FolderViewMode.GRID) FilesIcons.ListRows else FilesIcons.Grid,
                    contentDescription = "Toggle view",
                    position = com.example.files.core.designsystem.component.TopBarActionPosition.MIDDLE,
                    onClick = {
                        val next = if (uiState.settings.folderView == FolderViewMode.GRID) FolderViewMode.LIST else FolderViewMode.GRID
                        onSetFolderView(next)
                    }
                )

                Box {
                    TopBarActionIconButton(
                        icon = FilesIcons.MoreVertical,
                        contentDescription = "Menu",
                        position = com.example.files.core.designsystem.component.TopBarActionPosition.LAST,
                        onClick = { screenMenuOpen = true }
                    )
                    FilesAnchoredPopupMenu(
                        expanded = screenMenuOpen,
                        onDismissRequest = { screenMenuOpen = false },
                        actions = buildList {
                            add(
                                PopupMenuAction(
                                    label = if (uiState.isSearchOpen) "Close search" else "Search",
                                    onClick = {
                                        screenMenuOpen = false
                                        onToggleSearch()
                                    }
                                )
                            )
                            if (uiState.filteredItems.isNotEmpty() || isSelectionMode) {
                                add(
                                    PopupMenuAction(
                                        label = if (allSelected) {
                                            stringResource(R.string.action_deselect_all)
                                        } else {
                                            stringResource(R.string.action_select_all)
                                        },
                                        onClick = {
                                            screenMenuOpen = false
                                            onSelectAllToggle()
                                        }
                                    )
                                )
                            }
                            if (clipboardCount > 0) {
                                add(
                                    PopupMenuAction(
                                        label = "Paste ($clipboardCount)",
                                        onClick = {
                                            screenMenuOpen = false
                                            onPasteHere()
                                        }
                                    )
                                )
                            }
                            if (uiState.isRootGranted) {
                                add(
                                    PopupMenuAction(
                                        label = if (uiState.isSystemMountedRw) "Mount Read-Only" else "Mount Read-Write",
                                        onClick = {
                                            screenMenuOpen = false
                                            onToggleMountRw()
                                        }
                                    )
                                )
                            }
                            add(
                                PopupMenuAction(
                                    label = "Refresh",
                                    onClick = {
                                        screenMenuOpen = false
                                        onRefresh()
                                    }
                                )
                            )
                            add(
                                PopupMenuAction(
                                    label = stringResource(R.string.action_copy_path),
                                    onClick = {
                                        screenMenuOpen = false
                                        fileActionCallbacks.onCopyPath(uiState.currentPath)
                                    }
                                )
                            )
                            add(
                                PopupMenuAction(
                                    label = "Settings",
                                    onClick = {
                                        screenMenuOpen = false
                                        openSettings()
                                    }
                                )
                            )
                        }
                    )
                }
            }
        )

        InScreenSearchBar(
            visible = uiState.isSearchOpen,
            query = uiState.inScreenQuery,
            placeholder = "Search in ${uiState.currentPath}…",
            isParentStuck = false,
            onQueryChange = onSearchQueryChange,
            onClear = { onSearchQueryChange("") },
            onClose = onCloseSearch
        )

        // Breadcrumb Trail for Root Paths
        RootBreadcrumbBar(
            path = uiState.currentPath,
            onNavigateHome = onNavigateHome,
            onNavigate = onNavigateDirectory
        )

        if (!uiState.isRootGranted) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .clip(FilesShapes.Pill)
                    .background(colors.folderColor.copy(alpha = 0.14f))
                    .border(1.dp, colors.folderColor.copy(alpha = 0.35f), FilesShapes.Pill)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = FilesIcons.ShieldCheck,
                    contentDescription = null,
                    tint = colors.folderColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Read-only mode (su ungranted)",
                    style = FilesTypography.labelMedium,
                    color = colors.ink,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(FilesShapes.Pill)
                        .background(colors.accent)
                        .clickable(role = Role.Button, onClick = onRequestRootAccess)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Grant Root",
                        style = FilesTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.accentInk
                    )
                }
            }
        }

        if (uiState.isLoading) {
            com.example.files.core.designsystem.component.FilesWavyLinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                color = colors.accent,
                trackColor = colors.line,
                strokeWidth = 3.dp,
                waveAmplitude = 2.dp
            )
        }

        AnimatedContent(
            targetState = uiState.currentPath,
            transitionSpec = {
                val initialDepth = initialState.trimEnd('/').count { it == '/' }
                val targetDepth = targetState.trimEnd('/').count { it == '/' }
                val isForward = targetDepth > initialDepth ||
                    (targetDepth == initialDepth && targetState.length >= initialState.length)
                if (isForward) {
                    (slideInHorizontally(animationSpec = tween(320, easing = FastOutSlowInEasing)) { it } +
                        fadeIn(animationSpec = tween(320))) togetherWith
                        (slideOutHorizontally(animationSpec = tween(260)) { -it / 3 } +
                            fadeOut(animationSpec = tween(260)))
                } else {
                    (slideInHorizontally(animationSpec = tween(320, easing = FastOutSlowInEasing)) { -it / 3 } +
                        fadeIn(animationSpec = tween(320))) togetherWith
                        (slideOutHorizontally(animationSpec = tween(260)) { it } +
                            fadeOut(animationSpec = tween(260)))
                }
            },
            label = "RootDirectoryTransition",
            modifier = Modifier.fillMaxSize()
        ) { targetPath ->
            val isGrid = uiState.settings.folderView == FolderViewMode.GRID
            val hasRootItems = targetPath == uiState.currentPath && !uiState.isLoading && uiState.filteredItems.isNotEmpty()
            val currentListState = rememberPersistedLazyListState(
                saved = listScrollPositionFor(targetPath),
                hasItems = hasRootItems && !isGrid
            )
            val currentGridState = rememberPersistedLazyGridState(
                saved = gridScrollPositionFor(targetPath),
                hasItems = hasRootItems && isGrid
            )
            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    uiState.isLoading && uiState.allItems.isEmpty() -> {
                        FilesSkeletonList(modifier = Modifier.padding(horizontal = 18.dp))
                    }
                    uiState.filteredItems.isEmpty() -> {
                        if (!uiState.isRootGranted && targetPath == "/") {
                            FilesEmptyState(
                                icon = FilesIcons.ShieldCheck,
                                title = "Root Privileges Required",
                                subtitle = "Grant root privileges with su to access protected root filesystems.",
                                actionButtonText = "Grant Root",
                                onActionClick = onRequestRootAccess
                            )
                        } else {
                            FilesEmptyState(
                                icon = FilesIcons.Folder,
                                title = if (uiState.inScreenQuery.isNotEmpty()) "No matching files" else "Directory is empty",
                                subtitle = if (uiState.inScreenQuery.isNotEmpty()) {
                                    "No items match \"${uiState.inScreenQuery}\""
                                } else {
                                    "No files or subdirectories in $targetPath"
                                },
                                actionButtonText = if (uiState.inScreenQuery.isNotEmpty()) "Clear Search" else null,
                                onActionClick = if (uiState.inScreenQuery.isNotEmpty()) onCloseSearch else null
                            )
                        }
                    }
                    uiState.settings.folderView == FolderViewMode.GRID -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            LazyVerticalGrid(
                                state = currentGridState,
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 120.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(uiState.filteredItems, key = { it.path }) { item ->
                                    val isSelected = item.path in uiState.selectedPaths
                                    FileGridCard(
                                        item = item,
                                        title = item.name,
                                        subtitle = if (item.isDirectory) "Folder" else FileFormatters.formatBytes(item.sizeBytes),
                                        isSelected = isSelected,
                                        isSelectionMode = isSelectionMode,
                                        onClick = {
                                            if (isSelectionMode) {
                                                haptics.selectionTick()
                                                onToggleSelection(item)
                                            } else if (item.isDirectory) {
                                                onNavigateDirectory(item.path)
                                            } else {
                                                fileActionCallbacks.onOpenItem(item)
                                            }
                                        },
                                        onLongClick = {
                                            if (!isSelectionMode) {
                                                haptics.longPressStart()
                                                onEnterSelection(item)
                                            } else {
                                                haptics.selectionTick()
                                                onToggleSelection(item)
                                            }
                                        }
                                    )
                                }
                            }
                            if (uiState.settings.showScrollbar) {
                                FastScrollbar(
                                    state = currentGridState,
                                    itemCount = uiState.filteredItems.size,
                                    columns = 2,
                                    contentPadding = PaddingValues(top = 6.dp, bottom = 120.dp),
                                    labelForIndex = { idx ->
                                        uiState.filteredItems.getOrNull(idx)?.name?.firstOrNull()?.uppercaseChar()?.toString() ?: ""
                                    }
                                )
                            }
                        }
                    }
                    else -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            LazyColumn(
                                state = currentListState,
                                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 120.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                itemsIndexed(uiState.filteredItems, key = { _, it -> it.path }) { index, item ->
                                    val isSelected = item.path in uiState.selectedPaths
                                    val menuActions = if (isSelectionMode) {
                                        emptyList()
                                    } else {
                                        listOf(
                                            PopupMenuAction(
                                                label = "Copy",
                                                onClick = { fileActionCallbacks.onCopy(listOf(item)) }
                                            ),
                                            PopupMenuAction(
                                                label = "Cut",
                                                onClick = { fileActionCallbacks.onCut(listOf(item)) }
                                            ),
                                            PopupMenuAction(
                                                label = "Properties",
                                                onClick = { onInspectItem(item) }
                                            ),
                                            PopupMenuAction(
                                                label = stringResource(R.string.action_copy_path),
                                                onClick = { fileActionCallbacks.onCopyPath(item.path) }
                                            ),
                                            PopupMenuAction(
                                                label = "Rename",
                                                onClick = {
                                                    itemToRename = item
                                                    renameInput = com.example.files.core.designsystem.component.stemSelectedTextFieldValue(
                                                        item.name,
                                                        item.isDirectory
                                                    )
                                                }
                                            ),
                                            PopupMenuAction(
                                                label = "Delete",
                                                isDestructive = true,
                                                onClick = { itemsToDelete = listOf(item) }
                                            )
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .animateItem()
                                            .m3ListCardItem(
                                                index = index,
                                                totalCount = uiState.filteredItems.size
                                            )
                                    ) {
                                        FileListRow(
                                            item = item,
                                            title = item.name,
                                            subtitle = if (item.isDirectory) "Directory" else "${FileFormatters.formatBytes(item.sizeBytes)} · ${FileFormatters.formatRelativeTime(item.lastModifiedMs)}",
                                            showDivider = false,
                                            isSelected = isSelected,
                                            isSelectionMode = isSelectionMode,
                                            onClick = {
                                                if (isSelectionMode) {
                                                    haptics.selectionTick()
                                                    onToggleSelection(item)
                                                } else if (item.isDirectory) {
                                                    onNavigateDirectory(item.path)
                                                } else {
                                                    fileActionCallbacks.onOpenItem(item)
                                                }
                                            },
                                            onLongClick = {
                                                if (!isSelectionMode) {
                                                    haptics.longPressStart()
                                                    onEnterSelection(item)
                                                } else {
                                                    haptics.selectionTick()
                                                    onToggleSelection(item)
                                                }
                                            },
                                            menuActions = menuActions
                                        )
                                    }
                                }
                            }
                            if (uiState.settings.showScrollbar) {
                                FastScrollbar(
                                    state = currentListState,
                                    itemCount = uiState.filteredItems.size,
                                    contentPadding = PaddingValues(top = 6.dp, bottom = 120.dp),
                                    labelForIndex = { idx ->
                                        uiState.filteredItems.getOrNull(idx)?.name?.firstOrNull()?.uppercaseChar()?.toString() ?: ""
                                    }
                                )
                            }
                        }
                    }
            }
            com.example.files.core.designsystem.component.FilesRefreshSpinnerOverlay(
                visible = uiState.isRefreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
            )
        }
        }
    }

        val setSelectionBarVisible = com.example.files.core.designsystem.LocalSetSelectionBarVisible.current
        DisposableEffect(isSelectionMode) {
            setSelectionBarVisible(isSelectionMode)
            onDispose { setSelectionBarVisible(false) }
        }
        LaunchedEffect(isSelectionMode) {
            if (isSelectionMode) createPillExpanded = false
        }
        var moreSelectionMenuExpanded by remember { mutableStateOf(false) }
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
                .imePadding()
                .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
        ) {
            val selectedItems = uiState.selectedItems
            val singleItem = selectedItems.singleOrNull()
            val moreActions = buildList {
                add(
                    PopupMenuAction(
                        label = if (allSelected) {
                            stringResource(R.string.action_deselect_all)
                        } else {
                            stringResource(R.string.action_select_all)
                        },
                        onClick = onSelectAllToggle
                    )
                )
                if (singleItem != null) {
                    add(
                        PopupMenuAction(
                            label = "Rename",
                            onClick = {
                                itemToRename = singleItem
                                renameInput = com.example.files.core.designsystem.component.stemSelectedTextFieldValue(
                                    singleItem.name,
                                    singleItem.isDirectory
                                )
                            }
                        )
                    )
                    add(
                        PopupMenuAction(
                            label = stringResource(R.string.action_copy_path),
                            onClick = { fileActionCallbacks.onCopyPath(singleItem.path) }
                        )
                    )
                    add(
                        PopupMenuAction(
                            label = "Properties",
                            onClick = { onInspectItem(singleItem) }
                        )
                    )
                }
                add(
                    PopupMenuAction(
                        label = "Clear selection",
                        onClick = onClearSelection
                    )
                )
            }
            val pillActions = buildList {
                if (selectedItems.any { !it.isDirectory }) {
                    add(
                        Triple(FilesIcons.Share, "Share") {
                            fileActionCallbacks.onShare(selectedItems)
                        }
                    )
                }
                add(
                    Triple(FilesIcons.Copy, "Copy") {
                        fileActionCallbacks.onCopy(selectedItems)
                        onClearSelection()
                    }
                )
                add(
                    Triple(FilesIcons.Cut, "Cut") {
                        fileActionCallbacks.onCut(selectedItems)
                        onClearSelection()
                    }
                )
            }
            com.example.files.core.designsystem.component.FilesFloatingSelectionToolbar(
                onDelete = { itemsToDelete = selectedItems }
            ) {
                val totalButtons = pillActions.size + 1
                pillActions.forEachIndexed { idx, (icon, label, action) ->
                    val pos = when {
                        totalButtons <= 1 -> com.example.files.core.designsystem.component.TopBarActionPosition.SINGLE
                        idx == 0 -> com.example.files.core.designsystem.component.TopBarActionPosition.FIRST
                        else -> com.example.files.core.designsystem.component.TopBarActionPosition.MIDDLE
                    }
                    com.example.files.core.designsystem.component.FilesFloatingSelectionAction(
                        icon = icon,
                        label = label,
                        tint = colors.ink,
                        isDestructive = false,
                        position = pos,
                        onClick = action
                    )
                }
                val morePos = if (totalButtons <= 1) {
                    com.example.files.core.designsystem.component.TopBarActionPosition.SINGLE
                } else {
                    com.example.files.core.designsystem.component.TopBarActionPosition.LAST
                }
                Box(modifier = Modifier.wrapContentWidth()) {
                    com.example.files.core.designsystem.component.FilesFloatingSelectionAction(
                        icon = FilesIcons.MoreVertical,
                        label = "More",
                        tint = colors.ink,
                        position = morePos,
                        onClick = { moreSelectionMenuExpanded = true }
                    )
                    FilesAnchoredPopupMenu(
                        expanded = moreSelectionMenuExpanded,
                        onDismissRequest = { moreSelectionMenuExpanded = false },
                        actions = moreActions
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = uiState.isRootGranted && uiState.settings.showCreatePill && !isSelectionMode && clipboardCount == 0,
            enter = slideInVertically(
                initialOffsetY = { it * 2 },
                animationSpec = spring(0.85f, Spring.StiffnessMediumLow)
            ) + fadeIn(tween(200)),
            exit = slideOutVertically(
                targetOffsetY = { it * 2 },
                animationSpec = spring(0.85f, Spring.StiffnessMediumLow)
            ) + fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 18.dp, bottom = 34.dp)
        ) {
            Box(
                modifier = Modifier
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(colors.accent)
                    .animateContentSize(
                        animationSpec = spring(0.85f, Spring.StiffnessMediumLow)
                    )
            ) {
                if (!createPillExpanded) {
                    Box(
                        modifier = Modifier
                            .pressScale(targetScale = 0.92f)
                            .size(56.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !isMusicPillExpanded, role = Role.Button) {
                                if (!isMusicPillExpanded) createPillExpanded = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = FilesIcons.Plus,
                            contentDescription = "Create",
                            tint = colors.accentInk,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .height(48.dp)
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .pressScale(targetScale = 0.94f)
                                .height(40.dp)
                                .clip(FilesShapes.Pill)
                                .clickable(role = Role.Button) {
                                    createPillExpanded = false
                                    createInput = TextFieldValue("")
                                    createMode = true
                                }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = FilesIcons.NewFolder,
                                contentDescription = "New folder",
                                tint = colors.accentInk,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "New folder",
                                style = FilesTypography.labelLarge.copy(fontSize = 13.sp),
                                color = colors.accentInk,
                                maxLines = 1
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(20.dp)
                                .background(colors.accentInk.copy(alpha = 0.25f))
                        )
                        Row(
                            modifier = Modifier
                                .pressScale(targetScale = 0.94f)
                                .height(40.dp)
                                .clip(FilesShapes.Pill)
                                .clickable(role = Role.Button) {
                                    createPillExpanded = false
                                    createInput = TextFieldValue("")
                                    createMode = false
                                }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = FilesIcons.NewFile,
                                contentDescription = "New file",
                                tint = colors.accentInk,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "New file",
                                style = FilesTypography.labelLarge.copy(fontSize = 13.sp),
                                color = colors.accentInk,
                                maxLines = 1
                            )
                        }
                        Box(
                            modifier = Modifier
                                .pressScale(targetScale = 0.92f)
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) { createPillExpanded = false },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = FilesIcons.Close,
                                contentDescription = "Close",
                                tint = colors.accentInk,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Properties Sheet
    FilesBottomSheet(
        visible = uiState.inspectDetails != null,
        onDismissRequest = onDismissInspect
    ) {
        uiState.inspectDetails?.let { details ->
            val propRows = buildList {
                add("Path" to details.item.path)
                add("Size" to FileFormatters.formatBytes(details.item.sizeBytes))
                add("Type" to details.item.mimeType)
                add("Modified" to FileFormatters.formatFullDateTime(details.item.lastModifiedMs))
                details.permissions?.let { add("Permissions" to it) }
                details.owner?.let { add("Owner" to it) }
            }
            Text(
                text = details.item.name,
                style = FilesTypography.titleLarge,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                propRows.forEachIndexed { idx, (label, value) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .m3ListCardItem(index = idx, totalCount = propRows.size)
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
            }
            Spacer(Modifier.height(12.dp))
            val animatedDismiss = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: onDismissInspect
            FilesPillButton(
                text = stringResource(R.string.action_close),
                style = PillButtonStyle.GHOST,
                onClick = animatedDismiss
            )
        }
    }

    // Create Folder / File Sheet
    FilesBottomSheet(
        visible = createMode != null,
        onDismissRequest = { createMode = null }
    ) {
        val isDir = createMode == true
        val focusRequester = remember { FocusRequester() }
        val animatedDismiss = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { createMode = null }
        val isImeVisible = WindowInsets.ime
            .getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        val dismissCreate: () -> Unit = {
            if (isImeVisible) createMode = null else animatedDismiss()
        }
        fun submitCreate() {
            val trimmed = createInput.text.trim()
            if (trimmed.isNotEmpty() && trimmed != "." && trimmed != ".." && !trimmed.contains('/')) {
                if (isDir) onCreateFolder(trimmed) else onCreateFile(trimmed)
                dismissCreate()
            }
        }
        Text(
            text = if (isDir) "New folder" else "New file",
            style = FilesTypography.titleLarge,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(10.dp))
        FilesPromptField(
            value = createInput,
            onValueChange = { createInput = it },
            placeholder = if (isDir) "Folder name" else "File name",
            focusRequester = focusRequester,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submitCreate() })
        )
        Spacer(Modifier.height(12.dp))
        FilesPillButton(
            text = if (isDir) "Create folder" else "Create file",
            style = PillButtonStyle.ACCENT,
            onClick = ::submitCreate
        )
        Spacer(Modifier.height(6.dp))
        FilesPillButton(
            text = stringResource(R.string.action_cancel),
            style = PillButtonStyle.GHOST,
            onClick = dismissCreate
        )
    }

    // Rename Sheet
    FilesBottomSheet(
        visible = itemToRename != null,
        onDismissRequest = { itemToRename = null }
    ) {
        itemToRename?.let { item ->
            val focusRequester = remember { FocusRequester() }
            val animatedDismiss = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { itemToRename = null }
            val isImeVisible = WindowInsets.ime
                .getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
            val dismissRename: () -> Unit = {
                if (isImeVisible) itemToRename = null else animatedDismiss()
            }
            fun submitRename() {
                val newName = renameInput.text.trim()
                if (newName.isNotEmpty() && newName != item.name) {
                    onRenameItem(item, newName)
                }
                dismissRename()
            }
            Text(
                text = "Rename item",
                style = FilesTypography.titleLarge,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(10.dp))
            FilesPromptField(
                value = renameInput,
                onValueChange = { renameInput = it },
                placeholder = "New name",
                focusRequester = focusRequester,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submitRename() })
            )
            Spacer(Modifier.height(12.dp))
            FilesPillButton(
                text = "Rename",
                style = PillButtonStyle.ACCENT,
                onClick = ::submitRename
            )
            Spacer(Modifier.height(6.dp))
            FilesPillButton(
                text = stringResource(R.string.action_cancel),
                style = PillButtonStyle.GHOST,
                onClick = dismissRename
            )
        }
    }

    // Delete Confirm Sheet
    FilesBottomSheet(
        visible = itemsToDelete.isNotEmpty(),
        onDismissRequest = { itemsToDelete = emptyList() }
    ) {
        if (itemsToDelete.isNotEmpty()) {
            val single = itemsToDelete.singleOrNull()
            Text(
                text = if (single != null) "Delete ${single.name}?" else "Delete ${itemsToDelete.size} items?",
                style = FilesTypography.titleLarge,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (single != null) {
                    "This will permanently remove ${single.path} from root storage. This action cannot be undone."
                } else {
                    "This will permanently remove ${itemsToDelete.size} selected items from root storage. This action cannot be undone."
                },
                style = FilesTypography.bodyMedium,
                color = colors.mute,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            val animatedDismiss = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { itemsToDelete = emptyList() }
            Spacer(Modifier.height(16.dp))
            FilesPillButton(
                text = "Delete",
                style = PillButtonStyle.DANGER,
                onClick = {
                    onDeleteItems(itemsToDelete)
                    animatedDismiss()
                }
            )
            Spacer(Modifier.height(6.dp))
            FilesPillButton(
                text = stringResource(R.string.action_cancel),
                style = PillButtonStyle.GHOST,
                onClick = animatedDismiss
            )
        }
    }

    FilesBottomSheet(
        visible = sortSheetOpen,
        onDismissRequest = { sortSheetOpen = false }
    ) {
        FilesPickerSheetContent(
            title = stringResource(R.string.settings_sort_by),
            options = SortField.entries.map { it.label },
            selectedOption = uiState.settings.sortBy.label,
            onSelect = { selected ->
                sortSheetOpen = false
                onSetSortBy(SortField.fromLabel(selected))
            }
        )
    }
}

@Composable
private fun RootBreadcrumbBar(
    path: String,
    onNavigateHome: () -> Unit,
    onNavigate: (String) -> Unit
) {
    val crumbs = remember(path, onNavigateHome, onNavigate) {
        val trimmed = path.trim('/')
        buildList {
            add(BreadcrumbCrumb(label = "Home", isCurrent = false, onClick = onNavigateHome))
            if (trimmed.isEmpty()) {
                add(BreadcrumbCrumb(label = "/", isCurrent = true, onClick = {}))
            } else {
                val parts = trimmed.split('/')
                add(BreadcrumbCrumb(label = "/", isCurrent = false, onClick = { onNavigate("/") }))
                var accumulated = ""
                parts.forEachIndexed { idx, segment ->
                    accumulated += "/$segment"
                    val target = accumulated
                    add(
                        BreadcrumbCrumb(
                            label = segment,
                            isCurrent = idx == parts.lastIndex,
                            onClick = { onNavigate(target) }
                        )
                    )
                }
            }
        }
    }

    BreadcrumbTrail(
        crumbs = crumbs,
        modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
    )
}
