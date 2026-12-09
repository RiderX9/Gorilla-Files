package com.example.files.feature.cleaner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.component.CircularCheckbox
import com.example.files.core.designsystem.component.FileListRow
import com.example.files.core.designsystem.component.FileTypeIconOrThumbnail
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.FilesEmptyState
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.LocalBottomSheetDismiss
import com.example.files.core.designsystem.component.PillButtonStyle
import com.example.files.core.designsystem.component.StickyScreenTopBar
import com.example.files.core.designsystem.m3Card
import com.example.files.core.designsystem.m3ListCardItem
import com.example.files.core.designsystem.pressScale
import com.example.files.domain.model.CleanerCategory
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.StorageBreakdown
import com.example.files.feature.apps.InstalledAppIconTile
import com.example.files.feature.home.HomeUiState
import com.example.files.feature.home.HomeViewModel
import com.example.files.feature.home.MemorySnapshot
import com.example.files.feature.home.RamAppProcess
import com.example.files.feature.home.SegmentedStorageBar

@Composable
fun ManageStorageScreen(
    homeViewModel: HomeViewModel,
    cleanerViewModel: CleanerViewModel,
    onBackClick: () -> Unit,
    onOpenStorageDetails: () -> Unit,
    onOpenMemoryDetails: () -> Unit,
    onOpenFreeUpSpace: () -> Unit,
    onOpenLargeFiles: () -> Unit,
    onOpenDuplicateFiles: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenInstallationFiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val cleanerState by cleanerViewModel.uiState.collectAsStateWithLifecycle()
    val colors = FilesTheme.colors

    val largeBytes = remember(cleanerState.candidates) {
        cleanerState.candidates
            .filter { it.category == CleanerCategory.LARGE_FILES }
            .sumOf { it.file.sizeBytes }
    }
    val dupBytes = remember(cleanerState.candidates) {
        cleanerState.candidates
            .filter { it.category == CleanerCategory.DUPLICATES && !it.isOriginalInGroup }
            .sumOf { it.file.sizeBytes }
    }

    val breakdown = cleanerState.storageBreakdown ?: homeState.breakdown
    val total = breakdown.totalBytes.coerceAtLeast(1L)
    val used = breakdown.usedBytes.coerceIn(0L, total)
    val pct = ((used.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)

    val ramTotal = homeState.memory.totalBytes.coerceAtLeast(1L)
    val ramUsed = homeState.memory.usedBytes.coerceIn(0L, ramTotal)
    val ramPct = ((ramUsed.toDouble() / ramTotal.toDouble()) * 100.0).toInt().coerceIn(0, 100)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        StickyScreenTopBar(
            title = "Manage storage",
            subtitle = null,
            heroTintColor = colors.accent,
            isScrolled = false,
            wrapActionsInPill = false,
            onBackClick = onBackClick,
            actionsContent = {}
        )

        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 24.dp + navBarBottom),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // 1. Internal storage cleanup grouped card
            item(key = "ms_storage") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .m3ListCardItem(index = 0, totalCount = 4)
                            .padding(18.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressScale(0.97f)
                                .clickable(role = Role.Button, onClick = onOpenStorageDetails)
                                .padding(bottom = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Internal storage",
                                style = FilesTypography.titleSmall.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                                color = colors.ink
                            )
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(
                                        androidx.compose.ui.graphics.lerp(
                                            if (colors.isDark) colors.track else colors.surface,
                                            colors.accent,
                                            0.22f
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.ink,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Text(
                                text = buildAnnotatedString {
                                    append("$pct%")
                                    withStyle(
                                        SpanStyle(
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.mute
                                        )
                                    ) {
                                        append(" used")
                                    }
                                },
                                style = FilesTypography.headlineMedium.copy(
                                    fontSize = 34.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-1).sp
                                ),
                                color = colors.ink
                            )
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${FileFormatters.formatBytes(breakdown.freeBytes)} free",
                                    style = FilesTypography.bodySmall.copy(
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = colors.accent
                                )
                                Text(
                                    text = "${FileFormatters.formatBytes(used)} / ${FileFormatters.formatBytes(breakdown.totalBytes)}",
                                    style = FilesTypography.bodyMedium.copy(
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = colors.mute
                                )
                            }
                        }

                        SegmentedStorageBar(
                            breakdown = breakdown,
                            trackColor = if (colors.isDark) colors.ink.copy(alpha = 0.16f) else colors.track,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(14.dp)
                        )
                    }

                    ManageStorageRow(
                        icon = Icons.Rounded.Description,
                        label = "Large files",
                        value = if (cleanerState.isScanning && largeBytes == 0L) {
                            "Scanning…"
                        } else {
                            FileFormatters.formatBytes(largeBytes)
                        },
                        index = 1,
                        totalCount = 4,
                        onClick = onOpenLargeFiles
                    )
                    ManageStorageRow(
                        icon = Icons.Rounded.ContentCopy,
                        label = "Duplicate files",
                        value = if (cleanerState.isScanning && dupBytes == 0L) {
                            "Scanning…"
                        } else {
                            FileFormatters.formatBytes(dupBytes)
                        },
                        index = 2,
                        totalCount = 4,
                        onClick = onOpenDuplicateFiles
                    )
                    ManageStorageRow(
                        icon = Icons.Rounded.DeleteOutline,
                        label = "Recycle bin",
                        value = FileFormatters.formatBytes(homeState.trashBytes),
                        index = 3,
                        totalCount = 4,
                        onClick = onOpenTrash
                    )
                }
            }

            // 2. Memory card
            item(key = "ms_memory") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .m3ListCardItem(index = 0, totalCount = 1)
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pressScale(0.97f)
                            .clickable(role = Role.Button, onClick = onOpenMemoryDetails)
                            .padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Memory",
                            style = FilesTypography.titleSmall.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                            color = colors.ink
                        )
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(
                                    androidx.compose.ui.graphics.lerp(
                                        if (colors.isDark) colors.track else colors.surface,
                                        colors.accent,
                                        0.22f
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = colors.ink,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(
                            text = buildAnnotatedString {
                                append("$ramPct%")
                                withStyle(
                                    SpanStyle(
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.mute
                                    )
                                ) {
                                    append(" used")
                                }
                            },
                            style = FilesTypography.headlineMedium.copy(
                                fontSize = 34.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-1).sp
                            ),
                            color = colors.ink
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "${FileFormatters.formatBytes(homeState.memory.availableBytes)} free",
                                style = FilesTypography.bodySmall.copy(
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = colors.accent
                            )
                            Text(
                                text = "${FileFormatters.formatBytes(ramUsed)} / ${FileFormatters.formatBytes(homeState.memory.totalBytes)}",
                                style = FilesTypography.bodyMedium.copy(
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = colors.mute
                            )
                        }
                    }

                    SegmentedMemoryBar(
                        memory = homeState.memory,
                        trackColor = if (colors.isDark) colors.ink.copy(alpha = 0.16f) else colors.track,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                    )
                }
            }

            // 3. Installation files card
            item(key = "ms_apks") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .m3ListCardItem(index = 0, totalCount = 1)
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Installation files",
                            style = FilesTypography.titleSmall.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                            color = colors.ink
                        )
                        Text(
                            text = FileFormatters.formatBytes(homeState.apkBytes),
                            style = FilesTypography.bodyMedium.copy(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = colors.accent
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(colors.starGold.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = FilesIcons.Apps,
                                contentDescription = null,
                                tint = colors.starGold,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Text(
                            text = if (homeState.apkCount > 0) {
                                "Delete ${homeState.apkCount} installation ${if (homeState.apkCount == 1) "file" else "files"} you've installed."
                            } else {
                                "No leftover installation files found."
                            },
                            style = FilesTypography.bodyMedium.copy(fontSize = 14.sp),
                            color = colors.mute,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    val reviewEnabled = homeState.apkCount > 0
                    val reviewInteraction = remember { MutableInteractionSource() }
                    var reviewPressed by remember { mutableStateOf(false) }
                    val reviewScope = rememberCoroutineScope()
                    val reviewCorner by androidx.compose.animation.core.animateDpAsState(
                        targetValue = if (reviewPressed && reviewEnabled) 12.dp else 21.dp,
                        animationSpec = com.example.files.core.designsystem.FilesMotionScheme.fastSpatialSpec(),
                        label = "reviewFilesCorner"
                    )
                    val reviewScale by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (reviewPressed && reviewEnabled) 0.94f else 1f,
                        animationSpec = com.example.files.core.designsystem.FilesMotionScheme.fastSpatialSpec(),
                        label = "reviewFilesScale"
                    )
                    val reviewShape = RoundedCornerShape(reviewCorner)

                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .height(42.dp)
                                .graphicsLayer {
                                    scaleX = reviewScale
                                    scaleY = reviewScale
                                }
                                .clip(reviewShape)
                                .background(if (reviewEnabled) colors.accent else colors.track)
                                .pointerInput(reviewEnabled) {
                                    if (!reviewEnabled) return@pointerInput
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        val downAt = android.os.SystemClock.uptimeMillis()
                                        reviewPressed = true
                                        val up = waitForUpOrCancellation()
                                        val elapsed = android.os.SystemClock.uptimeMillis() - downAt
                                        if (up != null && elapsed < 90L) {
                                            reviewScope.launch {
                                                kotlinx.coroutines.delay(90L - elapsed)
                                                reviewPressed = false
                                            }
                                        } else {
                                            reviewPressed = false
                                        }
                                    }
                                }
                                .clickable(
                                    interactionSource = reviewInteraction,
                                    indication = null,
                                    enabled = reviewEnabled,
                                    role = Role.Button,
                                    onClick = onOpenInstallationFiles
                                )
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Review files",
                                style = FilesTypography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                color = if (reviewEnabled) colors.accentInk else colors.mute
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManageStorageRow(
    icon: ImageVector,
    label: String,
    value: String,
    index: Int,
    totalCount: Int,
    onClick: () -> Unit
) {
    val colors = FilesTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .m3ListCardItem(index = index, totalCount = totalCount)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.mute,
            modifier = Modifier.size(21.dp)
        )
        Text(
            text = label,
            style = FilesTypography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            color = colors.ink,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = FilesTypography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            color = colors.mute
        )
    }
}

@Composable
fun StorageDetailsScreen(
    homeViewModel: HomeViewModel,
    cleanerViewModel: CleanerViewModel,
    onBackClick: () -> Unit,
    onOpenFreeUpSpace: () -> Unit,
    onOpenCategory: (FileCategory) -> Unit,
    onOpenApps: () -> Unit,
    onOpenInstallationFiles: () -> Unit = onOpenApps,
    onOpenInternalStorage: () -> Unit,
    onOpenTrash: () -> Unit,
    modifier: Modifier = Modifier
) {
    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val cleanerState by cleanerViewModel.uiState.collectAsStateWithLifecycle()
    val colors = FilesTheme.colors

    val breakdown = cleanerState.storageBreakdown ?: homeState.breakdown
    val total = breakdown.totalBytes.coerceAtLeast(1L)
    val used = breakdown.usedBytes.coerceIn(0L, total)
    val pct = ((used.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)

    data class BreakdownRow(
        val label: String,
        val dotColor: Color,
        val bytes: Long,
        val onClick: (() -> Unit)? = null
    )

    val rows = listOf(
        BreakdownRow("Installation files", Color(0xFF8BC34A), homeState.apkBytes, onOpenInstallationFiles),
        BreakdownRow("Images", colors.danger, breakdown.imagesBytes) { onOpenCategory(FileCategory.IMAGES) },
        BreakdownRow("Compressed files", colors.accent, 0L) { onOpenCategory(FileCategory.ARCHIVES) },
        BreakdownRow("Audio files", colors.c5Purple, breakdown.audioBytes) { onOpenCategory(FileCategory.AUDIO) },
        BreakdownRow("Documents", colors.starGold, breakdown.documentsBytes) { onOpenCategory(FileCategory.DOCUMENTS) },
        BreakdownRow("Videos", Color(0xFF9C27B0), breakdown.videosBytes) { onOpenCategory(FileCategory.VIDEOS) },
        BreakdownRow("Apps", colors.c3Blue, breakdown.appsBytes, onOpenApps),
        BreakdownRow("System", Color(0xFF7E8C99), breakdown.systemBytes, null),
        BreakdownRow("Other files", Color(0xFF3B82F6), breakdown.otherBytes) { onOpenCategory(FileCategory.OTHER) },
        BreakdownRow("Recycle bin", colors.mute, homeState.trashBytes, onOpenTrash)
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        StickyScreenTopBar(
            title = "Storage details",
            subtitle = null,
            heroTintColor = colors.accent,
            isScrolled = false,
            wrapActionsInPill = false,
            onBackClick = onBackClick,
            actionsContent = {
                HeaderActionPill(
                    icon = Icons.Rounded.AutoAwesome,
                    label = "Clean junk",
                    badge = null,
                    enabled = homeState.cleanableBytes > 0L,
                    onClick = onOpenFreeUpSpace
                )
            }
        )

        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 24.dp + navBarBottom),
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "sd_card") {
                val totalStorageCardSlices = 1 + rows.size
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .m3ListCardItem(index = 0, totalCount = totalStorageCardSlices)
                            .padding(18.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Text(
                                text = buildAnnotatedString {
                                    append("$pct%")
                                    withStyle(
                                        SpanStyle(
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.mute
                                        )
                                    ) {
                                        append(" used")
                                    }
                                },
                                style = FilesTypography.headlineMedium.copy(
                                    fontSize = 34.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-1).sp
                                ),
                                color = colors.ink
                            )
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${FileFormatters.formatBytes(breakdown.freeBytes)} free",
                                    style = FilesTypography.bodySmall.copy(
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = colors.accent
                                )
                                Text(
                                    text = "${FileFormatters.formatBytes(used)} / ${FileFormatters.formatBytes(breakdown.totalBytes)}",
                                    style = FilesTypography.bodyMedium.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = colors.mute
                                )
                            }
                        }

                        SegmentedStorageBar(
                            breakdown = breakdown,
                            trackColor = if (colors.isDark) colors.ink.copy(alpha = 0.16f) else colors.track,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(14.dp)
                        )
                    }

                    rows.forEachIndexed { idx, row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .m3ListCardItem(index = 1 + idx, totalCount = totalStorageCardSlices)
                                .then(
                                    if (row.onClick != null) {
                                        Modifier.clickable(role = Role.Button, onClick = row.onClick)
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(row.dotColor)
                            )
                            Text(
                                text = row.label,
                                style = FilesTypography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                                color = colors.ink,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = FileFormatters.formatBytes(row.bytes),
                                style = FilesTypography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                color = colors.mute
                            )
                            if (row.onClick != null) {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.mute,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Spacer(Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MemoryDetailsScreen(
    homeViewModel: HomeViewModel,
    onBackClick: () -> Unit,
    onBoostMemory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val colors = FilesTheme.colors
    var selectedProcess by remember { mutableStateOf<RamAppProcess?>(null) }

    val ramTotal = homeState.memory.totalBytes.coerceAtLeast(1L)
    val ramUsed = homeState.memory.usedBytes.coerceIn(0L, ramTotal)
    val ramPct = ((ramUsed.toDouble() / ramTotal.toDouble()) * 100.0).toInt().coerceIn(0, 100)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        StickyScreenTopBar(
            title = "Memory",
            subtitle = null,
            heroTintColor = colors.c5Purple,
            isScrolled = false,
            wrapActionsInPill = false,
            onBackClick = onBackClick,
            actionsContent = {
                HeaderActionPill(
                    icon = Icons.Rounded.Bolt,
                    label = if (homeState.memory.isCleaning) "Boosting…" else "Boost memory",
                    badge = null,
                    enabled = !homeState.memory.isCleaning,
                    onClick = onBoostMemory
                )
            }
        )

        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 24.dp + navBarBottom),
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "rd_card") {
                val apps = homeState.memory.runningApps
                val memRows = listOf(
                    Triple("Active & background apps", colors.c5Purple, homeState.memory.activeBytes),
                    Triple("Cached", colors.c3Blue, homeState.memory.cachedBytes),
                    Triple("System", Color(0xFF7E8C99), homeState.memory.systemBytes)
                )
                val totalMemSlices = 1 + if (apps.isEmpty()) memRows.size else apps.size

                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .m3ListCardItem(index = 0, totalCount = totalMemSlices)
                            .padding(18.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Text(
                                text = buildAnnotatedString {
                                    append("$ramPct%")
                                    withStyle(
                                        SpanStyle(
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.mute
                                        )
                                    ) {
                                        append(" used")
                                    }
                                },
                                style = FilesTypography.headlineMedium.copy(
                                    fontSize = 34.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-1).sp
                                ),
                                color = colors.ink
                            )
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${FileFormatters.formatBytes(homeState.memory.availableBytes)} free",
                                    style = FilesTypography.bodySmall.copy(
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = colors.accent
                                )
                                Text(
                                    text = "${FileFormatters.formatBytes(ramUsed)} / ${FileFormatters.formatBytes(homeState.memory.totalBytes)}",
                                    style = FilesTypography.bodyMedium.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = colors.mute
                                )
                            }
                        }

                        SegmentedMemoryBar(
                            memory = homeState.memory,
                            trackColor = if (colors.isDark) colors.ink.copy(alpha = 0.16f) else colors.track,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(14.dp)
                        )
                    }

                    if (apps.isEmpty()) {
                        memRows.forEachIndexed { idx, (label, dotColor, bytes) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .m3ListCardItem(index = 1 + idx, totalCount = totalMemSlices)
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Text(
                                    text = label,
                                    style = FilesTypography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                                    color = colors.ink,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = FileFormatters.formatBytes(bytes),
                                    style = FilesTypography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                    color = colors.mute
                                )
                            }
                        }
                    } else {
                        apps.forEachIndexed { idx, proc ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .m3ListCardItem(index = 1 + idx, totalCount = totalMemSlices)
                                    .clickable(role = Role.Button) { selectedProcess = proc }
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                InstalledAppIconTile(
                                    packageName = proc.packageName,
                                    label = proc.label,
                                    size = 34.dp,
                                    cornerShape = RoundedCornerShape(10.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = proc.label,
                                        style = FilesTypography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                                        color = colors.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = proc.packageName,
                                        style = FilesTypography.bodySmall.copy(fontSize = 11.5.sp),
                                        color = colors.mute,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = FileFormatters.formatBytes(proc.ramBytes),
                                    style = FilesTypography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                    color = colors.mute
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val proc = selectedProcess
    FilesBottomSheet(
        visible = proc != null,
        onDismissRequest = { selectedProcess = null }
    ) {
        val dismiss = LocalBottomSheetDismiss.current ?: { selectedProcess = null }
        if (proc != null) {
            Text(
                text = "Stop ${proc.label}?",
                style = FilesTypography.titleLarge,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Closing this background app will free up ${FileFormatters.formatBytes(proc.ramBytes)} of memory.",
                style = FilesTypography.bodyMedium,
                color = colors.mute,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(14.dp))
            FilesPillButton(
                text = "Free ${FileFormatters.formatBytes(proc.ramBytes)}",
                style = PillButtonStyle.ACCENT,
                onClick = {
                    onBoostMemory()
                    dismiss()
                }
            )
            Spacer(Modifier.height(8.dp))
            FilesPillButton(
                text = "Cancel",
                style = PillButtonStyle.GHOST,
                onClick = dismiss
            )
        }
    }
}

@Composable
private fun SegmentedMemoryBar(
    memory: MemorySnapshot,
    modifier: Modifier = Modifier,
    trackColor: Color = FilesTheme.colors.track
) {
    val colors = FilesTheme.colors
    val total = memory.totalBytes.coerceAtLeast(1L).toFloat()
    val usedFrac = (memory.usedBytes.coerceAtLeast(0L) / total).coerceIn(0f, 1f)
    val freeFrac = (1f - usedFrac).coerceAtLeast(0f)

    Row(
        modifier = modifier
            .clip(FilesShapes.Pill)
            .background(trackColor)
    ) {
        if (usedFrac > 0.002f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(usedFrac)
                    .clip(FilesShapes.Pill)
                    .background(colors.accent)
            )
        }
        if (freeFrac > 0.002f) {
            Spacer(modifier = Modifier.weight(freeFrac))
        }
    }
}

@Composable
fun InstallationFilesScreen(
    homeViewModel: HomeViewModel,
    onBackClick: () -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val colors = FilesTheme.colors
    val apks = remember(homeState.apkFiles) {
        homeState.apkFiles.sortedByDescending { it.sizeBytes }
    }
    var selectedPaths by remember(apks) {
        mutableStateOf(emptySet<String>())
    }
    val selectedItems = remember(apks, selectedPaths) {
        apks.filter { it.path in selectedPaths }
    }
    val selectedBytes = remember(selectedItems) {
        selectedItems.sumOf { it.sizeBytes }
    }
    val allSelected = apks.isNotEmpty() && selectedPaths.size == apks.size
    var confirmDeleteOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        StickyScreenTopBar(
            title = "Installation files",
            subtitle = if (apks.isEmpty()) "None" else "${apks.size} ${if (apks.size == 1) "file" else "files"} · ${FileFormatters.formatBytes(apks.sumOf { it.sizeBytes })}",
            heroTintColor = colors.starGold,
            isScrolled = false,
            wrapActionsInPill = false,
            onBackClick = onBackClick,
            actionsContent = {
                if (apks.isNotEmpty()) {
                    HeaderActionPill(
                        icon = if (allSelected) FilesIcons.Close else FilesIcons.Check,
                        label = if (allSelected) "Deselect all" else "Select all",
                        badge = null,
                        enabled = true,
                        onClick = {
                            selectedPaths = if (allSelected) emptySet() else apks.mapTo(LinkedHashSet()) { it.path }
                        }
                    )
                }
            }
        )

        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        if (apks.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = navBarBottom),
                contentAlignment = Alignment.Center
            ) {
                FilesEmptyState(
                    icon = FilesIcons.Apps,
                    title = "No installation files",
                    subtitle = "APK and bundle installation files on your storage will show up here."
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 18.dp,
                    end = 18.dp,
                    top = 8.dp,
                    bottom = 16.dp
                ),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                itemsIndexed(apks, key = { _, apk -> apk.path }) { idx, apk ->
                    val isSelected = apk.path in selectedPaths
                    FileListRow(
                        item = apk,
                        title = apk.name,
                        subtitle = "${FileFormatters.formatBytes(apk.sizeBytes)} · ${apk.parentDisplayName}",
                        showDivider = false,
                        isSelected = isSelected,
                        isSelectionMode = true,
                        onClick = {
                            selectedPaths = if (isSelected) selectedPaths - apk.path else selectedPaths + apk.path
                        },
                        modifier = Modifier.m3ListCardItem(index = idx, totalCount = apks.size)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 14.dp + navBarBottom)
            ) {
                FilesPillButton(
                    text = if (selectedItems.isNotEmpty()) {
                        "Delete ${selectedItems.size} ${if (selectedItems.size == 1) "file" else "files"} · ${FileFormatters.formatBytes(selectedBytes)}"
                    } else {
                        "Select installation files to delete"
                    },
                    style = PillButtonStyle.DANGER,
                    enabled = selectedItems.isNotEmpty(),
                    onClick = { confirmDeleteOpen = true }
                )
            }
        }
    }

    FilesBottomSheet(
        visible = confirmDeleteOpen,
        onDismissRequest = { confirmDeleteOpen = false }
    ) {
        val dismiss = LocalBottomSheetDismiss.current ?: { confirmDeleteOpen = false }
        Text(
            text = "Delete installation ${if (selectedItems.size == 1) "file" else "files"}?",
            style = FilesTypography.titleLarge,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "${selectedItems.size} ${if (selectedItems.size == 1) "file" else "files"} (${FileFormatters.formatBytes(selectedBytes)}) will be deleted.",
            style = FilesTypography.bodyMedium,
            color = colors.mute,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(14.dp))
        FilesPillButton(
            text = "Delete",
            style = PillButtonStyle.DANGER,
            onClick = {
                val toDelete = selectedItems
                selectedPaths = emptySet()
                homeViewModel.deleteInstallationFiles(toDelete, onShowToast)
                dismiss()
            }
        )
        Spacer(Modifier.height(8.dp))
        FilesPillButton(
            text = "Cancel",
            style = PillButtonStyle.GHOST,
            onClick = dismiss
        )
    }
}

@Composable
private fun HeaderActionPill(
    icon: ImageVector,
    label: String,
    badge: String?,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val colors = FilesTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val corner by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (pressed && enabled) 14.dp else 24.dp,
        animationSpec = com.example.files.core.designsystem.FilesMotionScheme.fastSpatialSpec(),
        label = "hdrActionCorner"
    )
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed && enabled) 0.94f else 1f,
        animationSpec = com.example.files.core.designsystem.FilesMotionScheme.fastSpatialSpec(),
        label = "hdrActionScale"
    )
    val pillShape = RoundedCornerShape(corner)
    val iconShape = remember {
        com.example.files.core.designsystem.component.ExpressivePolygonShape(
            lobes = 8,
            amplitudeFraction = 0.08f
        )
    }
    Row(
        modifier = Modifier
            .height(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = 4.dp,
                shape = pillShape,
                ambientColor = Color.Black.copy(alpha = 0.12f),
                spotColor = Color.Black.copy(alpha = 0.18f)
            )
            .clip(pillShape)
            .background(if (colors.isDark) colors.track else colors.surface)
            .border(1.dp, colors.line.copy(alpha = 0.55f), pillShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .padding(start = 6.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(iconShape)
                .background(if (enabled) colors.accent else colors.track),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) colors.accentInk else colors.mute,
                modifier = Modifier.size(17.dp)
            )
        }
        Text(
            text = label,
            style = FilesTypography.emphasized.labelLarge.copy(fontSize = 13.5.sp),
            color = if (enabled) colors.ink else colors.mute,
            maxLines = 1
        )
        if (badge != null && enabled) {
            Text(
                text = badge,
                style = FilesTypography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = colors.mute,
                maxLines = 1
            )
        }
    }
}

@Composable
fun LargeFilesScreen(
    cleanerViewModel: CleanerViewModel,
    onBackClick: () -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    CleanerCandidateListScreen(
        title = "Large files",
        emptyIcon = Icons.Rounded.Description,
        emptyTitle = "No large files",
        emptySubtitle = "Files 25 MB or larger on your storage will show up here.",
        emptySelectionText = "Select large files to delete",
        category = CleanerCategory.LARGE_FILES,
        preselectNonOriginals = false,
        cleanerViewModel = cleanerViewModel,
        onBackClick = onBackClick,
        onShowToast = onShowToast,
        modifier = modifier
    )
}

@Composable
fun DuplicateFilesScreen(
    cleanerViewModel: CleanerViewModel,
    onBackClick: () -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    CleanerCandidateListScreen(
        title = "Duplicate files",
        emptyIcon = Icons.Rounded.ContentCopy,
        emptyTitle = "No duplicate files",
        emptySubtitle = "Identical copies of files on your storage will show up here.",
        emptySelectionText = "Select duplicate files to delete",
        category = CleanerCategory.DUPLICATES,
        preselectNonOriginals = false,
        cleanerViewModel = cleanerViewModel,
        onBackClick = onBackClick,
        onShowToast = onShowToast,
        modifier = modifier
    )
}

@Composable
private fun CleanerCandidateListScreen(
    title: String,
    emptyIcon: ImageVector,
    emptyTitle: String,
    emptySubtitle: String,
    emptySelectionText: String,
    category: CleanerCategory,
    preselectNonOriginals: Boolean,
    cleanerViewModel: CleanerViewModel,
    onBackClick: () -> Unit,
    onShowToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val cleanerState by cleanerViewModel.uiState.collectAsStateWithLifecycle()
    val colors = FilesTheme.colors
    val candidates = remember(cleanerState.candidates, category) {
        cleanerState.candidates.filter { it.category == category }
    }
    var selectedPaths by remember(candidates, preselectNonOriginals) {
        mutableStateOf<Set<String>>(
            if (preselectNonOriginals) {
                candidates.filter { !it.isOriginalInGroup }.mapTo(LinkedHashSet()) { it.file.path }
            } else {
                emptySet()
            }
        )
    }
    val selectedItems = remember(candidates, selectedPaths) {
        candidates.filter { it.file.path in selectedPaths }.map { it.file }
    }
    val selectedBytes = remember(selectedItems) {
        selectedItems.sumOf { it.sizeBytes }
    }
    val allSelected = candidates.isNotEmpty() && selectedPaths.size == candidates.size
    var confirmDeleteOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        StickyScreenTopBar(
            title = title,
            subtitle = when {
                cleanerState.isScanning && candidates.isEmpty() -> "Scanning…"
                candidates.isEmpty() -> "None"
                else -> "${candidates.size} ${if (candidates.size == 1) "file" else "files"} · ${FileFormatters.formatBytes(candidates.sumOf { it.file.sizeBytes })}"
            },
            heroTintColor = colors.accent,
            isScrolled = false,
            wrapActionsInPill = false,
            onBackClick = onBackClick,
            actionsContent = {
                if (candidates.isNotEmpty()) {
                    HeaderActionPill(
                        icon = if (allSelected) FilesIcons.Close else FilesIcons.Check,
                        label = if (allSelected) "Deselect all" else "Select all",
                        badge = null,
                        enabled = true,
                        onClick = {
                            selectedPaths = if (allSelected) {
                                emptySet()
                            } else {
                                candidates.mapTo(LinkedHashSet()) { it.file.path }
                            }
                        }
                    )
                }
            }
        )

        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        if (candidates.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = navBarBottom),
                contentAlignment = Alignment.Center
            ) {
                FilesEmptyState(
                    icon = emptyIcon,
                    title = if (cleanerState.isScanning) "Scanning storage…" else emptyTitle,
                    subtitle = if (cleanerState.isScanning) cleanerState.stageLabel else emptySubtitle
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 18.dp,
                    end = 18.dp,
                    top = 8.dp,
                    bottom = 16.dp
                ),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                itemsIndexed(candidates, key = { _, c -> c.file.path }) { idx, candidate ->
                    val file = candidate.file
                    val isSelected = file.path in selectedPaths
                    FileListRow(
                        item = file,
                        title = file.name,
                        subtitle = candidate.groupSubtitle.ifBlank {
                            "${FileFormatters.formatBytes(file.sizeBytes)} · ${file.parentDisplayName}"
                        },
                        showDivider = false,
                        isSelected = isSelected,
                        isSelectionMode = true,
                        onClick = {
                            selectedPaths = if (isSelected) selectedPaths - file.path else selectedPaths + file.path
                        },
                        modifier = Modifier.m3ListCardItem(index = idx, totalCount = candidates.size)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 14.dp + navBarBottom)
            ) {
                FilesPillButton(
                    text = if (selectedItems.isNotEmpty()) {
                        "Delete ${selectedItems.size} ${if (selectedItems.size == 1) "file" else "files"} · ${FileFormatters.formatBytes(selectedBytes)}"
                    } else {
                        emptySelectionText
                    },
                    style = PillButtonStyle.DANGER,
                    enabled = selectedItems.isNotEmpty() && !cleanerState.isCleaning,
                    onClick = { confirmDeleteOpen = true }
                )
            }
        }
    }

    FilesBottomSheet(
        visible = confirmDeleteOpen,
        onDismissRequest = { confirmDeleteOpen = false }
    ) {
        val dismiss = LocalBottomSheetDismiss.current ?: { confirmDeleteOpen = false }
        Text(
            text = "Delete ${selectedItems.size} ${if (selectedItems.size == 1) "file" else "files"}?",
            style = FilesTypography.titleLarge,
            color = colors.ink
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "This permanently deletes ${FileFormatters.formatBytes(selectedBytes)} from your storage.",
            style = FilesTypography.bodyMedium,
            color = colors.mute
        )
        Spacer(Modifier.height(18.dp))
        FilesPillButton(
            text = "Delete permanently",
            style = PillButtonStyle.DANGER,
            onClick = {
                val toDelete = selectedItems.toList()
                selectedPaths = emptySet()
                dismiss()
                cleanerViewModel.cleanItems(toDelete, moveToTrash = false, onDone = onShowToast)
            }
        )
        Spacer(Modifier.height(8.dp))
        FilesPillButton(
            text = "Cancel",
            style = PillButtonStyle.GHOST,
            onClick = dismiss
        )
    }
}
