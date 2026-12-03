package com.vaultreel.app.ui.folder

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vaultreel.app.domain.model.Playlist
import com.vaultreel.app.domain.model.SortOption
import com.vaultreel.app.domain.model.VideoItem
import com.vaultreel.app.domain.repository.PlaylistRepository
import com.vaultreel.app.domain.repository.SettingsRepository
import com.vaultreel.app.domain.repository.VideoRepository
import com.vaultreel.app.ui.common.VideoSorter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class FolderUiState(
    val title: String = "",
    val videos: List<VideoItem> = emptyList(),
    val searchQuery: String = "",
    val sortOption: SortOption = SortOption.DATE_DESC,
    val lastWatchedVideo: VideoItem? = null,
    val playlists: List<Playlist> = emptyList(),
    val message: String? = null
)

@HiltViewModel
class FolderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val videoRepository: VideoRepository,
    private val playlistRepository: PlaylistRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    val folderId: String = savedStateHandle["folderId"] ?: "__ALL__"
    private val initialName: String = savedStateHandle["folderName"] ?: "Videos"
    val isAllSearchMode: Boolean = folderId == "__ALL__"
    val isFavoritesMode: Boolean = folderId == "__FAVORITES__"
    val playlistId: Long? = folderId.removePrefix("__PLAYLIST_").toLongOrNull()
        ?.takeIf { folderId.startsWith("__PLAYLIST_") }

    private val searchQuery = MutableStateFlow("")
    private val selectedSort = MutableStateFlow<SortOption?>(null)
    private val lastWatchedId = MutableStateFlow<String?>(null)
    private val message = MutableStateFlow<String?>(null)

    private val sourceVideosFlow = when {
        isAllSearchMode -> videoRepository.observeAllNormalVideos()
        isFavoritesMode -> videoRepository.observeFavoriteVideos()
        playlistId != null -> playlistRepository.observeVideosInPlaylist(playlistId)
        else -> videoRepository.observeVideosInFolder(folderId)
    }

    init {
        viewModelScope.launch {
            if (!isAllSearchMode && !isFavoritesMode && playlistId == null) {
                lastWatchedId.value = videoRepository.getFolderLastWatched(folderId)
            }
            val defaultSort = settingsRepository.observeSettings().first().defaultSortOption
            if (selectedSort.value == null) {
                selectedSort.value = defaultSort
            }
        }
    }

    val uiState: StateFlow<FolderUiState> = combine(
        sourceVideosFlow,
        searchQuery,
        selectedSort,
        lastWatchedId,
        playlistRepository.observePlaylists(),
        message
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val rawVideos = values[0] as List<VideoItem>
        val query = values[1] as String
        val sort = (values[2] as SortOption?) ?: SortOption.DATE_DESC
        val lastId = values[3] as String?
        @Suppress("UNCHECKED_CAST")
        val playlists = values[4] as List<Playlist>
        val msg = values[5] as String?

        val sorted = VideoSorter.filterAndSort(rawVideos, query, sort)
        val resumeItem = if (lastId != null) rawVideos.find { it.id == lastId } else null

        FolderUiState(
            title = initialName,
            videos = sorted,
            searchQuery = query,
            sortOption = sort,
            lastWatchedVideo = resumeItem,
            playlists = playlists,
            message = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = FolderUiState(title = initialName)
    )

    fun refreshLastWatched() {
        if (!isAllSearchMode && !isFavoritesMode && playlistId == null) {
            viewModelScope.launch {
                lastWatchedId.value = videoRepository.getFolderLastWatched(folderId)
            }
        }
    }

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setSortOption(option: SortOption) {
        selectedSort.value = option
    }

    fun toggleFavorite(videoId: String) {
        viewModelScope.launch {
            videoRepository.toggleFavorite(videoId)
        }
    }

    fun addVideoToPlaylist(playlistId: Long, videoId: String, playlistName: String) {
        viewModelScope.launch {
            playlistRepository.addVideoToPlaylist(playlistId, videoId)
            message.value = "Added to \"$playlistName\""
        }
    }

    fun createPlaylistAndAdd(name: String, videoId: String) {
        viewModelScope.launch {
            playlistRepository.createPlaylist(name)
                .onSuccess { newId ->
                    playlistRepository.addVideoToPlaylist(newId, videoId)
                    message.value = "Created \"$name\" and added video"
                }
                .onFailure {
                    message.value = it.localizedMessage ?: "Invalid playlist name"
                }
        }
    }

    fun removeFromCurrentPlaylist(videoId: String) {
        val pid = playlistId ?: return
        viewModelScope.launch {
            playlistRepository.removeVideoFromPlaylist(pid, videoId)
            message.value = "Removed from playlist"
        }
    }

    fun clearMessage() {
        message.value = null
    }
}
