package com.example.files.core.di

import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.example.files.data.apps.ApkInstallerRepositoryImpl
import com.example.files.data.apps.AppsRepositoryImpl
import com.example.files.data.cleaner.CleanerRepositoryImpl
import com.example.files.data.repository.FavoritesRepositoryImpl
import com.example.files.data.repository.SearchIndexRepositoryImpl
import com.example.files.data.repository.TrashRepositoryImpl
import com.example.files.data.repository.VaultRepositoryImpl
import com.example.files.data.root.RootRepositoryImpl
import com.example.files.data.storage.FilesImageLoaderFactory
import com.example.files.data.storage.StorageRepositoryImpl
import com.example.files.domain.repository.ApkInstallerRepository
import com.example.files.domain.repository.AppsRepository
import com.example.files.domain.repository.CleanerRepository
import com.example.files.domain.repository.FavoritesRepository
import com.example.files.domain.repository.FileOperationManager
import com.example.files.domain.repository.RootRepository
import com.example.files.domain.repository.SearchIndexRepository
import com.example.files.domain.repository.StorageRepository
import com.example.files.domain.repository.TrashRepository
import com.example.files.domain.repository.VaultRepository
import com.example.files.service.FileOperationManagerImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryBindingsModule {

    @Binds
    @Singleton
    abstract fun bindStorageRepository(impl: StorageRepositoryImpl): StorageRepository

    @Binds
    @Singleton
    abstract fun bindTrashRepository(impl: TrashRepositoryImpl): TrashRepository

    @Binds
    @Singleton
    abstract fun bindFavoritesRepository(impl: FavoritesRepositoryImpl): FavoritesRepository

    @Binds
    @Singleton
    abstract fun bindFileOperationManager(impl: FileOperationManagerImpl): FileOperationManager

    @Binds
    @Singleton
    abstract fun bindSearchIndexRepository(impl: SearchIndexRepositoryImpl): SearchIndexRepository

    @Binds
    @Singleton
    abstract fun bindVaultRepository(impl: VaultRepositoryImpl): VaultRepository

    @Binds
    @Singleton
    abstract fun bindAppsRepository(impl: AppsRepositoryImpl): AppsRepository

    @Binds
    @Singleton
    abstract fun bindApkInstallerRepository(impl: ApkInstallerRepositoryImpl): ApkInstallerRepository

    @Binds
    @Singleton
    abstract fun bindRootRepository(impl: RootRepositoryImpl): RootRepository

    @Binds
    @Singleton
    abstract fun bindCleanerRepository(impl: CleanerRepositoryImpl): CleanerRepository
}

@Module
@InstallIn(SingletonComponent::class)
object ImageLoaderModule {

    @Provides
    @Singleton
    fun provideImageLoader(factory: FilesImageLoaderFactory): ImageLoader {
        val loader = factory.create()
        SingletonImageLoader.setSafe { loader }
        return loader
    }
}
