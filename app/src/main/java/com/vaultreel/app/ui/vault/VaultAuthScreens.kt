package com.vaultreel.app.ui.vault

import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaultreel.app.domain.model.VaultState
import com.vaultreel.app.ui.common.Formatters
import com.vaultreel.app.ui.theme.VaultRed
import javax.crypto.Cipher

fun launchBiometricPrompt(
    activity: FragmentActivity,
    title: String,
    subtitle: String,
    cipher: Cipher,
    onSuccess: (Cipher) -> Unit,
    onError: (String) -> Unit
) {
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val authedCipher = result.cryptoObject?.cipher
                if (authedCipher != null) {
                    onSuccess(authedCipher)
                } else {
                    onError("Biometric cryptographic token missing")
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                    errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                    errorCode != BiometricPrompt.ERROR_CANCELED
                ) {
                    onError(errString.toString())
                }
            }
        }
    )

    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setNegativeButtonText("Use PIN / Password")
        .setAllowedAuthenticators(BIOMETRIC_STRONG)
        .build()

    prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultSetupScreen(
    viewModel: VaultViewModel,
    onBack: () -> Unit,
    onVaultReady: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val clipboard = LocalClipboardManager.current

    var usePasswordMode by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var enableBiometric by remember { mutableStateOf(false) }
    var recoverySavedConfirmed by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }

    val bioHardwareAvailable = remember {
        androidx.biometric.BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG) ==
            androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Set Up Private Folder") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        val recoveryKey = state.setupRecoveryKey
        if (recoveryKey != null) {
            // Step 2 of setup: Display generated no-backdoor Recovery Key
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Key,
                    contentDescription = null,
                    tint = VaultRed,
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    text = "Save Your Recovery Key",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "VaultReel uses AES-256-GCM encryption with zero developer backdoors. If you forget your PIN/password, this Recovery Key is the ONLY way to recover your private videos.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, VaultRed.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = recoveryKey,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            ),
                            textAlign = TextAlign.Center
                        )
                        OutlinedButton(onClick = {
                            clipboard.setText(AnnotatedString(recoveryKey))
                            copiedFeedback = true
                        }) {
                            Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (copiedFeedback) "Copied to clipboard" else "Copy Recovery Key")
                        }
                    }
                }

                if (state.pendingBioEnrollment && activity != null) {
                    OutlinedButton(
                        onClick = {
                            viewModel.createBiometricEncryptCipher()
                                .onSuccess { encCipher ->
                                    launchBiometricPrompt(
                                        activity = activity,
                                        title = "Enable Biometric Unlock",
                                        subtitle = "Authenticate to bind your Vault key to hardware biometrics",
                                        cipher = encCipher,
                                        onSuccess = { authed -> viewModel.onBiometricEnrollmentSucceeded(authed) },
                                        onError = {}
                                    )
                                }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Fingerprint, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Enroll Biometric Unlock Now")
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { recoverySavedConfirmed = !recoverySavedConfirmed }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = recoverySavedConfirmed,
                        onCheckedChange = { recoverySavedConfirmed = it }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "I have securely stored my Recovery Key offline.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                Button(
                    onClick = {
                        viewModel.clearSetupRecoveryKey()
                        onVaultReady()
                    },
                    enabled = recoverySavedConfirmed,
                    colors = ButtonDefaults.buttonColors(containerColor = VaultRed),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text("Open Private Folder")
                }
            }
            return@Scaffold
        }

        // Step 1 of setup: Create PIN or Password
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = VaultRed.copy(alpha = 0.16f),
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Security, null, tint = VaultRed)
                    }
                }
                Column {
                    Text("Initialize Encrypted Vault", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "PBKDF2-HMAC-SHA256 + Android Keystore + AES-256-GCM",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !usePasswordMode,
                    onClick = {
                        usePasswordMode = false
                        pin = ""
                        confirmPin = ""
                    },
                    label = { Text("Numeric PIN") }
                )
                FilterChip(
                    selected = usePasswordMode,
                    onClick = {
                        usePasswordMode = true
                        pin = ""
                        confirmPin = ""
                    },
                    label = { Text("Alphanumeric Password") }
                )
            }

            OutlinedTextField(
                value = pin,
                onValueChange = {
                    if (!usePasswordMode) {
                        if (it.all(Char::isDigit) && it.length <= 12) pin = it
                    } else {
                        pin = it
                    }
                    viewModel.clearAuthError()
                },
                label = { Text(if (usePasswordMode) "Create Password (4+ chars)" else "Create PIN (4–12 digits)") },
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (usePasswordMode) KeyboardType.Password else KeyboardType.NumberPassword
                ),
                visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showSecret = !showSecret }) {
                        Icon(
                            if (showSecret) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Toggle visibility"
                        )
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = confirmPin,
                onValueChange = {
                    if (!usePasswordMode) {
                        if (it.all(Char::isDigit) && it.length <= 12) confirmPin = it
                    } else {
                        confirmPin = it
                    }
                    viewModel.clearAuthError()
                },
                label = { Text(if (usePasswordMode) "Confirm Password" else "Confirm PIN") },
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (usePasswordMode) KeyboardType.Password else KeyboardType.NumberPassword
                ),
                visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (bioHardwareAvailable) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Fingerprint, null, tint = VaultRed)
                            Column {
                                Text("Enable Biometric Unlock", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Use fingerprint/biometrics backed by Keystore",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(checked = enableBiometric, onCheckedChange = { enableBiometric = it })
                    }
                }
            }

            state.authError?.let { err ->
                Text(
                    text = err,
                    color = VaultRed,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(Modifier.height(6.dp))

            Button(
                onClick = { viewModel.initializeVault(pin, confirmPin, enableBiometric) },
                enabled = !state.isBusy && pin.length >= 4 && confirmPin.length >= 4,
                colors = ButtonDefaults.buttonColors(containerColor = VaultRed),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                if (state.isBusy) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp)
                    )
                } else {
                    Text("Initialize Private Vault")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultUnlockScreen(
    viewModel: VaultViewModel,
    onBack: () -> Unit,
    onUnlocked: () -> Unit,
    onForgotPin: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? FragmentActivity

    val vaultState = state.vaultState
    var secretInput by remember { mutableStateOf("") }
    var usePasswordKeyboard by remember { mutableStateOf(false) }

    LaunchedEffect(vaultState) {
        if (vaultState is VaultState.Unlocked) {
            onUnlocked()
        }
    }

    val lockedState = vaultState as? VaultState.Locked
    val isLockedOut = (lockedState?.lockoutRemainingMs ?: 0L) > 0L

    fun triggerBiometrics() {
        if (activity == null || lockedState == null || !lockedState.biometricEnabled || isLockedOut) return
        viewModel.createBiometricDecryptCipher()
            .onSuccess { decCipher ->
                launchBiometricPrompt(
                    activity = activity,
                    title = "Unlock Private Folder",
                    subtitle = "Verify biometrics to decrypt vault key",
                    cipher = decCipher,
                    onSuccess = { authed -> viewModel.onBiometricUnlockSucceeded(authed) },
                    onError = {}
                )
            }
    }

    // Automatically prompt biometrics once when arriving at locked screen if enabled
    LaunchedEffect(lockedState?.biometricEnabled) {
        if (lockedState?.biometricEnabled == true && !isLockedOut) {
            triggerBiometrics()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Unlock Private Folder") },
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
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = VaultRed.copy(alpha = 0.16f),
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = VaultRed,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            Text("Private Folder Locked", style = MaterialTheme.typography.titleLarge)

            if (isLockedOut && lockedState != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = VaultRed.copy(alpha = 0.15f),
                    border = BorderStroke(1.dp, VaultRed),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Too many failed attempts",
                            style = MaterialTheme.typography.titleMedium,
                            color = VaultRed
                        )
                        Text(
                            text = "Try again in ${Formatters.formatCountdown(lockedState.lockoutRemainingMs)}",
                            style = MaterialTheme.typography.headlineMedium,
                            color = VaultRed,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }

            state.authError?.let { err ->
                Text(
                    text = err,
                    color = VaultRed,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }

            if (usePasswordKeyboard) {
                OutlinedTextField(
                    value = secretInput,
                    onValueChange = {
                        secretInput = it
                        viewModel.clearAuthError()
                    },
                    label = { Text("Password / PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    enabled = !isLockedOut && !state.isBusy,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        val attempt = secretInput
                        secretInput = ""
                        viewModel.unlockWithPin(attempt)
                    },
                    enabled = !isLockedOut && !state.isBusy && secretInput.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = VaultRed),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text("Unlock")
                }
            } else {
                // Masked PIN dots display
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    val slots = maxOf(4, secretInput.length)
                    repeat(slots.coerceAtMost(12)) { idx ->
                        val filled = idx < secretInput.length
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .background(
                                    if (filled) VaultRed else MaterialTheme.colorScheme.outline,
                                    CircleShape
                                )
                        )
                    }
                }

                // Clean numeric keypad
                PinKeypad(
                    enabled = !isLockedOut && !state.isBusy,
                    showBiometric = lockedState?.biometricEnabled == true,
                    onDigit = { d ->
                        if (secretInput.length < 12) {
                            secretInput += d
                            viewModel.clearAuthError()
                        }
                    },
                    onBackspace = {
                        if (secretInput.isNotEmpty()) {
                            secretInput = secretInput.dropLast(1)
                        }
                    },
                    onBiometricClick = { triggerBiometrics() },
                    onSubmit = {
                        val attempt = secretInput
                        secretInput = ""
                        viewModel.unlockWithPin(attempt)
                    }
                )
            }

            if (state.isBusy) {
                CircularProgressIndicator(color = VaultRed, modifier = Modifier.size(28.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = {
                    usePasswordKeyboard = !usePasswordKeyboard
                    secretInput = ""
                }) {
                    Text(if (usePasswordKeyboard) "Use PIN Keypad" else "Use Password Keyboard")
                }
                TextButton(onClick = onForgotPin) {
                    Text("Forgot PIN?")
                }
            }
        }
    }
}

@Composable
private fun PinKeypad(
    enabled: Boolean,
    showBiometric: Boolean,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onBiometricClick: () -> Unit,
    onSubmit: () -> Unit
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9")
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                row.forEach { digit ->
                    KeypadButton(
                        enabled = enabled,
                        onClick = { onDigit(digit) }
                    ) {
                        Text(
                            text = digit,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            KeypadButton(
                enabled = enabled && showBiometric,
                onClick = onBiometricClick
            ) {
                if (showBiometric) {
                    Icon(Icons.Default.Fingerprint, contentDescription = "Biometric unlock", tint = VaultRed)
                }
            }
            KeypadButton(enabled = enabled, onClick = { onDigit("0") }) {
                Text("0", style = MaterialTheme.typography.headlineMedium)
            }
            KeypadButton(enabled = enabled, onClick = onBackspace) {
                Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Backspace")
            }
        }
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = onSubmit,
            enabled = enabled,
            colors = ButtonDefaults.buttonColors(containerColor = VaultRed),
            modifier = Modifier
                .width(230.dp)
                .height(48.dp)
        ) {
            Text("Unlock Vault")
        }
    }
}

@Composable
private fun KeypadButton(
    enabled: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .size(68.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultRecoveryScreen(
    viewModel: VaultViewModel,
    onBack: () -> Unit,
    onRecovered: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    var recoveryKeyInput by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var savedNewKey by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Recover Private Vault") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        val rotatedKey = state.setupRecoveryKey
        if (rotatedKey != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("PIN Reset & Recovery Key Rotated", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Your new PIN is active. For security, a fresh Recovery Key has been generated. Save this new key:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = rotatedKey,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        OutlinedButton(onClick = { clipboard.setText(AnnotatedString(rotatedKey)) }) {
                            Text("Copy New Recovery Key")
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = savedNewKey, onCheckedChange = { savedNewKey = it })
                    Text("I have saved my new Recovery Key")
                }
                Button(
                    onClick = {
                        viewModel.clearSetupRecoveryKey()
                        onRecovered()
                    },
                    enabled = savedNewKey,
                    colors = ButtonDefaults.buttonColors(containerColor = VaultRed),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Enter Private Folder")
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Enter the Recovery Key you saved during setup to unwrap your Master Vault Key and set a new PIN or password.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = recoveryKeyInput,
                onValueChange = {
                    recoveryKeyInput = it
                    viewModel.clearAuthError()
                },
                label = { Text("Recovery Key (XXXX-XXXX-...)") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = newPin,
                onValueChange = {
                    newPin = it
                    viewModel.clearAuthError()
                },
                label = { Text("New PIN or Password") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = confirmPin,
                onValueChange = {
                    confirmPin = it
                    viewModel.clearAuthError()
                },
                label = { Text("Confirm New PIN or Password") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            state.authError?.let {
                Text(it, color = VaultRed, style = MaterialTheme.typography.bodyMedium)
            }

            Button(
                onClick = { viewModel.recoverVault(recoveryKeyInput, newPin, confirmPin) },
                enabled = !state.isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = VaultRed),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                if (state.isBusy) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                } else {
                    Text("Recover & Reset PIN")
                }
            }
        }
    }
}
