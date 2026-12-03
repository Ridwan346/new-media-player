package com.vaultreel.app.data.security

import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton

data class WrappedKeyEnvelope(
    val salt: ByteArray,
    val iterations: Int,
    val doubleWrappedVmk: ByteArray
)

/**
 * Manages Vault Master Key (VMK) envelopes, PBKDF2-HMAC-SHA256 key derivation,
 * per-file DEK wrapping, and non-backdoor Recovery Key creation.
 */
@Singleton
class VaultCryptoEngine @Inject constructor(
    private val hardwareKeyProvider: HardwareKeyProvider
) {
    companion object {
        private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
        const val DEFAULT_ITERATIONS = 150_000
        private const val SALT_BYTES = 32
        private const val KEY_BITS = 256
        const val KEY_BYTES = 32

        private val PIN_AAD = "VMK-PIN-SLOT-V1".toByteArray(Charsets.UTF_8)
        private val RECOVERY_AAD = "VMK-RECOVERY-SLOT-V1".toByteArray(Charsets.UTF_8)
        private val RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray()
    }

    private val secureRandom = SecureRandom()

    fun generateKey256(): ByteArray = ByteArray(KEY_BYTES).also { secureRandom.nextBytes(it) }

    /**
     * Generates a 160-bit cryptographically random Recovery Key formatted as 8 groups of 4 chars.
     * Only the user holds this secret; no developer backdoor or remote escrow exists.
     */
    fun generateRecoveryKey(): String {
        val sb = StringBuilder(39)
        for (i in 0 until 32) {
            if (i > 0 && i % 4 == 0) sb.append('-')
            val idx = secureRandom.nextInt(RECOVERY_ALPHABET.size)
            sb.append(RECOVERY_ALPHABET[idx])
        }
        return sb.toString()
    }

    fun normalizeRecoveryKey(raw: String): CharArray {
        return raw.uppercase()
            .filter { it in RECOVERY_ALPHABET }
            .toCharArray()
    }

    fun createPinEnvelope(
        vmk: ByteArray,
        pin: CharArray,
        iterations: Int = DEFAULT_ITERATIONS
    ): WrappedKeyEnvelope {
        return createSecretEnvelope(vmk, pin, PIN_AAD, iterations)
    }

    fun unwrapVmkWithPin(envelope: WrappedKeyEnvelope, pin: CharArray): ByteArray? {
        return unwrapSecretEnvelope(envelope, pin, PIN_AAD)
    }

    fun createRecoveryEnvelope(
        vmk: ByteArray,
        recoveryKey: String,
        iterations: Int = DEFAULT_ITERATIONS
    ): WrappedKeyEnvelope {
        val normalized = normalizeRecoveryKey(recoveryKey)
        try {
            return createSecretEnvelope(vmk, normalized, RECOVERY_AAD, iterations)
        } finally {
            Arrays.fill(normalized, '\u0000')
        }
    }

    fun unwrapVmkWithRecoveryKey(envelope: WrappedKeyEnvelope, recoveryKey: String): ByteArray? {
        val normalized = normalizeRecoveryKey(recoveryKey)
        if (normalized.size < 16) {
            Arrays.fill(normalized, '\u0000')
            return null
        }
        return try {
            unwrapSecretEnvelope(envelope, normalized, RECOVERY_AAD)
        } finally {
            Arrays.fill(normalized, '\u0000')
        }
    }

    private fun createSecretEnvelope(
        vmk: ByteArray,
        secret: CharArray,
        aad: ByteArray,
        iterations: Int
    ): WrappedKeyEnvelope {
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val kek = deriveKey(secret, salt, iterations)
        return try {
            val innerWrapped = ChunkedAesGcmCipher.encryptBytes(vmk, kek, aad)
            val doubleWrapped = hardwareKeyProvider.wrapWithHardwareKey(innerWrapped)
            WrappedKeyEnvelope(salt = salt, iterations = iterations, doubleWrappedVmk = doubleWrapped)
        } finally {
            Arrays.fill(kek, 0)
        }
    }

    private fun unwrapSecretEnvelope(
        envelope: WrappedKeyEnvelope,
        secret: CharArray,
        aad: ByteArray
    ): ByteArray? {
        val innerWrapped = try {
            hardwareKeyProvider.unwrapWithHardwareKey(envelope.doubleWrappedVmk)
        } catch (_: Exception) {
            return null
        }
        val kek = deriveKey(secret, envelope.salt, envelope.iterations)
        return try {
            ChunkedAesGcmCipher.decryptBytes(innerWrapped, kek, aad)
        } catch (_: AEADBadTagException) {
            null
        } catch (_: Exception) {
            null
        } finally {
            Arrays.fill(kek, 0)
        }
    }

    fun wrapVmkWithBiometricCipher(vmk: ByteArray, encryptCipher: Cipher): Pair<ByteArray, ByteArray> {
        val encrypted = encryptCipher.doFinal(vmk)
        return encrypted to encryptCipher.iv
    }

    fun unwrapVmkWithBiometricCipher(bioWrappedVmk: ByteArray, decryptCipher: Cipher): ByteArray {
        return decryptCipher.doFinal(bioWrappedVmk)
    }

    fun wrapDek(dek: ByteArray, vmk: ByteArray, videoId: String): ByteArray {
        val aad = ("DEK:$videoId").toByteArray(Charsets.UTF_8)
        return ChunkedAesGcmCipher.encryptBytes(dek, vmk, aad)
    }

    fun unwrapDek(wrappedDek: ByteArray, vmk: ByteArray, videoId: String): ByteArray {
        val aad = ("DEK:$videoId").toByteArray(Charsets.UTF_8)
        return ChunkedAesGcmCipher.decryptBytes(wrappedDek, vmk, aad)
    }

    fun encryptMetadata(jsonBytes: ByteArray, vmk: ByteArray, videoId: String): ByteArray {
        val aad = ("META:$videoId").toByteArray(Charsets.UTF_8)
        return ChunkedAesGcmCipher.encryptBytes(jsonBytes, vmk, aad)
    }

    fun decryptMetadata(encrypted: ByteArray, vmk: ByteArray, videoId: String): ByteArray {
        val aad = ("META:$videoId").toByteArray(Charsets.UTF_8)
        return ChunkedAesGcmCipher.decryptBytes(encrypted, vmk, aad)
    }

    fun deriveKey(secret: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(secret, salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
