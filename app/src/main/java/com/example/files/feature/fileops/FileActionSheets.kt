package com.example.files.feature.fileops

import android.os.Environment
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.files.R
import com.example.files.core.common.AppResult
import com.example.files.core.common.FileFormatters
import com.example.files.core.designsystem.*
import com.example.files.core.designsystem.component.*
import com.example.files.domain.model.*
import com.example.files.domain.repository.StorageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface FileDialogRequest {
    data class CreateNew(val parentPath: String, val isFolder: Boolean) : FileDialogRequest
    data class Rename(val item: FileItem) : FileDialogRequest
    data class ConfirmMoveToTrash(val items: List<FileItem>, val keepDays: Int) : FileDialogRequest
    data class ConfirmPermanentDelete(val items: List<FileItem>, val title: String = "Delete permanently?") : FileDialogRequest
    data class Compress(val items: List<FileItem>, val defaultDestinationDir: String) : FileDialogRequest
    data class ExtractPassword(
        val archive: FileItem,
        val destinationDir: String,
        val selectedEntries: Set<String>? = null
    ) : FileDialogRequest
    data class PickFolderDestination(
        val title: String,
        val primaryButtonVerb: String,
        val initialPath: String = Environment.getExternalStorageDirectory().absolutePath,
        val onDestinationChosen: (String) -> Unit
    ) : FileDialogRequest
    data class Properties(
        val item: FileItem,
        val trashItem: TrashItem? = null
    ) : FileDialogRequest
}

@Stable
class FileDialogController {
    var activeRequest by mutableStateOf<FileDialogRequest?>(null)
        private set

    fun show(request: FileDialogRequest) {
        activeRequest = request
    }

    fun dismiss() {
        activeRequest = null
    }
}

@Composable
fun rememberFileDialogController(): FileDialogController = remember { FileDialogController() }

@Composable
fun FileActionSheetsHost(
    controller: FileDialogController,
    storageRepository: StorageRepository,
    onCreateSubmitted: (parentPath: String, name: String, isFolder: Boolean) -> Unit,
    onRenameSubmitted: (item: FileItem, newName: String) -> Unit,
    onConfirmTrash: (List<FileItem>) -> Unit,
    onConfirmPermanentDelete: (List<FileItem>) -> Unit,
    onCompressSubmitted: (items: List<FileItem>, destDir: String, baseName: String, format: ArchiveFormat, password: String?) -> Unit,
    onExtractWithPasswordSubmitted: (archive: FileItem, destDir: String, entries: Set<String>?, password: String) -> Unit,
    onCopyHashText: (label: String, hash: String) -> Unit,
    onListSubfolders: (suspend (String) -> List<File>)? = null
) {
    val req = controller.activeRequest
    FilesBottomSheet(
        visible = req != null,
        onDismissRequest = { controller.dismiss() },
        scrollable = req !is FileDialogRequest.PickFolderDestination && req !is FileDialogRequest.Properties
    ) {
        val animatedDismiss = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: { controller.dismiss() }
        val isImeVisible = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        val dismissCreateOrRename: () -> Unit = {
            if (isImeVisible) controller.dismiss() else animatedDismiss()
        }
        when (req) {
            is FileDialogRequest.CreateNew -> {
                CreateOrRenameSheetContent(
                    title = if (req.isFolder) stringResource(R.string.action_new_folder) else stringResource(R.string.action_new_file),
                    initialName = if (req.isFolder) "New folder" else "New file.txt",
                    isDirectory = req.isFolder,
                    confirmLabel = "Create",
                    onConfirm = { name ->
                        dismissCreateOrRename()
                        onCreateSubmitted(req.parentPath, name, req.isFolder)
                    },
                    onCancel = dismissCreateOrRename
                )
            }

            is FileDialogRequest.Rename -> {
                CreateOrRenameSheetContent(
                    title = stringResource(R.string.action_rename),
                    initialName = req.item.name,
                    isDirectory = req.item.isDirectory,
                    confirmLabel = stringResource(R.string.action_rename),
                    onConfirm = { newName ->
                        dismissCreateOrRename()
                        onRenameSubmitted(req.item, newName)
                    },
                    onCancel = dismissCreateOrRename
                )
            }

            is FileDialogRequest.ConfirmMoveToTrash -> {
                val colors = FilesTheme.colors
                val count = req.items.size
                val itemPlural = pluralStringResource(R.plurals.count_items, count, count)
                Text(
                    text = "Move to recycle bin?",
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "$itemPlural will be moved to the recycle bin and kept for ${req.keepDays} days.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = "Move to recycle bin",
                    style = PillButtonStyle.DANGER,
                    onClick = {
                        val items = req.items
                        controller.dismiss()
                        onConfirmTrash(items)
                    }
                )
                Spacer(Modifier.height(8.dp))
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = animatedDismiss
                )
            }

            is FileDialogRequest.ConfirmPermanentDelete -> {
                val colors = FilesTheme.colors
                val count = req.items.size
                val totalBytes = req.items.sumOf { it.sizeBytes }
                val itemPlural = pluralStringResource(R.plurals.count_items, count, count)
                Text(
                    text = req.title,
                    style = FilesTypography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "$itemPlural (${FileFormatters.formatBytes(totalBytes)}) will be permanently deleted. This can’t be undone.",
                    style = FilesTypography.bodyMedium,
                    color = colors.mute,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(14.dp))
                FilesPillButton(
                    text = stringResource(R.string.action_delete_forever),
                    style = PillButtonStyle.DANGER,
                    onClick = {
                        val items = req.items
                        controller.dismiss()
                        onConfirmPermanentDelete(items)
                    }
                )
                Spacer(Modifier.height(8.dp))
                FilesPillButton(
                    text = stringResource(R.string.action_cancel),
                    style = PillButtonStyle.GHOST,
                    onClick = animatedDismiss
                )
            }

            is FileDialogRequest.Compress -> {
                CompressSheetContent(
                    items = req.items,
                    onConfirm = { baseName, format, password ->
                        val dest = req.defaultDestinationDir
                        val list = req.items
                        controller.dismiss()
                        onCompressSubmitted(list, dest, baseName, format, password)
                    },
                    onCancel = animatedDismiss
                )
            }

            is FileDialogRequest.ExtractPassword -> {
                ExtractPasswordSheetContent(
                    archiveName = req.archive.name,
                    onSubmit = { pw ->
                        val arc = req.archive
                        val dst = req.destinationDir
                        val sel = req.selectedEntries
                        controller.dismiss()
                        onExtractWithPasswordSubmitted(arc, dst, sel, pw)
                    },
                    onCancel = animatedDismiss
                )
            }

            is FileDialogRequest.PickFolderDestination -> {
                FolderPickerSheetContent(
                    title = req.title,
                    primaryButtonVerb = req.primaryButtonVerb,
                    initialPath = req.initialPath,
                    onChosen = { chosenPath ->
                        val cb = req.onDestinationChosen
                        controller.dismiss()
                        cb(chosenPath)
                    },
                    onCancel = animatedDismiss,
                    onListSubfolders = onListSubfolders
                )
            }

            is FileDialogRequest.Properties -> {
                PropertiesSheetContent(
                    item = req.item,
                    trashItem = req.trashItem,
                    storageRepository = storageRepository,
                    onCopyHash = onCopyHashText,
                    onClose = animatedDismiss
                )
            }

            null -> Unit
        }
    }
}

@Composable
private fun CreateOrRenameSheetContent(
    title: String,
    initialName: String,
    isDirectory: Boolean,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit
) {
    val colors = FilesTheme.colors
    val focusRequester = remember { FocusRequester() }
    var value by remember(initialName) {
        mutableStateOf(stemSelectedTextFieldValue(initialName, isDirectory))
    }
    var validationError by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val trimmed = value.text.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == ".." || trimmed.contains('/') || trimmed.contains('\\')) {
            validationError = "Enter a valid name without / or \\"
            return
        }
        onConfirm(trimmed)
    }

    Text(
        text = title,
        style = FilesTypography.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(10.dp))
    FilesPromptField(
        value = value,
        onValueChange = {
            value = it
            validationError = null
        },
        placeholder = "Name",
        focusRequester = focusRequester,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() })
    )
    if (validationError != null) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = validationError!!,
            style = FilesTypography.bodySmall,
            color = colors.danger,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
    }
    Spacer(Modifier.height(12.dp))
    FilesPillButton(
        text = confirmLabel,
        style = PillButtonStyle.ACCENT,
        onClick = ::submit
    )
    Spacer(Modifier.height(8.dp))
    FilesPillButton(
        text = stringResource(R.string.action_cancel),
        style = PillButtonStyle.GHOST,
        onClick = onCancel
    )
}

@Composable
private fun CompressSheetContent(
    items: List<FileItem>,
    onConfirm: (baseName: String, format: ArchiveFormat, password: String?) -> Unit,
    onCancel: () -> Unit
) {
    val colors = FilesTheme.colors
    val defaultBase = remember(items) {
        if (items.size == 1) {
            val raw = items[0].name
            val dot = if (items[0].isDirectory) -1 else raw.lastIndexOf('.')
            if (dot > 0) raw.substring(0, dot) else raw
        } else {
            "Archive"
        }
    }
    var nameValue by remember(defaultBase) { mutableStateOf(stemSelectedTextFieldValue(defaultBase, true)) }
    var selectedFormat by remember { mutableStateOf(ArchiveFormat.ZIP) }
    var passwordValue by remember { mutableStateOf(TextFieldValue("")) }

    val itemPlural = pluralStringResource(R.plurals.count_items, items.size, items.size)
    val unselectedFmtBg = if (colors.isDark) colors.track else colors.bg

    Text(
        text = stringResource(R.string.action_compress),
        style = FilesTypography.emphasized.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Text(
        text = "Package $itemPlural into an archive",
        style = FilesTypography.bodySmall,
        color = colors.mute,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(14.dp))
    Text(
        text = "Archive name",
        style = FilesTypography.emphasized.labelMedium,
        color = colors.mute,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
    FilesPromptField(
        value = nameValue,
        onValueChange = { nameValue = it },
        placeholder = "Archive name"
    )
    Spacer(Modifier.height(12.dp))
    Text(
        text = "Format",
        style = FilesTypography.emphasized.labelMedium,
        color = colors.mute,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )

    // M3E shape-morphing format pills
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ArchiveFormat.entries.forEach { fmt ->
            val selected = fmt == selectedFormat
            val fmtCorner by androidx.compose.animation.core.animateDpAsState(
                targetValue = if (selected) 12.dp else 22.dp,
                animationSpec = com.example.files.core.designsystem.FilesMotionScheme.fastSpatialSpec(),
                label = "fmtCorner"
            )
            val fmtBg by androidx.compose.animation.animateColorAsState(
                targetValue = if (selected) colors.accent else unselectedFmtBg,
                animationSpec = com.example.files.core.designsystem.FilesMotionScheme.fastEffectsSpec(),
                label = "fmtBg"
            )
            val fmtFg by androidx.compose.animation.animateColorAsState(
                targetValue = if (selected) colors.accentInk else colors.ink,
                animationSpec = com.example.files.core.designsystem.FilesMotionScheme.fastEffectsSpec(),
                label = "fmtFg"
            )
            val fmtShape = androidx.compose.foundation.shape.RoundedCornerShape(fmtCorner)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .pressScale(0.95f)
                    .height(44.dp)
                    .clip(fmtShape)
                    .background(fmtBg)
                    .clickable(role = Role.RadioButton) {
                        selectedFormat = fmt
                        if (!fmt.supportsPasswordWrite) passwordValue = TextFieldValue("")
                    }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (selected) {
                    Icon(
                        imageVector = FilesIcons.Check,
                        contentDescription = null,
                        tint = fmtFg,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = fmt.label,
                    style = FilesTypography.emphasized.labelLarge,
                    color = fmtFg,
                    maxLines = 1
                )
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    Text(
        text = "Encryption",
        style = FilesTypography.emphasized.labelMedium,
        color = colors.mute,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
    if (selectedFormat.supportsPasswordWrite) {
        FilesPromptField(
            value = passwordValue,
            onValueChange = { passwordValue = it },
            placeholder = "Password (optional · AES-256)",
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
        )
    } else {
        Text(
            text = "AES password encryption requires ZIP format.",
            style = FilesTypography.bodySmall,
            color = colors.mute,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
        )
    }

    Spacer(Modifier.height(14.dp))
    FilesPillButton(
        text = "Compress $itemPlural",
        enabled = nameValue.text.isNotBlank(),
        onClick = {
            val base = nameValue.text.trim()
            val pw = passwordValue.text.takeIf { it.isNotEmpty() && selectedFormat.supportsPasswordWrite }
            onConfirm(base, selectedFormat, pw)
        }
    )
    Spacer(Modifier.height(8.dp))
    FilesPillButton(
        text = stringResource(R.string.action_cancel),
        style = PillButtonStyle.GHOST,
        onClick = onCancel
    )
}

@Composable
private fun ExtractPasswordSheetContent(
    archiveName: String,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit
) {
    val colors = FilesTheme.colors
    val focusRequester = remember { FocusRequester() }
    var pw by remember { mutableStateOf(TextFieldValue("")) }

    val isSheetExpanded = com.example.files.core.designsystem.component.LocalBottomSheetExpanded.current
    LaunchedEffect(isSheetExpanded) {
        if (isSheetExpanded) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Text(
        text = "Password required",
        style = FilesTypography.emphasized.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = "“$archiveName” is password protected.",
        style = FilesTypography.bodyMedium,
        color = colors.mute,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(10.dp))
    FilesPromptField(
        value = pw,
        onValueChange = { pw = it },
        placeholder = "Password",
        focusRequester = focusRequester,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (pw.text.isNotEmpty()) onSubmit(pw.text) })
    )
    Spacer(Modifier.height(12.dp))
    FilesPillButton(
        text = "Extract",
        enabled = pw.text.isNotEmpty(),
        onClick = { onSubmit(pw.text) }
    )
    Spacer(Modifier.height(8.dp))
    FilesPillButton(
        text = stringResource(R.string.action_cancel),
        style = PillButtonStyle.GHOST,
        onClick = onCancel
    )
}

@Composable
private fun FolderPickerSheetContent(
    title: String,
    primaryButtonVerb: String,
    initialPath: String,
    onChosen: (String) -> Unit,
    onCancel: () -> Unit,
    onListSubfolders: (suspend (String) -> List<File>)? = null
) {
    val colors = FilesTheme.colors
    val rootDir = remember { Environment.getExternalStorageDirectory().absolutePath }
    var currentDir by remember(initialPath) {
        val f = File(initialPath)
        mutableStateOf(if (f.exists() && f.isDirectory) f.absolutePath else rootDir)
    }
    var navDirection by remember { mutableIntStateOf(1) }
    val folderCache = remember { mutableStateMapOf<String, List<File>>() }

    LaunchedEffect(currentDir) {
        if (!folderCache.containsKey(currentDir)) {
            folderCache[currentDir] = withContext(Dispatchers.IO) {
                if (onListSubfolders != null) {
                    onListSubfolders(currentDir)
                } else {
                    File(currentDir).listFiles()
                        ?.filter { it.isDirectory && !it.name.startsWith(".") && it.name != ".files_trash" }
                        ?.sortedBy { it.name.lowercase() }
                        ?: emptyList()
                }
            }
        }
    }

    Text(
        text = title,
        style = FilesTypography.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    Spacer(Modifier.height(6.dp))

    val displayCurrent = if (currentDir == rootDir) "Internal storage" else currentDir.removePrefix("$rootDir/")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AnimatedVisibility(
            visible = currentDir != rootDir && File(currentDir).parent != null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140))
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(FilesShapes.Pill)
                        .background(colors.track)
                        .clickable(role = Role.Button) {
                            val parent = File(currentDir).parent ?: rootDir
                            navDirection = -1
                            currentDir = if (parent == rootDir || parent.startsWith("$rootDir/")) parent else rootDir
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = FilesIcons.ChevronLeft,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = colors.ink,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
            }
        }
        AnimatedContent(
            targetState = displayCurrent,
            transitionSpec = {
                val dir = navDirection
                (slideInHorizontally(tween(220)) { width -> dir * (width / 5) } + fadeIn(tween(200)))
                    .togetherWith(
                        slideOutHorizontally(tween(180)) { width -> -dir * (width / 5) } + fadeOut(tween(150))
                    )
            },
            label = "folderPickerBreadcrumb"
        ) { pathLabel ->
            Text(
                text = pathLabel,
                style = FilesTypography.labelLarge,
                color = colors.mute,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    val maxListHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.45f).dp.coerceIn(180.dp, 420.dp)
    AnimatedContent(
        targetState = currentDir,
        transitionSpec = {
            val dir = navDirection
            (slideInHorizontally(tween(240)) { width -> dir * (width / 3) } + fadeIn(tween(220)))
                .togetherWith(
                    slideOutHorizontally(tween(200)) { width -> -dir * (width / 3) } + fadeOut(tween(160))
                )
        },
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
        label = "folderPickerList"
    ) { targetDir ->
        val dirSubFolders = folderCache[targetDir].orEmpty()
        val pickerListState = androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(
            state = pickerListState,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp, max = maxListHeight)
                .absorbSheetInnerOverscroll(
                    canScrollBackward = { pickerListState.canScrollBackward },
                    canScrollForward = { pickerListState.canScrollForward }
                )
        ) {
            items(dirSubFolders, key = { it.absolutePath }) { dir ->
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(colors.line)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) {
                                navDirection = 1
                                currentDir = dir.absolutePath
                            }
                            .heightIn(min = 76.dp)
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(FilesShapes.SmallIconTile)
                                .background(colors.folderColor),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = FilesIcons.Folder,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                        Text(
                            text = dir.name,
                            style = FilesTypography.bodyLarge,
                            color = colors.ink,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = FilesIcons.ChevronRight,
                            contentDescription = null,
                            tint = colors.mute,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    FilesPillButton(
        text = "$primaryButtonVerb “${if (currentDir == rootDir) "Internal storage" else File(currentDir).name}”",
        style = PillButtonStyle.ACCENT,
        onClick = { onChosen(currentDir) }
    )
    Spacer(Modifier.height(8.dp))
    FilesPillButton(
        text = stringResource(R.string.action_cancel),
        style = PillButtonStyle.GHOST,
        onClick = onCancel
    )
}

@Composable
private fun PropertiesSheetContent(
    item: FileItem,
    trashItem: TrashItem?,
    storageRepository: StorageRepository,
    onCopyHash: (String, String) -> Unit,
    onClose: () -> Unit
) {
    val colors = FilesTheme.colors
    val scope = rememberCoroutineScope()

    var details by remember(item.path) { mutableStateOf<FileDetails?>(null) }
    var loadingDetails by remember(item.path) { mutableStateOf(true) }

    var hashProgress by remember(item.path) { mutableFloatStateOf(0f) }
    var computingHashes by remember(item.path) { mutableStateOf(false) }
    var hashes by remember(item.path) { mutableStateOf<FileHashes?>(null) }
    var hashError by remember(item.path) { mutableStateOf<String?>(null) }

    LaunchedEffect(item) {
        loadingDetails = true
        when (val res = storageRepository.getFileDetails(item)) {
            is AppResult.Success -> details = res.data
            is AppResult.Error -> Unit
        }
        loadingDetails = false
    }

    Text(
        text = stringResource(R.string.action_properties),
        style = FilesTypography.titleLarge,
        color = colors.ink,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    )
    Spacer(Modifier.height(6.dp))

    val propsScrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 430.dp)
            .absorbSheetInnerOverscroll(
                canScrollBackward = { propsScrollState.canScrollBackward },
                canScrollForward = { propsScrollState.canScrollForward }
            )
            .verticalScroll(propsScrollState, overscrollEffect = null)
    ) {
        val propRows = buildList<Triple<String, String, (() -> Unit)?>> {
            add(Triple("Name", item.name, null))
            val typeText = if (item.isDirectory) {
                "Folder"
            } else {
                val ext = item.name.substringAfterLast('.', "").uppercase()
                if (ext.isNotEmpty() && ext != item.name.uppercase()) "$ext · ${item.mimeType}" else item.mimeType
            }
            add(Triple("Type", typeText, null))

            if (item.isDirectory) {
                val countVal = details?.recursiveItemCount?.let { "$it items" }
                    ?: item.childCount?.let { "$it direct items" }
                    ?: if (loadingDetails) "Calculating…" else "0 items"
                val sizeVal = details?.recursiveFolderSize?.let { FileFormatters.formatBytes(it) }
                    ?: if (loadingDetails) "Calculating…" else FileFormatters.formatBytes(item.sizeBytes)
                add(Triple("Items", countVal, null))
                add(Triple("Size", sizeVal, null))
            } else {
                add(Triple("Size", "${FileFormatters.formatBytes(item.sizeBytes)} (${item.sizeBytes} B)", null))
            }

            if (trashItem != null) {
                add(Triple("Original location", trashItem.originalPath, null))
                add(Triple("Deleted", FileFormatters.formatFullDateTime(trashItem.deletedAtMs), null))
            } else {
                add(Triple("Path", if (item.isVaultItem) "Private vault" else item.path, null))
                add(Triple("Modified", FileFormatters.formatFullDateTime(item.lastModifiedMs), null))
            }

            details?.let { d ->
                d.createdMs?.takeIf { it > 0L }?.let {
                    add(Triple("Created", FileFormatters.formatFullDateTime(it), null))
                }
                d.accessedMs?.takeIf { it > 0L }?.let {
                    add(Triple("Accessed", FileFormatters.formatFullDateTime(it), null))
                }
                val perm = d.permissions ?: item.unixPermissions
                if (!perm.isNullOrBlank()) {
                    add(Triple("Permissions", perm, null))
                }
                val own = d.owner ?: item.ownerGroup
                if (!own.isNullOrBlank()) {
                    add(Triple("Owner", own, null))
                }
                if (d.imageWidth != null && d.imageHeight != null && d.imageWidth > 0 && d.imageHeight > 0) {
                    add(Triple("Dimensions", "${d.imageWidth} × ${d.imageHeight} px", null))
                }
                d.cameraMakeModel?.takeIf { it.isNotBlank() }?.let {
                    add(Triple("Camera", it, null))
                }
                d.dateTaken?.takeIf { it.isNotBlank() }?.let {
                    add(Triple("Date taken", it, null))
                }
                d.apertureIsoExposure?.takeIf { it.isNotBlank() }?.let {
                    add(Triple("Exposure", it, null))
                }
                d.gpsCoordinates?.takeIf { it.isNotBlank() }?.let {
                    add(Triple("GPS", it, null))
                }
                d.durationMs?.takeIf { it > 0L }?.let {
                    add(Triple("Duration", FileFormatters.formatDurationMmSs(it), null))
                }
                d.videoCodec?.takeIf { it.isNotBlank() }?.let {
                    add(Triple("Video codec", it, null))
                }
                d.audioCodec?.takeIf { it.isNotBlank() }?.let {
                    add(Triple("Audio codec", it, null))
                }
                d.bitrateKbps?.takeIf { it > 0 }?.let {
                    add(Triple("Bitrate", "$it kbps", null))
                }
            }

            if (!item.isDirectory && !item.isVaultItem && trashItem == null && hashes != null) {
                val h = hashes!!
                add(Triple("MD5", h.md5) { onCopyHash("MD5", h.md5) })
                add(Triple("SHA-1", h.sha1) { onCopyHash("SHA-1", h.sha1) })
                add(Triple("SHA-256", h.sha256) { onCopyHash("SHA-256", h.sha256) })
            }
        }

        propRows.forEachIndexed { idx, (label, value, onRowClick) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .m3ListCardItem(index = idx, totalCount = propRows.size)
                    .then(if (onRowClick != null) Modifier.clickable(onClick = onRowClick) else Modifier)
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

        // On-demand MD5 / SHA-1 / SHA-256 Checksum Calculator (Prompt Section 1.5)
        if (!item.isDirectory && !item.isVaultItem && trashItem == null && hashes == null) {
            Spacer(Modifier.height(10.dp))
            when {
                computingHashes -> {
                    Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
                        Text(
                            text = "Calculating checksums… ${(hashProgress * 100).toInt()}%",
                            style = FilesTypography.bodySmall,
                            color = colors.mute
                        )
                        Spacer(Modifier.height(6.dp))
                        com.example.files.core.designsystem.component.FilesWavyLinearProgressIndicator(
                            progress = hashProgress,
                            color = colors.accent,
                            trackColor = colors.track,
                            strokeWidth = 5.dp,
                            waveAmplitude = 2.5.dp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                else -> {
                    if (hashError != null) {
                        Text(
                            text = hashError!!,
                            style = FilesTypography.bodySmall,
                            color = colors.danger,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                    FilesPillButton(
                        text = "Calculate MD5 / SHA-1 / SHA-256",
                        style = PillButtonStyle.GHOST,
                        onClick = {
                            computingHashes = true
                            hashError = null
                            hashProgress = 0f
                            scope.launch {
                                storageRepository.computeHashesWithProgress(item) { p ->
                                    hashProgress = p
                                }.collectLatest { res ->
                                    computingHashes = false
                                    when (res) {
                                        is AppResult.Success -> hashes = res.data
                                        is AppResult.Error -> hashError = res.message
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    val dismissSheet = com.example.files.core.designsystem.component.LocalBottomSheetDismiss.current ?: onClose
    FilesPillButton(
        text = stringResource(R.string.action_close),
        style = PillButtonStyle.GHOST,
        onClick = dismissSheet
    )
}

/**
 * Global foreground operation progress banner + sheet + conflict resolution dialog (Prompt Section 1.5).
 */
@Composable
fun FileOperationProgressOverlay(
    progress: FileOperationProgress?,
    onTogglePause: () -> Unit,
    onCancel: () -> Unit,
    onResolveConflict: (ConflictDecision) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    var applyToAll by remember(progress?.conflictRequest?.id) { mutableStateOf(false) }

    // Conflict Resolution Bottom Sheet (Replace / Keep both / Skip + Apply to all)
    val conflict = progress?.conflictRequest
    FilesBottomSheet(
        visible = conflict != null,
        onDismissRequest = { /* Conflict requires explicit decision */ }
    ) {
        if (conflict != null) {
            Text(
                text = "File already exists",
                style = FilesTypography.emphasized.titleLarge,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "“${conflict.sourceName}” already exists in ${File(conflict.destinationPath).parent ?: conflict.destinationPath}.",
                style = FilesTypography.bodyMedium,
                color = colors.mute,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(FilesShapes.PopupItem)
                    .clickable(role = Role.Checkbox) { applyToAll = !applyToAll }
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularCheckbox(checked = applyToAll)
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
                onClick = { onResolveConflict(ConflictDecision(ConflictAction.KEEP_BOTH, applyToAll)) }
            )
            Spacer(Modifier.height(8.dp))
            FilesPillButton(
                text = "Replace existing",
                style = PillButtonStyle.DANGER,
                onClick = { onResolveConflict(ConflictDecision(ConflictAction.REPLACE, applyToAll)) }
            )
            Spacer(Modifier.height(8.dp))
            FilesPillButton(
                text = "Skip",
                style = PillButtonStyle.GHOST,
                onClick = { onResolveConflict(ConflictDecision(ConflictAction.SKIP, applyToAll)) }
            )
        }
    }
}
