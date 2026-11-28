package com.example.files

import com.example.files.data.crypto.PinHasher
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PinHasherTest {

    @Test
    fun `pin format validates 4 to 8 numeric digits only`() {
        assertTrue(PinHasher.isValidPinFormat("1234"))
        assertTrue(PinHasher.isValidPinFormat("123456"))
        assertTrue(PinHasher.isValidPinFormat("12345678"))

        assertFalse(PinHasher.isValidPinFormat("123")) // too short
        assertFalse(PinHasher.isValidPinFormat("123456789")) // too long
        assertFalse(PinHasher.isValidPinFormat("123a")) // letters
        assertFalse(PinHasher.isValidPinFormat(""))
    }

    @Test
    fun `hashPin and verifyPin verify matching PIN and reject wrong PIN`() {
        val salt = PinHasher.generateSalt(16)
        val pin = "13579"
        val hash = PinHasher.hashPin(pin, salt, iterations = 1000)

        assertTrue(PinHasher.verifyPin("13579", salt, hash, iterations = 1000))
        assertFalse(PinHasher.verifyPin("97531", salt, hash, iterations = 1000))
        assertFalse(PinHasher.verifyPin("1357", salt, hash, iterations = 1000))
    }

    @Test
    fun `deriveWrappingKey returns 32-byte AES-256 key`() {
        val salt = PinHasher.generateSalt(16)
        val key = PinHasher.deriveWrappingKey("2468", salt, iterations = 1000)

        assertEquals(32, key.size)
    }
}
