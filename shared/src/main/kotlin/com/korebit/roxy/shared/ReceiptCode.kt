package com.korebit.roxy.shared

import kotlinx.serialization.Serializable
import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom
import kotlin.uuid.Uuid

/**
 * Short code the customer can read out when the QR is not at hand, for example `RX-7K4M2P`. Leaves out 0/O, 1/I/L and
 * U, which are easily confused when spoken or handwritten.
 */
@Serializable
@JvmInline
value class ReceiptCode(val value: String) {
    init {
        require(value.length == PREFIX.length + LENGTH && value.startsWith(PREFIX)) { "Código inválido" }
        require(value.drop(PREFIX.length).all { it in ALPHABET }) { "Código inválido" }
    }

    override fun toString() = value

    companion object {
        private const val PREFIX = "RX-"
        private const val LENGTH = 6
        private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ"

        fun generate(random: Random = SecureRandom().asKotlinRandom()) =
            ReceiptCode(PREFIX + String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] }))

        /** Accepts whatever the seller types: lowercase, spaces, dashes or no prefix. */
        fun parse(text: String): ReceiptCode? {
            val clean = text.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
            val body = if (clean.length == LENGTH + 2) clean.removePrefix("RX") else clean
            return runCatching { ReceiptCode(PREFIX + body) }.getOrNull()
        }
    }
}

/**
 * QR content. It only carries the receipt's random id: amount and status always come from the seller's records, so
 * tampering with the QR cannot forge a deposit.
 */
object QrContent {
    private const val PREFIX = "roxy:receipt:"

    fun encode(receiptId: Uuid): String = PREFIX + receiptId

    fun parse(text: String): Uuid? {
        if (!text.startsWith(PREFIX)) return null
        return runCatching { Uuid.parse(text.removePrefix(PREFIX)) }.getOrNull()
    }
}
