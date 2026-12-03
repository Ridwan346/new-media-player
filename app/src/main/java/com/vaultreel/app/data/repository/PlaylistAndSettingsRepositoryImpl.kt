package com.vaultreel.app.data.repository

import com.vaultreel.app.data.local.db.PlaylistDao
import com.vaultreel.app.data.local.db.PlaylistEntity
import com.vaultreel.app.data.local.db.PlaylistItemEntity
import com.vaultreel.app.data.local.preferences.PreferencesStorage
import com.vaultreel.app.domain.model.AppSettings
import com.vaultreel.app.domain.model.AutoLockPolicy
import com.vaultreel.app.domain.model.Playlist
import com.vaultreel.app.domain.model.SortOption
import com.vaultreel.app.domain.model.VideoItem
import com.vaultreel.app.domain.repository.PlaylistRepository
import com.vaultreel.app.domain.repository.SettingsRepository
import com.vaultreel.app.domain.repository.VideoRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaylistRepositoryImpl @Inject constructor(
    private val playlistDao: PlaylistDao,
    private val videoRepository: VideoRepository
) : PlaylistRepository {

    override fun observePlaylists(): Flow<List<Playlist>> {
        return playlistDao.observePlaylists().map { rows ->
            rows.map { Playlist(it.id, it.name, it.createdAtMs, it.videoCount) }
        }
    }

    override fun observeVideosInPlaylist(playlistId: Long): Flow<List<VideoItem>> {
        return combine(
            playlistDao.observeVideoIds(playlistId),
            videoRepository.observeAllNormalVideos()
        ) { ids, allVideos ->
            val byId = allVideos.associateBy { it.id }
            ids.mapNotNull { byId[it] }
        }
    }

    override suspend fun createPlaylist(name: String): Result<Long> = runCatching {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Playlist name cannot be empty" }
        playlistDao.insertPlaylist(
            PlaylistEntity(name = trimmed, createdAtMs = System.currentTimeMillis())
        )
    }

    override suspend fun renamePlaylist(playlistId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isNotEmpty()) {
            playlistDao.renamePlaylist(playlistId, trimmed)
        }
    }

    override suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    override suspend fun addVideoToPlaylist(playlistId: Long, videoId: String) {
        playlistDao.addItem(
            PlaylistItemEntity(
                playlistId = playlistId,
                videoId = videoId,
                addedAtMs = System.currentTimeMillis()
            )
        )
    }

    override suspend fun removeVideoFromPlaylist(playlistId: Long, videoId: String) {
        playlistDao.removeItem(playlistId, videoId)
    }
}

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val preferences: PreferencesStorage
) : SettingsRepository {

    override fun observeSettings(): Flow<AppSettings> = preferences.settings

    override suspend fun setDarkMode(enabled: Boolean) {
        preferences.updateSettings { it.copy(darkMode = enabled) }
    }

    override suspend fun setRememberPlaybackPosition(enabled: Boolean) {
        preferences.updateSettings { it.copy(rememberPlaybackPosition = enabled) }
    }

    override suspend fun setAutoLockPolicy(policy: AutoLockPolicy) {
        preferences.updateSettings { it.copy(autoLockPolicy = policy) }
    }

    override suspend fun setLockOnExitPrivateSection(enabled: Boolean) {
        preferences.updateSettings { it.copy(lockOnExitPrivateSection = enabled) }
    }

    override suspend fun setAlwaysFlagSecure(enabled: Boolean) {
        preferences.updateSettings { it.copy(alwaysFlagSecure = enabled) }
    }

    override suspend fun setDefaultSortOption(sortOption: SortOption) {
        preferences.updateSettings { it.copy(defaultSortOption = sortOption) }
    }
}
