package com.example.files.navigation

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.files.MainActivity
import com.example.files.core.designsystem.dock.LocalLiquidGlassContentBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.example.files.core.common.AppResult
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.PermissionHelper
import com.example.files.core.designsystem.FilesMotion
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.LocalCreatePillExpanded
import com.example.files.core.designsystem.LocalMiniPlayerVisible
import com.example.files.core.designsystem.LocalMusicPillExpanded
import com.example.files.core.designsystem.LocalOpenSettings
import com.example.files.core.designsystem.LocalSetCreatePillExpanded
import com.example.files.core.designsystem.LocalSetSelectionBarVisible
import com.example.files.core.designsystem.component.FilesToastHost
import com.example.files.core.designsystem.component.FloatingBottomDock
import com.example.files.core.designsystem.component.FloatingMusicPill
import com.example.files.core.designsystem.component.FloatingPasteBar
import com.example.files.core.designsystem.component.FloatingSideDock
import com.example.files.core.designsystem.component.LocalBottomBarScrollListener
import com.example.files.core.designsystem.dock.kernelSuGlassBackdrop
import com.example.files.core.designsystem.component.MainDockTab
import com.example.files.core.designsystem.component.rememberFilesToastState
import com.example.files.feature.fileops.FileActionSheetsHost
import com.example.files.feature.fileops.FileDialogController
import com.example.files.feature.fileops.FileDialogRequest
import com.example.files.feature.fileops.rememberFileDialogController
import com.example.files.domain.model.AppSettings
import com.example.files.domain.model.ArchiveFormat
import com.example.files.domain.model.ClipboardMode
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.StorageVolumeInfo
import com.example.files.domain.model.ThemeMode
import com.example.files.domain.model.TrashItem
import com.example.files.domain.repository.ApkInstallerRepository
import com.example.files.domain.repository.CleanerRepository
import com.example.files.domain.repository.FavoritesRepository
import com.example.files.domain.repository.FileOperationManager
import com.example.files.domain.repository.RootRepository
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.TrashRepository
import com.example.files.domain.repository.VaultRepository
import com.example.files.feature.apk.ApkInstallSheetHost
import com.example.files.feature.apps.AppsScreen
import com.example.files.feature.apps.AppsViewModel
import com.example.files.feature.archive.ArchiveViewerScreen
import com.example.files.feature.archive.ArchiveViewerSheet
import com.example.files.feature.archive.ArchiveViewModel
import com.example.files.feature.cleaner.CleanerScreen
import com.example.files.feature.cleaner.CleanerViewModel
import com.example.files.feature.cleaner.DuplicateFilesScreen
import com.example.files.feature.cleaner.FreeUpSpaceSheet
import com.example.files.feature.cleaner.InstallationFilesScreen
import com.example.files.feature.cleaner.LargeFilesScreen
import com.example.files.feature.cleaner.ManageStorageScreen
import com.example.files.feature.cleaner.MemoryDetailsScreen
import com.example.files.feature.cleaner.StorageDetailsScreen
import com.example.files.feature.favorites.FavoritesScreen
import com.example.files.feature.favorites.FavoritesViewModel
import com.example.files.feature.fileops.FileActionCallbacks
import com.example.files.feature.fileops.FileMenuBuilder
import com.example.files.feature.fileops.FileOperationProgressOverlay
import com.example.files.feature.fileops.FileSystemActions
import com.example.files.feature.folder.FolderScreen
import com.example.files.feature.folder.FolderViewModel
import com.example.files.feature.home.HomeScreen
import com.example.files.feature.home.HomeViewModel
import com.example.files.feature.onboarding.OnboardingScreen
import com.example.files.feature.root.RootExplorerScreen
import com.example.files.feature.root.RootExplorerViewModel
import com.example.files.feature.search.SearchScreen
import com.example.files.feature.search.SearchViewModel
import com.example.files.feature.settings.SettingsScreen
import com.example.files.feature.trash.TrashScreen
import com.example.files.feature.trash.TrashViewModel
import com.example.files.feature.vault.ChangePinSheet
import com.example.files.feature.vault.VaultGateSheet
import com.example.files.feature.vault.VaultScreen
import com.example.files.feature.vault.VaultViewModel
import com.example.files.feature.viewer.audio.AudioPlayerScreen
import com.example.files.feature.viewer.document.DocumentViewerScreen
import com.example.files.feature.viewer.photo.PhotoViewerScreen
import com.example.files.feature.viewer.text.TextEditorScreen
import com.example.files.feature.viewer.video.VideoViewerScreen
import com.example.files.feature.viewer.video.VideoViewerViewModel
import com.example.files.service.AudioPlaybackController
import kotlinx.coroutines.launch
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object FilesDestinations {
    const val HOME = "home"
    const val SETTINGS = "settings"
    const val SEARCH = "search"
    const val FOLDER = "folder/{path}"
    const val CATEGORY = "category/{category}"
    const val FAVORITES = "favorites"
    const val TRASH = "trash"
    const val VAULT = "vault"
    const val APPS = "apps"
    const val CLEANER = "cleaner"
    const val STORAGE_DETAILS = "storage_details"
    const val MEMORY_DETAILS = "memory_details"
    const val INSTALLATION_FILES = "installation_files"
    const val LARGE_FILES = "large_files"
    const val DUPLICATE_FILES = "duplicate_files"
    const val ROOT = "root"
    const val VIEWER_PHOTO = "viewer_photo/{path}"
    const val VIEWER_VIDEO = "viewer_video/{filePath}"
    const val VIEWER_AUDIO = "viewer_audio"
    const val VIEWER_DOCUMENT = "viewer_document/{path}"
    const val VIEWER_TEXT = "viewer_text/{path}"
    const val VIEWER_ARCHIVE = "viewer_archive/{filePath}"
    const val ONBOARDING = "onboarding"

    fun folder(path: String): String = "folder/${URLEncoder.encode(path, StandardCharsets.UTF_8.name())}"
    fun category(cat: FileCategory): String = "category/${cat.name}"
    fun categoryRecent(): String = "category/RECENT"
    fun viewerPhoto(path: String): String = "viewer_photo/${URLEncoder.encode(path, StandardCharsets.UTF_8.name())}"
    fun viewerVideo(path: String): String = "viewer_video/${URLEncoder.encode(path, StandardCharsets.UTF_8.name())}"
    fun viewerDocument(path: String): String = "viewer_document/${URLEncoder.encode(path, StandardCharsets.UTF_8.name())}"
    fun viewerText(path: String): String = "viewer_text/${URLEncoder.encode(path, StandardCharsets.UTF_8.name())}"
    fun viewerArchive(path: String): String = "viewer_archive/${URLEncoder.encode(path, StandardCharsets.UTF_8.name())}"
}

@Composable
fun FilesNavHost(
    navController: NavHostController = rememberNavController(),
    settingsRepository: SettingsRepository,
    storageRepository: StorageRepository,
    trashRepository: TrashRepository,
    favoritesRepository: FavoritesRepository,
    fileOperationManager: FileOperationManager,
    vaultRepository: VaultRepository,
    apkInstallerRepository: ApkInstallerRepository,
    rootRepository: RootRepository,
    cleanerRepository: CleanerRepository,
    audioPlaybackController: AudioPlaybackController,
    hasAllFilesAccess: Boolean,
    onGrantAllFilesAccess: () -> Unit,
    incomingIntent: Intent? = null,
    homeViewModel: HomeViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val colors = FilesTheme.colors
    val toastState = rememberFilesToastState()
    val dialogController = rememberFileDialogController()
    var showFreeUpSheet by rememberSaveable { mutableStateOf(false) }
    var showChangePinSheetInSettings by rememberSaveable { mutableStateOf(false) }
    val cleanerViewModel: CleanerViewModel = hiltViewModel()
    val searchViewModel: SearchViewModel = hiltViewModel()

    val isPinConfigured by vaultRepository.isPinConfigured.collectAsStateWithLifecycle(initialValue = null)

    val loadedSettings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    val settings = loadedSettings ?: run {
        Box(modifier = modifier.fillMaxSize().background(colors.bg))
        return
    }
    val clipboardPayload by fileOperationManager.clipboard.collectAsStateWithLifecycle()
    val activeOperation by fileOperationManager.activeOperation.collectAsStateWithLifecycle()

    LaunchedEffect(fileOperationManager) {
        fileOperationManager.operationCompletedEvents.collect { event ->
            val msg = event.errorMessage ?: event.completedMessage
            if (!msg.isNullOrBlank()) {
                toastState.show(msg)
            }
        }
    }
    val audioState by audioPlaybackController.playbackState.collectAsStateWithLifecycle()
    val trashItems by trashRepository.observeTrashItems().collectAsStateWithLifecycle(emptyList())
    val vaultItems by vaultRepository.observeVaultItems().collectAsStateWithLifecycle(emptyList())
    val storageBreakdown by storageRepository.observeStorageBreakdown().collectAsStateWithLifecycle(null)

    var nowPlayingOpen by rememberSaveable { mutableStateOf(false) }
    var activeArchiveSheetPath by rememberSaveable { mutableStateOf<String?>(null) }
    var activeRootViewModel by remember { mutableStateOf<RootExplorerViewModel?>(null) }
    val nowPlayingVisible = nowPlayingOpen && audioState.currentItem != null
    val chromeHidden = remember { Animatable(0f) }
    var playerDragging by remember { mutableStateOf(false) }
    var playerDragProgress by remember { mutableFloatStateOf(0f) }
    var dockHeightPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(nowPlayingVisible, playerDragging) {
        if (playerDragging) return@LaunchedEffect
        chromeHidden.animateTo(
            if (nowPlayingVisible) 1f else 0f,
            spring(dampingRatio = 0.9f, stiffness = 350f)
        )
    }

    LaunchedEffect(playerDragProgress, playerDragging) {
        if (playerDragging) chromeHidden.snapTo(1f - playerDragProgress)
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route.orEmpty()

    val safLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri != null) {
            scope.launch {
                storageRepository.persistSafTreePermission(treeUri)
                toastState.show("Access granted to storage volume")
            }
        }
    }

    var pendingVaultImportItems by remember { mutableStateOf<List<FileItem>?>(null) }

    val latestCurrentRoute by rememberUpdatedState(currentRoute)
    val latestBackStackEntry by rememberUpdatedState(navBackStackEntry)
    val latestClipboardPayload by rememberUpdatedState(clipboardPayload)
    val latestActiveRootViewModel by rememberUpdatedState(activeRootViewModel)
    val latestSettings by rememberUpdatedState(settings)

    val fileActionCallbacks = remember(navController, context, scope) {
        object : FileActionCallbacks {
            override fun onOpenItem(item: FileItem) {
                if (item.isDirectory) {
                    navController.navigate(FilesDestinations.folder(item.path))
                    return
                }

                when (item.category) {
                    FileCategory.IMAGES -> {
                        navController.navigate(FilesDestinations.viewerPhoto(item.path))
                    }
                    FileCategory.VIDEOS -> {
                        val videoTarget = if (item.isVaultItem && item.vaultId != null) {
                            "vault://${item.vaultId}"
                        } else {
                            item.path
                        }
                        navController.navigate(FilesDestinations.viewerVideo(videoTarget))
                    }
                    FileCategory.AUDIO -> {
                        val currentPath = audioPlaybackController.playbackState.value.currentItem?.path
                        val queued = com.example.files.feature.fileops.MediaViewerQueue.consumeFor(item.path)
                        if (currentPath != item.path) {
                            if (queued != null && queued.first.isNotEmpty()) {
                                audioPlaybackController.playQueue(queued.first, queued.second)
                            } else {
                                audioPlaybackController.playQueue(listOf(item), 0)
                            }
                        }
                        nowPlayingOpen = true
                    }
                    FileCategory.DOCUMENTS -> {
                        val ext = item.name.substringAfterLast('.', "").lowercase()
                        if (ext == "pdf" || ext == "docx" || ext == "xlsx" || ext == "pptx") {
                            navController.navigate(FilesDestinations.viewerDocument(item.path))
                        } else {
                            navController.navigate(FilesDestinations.viewerText(item.path))
                        }
                    }
                    FileCategory.TEXT -> {
                        navController.navigate(FilesDestinations.viewerText(item.path))
                    }
                    FileCategory.ARCHIVES -> {
                        val archiveTarget = if (item.isVaultItem && item.vaultId != null) {
                            "vault://${item.vaultId}"
                        } else {
                            item.path
                        }
                        activeArchiveSheetPath = archiveTarget
                    }
                    FileCategory.APPS -> {
                        onInstallApk(item)
                    }
                    FileCategory.DOWNLOADS, FileCategory.OTHER -> {
                        if (FileCategoryClassifier.isEditableTextFile(item.name, item.mimeType)) {
                            navController.navigate(FilesDestinations.viewerText(item.path))
                        } else if (FileCategoryClassifier.isArchiveFile(item.name)) {
                            val archiveTarget = if (item.isVaultItem && item.vaultId != null) {
                                "vault://${item.vaultId}"
                            } else {
                                item.path
                            }
                            activeArchiveSheetPath = archiveTarget
                        } else {
                            onOpenWith(item)
                        }
                    }
                }
            }

            override fun onOpenWith(item: FileItem) {
                if (item.isVaultItem && item.vaultId != null) {
                    scope.launch {
                        val decrypted = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            val cacheDir = File(context.cacheDir, "vault_ephemeral").apply { mkdirs() }
                            val safeName = item.name.replace('/', '_').ifBlank { "vault_file" }
                            val tempFile = File(cacheDir, "${item.vaultId}_$safeName")
                            when (val res = vaultRepository.openDecryptedStream(item.vaultId)) {
                                is AppResult.Success -> {
                                    res.data.use { inp ->
                                        tempFile.outputStream().use { out -> inp.copyTo(out) }
                                    }
                                    item.copy(path = tempFile.absolutePath, isVaultItem = false)
                                }
                                is AppResult.Error -> {
                                    null
                                }
                            }
                        }
                        if (decrypted != null) {
                            FileSystemActions.openWithExternalApp(context, decrypted) { msg ->
                                toastState.show(msg)
                            }
                        } else {
                            toastState.show("Couldn’t decrypt file from Vault")
                        }
                    }
                } else {
                    FileSystemActions.openWithExternalApp(context, item) { msg ->
                        toastState.show(msg)
                    }
                }
            }

            override fun onEditText(item: FileItem) {
                navController.navigate(FilesDestinations.viewerText(item.path))
            }

            override fun onInstallApk(item: FileItem) {
                scope.launch {
                    apkInstallerRepository.prepareInstall(item)
                }
            }

            override fun onExtractHere(item: FileItem) {
                val destDir = File(item.path).parent ?: return
                fileOperationManager.enqueueExtract(
                    archiveItem = item,
                    destinationDirPath = destDir
                )
                toastState.show("Extracting ${item.name}…")
            }

            override fun onExtractTo(item: FileItem) {
                dialogController.show(
                    FileDialogRequest.PickFolderDestination(
                        title = "Extract to…",
                        primaryButtonVerb = "Extract here",
                        initialPath = File(item.path).parent ?: Environment.getExternalStorageDirectory().absolutePath,
                        onDestinationChosen = { chosenDir ->
                            fileOperationManager.enqueueExtract(
                                archiveItem = item,
                                destinationDirPath = chosenDir
                            )
                            toastState.show("Extracting ${item.name}…")
                        }
                    )
                )
            }

            override fun onCut(items: List<FileItem>) {
                fileOperationManager.setClipboard(ClipboardMode.CUT, items)
                toastState.show("Cut ${items.size} item${if (items.size == 1) "" else "s"}")
            }

            override fun onCopy(items: List<FileItem>) {
                fileOperationManager.setClipboard(ClipboardMode.COPY, items)
                toastState.show("Copied ${items.size} item${if (items.size == 1) "" else "s"}")
            }

            override fun onPasteHere() {
                val clipboard = latestClipboardPayload ?: return
                if (latestCurrentRoute == FilesDestinations.ROOT) {
                    val rootVm = latestActiveRootViewModel
                    if (rootVm != null) {
                        rootVm.pasteItems(
                            items = clipboard.items,
                            isMove = clipboard.mode == ClipboardMode.CUT
                        )
                        fileOperationManager.clearClipboard()
                        toastState.show("Pasting items…")
                    } else {
                        toastState.show("Root explorer is not ready")
                    }
                    return
                }
                val currentPath = (latestBackStackEntry?.arguments?.getString("path"))?.let {
                    URLDecoder.decode(it, StandardCharsets.UTF_8.name())
                } ?: Environment.getExternalStorageDirectory().absolutePath

                val hasRoot = rootRepository.isRootAvailable.value ||
                    com.topjohnwu.superuser.Shell.getCachedShell()?.isRoot == true
                val needsRootPaste = hasRoot && (
                    com.example.files.data.storage.StoragePathsAndSafHelper.isRestrictedAndroidSubtree(currentPath) ||
                        clipboard.items.any { item ->
                            val f = File(item.path)
                            com.example.files.data.storage.StoragePathsAndSafHelper.isRestrictedAndroidSubtree(item.path) ||
                                !f.exists() || !f.canRead()
                        }
                    )
                if (needsRootPaste) {
                    val isMove = clipboard.mode == ClipboardMode.CUT
                    val srcParents = clipboard.items.mapNotNull { File(it.path).parent }.distinct()
                    fileOperationManager.clearClipboard()
                    toastState.show("Pasting items…")
                    scope.launch {
                        when (val res = rootRepository.copyOrMoveRootPaths(
                            sourcePaths = clipboard.items.map { it.path },
                            destinationDirPath = currentPath,
                            isMove = isMove
                        )) {
                            is com.example.files.core.common.AppResult.Success -> {
                                val affected = buildList {
                                    add(currentPath)
                                    if (isMove) addAll(srcParents)
                                }.distinct()
                                storageRepository.notifyPathsChanged(*affected.toTypedArray())
                                val verb = if (isMove) "Moved" else "Copied"
                                toastState.show("$verb ${res.data} item${if (res.data == 1) "" else "s"}")
                            }
                            is com.example.files.core.common.AppResult.Error -> {
                                toastState.show(res.message)
                            }
                        }
                    }
                    return
                }

                fileOperationManager.enqueueCopyOrMove(
                    items = clipboard.items,
                    destinationDirPath = currentPath,
                    isMove = clipboard.mode == ClipboardMode.CUT
                )
                fileOperationManager.clearClipboard()
                toastState.show("Pasting items…")
            }

            override fun onRenameRequest(item: FileItem) {
                dialogController.show(FileDialogRequest.Rename(item))
            }

            override fun onDeleteToTrashRequest(items: List<FileItem>) {
                val curSettings = latestSettings
                if (curSettings.moveToRecycleBin) {
                    dialogController.show(
                        FileDialogRequest.ConfirmMoveToTrash(
                            items = items,
                            keepDays = curSettings.keepDeletedDays.days
                        )
                    )
                } else {
                    dialogController.show(
                        FileDialogRequest.ConfirmPermanentDelete(items = items)
                    )
                }
            }

            override fun onCompressRequest(items: List<FileItem>) {
                val firstItem = items.firstOrNull()
                val defaultDest = firstItem?.parentPath?.takeIf { it.isNotBlank() }
                    ?: firstItem?.path?.let { File(it).parent }?.takeIf { it.isNotBlank() }
                    ?: Environment.getExternalStorageDirectory().absolutePath
                dialogController.show(
                    FileDialogRequest.Compress(
                        items = items,
                        defaultDestinationDir = defaultDest
                    )
                )
            }

            override fun onShare(items: List<FileItem>) {
                scope.launch {
                    val preparedItems = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        items.map { item ->
                            if (item.isDirectory || FileSystemActions.resolveContentUri(context, item) != null) {
                                item
                            } else {
                                val staged = FileSystemActions.stageStreamToCache(
                                    context = context,
                                    fileName = item.name,
                                    inputStream = rootRepository.openRootInputStream(item.path)
                                )
                                if (staged != null) item.copy(path = staged.absolutePath) else item
                            }
                        }
                    }
                    FileSystemActions.shareItems(context, preparedItems) { msg ->
                        toastState.show(msg)
                    }
                }
            }

            override fun onCopyPath(path: String) {
                FileSystemActions.copyTextToClipboard(
                    context = context,
                    label = "File Path",
                    text = path,
                    toastText = "Path copied to clipboard"
                ) { msg -> toastState.show(msg) }
            }

            override fun onToggleBookmark(item: FileItem) {
                scope.launch {
                    val isFav = favoritesRepository.toggleFavorite(item)
                    toastState.show(if (isFav) "Added to favorites" else "Removed from favorites")
                }
            }

            override fun onCreateShortcut(item: FileItem) {
                FileSystemActions.pinShortcutToLauncher(
                    context = context,
                    targetActivityClass = MainActivity::class.java,
                    item = item
                ) { msg -> toastState.show(msg) }
            }

            override fun onMoveToVault(items: List<FileItem>) {
                if (items.isEmpty()) return
                scope.launch {
                    when (val res = vaultRepository.importFilesToVault(items)) {
                        is AppResult.Success -> {
                            toastState.show("Moved ${res.data} items to Private vault")
                        }
                        is AppResult.Error -> {
                            toastState.show("Vault error: ${res.message}")
                        }
                    }
                }
            }

            override fun onPropertiesRequest(item: FileItem) {
                dialogController.show(FileDialogRequest.Properties(item))
            }
        }
    }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val shouldShowBottomDock = !isViewerRoute(currentRoute) && currentRoute != FilesDestinations.ONBOARDING && !nowPlayingOpen

    val backStackEntries by navController.currentBackStack.collectAsStateWithLifecycle()
    val lastTopLevelRoute = backStackEntries
        .lastOrNull {
            it.destination.route in setOf(
                FilesDestinations.HOME,
                FilesDestinations.SETTINGS,
                FilesDestinations.SEARCH
            )
        }
        ?.destination
        ?.route
    val isSearchRoute = currentRoute == FilesDestinations.SEARCH ||
        lastTopLevelRoute == FilesDestinations.SEARCH

    val selectedDockTab = when {
        isSearchRoute -> MainDockTab.HOME
        currentRoute == FilesDestinations.SETTINGS -> MainDockTab.SETTINGS
        else -> MainDockTab.HOME
    }

    val startDestination = remember {
        if (!settings.onboardingCompleted) {
            FilesDestinations.ONBOARDING
        } else {
            FilesDestinations.HOME
        }
    }

    LaunchedEffect(incomingIntent) {
        val targetIntent = incomingIntent ?: return@LaunchedEffect
        if (targetIntent.getBooleanExtra(com.example.files.service.MediaPlaybackService.EXTRA_OPEN_AUDIO_PLAYER, false)) {
            if (audioState.currentItem != null) {
                nowPlayingOpen = true
            }
            return@LaunchedEffect
        }
        if (targetIntent.action == Intent.ACTION_VIEW) {
            val uri = targetIntent.data ?: return@LaunchedEffect
            val path = if (uri.scheme == "file") {
                uri.path.orEmpty()
            } else {
                uri.toString()
            }
            if (path.isNotBlank()) {
                val mime = targetIntent.type ?: runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
                val fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
                val fileItem = FileItem(
                    id = path,
                    path = path,
                    name = fileName,
                    isDirectory = false,
                    sizeBytes = 0L,
                    lastModifiedMs = System.currentTimeMillis(),
                    mimeType = mime,
                    category = FileCategoryClassifier.classify(fileName, mime),
                    uriString = if (uri.scheme == "content") uri.toString() else null
                )
                fileActionCallbacks.onOpenItem(fileItem)
            }
        } else if (targetIntent.action == Intent.ACTION_SEND || targetIntent.action == Intent.ACTION_SEND_MULTIPLE) {
            val sharedUris = buildList<android.net.Uri> {
                if (targetIntent.action == Intent.ACTION_SEND) {
                    val stream = androidx.core.content.IntentCompat.getParcelableExtra(
                        targetIntent,
                        Intent.EXTRA_STREAM,
                        android.net.Uri::class.java
                    )
                    if (stream != null) add(stream)
                } else {
                    val streams = androidx.core.content.IntentCompat.getParcelableArrayListExtra(
                        targetIntent,
                        Intent.EXTRA_STREAM,
                        android.net.Uri::class.java
                    )
                    if (streams != null) addAll(streams)
                }
                if (isEmpty()) {
                    val clip = targetIntent.clipData
                    if (clip != null) {
                        for (i in 0 until clip.itemCount) {
                            clip.getItemAt(i).uri?.let { add(it) }
                        }
                    }
                }
            }.distinct()

            if (sharedUris.isNotEmpty()) {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
                dialogController.show(
                    FileDialogRequest.PickFolderDestination(
                        title = if (sharedUris.size == 1) "Save file to…" else "Save ${sharedUris.size} files to…",
                        primaryButtonVerb = "Save here",
                        initialPath = downloadsDir,
                        onDestinationChosen = { destDir ->
                            scope.launch {
                                val savedPaths = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    saveSharedUrisToFolder(context, sharedUris, destDir)
                                }
                                if (savedPaths.isNotEmpty()) {
                                    android.media.MediaScannerConnection.scanFile(
                                        context,
                                        savedPaths.toTypedArray(),
                                        null,
                                        null
                                    )
                                    storageRepository.refreshStorageBreakdown()
                                    val folderName = java.io.File(destDir).name.ifBlank { "folder" }
                                    toastState.show(
                                        if (savedPaths.size == 1) "Saved to $folderName"
                                        else "Saved ${savedPaths.size} files to $folderName"
                                    )
                                } else {
                                    toastState.show("Could not save shared file")
                                }
                            }
                        }
                    )
                )
            } else {
                toastState.show("No shared file found to save")
            }
        }
    }

    val windowBackdrop = rememberLayerBackdrop()
    var isSelectionBarVisible by remember { mutableStateOf(false) }
    var isMusicPillExpanded by remember { mutableStateOf(false) }
    var isCreatePillExpanded by remember { mutableStateOf(false) }

    CompositionLocalProvider(
        LocalLiquidGlassContentBackdrop provides windowBackdrop,
        LocalMiniPlayerVisible provides false,
        LocalSetSelectionBarVisible provides { isSelectionBarVisible = it },
        LocalOpenSettings provides {
            navController.navigate(FilesDestinations.SETTINGS) {
                launchSingleTop = true
            }
        },
        LocalMusicPillExpanded provides isMusicPillExpanded,
        LocalCreatePillExpanded provides isCreatePillExpanded,
        LocalSetCreatePillExpanded provides { isCreatePillExpanded = it },
        LocalBottomBarScrollListener provides {},
        com.example.files.core.designsystem.component.LocalPlayingAudioState provides
            com.example.files.core.designsystem.component.PlayingAudioState(
                playingPath = audioState.currentItem?.path,
                isPlaying = audioState.isPlaying
            )
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .layerBackdrop(windowBackdrop)
                    .background(colors.bg)
            ) {
                var breadcrumbBackPending by remember { mutableStateOf(false) }
                LaunchedEffect(navBackStackEntry) {
                    breadcrumbBackPending = false
                }
                Box(
                    Modifier.fillMaxSize()
                ) {
                    NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.fillMaxSize(),
            enterTransition = {
                tabEnterTransition(
                    initialRoute = initialState.destination.route,
                    targetRoute = targetState.destination.route,
                    forceBack = breadcrumbBackPending
                )
            },
            exitTransition = {
                tabExitTransition(
                    initialRoute = initialState.destination.route,
                    targetRoute = targetState.destination.route,
                    forceBack = breadcrumbBackPending
                )
            },
            popEnterTransition = {
                tabPopEnterTransition(
                    initialRoute = initialState.destination.route,
                    targetRoute = targetState.destination.route
                )
            },
            popExitTransition = {
                tabPopExitTransition(
                    initialRoute = initialState.destination.route,
                    targetRoute = targetState.destination.route
                )
            }
        ) {
            composable(FilesDestinations.ONBOARDING) {
                OnboardingScreen(
                    onComplete = {
                        scope.launch {
                            settingsRepository.setOnboardingCompleted(true)
                            navController.navigate(FilesDestinations.HOME) {
                                popUpTo(FilesDestinations.ONBOARDING) { inclusive = true }
                            }
                        }
                    }
                )
            }

            composable(FilesDestinations.HOME) {
                HomeScreen(
                    viewModel = homeViewModel,
                    hasAllFilesAccess = hasAllFilesAccess,
                    fileActionCallbacks = fileActionCallbacks,
                    onGrantAllFilesAccess = onGrantAllFilesAccess,
                    onOpenCleaner = { showFreeUpSheet = true },
                    onOpenManageStorage = { navController.navigate(FilesDestinations.CLEANER) },
                    onOpenCategory = { cat -> navController.navigate(FilesDestinations.category(cat)) },
                    onOpenRecents = { navController.navigate(FilesDestinations.categoryRecent()) },
                    onOpenApps = { navController.navigate(FilesDestinations.APPS) },
                    onOpenInternalStorage = {
                        val root = Environment.getExternalStorageDirectory().absolutePath
                        navController.navigate(FilesDestinations.folder(root))
                    },
                    onOpenFavorites = { navController.navigate(FilesDestinations.FAVORITES) },
                    onOpenTrash = { navController.navigate(FilesDestinations.TRASH) },
                    onOpenVault = { navController.navigate(FilesDestinations.VAULT) },
                    onOpenRoot = { navController.navigate(FilesDestinations.ROOT) },
                    onOpenSearch = { navController.navigate(FilesDestinations.SEARCH) },
                    onOpenSettings = { navController.navigate(FilesDestinations.SETTINGS) },
                    onShowToast = { msg -> toastState.show(msg) }
                )
            }

            composable(FilesDestinations.SETTINGS) {
                SettingsScreen(
                    settings = settings,
                    trashItems = trashItems,
                    cleanableCount = storageBreakdown?.cleanableCount ?: 0,
                    cleanableBytes = storageBreakdown?.cleanableBytes ?: 0L,
                    onSetTheme = { theme -> scope.launch { settingsRepository.setTheme(theme) } },
                    onSetAccent = { accent -> scope.launch { settingsRepository.setAccent(accent) } },
                    onSetFontStyle = { style -> scope.launch { settingsRepository.setFontStyle(style) } },
                    onSetIconPack = { pack ->
                        com.example.files.core.common.AppIconManager.applyIconPack(context, pack)
                        scope.launch { settingsRepository.setIconPack(pack) }
                    },
                    onSetBottomBarStyle = { style -> scope.launch { settingsRepository.setBottomBarStyle(style) } },
                    onSetFolderView = { view -> scope.launch { settingsRepository.setFolderView(view) } },
                    onSetShowHidden = { show -> scope.launch { settingsRepository.setShowHiddenFiles(show) } },
                    onSetSortBy = { sort -> scope.launch { settingsRepository.setSortBy(sort) } },
                    onSetFoldersFirst = { first -> scope.launch { settingsRepository.setFoldersFirst(first) } },
                    onSetShowExtensions = { ext -> scope.launch { settingsRepository.setShowFileExtensions(ext) } },
                    onSetLoopVideos = { enabled -> scope.launch { settingsRepository.setLoopVideos(enabled) } },
                    onSetMoveToRecycleBin = { enabled -> scope.launch { settingsRepository.setMoveToRecycleBin(enabled) } },
                    onSetEnablePipMode = { enabled -> scope.launch { settingsRepository.setEnablePipMode(enabled) } },
                    onSetShowScrollbar = { enabled -> scope.launch { settingsRepository.setShowScrollbar(enabled) } },
                    onSetAutoHideBottomBar = { enabled -> scope.launch { settingsRepository.setAutoHideBottomBar(enabled) } },
                    onSetShowBottomScrim = { enabled -> scope.launch { settingsRepository.setShowBottomScrim(enabled) } },
                    onConfirmKeepDays = { days, _ -> scope.launch { settingsRepository.setKeepDeletedDays(days) } },
                    onEmptyRecycleBin = {
                        scope.launch {
                            trashRepository.emptyTrash()
                            toastState.show("Recycle bin emptied")
                        }
                    },
                    onOpenCleaner = { showFreeUpSheet = true },
                    onSetShowSizesRecent = { show -> scope.launch { settingsRepository.setShowSizesInRecent(show) } },
                    onToggleLockApp = { lock -> scope.launch { settingsRepository.setLockApp(lock) } },
                    onSetHidePreview = { hide -> scope.launch { settingsRepository.setHidePreviewInRecents(hide) } },
                    onSetVaultEnabled = { enabled -> scope.launch { settingsRepository.setVaultEnabled(enabled) } },
                    onSetVaultMethod = { method -> scope.launch { settingsRepository.setVaultUnlockMethod(method) } },
                    onSetVaultAutoLock = { autoLock -> scope.launch { settingsRepository.setVaultAutoLock(autoLock) } },
                    onStartChangePin = { showChangePinSheetInSettings = true },
                    isPinConfigured = isPinConfigured ?: false,
                    onRequestEnableRoot = {
                        scope.launch {
                            when (val res = rootRepository.requestAndVerifyRoot()) {
                                is AppResult.Success -> {
                                    settingsRepository.setRootAccess(true)
                                    toastState.show("Root access granted")
                                }
                                is AppResult.Error -> {
                                    settingsRepository.setRootAccess(false)
                                    toastState.show("Root request failed: ${res.message}")
                                }
                            }
                        }
                    },
                    onDisableRoot = { scope.launch { settingsRepository.setRootAccess(false) } },
                    onSetShowCreatePill = { enabled -> scope.launch { settingsRepository.setShowCreatePill(enabled) } },
                    onShowToast = { msg -> toastState.show(msg) },
                    onBackClick = { navController.popBackStack() }
                )
            }

            composable(FilesDestinations.SEARCH) {
                SearchScreen(
                    viewModel = searchViewModel,
                    fileActionCallbacks = fileActionCallbacks,
                    onBackClick = {
                        searchViewModel.onQueryChange("")
                        searchViewModel.onSelectCategory(null)
                        navController.popBackStack()
                    },
                    onOpenCategory = { cat -> navController.navigate(FilesDestinations.category(cat)) },
                    onOpenDownloads = {
                        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
                        navController.navigate(FilesDestinations.folder(dl))
                    },
                    onOpenFavorites = { navController.navigate(FilesDestinations.FAVORITES) },
                    onOpenTrash = { navController.navigate(FilesDestinations.TRASH) },
                    onOpenStorage = {
                        val root = Environment.getExternalStorageDirectory().absolutePath
                        navController.navigate(FilesDestinations.folder(root))
                    }
                )
            }

            composable(
                route = FilesDestinations.FOLDER,
                arguments = listOf(navArgument("path") { type = NavType.StringType })
            ) { backStackEntry ->
                val folderViewModel: FolderViewModel = hiltViewModel()
                FolderScreen(
                    viewModel = folderViewModel,
                    fileActionCallbacks = fileActionCallbacks,
                    onBackClick = { navController.popBackStack() },
                    onNavigateHome = {
                        if (!navController.popBackStack(FilesDestinations.HOME, inclusive = false)) {
                            navController.navigate(FilesDestinations.HOME) {
                                popUpTo(FilesDestinations.HOME) { inclusive = false }
                            }
                        }
                    },
                    onNavigateBrowse = {
                        if (!navController.popBackStack(FilesDestinations.HOME, inclusive = false)) {
                            navController.navigate(FilesDestinations.HOME)
                        }
                    },
                    onNavigateToDirectory = { path ->
                        navigateToDirectoryBreadcrumb(
                            navController = navController,
                            targetPath = path,
                            onMarkBreadcrumbBack = { breadcrumbBackPending = true }
                        )
                    },
                    onNewFolderClick = { parentPath ->
                        dialogController.show(FileDialogRequest.CreateNew(parentPath, isFolder = true))
                    },
                    onNewFileClick = { parentPath ->
                        dialogController.show(FileDialogRequest.CreateNew(parentPath, isFolder = false))
                    },
                    onShowToast = { msg -> toastState.show(msg) }
                )
            }

            composable(
                route = FilesDestinations.CATEGORY,
                arguments = listOf(navArgument("category") { type = NavType.StringType })
            ) {
                val folderViewModel: FolderViewModel = hiltViewModel()
                FolderScreen(
                    viewModel = folderViewModel,
                    fileActionCallbacks = fileActionCallbacks,
                    onBackClick = { navController.popBackStack() },
                    onNavigateHome = {
                        if (!navController.popBackStack(FilesDestinations.HOME, inclusive = false)) {
                            navController.navigate(FilesDestinations.HOME)
                        }
                    },
                    onNavigateBrowse = {
                        if (!navController.popBackStack(FilesDestinations.HOME, inclusive = false)) {
                            navController.navigate(FilesDestinations.HOME)
                        }
                    },
                    onNavigateToDirectory = { path ->
                        navigateToDirectoryBreadcrumb(
                            navController = navController,
                            targetPath = path,
                            onMarkBreadcrumbBack = { breadcrumbBackPending = true }
                        )
                    },
                    onNewFolderClick = {},
                    onNewFileClick = {},
                    onShowToast = { msg -> toastState.show(msg) }
                )
            }

            composable(FilesDestinations.FAVORITES) {
                val favoritesViewModel: FavoritesViewModel = hiltViewModel()
                FavoritesScreen(
                    viewModel = favoritesViewModel,
                    fileActionCallbacks = fileActionCallbacks,
                    onBackClick = { navController.popBackStack() }
                )
            }

            composable(FilesDestinations.TRASH) {
                val trashViewModel: TrashViewModel = hiltViewModel()
                TrashScreen(
                    viewModel = trashViewModel,
                    onBackClick = { navController.popBackStack() },
                    onNavigateBrowse = {
                        if (!navController.popBackStack(FilesDestinations.HOME, inclusive = false)) {
                            navController.navigate(FilesDestinations.HOME)
                        }
                    },
                    onPropertiesRequest = { fileItem, trashItem ->
                        dialogController.show(FileDialogRequest.Properties(fileItem, trashItem))
                    },
                    onShare = fileActionCallbacks::onShare,
                    onShowToast = { msg -> toastState.show(msg) }
                )
            }

            composable(FilesDestinations.VAULT) {
                val vaultViewModel: VaultViewModel = hiltViewModel()
                VaultScreen(
                    onBackClick = { navController.popBackStack() },
                    onOpenVaultItem = { vaultItem ->
                        fileActionCallbacks.onOpenItem(vaultItem.toFileItem())
                    },
                    onShowToast = { msg -> toastState.show(msg) },
                    viewModel = vaultViewModel
                )
            }

            composable(FilesDestinations.APPS) {
                val appsViewModel: AppsViewModel = hiltViewModel()
                AppsScreen(
                    onBack = { navController.popBackStack() },
                    onShowToast = { msg -> toastState.show(msg) },
                    viewModel = appsViewModel
                )
            }

            composable(FilesDestinations.CLEANER) {
                ManageStorageScreen(
                    homeViewModel = homeViewModel,
                    cleanerViewModel = cleanerViewModel,
                    onBackClick = { navController.popBackStack() },
                    onOpenStorageDetails = { navController.navigate(FilesDestinations.STORAGE_DETAILS) },
                    onOpenMemoryDetails = { navController.navigate(FilesDestinations.MEMORY_DETAILS) },
                    onOpenFreeUpSpace = { showFreeUpSheet = true },
                    onOpenLargeFiles = { navController.navigate(FilesDestinations.LARGE_FILES) },
                    onOpenDuplicateFiles = { navController.navigate(FilesDestinations.DUPLICATE_FILES) },
                    onOpenTrash = { navController.navigate(FilesDestinations.TRASH) },
                    onOpenInstallationFiles = { navController.navigate(FilesDestinations.INSTALLATION_FILES) }
                )
            }

            composable(FilesDestinations.STORAGE_DETAILS) {
                StorageDetailsScreen(
                    homeViewModel = homeViewModel,
                    cleanerViewModel = cleanerViewModel,
                    onBackClick = { navController.popBackStack() },
                    onOpenFreeUpSpace = { showFreeUpSheet = true },
                    onOpenCategory = { cat -> navController.navigate(FilesDestinations.category(cat)) },
                    onOpenApps = { navController.navigate(FilesDestinations.APPS) },
                    onOpenInstallationFiles = { navController.navigate(FilesDestinations.INSTALLATION_FILES) },
                    onOpenInternalStorage = {
                        val root = Environment.getExternalStorageDirectory().absolutePath
                        navController.navigate(FilesDestinations.folder(root))
                    },
                    onOpenTrash = { navController.navigate(FilesDestinations.TRASH) }
                )
            }

            composable(FilesDestinations.INSTALLATION_FILES) {
                InstallationFilesScreen(
                    homeViewModel = homeViewModel,
                    onBackClick = { navController.popBackStack() },
                    onShowToast = { msg -> toastState.show(msg) }
                )
            }

            composable(FilesDestinations.LARGE_FILES) {
                LargeFilesScreen(
                    cleanerViewModel = cleanerViewModel,
                    onBackClick = { navController.popBackStack() },
                    onShowToast = { msg -> toastState.show(msg) }
                )
            }

            composable(FilesDestinations.DUPLICATE_FILES) {
                DuplicateFilesScreen(
                    cleanerViewModel = cleanerViewModel,
                    onBackClick = { navController.popBackStack() },
                    onShowToast = { msg -> toastState.show(msg) }
                )
            }

            composable(FilesDestinations.MEMORY_DETAILS) {
                MemoryDetailsScreen(
                    homeViewModel = homeViewModel,
                    onBackClick = { navController.popBackStack() },
                    onBoostMemory = { homeViewModel.cleanAllRam { msg -> toastState.show(msg) } }
                )
            }

            composable(FilesDestinations.ROOT) {
                val rootViewModel: RootExplorerViewModel = hiltViewModel()
                DisposableEffect(rootViewModel) {
                    activeRootViewModel = rootViewModel
                    onDispose {
                        if (activeRootViewModel === rootViewModel) {
                            activeRootViewModel = null
                        }
                    }
                }
                LaunchedEffect(rootViewModel) {
                    rootViewModel.userMessage.collect { msg ->
                        toastState.show(msg)
                    }
                }
                RootExplorerScreen(
                    viewModel = rootViewModel,
                    fileActionCallbacks = fileActionCallbacks,
                    onBackClick = { navController.popBackStack() },
                    onNavigateHome = { navController.popBackStack(FilesDestinations.HOME, false) },
                    clipboardCount = clipboardPayload?.items?.size ?: 0
                )
            }

            composable(
                route = FilesDestinations.VIEWER_PHOTO,
                arguments = listOf(navArgument("path") { type = NavType.StringType }),
                enterTransition = { slideInHorizontally(animationSpec = tween(320, easing = FastOutSlowInEasing)) { it } + fadeIn(animationSpec = tween(320)) },
                exitTransition = { slideOutHorizontally(animationSpec = tween(260)) { -it / 3 } + fadeOut(animationSpec = tween(260)) },
                popEnterTransition = { slideInHorizontally(animationSpec = tween(320, easing = FastOutSlowInEasing)) { -it / 3 } + fadeIn(animationSpec = tween(320)) },
                popExitTransition = { slideOutHorizontally(animationSpec = tween(260)) { it } + fadeOut(animationSpec = tween(260)) }
            ) { backStackEntry ->
                val rawPath = backStackEntry.arguments?.getString("path").orEmpty()
                val path = URLDecoder.decode(rawPath, StandardCharsets.UTF_8.name())
                val vaultMatch = remember(path, vaultItems) {
                    vaultItems.firstOrNull { it.encryptedFilePath == path || "vault:${it.id}" == path }
                }
                val item = if (vaultMatch != null) {
                    vaultMatch.toFileItem()
                } else {
                    val targetFile = File(path)
                    FileItem(
                        id = path,
                        path = path,
                        name = targetFile.name,
                        isDirectory = false,
                        sizeBytes = 0L,
                        lastModifiedMs = 0L,
                        category = FileCategory.IMAGES
                    )
                }

                PhotoViewerScreen(
                    initialSiblings = listOf(item),
                    initialIndex = 0,
                    showFileExtensions = settings.showFileExtensions,
                    keepDeletedDays = settings.keepDeletedDays.days,
                    onClose = { navController.popBackStack() },
                    onShare = { f -> fileActionCallbacks.onShare(listOf(f)) },
                    onOpenWith = { f -> fileActionCallbacks.onOpenWith(f) },
                    onShowToast = { msg -> toastState.show(msg) }
                )
            }

            composable(
                route = FilesDestinations.VIEWER_VIDEO,
                arguments = listOf(navArgument("filePath") { type = NavType.StringType }),
                enterTransition = { slideInHorizontally(animationSpec = tween(320, easing = FastOutSlowInEasing)) { it } },
                exitTransition = { slideOutHorizontally(animationSpec = tween(260)) { -it / 3 } + fadeOut(animationSpec = tween(260)) },
                popEnterTransition = { slideInHorizontally(animationSpec = tween(320, easing = FastOutSlowInEasing)) { -it / 3 } + fadeIn(animationSpec = tween(320)) },
                popExitTransition = { slideOutHorizontally(animationSpec = tween(260)) { it } }
            ) {
                LaunchedEffect(Unit) {
                    audioPlaybackController.pause()
                }
                val videoViewModel: VideoViewerViewModel = hiltViewModel()
                VideoViewerScreen(
                    viewModel = videoViewModel,
                    keepDeletedDays = settings.keepDeletedDays.days,
                    onBackClick = { navController.popBackStack() },
                    onShare = { filePath ->
                        if (filePath.startsWith("vault://")) {
                            val vaultId = filePath.removePrefix("vault://").toLongOrNull()
                            val vaultItem = vaultItems.firstOrNull { it.id == vaultId }
                            if (vaultItem == null) {
                                toastState.show("Vault file not found")
                            } else {
                                scope.launch {
                                    when (val res = vaultRepository.createEphemeralShareFile(vaultItem)) {
                                        is com.example.files.core.common.AppResult.Success -> {
                                            FileSystemActions.shareEphemeralFile(
                                                context = context,
                                                file = res.data,
                                                mimeType = vaultItem.mimeType.ifBlank { "video/*" },
                                                displayName = vaultItem.decryptedName
                                            ) { msg -> toastState.show(msg) }
                                        }
                                        is com.example.files.core.common.AppResult.Error -> {
                                            toastState.show(res.message)
                                        }
                                    }
                                }
                            }
                        } else {
                            val f = File(filePath)
                            val item = FileItem(
                                id = filePath,
                                name = f.name,
                                path = filePath,
                                parentPath = f.parent ?: "",
                                parentDisplayName = f.parentFile?.name ?: "Storage",
                                isDirectory = false,
                                sizeBytes = 0L,
                                lastModifiedMs = 0L,
                                mimeType = "video/*"
                            )
                            fileActionCallbacks.onShare(listOf(item))
                        }
                    },
                    onShowToast = { msg -> toastState.show(msg) }
                )
            }

            composable(FilesDestinations.VIEWER_AUDIO) {
                LaunchedEffect(Unit) {
                    nowPlayingOpen = true
                    navController.popBackStack()
                }
            }

            composable(
                route = FilesDestinations.VIEWER_DOCUMENT,
                arguments = listOf(navArgument("path") { type = NavType.StringType })
            ) { backStackEntry ->
                val rawPath = backStackEntry.arguments?.getString("path").orEmpty()
                val path = URLDecoder.decode(rawPath, StandardCharsets.UTF_8.name())
                val vaultMatch = remember(path, vaultItems) {
                    vaultItems.firstOrNull { it.encryptedFilePath == path || "vault:${it.id}" == path }
                }
                val item = if (vaultMatch != null) {
                    vaultMatch.toFileItem()
                } else {
                    val targetFile = File(path)
                    FileItem(
                        id = path,
                        path = path,
                        name = targetFile.name,
                        isDirectory = false,
                        sizeBytes = 0L,
                        lastModifiedMs = 0L,
                        category = FileCategory.DOCUMENTS
                    )
                }
                DocumentViewerScreen(
                    item = item,
                    showFileExtensions = settings.showFileExtensions,
                    onBack = { navController.popBackStack() },
                    onShare = { f -> fileActionCallbacks.onShare(listOf(f)) },
                    onOpenWith = { f -> fileActionCallbacks.onOpenWith(f) },
                    onEditAsText = { f -> fileActionCallbacks.onEditText(f) },
                    onShowProperties = { f -> fileActionCallbacks.onPropertiesRequest(f) }
                )
            }

            composable(
                route = FilesDestinations.VIEWER_TEXT,
                arguments = listOf(navArgument("path") { type = NavType.StringType })
            ) { backStackEntry ->
                val rawPath = backStackEntry.arguments?.getString("path").orEmpty()
                val path = URLDecoder.decode(rawPath, StandardCharsets.UTF_8.name())
                val vaultMatch = remember(path, vaultItems) {
                    vaultItems.firstOrNull { it.encryptedFilePath == path || "vault:${it.id}" == path }
                }
                val item = if (vaultMatch != null) {
                    vaultMatch.toFileItem()
                } else {
                    val targetFile = File(path)
                    FileItem(
                        id = path,
                        path = path,
                        name = targetFile.name,
                        isDirectory = false,
                        sizeBytes = 0L,
                        lastModifiedMs = 0L,
                        category = FileCategory.TEXT
                    )
                }
                TextEditorScreen(
                    item = item,
                    showFileExtensions = settings.showFileExtensions,
                    onClose = { navController.popBackStack() },
                    onShowToast = { msg -> toastState.show(msg) }
                )
            }

            composable(
                route = FilesDestinations.VIEWER_ARCHIVE,
                arguments = listOf(navArgument("filePath") { type = NavType.StringType })
            ) {
                val archiveViewModel: ArchiveViewModel = hiltViewModel()
                ArchiveViewerScreen(
                    viewModel = archiveViewModel,
                    onBackClick = { navController.popBackStack() },
                    onShowToast = { msg -> toastState.show(msg) },
                    onOpenDestinationFolder = { folderPath ->
                        navController.navigate(FilesDestinations.folder(folderPath)) {
                            popUpTo(FilesDestinations.VIEWER_ARCHIVE) { inclusive = true }
                        }
                    }
                )
            }
        }
    }

        // Full Now Playing overlay (GorillaMusic parity: drawn inside windowBackdrop so FloatingBottomDock glass samples it)
        val currentAudioItem = audioState.currentItem
        val favoritePaths by favoritesRepository.observeFavoritePaths().collectAsStateWithLifecycle(emptySet())
        val isAudioFavorite = currentAudioItem?.let { it.path in favoritePaths } ?: false
        val audioMoreActions = remember(currentAudioItem, isAudioFavorite, clipboardPayload) {
            if (currentAudioItem != null) {
                FileMenuBuilder.buildRowMenuActions(
                    item = currentAudioItem,
                    isBookmarked = isAudioFavorite,
                    clipboard = clipboardPayload,
                    callbacks = fileActionCallbacks
                )
            } else {
                emptyList()
            }
        }

        AnimatedVisibility(
            visible = nowPlayingVisible,
            enter = slideInVertically(
                animationSpec = tween(
                    durationMillis = 280,
                    easing = LinearOutSlowInEasing
                ),
                initialOffsetY = { it }
            ) + fadeIn(
                animationSpec = tween(
                    durationMillis = 260,
                    easing = LinearOutSlowInEasing
                )
            ),
            exit = slideOutVertically(
                animationSpec = tween(
                    durationMillis = 260,
                    easing = FastOutLinearInEasing
                ),
                targetOffsetY = { it }
            ) + fadeOut(
                animationSpec = tween(
                    durationMillis = 260,
                    easing = FastOutLinearInEasing
                )
            ),
            modifier = Modifier.fillMaxSize()
        ) {
            BackHandler(enabled = nowPlayingOpen) {
                nowPlayingOpen = false
            }
            CompositionLocalProvider(LocalLiquidGlassContentBackdrop provides null) {
                AudioPlayerScreen(
                    controller = audioPlaybackController,
                    isFavorite = isAudioFavorite,
                    onToggleFavorite = {
                        currentAudioItem?.let { item ->
                            scope.launch {
                                val isFav = favoritesRepository.toggleFavorite(item)
                                toastState.show(if (isFav) "Added to favorites" else "Removed from favorites")
                            }
                        }
                    },
                    moreMenuActions = audioMoreActions,
                    onOpenFileMenu = {
                        currentAudioItem?.let { item ->
                            fileActionCallbacks.onOpenWith(item)
                        }
                    },
                    onDismiss = { nowPlayingOpen = false },
                    onDragProgress = { playerDragProgress = it },
                    onDraggingChange = { playerDragging = it }
                )
            }
        }
    }

        // Toggleable subtle bottom diffusion scrim
        if (
            shouldShowBottomDock &&
            settings.showBottomScrim &&
            currentRoute != FilesDestinations.INSTALLATION_FILES &&
            currentRoute != FilesDestinations.LARGE_FILES &&
            currentRoute != FilesDestinations.DUPLICATE_FILES
        ) {
            val quadScrimStops = remember(colors.bg) {
                List(8) { index ->
                    val x = index.toFloat() / 7f
                    colors.bg.copy(alpha = x * x * 0.95f)
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(136.dp)
                    .background(Brush.verticalGradient(quadScrimStops))
            )
        }

        // Contextual Floating Paste Bar (1-page design: no persistent bottom nav bar)
        val currentClipboard = clipboardPayload
        var lastNonNullClipboard by remember { mutableStateOf<com.example.files.domain.model.ClipboardPayload?>(null) }
        if (currentClipboard != null) {
            lastNonNullClipboard = currentClipboard
        }
        val isPasteableRoute = currentRoute.startsWith("folder/") || currentRoute == FilesDestinations.ROOT
        AnimatedVisibility(
            visible = shouldShowBottomDock && currentClipboard != null && isPasteableRoute,
            enter = slideInVertically(
                initialOffsetY = { it * 2 },
                animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
            ) + fadeIn(tween(200)),
            exit = slideOutVertically(
                targetOffsetY = { it * 2 },
                animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
            ) + fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            lastNonNullClipboard?.let { payload ->
                FloatingPasteBar(
                    clipboardPayload = payload,
                    onPasteHere = fileActionCallbacks::onPasteHere,
                    onClearClipboard = fileOperationManager::clearClipboard,
                    modifier = Modifier.widthIn(max = 412.dp)
                )
            }
        }

        // Morphing Floating Music Pill (bottom-start mirror of the `+` create pill)
        AnimatedVisibility(
            visible = shouldShowBottomDock &&
                audioState.currentItem != null &&
                !nowPlayingOpen &&
                !isSelectionBarVisible &&
                currentClipboard == null,
            enter = slideInVertically(
                initialOffsetY = { it * 2 },
                animationSpec = spring(0.85f, Spring.StiffnessMediumLow)
            ) + fadeIn(tween(200)),
            exit = slideOutVertically(
                targetOffsetY = { it * 2 },
                animationSpec = spring(0.85f, Spring.StiffnessMediumLow)
            ) + fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 18.dp, bottom = 34.dp)
        ) {
            FloatingMusicPill(
                state = audioState,
                onOpenPlayer = { nowPlayingOpen = true },
                onPlayPause = { audioPlaybackController.togglePlayPause() },
                onNext = { audioPlaybackController.skipNext() },
                onPrevious = { audioPlaybackController.skipPrevious() },
                onClose = { audioPlaybackController.stopAndClose() },
                onExpandedChange = { isMusicPillExpanded = it }
            )
        }

        // Archive Viewer & Extract Bottom Sheet
        ArchiveViewerSheet(
            visible = activeArchiveSheetPath != null,
            archivePath = activeArchiveSheetPath,
            onDismissRequest = { activeArchiveSheetPath = null },
            onShowToast = { msg -> toastState.show(msg) },
            onOpenDestinationFolder = { folderPath ->
                activeArchiveSheetPath = null
                navController.navigate(FilesDestinations.folder(folderPath))
            }
        )

        // Dialog Host (Create folder, Rename, Properties, Compress, etc.)
        FileActionSheetsHost(
            controller = dialogController,
            storageRepository = storageRepository,
            onCreateSubmitted = { parentPath, name, isFolder ->
                scope.launch {
                    val res = if (isFolder) {
                        storageRepository.createDirectory(parentPath, name)
                    } else {
                        storageRepository.createEmptyFile(parentPath, name)
                    }
                    when (res) {
                        is AppResult.Success -> toastState.show("Created ${res.data.name}")
                        is AppResult.Error -> toastState.show("Failed: ${res.message}")
                    }
                }
            },
            onRenameSubmitted = { item, newName ->
                scope.launch {
                    when (val res = storageRepository.renameItem(item, newName)) {
                        is AppResult.Success -> toastState.show("Renamed to ${res.data.name}")
                        is AppResult.Error -> toastState.show("Rename failed: ${res.message}")
                    }
                }
            },
            onConfirmTrash = { items ->
                val hasRoot = rootRepository.isRootAvailable.value ||
                    com.topjohnwu.superuser.Shell.getCachedShell()?.isRoot == true
                val (rootItems, normalItems) = items.partition { item ->
                    hasRoot && (
                        com.example.files.data.storage.StoragePathsAndSafHelper.isRestrictedAndroidSubtree(item.path) ||
                            !File(item.path).let { it.exists() && it.canWrite() }
                        )
                }
                if (normalItems.isNotEmpty()) {
                    fileOperationManager.enqueueTrash(normalItems)
                    toastState.show("Moved ${normalItems.size} item${if (normalItems.size == 1) "" else "s"} to Recycle bin")
                }
                if (rootItems.isNotEmpty()) {
                    dialogController.show(FileDialogRequest.ConfirmPermanentDelete(items = rootItems))
                }
            },
            onConfirmPermanentDelete = { items ->
                val hasRoot = rootRepository.isRootAvailable.value ||
                    com.topjohnwu.superuser.Shell.getCachedShell()?.isRoot == true
                val (rootItems, normalItems) = items.partition { item ->
                    hasRoot && (
                        com.example.files.data.storage.StoragePathsAndSafHelper.isRestrictedAndroidSubtree(item.path) ||
                            !File(item.path).let { it.exists() && it.canWrite() }
                        )
                }
                if (normalItems.isNotEmpty()) {
                    fileOperationManager.enqueuePermanentDelete(normalItems)
                    toastState.show("Deleted ${normalItems.size} item${if (normalItems.size == 1) "" else "s"} permanently")
                }
                if (rootItems.isNotEmpty()) {
                    scope.launch {
                        var deleted = 0
                        var lastError: String? = null
                        val parents = LinkedHashSet<String>()
                        for (item in rootItems) {
                            when (val res = rootRepository.deleteRootPath(item.path)) {
                                is AppResult.Success -> {
                                    deleted++
                                    File(item.path).parent?.let { parents.add(it) }
                                }
                                is AppResult.Error -> lastError = res.message
                            }
                        }
                        if (parents.isNotEmpty()) {
                            storageRepository.notifyPathsChanged(*parents.toTypedArray())
                        }
                        if (deleted > 0) {
                            toastState.show("Deleted $deleted item${if (deleted == 1) "" else "s"} permanently")
                        } else if (lastError != null) {
                            toastState.show("Delete failed: $lastError")
                        }
                    }
                }
            },
            onCompressSubmitted = { items, destDir, baseName, format, pwd ->
                fileOperationManager.enqueueCompress(
                    items = items,
                    destinationDirPath = destDir,
                    archiveBaseName = baseName,
                    format = format,
                    password = pwd
                )
                toastState.show("Compressing ${items.size} items…")
            },
            onExtractWithPasswordSubmitted = { archive, destDir, entries, pwd ->
                fileOperationManager.enqueueExtract(
                    archiveItem = archive,
                    destinationDirPath = destDir,
                    selectedEntryPaths = entries,
                    password = pwd
                )
                toastState.show("Extracting ${archive.name}…")
            },
            onCopyHashText = { label, hash ->
                FileSystemActions.copyTextToClipboard(
                    context = context,
                    label = label,
                    text = hash,
                    toastText = "$label copied to clipboard"
                ) { msg -> toastState.show(msg) }
            },
            onListSubfolders = { dirPath ->
                val isRestricted = com.example.files.data.storage.StoragePathsAndSafHelper.isRestrictedAndroidSubtree(dirPath)
                val hasRoot = rootRepository.isRootAvailable.value ||
                    com.topjohnwu.superuser.Shell.getCachedShell()?.isRoot == true
                if (isRestricted && hasRoot) {
                    val res = rootRepository.listRootDirectory(dirPath)
                    if (res is AppResult.Success) {
                        res.data
                            .filter { it.isDirectory && !it.name.startsWith(".") && it.name != ".files_trash" }
                            .sortedBy { it.name.lowercase() }
                            .map { File(it.path) }
                    } else {
                        emptyList()
                    }
                } else {
                    File(dirPath).listFiles()
                        ?.filter { it.isDirectory && !it.name.startsWith(".") && it.name != ".files_trash" }
                        ?.sortedBy { it.name.lowercase() }
                        ?: emptyList()
                }
            }
        )

        // APK Installer Sheet Host
        ApkInstallSheetHost(onShowToast = { msg -> toastState.show(msg) })

        // Free Up Space Instant Pop-up Sheet (matching files-home.html lines 792-798)
        FreeUpSpaceSheet(
            visible = showFreeUpSheet,
            onDismissRequest = { showFreeUpSheet = false },
            viewModel = cleanerViewModel,
            onShowToast = { msg -> toastState.show(msg) }
        )

        // Settings / Global Change PIN Sheet
        ChangePinSheet(
            visible = showChangePinSheetInSettings,
            vaultRepository = vaultRepository,
            onDismissRequest = { showChangePinSheetInSettings = false },
            onSuccess = {
                showChangePinSheetInSettings = false
                toastState.show(if (isPinConfigured == true) "PIN changed" else "PIN created")
            },
            onMessage = { msg -> toastState.show(msg) }
        )

        // Unlock Vault prompt when moving files to Vault while locked
        VaultGateSheet(
            visible = pendingVaultImportItems != null,
            vaultRepository = vaultRepository,
            unlockMethod = settings.vaultUnlockMethod,
            onUnlocked = {
                val itemsToImport = pendingVaultImportItems
                pendingVaultImportItems = null
                if (!itemsToImport.isNullOrEmpty()) {
                    scope.launch {
                        when (val res = vaultRepository.importFilesToVault(itemsToImport)) {
                            is AppResult.Success -> {
                                toastState.show("Moved ${res.data} items to Private vault")
                            }
                            is AppResult.Error -> {
                                toastState.show("Vault error: ${res.message}")
                            }
                        }
                    }
                }
            },
            onDismissRequest = { pendingVaultImportItems = null }
        )

        // Foreground File Operation Progress Pill + Conflict Resolution Sheet
        FileOperationProgressOverlay(
            progress = activeOperation,
            onTogglePause = fileOperationManager::togglePause,
            onCancel = fileOperationManager::cancelActiveOperation,
            onResolveConflict = fileOperationManager::resolveConflict,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (shouldShowBottomDock && !isLandscape) 92.dp else 16.dp)
        )

        // Toast Notification Host
        FilesToastHost(
            state = toastState,
            hasExtraBottomBar = shouldShowBottomDock,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}
}

private fun tabEnterTransition(
    initialRoute: String?,
    targetRoute: String?,
    forceBack: Boolean = false
): EnterTransition {
    if (forceBack) {
        return slideInHorizontally(animationSpec = tween(320, easing = FastOutSlowInEasing)) { -it / 3 } + fadeIn(animationSpec = tween(320))
    }
    val initialIndex = bottomTabIndex(initialRoute)
    val targetIndex = bottomTabIndex(targetRoute)

    if (initialIndex != null && targetIndex != null && initialIndex != targetIndex && targetIndex < initialIndex) {
        return slideInHorizontally(animationSpec = tween(320, easing = FastOutSlowInEasing)) { -it / 3 } + fadeIn(animationSpec = tween(320))
    }
    return slideInHorizontally(animationSpec = tween(320, easing = FastOutSlowInEasing)) { it } + fadeIn(animationSpec = tween(320))
}

private fun tabExitTransition(
    initialRoute: String?,
    targetRoute: String?,
    forceBack: Boolean = false
): ExitTransition {
    if (forceBack) {
        return slideOutHorizontally(animationSpec = tween(260)) { it } + fadeOut(animationSpec = tween(260))
    }
    val initialIndex = bottomTabIndex(initialRoute)
    val targetIndex = bottomTabIndex(targetRoute)

    if (initialIndex != null && targetIndex != null && initialIndex != targetIndex && targetIndex < initialIndex) {
        return slideOutHorizontally(animationSpec = tween(260)) { it } + fadeOut(animationSpec = tween(260))
    }
    return slideOutHorizontally(animationSpec = tween(260)) { -it / 3 } + fadeOut(animationSpec = tween(260))
}

private fun tabPopEnterTransition(initialRoute: String?, targetRoute: String?): EnterTransition {
    val initialIndex = bottomTabIndex(initialRoute)
    val targetIndex = bottomTabIndex(targetRoute)

    if (initialIndex != null && targetIndex != null && initialIndex != targetIndex && targetIndex > initialIndex) {
        return slideInHorizontally(animationSpec = tween(320, easing = FastOutSlowInEasing)) { it } + fadeIn(animationSpec = tween(320))
    }
    return slideInHorizontally(animationSpec = tween(320, easing = FastOutSlowInEasing)) { -it / 3 } + fadeIn(animationSpec = tween(320))
}

private fun tabPopExitTransition(initialRoute: String?, targetRoute: String?): ExitTransition {
    val initialIndex = bottomTabIndex(initialRoute)
    val targetIndex = bottomTabIndex(targetRoute)

    if (initialIndex != null && targetIndex != null && initialIndex != targetIndex && targetIndex > initialIndex) {
        return slideOutHorizontally(animationSpec = tween(260)) { -it / 3 } + fadeOut(animationSpec = tween(260))
    }
    return slideOutHorizontally(animationSpec = tween(260)) { it } + fadeOut(animationSpec = tween(260))
}

private fun bottomTabIndex(route: String?): Int? {
    val orderedTabs = listOf(FilesDestinations.HOME, FilesDestinations.SETTINGS)
    return orderedTabs.indexOfFirst { destination -> route?.startsWith(destination) == true }
        .takeIf { it >= 0 }
}

private fun isViewerRoute(route: String?): Boolean =
    route?.startsWith("viewer") == true

private fun navigateToDirectoryBreadcrumb(
    navController: androidx.navigation.NavHostController,
    targetPath: String,
    onMarkBreadcrumbBack: () -> Unit
) {
    val normalizedTarget = targetPath.trimEnd('/').ifEmpty { "/" }
    val entries = navController.currentBackStack.value
    fun decodedFolderPath(entry: androidx.navigation.NavBackStackEntry): String? {
        if (entry.destination.route != FilesDestinations.FOLDER) return null
        val rawArg = entry.arguments?.getString("path").orEmpty()
        val decoded = runCatching {
            URLDecoder.decode(rawArg, StandardCharsets.UTF_8.name())
        }.getOrDefault(rawArg)
        return decoded.trimEnd('/').ifEmpty { "/" }
    }

    val matchIdx = entries.indexOfLast { entry ->
        decodedFolderPath(entry) == normalizedTarget
    }
    if (matchIdx >= 0 && matchIdx < entries.lastIndex) {
        val stepsToPop = entries.lastIndex - matchIdx
        repeat(stepsToPop) { navController.popBackStack() }
    } else {
        onMarkBreadcrumbBack()
        val popTargetEntry = entries.dropLast(1).lastOrNull { entry ->
            val path = decodedFolderPath(entry)
            if (path == null) {
                true
            } else {
                normalizedTarget == path || normalizedTarget.startsWith(if (path == "/") "/" else "$path/")
            }
        }
        navController.navigate(FilesDestinations.folder(normalizedTarget)) {
            if (popTargetEntry != null) {
                popUpTo(popTargetEntry.id) { inclusive = false }
            } else {
                entries.lastOrNull()?.id?.let { currentId ->
                    popUpTo(currentId) { inclusive = true }
                }
            }
        }
    }
}

private fun saveSharedUrisToFolder(
    context: android.content.Context,
    uris: List<android.net.Uri>,
    destDirPath: String
): List<String> {
    val destDir = java.io.File(destDirPath)
    if (!destDir.exists()) destDir.mkdirs()
    val saved = mutableListOf<String>()
    for (uri in uris) {
        val rawName = resolveSharedUriName(context, uri)
        val dot = rawName.lastIndexOf('.')
        val base = if (dot > 0) rawName.substring(0, dot) else rawName
        val ext = if (dot > 0) rawName.substring(dot) else ""
        var outFile = java.io.File(destDir, rawName)
        var counter = 1
        while (outFile.exists()) {
            outFile = java.io.File(destDir, "$base ($counter)$ext")
            counter++
        }
        val ok = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return@runCatching false
            true
        }.getOrDefault(false)
        if (ok) {
            saved += outFile.absolutePath
        } else {
            runCatching { outFile.delete() }
        }
    }
    return saved
}

private fun resolveSharedUriName(context: android.content.Context, uri: android.net.Uri): String {
    var displayName: String? = null
    if (uri.scheme == "content") {
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) displayName = cursor.getString(idx)
                }
            }
        }
    }
    val raw = displayName?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: "shared_${System.currentTimeMillis()}"
    val sanitized = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_")
    if (sanitized.contains('.')) return sanitized
    val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
    val ext = mime?.let { android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
    return if (!ext.isNullOrBlank()) "$sanitized.$ext" else sanitized
}
