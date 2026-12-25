package com.korebit.roxy.datos

import androidx.room.withTransaction
import com.korebit.roxy.shared.CATALOGO_INICIAL
import com.korebit.roxy.shared.CodigoComprobante
import com.korebit.roxy.shared.Comprobante
import com.korebit.roxy.shared.ContenidoQr
import com.korebit.roxy.shared.Devolucion
import com.korebit.roxy.shared.GuardarTipoImporte
import com.korebit.roxy.shared.PiezasDevueltas
import com.korebit.roxy.shared.Renglon
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant
import kotlin.uuid.Uuid

sealed interface ResultadoDevolucion {
    data object Hecha : ResultadoDevolucion
    data object Vencido : ResultadoDevolucion
    data object YaDevuelto : ResultadoDevolucion
}

/**
 * Todo se lee y se escribe en el teléfono, con o sin internet. [alCambiar] avisa que hay algo
 * nuevo que subir.
 */
class Repositorio(
    private val base: BaseLocal,
    private val fotos: Fotos,
    private val reloj: Clock = Clock.System,
    private val alCambiar: () -> Unit,
) {
    private val dao = base.dao()

    val catalogo: Flow<List<TipoImporteLocal>> = dao.catalogo()
    val resumen: Flow<Resumen> = dao.resumen()

    /** Los ids del catálogo inicial son fijos, así que repetirlo no pisa lo que ya se editó. */
    suspend fun sembrarCatalogo() = dao.sembrar(
        CATALOGO_INICIAL.map {
            TipoImporteLocal(it.id.toString(), it.nombre, it.categoria, it.valor.valor, it.activo)
        },
    )

    suspend fun tipo(id: String): TipoImporteLocal? = dao.tipo(id)

    /** Crea el importe si [id] es `null`. [foto] es un JPEG ya reducido; `null` deja la que había. */
    suspend fun guardarTipo(id: String?, datos: GuardarTipoImporte, foto: ByteArray?) {
        val definitivo = id ?: Uuid.random().toString()
        val archivo = foto?.let { fotos.guardar(definitivo, it) }
        val anterior = base.withTransaction {
            val anterior = dao.tipo(definitivo)
            dao.guardar(
                TipoImporteLocal(
                    id = definitivo,
                    nombre = datos.nombre.trim(),
                    categoria = datos.categoria,
                    valorCentavos = datos.valor.valor,
                    activo = datos.activo,
                    fotoArchivo = archivo ?: anterior?.fotoArchivo,
                    fotoActualizadaEn = anterior?.fotoActualizadaEn,
                    fotoPorSubir = archivo != null || anterior?.fotoPorSubir == true,
                    fotoPorBajar = archivo == null && anterior?.fotoPorBajar == true,
                    porSubir = true,
                    version = (anterior?.version ?: 0) + 1,
                ),
            )
            anterior
        }
        if (archivo != null) anterior?.fotoArchivo?.let(fotos::borrar)
        alCambiar()
    }

    fun comprobantes(pendientes: Boolean, busqueda: String): Flow<List<ComprobanteGuardado>> {
        val codigo = busqueda.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.removePrefix("RX")
        return dao.comprobantes(pendientes, codigo, limite = 300).map { lista -> lista.map { it.aGuardado() } }
    }

    fun comprobante(id: String): Flow<ComprobanteGuardado?> = dao.observarComprobante(id).map { it?.aGuardado() }

    /** Registra el cobro y devuelve el id del comprobante. */
    suspend fun cobrar(cantidades: Map<TipoImporteLocal, Int>, vigencia: Duration?): String {
        val ahora = Instant.fromEpochMilliseconds(reloj.now().toEpochMilliseconds())
        val comprobante = base.withTransaction {
            var codigo = CodigoComprobante.generar()
            while (dao.idPorCodigo(codigo.valor) != null) codigo = CodigoComprobante.generar()
            Comprobante(
                id = Uuid.random(),
                codigo = codigo,
                renglones = cantidades.map { (tipo, cantidad) ->
                    Renglon(Uuid.parse(tipo.id), tipo.nombre, tipo.valor, cantidad)
                },
                creadoEn = ahora,
                venceEn = vigencia?.let { ahora + it },
            ).also {
                dao.guardar(it.aLocal(porSubir = true))
                dao.guardarRenglones(it.renglonesLocales())
            }
        }
        alCambiar()
        return comprobante.id.toString()
    }

    suspend fun devolver(
        comprobanteId: String,
        piezas: List<PiezasDevueltas>,
        aceptarVencido: Boolean,
    ): ResultadoDevolucion {
        val resultado = base.withTransaction {
            val comprobante = checkNotNull(dao.comprobante(comprobanteId)).aGuardado().comprobante
            // Si el teléfono atrasó su reloj, el servidor rechazaría una devolución anterior al cobro.
            val ahora = maxOf(reloj.now(), comprobante.creadoEn)
            if (!comprobante.admite(piezas)) return@withTransaction ResultadoDevolucion.YaDevuelto
            if (comprobante.vencidoEn(ahora) && !aceptarVencido) return@withTransaction ResultadoDevolucion.Vencido
            val devolucion = Devolucion(Uuid.random(), ahora, piezas)
            dao.guardar(
                DevolucionLocal(
                    id = devolucion.id.toString(),
                    comprobanteId = comprobanteId,
                    devueltoEn = ahora.toEpochMilliseconds(),
                    aceptarVencido = aceptarVencido,
                    porSubir = true,
                ),
            )
            dao.guardarPiezas(devolucion.piezasLocales())
            dao.recalcularPorDevolver(comprobanteId)
            ResultadoDevolucion.Hecha
        }
        if (resultado == ResultadoDevolucion.Hecha) alCambiar()
        return resultado
    }

    /** Busca por el contenido de un QR o por el código que dictó el cliente. */
    suspend fun buscar(texto: String): String? {
        ContenidoQr.leer(texto)?.let { return dao.comprobante(it.toString())?.comprobante?.id }
        return CodigoComprobante.leer(texto)?.let { dao.idPorCodigo(it.valor) }
    }
}

internal suspend fun RoxyDao.recalcularPorDevolver(comprobanteId: String) {
    val actual = checkNotNull(comprobante(comprobanteId)).aGuardado().comprobante
    actualizarPorDevolver(comprobanteId, actual.totalPendiente.valor)
}
