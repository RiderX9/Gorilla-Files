package com.example.files.data.cleaner

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import androidx.core.content.pm.PackageInfoCompat
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.FileFormatters
import com.example.files.data.db.StorageCacheDao
import com.example.files.domain.model.CleanerCandidate
import com.example.files.domain.model.CleanerCategory
import com.example.files.domain.model.CleanerScanState
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.CleanerRepository
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.TrashRepository
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CleanerRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trashRepository: Lazy<TrashRepository>,
    private val storageRepository: Lazy<StorageRepository>,
    private val storageCacheDao: StorageCacheDao,
    private val dispatchers: DispatcherProvider
) : CleanerRepository {

    private val scanMutex = Mutex()
    private val _scanState = MutableStateFlow(CleanerScanState())
    override val scanState: StateFlow<CleanerScanState> = _scanState.asStateFlow()

    override suspend fun runScan() {
        withContext(dispatchers.io) {
            scanMutex.withLock {
                val previousCompleted = _scanState.value.hasCompletedScan
                val previousCandidates = _scanState.value.candidates
                _scanState.value = CleanerScanState(
                    isScanning = true,
                    progressFraction = 0.02f,
                    stageLabel = "Scanning storage…",
                    candidates = previousCandidates,
                    hasCompletedScan = previousCompleted
                )

                val nowMs = System.currentTimeMillis()
                val crawledFiles = crawlUserStorageFiles()

                _scanState.value = _scanState.value.copy(
                    progressFraction = 0.25f,
                    stageLabel = "Detecting duplicate files…"
                )

                // Stage 1: Duplicates (size -> 8 KB partial SHA-256 -> full SHA-256)
                val duplicateCandidates = findDuplicates(crawledFiles) { dupFraction ->
                    _scanState.value = _scanState.value.copy(
                        progressFraction = 0.25f + (dupFraction * 0.40f),
                        stageLabel = "Detecting duplicate files…"
                    )
                }
                val duplicatePaths = duplicateCandidates.mapTo(HashSet()) { it.file.path }

                // Stage 2: Large files (>= 100 MB, non-duplicate)
                _scanState.value = _scanState.value.copy(
                    progressFraction = 0.68f,
                    stageLabel = "Finding large files…"
                )
                val largeCandidates = findLargeFiles(crawledFiles, duplicatePaths)
                val largePaths = largeCandidates.mapTo(HashSet()) { it.file.path }

                // Stage 3: Junk & temporary files
                _scanState.value = _scanState.value.copy(
                    progressFraction = 0.80f,
                    stageLabel = "Checking junk & temporary files…"
                )
                val junkCandidates = findJunkFiles(
                    files = crawledFiles,
                    excludedPaths = duplicatePaths + largePaths
                )
                val junkPaths = junkCandidates.mapTo(HashSet()) { it.file.path }

                // Stage 4: Old downloads (30+ days)
                _scanState.value = _scanState.value.copy(
                    progressFraction = 0.92f,
                    stageLabel = "Checking old downloads…"
                )
                val oldDownloadCandidates = findOldDownloads(
                    files = crawledFiles,
                    excludedPaths = duplicatePaths + largePaths + junkPaths,
                    nowMs = nowMs
                )

                val allCandidates = buildList(
                    duplicateCandidates.size +
                        largeCandidates.size +
                        junkCandidates.size +
                        oldDownloadCandidates.size
                ) {
                    addAll(duplicateCandidates)
                    addAll(largeCandidates)
                    addAll(junkCandidates)
                    addAll(oldDownloadCandidates)
                }

                syncCleanableStorageMetrics(allCandidates)

                _scanState.value = CleanerScanState(
                    isScanning = false,
                    progressFraction = 1f,
                    stageLabel = "",
                    candidates = allCandidates,
                    hasCompletedScan = true
                )
            }
        }
    }

    override suspend fun cleanSelected(
        items: List<FileItem>,
        moveToTrash: Boolean
    ): AppResult<Long> = withContext(dispatchers.io) {
        if (items.isEmpty()) return@withContext AppResult.Success(0L)

        val uniqueItems = items.distinctBy { it.path }
        val sizeByPath = uniqueItems.associate { item ->
            val diskLen = runCatching {
                File(item.path).takeIf { it.exists() }?.length()
            }.getOrNull()
            item.path to (diskLen?.coerceAtLeast(item.sizeBytes) ?: item.sizeBytes).coerceAtLeast(0L)
        }

        val cleanedPaths = LinkedHashSet<String>()

        if (moveToTrash) {
            when (val trashResult = trashRepository.get().moveToTrash(uniqueItems)) {
                is AppResult.Success -> {
                    for (item in uniqueItems) {
                        if (!File(item.path).exists()) {
                            cleanedPaths.add(item.path)
                        }
                    }
                    if (cleanedPaths.isEmpty() && trashResult.data.isNotEmpty()) {
                        uniqueItems.forEach { cleanedPaths.add(it.path) }
                    }
                }
                is AppResult.Error -> {
                    for (item in uniqueItems) {
                        if (!File(item.path).exists()) {
                            cleanedPaths.add(item.path)
                        }
                    }
                    if (cleanedPaths.isEmpty()) {
                        return@withContext AppResult.Error(trashResult.message, trashResult.cause)
                    }
                }
            }
        } else {
            for (item in uniqueItems) {
                currentCoroutineContext().ensureActive()
                val f = File(item.path)
                val deleted = runCatching {
                    if (f.exists()) f.deleteRecursively() else true
                }.getOrDefault(false)

                if (!deleted && !item.uriString.isNullOrBlank()) {
                    val rows = runCatching {
                        context.contentResolver.delete(Uri.parse(item.uriString), null, null)
                    }.getOrDefault(0)
                    if (rows > 0) {
                        cleanedPaths.add(item.path)
                    }
                } else if (deleted || !f.exists()) {
                    cleanedPaths.add(item.path)
                }
            }

            if (cleanedPaths.isEmpty()) {
                return@withContext AppResult.Error("Unable to delete the selected files.")
            }

            val affectedParents = uniqueItems
                .filter { it.path in cleanedPaths }
                .map { it.parentPath }
                .filter { it.isNotBlank() }
                .distinct()
            if (affectedParents.isNotEmpty()) {
                runCatching {
                    storageRepository.get().notifyPathsChanged(*affectedParents.toTypedArray())
                }
            }
        }

        val freedBytes = cleanedPaths.sumOf { sizeByPath[it] ?: 0L }

        val updatedCandidates = pruneCleanedCandidates(
            existing = _scanState.value.candidates,
            cleanedPaths = cleanedPaths
        )
        _scanState.value = _scanState.value.copy(candidates = updatedCandidates)

        syncCleanableStorageMetrics(updatedCandidates)

        AppResult.Success(freedBytes)
    }

    private fun pruneCleanedCandidates(
        existing: List<CleanerCandidate>,
        cleanedPaths: Set<String>
    ): List<CleanerCandidate> {
        val remaining = existing.filterNot { it.file.path in cleanedPaths }

        // Group remaining duplicates by groupKey: if only 1 copy remains in a group, it is no longer a duplicate.
        // If 2+ copies remain and the user deleted the original, promote the oldest remaining copy to original.
        val nonDuplicates = remaining.filter { it.category != CleanerCategory.DUPLICATES }
        val duplicateGroups = remaining
            .filter { it.category == CleanerCategory.DUPLICATES }
            .groupBy { it.groupKey }

        val normalizedDuplicates = ArrayList<CleanerCandidate>()
        for ((_, group) in duplicateGroups) {
            if (group.size < 2) continue
            val hasOriginal = group.any { it.isOriginalInGroup }
            if (hasOriginal) {
                normalizedDuplicates.addAll(group)
            } else {
                val sorted = group.sortedWith(
                    compareBy<CleanerCandidate> { it.file.lastModifiedMs }
                        .thenBy { it.file.path }
                )
                val newOriginal = sorted.first()
                normalizedDuplicates.add(
                    newOriginal.copy(
                        isOriginalInGroup = true,
                        defaultSelected = false,
                        groupSubtitle = "Original · ${newOriginal.file.parentDisplayName}"
                    )
                )
                for (i in 1 until sorted.size) {
                    normalizedDuplicates.add(sorted[i])
                }
            }
        }

        return buildList(normalizedDuplicates.size + nonDuplicates.size) {
            addAll(normalizedDuplicates)
            addAll(nonDuplicates)
        }
    }

    private suspend fun syncCleanableStorageMetrics(candidates: List<CleanerCandidate>) {
        runCatching { storageRepository.get().refreshStorageBreakdown() }
        runCatching {
            val existingCache = storageCacheDao.observe().firstOrNull()
            if (existingCache != null) {
                val actionable = candidates.filterNot { it.isOriginalInGroup }
                val cleanableCount = actionable.size
                val cleanableBytes = actionable.sumOf { it.file.sizeBytes }
                storageCacheDao.save(
                    existingCache.copy(
                        cleanableCount = cleanableCount,
                        cleanableBytes = cleanableBytes,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    private data class ScannedFileEntry(
        val file: File,
        val item: FileItem,
        val rootPath: String,
        val relativePath: String
    )

    private suspend fun crawlUserStorageFiles(): List<ScannedFileEntry> {
        val roots = collectStorageVolumes()
        val entries = ArrayList<ScannedFileEntry>(1024)
        var visitedDirs = 0

        for ((volumeId, rootDir) in roots) {
            if (!rootDir.exists() || !rootDir.canRead()) continue
            val rootPath = rootDir.absolutePath
            val stack = ArrayDeque<File>()
            stack.add(rootDir)

            while (stack.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val dir = stack.removeLast()
                visitedDirs++
                if (visitedDirs % 40 == 0) {
                    val crawlProgress = (0.02f + (visitedDirs.coerceAtMost(800) / 800f) * 0.22f)
                    _scanState.value = _scanState.value.copy(progressFraction = crawlProgress)
                }

                val children = dir.listFiles() ?: continue
                for (child in children) {
                    val name = child.name
                    if (name == ".files_trash" || name.startsWith(".files_trash")) continue

                    val absPath = child.absolutePath
                    val relPath = absPath.removePrefix(rootPath).trimStart('/')
                    if (isSkippedAndroidPath(relPath)) continue
                    if (runCatching { Files.isSymbolicLink(child.toPath()) }.getOrDefault(false)) continue

                    if (child.isDirectory) {
                        stack.add(child)
                    } else if (child.isFile) {
                        val sizeBytes = child.length()
                        val lastMod = child.lastModified()
                        val parentPath = child.parent ?: rootPath
                        val parentDisplay = if (parentPath == rootPath) {
                            "Internal storage"
                        } else {
                            child.parentFile?.name?.ifEmpty { "Internal storage" } ?: "Internal storage"
                        }
                        val mime = FileCategoryClassifier.mimeTypeForName(name, isDirectory = false)
                        val category = FileCategoryClassifier.classify(name, mime, isDirectory = false)
                        val isHidden = relPath.split('/').any { it.startsWith(".") }

                        val fileItem = FileItem(
                            id = absPath,
                            name = name,
                            path = absPath,
                            parentPath = parentPath,
                            parentDisplayName = parentDisplay,
                            isDirectory = false,
                            sizeBytes = sizeBytes,
                            lastModifiedMs = lastMod,
                            mimeType = mime,
                            category = category,
                            isHidden = isHidden,
                            volumeId = volumeId
                        )
                        entries.add(
                            ScannedFileEntry(
                                file = child,
                                item = fileItem,
                                rootPath = rootPath,
                                relativePath = relPath
                            )
                        )
                    }
                }
            }
        }
        return entries
    }

    private suspend fun findDuplicates(
        files: List<ScannedFileEntry>,
        onProgress: (Float) -> Unit
    ): List<CleanerCandidate> {
        // Step 1: Group files >= 1 KB by exact byte length
        val sizeGroups = files
            .filter { it.item.sizeBytes >= MIN_DUPLICATE_SIZE_BYTES }
            .groupBy { it.item.sizeBytes }
            .values
            .filter { it.size > 1 }

        val confirmedGroups = ArrayList<Pair<String, List<ScannedFileEntry>>>()
        if (sizeGroups.isNotEmpty()) {
            // Step 2: Compute 8 KB partial SHA-256 (first 4 KB + last 4 KB) for size collisions
            val partialCandidatesCount = sizeGroups.sumOf { it.size }.coerceAtLeast(1)
            var partialProcessed = 0
            val partialMatchedGroups = ArrayList<List<ScannedFileEntry>>()

            for (sameSizeGroup in sizeGroups) {
                currentCoroutineContext().ensureActive()
                val byPartialHash = LinkedHashMap<String, MutableList<ScannedFileEntry>>()
                for (entry in sameSizeGroup) {
                    currentCoroutineContext().ensureActive()
                    val pHash = computePartial8KbSha256(entry.file)
                    if (pHash != null) {
                        byPartialHash.getOrPut(pHash) { ArrayList(2) }.add(entry)
                    }
                    partialProcessed++
                    if (partialProcessed % 20 == 0) {
                        onProgress((partialProcessed.toFloat() / partialCandidatesCount.toFloat()) * 0.5f)
                    }
                }
                for (subGroup in byPartialHash.values) {
                    if (subGroup.size > 1) {
                        partialMatchedGroups.add(subGroup)
                    }
                }
            }

            if (partialMatchedGroups.isNotEmpty()) {
                // Step 3: Compute full SHA-256 for remaining partial-hash collisions
                val fullCandidatesCount = partialMatchedGroups.sumOf { it.size }.coerceAtLeast(1)
                var fullProcessed = 0

                for (partialGroup in partialMatchedGroups) {
                    currentCoroutineContext().ensureActive()
                    val byFullHash = LinkedHashMap<String, MutableList<ScannedFileEntry>>()
                    for (entry in partialGroup) {
                        val fullHash = computeFullSha256(entry.file)
                        if (fullHash != null) {
                            byFullHash.getOrPut(fullHash) { ArrayList(2) }.add(entry)
                        }
                        fullProcessed++
                        onProgress(0.5f + (fullProcessed.toFloat() / fullCandidatesCount.toFloat()) * 0.5f)
                    }
                    for ((sha256, confirmed) in byFullHash) {
                        if (confirmed.size > 1) {
                            confirmedGroups.add(sha256 to confirmed)
                        }
                    }
                }
            }
        }

        // Sort duplicate groups by reclaimable bytes descending for maximum impact first
        confirmedGroups.sortByDescending { (_, group) ->
            group.first().item.sizeBytes * (group.size - 1)
        }

        val candidates = ArrayList<CleanerCandidate>()
        val matchedPaths = HashSet<String>()
        for ((sha256, group) in confirmedGroups) {
            // Oldest lastModifiedMs first = original; never select index 0 by default!
            val ordered = group.sortedWith(
                compareBy<ScannedFileEntry> { it.item.lastModifiedMs }
                    .thenBy { it.item.path }
            )
            val originalName = ordered.first().item.name
            val groupKey = "dup:$sha256"

            ordered.forEachIndexed { index, entry ->
                matchedPaths.add(entry.item.path)
                val isOriginal = index == 0
                val subtitle = if (isOriginal) {
                    "Original (kept) · ${entry.item.parentDisplayName} · ${FileFormatters.formatBytes(entry.item.sizeBytes)}"
                } else {
                    "Duplicate of $originalName · ${entry.item.parentDisplayName} · ${FileFormatters.formatBytes(entry.item.sizeBytes)}"
                }
                candidates.add(
                    CleanerCandidate(
                        file = entry.item,
                        category = CleanerCategory.DUPLICATES,
                        groupKey = groupKey,
                        groupSubtitle = subtitle,
                        defaultSelected = !isOriginal,
                        isOriginalInGroup = isOriginal
                    )
                )
            }
        }

        // Step 4: Detect numbered/copy-suffixed duplicates (e.g. "file (1).apk", "photo (2).jpg", "doc - Copy.pdf")
        val copyGroups = LinkedHashMap<String, MutableList<ScannedFileEntry>>()
        for (entry in files) {
            if (entry.item.path in matchedPaths) continue
            val name = entry.item.name
            val dotIdx = name.lastIndexOf('.')
            val base = if (dotIdx > 0) name.substring(0, dotIdx) else name
            val ext = if (dotIdx > 0) name.substring(dotIdx).lowercase() else ""
            val stripped = base.replace(COPY_SUFFIX_REGEX, "").trimEnd()
            if (stripped.isEmpty()) continue
            val parentKey = (entry.file.parent ?: "").lowercase()
            val groupId = "$parentKey|${stripped.lowercase()}$ext"
            copyGroups.getOrPut(groupId) { ArrayList(2) }.add(entry)
        }

        for ((groupId, group) in copyGroups) {
            if (group.size < 2) continue
            val hasCopySuffix = group.any { entry ->
                val n = entry.item.name
                val d = n.lastIndexOf('.')
                val b = if (d > 0) n.substring(0, d) else n
                COPY_SUFFIX_REGEX.containsMatchIn(b)
            }
            if (!hasCopySuffix) continue

            val ordered = group.sortedWith(
                compareBy<ScannedFileEntry> { entry ->
                    val n = entry.item.name
                    val d = n.lastIndexOf('.')
                    val b = if (d > 0) n.substring(0, d) else n
                    if (COPY_SUFFIX_REGEX.containsMatchIn(b)) 1 else 0
                }.thenBy { it.item.lastModifiedMs }
                    .thenBy { it.item.name }
            )
            val originalName = ordered.first().item.name
            val groupKey = "dupcopy:${groupId.hashCode()}"
            ordered.forEachIndexed { index, entry ->
                val isOriginal = index == 0
                val subtitle = if (isOriginal) {
                    "Original (kept) · ${entry.item.parentDisplayName} · ${FileFormatters.formatBytes(entry.item.sizeBytes)}"
                } else {
                    "Duplicate of $originalName · ${entry.item.parentDisplayName} · ${FileFormatters.formatBytes(entry.item.sizeBytes)}"
                }
                candidates.add(
                    CleanerCandidate(
                        file = entry.item,
                        category = CleanerCategory.DUPLICATES,
                        groupKey = groupKey,
                        groupSubtitle = subtitle,
                        defaultSelected = !isOriginal,
                        isOriginalInGroup = isOriginal
                    )
                )
            }
        }

        onProgress(1f)
        return candidates
    }

    private fun findLargeFiles(
        files: List<ScannedFileEntry>,
        duplicatePaths: Set<String>
    ): List<CleanerCandidate> {
        return files.asSequence()
            .filter { it.item.sizeBytes >= LARGE_FILE_THRESHOLD_BYTES && it.item.path !in duplicatePaths }
            .sortedByDescending { it.item.sizeBytes }
            .map { entry ->
                CleanerCandidate(
                    file = entry.item,
                    category = CleanerCategory.LARGE_FILES,
                    groupKey = "large",
                    groupSubtitle = "${entry.item.parentDisplayName} · ${FileFormatters.formatBytes(entry.item.sizeBytes)}",
                    defaultSelected = false,
                    isOriginalInGroup = false
                )
            }
            .toList()
    }

    private suspend fun findJunkFiles(
        files: List<ScannedFileEntry>,
        excludedPaths: Set<String>
    ): List<CleanerCandidate> {
        val installedVersions = loadInstalledPackageVersions()
        val pm = context.packageManager
        val candidates = ArrayList<CleanerCandidate>()

        for (entry in files) {
            currentCoroutineContext().ensureActive()
            if (entry.item.path in excludedPaths) continue

            val name = entry.item.name
            if (name.equals(".nomedia", ignoreCase = true)) continue

            val ext = FileCategoryClassifier.extensionOf(name)
            val pathSegments = entry.relativePath.split('/')
            val inThumbnailsDir = pathSegments.dropLast(1).any {
                it.equals(".thumbnails", ignoreCase = true)
            }
            val isAutoSelectTempExt = ext in AUTO_SELECT_TEMP_EXTENSIONS
            val isOtherJunkExt = ext in OTHER_JUNK_EXTENSIONS
            val isZeroByteTemp = entry.item.sizeBytes == 0L && (
                isAutoSelectTempExt ||
                    isOtherJunkExt ||
                    ext in PARTIAL_DOWNLOAD_EXTENSIONS ||
                    name.startsWith("~") ||
                    name.endsWith("~")
                )

            if (isAutoSelectTempExt || isOtherJunkExt || inThumbnailsDir || isZeroByteTemp) {
                val reason = when {
                    inThumbnailsDir -> "Thumbnail cache"
                    isZeroByteTemp -> "Empty temporary file"
                    ext == "log" -> "Log file"
                    else -> "Temporary file"
                }
                candidates.add(
                    CleanerCandidate(
                        file = entry.item,
                        category = CleanerCategory.JUNK,
                        groupKey = "junk",
                        groupSubtitle = "$reason · ${entry.item.parentDisplayName} · ${FileFormatters.formatBytes(entry.item.sizeBytes)}",
                        defaultSelected = isAutoSelectTempExt,
                        isOriginalInGroup = false
                    )
                )
                continue
            }

            if (ext == "apk" && entry.item.sizeBytes > 0L) {
                val archiveInfo = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageArchiveInfo(
                            entry.item.path,
                            PackageManager.PackageInfoFlags.of(0L)
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageArchiveInfo(entry.item.path, 0)
                    }
                }.getOrNull()

                if (archiveInfo != null) {
                    val apkVerCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
                    val installedVerCode = installedVersions[archiveInfo.packageName]
                    if (installedVerCode != null && installedVerCode >= apkVerCode) {
                        candidates.add(
                            CleanerCandidate(
                                file = entry.item,
                                category = CleanerCategory.JUNK,
                                groupKey = "junk",
                                groupSubtitle = "Already installed · ${entry.item.parentDisplayName} · ${FileFormatters.formatBytes(entry.item.sizeBytes)}",
                                defaultSelected = false,
                                isOriginalInGroup = false
                            )
                        )
                    }
                }
            }
        }

        return candidates.sortedByDescending { it.file.sizeBytes }
    }

    private fun findOldDownloads(
        files: List<ScannedFileEntry>,
        excludedPaths: Set<String>,
        nowMs: Long
    ): List<CleanerCandidate> {
        val cutoffMs = nowMs - OLD_DOWNLOAD_AGE_MS
        val systemDownloadDir = Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_DOWNLOADS
        )?.absolutePath

        return files.asSequence()
            .filter { entry ->
                if (entry.item.path in excludedPaths) return@filter false
                if (entry.item.lastModifiedMs !in 1L until cutoffMs) return@filter false

                val firstSegment = entry.relativePath.substringBefore('/')
                val inDownloadFolder = (systemDownloadDir != null && (
                    entry.item.parentPath == systemDownloadDir ||
                        entry.item.path.startsWith("$systemDownloadDir/")
                    )) ||
                    firstSegment.equals("Download", ignoreCase = true) ||
                    firstSegment.equals("Downloads", ignoreCase = true)

                inDownloadFolder
            }
            .sortedByDescending { it.item.sizeBytes }
            .map { entry ->
                val relAge = FileFormatters.formatRelativeTime(entry.item.lastModifiedMs, nowMs)
                CleanerCandidate(
                    file = entry.item,
                    category = CleanerCategory.OLD_DOWNLOADS,
                    groupKey = "old_downloads",
                    groupSubtitle = "$relAge · ${FileFormatters.formatBytes(entry.item.sizeBytes)}",
                    defaultSelected = false,
                    isOriginalInGroup = false
                )
            }
            .toList()
    }

    private fun loadInstalledPackageVersions(): Map<String, Long> {
        val pm = context.packageManager
        val packages = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(
                    PackageManager.PackageInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(PackageManager.MATCH_DISABLED_COMPONENTS)
            }
        }.getOrDefault(emptyList())

        val map = HashMap<String, Long>(packages.size)
        for (pkg in packages) {
            map[pkg.packageName] = PackageInfoCompat.getLongVersionCode(pkg)
        }
        return map
    }

    private fun computePartial8KbSha256(file: File): String? {
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val length = raf.length()
                val digest = MessageDigest.getInstance("SHA-256")
                if (length <= PARTIAL_HASH_WINDOW_BYTES * 2L) {
                    val buf = ByteArray(length.toInt())
                    raf.readFully(buf)
                    digest.update(buf)
                } else {
                    val head = ByteArray(PARTIAL_HASH_WINDOW_BYTES)
                    raf.seek(0L)
                    raf.readFully(head)
                    digest.update(head)

                    val tail = ByteArray(PARTIAL_HASH_WINDOW_BYTES)
                    raf.seek(length - PARTIAL_HASH_WINDOW_BYTES)
                    raf.readFully(tail)
                    digest.update(tail)
                }
                digest.digest().toHexLower()
            }
        }.getOrNull()
    }

    private suspend fun computeFullSha256(file: File): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        return try {
            FileInputStream(file).use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().toHexLower()
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            null
        }
    }

    private fun ByteArray.toHexLower(): String {
        val hexChars = "0123456789abcdef"
        val out = CharArray(size * 2)
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }

    private fun collectStorageVolumes(): List<Pair<String, File>> {
        val volumes = LinkedHashMap<String, Pair<String, File>>()
        val primary = Environment.getExternalStorageDirectory()
        volumes[primary.absolutePath] = "primary" to primary

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            sm?.storageVolumes?.forEach { vol ->
                val dir = vol.directory
                if (dir != null && dir.exists()) {
                    val id = if (vol.isPrimary) "primary" else (vol.uuid ?: dir.name)
                    volumes.putIfAbsent(dir.absolutePath, id to dir)
                }
            }
        }
        return volumes.values.toList()
    }

    private fun isSkippedAndroidPath(relativePath: String): Boolean {
        val lower = relativePath.lowercase(Locale.ROOT)
        return lower == "android/data" ||
            lower.startsWith("android/data/") ||
            lower == "android/obb" ||
            lower.startsWith("android/obb/")
    }

    companion object {
        private const val MIN_DUPLICATE_SIZE_BYTES = 1024L
        private const val PARTIAL_HASH_WINDOW_BYTES = 4096
        private const val LARGE_FILE_THRESHOLD_BYTES = 25_000_000L
        private const val OLD_DOWNLOAD_AGE_MS = 30L * 86_400_000L
        private val COPY_SUFFIX_REGEX = Regex(
            """(?:\s*\(\d+\)|\s*\(copy(?:\s+\d+)?\)|\s*-\s*copy(?:\s*\(\d+\))?)+$""",
            RegexOption.IGNORE_CASE
        )

        private val AUTO_SELECT_TEMP_EXTENSIONS = setOf("tmp", "temp", "bak")
        private val OTHER_JUNK_EXTENSIONS = setOf("old", "log")
        private val PARTIAL_DOWNLOAD_EXTENSIONS = setOf("part", "crdownload", "download")
    }
}
