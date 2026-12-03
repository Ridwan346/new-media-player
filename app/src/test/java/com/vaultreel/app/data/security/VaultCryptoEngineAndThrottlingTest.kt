package com.vaultreel.app.data.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.Cipher

class FakeHardwareKeyProvider : HardwareKeyProvider {
    private val hwKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
    var bioAvailable: Boolean = false
    var bioKeyCreated: Boolean = false

    override fun wrapWithHardwareKey(plaintext: ByteArray): ByteArray =
        ChunkedAesGcmCipher.encryptBytes(plaintext, hwKey)

    override fun unwrapWithHardwareKey(wrapped: ByteArray): ByteArray =
        ChunkedAesGcmCipher.decryptBytes(wrapped, hwKey)

    override fun isBiometricStrongAvailable(): Boolean = bioAvailable
    override fun hasBiometricKey(): Boolean = bioKeyCreated
    override fun createBiometricEncryptCipher(): Cipher = throw UnsupportedOperationException()
    override fun createBiometricDecryptCipher(iv: ByteArray): Cipher = throw UnsupportedOperationException()
    override fun deleteBiometricKey() { bioKeyCreated = false }
}

class VaultCryptoEngineAndThrottlingTest {

    private val engine = VaultCryptoEngine(FakeHardwareKeyProvider())

    @Test
    fun pinEnvelope_roundTripAndRejectsWrongPin() {
        val vmk = engine.generateKey256()
        val envelope = engine.createPinEnvelope(vmk, "258096".toCharArray(), iterations = 10_000)

        val unwrapped = engine.unwrapVmkWithPin(envelope, "258096".toCharArray())
        assertNotNull(unwrapped)
        assertArrayEquals(vmk, unwrapped)

        val wrong = engine.unwrapVmkWithPin(envelope, "258095".toCharArray())
        assertNull(wrong)
    }

    @Test
    fun recoveryKey_unwrapsVmkIgnoringDashesAndCase_andRejectsInvalid() {
        val vmk = engine.generateKey256()
        val recoveryKey = engine.generateRecoveryKey()
        assertEquals(39, recoveryKey.length) // 32 chars + 7 dashes

        val recEnvelope = engine.createRecoveryEnvelope(vmk, recoveryKey, iterations = 10_000)
        val lowercaseNoDashes = recoveryKey.replace("-", "").lowercase()

        val recovered = engine.unwrapVmkWithRecoveryKey(recEnvelope, lowercaseNoDashes)
        assertNotNull(recovered)
        assertArrayEquals(vmk, recovered)

        val badAttempt = engine.unwrapVmkWithRecoveryKey(recEnvelope, "AAAA-BBBB-CCCC-DDDD-EEEE-FFFF-2222-3333")
        assertNull(badAttempt)
    }

    @Test
    fun dekWrapping_remainsValidAfterPinChange() {
        val vmk = engine.generateKey256()
        val dek = engine.generateKey256()
        val wrappedDek = engine.wrapDek(dek, vmk, "vid-123")

        val oldPinEnv = engine.createPinEnvelope(vmk, "1111".toCharArray(), iterations = 10_000)
        val recoveredVmk = engine.unwrapVmkWithPin(oldPinEnv, "1111".toCharArray())!!
        val newPinEnv = engine.createPinEnvelope(recoveredVmk, "9999".toCharArray(), iterations = 10_000)

        val vmkAfterChange = engine.unwrapVmkWithPin(newPinEnv, "9999".toCharArray())!!
        val unwrappedDek = engine.unwrapDek(wrappedDek, vmkAfterChange, "vid-123")
        assertArrayEquals(dek, unwrappedDek)
    }

    @Test
    fun throttlingPolicy_escalatesAfterFreeAttempts() {
        assertEquals(0L, AuthThrottlingPolicy.computeLockoutDurationMs(1))
        assertEquals(0L, AuthThrottlingPolicy.computeLockoutDurationMs(3))
        assertEquals(30_000L, AuthThrottlingPolicy.computeLockoutDurationMs(4))
        assertEquals(60_000L, AuthThrottlingPolicy.computeLockoutDurationMs(5))
        assertEquals(300_000L, AuthThrottlingPolicy.computeLockoutDurationMs(6))
        assertEquals(900_000L, AuthThrottlingPolicy.computeLockoutDurationMs(7))
    }

    @Test
    fun sessionManager_clearsKeyOnLockAndAppliesBackgroundPolicy() {
        val session = VaultSessionManager()
        val vmk = engine.generateKey256()

        session.setUnlocked(vmk)
        assertTrue(session.isUnlocked.value)
        assertNotNull(session.getVmkCopy())

        // Delayed policy keeps unlocked if returning within timeout
        session.onAppBackgrounded(nowElapsedMs = 1_000L, policyTimeoutMs = 30_000L)
        session.onAppForegrounded(nowElapsedMs = 10_000L, policyTimeoutMs = 30_000L)
        assertTrue(session.isUnlocked.value)

        // Returning after timeout locks immediately
        session.onAppBackgrounded(nowElapsedMs = 20_000L, policyTimeoutMs = 30_000L)
        session.onAppForegrounded(nowElapsedMs = 55_000L, policyTimeoutMs = 30_000L)
        assertFalse(session.isUnlocked.value)
        assertNull(session.getVmkCopy())

        // Immediate policy locks at background time
        session.setUnlocked(vmk)
        session.onAppBackgrounded(nowElapsedMs = 60_000L, policyTimeoutMs = 0L)
        assertFalse(session.isUnlocked.value)
    }
}
