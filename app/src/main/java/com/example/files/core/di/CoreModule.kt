package com.example.files.core.di

import android.content.Context
import androidx.room.Room
import com.example.files.core.common.DefaultDispatcherProvider
import com.example.files.core.common.DispatcherProvider
import com.example.files.data.db.*
import com.example.files.data.prefs.SettingsRepositoryImpl
import com.example.files.domain.repository.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class CoreBindingsModule {

    @Binds
    @Singleton
    abstract fun bindDispatcherProvider(impl: DefaultDispatcherProvider): DispatcherProvider

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideFilesDatabase(@ApplicationContext context: Context): FilesDatabase =
        Room.databaseBuilder(context, FilesDatabase::class.java, "files_app.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun provideTrashDao(db: FilesDatabase): TrashDao = db.trashDao()

    @Provides
    fun provideFavoriteDao(db: FilesDatabase): FavoriteDao = db.favoriteDao()

    @Provides
    fun provideVaultDao(db: FilesDatabase): VaultDao = db.vaultDao()

    @Provides
    fun provideRecentSearchDao(db: FilesDatabase): RecentSearchDao = db.recentSearchDao()

    @Provides
    fun provideRecentHistoryDao(db: FilesDatabase): RecentHistoryDao = db.recentHistoryDao()

    @Provides
    fun provideFileIndexDao(db: FilesDatabase): FileIndexDao = db.fileIndexDao()

    @Provides
    fun provideVideoPositionDao(db: FilesDatabase): VideoPositionDao = db.videoPositionDao()

    @Provides
    fun provideStorageCacheDao(db: FilesDatabase): StorageCacheDao = db.storageCacheDao()

    @Provides
    fun provideAppUsageCacheDao(db: FilesDatabase): AppUsageCacheDao = db.appUsageCacheDao()
}
