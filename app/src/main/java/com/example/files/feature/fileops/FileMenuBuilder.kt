package com.example.files.feature.fileops

import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.component.PopupMenuAction
import com.example.files.core.designsystem.component.SelectionBarAction
import com.example.files.domain.model.ClipboardPayload
import com.example.files.domain.model.FileItem

object MediaViewerQueue {
    @Volatile
    private var pendingSiblings: List<FileItem> = emptyList()

    fun setQueue(siblings: List<FileItem>) {
        pendingSiblings = siblings
    }

    fun consumeFor(targetPath: String): Pair<List<FileItem>, Int>? {
        val list = pendingSiblings
        if (list.isEmpty()) return null
        val idx = list.indexOfFirst {
            it.path == targetPath || (it.isVaultItem && it.vaultId != null && "vault://${it.vaultId}" == targetPath)
        }
        if (idx < 0) return null
        pendingSiblings = emptyList()
        return list to idx
    }
}

interface FileActionCallbacks {
    fun onOpenItem(item: FileItem)
    fun onOpenWith(item: FileItem)
    fun onEditText(item: FileItem)
    fun onInstallApk(item: FileItem)
    fun onExtractHere(item: FileItem)
    fun onExtractTo(item: FileItem)
    fun onCut(items: List<FileItem>)
    fun onCopy(items: List<FileItem>)
    fun onPasteHere()
    fun onRenameRequest(item: FileItem)
    fun onDeleteToTrashRequest(items: List<FileItem>)
    fun onCompressRequest(items: List<FileItem>)
    fun onShare(items: List<FileItem>)
    fun onCopyPath(path: String)
    fun onToggleBookmark(item: FileItem)
    fun onCreateShortcut(item: FileItem)
    fun onMoveToVault(items: List<FileItem>)
    fun onPropertiesRequest(item: FileItem)
}

object FileMenuBuilder {

    fun buildRowMenuActions(
        item: FileItem,
        isBookmarked: Boolean,
        clipboard: ClipboardPayload?,
        canPasteIntoFolder: Boolean = false,
        callbacks: FileActionCallbacks
    ): List<PopupMenuAction> = buildList {
        if (item.isDirectory) {
            add(PopupMenuAction("Open") { callbacks.onOpenItem(item) })
            if (canPasteIntoFolder && clipboard != null && clipboard.items.isNotEmpty()) {
                add(PopupMenuAction("Paste (${clipboard.items.size})") { callbacks.onPasteHere() })
            }
        } else {
            if (FileCategoryClassifier.isApkFile(item.name)) {
                add(PopupMenuAction("Install") { callbacks.onInstallApk(item) })
            }
            if (FileCategoryClassifier.isEditableTextFile(item.name, item.mimeType)) {
                add(PopupMenuAction("Edit") { callbacks.onEditText(item) })
            }
            add(PopupMenuAction("Open") { callbacks.onOpenItem(item) })
            add(PopupMenuAction("Open with") { callbacks.onOpenWith(item) })
            if (FileCategoryClassifier.isArchiveFile(item.name)) {
                add(PopupMenuAction("Extract here") { callbacks.onExtractHere(item) })
                add(PopupMenuAction("Extract to…") { callbacks.onExtractTo(item) })
            }
        }

        add(PopupMenuAction("Cut") { callbacks.onCut(listOf(item)) })
        add(PopupMenuAction("Copy") { callbacks.onCopy(listOf(item)) })
        add(PopupMenuAction("Rename") { callbacks.onRenameRequest(item) })
        add(PopupMenuAction("Delete", isDestructive = true) { callbacks.onDeleteToTrashRequest(listOf(item)) })
        add(PopupMenuAction("Compress") { callbacks.onCompressRequest(listOf(item)) })

        if (!item.isDirectory) {
            add(PopupMenuAction("Share") { callbacks.onShare(listOf(item)) })
        }

        add(PopupMenuAction("Copy path") { callbacks.onCopyPath(item.path) })
        add(
            PopupMenuAction(if (isBookmarked) "Remove bookmark" else "Add bookmark") {
                callbacks.onToggleBookmark(item)
            }
        )
        add(PopupMenuAction("Create shortcut") { callbacks.onCreateShortcut(item) })

        if (!item.isDirectory && !item.isVaultItem) {
            add(PopupMenuAction("Move to vault") { callbacks.onMoveToVault(listOf(item)) })
        }

        add(PopupMenuAction("Properties") { callbacks.onPropertiesRequest(item) })
    }

    fun buildStandardSelectionBarActions(
        selectedItems: List<FileItem>,
        callbacks: FileActionCallbacks
    ): List<SelectionBarAction> {
        if (selectedItems.isEmpty()) return emptyList()
        return buildList {
            if (selectedItems.any { !it.isDirectory }) {
                add(
                    SelectionBarAction(
                        label = "Share",
                        icon = FilesIcons.Share,
                        onClick = { callbacks.onShare(selectedItems) }
                    )
                )
            }
            add(
                SelectionBarAction(
                    label = "Copy",
                    icon = FilesIcons.Copy,
                    onClick = { callbacks.onCopy(selectedItems) }
                )
            )
            add(
                SelectionBarAction(
                    label = "Cut",
                    icon = FilesIcons.Cut,
                    onClick = { callbacks.onCut(selectedItems) }
                )
            )
            add(
                SelectionBarAction(
                    label = "Delete",
                    icon = FilesIcons.Trash,
                    isDestructive = true,
                    onClick = { callbacks.onDeleteToTrashRequest(selectedItems) }
                )
            )
        }
    }

    fun buildSelectionMoreActions(
        selectedItems: List<FileItem>,
        allSelected: Boolean,
        isFavoritesScreen: Boolean = false,
        onSelectAllToggle: () -> Unit,
        onRemoveBookmarks: (() -> Unit)? = null,
        callbacks: FileActionCallbacks
    ): List<PopupMenuAction> {
        if (selectedItems.isEmpty()) return emptyList()
        return buildList {
            add(PopupMenuAction(if (allSelected) "Deselect all" else "Select all") { onSelectAllToggle() })
            add(PopupMenuAction("Compress") { callbacks.onCompressRequest(selectedItems) })
            if (selectedItems.any { !it.isDirectory && !it.isVaultItem }) {
                add(
                    PopupMenuAction("Move to vault") {
                        callbacks.onMoveToVault(selectedItems.filter { !it.isDirectory && !it.isVaultItem })
                    }
                )
            }
            if (isFavoritesScreen && onRemoveBookmarks != null) {
                add(PopupMenuAction("Remove bookmarks") { onRemoveBookmarks() })
            }
            if (selectedItems.size == 1) {
                val only = selectedItems[0]
                add(PopupMenuAction("Rename") { callbacks.onRenameRequest(only) })
                add(PopupMenuAction("Copy path") { callbacks.onCopyPath(only.path) })
                add(PopupMenuAction("Properties") { callbacks.onPropertiesRequest(only) })
            }
        }
    }
}
