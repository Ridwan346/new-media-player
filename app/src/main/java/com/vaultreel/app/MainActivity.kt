package com.vaultreel.app

import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaultreel.app.data.security.VaultSessionManager
import com.vaultreel.app.domain.model.AppSettings
import com.vaultreel.app.domain.repository.SettingsRepository
import com.vaultreel.app.media.PlaybackQueueHolder
import com.vaultreel.app.ui.navigation.VaultReelNavHost
import com.vaultreel.app.ui.theme.VaultReelTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var vaultSessionManager: VaultSessionManager

    @Inject
    lateinit var playbackQueueHolder: PlaybackQueueHolder

    private var latestSettings: AppSettings = AppSettings()

    private val processLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) {
            vaultSessionManager.onAppBackgrounded(
                nowElapsedMs = SystemClock.elapsedRealtime(),
                policyTimeoutMs = latestSettings.autoLockPolicy.timeoutMs
            )
        }

        override fun onStart(owner: LifecycleOwner) {
            vaultSessionManager.onAppForegrounded(
                nowElapsedMs = SystemClock.elapsedRealtime(),
                policyTimeoutMs = latestSettings.autoLockPolicy.timeoutMs
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ProcessLifecycleOwner.get().lifecycle.addObserver(processLifecycleObserver)

        setContent {
            val settings by settingsRepository.observeSettings()
                .collectAsStateWithLifecycle(initialValue = AppSettings())
            latestSettings = settings

            var privateFlagSecure by remember { mutableStateOf(false) }

            LaunchedEffect(privateFlagSecure, settings.alwaysFlagSecure) {
                if (privateFlagSecure || settings.alwaysFlagSecure) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            VaultReelTheme(darkTheme = settings.darkMode) {
                VaultReelNavHost(
                    darkMode = settings.darkMode,
                    lockOnExitPrivateSection = settings.lockOnExitPrivateSection,
                    queueHolder = playbackQueueHolder,
                    onPrivateFlagSecureChanged = { inPrivate ->
                        privateFlagSecure = inPrivate
                    },
                    onLockVaultIfLeavingPrivateSection = {
                        vaultSessionManager.lock()
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(processLifecycleObserver)
        super.onDestroy()
    }
}
