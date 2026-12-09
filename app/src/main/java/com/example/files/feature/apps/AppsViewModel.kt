package com.example.files.feature.apps

import android.os.Environment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileFormatters
import com.example.files.core.common.NaturalOrderComparator
import com.example.files.core.designsystem.component.PersistedScrollPosition
import com.example.files.domain.model.ApkPackageDetails
import com.example.files.domain.model.AppFilterChip
import com.example.files.domain.model.AppSegment
import com.example.files.domain.model.AppSettings
import com.example.files.domain.model.FileDetails
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.FolderViewMode
import com.example.files.domain.model.InstalledAppInfo
import com.example.files.domain.repository.ApkInstallerRepository
import com.example.files.domain.repository.AppsRepository
import com.example.files.domain.repository.RootRepository
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.TrashRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject

enum class AppSortOption(val label: String) {
    NAME("Name"),
    TOTAL_SIZE("Total size"),
    LAST_USED("Last used"),
    UPDATED("Updated");

    companion object {
        fun fromLabel(label: String): AppSortOption =
            entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: NAME
    }
}

data class AppsUiState(
    val segment: AppSegment = AppSegment.USER,
    val selectedChip: AppFilterChip = AppFilterChip.ALL,
    val sortBy: AppSortOption = AppSortOption.NAME,
    val folderViewMode: FolderViewMode = FolderViewMode.LIST,
    val showFileExtensions: Boolean = true,
    val showScrollbar: Boolean = true,
    val keepDeletedDays: Int = 30,
    val isSearchOpen: Boolean = false,
    val inScreenQuery: String = "",
    val hasUsageAccess: Boolean = false,
    val rootAccessEnabled: Boolean = false,
    val isRootAvailable: Boolean = false,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isActionRunning: Boolean = false,
    val visibleApps: List<InstalledAppInfo> = emptyList(),
    val visibleApkFiles: List<FileItem> = emptyList(),
    val segmentTotalAppsCount: Int = 0,
    val segmentTotalBytes: Long = 0L,
    val totalCacheBytes: Long = 0L,
    val largeCount: Int = 0,
    val unusedCount: Int = 0,
    val gamesCount: Int = 0,
    val apksCount: Int = 0,
    val selectedAppForDetails: InstalledAppInfo? = null
) {
    val canUseRoot: Boolean
        get() = rootAccessEnabled && isRootAvailable
}

private data class LocalFilterState(
    val segment: AppSegment = AppSegment.USER,
    val selectedChip: AppFilterChip = AppFilterChip.ALL,
    val sortBy: AppSortOption = AppSortOption.NAME,
    val isSearchOpen: Boolean = false,
    val inScreenQuery: String = "",
    val hasUsageAccess: Boolean = false,
    val isInitialLoadComplete: Boolean = false,
    val isRefreshing: Boolean = false,
    val isActionRunning: Boolean = false,
    val selectedAppPackage: String? = null
)

@HiltViewModel
class AppsViewModel @Inject constructor(
    private val appsRepository: AppsRepository,
    private val apkInstallerRepository: ApkInstallerRepository,
    private val settingsRepository: SettingsRepository,
    private val rootRepository: RootRepository,
    private val trashRepository: TrashRepository,
    private val storageRepository: StorageRepository,
    private val dispatchers: DispatcherProvider
) : ViewModel() {

    val listScrollPosition = PersistedScrollPosition()

    private val initialCachedApps = appsRepository.getCachedInstalledApps()

    private val localState = MutableStateFlow(
        LocalFilterState(
            hasUsageAccess = appsRepository.hasUsageStatsPermission(),
            isInitialLoadComplete = initialCachedApps.isNotEmpty()
        )
    )

    private val installedAppsFlow = appsRepository.observeInstalledApps()
        .onEach { apps ->
            if (apps.isNotEmpty() && !localState.value.isInitialLoadComplete) {
                localState.update { it.copy(isInitialLoadComplete = true) }
            }
        }

    private val effectiveSettingsFlow = combine(
        settingsRepository.settings,
        settingsRepository.observeScopedFolderView(SCOPE_KEY)
    ) { settings, scopedView ->
        settings.copy(folderView = scopedView ?: settings.folderView)
    }

    val uiState: StateFlow<AppsUiState> = combine(
        installedAppsFlow,
        appsRepository.observeApkFiles(),
        effectiveSettingsFlow,
        rootRepository.isRootAvailable,
        localState
    ) { allApps, apkFiles, settings, isRootAvail, local ->
        buildUiState(
            allApps = allApps,
            apkFiles = apkFiles,
            settings = settings,
            isRootAvailable = isRootAvail,
            local = local
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = buildUiState(
            allApps = initialCachedApps,
            apkFiles = emptyList(),
            settings = AppSettings(),
            isRootAvailable = rootRepository.isRootAvailable.value,
            local = localState.value
        )
    )

    init {
        if (initialCachedApps.isEmpty()) {
            viewModelScope.launch {
                // Mark initial load settled once refreshApps completes even on minimal profiles
                runCatching { appsRepository.refreshApps() }
                localState.update {
                    it.copy(
                        hasUsageAccess = appsRepository.hasUsageStatsPermission(),
                        isInitialLoadComplete = true
                    )
                }
            }
        }
    }

    fun onLifecycleResume() {
        val currentUsage = appsRepository.hasUsageStatsPermission()
        val previousUsage = localState.value.hasUsageAccess
        localState.update { it.copy(hasUsageAccess = currentUsage) }
        if (currentUsage != previousUsage) {
            viewModelScope.launch {
                localState.update { it.copy(isRefreshing = true) }
                runCatching { appsRepository.refreshApps() }
                localState.update {
                    it.copy(
                        hasUsageAccess = appsRepository.hasUsageStatsPermission(),
                        isRefreshing = false,
                        isInitialLoadComplete = true
                    )
                }
            }
        }
    }

    fun selectSegment(segment: AppSegment) {
        localState.update { current ->
            val adjustedChip = if (segment == AppSegment.SYSTEM && current.selectedChip == AppFilterChip.APKS) {
                AppFilterChip.ALL
            } else {
                current.selectedChip
            }
            current.copy(
                segment = segment,
                selectedChip = adjustedChip
            )
        }
    }

    fun toggleFilterChip(chip: AppFilterChip) {
        localState.update { current ->
            if (current.segment == AppSegment.SYSTEM && chip == AppFilterChip.APKS) {
                return@update current
            }
            val nextChip = if (current.selectedChip == chip) AppFilterChip.ALL else chip
            current.copy(selectedChip = nextChip)
        }
    }

    fun setSortBy(option: AppSortOption) {
        localState.update { it.copy(sortBy = option) }
    }

    fun toggleFolderViewMode() {
        val currentMode = uiState.value.folderViewMode
        val nextMode = if (currentMode == FolderViewMode.LIST) FolderViewMode.GRID else FolderViewMode.LIST
        viewModelScope.launch {
            settingsRepository.setScopedFolderView(SCOPE_KEY, nextMode)
        }
    }

    fun toggleSearch() {
        localState.update { current ->
            if (current.isSearchOpen) {
                current.copy(isSearchOpen = false, inScreenQuery = "")
            } else {
                current.copy(isSearchOpen = true)
            }
        }
    }

    fun closeSearch() {
        localState.update { it.copy(isSearchOpen = false, inScreenQuery = "") }
    }

    fun updateSearchQuery(query: String) {
        localState.update { it.copy(inScreenQuery = query) }
    }

    fun refresh(onComplete: (() -> Unit)? = null) {
        viewModelScope.launch {
            localState.update {
                it.copy(
                    isRefreshing = true,
                    hasUsageAccess = appsRepository.hasUsageStatsPermission()
                )
            }
            runCatching { appsRepository.refreshApps() }
            localState.update {
                it.copy(
                    isRefreshing = false,
                    hasUsageAccess = appsRepository.hasUsageStatsPermission(),
                    isInitialLoadComplete = true
                )
            }
            onComplete?.invoke()
        }
    }

    fun openAppDetails(app: InstalledAppInfo) {
        localState.update { it.copy(selectedAppPackage = app.packageName) }
    }

    fun dismissAppDetails() {
        localState.update { it.copy(selectedAppPackage = null) }
    }

    fun prepareInstallApk(apkFile: FileItem) {
        viewModelScope.launch {
            apkInstallerRepository.prepareInstall(apkFile)
        }
    }

    fun deleteApkToTrash(apkFile: FileItem, onResult: (String) -> Unit) {
        viewModelScope.launch {
            localState.update { it.copy(isActionRunning = true) }
            val result = trashRepository.moveToTrash(listOf(apkFile))
            runCatching { storageRepository.refreshStorageBreakdown() }
            localState.update { it.copy(isActionRunning = false) }
            when (result) {
                is AppResult.Success -> onResult("Moved ${apkFile.name} to recycle bin")
                is AppResult.Error -> onResult(result.message)
            }
        }
    }

    suspend fun inspectApkFileProperties(apkFile: FileItem): Pair<FileDetails?, ApkPackageDetails?> {
        val fileDetails = when (val res = storageRepository.getFileDetails(apkFile)) {
            is AppResult.Success -> res.data
            is AppResult.Error -> null
        }
        val pkgDetails = when (val res = apkInstallerRepository.inspectApk(apkFile)) {
            is AppResult.Success -> res.data
            is AppResult.Error -> null
        }
        return fileDetails to pkgDetails
    }

    fun clearAllCachesWithRoot(onResult: (String) -> Unit) {
        viewModelScope.launch {
            localState.update { it.copy(isActionRunning = true) }
            val result = appsRepository.clearAllCachesWithRoot()
            localState.update { it.copy(isActionRunning = false) }
            when (result) {
                is AppResult.Success -> {
                    val freed = result.data
                    onResult(
                        if (freed > 0L) "Cleared ${FileFormatters.formatBytes(freed)} of app cache"
                        else "All app caches are already empty"
                    )
                }
                is AppResult.Error -> onResult(result.message)
            }
        }
    }

    fun clearAppCacheWithRoot(app: InstalledAppInfo, onResult: (String) -> Unit) {
        viewModelScope.launch {
            localState.update { it.copy(isActionRunning = true) }
            val result = appsRepository.clearAppCacheWithRoot(app.packageName)
            localState.update { it.copy(isActionRunning = false) }
            when (result) {
                is AppResult.Success -> {
                    val freed = result.data
                    onResult(
                        if (freed > 0L) "Cleared ${FileFormatters.formatBytes(freed)} of cache for ${app.label}"
                        else "No cache to clear for ${app.label}"
                    )
                }
                is AppResult.Error -> onResult(result.message)
            }
        }
    }

    fun clearAppDataWithRoot(app: InstalledAppInfo, onResult: (String) -> Unit) {
        viewModelScope.launch {
            localState.update { it.copy(isActionRunning = true) }
            val result = appsRepository.clearAppDataWithRoot(app.packageName)
            localState.update { it.copy(isActionRunning = false) }
            when (result) {
                is AppResult.Success -> onResult("Cleared data for ${app.label}")
                is AppResult.Error -> onResult(result.message)
            }
        }
    }

    fun forceStopWithRoot(app: InstalledAppInfo, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val result = appsRepository.forceStopWithRoot(app.packageName)
            when (result) {
                is AppResult.Success -> onResult("Force-stopped ${app.label}")
                is AppResult.Error -> onResult(result.message)
            }
        }
    }

    fun setSystemAppEnabledWithRoot(
        app: InstalledAppInfo,
        enabled: Boolean,
        onResult: (String) -> Unit
    ) {
        viewModelScope.launch {
            localState.update { it.copy(isActionRunning = true) }
            val result = appsRepository.setSystemAppEnabledWithRoot(app.packageName, enabled)
            localState.update { it.copy(isActionRunning = false) }
            when (result) {
                is AppResult.Success -> onResult("${app.label} ${if (enabled) "enabled" else "disabled"}")
                is AppResult.Error -> onResult(result.message)
            }
        }
    }

    fun uninstallSystemAppWithRoot(
        app: InstalledAppInfo,
        onResult: (String) -> Unit
    ) {
        viewModelScope.launch {
            localState.update { it.copy(isActionRunning = true) }
            val result = appsRepository.uninstallSystemAppWithRoot(app.packageName)
            localState.update { it.copy(isActionRunning = false) }
            when (result) {
                is AppResult.Success -> {
                    dismissAppDetails()
                    onResult("${app.label} uninstalled")
                }
                is AppResult.Error -> onResult(result.message)
            }
        }
    }

    fun exportAppApkToDownloads(app: InstalledAppInfo, onResult: (String) -> Unit) {
        val srcPath = app.sourceApkPath
        if (srcPath.isNullOrBlank()) {
            onResult("Source APK path is unavailable for ${app.label}")
            return
        }
        viewModelScope.launch {
            localState.update { it.copy(isActionRunning = true) }
            val exportOutcome = withContext(dispatchers.io) {
                runCatching {
                    val srcFile = File(srcPath)
                    if (!srcFile.exists() || !srcFile.canRead()) {
                        error("Cannot read installed APK at $srcPath")
                    }
                    val downloadsDir = Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS
                    ) ?: error("Downloads directory is unavailable")
                    if (!downloadsDir.exists() && !downloadsDir.mkdirs()) {
                        error("Could not access Downloads folder")
                    }

                    val safeLabel = sanitizeFileSegment(app.label).ifBlank { app.packageName }
                    val safeVersion = sanitizeFileSegment(app.versionName).ifBlank { app.versionCode.toString() }
                    val baseStem = "${safeLabel}_v${safeVersion}"
                    var candidate = File(downloadsDir, "$baseStem.apk")
                    var suffix = 1
                    while (candidate.exists()) {
                        candidate = File(downloadsDir, "${baseStem}_$suffix.apk")
                        suffix++
                    }

                    srcFile.inputStream().use { input ->
                        candidate.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }

                    storageRepository.notifyPathsChanged(downloadsDir.absolutePath)
                    runCatching { storageRepository.refreshStorageBreakdown() }
                    candidate.name
                }
            }
            localState.update { it.copy(isActionRunning = false) }
            exportOutcome
                .onSuccess { exportedName -> onResult("Exported $exportedName to Downloads") }
                .onFailure { err -> onResult(err.message ?: "Failed to export APK") }
        }
    }

    private fun buildUiState(
        allApps: List<InstalledAppInfo>,
        apkFiles: List<FileItem>,
        settings: AppSettings,
        isRootAvailable: Boolean,
        local: LocalFilterState
    ): AppsUiState {
        val nowMs = System.currentTimeMillis()
        val segmentApps = allApps.filter { app ->
            if (local.segment == AppSegment.USER) !app.isSystemApp else app.isSystemApp
        }

        val largeCount = segmentApps.count { it.totalBytes >= LARGE_APP_THRESHOLD_BYTES }
        val unusedCount = if (local.hasUsageAccess) {
            segmentApps.count { isAppUnused(it, hasUsageAccess = true, nowMs = nowMs) }
        } else {
            0
        }
        val gamesCount = segmentApps.count { it.isGame }
        val apksCount = apkFiles.size

        val trimmedQuery = local.inScreenQuery.trim().lowercase(Locale.ROOT)

        val chipFilteredApps = when (local.selectedChip) {
            AppFilterChip.ALL -> segmentApps
            AppFilterChip.LARGE -> segmentApps.filter { it.totalBytes >= LARGE_APP_THRESHOLD_BYTES }
            AppFilterChip.UNUSED -> segmentApps.filter {
                isAppUnused(it, hasUsageAccess = local.hasUsageAccess, nowMs = nowMs)
            }
            AppFilterChip.GAMES -> segmentApps.filter { it.isGame }
            AppFilterChip.APKS -> emptyList()
        }

        val queryFilteredApps = if (trimmedQuery.isEmpty()) {
            chipFilteredApps
        } else {
            chipFilteredApps.filter { app ->
                app.label.lowercase(Locale.ROOT).contains(trimmedQuery) ||
                    app.packageName.lowercase(Locale.ROOT).contains(trimmedQuery)
            }
        }

        val sortedApps = queryFilteredApps.sortedWith(appComparator(local.sortBy))

        val filteredApks = if (local.selectedChip == AppFilterChip.APKS) {
            apkFiles
                .filter { item ->
                    if (trimmedQuery.isEmpty()) {
                        true
                    } else {
                        val disp = FileFormatters.displayName(
                            item.name,
                            isDirectory = false,
                            showExtensions = settings.showFileExtensions
                        ).lowercase(Locale.ROOT)
                        disp.contains(trimmedQuery) || item.name.lowercase(Locale.ROOT).contains(trimmedQuery)
                    }
                }
                .sortedWith(apkFileComparator(local.sortBy))
        } else {
            emptyList()
        }

        val totalCacheBytes = allApps.sumOf { it.cacheBytes }
        val segmentTotalBytes = segmentApps.sumOf { it.totalBytes }
        val selectedDetails = local.selectedAppPackage?.let { pkg ->
            allApps.firstOrNull { it.packageName == pkg }
        }

        return AppsUiState(
            segment = local.segment,
            selectedChip = local.selectedChip,
            sortBy = local.sortBy,
            folderViewMode = settings.folderView,
            showFileExtensions = settings.showFileExtensions,
            showScrollbar = settings.showScrollbar,
            keepDeletedDays = settings.keepDeletedDays.days,
            isSearchOpen = local.isSearchOpen,
            inScreenQuery = local.inScreenQuery,
            hasUsageAccess = local.hasUsageAccess,
            rootAccessEnabled = settings.rootAccess,
            isRootAvailable = isRootAvailable,
            isLoading = !local.isInitialLoadComplete && allApps.isEmpty(),
            isRefreshing = local.isRefreshing,
            isActionRunning = local.isActionRunning,
            visibleApps = sortedApps,
            visibleApkFiles = filteredApks,
            segmentTotalAppsCount = segmentApps.size,
            segmentTotalBytes = segmentTotalBytes,
            totalCacheBytes = totalCacheBytes,
            largeCount = largeCount,
            unusedCount = unusedCount,
            gamesCount = gamesCount,
            apksCount = apksCount,
            selectedAppForDetails = selectedDetails
        )
    }

    private fun appComparator(sortBy: AppSortOption): Comparator<InstalledAppInfo> =
        Comparator { a, b ->
            val primary = when (sortBy) {
                AppSortOption.NAME -> NaturalOrderComparator.compare(a.label, b.label)
                AppSortOption.TOTAL_SIZE -> b.totalBytes.compareTo(a.totalBytes)
                AppSortOption.LAST_USED -> b.lastUsedMs.compareTo(a.lastUsedMs)
                AppSortOption.UPDATED -> b.lastUpdateMs.compareTo(a.lastUpdateMs)
            }
            if (primary != 0) {
                primary
            } else {
                val byLabel = NaturalOrderComparator.compare(a.label, b.label)
                if (byLabel != 0) byLabel else a.packageName.compareTo(b.packageName)
            }
        }

    private fun apkFileComparator(sortBy: AppSortOption): Comparator<FileItem> =
        Comparator { a, b ->
            val primary = when (sortBy) {
                AppSortOption.NAME -> NaturalOrderComparator.compare(a.name, b.name)
                AppSortOption.TOTAL_SIZE -> b.sizeBytes.compareTo(a.sizeBytes)
                AppSortOption.LAST_USED, AppSortOption.UPDATED ->
                    b.lastModifiedMs.compareTo(a.lastModifiedMs)
            }
            if (primary != 0) primary else NaturalOrderComparator.compare(a.name, b.name)
        }

    private fun isAppUnused(
        app: InstalledAppInfo,
        hasUsageAccess: Boolean,
        nowMs: Long
    ): Boolean {
        if (!hasUsageAccess) return false
        return if (app.lastUsedMs > 0L) {
            (nowMs - app.lastUsedMs) >= UNUSED_THRESHOLD_MS
        } else {
            val installedOrUpdatedMs = maxOf(app.firstInstallMs, app.lastUpdateMs)
            installedOrUpdatedMs > 0L && (nowMs - installedOrUpdatedMs) >= UNUSED_THRESHOLD_MS
        }
    }

    private fun sanitizeFileSegment(raw: String): String =
        raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\u0000]"), "_")
            .replace(Regex("\\s+"), "_")
            .take(64)

    companion object {
        const val LARGE_APP_THRESHOLD_BYTES = 100_000_000L
        private const val UNUSED_THRESHOLD_MS = 30L * 86_400_000L
        private const val SCOPE_KEY = "apps"
    }
}
