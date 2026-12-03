package com.vaultreel.app.ui.player

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.vaultreel.app.R
import com.vaultreel.app.domain.model.VideoItem
import com.vaultreel.app.media.ExoPlayerPool
import com.vaultreel.app.ui.common.Formatters
import com.vaultreel.app.ui.common.VideoInfoBottomSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VerticalVideoPlayerScreen(
    onBack: () -> Unit,
    onPrivateLocked: () -> Unit = onBack,
    viewModel: PlayerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state.isPrivateVaultLocked) {
        if (state.isPrivateVaultLocked) {
            onPrivateLocked()
        }
    }
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    if (state.videos.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No videos to play", color = Color.White)
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = onBack) { Text("Go Back") }
            }
        }
        return
    }

    var isMuted by remember { mutableStateOf(false) }
    var isPausedByUser by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var forceLandscape by remember { mutableStateOf(false) }
    var showCenterIndicator by remember { mutableStateOf(false) }
    var playerBindEpoch by remember { mutableIntStateOf(0) }

    var activePositionMs by remember { mutableLongStateOf(0L) }
    var activeDurationMs by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    var infoTarget by remember { mutableStateOf<VideoItem?>(null) }
    var playlistTarget by remember { mutableStateOf<VideoItem?>(null) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    val playerPool = remember(viewModel.dataSourceFactory) {
        ExoPlayerPool(
            context = context.applicationContext,
            dataSourceFactory = viewModel.dataSourceFactory,
            onPlayerError = { id, err -> viewModel.markVideoError(id, err) }
        )
    }

    val pagerState = rememberPagerState(
        initialPage = state.initialIndex.coerceIn(0, state.videos.lastIndex),
        pageCount = { state.videos.size }
    )

    var previousSettledPage by remember { mutableIntStateOf(pagerState.settledPage) }

    // Manage system bars (fullscreen immersive mode) and orientation cleanly
    DisposableEffect(isFullscreen, forceLandscape) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isFullscreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        activity?.requestedOrientation = if (forceLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }

        onDispose {
            val w = activity?.window
            if (w != null) {
                WindowCompat.getInsetsController(w, w.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Lifecycle pause/resume and player pool cleanup
    DisposableEffect(lifecycleOwner, playerPool) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    val curIdx = pagerState.currentPage.coerceIn(0, state.videos.lastIndex)
                    val curVideo = state.videos.getOrNull(curIdx)
                    if (curVideo != null) {
                        viewModel.savePlaybackPosition(curVideo, playerPool.currentPositionMs())
                    }
                    playerPool.pauseForLifecycle()
                }
                Lifecycle.Event.ON_RESUME -> {
                    playerPool.resumeForLifecycle()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val curIdx = pagerState.currentPage.coerceIn(0, state.videos.lastIndex)
            val curVideo = state.videos.getOrNull(curIdx)
            if (curVideo != null) {
                viewModel.savePlaybackPosition(curVideo, playerPool.currentPositionMs())
            }
            playerPool.release()
        }
    }

    // Switch active/preloaded videos when settled page changes
    LaunchedEffect(pagerState.settledPage, state.videos.size) {
        val currentIdx = pagerState.settledPage.coerceIn(0, state.videos.lastIndex)
        val prevIdx = previousSettledPage
        if (prevIdx != currentIdx && prevIdx in state.videos.indices) {
            viewModel.savePlaybackPosition(state.videos[prevIdx], playerPool.currentPositionMs())
        }
        val movingDown = currentIdx < prevIdx
        previousSettledPage = currentIdx

        val currentVideo = state.videos[currentIdx]
        isPausedByUser = false
        showCenterIndicator = false

        val nextIdx = if (movingDown) currentIdx - 1 else currentIdx + 1
        val nextVideo = state.videos.getOrNull(nextIdx)

        val accessible = viewModel.verifyAccessibility(currentVideo)
        if (accessible) {
            viewModel.clearVideoError(currentVideo.id)
            viewModel.recordFolderLastWatched(currentVideo.id)
            val startPos = if (state.rememberPlaybackPosition) currentVideo.lastPositionMs else 0L
            val nextStartPos = if (state.rememberPlaybackPosition && nextVideo != null) {
                nextVideo.lastPositionMs
            } else 0L
            playerPool.activateVideo(
                video = currentVideo,
                startPositionMs = startPos,
                nextVideo = nextVideo,
                nextStartPositionMs = nextStartPos,
                muted = isMuted,
                pausedByUser = false
            )
            playerBindEpoch++
        }
    }

    // Immediately pause active video while the user actively drags to another page
    LaunchedEffect(pagerState.isScrollInProgress) {
        if (pagerState.isScrollInProgress) {
            // Keep smooth transition; actual switch triggers cleanly once settled
        }
    }

    // Periodic progress polling for smooth seekbar updates
    LaunchedEffect(playerBindEpoch, isScrubbing) {
        while (true) {
            if (!isScrubbing) {
                activePositionMs = playerPool.currentPositionMs()
                val dur = playerPool.durationMs()
                val fallbackDur = state.videos.getOrNull(pagerState.settledPage)?.durationMs ?: 0L
                activeDurationMs = if (dur > 0L) dur else fallbackDur
            }
            delay(200L)
        }
    }

    // Auto-hide center play/pause flash when playing
    LaunchedEffect(showCenterIndicator, isPausedByUser) {
        if (showCenterIndicator && !isPausedByUser) {
            delay(750L)
            showCenterIndicator = false
        }
    }

    LaunchedEffect(state.feedbackMessage) {
        state.feedbackMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearFeedback()
        }
    }

    fun togglePlayPause() {
        val nextPaused = !isPausedByUser
        isPausedByUser = nextPaused
        playerPool.setPaused(nextPaused)
        showCenterIndicator = true
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize()
        ) { pageIndex ->
            val video = state.videos[pageIndex]
            val errorMsg = state.errorsByVideoId[video.id]
            val isCurrentPage = pageIndex == pagerState.settledPage

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(video.id) {
                        detectTapGestures(
                            onTap = { togglePlayPause() },
                            onDoubleTap = { togglePlayPause() }
                        )
                    }
            ) {
                var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

                AndroidView(
                    factory = { ctx ->
                        (LayoutInflater.from(ctx)
                            .inflate(R.layout.exo_player_texture_view, null, false) as PlayerView)
                            .also { playerViewRef = it }
                    },
                    update = { pv ->
                        // Read epoch so Compose re-runs update immediately after pool swaps
                        @Suppress("UNUSED_EXPRESSION")
                        playerBindEpoch
                        val targetPlayer = playerPool.getPlayerForIndex(
                            index = pageIndex,
                            activeIndex = pagerState.settledPage,
                            videos = state.videos
                        )
                        if (pv.player !== targetPlayer) {
                            pv.player = targetPlayer
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                DisposableEffect(pageIndex) {
                    onDispose {
                        playerViewRef?.player = null
                    }
                }

                // Error overlay if file missing, corrupted, or unsupported codec
                if (errorMsg != null) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.82f),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = Color(0xFFFF6B6B),
                                modifier = Modifier.size(38.dp)
                            )
                            Text(
                                text = "Unable to play video",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                            Text(
                                text = errorMsg,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.78f)
                            )
                            if (pageIndex < state.videos.lastIndex) {
                                TextButton(onClick = {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pageIndex + 1)
                                    }
                                }) {
                                    Text("Skip to next video")
                                }
                            }
                        }
                    }
                }

                // Minimal Play/Pause center indicator
                if (isCurrentPage) {
                    AnimatedVisibility(
                        visible = isPausedByUser || showCenterIndicator,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .background(Color.Black.copy(alpha = 0.52f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPausedByUser) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (isPausedByUser) "Paused" else "Playing",
                                tint = Color.White,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }
                }
            }
        }

        // Active page overlay HUD (Top Bar, Right Action Rail, Bottom Seekbar & Video Info)
        val activeVideo = state.videos.getOrNull(pagerState.settledPage)
        if (activeVideo != null) {
            // Top gradient & bar
            AnimatedVisibility(
                visible = !isFullscreen || isPausedByUser,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (activeVideo.isPrivate) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Private",
                                    tint = Color(0xFFFF5252),
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Text(
                                text = activeVideo.displayName,
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "${activeVideo.folderName} • ${pagerState.settledPage + 1}/${state.videos.size}",
                            color = Color.White.copy(alpha = 0.75f),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                    IconButton(onClick = { forceLandscape = !forceLandscape }) {
                        Icon(
                            imageVector = Icons.Default.ScreenRotation,
                            contentDescription = "Toggle landscape rotation",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = { isFullscreen = !isFullscreen }) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = "Toggle fullscreen",
                            tint = Color.White
                        )
                    }
                }
            }

            // Right-side minimal TikTok-style control rail
            AnimatedVisibility(
                visible = !isFullscreen || isPausedByUser,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 10.dp, bottom = 102.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    PlayerRailButton(
                        icon = if (activeVideo.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        label = if (activeVideo.isFavorite) "Liked" else "Like",
                        tint = if (activeVideo.isFavorite) Color(0xFFFF4D6D) else Color.White,
                        onClick = { viewModel.toggleFavorite(activeVideo) }
                    )
                    PlayerRailButton(
                        icon = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        label = if (isMuted) "Muted" else "Sound",
                        onClick = {
                            isMuted = !isMuted
                            playerPool.setMuted(isMuted)
                        }
                    )
                    if (!activeVideo.isPrivate) {
                        PlayerRailButton(
                            icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                            label = "Playlist",
                            onClick = { playlistTarget = activeVideo }
                        )
                    }
                    PlayerRailButton(
                        icon = Icons.Default.Info,
                        label = "Info",
                        onClick = { infoTarget = activeVideo }
                    )
                }
            }

            // Bottom gradient, metadata & seekable progress bar
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.80f))
                        )
                    )
                    .then(if (isFullscreen) Modifier.padding(bottom = 8.dp) else Modifier.navigationBarsPadding())
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                if (isFullscreen) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        IconButton(
                            onClick = { isFullscreen = false },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FullscreenExit,
                                contentDescription = "Exit fullscreen",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                val durationMs = activeDurationMs.coerceAtLeast(1L)
                val displayPosMs = if (isScrubbing) {
                    (scrubFraction * durationMs).toLong()
                } else {
                    activePositionMs.coerceIn(0L, durationMs)
                }
                val sliderFraction = if (isScrubbing) {
                    scrubFraction
                } else {
                    (displayPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = Formatters.formatDuration(displayPosMs),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${activeVideo.resolutionLabel} • ${Formatters.formatDuration(activeDurationMs)}",
                        color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                Slider(
                    value = sliderFraction,
                    onValueChange = { frac ->
                        isScrubbing = true
                        scrubFraction = frac
                    },
                    onValueChangeFinished = {
                        val seekPos = (scrubFraction * durationMs).toLong()
                        activePositionMs = seekPos
                        playerPool.seekTo(seekPos)
                        isScrubbing = false
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color.White.copy(alpha = 0.30f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
        )
    }

    playlistTarget?.let { target ->
        ModalBottomSheet(onDismissRequest = { playlistTarget = null }) {
            Column(modifier = Modifier.padding(bottom = 20.dp)) {
                Text(
                    text = "Add to Playlist",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
                ListItem(
                    headlineContent = { Text("Create new playlist") },
                    leadingContent = { Icon(Icons.Default.Add, null) },
                    modifier = Modifier.clickable { showNewPlaylistDialog = true }
                )
                HorizontalDivider()
                state.playlists.forEach { pl ->
                    ListItem(
                        headlineContent = { Text(pl.name) },
                        supportingContent = { Text("${pl.videoCount} videos") },
                        modifier = Modifier.clickable {
                            viewModel.addVideoToPlaylist(pl.id, target.id, pl.name)
                            playlistTarget = null
                        }
                    )
                }
            }
        }
    }

    if (showNewPlaylistDialog && playlistTarget != null) {
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            title = { Text("New Playlist") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text("Playlist name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = playlistTarget
                    if (target != null && newPlaylistName.isNotBlank()) {
                        viewModel.createPlaylistAndAdd(newPlaylistName, target.id)
                    }
                    newPlaylistName = ""
                    showNewPlaylistDialog = false
                    playlistTarget = null
                }) { Text("Create & Add") }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) { Text("Cancel") }
            }
        )
    }

    infoTarget?.let { info ->
        VideoInfoBottomSheet(video = info, onDismiss = { infoTarget = null })
    }
}

@Composable
private fun PlayerRailButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(Color.Black.copy(alpha = 0.45f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium
        )
    }
}
