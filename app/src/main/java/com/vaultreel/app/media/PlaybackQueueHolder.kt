package com.vaultreel.app.media

import com.vaultreel.app.domain.model.VideoItem
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds the active playback queue in memory when launching the vertical player so large folders
 * open instantaneously without serializing thousands of items into navigation arguments.
 */
@Singleton
class PlaybackQueueHolder @Inject constructor() {
    var videos: List<VideoItem> = emptyList()
        private set
    var startIndex: Int = 0
        private set
    var folderId: String = ""
        private set
    var isPrivateQueue: Boolean = false
        private set

    fun setQueue(
        videos: List<VideoItem>,
        startIndex: Int,
        folderId: String,
        isPrivate: Boolean
    ) {
        this.videos = videos
        this.startIndex = startIndex.coerceIn(0, (videos.size - 1).coerceAtLeast(0))
        this.folderId = folderId
        this.isPrivateQueue = isPrivate
    }

    fun updateVideoFavorite(videoId: String, isFavorite: Boolean) {
        videos = videos.map { if (it.id == videoId) it.copy(isFavorite = isFavorite) else it }
    }
}
