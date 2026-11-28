package com.example.files.data.apps

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.pm.PackageInfoCompat
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.PermissionHelper
import com.example.files.domain.model.ApkInstallState
import com.example.files.domain.model.ApkPackageDetails
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.ApkInstallerRepository
import com.example.files.domain.repository.AppsRepository
import com.example.files.domain.repository.SettingsRepository
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.TrashRepository
import com.example.files.domain.repository.VaultRepository
import com.topjohnwu.superuser.Shell
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ApkInstallerRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appsRepository: Lazy<AppsRepository>,
    private val trashRepository: Lazy<TrashRepository>,
    private val storageRepository: Lazy<StorageRepository>,
    private val vaultRepository: Lazy<VaultRepository>,
    private val settingsRepository: SettingsRepository,
    private val dispatchers: DispatcherProvider
) : ApkInstallerRepository {

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val _installState = MutableStateFlow<ApkInstallState>(ApkInstallState.Idle)
    override val installState: StateFlow<ApkInstallState> = _installState.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val callbackRegistered = AtomicBoolean(false)

    @Volatile
    private var activeSessionId: Int = -1

    @Volatile
    private var activeDetails: ApkPackageDetails? = null

    @Volatile
    private var dismissedDuringInstall: Boolean = false

    private val sessionCallback = object : PackageInstaller.SessionCallback() {
        override fun onCreated(sessionId: Int) {
            if (sessionId == activeSessionId) {
                val details = activeDetails ?: return
                if (!dismissedDuringInstall) {
                    _installState.update { current ->
                        if (current is ApkInstallState.Installing) current
                        else ApkInstallState.Installing(details, 0f)
                    }
                }
            }
        }

        override fun onBadgingChanged(sessionId: Int) = Unit

        override fun onActiveChanged(sessionId: Int, active: Boolean) = Unit

        override fun onProgressChanged(sessionId: Int, progress: Float) {
            if (sessionId != activeSessionId || dismissedDuringInstall) return
            val clamped = progress.coerceIn(0f, 1f)
            _installState.update { current ->
                if (current is ApkInstallState.Installing) {
                    current.copy(progress = maxOf(current.progress, clamped))
                } else {
                    current
                }
            }
        }

        override fun onFinished(sessionId: Int, success: Boolean) {
            if (sessionId == activeSessionId && success) {
                scope.launch {
                    runCatching { appsRepository.get().refreshApps() }
                }
            }
        }
    }

    private fun ensureSessionCallbackRegistered() {
        if (callbackRegistered.compareAndSet(false, true)) {
            runCatching {
                context.packageManager.packageInstaller.registerSessionCallback(
                    sessionCallback,
                    mainHandler
                )
            }.onFailure {
                callbackRegistered.set(false)
            }
        }
    }

    override fun canInstallPackages(): Boolean =
        PermissionHelper.canRequestPackageInstalls(context)

    override suspend fun inspectApk(file: FileItem): AppResult<ApkPackageDetails> =
        withContext(dispatchers.io) {
            val pm = context.packageManager
            val ext = FileCategoryClassifier.extensionOf(file.name)
            val isSplitBundle = ext in SPLIT_BUNDLE_EXTENSIONS

            val inspectRoot = File(context.cacheDir, "apk_inspect").apply { mkdirs() }
            var copiedSourceTemp: File? = null
            var effectiveFile = file

            try {
                val localFile: File = run {
                    if (file.isVaultItem && file.vaultId != null) {
                        val vaultApkDir = File(context.cacheDir, "vault_apk_cache").apply { mkdirs() }
                        val safeName = file.name.replace('/', '_').ifBlank { "vault_app.$ext" }
                        val decryptedFile = File(vaultApkDir, "${file.vaultId}_$safeName")
                        when (val streamRes = vaultRepository.get().openDecryptedStream(file.vaultId)) {
                            is AppResult.Success -> {
                                streamRes.data.use { inStream ->
                                    decryptedFile.outputStream().use { outStream ->
                                        inStream.copyTo(outStream)
                                    }
                                }
                                effectiveFile = file.copy(path = decryptedFile.absolutePath, isVaultItem = false)
                                decryptedFile
                            }
                            is AppResult.Error -> {
                                return@withContext AppResult.Error(streamRes.message)
                            }
                        }
                    } else {
                        val direct = File(file.path)
                        if (direct.exists() && direct.isFile && direct.canRead()) {
                            direct
                        } else if (!file.uriString.isNullOrBlank()) {
                            val temp = File(inspectRoot, "src_${UUID.randomUUID()}.$ext")
                            copiedSourceTemp = temp
                            val uri = Uri.parse(file.uriString)
                            val input = context.contentResolver.openInputStream(uri)
                                ?: return@withContext AppResult.Error("Unable to open APK stream.")
                            input.use { inStream ->
                                temp.outputStream().use { outStream ->
                                    inStream.copyTo(outStream)
                                }
                            }
                            temp
                        } else {
                            return@withContext AppResult.Error("APK file could not be read on storage.")
                        }
                    }
                }

                if (isSplitBundle) {
                    inspectSplitBundle(pm, effectiveFile, localFile, inspectRoot)
                } else {
                    inspectSingleApk(pm, effectiveFile, localFile)
                }
            } catch (e: Exception) {
                AppResult.Error(e.message ?: "Failed to inspect APK package.", e)
            } finally {
                copiedSourceTemp?.delete()
            }
        }

    private fun inspectSingleApk(
        pm: PackageManager,
        item: FileItem,
        apkFile: File
    ): AppResult<ApkPackageDetails> {
        val pkgInfo = parseArchiveInfo(pm, apkFile.absolutePath)
            ?: return AppResult.Error("This APK archive is invalid or corrupted.")

        pkgInfo.applicationInfo?.apply {
            sourceDir = apkFile.absolutePath
            publicSourceDir = apkFile.absolutePath
        }

        val packageName = pkgInfo.packageName
        val appLabel = pkgInfo.applicationInfo?.let { appInfo ->
            runCatching { pm.getApplicationLabel(appInfo).toString().trim() }.getOrNull()
        }?.takeIf { it.isNotEmpty() } ?: packageName

        val versionName = pkgInfo.versionName ?: "1.0"
        val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
        val permissions = extractReadablePermissions(pm, pkgInfo)

        return AppResult.Success(
            buildPackageDetails(
                pm = pm,
                file = item,
                appLabel = appLabel,
                packageName = packageName,
                versionName = versionName,
                versionCode = versionCode,
                requestedPermissions = permissions,
                isSplitBundle = false
            )
        )
    }

    private fun inspectSplitBundle(
        pm: PackageManager,
        item: FileItem,
        bundleFile: File,
        inspectRoot: File
    ): AppResult<ApkPackageDetails> {
        val tempBaseApk = File(inspectRoot, "inspect_${UUID.randomUUID()}.apk")
        try {
            ZipFile(bundleFile).use { zip ->
                val entries = zip.entries().asSequence().toList()
                val apkEntries = entries.filter { entry ->
                    !entry.isDirectory &&
                        entry.name.endsWith(".apk", ignoreCase = true) &&
                        !entry.name.startsWith("__MACOSX")
                }
                if (apkEntries.isEmpty()) {
                    return AppResult.Error("No APK split packages were found inside this bundle.")
                }

                val bundleMeta = parseBundleMetadataJson(zip, entries)
                val primaryEntry = selectPrimaryApkEntry(apkEntries, bundleMeta?.packageName)

                zip.getInputStream(primaryEntry).use { input ->
                    tempBaseApk.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }

                val pkgInfo = parseArchiveInfo(pm, tempBaseApk.absolutePath)
                    ?: return AppResult.Error("Unable to parse base APK inside split bundle.")

                pkgInfo.applicationInfo?.apply {
                    sourceDir = tempBaseApk.absolutePath
                    publicSourceDir = tempBaseApk.absolutePath
                }

                val packageName = pkgInfo.packageName.ifBlank { bundleMeta?.packageName.orEmpty() }
                if (packageName.isBlank()) {
                    return AppResult.Error("Split bundle is missing a valid package identifier.")
                }

                val archiveLabel = pkgInfo.applicationInfo?.let { appInfo ->
                    runCatching { pm.getApplicationLabel(appInfo).toString().trim() }.getOrNull()
                }
                val appLabel = when {
                    !archiveLabel.isNullOrBlank() && archiveLabel != packageName && !archiveLabel.startsWith("@") ->
                        archiveLabel
                    !bundleMeta?.appLabel.isNullOrBlank() -> bundleMeta!!.appLabel!!
                    !archiveLabel.isNullOrBlank() -> archiveLabel
                    else -> packageName
                }

                val versionName = pkgInfo.versionName
                    ?.takeIf { it.isNotBlank() }
                    ?: bundleMeta?.versionName
                    ?: "1.0"
                val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
                    .takeIf { it > 0L }
                    ?: bundleMeta?.versionCode
                    ?: 1L
                val permissions = extractReadablePermissions(pm, pkgInfo)

                return AppResult.Success(
                    buildPackageDetails(
                        pm = pm,
                        file = item,
                        appLabel = appLabel,
                        packageName = packageName,
                        versionName = versionName,
                        versionCode = versionCode,
                        requestedPermissions = permissions,
                        isSplitBundle = true
                    )
                )
            }
        } finally {
            tempBaseApk.delete()
        }
    }

    private fun buildPackageDetails(
        pm: PackageManager,
        file: FileItem,
        appLabel: String,
        packageName: String,
        versionName: String,
        versionCode: Long,
        requestedPermissions: List<String>,
        isSplitBundle: Boolean
    ): ApkPackageDetails {
        val installedInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.MATCH_DISABLED_COMPONENTS)
            }
        }.getOrNull()

        val installedVersionName = installedInfo?.versionName
        val installedVersionCode = installedInfo?.let { PackageInfoCompat.getLongVersionCode(it) }
        val scenario = ApkVersionComparator.determineScenario(versionCode, installedVersionCode)

        return ApkPackageDetails(
            file = file,
            appLabel = appLabel,
            packageName = packageName,
            versionName = versionName,
            versionCode = versionCode,
            installedVersionName = installedVersionName,
            installedVersionCode = installedVersionCode,
            scenario = scenario,
            requestedPermissions = requestedPermissions,
            isSplitBundle = isSplitBundle
        )
    }

    override suspend fun prepareInstall(file: FileItem) {
        when (val result = inspectApk(file)) {
            is AppResult.Success -> {
                dismissedDuringInstall = false
                activeDetails = result.data
                _installState.value = ApkInstallState.Confirm(
                    details = result.data,
                    needsUnknownSourcesPermission = !canInstallPackages()
                )
            }
            is AppResult.Error -> {
                _installState.value = ApkInstallState.Failed(
                    details = null,
                    message = result.message
                )
            }
        }
    }

    override suspend fun startInstallSession(
        details: ApkPackageDetails,
        useRootForDowngrade: Boolean
    ) {
        dismissedDuringInstall = false
        activeDetails = details

        val rootEnabled = runCatching { settingsRepository.getSnapshot().rootAccess }.getOrDefault(false)
        if (useRootForDowngrade && rootEnabled) {
            installViaRootShell(details)
            return
        }

        if (!canInstallPackages()) {
            _installState.value = ApkInstallState.Confirm(
                details = details,
                needsUnknownSourcesPermission = true
            )
            return
        }

        ensureSessionCallbackRegistered()

        withContext(dispatchers.io) {
            _installState.value = ApkInstallState.Installing(details = details, progress = 0f)
            val packageInstaller = context.packageManager.packageInstaller
            var createdSessionId = -1

            try {
                val apkFile = File(details.file.path)
                val totalBytes = computeTotalStagingBytes(details, apkFile)

                val params = PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL
                ).apply {
                    setAppPackageName(details.packageName)
                    setAppLabel(details.appLabel)
                    if (totalBytes > 0L) {
                        setSize(totalBytes)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                    }
                }

                createdSessionId = packageInstaller.createSession(params)
                activeSessionId = createdSessionId

                packageInstaller.openSession(createdSessionId).use { session ->
                    if (details.isSplitBundle) {
                        stageSplitBundleToSession(
                            session = session,
                            details = details,
                            bundleFile = apkFile,
                            totalBytes = totalBytes
                        )
                    } else {
                        stageSingleApkToSession(
                            session = session,
                            details = details,
                            apkFile = apkFile,
                            totalBytes = totalBytes
                        )
                    }

                    val callbackIntent = Intent(context, ApkInstallReceiver::class.java).apply {
                        action = ACTION_APK_INSTALL_STATUS
                        setPackage(context.packageName)
                        putExtra(EXTRA_EXPECTED_SESSION_ID, createdSessionId)
                    }
                    val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            PendingIntent.FLAG_MUTABLE
                        } else {
                            0
                        }
                    val pendingIntent = PendingIntent.getBroadcast(
                        context,
                        createdSessionId,
                        callbackIntent,
                        pendingFlags
                    )
                    session.commit(pendingIntent.intentSender)
                }
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (createdSessionId != -1) {
                    runCatching { packageInstaller.abandonSession(createdSessionId) }
                }
                activeSessionId = -1
                _installState.value = ApkInstallState.Failed(
                    details = details,
                    message = mapExceptionToInstallMessage(e)
                )
            }
        }
    }

    private suspend fun stageSingleApkToSession(
        session: PackageInstaller.Session,
        details: ApkPackageDetails,
        apkFile: File,
        totalBytes: Long
    ) {
        val openStream: InputStream = if (apkFile.exists() && apkFile.canRead()) {
            apkFile.inputStream()
        } else if (!details.file.uriString.isNullOrBlank()) {
            context.contentResolver.openInputStream(Uri.parse(details.file.uriString))
                ?: throw IllegalStateException("Cannot read APK input stream.")
        } else {
            throw IllegalStateException("APK file does not exist at ${details.file.path}.")
        }

        openStream.use { input ->
            val declaredSize = if (totalBytes > 0L) totalBytes else -1L
            session.openWrite("base.apk", 0L, declaredSize).use { output ->
                val buffer = ByteArray(64 * 1024)
                var written = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    written += read
                    if (totalBytes > 0L) {
                        val stagingFraction = (written.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                        session.setStagingProgress(stagingFraction)
                        updateStagingProgressUi(stagingFraction * 0.9f)
                    }
                }
                session.fsync(output)
            }
        }
    }

    private suspend fun stageSplitBundleToSession(
        session: PackageInstaller.Session,
        details: ApkPackageDetails,
        bundleFile: File,
        totalBytes: Long
    ) {
        if (!bundleFile.exists() || !bundleFile.canRead()) {
            throw IllegalStateException("Split APK bundle is not readable.")
        }

        ZipFile(bundleFile).use { zip ->
            val apkEntries = zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.endsWith(".apk", ignoreCase = true) && !it.name.startsWith("__MACOSX") }
                .toList()

            if (apkEntries.isEmpty()) {
                throw IllegalStateException("No installable APK splits found inside bundle.")
            }

            val buffer = ByteArray(64 * 1024)
            var cumulativeWritten = 0L

            apkEntries.forEachIndexed { index, entry ->
                currentCoroutineContext().ensureActive()
                val baseName = File(entry.name).name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val splitEntryName = "split_${index}_$baseName"
                val entrySize = if (entry.size > 0L) entry.size else -1L

                zip.getInputStream(entry).use { input ->
                    session.openWrite(splitEntryName, 0L, entrySize).use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            cumulativeWritten += read
                            if (totalBytes > 0L) {
                                val stagingFraction = (cumulativeWritten.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                session.setStagingProgress(stagingFraction)
                                updateStagingProgressUi(stagingFraction * 0.9f)
                            }
                        }
                        session.fsync(output)
                    }
                }
            }
        }
    }

    private fun updateStagingProgressUi(progress: Float) {
        if (dismissedDuringInstall) return
        _installState.update { current ->
            if (current is ApkInstallState.Installing) {
                current.copy(progress = maxOf(current.progress, progress.coerceIn(0f, 0.95f)))
            } else {
                current
            }
        }
    }

    private suspend fun installViaRootShell(details: ApkPackageDetails) =
        withContext(dispatchers.io) {
            _installState.value = ApkInstallState.Installing(details = details, progress = 0.05f)
            val shell = runCatching { Shell.getShell() }.getOrNull()
            if (shell == null || !shell.isRoot) {
                _installState.value = ApkInstallState.Failed(
                    details = details,
                    message = "Root access was not granted. Cannot perform root downgrade install."
                )
                return@withContext
            }

            val stageId = UUID.randomUUID().toString().replace("-", "")
            val rootStageDir = "/data/local/tmp/files_apk_$stageId"
            var tempExtractedDir: File? = null

            try {
                Shell.cmd("mkdir -p '$rootStageDir' && chmod 755 '$rootStageDir'").exec()
                val sourceFile = File(details.file.path)

                if (details.isSplitBundle) {
                    val localExtract = File(context.cacheDir, "apk_root_$stageId").apply { mkdirs() }
                    tempExtractedDir = localExtract
                    ZipFile(sourceFile).use { zip ->
                        val apkEntries = zip.entries().asSequence()
                            .filter { !it.isDirectory && it.name.endsWith(".apk", ignoreCase = true) && !it.name.startsWith("__MACOSX") }
                            .toList()
                        if (apkEntries.isEmpty()) {
                            _installState.value = ApkInstallState.Failed(details, "No APK splits found in bundle.")
                            return@withContext
                        }
                        apkEntries.forEachIndexed { idx, entry ->
                            currentCoroutineContext().ensureActive()
                            val safeName = "split_${idx}_${File(entry.name).name.replace(Regex("[^a-zA-Z0-9._-]"), "_")}"
                            val outApk = File(localExtract, safeName)
                            zip.getInputStream(entry).use { input ->
                                outApk.outputStream().use { out -> input.copyTo(out) }
                            }
                            val quotedSrc = shellQuote(outApk.absolutePath)
                            Shell.cmd("cp $quotedSrc '$rootStageDir/$safeName' && chmod 644 '$rootStageDir/$safeName'").exec()
                            val pct = 0.1f + 0.55f * ((idx + 1).toFloat() / apkEntries.size.toFloat())
                            updateStagingProgressUi(pct)
                        }
                    }
                } else {
                    val quotedSrc = shellQuote(sourceFile.absolutePath)
                    val copyRes = Shell.cmd(
                        "cp $quotedSrc '$rootStageDir/base.apk' && chmod 644 '$rootStageDir/base.apk'"
                    ).exec()
                    if (!copyRes.isSuccess) {
                        _installState.value = ApkInstallState.Failed(
                            details = details,
                            message = "Failed to stage APK into temporary installer directory."
                        )
                        return@withContext
                    }
                    updateStagingProgressUi(0.65f)
                }

                val installRes = Shell.cmd("pm install -r -d '$rootStageDir'/*.apk").exec()
                val combinedOutput = (installRes.out + installRes.err).joinToString("\n")

                if (installRes.isSuccess && combinedOutput.contains("Success", ignoreCase = true)) {
                    runCatching { appsRepository.get().refreshApps() }
                    runCatching { storageRepository.get().refreshStorageBreakdown() }
                    if (!dismissedDuringInstall) {
                        _installState.value = ApkInstallState.Succeeded(
                            details = details,
                            deleteApkChecked = false
                        )
                    } else {
                        _installState.value = ApkInstallState.Idle
                    }
                } else {
                    _installState.value = ApkInstallState.Failed(
                        details = details,
                        message = formatPmOutputError(combinedOutput)
                    )
                }
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                _installState.value = ApkInstallState.Failed(
                    details = details,
                    message = e.message ?: "Root APK installation failed."
                )
            } finally {
                tempExtractedDir?.deleteRecursively()
                runCatching { Shell.cmd("rm -rf '$rootStageDir'").exec() }
            }
        }

    internal fun onInstallStatusReceived(
        sessionId: Int,
        status: Int,
        statusMessage: String?,
        confirmIntent: Intent?
    ) {
        if (activeSessionId != -1 && sessionId != -1 && sessionId != activeSessionId) {
            return
        }
        val details = activeDetails

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                if (confirmIntent != null && details != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    dismissedDuringInstall = false
                    _installState.value = ApkInstallState.PendingUserConfirmation(
                        details = details,
                        confirmIntent = confirmIntent
                    )
                } else {
                    activeSessionId = -1
                    _installState.value = ApkInstallState.Failed(
                        details = details,
                        message = "Android package installer confirmation screen could not be launched."
                    )
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                activeSessionId = -1
                scope.launch {
                    runCatching { appsRepository.get().refreshApps() }
                    runCatching { storageRepository.get().refreshStorageBreakdown() }
                }
                if (details != null && !dismissedDuringInstall) {
                    _installState.value = ApkInstallState.Succeeded(
                        details = details,
                        deleteApkChecked = false
                    )
                } else {
                    activeDetails = null
                    _installState.value = ApkInstallState.Idle
                }
            }

            else -> {
                activeSessionId = -1
                val humanMessage = mapFailureStatusToMessage(status, statusMessage)
                if (!dismissedDuringInstall) {
                    _installState.value = ApkInstallState.Failed(
                        details = details,
                        message = humanMessage
                    )
                } else {
                    activeDetails = null
                    _installState.value = ApkInstallState.Idle
                }
            }
        }
    }

    override fun toggleDeleteApkAfterInstall(checked: Boolean) {
        _installState.update { current ->
            if (current is ApkInstallState.Succeeded) {
                current.copy(deleteApkChecked = checked)
            } else {
                current
            }
        }
    }

    override suspend fun finishAndDismiss(deleteApkToTrash: Boolean) {
        val details = when (val state = _installState.value) {
            is ApkInstallState.Succeeded -> state.details
            is ApkInstallState.Confirm -> state.details
            is ApkInstallState.Failed -> state.details
            is ApkInstallState.Installing -> state.details
            is ApkInstallState.PendingUserConfirmation -> state.details
            ApkInstallState.Idle -> activeDetails
        }

        if (deleteApkToTrash && details != null) {
            withContext(dispatchers.io) {
                trashRepository.get().moveToTrash(listOf(details.file))
                (appsRepository.get() as? AppsRepositoryImpl)?.notifyApkFilesChanged()
                runCatching { storageRepository.get().refreshStorageBreakdown() }
            }
        }

        activeSessionId = -1
        activeDetails = null
        dismissedDuringInstall = false
        _installState.value = ApkInstallState.Idle
    }

    override fun dismissSheet() {
        val current = _installState.value
        if (current is ApkInstallState.Installing || current is ApkInstallState.PendingUserConfirmation) {
            // Section 1.12: Closing the sheet during install must NOT cancel the ongoing session.
            dismissedDuringInstall = true
            _installState.value = ApkInstallState.Idle
        } else {
            activeSessionId = -1
            activeDetails = null
            dismissedDuringInstall = false
            _installState.value = ApkInstallState.Idle
        }
    }

    private fun computeTotalStagingBytes(details: ApkPackageDetails, file: File): Long {
        if (!details.isSplitBundle) {
            return file.length().takeIf { it > 0L } ?: details.file.sizeBytes
        }
        return runCatching {
            ZipFile(file).use { zip ->
                zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.endsWith(".apk", ignoreCase = true) && !it.name.startsWith("__MACOSX") }
                    .sumOf { it.size.coerceAtLeast(0L) }
            }
        }.getOrDefault(0L)
    }

    private fun parseArchiveInfo(pm: PackageManager, archivePath: String): PackageInfo? {
        val flags = PackageManager.GET_PERMISSIONS
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                archivePath,
                PackageManager.PackageInfoFlags.of(flags.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(archivePath, flags)
        }
    }

    private fun extractReadablePermissions(pm: PackageManager, pkgInfo: PackageInfo): List<String> {
        val raw = pkgInfo.requestedPermissions ?: return emptyList()
        val seen = LinkedHashSet<String>()
        for (perm in raw) {
            seen.add(PermissionLabelFormatter.formatReadablePermission(pm, perm))
        }
        return seen.toList()
    }

    private data class BundleMetadata(
        val packageName: String?,
        val appLabel: String?,
        val versionName: String?,
        val versionCode: Long?
    )

    private fun parseBundleMetadataJson(zip: ZipFile, entries: List<ZipEntry>): BundleMetadata? {
        val metaEntry = entries.firstOrNull { entry ->
            !entry.isDirectory && (
                entry.name.equals("manifest.json", ignoreCase = true) ||
                    entry.name.equals("info.json", ignoreCase = true)
                )
        } ?: return null

        return runCatching {
            val rawJson = zip.getInputStream(metaEntry).bufferedReader().use { it.readText() }
            val obj = Json.parseToJsonElement(rawJson).jsonObject
            val pkg = (obj["package_name"] ?: obj["pname"] ?: obj["packageName"])
                ?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            val label = (obj["name"] ?: obj["app_name"] ?: obj["label"])
                ?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            val verName = (obj["version_name"] ?: obj["versionName"])
                ?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            val verCode = (obj["version_code"] ?: obj["versioncode"] ?: obj["versionCode"])
                ?.jsonPrimitive?.content?.toLongOrNull()
            BundleMetadata(
                packageName = pkg,
                appLabel = label,
                versionName = verName,
                versionCode = verCode
            )
        }.getOrNull()
    }

    private fun selectPrimaryApkEntry(
        apkEntries: List<ZipEntry>,
        expectedPackageName: String?
    ): ZipEntry {
        apkEntries.firstOrNull { entry ->
            val fileName = File(entry.name).name
            fileName.equals("base.apk", ignoreCase = true) ||
                fileName.equals("base-master.apk", ignoreCase = true)
        }?.let { return it }

        if (!expectedPackageName.isNullOrBlank()) {
            apkEntries.firstOrNull { entry ->
                File(entry.name).name.equals("$expectedPackageName.apk", ignoreCase = true)
            }?.let { return it }
        }

        apkEntries.firstOrNull { entry ->
            val fileName = File(entry.name).name.lowercase()
            !fileName.startsWith("config.") && !fileName.contains("split_config")
        }?.let { return it }

        return apkEntries.maxBy { it.size }
    }

    private fun mapFailureStatusToMessage(status: Int, statusMessage: String?): String {
        return when (status) {
            PackageInstaller.STATUS_FAILURE_ABORTED ->
                "Installation was cancelled."
            PackageInstaller.STATUS_FAILURE_BLOCKED ->
                "Installation was blocked by device policy or Play Protect."
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                if (statusMessage?.contains("VERSION_DOWNGRADE", ignoreCase = true) == true) {
                    "Android blocked downgrading to an older version. Uninstall the current app first or enable Root access."
                } else {
                    "This APK is signed with a different certificate than the installed app. Uninstall the current version first."
                }
            }
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                "This app is incompatible with your phone's processor architecture or Android version."
            PackageInstaller.STATUS_FAILURE_INVALID ->
                "The APK package is corrupted, incomplete, or has an invalid signature."
            PackageInstaller.STATUS_FAILURE_STORAGE ->
                "There isn't enough free storage space to install this app."
            STATUS_FAILURE_TIMEOUT_CODE ->
                "The installation timed out before completing."
            else -> statusMessage?.takeIf { it.isNotBlank() }
                ?: "Installation failed (error code $status)."
        }
    }

    private fun formatPmOutputError(rawOutput: String): String {
        return when {
            rawOutput.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE", ignoreCase = true) ->
                "Signature mismatch with the currently installed app. Uninstall the existing app first."
            rawOutput.contains("INSTALL_FAILED_NO_MATCHING_ABIS", ignoreCase = true) ->
                "Incompatible CPU architecture (no matching native libraries for this device)."
            rawOutput.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE", ignoreCase = true) ->
                "Not enough free storage space to install this app."
            rawOutput.contains("INSTALL_FAILED_OLDER_SDK", ignoreCase = true) ->
                "This app requires a newer version of Android."
            rawOutput.contains("INSTALL_PARSE_FAILED", ignoreCase = true) ->
                "The APK file could not be parsed or has an invalid signature."
            else -> rawOutput.lineSequence()
                .firstOrNull { it.contains("Failure", ignoreCase = true) }
                ?.trim()
                ?: rawOutput.trim().ifEmpty { "Root package installation failed." }
        }
    }

    private fun mapExceptionToInstallMessage(e: Exception): String {
        val msg = e.message.orEmpty()
        return when {
            msg.contains("ENOSPC", ignoreCase = true) || msg.contains("space", ignoreCase = true) ->
                "Not enough free storage space to stage this APK."
            msg.isNotBlank() -> msg
            else -> "Failed to stage APK installation session."
        }
    }

    private fun shellQuote(raw: String): String {
        require(!raw.contains('\u0000')) { "Invalid path" }
        return "'" + raw.replace("'", "'\\''") + "'"
    }

    companion object {
        const val ACTION_APK_INSTALL_STATUS = "com.example.files.action.APK_INSTALL_STATUS"
        const val EXTRA_EXPECTED_SESSION_ID = "extra_expected_session_id"
        private const val STATUS_FAILURE_TIMEOUT_CODE = 7
        private val SPLIT_BUNDLE_EXTENSIONS = setOf("apkm", "xapk", "apks")
    }
}
