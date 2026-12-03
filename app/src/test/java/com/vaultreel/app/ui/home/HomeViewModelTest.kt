package com.vaultreel.app.ui.home

import android.content.IntentSender
import android.net.Uri
import com.vaultreel.app.domain.model.VaultState
import com.vaultreel.app.domain.model.VideoFolder
import com.vaultreel.app.domain.model.VideoItem
import com.vaultreel.app.domain.repository.ImportStage
import com.vaultreel.app.domain.repository.SourceDeleteOutcome
import com.vaultreel.app.domain.repository.UnlockResult
import com.vaultreel.app.domain.repository.VaultRepository
import com.vaultreel.app.domain.repository.VideoRepository
import com.vaultreel.app.media.PlaybackQueueHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import javax.crypto.Cipher

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HomeViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun homeViewModel_sortsNormalFoldersWhileKeepingPrivateVaultSeparate() = runTest {
        val foldersFlow = MutableStateFlow(
            listOf(
                VideoFolder("f_z", "Zebra", 2, 500L, 100L, null),
                VideoFolder("f_a", "Alpha", 10, 200L, 300L, null),
                VideoFolder("f_m", "Movies", 5, 900L, 200L, null)
            )
        )
        val fakeVideoRepo = object : VideoRepository {
            override fun observeFolders(): Flow<List<VideoFolder>> = foldersFlow
            override fun observeVideosInFolder(folderId: String) = flowOf(emptyList<VideoItem>())
            override fun observeAllNormalVideos() = flowOf(emptyList<VideoItem>())
            override fun observeFavoriteVideos() = flowOf(emptyList<VideoItem>())
            override suspend fun refreshMediaCatalog() {}
            override suspend fun addSafFolder(treeUri: Uri) = Result.failure<VideoFolder>(UnsupportedOperationException())
            override suspend fun removeSafFolder(folderId: String) {}
            override suspend fun getVideoById(videoId: String): VideoItem? = null
            override suspend fun isVideoAccessible(uri: Uri) = true
            override suspend fun toggleFavorite(videoId: String) {}
            override suspend fun savePlaybackPosition(videoId: String, positionMs: Long) {}
            override suspend fun getPlaybackPosition(videoId: String) = 0L
            override suspend fun saveFolderLastWatched(folderId: String, videoId: String) {}
            override suspend fun getFolderLastWatched(folderId: String): String? = null
            override suspend fun prepareSourceDelete(uris: List<Uri>): SourceDeleteOutcome =
                SourceDeleteOutcome.DeletedDirectly(0)
        }
        val fakeVaultRepo = object : VaultRepository {
            override fun currentVaultState(): VaultState =
                VaultState.Locked(biometricEnabled = false, biometricAvailable = false, 0, 0L)
            override fun observeVaultState(): Flow<VaultState> =
                flowOf(VaultState.Locked(biometricEnabled = false, biometricAvailable = false, 0, 0L))
            override fun observePrivateVideos() = flowOf(emptyList<VideoItem>())
            override suspend fun initializeVault(pinOrPassword: CharArray, enableBiometric: Boolean) =
                Result.success("")
            override suspend fun unlockWithPin(pinOrPassword: CharArray) = UnlockResult.Success
            override fun createBiometricEncryptCipher(): Result<Cipher> = Result.failure(UnsupportedOperationException())
            override fun createBiometricDecryptCipher(): Result<Cipher> = Result.failure(UnsupportedOperationException())
            override suspend fun completeBiometricEnrollment(cipher: Cipher) = Result.success(Unit)
            override suspend fun unlockWithBiometricCipher(cipher: Cipher) = UnlockResult.Success
            override suspend fun disableBiometric() = Result.success(Unit)
            override suspend fun recoverWithRecoveryKey(recoveryKey: String, newPin: CharArray) = Result.success("")
            override suspend fun changePin(currentPin: CharArray, newPin: CharArray) = Result.success(Unit)
            override fun lockVault() {}
            override fun importVideos(sourceUris: List<Uri>): Flow<ImportStage> = flowOf()
            override suspend fun exportVideoToPublic(videoId: String, destinationTreeUri: Uri?) =
                Result.failure<Uri>(UnsupportedOperationException())
            override suspend fun deletePrivateVideo(videoId: String) = Result.success(Unit)
            override suspend fun savePrivatePosition(videoId: String, positionMs: Long) {}
            override suspend fun togglePrivateFavorite(videoId: String) {}
            override suspend fun getDecryptedFileKey(videoId: String): ByteArray? = null
            override suspend fun getEncryptedMediaFile(videoId: String): File? = null
            override suspend fun getDecryptedThumbnailBytes(videoId: String): ByteArray? = null
        }

        val vm = HomeViewModel(fakeVideoRepo, fakeVaultRepo)
        val collectJob = launch { vm.uiState.collect() }
        advanceUntilIdle()

        assertEquals(listOf("Alpha", "Movies", "Zebra"), vm.uiState.value.folders.map { it.name })

        vm.setSortOrder(FolderSortOrder.COUNT)
        advanceUntilIdle()
        assertEquals(listOf("Alpha", "Movies", "Zebra"), vm.uiState.value.folders.map { it.name })

        vm.setSortOrder(FolderSortOrder.SIZE)
        advanceUntilIdle()
        assertEquals(listOf("Movies", "Zebra", "Alpha"), vm.uiState.value.folders.map { it.name })

        vm.setSortOrder(FolderSortOrder.NAME)
        advanceUntilIdle()
        assertEquals(listOf("Alpha", "Movies", "Zebra"), vm.uiState.value.folders.map { it.name })
        assertTrue(vm.uiState.value.vaultState is VaultState.Locked)
        collectJob.cancel()
    }

    @Test
    fun playbackQueueHolder_clampsStartIndexAndUpdatesFavorites() {
        val holder = PlaybackQueueHolder()
        val item = VideoItem(
            id = "v1",
            uri = Uri.parse("content://video/1"),
            displayName = "clip.mp4",
            folderId = "f1",
            folderName = "Camera",
            durationMs = 5_000L,
            sizeBytes = 1024L,
            dateAddedSeconds = 1L,
            dateModifiedSeconds = 1L,
            mimeType = "video/mp4"
        )
        holder.setQueue(listOf(item), startIndex = 99, folderId = "f1", isPrivate = false)
        assertEquals(0, holder.startIndex)

        holder.updateVideoFavorite("v1", true)
        assertTrue(holder.videos.first().isFavorite)
    }
}
