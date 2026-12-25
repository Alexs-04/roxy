package com.korebit.roxy.server

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private val azar = SecureRandom()

private fun bytesAlAzar(cantidad: Int) = ByteArray(cantidad).also(azar::nextBytes)

/** Hash de contraseñas con PBKDF2-HMAC-SHA256. Guarda las iteraciones para poder subirlas después. */
class Contrasenas(private val iteraciones: Int = 600_000) {
    // Se compara contra este hash cuando el correo no existe, para que el tiempo de respuesta no lo delate.
    private val senuelo by lazy { cifrar("senuelo") }

    fun cifrar(contrasena: String): String {
        val sal = bytesAlAzar(16)
        return listOf(iteraciones.toString(), base64(sal), base64(derivar(contrasena, sal, iteraciones)))
            .joinToString("$")
    }

    fun coincide(contrasena: String, guardado: String?): Boolean {
        val (iteraciones, sal, esperado) = (guardado ?: senuelo).split("$")
        val derivado = derivar(contrasena, Base64.getDecoder().decode(sal), iteraciones.toInt())
        return MessageDigest.isEqual(derivado, Base64.getDecoder().decode(esperado)) && guardado != null
    }

    private fun derivar(contrasena: String, sal: ByteArray, iteraciones: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(contrasena.toCharArray(), sal, iteraciones, 256))
            .encoded

    private fun base64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
}

object Tokens {
    fun generar(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytesAlAzar(32))

    /** El token ya tiene 256 bits de azar, así que basta un hash rápido. */
    fun hash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).toHexString()
}
