package com.example.files.feature.archive

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.m3Card
import com.example.files.core.designsystem.m3ListCardItem
import com.example.files.core.designsystem.pressScale
import com.example.files.core.designsystem.component.CircularCheckbox
import com.example.files.core.designsystem.component.FileTypeIconOrThumbnail
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.LocalBottomSheetDismiss
import com.example.files.core.designsystem.component.FilesEmptyState
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.FilesPromptField
import com.example.files.core.designsystem.component.FilesSkeletonList
import com.example.files.core.designsystem.component.PillButtonStyle
import com.example.files.core.designsystem.component.StickyScreenTopBar
import com.example.files.core.designsystem.component.TopBarActionIconButton
import com.example.files.core.designsystem.component.absorbSheetInnerOverscroll
import com.example.files.domain.model.ArchiveEntryItem
import com.example.files.domain.model.FileItem

@Composable
fun ArchiveViewerScreen(
    viewModel: ArchiveViewModel,
    onBackClick: () -> Unit,
    onShowToast: (String) -> Unit = {},
    onOpenDestinationFolder: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.userMessage.collect { msg ->
            onShowToast(msg)
        }
    }

    ArchiveViewerScreen(
        uiState = uiState,
        onBackClick = onBackClick,
        onNavigatePrefix = viewModel::navigateToPrefix,
        onNavigateUp = viewModel::navigateUp,
        onToggleSelection = viewModel::toggleSelection,
        onSelectAllVisible = viewModel::selectAllVisible,
        onClearSelection = viewModel::clearSelection,
        onExtractWithOptions = { destDir, putInNewFolder, openAfter ->
            val targetDir = viewModel.extractWithOptions(destDir, putInNewFolder)
            if (openAfter && targetDir != null) {
                onOpenDestinationFolder(targetDir)
            }
        },
        onSubmitPassword = viewModel::submitPassword,
        modifier = modifier
    )
}

@Composable
fun ArchiveViewerScreen(
    uiState: ArchiveUiState,
    onBackClick: () -> Unit,
    onNavigatePrefix: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onToggleSelection: (String) -> Unit,
    onSelectAllVisible: () -> Unit,
    onClearSelection: () -> Unit,
    onExtractWithOptions: (destDir: String, putInNewFolder: Boolean, openWhenDone: Boolean) -> Unit,
    onSubmitPassword: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val isRoot = uiState.currentPrefix.isEmpty()
    val hasSelection = uiState.selectedEntryPaths.isNotEmpty()
    val archiveFile = remember(uiState.archivePath) { File(uiState.archivePath) }
    val archiveBaseName = remember(uiState.archiveName) {
        uiState.archiveName.replace(Regex("\\.(tar\\.gz|[^.]+)$", RegexOption.IGNORE_CASE), "")
            .ifBlank { "Extracted" }
    }

    var destPath by remember(uiState.archivePath) {
        mutableStateOf(archiveFile.parent ?: Environment.getExternalStorageDirectory().absolutePath)
    }
    var putInNewFolder by remember { mutableStateOf(true) }
    var openWhenDone by remember { mutableStateOf(true) }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showExtractSheet by remember { mutableStateOf(false) }
    var showDestPickerSheet by remember { mutableStateOf(false) }
    var showDetailsSheet by remember { mutableStateOf(false) }

    BackHandler {
        when {
            hasSelection -> onClearSelection()
            !isRoot -> onNavigateUp()
            else -> onBackClick()
        }
    }

    var passwordInput by remember { mutableStateOf(TextFieldValue("")) }
    var passwordDialogOpen by remember(uiState.needsPasswordPrompt) { mutableStateOf(uiState.needsPasswordPrompt) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        StickyScreenTopBar(
            title = if (hasSelection) {
                "${uiState.selectedEntryPaths.size} selected"
            } else if (isRoot) {
                uiState.archiveName
            } else {
                uiState.currentPrefix.substringAfterLast('/')
            },
            subtitle = if (hasSelection) {
                FileFormatters.formatBytes(uiState.selectedBytes)
            } else {
                uiState.summary?.let { "${it.totalEntries} entries · ${it.formatLabel}" } ?: "Archive"
            },
            heroTintColor = colors.accent,
            isScrolled = false,
            wrapActionsInPill = true,
            onBackClick = {
                when {
                    hasSelection -> onClearSelection()
                    !isRoot -> onNavigateUp()
                    else -> onBackClick()
                }
            },
            actionsContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TopBarActionIconButton(
                        icon = Icons.Rounded.DoneAll,
                        contentDescription = "Select all",
                        onClick = onSelectAllVisible
                    )
                    Box {
                        TopBarActionIconButton(
                            icon = Icons.Rounded.MoreVert,
                            contentDescription = "More options",
                            onClick = { showMoreMenu = true }
                        )
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                            containerColor = colors.surface
                        ) {
                            val allVisibleSelected = uiState.visibleEntries.isNotEmpty() &&
                                uiState.visibleEntries.all { it.entryPath in uiState.selectedEntryPaths }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (allVisibleSelected) "Deselect all" else "Select all",
                                        color = colors.ink
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onSelectAllVisible()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Extract…", color = colors.ink) },
                                onClick = {
                                    showMoreMenu = false
                                    showExtractSheet = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Details", color = colors.ink) },
                                onClick = {
                                    showMoreMenu = false
                                    showDetailsSheet = true
                                }
                            )
                        }
                    }
                }
            }
        )

        // Breadcrumbs for Archive Folders
        ArchiveBreadcrumbBar(
            archiveName = uiState.archiveName,
            prefix = uiState.currentPrefix,
            onNavigate = onNavigatePrefix
        )

        // Archive stats strip (unpacked · packed · % smaller · password)
        if (uiState.summary != null && !uiState.isLoading) {
            val total = uiState.totalUnpackedBytes
            val packed = uiState.packedBytes
            val pct = if (total > packed && total > 0L) {
                (((total - packed).toDouble() / total.toDouble()) * 100.0).toInt()
            } else 0
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${FileFormatters.formatBytes(total)} unpacked",
                    style = FilesTypography.labelMedium,
                    color = colors.mute
                )
                Text("·", style = FilesTypography.labelMedium, color = colors.mute)
                Text(
                    text = "${FileFormatters.formatBytes(packed)} packed",
                    style = FilesTypography.labelMedium,
                    color = colors.mute
                )
                if (pct > 0) {
                    Text("·", style = FilesTypography.labelMedium, color = colors.mute)
                    Text(
                        text = "$pct% smaller",
                        style = FilesTypography.labelMedium,
                        color = colors.accent
                    )
                }
                if (uiState.summary.isEncrypted) {
                    Text("·", style = FilesTypography.labelMedium, color = colors.mute)
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = colors.mute,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "Password protected",
                        style = FilesTypography.labelMedium,
                        color = colors.mute
                    )
                }
            }
        }

        if (uiState.isLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = colors.accent,
                trackColor = colors.line
            )
        }

        val listStates = remember { mutableMapOf<String, androidx.compose.foundation.lazy.LazyListState>() }
        val currentListState = listStates.getOrPut(uiState.currentPrefix) {
            androidx.compose.foundation.lazy.LazyListState()
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                uiState.isLoading && uiState.visibleEntries.isEmpty() -> {
                    FilesSkeletonList(modifier = Modifier.padding(horizontal = 18.dp))
                }
                uiState.visibleEntries.isEmpty() -> {
                    FilesEmptyState(
                        icon = FilesIcons.Archives,
                        title = "Archive is empty",
                        subtitle = uiState.errorMessage ?: "No files found in this archive path."
                    )
                }
                else -> {
                    LazyColumn(
                        state = currentListState,
                        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 96.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(uiState.visibleEntries, key = { _, it -> it.entryPath }) { index, entry ->
                            val isSelected = uiState.selectedEntryPaths.contains(entry.entryPath)
                            ArchiveEntryRow(
                                entry = entry,
                                isSelected = isSelected,
                                index = index,
                                totalCount = uiState.visibleEntries.size,
                                showDivider = false,
                                onClick = {
                                    if (entry.isDirectory) {
                                        onNavigatePrefix(entry.entryPath)
                                    } else {
                                        onToggleSelection(entry.entryPath)
                                    }
                                },
                                onToggle = { onToggleSelection(entry.entryPath) }
                            )
                        }
                    }
                }
            }

            // Floating bottom extract bar (matches HTML prototype: Extract all/N selected · size + Choose destination + Clear)
            if (uiState.summary != null && !uiState.isLoading) {
                val barBytes = if (hasSelection) uiState.selectedBytes else uiState.totalUnpackedBytes
                val barLabel = if (hasSelection) {
                    "Extract ${uiState.selectedEntryPaths.size} selected · ${FileFormatters.formatBytes(barBytes)}"
                } else {
                    "Extract all · ${FileFormatters.formatBytes(barBytes)}"
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .widthIn(max = 420.dp)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .pressScale(0.96f)
                            .shadow(
                                elevation = 6.dp,
                                shape = FilesShapes.Pill,
                                ambientColor = Color.Black.copy(alpha = 0.16f),
                                spotColor = Color.Black.copy(alpha = 0.22f)
                            )
                            .clip(FilesShapes.Pill)
                            .background(colors.accent)
                            .clickable(role = Role.Button) {
                                onExtractWithOptions(destPath, putInNewFolder, openWhenDone)
                            }
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = barLabel,
                            style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = colors.accentInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .pressScale(0.92f)
                            .shadow(
                                elevation = 4.dp,
                                shape = CircleShape,
                                ambientColor = Color.Black.copy(alpha = 0.14f),
                                spotColor = Color.Black.copy(alpha = 0.2f)
                            )
                            .clip(CircleShape)
                            .background(colors.surface)
                            .border(1.dp, colors.line, CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button
                            ) { showExtractSheet = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = "Choose destination",
                            tint = colors.ink,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    if (hasSelection) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .pressScale(0.92f)
                                .shadow(
                                    elevation = 4.dp,
                                    shape = CircleShape,
                                    ambientColor = Color.Black.copy(alpha = 0.14f),
                                    spotColor = Color.Black.copy(alpha = 0.2f)
                                )
                                .clip(CircleShape)
                                .background(colors.surface)
                                .border(1.dp, colors.line, CircleShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    role = Role.Button,
                                    onClick = onClearSelection
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear selection",
                                tint = colors.ink,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    FilesBottomSheet(
        visible = uiState.needsPasswordPrompt || passwordDialogOpen,
        onDismissRequest = { passwordDialogOpen = false }
    ) {
        Text(
            text = "Encrypted Archive",
            style = FilesTypography.titleLarge,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Enter the password to view and extract this archive:",
            style = FilesTypography.bodyMedium,
            color = colors.mute,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(12.dp))
        FilesPromptField(
            value = passwordInput,
            onValueChange = { passwordInput = it },
            placeholder = "Password"
        )
        Spacer(Modifier.height(14.dp))
        FilesPillButton(
            text = "Unlock",
            style = PillButtonStyle.ACCENT,
            enabled = passwordInput.text.isNotEmpty(),
            onClick = {
                passwordDialogOpen = false
                onSubmitPassword(passwordInput.text)
            }
        )
        Spacer(Modifier.height(8.dp))
        val dismissPwd = LocalBottomSheetDismiss.current ?: { passwordDialogOpen = false }
        FilesPillButton(
            text = "Cancel",
            style = PillButtonStyle.GHOST,
            onClick = dismissPwd
        )
    }

    // Extract Options Bottom Sheet
    FilesBottomSheet(
        visible = showExtractSheet,
        onDismissRequest = { showExtractSheet = false }
    ) {
        val count = if (hasSelection) uiState.selectedEntryPaths.size else (uiState.summary?.totalEntries ?: 0)
        val sheetTitle = if (hasSelection) {
            "Extract $count ${if (count == 1) "file" else "files"}"
        } else {
            "Extract all $count ${if (count == 1) "file" else "files"}"
        }
        val rootPath = Environment.getExternalStorageDirectory().absolutePath
        val destDisplay = when (destPath) {
            rootPath -> "Internal storage"
            else -> File(destPath).name.ifBlank { destPath }
        }

        Text(
            text = sheetTitle,
            style = FilesTypography.titleLarge,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(14.dp))

        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .m3ListCardItem(index = 0, totalCount = 3)
                    .clickable(role = Role.Button) {
                        showExtractSheet = false
                        showDestPickerSheet = true
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Save to",
                        style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.ink
                    )
                    Text(
                        text = destDisplay,
                        style = FilesTypography.bodySmall,
                        color = colors.mute,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.mute
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .m3ListCardItem(index = 1, totalCount = 3)
                    .clickable(role = Role.Switch) { putInNewFolder = !putInNewFolder }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Put in a new folder",
                        style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.ink
                    )
                    Text(
                        text = "“$archiveBaseName”",
                        style = FilesTypography.bodySmall,
                        color = colors.mute,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = putInNewFolder,
                    onCheckedChange = { putInNewFolder = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = colors.accent
                    )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .m3ListCardItem(index = 2, totalCount = 3)
                    .clickable(role = Role.Switch) { openWhenDone = !openWhenDone }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Open folder when done",
                    style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = openWhenDone,
                    onCheckedChange = { openWhenDone = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = colors.accent
                    )
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        FilesPillButton(
            text = "Extract",
            style = PillButtonStyle.ACCENT,
            onClick = {
                showExtractSheet = false
                onExtractWithOptions(destPath, putInNewFolder, openWhenDone)
            }
        )
        Spacer(Modifier.height(8.dp))
        val dismissExtract = LocalBottomSheetDismiss.current ?: { showExtractSheet = false }
        FilesPillButton(
            text = "Cancel",
            style = PillButtonStyle.GHOST,
            onClick = dismissExtract
        )
    }

    // Destination Picker Bottom Sheet
    FilesBottomSheet(
        visible = showDestPickerSheet,
        onDismissRequest = { showDestPickerSheet = false },
        scrollable = false
    ) {
        val extRoot = Environment.getExternalStorageDirectory()
        val quickDestinations by produceState<List<Pair<String, String>>>(
            initialValue = emptyList(),
            key1 = uiState.archivePath,
            key2 = showDestPickerSheet
        ) {
            if (!showDestPickerSheet) return@produceState
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                buildList {
                    archiveFile.parentFile?.let { parent ->
                        add("Current folder (${parent.name})" to parent.absolutePath)
                    }
                    add("Internal storage" to extRoot.absolutePath)
                    extRoot.listFiles()
                        ?.filter { it.isDirectory && !it.name.startsWith(".") && it.name != ".files_trash" }
                        ?.sortedBy { it.name.lowercase() }
                        ?.forEach { dir ->
                            add(dir.name to dir.absolutePath)
                        }
                }.distinctBy { it.second }
            }
        }

        Text(
            text = "Save to…",
            style = FilesTypography.titleLarge,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(12.dp))
        val pickerListState = androidx.compose.foundation.lazy.rememberLazyListState()
        val maxListHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.45f)
            .dp
            .coerceIn(180.dp, 420.dp)
        LazyColumn(
            state = pickerListState,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxListHeight)
                .absorbSheetInnerOverscroll(
                    canScrollBackward = { pickerListState.canScrollBackward },
                    canScrollForward = { pickerListState.canScrollForward }
                )
        ) {
            items(quickDestinations.size, key = { idx -> quickDestinations[idx].second }) { idx ->
                val (label, path) = quickDestinations[idx]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .m3ListCardItem(
                            index = idx,
                            totalCount = quickDestinations.size
                        )
                        .clickable {
                            destPath = path
                            showDestPickerSheet = false
                            showExtractSheet = true
                        }
                        .heightIn(min = 76.dp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(FilesShapes.SmallIconTile)
                                .background(if (destPath == path) colors.accent else colors.folderColor),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = if (destPath == path) colors.accentInk else Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Text(
                            text = label,
                            style = FilesTypography.bodyLarge.copy(
                                fontWeight = if (destPath == path) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (destPath == path) colors.accent else colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        FilesPillButton(
            text = "Cancel",
            style = PillButtonStyle.GHOST,
            onClick = {
                showDestPickerSheet = false
                showExtractSheet = true
            }
        )
    }

    // Archive Details Bottom Sheet
    FilesBottomSheet(
        visible = showDetailsSheet,
        onDismissRequest = { showDetailsSheet = false }
    ) {
        val details = listOf(
            "Name" to uiState.archiveName,
            "Format" to (uiState.summary?.formatLabel ?: "Archive"),
            "Entries" to (uiState.summary?.totalEntries?.toString() ?: "0"),
            "Unpacked" to FileFormatters.formatBytes(uiState.totalUnpackedBytes),
            "Packed" to FileFormatters.formatBytes(uiState.packedBytes),
            "Password" to if (uiState.summary?.isEncrypted == true) "Required to extract" else "None",
            "Location" to (archiveFile.parent ?: uiState.archivePath)
        )
        Text(
            text = "Archive details",
            style = FilesTypography.titleLarge,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .m3Card(
                    shape = RoundedCornerShape(22.dp),
                    elevation = 3.dp,
                    containerColor = colors.bg
                )
        ) {
            details.forEachIndexed { idx, (k, v) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = k, style = FilesTypography.bodySmall, color = colors.mute)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = v,
                        style = FilesTypography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (idx < details.lastIndex) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(colors.line.copy(alpha = 0.6f))
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        val dismissDetails = LocalBottomSheetDismiss.current ?: { showDetailsSheet = false }
        FilesPillButton(
            text = "Close",
            style = PillButtonStyle.GHOST,
            onClick = dismissDetails
        )
    }
}

@Composable
private fun ArchiveEntryRow(
    entry: ArchiveEntryItem,
    isSelected: Boolean,
    index: Int,
    totalCount: Int,
    showDivider: Boolean,
    onClick: () -> Unit,
    onToggle: () -> Unit
) {
    val colors = FilesTheme.colors

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .m3ListCardItem(
                index = index,
                totalCount = totalCount
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .heightIn(min = 76.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val syntheticItem = FileItem(
                id = entry.entryPath,
                path = entry.entryPath,
                name = entry.name,
                isDirectory = entry.isDirectory,
                sizeBytes = entry.uncompressedSize,
                lastModifiedMs = entry.lastModifiedMs
            )

            FileTypeIconOrThumbnail(
                item = syntheticItem,
                width = 56.dp,
                height = 56.dp,
                cornerRadiusShape = FilesShapes.SmallIconTile
            )

            Spacer(Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = FilesTypography.bodyLarge,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (entry.isDirectory) "Folder" else FileFormatters.formatBytes(entry.uncompressedSize),
                    style = FilesTypography.bodySmall,
                    color = colors.mute,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(8.dp))

            if (entry.isDirectory) {
                Icon(
                    imageVector = FilesIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.mute,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                CircularCheckbox(
                    checked = isSelected,
                    modifier = Modifier.clickable { onToggle() }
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
private fun ArchiveBreadcrumbBar(
    archiveName: String,
    prefix: String,
    onNavigate: (String) -> Unit
) {
    val colors = FilesTheme.colors
    val segments = remember(archiveName, prefix) {
        val clean = prefix.trim('/')
        if (clean.isEmpty()) {
            listOf(archiveName to "")
        } else {
            val list = mutableListOf(archiveName to "")
            var acc = ""
            clean.split('/').forEach { seg ->
                acc = if (acc.isEmpty()) seg else "$acc/$seg"
                list.add(seg to acc)
            }
            list
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        segments.forEachIndexed { index, (label, targetPrefix) ->
            val isLast = index == segments.size - 1
            Text(
                text = label,
                style = FilesTypography.bodyMedium.copy(
                    fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal,
                    color = if (isLast) colors.accent else colors.mute
                ),
                modifier = Modifier
                    .clip(FilesShapes.Pill)
                    .clickable(enabled = !isLast) { onNavigate(targetPrefix) }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
            if (!isLast) {
                Icon(
                    imageVector = FilesIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.mute,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}
