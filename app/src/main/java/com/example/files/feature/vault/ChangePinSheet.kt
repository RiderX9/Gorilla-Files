package com.example.files.feature.vault

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.AppResult
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.PillButtonStyle
import com.example.files.domain.repository.VaultRepository
import kotlinx.coroutines.launch

private enum class ChangePinStep {
    CURRENT_PIN,
    NEW_PIN,
    CONFIRM_PIN
}

/**
 * 3-step PIN rotation bottom sheet matching `startChange()` in `files-home.html` and Prompt Section 1.8 / 0.8:
 * 1. Enter current PIN (if already configured; skipped on first-time setup).
 * 2. Enter new 4–8 digit PIN.
 * 3. Confirm new PIN -> re-wraps the Vault Master Key via [VaultRepository.changePin] (or [VaultRepository.setupPin]).
 */
@Composable
fun ChangePinSheet(
    visible: Boolean,
    vaultRepository: VaultRepository,
    onDismissRequest: () -> Unit,
    onSuccess: () -> Unit,
    modifier: Modifier = Modifier,
    onMessage: ((String) -> Unit)? = null
) {
    val colors = FilesTheme.colors
    val scope = rememberCoroutineScope()

    val isPinConfigured by vaultRepository.isPinConfigured.collectAsStateWithLifecycle(initialValue = null)
    val lockoutSeconds by vaultRepository.lockoutRemainingSeconds.collectAsStateWithLifecycle()

    var isInitialSetupFlow by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(ChangePinStep.CURRENT_PIN) }
    var pinInput by remember { mutableStateOf("") }
    var verifiedCurrentPin by remember { mutableStateOf("") }
    var candidateNewPin by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf("") }
    var isErrorState by remember { mutableStateOf(false) }
    var shakeCounter by remember { mutableIntStateOf(0) }
    var isBusy by remember { mutableStateOf(false) }
    var flowInitializedForOpen by remember { mutableStateOf(false) }

    fun clearSensitiveBuffers() {
        pinInput = ""
        verifiedCurrentPin = ""
        candidateNewPin = ""
        isErrorState = false
        isBusy = false
    }

    LaunchedEffect(visible, isPinConfigured) {
        if (!visible) {
            clearSensitiveBuffers()
            flowInitializedForOpen = false
            return@LaunchedEffect
        }
        if (flowInitializedForOpen) return@LaunchedEffect
        val configured = isPinConfigured ?: return@LaunchedEffect
        flowInitializedForOpen = true
        clearSensitiveBuffers()
        if (configured) {
            isInitialSetupFlow = false
            step = ChangePinStep.CURRENT_PIN
            statusMessage = "Enter your current 4 to 8 digit PIN."
        } else {
            isInitialSetupFlow = true
            step = ChangePinStep.NEW_PIN
            statusMessage = "Choose a 4 to 8 digit PIN."
        }
    }

    FilesBottomSheet(
        visible = visible,
        onDismissRequest = {
            clearSensitiveBuffers()
            onDismissRequest()
        },
        centerContent = true,
        modifier = modifier
    ) {
        if (isPinConfigured == null) {
            Spacer(Modifier.height(24.dp))
            Text(
                text = "Loading security settings…",
                style = FilesTypography.bodyMedium,
                color = colors.mute
            )
            Spacer(Modifier.height(24.dp))
        } else {
            val titleText = when (step) {
                ChangePinStep.CURRENT_PIN -> "Current PIN"
                ChangePinStep.NEW_PIN -> if (isInitialSetupFlow) "Create PIN" else "New PIN"
                ChangePinStep.CONFIRM_PIN -> if (isInitialSetupFlow) "Confirm PIN" else "Confirm new PIN"
            }

            val submitLabel = when (step) {
                ChangePinStep.CURRENT_PIN -> "Continue"
                ChangePinStep.NEW_PIN -> "Continue"
                ChangePinStep.CONFIRM_PIN -> if (isInitialSetupFlow) "Save PIN" else "Change PIN"
            }

            Text(
                text = titleText,
                style = FilesTypography.titleLarge,
                color = colors.ink,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            if (lockoutSeconds <= 0) {
                Text(
                    text = statusMessage,
                    style = FilesTypography.bodyMedium,
                    color = if (isErrorState) colors.danger else colors.mute,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
            Spacer(Modifier.height(6.dp))

            PinDotsAndPad(
                pin = pinInput,
                onPinChange = { updated ->
                    pinInput = updated
                    if (isErrorState) {
                        isErrorState = false
                        statusMessage = when (step) {
                            ChangePinStep.CURRENT_PIN -> "Enter your current 4 to 8 digit PIN."
                            ChangePinStep.NEW_PIN -> "Choose a 4 to 8 digit PIN."
                            ChangePinStep.CONFIRM_PIN -> "Enter the new PIN again."
                        }
                    }
                },
                submitLabel = submitLabel,
                expectedLength = if (step == ChangePinStep.CONFIRM_PIN) {
                    candidateNewPin.length.coerceAtLeast(MIN_VAULT_PIN_LENGTH)
                } else {
                    MIN_VAULT_PIN_LENGTH
                },
                shakeTrigger = shakeCounter,
                lockoutRemainingSeconds = lockoutSeconds,
                isBusy = isBusy,
                isError = isErrorState,
                onSubmit = { entered ->
                    when (step) {
                        ChangePinStep.CURRENT_PIN -> {
                            scope.launch {
                                isBusy = true
                                val verifyRes = vaultRepository.verifyPinForAppLock(entered)
                                isBusy = false
                                when (verifyRes) {
                                    is AppResult.Success -> {
                                        verifiedCurrentPin = entered
                                        pinInput = ""
                                        isErrorState = false
                                        statusMessage = "Choose a new 4 to 8 digit PIN."
                                        step = ChangePinStep.NEW_PIN
                                    }
                                    is AppResult.Error -> {
                                        pinInput = ""
                                        isErrorState = true
                                        statusMessage = verifyRes.message
                                        shakeCounter++
                                    }
                                }
                            }
                        }

                        ChangePinStep.NEW_PIN -> {
                            candidateNewPin = entered
                            pinInput = ""
                            isErrorState = false
                            statusMessage = "Enter the new PIN again."
                            step = ChangePinStep.CONFIRM_PIN
                        }

                        ChangePinStep.CONFIRM_PIN -> {
                            if (entered != candidateNewPin) {
                                candidateNewPin = ""
                                pinInput = ""
                                isErrorState = true
                                statusMessage = "PINs didn’t match. Try again."
                                shakeCounter++
                                step = ChangePinStep.NEW_PIN
                            } else {
                                scope.launch {
                                    isBusy = true
                                    val result = if (isInitialSetupFlow) {
                                        vaultRepository.setupPin(entered)
                                    } else {
                                        vaultRepository.changePin(verifiedCurrentPin, entered)
                                    }
                                    isBusy = false
                                    when (result) {
                                        is AppResult.Success -> {
                                            val toastText = if (isInitialSetupFlow) "PIN created" else "PIN changed"
                                            clearSensitiveBuffers()
                                            onMessage?.invoke(toastText)
                                            onDismissRequest()
                                            onSuccess()
                                        }
                                        is AppResult.Error -> {
                                            pinInput = ""
                                            candidateNewPin = ""
                                            isErrorState = true
                                            statusMessage = result.message
                                            shakeCounter++
                                            if (!isInitialSetupFlow &&
                                                result.message.contains("Current PIN", ignoreCase = true)
                                            ) {
                                                verifiedCurrentPin = ""
                                                step = ChangePinStep.CURRENT_PIN
                                            } else {
                                                step = ChangePinStep.NEW_PIN
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            )

            Spacer(Modifier.height(8.dp))
            FilesPillButton(
                text = if (step == ChangePinStep.CONFIRM_PIN) {
                    stringResource(R.string.cd_back)
                } else {
                    stringResource(R.string.action_cancel)
                },
                style = PillButtonStyle.GHOST,
                enabled = !isBusy,
                modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth(),
                onClick = {
                    if (step == ChangePinStep.CONFIRM_PIN) {
                        candidateNewPin = ""
                        pinInput = ""
                        isErrorState = false
                        statusMessage = "Choose a 4 to 8 digit PIN."
                        step = ChangePinStep.NEW_PIN
                    } else {
                        clearSensitiveBuffers()
                        onDismissRequest()
                    }
                }
            )
        }
    }
}
