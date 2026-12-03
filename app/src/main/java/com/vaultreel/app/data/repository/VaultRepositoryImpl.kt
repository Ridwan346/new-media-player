package com.vaultreel.app.data.repository

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.vaultreel.app.data.local.db.PrivateVideoDao
import com.vaultreel.app.data.local.db.PrivateVideoEntity
import com.vaultreel.app.data.local.preferences.PreferencesStorage
import com.vaultreel.app.data.security.AuthThrottlingPolicy
import com.vaultreel.app.data.security.ChunkedAesGcmCipher
import com.vaultreel.app.data.security.HardwareKeyProvider
import com.vaultreel.app.data.security.VaultCryptoEngine
import com.vaultreel.app.data.security.VaultSessionManager
import com.vaultreel.app.domain.model.VaultState
import com.vaultreel.app.domain.model.VideoItem
import com.vaultreel.app.domain.repository.ImportStage
import com.vaultreel.app.domain.repository.UnlockResult
import com.vaultreel.app.domain.repository.VaultRepository
import com.vaultreel.app.media.EncryptedMediaDataSource
import com.vaultreel.app.media.VaultRoutingDataSourceFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Arrays
import java.util.UUID
import javax.crypto.Cipher
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VaultRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: PreferencesStorage,
    private val hardwareKeyProvider: HardwareKeyProvider,
    private val cryptoEngine: VaultCryptoEngine,
    private val sessionManager: VaultSessionManager,
    private val privateVideoDao: PrivateVideoDao
) : VaultRepository {

    companion object {
        const val PRIVATE_FOLDER_ID = "__PRIVATE_VAULT__"
        const val PRIVATE_FOLDER_NAME = "Private Folder"
        private const val SAFETY_STORAGE_MARGIN_BYTES = 16L * 1024L * 1024L // 16 MiB
    }

    private val vaultRootDir: File by lazy {
        File(context.filesDir, "vault").apply {
            mkdirs()
            val nomedia = File(this, ".nomedia")
            if (!nomedia.exists()) {
                runCatching { nomedia.createNewFile() }
            }
        }
    }

    private val mediaDir: File by lazy { File(vaultRootDir, "media").apply { mkdirs() } }
    private val thumbsDir: File by lazy { File(vaultRootDir, "thumbs").apply { mkdirs() } }

    private val vaultMetaChanged = MutableStateFlow(0L)

    override fun currentVaultState(): VaultState = buildVaultState(sessionManager.isUnlocked.value)

    override fun observeVaultState(): Flow<VaultState> = combine(
        sessionManager.isUnlocked,
        vaultMetaChanged
    ) { unlocked, _ ->
        buildVaultState(unlocked)
    }

    private fun buildVaultState(unlocked: Boolean): VaultState {
        if (!preferences.isVaultInitialized()) {
            return VaultState.NotInitialized
        }
        val bioAvailable = hardwareKeyProvider.isBiometricStrongAvailable()
        val bioEnabled = preferences.isBiometricEnabled() && hardwareKeyProvider.hasBiometricKey() && bioAvailable
        if (unlocked) {
            return VaultState.Unlocked(
                biometricEnabled = bioEnabled,
                biometricAvailable = bioAvailable
            )
        }
        val (failed, untilWall) = preferences.loadThrottleState()
        val remaining = (untilWall - System.currentTimeMillis()).coerceAtLeast(0L)
        return VaultState.Locked(
            biometricEnabled = bioEnabled,
            biometricAvailable = bioAvailable,
            failedAttempts = failed,
            lockoutRemainingMs = remaining
        )
    }

    override fun observePrivateVideos(): Flow<List<VideoItem>> = combine(
        privateVideoDao.observeAll(),
        sessionManager.isUnlocked
    ) { entities, unlocked ->
        if (!unlocked) return@combine emptyList()
        val vmk = sessionManager.getVmkCopy() ?: return@combine emptyList()
        try {
            entities.mapNotNull { entity -> entityToVideoItem(entity, vmk) }
        } finally {
            Arrays.fill(vmk, 0)
        }
    }

    private fun entityToVideoItem(entity: PrivateVideoEntity, vmk: ByteArray): VideoItem? {
        return try {
            val metaBytes = cryptoEngine.decryptMetadata(entity.encryptedMetadata, vmk, entity.id)
            val meta = JSONObject(String(metaBytes, Charsets.UTF_8))
            VideoItem(
                id = entity.id,
                uri = VaultRoutingDataSourceFactory.buildVaultVideoUri(entity.id),
                displayName = meta.getString("displayName"),
                folderId = PRIVATE_FOLDER_ID,
                folderName = PRIVATE_FOLDER_NAME,
                durationMs = entity.durationMs,
                sizeBytes = entity.sizeBytes,
                dateAddedSeconds = entity.addedAtSeconds,
                dateModifiedSeconds = entity.addedAtSeconds,
                mimeType = meta.optString("mimeType", "video/mp4"),
                width = entity.width,
                height = entity.height,
                relativePath = "Encrypted Vault Storage",
                isPrivate = true,
                isFavorite = entity.isFavorite,
                lastPositionMs = entity.lastPositionMs,
                originalSourceUri = meta.optString("originalSourceUri").takeIf { it.isNotBlank() }
            )
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun initializeVault(
        pinOrPassword: CharArray,
        enableBiometric: Boolean
    ): Result<String> = withContext(Dispatchers.Default) {
        runCatching {
            require(pinOrPassword.size >= 4) { "PIN or password must be at least 4 characters" }
            vaultRootDir // Ensure directory and .nomedia exist

            val vmk = cryptoEngine.generateKey256()
            val recoveryKey = cryptoEngine.generateRecoveryKey()
            try {
                val pinEnvelope = cryptoEngine.createPinEnvelope(vmk, pinOrPassword)
                val recoveryEnvelope = cryptoEngine.createRecoveryEnvelope(vmk, recoveryKey)
                preferences.saveVaultEnvelopes(pinEnvelope, recoveryEnvelope)
                preferences.clearBiometricSlot()
                preferences.resetThrottleState()
                sessionManager.setUnlocked(vmk)
                vaultMetaChanged.value = System.currentTimeMillis()
                recoveryKey
            } finally {
                Arrays.fill(vmk, 0)
                Arrays.fill(pinOrPassword, '\u0000')
            }
        }
    }

    override suspend fun unlockWithPin(pinOrPassword: CharArray): UnlockResult =
        withContext(Dispatchers.Default) {
            try {
                val (failed, untilWall) = preferences.loadThrottleState()
                val now = System.currentTimeMillis()
                if (untilWall > now) {
                    vaultMetaChanged.value = now
                    return@withContext UnlockResult.LockedOut(untilWall - now)
                }

                val pinEnvelope = preferences.loadPinEnvelope()
                    ?: return@withContext UnlockResult.Error("Vault credentials missing")

                val vmk = cryptoEngine.unwrapVmkWithPin(pinEnvelope, pinOrPassword)
                if (vmk == null) {
                    val nextFailed = failed + 1
                    val lockoutDuration = AuthThrottlingPolicy.computeLockoutDurationMs(nextFailed)
                    val nextUntil = if (lockoutDuration > 0L) now + lockoutDuration else 0L
                    preferences.saveThrottleState(nextFailed, nextUntil)
                    vaultMetaChanged.value = now
                    return@withContext UnlockResult.WrongCredentials(nextFailed, lockoutDuration)
                }

                try {
                    preferences.resetThrottleState()
                    sessionManager.setUnlocked(vmk)
                    vaultMetaChanged.value = now
                    UnlockResult.Success
                } finally {
                    Arrays.fill(vmk, 0)
                }
            } finally {
                Arrays.fill(pinOrPassword, '\u0000')
            }
        }

    override fun createBiometricEncryptCipher(): Result<Cipher> = runCatching {
        hardwareKeyProvider.createBiometricEncryptCipher()
    }

    override fun createBiometricDecryptCipher(): Result<Cipher> = runCatching {
        val (_, iv) = preferences.loadBiometricSlot()
            ?: throw IllegalStateException("Biometric unlock is not configured")
        hardwareKeyProvider.createBiometricDecryptCipher(iv)
    }.onFailure {
        // If keystore invalidated the key (e.g., new fingerprint added), disable bio cleanly
        preferences.clearBiometricSlot()
        vaultMetaChanged.value = System.currentTimeMillis()
    }

    override suspend fun completeBiometricEnrollment(cipher: Cipher): Result<Unit> =
        withContext(Dispatchers.Default) {
            runCatching {
                val vmk = sessionManager.getVmkCopy()
                    ?: throw IllegalStateException("Vault must be unlocked to enable biometrics")
                try {
                    val (wrapped, iv) = cryptoEngine.wrapVmkWithBiometricCipher(vmk, cipher)
                    preferences.saveBiometricSlot(wrapped, iv)
                    vaultMetaChanged.value = System.currentTimeMillis()
                } finally {
                    Arrays.fill(vmk, 0)
                }
            }
        }

    override suspend fun unlockWithBiometricCipher(cipher: Cipher): UnlockResult =
        withContext(Dispatchers.Default) {
            val (_, untilWall) = preferences.loadThrottleState()
            val now = System.currentTimeMillis()
            if (untilWall > now) {
                return@withContext UnlockResult.LockedOut(untilWall - now)
            }

            val (bioWrappedVmk, _) = preferences.loadBiometricSlot()
                ?: return@withContext UnlockResult.Error("Biometric slot unavailable. Use PIN.")

            try {
                val vmk = cryptoEngine.unwrapVmkWithBiometricCipher(bioWrappedVmk, cipher)
                try {
                    preferences.resetThrottleState()
                    sessionManager.setUnlocked(vmk)
                    vaultMetaChanged.value = now
                    UnlockResult.Success
                } finally {
                    Arrays.fill(vmk, 0)
                }
            } catch (e: Exception) {
                UnlockResult.Error(e.localizedMessage ?: "Biometric decryption failed; please unlock with PIN")
            }
        }

    override suspend fun disableBiometric(): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            hardwareKeyProvider.deleteBiometricKey()
            preferences.clearBiometricSlot()
            vaultMetaChanged.value = System.currentTimeMillis()
        }
    }

    override suspend fun recoverWithRecoveryKey(
        recoveryKey: String,
        newPin: CharArray
    ): Result<String> = withContext(Dispatchers.Default) {
        runCatching {
            require(newPin.size >= 4) { "New PIN or password must be at least 4 characters" }
            val recEnvelope = preferences.loadRecoveryEnvelope()
                ?: throw IllegalStateException("Recovery metadata not found")

            val vmk = cryptoEngine.unwrapVmkWithRecoveryKey(recEnvelope, recoveryKey)
                ?: throw SecurityException("Invalid Recovery Key")

            try {
                val newPinEnvelope = cryptoEngine.createPinEnvelope(vmk, newPin)
                val newRecoveryKey = cryptoEngine.generateRecoveryKey()
                val newRecEnvelope = cryptoEngine.createRecoveryEnvelope(vmk, newRecoveryKey)
                preferences.updatePinEnvelope(newPinEnvelope)
                preferences.updateRecoveryEnvelope(newRecEnvelope)
                preferences.resetThrottleState()
                sessionManager.setUnlocked(vmk)
                vaultMetaChanged.value = System.currentTimeMillis()
                newRecoveryKey
            } finally {
                Arrays.fill(vmk, 0)
                Arrays.fill(newPin, '\u0000')
            }
        }
    }

    override suspend fun changePin(
        currentPin: CharArray,
        newPin: CharArray
    ): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            require(newPin.size >= 4) { "New PIN or password must be at least 4 characters" }
            val pinEnvelope = preferences.loadPinEnvelope()
                ?: throw IllegalStateException("Vault not initialized")
            val vmk = cryptoEngine.unwrapVmkWithPin(pinEnvelope, currentPin)
                ?: throw SecurityException("Current PIN/password is incorrect")
            try {
                val nextEnvelope = cryptoEngine.createPinEnvelope(vmk, newPin)
                preferences.updatePinEnvelope(nextEnvelope)
                sessionManager.setUnlocked(vmk)
            } finally {
                Arrays.fill(vmk, 0)
                Arrays.fill(currentPin, '\u0000')
                Arrays.fill(newPin, '\u0000')
            }
        }
    }

    override fun lockVault() {
        sessionManager.lock()
        vaultMetaChanged.value = System.currentTimeMillis()
    }

    override fun importVideos(sourceUris: List<Uri>): Flow<ImportStage> = channelFlow {
        val vmk = sessionManager.getVmkCopy()
            ?: throw IllegalStateException("Vault is locked")

        val imported = mutableListOf<VideoItem>()
        val failed = mutableListOf<Pair<String, String>>()

        try {
            sourceUris.forEachIndexed { idx, uri ->
                val displayName = resolveDisplayName(uri) ?: "private_video_${idx + 1}.mp4"
                val mimeType = context.contentResolver.getType(uri) ?: "video/mp4"
                val sourceSize = resolveFileSize(uri)

                val videoId = UUID.randomUUID().toString()
                val dek = cryptoEngine.generateKey256()
                val tempMediaFile = File(mediaDir, "$videoId.vrenc.tmp")
                val finalMediaFile = File(mediaDir, "$videoId.vrenc")
                val thumbFile = File(thumbsDir, "$videoId.vrthumb")

                try {
                    // Check available internal storage before writing
                    val stat = StatFs(vaultRootDir.absolutePath)
                    val requiredBytes = (if (sourceSize > 0) sourceSize else 10L * 1024L * 1024L) + SAFETY_STORAGE_MARGIN_BYTES
                    if (stat.availableBytes < requiredBytes) {
                        throw IOException("Insufficient internal storage space to encrypt $displayName")
                    }

                    // Steps 1-3: Stream source video into private internal storage encrypted with AES-256-GCM
                    var lastSentProgress = -1f
                    send(ImportStage.CopyingAndEncrypting(idx + 1, sourceUris.size, displayName, 0f))

                    val inputStream = context.contentResolver.openInputStream(uri)
                        ?: throw IOException("Unable to open source video")

                    inputStream.use { stream ->
                        ChunkedAesGcmCipher.encryptStream(
                            input = stream,
                            outputFile = tempMediaFile,
                            dek = dek,
                            totalBytesHint = sourceSize
                        ) { p ->
                            if (p - lastSentProgress >= 0.05f || p >= 1f) {
                                lastSentProgress = p
                                trySend(ImportStage.CopyingAndEncrypting(idx + 1, sourceUris.size, displayName, p))
                            }
                        }
                    }

                    if (!tempMediaFile.renameTo(finalMediaFile)) {
                        throw IOException("Failed to finalize encrypted file")
                    }

                    // Step 4: Verify encrypted file exists and EVERY chunk's GCM authentication tag passes
                    send(ImportStage.VerifyingEncryptedFile(idx + 1, sourceUris.size, displayName))
                    val verifiedHeader = ChunkedAesGcmCipher.verifyEncryptedFile(finalMediaFile, dek)

                    // Step 5: Verify the encrypted file can be decrypted and decoded for playback
                    send(ImportStage.VerifyingDecryptionAndPlayback(idx + 1, sourceUris.size, displayName))
                    val verificationMeta = verifyDecryptableAndCreateThumb(
                        encryptedFile = finalMediaFile,
                        dek = dek,
                        videoId = videoId,
                        thumbFile = thumbFile
                    )

                    // Persist encrypted metadata & wrapped DEK in Room
                    val wrappedDek = cryptoEngine.wrapDek(dek, vmk, videoId)
                    val metaJson = JSONObject().apply {
                        put("displayName", displayName)
                        put("mimeType", mimeType)
                        put("originalSourceUri", uri.toString())
                    }.toString().toByteArray(Charsets.UTF_8)
                    val encryptedMetadata = cryptoEngine.encryptMetadata(metaJson, vmk, videoId)
                    val nowSec = System.currentTimeMillis() / 1000L

                    val entity = PrivateVideoEntity(
                        id = videoId,
                        encryptedMetadata = encryptedMetadata,
                        wrappedDek = wrappedDek,
                        encryptedFileName = finalMediaFile.name,
                        durationMs = verificationMeta.durationMs,
                        sizeBytes = verifiedHeader.plaintextLength,
                        width = verificationMeta.width,
                        height = verificationMeta.height,
                        addedAtSeconds = nowSec,
                        lastPositionMs = 0L,
                        isFavorite = false
                    )
                    privateVideoDao.upsert(entity)

                    entityToVideoItem(entity, vmk)?.let { imported.add(it) }
                } catch (e: Exception) {
                    tempMediaFile.delete()
                    finalMediaFile.delete()
                    thumbFile.delete()
                    failed.add(displayName to (e.localizedMessage ?: "Import verification failed"))
                } finally {
                    Arrays.fill(dek, 0)
                }
            }

            send(ImportStage.Completed(imported, failed))
        } finally {
            Arrays.fill(vmk, 0)
        }
    }.flowOn(Dispatchers.IO)

    private data class VerifiedVideoMeta(
        val durationMs: Long,
        val width: Int,
        val height: Int
    )

    private fun verifyDecryptableAndCreateThumb(
        encryptedFile: File,
        dek: ByteArray,
        videoId: String,
        thumbFile: File
    ): VerifiedVideoMeta {
        val retriever = MediaMetadataRetriever()
        val dataSource = EncryptedMediaDataSource(encryptedFile, dek)
        try {
            retriever.setDataSource(dataSource)
            val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0

            val frameTimeUs = if (durationMs > 1000L) 500_000L else 0L
            val frame = retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)

            if (hasVideo != "yes" && frame == null && width <= 0) {
                throw IOException("File could not be decoded as a valid playable video")
            }

            if (frame != null) {
                val scaled = scaleBitmapForThumbnail(frame)
                val jpegBytes = ByteArrayOutputStream().use { baos ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
                    baos.toByteArray()
                }
                if (scaled !== frame) scaled.recycle()
                frame.recycle()

                val encryptedThumb = ChunkedAesGcmCipher.encryptBytes(
                    plaintext = jpegBytes,
                    key = dek,
                    aad = ("THUMB:$videoId").toByteArray(Charsets.UTF_8)
                )
                thumbFile.writeBytes(encryptedThumb)
                Arrays.fill(jpegBytes, 0)
            }

            return VerifiedVideoMeta(durationMs, width, height)
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
            dataSource.close()
        }
    }

    private fun scaleBitmapForThumbnail(src: Bitmap): Bitmap {
        val maxDim = 480
        val w = src.width
        val h = src.height
        if (w <= maxDim && h <= maxDim) return src
        val ratio = minOf(maxDim.toFloat() / w.toFloat(), maxDim.toFloat() / h.toFloat())
        return Bitmap.createScaledBitmap(
            src,
            (w * ratio).toInt().coerceAtLeast(1),
            (h * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    override suspend fun exportVideoToPublic(
        videoId: String,
        destinationTreeUri: Uri?
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val vmk = sessionManager.getVmkCopy()
                ?: throw IllegalStateException("Vault must be unlocked to export videos")
            val entity = privateVideoDao.getById(videoId)
                ?: throw IllegalArgumentException("Private video not found")
            val encFile = File(mediaDir, entity.encryptedFileName)
            if (!encFile.exists()) throw IOException("Encrypted file missing")

            val item = entityToVideoItem(entity, vmk)
                ?: throw IllegalStateException("Failed to decrypt video metadata")
            val dek = cryptoEngine.unwrapDek(entity.wrappedDek, vmk, entity.id)

            try {
                val outUri = if (destinationTreeUri != null) {
                    val tree = DocumentFile.fromTreeUri(context, destinationTreeUri)
                        ?: throw IOException("Invalid destination folder")
                    val created = tree.createFile(item.mimeType, item.displayName)
                        ?: throw IOException("Cannot create destination file")
                    context.contentResolver.openOutputStream(created.uri)?.use { out ->
                        decryptFileToStream(encFile, dek, out)
                    } ?: throw IOException("Unable to open destination stream")
                    created.uri
                } else {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, item.displayName)
                        put(MediaStore.Video.Media.MIME_TYPE, item.mimeType)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/VaultReel")
                            put(MediaStore.Video.Media.IS_PENDING, 1)
                        }
                    }
                    val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else {
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    }
                    val inserted = context.contentResolver.insert(collection, values)
                        ?: throw IOException("Failed to create MediaStore output video")
                    try {
                        context.contentResolver.openOutputStream(inserted)?.use { out ->
                            decryptFileToStream(encFile, dek, out)
                        } ?: throw IOException("Unable to write exported video")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            values.clear()
                            values.put(MediaStore.Video.Media.IS_PENDING, 0)
                            context.contentResolver.update(inserted, values, null, null)
                        }
                        inserted
                    } catch (e: Exception) {
                        context.contentResolver.delete(inserted, null, null)
                        throw e
                    }
                }
                outUri
            } finally {
                Arrays.fill(dek, 0)
                Arrays.fill(vmk, 0)
            }
        }
    }

    private fun decryptFileToStream(
        encryptedFile: File,
        dek: ByteArray,
        output: java.io.OutputStream
    ) {
        RandomAccessFile(encryptedFile, "r").use { raf ->
            val header = ChunkedAesGcmCipher.readHeader(raf)
            for (chunkIndex in 0 until header.chunkCount) {
                val plain = ChunkedAesGcmCipher.readChunkPlaintext(raf, header, dek, chunkIndex)
                output.write(plain)
                Arrays.fill(plain, 0)
            }
            output.flush()
        }
    }

    override suspend fun deletePrivateVideo(videoId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!sessionManager.isUnlocked.value) {
                    throw IllegalStateException("Vault is locked")
                }
                val entity = privateVideoDao.getById(videoId) ?: return@runCatching
                File(mediaDir, entity.encryptedFileName).delete()
                File(thumbsDir, "$videoId.vrthumb").delete()
                privateVideoDao.deleteById(videoId)
            }
        }

    override suspend fun savePrivatePosition(videoId: String, positionMs: Long) {
        if (!sessionManager.isUnlocked.value) return
        privateVideoDao.updatePosition(videoId, positionMs)
    }

    override suspend fun togglePrivateFavorite(videoId: String) {
        if (!sessionManager.isUnlocked.value) return
        val existing = privateVideoDao.getById(videoId) ?: return
        privateVideoDao.updateFavorite(videoId, !existing.isFavorite)
    }

    override suspend fun getDecryptedFileKey(videoId: String): ByteArray? =
        withContext(Dispatchers.IO) {
            val vmk = sessionManager.getVmkCopy() ?: return@withContext null
            try {
                val entity = privateVideoDao.getById(videoId) ?: return@withContext null
                cryptoEngine.unwrapDek(entity.wrappedDek, vmk, videoId)
            } catch (_: Exception) {
                null
            } finally {
                Arrays.fill(vmk, 0)
            }
        }

    override suspend fun getEncryptedMediaFile(videoId: String): File? {
        val entity = privateVideoDao.getById(videoId) ?: return null
        val file = File(mediaDir, entity.encryptedFileName)
        return file.takeIf { it.exists() }
    }

    override suspend fun getDecryptedThumbnailBytes(videoId: String): ByteArray? =
        withContext(Dispatchers.IO) {
            val thumbFile = File(thumbsDir, "$videoId.vrthumb")
            if (!thumbFile.exists()) return@withContext null
            val dek = getDecryptedFileKey(videoId) ?: return@withContext null
            try {
                ChunkedAesGcmCipher.decryptBytes(
                    blob = thumbFile.readBytes(),
                    key = dek,
                    aad = ("THUMB:$videoId").toByteArray(Charsets.UTF_8)
                )
            } catch (_: Exception) {
                null
            } finally {
                Arrays.fill(dek, 0)
            }
        }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveFileSize(uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getLong(0) else -1L
                } ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }
}
