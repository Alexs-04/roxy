package com.korebit.roxy.server

import com.korebit.roxy.shared.ErrorCampo
import com.korebit.roxy.shared.GuardarTipoImporte
import com.korebit.roxy.shared.TipoImporte
import io.ktor.http.ContentType
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert
import kotlin.time.Clock
import kotlin.uuid.Uuid

class Foto(val tipoContenido: ContentType, val contenido: ByteArray)

class Catalogo(private val base: BaseDeDatos, private val reloj: Clock) {
    /** Crea o reemplaza. El id lo pone la app, así que repetir la petición no duplica nada. */
    suspend fun guardar(vendedor: Uuid, id: Uuid, datos: GuardarTipoImporte): TipoImporte {
        exigirValido(datos.validar())
        return base.transaccion {
            val nueva = siguienteRevision(vendedor)
            TiposImporte.upsert(onUpdateExclude = listOf(TiposImporte.fotoActualizadaEn)) {
                it[vendedorId] = vendedor
                it[TiposImporte.id] = id
                it[nombre] = datos.nombre.trim()
                it[categoria] = datos.categoria
                it[valor] = datos.valor
                it[activo] = datos.activo
                it[revision] = nueva
            }
            TiposImporte.selectAll().where { propio(vendedor, id) }.single().aTipoImporte()
        }
    }

    suspend fun guardarFoto(vendedor: Uuid, id: Uuid, contenido: ByteArray): TipoImporte {
        val tipo = tipoDeImagen(contenido)
            ?: datosInvalidos(ErrorCampo("foto", "Debe ser una imagen JPEG, PNG o WebP"))
        return base.transaccion {
            val nueva = siguienteRevision(vendedor)
            val actualizados = TiposImporte.update({ propio(vendedor, id) }) {
                it[fotoActualizadaEn] = reloj.now().enMilisegundos()
                it[revision] = nueva
            }
            if (actualizados == 0) noEncontrado("No existe ese importe")
            FotosTipoImporte.upsert {
                it[vendedorId] = vendedor
                it[tipoImporteId] = id
                it[tipoContenido] = tipo.toString()
                it[FotosTipoImporte.contenido] = contenido
            }
            TiposImporte.selectAll().where { propio(vendedor, id) }.single().aTipoImporte()
        }
    }

    suspend fun foto(vendedor: Uuid, id: Uuid): Foto = base.transaccion {
        FotosTipoImporte.selectAll()
            .where { (FotosTipoImporte.vendedorId eq vendedor) and (FotosTipoImporte.tipoImporteId eq id) }
            .singleOrNull()
            ?.let { Foto(ContentType.parse(it[FotosTipoImporte.tipoContenido]), it[FotosTipoImporte.contenido]) }
            ?: noEncontrado("Ese importe no tiene foto")
    }

    private fun propio(vendedor: Uuid, id: Uuid) =
        (TiposImporte.id eq id) and (TiposImporte.vendedorId eq vendedor)
}

internal fun ResultRow.aTipoImporte() = TipoImporte(
    id = this[TiposImporte.id],
    nombre = this[TiposImporte.nombre],
    categoria = this[TiposImporte.categoria],
    valor = this[TiposImporte.valor],
    activo = this[TiposImporte.activo],
    fotoActualizadaEn = this[TiposImporte.fotoActualizadaEn],
)

/** Se decide por el contenido; el Content-Type que declare el cliente no es de fiar. */
internal fun tipoDeImagen(bytes: ByteArray): ContentType? {
    fun tiene(posicion: Int, vararg firma: Int) =
        bytes.size >= posicion + firma.size && firma.indices.all { bytes[posicion + it] == firma[it].toByte() }
    return when {
        tiene(0, 0xFF, 0xD8, 0xFF) -> ContentType.Image.JPEG
        tiene(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> ContentType.Image.PNG
        tiene(0, 0x52, 0x49, 0x46, 0x46) && tiene(8, 0x57, 0x45, 0x42, 0x50) -> ContentType("image", "webp")
        else -> null
    }
}
