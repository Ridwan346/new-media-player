package com.vaultreel.app.data.security

import java.util.Arrays
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Holds the decrypted Vault Master Key (VMK) strictly in volatile memory while unlocked
 * and zeroes the key buffer immediately on lock or background auto-lock.
 */
@Singleton
class VaultSessionManager @Inject constructor() {

    private val lock = Any()
    private var activeVmk: ByteArray? = null
    private var backgroundTimestampMs: Long? = null

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    var onSessionLockedCallback: (() -> Unit)? = null

    fun setUnlocked(vmk: ByteArray) {
        synchronized(lock) {
            activeVmk?.let { Arrays.fill(it, 0) }
            activeVmk = vmk.copyOf()
            backgroundTimestampMs = null
            _isUnlocked.value = true
        }
    }

    fun getVmkCopy(): ByteArray? {
        synchronized(lock) {
            return activeVmk?.copyOf()
        }
    }

    fun lock() {
        synchronized(lock) {
            activeVmk?.let { Arrays.fill(it, 0) }
            activeVmk = null
            backgroundTimestampMs = null
            if (_isUnlocked.value) {
                _isUnlocked.value = false
            }
        }
        onSessionLockedCallback?.invoke()
    }

    fun onAppBackgrounded(nowElapsedMs: Long, policyTimeoutMs: Long) {
        synchronized(lock) {
            if (activeVmk == null) return
            if (policyTimeoutMs <= 0L) {
                // Immediate lock
            } else {
                backgroundTimestampMs = nowElapsedMs
                return
            }
        }
        lock()
    }

    fun onAppForegrounded(nowElapsedMs: Long, policyTimeoutMs: Long) {
        val shouldLock = synchronized(lock) {
            if (activeVmk == null) return@synchronized false
            val bg = backgroundTimestampMs ?: return@synchronized false
            backgroundTimestampMs = null
            (nowElapsedMs - bg) >= policyTimeoutMs
        }
        if (shouldLock) {
            lock()
        }
    }
}

/**
 * Calculates exponential lockout durations after repeated failed authentication attempts.
 */
object AuthThrottlingPolicy {
    const val FREE_ATTEMPTS = 3

    fun computeLockoutDurationMs(failedAttempts: Int): Long {
        if (failedAttempts <= FREE_ATTEMPTS) return 0L
        return when (failedAttempts - FREE_ATTEMPTS) {
            1 -> 30_000L       // 4th fail -> 30 seconds
            2 -> 60_000L       // 5th fail -> 1 minute
            3 -> 300_000L      // 6th fail -> 5 minutes
            else -> 900_000L   // 7th+ fail -> 15 minutes
        }
    }
}
