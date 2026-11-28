package com.example.files.feature.viewer.photo

import android.content.Context
import android.media.MediaScannerConnection
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.imageLoader
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileDetails
import com.example.files.domain.model.FileItem
import com.example.files.domain.model.VaultItem
import com.example.files.domain.repository.FavoritesRepository
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.TrashRepository
import com.example.files.domain.repository.VaultRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@HiltViewModel
class PhotoViewerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storageRepository: StorageRepository,
    private val favoritesRepository: FavoritesRepository,
    private val trashRepository: TrashRepository,
    private val vaultRepository: VaultRepository,
    private val settingsRepository: SettingsRepository,
    private val dispatchers: DispatcherProvider
) : ViewModel() {

    val favoritePaths: StateFlow<Set<String>> = favoritesRepository.observeFavoritePaths()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    suspend fun loadSiblingImages(currentItem: FileItem): Pair<List<FileItem>, Int> =
        withContext(dispatchers.io) {
            val queued = com.example.files.feature.fileops.MediaViewerQueue.consumeFor(currentItem.path)
            if (queued != null && queued.first.isNotEmpty()) {
                return@withContext queued
            }
            if (currentItem.isVaultItem) {
                val vaultImages = vaultRepository.observeVaultItems()
                    .first()
                    .map { it.toFileItem() }
                    .filter { !it.isDirectory && it.category == FileCategory.IMAGES }
                val idx = vaultImages.indexOfFirst {
                    it.path == currentItem.path ||
                        (currentItem.vaultId != null && it.vaultId == currentItem.vaultId)
                }
                return@withContext if (idx >= 0 && vaultImages.isNotEmpty()) {
                    vaultImages to idx
                } else {
                    listOf(currentItem) to 0
                }
            }

            val parentPath = currentItem.parentPath.ifBlank { File(currentItem.path).parent.orEmpty() }
            if (parentPath.isBlank()) return@withContext listOf(currentItem) to 0

            val dirResult = storageRepository.observeDirectory(parentPath).first()
            val siblings = (dirResult as? AppResult.Success)?.data
                .orEmpty()
                .filter { !it.isDirectory && it.category == FileCategory.IMAGES }
            val idx = siblings.indexOfFirst { it.path == currentItem.path }
            if (idx >= 0 && siblings.isNotEmpty()) {
                siblings to idx
            } else {
                listOf(currentItem) to 0
            }
        }

    fun recordOpened(item: FileItem) {
        if (item.isVaultItem) return
        viewModelScope.launch {
            runCatching { storageRepository.recordFileOpened(item) }
        }
    }

    fun toggleBookmark(item: FileItem, onFeedback: (String) -> Unit) {
        if (item.isVaultItem) return
        viewModelScope.launch {
            val nowFav = favoritesRepository.toggleFavorite(item)
            onFeedback(if (nowFav) "Added to Favorites" else "Removed from Favorites")
        }
    }

    suspend fun loadExifDetails(item: FileItem): FileDetails? {
        return when (val res = storageRepository.getFileDetails(item)) {
            is AppResult.Success -> res.data
            is AppResult.Error -> null
        }
    }

    fun canSaveExifRotation(item: FileItem): Boolean {
        if (item.isVaultItem || item.path.startsWith("content://")) return false
        val lower = item.name.lowercase()
        return (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) && File(item.path).canWrite()
    }

    fun saveExifRotation(
        item: FileItem,
        deltaDegrees: Int,
        onComplete: (Boolean, String) -> Unit
    ) {
        val normalizedDelta = ((deltaDegrees % 360) + 360) % 360
        if (normalizedDelta == 0) {
            onComplete(false, "No rotation to save")
            return
        }
        viewModelScope.launch {
            val result = withContext(dispatchers.io) {
                runCatching {
                    val file = File(item.path)
                    val exif = ExifInterface(file)
                    val currentDeg = exif.rotationDegrees
                    val totalDeg = (currentDeg + normalizedDelta) % 360
                    val newOrientation = when (totalDeg) {
                        90 -> ExifInterface.ORIENTATION_ROTATE_90
                        180 -> ExifInterface.ORIENTATION_ROTATE_180
                        270 -> ExifInterface.ORIENTATION_ROTATE_270
                        else -> ExifInterface.ORIENTATION_NORMAL
                    }
                    exif.setAttribute(ExifInterface.TAG_ORIENTATION, newOrientation.toString())
                    exif.saveAttributes()
                    file.setLastModified(System.currentTimeMillis())
                }
            }
            result.fold(
                onSuccess = {
                    runCatching { context.imageLoader.memoryCache?.clear() }
                    runCatching { context.imageLoader.diskCache?.clear() }
                    runCatching {
                        MediaScannerConnection.scanFile(context, arrayOf(item.path), null, null)
                    }
                    storageRepository.notifyPathsChanged(item.path, item.parentPath)
                    onComplete(true, "Saved EXIF rotation")
                },
                onFailure = { err ->
                    onComplete(false, err.message ?: "Could not save EXIF orientation")
                }
            )
        }
    }

    fun restoreFromVault(
        item: FileItem,
        onRestored: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            val vaultItem = vaultRepository.observeVaultItems().first().firstOrNull {
                (item.vaultId != null && it.id == item.vaultId) || it.encryptedFilePath == item.path
            }
            if (vaultItem == null) {
                onError("Item not found in vault")
                return@launch
            }
            when (val res = vaultRepository.exportFromVault(vaultItem, destinationDirPath = null)) {
                is AppResult.Success -> onRestored("Restored to original folder")
                is AppResult.Error -> onError(res.message)
            }
        }
    }

    fun deletePhoto(
        item: FileItem,
        onDeleted: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            if (item.isVaultItem && item.vaultId != null) {
                val vaultItem = VaultItem(
                    id = item.vaultId,
                    decryptedName = item.name,
                    encryptedFilePath = item.path,
                    originalPath = "",
                    mimeType = item.mimeType,
                    category = item.category,
                    sizeBytes = item.sizeBytes,
                    addedAtMs = item.lastModifiedMs
                )
                when (val res = vaultRepository.deleteVaultItemPermanently(vaultItem)) {
                    is AppResult.Success -> onDeleted("Deleted from vault")
                    is AppResult.Error -> onError(res.message)
                }
            } else {
                val moveToTrash = settingsRepository.getSnapshot().moveToRecycleBin
                if (moveToTrash) {
                    when (val res = trashRepository.moveToTrash(listOf(item))) {
                        is AppResult.Success -> {
                            storageRepository.notifyPathsChanged(item.path, item.parentPath)
                            onDeleted("Moved to recycle bin")
                        }
                        is AppResult.Error -> onError(res.message)
                    }
                } else {
                    val deleted = withContext(dispatchers.io) {
                        File(item.path).delete()
                    }
                    if (deleted || !File(item.path).exists()) {
                        storageRepository.notifyPathsChanged(item.path, item.parentPath)
                        onDeleted("Deleted permanently")
                    } else {
                        onError("Could not delete item")
                    }
                }
            }
        }
    }
}
