package com.vaultreel.app.domain.repository

import android.content.IntentSender
import android.net.Uri
import androidx.biometric.BiometricPrompt
import com.vaultreel.app.domain.model.AppSettings
import com.vaultreel.app.domain.model.AutoLockPolicy
import com.vaultreel.app.domain.model.Playlist
import com.vaultreel.app.domain.model.SortOption
import com.vaultreel.app.domain.model.VaultState
import com.vaultreel.app.domain.model.VideoFolder
import com.vaultreel.app.domain.model.VideoItem
import kotlinx.coroutines.flow.Flow
import javax.crypto.Cipher

interface VideoRepository {
    fun observeFolders(): Flow<List<VideoFolder>>
    fun observeVideosInFolder(folderId: String): Flow<List<VideoItem>>
    fun observeAllNormalVideos(): Flow<List<VideoItem>>
    fun observeFavoriteVideos(): Flow<List<VideoItem>>
    suspend fun refreshMediaCatalog()
    suspend fun addSafFolder(treeUri: Uri): Result<VideoFolder>
    suspend fun removeSafFolder(folderId: String)
    suspend fun getVideoById(videoId: String): VideoItem?
    suspend fun isVideoAccessible(uri: Uri): Boolean
    suspend fun toggleFavorite(videoId: String)
    suspend fun savePlaybackPosition(videoId: String, positionMs: Long)
    suspend fun getPlaybackPosition(videoId: String): Long
    suspend fun saveFolderLastWatched(folderId: String, videoId: String)
    suspend fun getFolderLastWatched(folderId: String): String?
    suspend fun prepareSourceDelete(uris: List<Uri>): SourceDeleteOutcome
}

sealed interface SourceDeleteOutcome {
    data class DeletedDirectly(val count: Int) : SourceDeleteOutcome
    data class NeedsSystemConfirmation(val intentSender: IntentSender) : SourceDeleteOutcome
    data class Failed(val message: String) : SourceDeleteOutcome
}

sealed interface ImportStage {
    data class CopyingAndEncrypting(val currentIndex: Int, val total: Int, val fileName: String, val progress: Float) : ImportStage
    data class VerifyingEncryptedFile(val currentIndex: Int, val total: Int, val fileName: String) : ImportStage
    data class VerifyingDecryptionAndPlayback(val currentIndex: Int, val total: Int, val fileName: String) : ImportStage
    data class Completed(val importedItems: List<VideoItem>, val failedItems: List<Pair<String, String>>) : ImportStage
}

interface VaultRepository {
    fun currentVaultState(): VaultState
    fun observeVaultState(): Flow<VaultState>
    fun observePrivateVideos(): Flow<List<VideoItem>>
    suspend fun initializeVault(pinOrPassword: CharArray, enableBiometric: Boolean): Result<String>
    suspend fun unlockWithPin(pinOrPassword: CharArray): UnlockResult
    fun createBiometricEncryptCipher(): Result<Cipher>
    fun createBiometricDecryptCipher(): Result<Cipher>
    suspend fun completeBiometricEnrollment(cipher: Cipher): Result<Unit>
    suspend fun unlockWithBiometricCipher(cipher: Cipher): UnlockResult
    suspend fun disableBiometric(): Result<Unit>
    suspend fun recoverWithRecoveryKey(recoveryKey: String, newPin: CharArray): Result<String>
    suspend fun changePin(currentPin: CharArray, newPin: CharArray): Result<Unit>
    fun lockVault()
    fun importVideos(sourceUris: List<Uri>): Flow<ImportStage>
    suspend fun exportVideoToPublic(videoId: String, destinationTreeUri: Uri?): Result<Uri>
    suspend fun deletePrivateVideo(videoId: String): Result<Unit>
    suspend fun savePrivatePosition(videoId: String, positionMs: Long)
    suspend fun togglePrivateFavorite(videoId: String)
    suspend fun getDecryptedFileKey(videoId: String): ByteArray?
    suspend fun getEncryptedMediaFile(videoId: String): java.io.File?
    suspend fun getDecryptedThumbnailBytes(videoId: String): ByteArray?
}

sealed interface UnlockResult {
    data object Success : UnlockResult
    data class WrongCredentials(val failedAttempts: Int, val lockoutMs: Long) : UnlockResult
    data class LockedOut(val remainingMs: Long) : UnlockResult
    data class Error(val message: String) : UnlockResult
}

interface PlaylistRepository {
    fun observePlaylists(): Flow<List<Playlist>>
    fun observeVideosInPlaylist(playlistId: Long): Flow<List<VideoItem>>
    suspend fun createPlaylist(name: String): Result<Long>
    suspend fun renamePlaylist(playlistId: Long, newName: String)
    suspend fun deletePlaylist(playlistId: Long)
    suspend fun addVideoToPlaylist(playlistId: Long, videoId: String)
    suspend fun removeVideoFromPlaylist(playlistId: Long, videoId: String)
}

interface SettingsRepository {
    fun observeSettings(): Flow<AppSettings>
    suspend fun setDarkMode(enabled: Boolean)
    suspend fun setRememberPlaybackPosition(enabled: Boolean)
    suspend fun setAutoLockPolicy(policy: AutoLockPolicy)
    suspend fun setLockOnExitPrivateSection(enabled: Boolean)
    suspend fun setAlwaysFlagSecure(enabled: Boolean)
    suspend fun setDefaultSortOption(sortOption: SortOption)
}
