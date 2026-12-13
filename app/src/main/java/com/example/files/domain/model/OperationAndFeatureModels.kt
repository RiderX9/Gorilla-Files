package com.example.files.domain.model

import android.content.Intent

enum class ClipboardMode { CUT, COPY }

data class ClipboardPayload(
    val mode: ClipboardMode,
    val items: List<FileItem>
)

enum class ConflictAction { REPLACE, KEEP_BOTH, SKIP }

data class ConflictRequest(
    val id: String,
    val sourceName: String,
    val destinationPath: String,
    val isDirectory: Boolean
)

data class ConflictDecision(
    val action: ConflictAction,
    val applyToAll: Boolean
)

enum class ArchiveFormat(val label: String, val extension: String, val supportsPasswordWrite: Boolean) {
    ZIP("ZIP", ".zip", true),
    SEVEN_Z("7z", ".7z", false),
    TAR_GZ("TAR.GZ", ".tar.gz", false)
}

data class ArchiveEntryItem(
    val entryPath: String,
    val name: String,
    val parentEntryPath: String,
    val isDirectory: Boolean,
    val uncompressedSize: Long,
    val compressedSize: Long,
    val lastModifiedMs: Long,
    val isEncrypted: Boolean
)

data class ArchiveSummary(
    val formatLabel: String,
    val isEncrypted: Boolean,
    val totalEntries: Int,
    val entries: List<ArchiveEntryItem>
)

enum class FileOperationType {
    COPY,
    MOVE,
    DELETE_TO_TRASH,
    DELETE_PERMANENT,
    RESTORE_TRASH,
    COMPRESS,
    EXTRACT,
    IMPORT_TO_VAULT,
    EXPORT_FROM_VAULT
}

data class UndoToken(
    val id: String,
    val message: String,
    val createdPaths: List<String> = emptyList(),
    val movedPairs: List<Pair<String, String>> = emptyList(), // (fromPath, currentPath)
    val trashIds: List<Long> = emptyList()
)

data class FileOperationProgress(
    val opId: String,
    val type: FileOperationType,
    val title: String,
    val currentFileName: String = "",
    val processedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val processedItems: Int = 0,
    val totalItems: Int = 0,
    val bytesPerSecond: Long = 0L,
    val isPaused: Boolean = false,
    val isRunning: Boolean = false,
    val conflictRequest: ConflictRequest? = null,
    val errorMessage: String? = null,
    val completedMessage: String? = null,
    val undoToken: UndoToken? = null
) {
    val fraction: Float
        get() = when {
            totalBytes > 0L -> (processedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            totalItems > 0 -> (processedItems.toFloat() / totalItems.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

enum class AppSegment(val label: String) {
    USER("Installed"),
    SYSTEM("System")
}

enum class AppFilterChip(val label: String) {
    ALL("All"),
    LARGE("Large"),
    UNUSED("Unused"),
    GAMES("Games"),
    APKS("APKs")
}

data class PermissionGrantInfo(
    val name: String,
    val readableName: String,
    val isGranted: Boolean
)

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val isSystemApp: Boolean,
    val isEnabled: Boolean,
    val isGame: Boolean,
    val appBytes: Long,
    val dataBytes: Long,
    val cacheBytes: Long,
    val lastUsedMs: Long,
    val firstInstallMs: Long,
    val lastUpdateMs: Long,
    val targetSdk: Int,
    val sourceApkPath: String?,
    val permissions: List<PermissionGrantInfo> = emptyList()
) {
    val totalBytes: Long get() = appBytes + dataBytes + cacheBytes
}

enum class ApkInstallScenario {
    INSTALL,
    UPDATE,
    REINSTALL,
    DOWNGRADE
}

data class ApkPackageDetails(
    val file: FileItem,
    val appLabel: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val installedVersionName: String?,
    val installedVersionCode: Long?,
    val scenario: ApkInstallScenario,
    val requestedPermissions: List<String>,
    val isSplitBundle: Boolean
)

sealed interface ApkInstallState {
    data object Idle : ApkInstallState
    data class Confirm(val details: ApkPackageDetails, val needsUnknownSourcesPermission: Boolean) : ApkInstallState
    data class Installing(val details: ApkPackageDetails, val progress: Float) : ApkInstallState
    data class PendingUserConfirmation(val details: ApkPackageDetails, val confirmIntent: Intent) : ApkInstallState
    data class Succeeded(val details: ApkPackageDetails, val deleteApkChecked: Boolean = false) : ApkInstallState
    data class Failed(val details: ApkPackageDetails?, val message: String) : ApkInstallState
}

enum class CleanerCategory(val headerTitle: String) {
    DUPLICATES("Duplicates"),
    LARGE_FILES("Large files (100 MB+)"),
    JUNK("Junk & temporary files"),
    OLD_DOWNLOADS("Old downloads (30+ days)")
}

data class CleanerCandidate(
    val file: FileItem,
    val category: CleanerCategory,
    val groupKey: String,
    val groupSubtitle: String,
    val defaultSelected: Boolean,
    val isOriginalInGroup: Boolean = false
)

data class CleanerScanState(
    val isScanning: Boolean = false,
    val progressFraction: Float = 0f,
    val stageLabel: String = "",
    val candidates: List<CleanerCandidate> = emptyList(),
    val hasCompletedScan: Boolean = false
)

data class AudioTechInfo(
    val format: String = "",
    val codec: String = "",
    val encoding: String = "",
    val bitrateKbps: Int = 0,
    val bitDepth: Int = 0,
    val sampleRateHz: Int = 0,
    val channels: Int = 0,
    val isLossless: Boolean = false
)

data class AudioPlaybackState(
    val isPlaying: Boolean = false,
    val currentItem: FileItem? = null,
    val queue: List<FileItem> = emptyList(),
    val currentIndex: Int = -1,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val embeddedArt: ByteArray? = null,
    val shuffle: Boolean = false,
    val repeatMode: Int = 0,
    val techInfo: AudioTechInfo? = null
)
