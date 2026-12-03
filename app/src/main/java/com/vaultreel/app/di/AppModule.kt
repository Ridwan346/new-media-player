package com.vaultreel.app.di

import android.content.Context
import androidx.room.Room
import com.vaultreel.app.data.local.db.FolderStateDao
import com.vaultreel.app.data.local.db.PlaylistDao
import com.vaultreel.app.data.local.db.PrivateVideoDao
import com.vaultreel.app.data.local.db.SafFolderDao
import com.vaultreel.app.data.local.db.VaultReelDatabase
import com.vaultreel.app.data.local.db.VideoStateDao
import com.vaultreel.app.data.repository.NormalVideoRepositoryImpl
import com.vaultreel.app.data.repository.PlaylistRepositoryImpl
import com.vaultreel.app.data.repository.SettingsRepositoryImpl
import com.vaultreel.app.data.repository.VaultRepositoryImpl
import com.vaultreel.app.data.security.AndroidKeystoreHardwareKeyProvider
import com.vaultreel.app.data.security.HardwareKeyProvider
import com.vaultreel.app.domain.repository.PlaylistRepository
import com.vaultreel.app.domain.repository.SettingsRepository
import com.vaultreel.app.domain.repository.VaultRepository
import com.vaultreel.app.domain.repository.VideoRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): VaultReelDatabase {
        return Room.databaseBuilder(
            context,
            VaultReelDatabase::class.java,
            "vaultreel.db"
        ).fallbackToDestructiveMigration().build()
    }

    @Provides
    fun provideVideoStateDao(db: VaultReelDatabase): VideoStateDao = db.videoStateDao()

    @Provides
    fun provideFolderStateDao(db: VaultReelDatabase): FolderStateDao = db.folderStateDao()

    @Provides
    fun provideSafFolderDao(db: VaultReelDatabase): SafFolderDao = db.safFolderDao()

    @Provides
    fun providePlaylistDao(db: VaultReelDatabase): PlaylistDao = db.playlistDao()

    @Provides
    fun providePrivateVideoDao(db: VaultReelDatabase): PrivateVideoDao = db.privateVideoDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {

    @Binds
    @Singleton
    abstract fun bindHardwareKeyProvider(
        impl: AndroidKeystoreHardwareKeyProvider
    ): HardwareKeyProvider

    @Binds
    @Singleton
    abstract fun bindVideoRepository(
        impl: NormalVideoRepositoryImpl
    ): VideoRepository

    @Binds
    @Singleton
    abstract fun bindVaultRepository(
        impl: VaultRepositoryImpl
    ): VaultRepository

    @Binds
    @Singleton
    abstract fun bindPlaylistRepository(
        impl: PlaylistRepositoryImpl
    ): PlaylistRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(
        impl: SettingsRepositoryImpl
    ): SettingsRepository
}
