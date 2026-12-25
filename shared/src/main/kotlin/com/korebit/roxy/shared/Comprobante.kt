package com.korebit.roxy.shared

import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
enum class EstadoComprobante { VIGENTE, VENCIDO, DEVUELTO }

/**
 * Lo cobrado por un tipo de envase. [nombre] y [valor] son una copia del momento del cobro:
 * editar el catálogo después no debe cambiar lo que se le debe al cliente.
 */
@Serializable
data class Renglon(
    val tipoImporteId: Uuid,
    val nombre: String,
    val valor: Centavos,
    val cantidad: Int,
) {
    val subtotal: Centavos get() = valor * cantidad
}

/** [renglon] es la posición dentro de [Comprobante.renglones]. */
@Serializable
data class PiezasDevueltas(val renglon: Int, val cantidad: Int)

/** Envases que el cliente regresó en una visita; un comprobante puede tener varias. */
@Serializable
data class Devolucion(
    /** Lo genera la app. Permite reintentar la misma devolución sin confundirla con un doble cobro. */
    val id: Uuid,
    val devueltoEn: Instant,
    val piezas: List<PiezasDevueltas>,
)

@Serializable
data class Comprobante(
    val id: Uuid,
    val codigo: CodigoComprobante,
    val renglones: List<Renglon>,
    val creadoEn: Instant,
    /** `null` si no caduca. */
    val venceEn: Instant? = null,
    val devoluciones: List<Devolucion> = emptyList(),
) {
    val total: Centavos get() = renglones.fold(Centavos(0)) { suma, renglon -> suma + renglon.subtotal }

    /** Piezas que faltan por devolver, una por renglón y en el mismo orden. */
    val pendientes: List<Int>
        get() = renglones.mapIndexed { i, renglon ->
            val devueltas = devoluciones.sumOf { d -> d.piezas.sumOf { if (it.renglon == i) it.cantidad else 0 } }
            (renglon.cantidad - devueltas).coerceAtLeast(0)
        }

    val totalPendiente: Centavos
        get() = valorDe(pendientes.mapIndexed { i, cantidad -> PiezasDevueltas(i, cantidad) })

    fun valorDe(piezas: List<PiezasDevueltas>): Centavos =
        piezas.fold(Centavos(0)) { suma, pieza -> suma + renglones[pieza.renglon].valor * pieza.cantidad }

    /** `false` si se intenta devolver más de lo que falta. */
    fun admite(piezas: List<PiezasDevueltas>): Boolean {
        val pendientes = pendientes
        return piezas.all { it.renglon in pendientes.indices && it.cantidad <= pendientes[it.renglon] }
    }

    fun estado(ahora: Instant): EstadoComprobante = when {
        pendientes.all { it == 0 } -> EstadoComprobante.DEVUELTO
        vencidoEn(ahora) -> EstadoComprobante.VENCIDO
        else -> EstadoComprobante.VIGENTE
    }

    fun vencidoEn(momento: Instant): Boolean = venceEn != null && momento >= venceEn
}

/** La app genera el id, el código y la fecha para poder cobrar sin internet y sincronizar después. */
@Serializable
data class CrearComprobante(
    val codigo: CodigoComprobante,
    val renglones: List<Renglon>,
    val creadoEn: Instant,
    val venceEn: Instant? = null,
) {
    fun validar(ahora: Instant): List<ErrorCampo> = validacion {
        exigir(renglones.size in Limites.RENGLONES, "renglones") {
            "Debe haber entre ${Limites.RENGLONES.first} y ${Limites.RENGLONES.last} renglones"
        }
        renglones.forEachIndexed { i, renglon ->
            texto("renglones[$i].nombre", renglon.nombre, Limites.NOMBRE)
            exigir(renglon.valor in Limites.VALOR, "renglones[$i].valor") { "Valor fuera de rango" }
            exigir(renglon.cantidad in Limites.CANTIDAD, "renglones[$i].cantidad") {
                "Debe estar entre ${Limites.CANTIDAD.first} y ${Limites.CANTIDAD.last}"
            }
        }
        exigir(creadoEn in Limites.FECHA_MINIMA..ahora + Limites.TOLERANCIA_RELOJ, "creadoEn") {
            "Fecha fuera de rango; revisa la hora del teléfono"
        }
        if (venceEn != null) {
            exigir(venceEn > creadoEn && venceEn <= creadoEn + Limites.VIGENCIA_MAXIMA, "venceEn") {
                "Debe ser posterior al cobro y no pasar de 10 años"
            }
        }
    }
}

@Serializable
data class RegistrarDevolucion(
    val id: Uuid,
    val devueltoEn: Instant,
    val piezas: List<PiezasDevueltas>,
    /** El vendedor decide si acepta un comprobante vencido; nunca ocurre sin que lo confirme. */
    val aceptarVencido: Boolean = false,
) {
    fun validar(): List<ErrorCampo> = validacion {
        exigir(
            piezas.isNotEmpty() &&
                piezas.all { it.cantidad in Limites.CANTIDAD } &&
                piezas.distinctBy { it.renglon }.size == piezas.size,
            "piezas",
        ) { "Indica cuántas piezas se devuelven de cada renglón, sin repetirlos" }
    }
}

object Limites {
    const val NOMBRE = 80
    const val CORREO = 254
    val CONTRASENA = 8..128
    val VALOR = Centavos(1)..Centavos.dePesos(100_000)
    val CANTIDAD = 1..999
    val RENGLONES = 1..50
    val VIGENCIA_MAXIMA = 3650.days

    /** Margen para teléfonos con la hora mal puesta. */
    val TOLERANCIA_RELOJ = 1.days
    val FECHA_MINIMA = Instant.parse("2020-01-01T00:00:00Z")
}
