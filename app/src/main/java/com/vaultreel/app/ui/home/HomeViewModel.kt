package com.vaultreel.app.ui.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vaultreel.app.domain.model.VaultState
import com.vaultreel.app.domain.model.VideoFolder
import com.vaultreel.app.domain.repository.VaultRepository
import com.vaultreel.app.domain.repository.VideoRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class FolderSortOrder(val label: String) {
    RECENT("Recent"),
    NAME("Name"),
    COUNT("Most videos"),
    SIZE("Largest")
}

data class HomeUiState(
    val folders: List<VideoFolder> = emptyList(),
    val folderSortOrder: FolderSortOrder = FolderSortOrder.RECENT,
    val vaultState: VaultState = VaultState.NotInitialized,
    val statusMessage: String? = null
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val videoRepository: VideoRepository,
    private val vaultRepository: VaultRepository
) : ViewModel() {

    private val sortOrder = MutableStateFlow(FolderSortOrder.RECENT)
    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<HomeUiState> = combine(
        videoRepository.observeFolders(),
        sortOrder,
        vaultRepository.observeVaultState(),
        statusMessage
    ) { folders, sort, vaultState, msg ->
        val sortedFolders = when (sort) {
            FolderSortOrder.RECENT -> folders.sortedByDescending { it.latestModifiedSeconds }
            FolderSortOrder.NAME -> folders.sortedBy { it.name.lowercase() }
            FolderSortOrder.COUNT -> folders.sortedByDescending { it.videoCount }
            FolderSortOrder.SIZE -> folders.sortedByDescending { it.totalSizeBytes }
        }
        HomeUiState(
            folders = sortedFolders,
            folderSortOrder = sort,
            vaultState = vaultState,
            statusMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(vaultState = vaultRepository.currentVaultState())
    )

    fun refreshCatalog() {
        viewModelScope.launch {
            videoRepository.refreshMediaCatalog()
        }
    }

    fun setSortOrder(order: FolderSortOrder) {
        sortOrder.value = order
    }

    fun linkSafFolder(treeUri: Uri) {
        viewModelScope.launch {
            videoRepository.addSafFolder(treeUri)
                .onSuccess { folder ->
                    statusMessage.value = "Linked folder \"${folder.name}\""
                }
                .onFailure { e ->
                    statusMessage.value = e.localizedMessage ?: "Could not link selected folder"
                }
        }
    }

    fun unlinkSafFolder(folderId: String) {
        viewModelScope.launch {
            videoRepository.removeSafFolder(folderId)
            statusMessage.value = "Unlinked folder"
        }
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }
}
