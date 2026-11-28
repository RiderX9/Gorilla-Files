package com.example.files.data.crypto

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.files.core.common.AppResult
import com.example.files.core.common.DispatcherProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Arrays
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil

private val Context.vaultSecurityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vault_security"
)

/**
 * Manages the 256-bit Vault Master Key in volatile RAM, dual key wrapping
 * (PIN-derived AES-256-GCM wrap + Android Keystore biometric-bound key wrap),
 * PIN rotation without re-encrypting vault files, and failed-attempt exponential backoff.
 */
@Singleton
class VaultKeyManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: DispatcherProvider
) {
    private object Keys {
        val PIN_HASH_B64 = stringPreferencesKey("pin_hash_b64")
        val PIN_SALT_B64 = stringPreferencesKey("pin_salt_b64")
        val PIN_WRAP_SALT_B64 = stringPreferencesKey("pin_wrap_salt_b64")
        val PIN_WRAPPED_MK_B64 = stringPreferencesKey("pin_wrapped_mk_b64")
        val BIO_WRAPPED_MK_B64 = stringPreferencesKey("bio_wrapped_mk_b64")
        val FAILED_ATTEMPTS = intPreferencesKey("failed_attempts")
        val LOCKOUT_UNTIL_EPOCH_MS = longPreferencesKey("lockout_until_epoch_ms")
        val IMPORT_PUB_KEY_B64 = stringPreferencesKey("import_pub_key_b64")
        val IMPORT_PRIV_KEY_ENC_B64 = stringPreferencesKey("import_priv_key_enc_b64")
    }

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.default)
    private val operationMutex = Mutex()
    private val keyRamLock = Any()

    @Volatile
    private var masterKeyBytes: ByteArray? = null

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val _lockoutRemainingSeconds = MutableStateFlow(0)
    val lockoutRemainingSeconds: StateFlow<Int> = _lockoutRemainingSeconds.asStateFlow()

    private var countdownJob: Job? = null

    val isPinConfigured: Flow<Boolean> = context.vaultSecurityDataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
            !prefs[Keys.PIN_HASH_B64].isNullOrBlank() &&
                !prefs[Keys.PIN_SALT_B64].isNullOrBlank() &&
                !prefs[Keys.PIN_WRAP_SALT_B64].isNullOrBlank() &&
                !prefs[Keys.PIN_WRAPPED_MK_B64].isNullOrBlank()
        }
        .distinctUntilChanged()

    init {
        scope.launch {
            context.vaultSecurityDataStore.data
                .catch { e ->
                    if (e is IOException) emit(emptyPreferences()) else throw e
                }
                .map { prefs -> prefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] ?: 0L }
                .distinctUntilChanged()
                .collect { lockoutUntilMs ->
                    startLockoutCountdown(lockoutUntilMs)
                }
        }
    }

    /**
     * Returns a defensive copy of the unlocked 32-byte Master Key, or `null` if locked.
     * Callers MUST zero their copy (`fill(0)`) in a `finally` block when finished.
     */
    fun getMasterKeyCopy(): ByteArray? = synchronized(keyRamLock) {
        masterKeyBytes?.copyOf()
    }

    /**
     * Zeroes the Master Key in RAM immediately and marks the Vault locked.
     */
    fun lock() {
        synchronized(keyRamLock) {
            masterKeyBytes?.let { Arrays.fill(it, 0.toByte()) }
            masterKeyBytes = null
            _isUnlocked.value = false
        }
    }

    suspend fun setupPin(pin: String): AppResult<Unit> = withContext(dispatchers.default) {
        if (!PinHasher.isValidPinFormat(pin)) {
            return@withContext AppResult.Error("PIN must be 4 to 8 digits.")
        }

        operationMutex.withLock {
            val existingPrefs = readPrefsSnapshot()
            if (!existingPrefs[Keys.PIN_WRAPPED_MK_B64].isNullOrBlank()) {
                return@withLock AppResult.Error("Vault PIN is already configured. Use Change PIN instead.")
            }

            val freshMasterKey = ByteArray(VaultStreamCipher.MASTER_KEY_BYTES)
            SecureRandom().nextBytes(freshMasterKey)

            val pinSalt = PinHasher.generateSalt()
            val wrapSalt = PinHasher.generateSalt()
            val pinHash = PinHasher.hashPin(pin, pinSalt)
            val wrappingKey = PinHasher.deriveWrappingKey(pin, wrapSalt)

            try {
                val pinWrappedBlob = VaultStreamCipher.encryptBytesGcm(
                    keyBytes = wrappingKey,
                    plaintext = freshMasterKey,
                    aad = PIN_WRAP_AAD
                )
                val bioWrappedBlobB64 = tryWrapMasterKeyForBiometric(freshMasterKey)

                withContext(dispatchers.io) {
                    context.vaultSecurityDataStore.edit { prefs ->
                        prefs[Keys.PIN_HASH_B64] = encodeB64(pinHash)
                        prefs[Keys.PIN_SALT_B64] = encodeB64(pinSalt)
                        prefs[Keys.PIN_WRAP_SALT_B64] = encodeB64(wrapSalt)
                        prefs[Keys.PIN_WRAPPED_MK_B64] = encodeB64(pinWrappedBlob)
                        if (bioWrappedBlobB64 != null) {
                            prefs[Keys.BIO_WRAPPED_MK_B64] = bioWrappedBlobB64
                        } else {
                            prefs.remove(Keys.BIO_WRAPPED_MK_B64)
                        }
                        prefs[Keys.FAILED_ATTEMPTS] = 0
                        prefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] = 0L
                    }
                }

                installMasterKeyInRam(freshMasterKey)
                ensureImportKeyPair(freshMasterKey)
                _lockoutRemainingSeconds.value = 0
                AppResult.Success(Unit)
            } catch (e: Exception) {
                AppResult.Error("Failed to initialize Vault encryption key.", e)
            } finally {
                freshMasterKey.fill(0)
                wrappingKey.fill(0)
                pinHash.fill(0)
            }
        }
    }

    suspend fun verifyPinAndUnlock(pin: String): AppResult<Unit> = withContext(dispatchers.default) {
        operationMutex.withLock {
            val prefs = readPrefsSnapshot()
            val remaining = computeRemainingLockoutSeconds(prefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] ?: 0L)
            if (remaining > 0) {
                _lockoutRemainingSeconds.value = remaining
                return@withLock AppResult.Error("Too many failed attempts. Try again in ${remaining}s.")
            }

            val pinHashB64 = prefs[Keys.PIN_HASH_B64]
            val pinSaltB64 = prefs[Keys.PIN_SALT_B64]
            val wrapSaltB64 = prefs[Keys.PIN_WRAP_SALT_B64]
            val wrappedMkB64 = prefs[Keys.PIN_WRAPPED_MK_B64]

            if (pinHashB64.isNullOrBlank() || pinSaltB64.isNullOrBlank() ||
                wrapSaltB64.isNullOrBlank() || wrappedMkB64.isNullOrBlank()
            ) {
                return@withLock AppResult.Error("Vault PIN has not been set up yet.")
            }

            val pinSalt = decodeB64(pinSaltB64)
            val expectedHash = decodeB64(pinHashB64)
            val isMatch = PinHasher.verifyPin(pin, pinSalt, expectedHash)
            expectedHash.fill(0)

            if (!isMatch) {
                val waitSec = recordFailedAttempt(prefs)
                val msg = if (waitSec > 0) {
                    "Incorrect PIN. Locked for ${waitSec}s."
                } else {
                    "Incorrect PIN."
                }
                return@withLock AppResult.Error(msg)
            }

            val wrapSalt = decodeB64(wrapSaltB64)
            val wrappingKey = PinHasher.deriveWrappingKey(pin, wrapSalt)
            var unwrappedMasterKey: ByteArray? = null

            try {
                val wrappedBlob = decodeB64(wrappedMkB64)
                unwrappedMasterKey = VaultStreamCipher.decryptBytesGcm(
                    keyBytes = wrappingKey,
                    ivAndCiphertext = wrappedBlob,
                    aad = PIN_WRAP_AAD
                )
                if (unwrappedMasterKey.size != VaultStreamCipher.MASTER_KEY_BYTES) {
                    return@withLock AppResult.Error("Vault master key integrity check failed.")
                }

                // Refresh biometric wrap if missing or previously invalidated by enrollment changes
                val existingBioWrap = prefs[Keys.BIO_WRAPPED_MK_B64]
                val refreshedBioWrap = if (existingBioWrap.isNullOrBlank() || !isBiometricKeyValid()) {
                    tryWrapMasterKeyForBiometric(unwrappedMasterKey)
                } else {
                    existingBioWrap
                }

                withContext(dispatchers.io) {
                    context.vaultSecurityDataStore.edit { editPrefs ->
                        editPrefs[Keys.FAILED_ATTEMPTS] = 0
                        editPrefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] = 0L
                        if (refreshedBioWrap != null) {
                            editPrefs[Keys.BIO_WRAPPED_MK_B64] = refreshedBioWrap
                        }
                    }
                }

                installMasterKeyInRam(unwrappedMasterKey)
                ensureImportKeyPair(unwrappedMasterKey)
                _lockoutRemainingSeconds.value = 0
                AppResult.Success(Unit)
            } catch (e: Exception) {
                AppResult.Error("Unable to unwrap Vault master key.", e)
            } finally {
                wrappingKey.fill(0)
                unwrappedMasterKey?.fill(0)
            }
        }
    }

    /**
     * Verifies the shared PIN for App Lock without leaving the Vault Master Key unlocked in RAM.
     */
    suspend fun verifyPinForAppLock(pin: String): AppResult<Unit> = withContext(dispatchers.default) {
        operationMutex.withLock {
            val prefs = readPrefsSnapshot()
            val remaining = computeRemainingLockoutSeconds(prefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] ?: 0L)
            if (remaining > 0) {
                _lockoutRemainingSeconds.value = remaining
                return@withLock AppResult.Error("Too many failed attempts. Try again in ${remaining}s.")
            }

            val pinHashB64 = prefs[Keys.PIN_HASH_B64]
            val pinSaltB64 = prefs[Keys.PIN_SALT_B64]
            if (pinHashB64.isNullOrBlank() || pinSaltB64.isNullOrBlank()) {
                return@withLock AppResult.Error("PIN has not been configured.")
            }

            val pinSalt = decodeB64(pinSaltB64)
            val expectedHash = decodeB64(pinHashB64)
            val isMatch = PinHasher.verifyPin(pin, pinSalt, expectedHash)
            expectedHash.fill(0)

            if (!isMatch) {
                val waitSec = recordFailedAttempt(prefs)
                val msg = if (waitSec > 0) {
                    "Incorrect PIN. Locked for ${waitSec}s."
                } else {
                    "Incorrect PIN."
                }
                return@withLock AppResult.Error(msg)
            }

            withContext(dispatchers.io) {
                context.vaultSecurityDataStore.edit { editPrefs ->
                    editPrefs[Keys.FAILED_ATTEMPTS] = 0
                    editPrefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] = 0L
                }
            }
            _lockoutRemainingSeconds.value = 0
            AppResult.Success(Unit)
        }
    }

    /**
     * Prepares a hardware-backed [BiometricPrompt.CryptoObject] in `DECRYPT_MODE` when strong
     * biometrics and a valid biometric-wrapped Master Key blob are available.
     * Gracefully returns `null` (triggering seamless fallback to PIN) if biometrics are not
     * enrolled, if the Keystore key was invalidated by new biometric enrollment, or on emulators
     * without hardware biometric enrollment.
     */
    suspend fun createBiometricCipherForUnlock(): BiometricPrompt.CryptoObject? =
        withContext(dispatchers.io) {
            if (!canUseStrongBiometrics()) return@withContext null

            val prefs = readPrefsSnapshot()
            if (computeRemainingLockoutSeconds(prefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] ?: 0L) > 0) {
                return@withContext null
            }

            var bioWrappedB64 = prefs[Keys.BIO_WRAPPED_MK_B64]
            if (bioWrappedB64.isNullOrBlank()) {
                // If Vault is currently unlocked in RAM, seal biometric wrap on the fly
                val ramKey = getMasterKeyCopy()
                if (ramKey != null) {
                    try {
                        bioWrappedB64 = tryWrapMasterKeyForBiometric(ramKey)
                        if (bioWrappedB64 != null) {
                            context.vaultSecurityDataStore.edit { it[Keys.BIO_WRAPPED_MK_B64] = bioWrappedB64 }
                        }
                    } finally {
                        ramKey.fill(0)
                    }
                }
            }
            if (bioWrappedB64.isNullOrBlank()) return@withContext null

            try {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                val privateKey = keyStore.getKey(KEYSTORE_BIO_ALIAS, null) as? PrivateKey
                    ?: return@withContext null

                val cipher = Cipher.getInstance(RSA_OAEP_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, privateKey)
                BiometricPrompt.CryptoObject(cipher)
            } catch (_: KeyPermanentlyInvalidatedException) {
                invalidateBiometricWrap()
                null
            } catch (_: Exception) {
                null
            }
        }

    suspend fun unlockWithBiometricResult(
        result: BiometricPrompt.AuthenticationResult
    ): AppResult<Unit> = withContext(dispatchers.default) {
        operationMutex.withLock {
            val prefs = readPrefsSnapshot()
            val remaining = computeRemainingLockoutSeconds(prefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] ?: 0L)
            if (remaining > 0) {
                _lockoutRemainingSeconds.value = remaining
                return@withLock AppResult.Error("Too many failed attempts. Try again in ${remaining}s.")
            }

            val bioWrappedB64 = prefs[Keys.BIO_WRAPPED_MK_B64]
                ?: return@withLock AppResult.Error("Biometric key enrollment required. Unlock once with your PIN.")

            val unlockedCipher = result.cryptoObject?.cipher
                ?: return@withLock AppResult.Error("Biometric cryptographic session missing. Please enter your PIN.")

            var unwrappedMasterKey: ByteArray? = null
            try {
                val wrappedBytes = decodeB64(bioWrappedB64)
                unwrappedMasterKey = unlockedCipher.doFinal(wrappedBytes)
                if (unwrappedMasterKey.size != VaultStreamCipher.MASTER_KEY_BYTES) {
                    return@withLock AppResult.Error("Vault key verification failed. Please use your PIN.")
                }

                withContext(dispatchers.io) {
                    context.vaultSecurityDataStore.edit { editPrefs ->
                        editPrefs[Keys.FAILED_ATTEMPTS] = 0
                        editPrefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] = 0L
                    }
                }
                installMasterKeyInRam(unwrappedMasterKey)
                ensureImportKeyPair(unwrappedMasterKey)
                _lockoutRemainingSeconds.value = 0
                AppResult.Success(Unit)
            } catch (e: KeyPermanentlyInvalidatedException) {
                invalidateBiometricWrap()
                AppResult.Error("Biometrics changed on this device. Unlock once with your PIN to re-enable.", e)
            } catch (e: Exception) {
                AppResult.Error("Biometric decryption failed. Please unlock with your PIN.", e)
            } finally {
                unwrappedMasterKey?.fill(0)
            }
        }
    }

    /**
     * Verifies [currentPin], unwraps the 32-byte Master Key, generates fresh salts,
     * and re-wraps the identical Master Key under [newPin] without modifying encrypted vault files.
     */
    suspend fun changePin(currentPin: String, newPin: String): AppResult<Unit> =
        withContext(dispatchers.default) {
            if (!PinHasher.isValidPinFormat(newPin)) {
                return@withContext AppResult.Error("New PIN must be 4 to 8 digits.")
            }

            operationMutex.withLock {
                val prefs = readPrefsSnapshot()
                val remaining = computeRemainingLockoutSeconds(prefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] ?: 0L)
                if (remaining > 0) {
                    _lockoutRemainingSeconds.value = remaining
                    return@withLock AppResult.Error("Too many failed attempts. Try again in ${remaining}s.")
                }

                val pinHashB64 = prefs[Keys.PIN_HASH_B64]
                val pinSaltB64 = prefs[Keys.PIN_SALT_B64]
                val oldWrapSaltB64 = prefs[Keys.PIN_WRAP_SALT_B64]
                val oldWrappedMkB64 = prefs[Keys.PIN_WRAPPED_MK_B64]

                if (pinHashB64.isNullOrBlank() || pinSaltB64.isNullOrBlank() ||
                    oldWrapSaltB64.isNullOrBlank() || oldWrappedMkB64.isNullOrBlank()
                ) {
                    return@withLock AppResult.Error("Vault PIN has not been configured yet.")
                }

                val oldSalt = decodeB64(pinSaltB64)
                val expectedHash = decodeB64(pinHashB64)
                val isMatch = PinHasher.verifyPin(currentPin, oldSalt, expectedHash)
                expectedHash.fill(0)

                if (!isMatch) {
                    val waitSec = recordFailedAttempt(prefs)
                    val msg = if (waitSec > 0) {
                        "Current PIN is incorrect. Locked for ${waitSec}s."
                    } else {
                        "Current PIN is incorrect."
                    }
                    return@withLock AppResult.Error(msg)
                }

                val oldWrapSalt = decodeB64(oldWrapSaltB64)
                val oldWrappingKey = PinHasher.deriveWrappingKey(currentPin, oldWrapSalt)
                var masterKey: ByteArray? = null
                var newWrappingKey: ByteArray? = null
                var newPinHash: ByteArray? = null

                try {
                    masterKey = VaultStreamCipher.decryptBytesGcm(
                        keyBytes = oldWrappingKey,
                        ivAndCiphertext = decodeB64(oldWrappedMkB64),
                        aad = PIN_WRAP_AAD
                    )
                    if (masterKey.size != VaultStreamCipher.MASTER_KEY_BYTES) {
                        return@withLock AppResult.Error("Vault master key integrity check failed.")
                    }

                    val newPinSalt = PinHasher.generateSalt()
                    val newWrapSalt = PinHasher.generateSalt()
                    newPinHash = PinHasher.hashPin(newPin, newPinSalt)
                    newWrappingKey = PinHasher.deriveWrappingKey(newPin, newWrapSalt)

                    val newPinWrappedBlob = VaultStreamCipher.encryptBytesGcm(
                        keyBytes = newWrappingKey,
                        plaintext = masterKey,
                        aad = PIN_WRAP_AAD
                    )
                    val bioWrappedBlobB64 = tryWrapMasterKeyForBiometric(masterKey)
                        ?: prefs[Keys.BIO_WRAPPED_MK_B64]

                    withContext(dispatchers.io) {
                        context.vaultSecurityDataStore.edit { editPrefs ->
                            editPrefs[Keys.PIN_HASH_B64] = encodeB64(newPinHash)
                            editPrefs[Keys.PIN_SALT_B64] = encodeB64(newPinSalt)
                            editPrefs[Keys.PIN_WRAP_SALT_B64] = encodeB64(newWrapSalt)
                            editPrefs[Keys.PIN_WRAPPED_MK_B64] = encodeB64(newPinWrappedBlob)
                            if (bioWrappedBlobB64 != null) {
                                editPrefs[Keys.BIO_WRAPPED_MK_B64] = bioWrappedBlobB64
                            }
                            editPrefs[Keys.FAILED_ATTEMPTS] = 0
                            editPrefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] = 0L
                        }
                    }

                    if (_isUnlocked.value) {
                        installMasterKeyInRam(masterKey)
                    }
                    _lockoutRemainingSeconds.value = 0
                    AppResult.Success(Unit)
                } catch (e: Exception) {
                    AppResult.Error("Failed to re-wrap Vault key with new PIN.", e)
                } finally {
                    oldWrappingKey.fill(0)
                    newWrappingKey?.fill(0)
                    newPinHash?.fill(0)
                    masterKey?.fill(0)
                }
            }
        }

    private fun installMasterKeyInRam(sourceKey: ByteArray) {
        synchronized(keyRamLock) {
            masterKeyBytes?.let { Arrays.fill(it, 0.toByte()) }
            masterKeyBytes = sourceKey.copyOf()
            _isUnlocked.value = true
        }
    }

    private suspend fun readPrefsSnapshot(): Preferences = withContext(dispatchers.io) {
        context.vaultSecurityDataStore.data
            .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
            .first()
    }

    private suspend fun recordFailedAttempt(currentPrefs: Preferences): Int {
        val newAttempts = (currentPrefs[Keys.FAILED_ATTEMPTS] ?: 0) + 1
        val lockoutSec = if (newAttempts >= MAX_FREE_ATTEMPTS) {
            val idx = (newAttempts - MAX_FREE_ATTEMPTS).coerceIn(0, BACKOFF_SECONDS.lastIndex)
            BACKOFF_SECONDS[idx]
        } else {
            0
        }
        val lockoutUntilMs = if (lockoutSec > 0) {
            System.currentTimeMillis() + lockoutSec * 1_000L
        } else {
            0L
        }
        withContext(dispatchers.io) {
            context.vaultSecurityDataStore.edit { editPrefs ->
                editPrefs[Keys.FAILED_ATTEMPTS] = newAttempts
                editPrefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] = lockoutUntilMs
            }
        }
        if (lockoutSec > 0) {
            startLockoutCountdown(lockoutUntilMs)
        }
        return lockoutSec
    }

    private fun computeRemainingLockoutSeconds(lockoutUntilEpochMs: Long): Int {
        if (lockoutUntilEpochMs <= 0L) return 0
        val now = System.currentTimeMillis()
        val maxWindowMs = BACKOFF_SECONDS.last() * 1_000L
        val boundedUntil = lockoutUntilEpochMs.coerceAtMost(now + maxWindowMs)
        val diffMs = boundedUntil - now
        if (diffMs <= 0L) return 0
        return ceil(diffMs / 1000.0).toInt().coerceAtLeast(0)
    }

    private fun startLockoutCountdown(lockoutUntilEpochMs: Long) {
        countdownJob?.cancel()
        val initial = computeRemainingLockoutSeconds(lockoutUntilEpochMs)
        _lockoutRemainingSeconds.value = initial
        if (initial <= 0) return

        countdownJob = scope.launch {
            while (true) {
                val rem = computeRemainingLockoutSeconds(lockoutUntilEpochMs)
                _lockoutRemainingSeconds.value = rem
                if (rem <= 0) break
                delay(250L)
            }
        }
    }

    private fun canUseStrongBiometrics(): Boolean =
        runCatching {
            BiometricManager.from(context)
                .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)

    private fun isBiometricKeyValid(): Boolean {
        if (!canUseStrongBiometrics()) return false
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val privateKey = keyStore.getKey(KEYSTORE_BIO_ALIAS, null) as? PrivateKey ?: return false
            val cipher = Cipher.getInstance(RSA_OAEP_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, privateKey)
            true
        } catch (_: KeyPermanentlyInvalidatedException) {
            deleteBiometricKeystoreEntry()
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Wraps the 32-byte [masterKey] using the public half of a hardware-backed Android Keystore
     * RSA-2048 OAEP keypair whose private half requires `BIOMETRIC_STRONG` authentication
     * (`setUserAuthenticationRequired(true)`). Encrypting with the public key succeeds during
     * `setupPin` / `changePin` without requiring an extra biometric prompt, while decrypting
     * with the private key strictly requires a live `BiometricPrompt.CryptoObject` session.
     */
    private fun tryWrapMasterKeyForBiometric(masterKey: ByteArray): String? {
        if (!canUseStrongBiometrics()) return null
        return try {
            val publicKey = getOrCreateBiometricPublicKey() ?: return null
            val oaepSpec = OAEPParameterSpec(
                "SHA-256",
                "MGF1",
                MGF1ParameterSpec.SHA1,
                PSource.PSpecified.DEFAULT
            )
            val cipher = Cipher.getInstance(RSA_OAEP_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, publicKey, oaepSpec)
            val wrapped = cipher.doFinal(masterKey)
            encodeB64(wrapped)
        } catch (_: Exception) {
            deleteBiometricKeystoreEntry()
            null
        }
    }

    private fun getOrCreateBiometricPublicKey(): PublicKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KEYSTORE_BIO_ALIAS)) {
            val valid = try {
                val pk = keyStore.getKey(KEYSTORE_BIO_ALIAS, null) as? PrivateKey
                if (pk != null) {
                    Cipher.getInstance(RSA_OAEP_TRANSFORMATION).init(Cipher.DECRYPT_MODE, pk)
                    true
                } else {
                    false
                }
            } catch (_: Exception) {
                false
            }
            if (valid) {
                keyStore.getCertificate(KEYSTORE_BIO_ALIAS)?.publicKey?.let { return it }
            }
            runCatching { keyStore.deleteEntry(KEYSTORE_BIO_ALIAS) }
        }

        val keyPairGenerator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_RSA,
            ANDROID_KEYSTORE
        )
        val builder = KeyGenParameterSpec.Builder(
            KEYSTORE_BIO_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(2048)
            .setBlockModes(KeyProperties.BLOCK_MODE_ECB)
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        }

        keyPairGenerator.initialize(builder.build())
        return keyPairGenerator.generateKeyPair().public
    }

    private suspend fun invalidateBiometricWrap() {
        deleteBiometricKeystoreEntry()
        withContext(dispatchers.io) {
            context.vaultSecurityDataStore.edit { prefs ->
                prefs.remove(Keys.BIO_WRAPPED_MK_B64)
            }
        }
    }

    private fun deleteBiometricKeystoreEntry() {
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(KEYSTORE_BIO_ALIAS)) {
                keyStore.deleteEntry(KEYSTORE_BIO_ALIAS)
            }
        }
    }

    suspend fun canImportWhileLocked(): Boolean = true

    suspend fun wrapKeyForLockedImport(fileKey: ByteArray): ByteArray? = withContext(dispatchers.default) {
        val pubB64 = readPrefsSnapshot()[Keys.IMPORT_PUB_KEY_B64]
        if (!pubB64.isNullOrBlank()) {
            val rsaWrapped = runCatching {
                val pubBytes = decodeB64(pubB64)
                val publicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(pubBytes))
                val cipher = Cipher.getInstance(RSA_IMPORT_TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, publicKey)
                cipher.doFinal(fileKey)
            }.getOrNull()
            if (rsaWrapped != null) {
                return@withContext byteArrayOf(WRAP_MODE_RSA) + rsaWrapped
            }
        }
        runCatching {
            val stagingKey = getOrCreateStagingAesKey()
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, stagingKey)
            val iv = cipher.iv
            val ct = cipher.doFinal(fileKey)
            byteArrayOf(WRAP_MODE_KEYSTORE_AES) + iv + ct
        }.getOrNull()
    }

    suspend fun unwrapKeyForLockedImport(wrappedFileKey: ByteArray, masterKey: ByteArray): ByteArray? =
        withContext(dispatchers.default) {
            if (wrappedFileKey.isEmpty()) return@withContext null
            val mode = wrappedFileKey[0]
            if (mode == WRAP_MODE_KEYSTORE_AES && wrappedFileKey.size > 1 + 12) {
                return@withContext runCatching {
                    val iv = wrappedFileKey.copyOfRange(1, 13)
                    val ct = wrappedFileKey.copyOfRange(13, wrappedFileKey.size)
                    val stagingKey = getOrCreateStagingAesKey()
                    val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, stagingKey, GCMParameterSpec(128, iv))
                    cipher.doFinal(ct)
                }.getOrNull()
            }
            val payload = if (mode == WRAP_MODE_RSA) {
                wrappedFileKey.copyOfRange(1, wrappedFileKey.size)
            } else {
                wrappedFileKey
            }
            val privEncB64 = readPrefsSnapshot()[Keys.IMPORT_PRIV_KEY_ENC_B64] ?: return@withContext null
            var privBytes: ByteArray? = null
            try {
                privBytes = VaultStreamCipher.decryptBytesGcm(
                    keyBytes = masterKey,
                    ivAndCiphertext = decodeB64(privEncB64),
                    aad = IMPORT_PRIV_AAD
                )
                val privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(privBytes))
                val cipher = Cipher.getInstance(RSA_IMPORT_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, privateKey)
                cipher.doFinal(payload)
            } catch (_: Exception) {
                null
            } finally {
                privBytes?.fill(0)
            }
        }

    private fun getOrCreateStagingAesKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEYSTORE_STAGING_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        keyGen.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_STAGING_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return keyGen.generateKey()
    }

    private suspend fun ensureImportKeyPair(masterKey: ByteArray) {
        val prefs = readPrefsSnapshot()
        if (!prefs[Keys.IMPORT_PUB_KEY_B64].isNullOrBlank() &&
            !prefs[Keys.IMPORT_PRIV_KEY_ENC_B64].isNullOrBlank()
        ) {
            return
        }
        val keyPair = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048)
        }.generateKeyPair()
        val privBytes = keyPair.private.encoded
        val encryptedPriv = try {
            VaultStreamCipher.encryptBytesGcm(
                keyBytes = masterKey,
                plaintext = privBytes,
                aad = IMPORT_PRIV_AAD
            )
        } finally {
            privBytes.fill(0)
        }
        val pubB64 = encodeB64(keyPair.public.encoded)
        val privEncB64 = encodeB64(encryptedPriv)
        withContext(dispatchers.io) {
            context.vaultSecurityDataStore.edit { editPrefs ->
                editPrefs[Keys.IMPORT_PUB_KEY_B64] = pubB64
                editPrefs[Keys.IMPORT_PRIV_KEY_ENC_B64] = privEncB64
            }
        }
    }

    private fun encodeB64(bytes: ByteArray): String =
        Base64.getEncoder().encodeToString(bytes)

    private fun decodeB64(encoded: String): ByteArray =
        Base64.getDecoder().decode(encoded)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_BIO_ALIAS = "files_vault_bio_key"
        private const val KEYSTORE_STAGING_ALIAS = "files_vault_staging_key"
        private const val RSA_OAEP_TRANSFORMATION = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
        private const val RSA_IMPORT_TRANSFORMATION = "RSA/ECB/PKCS1Padding"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val WRAP_MODE_RSA: Byte = 0x01
        private const val WRAP_MODE_KEYSTORE_AES: Byte = 0x02
        private const val MAX_FREE_ATTEMPTS = 5
        private val BACKOFF_SECONDS = intArrayOf(15, 30, 60, 120, 300)
        private val PIN_WRAP_AAD = "files-vault-pin-wrap-v1".toByteArray(Charsets.UTF_8)
        private val IMPORT_PRIV_AAD = "files-vault-import-priv-v1".toByteArray(Charsets.UTF_8)
    }
}
