package com.example.files.feature.fileops

import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.example.files.BuildConfig
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.FileItem
import com.example.files.service.PinShortcutReceiver
import java.io.File

object FileSystemActions {

    const val ACTION_OPEN_SHORTCUT = "com.example.files.ACTION_OPEN_SHORTCUT"
    const val EXTRA_SHORTCUT_PATH = "extra_shortcut_path"
    const val EXTRA_SHORTCUT_IS_DIR = "extra_shortcut_is_dir"

    fun resolveContentUri(context: Context, item: FileItem): Uri? {
        if (!item.uriString.isNullOrBlank() && item.uriString.startsWith("content://")) {
            return Uri.parse(item.uriString)
        }
        val f = File(item.path)
        if (!f.exists()) return null
        return runCatching {
            FileProvider.getUriForFile(context, BuildConfig.FILE_PROVIDER_AUTHORITY, f)
        }.getOrNull()
    }

    fun shareItems(
        context: Context,
        items: List<FileItem>,
        onMessage: (String) -> Unit
    ) {
        val fileItems = items.filter { !it.isDirectory }
        if (fileItems.isEmpty()) {
            onMessage("Only files can be shared")
            return
        }

        val uris = ArrayList<Uri>()
        val mimes = LinkedHashSet<String>()
        for (item in fileItems) {
            val uri = resolveContentUri(context, item)
            if (uri != null) {
                uris.add(uri)
                val mime = item.mimeType.ifBlank { FileCategoryClassifier.mimeTypeForName(item.name) }
                mimes.add(mime)
            }
        }
        if (uris.isEmpty()) {
            onMessage("Could not prepare files for sharing")
            return
        }

        val resolvedMime = computeCommonMimeType(mimes)
        val shareIntent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = resolvedMime
                putExtra(Intent.EXTRA_STREAM, uris[0])
                clipData = ClipData.newRawUri(fileItems[0].name, uris[0])
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = resolvedMime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                val clip = ClipData.newRawUri(fileItems[0].name, uris[0])
                for (i in 1 until uris.size) {
                    clip.addItem(ClipData.Item(uris[i]))
                }
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        runCatching {
            val chooser = Intent.createChooser(shareIntent, "Share")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        }.onFailure {
            onMessage("No app available to share this file")
        }
    }

    fun stageStreamToCache(
        context: Context,
        fileName: String,
        inputStream: java.io.InputStream?
    ): File? {
        val stream = inputStream ?: return null
        return runCatching {
            val shareDir = File(context.cacheDir, "root_share").apply { mkdirs() }
            val cutoffMs = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
            shareDir.listFiles()?.forEach { old ->
                if (old.isFile && old.lastModified() < cutoffMs) {
                    old.delete()
                }
            }
            val safeName = fileName.replace('/', '_').ifBlank { "shared_file" }
            val outFile = File(shareDir, "${System.currentTimeMillis()}_$safeName")
            stream.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            outFile
        }.getOrNull()
    }

    fun shareEphemeralFile(
        context: Context,
        file: File,
        mimeType: String,
        displayName: String,
        onMessage: (String) -> Unit
    ) {
        val uri = runCatching {
            FileProvider.getUriForFile(context, BuildConfig.FILE_PROVIDER_AUTHORITY, file)
        }.getOrElse {
            onMessage("Could not prepare encrypted file for sharing")
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(displayName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(intent, "Share $displayName")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            onMessage("No app available to share this file")
        }
    }

    fun shareEphemeralFiles(
        context: Context,
        files: List<File>,
        mimeTypes: List<String>,
        onMessage: (String) -> Unit
    ) {
        if (files.isEmpty()) return
        if (files.size == 1) {
            shareEphemeralFile(
                context = context,
                file = files.first(),
                mimeType = mimeTypes.firstOrNull().orEmpty(),
                displayName = files.first().name,
                onMessage = onMessage
            )
            return
        }
        val uris = ArrayList<Uri>(files.size)
        for (f in files) {
            val uri = runCatching {
                FileProvider.getUriForFile(context, BuildConfig.FILE_PROVIDER_AUTHORITY, f)
            }.getOrElse {
                onMessage("Could not prepare encrypted files for sharing")
                return
            }
            uris.add(uri)
        }
        val commonMime = mimeTypes.map { it.ifBlank { "*/*" } }.distinct().singleOrNull() ?: "*/*"
        val clip = ClipData.newRawUri("Shared files", uris.first()).apply {
            for (i in 1 until uris.size) {
                addItem(ClipData.Item(uris[i]))
            }
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = commonMime
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(intent, "Share ${files.size} items")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            onMessage("No app available to share these files")
        }
    }

    fun openWithExternalApp(
        context: Context,
        item: FileItem,
        onMessage: (String) -> Unit
    ) {
        if (item.isDirectory) {
            onMessage("Folders open inside Files")
            return
        }
        val uri = resolveContentUri(context, item)
        if (uri == null) {
            onMessage("File is no longer available")
            return
        }
        val mime = item.mimeType.ifBlank { FileCategoryClassifier.mimeTypeForName(item.name) }
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            val chooser = Intent.createChooser(viewIntent, "Open with")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        }.onFailure {
            onMessage("No app installed to open this file type")
        }
    }

    fun copyTextToClipboard(
        context: Context,
        label: String,
        text: String,
        toastText: String,
        onMessage: (String) -> Unit
    ) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            onMessage(toastText)
        } else {
            onMessage("Clipboard is unavailable")
        }
    }

    fun pinShortcutToLauncher(
        context: Context,
        targetActivityClass: Class<*>,
        item: FileItem,
        onMessage: (String) -> Unit
    ) {
        val shortcutManager = context.getSystemService(ShortcutManager::class.java)
        if (shortcutManager == null || !shortcutManager.isRequestPinShortcutSupported) {
            onMessage("Your home screen launcher doesn’t support pinned shortcuts")
            return
        }

        val launchIntent = Intent(context, targetActivityClass).apply {
            action = ACTION_OPEN_SHORTCUT
            putExtra(EXTRA_SHORTCUT_PATH, item.path)
            putExtra(EXTRA_SHORTCUT_IS_DIR, item.isDirectory)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val shortcutIcon = buildShortcutTileBitmap(item)
        val shortcutId = "pin_${item.path.hashCode()}_${System.currentTimeMillis()}"
        val info = ShortcutInfo.Builder(context, shortcutId)
            .setShortLabel(item.name.take(24).ifBlank { "File" })
            .setLongLabel(item.name.ifBlank { "File" })
            .setIcon(Icon.createWithBitmap(shortcutIcon))
            .setIntent(launchIntent)
            .build()

        val callbackIntent = Intent(context, PinShortcutReceiver::class.java).apply {
            setPackage(context.packageName)
            putExtra(PinShortcutReceiver.EXTRA_LABEL, item.name)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val successCallback = PendingIntent.getBroadcast(
            context,
            shortcutId.hashCode(),
            callbackIntent,
            flags
        )

        val accepted = shortcutManager.requestPinShortcut(info, successCallback.intentSender)
        if (!accepted) {
            onMessage("Could not request home screen shortcut")
        }
    }

    private fun buildShortcutTileBitmap(item: FileItem): Bitmap {
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgHex = if (item.isDirectory) {
            0xFFE3A23B.toInt()
        } else {
            when (item.category) {
                FileCategory.IMAGES -> 0xFF4F8FD9.toInt()
                FileCategory.VIDEOS -> 0xFFD9645A.toInt()
                FileCategory.AUDIO -> 0xFF8A6FD1.toInt()
                FileCategory.DOCUMENTS -> 0xFFE3A23B.toInt()
                FileCategory.DOWNLOADS -> 0xFF1F9D5C.toInt()
                FileCategory.APPS -> 0xFF3AA6A0.toInt()
                FileCategory.ARCHIVES, FileCategory.TEXT -> 0xFF6B7A72.toInt()
                FileCategory.OTHER -> 0xFF1F9D5C.toInt()
            }
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgHex }
        val rect = RectF(12f, 12f, (size - 12).toFloat(), (size - 12).toFloat())
        canvas.drawRoundRect(rect, 48f, 48f, paint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 68f
            isFakeBoldText = true
        }
        val badge = if (item.isDirectory) {
            item.name.firstOrNull()?.uppercaseChar()?.toString() ?: "F"
        } else {
            FileCategoryClassifier.extensionOf(item.name).uppercase().take(3).ifEmpty {
                item.name.firstOrNull()?.uppercaseChar()?.toString() ?: "F"
            }
        }
        val yPos = size / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(badge, size / 2f, yPos, textPaint)
        return bmp
    }

    private fun computeCommonMimeType(mimes: Set<String>): String {
        if (mimes.isEmpty()) return "*/*"
        if (mimes.size == 1) return mimes.first()
        val prefixes = mimes.map { it.substringBefore('/') }.toSet()
        return if (prefixes.size == 1) "${prefixes.first()}/*" else "*/*"
    }
}
