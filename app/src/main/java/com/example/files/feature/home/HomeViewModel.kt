package com.example.files.feature.home

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileFormatters
import com.example.files.core.common.PermissionHelper
import com.example.files.data.storage.StoragePathsAndSafHelper
import com.example.files.domain.model.AppSettings
import com.example.files.domain.model.HomeCardId
import com.example.files.domain.model.ClipboardPayload
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.StorageBreakdown
import com.example.files.domain.repository.AppsRepository
import com.example.files.domain.repository.CleanerRepository
import com.example.files.domain.repository.FavoritesRepository
import com.example.files.domain.repository.FileOperationManager
import com.example.files.domain.repository.RootRepository
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.TrashRepository
import com.example.files.domain.repository.VaultRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@Immutable
data class RamAppProcess(
    val packageName: String,
    val label: String,
    val ramBytes: Long
)

@Immutable
data class MemorySnapshot(
    val totalBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val activeBytes: Long = 0L,
    val cachedBytes: Long = 0L,
    val systemBytes: Long = 0L,
    val runningApps: List<RamAppProcess> = emptyList(),
    val cleanableBytes: Long = 0L,
    val isCleaning: Boolean = false
)

@Immutable
data class HomeUiState(
    val breakdown: StorageBreakdown = StorageBreakdown(),
    val memory: MemorySnapshot = MemorySnapshot(),
    val selectedRamPackages: Set<String> = emptySet(),
    val categoryCounts: Map<FileCategory, Int> = emptyMap(),
    val userAppsCount: Int = 0,
    val recentFiles: List<FileItem> = emptyList(),
    val favoritePaths: Set<String> = emptySet(),
    val trashCount: Int = 0,
    val trashBytes: Long = 0L,
    val vaultCount: Int = 0,
    val isVaultUnlocked: Boolean = false,
    val cleanableBytes: Long = 0L,
    val apkFiles: List<FileItem> = emptyList(),
    val apkCount: Int = 0,
    val apkBytes: Long = 0L,
    val clipboard: ClipboardPayload? = null,
    val settings: AppSettings = AppSettings(),
    val isRefreshing: Boolean = false,
    val isInitialLoading: Boolean = true
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storageRepository: StorageRepository,
    private val appsRepository: AppsRepository,
    private val rootRepository: RootRepository,
    private val trashRepository: TrashRepository,
    private val vaultRepository: VaultRepository,
    private val cleanerRepository: CleanerRepository,
    favoritesRepository: FavoritesRepository,
    private val fileOperationManager: FileOperationManager,
    private val settingsRepository: SettingsRepository,
    private val dispatcherProvider: DispatcherProvider
) : ViewModel() {

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _memory = MutableStateFlow(MemorySnapshot())
    private val _selectedRamPackages = MutableStateFlow<Set<String>>(emptySet())
    private val _cleanedThisSession = MutableStateFlow<Set<String>>(emptySet())

    private val homeCachePrefs = context.getSharedPreferences("home_snapshot_cache", Context.MODE_PRIVATE)
    private var cachedUserAppsCount: Int = homeCachePrefs.getInt("user_apps_count", 0)
    private var cachedCleanableBytes: Long = homeCachePrefs.getLong("cleanable_bytes", 0L)
    private var cachedCategoryCounts: Map<FileCategory, Int> = buildMap {
        for (cat in FileCategory.entries) {
            val count = homeCachePrefs.getInt("cat_${cat.name}", -1)
            if (count >= 0) put(cat, count)
        }
    }

    private data class StorageSnapshot(
        val breakdown: StorageBreakdown,
        val categoryCounts: Map<FileCategory, Int>,
        val recentFiles: List<FileItem>,
        val userAppsCount: Int
    )

    private data class EnvSnapshot(
        val favoritePaths: Set<String>,
        val clipboard: ClipboardPayload?,
        val settings: AppSettings,
        val refreshing: Boolean,
        val memory: MemorySnapshot,
        val selectedRamPackages: Set<String>
    )

    private val storageSnapshotFlow = combine(
        storageRepository.observeStorageBreakdown().onStart { emit(StorageBreakdown()) },
        storageRepository.observeCategoryCounts().map<Map<FileCategory, Int>, Map<FileCategory, Int>?> { it }.onStart { emit(null) },
        storageRepository.observeRecentFiles(limit = 30),
        appsRepository.observeInstalledApps()
            .filter { it.isNotEmpty() }
            .map<_, Int?> { apps -> apps.count { !it.isSystemApp } }
            .onStart { emit(null) }
    ) { breakdown, counts, recents, userAppsCount ->
        val resolvedCounts = if (counts != null) {
            if (counts != cachedCategoryCounts) {
                cachedCategoryCounts = counts
                homeCachePrefs.edit().apply {
                    for (cat in FileCategory.entries) {
                        putInt("cat_${cat.name}", counts[cat] ?: 0)
                    }
                }.apply()
            }
            counts
        } else {
            cachedCategoryCounts
        }
        val resolvedAppsCount = if (userAppsCount != null) {
            if (userAppsCount != cachedUserAppsCount) {
                cachedUserAppsCount = userAppsCount
                homeCachePrefs.edit().putInt("user_apps_count", userAppsCount).apply()
            }
            userAppsCount
        } else {
            cachedUserAppsCount
        }
        StorageSnapshot(
            breakdown = breakdown,
            categoryCounts = resolvedCounts,
            recentFiles = recents,
            userAppsCount = resolvedAppsCount
        )
    }.flowOn(dispatcherProvider.default)

    private val envSnapshotFlow = combine(
        favoritesRepository.observeFavoritePaths(),
        fileOperationManager.clipboard,
        settingsRepository.settings,
        _isRefreshing,
        combine(_memory, _selectedRamPackages) { mem, sel -> mem to sel }
    ) { favoritePaths, clipboard, settings, refreshing, (memory, selectedRam) ->
        EnvSnapshot(
            favoritePaths = favoritePaths,
            clipboard = clipboard,
            settings = settings,
            refreshing = refreshing,
            memory = memory,
            selectedRamPackages = selectedRam
        )
    }.flowOn(dispatcherProvider.default)

    private data class UtilitiesSnapshot(
        val trashCount: Int,
        val trashBytes: Long,
        val vaultCount: Int,
        val isVaultUnlocked: Boolean,
        val cleanableBytes: Long,
        val apkFiles: List<FileItem>
    )

    private val utilitiesSnapshotFlow = combine(
        trashRepository.observeTrashItems().onStart { emit(emptyList()) },
        vaultRepository.observeVaultItems().onStart { emit(emptyList()) },
        vaultRepository.isVaultUnlocked,
        cleanerRepository.scanState,
        appsRepository.observeApkFiles().onStart { emit(emptyList()) }
    ) { trashItems, vaultItems, vaultUnlocked, scanState, apkFiles ->
        val resolvedCleanableBytes = when {
            scanState.candidates.isNotEmpty() -> {
                val bytes = scanState.candidates.sumOf { it.file.sizeBytes }
                if (bytes != cachedCleanableBytes) {
                    cachedCleanableBytes = bytes
                    homeCachePrefs.edit().putLong("cleanable_bytes", bytes).apply()
                }
                bytes
            }
            scanState.hasCompletedScan && !scanState.isScanning -> {
                if (cachedCleanableBytes != 0L) {
                    cachedCleanableBytes = 0L
                    homeCachePrefs.edit().putLong("cleanable_bytes", 0L).apply()
                }
                0L
            }
            else -> cachedCleanableBytes
        }
        UtilitiesSnapshot(
            trashCount = trashItems.size,
            trashBytes = trashItems.sumOf { it.sizeBytes },
            vaultCount = vaultItems.size,
            isVaultUnlocked = vaultUnlocked,
            cleanableBytes = resolvedCleanableBytes,
            apkFiles = apkFiles
        )
    }.flowOn(dispatcherProvider.default)

    val uiState: StateFlow<HomeUiState> = combine(
        storageSnapshotFlow,
        envSnapshotFlow,
        utilitiesSnapshotFlow
    ) { snapshot, env, util ->
        val filteredRecents = snapshot.recentFiles
            .asSequence()
            .filter { env.settings.showHiddenFiles || !it.isHidden }
            .filterNot { StoragePathsAndSafHelper.isIgnoredCacheOrAttachment(it.path, it.name) }
            .take(30)
            .toList()

        HomeUiState(
            breakdown = snapshot.breakdown,
            memory = env.memory,
            selectedRamPackages = env.selectedRamPackages,
            categoryCounts = snapshot.categoryCounts,
            userAppsCount = snapshot.userAppsCount,
            recentFiles = filteredRecents,
            favoritePaths = env.favoritePaths,
            trashCount = util.trashCount,
            trashBytes = util.trashBytes,
            vaultCount = util.vaultCount,
            isVaultUnlocked = util.isVaultUnlocked,
            cleanableBytes = util.cleanableBytes,
            apkFiles = util.apkFiles,
            apkCount = util.apkFiles.size,
            apkBytes = util.apkFiles.sumOf { it.sizeBytes },
            clipboard = env.clipboard,
            settings = env.settings,
            isRefreshing = env.refreshing,
            isInitialLoading = false
        )
    }
        .flowOn(dispatcherProvider.default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = HomeUiState(
                categoryCounts = cachedCategoryCounts,
                userAppsCount = cachedUserAppsCount,
                cleanableBytes = cachedCleanableBytes
            )
        )

    init {
        viewModelScope.launch(dispatcherProvider.io) {
            runCatching {
                val recent = storageRepository.observeRecentFiles(limit = 8).first()
                recent.forEach { item ->
                    val req = ImageRequest.Builder(context)
                        .data(item)
                        .size(480, 480)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                    context.imageLoader.enqueue(req)
                }
            }
            ensureRootVerifiedIfEnabled()
            val snapshot = readMemorySnapshot()
            _memory.value = snapshot
            _selectedRamPackages.value = snapshot.runningApps.mapTo(LinkedHashSet()) { it.packageName }
            runCatching { storageRepository.refreshStorageBreakdown() }
            if (PermissionHelper.hasAllFilesAccess(context)) {
                kotlinx.coroutines.delay(350L)
                runCatching {
                    val recents = storageRepository.observeRecentFiles(limit = 100).first()
                    if (recents.isNotEmpty()) {
                        com.example.files.feature.folder.FolderViewModel.setCachedRecent(recents)
                    }
                }
                listOf(
                    FileCategory.IMAGES,
                    FileCategory.VIDEOS,
                    FileCategory.AUDIO,
                    FileCategory.DOCUMENTS,
                    FileCategory.DOWNLOADS,
                    FileCategory.ARCHIVES
                ).forEach { category ->
                    runCatching {
                        val res = storageRepository.observeCategoryFiles(category).first()
                        if (res is com.example.files.core.common.AppResult.Success && res.data.isNotEmpty()) {
                            com.example.files.feature.folder.FolderViewModel.setCachedItems(category, res.data)
                        }
                    }
                }
                if (!cleanerRepository.scanState.value.isScanning) {
                    runCatching { cleanerRepository.runScan() }
                }
            }
        }
    }

    fun refresh() {
        if (_isRefreshing.value) return
        viewModelScope.launch(dispatcherProvider.io) {
            _isRefreshing.value = true
            try {
                _cleanedThisSession.value = emptySet()
                ensureRootVerifiedIfEnabled()
                val snapshot = readMemorySnapshot()
                _memory.value = snapshot
                _selectedRamPackages.value = snapshot.runningApps.mapTo(LinkedHashSet()) { it.packageName }
                runCatching { storageRepository.refreshStorageBreakdown() }
                runCatching { appsRepository.refreshApps() }
                if (PermissionHelper.hasAllFilesAccess(context) && !cleanerRepository.scanState.value.isScanning) {
                    runCatching { cleanerRepository.runScan() }
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    private suspend fun ensureRootVerifiedIfEnabled() {
        val rootEnabled = runCatching { settingsRepository.settings.first().rootAccess }.getOrDefault(false)
        if (rootEnabled && !rootRepository.isRootAvailable.value) {
            runCatching { rootRepository.requestAndVerifyRoot() }
        }
    }

    fun toggleShowHiddenFiles() {
        viewModelScope.launch(dispatcherProvider.io) {
            val current = settingsRepository.settings.first().showHiddenFiles
            settingsRepository.setShowHiddenFiles(!current)
        }
    }

    fun updateHomeCardOrder(order: List<HomeCardId>) {
        viewModelScope.launch(dispatcherProvider.io) {
            settingsRepository.setHomeCardOrder(HomeCardId.normalizeOrder(order))
        }
    }

    fun deleteInstallationFiles(items: List<FileItem>, onDone: (String) -> Unit) {
        if (items.isEmpty()) return
        viewModelScope.launch(dispatcherProvider.io) {
            val moveToBin = settingsRepository.settings.first().moveToRecycleBin
            if (moveToBin) {
                fileOperationManager.enqueueTrash(items)
            } else {
                fileOperationManager.enqueuePermanentDelete(items)
            }
            appsRepository.refreshApps()
            withContext(dispatcherProvider.main) {
                onDone(
                    if (moveToBin) "Moved ${items.size} installation ${if (items.size == 1) "file" else "files"} to recycle bin"
                    else "Deleted ${items.size} installation ${if (items.size == 1) "file" else "files"}"
                )
            }
        }
    }

    fun toggleRamPackage(packageName: String) {
        _selectedRamPackages.update { current ->
            if (packageName in current) current - packageName else current + packageName
        }
    }

    fun selectAllRamPackages() {
        _selectedRamPackages.value = _memory.value.runningApps.mapTo(LinkedHashSet()) { it.packageName }
    }

    fun clearRamSelection() {
        _selectedRamPackages.value = emptySet()
    }

    fun cleanAllRam(onResult: (String) -> Unit) {
        if (_memory.value.isCleaning) return
        viewModelScope.launch {
            val discoveredTargets = withContext(dispatcherProvider.io) {
                val runningPkgs = _memory.value.runningApps.map { it.packageName }
                if (runningPkgs.isNotEmpty()) {
                    runningPkgs
                } else {
                    val pm = context.packageManager
                    val protectedPkgs = buildProtectedPackages(pm)
                    val installed = runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
                        } else {
                            @Suppress("DEPRECATION")
                            pm.getInstalledApplications(0)
                        }
                    }.getOrDefault(emptyList())
                    installed
                        .map { it.packageName }
                        .filter { isCleanableUserApp(it, pm, protectedPkgs) }
                }
            }
            _selectedRamPackages.value = discoveredTargets.toCollection(LinkedHashSet())
            cleanSelectedRam(onResult)
        }
    }

    fun cleanSelectedRam(onResult: (String) -> Unit) {
        val targets = _selectedRamPackages.value.toList()
        if (_memory.value.isCleaning) return
        if (targets.isEmpty()) {
            viewModelScope.launch {
                val snap = withContext(dispatcherProvider.io) {
                    runCatching { context.imageLoader.memoryCache?.clear() }
                    System.gc()
                    readMemorySnapshot()
                }
                _memory.value = snap
                onResult("Memory already clean · ${FileFormatters.formatBytes(snap.availableBytes)} free")
            }
            return
        }
        viewModelScope.launch {
            val beforeAvail = _memory.value.availableBytes
            _memory.value = _memory.value.copy(isCleaning = true)
            val afterSnapshot = withContext(dispatcherProvider.io) {
                ensureRootVerifiedIfEnabled()
                val useRoot = rootRepository.isRootAvailable.value
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                for (pkg in targets) {
                    runCatching { am?.killBackgroundProcesses(pkg) }
                }
                if (useRoot) {
                    runCatching {
                        val safePkgs = targets.filter { it.matches(Regex("^[a-zA-Z0-9._]+$")) }
                        val stopCmd = if (safePkgs.isNotEmpty()) {
                            safePkgs.joinToString("; ") { "am force-stop $it" } + "; "
                        } else {
                            ""
                        }
                        val proc = ProcessBuilder("su", "-c", "${stopCmd}sync; echo 3 > /proc/sys/vm/drop_caches")
                            .redirectErrorStream(true)
                            .start()
                        proc.inputStream.bufferedReader().use { it.readText() }
                        proc.waitFor()
                    }
                } else {
                    _cleanedThisSession.update { it + targets }
                }
                runCatching { context.imageLoader.memoryCache?.clear() }
                System.gc()
                delay(450L)
                readMemorySnapshot()
            }
            _memory.value = afterSnapshot.copy(isCleaning = false)
            _selectedRamPackages.value = afterSnapshot.runningApps.mapTo(LinkedHashSet()) { it.packageName }
            val freed = (afterSnapshot.availableBytes - beforeAvail).coerceAtLeast(0L)
            val message = if (freed >= 1_000_000L) {
                "Freed ${FileFormatters.formatBytes(freed)} RAM"
            } else {
                "Boosted ${targets.size} ${if (targets.size == 1) "app" else "apps"} · ${FileFormatters.formatBytes(afterSnapshot.availableBytes)} free"
            }
            onResult(message)
        }
    }

    private fun readMemorySnapshot(): MemorySnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        val total = info.totalMem.coerceAtLeast(0L)
        val avail = info.availMem.coerceIn(0L, total)
        val used = (total - avail).coerceAtLeast(0L)

        var cachedKb = 0L
        var anonKb = 0L
        var kernelKb = 0L
        runCatching {
            File("/proc/meminfo").forEachLine { line ->
                when {
                    line.startsWith("Cached:") -> cachedKb += parseMemInfoKb(line)
                    line.startsWith("Buffers:") -> cachedKb += parseMemInfoKb(line)
                    line.startsWith("AnonPages:") -> anonKb = parseMemInfoKb(line)
                    line.startsWith("Slab:") -> kernelKb += parseMemInfoKb(line)
                    line.startsWith("KernelStack:") -> kernelKb += parseMemInfoKb(line)
                    line.startsWith("PageTables:") -> kernelKb += parseMemInfoKb(line)
                    line.startsWith("VmallocUsed:") -> kernelKb += parseMemInfoKb(line)
                }
            }
        }
        val rawActive = anonKb * 1024L
        val rawCached = cachedKb * 1024L
        val rawSystem = kernelKb * 1024L
        val rawSum = rawActive + rawCached + rawSystem

        val activeBytes: Long
        val cachedBytes: Long
        val systemBytes: Long
        if (rawSum > 0L && used > 0L) {
            val scale = used.toDouble() / rawSum.toDouble()
            activeBytes = (rawActive * scale).toLong().coerceAtLeast(0L)
            cachedBytes = (rawCached * scale).toLong().coerceAtLeast(0L)
            systemBytes = (used - activeBytes - cachedBytes).coerceAtLeast((rawSystem * scale).toLong())
        } else {
            activeBytes = (used * 0.50f).toLong()
            cachedBytes = (used * 0.25f).toLong()
            systemBytes = (used - activeBytes - cachedBytes).coerceAtLeast(0L)
        }

        val runningApps = readRunningRamApps(am)
        val cleanableBytes = runningApps.sumOf { it.ramBytes }

        return MemorySnapshot(
            totalBytes = total,
            usedBytes = used,
            availableBytes = avail,
            activeBytes = activeBytes,
            cachedBytes = cachedBytes,
            systemBytes = systemBytes,
            runningApps = runningApps,
            cleanableBytes = cleanableBytes
        )
    }

    private fun readRunningRamApps(am: ActivityManager?): List<RamAppProcess> {
        val pm = context.packageManager
        val protectedPkgs = buildProtectedPackages(pm)
        val ramByPackage = LinkedHashMap<String, Long>()

        // 1. Try root process list for full per-app RSS visibility
        if (rootRepository.isRootAvailable.value) {
            runCatching {
                val proc = ProcessBuilder("su", "-c", "ps -A -o PID,RSS,NAME")
                    .redirectErrorStream(true)
                    .start()
                val lines = proc.inputStream.bufferedReader().readLines()
                proc.waitFor()
                for (line in lines.drop(1)) {
                    val parts = line.trim().split(Regex("\\s+"))
                    if (parts.size < 3) continue
                    val rssKb = parts[1].toLongOrNull() ?: continue
                    val procName = parts[2]
                    val pkg = procName.substringBefore(':')
                    if (!isCleanableUserApp(pkg, pm, protectedPkgs)) continue
                    val bytes = rssKb * 1024L
                    if (bytes > 0L) {
                        ramByPackage[pkg] = (ramByPackage[pkg] ?: 0L) + bytes
                    }
                }
            }
        }

        // 2. Fallback / supplement via ActivityManager.runningAppProcesses
        if (ramByPackage.isEmpty() && am != null) {
            runCatching {
                val procs = am.runningAppProcesses.orEmpty()
                val pids = procs.map { it.pid }.toIntArray()
                if (pids.isNotEmpty()) {
                    val memInfos = am.getProcessMemoryInfo(pids)
                    procs.forEachIndexed { idx, proc ->
                        if (proc.pid == Process.myPid()) return@forEachIndexed
                        val pssKb = memInfos.getOrNull(idx)?.totalPss?.toLong() ?: 0L
                        val pkg = proc.pkgList.firstOrNull() ?: proc.processName.substringBefore(':')
                        if (pssKb > 0L && isCleanableUserApp(pkg, pm, protectedPkgs)) {
                            ramByPackage[pkg] = (ramByPackage[pkg] ?: 0L) + pssKb * 1024L
                        }
                    }
                }
            }
        }

        val excluded = _cleanedThisSession.value
        return ramByPackage.entries
            .filterNot { (pkg, _) -> pkg in excluded }
            .map { (pkg, bytes) ->
                val label = runCatching {
                    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getApplicationInfo(pkg, 0)
                    }
                    pm.getApplicationLabel(info).toString()
                }.getOrDefault(pkg)
                RamAppProcess(packageName = pkg, label = label, ramBytes = bytes)
            }
            .sortedByDescending { it.ramBytes }
    }

    private fun buildProtectedPackages(pm: PackageManager): Set<String> {
        val protected = HashSet<String>()
        protected.add(context.packageName)

        // Default launcher
        runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(homeIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            resolved?.activityInfo?.packageName?.let { protected.add(it) }
        }

        // Active keyboard (IME)
        runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')
                ?.takeIf { it.isNotBlank() }
                ?.let { protected.add(it) }
        }

        // Enabled accessibility services
        runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.split(':')
                ?.forEach { entry ->
                    val pkg = entry.substringBefore('/').trim()
                    if (pkg.isNotEmpty()) protected.add(pkg)
                }
        }
        return protected
    }

    private fun isCleanableUserApp(
        pkg: String,
        pm: PackageManager,
        protectedPkgs: Set<String>
    ): Boolean {
        if (pkg.isBlank() || '.' !in pkg || pkg in protectedPkgs) return false
        val appInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(pkg, 0)
            }
        }.getOrNull() ?: return false
        val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
            (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0 ||
            (appInfo.flags and ApplicationInfo.FLAG_PERSISTENT) != 0
        return !isSystem
    }

    private fun parseMemInfoKb(line: String): Long {
        val parts = line.trim().split(Regex("\\s+"))
        return parts.getOrNull(1)?.toLongOrNull() ?: 0L
    }
}
