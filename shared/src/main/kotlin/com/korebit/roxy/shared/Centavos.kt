package com.korebit.roxy.shared

import kotlinx.serialization.Serializable

/** Dinero en centavos de peso mexicano. Se evita `Double` para no perder centavos al redondear. */
@Serializable
@JvmInline
value class Centavos(val valor: Long) : Comparable<Centavos> {
    operator fun plus(otro: Centavos) = Centavos(valor + otro.valor)

    operator fun times(cantidad: Int) = Centavos(valor * cantidad)

    override fun compareTo(other: Centavos) = valor.compareTo(other.valor)

    /** Formato para el usuario, por ejemplo `$1,250.50 MXN`. */
    fun formatear(): String {
        val absoluto = if (valor < 0) -valor else valor
        val pesos = (absoluto / 100).toString().reversed().chunked(3).joinToString(",").reversed()
        val centavos = (absoluto % 100).toString().padStart(2, '0')
        return "${if (valor < 0) "-" else ""}$$pesos.$centavos MXN"
    }

    companion object {
        fun dePesos(pesos: Int) = Centavos(pesos * 100L)
    }
}
