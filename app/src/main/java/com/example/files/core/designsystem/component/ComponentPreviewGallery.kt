package com.example.files.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.files.core.designsystem.*
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.ThemeMode

@Preview(name = "Design System Gallery – Light", showBackground = true, widthDp = 412, heightDp = 920)
@Composable
private fun DesignSystemGalleryLightPreview() {
    DesignSystemGalleryContent(ThemeMode.LIGHT)
}

@Preview(name = "Design System Gallery – Dark", showBackground = true, widthDp = 412, heightDp = 920)
@Composable
private fun DesignSystemGalleryDarkPreview() {
    DesignSystemGalleryContent(ThemeMode.DARK)
}

@Composable
private fun DesignSystemGalleryContent(mode: ThemeMode) {
    FilesAppTheme(themeMode = mode) {
        val colors = FilesTheme.colors
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bg)
        ) {
            StickyScreenTopBar(
                title = "Documents",
                subtitle = "2 folders · 14 files",
                heroTintColor = colors.c2Amber,
                isScrolled = true,
                onBackClick = {}
            ) {
                TopBarActionIconButton(FilesIcons.Sort, "Sort", onClick = {})
                TopBarActionIconButton(FilesIcons.Grid, "Grid", onClick = {})
                TopBarActionIconButton(FilesIcons.MoreVertical, "More", onClick = {})
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Buttons & Switches", style = FilesTypography.titleLarge, color = colors.ink)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilesSwitch(checked = true, onCheckedChange = {})
                    FilesSwitch(checked = false, onCheckedChange = {})
                    FilesFilterChip(label = "Images", selected = true, onClick = {})
                    FilesFilterChip(label = "Videos", selected = false, onClick = {})
                }

                FilesPromptField(
                    value = TextFieldValue("New folder"),
                    onValueChange = {},
                    placeholder = "Folder name"
                )

                FilesPillButton(text = "Create folder", onClick = {}, style = PillButtonStyle.ACCENT)
                FilesPillButton(text = "Move to recycle bin", onClick = {}, style = PillButtonStyle.DANGER)

                val sample = FileItem(
                    id = "1",
                    name = "Lease agreement.pdf",
                    path = "/storage/emulated/0/Download/Lease agreement.pdf",
                    sizeBytes = 1_100_000L,
                    lastModifiedMs = System.currentTimeMillis(),
                    category = FileCategory.DOCUMENTS
                )
                FileListRow(
                    item = sample,
                    title = sample.name,
                    subtitle = "Download · 1.1 MB",
                    showDivider = false,
                    onClick = {}
                )
            }

            FloatingBottomDock(
                selectedTab = MainDockTab.HOME,
                isSearchMode = false,
                searchQuery = "",
                searchFilterChips = emptyList(),
                selectedSearchChip = "All",
                selectionActions = emptyList(),
                moreSelectionMenuActions = emptyList(),
                clipboardPayload = null,
                showPasteBar = false,
                miniPlayerState = null,
                onSelectTab = {},
                onEnterSearch = {},
                onExitSearch = {},
                onSearchQueryChange = {},
                onSearchSubmit = {},
                onSelectSearchChip = {},
                onPasteHere = {},
                onClearClipboard = {},
                onMiniPlayerTogglePlay = {},
                onMiniPlayerOpen = {},
                onMiniPlayerClose = {}
            )
        }
    }
}
