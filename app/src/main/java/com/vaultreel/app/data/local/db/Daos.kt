package com.vaultreel.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoStateDao {
    @Query("SELECT * FROM video_state")
    fun observeAll(): Flow<List<VideoStateEntity>>

    @Query("SELECT * FROM video_state WHERE isFavorite = 1")
    fun observeFavorites(): Flow<List<VideoStateEntity>>

    @Query("SELECT * FROM video_state WHERE videoId = :videoId LIMIT 1")
    suspend fun getById(videoId: String): VideoStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: VideoStateEntity)

    @Query("UPDATE video_state SET lastPositionMs = :positionMs, lastWatchedAtMs = :timestamp WHERE videoId = :videoId")
    suspend fun updatePosition(videoId: String, positionMs: Long, timestamp: Long)
}

@Dao
interface FolderStateDao {
    @Query("SELECT * FROM folder_state")
    fun observeAll(): Flow<List<FolderStateEntity>>

    @Query("SELECT lastWatchedVideoId FROM folder_state WHERE folderId = :folderId LIMIT 1")
    suspend fun getLastWatched(folderId: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FolderStateEntity)
}

@Dao
interface SafFolderDao {
    @Query("SELECT * FROM saf_folders ORDER BY addedAtMs DESC")
    fun observeAll(): Flow<List<SafFolderEntity>>

    @Query("SELECT * FROM saf_folders")
    suspend fun getAll(): List<SafFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SafFolderEntity)

    @Query("DELETE FROM saf_folders WHERE folderId = :folderId")
    suspend fun deleteById(folderId: String)
}

data class PlaylistRowWithCount(
    val id: Long,
    val name: String,
    val createdAtMs: Long,
    val videoCount: Int
)

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.id, p.name, p.createdAtMs, COUNT(pi.videoId) AS videoCount
        FROM playlists p
        LEFT JOIN playlist_items pi ON p.id = pi.playlistId
        GROUP BY p.id
        ORDER BY p.createdAtMs DESC
        """
    )
    fun observePlaylists(): Flow<List<PlaylistRowWithCount>>

    @Query("SELECT videoId FROM playlist_items WHERE playlistId = :playlistId ORDER BY addedAtMs DESC")
    fun observeVideoIds(playlistId: Long): Flow<List<String>>

    @Insert
    suspend fun insertPlaylist(entity: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addItem(item: PlaylistItemEntity)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId AND videoId = :videoId")
    suspend fun removeItem(playlistId: Long, videoId: String)

    @Query("DELETE FROM playlist_items WHERE videoId = :videoId")
    suspend fun removeVideoFromAll(videoId: String)
}

@Dao
interface PrivateVideoDao {
    @Query("SELECT * FROM private_videos ORDER BY addedAtSeconds DESC")
    fun observeAll(): Flow<List<PrivateVideoEntity>>

    @Query("SELECT * FROM private_videos WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PrivateVideoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PrivateVideoEntity)

    @Query("DELETE FROM private_videos WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE private_videos SET lastPositionMs = :positionMs WHERE id = :id")
    suspend fun updatePosition(id: String, positionMs: Long)

    @Query("UPDATE private_videos SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun updateFavorite(id: String, isFavorite: Boolean)
}
