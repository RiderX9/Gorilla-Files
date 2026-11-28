package com.example.files.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "trash_items",
    indices = [Index("deletedAtMs"), Index("originalPath")]
)
data class TrashItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val originalPath: String,
    val trashPath: String,
    val originalParentLabel: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val deletedAtMs: Long,
    val mimeType: String,
    val categoryName: String,
    val volumeId: String
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val path: String,
    val displayName: String,
    val isDirectory: Boolean,
    val addedAtMs: Long
)

@Entity(tableName = "vault_items", indices = [Index("addedAtMs")])
data class VaultItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val encryptedNameBase64: String,
    val encryptedFilePath: String,
    val encryptedOriginalPathBase64: String,
    val mimeType: String,
    val categoryName: String,
    val sizeBytes: Long,
    val addedAtMs: Long
)

@Entity(tableName = "recent_searches")
data class RecentSearchEntity(
    @PrimaryKey val query: String,
    val searchedAtMs: Long
)

@Entity(tableName = "recent_history", indices = [Index("openedAtMs")])
data class RecentHistoryEntity(
    @PrimaryKey val path: String,
    val name: String,
    val parentLabel: String,
    val sizeBytes: Long,
    val mimeType: String,
    val categoryName: String,
    val openedAtMs: Long
)

@Entity(
    tableName = "file_index",
    indices = [Index(value = ["path"], unique = true), Index("categoryName"), Index("lastModifiedMs")]
)
data class FileIndexEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "rowid") val rowId: Long = 0L,
    val name: String,
    val path: String,
    val parentLabel: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String,
    val categoryName: String,
    val isHidden: Boolean
)

@Fts4(contentEntity = FileIndexEntity::class)
@Entity(tableName = "file_index_fts")
data class FileIndexFtsEntity(
    val name: String,
    val path: String
)

@Entity(tableName = "video_positions")
data class VideoPositionEntity(
    @PrimaryKey val path: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "storage_cache")
data class StorageCacheEntity(
    @PrimaryKey val id: Int = 1,
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
    val imagesBytes: Long,
    val videosBytes: Long,
    val audioBytes: Long,
    val documentsBytes: Long,
    val appsBytes: Long,
    val otherBytes: Long,
    val cleanableCount: Int,
    val cleanableBytes: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "app_usage_cache")
data class AppUsageCacheEntity(
    @PrimaryKey val packageName: String,
    val appBytes: Long,
    val dataBytes: Long,
    val cacheBytes: Long,
    val lastUsedMs: Long,
    val updatedAtMs: Long
)

@Dao
interface TrashDao {
    @Query("SELECT * FROM trash_items ORDER BY deletedAtMs DESC")
    fun observeAll(): Flow<List<TrashItemEntity>>

    @Query("SELECT * FROM trash_items ORDER BY deletedAtMs DESC")
    suspend fun getAll(): List<TrashItemEntity>

    @Query("SELECT * FROM trash_items WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<TrashItemEntity>

    @Query("SELECT * FROM trash_items WHERE deletedAtMs < :cutoffMs")
    suspend fun getOlderThan(cutoffMs: Long): List<TrashItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TrashItemEntity): Long

    @Query("DELETE FROM trash_items WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM trash_items")
    suspend fun deleteAll()
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY addedAtMs DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites")
    suspend fun getAll(): List<FavoriteEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE path = :path)")
    suspend fun exists(path: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE path = :path")
    suspend fun deleteByPath(path: String)

    @Query("DELETE FROM favorites WHERE path IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>)
}

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_items ORDER BY addedAtMs DESC")
    fun observeAll(): Flow<List<VaultItemEntity>>

    @Query("SELECT * FROM vault_items")
    suspend fun getAll(): List<VaultItemEntity>

    @Query("SELECT * FROM vault_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): VaultItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: VaultItemEntity): Long

    @Update
    suspend fun update(entity: VaultItemEntity)

    @Query("DELETE FROM vault_items WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface RecentSearchDao {
    @Query("SELECT query FROM recent_searches ORDER BY searchedAtMs DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RecentSearchEntity)

    @Query("DELETE FROM recent_searches WHERE query NOT IN (SELECT query FROM recent_searches ORDER BY searchedAtMs DESC LIMIT :keep)")
    suspend fun trimTo(keep: Int = 5)

    @Query("DELETE FROM recent_searches WHERE query = :query")
    suspend fun deleteByQuery(query: String)

    @Query("DELETE FROM recent_searches")
    suspend fun clearAll()
}

@Dao
interface RecentHistoryDao {
    @Query("SELECT * FROM recent_history ORDER BY openedAtMs DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<RecentHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RecentHistoryEntity)

    @Query("DELETE FROM recent_history WHERE path = :path")
    suspend fun deleteByPath(path: String)

    @Query("UPDATE recent_history SET path = :newPath, name = :newName WHERE path = :oldPath")
    suspend fun remapPath(oldPath: String, newPath: String, newName: String)
}

@Dao
interface FileIndexDao {
    @Query("SELECT COUNT(*) FROM file_index")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<FileIndexEntity>)

    @Query("DELETE FROM file_index")
    suspend fun clearAll()

    @Query("DELETE FROM file_index WHERE path = :path OR path LIKE :prefix || '/%'")
    suspend fun deleteSubtree(path: String, prefix: String = path)

    @Query(
        """
        SELECT file_index.* FROM file_index
        JOIN file_index_fts ON file_index.rowid = file_index_fts.rowid
        WHERE file_index_fts MATCH :ftsQuery
          AND (:includeHidden = 1 OR file_index.isHidden = 0)
          AND (:category IS NULL OR file_index.categoryName = :category)
        ORDER BY file_index.lastModifiedMs DESC
        LIMIT 250
        """
    )
    fun searchFts(
        ftsQuery: String,
        includeHidden: Boolean,
        category: String?
    ): Flow<List<FileIndexEntity>>

    @Query(
        """
        SELECT * FROM file_index
        WHERE (:query = '' OR name LIKE '%' || :query || '%' COLLATE NOCASE)
          AND (:includeHidden = 1 OR isHidden = 0)
          AND (:category IS NULL OR categoryName = :category)
        ORDER BY lastModifiedMs DESC
        LIMIT 250
        """
    )
    fun searchSubstring(
        query: String,
        includeHidden: Boolean,
        category: String?
    ): Flow<List<FileIndexEntity>>
}

@Dao
interface VideoPositionDao {
    @Query("SELECT * FROM video_positions WHERE path = :path LIMIT 1")
    suspend fun getPosition(path: String): VideoPositionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: VideoPositionEntity)
}

@Dao
interface StorageCacheDao {
    @Query("SELECT * FROM storage_cache WHERE id = 1 LIMIT 1")
    fun observe(): Flow<StorageCacheEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(entity: StorageCacheEntity)
}

@Dao
interface AppUsageCacheDao {
    @Query("SELECT * FROM app_usage_cache")
    suspend fun getAll(): List<AppUsageCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<AppUsageCacheEntity>)
}
