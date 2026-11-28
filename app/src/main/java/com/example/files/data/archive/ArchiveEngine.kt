package com.example.files.data.archive

import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.domain.model.ArchiveEntryItem
import com.example.files.domain.model.ArchiveFormat
import com.example.files.domain.model.ArchiveSummary
import com.example.files.domain.model.ConflictAction
import com.example.files.domain.model.ConflictDecision
import com.example.files.domain.model.ConflictRequest
import com.example.files.domain.model.FileItem
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ArchiveEngine @Inject constructor(
    private val dispatchers: DispatcherProvider
) {

    suspend fun inspectArchive(
        archiveFile: File,
        password: String? = null
    ): AppResult<ArchiveSummary> = withContext(dispatchers.io) {
        when (val entriesResult = listEntries(archiveFile, password)) {
            is AppResult.Success -> {
                val formatLabel = detectFormatLabel(archiveFile.name)
                val isEncrypted = entriesResult.data.any { it.isEncrypted }
                AppResult.Success(
                    ArchiveSummary(
                        formatLabel = formatLabel,
                        isEncrypted = isEncrypted,
                        totalEntries = entriesResult.data.size,
                        entries = entriesResult.data
                    )
                )
            }
            is AppResult.Error -> AppResult.Error(entriesResult.message, entriesResult.cause)
        }
    }

    suspend fun listEntries(
        archiveFile: File,
        password: String? = null
    ): AppResult<List<ArchiveEntryItem>> = withContext(dispatchers.io) {
        if (!archiveFile.exists() || !archiveFile.canRead()) {
            return@withContext AppResult.Error("Archive file does not exist or cannot be read: ${archiveFile.absolutePath}")
        }
        val lowerName = archiveFile.name.lowercase(Locale.ROOT)
        try {
            val entries = when {
                lowerName.endsWith(".zip") || lowerName.endsWith(".jar") || lowerName.endsWith(".apk") -> {
                    listZipEntries(archiveFile, password)
                }
                lowerName.endsWith(".7z") -> {
                    listSevenZEntries(archiveFile, password)
                }
                lowerName.endsWith(".tar") || lowerName.endsWith(".tar.gz") || lowerName.endsWith(".tgz") ||
                    lowerName.endsWith(".tar.bz2") || lowerName.endsWith(".tbz2") ||
                    lowerName.endsWith(".tar.xz") || lowerName.endsWith(".txz") -> {
                    listTarEntries(archiveFile)
                }
                lowerName.endsWith(".rar") -> {
                    listRarEntries(archiveFile)
                }
                else -> {
                    // Fallback try Zip first, then Tar
                    runCatching { listZipEntries(archiveFile, password) }
                        .getOrElse { listTarEntries(archiveFile) }
                }
            }
            AppResult.Success(entries)
        } catch (e: Exception) {
            AppResult.Error("Failed to inspect archive: ${e.message}", e)
        }
    }

    private fun listZipEntries(file: File, password: String?): List<ArchiveEntryItem> {
        val zipFile = if (!password.isNullOrEmpty()) {
            ZipFile(file, password.toCharArray())
        } else {
            ZipFile(file)
        }
        val headers = zipFile.fileHeaders ?: emptyList()
        return headers.map { header ->
            val path = header.fileName.replace('\\', '/')
            val isDir = header.isDirectory || path.endsWith("/")
            val cleanPath = path.trimEnd('/')
            val parentPath = cleanPath.substringBeforeLast('/', "")
            val name = cleanPath.substringAfterLast('/')
            ArchiveEntryItem(
                entryPath = path,
                name = if (name.isEmpty()) cleanPath else name,
                parentEntryPath = parentPath,
                isDirectory = isDir,
                uncompressedSize = header.uncompressedSize,
                compressedSize = header.compressedSize,
                lastModifiedMs = header.lastModifiedTimeEpoch,
                isEncrypted = header.isEncrypted
            )
        }
    }

    private fun listSevenZEntries(file: File, password: String?): List<ArchiveEntryItem> {
        val sevenZFile = if (!password.isNullOrEmpty()) {
            SevenZFile(file, password.toByteArray(Charsets.UTF_8))
        } else {
            SevenZFile(file)
        }
        sevenZFile.use { archive ->
            val result = mutableListOf<ArchiveEntryItem>()
            for (entry in archive.entries) {
                val path = entry.name.replace('\\', '/')
                val isDir = entry.isDirectory || path.endsWith("/")
                val cleanPath = path.trimEnd('/')
                val parentPath = cleanPath.substringBeforeLast('/', "")
                val name = cleanPath.substringAfterLast('/')
                val lastModified = runCatching { entry.lastModifiedDate?.time ?: 0L }.getOrDefault(0L)
                result.add(
                    ArchiveEntryItem(
                        entryPath = path,
                        name = if (name.isEmpty()) cleanPath else name,
                        parentEntryPath = parentPath,
                        isDirectory = isDir,
                        uncompressedSize = entry.size,
                        compressedSize = entry.size,
                        lastModifiedMs = lastModified,
                        isEncrypted = entry.hasStream() && !entry.isDirectory
                    )
                )
            }
            return result
        }
    }

    private fun listTarEntries(file: File): List<ArchiveEntryItem> {
        val inStream = openTarArchiveInputStream(file)
        inStream.use { tarIn ->
            val result = mutableListOf<ArchiveEntryItem>()
            var entry: TarArchiveEntry? = tarIn.nextTarEntry
            while (entry != null) {
                val path = entry.name.replace('\\', '/')
                val isDir = entry.isDirectory || path.endsWith("/")
                val cleanPath = path.trimEnd('/')
                val parentPath = cleanPath.substringBeforeLast('/', "")
                val name = cleanPath.substringAfterLast('/')
                result.add(
                    ArchiveEntryItem(
                        entryPath = path,
                        name = if (name.isEmpty()) cleanPath else name,
                        parentEntryPath = parentPath,
                        isDirectory = isDir,
                        uncompressedSize = entry.size,
                        compressedSize = entry.size,
                        lastModifiedMs = entry.modTime.time,
                        isEncrypted = false
                    )
                )
                entry = tarIn.nextTarEntry
            }
            return result
        }
    }

    private fun listRarEntries(file: File): List<ArchiveEntryItem> {
        val archive = com.github.junrar.Archive(file)
        archive.use { rar ->
            val result = mutableListOf<ArchiveEntryItem>()
            for (header in rar.fileHeaders) {
                val path = (header.fileNameW.ifEmpty { header.fileName }).replace('\\', '/')
                val isDir = header.isDirectory || path.endsWith("/")
                val cleanPath = path.trimEnd('/')
                val parentPath = cleanPath.substringBeforeLast('/', "")
                val name = cleanPath.substringAfterLast('/')
                result.add(
                    ArchiveEntryItem(
                        entryPath = path,
                        name = if (name.isEmpty()) cleanPath else name,
                        parentEntryPath = parentPath,
                        isDirectory = isDir,
                        uncompressedSize = header.unpSize,
                        compressedSize = header.packSize,
                        lastModifiedMs = header.mTime?.time ?: 0L,
                        isEncrypted = header.isEncrypted
                    )
                )
            }
            return result
        }
    }

    suspend fun extract(
        archiveFile: File,
        destinationDir: File,
        selectedEntries: Set<String>? = null,
        password: String? = null,
        isCancelled: () -> Boolean,
        waitIfPaused: suspend () -> Unit,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onProgress: (processedBytes: Long, totalBytes: Long, currentName: String) -> Unit
    ): AppResult<List<String>> = withContext(dispatchers.io) {
        if (!archiveFile.exists() || !archiveFile.canRead()) {
            return@withContext AppResult.Error("Archive file cannot be read: ${archiveFile.absolutePath}")
        }
        if (!destinationDir.exists() && !destinationDir.mkdirs()) {
            return@withContext AppResult.Error("Could not create destination directory: ${destinationDir.absolutePath}")
        }

        val lowerName = archiveFile.name.lowercase(Locale.ROOT)
        try {
            when {
                lowerName.endsWith(".zip") || lowerName.endsWith(".jar") || lowerName.endsWith(".apk") -> {
                    extractZip(
                        archiveFile = archiveFile,
                        destDir = destinationDir,
                        selected = selectedEntries,
                        password = password,
                        isCancelled = isCancelled,
                        waitIfPaused = waitIfPaused,
                        onConflict = onConflict,
                        onProgress = onProgress
                    )
                }
                lowerName.endsWith(".7z") -> {
                    extractSevenZ(
                        archiveFile = archiveFile,
                        destDir = destinationDir,
                        selected = selectedEntries,
                        password = password,
                        isCancelled = isCancelled,
                        waitIfPaused = waitIfPaused,
                        onConflict = onConflict,
                        onProgress = onProgress
                    )
                }
                lowerName.endsWith(".tar") || lowerName.endsWith(".tar.gz") || lowerName.endsWith(".tgz") ||
                    lowerName.endsWith(".tar.bz2") || lowerName.endsWith(".tbz2") ||
                    lowerName.endsWith(".tar.xz") || lowerName.endsWith(".txz") -> {
                    extractTar(
                        archiveFile = archiveFile,
                        destDir = destinationDir,
                        selected = selectedEntries,
                        isCancelled = isCancelled,
                        waitIfPaused = waitIfPaused,
                        onConflict = onConflict,
                        onProgress = onProgress
                    )
                }
                lowerName.endsWith(".rar") -> {
                    extractRar(
                        archiveFile = archiveFile,
                        destDir = destinationDir,
                        selected = selectedEntries,
                        password = password,
                        isCancelled = isCancelled,
                        waitIfPaused = waitIfPaused,
                        onConflict = onConflict,
                        onProgress = onProgress
                    )
                }
                else -> {
                    // Try Zip then Tar fallback
                    runCatching {
                        extractZip(archiveFile, destinationDir, selectedEntries, password, isCancelled, waitIfPaused, onConflict, onProgress)
                    }.getOrElse {
                        extractTar(archiveFile, destinationDir, selectedEntries, isCancelled, waitIfPaused, onConflict, onProgress)
                    }
                }
            }
        } catch (e: Exception) {
            AppResult.Error("Extraction failed: ${e.message}", e)
        }
    }

    private suspend fun extractZip(
        archiveFile: File,
        destDir: File,
        selected: Set<String>?,
        password: String?,
        isCancelled: () -> Boolean,
        waitIfPaused: suspend () -> Unit,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onProgress: (Long, Long, String) -> Unit
    ): AppResult<List<String>> {
        val zipFile = if (!password.isNullOrEmpty()) {
            ZipFile(archiveFile, password.toCharArray())
        } else {
            ZipFile(archiveFile)
        }

        val headers = zipFile.fileHeaders.filter { header ->
            isEntrySelected(header.fileName, selected)
        }

        val totalBytes = headers.sumOf { if (it.uncompressedSize > 0) it.uncompressedSize else it.compressedSize }
        var processedBytes = 0L
        val createdPaths = mutableListOf<String>()

        var globalAction: ConflictAction? = null
        val buffer = ByteArray(64 * 1024)

        for (header in headers) {
            if (isCancelled()) return AppResult.Error("Extraction cancelled by user")
            waitIfPaused()

            val entryPath = header.fileName
            val safeFile = ZipSlipGuard.resolveSafeEntryFile(destDir, entryPath)

            if (header.isDirectory) {
                if (!safeFile.exists()) safeFile.mkdirs()
                createdPaths.add(safeFile.absolutePath)
                continue
            }

            safeFile.parentFile?.let { if (!it.exists()) it.mkdirs() }

            var targetFile = safeFile
            if (targetFile.exists()) {
                val actionToApply = globalAction ?: run {
                    val decision = onConflict(
                        ConflictRequest(
                            id = header.fileName,
                            sourceName = header.fileName.substringAfterLast('/'),
                            destinationPath = targetFile.absolutePath,
                            isDirectory = false
                        )
                    )
                    if (decision.applyToAll) globalAction = decision.action
                    decision.action
                }

                when (actionToApply) {
                    ConflictAction.SKIP -> {
                        processedBytes += header.uncompressedSize.coerceAtLeast(0L)
                        onProgress(processedBytes, totalBytes, header.fileName)
                        continue
                    }
                    ConflictAction.REPLACE -> {
                        targetFile.delete()
                    }
                    ConflictAction.KEEP_BOTH -> {
                        targetFile = resolveAvailableConflictFile(targetFile)
                    }
                }
            }

            val inStream = zipFile.getInputStream(header)
            val outStream = FileOutputStream(targetFile)
            inStream.use { input ->
                outStream.use { output ->
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        if (isCancelled()) {
                            targetFile.delete()
                            return AppResult.Error("Extraction cancelled by user")
                        }
                        waitIfPaused()
                        output.write(buffer, 0, read)
                        processedBytes += read
                        onProgress(processedBytes, totalBytes, header.fileName)
                    }
                }
            }
            createdPaths.add(targetFile.absolutePath)
        }
        return AppResult.Success(createdPaths)
    }

    private suspend fun extractSevenZ(
        archiveFile: File,
        destDir: File,
        selected: Set<String>?,
        password: String?,
        isCancelled: () -> Boolean,
        waitIfPaused: suspend () -> Unit,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onProgress: (Long, Long, String) -> Unit
    ): AppResult<List<String>> {
        val sevenZFile = if (!password.isNullOrEmpty()) {
            SevenZFile(archiveFile, password.toByteArray(Charsets.UTF_8))
        } else {
            SevenZFile(archiveFile)
        }

        sevenZFile.use { archive ->
            val totalBytes = archive.entries.sumOf { it.size }
            var processedBytes = 0L
            val createdPaths = mutableListOf<String>()
            var globalAction: ConflictAction? = null
            val buffer = ByteArray(64 * 1024)

            var entry = archive.nextEntry
            while (entry != null) {
                if (isCancelled()) return AppResult.Error("Extraction cancelled by user")
                waitIfPaused()

                val entryName = entry.name
                if (!isEntrySelected(entryName, selected)) {
                    entry = archive.nextEntry
                    continue
                }

                val safeFile = ZipSlipGuard.resolveSafeEntryFile(destDir, entryName)
                if (entry.isDirectory) {
                    if (!safeFile.exists()) safeFile.mkdirs()
                    createdPaths.add(safeFile.absolutePath)
                    entry = archive.nextEntry
                    continue
                }

                safeFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
                var targetFile = safeFile
                if (targetFile.exists()) {
                    val actionToApply = globalAction ?: run {
                        val decision = onConflict(
                            ConflictRequest(
                                id = entry.name,
                                sourceName = entry.name.substringAfterLast('/'),
                                destinationPath = targetFile.absolutePath,
                                isDirectory = false
                            )
                        )
                        if (decision.applyToAll) globalAction = decision.action
                        decision.action
                    }

                    when (actionToApply) {
                        ConflictAction.SKIP -> {
                            processedBytes += entry.size.coerceAtLeast(0L)
                            onProgress(processedBytes, totalBytes, entry.name)
                            entry = archive.nextEntry
                            continue
                        }
                        ConflictAction.REPLACE -> {
                            targetFile.delete()
                        }
                        ConflictAction.KEEP_BOTH -> {
                            targetFile = resolveAvailableConflictFile(targetFile)
                        }
                    }
                }

                val outStream = FileOutputStream(targetFile)
                outStream.use { output ->
                    var read: Int
                    while (archive.read(buffer).also { read = it } != -1) {
                        if (isCancelled()) {
                            targetFile.delete()
                            return AppResult.Error("Extraction cancelled by user")
                        }
                        waitIfPaused()
                        output.write(buffer, 0, read)
                        processedBytes += read
                        onProgress(processedBytes, totalBytes, entry.name)
                    }
                }
                createdPaths.add(targetFile.absolutePath)
                entry = archive.nextEntry
            }
            return AppResult.Success(createdPaths)
        }
    }

    private suspend fun extractTar(
        archiveFile: File,
        destDir: File,
        selected: Set<String>?,
        isCancelled: () -> Boolean,
        waitIfPaused: suspend () -> Unit,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onProgress: (Long, Long, String) -> Unit
    ): AppResult<List<String>> {
        val inStream = openTarArchiveInputStream(archiveFile)
        inStream.use { tarIn ->
            val totalBytes = archiveFile.length()
            var processedBytes = 0L
            val createdPaths = mutableListOf<String>()
            var globalAction: ConflictAction? = null
            val buffer = ByteArray(64 * 1024)

            var entry: TarArchiveEntry? = tarIn.nextTarEntry
            while (entry != null) {
                if (isCancelled()) return AppResult.Error("Extraction cancelled by user")
                waitIfPaused()

                val entryName = entry.name
                if (!isEntrySelected(entryName, selected)) {
                    entry = tarIn.nextTarEntry
                    continue
                }

                val safeFile = ZipSlipGuard.resolveSafeEntryFile(destDir, entryName)
                if (entry.isDirectory) {
                    if (!safeFile.exists()) safeFile.mkdirs()
                    createdPaths.add(safeFile.absolutePath)
                    entry = tarIn.nextTarEntry
                    continue
                }

                safeFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
                var targetFile = safeFile
                if (targetFile.exists()) {
                    val actionToApply = globalAction ?: run {
                        val decision = onConflict(
                            ConflictRequest(
                                id = entry.name,
                                sourceName = entry.name.substringAfterLast('/'),
                                destinationPath = targetFile.absolutePath,
                                isDirectory = false
                            )
                        )
                        if (decision.applyToAll) globalAction = decision.action
                        decision.action
                    }

                    when (actionToApply) {
                        ConflictAction.SKIP -> {
                            processedBytes += entry.size.coerceAtLeast(0L)
                            onProgress(processedBytes, totalBytes, entry.name)
                            entry = tarIn.nextTarEntry
                            continue
                        }
                        ConflictAction.REPLACE -> {
                            targetFile.delete()
                        }
                        ConflictAction.KEEP_BOTH -> {
                            targetFile = resolveAvailableConflictFile(targetFile)
                        }
                    }
                }

                val outStream = FileOutputStream(targetFile)
                outStream.use { output ->
                    var read: Int
                    while (tarIn.read(buffer).also { read = it } != -1) {
                        if (isCancelled()) {
                            targetFile.delete()
                            return AppResult.Error("Extraction cancelled by user")
                        }
                        waitIfPaused()
                        output.write(buffer, 0, read)
                        processedBytes += read
                        onProgress(processedBytes, totalBytes, entry.name)
                    }
                }
                createdPaths.add(targetFile.absolutePath)
                entry = tarIn.nextTarEntry
            }
            return AppResult.Success(createdPaths)
        }
    }

    private suspend fun extractRar(
        archiveFile: File,
        destDir: File,
        selected: Set<String>?,
        password: String?,
        isCancelled: () -> Boolean,
        waitIfPaused: suspend () -> Unit,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onProgress: (Long, Long, String) -> Unit
    ): AppResult<List<String>> {
        val archive = com.github.junrar.Archive(archiveFile, password)
        archive.use { rar ->
            val totalBytes = rar.fileHeaders.sumOf { it.unpSize }
            var processedBytes = 0L
            val createdPaths = mutableListOf<String>()
            var globalAction: ConflictAction? = null
            val buffer = ByteArray(64 * 1024)

            for (header in rar.fileHeaders) {
                if (isCancelled()) return AppResult.Error("Extraction cancelled by user")
                waitIfPaused()

                val entryName = header.fileNameW.ifEmpty { header.fileName }
                if (selected != null && !selected.contains(entryName) && !selected.contains(entryName.replace('\\', '/'))) {
                    continue
                }

                val safeFile = ZipSlipGuard.resolveSafeEntryFile(destDir, entryName)
                if (header.isDirectory) {
                    if (!safeFile.exists()) safeFile.mkdirs()
                    createdPaths.add(safeFile.absolutePath)
                    continue
                }

                safeFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
                var targetFile = safeFile
                if (targetFile.exists()) {
                    val actionToApply = globalAction ?: run {
                        val decision = onConflict(
                            ConflictRequest(
                                id = entryName,
                                sourceName = entryName.substringAfterLast('/'),
                                destinationPath = targetFile.absolutePath,
                                isDirectory = false
                            )
                        )
                        if (decision.applyToAll) globalAction = decision.action
                        decision.action
                    }

                    when (actionToApply) {
                        ConflictAction.SKIP -> {
                            processedBytes += header.unpSize.coerceAtLeast(0L)
                            onProgress(processedBytes, totalBytes, entryName)
                            continue
                        }
                        ConflictAction.REPLACE -> {
                            targetFile.delete()
                        }
                        ConflictAction.KEEP_BOTH -> {
                            targetFile = resolveAvailableConflictFile(targetFile)
                        }
                    }
                }

                val outStream = FileOutputStream(targetFile)
                val inStream = rar.getInputStream(header)
                inStream.use { input ->
                    outStream.use { output ->
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            if (isCancelled()) {
                                targetFile.delete()
                                return AppResult.Error("Extraction cancelled by user")
                            }
                            waitIfPaused()
                            output.write(buffer, 0, read)
                            processedBytes += read
                            onProgress(processedBytes, totalBytes, entryName)
                        }
                    }
                }
                createdPaths.add(targetFile.absolutePath)
            }
            return AppResult.Success(createdPaths)
        }
    }

    suspend fun compress(
        items: List<FileItem>,
        destinationFile: File,
        format: ArchiveFormat,
        password: String?,
        isCancelled: () -> Boolean,
        waitIfPaused: suspend () -> Unit,
        onProgress: (processedBytes: Long, totalBytes: Long, currentName: String) -> Unit
    ): AppResult<File> = withContext(dispatchers.io) {
        if (items.isEmpty()) {
            return@withContext AppResult.Error("No files selected to compress")
        }
        destinationFile.parentFile?.let { if (!it.exists()) it.mkdirs() }

        try {
            when (format) {
                ArchiveFormat.ZIP -> {
                    compressZip(items, destinationFile, password, isCancelled, waitIfPaused, onProgress)
                }
                ArchiveFormat.TAR_GZ -> {
                    compressTarGz(items, destinationFile, isCancelled, waitIfPaused, onProgress)
                }
                ArchiveFormat.SEVEN_Z -> {
                    compressSevenZ(items, destinationFile, isCancelled, waitIfPaused, onProgress)
                }
            }
        } catch (e: Exception) {
            if (destinationFile.exists()) destinationFile.delete()
            AppResult.Error("Compression failed: ${e.message}", e)
        }
    }

    private suspend fun compressZip(
        items: List<FileItem>,
        destFile: File,
        password: String?,
        isCancelled: () -> Boolean,
        waitIfPaused: suspend () -> Unit,
        onProgress: (Long, Long, String) -> Unit
    ): AppResult<File> {
        val zipFile = if (!password.isNullOrEmpty()) {
            ZipFile(destFile, password.toCharArray())
        } else {
            ZipFile(destFile)
        }

        val zipParams = ZipParameters().apply {
            compressionMethod = CompressionMethod.DEFLATE
            compressionLevel = CompressionLevel.NORMAL
            if (!password.isNullOrEmpty()) {
                isEncryptFiles = true
                encryptionMethod = EncryptionMethod.AES
                aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
            }
        }

        val totalBytes = calculateTotalBytes(items)
        var processedBytes = 0L

        for (item in items) {
            if (isCancelled()) {
                if (destFile.exists()) destFile.delete()
                return AppResult.Error("Compression cancelled by user")
            }
            waitIfPaused()

            val fileToArchive = File(item.path)
            if (!fileToArchive.exists()) continue

            if (fileToArchive.isDirectory) {
                zipFile.addFolder(fileToArchive, zipParams)
            } else {
                zipFile.addFile(fileToArchive, zipParams)
            }
            processedBytes += if (fileToArchive.isDirectory) folderSize(fileToArchive) else fileToArchive.length()
            onProgress(processedBytes, totalBytes, fileToArchive.name)
        }

        return AppResult.Success(destFile)
    }

    private suspend fun compressTarGz(
        items: List<FileItem>,
        destFile: File,
        isCancelled: () -> Boolean,
        waitIfPaused: suspend () -> Unit,
        onProgress: (Long, Long, String) -> Unit
    ): AppResult<File> {
        val totalBytes = calculateTotalBytes(items)
        var processedBytes = 0L
        val buffer = ByteArray(64 * 1024)

        FileOutputStream(destFile).use { fos ->
            BufferedOutputStream(fos).use { bos ->
                GzipCompressorOutputStream(bos).use { gzos ->
                    TarArchiveOutputStream(gzos).use { tarOut ->
                        tarOut.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                        tarOut.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)

                        for (item in items) {
                            if (isCancelled()) {
                                if (destFile.exists()) destFile.delete()
                                return AppResult.Error("Compression cancelled by user")
                            }
                            waitIfPaused()

                            val fileToArchive = File(item.path)
                            if (!fileToArchive.exists()) continue

                            addFileToTar(tarOut, fileToArchive, "", buffer) { readBytes, name ->
                                processedBytes += readBytes
                                onProgress(processedBytes, totalBytes, name)
                            }
                        }
                    }
                }
            }
        }
        return AppResult.Success(destFile)
    }

    private fun addFileToTar(
        tarOut: TarArchiveOutputStream,
        file: File,
        basePath: String,
        buffer: ByteArray,
        onBytesWritten: (Int, String) -> Unit
    ) {
        val entryName = if (basePath.isEmpty()) file.name else "$basePath/${file.name}"
        val tarEntry = TarArchiveEntry(file, entryName)
        tarOut.putArchiveEntry(tarEntry)

        if (file.isFile) {
            FileInputStream(file).use { fis ->
                BufferedInputStream(fis).use { bis ->
                    var count: Int
                    while (bis.read(buffer).also { count = it } != -1) {
                        tarOut.write(buffer, 0, count)
                        onBytesWritten(count, file.name)
                    }
                }
            }
            tarOut.closeArchiveEntry()
        } else if (file.isDirectory) {
            tarOut.closeArchiveEntry()
            val children = file.listFiles() ?: emptyArray()
            for (child in children) {
                addFileToTar(tarOut, child, entryName, buffer, onBytesWritten)
            }
        }
    }

    private suspend fun compressSevenZ(
        items: List<FileItem>,
        destFile: File,
        isCancelled: () -> Boolean,
        waitIfPaused: suspend () -> Unit,
        onProgress: (Long, Long, String) -> Unit
    ): AppResult<File> {
        val totalBytes = calculateTotalBytes(items)
        var processedBytes = 0L
        val buffer = ByteArray(64 * 1024)

        SevenZOutputFile(destFile).use { sevenZOut ->
            for (item in items) {
                if (isCancelled()) {
                    if (destFile.exists()) destFile.delete()
                    return AppResult.Error("Compression cancelled by user")
                }
                waitIfPaused()

                val fileToArchive = File(item.path)
                if (!fileToArchive.exists()) continue

                addFileToSevenZ(sevenZOut, fileToArchive, "", buffer) { readBytes, name ->
                    processedBytes += readBytes
                    onProgress(processedBytes, totalBytes, name)
                }
            }
            sevenZOut.finish()
        }
        return AppResult.Success(destFile)
    }

    private fun addFileToSevenZ(
        sevenZOut: SevenZOutputFile,
        file: File,
        basePath: String,
        buffer: ByteArray,
        onBytesWritten: (Int, String) -> Unit
    ) {
        val entryName = if (basePath.isEmpty()) file.name else "$basePath/${file.name}"
        val sevenZEntry = sevenZOut.createArchiveEntry(file, entryName)
        sevenZOut.putArchiveEntry(sevenZEntry)

        if (file.isFile) {
            FileInputStream(file).use { fis ->
                BufferedInputStream(fis).use { bis ->
                    var count: Int
                    while (bis.read(buffer).also { count = it } != -1) {
                        sevenZOut.write(buffer, 0, count)
                        onBytesWritten(count, file.name)
                    }
                }
            }
            sevenZOut.closeArchiveEntry()
        } else if (file.isDirectory) {
            sevenZOut.closeArchiveEntry()
            val children = file.listFiles() ?: emptyArray()
            for (child in children) {
                addFileToSevenZ(sevenZOut, child, entryName, buffer, onBytesWritten)
            }
        }
    }

    private fun isEntrySelected(entryPath: String, selected: Set<String>?): Boolean {
        if (selected == null) return true
        val normalized = entryPath.replace('\\', '/').trimStart('/').trimEnd('/')
        return selected.any { rawSel ->
            val sel = rawSel.replace('\\', '/').trimStart('/').trimEnd('/')
            normalized == sel || normalized.startsWith("$sel/")
        }
    }

    private fun openTarArchiveInputStream(file: File): TarArchiveInputStream {
        val lower = file.name.lowercase(Locale.ROOT)
        val rawIn = BufferedInputStream(FileInputStream(file))
        val decompressedStream: InputStream = when {
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> GzipCompressorInputStream(rawIn)
            lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") -> BZip2CompressorInputStream(rawIn)
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> XZCompressorInputStream(rawIn)
            else -> rawIn
        }
        return TarArchiveInputStream(decompressedStream)
    }

    private fun calculateTotalBytes(items: List<FileItem>): Long {
        return items.sumOf { item ->
            val f = File(item.path)
            if (f.isDirectory) folderSize(f) else f.length()
        }.coerceAtLeast(1L)
    }

    private fun folderSize(dir: File): Long {
        var size = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) size += file.length()
        }
        return size
    }

    private fun resolveAvailableConflictFile(target: File): File {
        val parent = target.parentFile ?: return target
        val baseName = target.nameWithoutExtension
        val ext = target.extension.let { if (it.isEmpty()) "" else ".$it" }
        var counter = 1
        var candidate = File(parent, "$baseName ($counter)$ext")
        while (candidate.exists()) {
            counter++
            candidate = File(parent, "$baseName ($counter)$ext")
        }
        return candidate
    }

    private fun detectFormatLabel(name: String): String {
        val lower = name.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".zip") -> "ZIP"
            lower.endsWith(".7z") -> "7Z"
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> "TAR.GZ"
            lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") -> "TAR.BZ2"
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> "TAR.XZ"
            lower.endsWith(".tar") -> "TAR"
            lower.endsWith(".rar") -> "RAR"
            lower.endsWith(".apk") -> "APK"
            lower.endsWith(".jar") -> "JAR"
            else -> "ARCHIVE"
        }
    }
}
