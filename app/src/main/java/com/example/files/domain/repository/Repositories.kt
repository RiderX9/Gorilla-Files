package com.example.files.domain.repository

import android.net.Uri
import androidx.biometric.BiometricPrompt
import com.example.files.core.common.AppResult
import com.example.files.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.InputStream

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun getSnapshot(): AppSettings
    suspend fun setTheme(mode: ThemeMode)
    suspend fun setAccent(accent: AccentChoice)
    suspend fun setFontStyle(style: AppFontStyle)
    suspend fun setBottomBarStyle(style: BottomBarStyle)
    suspend fun setFolderView(mode: FolderViewMode)
    fun observeScopedFolderView(scopeKey: String): Flow<FolderViewMode?>
    suspend fun setScopedFolderView(scopeKey: String, mode: FolderViewMode)
    suspend fun setShowHiddenFiles(show: Boolean)
    suspend fun setSortBy(field: SortField)
    fun observeScopedSortBy(scopeKey: String): Flow<SortField?>
    suspend fun setScopedSortBy(scopeKey: String, field: SortField)
    suspend fun setFoldersFirst(enabled: Boolean)
    suspend fun setShowFileExtensions(enabled: Boolean)
    suspend fun setLoopVideos(enabled: Boolean)
    suspend fun setMoveToRecycleBin(enabled: Boolean)
    suspend fun setEnablePipMode(enabled: Boolean)
    suspend fun setShowScrollbar(enabled: Boolean)
    suspend fun setAutoHideBottomBar(enabled: Boolean)
    suspend fun setShowBottomScrim(enabled: Boolean)
    suspend fun setShowCreatePill(enabled: Boolean)
    suspend fun setKeepDeletedDays(days: TrashRetentionDays)
    suspend fun setShowSizesInRecent(enabled: Boolean)
    suspend fun setLockApp(enabled: Boolean)
    suspend fun setHidePreviewInRecents(enabled: Boolean)
    suspend fun setVaultEnabled(enabled: Boolean)
    suspend fun setVaultUnlockMethod(method: VaultUnlockMethod)
    suspend fun setVaultAutoLock(autoLock: VaultAutoLock)
    suspend fun setRootAccess(enabled: Boolean)
    suspend fun setMountSystemRw(enabled: Boolean)
    suspend fun setOnboardingCompleted(completed: Boolean)
    suspend fun setHomeCardOrder(order: List<HomeCardId>)
    suspend fun setIconPack(iconPack: AppIconPack)
}

interface StorageRepository {
    val fileSystemEvents: Flow<String>
    fun observeStorageBreakdown(): Flow<StorageBreakdown>
    suspend fun refreshStorageBreakdown()
    fun notifyStoragePermissionGranted()
    fun observeCategoryCounts(): Flow<Map<FileCategory, Int>>
    fun observeVolumes(): Flow<List<StorageVolumeInfo>>
    suspend fun persistSafTreePermission(treeUri: Uri)
    fun observeDirectory(path: String): Flow<AppResult<List<FileItem>>>
    fun observeCategoryFiles(category: FileCategory): Flow<AppResult<List<FileItem>>>
    fun observeRecentFiles(limit: Int = 30): Flow<List<FileItem>>
    suspend fun recordFileOpened(item: FileItem)
    suspend fun createDirectory(parentPath: String, requestedName: String): AppResult<FileItem>
    suspend fun createEmptyFile(parentPath: String, requestedName: String): AppResult<FileItem>
    suspend fun renameItem(item: FileItem, newName: String): AppResult<FileItem>
    suspend fun getFileDetails(item: FileItem): AppResult<FileDetails>
    fun computeHashesWithProgress(item: FileItem, onProgress: (Float) -> Unit): Flow<AppResult<FileHashes>>
    fun notifyPathsChanged(vararg paths: String)
}

interface TrashRepository {
    fun observeTrashItems(): Flow<List<TrashItem>>
    suspend fun getTrashItemsSnapshot(): List<TrashItem>
    suspend fun getExpiredItems(olderThanDays: Int): List<TrashItem>
    suspend fun moveToTrash(items: List<FileItem>): AppResult<List<Long>>
    suspend fun restoreItems(
        ids: List<Long>,
        onConflict: suspend (ConflictRequest) -> ConflictDecision
    ): AppResult<Int>
    suspend fun deleteForever(ids: List<Long>): AppResult<Int>
    suspend fun emptyTrash(onProgress: (Int, Int) -> Unit = { _, _ -> }): AppResult<Long>
    suspend fun purgeOlderThan(days: Int): AppResult<Pair<Int, Long>>
}

interface FavoritesRepository {
    fun observeFavorites(): Flow<List<FavoriteItem>>
    fun observeFavoritePaths(): Flow<Set<String>>
    suspend fun isFavorite(path: String): Boolean
    suspend fun toggleFavorite(item: FileItem): Boolean
    suspend fun removeFavorites(paths: List<String>)
    suspend fun remapPath(oldPath: String, newPath: String)
}

interface FileOperationManager {
    val activeOperation: StateFlow<FileOperationProgress?>
    val clipboard: StateFlow<ClipboardPayload?>
    val operationCompletedEvents: Flow<FileOperationProgress>

    fun setClipboard(mode: ClipboardMode, items: List<FileItem>)
    fun clearClipboard()

    fun enqueueCopyOrMove(
        items: List<FileItem>,
        destinationDirPath: String,
        isMove: Boolean
    )
    fun enqueueTrash(items: List<FileItem>)
    fun enqueuePermanentDelete(items: List<FileItem>)
    fun enqueueCompress(
        items: List<FileItem>,
        destinationDirPath: String,
        archiveBaseName: String,
        format: ArchiveFormat,
        password: String?
    )
    fun enqueueExtract(
        archiveItem: FileItem,
        destinationDirPath: String,
        selectedEntryPaths: Set<String>? = null,
        password: String? = null
    )
    suspend fun performUndo(token: UndoToken): AppResult<String>
    fun resolveConflict(decision: ConflictDecision)
    fun togglePause()
    fun cancelActiveOperation()
    fun dismissCompletedBanner()
}

interface SearchIndexRepository {
    val isIndexing: StateFlow<Boolean>
    fun observeRecentSearches(limit: Int = 5): Flow<List<String>>
    suspend fun saveRecentSearch(query: String)
    suspend fun removeRecentSearch(query: String)
    suspend fun clearRecentSearches()
    fun search(query: String, categoryFilter: FileCategory?): Flow<List<FileItem>>
    suspend fun triggerIncrementalIndex()
}

interface VaultRepository {
    val isVaultUnlocked: StateFlow<Boolean>
    val isPinConfigured: Flow<Boolean>
    val lockoutRemainingSeconds: StateFlow<Int>

    fun observeVaultItems(): Flow<List<VaultItem>>
    suspend fun setupPin(pin: String): AppResult<Unit>
    suspend fun verifyPinAndUnlock(pin: String): AppResult<Unit>
    suspend fun verifyPinForAppLock(pin: String): AppResult<Unit>
    suspend fun createBiometricCipherForUnlock(): BiometricPrompt.CryptoObject?
    suspend fun unlockWithBiometricResult(result: BiometricPrompt.AuthenticationResult): AppResult<Unit>
    suspend fun changePin(currentPin: String, newPin: String): AppResult<Unit>
    suspend fun canImportWhileLocked(): Boolean
    suspend fun importFilesToVault(items: List<FileItem>, onProgress: (Int, Int) -> Unit = { _, _ -> }): AppResult<Int>
    suspend fun exportFromVault(item: VaultItem, destinationDirPath: String? = null): AppResult<FileItem>
    suspend fun renameVaultItem(item: VaultItem, newName: String): AppResult<Unit>
    suspend fun deleteVaultItemPermanently(item: VaultItem): AppResult<Unit>
    suspend fun openDecryptedStream(vaultId: Long): AppResult<InputStream>
    suspend fun updateVaultItemContent(vaultId: Long, contentBytes: ByteArray): AppResult<Long>
    suspend fun createEphemeralShareFile(item: VaultItem, wipePrevious: Boolean = true): AppResult<java.io.File>
    fun lockVault()
    fun onUserInteraction()
}

interface AppsRepository {
    fun getCachedInstalledApps(): List<InstalledAppInfo> = emptyList()
    fun observeInstalledApps(): Flow<List<InstalledAppInfo>>
    fun observeApkFiles(): Flow<List<FileItem>>
    suspend fun refreshApps()
    fun hasUsageStatsPermission(): Boolean
    suspend fun clearAppCacheWithRoot(packageName: String): AppResult<Long>
    suspend fun clearAllCachesWithRoot(): AppResult<Long>
    suspend fun clearAppDataWithRoot(packageName: String): AppResult<Unit>
    suspend fun forceStopWithRoot(packageName: String): AppResult<Unit>
    suspend fun setSystemAppEnabledWithRoot(packageName: String, enabled: Boolean): AppResult<Unit>
    suspend fun uninstallSystemAppWithRoot(packageName: String): AppResult<Unit>
}

interface ApkInstallerRepository {
    val installState: StateFlow<ApkInstallState>
    fun canInstallPackages(): Boolean
    suspend fun inspectApk(file: FileItem): AppResult<ApkPackageDetails>
    suspend fun prepareInstall(file: FileItem)
    suspend fun startInstallSession(details: ApkPackageDetails, useRootForDowngrade: Boolean = false)
    fun toggleDeleteApkAfterInstall(checked: Boolean)
    suspend fun finishAndDismiss(deleteApkToTrash: Boolean)
    fun dismissSheet()
}

interface RootRepository {
    val isRootAvailable: StateFlow<Boolean>
    val isSystemMountedRw: StateFlow<Boolean>
    fun getCachedDirectory(path: String): List<FileItem>? = null
    suspend fun requestAndVerifyRoot(): AppResult<Boolean>
    suspend fun setSystemMountReadWrite(rw: Boolean): AppResult<Boolean>
    suspend fun checkMountState(path: String = "/system"): Boolean
    suspend fun listRootDirectory(path: String): AppResult<List<FileItem>>
    suspend fun createRootDirectory(parentPath: String, name: String): AppResult<Unit>
    suspend fun createRootFile(parentPath: String, name: String): AppResult<Unit>
    suspend fun renameRootPath(path: String, newName: String): AppResult<Unit>
    suspend fun deleteRootPath(path: String): AppResult<Unit>
    suspend fun copyOrMoveRootPaths(
        sourcePaths: List<String>,
        destinationDirPath: String,
        isMove: Boolean
    ): AppResult<Int>
    suspend fun getRootStatDetails(path: String): AppResult<FileDetails>
    fun openRootInputStream(path: String): java.io.InputStream? = null
    fun openRootChannel(path: String): java.nio.channels.SeekableByteChannel? = null
}

interface CleanerRepository {
    val scanState: StateFlow<CleanerScanState>
    suspend fun runScan()
    suspend fun cleanSelected(items: List<FileItem>, moveToTrash: Boolean): AppResult<Long>
}
