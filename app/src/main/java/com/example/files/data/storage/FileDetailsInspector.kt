package com.example.files.data.storage

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.system.Os
import android.system.OsConstants
import androidx.exifinterface.media.ExifInterface
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileDetails
import com.example.files.domain.model.FileHashes
import com.example.files.domain.model.FileItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Locale
import kotlin.math.roundToInt

internal object FileDetailsInspector {

    private const val HASH_BUFFER_SIZE = 64 * 1024
    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    suspend fun inspectDetails(
        context: Context,
        item: FileItem,
        dispatchers: DispatcherProvider
    ): AppResult<FileDetails> = withContext(dispatchers.io) {
        try {
            var createdMs: Long? = null
            var accessedMs: Long? = null
            var permissions: String? = item.unixPermissions
            var owner: String? = item.ownerGroup
            var updatedModifiedMs = item.lastModifiedMs

            val isContentPath = item.path.startsWith("content://")
            if (!item.isVaultItem && !isContentPath) {
                val file = File(item.path)
                if (!file.exists()) {
                    return@withContext AppResult.Error("Item no longer exists")
                }

                runCatching { Os.stat(item.path) }.onSuccess { stat ->
                    permissions = formatUnixPermissions(stat.st_mode)
                    owner = "${stat.st_uid}:${stat.st_gid}"
                    if (stat.st_atime > 0L) accessedMs = stat.st_atime * 1000L
                    if (stat.st_ctime > 0L) createdMs = stat.st_ctime * 1000L
                    if (stat.st_mtime > 0L && updatedModifiedMs <= 0L) {
                        updatedModifiedMs = stat.st_mtime * 1000L
                    }
                }

                runCatching {
                    val attrs = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
                    val cTime = attrs.creationTime().toMillis()
                    val aTime = attrs.lastAccessTime().toMillis()
                    if (cTime > 0L) createdMs = cTime
                    if (aTime > 0L && accessedMs == null) accessedMs = aTime
                }
            }

            var recursiveItemCount: Int? = null
            var recursiveFolderSize: Long? = null
            if (item.isDirectory) {
                val (count, totalBytes) = if (isContentPath) {
                    computeSafFolderRecursiveStats(context, item.path)
                } else {
                    computeFileFolderRecursiveStats(File(item.path))
                }
                recursiveItemCount = count
                recursiveFolderSize = totalBytes
            }

            var imageWidth: Int? = null
            var imageHeight: Int? = null
            var cameraMakeModel: String? = null
            var dateTaken: String? = null
            var apertureIsoExposure: String? = null
            var gpsCoordinates: String? = null
            var exifOrientationDegrees = 0
            var durationMs: Long? = null
            var videoCodec: String? = null
            var audioCodec: String? = null
            var bitrateKbps: Int? = null

            if (!item.isDirectory && !item.isVaultItem) {
                when (item.category) {
                    FileCategory.IMAGES -> {
                        val imgMeta = readImageMetadata(context, item)
                        imageWidth = imgMeta.width
                        imageHeight = imgMeta.height
                        cameraMakeModel = imgMeta.cameraMakeModel
                        dateTaken = imgMeta.dateTaken
                        apertureIsoExposure = imgMeta.apertureIsoExposure
                        gpsCoordinates = imgMeta.gpsCoordinates
                        exifOrientationDegrees = imgMeta.orientationDegrees
                    }
                    FileCategory.VIDEOS, FileCategory.AUDIO -> {
                        val mediaMeta = readAudioVideoMetadata(context, item)
                        durationMs = mediaMeta.durationMs
                        imageWidth = mediaMeta.width
                        imageHeight = mediaMeta.height
                        exifOrientationDegrees = mediaMeta.rotationDegrees
                        videoCodec = mediaMeta.videoCodec
                        audioCodec = mediaMeta.audioCodec
                        bitrateKbps = mediaMeta.bitrateKbps
                    }
                    else -> Unit
                }
            }

            val enrichedItem = item.copy(
                lastModifiedMs = updatedModifiedMs,
                unixPermissions = permissions ?: item.unixPermissions,
                ownerGroup = owner ?: item.ownerGroup
            )

            AppResult.Success(
                FileDetails(
                    item = enrichedItem,
                    createdMs = createdMs,
                    accessedMs = accessedMs,
                    permissions = permissions,
                    owner = owner,
                    recursiveItemCount = recursiveItemCount,
                    recursiveFolderSize = recursiveFolderSize,
                    imageWidth = imageWidth,
                    imageHeight = imageHeight,
                    cameraMakeModel = cameraMakeModel,
                    dateTaken = dateTaken,
                    apertureIsoExposure = apertureIsoExposure,
                    gpsCoordinates = gpsCoordinates,
                    exifOrientationDegrees = exifOrientationDegrees,
                    durationMs = durationMs,
                    videoCodec = videoCodec,
                    audioCodec = audioCodec,
                    bitrateKbps = bitrateKbps
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Error(t.message ?: "Unable to read file properties", t)
        }
    }

    fun computeHashesWithProgress(
        context: Context,
        item: FileItem,
        dispatchers: DispatcherProvider,
        onProgress: (Float) -> Unit
    ): Flow<AppResult<FileHashes>> = flow {
        if (item.isDirectory) {
            emit(AppResult.Error("Cannot compute hashes for a folder"))
            return@flow
        }
        try {
            val stream = openReadableStream(context, item)
            if (stream == null) {
                emit(AppResult.Error("Unable to open file for hashing"))
                return@flow
            }

            val totalBytes = when {
                item.sizeBytes > 0L -> item.sizeBytes
                !item.path.startsWith("content://") -> runCatching { File(item.path).length() }.getOrDefault(0L)
                else -> 0L
            }.coerceAtLeast(0L)

            val md5 = MessageDigest.getInstance("MD5")
            val sha1 = MessageDigest.getInstance("SHA-1")
            val sha256 = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(HASH_BUFFER_SIZE)
            var bytesReadTotal = 0L
            var lastReportedFraction = -1f

            onProgress(0f)

            stream.use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read <= 0) break
                    md5.update(buffer, 0, read)
                    sha1.update(buffer, 0, read)
                    sha256.update(buffer, 0, read)
                    bytesReadTotal += read

                    if (totalBytes > 0L) {
                        val fraction = (bytesReadTotal.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                        if (fraction - lastReportedFraction >= 0.01f || fraction >= 1f) {
                            lastReportedFraction = fraction
                            onProgress(fraction)
                        }
                    }
                }
            }

            onProgress(1f)

            emit(
                AppResult.Success(
                    FileHashes(
                        md5 = md5.digest().toLowerHex(),
                        sha1 = sha1.digest().toLowerHex(),
                        sha256 = sha256.digest().toLowerHex()
                    )
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            emit(AppResult.Error(t.message ?: "Failed to compute hashes", t))
        }
    }.flowOn(dispatchers.io)

    internal fun formatUnixPermissions(mode: Int): String {
        val chars = CharArray(9)
        chars[0] = if ((mode and OsConstants.S_IRUSR) != 0) 'r' else '-'
        chars[1] = if ((mode and OsConstants.S_IWUSR) != 0) 'w' else '-'
        chars[2] = when {
            (mode and OsConstants.S_ISUID) != 0 -> if ((mode and OsConstants.S_IXUSR) != 0) 's' else 'S'
            (mode and OsConstants.S_IXUSR) != 0 -> 'x'
            else -> '-'
        }
        chars[3] = if ((mode and OsConstants.S_IRGRP) != 0) 'r' else '-'
        chars[4] = if ((mode and OsConstants.S_IWGRP) != 0) 'w' else '-'
        chars[5] = when {
            (mode and OsConstants.S_ISGID) != 0 -> if ((mode and OsConstants.S_IXGRP) != 0) 's' else 'S'
            (mode and OsConstants.S_IXGRP) != 0 -> 'x'
            else -> '-'
        }
        chars[6] = if ((mode and OsConstants.S_IROTH) != 0) 'r' else '-'
        chars[7] = if ((mode and OsConstants.S_IWOTH) != 0) 'w' else '-'
        chars[8] = when {
            (mode and OsConstants.S_ISVTX) != 0 -> if ((mode and OsConstants.S_IXOTH) != 0) 't' else 'T'
            (mode and OsConstants.S_IXOTH) != 0 -> 'x'
            else -> '-'
        }
        return String(chars)
    }

    private suspend fun computeFileFolderRecursiveStats(rootDir: File): Pair<Int, Long> {
        var count = 0
        var totalBytes = 0L
        val stack = ArrayDeque<File>()
        stack.add(rootDir)

        while (stack.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val current = stack.removeLast()
            val children = runCatching { current.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                if (child.name == TRASH_DIR_NAME) continue
                // Avoid following symlinks into cycles
                val isSymlink = runCatching { Files.isSymbolicLink(child.toPath()) }.getOrDefault(false)
                count++
                if (child.isDirectory && !isSymlink) {
                    stack.add(child)
                } else {
                    totalBytes += runCatching { child.length() }.getOrDefault(0L).coerceAtLeast(0L)
                }
            }
        }
        return count to totalBytes
    }

    private suspend fun computeSafFolderRecursiveStats(context: Context, rootSafUri: String): Pair<Int, Long> {
        var count = 0
        var totalBytes = 0L
        val baseUri = Uri.parse(rootSafUri)
        val rootDocId = runCatching {
            if (DocumentsContract.isDocumentUri(context, baseUri)) {
                DocumentsContract.getDocumentId(baseUri)
            } else {
                DocumentsContract.getTreeDocumentId(baseUri)
            }
        }.getOrNull() ?: return 0 to 0L

        val stack = ArrayDeque<String>()
        stack.add(rootDocId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        while (stack.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val docId = stack.removeLast()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(baseUri, docId)
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                    val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (c.moveToNext()) {
                        val childId = if (idIdx >= 0) c.getString(idIdx) else null
                        val name = if (nameIdx >= 0) c.getString(nameIdx) else null
                        if (childId.isNullOrBlank() || name == TRASH_DIR_NAME) continue
                        val mime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else null
                        count++
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            stack.add(childId)
                        } else if (sizeIdx >= 0 && !c.isNull(sizeIdx)) {
                            totalBytes += c.getLong(sizeIdx).coerceAtLeast(0L)
                        }
                    }
                }
            }
        }
        return count to totalBytes
    }

    private data class ImageMetaSnapshot(
        val width: Int?,
        val height: Int?,
        val cameraMakeModel: String?,
        val dateTaken: String?,
        val apertureIsoExposure: String?,
        val gpsCoordinates: String?,
        val orientationDegrees: Int
    )

    private fun readImageMetadata(context: Context, item: FileItem): ImageMetaSnapshot {
        var width: Int? = null
        var height: Int? = null
        var cameraMakeModel: String? = null
        var dateTaken: String? = null
        var apertureIsoExposure: String? = null
        var gpsCoordinates: String? = null
        var orientationDegrees = 0

        val exif = runCatching {
            val localFile = if (!item.path.startsWith("content://")) File(item.path) else null
            if (localFile != null && localFile.canRead()) {
                ExifInterface(localFile)
            } else {
                openReadableStream(context, item)?.use { ExifInterface(it) }
            }
        }.getOrNull()

        if (exif != null) {
            val w = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
            val h = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
            if (w > 0 && h > 0) {
                width = w
                height = h
            }
            orientationDegrees = exif.rotationDegrees

            val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
            val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
            cameraMakeModel = when {
                make.isEmpty() && model.isEmpty() -> null
                make.isEmpty() -> model
                model.isEmpty() -> make
                model.startsWith(make, ignoreCase = true) -> model
                else -> "$make $model"
            }

            val rawDate = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            dateTaken = rawDate?.trim()?.takeIf { it.isNotEmpty() }?.let { formatExifDateTime(it) }

            val exposureParts = ArrayList<String>(3)
            exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.toDoubleOrNull()?.let { fNum ->
                if (fNum > 0.0) {
                    val formatted = if (fNum % 1.0 == 0.0) {
                        String.format(Locale.US, "f/%.0f", fNum)
                    } else {
                        String.format(Locale.US, "f/%.1f", fNum)
                    }
                    exposureParts.add(formatted)
                }
            }
            exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.toDoubleOrNull()?.let { exp ->
                if (exp > 0.0) {
                    val expLabel = if (exp < 1.0) {
                        val denom = (1.0 / exp).roundToInt().coerceAtLeast(1)
                        "1/$denom s"
                    } else {
                        String.format(Locale.US, "%.1f s", exp)
                    }
                    exposureParts.add(expLabel)
                }
            }
            @Suppress("DEPRECATION")
            val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                ?: exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)
            if (!iso.isNullOrBlank()) {
                exposureParts.add("ISO ${iso.trim()}")
            }
            if (exposureParts.isNotEmpty()) {
                apertureIsoExposure = exposureParts.joinToString(" · ")
            }

            val latLong = exif.latLong
            if (latLong != null && latLong.size >= 2) {
                gpsCoordinates = String.format(Locale.US, "%.5f, %.5f", latLong[0], latLong[1])
            }
        }

        if (width == null || height == null) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                val localFile = if (!item.path.startsWith("content://")) File(item.path) else null
                if (localFile != null && localFile.canRead()) {
                    BitmapFactory.decodeFile(localFile.absolutePath, opts)
                } else {
                    openReadableStream(context, item)?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }
                }
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    width = opts.outWidth
                    height = opts.outHeight
                }
            }
        }

        return ImageMetaSnapshot(
            width = width,
            height = height,
            cameraMakeModel = cameraMakeModel,
            dateTaken = dateTaken,
            apertureIsoExposure = apertureIsoExposure,
            gpsCoordinates = gpsCoordinates,
            orientationDegrees = orientationDegrees
        )
    }

    private fun formatExifDateTime(raw: String): String {
        // Standard EXIF format is "YYYY:MM:DD HH:MM:SS"
        if (raw.length >= 19 && raw[4] == ':' && raw[7] == ':') {
            return "${raw.substring(0, 4)}-${raw.substring(5, 7)}-${raw.substring(8)}"
        }
        return raw
    }

    private data class MediaMetaSnapshot(
        val durationMs: Long?,
        val width: Int?,
        val height: Int?,
        val rotationDegrees: Int,
        val videoCodec: String?,
        val audioCodec: String?,
        val bitrateKbps: Int?
    )

    private fun readAudioVideoMetadata(context: Context, item: FileItem): MediaMetaSnapshot {
        var durationMs: Long? = null
        var width: Int? = null
        var height: Int? = null
        var rotationDegrees = 0
        var containerMime: String? = null
        var bitrateKbps: Int? = null

        val localFile = if (!item.path.startsWith("content://")) File(item.path) else null
        val contentUri = when {
            item.path.startsWith("content://") -> Uri.parse(item.path)
            !item.uriString.isNullOrBlank() -> Uri.parse(item.uriString)
            else -> null
        }

        val retriever = MediaMetadataRetriever()
        try {
            val configured = runCatching {
                when {
                    localFile != null && localFile.canRead() -> {
                        retriever.setDataSource(localFile.absolutePath)
                        true
                    }
                    contentUri != null -> {
                        retriever.setDataSource(context, contentUri)
                        true
                    }
                    else -> false
                }
            }.getOrDefault(false)

            if (configured) {
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.takeIf { it > 0L }
                bitrateKbps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                    ?.toLongOrNull()?.takeIf { it > 0L }?.let { (it / 1000L).toInt() }
                containerMime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)

                if (item.category == FileCategory.VIDEOS) {
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                    if (w != null && h != null && w > 0 && h > 0) {
                        width = w
                        height = h
                    }
                    rotationDegrees = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                        ?.toIntOrNull() ?: 0
                }
            }
        } finally {
            runCatching { retriever.release() }
        }

        var videoCodec: String? = null
        var audioCodec: String? = null
        val extractor = MediaExtractor()
        try {
            val extracted = runCatching {
                when {
                    localFile != null && localFile.canRead() -> {
                        extractor.setDataSource(localFile.absolutePath)
                        true
                    }
                    contentUri != null -> {
                        extractor.setDataSource(context, contentUri, null)
                        true
                    }
                    else -> false
                }
            }.getOrDefault(false)

            if (extracted) {
                for (i in 0 until extractor.trackCount) {
                    val format = runCatching { extractor.getTrackFormat(i) }.getOrNull() ?: continue
                    val mime = if (format.containsKey(MediaFormat.KEY_MIME)) {
                        format.getString(MediaFormat.KEY_MIME)
                    } else {
                        null
                    } ?: continue

                    if (mime.startsWith("video/") && videoCodec == null) {
                        videoCodec = readableCodecLabel(mime)
                    } else if (mime.startsWith("audio/") && audioCodec == null) {
                        audioCodec = readableCodecLabel(mime)
                    }
                }
            }
        } finally {
            runCatching { extractor.release() }
        }

        if (item.category == FileCategory.VIDEOS && videoCodec == null && !containerMime.isNullOrBlank()) {
            videoCodec = readableCodecLabel(containerMime)
        }
        if (item.category == FileCategory.AUDIO && audioCodec == null && !containerMime.isNullOrBlank()) {
            audioCodec = readableCodecLabel(containerMime)
        }

        return MediaMetaSnapshot(
            durationMs = durationMs,
            width = width,
            height = height,
            rotationDegrees = rotationDegrees,
            videoCodec = videoCodec,
            audioCodec = audioCodec,
            bitrateKbps = bitrateKbps
        )
    }

    private fun readableCodecLabel(mime: String): String = when (mime.lowercase(Locale.ROOT)) {
        "video/avc" -> "H.264 (AVC)"
        "video/hevc" -> "H.265 (HEVC)"
        "video/av01" -> "AV1"
        "video/x-vnd.on2.vp9" -> "VP9"
        "video/x-vnd.on2.vp8" -> "VP8"
        "video/mp4v-es" -> "MPEG-4"
        "video/3gpp" -> "H.263 (3GPP)"
        "audio/mp4a-latm", "audio/aac" -> "AAC"
        "audio/mpeg" -> "MP3"
        "audio/flac" -> "FLAC"
        "audio/opus" -> "Opus"
        "audio/vorbis" -> "Vorbis"
        "audio/raw", "audio/wav", "audio/x-wav" -> "PCM / WAV"
        "audio/ac3" -> "AC-3"
        "audio/eac3" -> "E-AC-3"
        "audio/3gpp", "audio/amr-wb" -> "AMR"
        else -> mime.substringAfter('/').uppercase(Locale.ROOT)
    }

    private fun openReadableStream(context: Context, item: FileItem): InputStream? {
        if (!item.path.startsWith("content://")) {
            val file = File(item.path)
            if (file.exists() && file.isFile && file.canRead()) {
                return runCatching { FileInputStream(file) }.getOrNull()
            }
        }
        val uriStr = when {
            item.path.startsWith("content://") -> item.path
            !item.uriString.isNullOrBlank() -> item.uriString
            else -> null
        }
        return uriStr?.let {
            runCatching { context.contentResolver.openInputStream(Uri.parse(it)) }.getOrNull()
        }
    }

    private fun ByteArray.toLowerHex(): String {
        val out = CharArray(size * 2)
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(out)
    }
}
