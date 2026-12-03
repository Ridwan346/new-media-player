package com.vaultreel.app.data.local.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "video_state")
data class VideoStateEntity(
    @PrimaryKey val videoId: String,
    val isFavorite: Boolean = false,
    val lastPositionMs: Long = 0L,
    val lastWatchedAtMs: Long = 0L
)

@Entity(tableName = "folder_state")
data class FolderStateEntity(
    @PrimaryKey val folderId: String,
    val lastWatchedVideoId: String? = null,
    val updatedAtMs: Long = 0L
)

@Entity(tableName = "saf_folders")
data class SafFolderEntity(
    @PrimaryKey val folderId: String,
    val treeUri: String,
    val displayName: String,
    val addedAtMs: Long
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val createdAtMs: Long
)

@Entity(
    tableName = "playlist_items",
    primaryKeys = ["playlistId", "videoId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("videoId")]
)
data class PlaylistItemEntity(
    val playlistId: Long,
    val videoId: String,
    val addedAtMs: Long
)

/**
 * Private vault entry. Sensitive fields (filename, mime type, source URI) and the per-file DEK
 * are AES-256-GCM encrypted under the Vault Master Key (VMK), so inspecting the SQLite DB
 * offline reveals zero filenames or file keys.
 */
@Entity(tableName = "private_videos")
data class PrivateVideoEntity(
    @PrimaryKey val id: String,
    val encryptedMetadata: ByteArray,
    val wrappedDek: ByteArray,
    val encryptedFileName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val addedAtSeconds: Long,
    val lastPositionMs: Long = 0L,
    val isFavorite: Boolean = false
)
