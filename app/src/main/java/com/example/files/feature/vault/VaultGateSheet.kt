package com.example.files.feature.vault

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.files.R
import com.example.files.core.common.AppResult
import com.example.files.core.designsystem.*
import com.example.files.core.designsystem.component.FilesBottomSheet
import com.example.files.core.designsystem.component.FilesPillButton
import com.example.files.core.designsystem.component.PillButtonStyle
import com.example.files.domain.model.VaultUnlockMethod
import com.example.files.domain.repository.VaultRepository
import kotlinx.coroutines.launch

const val MIN_VAULT_PIN_LENGTH = 4
const val MAX_VAULT_PIN_LENGTH = 8

fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

fun Context.findFragmentActivity(): FragmentActivity? {
    if (this is FragmentActivity) return this
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is FragmentActivity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

fun canAuthenticateStrongBiometrics(context: Context): Boolean =
    runCatching {
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }.getOrDefault(false)

/**
 * Launches a hardware-backed [BiometricPrompt] bound to [activity] using [cryptoObject]
 * to unwrap the Vault Master Key.
 */
fun launchCryptoBiometricPrompt(
    activity: FragmentActivity,
    title: String,
    subtitle: String,
    negativeButtonText: String,
    cryptoObject: BiometricPrompt.CryptoObject,
    onSuccess: (BiometricPrompt.AuthenticationResult) -> Unit,
    onUsePinClicked: () -> Unit,
    onCanceled: () -> Unit,
    onErrorMessage: (String, Boolean) -> Unit
) {
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess(result)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                when (errorCode) {
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON -> onUsePinClicked()
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_CANCELED -> onCanceled()
                    BiometricPrompt.ERROR_LOCKOUT,
                    BiometricPrompt.ERROR_LOCKOUT_PERMANENT ->
                        onErrorMessage(errString.toString().ifBlank { "Biometrics locked. Enter your PIN." }, true)
                    else ->
                        onErrorMessage(errString.toString().ifBlank { "Biometric authentication unavailable. Enter your PIN." }, true)
                }
            }

            override fun onAuthenticationFailed() {
                onErrorMessage("Not recognized. Try again or use PIN.", false)
            }
        }
    )

    val promptInfo = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setNegativeButtonText(negativeButtonText)
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .setConfirmationRequired(false)
        .build()

    runCatching {
        prompt.authenticate(promptInfo, cryptoObject)
    }.onFailure {
        onErrorMessage("Biometric prompt unavailable. Enter your PIN.", true)
    }
}

/**
 * Launches a strong-biometric [BiometricPrompt] bound to [activity] for App Lock verification
 * (without unwrapping the Vault Master Key in RAM).
 */
fun launchAppLockBiometricPrompt(
    activity: FragmentActivity,
    title: String,
    subtitle: String,
    negativeButtonText: String,
    onSuccess: () -> Unit,
    onUsePinClicked: () -> Unit,
    onCanceled: () -> Unit,
    onErrorMessage: (String, Boolean) -> Unit
) {
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                when (errorCode) {
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON -> onUsePinClicked()
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_CANCELED -> onCanceled()
                    BiometricPrompt.ERROR_LOCKOUT,
                    BiometricPrompt.ERROR_LOCKOUT_PERMANENT ->
                        onErrorMessage(errString.toString().ifBlank { "Biometrics locked. Enter your PIN." }, true)
                    else ->
                        onErrorMessage(errString.toString().ifBlank { "Biometric authentication unavailable. Enter your PIN." }, true)
                }
            }

            override fun onAuthenticationFailed() {
                onErrorMessage("Not recognized. Try again or use PIN.", false)
            }
        }
    )

    val promptInfo = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setNegativeButtonText(negativeButtonText)
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .setConfirmationRequired(false)
        .build()

    runCatching {
        prompt.authenticate(promptInfo)
    }.onFailure {
        onErrorMessage("Biometric prompt unavailable. Enter your PIN.", true)
    }
}

/**
 * Circular `.fp` biometric trigger button matching `files-home.html` (84dp circle, 2dp accent border).
 */
@Composable
fun BiometricFingerprintButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    contentDescriptionText: String = "Unlock with biometrics",
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) 0.95f else 1f, label = "fpBtnScale")

    Box(
        modifier = modifier
            .padding(top = 10.dp, bottom = 18.dp)
            .size(84.dp)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(FilesShapes.Pill)
            .border(2.dp, colors.accent, FilesShapes.Pill)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = FilesIcons.Fingerprint,
            contentDescription = contentDescriptionText,
            tint = colors.accent,
            modifier = Modifier.size(40.dp)
        )
    }
}

/**
 * `.dots` PIN progress indicator (4 to 8 dots) with horizontal shake `Animatable` + haptic feedback
 * when an incorrect PIN is submitted.
 */
@Composable
fun PinDotsIndicator(
    pinLength: Int,
    shakeTrigger: Int,
    expectedLength: Int = MIN_VAULT_PIN_LENGTH,
    isError: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val reducedMotion = rememberReducedMotion()
    val haptics = rememberHaptics()
    val shakeOffset = remember { Animatable(0f) }

    LaunchedEffect(shakeTrigger) {
        if (shakeTrigger > 0) {
            haptics.confirmDestructive()
            if (!reducedMotion) {
                val keyframes = floatArrayOf(-14f, 14f, -10f, 10f, -6f, 6f, 0f)
                for (target in keyframes) {
                    shakeOffset.animateTo(target, tween(durationMillis = 52))
                }
            } else {
                shakeOffset.snapTo(0f)
            }
        }
    }

    val visibleDots = maxOf(MIN_VAULT_PIN_LENGTH, expectedLength, pinLength)
        .coerceIn(MIN_VAULT_PIN_LENGTH, MAX_VAULT_PIN_LENGTH)
    val dotSpacing by animateDpAsState(
        targetValue = if (visibleDots > 6) 12.dp else 16.dp,
        animationSpec = tween(150),
        label = "dotSpacing"
    )

    Row(
        modifier = modifier
            .padding(top = 4.dp, bottom = 18.dp)
            .graphicsLayer {
                translationX = shakeOffset.value.dp.toPx()
            }
            .semantics {
                contentDescription = "$pinLength digits entered"
            },
        horizontalArrangement = Arrangement.spacedBy(dotSpacing, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (index in 0 until visibleDots) {
            val filled = index < pinLength
            val fillColor by animateColorAsState(
                targetValue = when {
                    isError && filled -> colors.danger
                    filled -> colors.accent
                    else -> Color.Transparent
                },
                animationSpec = tween(140),
                label = "dotFill_$index"
            )
            val borderColor by animateColorAsState(
                targetValue = when {
                    isError -> colors.danger
                    filled -> colors.accent
                    else -> colors.mute
                },
                animationSpec = tween(140),
                label = "dotBorder_$index"
            )
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(FilesShapes.Pill)
                    .background(fillColor)
                    .border(2.dp, borderColor, FilesShapes.Pill)
            )
        }
    }
}

/**
 * Reusable `.dots` + `.pad` 3×4 numeric keypad supporting 4–8 digit PINs, optional biometric key,
 * hardware keyboard digit/backspace/enter input, lockout countdown disabling, and primary action button.
 */
@Composable
fun PinDotsAndPad(
    pin: String,
    onPinChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    submitLabel: String,
    shakeTrigger: Int,
    modifier: Modifier = Modifier,
    expectedLength: Int = MIN_VAULT_PIN_LENGTH,
    lockoutRemainingSeconds: Int = 0,
    isBusy: Boolean = false,
    isError: Boolean = false,
    showBiometricKey: Boolean = false,
    onBiometricClick: (() -> Unit)? = null
) {
    val colors = FilesTheme.colors
    val haptics = rememberHaptics()
    val focusRequester = remember { FocusRequester() }
    val keypadEnabled = lockoutRemainingSeconds <= 0 && !isBusy
    val canSubmit = keypadEnabled && pin.length in MIN_VAULT_PIN_LENGTH..MAX_VAULT_PIN_LENGTH

    LaunchedEffect(lockoutRemainingSeconds) {
        if (lockoutRemainingSeconds > 0 && pin.isNotEmpty()) {
            onPinChange("")
        }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    fun appendDigit(digit: Char) {
        if (!keypadEnabled) return
        if (pin.length < MAX_VAULT_PIN_LENGTH) {
            haptics.selectionTick()
            onPinChange(pin + digit)
        }
    }

    fun deleteLastDigit() {
        if (!keypadEnabled || pin.isEmpty()) return
        haptics.selectionTick()
        onPinChange(pin.dropLast(1))
    }

    Column(
        modifier = modifier
            .widthIn(max = 300.dp)
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val ch = event.utf16CodePoint.toChar()
                when {
                    ch in '0'..'9' -> {
                        appendDigit(ch)
                        true
                    }
                    event.key == Key.Backspace -> {
                        deleteLastDigit()
                        true
                    }
                    event.key == Key.Enter || event.key == Key.NumPadEnter -> {
                        if (canSubmit) onSubmit(pin)
                        true
                    }
                    else -> false
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (lockoutRemainingSeconds > 0) {
            Text(
                text = "Too many attempts · Try again in ${lockoutRemainingSeconds}s",
                style = FilesTypography.labelLarge,
                color = colors.danger,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 10.dp)
            )
        }

        PinDotsIndicator(
            pinLength = pin.length,
            shakeTrigger = shakeTrigger,
            expectedLength = expectedLength,
            isError = isError || lockoutRemainingSeconds > 0
        )

        // 3×4 `.pad` grid
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val digitRows = listOf(
                listOf('1', '2', '3'),
                listOf('4', '5', '6'),
                listOf('7', '8', '9')
            )
            digitRows.forEach { rowDigits ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowDigits.forEach { digit ->
                        PadDigitButton(
                            label = digit.toString(),
                            enabled = keypadEnabled && pin.length < MAX_VAULT_PIN_LENGTH,
                            onClick = { appendDigit(digit) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Bottom row: [Biometric or Empty] | [0] | [⌫]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showBiometricKey && onBiometricClick != null) {
                    PadIconButton(
                        icon = FilesIcons.Fingerprint,
                        contentDescription = "Unlock with biometrics",
                        tint = colors.accent,
                        enabled = keypadEnabled,
                        onClick = onBiometricClick,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Spacer(
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                    )
                }

                PadDigitButton(
                    label = "0",
                    enabled = keypadEnabled && pin.length < MAX_VAULT_PIN_LENGTH,
                    onClick = { appendDigit('0') },
                    modifier = Modifier.weight(1f)
                )

                PadBackspaceButton(
                    enabled = keypadEnabled && pin.isNotEmpty(),
                    onClick = ::deleteLastDigit,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        FilesPillButton(
            text = submitLabel,
            enabled = canSubmit,
            style = PillButtonStyle.ACCENT,
            onClick = { if (canSubmit) onSubmit(pin) }
        )
    }
}

@Composable
private fun rememberInstantPressed(enabled: Boolean): Pair<Boolean, Modifier> {
    var pressed by remember { mutableStateOf(false) }
    val pressModifier = Modifier.pointerInput(enabled) {
        if (!enabled) {
            pressed = false
            return@pointerInput
        }
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            pressed = true
            try {
                waitForUpOrCancellation()
            } finally {
                pressed = false
            }
        }
    }
    return pressed to pressModifier
}

@Composable
private fun PadDigitButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val (pressed, instantPressModifier) = rememberInstantPressed(enabled)
    val bgColor by animateColorAsState(
        targetValue = if (pressed && enabled) colors.line else colors.track,
        animationSpec = tween(90),
        label = "padKeyBg_$label"
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "padKeyScale_$label"
    )

    Box(
        modifier = modifier
            .then(instantPressModifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(56.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(FilesShapes.Pill)
            .background(bgColor)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = FilesTypography.titleLarge.copy(
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = colors.ink
        )
    }
}

@Composable
private fun PadBackspaceButton(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val (pressed, instantPressModifier) = rememberInstantPressed(enabled)
    val bgColor by animateColorAsState(
        targetValue = if (pressed && enabled) colors.line else colors.track,
        animationSpec = tween(90),
        label = "padBackspaceBg"
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "padBackspaceScale"
    )

    Box(
        modifier = modifier
            .then(instantPressModifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(56.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(FilesShapes.Pill)
            .background(bgColor)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .semantics {
                contentDescription = "Backspace"
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "\u232B",
            style = FilesTypography.titleLarge.copy(
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = colors.ink
        )
    }
}

@Composable
private fun PadIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val (pressed, instantPressModifier) = rememberInstantPressed(enabled)
    val bgColor by animateColorAsState(
        targetValue = if (pressed && enabled) colors.line else colors.track,
        animationSpec = tween(90),
        label = "padIconBg"
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "padIconScale"
    )

    Box(
        modifier = modifier
            .then(instantPressModifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(56.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(FilesShapes.Pill)
            .background(bgColor)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
    }
}

private enum class VaultGateMode {
    SETUP_CREATE,
    SETUP_CONFIRM,
    UNLOCK_BIOMETRIC,
    UNLOCK_PIN
}

/**
 * Bottom sheet gate for unlocking or initializing the Private Vault, matching `openVaultGate()`,
 * `bioHTML()`, and `pinHTML()` in `files-home.html` with real PBKDF2 + Android Keystore CryptoObject.
 */
@Composable
fun VaultGateSheet(
    visible: Boolean,
    vaultRepository: VaultRepository,
    unlockMethod: VaultUnlockMethod = VaultUnlockMethod.BIOMETRIC,
    onUnlocked: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    val context = LocalContext.current
    val fragmentActivity = (context as? FragmentActivity) ?: remember(context) { context.findFragmentActivity() }
    val scope = rememberCoroutineScope()

    val isPinConfigured by vaultRepository.isPinConfigured.collectAsStateWithLifecycle(initialValue = null)
    val lockoutSeconds by vaultRepository.lockoutRemainingSeconds.collectAsStateWithLifecycle()

    val hasStrongBiometric = remember(context, visible) {
        fragmentActivity != null && canAuthenticateStrongBiometrics(context)
    }

    var mode by remember { mutableStateOf(VaultGateMode.UNLOCK_PIN) }
    var pinInput by remember { mutableStateOf("") }
    var firstSetupPin by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf("") }
    var isErrorState by remember { mutableStateOf(false) }
    var shakeCounter by remember { mutableIntStateOf(0) }
    var isBusy by remember { mutableStateOf(false) }

    fun resetSensitiveState() {
        pinInput = ""
        firstSetupPin = ""
        isErrorState = false
        isBusy = false
    }

    fun triggerBiometricUnlock() {
        val hostActivity = fragmentActivity
        if (hostActivity == null || !canAuthenticateStrongBiometrics(context)) {
            mode = VaultGateMode.UNLOCK_PIN
            statusMessage = "Biometric hardware unavailable · Enter your PIN."
            isErrorState = false
            return
        }
        if (lockoutSeconds > 0) {
            mode = VaultGateMode.UNLOCK_PIN
            return
        }
        isBusy = true
        scope.launch {
            val cryptoObject = vaultRepository.createBiometricCipherForUnlock()
            isBusy = false
            if (cryptoObject == null) {
                mode = VaultGateMode.UNLOCK_PIN
                pinInput = ""
                statusMessage = "Unlock once with your PIN to enable biometric access."
                isErrorState = false
                return@launch
            }
            launchCryptoBiometricPrompt(
                activity = hostActivity,
                title = "Unlock private vault",
                subtitle = "Use your fingerprint or face to continue.",
                negativeButtonText = "Use PIN instead",
                cryptoObject = cryptoObject,
                onSuccess = { authResult ->
                    scope.launch {
                        isBusy = true
                        val res = vaultRepository.unlockWithBiometricResult(authResult)
                        isBusy = false
                        when (res) {
                            is AppResult.Success -> {
                                resetSensitiveState()
                                onUnlocked()
                            }
                            is AppResult.Error -> {
                                mode = VaultGateMode.UNLOCK_PIN
                                pinInput = ""
                                statusMessage = res.message
                                isErrorState = true
                                shakeCounter++
                            }
                        }
                    }
                },
                onUsePinClicked = {
                    mode = VaultGateMode.UNLOCK_PIN
                    pinInput = ""
                    statusMessage = "Enter your 4 to 8 digit PIN"
                    isErrorState = false
                },
                onCanceled = {
                    // Keep gate visible so user can retry biometric or tap "Use PIN instead"
                },
                onErrorMessage = { msg, fallbackToPin ->
                    if (fallbackToPin) {
                        mode = VaultGateMode.UNLOCK_PIN
                        pinInput = ""
                    }
                    statusMessage = msg
                    isErrorState = true
                }
            )
        }
    }

    LaunchedEffect(visible, isPinConfigured) {
        if (!visible) {
            resetSensitiveState()
            return@LaunchedEffect
        }
        val configured = isPinConfigured ?: return@LaunchedEffect
        pinInput = ""
        firstSetupPin = ""
        isErrorState = false
        if (!configured) {
            mode = VaultGateMode.SETUP_CREATE
            statusMessage = "Choose a 4 to 8 digit PIN to encrypt your vault."
        } else if (unlockMethod == VaultUnlockMethod.BIOMETRIC && hasStrongBiometric && lockoutSeconds <= 0) {
            mode = VaultGateMode.UNLOCK_BIOMETRIC
            statusMessage = "Use your fingerprint or face to continue."
        } else {
            mode = VaultGateMode.UNLOCK_PIN
            statusMessage = "Enter your 4 to 8 digit PIN"
        }
    }

    FilesBottomSheet(
        visible = visible,
        onDismissRequest = {
            resetSensitiveState()
            onDismissRequest()
        },
        centerContent = true,
        modifier = modifier
    ) {
        if (isPinConfigured == null) {
            Spacer(Modifier.height(24.dp))
            Text(
                text = "Preparing vault…",
                style = FilesTypography.bodyMedium,
                color = colors.mute
            )
            Spacer(Modifier.height(24.dp))
        } else {
            when (mode) {
                VaultGateMode.UNLOCK_BIOMETRIC -> {
                    Text(
                        text = "Unlock private vault",
                        style = FilesTypography.titleLarge,
                        color = colors.ink,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (lockoutSeconds > 0) {
                            "Too many attempts · Try again in ${lockoutSeconds}s"
                        } else {
                            statusMessage.ifBlank { "Use your fingerprint or face to continue." }
                        },
                        style = FilesTypography.bodyMedium,
                        color = if (isErrorState || lockoutSeconds > 0) colors.danger else colors.mute,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )

                    BiometricFingerprintButton(
                        enabled = lockoutSeconds <= 0 && !isBusy,
                        onClick = { triggerBiometricUnlock() }
                    )

                    FilesPillButton(
                        text = "Use PIN instead",
                        style = PillButtonStyle.GHOST,
                        onClick = {
                            pinInput = ""
                            isErrorState = false
                            statusMessage = "Enter your 4 to 8 digit PIN"
                            mode = VaultGateMode.UNLOCK_PIN
                        }
                    )
                }

                VaultGateMode.SETUP_CREATE -> {
                    Text(
                        text = "Set up Private vault",
                        style = FilesTypography.titleLarge,
                        color = colors.ink,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = statusMessage,
                        style = FilesTypography.bodyMedium,
                        color = if (isErrorState) colors.danger else colors.mute,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                    Spacer(Modifier.height(6.dp))

                    PinDotsAndPad(
                        pin = pinInput,
                        onPinChange = {
                            pinInput = it
                            if (isErrorState) isErrorState = false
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
                            mode = VaultGateMode.SETUP_CONFIRM
                        }
                    )

                    Spacer(Modifier.height(8.dp))
                    FilesPillButton(
                        text = stringResource(R.string.action_cancel),
                        style = PillButtonStyle.GHOST,
                        modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth(),
                        onClick = {
                            resetSensitiveState()
                            onDismissRequest()
                        }
                    )
                }

                VaultGateMode.SETUP_CONFIRM -> {
                    Text(
                        text = "Confirm PIN",
                        style = FilesTypography.titleLarge,
                        color = colors.ink,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = statusMessage,
                        style = FilesTypography.bodyMedium,
                        color = if (isErrorState) colors.danger else colors.mute,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                    Spacer(Modifier.height(6.dp))

                    PinDotsAndPad(
                        pin = pinInput,
                        onPinChange = {
                            pinInput = it
                            if (isErrorState) isErrorState = false
                        },
                        submitLabel = "Create vault",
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
                                mode = VaultGateMode.SETUP_CREATE
                            } else {
                                scope.launch {
                                    isBusy = true
                                    val result = vaultRepository.setupPin(confirmed)
                                    isBusy = false
                                    when (result) {
                                        is AppResult.Success -> {
                                            resetSensitiveState()
                                            onUnlocked()
                                        }
                                        is AppResult.Error -> {
                                            firstSetupPin = ""
                                            pinInput = ""
                                            isErrorState = true
                                            statusMessage = result.message
                                            shakeCounter++
                                            mode = VaultGateMode.SETUP_CREATE
                                        }
                                    }
                                }
                            }
                        }
                    )

                    Spacer(Modifier.height(8.dp))
                    FilesPillButton(
                        text = stringResource(R.string.cd_back),
                        style = PillButtonStyle.GHOST,
                        enabled = !isBusy,
                        modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth(),
                        onClick = {
                            firstSetupPin = ""
                            pinInput = ""
                            isErrorState = false
                            statusMessage = "Choose a 4 to 8 digit PIN to encrypt your vault."
                            mode = VaultGateMode.SETUP_CREATE
                        }
                    )
                }

                VaultGateMode.UNLOCK_PIN -> {
                    Text(
                        text = "Enter PIN",
                        style = FilesTypography.titleLarge,
                        color = colors.ink,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    if (lockoutSeconds <= 0) {
                        Text(
                            text = statusMessage.ifBlank { "Enter your 4 to 8 digit PIN" },
                            style = FilesTypography.bodyMedium,
                            color = if (isErrorState) colors.danger else colors.mute,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))

                    PinDotsAndPad(
                        pin = pinInput,
                        onPinChange = {
                            pinInput = it
                            if (isErrorState) {
                                isErrorState = false
                                statusMessage = "Enter your 4 to 8 digit PIN"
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
                            if (unlockMethod == VaultUnlockMethod.BIOMETRIC) {
                                mode = VaultGateMode.UNLOCK_BIOMETRIC
                            }
                            triggerBiometricUnlock()
                        },
                        onSubmit = { enteredPin ->
                            scope.launch {
                                isBusy = true
                                val res = vaultRepository.verifyPinAndUnlock(enteredPin)
                                isBusy = false
                                when (res) {
                                    is AppResult.Success -> {
                                        resetSensitiveState()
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

                    Spacer(Modifier.height(8.dp))
                    FilesPillButton(
                        text = stringResource(R.string.action_cancel),
                        style = PillButtonStyle.GHOST,
                        enabled = !isBusy,
                        modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth(),
                        onClick = {
                            resetSensitiveState()
                            onDismissRequest()
                        }
                    )
                }
            }
        }
    }
}
