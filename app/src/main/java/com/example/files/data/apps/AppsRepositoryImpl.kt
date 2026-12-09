package com.example.files.data.apps

import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.NaturalOrderComparator
import com.example.files.core.common.PermissionHelper
import com.example.files.data.db.AppUsageCacheDao
import com.example.files.data.db.AppUsageCacheEntity
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.InstalledAppInfo
import com.example.files.domain.model.PermissionGrantInfo
import com.example.files.domain.repository.AppsRepository
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.StorageRepository
import com.topjohnwu.superuser.Shell
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appUsageCacheDao: AppUsageCacheDao,
    private val settingsRepository: SettingsRepository,
    private val storageRepository: Lazy<StorageRepository>,
    private val dispatchers: DispatcherProvider
) : AppsRepository {

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val appsState = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val apkRefreshEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    private val initialized = AtomicBoolean(false)
    private val refreshMutex = Mutex()

    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            scope.launch {
                refreshApps()
            }
        }
    }

    init {
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
            ContextCompat.registerReceiver(
                context,
                packageChangeReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
    }

    override fun getCachedInstalledApps(): List<InstalledAppInfo> = appsState.value

    override fun observeInstalledApps(): Flow<List<InstalledAppInfo>> =
        appsState.onStart {
            if (initialized.compareAndSet(false, true)) {
                scope.launch {
                    loadInitialFromCacheThenRefresh()
                }
            }
        }

    override fun hasUsageStatsPermission(): Boolean =
        PermissionHelper.hasUsageStatsPermission(context)

    fun notifyApkFilesChanged() {
        apkRefreshEvents.tryEmit(Unit)
    }

    override fun observeApkFiles(): Flow<List<FileItem>> {
        val fsEvents = storageRepository.get().fileSystemEvents.onStart { emit("") }
        val hiddenPref = settingsRepository.settings
            .map { it.showHiddenFiles }
            .distinctUntilChanged()
        val manualRefresh = apkRefreshEvents.onStart { emit(Unit) }

        return combine(fsEvents, hiddenPref, manualRefresh) { _, showHidden, _ ->
            scanAllApkFiles(showHidden = showHidden)
        }.flowOn(dispatchers.io)
    }

    private suspend fun loadInitialFromCacheThenRefresh() {
        withContext(dispatchers.io) {
            val cachedByPkg = runCatching {
                appUsageCacheDao.getAll().associateBy { it.packageName }
            }.getOrDefault(emptyMap())

            if (cachedByPkg.isNotEmpty() && appsState.value.isEmpty()) {
                val fastList = runCatching {
                    buildInstalledAppsList(
                        cachedByPkg = cachedByPkg,
                        queryLiveStats = false
                    ).first
                }.getOrDefault(emptyList())
                if (fastList.isNotEmpty()) {
                    appsState.value = fastList
                }
            }
        }
        refreshApps()
    }

    override suspend fun refreshApps() {
        withContext(dispatchers.io) {
            refreshMutex.withLock {
                val cachedByPkg = runCatching {
                    appUsageCacheDao.getAll().associateBy { it.packageName }
                }.getOrDefault(emptyMap())

                val (apps, cacheEntries) = buildInstalledAppsList(
                    cachedByPkg = cachedByPkg,
                    queryLiveStats = true
                )
                appsState.value = apps
                if (cacheEntries.isNotEmpty()) {
                    runCatching { appUsageCacheDao.upsertAll(cacheEntries) }
                }
            }
        }
    }

    private suspend fun buildInstalledAppsList(
        cachedByPkg: Map<String, AppUsageCacheEntity>,
        queryLiveStats: Boolean
    ): Pair<List<InstalledAppInfo>, List<AppUsageCacheEntity>> {
        val pm = context.packageManager
        val flags = PackageManager.GET_PERMISSIONS or PackageManager.MATCH_DISABLED_COMPONENTS
        val installedPackages: List<PackageInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(flags)
        }

        val nowMs = System.currentTimeMillis()
        val hasUsage = queryLiveStats && PermissionHelper.hasUsageStatsPermission(context)
        val usageMap: Map<String, Long> = if (hasUsage) {
            queryLastUsedTimestamps(nowMs)
        } else {
            emptyMap()
        }

        val storageStatsManager = if (hasUsage) {
            context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
        } else {
            null
        }
        val userHandle = Process.myUserHandle()

        val resultApps = ArrayList<InstalledAppInfo>(installedPackages.size)
        val updatedCache = ArrayList<AppUsageCacheEntity>(installedPackages.size)

        for (pkgInfo in installedPackages) {
            currentCoroutineContext().ensureActive()
            val appInfo = pkgInfo.applicationInfo ?: continue
            val pkgName = pkgInfo.packageName

            val label = runCatching {
                pm.getApplicationLabel(appInfo).toString().trim()
            }.getOrNull()?.takeIf { it.isNotEmpty() } ?: pkgName

            val isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0

            @Suppress("DEPRECATION")
            val isGame = appInfo.category == ApplicationInfo.CATEGORY_GAME ||
                (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0

            val cached = cachedByPkg[pkgName]
            var appBytes: Long
            var dataBytes: Long
            var cacheBytes: Long

            if (queryLiveStats && storageStatsManager != null) {
                val stats = runCatching {
                    storageStatsManager.queryStatsForPackage(
                        appInfo.storageUuid,
                        pkgName,
                        userHandle
                    )
                }.getOrNull()

                if (stats != null) {
                    appBytes = stats.appBytes.coerceAtLeast(0L)
                    cacheBytes = stats.cacheBytes.coerceAtLeast(0L)
                    // StorageStats.dataBytes includes cacheBytes on Android; subtract cacheBytes
                    // so InstalledAppInfo.totalBytes (app + data + cache) never double-counts cache.
                    dataBytes = (stats.dataBytes - stats.cacheBytes).coerceAtLeast(0L)
                } else {
                    appBytes = computeApkFilesLength(appInfo)
                    dataBytes = cached?.dataBytes ?: 0L
                    cacheBytes = cached?.cacheBytes ?: 0L
                }
            } else if (!queryLiveStats && cached != null) {
                appBytes = cached.appBytes.takeIf { it > 0L } ?: computeApkFilesLength(appInfo)
                dataBytes = cached.dataBytes
                cacheBytes = cached.cacheBytes
            } else {
                appBytes = computeApkFilesLength(appInfo)
                dataBytes = 0L
                cacheBytes = 0L
            }

            val lastUsedMs = when {
                hasUsage -> usageMap[pkgName] ?: cached?.lastUsedMs ?: 0L
                cached != null -> cached.lastUsedMs
                else -> 0L
            }

            val permissions = mapRequestedPermissions(pm, pkgInfo)

            resultApps.add(
                InstalledAppInfo(
                    packageName = pkgName,
                    label = label,
                    versionName = pkgInfo.versionName ?: "1.0",
                    versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo),
                    isSystemApp = isSystemApp,
                    isEnabled = appInfo.enabled,
                    isGame = isGame,
                    appBytes = appBytes,
                    dataBytes = dataBytes,
                    cacheBytes = cacheBytes,
                    lastUsedMs = lastUsedMs,
                    firstInstallMs = pkgInfo.firstInstallTime,
                    lastUpdateMs = pkgInfo.lastUpdateTime,
                    targetSdk = appInfo.targetSdkVersion,
                    sourceApkPath = appInfo.sourceDir,
                    permissions = permissions
                )
            )

            if (queryLiveStats) {
                updatedCache.add(
                    AppUsageCacheEntity(
                        packageName = pkgName,
                        appBytes = appBytes,
                        dataBytes = dataBytes,
                        cacheBytes = cacheBytes,
                        lastUsedMs = lastUsedMs,
                        updatedAtMs = nowMs
                    )
                )
            }
        }

        resultApps.sortWith { a, b ->
            val cmp = NaturalOrderComparator.compare(a.label, b.label)
            if (cmp != 0) cmp else a.packageName.compareTo(b.packageName)
        }

        return resultApps to updatedCache
    }

    private fun queryLastUsedTimestamps(nowMs: Long): Map<String, Long> {
        val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return emptyMap()
        val startMs = nowMs - 365L * 86_400_000L
        val merged = HashMap<String, Long>()

        runCatching {
            val yearly = usageStatsManager.queryUsageStats(
                UsageStatsManager.INTERVAL_YEARLY,
                startMs,
                nowMs
            )
            yearly?.forEach { stat ->
                if (stat.lastTimeUsed > 0L) {
                    val prev = merged[stat.packageName] ?: 0L
                    if (stat.lastTimeUsed > prev) {
                        merged[stat.packageName] = stat.lastTimeUsed
                    }
                }
            }
        }

        runCatching {
            val aggregated = usageStatsManager.queryAndAggregateUsageStats(startMs, nowMs)
            aggregated.forEach { (pkg, stat) ->
                if (stat.lastTimeUsed > 0L) {
                    val prev = merged[pkg] ?: 0L
                    if (stat.lastTimeUsed > prev) {
                        merged[pkg] = stat.lastTimeUsed
                    }
                }
            }
        }

        return merged
    }

    private fun computeApkFilesLength(appInfo: ApplicationInfo): Long {
        var total = 0L
        appInfo.sourceDir?.let { src ->
            total += runCatching { File(src).length() }.getOrDefault(0L)
        }
        appInfo.splitSourceDirs?.forEach { split ->
            total += runCatching { File(split).length() }.getOrDefault(0L)
        }
        return total.coerceAtLeast(0L)
    }

    private fun mapRequestedPermissions(
        pm: PackageManager,
        pkgInfo: PackageInfo
    ): List<PermissionGrantInfo> {
        val requested = pkgInfo.requestedPermissions ?: return emptyList()
        val flags = pkgInfo.requestedPermissionsFlags ?: IntArray(0)
        return requested.mapIndexed { idx, permName ->
            val granted = idx < flags.size &&
                (flags[idx] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            PermissionGrantInfo(
                name = permName,
                readableName = PermissionLabelFormatter.formatReadablePermission(pm, permName),
                isGranted = granted
            )
        }
    }

    private suspend fun scanAllApkFiles(showHidden: Boolean): List<FileItem> {
        val discoveredByPath = LinkedHashMap<String, FileItem>()
        val primaryRoot = Environment.getExternalStorageDirectory()
        val primaryRootPath = primaryRoot.absolutePath

        // 1. Direct filesystem crawl when readable (catches .apk, .apkm, .xapk, .apks reliably)
        val roots = collectReadableStorageRoots()
        for ((volumeId, rootDir) in roots) {
            if (!rootDir.exists() || !rootDir.canRead()) continue
            val rootPath = rootDir.absolutePath
            val stack = ArrayDeque<File>()
            stack.add(rootDir)

            while (stack.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val dir = stack.removeLast()
                val children = dir.listFiles() ?: continue
                for (child in children) {
                    val name = child.name
                    if (name == ".files_trash" || name.startsWith(".files_trash")) continue
                    if (!showHidden && name.startsWith(".")) continue
                    val absPath = child.absolutePath
                    if (isRestrictedAndroidSubdir(absPath, rootPath)) continue
                    if (runCatching { Files.isSymbolicLink(child.toPath()) }.getOrDefault(false)) continue

                    if (child.isDirectory) {
                        stack.add(child)
                    } else if (child.isFile && FileCategoryClassifier.isApkFile(name)) {
                        val item = toApkFileItem(
                            file = child,
                            rootPath = rootPath,
                            volumeId = volumeId,
                            uriString = null
                        )
                        discoveredByPath[absPath] = item
                    }
                }
            }
        }

        // 2. MediaStore fallback / supplement (essential when MANAGE_EXTERNAL_STORAGE is not granted)
        runCatching {
            val uri = MediaStore.Files.getContentUri("external")
            val projection = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MIME_TYPE
            )
            val selection = "(" +
                "${MediaStore.Files.FileColumns.MIME_TYPE} = ? OR " +
                "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
                "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
                "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
                "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?" +
                ")"
            val selectionArgs = arrayOf(
                "application/vnd.android.package-archive",
                "%.apk",
                "%.apkm",
                "%.xapk",
                "%.apks"
            )

            context.contentResolver.query(
                uri,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val modCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)

                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val dataPath = cursor.getString(dataCol) ?: continue
                    if (dataPath.contains("/.files_trash/") || dataPath.endsWith("/.files_trash")) continue
                    if (discoveredByPath.containsKey(dataPath)) continue

                    val file = File(dataPath)
                    val displayName = cursor.getString(nameCol) ?: file.name
                    if (!FileCategoryClassifier.isApkFile(displayName)) continue
                    val hidden = isPathHiddenRelativeToRoot(dataPath, primaryRootPath) || displayName.startsWith(".")
                    if (!showHidden && hidden) continue

                    val rowId = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(uri, rowId).toString()
                    val sizeBytes = cursor.getLong(sizeCol).takeIf { it > 0L } ?: file.length()
                    val modifiedMs = (cursor.getLong(modCol) * 1000L).takeIf { it > 0L } ?: file.lastModified()
                    val parentPath = file.parent ?: ""
                    val parentDisplay = formatParentDisplay(parentPath, primaryRootPath)

                    discoveredByPath[dataPath] = FileItem(
                        id = dataPath,
                        name = displayName,
                        path = dataPath,
                        uriString = contentUri,
                        parentPath = parentPath,
                        parentDisplayName = parentDisplay,
                        isDirectory = false,
                        sizeBytes = sizeBytes,
                        lastModifiedMs = modifiedMs,
                        mimeType = "application/vnd.android.package-archive",
                        category = FileCategory.APPS,
                        isHidden = hidden,
                        volumeId = "primary"
                    )
                }
            }
        }

        return discoveredByPath.values.sortedByDescending { it.lastModifiedMs }
    }

    private fun collectReadableStorageRoots(): List<Pair<String, File>> {
        val result = LinkedHashMap<String, Pair<String, File>>()
        val primary = Environment.getExternalStorageDirectory()
        result[primary.absolutePath] = "primary" to primary

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            sm?.storageVolumes?.forEach { vol ->
                val dir = vol.directory
                if (dir != null && dir.exists()) {
                    val volId = if (vol.isPrimary) "primary" else (vol.uuid ?: dir.name)
                    result.putIfAbsent(dir.absolutePath, volId to dir)
                }
            }
        }
        return result.values.toList()
    }

    private fun isRestrictedAndroidSubdir(absPath: String, rootPath: String): Boolean {
        val rel = absPath.removePrefix(rootPath).trimStart('/')
        return rel.equals("Android/data", ignoreCase = true) ||
            rel.startsWith("Android/data/", ignoreCase = true) ||
            rel.equals("Android/obb", ignoreCase = true) ||
            rel.startsWith("Android/obb/", ignoreCase = true)
    }

    private fun isPathHiddenRelativeToRoot(path: String, rootPath: String): Boolean {
        val rel = path.removePrefix(rootPath).trimStart('/')
        return rel.split('/').any { it.startsWith(".") }
    }

    private fun formatParentDisplay(parentPath: String, rootPath: String): String {
        if (parentPath.isEmpty() || parentPath == rootPath) return "Internal storage"
        return File(parentPath).name.ifEmpty { "Internal storage" }
    }

    private fun toApkFileItem(
        file: File,
        rootPath: String,
        volumeId: String,
        uriString: String?
    ): FileItem {
        val parentPath = file.parent ?: ""
        return FileItem(
            id = file.absolutePath,
            name = file.name,
            path = file.absolutePath,
            uriString = uriString,
            parentPath = parentPath,
            parentDisplayName = formatParentDisplay(parentPath, rootPath),
            isDirectory = false,
            sizeBytes = file.length(),
            lastModifiedMs = file.lastModified(),
            mimeType = "application/vnd.android.package-archive",
            category = FileCategory.APPS,
            isHidden = isPathHiddenRelativeToRoot(file.absolutePath, rootPath),
            volumeId = volumeId
        )
    }

    override suspend fun clearAppCacheWithRoot(packageName: String): AppResult<Long> =
        withContext(dispatchers.io) {
            if (!isValidPackageName(packageName)) {
                return@withContext AppResult.Error("Invalid package name.")
            }
            if (!ensureRootShell()) {
                return@withContext AppResult.Error("Root access is required to clear another app's cache directly.")
            }

            val beforeBytes = measurePackageCacheBytes(packageName)

            val cacheDirs = listOf(
                "/data/data/$packageName/cache",
                "/data/data/$packageName/code_cache",
                "/data/user_de/0/$packageName/cache",
                "/data/user_de/0/$packageName/code_cache",
                "/sdcard/Android/data/$packageName/cache",
                "/storage/emulated/0/Android/data/$packageName/cache"
            )

            // Delete contents inside each cache directory while preserving the directory inode, UID/GID, and SELinux context.
            val commands = cacheDirs.map { dir ->
                "if [ -d '$dir' ]; then find '$dir' -mindepth 1 -delete 2>/dev/null || rm -rf '$dir'/* '$dir'/.[!.]* '$dir'/..?* 2>/dev/null; fi"
            }
            Shell.cmd(*commands.toTypedArray()).exec()

            val afterBytes = measurePackageCacheBytes(packageName)
            val freedBytes = (beforeBytes - afterBytes).coerceAtLeast(0L)

            refreshApps()
            runCatching { storageRepository.get().refreshStorageBreakdown() }
            AppResult.Success(freedBytes)
        }

    override suspend fun clearAllCachesWithRoot(): AppResult<Long> =
        withContext(dispatchers.io) {
            if (!ensureRootShell()) {
                return@withContext AppResult.Error("Root access is required to clear all app caches.")
            }

            val statsBefore = appsState.value.sumOf { it.cacheBytes }
            val duBefore = measureAllCachesViaRootShell()
            val beforeBytes = maxOf(statsBefore, duBefore)

            val ownPkg = context.packageName
            val clearScript = buildString {
                append("pm trim-caches 999999999999999999 2>/dev/null; ")
                append("for d in /data/data/*/cache /data/data/*/code_cache /data/user_de/0/*/cache /data/user_de/0/*/code_cache /sdcard/Android/data/*/cache; do ")
                append("[ -d \"\$d\" ] || continue; ")
                if (isValidPackageName(ownPkg)) {
                    append("case \"\$d\" in */$ownPkg/*) continue ;; esac; ")
                }
                append("find \"\$d\" -mindepth 1 -delete 2>/dev/null; ")
                append("done")
            }
            Shell.cmd(clearScript).exec()

            refreshApps()
            runCatching { storageRepository.get().refreshStorageBreakdown() }

            val statsAfter = appsState.value.sumOf { it.cacheBytes }
            val duAfter = measureAllCachesViaRootShell()
            val afterBytes = minOf(statsAfter.takeIf { statsBefore > 0L } ?: duAfter, duAfter)
            val freedBytes = (beforeBytes - afterBytes).coerceAtLeast(0L)

            AppResult.Success(freedBytes)
        }

    override suspend fun clearAppDataWithRoot(packageName: String): AppResult<Unit> =
        withContext(dispatchers.io) {
            if (!isValidPackageName(packageName)) {
                return@withContext AppResult.Error("Invalid package name.")
            }
            if (packageName == context.packageName) {
                return@withContext AppResult.Error("Cannot clear Files' own data from inside Files.")
            }
            if (!ensureRootShell()) {
                return@withContext AppResult.Error("Root access is required to clear app data directly.")
            }

            val res = Shell.cmd("pm clear $packageName").exec()
            val output = (res.out + res.err).joinToString(" ")
            if (!res.isSuccess || output.contains("Failed", ignoreCase = true)) {
                return@withContext AppResult.Error(
                    output.ifBlank { "Failed to clear data for $packageName." }
                )
            }

            refreshApps()
            runCatching { storageRepository.get().refreshStorageBreakdown() }
            AppResult.Success(Unit)
        }

    override suspend fun forceStopWithRoot(packageName: String): AppResult<Unit> =
        withContext(dispatchers.io) {
            if (!isValidPackageName(packageName)) {
                return@withContext AppResult.Error("Invalid package name.")
            }
            if (!ensureRootShell()) {
                return@withContext AppResult.Error("Root access is required to force-stop apps directly.")
            }

            val res = Shell.cmd("am force-stop $packageName").exec()
            if (!res.isSuccess) {
                val errMsg = res.err.joinToString(" ").ifBlank { "Failed to force-stop $packageName." }
                return@withContext AppResult.Error(errMsg)
            }
            AppResult.Success(Unit)
        }

    override suspend fun setSystemAppEnabledWithRoot(
        packageName: String,
        enabled: Boolean
    ): AppResult<Unit> = withContext(dispatchers.io) {
        if (!isValidPackageName(packageName)) {
            return@withContext AppResult.Error("Invalid package name.")
        }
        if (packageName == context.packageName && !enabled) {
            return@withContext AppResult.Error("Cannot disable Files itself.")
        }
        if (!ensureRootShell()) {
            return@withContext AppResult.Error("Root access is required to change system app state.")
        }

        val cmd = if (enabled) {
            "pm enable $packageName"
        } else {
            "pm disable-user --user 0 $packageName"
        }
        val res = Shell.cmd(cmd).exec()
        if (!res.isSuccess) {
            val errMsg = (res.err + res.out).joinToString(" ").ifBlank {
                "Failed to ${if (enabled) "enable" else "disable"} $packageName."
            }
            return@withContext AppResult.Error(errMsg)
        }

        refreshApps()
        AppResult.Success(Unit)
    }

    override suspend fun uninstallSystemAppWithRoot(packageName: String): AppResult<Unit> =
        withContext(dispatchers.io) {
            if (!isValidPackageName(packageName)) {
                return@withContext AppResult.Error("Invalid package name.")
            }
            if (packageName == context.packageName) {
                return@withContext AppResult.Error("Cannot uninstall Files itself.")
            }
            if (!ensureRootShell()) {
                return@withContext AppResult.Error("Root access is required to uninstall system apps.")
            }

            val res = Shell.cmd("pm uninstall --user 0 $packageName").exec()
            if (!res.isSuccess) {
                val errMsg = (res.err + res.out).joinToString(" ").ifBlank {
                    "Failed to uninstall $packageName."
                }
                return@withContext AppResult.Error(errMsg)
            }

            refreshApps()
            AppResult.Success(Unit)
        }

    private fun ensureRootShell(): Boolean {
        val shell = runCatching { Shell.getShell() }.getOrNull()
        return shell != null && shell.isRoot
    }

    private fun measurePackageCacheBytes(packageName: String): Long {
        var statsCache = 0L
        if (PermissionHelper.hasUsageStatsPermission(context)) {
            val pm = context.packageManager
            val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
            if (ssm != null) {
                val appInfo = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getApplicationInfo(
                            packageName,
                            PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong())
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getApplicationInfo(packageName, PackageManager.MATCH_DISABLED_COMPONENTS)
                    }
                }.getOrNull()
                if (appInfo != null) {
                    statsCache = runCatching {
                        ssm.queryStatsForPackage(appInfo.storageUuid, packageName, Process.myUserHandle()).cacheBytes
                    }.getOrDefault(0L)
                }
            }
        }

        val duCmd = "du -sk '/data/data/$packageName/cache' '/data/data/$packageName/code_cache' " +
            "'/data/user_de/0/$packageName/cache' '/data/user_de/0/$packageName/code_cache' " +
            "'/sdcard/Android/data/$packageName/cache' 2>/dev/null"
        val duRes = Shell.cmd(duCmd).exec()
        val duBytes = duRes.out.sumOf { line ->
            val kb = line.trim().substringBefore('\t').substringBefore(' ').toLongOrNull() ?: 0L
            (kb * 1024L).coerceAtLeast(0L)
        }
        return maxOf(statsCache, duBytes)
    }

    private fun measureAllCachesViaRootShell(): Long {
        val res = Shell.cmd(
            "du -sk /data/data/*/cache /data/data/*/code_cache /sdcard/Android/data/*/cache 2>/dev/null"
        ).exec()
        return res.out.sumOf { line ->
            val kb = line.trim().substringBefore('\t').substringBefore(' ').toLongOrNull() ?: 0L
            (kb * 1024L).coerceAtLeast(0L)
        }
    }

    companion object {
        private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z0-9._]+$")

        fun isValidPackageName(packageName: String): Boolean {
            return packageName.isNotBlank() &&
                packageName.length <= 255 &&
                packageName != "." &&
                packageName != ".." &&
                PACKAGE_NAME_REGEX.matches(packageName)
        }
    }
}

internal object PermissionLabelFormatter {

    private val friendlyOverrides = mapOf(
        "android.permission.CAMERA" to "Camera",
        "android.permission.RECORD_AUDIO" to "Microphone",
        "android.permission.ACCESS_FINE_LOCATION" to "Precise location",
        "android.permission.ACCESS_COARSE_LOCATION" to "Approximate location",
        "android.permission.ACCESS_BACKGROUND_LOCATION" to "Background location",
        "android.permission.READ_CONTACTS" to "Read contacts",
        "android.permission.WRITE_CONTACTS" to "Modify contacts",
        "android.permission.READ_CALENDAR" to "Read calendar",
        "android.permission.WRITE_CALENDAR" to "Modify calendar",
        "android.permission.READ_EXTERNAL_STORAGE" to "Read shared storage",
        "android.permission.WRITE_EXTERNAL_STORAGE" to "Modify shared storage",
        "android.permission.MANAGE_EXTERNAL_STORAGE" to "All files access",
        "android.permission.READ_MEDIA_IMAGES" to "Photos and images",
        "android.permission.READ_MEDIA_VIDEO" to "Videos",
        "android.permission.READ_MEDIA_AUDIO" to "Music and audio",
        "android.permission.POST_NOTIFICATIONS" to "Notifications",
        "android.permission.READ_PHONE_STATE" to "Phone status and identity",
        "android.permission.CALL_PHONE" to "Make phone calls",
        "android.permission.SEND_SMS" to "Send SMS messages",
        "android.permission.RECEIVE_SMS" to "Receive SMS messages",
        "android.permission.READ_SMS" to "Read SMS messages",
        "android.permission.BLUETOOTH_CONNECT" to "Nearby Bluetooth devices",
        "android.permission.BLUETOOTH_SCAN" to "Scan Bluetooth devices",
        "android.permission.NEARBY_WIFI_DEVICES" to "Nearby Wi-Fi devices",
        "android.permission.INTERNET" to "Network access",
        "android.permission.ACCESS_NETWORK_STATE" to "View network connections",
        "android.permission.ACCESS_WIFI_STATE" to "View Wi-Fi connections",
        "android.permission.REQUEST_INSTALL_PACKAGES" to "Install unknown apps",
        "android.permission.SYSTEM_ALERT_WINDOW" to "Display over other apps",
        "android.permission.PACKAGE_USAGE_STATS" to "Usage access",
        "android.permission.USE_BIOMETRIC" to "Biometric hardware",
        "android.permission.USE_FINGERPRINT" to "Fingerprint hardware",
        "android.permission.VIBRATE" to "Control vibration",
        "android.permission.WAKE_LOCK" to "Prevent phone from sleeping",
        "android.permission.RECEIVE_BOOT_COMPLETED" to "Run at startup",
        "android.permission.FOREGROUND_SERVICE" to "Run foreground service"
    )

    fun formatReadablePermission(pm: PackageManager, rawPermission: String): String {
        friendlyOverrides[rawPermission]?.let { return it }

        val systemLabel = runCatching {
            val info = pm.getPermissionInfo(rawPermission, 0)
            val groupLabel = info.group?.let { groupName ->
                runCatching {
                    pm.getPermissionGroupInfo(groupName, 0).loadLabel(pm).toString().trim()
                }.getOrNull()
            }
            val directLabel = info.loadLabel(pm).toString().trim()
            when {
                directLabel.isNotEmpty() && directLabel != rawPermission && !directLabel.contains('.') ->
                    directLabel.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString()
                    }
                !groupLabel.isNullOrEmpty() && groupLabel != info.group && !groupLabel.contains('.') ->
                    groupLabel.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString()
                    }
                else -> null
            }
        }.getOrNull()

        if (!systemLabel.isNullOrEmpty()) return systemLabel

        val shortToken = rawPermission.substringAfterLast('.')
        if (shortToken.isEmpty()) return rawPermission
        return shortToken
            .replace('_', ' ')
            .lowercase(Locale.getDefault())
            .replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString()
            }
    }
}
