package com.vaultreel.app.ui.folder

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaultreel.app.domain.model.VideoItem
import com.vaultreel.app.ui.common.Formatters
import com.vaultreel.app.ui.common.SearchAndSortBar
import com.vaultreel.app.ui.common.VideoInfoBottomSheet
import com.vaultreel.app.ui.common.VideoThumbnailCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(
    onBack: () -> Unit,
    onPlayVideos: (videos: List<VideoItem>, startIndex: Int, folderId: String) -> Unit,
    onMoveToPrivateVault: (videoUri: android.net.Uri) -> Unit,
    viewModel: FolderViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var menuTargetVideo by remember { mutableStateOf<VideoItem?>(null) }
    var infoTargetVideo by remember { mutableStateOf<VideoItem?>(null) }
    var playlistTargetVideo by remember { mutableStateOf<VideoItem?>(null) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        viewModel.refreshLastWatched()
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${state.videos.size} videos",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            SearchAndSortBar(
                query = state.searchQuery,
                onQueryChange = viewModel::setSearchQuery,
                selectedSort = state.sortOption,
                onSortChange = viewModel::setSortOption
            )

            if (state.videos.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.VideocamOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = if (state.searchQuery.isNotBlank()) "No matching videos" else "No videos in this view",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 158.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    val resumeVideo = state.lastWatchedVideo
                    if (resumeVideo != null && state.searchQuery.isBlank()) {
                        val resumeIdx = state.videos.indexOfFirst { it.id == resumeVideo.id }
                        if (resumeIdx >= 0) {
                            item(key = "resume_banner", span = { GridItemSpan(maxLineSpan) }) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable {
                                            onPlayVideos(state.videos, resumeIdx, viewModel.folderId)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.History,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Resume last watched",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                            )
                                            Text(
                                                text = resumeVideo.displayName,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            if (resumeVideo.lastPositionMs > 0L) {
                                                Text(
                                                    text = "At ${Formatters.formatDuration(resumeVideo.lastPositionMs)}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "Resume",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }

                    itemsIndexed(state.videos, key = { _, v -> v.id }) { index, video ->
                        VideoThumbnailCard(
                            video = video,
                            onClick = { onPlayVideos(state.videos, index, viewModel.folderId) },
                            onMenuClick = { menuTargetVideo = video }
                        )
                    }
                }
            }
        }
    }

    // Video context actions sheet
    menuTargetVideo?.let { target ->
        ModalBottomSheet(onDismissRequest = { menuTargetVideo = null }) {
            Column(modifier = Modifier.padding(bottom = 18.dp)) {
                Text(
                    text = target.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Play in TikTok-style player") },
                    leadingContent = { Icon(Icons.Default.PlayArrow, null) },
                    modifier = Modifier.clickable {
                        val idx = state.videos.indexOfFirst { it.id == target.id }.coerceAtLeast(0)
                        menuTargetVideo = null
                        onPlayVideos(state.videos, idx, viewModel.folderId)
                    }
                )
                ListItem(
                    headlineContent = {
                        Text(if (target.isFavorite) "Remove from Favorites" else "Add to Favorites")
                    },
                    leadingContent = {
                        Icon(
                            if (target.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            null
                        )
                    },
                    modifier = Modifier.clickable {
                        viewModel.toggleFavorite(target.id)
                        menuTargetVideo = null
                    }
                )
                ListItem(
                    headlineContent = { Text("Add to Playlist") },
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                    modifier = Modifier.clickable {
                        playlistTargetVideo = target
                        menuTargetVideo = null
                    }
                )
                if (viewModel.playlistId != null) {
                    ListItem(
                        headlineContent = { Text("Remove from this Playlist") },
                        leadingContent = { Icon(Icons.Default.Delete, null) },
                        modifier = Modifier.clickable {
                            viewModel.removeFromCurrentPlaylist(target.id)
                            menuTargetVideo = null
                        }
                    )
                }
                ListItem(
                    headlineContent = { Text("Move / Encrypt into Private Folder") },
                    leadingContent = { Icon(Icons.Default.Lock, null) },
                    modifier = Modifier.clickable {
                        menuTargetVideo = null
                        onMoveToPrivateVault(target.uri)
                    }
                )
                ListItem(
                    headlineContent = { Text("Video file information") },
                    leadingContent = { Icon(Icons.Default.Info, null) },
                    modifier = Modifier.clickable {
                        infoTargetVideo = target
                        menuTargetVideo = null
                    }
                )
            }
        }
    }

    // Add to playlist bottom sheet
    playlistTargetVideo?.let { target ->
        ModalBottomSheet(onDismissRequest = { playlistTargetVideo = null }) {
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
                state.playlists.forEach { playlist ->
                    ListItem(
                        headlineContent = { Text(playlist.name) },
                        supportingContent = { Text("${playlist.videoCount} videos") },
                        modifier = Modifier.clickable {
                            viewModel.addVideoToPlaylist(playlist.id, target.id, playlist.name)
                            playlistTargetVideo = null
                        }
                    )
                }
            }
        }
    }

    if (showNewPlaylistDialog && playlistTargetVideo != null) {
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
                    val target = playlistTargetVideo
                    if (target != null && newPlaylistName.isNotBlank()) {
                        viewModel.createPlaylistAndAdd(newPlaylistName, target.id)
                    }
                    newPlaylistName = ""
                    showNewPlaylistDialog = false
                    playlistTargetVideo = null
                }) {
                    Text("Create & Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) { Text("Cancel") }
            }
        )
    }

    infoTargetVideo?.let { info ->
        VideoInfoBottomSheet(video = info, onDismiss = { infoTargetVideo = null })
    }
}
