package com.example.files.feature.cleaner

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.component.CircularCheckbox
import com.example.files.core.designsystem.component.FileTypeIconOrThumbnail
import com.example.files.core.designsystem.component.FilesEmptyState
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.core.designsystem.component.PillButtonStyle
import com.example.files.core.designsystem.component.rememberPersistedLazyListState
import com.example.files.core.designsystem.component.StickyScreenTopBar
import com.example.files.core.designsystem.component.TopBarActionIconButton
import com.example.files.core.designsystem.glassPill
import com.example.files.domain.model.CleanerCandidate
import com.example.files.domain.model.CleanerCategory

@Composable
fun CleanerScreen(
    viewModel: CleanerViewModel,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    CleanerScreen(
        uiState = uiState,
        onBackClick = onBackClick,
        onStartScan = viewModel::startScan,
        onToggleCandidate = viewModel::toggleCandidate,
        onToggleCategory = viewModel::toggleCategory,
        onCleanSelected = viewModel::cleanSelected,
        listScrollPosition = viewModel.listScrollPosition,
        modifier = modifier
    )
}

@Composable
fun CleanerScreen(
    uiState: CleanerUiState,
    onBackClick: () -> Unit,
    onStartScan: () -> Unit,
    onToggleCandidate: (String) -> Unit,
    onToggleCategory: (CleanerCategory) -> Unit,
    onCleanSelected: (moveToTrash: Boolean) -> Unit,
    listScrollPosition: PersistedScrollPosition = remember { PersistedScrollPosition() },
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    var confirmCleanDialogOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        StickyScreenTopBar(
            title = "Free up space",
            subtitle = if (uiState.isScanning) uiState.stageLabel else "${uiState.candidates.size} items found",
            heroTintColor = colors.accent,
            isScrolled = false,
            onBackClick = onBackClick,
            actionsContent = {
                TopBarActionIconButton(
                    icon = FilesIcons.Restore,
                    contentDescription = "Scan again",
                    onClick = onStartScan
                )
            }
        )

        if (uiState.isScanning) {
            LinearProgressIndicator(
                progress = { uiState.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = colors.accent,
                trackColor = colors.line
            )
        }

        val listState = rememberPersistedLazyListState(
            saved = listScrollPosition,
            hasItems = uiState.candidates.isNotEmpty()
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (!uiState.isScanning && uiState.candidates.isEmpty()) {
                FilesEmptyState(
                    icon = FilesIcons.Check,
                    title = "Your device is clean",
                    subtitle = "No temporary junk files, duplicates, or stale downloads found."
                )
            } else {
                val grouped = remember(uiState.candidates) {
                    uiState.candidates.groupBy { it.category }
                }

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 90.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // Storage breakdown card
                    uiState.storageBreakdown?.let { breakdown ->
                        item(key = "storage_header") {
                            StorageOverviewCard(
                                usedBytes = breakdown.usedBytes,
                                totalBytes = breakdown.totalBytes
                            )
                        }
                    }

                    CleanerCategory.entries.forEach { cat ->
                        val candidates = grouped[cat] ?: emptyList()
                        if (candidates.isNotEmpty()) {
                            item(key = "cat_header_${cat.name}") {
                                val catSize = candidates.sumOf { it.file.sizeBytes }
                                val allCatPaths = candidates.map { it.file.path }
                                val allSelected = allCatPaths.all { uiState.selectedPaths.contains(it) }

                                CleanerCategoryHeader(
                                    category = cat,
                                    itemCount = candidates.size,
                                    totalSize = catSize,
                                    allSelected = allSelected,
                                    onToggleAll = { onToggleCategory(cat) }
                                )
                            }

                            items(candidates, key = { it.file.path }) { candidate ->
                                val isSelected = uiState.selectedPaths.contains(candidate.file.path)
                                CleanerCandidateRow(
                                    candidate = candidate,
                                    isSelected = isSelected,
                                    onToggle = { onToggleCandidate(candidate.file.path) }
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Floating Clean Action Pill
            if (uiState.selectedPaths.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp)
                ) {
                    FilesPillButton(
                        text = "Clean ${FileFormatters.formatBytes(uiState.totalSelectedBytes)}",
                        style = PillButtonStyle.DANGER,
                        onClick = { confirmCleanDialogOpen = true }
                    )
                }
            }
        }
    }

    if (confirmCleanDialogOpen) {
        val sizeStr = FileFormatters.formatBytes(uiState.totalSelectedBytes)
        AlertDialog(
            onDismissRequest = { confirmCleanDialogOpen = false },
            title = {
                Text(
                    text = "Free up $sizeStr?",
                    style = FilesTypography.titleMedium,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Choose whether to move these ${uiState.selectedPaths.size} items to the Recycle bin (so you can recover them within 30 days) or delete them permanently.",
                    style = FilesTypography.bodyMedium,
                    color = colors.ink
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmCleanDialogOpen = false
                        onCleanSelected(true)
                    }
                ) {
                    Text("Move to Bin", color = colors.accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        confirmCleanDialogOpen = false
                        onCleanSelected(false)
                    }
                ) {
                    Text("Delete Permanently", color = colors.danger)
                }
            }
        )
    }
}

@Composable
private fun StorageOverviewCard(
    usedBytes: Long,
    totalBytes: Long
) {
    val colors = FilesTheme.colors
    val fraction = if (totalBytes > 0) (usedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    val usedFormatted = FileFormatters.formatBytes(usedBytes)
    val totalFormatted = FileFormatters.formatBytes(totalBytes)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(FilesShapes.ListCard)
            .background(colors.surface)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Internal storage",
                style = FilesTypography.titleSmall,
                color = colors.ink,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "$usedFormatted of $totalFormatted used",
                style = FilesTypography.bodySmall,
                color = colors.mute
            )
        }

        Spacer(Modifier.height(10.dp))

        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(FilesShapes.Pill),
            color = colors.accent,
            trackColor = colors.line
        )
    }
}

@Composable
private fun CleanerCategoryHeader(
    category: CleanerCategory,
    itemCount: Int,
    totalSize: Long,
    allSelected: Boolean,
    onToggleAll: () -> Unit
) {
    val colors = FilesTheme.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(FilesShapes.ListCard)
            .clickable(onClick = onToggleAll)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category.headerTitle,
                style = FilesTypography.titleSmall,
                color = colors.ink,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "$itemCount items · ${FileFormatters.formatBytes(totalSize)}",
                style = FilesTypography.bodySmall,
                color = colors.mute
            )
        }

        CircularCheckbox(
            checked = allSelected,
            modifier = Modifier.clickable { onToggleAll() }
        )
    }
}

@Composable
private fun CleanerCandidateRow(
    candidate: CleanerCandidate,
    isSelected: Boolean,
    onToggle: () -> Unit
) {
    val colors = FilesTheme.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(FilesShapes.ListCard)
            .background(colors.surface)
            .clickable(onClick = onToggle)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FileTypeIconOrThumbnail(
            item = candidate.file,
            width = 40.dp,
            height = 40.dp,
            cornerRadiusShape = FilesShapes.IconTile
        )

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = candidate.file.name,
                style = FilesTypography.bodyLarge,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (candidate.groupSubtitle.isNotBlank()) {
                    "${FileFormatters.formatBytes(candidate.file.sizeBytes)} · ${candidate.groupSubtitle}"
                } else {
                    FileFormatters.formatBytes(candidate.file.sizeBytes)
                },
                style = FilesTypography.bodySmall,
                color = colors.mute,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(8.dp))

        CircularCheckbox(
            checked = isSelected,
            modifier = Modifier.clickable { onToggle() }
        )
    }
}
