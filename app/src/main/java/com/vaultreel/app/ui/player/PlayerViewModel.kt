package com.vaultreel.app.ui.player

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vaultreel.app.domain.model.Playlist
import com.vaultreel.app.domain.model.VaultState
import com.vaultreel.app.domain.model.VideoItem
import com.vaultreel.app.domain.repository.PlaylistRepository
import com.vaultreel.app.domain.repository.SettingsRepository
import com.vaultreel.app.domain.repository.VaultRepository
import com.vaultreel.app.domain.repository.VideoRepository
import com.vaultreel.app.media.PlaybackQueueHolder
import com.vaultreel.app.media.VaultRoutingDataSourceFactory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PlayerUiState(
    val videos: List<VideoItem> = emptyList(),
    val initialIndex: Int = 0,
    val isPrivate: Boolean = false,
    val rememberPlaybackPosition: Boolean = true,
    val playlists: List<Playlist> = emptyList(),
    val errorsByVideoId: Map<String, String> = emptyMap(),
    val isPrivateVaultLocked: Boolean = false,
    val feedbackMessage: String? = null
)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val queueHolder: PlaybackQueueHolder,
    private val videoRepository: VideoRepository,
    private val vaultRepository: VaultRepository,
    private val playlistRepository: PlaylistRepository,
    private val settingsRepository: SettingsRepository,
    val dataSourceFactory: VaultRoutingDataSourceFactory
) : ViewModel() {

    private val folderId: String = savedStateHandle["folderId"] ?: ""
    private val startIdxArg: Int = savedStateHandle["startIndex"] ?: 0
    private val isPrivateArg: Boolean = savedStateHandle["isPrivate"] ?: false

    private val videosState = MutableStateFlow(queueHolder.videos)
    private val initialIndexState = MutableStateFlow(
        if (queueHolder.videos.isNotEmpty()) queueHolder.startIndex else startIdxArg
    )
    private val errorsState = MutableStateFlow<Map<String, String>>(emptyMap())
    private val feedbackMessage = MutableStateFlow<String?>(null)

    init {
        if (videosState.value.isEmpty() && folderId.isNotBlank()) {
            viewModelScope.launch {
                val loaded = when {
                    isPrivateArg -> vaultRepository.observePrivateVideos().first()
                    folderId == "__ALL__" -> videoRepository.observeAllNormalVideos().first()
                    folderId == "__FAVORITES__" -> videoRepository.observeFavoriteVideos().first()
                    folderId.startsWith("__PLAYLIST_") -> {
                        val pid = folderId.removePrefix("__PLAYLIST_").toLongOrNull()
                        if (pid != null) playlistRepository.observeVideosInPlaylist(pid).first() else emptyList()
                    }
                    else -> videoRepository.observeVideosInFolder(folderId).first()
                }
                videosState.value = loaded
                initialIndexState.value = startIdxArg.coerceIn(0, (loaded.size - 1).coerceAtLeast(0))
            }
        }
    }

    val uiState: StateFlow<PlayerUiState> = combine(
        videosState,
        initialIndexState,
        settingsRepository.observeSettings(),
        playlistRepository.observePlaylists(),
        errorsState,
        vaultRepository.observeVaultState(),
        feedbackMessage
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val videos = values[0] as List<VideoItem>
        val initIdx = values[1] as Int
        val settings = values[2] as com.vaultreel.app.domain.model.AppSettings
        @Suppress("UNCHECKED_CAST")
        val playlists = values[3] as List<Playlist>
        @Suppress("UNCHECKED_CAST")
        val errors = values[4] as Map<String, String>
        val vaultState = values[5] as VaultState
        val msg = values[6] as String?
        val isPriv = isPrivateArg || queueHolder.isPrivateQueue

        PlayerUiState(
            videos = videos,
            initialIndex = initIdx,
            isPrivate = isPriv,
            rememberPlaybackPosition = settings.rememberPlaybackPosition,
            playlists = playlists,
            errorsByVideoId = errors,
            isPrivateVaultLocked = isPriv && vaultState !is VaultState.Unlocked,
            feedbackMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PlayerUiState(
            videos = queueHolder.videos,
            initialIndex = queueHolder.startIndex,
            isPrivate = isPrivateArg || queueHolder.isPrivateQueue,
            isPrivateVaultLocked = (isPrivateArg || queueHolder.isPrivateQueue) &&
                vaultRepository.currentVaultState() !is VaultState.Unlocked
        )
    )

    suspend fun verifyAccessibility(video: VideoItem): Boolean {
        if (video.isPrivate) return true
        val ok = videoRepository.isVideoAccessible(video.uri)
        if (!ok) {
            markVideoError(video.id, "Video file was moved or deleted from device storage")
        }
        return ok
    }

    fun markVideoError(videoId: String, message: String) {
        errorsState.value = errorsState.value + (videoId to message)
    }

    fun clearVideoError(videoId: String) {
        if (videoId in errorsState.value) {
            errorsState.value = errorsState.value - videoId
        }
    }

    fun recordFolderLastWatched(videoId: String) {
        if (folderId.isBlank() || isPrivateArg || folderId.startsWith("__")) return
        viewModelScope.launch {
            videoRepository.saveFolderLastWatched(folderId, videoId)
        }
    }

    fun savePlaybackPosition(video: VideoItem, positionMs: Long) {
        if (!uiState.value.rememberPlaybackPosition) return
        val safePos = if (video.durationMs > 3000L && positionMs > video.durationMs - 1500L) 0L else positionMs
        videosState.value = videosState.value.map {
            if (it.id == video.id) it.copy(lastPositionMs = safePos) else it
        }
        viewModelScope.launch {
            if (video.isPrivate) {
                vaultRepository.savePrivatePosition(video.id, safePos)
            } else {
                videoRepository.savePlaybackPosition(video.id, safePos)
            }
        }
    }

    fun toggleFavorite(video: VideoItem) {
        val nextFav = !video.isFavorite
        videosState.value = videosState.value.map {
            if (it.id == video.id) it.copy(isFavorite = nextFav) else it
        }
        queueHolder.updateVideoFavorite(video.id, nextFav)
        viewModelScope.launch {
            if (video.isPrivate) {
                vaultRepository.togglePrivateFavorite(video.id)
            } else {
                videoRepository.toggleFavorite(video.id)
            }
        }
    }

    fun addVideoToPlaylist(playlistId: Long, videoId: String, playlistName: String) {
        viewModelScope.launch {
            playlistRepository.addVideoToPlaylist(playlistId, videoId)
            feedbackMessage.value = "Added to \"$playlistName\""
        }
    }

    fun createPlaylistAndAdd(name: String, videoId: String) {
        viewModelScope.launch {
            playlistRepository.createPlaylist(name)
                .onSuccess { newId ->
                    playlistRepository.addVideoToPlaylist(newId, videoId)
                    feedbackMessage.value = "Added to \"$name\""
                }
                .onFailure {
                    feedbackMessage.value = it.localizedMessage ?: "Invalid playlist name"
                }
        }
    }

    fun clearFeedback() {
        feedbackMessage.value = null
    }
}
