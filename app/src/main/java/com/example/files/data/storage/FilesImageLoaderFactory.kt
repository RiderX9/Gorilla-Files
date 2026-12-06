package com.example.files.data.storage

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfRenderer
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.Options
import coil3.size.pxOrElse
import coil3.svg.SvgDecoder
import coil3.video.VideoFrameDecoder
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.InstalledAppInfo
import com.example.files.domain.repository.RootRepository
import com.example.files.domain.repository.VaultRepository
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.Path.Companion.toOkioPath
import okio.buffer
import okio.source
import java.io.ByteArrayInputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Singleton
class FilesImageLoaderFactory @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vaultRepository: Lazy<VaultRepository>,
    private val rootRepository: Lazy<RootRepository>,
    private val dispatchers: DispatcherProvider
) {

    private companion object {
        const val MEMORY_CACHE_MAX_PERCENT = 0.20
        const val DISK_CACHE_MAX_BYTES = 128L * 1024L * 1024L
        const val DISK_CACHE_FOLDER = "image_thumbs"
        const val PERSISTENT_THUMB_FOLDER = "thumb_cache"
        const val MAX_VAULT_MEDIA_THUMB_BYTES = 48L * 1024L * 1024L

        fun cachedThumbFile(context: Context, subDir: String, key: String, ext: String): File {
            val hash = key.hashCode().toUInt().toString(16) + "_" + key.length
            return File(File(context.cacheDir, "$PERSISTENT_THUMB_FOLDER/$subDir"), "$hash.$ext")
        }

        fun sourceFromCachedThumb(
            file: File,
            mimeType: String,
            options: Options
        ): SourceFetchResult? {
            if (!file.exists() || file.length() <= 0L) return null
            return SourceFetchResult(
                source = ImageSource(file = file.toOkioPath(), fileSystem = options.fileSystem),
                mimeType = mimeType,
                dataSource = DataSource.DISK
            )
        }

        fun persistThumbAndReturnSource(
            file: File,
            bitmap: Bitmap,
            format: Bitmap.CompressFormat,
            quality: Int,
            mimeType: String,
            options: Options
        ): FetchResult {
            val saved = runCatching {
                file.parentFile?.let { if (!it.exists()) it.mkdirs() }
                val tmp = File(file.parentFile, "${file.name}.tmp")
                tmp.outputStream().use { out ->
                    bitmap.compress(format, quality, out)
                }
                if (tmp.length() > 0L) {
                    tmp.renameTo(file)
                } else {
                    tmp.delete()
                }
                file.exists() && file.length() > 0L
            }.getOrDefault(false)
            return if (saved) {
                SourceFetchResult(
                    source = ImageSource(file = file.toOkioPath(), fileSystem = options.fileSystem),
                    mimeType = mimeType,
                    dataSource = DataSource.DISK
                )
            } else {
                ImageFetchResult(
                    image = bitmap.asImage(),
                    isSampled = true,
                    dataSource = DataSource.DISK
                )
            }
        }
    }

    private val pdfRenderMutex = Mutex()

    fun create(): ImageLoader {
        return ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, MEMORY_CACHE_MAX_PERCENT)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve(DISK_CACHE_FOLDER).toOkioPath())
                    .maxSizeBytes(DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .components {
                add(Keyer<InstalledAppInfo> { data, _ ->
                    "app:${data.packageName}:${data.versionCode}:${data.lastUpdateMs}"
                })
                add(Keyer<FileItem> { data, options ->
                    if (data.isDirectory) return@Keyer null
                    val w = options.size.width.pxOrElse { 256 }
                    val h = options.size.height.pxOrElse { 256 }
                    if (data.isVaultItem && data.vaultId != null) {
                        "vault:${data.vaultId}:${data.lastModifiedMs}:${w}x${h}"
                    } else {
                        "file:${data.path}:${data.lastModifiedMs}:${data.sizeBytes}:${w}x${h}"
                    }
                })

                add(InstalledAppIconFetcher.Factory(context, dispatchers))
                add(FileItemThumbnailFetcher.Factory(context, vaultRepository, rootRepository, dispatchers, pdfRenderMutex))

                add(VideoFrameDecoder.Factory())
                add(SvgDecoder.Factory())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()
    }

    private class InstalledAppIconFetcher(
        private val context: Context,
        private val dispatchers: DispatcherProvider,
        private val data: InstalledAppInfo,
        private val options: Options
    ) : Fetcher {

        override suspend fun fetch(): FetchResult? = withContext(dispatchers.io) {
            val targetPx = resolveTargetDimension(options, defaultPx = 384, maxPx = 512)
            val cacheKey = "${data.packageName}|${data.versionCode}|${data.lastUpdateMs}|$targetPx"
            val cachedFile = cachedThumbFile(context, "app_icons", cacheKey, "png")
            sourceFromCachedThumb(cachedFile, "image/png", options)?.let { return@withContext it }

            val pm = context.packageManager
            val drawable = runCatching {
                pm.getApplicationIcon(data.packageName)
            }.getOrElse {
                val apkPath = data.sourceApkPath
                if (!apkPath.isNullOrBlank()) {
                    loadArchiveApkDrawable(pm, apkPath)
                } else {
                    null
                }
            } ?: return@withContext null

            val bitmap = renderDrawableToBitmap(drawable, targetPx)
            persistThumbAndReturnSource(
                file = cachedFile,
                bitmap = bitmap,
                format = Bitmap.CompressFormat.PNG,
                quality = 100,
                mimeType = "image/png",
                options = options
            )
        }

        class Factory(
            private val context: Context,
            private val dispatchers: DispatcherProvider
        ) : Fetcher.Factory<InstalledAppInfo> {
            override fun create(
                data: InstalledAppInfo,
                options: Options,
                imageLoader: ImageLoader
            ): Fetcher = InstalledAppIconFetcher(context, dispatchers, data, options)
        }
    }

    private class FileItemThumbnailFetcher(
        private val context: Context,
        private val vaultRepository: Lazy<VaultRepository>,
        private val rootRepository: Lazy<RootRepository>,
        private val dispatchers: DispatcherProvider,
        private val pdfRenderMutex: Mutex,
        private val data: FileItem,
        private val options: Options
    ) : Fetcher {

        override suspend fun fetch(): FetchResult? = withContext(dispatchers.io) {
            try {
                if (data.isVaultItem && data.vaultId != null) {
                    return@withContext fetchVaultItem(data.vaultId)
                }
                if (data.category == FileCategory.APPS && data.name.endsWith(".apk", ignoreCase = true)) {
                    return@withContext fetchApkIcon()
                }
                if (data.name.endsWith(".pdf", ignoreCase = true) || data.mimeType == "application/pdf") {
                    return@withContext fetchPdfFirstPage()
                }
                if (data.category == FileCategory.AUDIO) {
                    return@withContext fetchAudioEmbeddedArt()
                }
                if (data.category == FileCategory.VIDEOS) {
                    return@withContext fetchVideoFrame()
                }
                if (data.category == FileCategory.IMAGES) {
                    return@withContext fetchRegularImageSource()
                }
                null
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }

        private suspend fun fetchVaultItem(vaultId: Long): FetchResult? {
            val streamResult = vaultRepository.get().openDecryptedStream(vaultId)
            val stream = (streamResult as? AppResult.Success)?.data ?: return null

            return when {
                data.category == FileCategory.IMAGES -> {
                    val isSvg = data.name.endsWith(".svg", ignoreCase = true) ||
                        data.mimeType == "image/svg+xml"
                    val bytes = stream.use { it.readBytes() }
                    if (bytes.isEmpty()) return null
                    if (isSvg) {
                        val buffer = Buffer().write(bytes)
                        bytes.fill(0)
                        SourceFetchResult(
                            source = ImageSource(
                                source = buffer,
                                fileSystem = options.fileSystem
                            ),
                            mimeType = "image/svg+xml",
                            dataSource = DataSource.MEMORY
                        )
                    } else {
                        try {
                            val targetPx = resolveTargetDimension(options, defaultPx = 768, maxPx = 2048)
                            val (bitmap, sampled) = decodeSampledBitmapWithExif(bytes, targetPx)
                                ?: return null
                            ImageFetchResult(
                                image = bitmap.asImage(),
                                isSampled = sampled,
                                dataSource = DataSource.MEMORY
                            )
                        } finally {
                            bytes.fill(0)
                        }
                    }
                }

                data.name.endsWith(".pdf", ignoreCase = true) || data.mimeType == "application/pdf" -> {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                        runCatching { stream.close() }
                        return null
                    }
                    val bytes = stream.use { it.readBytes() }
                    if (bytes.isEmpty()) return null
                    try {
                        val targetPx = resolveTargetDimension(options, defaultPx = 256, maxPx = 768)
                        val bitmap = renderPdfFromRamMemfd(bytes, targetPx) ?: return null
                        ImageFetchResult(
                            image = bitmap.asImage(),
                            isSampled = true,
                            dataSource = DataSource.MEMORY
                        )
                    } finally {
                        bytes.fill(0)
                    }
                }

                (data.category == FileCategory.AUDIO || data.category == FileCategory.VIDEOS) &&
                    data.sizeBytes in 1L..MAX_VAULT_MEDIA_THUMB_BYTES -> {
                    val bytes = stream.use { it.readBytes() }
                    if (bytes.isEmpty()) return null
                    try {
                        val targetPx = resolveTargetDimension(options, defaultPx = 256, maxPx = 512)
                        val bitmap = extractMediaBitmapFromRam(
                            bytes = bytes,
                            isVideo = data.category == FileCategory.VIDEOS,
                            targetPx = targetPx
                        ) ?: return null
                        ImageFetchResult(
                            image = bitmap.asImage(),
                            isSampled = true,
                            dataSource = DataSource.MEMORY
                        )
                    } finally {
                        bytes.fill(0)
                    }
                }

                else -> {
                    runCatching { stream.close() }
                    null
                }
            }
        }

        @RequiresApi(Build.VERSION_CODES.R)
        private suspend fun renderPdfFromRamMemfd(bytes: ByteArray, targetPx: Int): Bitmap? {
            val rawFd = Os.memfd_create("vault_pdf_thumb", 0)
            val pfd: ParcelFileDescriptor = try {
                var written = 0
                while (written < bytes.size) {
                    val n = Os.write(rawFd, bytes, written, bytes.size - written)
                    if (n <= 0) break
                    written += n
                }
                Os.lseek(rawFd, 0L, OsConstants.SEEK_SET)
                ParcelFileDescriptor.dup(rawFd)
            } finally {
                runCatching { Os.close(rawFd) }
            }

            return pfd.use { descriptor ->
                renderPdfDescriptorFirstPage(descriptor, targetPx)
            }
        }

        private fun extractMediaBitmapFromRam(
            bytes: ByteArray,
            isVideo: Boolean,
            targetPx: Int
        ): Bitmap? {
            val retriever = MediaMetadataRetriever()
            try {
                val memSource = object : MediaDataSource() {
                    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                        if (position < 0L || position >= bytes.size) return -1
                        val available = (bytes.size - position.toInt()).coerceAtLeast(0)
                        if (available == 0) return -1
                        val toCopy = min(size, available)
                        System.arraycopy(bytes, position.toInt(), buffer, offset, toCopy)
                        return toCopy
                    }

                    override fun getSize(): Long = bytes.size.toLong()
                    override fun close() = Unit
                }
                retriever.setDataSource(memSource)
                return if (isVideo) {
                    extractScaledVideoFrame(retriever, targetPx)
                } else {
                    val art = retriever.embeddedPicture ?: return null
                    if (art.isEmpty()) return null
                    decodeSampledBitmapWithExif(art, targetPx)?.first
                }
            } finally {
                runCatching { retriever.release() }
            }
        }

        private fun fetchApkIcon(): FetchResult? {
            if (data.path.startsWith("content://")) return null
            val apkFile = File(data.path)
            if (!apkFile.exists() || !apkFile.canRead()) return null
            val targetPx = resolveTargetDimension(options, defaultPx = 384, maxPx = 512)
            val cacheKey = "${data.path}|${data.lastModifiedMs}|${data.sizeBytes}|$targetPx"
            val cachedFile = cachedThumbFile(context, "apk_icons", cacheKey, "png")
            sourceFromCachedThumb(cachedFile, "image/png", options)?.let { return it }

            val drawable = loadArchiveApkDrawable(context.packageManager, apkFile.absolutePath)
                ?: return null
            val bitmap = renderDrawableToBitmap(drawable, targetPx)
            return persistThumbAndReturnSource(
                file = cachedFile,
                bitmap = bitmap,
                format = Bitmap.CompressFormat.PNG,
                quality = 100,
                mimeType = "image/png",
                options = options
            )
        }

        private suspend fun fetchPdfFirstPage(): FetchResult? {
            val targetPx = resolveTargetDimension(options, defaultPx = 256, maxPx = 768)
            val cacheKey = "${data.path}|${data.lastModifiedMs}|${data.sizeBytes}|$targetPx"
            val cachedFile = cachedThumbFile(context, "pdf_thumbs", cacheKey, "jpg")
            sourceFromCachedThumb(cachedFile, "image/jpeg", options)?.let { return it }

            val pfd = openReadOnlyDescriptor() ?: return null
            val bitmap = pfd.use { descriptor ->
                renderPdfDescriptorFirstPage(descriptor, targetPx)
            } ?: return null

            return persistThumbAndReturnSource(
                file = cachedFile,
                bitmap = bitmap,
                format = Bitmap.CompressFormat.JPEG,
                quality = 90,
                mimeType = "image/jpeg",
                options = options
            )
        }

        private suspend fun renderPdfDescriptorFirstPage(
            descriptor: ParcelFileDescriptor,
            targetPx: Int
        ): Bitmap? = pdfRenderMutex.withLock {
            PdfRenderer(descriptor).use { renderer ->
                if (renderer.pageCount <= 0) return@withLock null
                renderer.openPage(0).use { page ->
                    val pageW = page.width.coerceAtLeast(1)
                    val pageH = page.height.coerceAtLeast(1)
                    val scale = targetPx.toFloat() / max(pageW, pageH).toFloat()
                    val dstW = (pageW * scale).roundToInt().coerceAtLeast(1)
                    val dstH = (pageH * scale).roundToInt().coerceAtLeast(1)

                    val bitmap = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }

        private fun fetchAudioEmbeddedArt(): FetchResult? {
            val targetPx = resolveTargetDimension(options, defaultPx = 256, maxPx = 512)
            val cacheKey = "${data.path}|${data.lastModifiedMs}|${data.sizeBytes}|$targetPx"
            val cachedFile = cachedThumbFile(context, "audio_art", cacheKey, "jpg")
            sourceFromCachedThumb(cachedFile, "image/jpeg", options)?.let { return it }

            val retriever = MediaMetadataRetriever()
            try {
                if (!configureRetrieverSource(retriever)) return null
                val artBytes = retriever.embeddedPicture ?: return null
                if (artBytes.isEmpty()) return null
                val (bitmap, _) = decodeSampledBitmapWithExif(artBytes, targetPx)
                    ?: return null
                return persistThumbAndReturnSource(
                    file = cachedFile,
                    bitmap = bitmap,
                    format = Bitmap.CompressFormat.JPEG,
                    quality = 90,
                    mimeType = "image/jpeg",
                    options = options
                )
            } finally {
                runCatching { retriever.release() }
            }
        }

        private fun fetchVideoFrame(): FetchResult? {
            val targetPx = resolveTargetDimension(options, defaultPx = 512, maxPx = 1024)
            val thumbDir = File(context.cacheDir, "video_thumbs")
            val cacheKey = "${data.path}|${data.lastModifiedMs}|${data.sizeBytes}|$targetPx".hashCode().toUInt().toString(16)
            val cachedFile = File(thumbDir, "$cacheKey.jpg")
            sourceFromCachedThumb(cachedFile, "image/jpeg", options)?.let { return it }

            val retriever = MediaMetadataRetriever()
            try {
                if (!configureRetrieverSource(retriever)) return null
                val frame = extractScaledVideoFrame(retriever, targetPx) ?: return null
                return persistThumbAndReturnSource(
                    file = cachedFile,
                    bitmap = frame,
                    format = Bitmap.CompressFormat.JPEG,
                    quality = 92,
                    mimeType = "image/jpeg",
                    options = options
                )
            } finally {
                runCatching { retriever.release() }
            }
        }

        private fun fetchRegularImageSource(): FetchResult? {
            val cleanMime = data.mimeType.takeIf {
                it.isNotBlank() && it != "application/octet-stream"
            }

            if (!data.path.startsWith("content://")) {
                val file = File(data.path)
                if (file.exists() && file.isFile && file.canRead()) {
                    val reqW = options.size.width.pxOrElse { 0 }
                    val reqH = options.size.height.pxOrElse { 0 }
                    val maxReq = max(reqW, reqH)
                    val lower = data.name.lowercase()
                    val isAnimatedOrVector = lower.endsWith(".gif") || lower.endsWith(".svg") ||
                        cleanMime == "image/gif" || cleanMime == "image/svg+xml"
                    if (maxReq in 1..1024 && !isAnimatedOrVector) {
                        val usePng = lower.endsWith(".png") || lower.endsWith(".webp")
                        val ext = if (usePng) "png" else "jpg"
                        val thumbMime = if (usePng) "image/png" else "image/jpeg"
                        val cacheKey = "${data.path}|${data.lastModifiedMs}|${data.sizeBytes}|$maxReq"
                        val cachedFile = cachedThumbFile(context, "img_thumbs", cacheKey, ext)
                        sourceFromCachedThumb(cachedFile, thumbMime, options)?.let { return it }

                        val rawBytes = runCatching {
                            if (file.length() <= 40L * 1024L * 1024L) file.readBytes() else null
                        }.getOrNull()
                        if (rawBytes != null && rawBytes.isNotEmpty()) {
                            val decoded = decodeSampledBitmapWithExif(rawBytes, maxReq)
                            if (decoded != null) {
                                return persistThumbAndReturnSource(
                                    file = cachedFile,
                                    bitmap = decoded.first,
                                    format = if (usePng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                                    quality = if (usePng) 100 else 88,
                                    mimeType = thumbMime,
                                    options = options
                                )
                            }
                        }
                    }

                    return SourceFetchResult(
                        source = ImageSource(
                            file = file.toOkioPath(),
                            fileSystem = options.fileSystem
                        ),
                        mimeType = cleanMime,
                        dataSource = DataSource.DISK
                    )
                }
                val rootStream = rootRepository.get().openRootInputStream(data.path)
                if (rootStream != null) {
                    return SourceFetchResult(
                        source = ImageSource(
                            source = rootStream.source().buffer(),
                            fileSystem = options.fileSystem
                        ),
                        mimeType = cleanMime,
                        dataSource = DataSource.DISK
                    )
                }
            }

            val fallbackUriStr = when {
                data.path.startsWith("content://") -> data.path
                !data.uriString.isNullOrBlank() -> data.uriString
                else -> null
            } ?: return null

            val inputStream = context.contentResolver.openInputStream(Uri.parse(fallbackUriStr))
                ?: return null
            val bufferedSource = inputStream.source().buffer()
            return SourceFetchResult(
                source = ImageSource(
                    source = bufferedSource,
                    fileSystem = options.fileSystem
                ),
                mimeType = cleanMime,
                dataSource = DataSource.DISK
            )
        }

        private fun openReadOnlyDescriptor(): ParcelFileDescriptor? {
            if (!data.path.startsWith("content://")) {
                val file = File(data.path)
                if (file.exists() && file.isFile && file.canRead()) {
                    val pfd = runCatching {
                        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    }.getOrNull()
                    if (pfd != null) return pfd
                }
            }
            val uriStr = when {
                data.path.startsWith("content://") -> data.path
                !data.uriString.isNullOrBlank() -> data.uriString
                else -> null
            } ?: return null
            return runCatching {
                context.contentResolver.openFileDescriptor(Uri.parse(uriStr), "r")
            }.getOrNull()
        }

        private fun configureRetrieverSource(retriever: MediaMetadataRetriever): Boolean {
            if (!data.path.startsWith("content://")) {
                val file = File(data.path)
                if (file.exists() && file.isFile && file.canRead()) {
                    val ok = runCatching {
                        retriever.setDataSource(file.absolutePath)
                        true
                    }.getOrDefault(false)
                    if (ok) return true
                }
                val rootChannel = rootRepository.get().openRootChannel(data.path)
                if (rootChannel != null) {
                    val ok = runCatching {
                        val size = rootChannel.size()
                        retriever.setDataSource(object : MediaDataSource() {
                            override fun getSize(): Long = size
                            override fun readAt(position: Long, buffer: ByteArray, offset: Int, sizeToRead: Int): Int {
                                if (position >= size) return -1
                                rootChannel.position(position)
                                val buf = java.nio.ByteBuffer.wrap(buffer, offset, sizeToRead)
                                return rootChannel.read(buf)
                            }
                            override fun close() {
                                runCatching { rootChannel.close() }
                            }
                        })
                        true
                    }.getOrElse {
                        runCatching { rootChannel.close() }
                        false
                    }
                    if (ok) return true
                }
            }
            val uriStr = when {
                data.path.startsWith("content://") -> data.path
                !data.uriString.isNullOrBlank() -> data.uriString
                else -> null
            } ?: return false
            return runCatching {
                retriever.setDataSource(context, Uri.parse(uriStr))
                true
            }.getOrDefault(false)
        }

        class Factory(
            private val context: Context,
            private val vaultRepository: Lazy<VaultRepository>,
            private val rootRepository: Lazy<RootRepository>,
            private val dispatchers: DispatcherProvider,
            private val pdfRenderMutex: Mutex
        ) : Fetcher.Factory<FileItem> {
            override fun create(
                data: FileItem,
                options: Options,
                imageLoader: ImageLoader
            ): Fetcher? {
                if (data.isDirectory) return null
                val supported = data.isVaultItem ||
                    data.category == FileCategory.IMAGES ||
                    data.category == FileCategory.VIDEOS ||
                    data.category == FileCategory.AUDIO ||
                    data.category == FileCategory.APPS ||
                    data.name.endsWith(".pdf", ignoreCase = true) ||
                    data.mimeType == "application/pdf"
                if (!supported) return null
                return FileItemThumbnailFetcher(
                    context = context,
                    vaultRepository = vaultRepository,
                    rootRepository = rootRepository,
                    dispatchers = dispatchers,
                    pdfRenderMutex = pdfRenderMutex,
                    data = data,
                    options = options
                )
            }
        }
    }
}

private fun resolveTargetDimension(options: Options, defaultPx: Int, maxPx: Int): Int {
    val w = options.size.width.pxOrElse { defaultPx }
    val h = options.size.height.pxOrElse { defaultPx }
    return max(w, h).coerceIn(64, maxPx)
}

private fun loadArchiveApkDrawable(pm: PackageManager, apkPath: String): Drawable? {
    return runCatching {
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkPath, 0)
        }
        val appInfo = pkgInfo?.applicationInfo ?: return@runCatching null
        appInfo.sourceDir = apkPath
        appInfo.publicSourceDir = apkPath
        appInfo.loadIcon(pm)
    }.getOrNull()
}

private fun renderDrawableToBitmap(drawable: Drawable, targetPx: Int): Bitmap {
    if (drawable is BitmapDrawable) {
        val existing = drawable.bitmap
        if (existing != null && !existing.isRecycled && existing.width > 0 && existing.height > 0) {
            return existing
        }
    }
    val intrinsicW = drawable.intrinsicWidth.takeIf { it > 0 } ?: targetPx
    val intrinsicH = drawable.intrinsicHeight.takeIf { it > 0 } ?: targetPx
    val scale = min(1f, targetPx.toFloat() / max(intrinsicW, intrinsicH).toFloat())
    val width = (intrinsicW * scale).roundToInt().coerceAtLeast(1)
    val height = (intrinsicH * scale).roundToInt().coerceAtLeast(1)

    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && drawable is AdaptiveIconDrawable) {
        // Draw adaptive icon layers without the system circular mask so the icon's background fills the full card.
        // Standard adaptive icons use 108dp total with a 72dp inner safe zone -> expand bounds by 25% on each side.
        val insetW = (width * 0.25f).roundToInt()
        val insetH = (height * 0.25f).roundToInt()
        drawable.background?.let { bg ->
            bg.setBounds(-insetW, -insetH, width + insetW, height + insetH)
            bg.draw(canvas)
        }
        drawable.foreground?.let { fg ->
            fg.setBounds(-insetW, -insetH, width + insetW, height + insetH)
            fg.draw(canvas)
        }
    } else {
        drawable.setBounds(0, 0, width, height)
        drawable.draw(canvas)
    }
    return bitmap
}

private fun decodeSampledBitmapWithExif(bytes: ByteArray, targetPx: Int): Pair<Bitmap, Boolean>? {
    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
    val srcW = boundsOpts.outWidth
    val srcH = boundsOpts.outHeight
    if (srcW <= 0 || srcH <= 0) return null

    var sampleSize = 1
    while ((srcW / (sampleSize * 2)) >= targetPx && (srcH / (sampleSize * 2)) >= targetPx) {
        sampleSize *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null

    val exif = runCatching { ExifInterface(ByteArrayInputStream(bytes)) }.getOrNull()
    val rotation = exif?.rotationDegrees ?: 0
    val isFlipped = exif?.isFlipped == true

    if (rotation == 0 && !isFlipped) {
        return decoded to (sampleSize > 1)
    }

    val matrix = Matrix()
    if (isFlipped) {
        matrix.postScale(-1f, 1f)
    }
    if (rotation != 0) {
        matrix.postRotate(rotation.toFloat())
    }
    val transformed = runCatching {
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    }.getOrDefault(decoded)
    if (transformed !== decoded) {
        decoded.recycle()
    }
    return transformed to (sampleSize > 1)
}

private fun extractScaledVideoFrame(retriever: MediaMetadataRetriever, targetPx: Int): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
        val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
        val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        if (rawW != null && rawH != null && rawW > 0 && rawH > 0) {
            val dispW = if (rot == 90 || rot == 270) rawH else rawW
            val dispH = if (rot == 90 || rot == 270) rawW else rawH
            val scale = min(1f, targetPx.toFloat() / max(dispW, dispH).toFloat())
            val dstW = (dispW * scale).roundToInt().coerceAtLeast(1)
            val dstH = (dispH * scale).roundToInt().coerceAtLeast(1)
            val scaled = runCatching {
                retriever.getScaledFrameAtTime(
                    -1L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    dstW,
                    dstH
                )
            }.getOrNull()
            if (scaled != null) return scaled
        }
    }

    val fullFrame = runCatching {
        retriever.getFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    }.getOrNull() ?: return null

    val maxDim = max(fullFrame.width, fullFrame.height)
    if (maxDim <= targetPx || maxDim <= 0) return fullFrame

    val scale = targetPx.toFloat() / maxDim.toFloat()
    val dstW = (fullFrame.width * scale).roundToInt().coerceAtLeast(1)
    val dstH = (fullFrame.height * scale).roundToInt().coerceAtLeast(1)
    val scaled = runCatching {
        Bitmap.createScaledBitmap(fullFrame, dstW, dstH, true)
    }.getOrDefault(fullFrame)
    if (scaled !== fullFrame) {
        fullFrame.recycle()
    }
    return scaled
}
