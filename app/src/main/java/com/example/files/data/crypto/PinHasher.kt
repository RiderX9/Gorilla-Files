package com.example.files.data.crypto

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Pure JVM/Android PBKDF2-HMAC-SHA256 helper for Vault and App Lock PIN verification
 * and PIN-based key wrapping. Uses zero Android-specific APIs so it runs directly on JUnit 5.
 */
object PinHasher {

    const val PBKDF2_ITERATIONS: Int = 210_000
    const val DEFAULT_SALT_BYTES: Int = 16
    const val KEY_LENGTH_BITS: Int = 256
    private const val PBKDF2_ALGORITHM: String = "PBKDF2WithHmacSHA256"

    private val secureRandom = SecureRandom()

    fun isValidPinFormat(pin: String): Boolean =
        pin.length in 4..8 && pin.all { it.isDigit() }

    fun generateSalt(length: Int = DEFAULT_SALT_BYTES): ByteArray {
        require(length > 0) { "Salt length must be greater than zero." }
        val salt = ByteArray(length)
        secureRandom.nextBytes(salt)
        return salt
    }

    fun hashPin(
        pin: String,
        salt: ByteArray,
        iterations: Int = PBKDF2_ITERATIONS
    ): ByteArray {
        require(pin.isNotEmpty()) { "PIN must not be empty." }
        require(salt.isNotEmpty()) { "Salt must not be empty." }
        require(iterations > 0) { "Iteration count must be positive." }

        val passwordChars = pin.toCharArray()
        val keySpec = PBEKeySpec(passwordChars, salt, iterations, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
            factory.generateSecret(keySpec).encoded
        } finally {
            keySpec.clearPassword()
            passwordChars.fill('\u0000')
        }
    }

    fun verifyPin(
        pin: String,
        salt: ByteArray,
        expectedHash: ByteArray,
        iterations: Int = PBKDF2_ITERATIONS
    ): Boolean {
        if (pin.isEmpty() || salt.isEmpty() || expectedHash.isEmpty() || iterations <= 0) {
            return false
        }
        val computedHash = hashPin(pin, salt, iterations)
        return try {
            MessageDigest.isEqual(computedHash, expectedHash)
        } finally {
            computedHash.fill(0)
        }
    }

    fun deriveWrappingKey(
        pin: String,
        wrapSalt: ByteArray,
        iterations: Int = PBKDF2_ITERATIONS
    ): ByteArray {
        require(pin.isNotEmpty()) { "PIN must not be empty." }
        require(wrapSalt.isNotEmpty()) { "Wrap salt must not be empty." }
        require(iterations > 0) { "Iteration count must be positive." }

        val passwordChars = pin.toCharArray()
        val keySpec = PBEKeySpec(passwordChars, wrapSalt, iterations, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
            factory.generateSecret(keySpec).encoded
        } finally {
            keySpec.clearPassword()
            passwordChars.fill('\u0000')
        }
    }
}
