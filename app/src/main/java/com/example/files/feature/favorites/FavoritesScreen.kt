package com.example.files.feature.favorites

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.m3ListCardItem
import com.example.files.core.designsystem.component.CircularCheckbox
import com.example.files.core.designsystem.component.FileGridCard
import com.example.files.core.designsystem.component.FileListRow
import com.example.files.core.designsystem.component.FileTypeIconOrThumbnail
import com.example.files.core.designsystem.component.FilesAnchoredPopupMenu
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.FilesEmptyState
import com.example.files.core.designsystem.component.FilesPickerSheetContent
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.FilesSkeletonList
import com.example.files.core.designsystem.component.InScreenSearchBar
import com.example.files.core.designsystem.component.PillButtonStyle
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.core.designsystem.component.PopupMenuAction
import com.example.files.core.designsystem.component.rememberPersistedLazyGridState
import com.example.files.core.designsystem.component.rememberPersistedLazyListState
import com.example.files.core.designsystem.component.StickyScreenTopBar
import com.example.files.core.designsystem.component.TopBarActionIconButton
import com.example.files.domain.model.FavoriteItem
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.FolderViewMode
import com.example.files.domain.model.SortField
import com.example.files.feature.fileops.FileActionCallbacks
import com.example.files.feature.fileops.FileMenuBuilder

@Composable
fun FavoritesScreen(
    viewModel: FavoritesViewModel,
    fileActionCallbacks: FileActionCallbacks,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    FavoritesScreen(
        uiState = uiState,
        fileActionCallbacks = fileActionCallbacks,
        onBackClick = onBackClick,
        onToggleSearch = viewModel::toggleSearch,
        onCloseSearch = viewModel::closeSearch,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onEnterSelection = viewModel::enterSelection,
        onToggleSelection = viewModel::toggleSelection,
        onSelectAll = viewModel::selectAll,
        onClearSelection = viewModel::clearSelection,
        onRemoveFavorite = viewModel::removeFavorite,
        onRemoveSelectedFavorites = viewModel::removeSelectedFavorites,
        onSetFolderView = viewModel::setFolderView,
        onSetSortBy = viewModel::setSortBy,
        listScrollPosition = viewModel.listScrollPosition,
        gridScrollPosition = viewModel.gridScrollPosition,
        modifier = modifier
    )
}

@Composable
fun FavoritesScreen(
    uiState: FavoritesUiState,
    fileActionCallbacks: FileActionCallbacks,
    onBackClick: () -> Unit,
    onToggleSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onEnterSelection: (String) -> Unit,
    onToggleSelection: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onRemoveSelectedFavorites: () -> Unit,
    onSetFolderView: (FolderViewMode) -> Unit,
    onSetSortBy: (SortField) -> Unit,
    listScrollPosition: PersistedScrollPosition = remember { PersistedScrollPosition() },
    gridScrollPosition: PersistedScrollPosition = remember { PersistedScrollPosition() },
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val openSettings = com.example.files.core.designsystem.LocalOpenSettings.current
    val isSelectionMode = uiState.selectedPaths.isNotEmpty()
    val allSelected = uiState.filteredItems.isNotEmpty() &&
        uiState.selectedPaths.size >= uiState.filteredItems.size
    val setSelectionBarVisible = com.example.files.core.designsystem.LocalSetSelectionBarVisible.current
    DisposableEffect(isSelectionMode) {
        setSelectionBarVisible(isSelectionMode)
        onDispose { setSelectionBarVisible(false) }
    }

    BackHandler(enabled = isSelectionMode || uiState.isSearchOpen) {
        if (isSelectionMode) onClearSelection()
        else if (uiState.isSearchOpen) onCloseSearch()
    }

    var sortSheetOpen by remember { mutableStateOf(false) }
    var screenMenuOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        StickyScreenTopBar(
            title = if (isSelectionMode) "${uiState.selectedPaths.size} selected" else "Favorites",
            subtitle = if (isSelectionMode) null else "${uiState.filteredItems.size} items",
            heroTintColor = colors.starGold,
            isScrolled = false,
            isSelectionMode = isSelectionMode,
            onBackClick = {
                when {
                    isSelectionMode -> onClearSelection()
                    uiState.isSearchOpen -> onCloseSearch()
                    else -> onBackClick()
                }
            },
            actionsContent = {
                if (isSelectionMode) {
                    TopBarActionIconButton(
                        icon = FilesIcons.Check,
                        contentDescription = if (allSelected) "Deselect all" else "Select all",
                        position = com.example.files.core.designsystem.component.TopBarActionPosition.FIRST,
                        onClick = onSelectAll
                    )
                    TopBarActionIconButton(
                        icon = FilesIcons.Trash,
                        contentDescription = "Remove bookmarks",
                        position = com.example.files.core.designsystem.component.TopBarActionPosition.LAST,
                        onClick = onRemoveSelectedFavorites
                    )
                } else {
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
                            val nextMode = if (uiState.settings.folderView == FolderViewMode.GRID) {
                                FolderViewMode.LIST
                            } else {
                                FolderViewMode.GRID
                            }
                            onSetFolderView(nextMode)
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
                            actions = listOf(
                                PopupMenuAction(
                                    label = if (uiState.isSearchOpen) "Close search" else "Search",
                                    onClick = {
                                        screenMenuOpen = false
                                        onToggleSearch()
                                    }
                                ),
                                PopupMenuAction(
                                    label = if (allSelected) "Deselect all" else "Select all",
                                    onClick = {
                                        screenMenuOpen = false
                                        onSelectAll()
                                    }
                                ),
                                PopupMenuAction(
                                    label = "Settings",
                                    onClick = {
                                        screenMenuOpen = false
                                        openSettings()
                                    }
                                )
                            )
                        )
                    }
                }
            }
        )

        InScreenSearchBar(
            visible = uiState.isSearchOpen,
            query = uiState.inScreenQuery,
            placeholder = "Search favorites…",
            isParentStuck = false,
            onQueryChange = onSearchQueryChange,
            onClear = { onSearchQueryChange("") },
            onClose = onCloseSearch
        )

        val hasFavItems = !uiState.isInitialLoading && uiState.filteredItems.isNotEmpty()
        val isGrid = uiState.settings.folderView == FolderViewMode.GRID
        val listState = rememberPersistedLazyListState(
            saved = listScrollPosition,
            hasItems = hasFavItems && !isGrid
        )
        val gridState = rememberPersistedLazyGridState(
            saved = gridScrollPosition,
            hasItems = hasFavItems && isGrid
        )

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                uiState.isInitialLoading -> {
                    FilesSkeletonList(modifier = Modifier.padding(horizontal = 18.dp))
                }
                uiState.filteredItems.isEmpty() -> {
                    FilesEmptyState(
                        icon = FilesIcons.Star,
                        title = if (uiState.inScreenQuery.isNotEmpty()) "No matching favorites" else "No favorites yet",
                        subtitle = if (uiState.inScreenQuery.isNotEmpty()) {
                            "No bookmarks match \"${uiState.inScreenQuery}\""
                        } else {
                            "Star files and folders from their menus to find them quickly here."
                        }
                    )
                }
                uiState.settings.folderView == FolderViewMode.GRID -> {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 120.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(uiState.filteredItems, key = { it.path }) { item ->
                            val isSelected = uiState.selectedPaths.contains(item.path)
                            val fileItem = item.resolvedItem ?: FileItem(
                                id = item.path,
                                path = item.path,
                                name = item.displayName,
                                isDirectory = item.isDirectory,
                                sizeBytes = 0L,
                                lastModifiedMs = item.addedAtMs
                            )
                            FileGridCard(
                                item = fileItem,
                                title = item.displayName,
                                subtitle = if (!item.exists) "Missing file" else if (item.isDirectory) "Folder" else FileFormatters.formatBytes(fileItem.sizeBytes),
                                isSelected = isSelected,
                                isSelectionMode = isSelectionMode,
                                onClick = {
                                    if (isSelectionMode) {
                                        onToggleSelection(item.path)
                                    } else if (item.exists && item.resolvedItem != null) {
                                        fileActionCallbacks.onOpenItem(item.resolvedItem)
                                    }
                                },
                                onLongClick = {
                                    if (!isSelectionMode) onEnterSelection(item.path)
                                },
                                modifier = if (!item.exists) Modifier.alpha(0.5f) else Modifier
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 120.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(uiState.filteredItems, key = { _, it -> it.path }) { index, item ->
                            val isSelected = uiState.selectedPaths.contains(item.path)
                            val resolved = item.resolvedItem

                            if (item.exists && resolved != null) {
                                val menuActions = FileMenuBuilder.buildRowMenuActions(
                                    item = resolved,
                                    isBookmarked = true,
                                    clipboard = null,
                                    canPasteIntoFolder = false,
                                    callbacks = fileActionCallbacks
                                )
                                FileListRow(
                                    item = resolved,
                                    title = item.displayName,
                                    subtitle = if (resolved.isDirectory) resolved.parentDisplayName.ifBlank { resolved.parentPath } else "${FileFormatters.formatBytes(resolved.sizeBytes)} · ${FileFormatters.formatRelativeTime(resolved.lastModifiedMs)}",
                                    showDivider = false,
                                    isSelected = isSelected,
                                    isSelectionMode = isSelectionMode,
                                    onClick = {
                                        if (isSelectionMode) {
                                            onToggleSelection(item.path)
                                        } else {
                                            fileActionCallbacks.onOpenItem(resolved)
                                        }
                                    },
                                    onLongClick = {
                                        if (!isSelectionMode) onEnterSelection(item.path)
                                    },
                                    menuActions = menuActions,
                                    modifier = Modifier.m3ListCardItem(index = index, totalCount = uiState.filteredItems.size)
                                )
                            } else {
                                MissingFavoriteRow(
                                    item = item,
                                    isSelected = isSelected,
                                    isSelectionMode = isSelectionMode,
                                    showDivider = false,
                                    onClick = {
                                        if (isSelectionMode) onToggleSelection(item.path)
                                    },
                                    onLongClick = {
                                        if (!isSelectionMode) onEnterSelection(item.path)
                                    },
                                    onRemove = { onRemoveFavorite(item.path) },
                                    modifier = Modifier.m3ListCardItem(index = index, totalCount = uiState.filteredItems.size)
                                )
                            }
                        }
                    }
                }
            }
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MissingFavoriteRow(
    item: FavoriteItem,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors

    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(0.55f)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FileTypeIconOrThumbnail(
                item = FileItem(
                    id = item.path,
                    path = item.path,
                    name = item.displayName,
                    isDirectory = item.isDirectory,
                    sizeBytes = 0L,
                    lastModifiedMs = item.addedAtMs
                ),
                width = 40.dp,
                height = 40.dp,
                cornerRadiusShape = FilesShapes.IconTile
            )

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.displayName,
                    style = FilesTypography.bodyLarge,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "File no longer exists at ${item.path}",
                    style = FilesTypography.bodySmall,
                    color = colors.mute,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(8.dp))

            if (isSelectionMode) {
                CircularCheckbox(checked = isSelected)
            } else {
                FilesPillButton(
                    text = "Remove",
                    style = PillButtonStyle.DANGER,
                    onClick = onRemove,
                    modifier = Modifier.width(96.dp)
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
