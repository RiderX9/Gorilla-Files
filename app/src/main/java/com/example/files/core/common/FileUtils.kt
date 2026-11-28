package com.example.files.core.common

import android.webkit.MimeTypeMap
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.SortField
import java.text.DecimalFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object FileFormatters {
    private val oneDecimal = DecimalFormat("0.#")

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        return when {
            b >= 1_000_000_000L -> "${oneDecimal.format(b / 1_000_000_000.0)} GB"
            b >= 1_000_000L -> "${oneDecimal.format(b / 1_000_000.0)} MB"
            b >= 1_000L -> "${Math.round(b / 1_000.0)} KB"
            else -> "$b B"
        }
    }

    fun formatRelativeTime(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (epochMs <= 0L) return "Unknown"
        val diffMs = (nowMs - epochMs).coerceAtLeast(0L)
        val minutes = diffMs / 60_000L
        val hours = diffMs / 3_600_000L
        val zone = ZoneId.systemDefault()
        val itemDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return when {
            minutes < 1 -> "Just now"
            minutes < 60 -> "$minutes min ago"
            hours < 24 && itemDate == today -> if (hours == 1L) "1 hr ago" else "$hours hr ago"
            itemDate == today.minusDays(1) -> "Yesterday"
            itemDate.isAfter(today.minusDays(7)) ->
                itemDate.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault()))
            itemDate.year == today.year ->
                itemDate.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
            else ->
                itemDate.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()))
        }
    }

    fun formatFullDateTime(epochMs: Long): String {
        if (epochMs <= 0L) return "Unknown"
        val zdt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
        return zdt.format(DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm", Locale.getDefault()))
    }

    fun formatDurationMmSs(durationMs: Long): String {
        val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L).toInt()
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun displayName(rawName: String, isDirectory: Boolean, showExtensions: Boolean): String {
        if (isDirectory || showExtensions) return rawName
        val dotIndex = rawName.lastIndexOf('.')
        return if (dotIndex > 0) rawName.substring(0, dotIndex) else rawName
    }
}

object FileCategoryClassifier {
    private val imageExts = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "avif", "svg", "bmp", "dng", "raw")
    private val videoExts = setOf("mp4", "mkv", "mov", "webm", "avi", "m4v", "3gp", "ts")
    private val audioExts = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "amr", "mid")
    private val archiveExts = setOf("zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz")
    private val apkExts = setOf("apk", "apkm", "xapk", "apks")
    private val textExts = setOf(
        "txt", "md", "markdown", "json", "xml", "log", "ini", "conf", "cfg", "prop", "rc",
        "qcom", "sh", "bash", "js", "ts", "css", "html", "htm", "yml", "yaml", "toml",
        "java", "kt", "kts", "py", "c", "cpp", "h", "rs", "go", "sql", "gradle", "properties"
    )
    private val docExts = setOf(
        "pdf", "epub",
        "doc", "docx", "odt", "rtf", "txt", "md", "html", "htm", "pages",
        "xls", "xlsx", "ods", "csv", "numbers",
        "ppt", "pptx", "odp", "key"
    )

    fun extensionOf(name: String): String {
        val lower = name.lowercase(Locale.ROOT)
        if (lower.endsWith(".tar.gz")) return "tar.gz"
        if (lower.endsWith(".tar.bz2")) return "tar.bz2"
        if (lower.endsWith(".tar.xz")) return "tar.xz"
        val dot = lower.lastIndexOf('.')
        return if (dot > 0 && dot < lower.length - 1) lower.substring(dot + 1) else ""
    }

    fun mimeTypeForName(name: String, isDirectory: Boolean = false): String {
        if (isDirectory) return "vnd.android.document/directory"
        val ext = extensionOf(name)
        return when (ext) {
            "apk", "apkm", "xapk", "apks" -> "application/vnd.android.package-archive"
            "md", "markdown" -> "text/markdown"
            "json" -> "application/json"
            "log", "conf", "cfg", "prop", "rc", "ini", "sh", "kt", "kts", "py", "toml", "yaml", "yml" -> "text/plain"
            "7z" -> "application/x-7z-compressed"
            "rar" -> "application/vnd.rar"
            "tar.gz", "tgz", "gz" -> "application/gzip"
            "xz", "tar.xz" -> "application/x-xz"
            "bz2", "tar.bz2" -> "application/x-bzip2"
            "mov" -> "video/quicktime"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }

    fun classify(name: String, mimeType: String? = null, isDirectory: Boolean = false): FileCategory {
        if (isDirectory) return FileCategory.OTHER
        val ext = extensionOf(name)
        return when {
            ext in apkExts || mimeType == "application/vnd.android.package-archive" -> FileCategory.APPS
            ext in imageExts || mimeType?.startsWith("image/") == true -> FileCategory.IMAGES
            ext in videoExts || mimeType?.startsWith("video/") == true -> FileCategory.VIDEOS
            ext in audioExts || mimeType?.startsWith("audio/") == true -> FileCategory.AUDIO
            ext == "tar.gz" || ext == "tar.bz2" || ext == "tar.xz" || ext in archiveExts -> FileCategory.ARCHIVES
            ext in docExts ||
                mimeType == "application/pdf" ||
                mimeType?.startsWith("application/vnd.oasis.opendocument.") == true ||
                mimeType?.startsWith("application/msword") == true ||
                mimeType?.startsWith("application/vnd.openxmlformats-officedocument.") == true -> FileCategory.DOCUMENTS
            ext in textExts || (name.startsWith(".") && name.length > 1 && ext !in setOf("db", "zip")) -> FileCategory.TEXT
            mimeType?.startsWith("text/") == true -> FileCategory.TEXT
            else -> FileCategory.OTHER
        }
    }

    fun isEditableTextFile(name: String, mimeType: String? = null): Boolean {
        val ext = extensionOf(name)
        if (ext in textExts || ext == "csv" || ext == "tsv") return true
        if (name.startsWith(".") && name.length > 1 && ext !in setOf("db", "zip", "apk", "png", "jpg")) return true
        return mimeType?.startsWith("text/") == true || mimeType == "application/json" || mimeType == "application/xml"
    }

    fun isArchiveFile(name: String): Boolean {
        val ext = extensionOf(name)
        return ext == "tar.gz" || ext == "tar.bz2" || ext == "tar.xz" || ext in archiveExts
    }

    fun isApkFile(name: String): Boolean = extensionOf(name) in apkExts
}

/**
 * Case-insensitive natural numeric comparator matching JS `localeCompare(undefined, {sensitivity:'base', numeric:true})`.
 */
object NaturalOrderComparator : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val na = a.length
        val nb = b.length
        while (ia < na && ib < nb) {
            val ca = a[ia]
            val cb = b[ib]
            if (ca.isDigit() && cb.isDigit()) {
                var za = ia
                while (za < na && a[za] == '0') za++
                var zb = ib
                while (zb < nb && b[zb] == '0') zb++
                var ea = za
                while (ea < na && a[ea].isDigit()) ea++
                var eb = zb
                while (eb < nb && b[eb].isDigit()) eb++

                val lenDiff = (ea - za) - (eb - zb)
                if (lenDiff != 0) return lenDiff
                for (k in 0 until (ea - za)) {
                    val d = a[za + k].compareTo(b[zb + k])
                    if (d != 0) return d
                }
                val zeroDiff = (za - ia) - (zb - ib)
                if (zeroDiff != 0) return zeroDiff
                ia = ea
                ib = eb
            } else {
                val lca = ca.lowercaseChar()
                val lcb = cb.lowercaseChar()
                if (lca != lcb) return lca.compareTo(lcb)
                ia++
                ib++
            }
        }
        return (na - ia) - (nb - ib)
    }
}

object FileItemSorter {
    fun comparator(sortBy: SortField, foldersFirst: Boolean): Comparator<FileItem> =
        Comparator { a, b ->
            if (foldersFirst && a.isDirectory != b.isDirectory) {
                return@Comparator if (a.isDirectory) -1 else 1
            }
            val primary = when (sortBy) {
                SortField.SIZE -> b.sizeBytes.compareTo(a.sizeBytes)
                SortField.SIZE_SMALLEST -> a.sizeBytes.compareTo(b.sizeBytes)
                SortField.DATE_MODIFIED -> b.lastModifiedMs.compareTo(a.lastModifiedMs)
                SortField.DATE_OLDEST -> a.lastModifiedMs.compareTo(b.lastModifiedMs)
                SortField.NAME -> NaturalOrderComparator.compare(a.name, b.name)
                SortField.NAME_DESC -> NaturalOrderComparator.compare(b.name, a.name)
            }
            if (primary != 0) primary else NaturalOrderComparator.compare(a.name, b.name)
        }

    fun sortAndFilter(
        items: List<FileItem>,
        sortBy: SortField,
        foldersFirst: Boolean,
        showHidden: Boolean,
        inScreenQuery: String = "",
        showExtensions: Boolean = true
    ): List<FileItem> {
        val trimmed = inScreenQuery.trim().lowercase(Locale.ROOT)
        return items.asSequence()
            .filter { showHidden || !it.isHidden }
            .filter { item ->
                if (trimmed.isEmpty()) true
                else {
                    val disp = FileFormatters.displayName(item.name, item.isDirectory, showExtensions).lowercase(Locale.ROOT)
                    disp.contains(trimmed) || item.name.lowercase(Locale.ROOT).contains(trimmed)
                }
            }
            .sortedWith(comparator(sortBy, foldersFirst))
            .toList()
    }
}
