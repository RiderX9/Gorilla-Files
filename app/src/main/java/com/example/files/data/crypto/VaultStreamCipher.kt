package com.example.files.data.crypto

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.StandardOpenOption
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.min

/**
 * Streaming AEAD file cipher (Google Tink AES256-GCM-HKDF-4KB), AES-256-GCM metadata cipher,
 * and secure file zero-wipe deletion helper for Private Vault.
 */
object VaultStreamCipher {

    const val MASTER_KEY_BYTES: Int = 32
    const val SEGMENT_SIZE_BYTES: Int = 4096
    private const val HKDF_ALGORITHM: String = "HmacSha256"
    private const val GCM_IV_BYTES: Int = 12
    private const val GCM_TAG_BITS: Int = 128
    private const val GCM_TAG_BYTES: Int = 16
    private const val IO_BUFFER_BYTES: Int = 65_536

    val STREAM_ASSOCIATED_DATA: ByteArray = "files-vault-v1".toByteArray(Charsets.UTF_8)
    private val METADATA_ASSOCIATED_DATA: ByteArray = "files-vault-meta-v1".toByteArray(Charsets.UTF_8)

    private val secureRandom = SecureRandom()

    fun createStreamingAead(masterKey: ByteArray): AesGcmHkdfStreaming {
        require(masterKey.size == MASTER_KEY_BYTES) {
            "Vault master key must be $MASTER_KEY_BYTES bytes."
        }
        return AesGcmHkdfStreaming(
            masterKey,
            HKDF_ALGORITHM,
            MASTER_KEY_BYTES,
            SEGMENT_SIZE_BYTES,
            0
        )
    }

    @Throws(GeneralSecurityException::class, IOException::class)
    fun openEncryptingStream(masterKey: ByteArray, destination: OutputStream): OutputStream {
        val aead = createStreamingAead(masterKey)
        return aead.newEncryptingStream(destination, STREAM_ASSOCIATED_DATA)
    }

    @Throws(GeneralSecurityException::class, IOException::class)
    fun openDecryptingStream(masterKey: ByteArray, source: InputStream): InputStream {
        val aead = createStreamingAead(masterKey)
        return aead.newDecryptingStream(source, STREAM_ASSOCIATED_DATA)
    }

    /**
     * Opens a random-access decrypting [InputStream] backed by Tink's [SeekableByteChannel].
     * Supports O(1) [InputStream.skip] and [SeekableDecryptingInputStream.seekTo] for instant
     * ExoPlayer video/audio scrubbing without writing any temporary plaintext file to disk.
     */
    @Throws(GeneralSecurityException::class, IOException::class)
    fun openSeekableDecryptingStream(masterKey: ByteArray, encryptedFile: File): InputStream {
        val aead = createStreamingAead(masterKey)
        val fileChannel = FileChannel.open(encryptedFile.toPath(), StandardOpenOption.READ)
        return try {
            val seekableChannel = aead.newSeekableDecryptingChannel(fileChannel, STREAM_ASSOCIATED_DATA)
            if (seekableChannel.size() == 0L) {
                // Delegate 0-byte encrypted files to StreamingAeadDecryptingStream so the empty
                // final segment's GCM authentication tag is strictly verified and EOF (-1) is returned.
                runCatching { seekableChannel.close() }
                runCatching { fileChannel.close() }
                aead.newDecryptingStream(
                    BufferedInputStream(FileInputStream(encryptedFile)),
                    STREAM_ASSOCIATED_DATA
                )
            } else {
                SeekableDecryptingInputStream(fileChannel, seekableChannel)
            }
        } catch (t: Throwable) {
            runCatching { fileChannel.close() }
            throw t
        }
    }

    @Throws(GeneralSecurityException::class, IOException::class)
    fun encryptFile(
        masterKey: ByteArray,
        sourceStream: InputStream,
        encryptedDestFile: File,
        onBytesProcessed: ((Long) -> Unit)? = null
    ): Long {
        encryptedDestFile.parentFile?.mkdirs()
        var totalPlainBytes = 0L
        val buffer = ByteArray(IO_BUFFER_BYTES)
        FileOutputStream(encryptedDestFile).use { fos ->
            BufferedOutputStream(fos, IO_BUFFER_BYTES).use { bos ->
                openEncryptingStream(masterKey, bos).use { encOut ->
                    while (true) {
                        if (Thread.currentThread().isInterrupted) {
                            throw IOException("Vault encryption interrupted")
                        }
                        val read = sourceStream.read(buffer)
                        if (read < 0) break
                        if (read > 0) {
                            encOut.write(buffer, 0, read)
                            totalPlainBytes += read
                            onBytesProcessed?.invoke(totalPlainBytes)
                        }
                    }
                }
                bos.flush()
            }
            runCatching { fos.fd.sync() }
        }
        buffer.fill(0)
        return totalPlainBytes
    }

    @Throws(GeneralSecurityException::class, IOException::class)
    fun decryptFileToStream(
        masterKey: ByteArray,
        encryptedSourceFile: File,
        plainOutputStream: OutputStream,
        onBytesProcessed: ((Long) -> Unit)? = null
    ): Long {
        var totalPlainBytes = 0L
        val buffer = ByteArray(IO_BUFFER_BYTES)
        FileInputStream(encryptedSourceFile).use { fis ->
            BufferedInputStream(fis, IO_BUFFER_BYTES).use { bis ->
                openDecryptingStream(masterKey, bis).use { decIn ->
                    while (true) {
                        if (Thread.currentThread().isInterrupted) {
                            throw IOException("Vault decryption interrupted")
                        }
                        val read = decIn.read(buffer)
                        if (read < 0) break
                        if (read > 0) {
                            plainOutputStream.write(buffer, 0, read)
                            totalPlainBytes += read
                            onBytesProcessed?.invoke(totalPlainBytes)
                        }
                    }
                }
            }
        }
        plainOutputStream.flush()
        buffer.fill(0)
        return totalPlainBytes
    }

    @Throws(GeneralSecurityException::class)
    fun encryptMetadata(masterKey: ByteArray, plaintext: String): String {
        require(masterKey.size == MASTER_KEY_BYTES) {
            "Vault master key must be $MASTER_KEY_BYTES bytes."
        }
        val iv = ByteArray(GCM_IV_BYTES)
        secureRandom.nextBytes(iv)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val keySpec = SecretKeySpec(masterKey, "AES")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(METADATA_ASSOCIATED_DATA)

        val plainBytes = plaintext.toByteArray(Charsets.UTF_8)
        val cipherBytes = try {
            cipher.doFinal(plainBytes)
        } finally {
            plainBytes.fill(0)
        }

        val combined = ByteArray(iv.size + cipherBytes.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(cipherBytes, 0, combined, iv.size, cipherBytes.size)
        return Base64.getEncoder().encodeToString(combined)
    }

    @Throws(GeneralSecurityException::class)
    fun decryptMetadata(masterKey: ByteArray, base64: String): String {
        require(masterKey.size == MASTER_KEY_BYTES) {
            "Vault master key must be $MASTER_KEY_BYTES bytes."
        }
        val combined = try {
            Base64.getDecoder().decode(base64)
        } catch (e: IllegalArgumentException) {
            throw GeneralSecurityException("Invalid Base64 metadata payload", e)
        }
        if (combined.size < GCM_IV_BYTES + GCM_TAG_BYTES) {
            throw GeneralSecurityException("Encrypted metadata payload is truncated")
        }

        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val cipherBytes = combined.copyOfRange(GCM_IV_BYTES, combined.size)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val keySpec = SecretKeySpec(masterKey, "AES")
        cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(METADATA_ASSOCIATED_DATA)

        val plainBytes = cipher.doFinal(cipherBytes)
        return try {
            String(plainBytes, Charsets.UTF_8)
        } finally {
            plainBytes.fill(0)
        }
    }

    @Throws(GeneralSecurityException::class)
    fun encryptBytesGcm(keyBytes: ByteArray, plaintext: ByteArray, aad: ByteArray? = null): ByteArray {
        val iv = ByteArray(GCM_IV_BYTES)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad != null) {
            cipher.updateAAD(aad)
        }
        val encrypted = cipher.doFinal(plaintext)
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        return combined
    }

    @Throws(GeneralSecurityException::class)
    fun decryptBytesGcm(keyBytes: ByteArray, ivAndCiphertext: ByteArray, aad: ByteArray? = null): ByteArray {
        if (ivAndCiphertext.size < GCM_IV_BYTES + GCM_TAG_BYTES) {
            throw GeneralSecurityException("Wrapped key blob is truncated")
        }
        val iv = ivAndCiphertext.copyOfRange(0, GCM_IV_BYTES)
        val encrypted = ivAndCiphertext.copyOfRange(GCM_IV_BYTES, ivAndCiphertext.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad != null) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(encrypted)
    }

    /**
     * Overwrites the target file's entire length with zero bytes in 64 KB chunks using
     * `RandomAccessFile(file, "rws")`, forces `fd.sync()`, closes, and deletes the file.
     */
    fun secureDeleteFile(file: File): Boolean {
        if (!file.exists()) return true
        if (file.isDirectory) {
            file.listFiles()?.forEach { child ->
                secureDeleteFile(child)
            }
            return file.delete() || !file.exists()
        }

        runCatching {
            val length = file.length()
            if (length > 0L) {
                RandomAccessFile(file, "rws").use { raf ->
                    raf.seek(0L)
                    val zeroChunk = ByteArray(IO_BUFFER_BYTES)
                    var remaining = length
                    while (remaining > 0L) {
                        val toWrite = min(remaining, zeroChunk.size.toLong()).toInt()
                        raf.write(zeroChunk, 0, toWrite)
                        remaining -= toWrite
                    }
                    runCatching { raf.fd.sync() }
                }
            }
        }
        return file.delete() || !file.exists()
    }
}

/**
 * Random-access [InputStream] wrapper over Tink's [SeekableByteChannel].
 */
class SeekableDecryptingInputStream(
    private val rawFileChannel: FileChannel,
    private val decryptingChannel: SeekableByteChannel
) : InputStream() {

    private val singleByteBuffer = ByteBuffer.allocate(1)

    val plaintextSize: Long
        @Throws(IOException::class)
        get() = decryptingChannel.size()

    val currentPosition: Long
        @Throws(IOException::class)
        get() = decryptingChannel.position()

    @Synchronized
    @Throws(IOException::class)
    fun seekTo(position: Long) {
        val target = position.coerceIn(0L, decryptingChannel.size())
        decryptingChannel.position(target)
    }

    @Synchronized
    @Throws(IOException::class)
    override fun read(): Int {
        singleByteBuffer.clear()
        val count = readFromChannel(singleByteBuffer)
        if (count < 0) return -1
        singleByteBuffer.flip()
        return singleByteBuffer.get().toInt() and 0xFF
    }

    @Synchronized
    @Throws(IOException::class)
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (off < 0 || len < 0 || len > b.size - off) {
            throw IndexOutOfBoundsException("off=$off len=$len size=${b.size}")
        }
        if (len == 0) return 0
        return readFromChannel(ByteBuffer.wrap(b, off, len))
    }

    @Throws(IOException::class)
    private fun readFromChannel(dst: ByteBuffer): Int {
        if (decryptingChannel.position() >= decryptingChannel.size()) {
            return -1
        }
        val bytesRead = decryptingChannel.read(dst)
        return if (bytesRead == 0 && decryptingChannel.position() >= decryptingChannel.size()) {
            -1
        } else {
            bytesRead
        }
    }

    @Synchronized
    @Throws(IOException::class)
    override fun skip(n: Long): Long {
        if (n <= 0L) return 0L
        val current = decryptingChannel.position()
        val available = (decryptingChannel.size() - current).coerceAtLeast(0L)
        val toSkip = min(n, available)
        decryptingChannel.position(current + toSkip)
        return toSkip
    }

    @Synchronized
    @Throws(IOException::class)
    override fun available(): Int {
        val rem = (decryptingChannel.size() - decryptingChannel.position()).coerceAtLeast(0L)
        return min(rem, Int.MAX_VALUE.toLong()).toInt()
    }

    @Synchronized
    @Throws(IOException::class)
    override fun close() {
        val firstError = runCatching { decryptingChannel.close() }.exceptionOrNull()
        val secondError = runCatching { rawFileChannel.close() }.exceptionOrNull()
        val err = firstError ?: secondError
        if (err is IOException) throw err
        if (err != null) throw IOException("Error closing decrypted vault channel", err)
    }
}
