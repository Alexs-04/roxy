package com.korebit.roxy.shared

import kotlinx.serialization.Serializable
import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom
import kotlin.uuid.Uuid

/**
 * Código corto que el cliente puede dictar si no tiene el QR a la mano, por ejemplo `RX-7K4M2P`.
 * Sin 0/O, 1/I/L ni U, que se confunden al leerlos en voz alta o escritos a mano.
 */
@Serializable
@JvmInline
value class CodigoComprobante(val valor: String) {
    init {
        require(valor.length == PREFIJO.length + LARGO && valor.startsWith(PREFIJO)) { "Código inválido" }
        require(valor.drop(PREFIJO.length).all { it in ALFABETO }) { "Código inválido" }
    }

    override fun toString() = valor

    companion object {
        private const val PREFIJO = "RX-"
        private const val LARGO = 6
        private const val ALFABETO = "23456789ABCDEFGHJKMNPQRSTVWXYZ"

        fun generar(azar: Random = SecureRandom().asKotlinRandom()) =
            CodigoComprobante(PREFIJO + String(CharArray(LARGO) { ALFABETO[azar.nextInt(ALFABETO.length)] }))

        /** Acepta lo que teclee el vendedor: minúsculas, espacios, guiones o sin el prefijo. */
        fun leer(texto: String): CodigoComprobante? {
            val limpio = texto.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
            val cuerpo = if (limpio.length == LARGO + 2) limpio.removePrefix("RX") else limpio
            return runCatching { CodigoComprobante(PREFIJO + cuerpo) }.getOrNull()
        }
    }
}

/**
 * Contenido del QR. Solo lleva el id aleatorio del comprobante: el monto y el estado siempre se
 * consultan en el registro del vendedor, así que alterar el QR no sirve para inventar un importe.
 */
object ContenidoQr {
    private const val PREFIJO = "roxy:comprobante:"

    fun escribir(comprobanteId: Uuid): String = PREFIJO + comprobanteId

    fun leer(texto: String): Uuid? {
        if (!texto.startsWith(PREFIJO)) return null
        return runCatching { Uuid.parse(texto.removePrefix(PREFIJO)) }.getOrNull()
    }
}
