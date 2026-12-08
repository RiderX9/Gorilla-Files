package com.example.files.feature.trash

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.dock.m3ExpressivePillBackdrop
import com.example.files.core.designsystem.m3ListCardItem
import com.example.files.core.designsystem.pressScale
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.example.files.core.designsystem.component.BreadcrumbCrumb
import com.example.files.core.designsystem.component.BreadcrumbTrail
import com.example.files.core.designsystem.component.CircularCheckbox
import com.example.files.core.designsystem.component.FileGridCard
import com.example.files.core.designsystem.component.FileListRow
import com.example.files.core.designsystem.component.FilesAnchoredPopupMenu
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.LocalBottomSheetDismiss
import com.example.files.core.designsystem.component.FilesEmptyState
import com.example.files.core.designsystem.component.FilesPickerSheetContent
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.FilesSkeletonList
import com.example.files.core.designsystem.component.InScreenSearchBar
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.core.designsystem.component.PillButtonStyle
import com.example.files.core.designsystem.component.rememberPersistedLazyGridState
import com.example.files.core.designsystem.component.rememberPersistedLazyListState
import com.example.files.core.designsystem.component.PopupMenuAction
import com.example.files.core.designsystem.component.StickyScreenTopBar
import com.example.files.core.designsystem.component.TopBarActionIconButton
import com.example.files.core.designsystem.rememberHaptics
import com.example.files.domain.model.ConflictAction
import com.example.files.domain.model.ConflictDecision
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.FolderViewMode
import com.example.files.domain.model.SortField
import com.example.files.domain.model.TrashItem
import java.io.File

@Composable
fun TrashScreen(
    viewModel: TrashViewModel,
    onBackClick: () -> Unit,
    onNavigateBrowse: () -> Unit,
    onPropertiesRequest: (FileItem, TrashItem) -> Unit,
    onShare: (List<FileItem>) -> Unit = {},
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.toastEvents.collect { message ->
            onShowToast(message)
        }
    }

    TrashScreen(
        uiState = uiState,
        onBackClick = onBackClick,
        onNavigateBrowse = onNavigateBrowse,
        onPropertiesRequest = onPropertiesRequest,
        onShare = onShare,
        onToggleSearch = viewModel::toggleSearch,
        onCloseSearch = viewModel::closeSearch,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onEnterSelection = viewModel::enterSelection,
        onToggleSelection = viewModel::toggleSelection,
        onSelectAllToggle = viewModel::selectAll,
        onClearSelection = viewModel::clearSelection,
        onToggleViewMode = viewModel::toggleViewMode,
        onSetSortBy = viewModel::setSortBy,
        onRestoreItems = viewModel::restoreItems,
        onRestoreAll = viewModel::restoreAll,
        onRequestDeleteForever = viewModel::requestDeleteForever,
        onConfirmDeleteForever = viewModel::deleteForever,
        onDismissDeleteForever = viewModel::dismissDeleteConfirmation,
        onRequestEmptyTrash = viewModel::requestEmptyTrash,
        onConfirmEmptyTrash = viewModel::emptyTrash,
        onDismissEmptyTrash = viewModel::dismissEmptyTrashConfirmation,
        onResolveConflict = viewModel::resolveConflict,
        onCancelConflict = viewModel::cancelConflictAsSkip,
        listScrollPosition = viewModel.listScrollPosition,
        gridScrollPosition = viewModel.gridScrollPosition,
        modifier = modifier
    )
}

@Composable
fun TrashScreen(
    uiState: TrashUiState,
    onBackClick: () -> Unit,
    onNavigateBrowse: () -> Unit,
    onPropertiesRequest: (FileItem, TrashItem) -> Unit,
    onShare: (List<FileItem>) -> Unit = {},
    onToggleSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onEnterSelection: (Long) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onSelectAllToggle: () -> Unit,
    onClearSelection: () -> Unit,
    onToggleViewMode: () -> Unit,
    onSetSortBy: (SortField) -> Unit,
    onRestoreItems: (List<Long>) -> Unit,
    onRestoreAll: () -> Unit,
    onRequestDeleteForever: (List<Long>) -> Unit,
    onConfirmDeleteForever: (List<Long>) -> Unit,
    onDismissDeleteForever: () -> Unit,
    onRequestEmptyTrash: () -> Unit,
    onConfirmEmptyTrash: () -> Unit,
    onDismissEmptyTrash: () -> Unit,
    onResolveConflict: (ConflictDecision) -> Unit,
    onCancelConflict: () -> Unit,
    listScrollPosition: PersistedScrollPosition = remember { PersistedScrollPosition() },
    gridScrollPosition: PersistedScrollPosition = remember { PersistedScrollPosition() },
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val openSettings = com.example.files.core.designsystem.LocalOpenSettings.current
    val haptics = rememberHaptics()
    var moreMenuExpanded by remember { mutableStateOf(false) }
    var sortSheetOpen by remember { mutableStateOf(false) }
    var applyToAllConflicts by remember(uiState.activeConflict?.id) { mutableStateOf(false) }

    val isSelectionMode = uiState.selectedIds.isNotEmpty()
    val isGrid = uiState.settings.folderView == FolderViewMode.GRID
    val hasTrashItems = !uiState.isInitialLoading && uiState.filteredItems.isNotEmpty()
    val listState = rememberPersistedLazyListState(
        saved = listScrollPosition,
        hasItems = hasTrashItems && !isGrid
    )
    val gridState = rememberPersistedLazyGridState(
        saved = gridScrollPosition,
        hasItems = hasTrashItems && isGrid
    )

    val isScrolled by remember(isGrid) {
        derivedStateOf {
            if (isGrid) {
                gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 6
            } else {
                listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 6
            }
        }
    }

    BackHandler(enabled = uiState.isSearchOpen || isSelectionMode) {
        when {
            uiState.isSearchOpen -> onCloseSearch()
            isSelectionMode -> onClearSelection()
        }
    }

    val allSelected = uiState.filteredItems.isNotEmpty() &&
        uiState.selectedIds.size == uiState.filteredItems.size

    val topMenuActions = buildList {
        add(
            PopupMenuAction(
                label = if (uiState.isSearchOpen) {
                    stringResource(R.string.action_close_search)
                } else {
                    stringResource(R.string.action_search)
                },
                onClick = onToggleSearch
            )
        )
        if (uiState.filteredItems.isNotEmpty()) {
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
        }
        if (isSelectionMode) {
            val selectedList = uiState.selectedIds.toList()
            add(
                PopupMenuAction(
                    label = stringResource(R.string.action_restore),
                    onClick = { onRestoreItems(selectedList) }
                )
            )
            add(
                PopupMenuAction(
                    label = stringResource(R.string.action_delete_forever),
                    isDestructive = true,
                    onClick = { onRequestDeleteForever(selectedList) }
                )
            )
        } else if (uiState.allItems.isNotEmpty()) {
            add(
                PopupMenuAction(
                    label = stringResource(R.string.action_restore_all),
                    onClick = onRestoreAll
                )
            )
            add(
                PopupMenuAction(
                    label = "Empty recycle bin",
                    isDestructive = true,
                    onClick = onRequestEmptyTrash
                )
            )
        }
        add(
            PopupMenuAction(
                label = "Sort by…",
                onClick = { sortSheetOpen = true }
            )
        )
        add(
            PopupMenuAction(
                label = "Settings",
                onClick = openSettings
            )
        )
    }

    val crumbs = remember(onNavigateBrowse) {
        listOf(
            BreadcrumbCrumb(label = "Home", isCurrent = false, onClick = onNavigateBrowse),
            BreadcrumbCrumb(label = "Recycle bin", isCurrent = true, onClick = {})
        )
    }

    val keepDays = uiState.settings.keepDeletedDays.days
    val bottomPadding = 68.dp + androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBackdrop = rememberLayerBackdrop()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(listBackdrop)
        ) {
        StickyScreenTopBar(
            title = if (isSelectionMode) {
                "${uiState.selectedIds.size} selected"
            } else {
                stringResource(R.string.browse_recycle_bin)
            },
            subtitle = "${uiState.allItems.size} items · ${FileFormatters.formatBytes(uiState.totalBytes)}",
            heroTintColor = colors.c4Red,
            isScrolled = isScrolled,
            isSelectionMode = isSelectionMode,
            heroKey = "recycle_bin",
            onBackClick = {
                when {
                    isSelectionMode -> onClearSelection()
                    uiState.isSearchOpen -> onCloseSearch()
                    else -> onBackClick()
                }
            }
        ) {
            TopBarActionIconButton(
                icon = FilesIcons.Sort,
                contentDescription = stringResource(R.string.cd_sort),
                position = com.example.files.core.designsystem.component.TopBarActionPosition.FIRST,
                onClick = { sortSheetOpen = true }
            )
            TopBarActionIconButton(
                icon = if (isGrid) FilesIcons.ListRows else FilesIcons.Grid,
                contentDescription = stringResource(
                    if (isGrid) R.string.cd_switch_list else R.string.cd_switch_grid
                ),
                position = com.example.files.core.designsystem.component.TopBarActionPosition.MIDDLE,
                onClick = onToggleViewMode
            )
            Box {
                TopBarActionIconButton(
                    icon = FilesIcons.MoreVertical,
                    contentDescription = stringResource(R.string.cd_more_options),
                    position = com.example.files.core.designsystem.component.TopBarActionPosition.LAST,
                    onClick = { moreMenuExpanded = true }
                )
                FilesAnchoredPopupMenu(
                    expanded = moreMenuExpanded,
                    onDismissRequest = { moreMenuExpanded = false },
                    actions = topMenuActions
                )
            }
        }

        InScreenSearchBar(
            visible = uiState.isSearchOpen,
            query = uiState.inScreenQuery,
            placeholder = "Search in Recycle bin",
            isParentStuck = isScrolled,
            onQueryChange = onSearchQueryChange,
            onClear = { onSearchQueryChange("") },
            onClose = onCloseSearch
        )

        BreadcrumbTrail(
            crumbs = crumbs,
            modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
        )

        when {
            uiState.isInitialLoading -> {
                FilesSkeletonList(
                    rowCount = 5,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                )
            }

            uiState.filteredItems.isEmpty() -> {
                if (uiState.isSearchOpen && uiState.inScreenQuery.isNotBlank()) {
                    FilesEmptyState(
                        icon = FilesIcons.Search,
                        title = stringResource(R.string.search_no_results),
                        subtitle = "Nothing matches “${uiState.inScreenQuery.trim()}”."
                    )
                } else {
                    FilesEmptyState(
                        icon = FilesIcons.Trash,
                        title = "Recycle bin is empty",
                        subtitle = "Deleted after $keepDays days"
                    )
                }
            }

            !isGrid -> {
                val totalCount = uiState.filteredItems.size
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 18.dp,
                            end = 18.dp,
                            top = 6.dp,
                            bottom = bottomPadding
                        )
                    ) {
                    itemsIndexed(
                        items = uiState.filteredItems,
                        key = { _, t -> t.id },
                        contentType = { _, t -> t.isDirectory }
                    ) { index, trashItem ->
                        val fileItem = remember(trashItem) { trashItem.toFileItem() }
                        val displayTitle = FileFormatters.displayName(
                            rawName = trashItem.name,
                            isDirectory = trashItem.isDirectory,
                            showExtensions = uiState.settings.showFileExtensions
                        )
                        val daysLeft = trashItem.daysRemaining(keepDays)
                        val subtitle = "${FileFormatters.formatBytes(trashItem.sizeBytes)} · " +
                            "${FileFormatters.formatRelativeTime(trashItem.deletedAtMs)} · " +
                            "${daysLeft}d left"
                        val isSelected = trashItem.id in uiState.selectedIds

                        val rowMenu = if (isSelectionMode) {
                            emptyList()
                        } else {
                            listOf(
                                PopupMenuAction(
                                    label = stringResource(R.string.action_restore),
                                    onClick = { onRestoreItems(listOf(trashItem.id)) }
                                ),
                                PopupMenuAction(
                                    label = stringResource(R.string.action_delete_forever),
                                    isDestructive = true,
                                    onClick = { onRequestDeleteForever(listOf(trashItem.id)) }
                                ),
                                PopupMenuAction(
                                    label = stringResource(R.string.action_properties),
                                    onClick = { onPropertiesRequest(fileItem, trashItem) }
                                )
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem()
                                .trashListCardItem(
                                    index = index,
                                    totalCount = totalCount,
                                    surfaceColor = if (colors.isDark) colors.track else colors.surface,
                                    borderColor = Color.Transparent
                                )
                        ) {
                            FileListRow(
                                item = fileItem,
                                title = displayTitle,
                                subtitle = subtitle,
                                showDivider = false,
                                isSelected = isSelected,
                                isSelectionMode = isSelectionMode,
                                onClick = {
                                    if (isSelectionMode) {
                                        haptics.selectionTick()
                                        onToggleSelection(trashItem.id)
                                    } else {
                                        onPropertiesRequest(fileItem, trashItem)
                                    }
                                },
                                onLongClick = {
                                    if (!isSelectionMode) {
                                        haptics.longPressStart()
                                        onEnterSelection(trashItem.id)
                                    } else {
                                        haptics.selectionTick()
                                        onToggleSelection(trashItem.id)
                                    }
                                },
                                menuActions = rowMenu
                            )
                        }
                    }
                }
                    if (uiState.settings.showScrollbar) {
                        com.example.files.core.designsystem.component.FastScrollbar(
                            state = listState,
                            itemCount = uiState.filteredItems.size,
                            contentPadding = PaddingValues(top = 6.dp, bottom = bottomPadding)
                        )
                    }
                }
            }

            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 18.dp,
                            end = 18.dp,
                            top = 6.dp,
                            bottom = bottomPadding
                        ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                    items(
                        items = uiState.filteredItems,
                        key = { it.id },
                        contentType = { it.isDirectory }
                    ) { trashItem ->
                        val fileItem = remember(trashItem) { trashItem.toFileItem() }
                        val displayTitle = FileFormatters.displayName(
                            rawName = trashItem.name,
                            isDirectory = trashItem.isDirectory,
                            showExtensions = uiState.settings.showFileExtensions
                        )
                        val daysLeft = trashItem.daysRemaining(keepDays)
                        val subtitle = "${FileFormatters.formatBytes(trashItem.sizeBytes)} · ${daysLeft}d left"
                        val isSelected = trashItem.id in uiState.selectedIds

                        FileGridCard(
                            item = fileItem,
                            title = displayTitle,
                            subtitle = subtitle,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            onClick = {
                                if (isSelectionMode) {
                                    haptics.selectionTick()
                                    onToggleSelection(trashItem.id)
                                } else {
                                    onPropertiesRequest(fileItem, trashItem)
                                }
                            },
                            onLongClick = {
                                if (!isSelectionMode) {
                                    haptics.longPressStart()
                                    onEnterSelection(trashItem.id)
                                } else {
                                    haptics.selectionTick()
                                    onToggleSelection(trashItem.id)
                                }
                            },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
                    if (uiState.settings.showScrollbar) {
                        com.example.files.core.designsystem.component.FastScrollbar(
                            state = gridState,
                            itemCount = uiState.filteredItems.size,
                            columns = 2,
                            contentPadding = PaddingValues(top = 6.dp, bottom = bottomPadding)
                        )
                    }
                }
            }
        }
        }

        val selectedTrashItems = remember(uiState.filteredItems, uiState.selectedIds) {
            uiState.filteredItems.filter { it.id in uiState.selectedIds }
        }
        val selectedFileItems = remember(selectedTrashItems) {
            selectedTrashItems.map { it.toFileItem() }
        }
        val setSelectionBarVisible = com.example.files.core.designsystem.LocalSetSelectionBarVisible.current
        DisposableEffect(isSelectionMode) {
            setSelectionBarVisible(isSelectionMode)
            onDispose { setSelectionBarVisible(false) }
        }
        var moreSelectionMenuExpanded by remember { mutableStateOf(false) }

        androidx.compose.animation.AnimatedVisibility(
            visible = isSelectionMode,
            enter = androidx.compose.animation.slideInVertically(
                initialOffsetY = { it },
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = 0.85f,
                    stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                )
            ) + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)),
            exit = androidx.compose.animation.slideOutVertically(
                targetOffsetY = { it },
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = 0.85f,
                    stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                )
            ) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            com.example.files.core.designsystem.component.FilesFloatingSelectionToolbar(
                onDelete = { onRequestDeleteForever(uiState.selectedIds.toList()) }
            ) {
                TrashSelectionBarAction(
                    icon = FilesIcons.Share,
                    label = stringResource(R.string.action_share),
                    tint = colors.ink,
                    position = com.example.files.core.designsystem.component.TopBarActionPosition.FIRST,
                    onClick = { onShare(selectedFileItems) }
                )
                TrashSelectionBarAction(
                    icon = FilesIcons.RestoreFromTrash,
                    label = "Restore",
                    tint = colors.ink,
                    position = com.example.files.core.designsystem.component.TopBarActionPosition.MIDDLE,
                    onClick = {
                        val ids = uiState.selectedIds.toList()
                        onClearSelection()
                        onRestoreItems(ids)
                    }
                )
                Box(modifier = Modifier.wrapContentWidth()) {
                    TrashSelectionBarAction(
                        icon = FilesIcons.MoreVertical,
                        label = "More",
                        tint = colors.ink,
                        position = com.example.files.core.designsystem.component.TopBarActionPosition.LAST,
                        onClick = { moreSelectionMenuExpanded = true }
                    )
                    val moreActions = buildList {
                        add(
                            PopupMenuAction(
                                label = if (allSelected) stringResource(R.string.action_deselect_all) else stringResource(R.string.action_select_all),
                                onClick = onSelectAllToggle
                            )
                        )
                        if (selectedTrashItems.size == 1) {
                            val single = selectedTrashItems.first()
                            add(
                                PopupMenuAction(
                                    label = stringResource(R.string.action_properties),
                                    onClick = { onPropertiesRequest(single.toFileItem(), single) }
                                )
                            )
                        }
                    }
                    FilesAnchoredPopupMenu(
                        expanded = moreSelectionMenuExpanded,
                        onDismissRequest = { moreSelectionMenuExpanded = false },
                        actions = moreActions
                    )
                }
            }
        }
    }

    // Confirm permanent deletion of selected / single item(s)
    val pendingDeleteIds = uiState.pendingDeleteIds
    FilesBottomSheet(
        visible = pendingDeleteIds != null,
        onDismissRequest = onDismissDeleteForever
    ) {
        if (pendingDeleteIds != null) {
            val targetSet = remember(pendingDeleteIds) { pendingDeleteIds.toSet() }
            val matchingItems = remember(uiState.allItems, targetSet) {
                uiState.allItems.filter { it.id in targetSet }
            }
            val count = pendingDeleteIds.size
            val bytes = matchingItems.sumOf { it.sizeBytes }
            val countText = pluralStringResource(R.plurals.count_items, count, count)

            Text(
                text = "Delete forever?",
                style = FilesTypography.titleLarge,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "$countText (${FileFormatters.formatBytes(bytes)}) will be permanently deleted. This can’t be undone.",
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
                    onConfirmDeleteForever(pendingDeleteIds)
                }
            )
            Spacer(Modifier.height(8.dp))
            val dismissDelete = LocalBottomSheetDismiss.current ?: onDismissDeleteForever
            FilesPillButton(
                text = stringResource(R.string.action_cancel),
                style = PillButtonStyle.GHOST,
                onClick = dismissDelete
            )
        }
    }

    // Confirm Empty Recycle Bin
    FilesBottomSheet(
        visible = uiState.isEmptyTrashConfirmOpen,
        onDismissRequest = onDismissEmptyTrash
    ) {
        val count = uiState.allItems.size
        val countText = pluralStringResource(R.plurals.count_items, count, count)
        Text(
            text = "Empty recycle bin?",
            style = FilesTypography.titleLarge,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "$countText (${FileFormatters.formatBytes(uiState.totalBytes)}) will be permanently deleted. This can’t be undone.",
            style = FilesTypography.bodyMedium,
            color = colors.mute,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(14.dp))
        FilesPillButton(
            text = "Empty recycle bin",
            style = PillButtonStyle.DANGER,
            onClick = {
                haptics.confirmDestructive()
                onConfirmEmptyTrash()
            }
        )
        Spacer(Modifier.height(8.dp))
        val dismissEmpty = LocalBottomSheetDismiss.current ?: onDismissEmptyTrash
        FilesPillButton(
            text = stringResource(R.string.action_cancel),
            style = PillButtonStyle.GHOST,
            onClick = dismissEmpty
        )
    }

    // Interactive Restore Conflict Sheet
    val conflict = uiState.activeConflict
    FilesBottomSheet(
        visible = conflict != null,
        onDismissRequest = onCancelConflict
    ) {
        if (conflict != null) {
            val parentFolder = File(conflict.destinationPath).parent ?: conflict.destinationPath
            Text(
                text = "File already exists",
                style = FilesTypography.titleLarge,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "“${conflict.sourceName}” already exists in $parentFolder.",
                style = FilesTypography.bodyMedium,
                color = colors.mute,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(FilesShapes.PopupItem)
                    .clickable(role = Role.Checkbox) { applyToAllConflicts = !applyToAllConflicts }
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularCheckbox(checked = applyToAllConflicts)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "Apply to all remaining conflicts",
                    style = FilesTypography.bodyLarge,
                    color = colors.ink
                )
            }
            Spacer(Modifier.height(10.dp))
            FilesPillButton(
                text = "Keep both",
                style = PillButtonStyle.ACCENT,
                onClick = {
                    onResolveConflict(
                        ConflictDecision(
                            action = ConflictAction.KEEP_BOTH,
                            applyToAll = applyToAllConflicts
                        )
                    )
                }
            )
            Spacer(Modifier.height(8.dp))
            FilesPillButton(
                text = "Replace existing",
                style = PillButtonStyle.DANGER,
                onClick = {
                    onResolveConflict(
                        ConflictDecision(
                            action = ConflictAction.REPLACE,
                            applyToAll = applyToAllConflicts
                        )
                    )
                }
            )
            Spacer(Modifier.height(8.dp))
            FilesPillButton(
                text = "Skip",
                style = PillButtonStyle.GHOST,
                onClick = {
                    onResolveConflict(
                        ConflictDecision(
                            action = ConflictAction.SKIP,
                            applyToAll = applyToAllConflicts
                        )
                    )
                }
            )
        }
    }

    // Sort Picker Sheet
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
private fun Modifier.trashListCardItem(
    index: Int,
    totalCount: Int,
    surfaceColor: Color,
    borderColor: Color = Color.Transparent,
    cornerRadius: Dp = 24.dp
): Modifier = this.m3ListCardItem(
    index = index,
    totalCount = totalCount,
    elevation = 2.dp,
    containerColor = surfaceColor,
    borderColor = borderColor,
    cornerRadius = cornerRadius
)

@Composable
private fun TrashSelectionBarAction(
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
