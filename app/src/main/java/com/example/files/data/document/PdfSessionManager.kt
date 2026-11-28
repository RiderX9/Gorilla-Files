package com.example.files.data.document

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.MemoryFile
import android.os.ParcelFileDescriptor
import android.system.Os
import android.util.LruCache
import android.util.SizeF
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.VaultRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

data class PdfSearchMatch(
    val pageIndex: Int,
    val normalizedRects: List<android.graphics.RectF>
)

class PdfDocumentSession(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    private val dispatchers: DispatcherProvider,
    private val onClosed: (() -> Unit)? = null
) : Closeable {

    private val renderMutex = Mutex()
    @Volatile
    private var closed = false

    // Cache up to ~32 MB of rendered PDF page bitmaps so scrolling 300+ pages never OOMs
    private val bitmapCache = object : LruCache<String, Bitmap>(32 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    private val aspectRatios = FloatArray(renderer.pageCount) { 1f / 1.414f }
    private val aspectLoaded = BooleanArray(renderer.pageCount)

    val pageCount: Int
        get() = renderer.pageCount

    suspend fun getPageWidthToHeightRatio(pageIndex: Int): Float {
        if (pageIndex !in 0 until pageCount) return 1f / 1.414f
        if (aspectLoaded[pageIndex]) return aspectRatios[pageIndex]
        return withContext(dispatchers.io) {
            renderMutex.withLock {
                if (closed) return@withLock 1f / 1.414f
                if (aspectLoaded[pageIndex]) return@withLock aspectRatios[pageIndex]
                renderer.openPage(pageIndex).use { page ->
                    val w = page.width.coerceAtLeast(1).toFloat()
                    val h = page.height.coerceAtLeast(1).toFloat()
                    val ratio = w / h
                    aspectRatios[pageIndex] = ratio
                    aspectLoaded[pageIndex] = true
                    ratio
                }
            }
        }
    }

    suspend fun renderPage(pageIndex: Int, requestedWidthPx: Int): Bitmap? {
        if (closed || pageIndex !in 0 until pageCount) return null
        // Bucket widths to 128px steps and cap at 2400px to avoid bitmapthrash and OOM during pinch-zoom
        val bucketWidth = ((requestedWidthPx.coerceIn(360, 2400) + 63) / 128 * 128).coerceIn(384, 2432)
        val cacheKey = "$pageIndex@$bucketWidth"
        bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        return withContext(dispatchers.io) {
            renderMutex.withLock {
                if (closed) return@withLock null
                bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return@withLock it }

                renderer.openPage(pageIndex).use { page ->
                    val pw = page.width.coerceAtLeast(1)
                    val ph = page.height.coerceAtLeast(1)
                    val ratio = pw.toFloat() / ph.toFloat()
                    aspectRatios[pageIndex] = ratio
                    aspectLoaded[pageIndex] = true

                    val bmpWidth = bucketWidth
                    val bmpHeight = (bmpWidth / ratio).toInt().coerceIn(64, 3400)
                    val bitmap = Bitmap.createBitmap(bmpWidth, bmpHeight, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmapCache.put(cacheKey, bitmap)
                    bitmap
                }
            }
        }
    }

    suspend fun searchText(query: String): List<PdfSearchMatch> {
        val trimmed = query.trim()
        if (closed || trimmed.isEmpty()) return emptyList()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return emptyList()
        return withContext(dispatchers.io) {
            renderMutex.withLock {
                if (closed) return@withLock emptyList()
                val matches = ArrayList<PdfSearchMatch>()
                for (i in 0 until pageCount) {
                    runCatching {
                        renderer.openPage(i).use { page ->
                            val w = page.width.coerceAtLeast(1).toFloat()
                            val h = page.height.coerceAtLeast(1).toFloat()
                            val pageMatches = page.searchText(trimmed)
                            for (match in pageMatches) {
                                val normalized = match.bounds.map { r ->
                                    android.graphics.RectF(
                                        (r.left / w).coerceIn(0f, 1f),
                                        (r.top / h).coerceIn(0f, 1f),
                                        (r.right / w).coerceIn(0f, 1f),
                                        (r.bottom / h).coerceIn(0f, 1f)
                                    )
                                }
                                if (normalized.isNotEmpty()) {
                                    matches.add(PdfSearchMatch(pageIndex = i, normalizedRects = normalized))
                                }
                            }
                        }
                    }
                }
                matches
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        bitmapCache.evictAll()
        runCatching { renderer.close() }
        runCatching { pfd.close() }
        onClosed?.invoke()
    }
}

@Singleton
class PdfSessionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vaultRepository: VaultRepository,
    private val dispatchers: DispatcherProvider
) {

    suspend fun openPdf(item: FileItem, password: String? = null): AppResult<DocumentContent> =
        withContext(dispatchers.io) {
            var pfd: ParcelFileDescriptor? = null
            var memoryCleanup: (() -> Unit)? = null
            try {
                if (item.isVaultItem && item.vaultId != null) {
                    val streamRes = vaultRepository.openDecryptedStream(item.vaultId)
                    if (streamRes is AppResult.Error) {
                        return@withContext AppResult.Error(streamRes.message)
                    }
                    val stream = (streamRes as AppResult.Success).data
                    val memPair = stream.use { createInMemoryParcelFd(it) }
                    pfd = memPair.first
                    memoryCleanup = memPair.second
                } else if (!item.uriString.isNullOrBlank() && item.uriString.startsWith("content://")) {
                    pfd = context.contentResolver.openFileDescriptor(Uri.parse(item.uriString), "r")
                } else {
                    val f = File(item.path)
                    if (!f.exists()) return@withContext AppResult.Error("PDF file not found")
                    pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
                }

                val descriptor = pfd ?: return@withContext AppResult.Error("Unable to open PDF descriptor")

                val renderer = if (Build.VERSION.SDK_INT >= 35 && !password.isNullOrEmpty()) {
                    val params = LoadParams.Builder().setPassword(password).build()
                    PdfRenderer(descriptor, params)
                } else {
                    PdfRenderer(descriptor)
                }

                val session = PdfDocumentSession(
                    pfd = descriptor,
                    renderer = renderer,
                    dispatchers = dispatchers,
                    onClosed = memoryCleanup
                )
                AppResult.Success(DocumentContent.Pdf(session = session, pageCount = session.pageCount))
            } catch (sec: SecurityException) {
                runCatching { pfd?.close() }
                memoryCleanup?.invoke()
                AppResult.Success(
                    DocumentContent.PdfPasswordRequired(
                        wrongPasswordAttempted = !password.isNullOrEmpty(),
                        supportsNativeUnlock = Build.VERSION.SDK_INT >= 35
                    )
                )
            } catch (t: Throwable) {
                runCatching { pfd?.close() }
                memoryCleanup?.invoke()
                AppResult.Error(t.message ?: "This PDF couldn’t be opened.", t)
            }
        }

    /**
     * Writes an encrypted vault stream into an anonymous RAM-backed file descriptor (`memfd_create` on API 30+,
     * `MemoryFile` ashmem on API 26–29) so `PdfRenderer` receives a seekable `ParcelFileDescriptor` with
     * ZERO plaintext bytes ever touching persistent storage.
     */
    private fun createInMemoryParcelFd(input: InputStream): Pair<ParcelFileDescriptor, () -> Unit> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val rawFd: FileDescriptor = Os.memfd_create("vault_pdf", 0)
            FileOutputStream(rawFd).use { out ->
                input.copyTo(out, bufferSize = 64 * 1024)
                out.flush()
            }
            Os.lseek(rawFd, 0L, android.system.OsConstants.SEEK_SET)
            val dupPfd = ParcelFileDescriptor.dup(rawFd)
            runCatching { Os.close(rawFd) }
            return dupPfd to {}
        } else {
            val bytes = input.readBytes()
            val memoryFile = MemoryFile("vault_pdf", bytes.size.coerceAtLeast(1))
            memoryFile.writeBytes(bytes, 0, 0, bytes.size)
            val getFdMethod = MemoryFile::class.java.getDeclaredMethod("getFileDescriptor")
            getFdMethod.isAccessible = true
            val rawFd = getFdMethod.invoke(memoryFile) as FileDescriptor
            val dupPfd = ParcelFileDescriptor.dup(rawFd)
            return dupPfd to { runCatching { memoryFile.close() } }
        }
    }
}
