package com.korebit.roxy.datos

import com.korebit.roxy.shared.Centavos
import com.korebit.roxy.shared.CodigoComprobante
import com.korebit.roxy.shared.Comprobante
import com.korebit.roxy.shared.Devolucion
import com.korebit.roxy.shared.PiezasDevueltas
import com.korebit.roxy.shared.Renglon
import kotlin.time.Instant
import kotlin.uuid.Uuid

val TipoImporteLocal.valor get() = Centavos(valorCentavos)

/** Un comprobante junto con lo que solo le importa a este teléfono. */
data class ComprobanteGuardado(
    val comprobante: Comprobante,
    val porSubir: Boolean,
    /** Devoluciones hechas aquí que no contaron porque otro teléfono se adelantó. */
    val rechazadas: List<Devolucion>,
)

fun ComprobanteCompleto.aGuardado(): ComprobanteGuardado {
    val (rechazadas, validas) = devoluciones.sortedBy { it.devolucion.devueltoEn }.partition { it.devolucion.rechazada }
    return ComprobanteGuardado(
        comprobante = Comprobante(
            id = Uuid.parse(comprobante.id),
            codigo = CodigoComprobante(comprobante.codigo),
            renglones = renglones.sortedBy { it.posicion }.map {
                Renglon(Uuid.parse(it.tipoImporteId), it.nombre, Centavos(it.valorCentavos), it.cantidad)
            },
            creadoEn = Instant.fromEpochMilliseconds(comprobante.creadoEn),
            venceEn = comprobante.venceEn?.let(Instant::fromEpochMilliseconds),
            devoluciones = validas.map { it.aDevolucion() },
        ),
        porSubir = comprobante.porSubir || validas.any { it.devolucion.porSubir },
        rechazadas = rechazadas.map { it.aDevolucion() },
    )
}

fun DevolucionCompleta.aDevolucion() = Devolucion(
    Uuid.parse(devolucion.id),
    Instant.fromEpochMilliseconds(devolucion.devueltoEn),
    piezas.sortedBy { it.renglon }.map { PiezasDevueltas(it.renglon, it.cantidad) },
)

fun Comprobante.aLocal(porSubir: Boolean) = ComprobanteLocal(
    id = id.toString(),
    codigo = codigo.valor,
    creadoEn = creadoEn.toEpochMilliseconds(),
    venceEn = venceEn?.toEpochMilliseconds(),
    porDevolverCentavos = totalPendiente.valor,
    porSubir = porSubir,
)

fun Comprobante.renglonesLocales() = renglones.mapIndexed { i, renglon ->
    RenglonLocal(
        comprobanteId = id.toString(),
        posicion = i,
        tipoImporteId = renglon.tipoImporteId.toString(),
        nombre = renglon.nombre,
        valorCentavos = renglon.valor.valor,
        cantidad = renglon.cantidad,
    )
}

fun Devolucion.piezasLocales() = piezas.map { PiezaLocal(id.toString(), it.renglon, it.cantidad) }
