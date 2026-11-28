package com.example.files.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class FileCategory(val displayName: String) {
    IMAGES("Images"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    DOWNLOADS("Downloads"),
    APPS("Apps"),
    ARCHIVES("Archives"),
    TEXT("Text"),
    OTHER("Other")
}

data class StorageVolumeInfo(
    val id: String,
    val name: String,
    val rootPath: String?,
    val safTreeUri: String?,
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
    val isPrimary: Boolean,
    val isRemovable: Boolean,
    val isMounted: Boolean,
    val hasWriteAccess: Boolean
)

data class StorageBreakdown(
    val totalBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val imagesBytes: Long = 0L,
    val videosBytes: Long = 0L,
    val audioBytes: Long = 0L,
    val documentsBytes: Long = 0L,
    val appsBytes: Long = 0L,
    val systemBytes: Long = 0L,
    val otherBytes: Long = 0L,
    val cleanableCount: Int = 0,
    val cleanableBytes: Long = 0L
)

@Serializable
data class FileItem(
    val id: String,
    val name: String,
    val path: String,
    val uriString: String? = null,
    val parentPath: String = "",
    val parentDisplayName: String = "Internal storage",
    val isDirectory: Boolean = false,
    val sizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val mimeType: String = "application/octet-stream",
    val category: FileCategory = FileCategory.OTHER,
    val childCount: Int? = null,
    val isHidden: Boolean = name.startsWith("."),
    val unixPermissions: String? = null,
    val ownerGroup: String? = null,
    val volumeId: String = "primary",
    val isVaultItem: Boolean = false,
    val vaultId: Long? = null
)

data class FileDetails(
    val item: FileItem,
    val createdMs: Long? = null,
    val accessedMs: Long? = null,
    val permissions: String? = null,
    val owner: String? = null,
    val recursiveItemCount: Int? = null,
    val recursiveFolderSize: Long? = null,
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    val cameraMakeModel: String? = null,
    val dateTaken: String? = null,
    val apertureIsoExposure: String? = null,
    val gpsCoordinates: String? = null,
    val exifOrientationDegrees: Int = 0,
    val durationMs: Long? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val bitrateKbps: Int? = null
)

data class FileHashes(
    val md5: String,
    val sha1: String,
    val sha256: String
)

data class TrashItem(
    val id: Long,
    val name: String,
    val originalPath: String,
    val trashPath: String,
    val originalParentLabel: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val deletedAtMs: Long,
    val mimeType: String,
    val category: FileCategory,
    val volumeId: String
) {
    fun daysElapsed(nowMs: Long = System.currentTimeMillis()): Int {
        val diff = (nowMs - deletedAtMs).coerceAtLeast(0L)
        return (diff / 86_400_000L).toInt()
    }

    fun daysRemaining(keepDays: Int, nowMs: Long = System.currentTimeMillis()): Int =
        (keepDays - daysElapsed(nowMs)).coerceAtLeast(0)
}

data class FavoriteItem(
    val path: String,
    val displayName: String,
    val isDirectory: Boolean,
    val addedAtMs: Long,
    val resolvedItem: FileItem?,
    val exists: Boolean
)

data class VaultItem(
    val id: Long,
    val decryptedName: String,
    val encryptedFilePath: String,
    val originalPath: String,
    val mimeType: String,
    val category: FileCategory,
    val sizeBytes: Long,
    val addedAtMs: Long
) {
    fun toFileItem(): FileItem = FileItem(
        id = "vault:$id",
        name = decryptedName,
        path = encryptedFilePath,
        parentPath = "Private vault",
        parentDisplayName = "Private vault",
        isDirectory = false,
        sizeBytes = sizeBytes,
        lastModifiedMs = addedAtMs,
        mimeType = mimeType,
        category = category,
        isHidden = false,
        isVaultItem = true,
        vaultId = id
    )
}
