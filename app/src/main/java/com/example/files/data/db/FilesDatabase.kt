package com.example.files.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        TrashItemEntity::class,
        FavoriteEntity::class,
        VaultItemEntity::class,
        RecentSearchEntity::class,
        RecentHistoryEntity::class,
        FileIndexEntity::class,
        FileIndexFtsEntity::class,
        VideoPositionEntity::class,
        StorageCacheEntity::class,
        AppUsageCacheEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class FilesDatabase : RoomDatabase() {
    abstract fun trashDao(): TrashDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun vaultDao(): VaultDao
    abstract fun recentSearchDao(): RecentSearchDao
    abstract fun recentHistoryDao(): RecentHistoryDao
    abstract fun fileIndexDao(): FileIndexDao
    abstract fun videoPositionDao(): VideoPositionDao
    abstract fun storageCacheDao(): StorageCacheDao
    abstract fun appUsageCacheDao(): AppUsageCacheDao
}
