package com.example.files.feature.applock

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.core.common.AppResult
import com.example.files.core.designsystem.FilesIcons
import com.example.files.core.designsystem.FilesShapes
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.PillButtonStyle
import com.example.files.domain.repository.VaultRepository
import com.example.files.feature.vault.BiometricFingerprintButton
import com.example.files.feature.vault.MIN_VAULT_PIN_LENGTH
import com.example.files.feature.vault.PinDotsAndPad
import com.example.files.feature.vault.canAuthenticateStrongBiometrics
import com.example.files.feature.vault.findActivity
import com.example.files.feature.vault.findFragmentActivity
import com.example.files.feature.vault.launchAppLockBiometricPrompt
import kotlinx.coroutines.launch

private enum class AppLockScreenMode {
    SETUP_CREATE,
    SETUP_CONFIRM,
    UNLOCK_BIOMETRIC,
    UNLOCK_PIN
}

/**
 * Full-screen App Lock overlay matching `.lockscr` in `files-home.html` and Prompt Section 1.14.
 * Blocks all underlying interaction on an opaque `colors.bg` surface, sends the task to background
 * on system Back, supports `BIOMETRIC_STRONG` + shared 4–8 digit PBKDF2 PIN verification with
 * exponential backoff countdown, and safeguards against soft-lock if enabled before PIN creation.
 */
@Composable
fun AppLockOverlay(
    vaultRepository: VaultRepository,
    onUnlocked: () -> Unit,
    modifier: Modifier = Modifier,
    visible: Boolean = true
) {
    val colors = FilesTheme.colors
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val fragmentActivity = (context as? FragmentActivity) ?: remember(context) { context.findFragmentActivity() }
    val scope = rememberCoroutineScope()

    val isPinConfigured by vaultRepository.isPinConfigured.collectAsStateWithLifecycle(initialValue = null)
    val lockoutSeconds by vaultRepository.lockoutRemainingSeconds.collectAsStateWithLifecycle()

    val hasStrongBiometric = remember(context, visible) {
        fragmentActivity != null && canAuthenticateStrongBiometrics(context)
    }

    var mode by remember { mutableStateOf(AppLockScreenMode.UNLOCK_PIN) }
    var pinInput by remember { mutableStateOf("") }
    var firstSetupPin by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf("Authenticate to view your files") }
    var isErrorState by remember { mutableStateOf(false) }
    var shakeCounter by remember { mutableIntStateOf(0) }
    var isBusy by remember { mutableStateOf(false) }
    var autoPromptedThisLock by remember { mutableStateOf(false) }

    fun clearSensitiveBuffers() {
        pinInput = ""
        firstSetupPin = ""
        isErrorState = false
        isBusy = false
    }

    fun triggerAppLockBiometrics() {
        val hostActivity = fragmentActivity
        if (hostActivity == null || !canAuthenticateStrongBiometrics(context)) {
            mode = AppLockScreenMode.UNLOCK_PIN
            statusMessage = "Authenticate to view your files"
            isErrorState = false
            return
        }
        if (lockoutSeconds > 0) {
            mode = AppLockScreenMode.UNLOCK_PIN
            return
        }
        launchAppLockBiometricPrompt(
            activity = hostActivity,
            title = "Files is locked",
            subtitle = "Authenticate to view your files",
            negativeButtonText = "Use PIN instead",
            onSuccess = {
                clearSensitiveBuffers()
                onUnlocked()
            },
            onUsePinClicked = {
                pinInput = ""
                isErrorState = false
                statusMessage = "Authenticate to view your files"
                mode = AppLockScreenMode.UNLOCK_PIN
            },
            onCanceled = {
                // Keep lock screen active so user can retry biometric or switch to PIN
            },
            onErrorMessage = { msg, fallbackToPin ->
                if (fallbackToPin) {
                    pinInput = ""
                    mode = AppLockScreenMode.UNLOCK_PIN
                }
                statusMessage = msg
                isErrorState = true
            }
        )
    }

    LaunchedEffect(visible, isPinConfigured) {
        if (!visible) {
            clearSensitiveBuffers()
            autoPromptedThisLock = false
            return@LaunchedEffect
        }
        val configured = isPinConfigured ?: return@LaunchedEffect
        clearSensitiveBuffers()
        if (!configured) {
            mode = AppLockScreenMode.SETUP_CREATE
            statusMessage = "Create a 4 to 8 digit PIN to finish setting up App lock."
        } else {
            mode = AppLockScreenMode.UNLOCK_PIN
            statusMessage = "Authenticate to view your files"
        }
    }

    BackHandler(enabled = visible) {
        activity?.moveTaskToBack(true)
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(180)),
        modifier = modifier.zIndex(100f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bg)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {} // Block all touches from reaching underlying screens
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 72dp `c5Purple` rounded icon tile with `FilesIcons.LockClosed`
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(FilesShapes.EmptyIcon)
                        .background(colors.c5Purple),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = FilesIcons.LockClosed,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Spacer(Modifier.height(12.dp))

                Text(
                    text = if (isPinConfigured == false) {
                        if (mode == AppLockScreenMode.SETUP_CONFIRM) "Confirm PIN" else "Set up App lock"
                    } else {
                        "Files is locked"
                    },
                    style = FilesTypography.headlineMedium,
                    color = colors.ink,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(4.dp))

                if (lockoutSeconds <= 0 || mode == AppLockScreenMode.UNLOCK_BIOMETRIC) {
                    Text(
                        text = if (lockoutSeconds > 0) {
                            "Too many attempts · Try again in ${lockoutSeconds}s"
                        } else {
                            statusMessage
                        },
                        style = FilesTypography.bodyMedium,
                        color = if (isErrorState || lockoutSeconds > 0) colors.danger else colors.mute,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(Modifier.height(14.dp))

                if (isPinConfigured == null) {
                    Spacer(Modifier.height(24.dp))
                } else {
                    when (mode) {
                        AppLockScreenMode.UNLOCK_BIOMETRIC -> {
                            BiometricFingerprintButton(
                                enabled = lockoutSeconds <= 0 && !isBusy,
                                onClick = { triggerAppLockBiometrics() }
                            )

                            FilesPillButton(
                                text = "Use PIN instead",
                                style = PillButtonStyle.GHOST,
                                onClick = {
                                    pinInput = ""
                                    isErrorState = false
                                    statusMessage = "Authenticate to view your files"
                                    mode = AppLockScreenMode.UNLOCK_PIN
                                }
                            )
                        }

                        AppLockScreenMode.UNLOCK_PIN -> {
                            PinDotsAndPad(
                                pin = pinInput,
                                onPinChange = {
                                    pinInput = it
                                    if (isErrorState) {
                                        isErrorState = false
                                        statusMessage = "Authenticate to view your files"
                                    }
                                },
                                submitLabel = "Unlock",
                                shakeTrigger = shakeCounter,
                                lockoutRemainingSeconds = lockoutSeconds,
                                isBusy = isBusy,
                                isError = isErrorState,
                                showBiometricKey = hasStrongBiometric && lockoutSeconds <= 0,
                                onBiometricClick = {
                                    pinInput = ""
                                    isErrorState = false
                                    statusMessage = "Authenticate to view your files"
                                    mode = AppLockScreenMode.UNLOCK_BIOMETRIC
                                    triggerAppLockBiometrics()
                                },
                                onSubmit = { enteredPin ->
                                    scope.launch {
                                        isBusy = true
                                        val res = vaultRepository.verifyPinForAppLock(enteredPin)
                                        isBusy = false
                                        when (res) {
                                            is AppResult.Success -> {
                                                clearSensitiveBuffers()
                                                onUnlocked()
                                            }
                                            is AppResult.Error -> {
                                                pinInput = ""
                                                isErrorState = true
                                                statusMessage = res.message
                                                shakeCounter++
                                            }
                                        }
                                    }
                                }
                            )

                            if (hasStrongBiometric && lockoutSeconds <= 0) {
                                Spacer(Modifier.height(8.dp))
                                FilesPillButton(
                                    text = "Use biometrics",
                                    style = PillButtonStyle.GHOST,
                                    enabled = !isBusy,
                                    onClick = {
                                        pinInput = ""
                                        isErrorState = false
                                        statusMessage = "Authenticate to view your files"
                                        mode = AppLockScreenMode.UNLOCK_BIOMETRIC
                                        triggerAppLockBiometrics()
                                    }
                                )
                            }
                        }

                        AppLockScreenMode.SETUP_CREATE -> {
                            PinDotsAndPad(
                                pin = pinInput,
                                onPinChange = {
                                    pinInput = it
                                    if (isErrorState) {
                                        isErrorState = false
                                        statusMessage = "Create a 4 to 8 digit PIN to finish setting up App lock."
                                    }
                                },
                                submitLabel = "Continue",
                                shakeTrigger = shakeCounter,
                                isBusy = isBusy,
                                isError = isErrorState,
                                onSubmit = { entered ->
                                    firstSetupPin = entered
                                    pinInput = ""
                                    isErrorState = false
                                    statusMessage = "Enter your new PIN again to confirm."
                                    mode = AppLockScreenMode.SETUP_CONFIRM
                                }
                            )
                        }

                        AppLockScreenMode.SETUP_CONFIRM -> {
                            PinDotsAndPad(
                                pin = pinInput,
                                onPinChange = {
                                    pinInput = it
                                    if (isErrorState) isErrorState = false
                                },
                                submitLabel = "Save PIN & unlock",
                                expectedLength = firstSetupPin.length.coerceAtLeast(MIN_VAULT_PIN_LENGTH),
                                shakeTrigger = shakeCounter,
                                isBusy = isBusy,
                                isError = isErrorState,
                                onSubmit = { confirmed ->
                                    if (confirmed != firstSetupPin) {
                                        firstSetupPin = ""
                                        pinInput = ""
                                        isErrorState = true
                                        statusMessage = "PINs didn’t match. Choose a 4 to 8 digit PIN."
                                        shakeCounter++
                                        mode = AppLockScreenMode.SETUP_CREATE
                                    } else {
                                        scope.launch {
                                            isBusy = true
                                            val result = vaultRepository.setupPin(confirmed)
                                            isBusy = false
                                            when (result) {
                                                is AppResult.Success -> {
                                                    // setupPin unlocks the vault master key; lock vault RAM key
                                                    // since user only authenticated App Lock, not Vault screen
                                                    vaultRepository.lockVault()
                                                    clearSensitiveBuffers()
                                                    onUnlocked()
                                                }
                                                is AppResult.Error -> {
                                                    firstSetupPin = ""
                                                    pinInput = ""
                                                    isErrorState = true
                                                    statusMessage = result.message
                                                    shakeCounter++
                                                    mode = AppLockScreenMode.SETUP_CREATE
                                                }
                                            }
                                        }
                                    }
                                }
                            )

                            Spacer(Modifier.height(10.dp))
                            FilesPillButton(
                                text = "Back",
                                style = PillButtonStyle.GHOST,
                                enabled = !isBusy,
                                onClick = {
                                    firstSetupPin = ""
                                    pinInput = ""
                                    isErrorState = false
                                    statusMessage = "Create a 4 to 8 digit PIN to finish setting up App lock."
                                    mode = AppLockScreenMode.SETUP_CREATE
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
