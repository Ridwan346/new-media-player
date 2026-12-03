package com.vaultreel.app.ui.vault

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaultreel.app.domain.model.AutoLockPolicy
import com.vaultreel.app.domain.model.VaultState
import com.vaultreel.app.ui.theme.VaultRed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultSecuritySettingsScreen(
    viewModel: VaultViewModel,
    onBack: () -> Unit,
    onLockedRedirect: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val snackbarHostState = remember { SnackbarHostState() }

    var showChangePinDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.vaultState) {
        if (state.vaultState !is VaultState.Unlocked) {
            onLockedRedirect()
        }
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    val unlocked = state.vaultState as? VaultState.Unlocked

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Private Folder Security") },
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
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column {
                    ListItem(
                        headlineContent = { Text("Change PIN / Password") },
                        supportingContent = { Text("Re-wraps Master Vault Key without re-encrypting videos") },
                        leadingContent = { Icon(Icons.Default.Key, null, tint = VaultRed) },
                        modifier = Modifier.clickable { showChangePinDialog = true }
                    )
                    HorizontalDivider()
                    if (unlocked?.biometricAvailable == true) {
                        ListItem(
                            headlineContent = { Text("Biometric Unlock") },
                            supportingContent = {
                                Text(
                                    if (unlocked.biometricEnabled) "Enabled (Strong hardware biometrics)"
                                    else "Disabled"
                                )
                            },
                            leadingContent = { Icon(Icons.Default.Fingerprint, null, tint = VaultRed) },
                            trailingContent = {
                                Switch(
                                    checked = unlocked.biometricEnabled,
                                    onCheckedChange = { wantEnable ->
                                        if (!wantEnable) {
                                            viewModel.disableBiometric()
                                        } else if (activity != null) {
                                            viewModel.createBiometricEncryptCipher()
                                                .onSuccess { cipher ->
                                                    launchBiometricPrompt(
                                                        activity = activity,
                                                        title = "Enable Biometric Unlock",
                                                        subtitle = "Authenticate to protect your vault key",
                                                        cipher = cipher,
                                                        onSuccess = { authed ->
                                                            viewModel.onBiometricEnrollmentSucceeded(authed)
                                                        },
                                                        onError = {}
                                                    )
                                                }
                                        }
                                    }
                                )
                            }
                        )
                        HorizontalDivider()
                    }
                    ListItem(
                        headlineContent = { Text("Lock on Exiting Private Folder") },
                        supportingContent = { Text("Require authentication again whenever you return Home") },
                        leadingContent = { Icon(Icons.Default.Lock, null) },
                        trailingContent = {
                            Switch(
                                checked = state.settings.lockOnExitPrivateSection,
                                onCheckedChange = viewModel::setLockOnExit
                            )
                        }
                    )
                }
            }

            Text("Background Auto-Lock Policy", style = MaterialTheme.typography.titleMedium)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column {
                    AutoLockPolicy.entries.forEach { policy ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setAutoLockPolicy(policy) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = state.settings.autoLockPolicy == policy,
                                onClick = { viewModel.setAutoLockPolicy(policy) }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(policy.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }

            // Transparent Android Security Guarantees & Limitations Disclosure
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, VaultRed.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Shield, null, tint = VaultRed)
                        Text(
                            "Security Guarantees & Android Limitations",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "• Videos are encrypted with per-file 256-bit AES-256-GCM keys in app-private storage excluded from MediaStore indexing (.nomedia) and Android cloud/device backups (allowBackup=false).\n" +
                            "• Your PIN derives a key via 150,000-round PBKDF2-HMAC-SHA256 combined with an Android Keystore hardware key, and playback decrypts chunks purely in RAM.\n" +
                            "• FLAG_SECURE blocks standard screenshots, system screen recording, and Recents previews inside Private Folder screens. However, on Android no software flag can stop external physical cameras, external HDMI display capture, or privileged/rooted system hooks (e.g., Magisk/Xposed) if a device is compromised or unlocked while actively viewing.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showChangePinDialog) {
        var curPin by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        var confirmPin by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showChangePinDialog = false },
            title = { Text("Change PIN / Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = curPin,
                        onValueChange = { curPin = it },
                        label = { Text("Current PIN / Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it },
                        label = { Text("New PIN / Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { confirmPin = it },
                        label = { Text("Confirm New PIN / Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.changePin(curPin, newPin, confirmPin) {
                            showChangePinDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultRed)
                ) {
                    Text("Update")
                }
            },
            dismissButton = {
                TextButton(onClick = { showChangePinDialog = false }) { Text("Cancel") }
            }
        )
    }
}
