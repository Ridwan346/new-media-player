package com.vaultreel.app.media

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.vaultreel.app.domain.model.VideoItem

/**
 * Bounded 2-player ExoPlayer pool for smooth TikTok-style vertical scrolling:
 * - One active player renders and plays the current page.
 * - One preload player buffers the upcoming page muted/paused at its starting position.
 * Swapping on page change eliminates codec exhaustion and memory leaks on mid-range devices.
 */
@OptIn(UnstableApi::class)
class ExoPlayerPool(
    private val context: Context,
    private val dataSourceFactory: VaultRoutingDataSourceFactory,
    private val onPlayerError: (videoId: String, message: String) -> Unit,
    private val onPlaybackEnded: () -> Unit = {}
) {
    private fun buildPlayer(): ExoPlayer {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 1_500,
                /* maxBufferMs = */ 12_000,
                /* bufferForPlaybackMs = */ 500,
                /* bufferForPlaybackAfterRebufferMs = */ 1_000
            )
            .build()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
            }
    }

    private var activePlayer: ExoPlayer = buildPlayer()
    private var preloadPlayer: ExoPlayer = buildPlayer()

    var activeVideoId: String? = null
        private set
    var preloadedVideoId: String? = null
        private set

    private var isMuted: Boolean = false
    private var isPausedByUser: Boolean = false
    private var released = false

    private val activeListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            val id = activeVideoId ?: return
            onPlayerError(id, error.localizedMessage ?: "Unsupported or corrupted video")
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                onPlaybackEnded()
            }
        }
    }

    init {
        activePlayer.addListener(activeListener)
    }

    fun getPlayerForIndex(
        index: Int,
        activeIndex: Int,
        videos: List<VideoItem>
    ): ExoPlayer? {
        if (released) return null
        val item = videos.getOrNull(index) ?: return null
        return when {
            index == activeIndex && item.id == activeVideoId -> activePlayer
            item.id == preloadedVideoId -> preloadPlayer
            else -> null
        }
    }

    fun activateVideo(
        video: VideoItem,
        startPositionMs: Long,
        nextVideo: VideoItem?,
        nextStartPositionMs: Long,
        muted: Boolean,
        pausedByUser: Boolean
    ) {
        if (released) return
        isMuted = muted
        isPausedByUser = pausedByUser

        // Promote preloaded player if it matches the newly activated video
        if (preloadedVideoId == video.id) {
            activePlayer.pause()
            activePlayer.removeListener(activeListener)

            val oldActive = activePlayer
            activePlayer = preloadPlayer
            preloadPlayer = oldActive

            activePlayer.addListener(activeListener)
            activeVideoId = video.id
            preloadedVideoId = null
            if (startPositionMs > 0L && kotlin.math.abs(activePlayer.currentPosition - startPositionMs) > 1500L) {
                activePlayer.seekTo(startPositionMs)
            }
        } else if (activeVideoId != video.id) {
            activePlayer.stop()
            activePlayer.clearMediaItems()
            activeVideoId = video.id
            activePlayer.setMediaItem(toMediaItem(video), startPositionMs.coerceAtLeast(0L))
            activePlayer.prepare()
        }

        activePlayer.volume = if (muted) 0f else 1f
        activePlayer.playWhenReady = !pausedByUser

        // Preload upcoming video muted and paused on frame 0 / saved position
        if (nextVideo != null && nextVideo.id != video.id) {
            if (preloadedVideoId != nextVideo.id) {
                preloadPlayer.stop()
                preloadPlayer.clearMediaItems()
                preloadedVideoId = nextVideo.id
                preloadPlayer.volume = 0f
                preloadPlayer.playWhenReady = false
                preloadPlayer.setMediaItem(toMediaItem(nextVideo), nextStartPositionMs.coerceAtLeast(0L))
                preloadPlayer.prepare()
            }
        } else {
            preloadPlayer.stop()
            preloadPlayer.clearMediaItems()
            preloadedVideoId = null
        }
    }

    fun getCurrentActivePlayer(): ExoPlayer? = if (released) null else activePlayer

    fun setPaused(paused: Boolean) {
        if (released) return
        isPausedByUser = paused
        activePlayer.playWhenReady = !paused
    }

    fun pauseForLifecycle() {
        if (released) return
        activePlayer.playWhenReady = false
        preloadPlayer.playWhenReady = false
    }

    fun resumeForLifecycle() {
        if (released) return
        if (!isPausedByUser && activeVideoId != null) {
            activePlayer.playWhenReady = true
        }
    }

    fun setMuted(muted: Boolean) {
        if (released) return
        isMuted = muted
        activePlayer.volume = if (muted) 0f else 1f
    }

    fun seekTo(positionMs: Long) {
        if (released) return
        activePlayer.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun currentPositionMs(): Long = if (released) 0L else activePlayer.currentPosition.coerceAtLeast(0L)

    fun durationMs(): Long {
        if (released) return 0L
        val dur = activePlayer.duration
        return if (dur == C.TIME_UNSET || dur < 0L) 0L else dur
    }

    fun isCurrentlyPlaying(): Boolean = !released && activePlayer.isPlaying

    fun release() {
        if (released) return
        released = true
        activePlayer.removeListener(activeListener)
        activePlayer.release()
        preloadPlayer.release()
        activeVideoId = null
        preloadedVideoId = null
    }

    private fun toMediaItem(video: VideoItem): MediaItem {
        return MediaItem.Builder()
            .setMediaId(video.id)
            .setUri(video.uri)
            .apply {
                if (video.mimeType.isNotBlank()) {
                    setMimeType(video.mimeType)
                }
            }
            .build()
    }
}
