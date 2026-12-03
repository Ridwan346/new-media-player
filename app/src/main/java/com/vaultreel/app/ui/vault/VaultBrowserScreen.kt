package com.vaultreel.app.ui.vault

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaultreel.app.domain.model.VaultState
import com.vaultreel.app.domain.model.VideoItem
import com.vaultreel.app.domain.repository.ImportStage
import com.vaultreel.app.ui.common.Formatters
import com.vaultreel.app.ui.common.SearchAndSortBar
import com.vaultreel.app.ui.common.VideoInfoBottomSheet
import com.vaultreel.app.ui.common.VideoThumbnailCard
import com.vaultreel.app.ui.theme.VaultRed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultBrowserScreen(
    viewModel: VaultViewModel,
    onBack: () -> Unit,
    onLockedRedirect: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
    onPlayPrivateVideos: (videos: List<VideoItem>, startIndex: Int) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showImportChooserSheet by remember { mutableStateOf(false) }
    var showInAppPickerDialog by remember { mutableStateOf(false) }
    var menuTarget by remember { mutableStateOf<VideoItem?>(null) }
    var infoTarget by remember { mutableStateOf<VideoItem?>(null) }
    var deleteConfirmTarget by remember { mutableStateOf<VideoItem?>(null) }
    var moveOutTarget by remember { mutableStateOf<VideoItem?>(null) }

    // Redirect immediately if vault becomes locked
    LaunchedEffect(state.vaultState) {
        if (state.vaultState !is VaultState.Unlocked) {
            onLockedRedirect()
        }
    }

    // Trigger import automatically if user clicked "Move to Private Folder" from a normal folder
    LaunchedEffect(state.pendingExternalImportUri, state.vaultState) {
        if (state.pendingExternalImportUri != null && state.vaultState is VaultState.Unlocked) {
            viewModel.consumePendingExternalImportUri()?.let { uri ->
                viewModel.importVideos(listOf(uri))
            }
        }
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    val systemVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importVideos(uris)
        }
    }

    val systemDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onSystemDeleteFinished(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(state.pendingSystemDeleteSender) {
        state.pendingSystemDeleteSender?.let { sender ->
            systemDeleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }
    }

    val exportFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        val target = moveOutTarget
        moveOutTarget = null
        if (target != null && treeUri != null) {
            viewModel.moveOutToPublic(target.id, treeUri, removeFromVaultAfter = true)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Lock, null, tint = VaultRed, modifier = Modifier.size(18.dp))
                            Text("Private Folder")
                        }
                        Text(
                            text = "${state.privateVideos.size} encrypted video(s)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSecuritySettings) {
                        Icon(Icons.Default.Security, contentDescription = "Private security settings")
                    }
                    IconButton(onClick = { viewModel.lockVault() }) {
                        Icon(Icons.Default.Lock, contentDescription = "Lock Private Folder", tint = VaultRed)
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showImportChooserSheet = true },
                containerColor = VaultRed,
                contentColor = androidx.compose.ui.graphics.Color.White,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Import Video") }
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

            if (state.privateVideos.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = VaultRed,
                            modifier = Modifier.size(48.dp)
                        )
                        Text("Your Private Vault is empty", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Tap Import Video to copy and AES-256-GCM encrypt videos from your device. Originals are never deleted until verification succeeds.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 158.dp),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 10.dp,
                        bottom = 88.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(state.privateVideos, key = { _, v -> v.id }) { idx, video ->
                        VideoThumbnailCard(
                            video = video,
                            onClick = { onPlayPrivateVideos(state.privateVideos, idx) },
                            onMenuClick = { menuTarget = video }
                        )
                    }
                }
            }
        }
    }

    // Import Source Chooser Sheet
    if (showImportChooserSheet) {
        ModalBottomSheet(onDismissRequest = { showImportChooserSheet = false }) {
            Column(modifier = Modifier.padding(bottom = 22.dp)) {
                Text(
                    text = "Import Videos into Private Folder",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Pick from Device Video Library") },
                    supportingContent = { Text("Select one or more videos detected on your phone") },
                    leadingContent = { Icon(Icons.Default.PlayArrow, null) },
                    modifier = Modifier.clickable {
                        showImportChooserSheet = false
                        showInAppPickerDialog = true
                    }
                )
                ListItem(
                    headlineContent = { Text("Browse Files via System Picker (SAF)") },
                    supportingContent = { Text("Select any MP4, MKV, MOV, or WebM from storage") },
                    leadingContent = { Icon(Icons.Default.FolderOpen, null) },
                    modifier = Modifier.clickable {
                        showImportChooserSheet = false
                        systemVideoPicker.launch(arrayOf("video/*"))
                    }
                )
            }
        }
    }

    // In-App Multi-Select Device Video Picker
    if (showInAppPickerDialog) {
        val selectedUris = remember { mutableStateListOf<Uri>() }
        AlertDialog(
            onDismissRequest = { showInAppPickerDialog = false },
            title = { Text("Select Videos to Encrypt") },
            text = {
                if (state.availableDeviceVideos.isEmpty()) {
                    Text("No public videos detected. Use the System Picker (SAF) to select video files.")
                } else {
                    LazyColumn(modifier = Modifier.height(340.dp)) {
                        items(state.availableDeviceVideos, key = { it.id }) { video ->
                            val checked = video.uri in selectedUris
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (checked) selectedUris.remove(video.uri)
                                        else selectedUris.add(video.uri)
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        if (it) selectedUris.add(video.uri) else selectedUris.remove(video.uri)
                                    }
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = video.displayName,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = "${video.folderName} • ${Formatters.formatFileSize(video.sizeBytes)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toImport = selectedUris.toList()
                        showInAppPickerDialog = false
                        viewModel.importVideos(toImport)
                    },
                    enabled = selectedUris.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = VaultRed)
                ) {
                    Text("Encrypt (${selectedUris.size})")
                }
            },
            dismissButton = {
                TextButton(onClick = { showInAppPickerDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Import Encryption & Verification Progress Dialog
    state.importStage?.let { stage ->
        if (stage !is ImportStage.Completed) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Encrypting & Verifying") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (stage) {
                            is ImportStage.CopyingAndEncrypting -> {
                                Text("(${stage.currentIndex}/${stage.total}) Encrypting with AES-256-GCM:\n${stage.fileName}")
                                LinearProgressIndicator(
                                    progress = { stage.progress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            is ImportStage.VerifyingEncryptedFile -> {
                                Text("(${stage.currentIndex}/${stage.total}) Verifying GCM authentication tags for:\n${stage.fileName}")
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            is ImportStage.VerifyingDecryptionAndPlayback -> {
                                Text("(${stage.currentIndex}/${stage.total}) Verifying decryption & frame playback:\n${stage.fileName}")
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            else -> Unit
                        }
                        Text(
                            text = "Original file will NOT be touched until all verification checks succeed.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {}
            )
        }
    }

    // Explicit User Confirmation to Delete Originals AFTER Verification
    if (state.pendingSourceDeleteUris.isNotEmpty() &&
        (state.importStage == null || state.importStage is ImportStage.Completed)
    ) {
        val count = state.pendingSourceDeleteUris.size
        AlertDialog(
            onDismissRequest = {
                viewModel.dismissSourceDeleteOffer()
                viewModel.dismissImportStage()
            },
            icon = { Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary) },
            title = { Text("Encryption & Playback Verified") },
            text = {
                Text(
                    "$count video(s) have been copied into private storage, encrypted with AES-256-GCM, and verified decryptable and playable.\n\nWould you like to delete the original unencrypted source file(s) from public device storage?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissImportStage()
                        viewModel.confirmDeleteOriginals()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultRed)
                ) {
                    Text("Delete Original(s)")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    viewModel.dismissImportStage()
                    viewModel.dismissSourceDeleteOffer()
                }) {
                    Text("Keep Original(s)")
                }
            }
        )
    }

    // Per-Video Action Sheet
    menuTarget?.let { target ->
        ModalBottomSheet(onDismissRequest = { menuTarget = null }) {
            Column(modifier = Modifier.padding(bottom = 20.dp)) {
                Text(
                    text = target.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Play in Private Player") },
                    leadingContent = { Icon(Icons.Default.PlayArrow, null) },
                    modifier = Modifier.clickable {
                        val idx = state.privateVideos.indexOfFirst { it.id == target.id }.coerceAtLeast(0)
                        menuTarget = null
                        onPlayPrivateVideos(state.privateVideos, idx)
                    }
                )
                ListItem(
                    headlineContent = {
                        Text(if (target.isFavorite) "Remove from Favorites" else "Mark as Favorite")
                    },
                    leadingContent = {
                        Icon(
                            if (target.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            null
                        )
                    },
                    modifier = Modifier.clickable {
                        viewModel.togglePrivateFavorite(target.id)
                        menuTarget = null
                    }
                )
                ListItem(
                    headlineContent = { Text("Move Out of Private Folder") },
                    supportingContent = { Text("Decrypt & restore to public device storage") },
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null) },
                    modifier = Modifier.clickable {
                        moveOutTarget = target
                        menuTarget = null
                    }
                )
                ListItem(
                    headlineContent = { Text("Permanently Delete Video", color = VaultRed) },
                    leadingContent = { Icon(Icons.Default.DeleteForever, null, tint = VaultRed) },
                    modifier = Modifier.clickable {
                        deleteConfirmTarget = target
                        menuTarget = null
                    }
                )
                ListItem(
                    headlineContent = { Text("Video Information") },
                    leadingContent = { Icon(Icons.Default.Info, null) },
                    modifier = Modifier.clickable {
                        infoTarget = target
                        menuTarget = null
                    }
                )
            }
        }
    }

    // Move Out Destination Confirmation
    moveOutTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { moveOutTarget = null },
            title = { Text("Move Out of Private Folder") },
            text = {
                Text("Decrypt \"${target.displayName}\" and move it back to Movies/VaultReel (or choose a custom folder via SAF)?")
            },
            confirmButton = {
                Button(onClick = {
                    moveOutTarget = null
                    viewModel.moveOutToPublic(target.id, destinationTreeUri = null, removeFromVaultAfter = true)
                }) {
                    Text("Move to Movies/VaultReel")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { exportFolderPicker.launch(null) }) {
                        Text("Pick Folder")
                    }
                    TextButton(onClick = { moveOutTarget = null }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    // Permanent Delete Confirmation
    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text("Permanently Delete Video?") },
            text = {
                Text("This permanently erases the encrypted file for \"${target.displayName}\". It cannot be recovered.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        deleteConfirmTarget = null
                        viewModel.deletePrivateVideo(target.id)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultRed)
                ) {
                    Text("Delete Permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) { Text("Cancel") }
            }
        )
    }

    infoTarget?.let { info ->
        VideoInfoBottomSheet(video = info, onDismiss = { infoTarget = null })
    }

    if (state.isBusy) {
        AlertDialog(
            onDismissRequest = {},
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator()
                    Text("Processing encrypted video...")
                }
            },
            confirmButton = {}
        )
    }
}
