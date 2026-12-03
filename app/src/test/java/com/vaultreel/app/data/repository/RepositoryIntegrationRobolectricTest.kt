package com.vaultreel.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.vaultreel.app.data.local.db.PrivateVideoEntity
import com.vaultreel.app.data.local.db.VaultReelDatabase
import com.vaultreel.app.data.local.preferences.PreferencesStorage
import com.vaultreel.app.data.local.scanner.DeviceVideoScanner
import com.vaultreel.app.data.security.FakeHardwareKeyProvider
import com.vaultreel.app.data.security.VaultCryptoEngine
import com.vaultreel.app.data.security.VaultSessionManager
import com.vaultreel.app.domain.model.SortOption
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RepositoryIntegrationRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: VaultReelDatabase
    private lateinit var fakeHw: FakeHardwareKeyProvider
    private lateinit var prefs: PreferencesStorage
    private lateinit var crypto: VaultCryptoEngine

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, VaultReelDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fakeHw = FakeHardwareKeyProvider()
        prefs = PreferencesStorage(context, fakeHw)
        crypto = VaultCryptoEngine(fakeHw)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun privateVideoMetadata_isEncryptedInDatabaseAndHiddenWhenLocked() = runTest {
        val session = VaultSessionManager()
        val vaultRepo = VaultRepositoryImpl(
            context = context,
            preferences = prefs,
            hardwareKeyProvider = fakeHw,
            cryptoEngine = crypto,
            sessionManager = session,
            privateVideoDao = db.privateVideoDao()
        )
        vaultRepo.initializeVault("123456".toCharArray(), false).getOrThrow()

        val vmk = session.getVmkCopy()!!
        val dek = crypto.generateKey256()
        val secretName = "ultra_secret_private_clip.mp4"
        val metaBytes = JSONObject().apply {
            put("displayName", secretName)
            put("mimeType", "video/mp4")
        }.toString().toByteArray(Charsets.UTF_8)

        val entity = PrivateVideoEntity(
            id = "vid-secret-1",
            encryptedMetadata = crypto.encryptMetadata(metaBytes, vmk, "vid-secret-1"),
            wrappedDek = crypto.wrapDek(dek, vmk, "vid-secret-1"),
            encryptedFileName = "vid-secret-1.vrenc",
            durationMs = 12_000L,
            sizeBytes = 50_000L,
            width = 1080,
            height = 1920,
            addedAtSeconds = 1_700_000_000L
        )
        db.privateVideoDao().upsert(entity)

        // Verify stored encryptedMetadata bytes do NOT expose plaintext filename
        val stored = db.privateVideoDao().getById("vid-secret-1")!!
        assertFalse(String(stored.encryptedMetadata, Charsets.UTF_8).contains(secretName))

        // While unlocked, repository exposes the decrypted item
        val unlockedList = vaultRepo.observePrivateVideos().first()
        assertEquals(1, unlockedList.size)
        assertEquals(secretName, unlockedList.first().displayName)

        // Once locked, repository emits empty list and never leaks private names
        vaultRepo.lockVault()
        val lockedList = vaultRepo.observePrivateVideos().first()
        assertTrue(lockedList.isEmpty())

        // Normal video repository never includes private vault items
        val normalRepo = NormalVideoRepositoryImpl(
            context = context,
            scanner = DeviceVideoScanner(context),
            videoStateDao = db.videoStateDao(),
            folderStateDao = db.folderStateDao(),
            safFolderDao = db.safFolderDao()
        )
        val normalVideos = normalRepo.observeAllNormalVideos().first()
        assertTrue(normalVideos.none { it.isPrivate || it.id == "vid-secret-1" })
    }

    @Test
    fun playlistAndSettingsPersistence_workCorrectly() = runTest {
        val normalRepo = NormalVideoRepositoryImpl(
            context = context,
            scanner = DeviceVideoScanner(context),
            videoStateDao = db.videoStateDao(),
            folderStateDao = db.folderStateDao(),
            safFolderDao = db.safFolderDao()
        )
        val playlistRepo = PlaylistRepositoryImpl(db.playlistDao(), normalRepo)
        val settingsRepo = SettingsRepositoryImpl(prefs)

        val plId = playlistRepo.createPlaylist("Travel Reels").getOrThrow()
        playlistRepo.renamePlaylist(plId, "Favorites Trip")
        val playlists = playlistRepo.observePlaylists().first()
        assertEquals(1, playlists.size)
        assertEquals("Favorites Trip", playlists.first().name)

        playlistRepo.deletePlaylist(plId)
        assertTrue(playlistRepo.observePlaylists().first().isEmpty())

        settingsRepo.setDarkMode(false)
        settingsRepo.setRememberPlaybackPosition(false)
        settingsRepo.setDefaultSortOption(SortOption.SIZE_DESC)
        val updated = settingsRepo.observeSettings().first()
        assertFalse(updated.darkMode)
        assertFalse(updated.rememberPlaybackPosition)
        assertEquals(SortOption.SIZE_DESC, updated.defaultSortOption)
    }
}
