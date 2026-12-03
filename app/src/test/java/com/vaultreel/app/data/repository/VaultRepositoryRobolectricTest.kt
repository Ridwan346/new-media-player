package com.vaultreel.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.vaultreel.app.data.local.db.VaultReelDatabase
import com.vaultreel.app.data.local.preferences.PreferencesStorage
import com.vaultreel.app.data.security.FakeHardwareKeyProvider
import com.vaultreel.app.data.security.VaultCryptoEngine
import com.vaultreel.app.data.security.VaultSessionManager
import com.vaultreel.app.domain.model.VaultState
import com.vaultreel.app.domain.repository.UnlockResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class VaultRepositoryRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: VaultReelDatabase
    private lateinit var hardwareKeyProvider: FakeHardwareKeyProvider
    private lateinit var preferences: PreferencesStorage
    private lateinit var cryptoEngine: VaultCryptoEngine

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, VaultReelDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        hardwareKeyProvider = FakeHardwareKeyProvider()
        preferences = PreferencesStorage(context, hardwareKeyProvider)
        cryptoEngine = VaultCryptoEngine(hardwareKeyProvider)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun createRepo(sessionManager: VaultSessionManager = VaultSessionManager()): Pair<VaultRepositoryImpl, VaultSessionManager> {
        val repo = VaultRepositoryImpl(
            context = context,
            preferences = preferences,
            hardwareKeyProvider = hardwareKeyProvider,
            cryptoEngine = cryptoEngine,
            sessionManager = sessionManager,
            privateVideoDao = db.privateVideoDao()
        )
        return repo to sessionManager
    }

    @Test
    fun vaultLifecycle_survivesSimulatedAppRestartAndThrottlesWrongPins() = runTest {
        val (repo1, session1) = createRepo()
        assertTrue(repo1.observeVaultState().first() is VaultState.NotInitialized)

        val recoveryKey = repo1.initializeVault("135790".toCharArray(), enableBiometric = false).getOrThrow()
        assertTrue(repo1.observeVaultState().first() is VaultState.Unlocked)
        assertTrue(File(context.filesDir, "vault/.nomedia").exists())

        // Lock and simulate app restart with a brand new VaultSessionManager + Repository instance
        session1.lock()
        assertFalse(session1.isUnlocked.value)

        val (repo2, session2) = createRepo(VaultSessionManager())
        assertTrue(repo2.observeVaultState().first() is VaultState.Locked)

        // Wrong PINs 1..3 fail immediately; 4th triggers 30s lockout
        assertTrue(repo2.unlockWithPin("000000".toCharArray()) is UnlockResult.WrongCredentials)
        assertTrue(repo2.unlockWithPin("111111".toCharArray()) is UnlockResult.WrongCredentials)
        assertTrue(repo2.unlockWithPin("222222".toCharArray()) is UnlockResult.WrongCredentials)
        val fourth = repo2.unlockWithPin("333333".toCharArray()) as UnlockResult.WrongCredentials
        assertEquals(30_000L, fourth.lockoutMs)

        // Even correct PIN is blocked during cooldown
        assertTrue(repo2.unlockWithPin("135790".toCharArray()) is UnlockResult.LockedOut)

        // Recovery key recovers vault and rotates PIN
        val rotatedKey = repo2.recoverWithRecoveryKey(recoveryKey, "246810".toCharArray()).getOrThrow()
        assertTrue(rotatedKey != recoveryKey)
        assertTrue(session2.isUnlocked.value)

        session2.lock()
        val ok = repo2.unlockWithPin("246810".toCharArray())
        assertTrue(ok is UnlockResult.Success)
    }
}
