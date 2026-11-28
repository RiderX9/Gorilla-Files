package com.example.files.data.repository

import android.os.Environment
import com.example.files.core.common.DispatcherProvider
import com.example.files.core.common.FileCategoryClassifier
import com.example.files.data.db.FavoriteDao
import com.example.files.data.db.FavoriteEntity
import com.example.files.domain.model.FavoriteItem
import com.example.files.domain.model.FileItem
import com.example.files.domain.repository.FavoritesRepository
import com.example.files.domain.repository.StorageRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FavoritesRepositoryImpl @Inject constructor(
    private val favoriteDao: FavoriteDao,
    private val storageRepository: StorageRepository,
    private val dispatchers: DispatcherProvider
) : FavoritesRepository {

    override fun observeFavorites(): Flow<List<FavoriteItem>> =
        combine(
            favoriteDao.observeAll(),
            storageRepository.fileSystemEvents.onStart { emit("") }
        ) { entities, _ ->
            entities.map { entity -> entity.toFavoriteItem() }
        }.flowOn(dispatchers.io)

    override fun observeFavoritePaths(): Flow<Set<String>> =
        favoriteDao.observeAll()
            .map { entities -> entities.mapTo(LinkedHashSet(entities.size)) { it.path } }
            .flowOn(dispatchers.io)

    override suspend fun isFavorite(path: String): Boolean =
        withContext(dispatchers.io) {
            favoriteDao.exists(path)
        }

    override suspend fun toggleFavorite(item: FileItem): Boolean =
        withContext(dispatchers.io) {
            if (favoriteDao.exists(item.path)) {
                favoriteDao.deleteByPath(item.path)
                false
            } else {
                favoriteDao.upsert(
                    FavoriteEntity(
                        path = item.path,
                        displayName = item.name,
                        isDirectory = item.isDirectory,
                        addedAtMs = System.currentTimeMillis()
                    )
                )
                true
            }
        }

    override suspend fun removeFavorites(paths: List<String>) =
        withContext(dispatchers.io) {
            if (paths.isEmpty()) return@withContext
            paths.chunked(500).forEach { chunk ->
                favoriteDao.deleteByPaths(chunk)
            }
        }

    override suspend fun remapPath(oldPath: String, newPath: String) =
        withContext(dispatchers.io) {
            val cleanOld = oldPath.trimEnd('/')
            val cleanNew = newPath.trimEnd('/')
            if (cleanOld.isEmpty() || cleanNew.isEmpty() || cleanOld == cleanNew) {
                return@withContext
            }

            val descendantPrefix = "$cleanOld/"
            val matching = favoriteDao.getAll().filter { entity ->
                entity.path == cleanOld || entity.path.startsWith(descendantPrefix)
            }
            if (matching.isEmpty()) return@withContext

            matching.map { it.path }.chunked(500).forEach { chunk ->
                favoriteDao.deleteByPaths(chunk)
            }

            for (entity in matching) {
                val updatedPath: String
                val updatedName: String
                if (entity.path == cleanOld) {
                    updatedPath = cleanNew
                    updatedName = File(cleanNew).name.ifBlank { entity.displayName }
                } else {
                    val relativeSuffix = entity.path.substring(cleanOld.length)
                    updatedPath = cleanNew + relativeSuffix
                    updatedName = entity.displayName
                }
                favoriteDao.upsert(
                    FavoriteEntity(
                        path = updatedPath,
                        displayName = updatedName,
                        isDirectory = entity.isDirectory,
                        addedAtMs = entity.addedAtMs
                    )
                )
            }
        }

    private fun FavoriteEntity.toFavoriteItem(): FavoriteItem {
        val file = File(path)
        val exists = file.exists()
        val resolved = if (exists) file.toResolvedFileItem() else null
        return FavoriteItem(
            path = path,
            displayName = resolved?.name ?: displayName,
            isDirectory = resolved?.isDirectory ?: isDirectory,
            addedAtMs = addedAtMs,
            resolvedItem = resolved,
            exists = exists
        )
    }

    private fun File.toResolvedFileItem(): FileItem {
        val primaryRoot = runCatching {
            Environment.getExternalStorageDirectory().absolutePath
        }.getOrDefault("/storage/emulated/0")

        val isDir = isDirectory
        val rawName = name.ifBlank { absolutePath }
        val parent = parent ?: ""
        val parentDisplay = when {
            parent.isEmpty() || parent == primaryRoot -> "Internal storage"
            parent.startsWith("$primaryRoot/") -> parent.removePrefix("$primaryRoot/")
            else -> File(parent).name.ifBlank { parent }
        }
        val mime = FileCategoryClassifier.mimeTypeForName(rawName, isDir)
        val cat = FileCategoryClassifier.classify(rawName, mime, isDir)
        val childCount = if (isDir) list()?.size else null
        val volId = when {
            absolutePath.startsWith(primaryRoot) -> "primary"
            absolutePath.startsWith("/storage/") -> {
                val seg = absolutePath.removePrefix("/storage/").substringBefore('/')
                if (seg.isNotEmpty() && seg != "emulated") seg else "primary"
            }
            else -> "primary"
        }

        return FileItem(
            id = absolutePath,
            name = rawName,
            path = absolutePath,
            parentPath = parent,
            parentDisplayName = parentDisplay,
            isDirectory = isDir,
            sizeBytes = if (isDir) 0L else length().coerceAtLeast(0L),
            lastModifiedMs = lastModified(),
            mimeType = mime,
            category = cat,
            childCount = childCount,
            isHidden = rawName.startsWith("."),
            volumeId = volId
        )
    }
}
