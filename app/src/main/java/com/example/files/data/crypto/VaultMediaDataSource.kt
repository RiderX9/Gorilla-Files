package com.example.files.data.crypto

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import com.example.files.core.common.AppResult
import com.example.files.domain.repository.RootRepository
import com.example.files.domain.repository.VaultRepository
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.runBlocking
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/**
 * Media3 [DataSource] that streams decrypted Private Vault media (`vault://<vaultId>`)
 * directly in memory from Tink's streaming AEAD cipher with zero temporary files on disk.
 */
@OptIn(UnstableApi::class)
class VaultMediaDataSource(
    private val vaultRepository: VaultRepository
) : BaseDataSource(/* isNetwork = */ false) {

    private var currentUri: Uri? = null
    private var decryptedStream: InputStream? = null
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        currentUri = uri
        transferInitializing(dataSpec)

        val vaultId = parseVaultId(uri)
            ?: throw DataSourceException(
                IllegalArgumentException("Invalid vault media URI: $uri"),
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
            )

        val streamResult = runBlocking {
            vaultRepository.openDecryptedStream(vaultId)
        }
        val stream = when (streamResult) {
            is AppResult.Success -> streamResult.data
            is AppResult.Error -> throw DataSourceException(
                streamResult.cause ?: IOException(streamResult.message),
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED
            )
        }
        decryptedStream = stream

        try {
            val totalPlainSize: Long? = (stream as? SeekableDecryptingInputStream)?.plaintextSize
            if (totalPlainSize != null && dataSpec.position > totalPlainSize) {
                throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            }

            if (dataSpec.position > 0L) {
                if (stream is SeekableDecryptingInputStream) {
                    stream.seekTo(dataSpec.position)
                } else {
                    skipFully(stream, dataSpec.position)
                }
            }

            bytesRemaining = when {
                dataSpec.length != C.LENGTH_UNSET.toLong() -> {
                    if (totalPlainSize != null) {
                        min(dataSpec.length, (totalPlainSize - dataSpec.position).coerceAtLeast(0L))
                    } else {
                        dataSpec.length
                    }
                }
                totalPlainSize != null -> (totalPlainSize - dataSpec.position).coerceAtLeast(0L)
                else -> C.LENGTH_UNSET.toLong()
            }
        } catch (e: IOException) {
            closeQuietly()
            throw e
        } catch (t: Throwable) {
            closeQuietly()
            throw DataSourceException(t, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }

        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val stream = decryptedStream ?: return C.RESULT_END_OF_INPUT
        val bytesToRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            min(bytesRemaining, length.toLong()).toInt()
        }

        val bytesRead = try {
            stream.read(buffer, offset, bytesToRead)
        } catch (e: IOException) {
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }

        if (bytesRead == -1) {
            if (bytesRemaining != C.LENGTH_UNSET.toLong() && bytesRemaining > 0L) {
                throw DataSourceException(
                    EOFException("Unexpected end of decrypted vault stream"),
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED
                )
            }
            return C.RESULT_END_OF_INPUT
        }

        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= bytesRead.toLong()
        }
        bytesTransferred(bytesRead)
        return bytesRead
    }

    override fun getUri(): Uri? = currentUri

    @Throws(IOException::class)
    override fun close() {
        currentUri = null
        try {
            decryptedStream?.close()
        } catch (e: IOException) {
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        } finally {
            decryptedStream = null
            bytesRemaining = 0L
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    private fun closeQuietly() {
        runCatching { decryptedStream?.close() }
        decryptedStream = null
        currentUri = null
        bytesRemaining = 0L
    }

    @Throws(IOException::class)
    private fun skipFully(stream: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val discardBuffer = ByteArray(16_384)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = stream.read(discardBuffer, 0, min(remaining, discardBuffer.size.toLong()).toInt())
                if (read < 0) {
                    discardBuffer.fill(0)
                    throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
                }
                remaining -= read.toLong()
            }
        }
        discardBuffer.fill(0)
    }

    companion object {
        const val VAULT_SCHEME: String = "vault"

        fun buildVaultUri(vaultId: Long): Uri = Uri.parse("$VAULT_SCHEME://$vaultId")

        fun parseVaultId(uri: Uri): Long? {
            if (!uri.scheme.equals(VAULT_SCHEME, ignoreCase = true)) return null
            uri.host?.toLongOrNull()?.let { return it }
            uri.authority?.toLongOrNull()?.let { return it }
            uri.lastPathSegment?.toLongOrNull()?.let { return it }
            return uri.schemeSpecificPart
                ?.trimStart('/')
                ?.substringBefore('/')
                ?.toLongOrNull()
        }
    }
}

/**
 * [DataSource.Factory] routing `vault://<vaultId>` URIs to [VaultMediaDataSource] and
 * delegating all standard `file://` / `content://` URIs to [DefaultDataSource.Factory].
 */
@OptIn(UnstableApi::class)
@Singleton
class VaultMediaDataSourceFactory @Inject constructor(
    @ApplicationContext context: Context,
    private val vaultRepository: Lazy<VaultRepository>,
    private val rootRepository: Lazy<RootRepository>
) : DataSource.Factory {

    private val defaultDataSourceFactory = DefaultDataSource.Factory(context)

    override fun createDataSource(): DataSource =
        RoutingVaultDataSource(
            defaultDataSourceFactory = defaultDataSourceFactory,
            vaultRepository = vaultRepository,
            rootRepository = rootRepository
        )

    private class RoutingVaultDataSource(
        private val defaultDataSourceFactory: DefaultDataSource.Factory,
        private val vaultRepository: Lazy<VaultRepository>,
        private val rootRepository: Lazy<RootRepository>
    ) : DataSource {

        private val transferListeners = ArrayList<TransferListener>(1)
        private var activeDataSource: DataSource? = null
        private var vaultDataSource: VaultMediaDataSource? = null
        private var rootDataSource: RootFileDataSource? = null
        private var standardDataSource: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            if (!transferListeners.contains(transferListener)) {
                transferListeners.add(transferListener)
            }
            vaultDataSource?.addTransferListener(transferListener)
            rootDataSource?.addTransferListener(transferListener)
            standardDataSource?.addTransferListener(transferListener)
        }

        @Throws(IOException::class)
        override fun open(dataSpec: DataSpec): Long {
            val isVaultUri = dataSpec.uri.scheme.equals(
                VaultMediaDataSource.VAULT_SCHEME,
                ignoreCase = true
            )
            val rootPath = if (!isVaultUri && dataSpec.uri.scheme.equals("file", ignoreCase = true)) {
                dataSpec.uri.path?.takeIf { path -> !File(path).canRead() }
            } else {
                null
            }
            val target = when {
                isVaultUri -> {
                    vaultDataSource ?: VaultMediaDataSource(vaultRepository.get()).also { created ->
                        transferListeners.forEach(created::addTransferListener)
                        vaultDataSource = created
                    }
                }
                rootPath != null -> {
                    rootDataSource ?: RootFileDataSource(rootRepository.get()).also { created ->
                        transferListeners.forEach(created::addTransferListener)
                        rootDataSource = created
                    }
                }
                else -> {
                    standardDataSource ?: defaultDataSourceFactory.createDataSource().also { created ->
                        transferListeners.forEach(created::addTransferListener)
                        standardDataSource = created
                    }
                }
            }
            activeDataSource = target
            return target.open(dataSpec)
        }

        @Throws(IOException::class)
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val source = activeDataSource ?: return C.RESULT_END_OF_INPUT
            return source.read(buffer, offset, length)
        }

        override fun getUri(): Uri? = activeDataSource?.uri

        override fun getResponseHeaders(): Map<String, List<String>> =
            activeDataSource?.responseHeaders ?: emptyMap()

        @Throws(IOException::class)
        override fun close() {
            val source = activeDataSource
            activeDataSource = null
            source?.close()
        }
    }
}

/**
 * Media3 [DataSource] backed by a root-privileged [SeekableByteChannel] from [RootRepository]
 * so videos inside restricted directories like `/storage/emulated/0/Android/data/...` stream and seek cleanly.
 */
@OptIn(UnstableApi::class)
private class RootFileDataSource(
    private val rootRepository: RootRepository
) : BaseDataSource(/* isNetwork = */ false) {

    private var currentUri: Uri? = null
    private var channel: SeekableByteChannel? = null
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        currentUri = uri
        transferInitializing(dataSpec)

        val path = uri.path
            ?: throw DataSourceException(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        val ch = rootRepository.openRootChannel(path)
            ?: throw DataSourceException(PlaybackException.ERROR_CODE_IO_NO_PERMISSION)

        return try {
            val totalSize = ch.size()
            if (dataSpec.position > totalSize) {
                throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            }
            ch.position(dataSpec.position)
            val available = totalSize - dataSpec.position
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                min(available, dataSpec.length)
            } else {
                available
            }
            channel = ch
            opened = true
            transferStarted(dataSpec)
            bytesRemaining
        } catch (t: Throwable) {
            runCatching { ch.close() }
            if (t is IOException) throw t
            throw IOException("Unable to open root media stream", t)
        }
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val ch = channel ?: return C.RESULT_END_OF_INPUT

        val toRead = min(length.toLong(), bytesRemaining).toInt()
        val byteBuffer = ByteBuffer.wrap(buffer, offset, toRead)
        val readCount = ch.read(byteBuffer)
        if (readCount <= 0) {
            return C.RESULT_END_OF_INPUT
        }
        bytesRemaining -= readCount.toLong()
        bytesTransferred(readCount)
        return readCount
    }

    override fun getUri(): Uri? = currentUri

    @Throws(IOException::class)
    override fun close() {
        currentUri = null
        try {
            channel?.close()
        } finally {
            channel = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}
