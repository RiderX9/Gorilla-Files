package com.example.files.data.root

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.NaturalOrderComparator
import com.example.files.data.storage.StoragePathsAndSafHelper
import com.example.files.domain.model.FileDetails
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.RootRepository
import com.example.files.domain.repository.SettingsRepository
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import com.topjohnwu.superuser.nio.ExtendedFile
import com.topjohnwu.superuser.nio.FileSystemManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.nio.channels.SeekableByteChannel
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

class FilesRootService : RootService() {
    override fun onBind(intent: Intent): IBinder {
        return FileSystemManager.getService()
    }
}

@Singleton
class RootRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val dispatchers: DispatcherProvider
) : RootRepository {

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val directoryCache = java.util.concurrent.ConcurrentHashMap<String, List<FileItem>>()

    @Volatile
    private var remoteFS: FileSystemManager? = null
    private val isBindingService = AtomicBoolean(false)

    private fun bindRootService() {
        if (remoteFS != null || !isBindingService.compareAndSet(false, true)) return
        scope.launch(dispatchers.main) {
            runCatching {
                val intent = Intent(context, FilesRootService::class.java)
                RootService.bind(intent, object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, service: IBinder) {
                        runCatching {
                            remoteFS = FileSystemManager.getRemote(service)
                        }
                        isBindingService.set(false)
                    }

                    override fun onServiceDisconnected(name: ComponentName) {
                        remoteFS = null
                        isBindingService.set(false)
                    }

                    override fun onBindingDied(name: ComponentName) {
                        remoteFS = null
                        isBindingService.set(false)
                    }

                    override fun onNullBinding(name: ComponentName) {
                        isBindingService.set(false)
                    }
                })
            }.onFailure {
                isBindingService.set(false)
            }
        }
    }

    override fun getCachedDirectory(path: String): List<FileItem>? =
        directoryCache[canonicalizeRootPath(path)] ?: directoryCache[normalizePath(path)]

    private val _isRootAvailable = MutableStateFlow(false)
    override val isRootAvailable: StateFlow<Boolean> = _isRootAvailable.asStateFlow()

    private val _isSystemMountedRw = MutableStateFlow(false)
    override val isSystemMountedRw: StateFlow<Boolean> = _isSystemMountedRw.asStateFlow()

    init {
        scope.launch {
            settingsRepository.settings
                .map { it.rootAccess }
                .distinctUntilChanged()
                .collect { rootEnabled ->
                    if (rootEnabled) {
                        requestAndVerifyRoot()
                    } else {
                        _isRootAvailable.value = false
                        _isSystemMountedRw.value = false
                    }
                }
        }
    }

    override suspend fun requestAndVerifyRoot(): AppResult<Boolean> =
        withContext(dispatchers.io) {
            val shell = runCatching {
                val cached = Shell.getCachedShell()
                if (cached != null && !cached.isRoot) {
                    runCatching { cached.close() }
                }
                Shell.getShell()
            }.getOrNull()

            val granted = shell != null && shell.isRoot && verifyUidZero()
            if (granted) {
                _isRootAvailable.value = true
                settingsRepository.setRootAccess(true)
                bindRootService()
                val mountedRw = checkMountState("/system")
                _isSystemMountedRw.value = mountedRw
                settingsRepository.setMountSystemRw(mountedRw)
                scope.launch { listRootDirectory("/") }
                AppResult.Success(true)
            } else {
                _isRootAvailable.value = false
                _isSystemMountedRw.value = false
                settingsRepository.setRootAccess(false)
                settingsRepository.setMountSystemRw(false)
                AppResult.Error("Root access was not granted on this device.")
            }
        }

    private fun verifyUidZero(): Boolean {
        val res = runCatching { Shell.cmd("id -u").exec() }.getOrNull() ?: return false
        return res.isSuccess && res.out.firstOrNull()?.trim() == "0"
    }

    override suspend fun checkMountState(path: String): Boolean =
        withContext(dispatchers.io) {
            val normalizedTarget = normalizePath(path)
            val mountLines: List<String> = runCatching {
                File("/proc/mounts").takeIf { it.canRead() }?.readLines()
            }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: runCatching {
                    val cached = Shell.getCachedShell()
                    if (cached != null && cached.isRoot) {
                        Shell.cmd("cat /proc/mounts").exec().out
                    } else {
                        emptyList()
                    }
                }.getOrDefault(emptyList())

            val isRw = parseMountRwForPath(mountLines, normalizedTarget)
            if (normalizedTarget == "/system" || normalizedTarget == "/") {
                _isSystemMountedRw.value = isRw
            }
            isRw
        }

    private fun parseMountRwForPath(lines: List<String>, targetPath: String): Boolean {
        if (lines.isEmpty()) return false

        var bestMountPointLen = -1
        var bestIsRw = false

        for (line in lines) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 4) continue
            val mountPoint = parts[1].replace("\\040", " ")
            val options = parts[3].split(',')

            val matches = when {
                mountPoint == "/" -> true
                targetPath == mountPoint -> true
                targetPath.startsWith("$mountPoint/") -> true
                else -> false
            }
            if (!matches) continue

            // Use >= so later stacked mounts (e.g. overlayfs / remounts) at the same mountpoint win.
            if (mountPoint.length >= bestMountPointLen) {
                bestMountPointLen = mountPoint.length
                bestIsRw = options.any { it == "rw" }
            }
        }
        return bestIsRw
    }

    override suspend fun setSystemMountReadWrite(rw: Boolean): AppResult<Boolean> =
        withContext(dispatchers.io) {
            if (!ensureActiveRootShell()) {
                _isRootAvailable.value = false
                _isSystemMountedRw.value = false
                settingsRepository.setRootAccess(false)
                settingsRepository.setMountSystemRw(false)
                return@withContext AppResult.Error("Root access is not available.")
            }

            val mode = if (rw) "rw" else "ro"

            // Attempt remounting /system first, then fallback to / for system-as-root (SAR) devices.
            val primaryAttempt = Shell.cmd("mount -o remount,$mode /system 2>&1").exec()
            var currentState = checkMountState("/system")

            if (currentState != rw) {
                Shell.cmd("mount -o remount,$mode / 2>&1").exec()
                currentState = checkMountState("/system")
            }

            if (rw) {
                // Best-effort remount of sibling system partitions when present on device
                Shell.cmd(
                    "mount -o remount,rw /vendor 2>/dev/null; " +
                        "mount -o remount,rw /product 2>/dev/null; " +
                        "mount -o remount,rw /system_ext 2>/dev/null"
                ).exec()
            } else {
                Shell.cmd(
                    "mount -o remount,ro /vendor 2>/dev/null; " +
                        "mount -o remount,ro /product 2>/dev/null; " +
                        "mount -o remount,ro /system_ext 2>/dev/null"
                ).exec()
            }

            val verifiedRw = checkMountState("/system")
            _isSystemMountedRw.value = verifiedRw
            settingsRepository.setMountSystemRw(verifiedRw)

            if (verifiedRw != rw) {
                val errDetail = (primaryAttempt.out + primaryAttempt.err)
                    .joinToString(" ")
                    .trim()
                val msg = if (rw) {
                    if (errDetail.isNotBlank()) {
                        "Could not remount /system read-write: $errDetail"
                    } else {
                        "System partition could not be mounted read-write (read-only filesystem such as EROFS or dm-verity)."
                    }
                } else {
                    "Could not remount /system read-only."
                }
                return@withContext AppResult.Error(msg)
            }

            AppResult.Success(verifiedRw)
        }

    override suspend fun listRootDirectory(path: String): AppResult<List<FileItem>> =
        withContext(dispatchers.io) {
            val normalizedDir = canonicalizeRootPath(path)

            if (!ensureActiveRootShell()) {
                return@withContext AppResult.Error("Root access is not available. Please grant root permission in Settings.")
            }

            // 1. High-speed privileged IPC via libsu FileSystemManager (Material Files architecture)
            val fs = remoteFS
            if (fs != null) {
                val binderItems = listViaFileSystemManager(fs, normalizedDir)
                    ?: if (path != normalizedDir) listViaFileSystemManager(fs, normalizePath(path)) else null
                if (binderItems != null) {
                    val sorted = binderItems.sortedWith { a, b ->
                        if (a.isDirectory != b.isDirectory) {
                            if (a.isDirectory) -1 else 1
                        } else {
                            NaturalOrderComparator.compare(a.name, b.name)
                        }
                    }
                    directoryCache[normalizedDir] = sorted
                    if (path != normalizedDir) {
                        directoryCache[normalizePath(path)] = sorted
                    }
                    return@withContext AppResult.Success(sorted)
                }
            }

            // 2. High-speed shell fallback (single ls -la command, no per-file stat subshell loop)
            val quotedDir = shellQuote(normalizedDir)
            val script = "target=$quotedDir; " +
                "case \"\$target\" in " +
                "  /data/data|/data/data/*) alt=\"/data/user/0\${target#/data/data}\"; [ -d \"\$alt\" ] && target=\"\$alt\" ;; " +
                "  /storage/emulated/0|/storage/emulated/0/*) alt=\"/data/media/0\${target#/storage/emulated/0}\"; [ -d \"\$alt\" ] && target=\"\$alt\" ;; " +
                "esac; " +
                "[ -d \"\$target\" ] || { echo '__NOT_A_DIR__'; exit 2; }; " +
                "cd \"\$target\" 2>/dev/null || { echo '__NOT_A_DIR__'; exit 2; }; " +
                "ls -la 2>/dev/null; " +
                "for d in */ .*/; do [ -d \"\$d\" ] && [ \"\$d\" != \"./\" ] && [ \"\$d\" != \"../\" ] && echo \"__DIR__\\t\${d%/}\"; done 2>/dev/null"

            val res = Shell.cmd(script).exec()
            if (res.out.any { it.trim() == "__NOT_A_DIR__" }) {
                return@withContext AppResult.Error("Directory does not exist: $normalizedDir")
            }

            val items = parseLsLaFallback(res.out, normalizedDir)

            val sorted = items.sortedWith { a, b ->
                if (a.isDirectory != b.isDirectory) {
                    if (a.isDirectory) -1 else 1
                } else {
                    NaturalOrderComparator.compare(a.name, b.name)
                }
            }
            directoryCache[normalizedDir] = sorted
            if (path != normalizedDir) {
                directoryCache[normalizePath(path)] = sorted
            }
            AppResult.Success(sorted)
        }

    private fun listViaFileSystemManager(fs: FileSystemManager, dirPath: String): List<FileItem>? {
        return runCatching {
            var target = dirPath
            val alt = when {
                target == "/data/data" || target.startsWith("/data/data/") ->
                    "/data/user/0" + target.removePrefix("/data/data")
                target == "/storage/emulated/0" || target.startsWith("/storage/emulated/0/") ->
                    "/data/media/0" + target.removePrefix("/storage/emulated/0")
                else -> null
            }
            if (alt != null) {
                val altFile = fs.getFile(alt)
                if (altFile.exists() && altFile.isDirectory) {
                    target = alt
                }
            }

            val extFile = fs.getFile(target)
            if (!extFile.exists() || !extFile.isDirectory) return@runCatching null

            val files = extFile.listFiles() ?: return@runCatching emptyList<FileItem>()
            val parentLabel = if (dirPath == "/") "/" else File(dirPath).name.ifEmpty { "/" }
            val primaryRoot = StoragePathsAndSafHelper.primaryRootPath()

            files.mapNotNull { file ->
                val name = file.name
                if (name.isEmpty() || name == "." || name == "..") return@mapNotNull null

                val fullPath = if (dirPath == "/") "/$name" else "$dirPath/$name"
                val isDir = file.isDirectory
                val sizeBytes = if (isDir) 0L else file.length().coerceAtLeast(0L)
                val mtime = file.lastModified().coerceAtLeast(0L)

                val unixPerm = when {
                    file.canRead() && file.canWrite() && file.canExecute() -> if (isDir) "rwxr-xr-x" else "rwxrwxrwx"
                    file.canRead() && file.canWrite() -> "rw-rw-rw-"
                    file.canRead() && file.canExecute() -> if (isDir) "rwxr-xr-x" else "r-xr-xr-x"
                    file.canRead() -> "r--r--r--"
                    else -> if (isDir) "rwxr-xr-x" else "rw-r--r--"
                }
                val resolvedVolId = StoragePathsAndSafHelper.resolveVolumeId(fullPath, primaryRoot)

                FileItem(
                    id = fullPath,
                    name = name,
                    path = fullPath,
                    parentPath = dirPath,
                    parentDisplayName = parentLabel,
                    isDirectory = isDir,
                    sizeBytes = sizeBytes,
                    lastModifiedMs = mtime,
                    mimeType = FileCategoryClassifier.mimeTypeForName(name, isDir),
                    category = FileCategoryClassifier.classify(name, isDirectory = isDir),
                    childCount = null,
                    isHidden = name.startsWith("."),
                    unixPermissions = unixPerm,
                    ownerGroup = "root:root",
                    volumeId = resolvedVolId
                )
            }
        }.getOrNull()
    }

    private fun parseStatLines(lines: List<String>, parentDir: String): List<FileItem> {
        val parentLabel = if (parentDir == "/") "/" else File(parentDir).name.ifEmpty { "/" }
        val primaryRoot = StoragePathsAndSafHelper.primaryRootPath()
        val dirSymlinks = HashSet<String>()
        val statRows = ArrayList<List<String>>(lines.size)

        for (line in lines) {
            if (line.isBlank()) continue
            if (line.startsWith("__DIR_SYM__\t")) {
                val symName = line.removePrefix("__DIR_SYM__\t").trim()
                if (symName.isNotEmpty()) {
                    dirSymlinks.add(symName)
                }
                continue
            }
            val cols = line.split('\t', limit = 6)
            if (cols.size >= 6) {
                statRows.add(cols)
            }
        }

        val results = ArrayList<FileItem>(statRows.size)
        for (cols in statRows) {
            val ftype = cols[0].trim()
            val rawPerm = cols[1].trim()
            val rawOwner = cols[2].trim()
            val ownerGroup = if (rawOwner == "0:0") "root:root" else rawOwner.ifEmpty { "root:root" }
            val sizeBytes = cols[3].trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val mtimeSec = cols[4].trim().toLongOrNull() ?: 0L
            val name = cols[5].trim()

            if (name.isEmpty() || name == "." || name == "..") continue

            val fullPath = if (parentDir == "/") "/$name" else "$parentDir/$name"
            val isDir = ftype == "directory" || rawPerm.startsWith('d') || dirSymlinks.contains(name) || (ftype == "symbolic link" && File(fullPath).isDirectory)
            val unixPerm = normalizePermissionString(rawPerm, isDir)
            val resolvedVolId = StoragePathsAndSafHelper.resolveVolumeId(fullPath, primaryRoot)

            results.add(
                FileItem(
                    id = fullPath,
                    name = name,
                    path = fullPath,
                    parentPath = parentDir,
                    parentDisplayName = parentLabel,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else sizeBytes,
                    lastModifiedMs = (mtimeSec * 1000L).coerceAtLeast(0L),
                    mimeType = FileCategoryClassifier.mimeTypeForName(name, isDir),
                    category = FileCategoryClassifier.classify(name, isDirectory = isDir),
                    childCount = null,
                    isHidden = name.startsWith("."),
                    unixPermissions = unixPerm,
                    ownerGroup = ownerGroup,
                    volumeId = resolvedVolId
                )
            )
        }
        return results
    }

    private fun parseLsLaFallback(lines: List<String>, parentDir: String): List<FileItem> {
        val parentLabel = if (parentDir == "/") "/" else File(parentDir).name.ifEmpty { "/" }
        val primaryRoot = StoragePathsAndSafHelper.primaryRootPath()
        val results = ArrayList<FileItem>()
        val dirNames = HashSet<String>()
        val wsRegex = Regex("\\s+")
        val lsRegex = Regex("""^(\S+)\s+(\d+)\s+(\S+)\s+(\S+)\s+(\d+)\s+(?:[A-Za-z]{3}\s+\d+\s+[\d:]+|\d{4}-\d{2}-\d{2}\s+[\d:]+|\d{4}-\d{2}-\d{2})\s+(.+)$""")

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("total ")) continue
            if (line.startsWith("__DIR__\t")) {
                val dName = line.removePrefix("__DIR__\t").trim()
                if (dName.isNotEmpty()) {
                    dirNames.add(dName)
                }
                continue
            }

            val match = lsRegex.matchEntire(line)
            val modeStr: String
            val owner: String
            val group: String
            val sizeBytes: Long
            val cleanName: String

            if (match != null) {
                modeStr = match.groupValues[1]
                owner = match.groupValues[3]
                group = match.groupValues[4]
                sizeBytes = match.groupValues[5].toLongOrNull() ?: 0L
                cleanName = match.groupValues[6].substringBefore(" -> ").trim()
            } else {
                val tokens = line.split(wsRegex)
                if (tokens.size < 7) continue
                modeStr = tokens[0]
                owner = tokens[2]
                group = tokens[3]
                sizeBytes = tokens[4].toLongOrNull() ?: 0L
                val timeIdx = tokens.indexOfFirst { it.matches(Regex("""\d{1,2}:\d{2}|\d{4}""")) }
                cleanName = if (timeIdx in 0 until tokens.size - 1) {
                    tokens.drop(timeIdx + 1).joinToString(" ").substringBefore(" -> ").trim()
                } else {
                    tokens.last().substringBefore(" -> ").trim()
                }
            }

            if (cleanName.isEmpty() || cleanName == "." || cleanName == "..") continue

            val fullPath = if (parentDir == "/") "/$cleanName" else "$parentDir/$cleanName"
            val isDir = modeStr.startsWith('d') || dirNames.contains(cleanName) || (modeStr.startsWith('l') && File(fullPath).isDirectory)
            val unixPerm = normalizePermissionString(modeStr, isDir)
            val resolvedVolId = StoragePathsAndSafHelper.resolveVolumeId(fullPath, primaryRoot)

            results.add(
                FileItem(
                    id = fullPath,
                    name = cleanName,
                    path = fullPath,
                    parentPath = parentDir,
                    parentDisplayName = parentLabel,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else sizeBytes,
                    lastModifiedMs = 0L,
                    mimeType = FileCategoryClassifier.mimeTypeForName(cleanName, isDir),
                    category = FileCategoryClassifier.classify(cleanName, isDirectory = isDir),
                    childCount = null,
                    isHidden = cleanName.startsWith("."),
                    unixPermissions = unixPerm,
                    ownerGroup = "$owner:$group",
                    volumeId = resolvedVolId
                )
            )
        }
        return results
    }

    private suspend fun createRootEntry(
        parentPath: String,
        name: String,
        isDirectory: Boolean
    ): AppResult<Unit> = withContext(dispatchers.io) {
        if (!ensureActiveRootShell()) {
            return@withContext AppResult.Error("Root access is not available.")
        }

        val normalizedParent = canonicalizeRootPath(parentPath)
        val trimmedName = name.trim()
        if (trimmedName.isEmpty() ||
            trimmedName == "." ||
            trimmedName == ".." ||
            trimmedName.contains('/') ||
            trimmedName.contains('\u0000')
        ) {
            return@withContext AppResult.Error("Enter a valid file or folder name.")
        }

        val destPath = if (normalizedParent == "/") "/$trimmedName" else "$normalizedParent/$trimmedName"
        if (requiresSystemRwMount(destPath) && !_isSystemMountedRw.value) {
            val liveRw = checkMountState(destPath)
            if (!liveRw) {
                return@withContext AppResult.Error("Mount system read-write first.")
            }
        }

        val quotedDest = shellQuote(destPath)
        val existsCheck = Shell.cmd("[ -e $quotedDest ] || [ -L $quotedDest ]").exec()
        if (existsCheck.isSuccess) {
            return@withContext AppResult.Error("That name is already used in this directory.")
        }

        val cmd = if (isDirectory) "mkdir -p $quotedDest" else "touch $quotedDest"
        val res = Shell.cmd(cmd).exec()
        if (!res.isSuccess) {
            val err = (res.err + res.out).joinToString(" ").trim()
            return@withContext AppResult.Error(
                err.ifEmpty { "Failed to create $trimmedName." }
            )
        }
        AppResult.Success(Unit)
    }

    override suspend fun createRootDirectory(parentPath: String, name: String): AppResult<Unit> =
        createRootEntry(parentPath = parentPath, name = name, isDirectory = true)

    override suspend fun createRootFile(parentPath: String, name: String): AppResult<Unit> =
        createRootEntry(parentPath = parentPath, name = name, isDirectory = false)

    override suspend fun renameRootPath(path: String, newName: String): AppResult<Unit> =
        withContext(dispatchers.io) {
            if (!ensureActiveRootShell()) {
                return@withContext AppResult.Error("Root access is not available.")
            }

            val normalizedSrc = normalizePath(path)
            if (normalizedSrc in PROTECTED_MOUNT_PATHS) {
                return@withContext AppResult.Error("Cannot rename critical system mountpoint: $normalizedSrc")
            }

            val trimmedName = newName.trim()
            if (trimmedName.isEmpty() ||
                trimmedName == "." ||
                trimmedName == ".." ||
                trimmedName.contains('/') ||
                trimmedName.contains('\u0000')
            ) {
                return@withContext AppResult.Error("Enter a valid file or folder name.")
            }

            if (requiresSystemRwMount(normalizedSrc) && !_isSystemMountedRw.value) {
                val liveRw = checkMountState(normalizedSrc)
                if (!liveRw || !_isSystemMountedRw.value) {
                    return@withContext AppResult.Error("Mount system read-write in Settings first")
                }
            }

            val parent = File(normalizedSrc).parent ?: "/"
            val destPath = if (parent == "/") "/$trimmedName" else "$parent/$trimmedName"
            if (destPath == normalizedSrc) {
                return@withContext AppResult.Success(Unit)
            }

            val quotedSrc = shellQuote(normalizedSrc)
            val quotedDest = shellQuote(destPath)

            val existsCheck = Shell.cmd("[ -e $quotedDest ] || [ -L $quotedDest ]").exec()
            if (existsCheck.isSuccess) {
                return@withContext AppResult.Error("That name is already used in this directory.")
            }

            val mvRes = Shell.cmd("mv $quotedSrc $quotedDest").exec()
            if (!mvRes.isSuccess) {
                val err = (mvRes.err + mvRes.out).joinToString(" ").trim()
                return@withContext AppResult.Error(
                    err.ifEmpty { "Failed to rename ${File(normalizedSrc).name}." }
                )
            }

            AppResult.Success(Unit)
        }

    override suspend fun deleteRootPath(path: String): AppResult<Unit> =
        withContext(dispatchers.io) {
            if (!ensureActiveRootShell()) {
                return@withContext AppResult.Error("Root access is not available.")
            }

            val normalizedTarget = normalizePath(path)
            if (normalizedTarget.isBlank() || normalizedTarget in PROTECTED_MOUNT_PATHS) {
                return@withContext AppResult.Error("Refusing to delete critical system mountpoint: $normalizedTarget")
            }

            if (requiresSystemRwMount(normalizedTarget) && !_isSystemMountedRw.value) {
                val liveRw = checkMountState(normalizedTarget)
                if (!liveRw || !_isSystemMountedRw.value) {
                    return@withContext AppResult.Error("Mount system read-write in Settings first")
                }
            }

            val quotedTarget = shellQuote(normalizedTarget)
            val rmRes = Shell.cmd("rm -rf $quotedTarget").exec()
            if (!rmRes.isSuccess) {
                val err = (rmRes.err + rmRes.out).joinToString(" ").trim()
                return@withContext AppResult.Error(
                    err.ifEmpty { "Failed to delete ${File(normalizedTarget).name}." }
                )
            }

            AppResult.Success(Unit)
        }

    override suspend fun copyOrMoveRootPaths(
        sourcePaths: List<String>,
        destinationDirPath: String,
        isMove: Boolean
    ): AppResult<Int> = withContext(dispatchers.io) {
        if (!ensureActiveRootShell()) {
            return@withContext AppResult.Error("Root access is not available.")
        }
        if (sourcePaths.isEmpty()) {
            return@withContext AppResult.Success(0)
        }

        val normalizedDestDir = normalizePath(destinationDirPath)
        val quotedDestDir = shellQuote(normalizedDestDir)
        if (!Shell.cmd("[ -d $quotedDestDir ]").exec().isSuccess) {
            return@withContext AppResult.Error("Destination is not a directory: $normalizedDestDir")
        }

        if (requiresSystemRwMount(normalizedDestDir) && !_isSystemMountedRw.value) {
            val liveRw = checkMountState(normalizedDestDir)
            if (!liveRw || !_isSystemMountedRw.value) {
                return@withContext AppResult.Error("Mount system read-write in Settings first")
            }
        }

        var successCount = 0
        var lastError: String? = null

        for (rawSrc in sourcePaths) {
            val normalizedSrc = normalizePath(rawSrc)
            if (isMove && normalizedSrc in PROTECTED_MOUNT_PATHS) {
                lastError = "Cannot move critical system mountpoint: $normalizedSrc"
                continue
            }
            if (isMove && requiresSystemRwMount(normalizedSrc) && !_isSystemMountedRw.value) {
                val liveRw = checkMountState(normalizedSrc)
                if (!liveRw || !_isSystemMountedRw.value) {
                    lastError = "Mount system read-write in Settings first"
                    continue
                }
            }
            if (normalizedDestDir == normalizedSrc ||
                (normalizedSrc != "/" && normalizedDestDir.startsWith("$normalizedSrc/"))
            ) {
                lastError = "Cannot ${if (isMove) "move" else "copy"} a folder into itself."
                continue
            }

            val srcFile = File(normalizedSrc)
            val baseName = srcFile.name.ifEmpty { "item" }
            val srcParent = normalizePath(srcFile.parent ?: "/")
            if (isMove && srcParent == normalizedDestDir) {
                successCount++
                continue
            }

            val targetPath = resolveUniqueRootTargetPath(normalizedDestDir, baseName)
            val quotedSrc = shellQuote(normalizedSrc)
            val quotedTarget = shellQuote(targetPath)
            val cmd = if (isMove) "mv $quotedSrc $quotedTarget" else "cp -a $quotedSrc $quotedTarget"
            val res = Shell.cmd(cmd).exec()
            if (res.isSuccess) {
                successCount++
            } else {
                val err = (res.err + res.out).joinToString(" ").trim()
                lastError = err.ifEmpty { "Failed to ${if (isMove) "move" else "copy"} $baseName." }
            }
        }

        if (successCount > 0) {
            AppResult.Success(successCount)
        } else {
            AppResult.Error(lastError ?: "Operation failed.")
        }
    }

    private fun resolveUniqueRootTargetPath(destDir: String, originalName: String): String {
        val baseDir = if (destDir == "/") "" else destDir
        val dotIdx = originalName.lastIndexOf('.')
        val stem = if (dotIdx > 0) originalName.substring(0, dotIdx) else originalName
        val ext = if (dotIdx > 0) originalName.substring(dotIdx) else ""
        var candidate = "$baseDir/$originalName"
        var index = 1
        while (Shell.cmd("[ -e ${shellQuote(candidate)} ] || [ -L ${shellQuote(candidate)} ]").exec().isSuccess) {
            candidate = "$baseDir/$stem ($index)$ext"
            index++
        }
        return candidate
    }

    override suspend fun getRootStatDetails(path: String): AppResult<FileDetails> =
        withContext(dispatchers.io) {
            if (!ensureActiveRootShell()) {
                return@withContext AppResult.Error("Root access is not available.")
            }

            val normalizedPath = normalizePath(path)
            val quotedPath = shellQuote(normalizedPath)

            val statScript = buildString {
                append("p=$quotedPath; ")
                append("if [ ! -e \"\$p\" ] && [ ! -L \"\$p\" ]; then echo '__MISSING__'; exit 1; fi; ")
                append("perm=\$(stat -c '%A' \"\$p\" 2>/dev/null); ")
                append("owner=\$(stat -c '%u:%g' \"\$p\" 2>/dev/null || stat -c '%U:%G' \"\$p\" 2>/dev/null); ")
                append("size=\$(stat -L -c '%s' \"\$p\" 2>/dev/null || stat -c '%s' \"\$p\" 2>/dev/null); ")
                append("atime=\$(stat -L -c '%X' \"\$p\" 2>/dev/null || stat -c '%X' \"\$p\" 2>/dev/null); ")
                append("mtime=\$(stat -L -c '%Y' \"\$p\" 2>/dev/null || stat -c '%Y' \"\$p\" 2>/dev/null); ")
                append("ctime=\$(stat -L -c '%Z' \"\$p\" 2>/dev/null || stat -c '%Z' \"\$p\" 2>/dev/null); ")
                append("if [ -d \"\$p\" ]; then ")
                append("  isdir=1; ")
                append("  direct_cnt=\$(ls -1A \"\$p\" 2>/dev/null | wc -l); ")
                append("  rec_cnt=\$(find \"\$p\" -mindepth 1 2>/dev/null | wc -l); ")
                append("  rec_kb=\$(du -sk \"\$p\" 2>/dev/null | cut -f1); ")
                append("else ")
                append("  isdir=0; direct_cnt=-1; rec_cnt=-1; rec_kb=-1; ")
                append("fi; ")
                append("printf '%s\\t%s\\t%s\\t%s\\t%s\\t%s\\t%s\\t%s\\t%s\\t%s\\n' ")
                append("\"\$isdir\" \"\$perm\" \"\$owner\" \"\$size\" \"\$atime\" \"\$mtime\" \"\$ctime\" \"\$direct_cnt\" \"\$rec_cnt\" \"\$rec_kb\"")
            }

            val res = Shell.cmd(statScript).exec()
            val firstLine = res.out.firstOrNull()?.trim().orEmpty()
            if (firstLine == "__MISSING__" || firstLine.isEmpty()) {
                return@withContext AppResult.Error("Path not found: $normalizedPath")
            }

            val parts = firstLine.split('\t')
            if (parts.size < 10) {
                return@withContext AppResult.Error("Failed to read stat properties for $normalizedPath")
            }

            val isDir = parts[0] == "1"
            val unixPerm = normalizePermissionString(parts[1], isDir)
            val rawOwner = parts[2].trim()
            val ownerGroup = if (rawOwner == "0:0") "root:root" else rawOwner.ifBlank { "root:root" }
            val sizeBytes = parts[3].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val atimeMs = parts[4].toLongOrNull()?.takeIf { it > 0L }?.times(1000L)
            val mtimeMs = parts[5].toLongOrNull()?.takeIf { it > 0L }?.times(1000L) ?: 0L
            val ctimeMs = parts[6].toLongOrNull()?.takeIf { it > 0L }?.times(1000L)
            val directCnt = parts[7].trim().toIntOrNull()?.takeIf { it >= 0 }
            val recCnt = parts[8].trim().toIntOrNull()?.takeIf { it >= 0 }
            val recFolderBytes = parts[9].trim().toLongOrNull()?.takeIf { it >= 0L }?.times(1024L)

            val name = if (normalizedPath == "/") "/" else normalizedPath.substringAfterLast('/')
            val parentPath = if (normalizedPath == "/") "" else (File(normalizedPath).parent ?: "/")
            val parentDisplay = when {
                normalizedPath == "/" -> "/"
                parentPath == "/" -> "/"
                else -> File(parentPath).name.ifEmpty { "/" }
            }

            val item = FileItem(
                id = normalizedPath,
                name = name,
                path = normalizedPath,
                parentPath = parentPath,
                parentDisplayName = parentDisplay,
                isDirectory = isDir,
                sizeBytes = if (isDir) 0L else sizeBytes,
                lastModifiedMs = mtimeMs,
                mimeType = FileCategoryClassifier.mimeTypeForName(name, isDir),
                category = FileCategoryClassifier.classify(name, isDirectory = isDir),
                childCount = if (isDir) directCnt else null,
                isHidden = name.startsWith(".") && name != "/",
                unixPermissions = unixPerm,
                ownerGroup = ownerGroup,
                volumeId = StoragePathsAndSafHelper.resolveVolumeId(normalizedPath)
            )

            AppResult.Success(
                FileDetails(
                    item = item,
                    createdMs = ctimeMs,
                    accessedMs = atimeMs,
                    permissions = unixPerm,
                    owner = ownerGroup,
                    recursiveItemCount = if (isDir) recCnt else null,
                    recursiveFolderSize = if (isDir) recFolderBytes else null
                )
            )
        }

    private fun ensureActiveRootShell(): Boolean {
        val cached = Shell.getCachedShell()
        if (cached != null && cached.isRoot) {
            _isRootAvailable.value = true
            if (remoteFS == null) {
                bindRootService()
            }
            return true
        }
        val shell = runCatching {
            if (cached != null && !cached.isRoot) {
                runCatching { cached.close() }
            }
            Shell.getShell()
        }.getOrNull()
        val ok = shell != null && shell.isRoot
        _isRootAvailable.value = ok
        if (ok && remoteFS == null) {
            bindRootService()
        }
        return ok
    }

    private fun requiresSystemRwMount(normalizedPath: String): Boolean {
        val parent = File(normalizedPath).parent ?: "/"
        if (normalizedPath == "/" || parent == "/") return true
        return SYSTEM_PROTECTED_PREFIXES.any { prefix ->
            normalizedPath == prefix || normalizedPath.startsWith("$prefix/")
        }
    }

    private fun normalizePermissionString(rawPerm: String, isDir: Boolean): String {
        val trimmed = rawPerm.trim()
        return when {
            trimmed.length >= 10 -> trimmed.substring(1, 10)
            trimmed.length == 9 -> trimmed
            else -> if (isDir) "rwxr-xr-x" else "rw-r--r--"
        }
    }

    private fun normalizePath(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "/") return "/"
        val collapsed = trimmed.replace(Regex("/+"), "/").trimEnd('/')
        return if (collapsed.isEmpty()) "/" else if (collapsed.startsWith('/')) collapsed else "/$collapsed"
    }

    private fun resolveRootExtendedFile(path: String): ExtendedFile? {
        if (!ensureActiveRootShell()) return null
        val fs = remoteFS ?: return null
        val primary = canonicalizeRootPath(path)
        val primaryFile = fs.getFile(primary)
        if (primaryFile.exists() && primaryFile.isFile) return primaryFile
        if (primary.startsWith("/storage/emulated/0/")) {
            val mediaPath = "/data/media/0/" + primary.removePrefix("/storage/emulated/0/")
            val mediaFile = fs.getFile(mediaPath)
            if (mediaFile.exists() && mediaFile.isFile) return mediaFile
        }
        return null
    }

    override fun openRootInputStream(path: String): InputStream? {
        return runCatching {
            resolveRootExtendedFile(path)?.newInputStream()
        }.getOrNull()
    }

    override fun openRootChannel(path: String): SeekableByteChannel? {
        return runCatching {
            val file = resolveRootExtendedFile(path) ?: return@runCatching null
            remoteFS?.openChannel(file, FileSystemManager.MODE_READ_ONLY)
        }.getOrNull()
    }

    private fun canonicalizeRootPath(raw: String): String {
        val norm = normalizePath(raw)
        if (norm == "/data/data" || norm.startsWith("/data/data/")) {
            return "/data/user/0" + norm.removePrefix("/data/data")
        }
        return norm
    }

    private fun shellQuote(raw: String): String {
        require(!raw.contains('\u0000')) { "Path contains invalid NUL byte" }
        return "'" + raw.replace("'", "'\\''") + "'"
    }

    companion object {
        private val SYSTEM_PROTECTED_PREFIXES = listOf(
            "/system",
            "/system_ext",
            "/vendor",
            "/product",
            "/odm",
            "/oem",
            "/apex",
            "/etc",
            "/bin",
            "/lib",
            "/lib64"
        )

        private val PROTECTED_MOUNT_PATHS = setOf(
            "/",
            "/system",
            "/system_ext",
            "/vendor",
            "/product",
            "/odm",
            "/oem",
            "/data",
            "/proc",
            "/sys",
            "/dev",
            "/apex",
            "/acct",
            "/config",
            "/mnt",
            "/storage",
            "/sdcard",
            "/efs",
            "/persist",
            "/firmware",
            "/metadata"
        )
    }
}
