package com.example.files.data.repository

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import androidx.biometric.BiometricPrompt
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.data.crypto.PinHasher
import com.example.files.data.crypto.VaultKeyManager
import com.example.files.data.crypto.VaultStreamCipher
import com.example.files.data.db.FavoriteDao
import com.example.files.data.db.FileIndexDao
import com.example.files.data.db.RecentHistoryDao
import com.example.files.data.db.VaultDao
import com.example.files.data.db.VaultItemEntity
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.VaultAutoLock
import com.example.files.domain.model.VaultItem
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.VaultRepository
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.SecureRandom
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VaultRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vaultKeyManager: VaultKeyManager,
    private val vaultDao: VaultDao,
    private val recentHistoryDao: RecentHistoryDao,
    private val favoriteDao: FavoriteDao,
    private val fileIndexDao: FileIndexDao,
    private val settingsRepository: SettingsRepository,
    private val storageRepository: Lazy<StorageRepository>,
    private val dispatchers: DispatcherProvider
) : VaultRepository {

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.default)

    @Volatile
    private var currentAutoLock: VaultAutoLock = VaultAutoLock.IMMEDIATELY

    @Volatile
    private var isAppInForeground: Boolean = true

    private var backgroundLockJob: Job? = null
    private var idleLockJob: Job? = null
    private val pendingFinalizeMutex = Mutex()

    private val vaultDir: File
        get() = File(context.filesDir, VAULT_FOLDER_NAME).apply {
            if (!exists()) mkdirs()
        }

    private val pendingVaultDir: File
        get() = File(context.filesDir, PENDING_VAULT_FOLDER_NAME).apply {
            if (!exists()) mkdirs()
        }

    private val ephemeralShareDir: File
        get() = File(context.cacheDir, EPHEMERAL_SHARE_FOLDER_NAME)

    private val processLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            isAppInForeground = true
            backgroundLockJob?.cancel()
            backgroundLockJob = null
            if (isVaultUnlocked.value) {
                scheduleIdleAutoLockIfNeeded()
            }
        }

        override fun onStop(owner: LifecycleOwner) {
            isAppInForeground = false
            idleLockJob?.cancel()
            idleLockJob = null
            if (!isVaultUnlocked.value) return

            when (val autoLock = currentAutoLock) {
                VaultAutoLock.IMMEDIATELY -> lockVault()
                VaultAutoLock.ONE_MINUTE,
                VaultAutoLock.FIVE_MINUTES -> {
                    backgroundLockJob?.cancel()
                    backgroundLockJob = scope.launch {
                        delay(autoLock.timeoutMs)
                        lockVault()
                    }
                }
            }
        }
    }

    init {
        scope.launch(dispatchers.io) {
            wipeEphemeralShareDirectory()
        }

        scope.launch {
            settingsRepository.settings
                .map { it.vaultAutoLock }
                .distinctUntilChanged()
                .collect { autoLock ->
                    currentAutoLock = autoLock
                    if (!isVaultUnlocked.value) {
                        idleLockJob?.cancel()
                        backgroundLockJob?.cancel()
                    } else if (!isAppInForeground) {
                        if (autoLock == VaultAutoLock.IMMEDIATELY) {
                            lockVault()
                        } else {
                            backgroundLockJob?.cancel()
                            backgroundLockJob = scope.launch {
                                delay(autoLock.timeoutMs)
                                lockVault()
                            }
                        }
                    } else {
                        scheduleIdleAutoLockIfNeeded()
                    }
                }
        }

        scope.launch(dispatchers.main) {
            runCatching {
                ProcessLifecycleOwner.get().lifecycle.addObserver(processLifecycleObserver)
            }
        }
    }

    override val isVaultUnlocked: StateFlow<Boolean> = vaultKeyManager.isUnlocked
    override val isPinConfigured: Flow<Boolean> = vaultKeyManager.isPinConfigured
    override val lockoutRemainingSeconds: StateFlow<Int> = vaultKeyManager.lockoutRemainingSeconds

    override fun observeVaultItems(): Flow<List<VaultItem>> =
        combine(
            vaultKeyManager.isUnlocked,
            vaultDao.observeAll()
        ) { unlocked, entities ->
            if (!unlocked) {
                return@combine emptyList()
            }
            val stagedDir = File(context.filesDir, PENDING_VAULT_FOLDER_NAME)
            if (stagedDir.exists() && stagedDir.listFiles { f -> f.isFile && f.extension == "vault" }?.isNotEmpty() == true) {
                scope.launch { finalizePendingImportsIfUnlocked() }
            }
            if (entities.isEmpty()) {
                return@combine emptyList()
            }
            val masterKey = vaultKeyManager.getMasterKeyCopy() ?: return@combine emptyList()
            try {
                entities.mapNotNull { entity ->
                    runCatching {
                        val decryptedName = VaultStreamCipher.decryptMetadata(
                            masterKey = masterKey,
                            base64 = entity.encryptedNameBase64
                        )
                        val originalPath = VaultStreamCipher.decryptMetadata(
                            masterKey = masterKey,
                            base64 = entity.encryptedOriginalPathBase64
                        )
                        val category = runCatching {
                            FileCategory.valueOf(entity.categoryName)
                        }.getOrElse {
                            FileCategoryClassifier.classify(decryptedName, entity.mimeType)
                        }
                        VaultItem(
                            id = entity.id,
                            decryptedName = decryptedName,
                            encryptedFilePath = entity.encryptedFilePath,
                            originalPath = originalPath,
                            mimeType = entity.mimeType,
                            category = category,
                            sizeBytes = entity.sizeBytes,
                            addedAtMs = entity.addedAtMs
                        )
                    }.getOrNull()
                }
            } finally {
                masterKey.fill(0)
            }
        }.flowOn(dispatchers.io)

    override suspend fun setupPin(pin: String): AppResult<Unit> {
        val result = vaultKeyManager.setupPin(pin)
        if (result is AppResult.Success) {
            finalizePendingImportsIfUnlocked()
            scheduleIdleAutoLockIfNeeded()
        }
        return result
    }

    override suspend fun verifyPinAndUnlock(pin: String): AppResult<Unit> {
        val result = vaultKeyManager.verifyPinAndUnlock(pin)
        if (result is AppResult.Success) {
            finalizePendingImportsIfUnlocked()
            scheduleIdleAutoLockIfNeeded()
        }
        return result
    }

    override suspend fun verifyPinForAppLock(pin: String): AppResult<Unit> =
        vaultKeyManager.verifyPinForAppLock(pin)

    override suspend fun createBiometricCipherForUnlock(): BiometricPrompt.CryptoObject? =
        vaultKeyManager.createBiometricCipherForUnlock()

    override suspend fun unlockWithBiometricResult(
        result: BiometricPrompt.AuthenticationResult
    ): AppResult<Unit> {
        val unlockResult = vaultKeyManager.unlockWithBiometricResult(result)
        if (unlockResult is AppResult.Success) {
            finalizePendingImportsIfUnlocked()
            scheduleIdleAutoLockIfNeeded()
        }
        return unlockResult
    }

    override suspend fun changePin(currentPin: String, newPin: String): AppResult<Unit> {
        if (!PinHasher.isValidPinFormat(newPin)) {
            return AppResult.Error("New PIN must be 4 to 8 digits.")
        }
        return vaultKeyManager.changePin(currentPin, newPin)
    }

    override suspend fun canImportWhileLocked(): Boolean = vaultKeyManager.canImportWhileLocked()

    override suspend fun importFilesToVault(
        items: List<FileItem>,
        onProgress: (Int, Int) -> Unit
    ): AppResult<Int> = withContext(dispatchers.io) {
        val masterKey = vaultKeyManager.getMasterKeyCopy()
        if (masterKey == null) {
            return@withContext importFilesWhileLocked(items, onProgress)
        }

        try {
            val flattenedSources = expandImportSources(items)
            if (flattenedSources.isEmpty()) {
                return@withContext AppResult.Success(0)
            }

            val destinationVaultDir = vaultDir
            val affectedParentPaths = LinkedHashSet<String>()
            val directoriesToPrune = ArrayList<File>()
            items.filter { it.isDirectory && !it.isVaultItem && it.path.isNotBlank() }
                .forEach { directoriesToPrune.add(File(it.path)) }

            var importedCount = 0
            val total = flattenedSources.size

            flattenedSources.forEachIndexed { index, sourceItem ->
                currentCoroutineContext().ensureActive()
                onProgress(index, total)

                val vaultFile = File(destinationVaultDir, "${UUID.randomUUID()}.vault")
                val plainBytesWritten = try {
                    openSourceStream(sourceItem).use { inputStream ->
                        VaultStreamCipher.encryptFile(
                            masterKey = masterKey,
                            sourceStream = inputStream,
                            encryptedDestFile = vaultFile
                        )
                    }
                } catch (e: Exception) {
                    runCatching { vaultFile.delete() }
                    return@withContext AppResult.Error(
                        "Failed to encrypt \"${sourceItem.name}\" into Vault: ${e.localizedMessage ?: "I/O error"}",
                        e
                    )
                }

                val cleanName = sourceItem.name.ifBlank { "vault_file_${index + 1}" }
                val resolvedMime = sourceItem.mimeType.takeIf {
                    it.isNotBlank() && it != "application/octet-stream"
                } ?: FileCategoryClassifier.mimeTypeForName(cleanName)
                val resolvedCategory = FileCategoryClassifier.classify(cleanName, resolvedMime)

                val entity = VaultItemEntity(
                    encryptedNameBase64 = VaultStreamCipher.encryptMetadata(masterKey, cleanName),
                    encryptedFilePath = vaultFile.absolutePath,
                    encryptedOriginalPathBase64 = VaultStreamCipher.encryptMetadata(masterKey, sourceItem.path),
                    mimeType = resolvedMime,
                    categoryName = resolvedCategory.name,
                    sizeBytes = plainBytesWritten,
                    addedAtMs = System.currentTimeMillis()
                )
                vaultDao.insert(entity)

                wipeAndRemoveOriginalSource(sourceItem, affectedParentPaths)
                importedCount++
            }

            directoriesToPrune.forEach { dir ->
                deleteEmptyDirectoryTree(dir)
                dir.parentFile?.absolutePath?.let(affectedParentPaths::add)
                recentHistoryDao.deleteByPath(dir.absolutePath)
                favoriteDao.deleteByPath(dir.absolutePath)
                fileIndexDao.deleteSubtree(dir.absolutePath)
            }

            onProgress(total, total)
            if (affectedParentPaths.isNotEmpty()) {
                runCatching {
                    storageRepository.get().notifyPathsChanged(*affectedParentPaths.toTypedArray())
                }
            }
            scheduleIdleAutoLockIfNeeded()
            AppResult.Success(importedCount)
        } catch (e: Exception) {
            AppResult.Error("Failed to import files into Vault: ${e.localizedMessage ?: "Unknown error"}", e)
        } finally {
            masterKey.fill(0)
        }
    }

    override suspend fun exportFromVault(
        item: VaultItem,
        destinationDirPath: String?
    ): AppResult<FileItem> = withContext(dispatchers.io) {
        val masterKey = vaultKeyManager.getMasterKeyCopy()
            ?: return@withContext AppResult.Error("Vault is locked. Unlock the vault before moving files out.")

        try {
            val encryptedFile = File(item.encryptedFilePath)
            if (!encryptedFile.exists() || !encryptedFile.isFile) {
                vaultDao.deleteById(item.id)
                return@withContext AppResult.Error("Encrypted vault file is missing from storage.")
            }

            val resolvedDir = resolveExportDirectory(destinationDirPath, item.originalPath)
            val destinationFile = resolveNonCollidingFile(resolvedDir, item.decryptedName)
            val tempPartFile = File(resolvedDir, ".${destinationFile.name}.${UUID.randomUUID()}.part")

            val writtenBytes = try {
                FileOutputStream(tempPartFile).use { fos ->
                    BufferedOutputStream(fos, 65_536).use { bos ->
                        val count = VaultStreamCipher.decryptFileToStream(
                            masterKey = masterKey,
                            encryptedSourceFile = encryptedFile,
                            plainOutputStream = bos
                        )
                        bos.flush()
                        runCatching { fos.fd.sync() }
                        count
                    }
                }
            } catch (e: Exception) {
                runCatching { VaultStreamCipher.secureDeleteFile(tempPartFile) }
                return@withContext AppResult.Error(
                    "Failed to decrypt \"${item.decryptedName}\": ${e.localizedMessage ?: "I/O error"}",
                    e
                )
            }

            if (!tempPartFile.renameTo(destinationFile)) {
                try {
                    tempPartFile.copyTo(destinationFile, overwrite = false)
                    VaultStreamCipher.secureDeleteFile(tempPartFile)
                } catch (e: Exception) {
                    runCatching { VaultStreamCipher.secureDeleteFile(tempPartFile) }
                    runCatching { destinationFile.delete() }
                    return@withContext AppResult.Error(
                        "Unable to write exported file to \"${resolvedDir.absolutePath}\".",
                        e
                    )
                }
            }

            vaultDao.deleteById(item.id)
            VaultStreamCipher.secureDeleteFile(encryptedFile)

            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(destinationFile.absolutePath),
                    arrayOf(item.mimeType),
                    null
                )
            }
            runCatching {
                storageRepository.get().notifyPathsChanged(
                    resolvedDir.absolutePath,
                    destinationFile.absolutePath
                )
            }

            val parentName = resolvedDir.name.ifBlank { "Internal storage" }
            val restoredItem = FileItem(
                id = destinationFile.absolutePath,
                name = destinationFile.name,
                path = destinationFile.absolutePath,
                uriString = Uri.fromFile(destinationFile).toString(),
                parentPath = resolvedDir.absolutePath,
                parentDisplayName = parentName,
                isDirectory = false,
                sizeBytes = writtenBytes,
                lastModifiedMs = destinationFile.lastModified().takeIf { it > 0L }
                    ?: System.currentTimeMillis(),
                mimeType = FileCategoryClassifier.mimeTypeForName(destinationFile.name),
                category = FileCategoryClassifier.classify(destinationFile.name, item.mimeType),
                isHidden = destinationFile.name.startsWith("."),
                isVaultItem = false,
                vaultId = null
            )
            scheduleIdleAutoLockIfNeeded()
            AppResult.Success(restoredItem)
        } catch (e: Exception) {
            AppResult.Error("Failed to export file from Vault: ${e.localizedMessage ?: "Unknown error"}", e)
        } finally {
            masterKey.fill(0)
        }
    }

    override suspend fun renameVaultItem(item: VaultItem, newName: String): AppResult<Unit> =
        withContext(dispatchers.io) {
            val trimmed = newName.trim()
            val validationError = validateFileName(trimmed)
            if (validationError != null) {
                return@withContext AppResult.Error(validationError)
            }

            val masterKey = vaultKeyManager.getMasterKeyCopy()
                ?: return@withContext AppResult.Error("Vault is locked.")

            try {
                val existingEntity = vaultDao.getById(item.id)
                    ?: return@withContext AppResult.Error("Vault item no longer exists.")

                val siblingCollision = vaultDao.getAll().any { other ->
                    if (other.id == item.id) return@any false
                    val otherName = runCatching {
                        VaultStreamCipher.decryptMetadata(masterKey, other.encryptedNameBase64)
                    }.getOrNull()
                    otherName != null && otherName.equals(trimmed, ignoreCase = true)
                }
                if (siblingCollision) {
                    return@withContext AppResult.Error("An item named \"$trimmed\" already exists in the Vault.")
                }

                val newMime = FileCategoryClassifier.mimeTypeForName(trimmed)
                val newCategory = FileCategoryClassifier.classify(trimmed, newMime)
                val updated = existingEntity.copy(
                    encryptedNameBase64 = VaultStreamCipher.encryptMetadata(masterKey, trimmed),
                    mimeType = newMime,
                    categoryName = newCategory.name
                )
                vaultDao.update(updated)
                scheduleIdleAutoLockIfNeeded()
                AppResult.Success(Unit)
            } catch (e: Exception) {
                AppResult.Error("Failed to rename vault item.", e)
            } finally {
                masterKey.fill(0)
            }
        }

    override suspend fun deleteVaultItemPermanently(item: VaultItem): AppResult<Unit> =
        withContext(dispatchers.io) {
            try {
                val encryptedFile = File(item.encryptedFilePath)
                if (encryptedFile.exists()) {
                    VaultStreamCipher.secureDeleteFile(encryptedFile)
                }
                vaultDao.deleteById(item.id)
                scheduleIdleAutoLockIfNeeded()
                AppResult.Success(Unit)
            } catch (e: Exception) {
                AppResult.Error("Failed to permanently delete vault item.", e)
            }
        }

    override suspend fun openDecryptedStream(vaultId: Long): AppResult<InputStream> =
        withContext(dispatchers.io) {
            val masterKey = vaultKeyManager.getMasterKeyCopy()
                ?: return@withContext AppResult.Error("Vault is locked.")

            try {
                val entity = vaultDao.getById(vaultId)
                    ?: return@withContext AppResult.Error("Vault item not found.")

                val encryptedFile = File(entity.encryptedFilePath)
                if (!encryptedFile.exists() || !encryptedFile.isFile) {
                    return@withContext AppResult.Error("Encrypted vault file is missing.")
                }

                val stream = VaultStreamCipher.openSeekableDecryptingStream(
                    masterKey = masterKey,
                    encryptedFile = encryptedFile
                )
                AppResult.Success(stream)
            } catch (e: Exception) {
                AppResult.Error("Unable to decrypt vault file stream.", e)
            } finally {
                masterKey.fill(0)
            }
        }

    override suspend fun updateVaultItemContent(
        vaultId: Long,
        contentBytes: ByteArray
    ): AppResult<Long> = withContext(dispatchers.io) {
        val masterKey = vaultKeyManager.getMasterKeyCopy()
            ?: return@withContext AppResult.Error("Vault is locked.")

        var tempFile: File? = null
        try {
            val entity = vaultDao.getById(vaultId)
                ?: return@withContext AppResult.Error("Vault item not found.")

            val destFile = File(entity.encryptedFilePath)
            val parent = destFile.parentFile ?: vaultDir
            tempFile = File(parent, "${destFile.name}.${UUID.randomUUID()}.tmp")

            val writtenBytes = contentBytes.inputStream().use { inStream ->
                VaultStreamCipher.encryptFile(
                    masterKey = masterKey,
                    sourceStream = inStream,
                    encryptedDestFile = tempFile
                )
            }

            if (destFile.exists() && !destFile.delete()) {
                // Fallback: overwrite directly if delete fails
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            } else if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
            tempFile = null

            vaultDao.update(entity.copy(sizeBytes = writtenBytes))
            AppResult.Success(writtenBytes)
        } catch (e: Exception) {
            runCatching { tempFile?.delete() }
            AppResult.Error("Failed to save vault file: ${e.localizedMessage ?: "I/O error"}", e)
        } finally {
            masterKey.fill(0)
        }
    }

    override suspend fun createEphemeralShareFile(item: VaultItem, wipePrevious: Boolean): AppResult<File> =
        withContext(dispatchers.io) {
            val masterKey = vaultKeyManager.getMasterKeyCopy()
                ?: return@withContext AppResult.Error("Vault is locked.")

            try {
                val encryptedFile = File(item.encryptedFilePath)
                if (!encryptedFile.exists() || !encryptedFile.isFile) {
                    return@withContext AppResult.Error("Encrypted vault file is missing.")
                }

                if (wipePrevious) {
                    wipeEphemeralShareDirectory()
                }
                val shareFolder = ephemeralShareDir.apply { mkdirs() }
                val safeName = sanitizeShareFileName(item.decryptedName)
                val initialFile = File(shareFolder, safeName)
                val targetShareFile = if (!initialFile.exists()) {
                    initialFile
                } else {
                    val dot = safeName.lastIndexOf('.')
                    val stem = if (dot > 0) safeName.substring(0, dot) else safeName
                    val ext = if (dot > 0) safeName.substring(dot) else ""
                    File(shareFolder, "${stem}_${item.id}$ext")
                }

                FileOutputStream(targetShareFile).use { fos ->
                    BufferedOutputStream(fos, 65_536).use { bos ->
                        VaultStreamCipher.decryptFileToStream(
                            masterKey = masterKey,
                            encryptedSourceFile = encryptedFile,
                            plainOutputStream = bos
                        )
                        bos.flush()
                    }
                    runCatching { fos.fd.sync() }
                }
                scheduleIdleAutoLockIfNeeded()
                AppResult.Success(targetShareFile)
            } catch (e: Exception) {
                if (wipePrevious) {
                    wipeEphemeralShareDirectory()
                }
                AppResult.Error("Unable to prepare temporary decrypted copy for sharing.", e)
            } finally {
                masterKey.fill(0)
            }
        }

    override fun lockVault() {
        backgroundLockJob?.cancel()
        backgroundLockJob = null
        idleLockJob?.cancel()
        idleLockJob = null
        vaultKeyManager.lock()
        scope.launch(dispatchers.io) {
            wipeEphemeralShareDirectory()
        }
    }

    override fun onUserInteraction() {
        if (isVaultUnlocked.value && isAppInForeground) {
            scheduleIdleAutoLockIfNeeded()
        }
    }

    private fun scheduleIdleAutoLockIfNeeded() {
        idleLockJob?.cancel()
        idleLockJob = null
        if (!isVaultUnlocked.value || !isAppInForeground) return

        val policy = currentAutoLock
        if (policy == VaultAutoLock.IMMEDIATELY || policy.timeoutMs <= 0L) {
            return
        }
        idleLockJob = scope.launch {
            delay(policy.timeoutMs)
            lockVault()
        }
    }

    private fun wipeEphemeralShareDirectory() {
        val dir = ephemeralShareDir
        if (!dir.exists()) return
        VaultStreamCipher.secureDeleteFile(dir)
    }

    private fun expandImportSources(items: List<FileItem>): List<FileItem> {
        val result = ArrayList<FileItem>(items.size)
        for (item in items) {
            if (item.isVaultItem) continue
            if (!item.isDirectory) {
                result.add(item)
            } else if (item.path.isNotBlank()) {
                val rootDir = File(item.path)
                if (rootDir.exists() && rootDir.isDirectory) {
                    rootDir.walkTopDown()
                        .filter { it.isFile }
                        .forEach { childFile ->
                            result.add(
                                FileItem(
                                    id = childFile.absolutePath,
                                    name = childFile.name,
                                    path = childFile.absolutePath,
                                    uriString = Uri.fromFile(childFile).toString(),
                                    parentPath = childFile.parent ?: "",
                                    parentDisplayName = childFile.parentFile?.name ?: item.name,
                                    isDirectory = false,
                                    sizeBytes = childFile.length(),
                                    lastModifiedMs = childFile.lastModified(),
                                    mimeType = FileCategoryClassifier.mimeTypeForName(childFile.name),
                                    category = FileCategoryClassifier.classify(childFile.name),
                                    isHidden = childFile.name.startsWith(".")
                                )
                            )
                        }
                }
            }
        }
        return result
    }

    @Throws(IOException::class)
    private fun openSourceStream(item: FileItem): InputStream {
        if (item.path.isNotBlank()) {
            val file = File(item.path)
            if (file.exists() && file.isFile && file.canRead()) {
                return BufferedInputStream(FileInputStream(file), 65_536)
            }
        }
        val uriStr = item.uriString
        if (!uriStr.isNullOrBlank()) {
            val stream = context.contentResolver.openInputStream(Uri.parse(uriStr))
            if (stream != null) {
                return BufferedInputStream(stream, 65_536)
            }
        }
        throw IOException("Cannot read source file: ${item.name}")
    }

    private suspend fun wipeAndRemoveOriginalSource(
        sourceItem: FileItem,
        affectedParentPaths: MutableSet<String>
    ) {
        if (sourceItem.path.isNotBlank()) {
            val sourceFile = File(sourceItem.path)
            sourceFile.parentFile?.absolutePath?.let(affectedParentPaths::add)
            if (sourceFile.exists()) {
                VaultStreamCipher.secureDeleteFile(sourceFile)
            }
            recentHistoryDao.deleteByPath(sourceItem.path)
            favoriteDao.deleteByPath(sourceItem.path)
            fileIndexDao.deleteSubtree(sourceItem.path)
            runCatching {
                MediaScannerConnection.scanFile(context, arrayOf(sourceItem.path), null, null)
            }
        }
        if (sourceItem.parentPath.isNotBlank()) {
            affectedParentPaths.add(sourceItem.parentPath)
        }
        val uriStr = sourceItem.uriString
        if (!uriStr.isNullOrBlank()) {
            val parsed = Uri.parse(uriStr)
            if (parsed.scheme.equals("content", ignoreCase = true)) {
                runCatching { context.contentResolver.delete(parsed, null, null) }
            }
        }
    }

    private fun deleteEmptyDirectoryTree(dir: File) {
        if (!dir.exists() || !dir.isDirectory) return
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                deleteEmptyDirectoryTree(child)
            }
        }
        if (dir.listFiles().isNullOrEmpty()) {
            runCatching { dir.delete() }
        }
    }

    private fun resolveExportDirectory(destinationDirPath: String?, originalPath: String): File {
        val candidates = listOfNotNull(
            destinationDirPath?.takeIf { it.isNotBlank() }?.let(::File),
            originalPath.takeIf { it.isNotBlank() }?.let(::File)?.parentFile,
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        )
        for (candidate in candidates) {
            if ((candidate.exists() && candidate.isDirectory && candidate.canWrite()) ||
                (!candidate.exists() && runCatching { candidate.mkdirs() }.getOrDefault(false))
            ) {
                return candidate
            }
        }
        return File(context.filesDir, "exported").apply { mkdirs() }
    }

    private fun resolveNonCollidingFile(directory: File, desiredName: String): File {
        val cleanName = sanitizeShareFileName(desiredName)
        val initial = File(directory, cleanName)
        if (!initial.exists()) return initial

        val lower = cleanName.lowercase(Locale.ROOT)
        val compoundSuffix = listOf(".tar.gz", ".tar.bz2", ".tar.xz")
            .firstOrNull { lower.endsWith(it) && cleanName.length > it.length }

        val (stem, suffix) = when {
            compoundSuffix != null -> {
                cleanName.dropLast(compoundSuffix.length) to cleanName.takeLast(compoundSuffix.length)
            }
            else -> {
                val dotIndex = cleanName.lastIndexOf('.')
                if (dotIndex > 0 && dotIndex < cleanName.length - 1) {
                    cleanName.substring(0, dotIndex) to cleanName.substring(dotIndex)
                } else {
                    cleanName to ""
                }
            }
        }

        var counter = 1
        while (true) {
            val candidate = File(directory, "$stem ($counter)$suffix")
            if (!candidate.exists()) return candidate
            counter++
        }
    }

    private fun validateFileName(name: String): String? = when {
        name.isEmpty() -> "Name cannot be empty."
        name == "." || name == ".." -> "Invalid file name."
        name.contains('/') || name.contains('\\') || name.contains('\u0000') ->
            "File name cannot contain slashes or null characters."
        name.length > 255 -> "File name is too long."
        else -> null
    }

    private fun sanitizeShareFileName(rawName: String): String {
        val cleaned = rawName
            .replace('/', '_')
            .replace('\\', '_')
            .replace('\u0000', '_')
            .trim()
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
            "shared_vault_file"
        } else {
            cleaned
        }
    }

    private suspend fun importFilesWhileLocked(
        items: List<FileItem>,
        onProgress: (Int, Int) -> Unit
    ): AppResult<Int> {
        if (!vaultKeyManager.canImportWhileLocked()) {
            return AppResult.Error("Vault is locked. Unlock the vault before importing files.")
        }
        val flattenedSources = expandImportSources(items)
        if (flattenedSources.isEmpty()) {
            return AppResult.Success(0)
        }
        val stagedDir = pendingVaultDir
        val affectedParentPaths = LinkedHashSet<String>()
        val directoriesToPrune = ArrayList<File>()
        items.filter { it.isDirectory && !it.isVaultItem && it.path.isNotBlank() }
            .forEach { directoriesToPrune.add(File(it.path)) }

        var importedCount = 0
        val total = flattenedSources.size
        val rng = SecureRandom()

        return try {
            flattenedSources.forEachIndexed { index, sourceItem ->
                currentCoroutineContext().ensureActive()
                onProgress(index, total)

                val id = UUID.randomUUID().toString()
                val pendingDataFile = File(stagedDir, "$id.vault")
                val pendingKeyFile = File(stagedDir, "$id.key")
                val pendingMetaFile = File(stagedDir, "$id.meta")
                val fileKey = ByteArray(VaultStreamCipher.MASTER_KEY_BYTES).also { rng.nextBytes(it) }

                try {
                    val wrappedKey = vaultKeyManager.wrapKeyForLockedImport(fileKey)
                        ?: return AppResult.Error("Vault import key unavailable. Unlock the vault once to initialize.")

                    val plainBytesWritten = openSourceStream(sourceItem).use { inputStream ->
                        VaultStreamCipher.encryptFile(
                            masterKey = fileKey,
                            sourceStream = inputStream,
                            encryptedDestFile = pendingDataFile
                        )
                    }

                    val cleanName = sourceItem.name.ifBlank { "vault_file_${index + 1}" }
                    val resolvedMime = sourceItem.mimeType.takeIf {
                        it.isNotBlank() && it != "application/octet-stream"
                    } ?: FileCategoryClassifier.mimeTypeForName(cleanName)
                    val resolvedCategory = FileCategoryClassifier.classify(cleanName, resolvedMime)

                    val metaJson = JSONObject().apply {
                        put("name", cleanName)
                        put("originalPath", sourceItem.path)
                        put("mimeType", resolvedMime)
                        put("categoryName", resolvedCategory.name)
                        put("sizeBytes", plainBytesWritten)
                        put("addedAtMs", System.currentTimeMillis())
                    }.toString().toByteArray(Charsets.UTF_8)

                    val encMeta = VaultStreamCipher.encryptBytesGcm(
                        keyBytes = fileKey,
                        plaintext = metaJson,
                        aad = PENDING_META_AAD
                    )
                    pendingKeyFile.writeBytes(wrappedKey)
                    pendingMetaFile.writeBytes(encMeta)
                    wipeAndRemoveOriginalSource(sourceItem, affectedParentPaths)
                    importedCount++
                } catch (e: Exception) {
                    runCatching { pendingDataFile.delete() }
                    runCatching { pendingKeyFile.delete() }
                    runCatching { pendingMetaFile.delete() }
                    return AppResult.Error(
                        "Failed to encrypt \"${sourceItem.name}\" into Vault: ${e.localizedMessage ?: "I/O error"}",
                        e
                    )
                } finally {
                    fileKey.fill(0)
                }
            }

            directoriesToPrune.forEach { dir ->
                deleteEmptyDirectoryTree(dir)
                dir.parentFile?.absolutePath?.let(affectedParentPaths::add)
                recentHistoryDao.deleteByPath(dir.absolutePath)
                favoriteDao.deleteByPath(dir.absolutePath)
                fileIndexDao.deleteSubtree(dir.absolutePath)
            }

            onProgress(total, total)
            if (affectedParentPaths.isNotEmpty()) {
                runCatching {
                    storageRepository.get().notifyPathsChanged(*affectedParentPaths.toTypedArray())
                }
            }
            AppResult.Success(importedCount)
        } catch (e: Exception) {
            AppResult.Error("Failed to import files into Vault: ${e.localizedMessage ?: "Unknown error"}", e)
        }
    }

    private suspend fun finalizePendingImportsIfUnlocked() = withContext(dispatchers.io + NonCancellable) {
        pendingFinalizeMutex.withLock {
        val stagedDir = File(context.filesDir, PENDING_VAULT_FOLDER_NAME)
        if (!stagedDir.exists()) return@withLock
        val pendingDataFiles = stagedDir.listFiles { f -> f.isFile && f.extension == "vault" }
            ?.takeIf { it.isNotEmpty() } ?: return@withLock
        val masterKey = vaultKeyManager.getMasterKeyCopy() ?: return@withLock
        try {
            val destDir = vaultDir
            for (pendingData in pendingDataFiles) {
                val baseId = pendingData.nameWithoutExtension
                val keyFile = File(stagedDir, "$baseId.key")
                val metaFile = File(stagedDir, "$baseId.meta")
                if (!keyFile.exists() || !metaFile.exists()) continue

                val fileKey = vaultKeyManager.unwrapKeyForLockedImport(keyFile.readBytes(), masterKey) ?: continue
                val destVaultFile = File(destDir, "${UUID.randomUUID()}.vault")
                try {
                    val metaJsonStr = VaultStreamCipher.decryptBytesGcm(
                        keyBytes = fileKey,
                        ivAndCiphertext = metaFile.readBytes(),
                        aad = PENDING_META_AAD
                    ).toString(Charsets.UTF_8)
                    val meta = JSONObject(metaJsonStr)

                    val plainBytesWritten = pendingData.inputStream().use { encryptedIn ->
                        VaultStreamCipher.openDecryptingStream(fileKey, encryptedIn).use { input ->
                            VaultStreamCipher.encryptFile(
                                masterKey = masterKey,
                                sourceStream = input,
                                encryptedDestFile = destVaultFile
                            )
                        }
                    }

                    val entity = VaultItemEntity(
                        encryptedNameBase64 = VaultStreamCipher.encryptMetadata(masterKey, meta.getString("name")),
                        encryptedFilePath = destVaultFile.absolutePath,
                        encryptedOriginalPathBase64 = VaultStreamCipher.encryptMetadata(masterKey, meta.optString("originalPath", "")),
                        mimeType = meta.optString("mimeType", "application/octet-stream"),
                        categoryName = meta.optString("categoryName", FileCategory.OTHER.name),
                        sizeBytes = meta.optLong("sizeBytes", plainBytesWritten),
                        addedAtMs = meta.optLong("addedAtMs", System.currentTimeMillis())
                    )
                    vaultDao.insert(entity)

                    VaultStreamCipher.secureDeleteFile(pendingData)
                    VaultStreamCipher.secureDeleteFile(keyFile)
                    VaultStreamCipher.secureDeleteFile(metaFile)
                } catch (_: Exception) {
                    runCatching { destVaultFile.delete() }
                } finally {
                    fileKey.fill(0)
                }
            }
        } finally {
            masterKey.fill(0)
        }
        }
    }

    companion object {
        private const val VAULT_FOLDER_NAME = "vault"
        private const val PENDING_VAULT_FOLDER_NAME = "vault_pending"
        private const val EPHEMERAL_SHARE_FOLDER_NAME = "vault_share"
        private val PENDING_META_AAD = "files-vault-pending-meta-v1".toByteArray(Charsets.UTF_8)
    }
}
