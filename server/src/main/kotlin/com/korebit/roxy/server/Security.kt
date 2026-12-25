package com.korebit.roxy.server

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private val random = SecureRandom()

private fun randomBytes(quantity: Int) = ByteArray(quantity).also(random::nextBytes)

/** Password hashing with PBKDF2-HMAC-SHA256. Stores the iterations so they can be raised later. */
class PasswordHasher(private val iterations: Int = 600_000) {
    // Compared against when the email is unknown, so response time does not reveal it.
    private val decoy by lazy { hash("decoy") }

    fun hash(password: String): String {
        val salt = randomBytes(16)
        return listOf(iterations.toString(), base64(salt), base64(derive(password, salt, iterations)))
            .joinToString("$")
    }

    fun matches(password: String, stored: String?): Boolean {
        val (iterations, salt, expected) = (stored ?: decoy).split("$")
        val derived = derive(password, Base64.getDecoder().decode(salt), iterations.toInt())
        return MessageDigest.isEqual(derived, Base64.getDecoder().decode(expected)) && stored != null
    }

    private fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256))
            .encoded

    private fun base64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
}

object Tokens {
    fun generate(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(32))

    /** The token already has 256 random bits, so a fast hash is enough. */
    fun hash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).toHexString()
}
