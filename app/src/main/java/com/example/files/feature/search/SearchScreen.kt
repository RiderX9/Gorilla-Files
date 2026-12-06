package com.example.files.feature.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.component.FileListRow
import com.example.files.core.designsystem.component.FilesEmptyState
import com.example.files.core.designsystem.component.FilesFilterChip
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.core.designsystem.component.rememberPersistedLazyListState
import com.example.files.core.designsystem.m3Card
import com.example.files.core.designsystem.m3ListCardItem
import com.example.files.core.designsystem.pressScale
import com.example.files.domain.model.FileCategory
import com.example.files.feature.fileops.FileActionCallbacks
import com.example.files.feature.fileops.FileMenuBuilder

@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    fileActionCallbacks: FileActionCallbacks,
    onBackClick: () -> Unit,
    onOpenCategory: (FileCategory) -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
    onOpenTrash: () -> Unit = {},
    onOpenStorage: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SearchScreen(
        uiState = uiState,
        fileActionCallbacks = fileActionCallbacks,
        onBackClick = onBackClick,
        onQueryChange = viewModel::onQueryChange,
        onSelectCategory = viewModel::onSelectCategory,
        onSubmitSearch = viewModel::onSubmitSearch,
        onSelectRecentSearch = viewModel::onSelectRecentSearch,
        onRemoveRecentSearch = viewModel::onRemoveRecentSearch,
        onClearRecentSearches = viewModel::onClearRecentSearches,
        onOpenDownloads = onOpenDownloads,
        onOpenFavorites = onOpenFavorites,
        onOpenTrash = onOpenTrash,
        onOpenStorage = onOpenStorage,
        discoveryScrollPosition = viewModel.discoveryScrollPosition,
        resultsScrollPosition = viewModel.resultsScrollPosition,
        modifier = modifier
    )
}

@Composable
fun SearchScreen(
    uiState: SearchUiState,
    fileActionCallbacks: FileActionCallbacks,
    onBackClick: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSelectCategory: (FileCategory?) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onSelectRecentSearch: (String) -> Unit,
    onRemoveRecentSearch: (String) -> Unit = {},
    onClearRecentSearches: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
    onOpenTrash: () -> Unit = {},
    onOpenStorage: () -> Unit = {},
    discoveryScrollPosition: PersistedScrollPosition = remember { PersistedScrollPosition() },
    resultsScrollPosition: PersistedScrollPosition = remember { PersistedScrollPosition() },
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var didAutoFocus by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!didAutoFocus) {
            didAutoFocus = true
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    var localValue by remember {
        mutableStateOf(TextFieldValue(uiState.query, TextRange(uiState.query.length)))
    }
    LaunchedEffect(uiState.query) {
        if (uiState.query != localValue.text) {
            localValue = TextFieldValue(uiState.query, TextRange(uiState.query.length))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
    ) {
        // Header matching HomeScreen MD3 style
        Text(
            text = "Search",
            style = FilesTypography.headlineLarge.copy(
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.8).sp
            ),
            color = colors.ink,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 12.dp)
        )

        // Elevated MD3 56dp Search Bar Pill (no outer border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 12.dp)
                .height(56.dp)
                .m3Card(
                    shape = FilesShapes.Pill,
                    elevation = 2.dp,
                    containerColor = if (colors.isDark) colors.track else colors.surface
                )
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = FilesIcons.Search,
                contentDescription = null,
                tint = if (localValue.text.isNotEmpty()) colors.accent else colors.mute,
                modifier = Modifier.size(20.dp)
            )

            Spacer(Modifier.width(10.dp))

            BasicTextField(
                value = localValue,
                onValueChange = { newVal ->
                    localValue = newVal
                    if (newVal.text != uiState.query) {
                        onQueryChange(newVal.text)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                textStyle = FilesTypography.bodyLarge.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.accent),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        focusManager.clearFocus(force = true)
                        onSubmitSearch(localValue.text)
                    }
                ),
                decorationBox = { innerTextField ->
                    if (localValue.text.isEmpty()) {
                        Text(
                            text = "Search files, folders and apps…",
                            style = FilesTypography.bodyLarge,
                            color = colors.mute,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
            )

            if (localValue.text.isNotEmpty()) {
                val clearInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .pressScale(clearInteraction, pressedScale = 0.88f)
                        .clip(FilesShapes.Pill)
                        .clickable(
                            interactionSource = clearInteraction,
                            indication = LocalIndication.current
                        ) {
                            localValue = TextFieldValue("")
                            onQueryChange("")
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = FilesIcons.Close,
                        contentDescription = stringResource(R.string.cd_clear_search),
                        tint = colors.mute,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        AnimatedVisibility(visible = uiState.isIndexing) {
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

        val isBlankQuery = uiState.query.isBlank()
        val discoveryListState = rememberPersistedLazyListState(
            saved = discoveryScrollPosition,
            hasItems = isBlankQuery
        )
        val resultsListState = rememberPersistedLazyListState(
            saved = resultsScrollPosition,
            hasItems = !isBlankQuery && uiState.results.isNotEmpty()
        )

        if (uiState.query.isBlank()) {
            // files-home (2).html Discovery View: Shortcuts + Quick Access + Recent + Power Search Tips
            // (without repeating the Home tab's file-type categories)
            LazyColumn(
                state = discoveryListState,
                contentPadding = PaddingValues(top = 6.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // Recent Searches horizontal pill row at the top (matching GorillaGallery)
                if (uiState.recentSearches.isNotEmpty()) {
                    item {
                        RecentSearchesChipRow(
                            searches = uiState.recentSearches,
                            onClear = onClearRecentSearches,
                            onRemove = onRemoveRecentSearch,
                            onClick = onSelectRecentSearch
                        )
                    }
                }

                // Quick Locations grouped MD3 card
                item {
                    SearchGroupSection(
                        title = "Quick access"
                    ) {
                        val quickRows = listOf(
                            SearchGroupRowData(
                                title = "In Downloads",
                                subtitle = "Everything in your Downloads folder",
                                icon = FilesIcons.Downloads,
                                iconColor = colors.c1Green,
                                onClick = onOpenDownloads
                            ),
                            SearchGroupRowData(
                                title = "Favorites",
                                subtitle = "Your starred files and folders",
                                icon = FilesIcons.StarFilled,
                                iconColor = colors.c2Amber,
                                onClick = onOpenFavorites
                            ),
                            SearchGroupRowData(
                                title = "Internal storage",
                                subtitle = "Browse all device folders",
                                icon = FilesIcons.FolderFilled,
                                iconColor = colors.accent,
                                onClick = onOpenStorage
                            ),
                            SearchGroupRowData(
                                title = "Recycle bin",
                                subtitle = "Recently deleted items",
                                icon = FilesIcons.Trash,
                                iconColor = colors.danger,
                                onClick = onOpenTrash
                            )
                        )
                        SearchGroupedCard(rows = quickRows)
                    }
                }

                // Power Search Tips grouped MD3 card
                item {
                    SearchGroupSection(
                        title = "Power search tips"
                    ) {
                        val tipRows = listOf(
                            SearchGroupRowData(
                                title = ".pdf",
                                subtitle = "Find PDF documents by extension",
                                icon = FilesIcons.Documents,
                                iconColor = colors.c2Amber,
                                monospaceTitle = true,
                                onClick = {
                                    onQueryChange(".pdf")
                                    runCatching { focusRequester.requestFocus() }
                                }
                            ),
                            SearchGroupRowData(
                                title = ".mp4",
                                subtitle = "Find video clips by extension",
                                icon = FilesIcons.Videos,
                                iconColor = colors.c4Red,
                                monospaceTitle = true,
                                onClick = {
                                    onQueryChange(".mp4")
                                    runCatching { focusRequester.requestFocus() }
                                }
                            ),
                            SearchGroupRowData(
                                title = ".zip",
                                subtitle = "Find compressed archives",
                                icon = FilesIcons.Archives,
                                iconColor = colors.archiveNeutral,
                                monospaceTitle = true,
                                onClick = {
                                    onQueryChange(".zip")
                                    runCatching { focusRequester.requestFocus() }
                                }
                            )
                        )
                        SearchGroupedCard(rows = tipRows)
                    }
                }
            }
        } else {
            // Active Search: Dynamic Category Filter Chips + Results
            val allChipCategories = listOf(
                null to "All",
                FileCategory.IMAGES to "Images",
                FileCategory.VIDEOS to "Videos",
                FileCategory.AUDIO to "Audio",
                FileCategory.DOCUMENTS to "Documents",
                FileCategory.ARCHIVES to "Archives",
                FileCategory.APPS to "Apps"
            )
            val visibleChips = remember(uiState.availableCategories) {
                allChipCategories.filter { (cat, _) ->
                    cat == null || cat in uiState.availableCategories
                }
            }

            if (uiState.availableCategories.isNotEmpty() && visibleChips.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    visibleChips.forEach { (cat, label) ->
                        FilesFilterChip(
                            label = label,
                            selected = uiState.selectedCategory == cat,
                            showBorder = false,
                            onClick = { onSelectCategory(cat) }
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
            }

            if (uiState.results.isEmpty()) {
                FilesEmptyState(
                    icon = FilesIcons.Search,
                    title = "No results found",
                    subtitle = "No files or folders match \"${uiState.query}\""
                )
            } else {
                LazyColumn(
                    state = resultsListState,
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 120.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(uiState.results, key = { _, it -> it.path }) { index, item ->
                        val isFavorite = uiState.favoritePaths.contains(item.path)
                        val menuActions = FileMenuBuilder.buildRowMenuActions(
                            item = item,
                            isBookmarked = isFavorite,
                            clipboard = null,
                            canPasteIntoFolder = item.isDirectory,
                            callbacks = fileActionCallbacks
                        )

                        val highlightedTitle = remember(item.name, uiState.query) {
                            highlightSearchMatch(item.name, uiState.query, colors.accent)
                        }

                        val parentLabel = item.parentDisplayName.ifBlank { item.parentPath }
                        val resultSubtitle = if (item.isDirectory) {
                            "Folder · $parentLabel"
                        } else {
                            "${FileFormatters.formatBytes(item.sizeBytes)} · $parentLabel"
                        }
                        FileListRow(
                            item = item,
                            title = item.name,
                            subtitle = resultSubtitle,
                            showDivider = false,
                            highlightedTitle = highlightedTitle,
                            onClick = {
                                onSubmitSearch(uiState.query)
                                fileActionCallbacks.onOpenItem(item)
                            },
                            menuActions = menuActions,
                            modifier = Modifier.m3ListCardItem(index = index, totalCount = uiState.results.size)
                        )
                    }
                }
            }
        }
    }
}

private data class SearchGroupRowData(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val iconColor: Color,
    val monospaceTitle: Boolean = false,
    val onClick: () -> Unit
)

@Composable
private fun SearchGroupSection(
    title: String,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val colors = FilesTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = FilesTypography.titleLarge,
                color = colors.ink
            )
            if (!actionText.isNullOrBlank() && onAction != null) {
                val actionInteraction = remember { MutableInteractionSource() }
                Text(
                    text = actionText,
                    style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.seeAllAccent,
                    modifier = Modifier
                        .pressScale(actionInteraction, pressedScale = 0.92f)
                        .clip(FilesShapes.Pill)
                        .clickable(
                            interactionSource = actionInteraction,
                            indication = LocalIndication.current,
                            onClick = onAction
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        content()
    }
}

@Composable
private fun SearchGroupedCard(rows: List<SearchGroupRowData>) {
    val colors = FilesTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
    ) {
        rows.forEachIndexed { idx, row ->
            val interaction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .m3ListCardItem(index = idx, totalCount = rows.size)
                    .pressScale(interaction, pressedScale = 0.95f)
                    .clickable(
                        interactionSource = interaction,
                        indication = LocalIndication.current,
                        onClick = row.onClick
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(FilesShapes.IconTile)
                        .background(row.iconColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = row.icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(21.dp)
                    )
                }

                Spacer(Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = row.title,
                        style = if (row.monospaceTitle) {
                            FilesTypography.titleMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            FilesTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        },
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = row.subtitle,
                        style = FilesTypography.bodySmall,
                        color = colors.mute,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(8.dp))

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

private fun highlightSearchMatch(
    text: String,
    query: String,
    highlightColor: Color
): androidx.compose.ui.text.AnnotatedString {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return buildAnnotatedString { append(text) }

    val lowerText = text.lowercase(java.util.Locale.ROOT)
    val lowerQuery = trimmed.lowercase(java.util.Locale.ROOT)
    var startIndex = 0

    return buildAnnotatedString {
        while (startIndex < text.length) {
            val matchIndex = lowerText.indexOf(lowerQuery, startIndex)
            if (matchIndex < 0) {
                append(text.substring(startIndex))
                break
            }
            if (matchIndex > startIndex) {
                append(text.substring(startIndex, matchIndex))
            }
            withStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.Bold)) {
                append(text.substring(matchIndex, matchIndex + lowerQuery.length))
            }
            startIndex = matchIndex + lowerQuery.length
        }
    }
}

@Composable
private fun RecentSearchesChipRow(
    searches: List<String>,
    onClear: () -> Unit,
    onRemove: (String) -> Unit,
    onClick: (String) -> Unit
) {
    val colors = FilesTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "RECENT SEARCHES",
                style = FilesTypography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                ),
                color = colors.mute
            )
            val clearPillBg = if (colors.isDark) colors.track else colors.surface
            Box(
                modifier = Modifier
                    .pressScale(0.94f)
                    .clip(FilesShapes.Pill)
                    .background(clearPillBg)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClear)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Clear",
                    style = FilesTypography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.seeAllAccent
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            searches.forEach { search ->
                androidx.compose.runtime.key(search) {
                    val interactionSource = remember { MutableInteractionSource() }
                    val pillBg = if (colors.isDark) colors.track else colors.surface
                    Row(
                        modifier = Modifier
                            .pressScale(0.94f)
                            .clip(FilesShapes.Pill)
                            .background(pillBg)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = LocalIndication.current
                            ) { onClick(search) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = FilesIcons.ClockRecent,
                            contentDescription = null,
                            tint = colors.mute,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = search,
                            style = FilesTypography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(colors.ink.copy(alpha = 0.08f))
                                .clickable { onRemove(search) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = FilesIcons.Close,
                                contentDescription = "Remove recent search",
                                tint = colors.mute,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
