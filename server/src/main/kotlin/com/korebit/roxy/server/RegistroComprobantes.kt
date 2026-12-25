package com.korebit.roxy.server

import com.korebit.roxy.shared.Cambios
import com.korebit.roxy.shared.CodigoComprobante
import com.korebit.roxy.shared.CodigoError
import com.korebit.roxy.shared.Comprobante
import com.korebit.roxy.shared.CrearComprobante
import com.korebit.roxy.shared.Devolucion
import com.korebit.roxy.shared.ErrorCampo
import com.korebit.roxy.shared.Limites
import com.korebit.roxy.shared.PiezasDevueltas
import com.korebit.roxy.shared.RegistrarDevolucion
import com.korebit.roxy.shared.Renglon
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.time.Clock
import kotlin.uuid.Uuid

/**
 * Comprobantes de importes cobrados. Todas las operaciones se pueden repetir sin efectos extra,
 * porque la app las reintenta cuando recupera la conexión.
 */
class RegistroComprobantes(private val base: BaseDeDatos, private val reloj: Clock) {
    suspend fun crear(vendedor: Uuid, id: Uuid, datos: CrearComprobante): Comprobante {
        exigirValido(datos.validar(reloj.now()))
        val nuevo = Comprobante(
            id = id,
            codigo = datos.codigo,
            renglones = datos.renglones.map { it.copy(nombre = it.nombre.trim()) },
            creadoEn = datos.creadoEn.enMilisegundos(),
            venceEn = datos.venceEn?.enMilisegundos(),
        )
        return base.transaccion {
            val nueva = siguienteRevision(vendedor)
            exigirTiposPropios(vendedor, nuevo.renglones)
            val insertados = Comprobantes.insertIgnore {
                it[Comprobantes.id] = id
                it[vendedorId] = vendedor
                it[codigo] = nuevo.codigo.valor
                it[creadoEn] = nuevo.creadoEn
                it[venceEn] = nuevo.venceEn
                it[revision] = nueva
            }.insertedCount
            if (insertados == 0) return@transaccion resolverRepetido(vendedor, nuevo)

            Renglones.batchInsert(nuevo.renglones.withIndex()) { (i, renglon) ->
                this[Renglones.comprobanteId] = id
                this[Renglones.posicion] = i
                this[Renglones.tipoImporteId] = renglon.tipoImporteId
                this[Renglones.nombre] = renglon.nombre
                this[Renglones.valor] = renglon.valor
                this[Renglones.cantidad] = renglon.cantidad
            }
            nuevo
        }
    }

    /** Junta importes y comprobantes en una sola secuencia por revisión y devuelve el primer tramo. */
    suspend fun cambios(vendedor: Uuid, desde: Long, limite: Int): Cambios = base.transaccion {
        val tipos = TiposImporte.selectAll()
            .where { (TiposImporte.vendedorId eq vendedor) and (TiposImporte.revision greater desde) }
            .orderBy(TiposImporte.revision)
            .limit(limite + 1)
            .toList()
        val comprobantes = Comprobantes.selectAll()
            .where { (Comprobantes.vendedorId eq vendedor) and (Comprobantes.revision greater desde) }
            .orderBy(Comprobantes.revision)
            .limit(limite + 1)
            .toList()
        val revisiones = (tipos.map { it[TiposImporte.revision] } + comprobantes.map { it[Comprobantes.revision] }).sorted()
        val hasta = revisiones.take(limite).lastOrNull() ?: desde
        Cambios(
            revision = hasta,
            tiposImporte = tipos.filter { it[TiposImporte.revision] <= hasta }.map { it.aTipoImporte() },
            comprobantes = comprobantes.filter { it[Comprobantes.revision] <= hasta }.aComprobantes(),
            hayMas = revisiones.size > limite,
        )
    }

    suspend fun obtener(vendedor: Uuid, id: Uuid): Comprobante = base.transaccion {
        buscar(vendedor, Comprobantes.id eq id) ?: noEncontrado(NO_EXISTE)
    }

    suspend fun obtener(vendedor: Uuid, codigo: CodigoComprobante): Comprobante = base.transaccion {
        buscar(vendedor, Comprobantes.codigo eq codigo.valor) ?: noEncontrado(NO_EXISTE)
    }

    suspend fun devolver(vendedor: Uuid, id: Uuid, datos: RegistrarDevolucion): Comprobante {
        exigirValido(datos.validar())
        val devolucion = Devolucion(
            datos.id,
            datos.devueltoEn.enMilisegundos(),
            datos.piezas.sortedBy { it.renglon },
        )
        return base.transaccion {
            // Bloquea al vendedor: lo que se lea del comprobante ya no puede cambiar hasta el commit.
            val nueva = siguienteRevision(vendedor)
            val actual = buscar(vendedor, Comprobantes.id eq id) ?: noEncontrado(NO_EXISTE)
            if (devolucion in actual.devoluciones) return@transaccion actual

            if (devolucion.devueltoEn !in actual.creadoEn..reloj.now() + Limites.TOLERANCIA_RELOJ) {
                datosInvalidos(ErrorCampo("devueltoEn", "Fecha fuera de rango; revisa la hora del teléfono"))
            }
            if (!actual.admite(devolucion.piezas)) {
                conflicto(CodigoError.YA_DEVUELTO, "Esos envases ya se devolvieron", actual)
            }
            if (actual.vencidoEn(devolucion.devueltoEn) && !datos.aceptarVencido) {
                conflicto(CodigoError.VENCIDO, "El comprobante ya venció", actual)
            }
            val insertadas = Devoluciones.insertIgnore {
                it[Devoluciones.id] = devolucion.id
                it[comprobanteId] = id
                it[devueltoEn] = devolucion.devueltoEn
            }.insertedCount
            if (insertadas == 0) conflicto(CodigoError.ID_EN_USO, "Ese identificador ya está en uso")
            PiezasDevueltasTabla.batchInsert(devolucion.piezas) { pieza ->
                this[PiezasDevueltasTabla.devolucionId] = devolucion.id
                this[PiezasDevueltasTabla.posicion] = pieza.renglon
                this[PiezasDevueltasTabla.cantidad] = pieza.cantidad
            }
            Comprobantes.update({ Comprobantes.id eq id }) { it[revision] = nueva }
            checkNotNull(buscar(vendedor, Comprobantes.id eq id))
        }
    }

    /** El INSERT chocó con uno existente: es un reintento, un id repetido o un código repetido. */
    private fun resolverRepetido(vendedor: Uuid, nuevo: Comprobante): Comprobante {
        val existente = buscar(vendedor, Comprobantes.id eq nuevo.id)
        if (existente?.copy(devoluciones = emptyList()) == nuevo) return existente
        val idOcupado = Comprobantes.select(Comprobantes.id).where { Comprobantes.id eq nuevo.id }.any()
        if (idOcupado) conflicto(CodigoError.ID_EN_USO, "Ese identificador ya está en uso")
        conflicto(CodigoError.CODIGO_EN_USO, "Ese código ya está en uso; genera otro")
    }

    private fun exigirTiposPropios(vendedor: Uuid, renglones: List<Renglon>) {
        val pedidos = renglones.map { it.tipoImporteId }.toSet()
        val propios = TiposImporte.select(TiposImporte.id)
            .where { (TiposImporte.vendedorId eq vendedor) and (TiposImporte.id inList pedidos) }
            .map { it[TiposImporte.id] }
            .toSet()
        exigirValido(
            renglones.withIndex()
                .filter { (_, renglon) -> renglon.tipoImporteId !in propios }
                .map { (i, _) -> ErrorCampo("renglones[$i].tipoImporteId", "No está en tu catálogo") },
        )
    }

    private fun buscar(vendedor: Uuid, condicion: Op<Boolean>): Comprobante? =
        Comprobantes.selectAll()
            .where { (Comprobantes.vendedorId eq vendedor) and condicion }
            .toList()
            .aComprobantes()
            .singleOrNull()

    private fun List<ResultRow>.aComprobantes(): List<Comprobante> {
        if (isEmpty()) return emptyList()
        val ids = map { it[Comprobantes.id] }
        val renglones = Renglones.selectAll()
            .where { Renglones.comprobanteId inList ids }
            .orderBy(Renglones.posicion)
            .groupBy({ it[Renglones.comprobanteId] }) {
                Renglon(it[Renglones.tipoImporteId], it[Renglones.nombre], it[Renglones.valor], it[Renglones.cantidad])
            }
        val devoluciones = (Devoluciones innerJoin PiezasDevueltasTabla).selectAll()
            .where { Devoluciones.comprobanteId inList ids }
            .orderBy(Devoluciones.devueltoEn to SortOrder.ASC, PiezasDevueltasTabla.posicion to SortOrder.ASC)
            .groupBy { it[Devoluciones.id] }
            .values
            .groupBy({ it.first()[Devoluciones.comprobanteId] }) { filas ->
                Devolucion(
                    filas.first()[Devoluciones.id],
                    filas.first()[Devoluciones.devueltoEn],
                    filas.map { PiezasDevueltas(it[PiezasDevueltasTabla.posicion], it[PiezasDevueltasTabla.cantidad]) },
                )
            }
        return map { fila ->
            Comprobante(
                id = fila[Comprobantes.id],
                codigo = CodigoComprobante(fila[Comprobantes.codigo]),
                renglones = renglones.getValue(fila[Comprobantes.id]),
                creadoEn = fila[Comprobantes.creadoEn],
                venceEn = fila[Comprobantes.venceEn],
                devoluciones = devoluciones[fila[Comprobantes.id]].orEmpty(),
            )
        }
    }

    private companion object {
        const val NO_EXISTE = "No existe ningún comprobante tuyo con esos datos"
    }
}
