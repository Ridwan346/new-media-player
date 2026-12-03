package com.vaultreel.app.data.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Abstraction over Android Keystore hardware-backed key operations so the cryptographic engine
 * can be thoroughly unit tested on the JVM while using TEE/StrongBox on Android devices.
 */
interface HardwareKeyProvider {
    fun wrapWithHardwareKey(plaintext: ByteArray): ByteArray
    fun unwrapWithHardwareKey(wrapped: ByteArray): ByteArray
    fun isBiometricStrongAvailable(): Boolean
    fun hasBiometricKey(): Boolean
    fun createBiometricEncryptCipher(): Cipher
    fun createBiometricDecryptCipher(iv: ByteArray): Cipher
    fun deleteBiometricKey()
}

@Singleton
class AndroidKeystoreHardwareKeyProvider @Inject constructor(
    @ApplicationContext private val context: Context
) : HardwareKeyProvider {

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val HW_WRAP_ALIAS = "vaultreel_hw_wrap_v1"
        private const val BIO_WRAP_ALIAS = "vaultreel_bio_wrap_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LENGTH = 12
        private const val TAG_LENGTH_BITS = 128
    }

    private fun getOrCreateHardwareWrapKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(HW_WRAP_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            HW_WRAP_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        ) {
            try {
                builder.setIsStrongBoxBacked(true)
                keyGen.init(builder.build())
                return keyGen.generateKey()
            } catch (_: Exception) {
                // Fall back to TEE-backed Keystore if StrongBox is unavailable/busy
                builder.setIsStrongBoxBacked(false)
            }
        }

        keyGen.init(builder.build())
        return keyGen.generateKey()
    }

    override fun wrapWithHardwareKey(plaintext: ByteArray): ByteArray {
        val key = getOrCreateHardwareWrapKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(IV_LENGTH + ciphertext.size).apply {
            System.arraycopy(iv, 0, this, 0, IV_LENGTH)
            System.arraycopy(ciphertext, 0, this, IV_LENGTH, ciphertext.size)
        }
    }

    override fun unwrapWithHardwareKey(wrapped: ByteArray): ByteArray {
        require(wrapped.size > IV_LENGTH) { "Invalid hardware-wrapped payload" }
        val key = getOrCreateHardwareWrapKey()
        val iv = wrapped.copyOfRange(0, IV_LENGTH)
        val ciphertext = wrapped.copyOfRange(IV_LENGTH, wrapped.size)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    override fun isBiometricStrongAvailable(): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    }

    override fun hasBiometricKey(): Boolean {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.containsAlias(BIO_WRAP_ALIAS)
    }

    private fun generateBiometricKey(): SecretKey {
        deleteBiometricKey()
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            BIO_WRAP_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(-1)
        }

        keyGen.init(builder.build())
        return keyGen.generateKey()
    }

    override fun createBiometricEncryptCipher(): Cipher {
        val key = generateBiometricKey()
        return Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
    }

    override fun createBiometricDecryptCipher(iv: ByteArray): Cipher {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val key = (keyStore.getKey(BIO_WRAP_ALIAS, null) as? SecretKey)
            ?: throw IllegalStateException("Biometric key not found")
        return Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            try {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
            } catch (e: KeyPermanentlyInvalidatedException) {
                deleteBiometricKey()
                throw e
            }
        }
    }

    override fun deleteBiometricKey() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(BIO_WRAP_ALIAS)) {
            keyStore.deleteEntry(BIO_WRAP_ALIAS)
        }
    }
}
