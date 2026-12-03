package com.vaultreel.app.data.local.preferences

import android.content.Context
import android.util.Base64
import com.vaultreel.app.data.security.HardwareKeyProvider
import com.vaultreel.app.data.security.VaultCryptoEngine
import com.vaultreel.app.data.security.WrappedKeyEnvelope
import com.vaultreel.app.domain.model.AppSettings
import com.vaultreel.app.domain.model.AutoLockPolicy
import com.vaultreel.app.domain.model.SortOption
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PreferencesStorage @Inject constructor(
    @ApplicationContext context: Context,
    private val hardwareKeyProvider: HardwareKeyProvider
) {
    private val settingsPrefs = context.getSharedPreferences("vaultreel_settings", Context.MODE_PRIVATE)
    private val vaultPrefs = context.getSharedPreferences("vaultreel_vault_meta", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun loadSettings(): AppSettings {
        val autoLockName = settingsPrefs.getString(KEY_AUTO_LOCK, AutoLockPolicy.IMMEDIATE.name)
        val sortName = settingsPrefs.getString(KEY_DEFAULT_SORT, SortOption.DATE_DESC.name)
        return AppSettings(
            darkMode = settingsPrefs.getBoolean(KEY_DARK_MODE, true),
            rememberPlaybackPosition = settingsPrefs.getBoolean(KEY_REMEMBER_POS, true),
            autoLockPolicy = AutoLockPolicy.entries.find { it.name == autoLockName } ?: AutoLockPolicy.IMMEDIATE,
            lockOnExitPrivateSection = settingsPrefs.getBoolean(KEY_LOCK_ON_EXIT, true),
            alwaysFlagSecure = settingsPrefs.getBoolean(KEY_ALWAYS_FLAG_SECURE, false),
            defaultSortOption = SortOption.entries.find { it.name == sortName } ?: SortOption.DATE_DESC
        )
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        settingsPrefs.edit()
            .putBoolean(KEY_DARK_MODE, updated.darkMode)
            .putBoolean(KEY_REMEMBER_POS, updated.rememberPlaybackPosition)
            .putString(KEY_AUTO_LOCK, updated.autoLockPolicy.name)
            .putBoolean(KEY_LOCK_ON_EXIT, updated.lockOnExitPrivateSection)
            .putBoolean(KEY_ALWAYS_FLAG_SECURE, updated.alwaysFlagSecure)
            .putString(KEY_DEFAULT_SORT, updated.defaultSortOption.name)
            .apply()
        _settings.value = updated
    }

    // ---- Vault cryptographic metadata (envelopes + tamper-resistant throttle state) ----

    fun isVaultInitialized(): Boolean = vaultPrefs.getBoolean(KEY_VAULT_INIT, false)

    fun saveVaultEnvelopes(
        pinEnvelope: WrappedKeyEnvelope,
        recoveryEnvelope: WrappedKeyEnvelope
    ) {
        vaultPrefs.edit()
            .putBoolean(KEY_VAULT_INIT, true)
            .putString(KEY_PIN_SALT, Base64.encodeToString(pinEnvelope.salt, Base64.NO_WRAP))
            .putInt(KEY_PIN_ITER, pinEnvelope.iterations)
            .putString(KEY_PIN_VMK, Base64.encodeToString(pinEnvelope.doubleWrappedVmk, Base64.NO_WRAP))
            .putString(KEY_REC_SALT, Base64.encodeToString(recoveryEnvelope.salt, Base64.NO_WRAP))
            .putInt(KEY_REC_ITER, recoveryEnvelope.iterations)
            .putString(KEY_REC_VMK, Base64.encodeToString(recoveryEnvelope.doubleWrappedVmk, Base64.NO_WRAP))
            .apply()
    }

    fun updatePinEnvelope(pinEnvelope: WrappedKeyEnvelope) {
        vaultPrefs.edit()
            .putString(KEY_PIN_SALT, Base64.encodeToString(pinEnvelope.salt, Base64.NO_WRAP))
            .putInt(KEY_PIN_ITER, pinEnvelope.iterations)
            .putString(KEY_PIN_VMK, Base64.encodeToString(pinEnvelope.doubleWrappedVmk, Base64.NO_WRAP))
            .apply()
    }

    fun updateRecoveryEnvelope(recoveryEnvelope: WrappedKeyEnvelope) {
        vaultPrefs.edit()
            .putString(KEY_REC_SALT, Base64.encodeToString(recoveryEnvelope.salt, Base64.NO_WRAP))
            .putInt(KEY_REC_ITER, recoveryEnvelope.iterations)
            .putString(KEY_REC_VMK, Base64.encodeToString(recoveryEnvelope.doubleWrappedVmk, Base64.NO_WRAP))
            .apply()
    }

    fun loadPinEnvelope(): WrappedKeyEnvelope? {
        val salt = vaultPrefs.getString(KEY_PIN_SALT, null) ?: return null
        val vmk = vaultPrefs.getString(KEY_PIN_VMK, null) ?: return null
        val iter = vaultPrefs.getInt(KEY_PIN_ITER, VaultCryptoEngine.DEFAULT_ITERATIONS)
        return WrappedKeyEnvelope(
            salt = Base64.decode(salt, Base64.NO_WRAP),
            iterations = iter,
            doubleWrappedVmk = Base64.decode(vmk, Base64.NO_WRAP)
        )
    }

    fun loadRecoveryEnvelope(): WrappedKeyEnvelope? {
        val salt = vaultPrefs.getString(KEY_REC_SALT, null) ?: return null
        val vmk = vaultPrefs.getString(KEY_REC_VMK, null) ?: return null
        val iter = vaultPrefs.getInt(KEY_REC_ITER, VaultCryptoEngine.DEFAULT_ITERATIONS)
        return WrappedKeyEnvelope(
            salt = Base64.decode(salt, Base64.NO_WRAP),
            iterations = iter,
            doubleWrappedVmk = Base64.decode(vmk, Base64.NO_WRAP)
        )
    }

    fun saveBiometricSlot(bioWrappedVmk: ByteArray, bioIv: ByteArray) {
        vaultPrefs.edit()
            .putBoolean(KEY_BIO_ENABLED, true)
            .putString(KEY_BIO_VMK, Base64.encodeToString(bioWrappedVmk, Base64.NO_WRAP))
            .putString(KEY_BIO_IV, Base64.encodeToString(bioIv, Base64.NO_WRAP))
            .apply()
    }

    fun clearBiometricSlot() {
        vaultPrefs.edit()
            .putBoolean(KEY_BIO_ENABLED, false)
            .remove(KEY_BIO_VMK)
            .remove(KEY_BIO_IV)
            .apply()
    }

    fun isBiometricEnabled(): Boolean = vaultPrefs.getBoolean(KEY_BIO_ENABLED, false)

    fun loadBiometricSlot(): Pair<ByteArray, ByteArray>? {
        if (!isBiometricEnabled()) return null
        val vmk = vaultPrefs.getString(KEY_BIO_VMK, null) ?: return null
        val iv = vaultPrefs.getString(KEY_BIO_IV, null) ?: return null
        return Base64.decode(vmk, Base64.NO_WRAP) to Base64.decode(iv, Base64.NO_WRAP)
    }

    /**
     * Stores authentication failure counts and lockout deadline wrapped by Android Keystore
     * so simple XML edits or app restarts do not clear throttling.
     */
    fun saveThrottleState(failedAttempts: Int, lockoutUntilWallMs: Long) {
        val json = JSONObject().apply {
            put("failed", failedAttempts)
            put("untilWall", lockoutUntilWallMs)
        }.toString().toByteArray(Charsets.UTF_8)
        val wrapped = hardwareKeyProvider.wrapWithHardwareKey(json)
        vaultPrefs.edit()
            .putString(KEY_THROTTLE_BLOB, Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .apply()
    }

    fun loadThrottleState(): Pair<Int, Long> {
        val encoded = vaultPrefs.getString(KEY_THROTTLE_BLOB, null) ?: return 0 to 0L
        return try {
            val raw = hardwareKeyProvider.unwrapWithHardwareKey(Base64.decode(encoded, Base64.NO_WRAP))
            val obj = JSONObject(String(raw, Charsets.UTF_8))
            obj.getInt("failed") to obj.getLong("untilWall")
        } catch (_: Exception) {
            0 to 0L
        }
    }

    fun resetThrottleState() {
        saveThrottleState(0, 0L)
    }

    companion object {
        private const val KEY_DARK_MODE = "dark_mode"
        private const val KEY_REMEMBER_POS = "remember_pos"
        private const val KEY_AUTO_LOCK = "auto_lock"
        private const val KEY_LOCK_ON_EXIT = "lock_on_exit"
        private const val KEY_ALWAYS_FLAG_SECURE = "always_flag_secure"
        private const val KEY_DEFAULT_SORT = "default_sort"

        private const val KEY_VAULT_INIT = "vault_init"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PIN_ITER = "pin_iter"
        private const val KEY_PIN_VMK = "pin_vmk"
        private const val KEY_REC_SALT = "rec_salt"
        private const val KEY_REC_ITER = "rec_iter"
        private const val KEY_REC_VMK = "rec_vmk"
        private const val KEY_BIO_ENABLED = "bio_enabled"
        private const val KEY_BIO_VMK = "bio_vmk"
        private const val KEY_BIO_IV = "bio_iv"
        private const val KEY_THROTTLE_BLOB = "throttle_blob"
    }
}
