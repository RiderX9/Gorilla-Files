package com.example.files.feature.folder

import android.os.Environment
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.*
import com.example.files.core.designsystem.dock.m3ExpressivePillBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.example.files.core.designsystem.component.BreadcrumbCrumb
import com.example.files.core.designsystem.component.BreadcrumbTrail
import com.example.files.core.designsystem.component.CircularCheckbox
import com.example.files.core.designsystem.component.FastScrollbar
import com.example.files.core.designsystem.component.FileGridCard
import com.example.files.core.designsystem.component.FileListRow
import com.example.files.core.designsystem.component.autoHideBottomBarOnScroll
import com.example.files.core.designsystem.component.FilesAnchoredPopupMenu
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.FilesEmptyState
import com.example.files.core.designsystem.component.FilesFilterChip
import com.example.files.core.designsystem.component.SelectionBarAction
import com.example.files.core.designsystem.component.FilesPickerSheetContent
import com.example.files.core.designsystem.component.FilesSkeletonList
import com.example.files.core.designsystem.component.InScreenSearchBar
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.core.designsystem.component.PopupMenuAction
import com.example.files.core.designsystem.component.rememberPersistedLazyGridState
import com.example.files.core.designsystem.component.rememberPersistedLazyListState
import com.example.files.core.designsystem.component.StickyScreenTopBar
import com.example.files.core.designsystem.component.TopBarActionIconButton
import com.example.files.core.designsystem.rememberHaptics
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.FolderViewMode
import com.example.files.domain.model.SortField
import com.example.files.feature.fileops.FileActionCallbacks
import com.example.files.feature.fileops.FileMenuBuilder
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun FolderScreen(
    viewModel: FolderViewModel,
    fileActionCallbacks: FileActionCallbacks,
    onBackClick: () -> Unit,
    onNavigateHome: () -> Unit,
    onNavigateBrowse: () -> Unit,
    onNavigateToDirectory: (String) -> Unit,
    onNewFolderClick: (parentPath: String) -> Unit,
    onNewFileClick: (parentPath: String) -> Unit,
    onShowToast: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val scrollResetVersion by viewModel.scrollResetVersion.collectAsStateWithLifecycle()
    FolderScreen(
        uiState = uiState,
        fileActionCallbacks = fileActionCallbacks,
        onBackClick = onBackClick,
        onNavigateHome = onNavigateHome,
        onNavigateBrowse = onNavigateBrowse,
        onNavigateToDirectory = onNavigateToDirectory,
        onNewFolderClick = onNewFolderClick,
        onNewFileClick = onNewFileClick,
        onRefresh = { viewModel.refresh() },
        onToggleSearch = viewModel::toggleSearch,
        onCloseSearch = viewModel::closeSearch,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onEnterSelection = viewModel::enterSelection,
        onToggleSelection = viewModel::toggleSelection,
        onToggleGroupSelection = viewModel::toggleGroupSelection,
        onSelectAllToggle = viewModel::selectAll,
        onClearSelection = viewModel::clearSelection,
        onToggleViewMode = viewModel::toggleViewMode,
        onSetSortBy = viewModel::setSortBy,
        onToggleShowHidden = viewModel::toggleShowHiddenFiles,
        onSelectFolderFilter = viewModel::selectFolderFilter,
        listScrollPosition = viewModel.listScrollPosition,
        gridScrollPosition = viewModel.gridScrollPosition,
        scrollResetVersion = scrollResetVersion,
        modifier = modifier
    )
}

@Composable
fun FolderScreen(
    uiState: FolderUiState,
    fileActionCallbacks: FileActionCallbacks,
    onBackClick: () -> Unit,
    onNavigateHome: () -> Unit,
    onNavigateBrowse: () -> Unit,
    onNavigateToDirectory: (String) -> Unit,
    onNewFolderClick: (String) -> Unit,
    onNewFileClick: (String) -> Unit,
    onRefresh: () -> Unit,
    onToggleSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onEnterSelection: (FileItem) -> Unit,
    onToggleSelection: (FileItem) -> Unit,
    onToggleGroupSelection: (List<FileItem>) -> Unit = {},
    onSelectAllToggle: () -> Unit,
    onClearSelection: () -> Unit,
    onToggleViewMode: () -> Unit,
    onSetSortBy: (SortField) -> Unit,
    onToggleShowHidden: () -> Unit,
    onSelectFolderFilter: (String?) -> Unit = {},
    listScrollPosition: PersistedScrollPosition = remember { PersistedScrollPosition() },
    gridScrollPosition: PersistedScrollPosition = remember { PersistedScrollPosition() },
    scrollResetVersion: Int = 0,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val openSettings = com.example.files.core.designsystem.LocalOpenSettings.current
    val haptics = rememberHaptics()
    val numberFormat = remember { NumberFormat.getIntegerInstance() }
    val internalRoot = remember { Environment.getExternalStorageDirectory().absolutePath }

    var moreMenuExpanded by remember { mutableStateOf(false) }
    var sortSheetOpen by remember { mutableStateOf(false) }

    val isSelectionMode = uiState.selectedItems.isNotEmpty()
    val isGrid = uiState.settings.folderView == FolderViewMode.GRID

    val modeKey = remember(uiState.mode) {
        when (val m = uiState.mode) {
            is FolderMode.Directory -> "dir:${m.path}"
            is FolderMode.Category -> "cat:${m.category.name}"
            FolderMode.Recent -> "recent"
            null -> "loading"
        }
    }

    val hasContentItems = !uiState.isLoading && uiState.sortedItems.isNotEmpty()
    val listState = rememberPersistedLazyListState(
        saved = listScrollPosition,
        hasItems = hasContentItems && !isGrid
    )
    val gridState = rememberPersistedLazyGridState(
        saved = gridScrollPosition,
        hasItems = hasContentItems && isGrid
    )

    val pageListStates = remember(modeKey) { mutableStateMapOf<String, LazyListState>() }
    val pageGridStates = remember(modeKey) { mutableStateMapOf<String, LazyGridState>() }

    var handledScrollResetVersion by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(scrollResetVersion) {
        if (scrollResetVersion > handledScrollResetVersion) {
            handledScrollResetVersion = scrollResetVersion
            listScrollPosition.reset()
            gridScrollPosition.reset()
            listState.scrollToItem(0, 0)
            gridState.scrollToItem(0, 0)
            pageListStates.values.forEach { it.scrollToItem(0, 0) }
            pageGridStates.values.forEach { it.scrollToItem(0, 0) }
        }
    }

    val activeFilterPath = if (uiState.mode is FolderMode.Category && uiState.folderFilters.isNotEmpty()) {
        uiState.selectedFolderFilterPath
    } else {
        null
    }
    val activeListState = activeFilterPath?.let { pageListStates[it] } ?: listState
    val activeGridState = activeFilterPath?.let { pageGridStates[it] } ?: gridState
    val isScrolled by remember(isGrid, activeListState, activeGridState) {
        derivedStateOf {
            if (isGrid) {
                activeGridState.firstVisibleItemIndex > 0 || activeGridState.firstVisibleItemScrollOffset > 6
            } else {
                activeListState.firstVisibleItemIndex > 0 || activeListState.firstVisibleItemScrollOffset > 6
            }
        }
    }

    BackHandler(enabled = uiState.isSearchOpen || isSelectionMode) {
        when {
            uiState.isSearchOpen -> onCloseSearch()
            isSelectionMode -> onClearSelection()
        }
    }

    val baseScreenTitle = remember(uiState.mode, internalRoot) {
        when (val m = uiState.mode) {
            is FolderMode.Category -> m.category.displayName
            FolderMode.Recent -> "Recent"
            is FolderMode.Directory -> {
                if (m.path == internalRoot) {
                    "Internal storage"
                } else {
                    File(m.path).name.ifBlank { m.path }
                }
            }
            null -> ""
        }
    }

    val heroTint = when (val m = uiState.mode) {
        is FolderMode.Category -> colors.colorForCategory(m.category)
        FolderMode.Recent -> colors.accent
        is FolderMode.Directory -> {
            val topSegment = resolveTopFolderSegment(m.path, internalRoot)
            colors.colorForRootFolderName(topSegment)
        }
        null -> colors.folderColor
    }

    val headerSubtitle = remember(uiState.sortedItems, uiState.isLoading, uiState.computedTotalBytes, uiState.mode, internalRoot) {
        if (uiState.isLoading && uiState.sortedItems.isEmpty()) {
            null
        } else if (uiState.sortedItems.isEmpty()) {
            "Empty"
        } else {
            val m = uiState.mode
            val isInternalRoot = m is FolderMode.Directory &&
                m.path.trimEnd('/') == internalRoot.trimEnd('/')
            val folders = uiState.sortedItems.count { it.isDirectory }
            val files = uiState.sortedItems.count { !it.isDirectory }
            val fileBytes = uiState.sortedItems.filter { !it.isDirectory }.sumOf { it.sizeBytes }
            val itemSum = uiState.sortedItems.sumOf { it.sizeBytes }
            val totalBytes = (uiState.computedTotalBytes ?: itemSum).coerceAtLeast(itemSum)
            if (isInternalRoot) {
                buildList {
                    if (folders > 0) {
                        add("${numberFormat.format(folders)} ${if (folders == 1) "folder" else "folders"}")
                    }
                    if (files > 0 || folders == 0) {
                        add("${numberFormat.format(files)} ${if (files == 1) "file" else "files"}")
                    }
                    if (totalBytes > 0L) add(FileFormatters.formatBytes(totalBytes))
                }.joinToString(" · ")
            } else if (files > 0) {
                buildList {
                    add("${numberFormat.format(files)} ${if (files == 1) "file" else "files"}")
                    if (fileBytes > 0L) add(FileFormatters.formatBytes(fileBytes))
                }.joinToString(" · ")
            } else {
                buildList {
                    add("${numberFormat.format(folders)} ${if (folders == 1) "folder" else "folders"}")
                    if (totalBytes > 0L) add(FileFormatters.formatBytes(totalBytes))
                }.joinToString(" · ")
            }
        }
    }

    val breadcrumbs = remember(uiState.mode, internalRoot) {
        buildBreadcrumbs(
            mode = uiState.mode,
            internalRoot = internalRoot,
            onNavigateHome = onNavigateHome,
            onNavigateBrowse = onNavigateBrowse,
            onNavigateToDirectory = onNavigateToDirectory
        )
    }

    val allSelected = uiState.sortedItems.isNotEmpty() &&
        uiState.selectedPaths.size == uiState.sortedItems.size

    val directoryModePath = (uiState.mode as? FolderMode.Directory)?.path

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
        if (uiState.sortedItems.isNotEmpty() || isSelectionMode) {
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
        if (directoryModePath != null) {
            val clip = uiState.clipboard
            if (clip != null && clip.items.isNotEmpty()) {
                add(
                    PopupMenuAction(
                        label = "Paste (${clip.items.size})",
                        onClick = { fileActionCallbacks.onPasteHere() }
                    )
                )
            }
            add(
                PopupMenuAction(
                    label = stringResource(R.string.action_new_folder),
                    onClick = { onNewFolderClick(directoryModePath) }
                )
            )
            add(
                PopupMenuAction(
                    label = stringResource(R.string.action_new_file),
                    onClick = { onNewFileClick(directoryModePath) }
                )
            )
        }
        add(
            PopupMenuAction(
                label = stringResource(R.string.action_refresh),
                onClick = onRefresh
            )
        )
        add(
            PopupMenuAction(
                label = stringResource(R.string.settings_show_hidden),
                isChecked = uiState.settings.showHiddenFiles,
                onClick = onToggleShowHidden
            )
        )
        if (directoryModePath != null) {
            add(
                PopupMenuAction(
                    label = stringResource(R.string.action_copy_path),
                    onClick = { fileActionCallbacks.onCopyPath(directoryModePath) }
                )
            )
        }
        add(
            PopupMenuAction(
                label = "Settings",
                onClick = openSettings
            )
        )
    }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val hasBottomBar = isSelectionMode || (directoryModePath != null && uiState.clipboard != null)
    val navBarBottom = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPadding = (if (isLandscape) 40.dp else 68.dp) + navBarBottom

    var moreSelectionMenuExpanded by remember { mutableStateOf(false) }
    val currentSelectionActions = remember(uiState.selectedItems, fileActionCallbacks) {
        FileMenuBuilder.buildStandardSelectionBarActions(uiState.selectedItems, fileActionCallbacks)
    }
    val currentSelectionMoreActions = remember(uiState.selectedItems, allSelected, fileActionCallbacks) {
        FileMenuBuilder.buildSelectionMoreActions(
            selectedItems = uiState.selectedItems,
            allSelected = allSelected,
            onSelectAllToggle = onSelectAllToggle,
            callbacks = fileActionCallbacks
        )
    }
    var lastSelectionActions by remember { mutableStateOf<List<SelectionBarAction>>(emptyList()) }
    var lastSelectionMoreActions by remember { mutableStateOf<List<PopupMenuAction>>(emptyList()) }
    if (currentSelectionActions.isNotEmpty()) {
        lastSelectionActions = currentSelectionActions
    }
    if (currentSelectionMoreActions.isNotEmpty()) {
        lastSelectionMoreActions = currentSelectionMoreActions
    }
    val displaySelectionActions = if (currentSelectionActions.isNotEmpty()) {
        currentSelectionActions
    } else if (lastSelectionActions.isNotEmpty()) {
        lastSelectionActions
    } else {
        FileMenuBuilder.buildStandardSelectionBarActions(
            listOf(FileItem(id = "", name = "item", path = "", parentPath = "", isDirectory = false, sizeBytes = 0L, lastModifiedMs = 0L)),
            fileActionCallbacks
        )
    }
    val displaySelectionMoreActions = if (currentSelectionMoreActions.isNotEmpty()) currentSelectionMoreActions else lastSelectionMoreActions

    val listBackdrop = rememberLayerBackdrop()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            StickyScreenTopBar(
                title = if (isSelectionMode) "${uiState.selectedItems.size} selected" else baseScreenTitle,
                subtitle = headerSubtitle,
                heroTintColor = heroTint,
                isScrolled = isScrolled,
                isSelectionMode = isSelectionMode,
                heroKey = modeKey,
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
                placeholder = if (baseScreenTitle.isNotBlank()) "Search in $baseScreenTitle" else "Search here",
                isParentStuck = isScrolled,
                onQueryChange = onSearchQueryChange,
                onClear = { onSearchQueryChange("") },
                onClose = onCloseSearch
            )

            val showCategoryFolderChips = uiState.mode is FolderMode.Category && uiState.folderFilters.isNotEmpty()
            val selectedTabIndex = remember(uiState.selectedFolderFilterPath, uiState.folderFilters) {
                val p = uiState.selectedFolderFilterPath
                if (p == null) 0 else (uiState.folderFilters.indexOfFirst { it.path == p } + 1).coerceAtLeast(0)
            }
            if (showCategoryFolderChips) {
                val chipRowState = rememberLazyListState()
                LaunchedEffect(selectedTabIndex) {
                    chipRowState.animateScrollToItem(selectedTabIndex)
                }
                LazyRow(
                    state = chipRowState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, top = 2.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "all_folders") {
                        FilesFilterChip(
                            label = "All",
                            selected = uiState.selectedFolderFilterPath == null,
                            showBorder = false,
                            height = 38.dp,
                            onClick = { onSelectFolderFilter(null) }
                        )
                    }
                    items(uiState.folderFilters, key = { it.path }) { folderFilter ->
                        val isSelected = uiState.selectedFolderFilterPath == folderFilter.path
                        FilesFilterChip(
                            label = folderFilter.label,
                            selected = isSelected,
                            showBorder = false,
                            height = 38.dp,
                            onClick = {
                                onSelectFolderFilter(if (isSelected) null else folderFilter.path)
                            }
                        )
                    }
                }
            } else if (breadcrumbs.isNotEmpty()) {
                BreadcrumbTrail(
                    crumbs = breadcrumbs,
                    modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(listBackdrop)
                        .background(colors.bg)
                ) {
                    when {
                    uiState.isLoading && uiState.rawItems.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = 8.dp)
                        ) {
                            FilesSkeletonList(rowCount = 7)
                        }
                    }

                    uiState.errorMessage != null && uiState.rawItems.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                        ) {
                            FilesEmptyState(
                                icon = FilesIcons.Folder,
                                title = "Couldn’t open folder",
                                subtitle = uiState.errorMessage,
                                actionButtonText = stringResource(R.string.action_refresh),
                                onActionClick = onRefresh
                            )
                        }
                    }

                    uiState.sortedItems.isEmpty() && !showCategoryFolderChips -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                        ) {
                            if (uiState.isSearchOpen && uiState.inScreenQuery.isNotBlank()) {
                                FilesEmptyState(
                                    icon = FilesIcons.Search,
                                    title = stringResource(R.string.search_no_results),
                                    subtitle = "Nothing matches “${uiState.inScreenQuery.trim()}”."
                                )
                            } else {
                                when (val m = uiState.mode) {
                                    is FolderMode.Category -> FilesEmptyState(
                                        icon = FilesIcons.iconForCategory(m.category),
                                        title = stringResource(R.string.cat_empty_title),
                                        subtitle = stringResource(R.string.cat_empty_body)
                                    )

                                    FolderMode.Recent -> FilesEmptyState(
                                        icon = FilesIcons.ClockRecent,
                                        title = stringResource(R.string.home_recent_empty_title),
                                        subtitle = stringResource(R.string.home_recent_empty_body)
                                    )

                                    else -> FilesEmptyState(
                                        icon = FilesIcons.Folder,
                                        title = stringResource(R.string.folder_empty_title),
                                        subtitle = stringResource(R.string.folder_empty_body)
                                    )
                                }
                            }
                        }
                    }

                    showCategoryFolderChips -> {
                        val pageCount = 1 + uiState.folderFilters.size
                        val pagerState = rememberPagerState(
                            initialPage = selectedTabIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0)),
                            pageCount = { pageCount }
                        )
                        var pendingProgrammaticPage by remember { mutableStateOf<Int?>(null) }
                        LaunchedEffect(selectedTabIndex, pageCount) {
                            val target = selectedTabIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                            if (pagerState.currentPage != target) {
                                pendingProgrammaticPage = target
                                try {
                                    pagerState.animateScrollToPage(target)
                                } finally {
                                    if (pendingProgrammaticPage == target) {
                                        pendingProgrammaticPage = null
                                    }
                                }
                            }
                        }
                        LaunchedEffect(pagerState.currentPage) {
                            val current = pagerState.currentPage
                            if (pendingProgrammaticPage == null && current != selectedTabIndex) {
                                val targetPath = if (current == 0) null else uiState.folderFilters.getOrNull(current - 1)?.path
                                onSelectFolderFilter(targetPath)
                            }
                        }
                        val listTopPadding = if (breadcrumbs.isNotEmpty() || showCategoryFolderChips) 2.dp else 6.dp
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize()
                        ) { page ->
                            val filter = if (page == 0) null else uiState.folderFilters.getOrNull(page - 1)
                            val filterPrefix = filter?.path?.let { "$it/" }
                            val pageItems = if (page == 0) {
                                uiState.allSortedItems
                            } else if (filterPrefix == null) {
                                emptyList()
                            } else {
                                remember(uiState.allSortedItems, filterPrefix) {
                                    uiState.allSortedItems.filter { it.path.startsWith(filterPrefix) }
                                }
                            }
                            val totalCountForPage = if (page == 0) {
                                uiState.allSortedItems.size
                            } else {
                                filter?.count ?: pageItems.size
                            }
                            val pageListState = if (page == 0) {
                                listState
                            } else {
                                val key = filter?.path ?: "page_$page"
                                pageListStates.getOrPut(key) { LazyListState() }
                            }
                            val pageGridState = if (page == 0) {
                                gridState
                            } else {
                                val key = filter?.path ?: "page_$page"
                                pageGridStates.getOrPut(key) { LazyGridState() }
                            }
                            FolderItemsBody(
                                pageItems = pageItems,
                                totalCountForPage = totalCountForPage,
                                uiState = uiState,
                                isGrid = isGrid,
                                isLandscape = isLandscape,
                                isSelectionMode = isSelectionMode,
                                listState = pageListState,
                                gridState = pageGridState,
                                topPadding = listTopPadding,
                                bottomPadding = bottomPadding,
                                directoryModePath = directoryModePath,
                                internalRoot = internalRoot,
                                numberFormat = numberFormat,
                                fileActionCallbacks = fileActionCallbacks,
                                onNavigateToDirectory = onNavigateToDirectory,
                                onEnterSelection = onEnterSelection,
                                onToggleSelection = onToggleSelection,
                                onToggleGroupSelection = onToggleGroupSelection
                            )
                        }
                    }

                    else -> {
                        val listTopPadding = if (breadcrumbs.isNotEmpty() || showCategoryFolderChips) 2.dp else 6.dp
                        FolderItemsBody(
                            pageItems = uiState.sortedItems,
                            totalCountForPage = uiState.visibleTotalCount,
                            uiState = uiState,
                            isGrid = isGrid,
                            isLandscape = isLandscape,
                            isSelectionMode = isSelectionMode,
                            listState = listState,
                            gridState = gridState,
                            topPadding = listTopPadding,
                            bottomPadding = bottomPadding,
                            directoryModePath = directoryModePath,
                            internalRoot = internalRoot,
                            numberFormat = numberFormat,
                            fileActionCallbacks = fileActionCallbacks,
                            onNavigateToDirectory = onNavigateToDirectory,
                            onEnterSelection = onEnterSelection,
                            onToggleSelection = onToggleSelection,
                            onToggleGroupSelection = onToggleGroupSelection
                        )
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

        // Floating Selection Bar (`#selbar`)
        LaunchedEffect(uiState.clipboard) {
            if (uiState.clipboard != null && isSelectionMode) {
                onClearSelection()
            }
        }
        val setSelectionBarVisible = com.example.files.core.designsystem.LocalSetSelectionBarVisible.current
        DisposableEffect(isSelectionMode) {
            setSelectionBarVisible(isSelectionMode)
            onDispose { setSelectionBarVisible(false) }
        }
        val isMiniPlayerVisible = LocalMiniPlayerVisible.current
        val selectionBarBottomPadding by androidx.compose.animation.core.animateDpAsState(
            targetValue = when {
                isLandscape -> 14.dp
                isMiniPlayerVisible -> 96.dp
                else -> 14.dp
            },
            label = "selectionBarBottomPadding"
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
                .imePadding()
                .padding(start = 14.dp, end = 14.dp, bottom = selectionBarBottomPadding)
        ) {
            val isDark = colors.isDark
            val outlineBrush = Brush.linearGradient(
                colors = if (isDark) {
                    listOf(Color.White.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.20f))
                } else {
                    listOf(Color.White.copy(alpha = 0.90f), Color.Black.copy(alpha = 0.16f))
                }
            )
            val deleteAction = displaySelectionActions.firstOrNull { it.isDestructive }
            val pillActions = displaySelectionActions.filterNot { it.isDestructive }
            com.example.files.core.designsystem.component.FilesFloatingSelectionToolbar(
                onDelete = deleteAction?.onClick
            ) {
                val hasMore = displaySelectionMoreActions.isNotEmpty()
                val totalButtons = pillActions.size + if (hasMore) 1 else 0
                pillActions.forEachIndexed { idx, act ->
                    val pos = when {
                        totalButtons <= 1 -> com.example.files.core.designsystem.component.TopBarActionPosition.SINGLE
                        idx == 0 -> com.example.files.core.designsystem.component.TopBarActionPosition.FIRST
                        idx == totalButtons - 1 -> com.example.files.core.designsystem.component.TopBarActionPosition.LAST
                        else -> com.example.files.core.designsystem.component.TopBarActionPosition.MIDDLE
                    }
                    com.example.files.core.designsystem.component.FilesFloatingSelectionAction(
                        icon = act.icon,
                        label = act.label,
                        tint = colors.ink,
                        isDestructive = false,
                        position = pos,
                        onClick = act.onClick
                    )
                }
                if (hasMore) {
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
                            actions = displaySelectionMoreActions
                        )
                    }
                }
            }
        }

        val dirPathForCreate = (uiState.mode as? FolderMode.Directory)?.path
        var createPillExpanded by remember(dirPathForCreate) { mutableStateOf(false) }
        val setCreatePillExpanded = com.example.files.core.designsystem.LocalSetCreatePillExpanded.current
        val isMusicPillExpanded = com.example.files.core.designsystem.LocalMusicPillExpanded.current
        DisposableEffect(createPillExpanded) {
            setCreatePillExpanded(createPillExpanded)
            onDispose { setCreatePillExpanded(false) }
        }
        LaunchedEffect(isSelectionMode) {
            if (isSelectionMode) createPillExpanded = false
        }
        AnimatedVisibility(
            visible = dirPathForCreate != null &&
                uiState.settings.showCreatePill &&
                !isSelectionMode &&
                uiState.clipboard == null,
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
            if (dirPathForCreate != null) {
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
                                .wrapContentWidth()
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
                                        onNewFolderClick(dirPathForCreate)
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
                                    style = FilesTypography.emphasized.labelLarge.copy(fontSize = 13.sp),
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
                                        onNewFileClick(dirPathForCreate)
                                    }
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = FilesIcons.Documents,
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
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { createPillExpanded = false },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = FilesIcons.Close,
                                    contentDescription = "Close",
                                    tint = colors.accentInk.copy(alpha = 0.85f),
                                    modifier = Modifier.size(16.dp)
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

@Composable
private fun FolderItemsBody(
    pageItems: List<FileItem>,
    totalCountForPage: Int,
    uiState: FolderUiState,
    isGrid: Boolean,
    isLandscape: Boolean,
    isSelectionMode: Boolean,
    listState: LazyListState,
    gridState: LazyGridState,
    topPadding: Dp,
    bottomPadding: Dp,
    directoryModePath: String?,
    internalRoot: String,
    numberFormat: NumberFormat,
    fileActionCallbacks: FileActionCallbacks,
    onNavigateToDirectory: (String) -> Unit,
    onEnterSelection: (FileItem) -> Unit,
    onToggleSelection: (FileItem) -> Unit,
    onToggleGroupSelection: (List<FileItem>) -> Unit
) {
    val colors = FilesTheme.colors
    val openSettings = com.example.files.core.designsystem.LocalOpenSettings.current
    val haptics = rememberHaptics()
    if (pageItems.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            if (uiState.isSearchOpen && uiState.inScreenQuery.isNotBlank()) {
                FilesEmptyState(
                    icon = FilesIcons.Search,
                    title = stringResource(R.string.search_no_results),
                    subtitle = "Nothing matches “${uiState.inScreenQuery.trim()}”."
                )
            } else {
                when (val m = uiState.mode) {
                    is FolderMode.Category -> FilesEmptyState(
                        icon = FilesIcons.iconForCategory(m.category),
                        title = stringResource(R.string.cat_empty_title),
                        subtitle = stringResource(R.string.cat_empty_body)
                    )
                    FolderMode.Recent -> FilesEmptyState(
                        icon = FilesIcons.ClockRecent,
                        title = stringResource(R.string.home_recent_empty_title),
                        subtitle = stringResource(R.string.home_recent_empty_body)
                    )
                    else -> FilesEmptyState(
                        icon = FilesIcons.Folder,
                        title = stringResource(R.string.folder_empty_title),
                        subtitle = stringResource(R.string.folder_empty_body)
                    )
                }
            }
        }
        return
    }

    val isCategoryMode = uiState.mode is FolderMode.Category || uiState.mode is FolderMode.Recent
    val isDateSort = uiState.settings.sortBy == SortField.DATE_MODIFIED ||
        uiState.settings.sortBy == SortField.DATE_OLDEST
    val dateSections = remember(pageItems, isDateSort, uiState.settings.foldersFirst) {
        if (isDateSort) {
            groupItemsByDate(items = pageItems, foldersFirst = uiState.settings.foldersFirst)
        } else {
            listOf(DateSection(key = "all", label = null, items = pageItems))
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (!isGrid) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .autoHideBottomBarOnScroll(
                        enabled = uiState.settings.autoHideBottomBar,
                        canScrollForward = { listState.canScrollForward }
                    ),
                contentPadding = PaddingValues(
                    start = 18.dp,
                    end = 18.dp,
                    top = topPadding,
                    bottom = bottomPadding
                )
            ) {
                dateSections.forEachIndexed { sectionIndex, section ->
                    val sectionLabel = section.label
                    if (sectionLabel != null) {
                        item(key = "hdr_${section.key}", contentType = "date_header") {
                            val allSectionSelected = section.items.isNotEmpty() &&
                                section.items.all { it.path in uiState.selectedPaths }
                            DateSectionHeader(
                                label = sectionLabel,
                                isFirstSection = sectionIndex == 0,
                                isSelectionMode = isSelectionMode,
                                allSelected = allSectionSelected,
                                onToggleSelectAll = {
                                    haptics.selectionTick()
                                    onToggleGroupSelection(section.items)
                                }
                            )
                        }
                    }
                    val sectionTotal = section.items.size
                    itemsIndexed(
                        items = section.items,
                        key = { _, item -> item.path },
                        contentType = { _, item -> item.isDirectory }
                    ) { index, item ->
                        val displayTitle = FileFormatters.displayName(
                            rawName = item.name,
                            isDirectory = item.isDirectory,
                            showExtensions = uiState.settings.showFileExtensions
                        )
                        val subtitle = formatFolderRowSubtitle(
                            item = item,
                            sortBy = uiState.settings.sortBy,
                            showParentName = isCategoryMode,
                            numberFormat = numberFormat
                        )
                        val isSelected = item.path in uiState.selectedPaths
                        val rowMenu = if (isSelectionMode) {
                            emptyList()
                        } else {
                            FileMenuBuilder.buildRowMenuActions(
                                item = item,
                                isBookmarked = item.path in uiState.favoritePaths,
                                clipboard = uiState.clipboard,
                                canPasteIntoFolder = item.isDirectory,
                                callbacks = fileActionCallbacks
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .folderListCardItem(
                                    index = index,
                                    totalCount = sectionTotal,
                                    surfaceColor = if (colors.isDark) colors.track else colors.surface,
                                    borderColor = colors.line
                                )
                        ) {
                            FileListRow(
                                item = item,
                                title = displayTitle,
                                subtitle = subtitle,
                                showDivider = false,
                                isSelected = isSelected,
                                isSelectionMode = isSelectionMode,
                                onClick = {
                                    if (isSelectionMode) {
                                        haptics.selectionTick()
                                        onToggleSelection(item)
                                    } else if (item.isDirectory) {
                                        onNavigateToDirectory(item.path)
                                    } else {
                                        if (item.category == com.example.files.domain.model.FileCategory.IMAGES ||
                                            item.category == com.example.files.domain.model.FileCategory.VIDEOS ||
                                            item.category == com.example.files.domain.model.FileCategory.AUDIO
                                        ) {
                                            val mediaSiblings = pageItems.filter {
                                                !it.isDirectory && it.category == item.category
                                            }
                                            com.example.files.feature.fileops.MediaViewerQueue.setQueue(mediaSiblings)
                                        }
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
                                menuActions = rowMenu
                            )
                        }
                    }
                }

                item(key = "folder_footer_count") {
                    ShowingCountFooter(
                        shownCount = pageItems.size,
                        totalCount = totalCountForPage,
                        numberFormat = numberFormat
                    )
                }
            }
            if (uiState.settings.showScrollbar) {
                val isInternalRoot = directoryModePath == internalRoot
                val hasFirstDateHeader = dateSections.firstOrNull()?.label != null
                val listScrollbarTop = if (hasFirstDateHeader) 44.dp else 6.dp
                val dateBubbleFmt = remember { SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()) }
                FastScrollbar(
                    state = listState,
                    itemCount = pageItems.size,
                    contentPadding = PaddingValues(top = listScrollbarTop, bottom = bottomPadding + 44.dp),
                    labelForIndex = { idx ->
                        val entry = pageItems.getOrNull(idx)
                        if (isInternalRoot) {
                            entry?.name?.firstOrNull()?.uppercaseChar()?.toString() ?: ""
                        } else {
                            val ms = entry?.lastModifiedMs ?: 0L
                            if (ms > 0L) dateBubbleFmt.format(Date(ms)) else ""
                        }
                    }
                )
            }
        } else {
            LazyVerticalGrid(
                columns = if (isLandscape) GridCells.Adaptive(minSize = 160.dp) else GridCells.Fixed(2),
                state = gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .autoHideBottomBarOnScroll(
                        enabled = uiState.settings.autoHideBottomBar,
                        canScrollForward = { gridState.canScrollForward }
                    ),
                contentPadding = PaddingValues(
                    start = 18.dp,
                    end = 18.dp,
                    top = 6.dp,
                    bottom = bottomPadding
                ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                dateSections.forEach { section ->
                    val sectionLabel = section.label
                    if (sectionLabel != null) {
                        item(
                            key = "hdr_${section.key}",
                            span = { GridItemSpan(maxLineSpan) },
                            contentType = "date_header"
                        ) {
                            val allSectionSelected = section.items.isNotEmpty() &&
                                section.items.all { it.path in uiState.selectedPaths }
                            DateSectionHeader(
                                label = sectionLabel,
                                isSelectionMode = isSelectionMode,
                                allSelected = allSectionSelected,
                                onToggleSelectAll = {
                                    haptics.selectionTick()
                                    onToggleGroupSelection(section.items)
                                }
                            )
                        }
                    }
                    items(
                        items = section.items,
                        key = { it.path },
                        contentType = { it.isDirectory }
                    ) { item ->
                        val displayTitle = FileFormatters.displayName(
                            rawName = item.name,
                            isDirectory = item.isDirectory,
                            showExtensions = uiState.settings.showFileExtensions
                        )
                        val subtitle = formatFolderRowSubtitle(
                            item = item,
                            sortBy = uiState.settings.sortBy,
                            showParentName = isCategoryMode,
                            numberFormat = numberFormat
                        )
                        val isSelected = item.path in uiState.selectedPaths

                        FileGridCard(
                            item = item,
                            title = displayTitle,
                            subtitle = subtitle,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            onClick = {
                                if (isSelectionMode) {
                                    haptics.selectionTick()
                                    onToggleSelection(item)
                                } else if (item.isDirectory) {
                                    onNavigateToDirectory(item.path)
                                } else {
                                    if (item.category == com.example.files.domain.model.FileCategory.IMAGES ||
                                        item.category == com.example.files.domain.model.FileCategory.VIDEOS ||
                                        item.category == com.example.files.domain.model.FileCategory.AUDIO
                                    ) {
                                        val mediaSiblings = pageItems.filter {
                                            !it.isDirectory && it.category == item.category
                                        }
                                        com.example.files.feature.fileops.MediaViewerQueue.setQueue(mediaSiblings)
                                    }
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

                item(
                    key = "grid_footer_count",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    ShowingCountFooter(
                        shownCount = pageItems.size,
                        totalCount = totalCountForPage,
                        numberFormat = numberFormat
                    )
                }
            }
            if (uiState.settings.showScrollbar) {
                val isInternalRoot = directoryModePath == internalRoot
                val hasFirstDateHeader = dateSections.firstOrNull()?.label != null
                val gridScrollbarTop = if (hasFirstDateHeader) 44.dp else 6.dp
                val dateBubbleFmt = remember { SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()) }
                FastScrollbar(
                    state = gridState,
                    itemCount = pageItems.size,
                    columns = if (isLandscape) 3 else 2,
                    contentPadding = PaddingValues(top = gridScrollbarTop, bottom = bottomPadding + 44.dp),
                    labelForIndex = { idx ->
                        val entry = pageItems.getOrNull(idx)
                        if (isInternalRoot) {
                            entry?.name?.firstOrNull()?.uppercaseChar()?.toString() ?: ""
                        } else {
                            val ms = entry?.lastModifiedMs ?: 0L
                            if (ms > 0L) dateBubbleFmt.format(Date(ms)) else ""
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun ShowingCountFooter(
    shownCount: Int,
    totalCount: Int,
    numberFormat: NumberFormat
) {
    val colors = FilesTheme.colors
    val openSettings = com.example.files.core.designsystem.LocalOpenSettings.current
    val effectiveTotal = totalCount.coerceAtLeast(shownCount)
    Text(
        text = "Showing ${numberFormat.format(shownCount)} of ${numberFormat.format(effectiveTotal)} items",
        style = FilesTypography.bodySmall,
        color = colors.mute,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp, bottom = 4.dp)
    )
}

private fun resolveTopFolderSegment(path: String, internalRoot: String): String {
    val normalized = path.trimEnd('/')
    val rootNorm = internalRoot.trimEnd('/')
    if (normalized.startsWith("$rootNorm/")) {
        return normalized.removePrefix("$rootNorm/").substringBefore('/')
    }
    return File(normalized).name
}

private fun buildBreadcrumbs(
    mode: FolderMode?,
    internalRoot: String,
    onNavigateHome: () -> Unit,
    onNavigateBrowse: () -> Unit,
    onNavigateToDirectory: (String) -> Unit
): List<BreadcrumbCrumb> {
    return when (mode) {
        null -> emptyList()
        is FolderMode.Category -> emptyList()

        FolderMode.Recent -> listOf(
            BreadcrumbCrumb(label = "Home", isCurrent = false, onClick = onNavigateHome),
            BreadcrumbCrumb(label = "Recent", isCurrent = true, onClick = {})
        )

        is FolderMode.Directory -> {
            val normalizedPath = mode.path.trimEnd('/').ifEmpty { "/" }
            val normalizedInternal = internalRoot.trimEnd('/')
            buildList {
                add(BreadcrumbCrumb(label = "Home", isCurrent = false, onClick = onNavigateHome))

                if (normalizedPath == normalizedInternal || normalizedPath.startsWith("$normalizedInternal/")) {
                    val relative = normalizedPath.removePrefix(normalizedInternal).trim('/')
                    val segments = if (relative.isEmpty()) emptyList() else relative.split('/')
                    add(
                        BreadcrumbCrumb(
                            label = "Internal storage",
                            isCurrent = segments.isEmpty(),
                            onClick = { onNavigateToDirectory(normalizedInternal) }
                        )
                    )
                    var running = normalizedInternal
                    segments.forEachIndexed { idx, seg ->
                        running = "$running/$seg"
                        val targetPath = running
                        add(
                            BreadcrumbCrumb(
                                label = seg,
                                isCurrent = idx == segments.lastIndex,
                                onClick = { onNavigateToDirectory(targetPath) }
                            )
                        )
                    }
                } else {
                    val parts = normalizedPath.trim('/').split('/').filter { it.isNotEmpty() }
                    if (parts.size >= 2 && parts[0] == "storage") {
                        val volRoot = "/storage/${parts[1]}"
                        val subSegments = parts.drop(2)
                        add(
                            BreadcrumbCrumb(
                                label = parts[1],
                                isCurrent = subSegments.isEmpty(),
                                onClick = { onNavigateToDirectory(volRoot) }
                            )
                        )
                        var running = volRoot
                        subSegments.forEachIndexed { idx, seg ->
                            running = "$running/$seg"
                            val targetPath = running
                            add(
                                BreadcrumbCrumb(
                                    label = seg,
                                    isCurrent = idx == subSegments.lastIndex,
                                    onClick = { onNavigateToDirectory(targetPath) }
                                )
                            )
                        }
                    } else {
                        var running = ""
                        parts.forEachIndexed { idx, seg ->
                            running = "$running/$seg"
                            val targetPath = running
                            add(
                                BreadcrumbCrumb(
                                    label = seg,
                                    isCurrent = idx == parts.lastIndex,
                                    onClick = { onNavigateToDirectory(targetPath) }
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatFolderRowSubtitle(
    item: FileItem,
    sortBy: SortField,
    showParentName: Boolean,
    numberFormat: NumberFormat
): String {
    if (item.isDirectory) {
        val countLabel = when (val c = item.childCount) {
            null -> "Folder"
            0 -> "Empty"
            1 -> "1 item"
            else -> "${numberFormat.format(c)} items"
        }
        val secondary = if ((sortBy == SortField.SIZE || sortBy == SortField.SIZE_SMALLEST) && item.sizeBytes > 0L) {
            FileFormatters.formatBytes(item.sizeBytes)
        } else {
            FileFormatters.formatRelativeTime(item.lastModifiedMs)
        }
        return "$countLabel · $secondary"
    }

    val sizeText = FileFormatters.formatBytes(item.sizeBytes)
    val timeText = FileFormatters.formatRelativeTime(item.lastModifiedMs)
    return if (showParentName && item.parentDisplayName.isNotBlank()) {
        "${item.parentDisplayName} · $sizeText · $timeText"
    } else {
        "$sizeText · $timeText"
    }
}

@Composable
internal fun Modifier.folderListCardItem(
    index: Int,
    totalCount: Int,
    surfaceColor: Color,
    borderColor: Color,
    cornerRadius: Dp = 24.dp,
    innerCornerRadius: Dp = 6.dp
): Modifier {
    val shape = when {
        totalCount <= 1 -> RoundedCornerShape(cornerRadius)
        index == 0 -> RoundedCornerShape(
            topStart = cornerRadius,
            topEnd = cornerRadius,
            bottomStart = innerCornerRadius,
            bottomEnd = innerCornerRadius
        )
        index == totalCount - 1 -> RoundedCornerShape(
            topStart = innerCornerRadius,
            topEnd = innerCornerRadius,
            bottomStart = cornerRadius,
            bottomEnd = cornerRadius
        )
        else -> RoundedCornerShape(innerCornerRadius)
    }
    return this
        .padding(bottom = if (index < totalCount - 1) 2.5.dp else 0.dp)
        .m3Card(
            shape = shape,
            elevation = 2.dp,
            containerColor = surfaceColor,
            borderColor = Color.Transparent
        )
}

private data class DateSection(
    val key: String,
    val label: String?,
    val items: List<FileItem>
)

private fun groupItemsByDate(
    items: List<FileItem>,
    foldersFirst: Boolean
): List<DateSection> {
    if (items.isEmpty()) return emptyList()
    val nowCal = Calendar.getInstance()
    val currentYear = nowCal.get(Calendar.YEAR)
    val todayDay = nowCal.get(Calendar.DAY_OF_YEAR)

    val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    val yesterdayYear = yesterdayCal.get(Calendar.YEAR)
    val yesterdayDay = yesterdayCal.get(Calendar.DAY_OF_YEAR)

    val sameYearFmt = SimpleDateFormat("EEE d MMM", Locale.getDefault())
    val olderYearFmt = SimpleDateFormat("EEE d MMM yyyy", Locale.getDefault())
    val itemCal = Calendar.getInstance()

    val sections = ArrayList<DateSection>()
    var currentKey: String? = null
    var currentLabel: String? = null
    var currentBucket = ArrayList<FileItem>()

    for (item in items) {
        val (key, label) = if (foldersFirst && item.isDirectory) {
            "folders" to "Folders"
        } else {
            itemCal.timeInMillis = item.lastModifiedMs
            val y = itemCal.get(Calendar.YEAR)
            val d = itemCal.get(Calendar.DAY_OF_YEAR)
            val k = "$y-$d"
            val l = when {
                y == currentYear && d == todayDay -> "Today"
                y == yesterdayYear && d == yesterdayDay -> "Yesterday"
                y == currentYear -> sameYearFmt.format(Date(item.lastModifiedMs))
                else -> olderYearFmt.format(Date(item.lastModifiedMs))
            }
            k to l
        }
        if (key != currentKey) {
            if (currentBucket.isNotEmpty() && currentKey != null) {
                sections.add(DateSection(currentKey, currentLabel, currentBucket))
                currentBucket = ArrayList()
            }
            currentKey = key
            currentLabel = label
        }
        currentBucket.add(item)
    }
    if (currentBucket.isNotEmpty() && currentKey != null) {
        sections.add(DateSection(currentKey, currentLabel, currentBucket))
    }
    return sections
}

@Composable
private fun DateSectionHeader(
    label: String,
    isFirstSection: Boolean = false,
    isSelectionMode: Boolean,
    allSelected: Boolean,
    onToggleSelectAll: () -> Unit
) {
    val colors = FilesTheme.colors
    val openSettings = com.example.files.core.designsystem.LocalOpenSettings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 6.dp,
                end = 6.dp,
                top = if (isFirstSection) 2.dp else 14.dp,
                bottom = 8.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = FilesTypography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = colors.mute
        )
        Box(
            modifier = Modifier
                .size(28.dp)
                .then(
                    if (isSelectionMode) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onClick = onToggleSelectAll
                        )
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isSelectionMode) {
                CircularCheckbox(checked = allSelected)
            }
        }
    }
}
