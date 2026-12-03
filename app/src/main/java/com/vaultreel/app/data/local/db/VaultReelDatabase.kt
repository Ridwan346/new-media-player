package com.vaultreel.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        VideoStateEntity::class,
        FolderStateEntity::class,
        SafFolderEntity::class,
        PlaylistEntity::class,
        PlaylistItemEntity::class,
        PrivateVideoEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class VaultReelDatabase : RoomDatabase() {
    abstract fun videoStateDao(): VideoStateDao
    abstract fun folderStateDao(): FolderStateDao
    abstract fun safFolderDao(): SafFolderDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun privateVideoDao(): PrivateVideoDao
}
