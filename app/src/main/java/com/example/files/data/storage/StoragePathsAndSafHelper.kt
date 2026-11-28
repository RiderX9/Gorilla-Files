package com.example.files.data.storage

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.example.files.core.common.AppResult
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.PermissionHelper
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.StorageVolumeInfo
import java.io.File
import java.nio.file.Files
import java.util.Locale

internal const val TRASH_DIR_NAME = ".files_trash"
internal const val SAF_PREFS_NAME = "files_saf_volumes"
internal const val SAF_PREFS_URIS_KEY = "persisted_saf_uris"

internal object StoragePathsAndSafHelper {

    fun primaryRootPath(): String = Environment.getExternalStorageDirectory().absolutePath

    fun isTrashPath(path: String): Boolean {
        if (path.isBlank()) return false
        val normalized = path.replace('\\', '/')
        return normalized.endsWith("/$TRASH_DIR_NAME") ||
            normalized.contains("/$TRASH_DIR_NAME/") ||
            normalized == TRASH_DIR_NAME ||
            normalized.contains("%2F$TRASH_DIR_NAME", ignoreCase = true) ||
            normalized.contains(":$TRASH_DIR_NAME", ignoreCase = true)
    }

    fun isRestrictedAndroidSubtree(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        return normalized.endsWith("/Android/data") ||
            normalized.contains("/Android/data/") ||
            normalized.endsWith("/Android/obb") ||
            normalized.contains("/Android/obb/")
    }

    /**
     * Checks if a file path or file name represents temporary files, caches,
     * or third-party app attachments (e.g. Telegram/WhatsApp cached attachments).
     */
    fun isIgnoredCacheOrAttachment(path: String, name: String): Boolean {
        val cleanPath = path.replace('\\', '/')
        val lowerPath = cleanPath.lowercase()
        val lowerName = name.lowercase().trim()

        // Hidden files or directories (starting with .)
        if (lowerName.startsWith(".")) return true

        // Folder segments check
        val segments = lowerPath.split('/')
        for (seg in segments) {
            val lowerSeg = seg.lowercase().trim()
            if (lowerSeg.startsWith(".") && lowerSeg.length > 1) return true
            if (lowerSeg == "cache" || lowerSeg == "caches" || lowerSeg == ".cache" ||
                lowerSeg == "saved attachments" || lowerSeg == "attachments" || lowerSeg == "attachment" ||
                lowerSeg == "thumbnails" || lowerSeg == ".thumbnails" || lowerSeg == ".thumbs" || lowerSeg == "thumbs" ||
                lowerSeg == ".statuses" || lowerSeg == "statuses" ||
                lowerSeg == "temp" || lowerSeg == "tmp" || lowerSeg == "lost.dir") {
                return true
            }
        }

        // Android data/obb/media caches & app attachments
        if (lowerPath.contains("/android/data") ||
            lowerPath.contains("/android/obb") ||
            lowerPath.contains("/.statuses") ||
            lowerPath.contains("/saved attachments") ||
            lowerPath.contains("/attachments/") ||
            lowerPath.contains("/attachment/") ||
            (lowerPath.contains("/android/media") && (lowerPath.contains("cache") || lowerPath.contains("attachment") || lowerPath.contains(".statuses")))
        ) {
            return true
        }

        // Temporary and cache file extensions
        if (lowerName.endsWith(".tmp") ||
            lowerName.endsWith(".temp") ||
            lowerName.endsWith(".part") ||
            lowerName.endsWith(".crdownload") ||
            lowerName.endsWith(".cache") ||
            lowerName.endsWith(".pending") ||
            lowerName.endsWith(".nomedia") ||
            lowerName.endsWith(".thumb")
        ) {
            return true
        }

        // Messenger attachment filename pattern: e.g. -5145761723221478584_121#128...
        // Files starting with a minus sign '-' followed by at least 6 digits
        if (lowerName.startsWith("-") && lowerName.take(8).drop(1).all { it.isDigit() }) {
            return true
        }

        return false
    }

    fun validateEntryName(rawName: String): AppResult<String> {
        val trimmed = rawName.trim()
        return when {
            trimmed.isEmpty() -> AppResult.Error("Enter a valid name")
            trimmed == "." || trimmed == ".." -> AppResult.Error("Enter a valid name")
            trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains('\u0000') ->
                AppResult.Error("Name cannot contain slashes")
            trimmed == TRASH_DIR_NAME -> AppResult.Error("Reserved folder name")
            else -> AppResult.Success(trimmed)
        }
    }

    fun parentDisplayNameFor(parentPath: String, primaryRoot: String = primaryRootPath()): String {
        if (parentPath.isBlank()) return "Internal storage"
        if (parentPath.startsWith("content://")) {
            val uri = Uri.parse(parentPath)
            val docId = runCatching {
                if (DocumentsContract.isDocumentUri(null, uri)) {
                    DocumentsContract.getDocumentId(uri)
                } else {
                    DocumentsContract.getTreeDocumentId(uri)
                }
            }.getOrNull()
            if (!docId.isNullOrBlank()) {
                val afterColon = docId.substringAfter(':', "")
                if (afterColon.isEmpty()) {
                    val volPrefix = docId.substringBefore(':')
                    return if (volPrefix.equals("primary", ignoreCase = true)) {
                        "Internal storage"
                    } else {
                        volPrefix
                    }
                }
                return afterColon.trimEnd('/').substringAfterLast('/').ifBlank { "External storage" }
            }
            return "External storage"
        }
        val clean = parentPath.trimEnd('/')
        val cleanPrimary = primaryRoot.trimEnd('/')
        if (clean.equals(cleanPrimary, ignoreCase = false)) {
            return "Internal storage"
        }
        return File(clean).name.ifBlank { "Internal storage" }
    }

    fun resolveVolumeId(path: String, primaryRoot: String = primaryRootPath()): String {
        if (path.startsWith("content://")) {
            val uri = Uri.parse(path)
            val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            val prefix = docId?.substringBefore(':')?.takeIf { it.isNotBlank() }
            return if (prefix == null || prefix.equals("primary", ignoreCase = true)) {
                "primary"
            } else {
                prefix
            }
        }
        val cleanPrimary = primaryRoot.trimEnd('/')
        if (path == cleanPrimary || path.startsWith("$cleanPrimary/")) {
            return "primary"
        }
        val storagePrefix = "/storage/"
        if (path.startsWith(storagePrefix)) {
            val rest = path.removePrefix(storagePrefix)
            val seg = rest.substringBefore('/')
            if (seg.isNotBlank() && seg != "emulated" && seg != "self") {
                return seg
            }
        }
        return "primary"
    }

    fun fileToFileItem(
        file: File,
        primaryRoot: String = primaryRootPath(),
        overrideUriString: String? = null,
        computeChildCount: Boolean = true
    ): FileItem {
        val absPath = file.absolutePath
        val name = file.name.ifEmpty { absPath }
        val isDir = file.isDirectory
        val parentPath = file.parent ?: ""
        val mime = FileCategoryClassifier.mimeTypeForName(name, isDir)
        val category = FileCategoryClassifier.classify(name, mime, isDir)
        val directChildren = if (isDir && computeChildCount) {
            runCatching {
                file.list()?.count { it != TRASH_DIR_NAME }
            }.getOrNull()
        } else {
            null
        }
        return FileItem(
            id = absPath,
            name = name,
            path = absPath,
            uriString = overrideUriString,
            parentPath = parentPath,
            parentDisplayName = parentDisplayNameFor(parentPath, primaryRoot),
            isDirectory = isDir,
            sizeBytes = if (isDir) 0L else runCatching { file.length() }.getOrDefault(0L),
            lastModifiedMs = runCatching { file.lastModified() }.getOrDefault(0L),
            mimeType = mime,
            category = category,
            childCount = directChildren,
            isHidden = name.startsWith("."),
            volumeId = resolveVolumeId(absPath, primaryRoot)
        )
    }

    fun queryPrimaryCapacity(context: Context): Triple<Long, Long, Long> {
        val statsManager = context.getSystemService(StorageStatsManager::class.java)
        if (statsManager != null) {
            val fromStats = runCatching {
                val total = statsManager.getTotalBytes(StorageManager.UUID_DEFAULT)
                val free = statsManager.getFreeBytes(StorageManager.UUID_DEFAULT)
                if (total > 0L) {
                    val used = (total - free).coerceAtLeast(0L)
                    Triple(total, used, free.coerceAtLeast(0L))
                } else {
                    null
                }
            }.getOrNull()
            if (fromStats != null) return fromStats
        }
        return queryStatFsCapacity(primaryRootPath())
    }

    fun queryStatFsCapacity(path: String): Triple<Long, Long, Long> {
        return runCatching {
            val stat = StatFs(path)
            val total = stat.totalBytes.coerceAtLeast(0L)
            val free = stat.availableBytes.coerceAtLeast(0L)
            val used = (total - free).coerceAtLeast(0L)
            Triple(total, used, free)
        }.getOrDefault(Triple(0L, 0L, 0L))
    }

    fun enumerateVolumes(context: Context): List<StorageVolumeInfo> {
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            ?: return emptyList()
        val persistedPerms = runCatching {
            context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }
        }.getOrDefault(emptyList())

        // Record active persisted URIs in SharedPreferences to keep clean sync with OS state
        val safPrefs = context.getSharedPreferences(SAF_PREFS_NAME, Context.MODE_PRIVATE)
        safPrefs.edit()
            .putStringSet(SAF_PREFS_URIS_KEY, persistedPerms.map { it.uri.toString() }.toSet())
            .apply()

        // Map volume prefix (e.g. "primary" or "1234-5678") -> UriPermission
        val permByVolumeKey = LinkedHashMap<String, android.content.UriPermission>()
        val unmatchedPerms = ArrayList<android.content.UriPermission>()
        for (perm in persistedPerms) {
            val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(perm.uri) }.getOrNull()
            val volKey = treeDocId?.substringBefore(':')?.lowercase(Locale.ROOT)
            if (!volKey.isNullOrBlank() && treeDocId.endsWith(":")) {
                permByVolumeKey[volKey] = perm
            } else if (!volKey.isNullOrBlank() && permByVolumeKey[volKey] == null) {
                permByVolumeKey[volKey] = perm
            } else {
                unmatchedPerms.add(perm)
            }
        }

        val externalAppDirs = runCatching {
            context.getExternalFilesDirs(null)
                .filterNotNull()
                .mapNotNull { dir ->
                    val p = dir.absolutePath
                    val marker = "/Android/data/"
                    val idx = p.indexOf(marker)
                    if (idx > 0) p.substring(0, idx) else null
                }
        }.getOrDefault(emptyList())

        val hasAllFiles = PermissionHelper.hasAllFilesAccess(context)
        val result = ArrayList<StorageVolumeInfo>()
        val matchedPermUris = HashSet<Uri>()

        for (sv in storageManager.storageVolumes) {
            val isPrimary = sv.isPrimary
            val state = sv.state
            val isMounted = state == Environment.MEDIA_MOUNTED ||
                state == Environment.MEDIA_MOUNTED_READ_ONLY
            val rawUuid = sv.uuid
            val volumeId = if (isPrimary) {
                "primary"
            } else {
                rawUuid ?: sv.getDescription(context).ifBlank { "external" }
            }
            val displayName = if (isPrimary) {
                "Internal storage"
            } else {
                sv.getDescription(context).ifBlank { "External storage" }
            }

            val rootPath = resolveStorageVolumeDirectory(sv, isPrimary, rawUuid, externalAppDirs)
            val lookupKey = if (isPrimary) "primary" else rawUuid?.lowercase(Locale.ROOT)
            val matchedPerm = lookupKey?.let { permByVolumeKey[it] }
            if (matchedPerm != null) {
                matchedPermUris.add(matchedPerm.uri)
            }

            val (total, used, free) = when {
                !isMounted -> Triple(0L, 0L, 0L)
                isPrimary -> queryPrimaryCapacity(context)
                rootPath != null -> queryStatFsCapacity(rootPath)
                else -> Triple(0L, 0L, 0L)
            }

            val directWritable = rootPath != null && isMounted && hasAllFiles &&
                runCatching { File(rootPath).canWrite() }.getOrDefault(false)
            val safWritable = matchedPerm?.isWritePermission == true
            val readOnlyMount = state == Environment.MEDIA_MOUNTED_READ_ONLY

            result.add(
                StorageVolumeInfo(
                    id = volumeId,
                    name = displayName,
                    rootPath = rootPath,
                    safTreeUri = matchedPerm?.uri?.toString(),
                    totalBytes = total,
                    usedBytes = used,
                    freeBytes = free,
                    isPrimary = isPrimary,
                    isRemovable = sv.isRemovable,
                    isMounted = isMounted,
                    hasWriteAccess = !readOnlyMount && (directWritable || safWritable)
                )
            )
        }

        // Also include any standalone persisted SAF trees granted to non-root or external providers
        for (perm in persistedPerms) {
            if (perm.uri in matchedPermUris) continue
            val docFile = DocumentFile.fromTreeUri(context, perm.uri)
            val label = docFile?.name?.takeIf { it.isNotBlank() }
                ?: parentDisplayNameFor(perm.uri.toString())
            result.add(
                StorageVolumeInfo(
                    id = "saf:${perm.uri}",
                    name = label,
                    rootPath = null,
                    safTreeUri = perm.uri.toString(),
                    totalBytes = 0L,
                    usedBytes = 0L,
                    freeBytes = 0L,
                    isPrimary = false,
                    isRemovable = true,
                    isMounted = docFile?.exists() != false,
                    hasWriteAccess = perm.isWritePermission
                )
            )
        }

        return result
    }

    private fun resolveStorageVolumeDirectory(
        sv: StorageVolume,
        isPrimary: Boolean,
        uuid: String?,
        externalAppDirs: List<String>
    ): String? {
        if (isPrimary) return primaryRootPath()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            sv.directory?.absolutePath?.let { return it }
        }
        val reflectedPath = runCatching {
            val method = StorageVolume::class.java.getMethod("getPath")
            method.invoke(sv) as? String
        }.getOrNull()
        if (!reflectedPath.isNullOrBlank() && reflectedPath != "/dev/null") {
            return reflectedPath
        }
        if (!uuid.isNullOrBlank()) {
            externalAppDirs.firstOrNull { it.endsWith("/$uuid", ignoreCase = true) }?.let { return it }
            val candidate = File("/storage/$uuid")
            if (candidate.exists()) return candidate.absolutePath
        }
        return null
    }

    fun persistSafTree(context: Context, treeUri: Uri) {
        val resolver = context.contentResolver
        val rwFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val persisted = runCatching {
            resolver.takePersistableUriPermission(treeUri, rwFlags)
            true
        }.getOrElse {
            runCatching {
                resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            }.getOrDefault(false)
        }
        if (persisted) {
            val prefs = context.getSharedPreferences(SAF_PREFS_NAME, Context.MODE_PRIVATE)
            val existing = prefs.getStringSet(SAF_PREFS_URIS_KEY, emptySet()).orEmpty().toMutableSet()
            existing.add(treeUri.toString())
            prefs.edit().putStringSet(SAF_PREFS_URIS_KEY, existing).apply()
        }
    }

    fun listSafDirectory(context: Context, safUriString: String): AppResult<List<FileItem>> {
        return runCatching {
            val uri = Uri.parse(safUriString)
            val docId = if (DocumentsContract.isDocumentUri(context, uri)) {
                DocumentsContract.getDocumentId(uri)
            } else {
                DocumentsContract.getTreeDocumentId(uri)
            }
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )

            val parentLabel = parentDisplayNameFor(safUriString)
            val volumeId = resolveVolumeId(safUriString)
            val items = ArrayList<FileItem>()

            val queried = context.contentResolver.query(
                childrenUri,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    val childDocId = if (idCol >= 0) cursor.getString(idCol) else null
                    val rawName = if (nameCol >= 0) cursor.getString(nameCol) else null
                    if (childDocId.isNullOrBlank() || rawName.isNullOrBlank()) continue
                    if (rawName == TRASH_DIR_NAME) continue

                    val rawMime = if (mimeCol >= 0 && !cursor.isNull(mimeCol)) {
                        cursor.getString(mimeCol)
                    } else {
                        null
                    }
                    val isDir = rawMime == DocumentsContract.Document.MIME_TYPE_DIR
                    val size = if (!isDir && sizeCol >= 0 && !cursor.isNull(sizeCol)) {
                        cursor.getLong(sizeCol).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    val modified = if (modCol >= 0 && !cursor.isNull(modCol)) {
                        cursor.getLong(modCol).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(uri, childDocId)
                    val resolvedMime = if (isDir) {
                        DocumentsContract.Document.MIME_TYPE_DIR
                    } else {
                        rawMime ?: FileCategoryClassifier.mimeTypeForName(rawName, false)
                    }
                    val category = FileCategoryClassifier.classify(rawName, resolvedMime, isDir)
                    val childUriStr = childUri.toString()

                    items.add(
                        FileItem(
                            id = childUriStr,
                            name = rawName,
                            path = childUriStr,
                            uriString = childUriStr,
                            parentPath = safUriString,
                            parentDisplayName = parentLabel,
                            isDirectory = isDir,
                            sizeBytes = size,
                            lastModifiedMs = modified,
                            mimeType = resolvedMime,
                            category = category,
                            childCount = null,
                            isHidden = rawName.startsWith("."),
                            volumeId = volumeId
                        )
                    )
                }
                true
            } ?: false

            if (!queried) {
                val treeDoc = DocumentFile.fromTreeUri(context, uri)
                    ?: return AppResult.Error("Unable to access folder")
                for (doc in treeDoc.listFiles()) {
                    val name = doc.name ?: continue
                    if (name == TRASH_DIR_NAME) continue
                    val isDir = doc.isDirectory
                    val mime = if (isDir) {
                        DocumentsContract.Document.MIME_TYPE_DIR
                    } else {
                        doc.type ?: FileCategoryClassifier.mimeTypeForName(name, false)
                    }
                    val docUriStr = doc.uri.toString()
                    items.add(
                        FileItem(
                            id = docUriStr,
                            name = name,
                            path = docUriStr,
                            uriString = docUriStr,
                            parentPath = safUriString,
                            parentDisplayName = parentLabel,
                            isDirectory = isDir,
                            sizeBytes = if (isDir) 0L else doc.length(),
                            lastModifiedMs = doc.lastModified(),
                            mimeType = mime,
                            category = FileCategoryClassifier.classify(name, mime, isDir),
                            childCount = null,
                            isHidden = name.startsWith("."),
                            volumeId = volumeId
                        )
                    )
                }
            }

            AppResult.Success(items)
        }.getOrElse { e ->
            AppResult.Error(e.message ?: "Unable to read folder", e)
        }
    }

    fun safChildExists(context: Context, parentSafUri: String, targetName: String, excludeUri: String? = null): Boolean {
        val listing = listSafDirectory(context, parentSafUri)
        if (listing is AppResult.Success) {
            return listing.data.any {
                it.path != excludeUri && it.name.equals(targetName, ignoreCase = true)
            }
        }
        return false
    }

    fun buildSafParentDocumentUri(context: Context, parentSafUri: String): Uri {
        val uri = Uri.parse(parentSafUri)
        val docId = if (DocumentsContract.isDocumentUri(context, uri)) {
            DocumentsContract.getDocumentId(uri)
        } else {
            DocumentsContract.getTreeDocumentId(uri)
        }
        return DocumentsContract.buildDocumentUriUsingTree(uri, docId)
    }

    fun safDocumentToFileItem(
        context: Context,
        docUri: Uri,
        parentSafUri: String,
        fallbackName: String,
        isDirectory: Boolean
    ): FileItem {
        var resolvedName = fallbackName
        var size = 0L
        var modified = System.currentTimeMillis()
        var rawMime: String? = null

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        runCatching {
            context.contentResolver.query(docUri, projection, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) resolvedName = c.getString(nameIdx)
                    if (mimeIdx >= 0 && !c.isNull(mimeIdx)) rawMime = c.getString(mimeIdx)
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx).coerceAtLeast(0L)
                    if (modIdx >= 0 && !c.isNull(modIdx)) modified = c.getLong(modIdx).coerceAtLeast(0L)
                }
            }
        }
        val mime = if (isDirectory) {
            DocumentsContract.Document.MIME_TYPE_DIR
        } else {
            rawMime ?: FileCategoryClassifier.mimeTypeForName(resolvedName, false)
        }
        val uriStr = docUri.toString()
        return FileItem(
            id = uriStr,
            name = resolvedName,
            path = uriStr,
            uriString = uriStr,
            parentPath = parentSafUri,
            parentDisplayName = parentDisplayNameFor(parentSafUri),
            isDirectory = isDirectory,
            sizeBytes = if (isDirectory) 0L else size,
            lastModifiedMs = modified,
            mimeType = mime,
            category = FileCategoryClassifier.classify(resolvedName, mime, isDirectory),
            childCount = if (isDirectory) 0 else null,
            isHidden = resolvedName.startsWith("."),
            volumeId = resolveVolumeId(uriStr)
        )
    }

    fun listDirectFileSystemEntries(dir: File, primaryRoot: String = primaryRootPath()): List<FileItem> {
        val entries = ArrayList<FileItem>()
        Files.newDirectoryStream(dir.toPath()).use { stream ->
            for (nioPath in stream) {
                val child = nioPath.toFile()
                val name = child.name
                if (name == TRASH_DIR_NAME) continue
                entries.add(fileToFileItem(child, primaryRoot = primaryRoot, computeChildCount = true))
            }
        }
        return entries
    }
}
