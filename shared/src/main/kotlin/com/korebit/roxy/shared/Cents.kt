package com.korebit.roxy.shared

import kotlinx.serialization.Serializable

/** Money in Mexican peso cents. Avoids `Double` so rounding never loses a cent. */
@Serializable
@JvmInline
value class Cents(val value: Long) : Comparable<Cents> {
    operator fun plus(other: Cents) = Cents(value + other.value)

    operator fun times(quantity: Int) = Cents(value * quantity)

    override fun compareTo(other: Cents) = value.compareTo(other.value)

    /** User-facing format, for example `$1,250.50 MXN`. */
    fun format(): String {
        val absolute = if (value < 0) -value else value
        val pesos = (absolute / 100).toString().reversed().chunked(3).joinToString(",").reversed()
        val cents = (absolute % 100).toString().padStart(2, '0')
        return "${if (value < 0) "-" else ""}$$pesos.$cents MXN"
    }

    companion object {
        fun ofPesos(pesos: Int) = Cents(pesos * 100L)
    }
}
