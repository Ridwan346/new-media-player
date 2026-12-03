package com.vaultreel.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vaultreel.app.BuildConfig
import com.vaultreel.app.domain.model.AppSettings
import com.vaultreel.app.domain.model.AutoLockPolicy
import com.vaultreel.app.domain.model.SortOption
import com.vaultreel.app.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.observeSettings()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppSettings()
        )

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDarkMode(enabled) }
    }

    fun setRememberPlaybackPosition(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setRememberPlaybackPosition(enabled) }
    }

    fun setDefaultSortOption(option: SortOption) {
        viewModelScope.launch { settingsRepository.setDefaultSortOption(option) }
    }

    fun setAutoLockPolicy(policy: AutoLockPolicy) {
        viewModelScope.launch { settingsRepository.setAutoLockPolicy(policy) }
    }

    fun setLockOnExit(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setLockOnExitPrivateSection(enabled) }
    }

    fun setAlwaysFlagSecure(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAlwaysFlagSecure(enabled) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenPrivateFolder: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var showSortMenu by remember { mutableStateOf(false) }
    var showAutoLockMenu by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Appearance & Playback", style = MaterialTheme.typography.titleMedium)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column {
                    ListItem(
                        headlineContent = { Text("Dark Mode") },
                        supportingContent = { Text("Optimized OLED-friendly dark theme") },
                        leadingContent = { Icon(Icons.Default.DarkMode, null) },
                        trailingContent = {
                            Switch(checked = settings.darkMode, onCheckedChange = viewModel::setDarkMode)
                        }
                    )
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("Remember Playback Position") },
                        supportingContent = { Text("Resume each video where you paused or switched") },
                        leadingContent = { Icon(Icons.Default.History, null) },
                        trailingContent = {
                            Switch(
                                checked = settings.rememberPlaybackPosition,
                                onCheckedChange = viewModel::setRememberPlaybackPosition
                            )
                        }
                    )
                    HorizontalDivider()
                    Box {
                        ListItem(
                            headlineContent = { Text("Default Video Sort Order") },
                            supportingContent = { Text(settings.defaultSortOption.label) },
                            leadingContent = { Icon(Icons.AutoMirrored.Filled.Sort, null) },
                            modifier = Modifier.clickable { showSortMenu = true }
                        )
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            SortOption.entries.forEach { opt ->
                                DropdownMenuItem(
                                    text = { Text(opt.label) },
                                    onClick = {
                                        viewModel.setDefaultSortOption(opt)
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Text("Privacy & Vault Security", style = MaterialTheme.typography.titleMedium)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column {
                    Box {
                        ListItem(
                            headlineContent = { Text("Private Folder Auto-Lock") },
                            supportingContent = { Text(settings.autoLockPolicy.label) },
                            leadingContent = { Icon(Icons.Default.Timer, null) },
                            modifier = Modifier.clickable { showAutoLockMenu = true }
                        )
                        DropdownMenu(
                            expanded = showAutoLockMenu,
                            onDismissRequest = { showAutoLockMenu = false }
                        ) {
                            AutoLockPolicy.entries.forEach { pol ->
                                DropdownMenuItem(
                                    text = { Text(pol.label) },
                                    onClick = {
                                        viewModel.setAutoLockPolicy(pol)
                                        showAutoLockMenu = false
                                    }
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("Lock on Leaving Private Folder") },
                        supportingContent = { Text("Clear memory vault key immediately when returning Home") },
                        leadingContent = { Icon(Icons.Default.Lock, null) },
                        trailingContent = {
                            Switch(
                                checked = settings.lockOnExitPrivateSection,
                                onCheckedChange = viewModel::setLockOnExit
                            )
                        }
                    )
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("Always Apply FLAG_SECURE") },
                        supportingContent = { Text("Private Folder always enables FLAG_SECURE; toggle to apply app-wide") },
                        leadingContent = { Icon(Icons.Default.ScreenLockPortrait, null) },
                        trailingContent = {
                            Switch(
                                checked = settings.alwaysFlagSecure,
                                onCheckedChange = viewModel::setAlwaysFlagSecure
                            )
                        }
                    )
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("Open Private Folder Security") },
                        supportingContent = { Text("Manage PIN, biometrics, or unlock vault") },
                        leadingContent = { Icon(Icons.Default.Shield, null) },
                        modifier = Modifier.clickable(onClick = onOpenPrivateFolder)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("VaultReel v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "100% Offline • No Internet Permission • Media3 ExoPlayer (MP4, MKV, MOV, WebM via device codecs) • Chunked AES-256-GCM + Android Keystore.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
