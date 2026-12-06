package com.example.files.feature.cleaner

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.example.files.core.designsystem.component.absorbSheetInnerOverscroll
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.m3ListCardItem
import com.example.files.core.designsystem.component.CircularCheckbox
import com.example.files.core.designsystem.component.FileTypeIconOrThumbnail
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.PillButtonStyle
import com.example.files.core.designsystem.m3Card
import com.example.files.core.designsystem.pressScale
import com.example.files.core.designsystem.pressScale
import com.example.files.domain.model.CleanerCandidate
import com.example.files.domain.model.CleanerCategory

/**
 * Instant pop-up bottom sheet matching `openFree()` in `files-home.html` (lines 792-798).
 * Directly opens without page navigation or loading delay.
 */
@Composable
fun FreeUpSpaceSheet(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    viewModel: CleanerViewModel,
    onShowToast: (String) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    androidx.compose.runtime.LaunchedEffect(visible) {
        if (visible && uiState.candidates.isEmpty() && !uiState.isScanning) {
            viewModel.startScan()
        }
    }

    FreeUpSpaceSheet(
        visible = visible,
        uiState = uiState,
        onDismissRequest = onDismissRequest,
        onToggleCandidate = viewModel::toggleCandidate,
        onSelectAll = viewModel::selectAll,
        onClearSelection = viewModel::clearSelection,
        onCleanConfirmed = {
            viewModel.cleanSelected(moveToTrash = false)
            onDismissRequest()
            onShowToast("Deleted selected files")
        }
    )
}

@Composable
fun FreeUpSpaceSheet(
    visible: Boolean,
    uiState: CleanerUiState,
    onDismissRequest: () -> Unit,
    onToggleCandidate: (String) -> Unit,
    onSelectAll: () -> Unit = {},
    onClearSelection: () -> Unit = {},
    onCleanConfirmed: () -> Unit
) {
    val colors = FilesTheme.colors
    val selectedPaths = uiState.selectedPaths
    val candidates = uiState.candidates

    val actionableCandidates = remember(candidates) {
        candidates.filterNot { it.isOriginalInGroup }
    }

    val candidatesByCategory = remember(actionableCandidates) {
        actionableCandidates.groupBy { it.category }
    }

    val selectedCount = selectedPaths.size
    val selectedBytes = uiState.totalSelectedBytes

    FilesBottomSheet(
        visible = visible,
        onDismissRequest = onDismissRequest,
        scrollable = false
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Free up space",
                        style = FilesTypography.titleLarge.copy(fontSize = 20.sp),
                        color = colors.ink,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Selected files are deleted permanently.",
                        style = FilesTypography.bodySmall,
                        color = colors.mute
                    )
                }
                if (actionableCandidates.isNotEmpty()) {
                    val allSelected = actionableCandidates.all { it.file.path in selectedPaths }
                    val pillBg = if (colors.isDark) colors.track else colors.bg
                    Box(
                        modifier = Modifier
                            .pressScale(0.94f)
                            .clip(FilesShapes.Pill)
                            .background(pillBg)
                            .clickable(role = Role.Button) {
                                if (allSelected) onClearSelection() else onSelectAll()
                            }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (allSelected) "Deselect all" else "Select all",
                            style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.seeAllAccent
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            if (actionableCandidates.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (uiState.isScanning) {
                            uiState.stageLabel.ifBlank { "Scanning storage…" }
                        } else {
                            "Nothing to clean up right now"
                        },
                        style = FilesTypography.bodyMedium,
                        color = colors.mute
                    )
                }
            } else {
                val screenHeightDp = LocalConfiguration.current.screenHeightDp
                val maxListHeight = (screenHeightDp * 0.45f).dp.coerceIn(140.dp, 420.dp)
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(
                    state = listState,
                    overscrollEffect = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxListHeight)
                        .absorbSheetInnerOverscroll(
                            canScrollBackward = { listState.canScrollBackward },
                            canScrollForward = { listState.canScrollForward }
                        ),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    CleanerCategory.entries.forEach { category ->
                        val itemsInCategory = candidatesByCategory[category].orEmpty()
                        if (itemsInCategory.isNotEmpty()) {
                            item(key = "hdr_${category.name}") {
                                Text(
                                    text = category.headerTitle,
                                    style = FilesTypography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = colors.ink,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp, start = 2.dp)
                                )
                            }
                            itemsIndexed(itemsInCategory, key = { _, it -> it.file.path }) { idx, item ->
                                FreeUpRow(
                                    candidate = item,
                                    index = idx,
                                    totalCount = itemsInCategory.size,
                                    isSelected = item.file.path in selectedPaths,
                                    onToggle = { onToggleCandidate(item.file.path) }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.line)
            )
            Spacer(Modifier.height(12.dp))

            val deleteButtonLabel = if (selectedCount > 0) {
                "Delete $selectedCount ${if (selectedCount == 1) "file" else "files"} · ${FileFormatters.formatBytes(selectedBytes)}"
            } else {
                "Select files to delete"
            }

            FilesPillButton(
                text = deleteButtonLabel,
                style = PillButtonStyle.DANGER,
                onClick = onCleanConfirmed,
                enabled = selectedCount > 0,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(8.dp))

            val animatedDismiss = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: onDismissRequest
            FilesPillButton(
                text = "Cancel",
                style = PillButtonStyle.GHOST,
                onClick = animatedDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun FreeUpRow(
    candidate: CleanerCandidate,
    index: Int,
    totalCount: Int,
    isSelected: Boolean,
    onToggle: () -> Unit
) {
    val colors = FilesTheme.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .m3ListCardItem(index = index, totalCount = totalCount)
            .pressScale(0.97f)
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FileTypeIconOrThumbnail(
                item = candidate.file,
                width = 38.dp,
                height = 38.dp,
                cornerRadiusShape = FilesShapes.SmallIconTile
            )

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = candidate.file.name,
                    style = FilesTypography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${candidate.file.parentDisplayName.ifBlank { "Internal storage" }} · ${FileFormatters.formatBytes(candidate.file.sizeBytes)}",
                    style = FilesTypography.bodySmall,
                    color = colors.mute,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(8.dp))

            CircularCheckbox(
                checked = isSelected,
                modifier = Modifier.clickable(onClick = onToggle)
            )
    }
}
