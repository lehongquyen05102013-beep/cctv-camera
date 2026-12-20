package com.example.security

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Handles salted PBKDF2 hashing and constant-time verification for the app lock PIN.
 */
object PinCrypto {
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16

    data class HashedPin(val hashB64: String, val saltB64: String)

    fun hashPin(pin: String): HashedPin {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        val hash = derive(pin, salt)
        return HashedPin(
            hashB64 = Base64.encodeToString(hash, Base64.NO_WRAP),
            saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        )
    }

    fun verifyPin(pin: String, storedHashB64: String, storedSaltB64: String): Boolean {
        if (storedHashB64.isEmpty() || storedSaltB64.isEmpty()) return false
        return runCatching {
            val salt = Base64.decode(storedSaltB64, Base64.NO_WRAP)
            val expected = Base64.decode(storedHashB64, Base64.NO_WRAP)
            val actual = derive(pin, salt)
            MessageDigest.isEqual(expected, actual)
        }.getOrDefault(false)
    }

    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_LENGTH_BITS)
        return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
    }
}
