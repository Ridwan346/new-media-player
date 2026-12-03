package com.vaultreel.app.ui.vault

import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vaultreel.app.domain.model.AppSettings
import com.vaultreel.app.domain.model.AutoLockPolicy
import com.vaultreel.app.domain.model.SortOption
import com.vaultreel.app.domain.model.VaultState
import com.vaultreel.app.domain.model.VideoItem
import com.vaultreel.app.domain.repository.ImportStage
import com.vaultreel.app.domain.repository.SettingsRepository
import com.vaultreel.app.domain.repository.SourceDeleteOutcome
import com.vaultreel.app.domain.repository.UnlockResult
import com.vaultreel.app.domain.repository.VaultRepository
import com.vaultreel.app.domain.repository.VideoRepository
import com.vaultreel.app.ui.common.VideoSorter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.crypto.Cipher
import javax.inject.Inject

data class VaultUiState(
    val vaultState: VaultState = VaultState.NotInitialized,
    val privateVideos: List<VideoItem> = emptyList(),
    val availableDeviceVideos: List<VideoItem> = emptyList(),
    val searchQuery: String = "",
    val sortOption: SortOption = SortOption.DATE_DESC,
    val settings: AppSettings = AppSettings(),
    val isBusy: Boolean = false,
    val authError: String? = null,
    val setupRecoveryKey: String? = null,
    val pendingBioEnrollment: Boolean = false,
    val importStage: ImportStage? = null,
    val pendingSourceDeleteUris: List<Uri> = emptyList(),
    val pendingSystemDeleteSender: IntentSender? = null,
    val pendingExportMoveOutVideoId: String? = null,
    val pendingExternalImportUri: Uri? = null,
    val statusMessage: String? = null
)

@HiltViewModel
class VaultViewModel @Inject constructor(
    private val vaultRepository: VaultRepository,
    private val videoRepository: VideoRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val sortOption = MutableStateFlow(SortOption.DATE_DESC)
    private val isBusy = MutableStateFlow(false)
    private val authError = MutableStateFlow<String?>(null)
    private val setupRecoveryKey = MutableStateFlow<String?>(null)
    private val pendingBioEnrollment = MutableStateFlow(false)
    private val importStage = MutableStateFlow<ImportStage?>(null)
    private val pendingSourceDeleteUris = MutableStateFlow<List<Uri>>(emptyList())
    private val pendingSystemDeleteSender = MutableStateFlow<IntentSender?>(null)
    private val pendingExportMoveOutVideoId = MutableStateFlow<String?>(null)
    private val pendingExternalImportUri = MutableStateFlow<Uri?>(null)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val lockoutTickerMs = MutableStateFlow(0L)

    val uiState: StateFlow<VaultUiState> = combine(
        vaultRepository.observeVaultState(),
        vaultRepository.observePrivateVideos(),
        videoRepository.observeAllNormalVideos(),
        searchQuery,
        sortOption,
        settingsRepository.observeSettings(),
        isBusy,
        authError,
        setupRecoveryKey,
        pendingBioEnrollment,
        importStage,
        pendingSourceDeleteUris,
        pendingSystemDeleteSender,
        pendingExportMoveOutVideoId,
        pendingExternalImportUri,
        statusMessage,
        lockoutTickerMs
    ) { arr ->
        val rawVaultState = arr[0] as VaultState
        @Suppress("UNCHECKED_CAST")
        val privVideos = arr[1] as List<VideoItem>
        @Suppress("UNCHECKED_CAST")
        val devVideos = arr[2] as List<VideoItem>
        val query = arr[3] as String
        val sort = arr[4] as SortOption
        val settings = arr[5] as AppSettings
        val busy = arr[6] as Boolean
        val err = arr[7] as String?
        val recKey = arr[8] as String?
        val pendingBio = arr[9] as Boolean
        val impStage = arr[10] as ImportStage?
        @Suppress("UNCHECKED_CAST")
        val delUris = arr[11] as List<Uri>
        val delSender = arr[12] as IntentSender?
        val moveOutId = arr[13] as String?
        val extImportUri = arr[14] as Uri?
        val msg = arr[15] as String?
        val tickerRemaining = arr[16] as Long

        val effectiveState = if (rawVaultState is VaultState.Locked) {
            rawVaultState.copy(
                lockoutRemainingMs = maxOf(rawVaultState.lockoutRemainingMs, tickerRemaining)
            )
        } else {
            rawVaultState
        }

        VaultUiState(
            vaultState = effectiveState,
            privateVideos = VideoSorter.filterAndSort(privVideos, query, sort),
            availableDeviceVideos = devVideos,
            searchQuery = query,
            sortOption = sort,
            settings = settings,
            isBusy = busy,
            authError = err,
            setupRecoveryKey = recKey,
            pendingBioEnrollment = pendingBio,
            importStage = impStage,
            pendingSourceDeleteUris = delUris,
            pendingSystemDeleteSender = delSender,
            pendingExportMoveOutVideoId = moveOutId,
            pendingExternalImportUri = extImportUri,
            statusMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = VaultUiState(vaultState = vaultRepository.currentVaultState())
    )

    private fun startCountdownIfNeeded(durationMs: Long) {
        if (durationMs <= 0L) {
            lockoutTickerMs.value = 0L
            return
        }
        viewModelScope.launch {
            var remaining = durationMs
            while (remaining > 0L) {
                lockoutTickerMs.value = remaining
                delay(1_000L)
                remaining -= 1_000L
            }
            lockoutTickerMs.value = 0L
        }
    }

    fun initializeVault(pin: String, confirmPin: String, wantBiometric: Boolean) {
        if (pin.length < 4) {
            authError.value = "PIN or password must be at least 4 characters"
            return
        }
        if (pin != confirmPin) {
            authError.value = "PIN / password confirmation does not match"
            return
        }
        viewModelScope.launch {
            isBusy.value = true
            authError.value = null
            vaultRepository.initializeVault(pin.toCharArray(), wantBiometric)
                .onSuccess { recoveryKey ->
                    setupRecoveryKey.value = recoveryKey
                    pendingBioEnrollment.value = wantBiometric
                }
                .onFailure {
                    authError.value = it.localizedMessage ?: "Failed to initialize vault"
                }
            isBusy.value = false
        }
    }

    fun clearSetupRecoveryKey() {
        setupRecoveryKey.value = null
        pendingBioEnrollment.value = false
    }

    fun unlockWithPin(pin: String) {
        if (pin.isEmpty()) {
            authError.value = "Enter your PIN or password"
            return
        }
        viewModelScope.launch {
            isBusy.value = true
            authError.value = null
            when (val res = vaultRepository.unlockWithPin(pin.toCharArray())) {
                is UnlockResult.Success -> {
                    lockoutTickerMs.value = 0L
                    authError.value = null
                }
                is UnlockResult.WrongCredentials -> {
                    if (res.lockoutMs > 0L) {
                        startCountdownIfNeeded(res.lockoutMs)
                        authError.value = "Too many failed attempts. Try again after cooldown."
                    } else {
                        val remainingFree = (3 - res.failedAttempts).coerceAtLeast(0)
                        authError.value = if (remainingFree > 0) {
                            "Incorrect PIN/password ($remainingFree attempt(s) before lockout)"
                        } else {
                            "Incorrect PIN/password"
                        }
                    }
                }
                is UnlockResult.LockedOut -> {
                    startCountdownIfNeeded(res.remainingMs)
                    authError.value = "Authentication temporarily locked"
                }
                is UnlockResult.Error -> {
                    authError.value = res.message
                }
            }
            isBusy.value = false
        }
    }

    fun createBiometricEncryptCipher(): Result<Cipher> = vaultRepository.createBiometricEncryptCipher()

    fun createBiometricDecryptCipher(): Result<Cipher> = vaultRepository.createBiometricDecryptCipher()

    fun onBiometricEnrollmentSucceeded(cipher: Cipher) {
        viewModelScope.launch {
            vaultRepository.completeBiometricEnrollment(cipher)
                .onSuccess {
                    pendingBioEnrollment.value = false
                    statusMessage.value = "Biometric unlock enabled"
                }
                .onFailure {
                    statusMessage.value = it.localizedMessage ?: "Biometric setup failed"
                }
        }
    }

    fun onBiometricUnlockSucceeded(cipher: Cipher) {
        viewModelScope.launch {
            when (val res = vaultRepository.unlockWithBiometricCipher(cipher)) {
                is UnlockResult.Success -> {
                    authError.value = null
                    lockoutTickerMs.value = 0L
                }
                is UnlockResult.LockedOut -> {
                    startCountdownIfNeeded(res.remainingMs)
                    authError.value = "Authentication temporarily locked"
                }
                is UnlockResult.WrongCredentials -> {
                    authError.value = "Unlock failed"
                }
                is UnlockResult.Error -> {
                    authError.value = res.message
                }
            }
        }
    }

    fun disableBiometric() {
        viewModelScope.launch {
            vaultRepository.disableBiometric()
            statusMessage.value = "Biometric unlock disabled"
        }
    }

    fun recoverVault(recoveryKey: String, newPin: String, confirmNewPin: String) {
        if (recoveryKey.isBlank()) {
            authError.value = "Enter your Recovery Key"
            return
        }
        if (newPin.length < 4) {
            authError.value = "New PIN/password must be at least 4 characters"
            return
        }
        if (newPin != confirmNewPin) {
            authError.value = "New PIN confirmation does not match"
            return
        }
        viewModelScope.launch {
            isBusy.value = true
            authError.value = null
            vaultRepository.recoverWithRecoveryKey(recoveryKey, newPin.toCharArray())
                .onSuccess { rotatedKey ->
                    setupRecoveryKey.value = rotatedKey
                }
                .onFailure {
                    authError.value = it.localizedMessage ?: "Invalid Recovery Key"
                }
            isBusy.value = false
        }
    }

    fun changePin(currentPin: String, newPin: String, confirmPin: String, onSuccess: () -> Unit) {
        if (newPin.length < 4) {
            statusMessage.value = "New PIN must be at least 4 characters"
            return
        }
        if (newPin != confirmPin) {
            statusMessage.value = "New PIN confirmation does not match"
            return
        }
        viewModelScope.launch {
            isBusy.value = true
            vaultRepository.changePin(currentPin.toCharArray(), newPin.toCharArray())
                .onSuccess {
                    statusMessage.value = "PIN / password updated successfully"
                    onSuccess()
                }
                .onFailure {
                    statusMessage.value = it.localizedMessage ?: "Failed to update PIN"
                }
            isBusy.value = false
        }
    }

    fun lockVault() {
        vaultRepository.lockVault()
    }

    fun importVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            vaultRepository.importVideos(uris).collect { stage ->
                importStage.value = stage
                if (stage is ImportStage.Completed) {
                    val urisToOfferDelete = stage.importedItems.mapNotNull { item ->
                        item.originalSourceUri?.let(Uri::parse)
                    }
                    if (urisToOfferDelete.isNotEmpty()) {
                        pendingSourceDeleteUris.value = urisToOfferDelete
                    }
                    if (stage.failedItems.isNotEmpty()) {
                        statusMessage.value = stage.failedItems.joinToString("\n") { "${it.first}: ${it.second}" }
                    }
                }
            }
        }
    }

    fun dismissImportStage() {
        importStage.value = null
    }

    fun dismissSourceDeleteOffer() {
        pendingSourceDeleteUris.value = emptyList()
    }

    fun confirmDeleteOriginals() {
        val uris = pendingSourceDeleteUris.value
        pendingSourceDeleteUris.value = emptyList()
        if (uris.isEmpty()) return

        viewModelScope.launch {
            when (val outcome = videoRepository.prepareSourceDelete(uris)) {
                is SourceDeleteOutcome.DeletedDirectly -> {
                    statusMessage.value = "Deleted ${outcome.count} original file(s)"
                    videoRepository.refreshMediaCatalog()
                }
                is SourceDeleteOutcome.NeedsSystemConfirmation -> {
                    pendingSystemDeleteSender.value = outcome.intentSender
                }
                is SourceDeleteOutcome.Failed -> {
                    statusMessage.value = outcome.message
                }
            }
        }
    }

    fun onSystemDeleteFinished(deleted: Boolean) {
        pendingSystemDeleteSender.value = null
        if (deleted) {
            viewModelScope.launch { videoRepository.refreshMediaCatalog() }
            statusMessage.value = "Original source file(s) deleted"
        } else {
            statusMessage.value = "Original file kept in device storage"
        }
    }

    fun moveOutToPublic(videoId: String, destinationTreeUri: Uri?, removeFromVaultAfter: Boolean) {
        viewModelScope.launch {
            isBusy.value = true
            vaultRepository.exportVideoToPublic(videoId, destinationTreeUri)
                .onSuccess {
                    if (removeFromVaultAfter) {
                        vaultRepository.deletePrivateVideo(videoId)
                        statusMessage.value = "Moved video out of Private Folder"
                    } else {
                        statusMessage.value = "Exported decrypted copy to device storage"
                    }
                    videoRepository.refreshMediaCatalog()
                }
                .onFailure {
                    statusMessage.value = it.localizedMessage ?: "Export failed"
                }
            isBusy.value = false
        }
    }

    fun deletePrivateVideo(videoId: String) {
        viewModelScope.launch {
            vaultRepository.deletePrivateVideo(videoId)
                .onSuccess { statusMessage.value = "Permanently deleted private video" }
                .onFailure { statusMessage.value = it.localizedMessage ?: "Delete failed" }
        }
    }

    fun togglePrivateFavorite(videoId: String) {
        viewModelScope.launch {
            vaultRepository.togglePrivateFavorite(videoId)
        }
    }

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setSortOption(option: SortOption) {
        sortOption.value = option
    }

    fun setAutoLockPolicy(policy: AutoLockPolicy) {
        viewModelScope.launch { settingsRepository.setAutoLockPolicy(policy) }
    }

    fun setLockOnExit(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setLockOnExitPrivateSection(enabled) }
    }

    fun clearAuthError() {
        authError.value = null
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }

    fun setPendingExternalImportUri(uri: Uri?) {
        if (uri != null) {
            pendingExternalImportUri.value = uri
        }
    }

    fun consumePendingExternalImportUri(): Uri? {
        val u = pendingExternalImportUri.value
        pendingExternalImportUri.value = null
        return u
    }
}
