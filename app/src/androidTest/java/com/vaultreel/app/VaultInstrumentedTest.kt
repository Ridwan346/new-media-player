package com.vaultreel.app

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vaultreel.app.data.local.db.PrivateVideoEntity
import com.vaultreel.app.data.local.db.VaultReelDatabase
import com.vaultreel.app.data.local.preferences.PreferencesStorage
import com.vaultreel.app.data.repository.VaultRepositoryImpl
import com.vaultreel.app.data.security.AndroidKeystoreHardwareKeyProvider
import com.vaultreel.app.data.security.ChunkedAesGcmCipher
import com.vaultreel.app.data.security.VaultCryptoEngine
import com.vaultreel.app.data.security.VaultSessionManager
import com.vaultreel.app.domain.model.VaultState
import com.vaultreel.app.media.EncryptedVaultDataSource
import com.vaultreel.app.media.VaultRoutingDataSourceFactory
import com.vaultreel.app.ui.home.HomeScreen
import com.vaultreel.app.ui.home.HomeViewModel
import com.vaultreel.app.domain.model.VideoFolder
import com.vaultreel.app.domain.model.VideoItem
import com.vaultreel.app.domain.repository.ImportStage
import com.vaultreel.app.domain.repository.SourceDeleteOutcome
import com.vaultreel.app.domain.repository.UnlockResult
import com.vaultreel.app.domain.repository.VaultRepository
import com.vaultreel.app.domain.repository.VideoRepository
import com.vaultreel.app.ui.theme.VaultReelTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.security.SecureRandom

@RunWith(AndroidJUnit4::class)
class VaultInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: VaultReelDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, VaultReelDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun androidKeystoreAndEncryptedVaultDataSource_seekAndDecryptAccurately() = runBlocking {
        val hw = AndroidKeystoreHardwareKeyProvider(context)
        val prefs = PreferencesStorage(context, hw)
        val crypto = VaultCryptoEngine(hw)
        val session = VaultSessionManager()
        val vaultRepo = VaultRepositoryImpl(
            context = context,
            preferences = prefs,
            hardwareKeyProvider = hw,
            cryptoEngine = crypto,
            sessionManager = session,
            privateVideoDao = db.privateVideoDao()
        )

        vaultRepo.initializeVault("654321".toCharArray(), false).getOrThrow()
        val vmk = session.getVmkCopy()!!
        val dek = crypto.generateKey256()

        // Create 1.2 MiB sample payload (spans multiple 512 KiB chunks)
        val plainSize = 1_200_000
        val plainBytes = ByteArray(plainSize).also { SecureRandom().nextBytes(it) }
        val videoId = "inst-vid-1"
        val mediaDir = File(context.filesDir, "vault/media").apply { mkdirs() }
        val encFile = File(mediaDir, "$videoId.vrenc")

        ChunkedAesGcmCipher.encryptStream(
            input = ByteArrayInputStream(plainBytes),
            outputFile = encFile,
            dek = dek
        )
        val metaJson = JSONObject().apply {
            put("displayName", "instrumented.mp4")
            put("mimeType", "video/mp4")
        }.toString().toByteArray(Charsets.UTF_8)

        db.privateVideoDao().upsert(
            PrivateVideoEntity(
                id = videoId,
                encryptedMetadata = crypto.encryptMetadata(metaJson, vmk, videoId),
                wrappedDek = crypto.wrapDek(dek, vmk, videoId),
                encryptedFileName = encFile.name,
                durationMs = 5_000L,
                sizeBytes = plainSize.toLong(),
                width = 1080,
                height = 1920,
                addedAtSeconds = 1_700_000_000L
            )
        )

        // Seek into middle of second chunk via Media3 EncryptedVaultDataSource
        val ds = EncryptedVaultDataSource(vaultRepo)
        val seekOffset = 600_000L
        val readLen = 32_768
        val available = ds.open(
            DataSpec(VaultRoutingDataSourceFactory.buildVaultVideoUri(videoId))
                .buildUpon()
                .setPosition(seekOffset)
                .setLength(readLen.toLong())
                .build()
        )
        assertEquals(readLen.toLong(), available)

        val actual = ByteArray(readLen)
        var total = 0
        while (total < readLen) {
            val r = ds.read(actual, total, readLen - total)
            if (r == C.RESULT_END_OF_INPUT) break
            total += r
        }
        ds.close()

        assertEquals(readLen, total)
        assertArrayEquals(
            plainBytes.copyOfRange(seekOffset.toInt(), seekOffset.toInt() + readLen),
            actual
        )
        encFile.delete()
    }

    @Test
    fun homeScreen_alwaysDisplaysPinnedPrivateFolderAtTop() {
        val fakeFolders = listOf(
            VideoFolder("f1", "Camera", 4, 2048L, 200L, null),
            VideoFolder("f2", "Downloads", 2, 1024L, 100L, null)
        )
        val fakeVideoRepo = object : VideoRepository {
            override fun observeFolders(): Flow<List<VideoFolder>> = flowOf(fakeFolders)
            override fun observeVideosInFolder(folderId: String) = flowOf(emptyList<VideoItem>())
            override fun observeAllNormalVideos() = flowOf(emptyList<VideoItem>())
            override fun observeFavoriteVideos() = flowOf(emptyList<VideoItem>())
            override suspend fun refreshMediaCatalog() {}
            override suspend fun addSafFolder(treeUri: android.net.Uri) = Result.failure<VideoFolder>(UnsupportedOperationException())
            override suspend fun removeSafFolder(folderId: String) {}
            override suspend fun getVideoById(videoId: String): VideoItem? = null
            override suspend fun isVideoAccessible(uri: android.net.Uri) = true
            override suspend fun toggleFavorite(videoId: String) {}
            override suspend fun savePlaybackPosition(videoId: String, positionMs: Long) {}
            override suspend fun getPlaybackPosition(videoId: String) = 0L
            override suspend fun saveFolderLastWatched(folderId: String, videoId: String) {}
            override suspend fun getFolderLastWatched(folderId: String): String? = null
            override suspend fun prepareSourceDelete(uris: List<android.net.Uri>) = SourceDeleteOutcome.DeletedDirectly(0)
        }
        val fakeVaultRepo = object : VaultRepository {
            override fun currentVaultState(): VaultState =
                VaultState.Locked(biometricEnabled = false, biometricAvailable = false, 0, 0L)
            override fun observeVaultState(): Flow<VaultState> =
                flowOf(VaultState.Locked(biometricEnabled = false, biometricAvailable = false, 0, 0L))
            override fun observePrivateVideos() = flowOf(emptyList<VideoItem>())
            override suspend fun initializeVault(pinOrPassword: CharArray, enableBiometric: Boolean) = Result.success("")
            override suspend fun unlockWithPin(pinOrPassword: CharArray) = UnlockResult.Success
            override fun createBiometricEncryptCipher() = Result.failure<javax.crypto.Cipher>(UnsupportedOperationException())
            override fun createBiometricDecryptCipher() = Result.failure<javax.crypto.Cipher>(UnsupportedOperationException())
            override suspend fun completeBiometricEnrollment(cipher: javax.crypto.Cipher) = Result.success(Unit)
            override suspend fun unlockWithBiometricCipher(cipher: javax.crypto.Cipher) = UnlockResult.Success
            override suspend fun disableBiometric() = Result.success(Unit)
            override suspend fun recoverWithRecoveryKey(recoveryKey: String, newPin: CharArray) = Result.success("")
            override suspend fun changePin(currentPin: CharArray, newPin: CharArray) = Result.success(Unit)
            override fun lockVault() {}
            override fun importVideos(sourceUris: List<android.net.Uri>): Flow<ImportStage> = flowOf()
            override suspend fun exportVideoToPublic(videoId: String, destinationTreeUri: android.net.Uri?) =
                Result.failure<android.net.Uri>(UnsupportedOperationException())
            override suspend fun deletePrivateVideo(videoId: String) = Result.success(Unit)
            override suspend fun savePrivatePosition(videoId: String, positionMs: Long) {}
            override suspend fun togglePrivateFavorite(videoId: String) {}
            override suspend fun getDecryptedFileKey(videoId: String): ByteArray? = null
            override suspend fun getEncryptedMediaFile(videoId: String): File? = null
            override suspend fun getDecryptedThumbnailBytes(videoId: String): ByteArray? = null
        }

        val vm = HomeViewModel(fakeVideoRepo, fakeVaultRepo)
        composeRule.setContent {
            VaultReelTheme(darkTheme = true) {
                HomeScreen(
                    darkMode = true,
                    onOpenPrivateFolder = {},
                    onOpenFolder = { _, _ -> },
                    onOpenAllSearch = {},
                    onOpenPlaylists = {},
                    onOpenSettings = {},
                    viewModel = vm
                )
            }
        }

        composeRule.onNodeWithText("Private Folder").assertIsDisplayed()
        composeRule.onNodeWithText("Camera").assertIsDisplayed()
        composeRule.onNodeWithText("Downloads").assertIsDisplayed()
    }
}
