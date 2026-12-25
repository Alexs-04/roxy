package com.korebit.roxy.shared

import kotlinx.serialization.Serializable
import kotlin.time.Instant
import kotlin.uuid.Uuid

/** Agrupa los importes y decide qué ilustración mostrar cuando no hay foto propia. */
@Serializable
enum class Categoria { REFRESCO, CERVEZA, AGUA, OTRO }

/** Un importe del catálogo del vendedor, por ejemplo "Envase Coca-Cola 2 L" a $10. */
@Serializable
data class TipoImporte(
    val id: Uuid,
    val nombre: String,
    val categoria: Categoria,
    val valor: Centavos,
    /** Los inactivos ya no se ofrecen al cobrar, pero siguen en los comprobantes existentes. */
    val activo: Boolean = true,
    /** `null` si no tiene foto. Cambia con cada foto nueva, así que sirve para invalidar la caché. */
    val fotoActualizadaEn: Instant? = null,
)

@Serializable
data class GuardarTipoImporte(
    val nombre: String,
    val categoria: Categoria,
    val valor: Centavos,
    val activo: Boolean = true,
) {
    fun validar(): List<ErrorCampo> = validacion {
        texto("nombre", nombre, Limites.NOMBRE)
        exigir(valor in Limites.VALOR, "valor") {
            "Debe estar entre ${Limites.VALOR.start.formatear()} y ${Limites.VALOR.endInclusive.formatear()}"
        }
    }
}

/**
 * Importes con los que arranca cada vendedor. Son editables, igual que los que registre él mismo.
 * Los ids son fijos para que la app y el servidor hablen del mismo importe y no se dupliquen al
 * sincronizar; no deben cambiar nunca.
 */
val CATALOGO_INICIAL: List<TipoImporte> = listOf(
    inicial("5b1f0c1e-6d0a-4c57-9a53-2f7a4f0c0001", "Envase Coca-Cola 2 L", Categoria.REFRESCO, 10),
    inicial("5b1f0c1e-6d0a-4c57-9a53-2f7a4f0c0002", "Envase Mega Corona 1.6 L", Categoria.CERVEZA, 15),
    inicial("5b1f0c1e-6d0a-4c57-9a53-2f7a4f0c0003", "Garrafón Epura 20 L", Categoria.AGUA, 120),
)

private fun inicial(id: String, nombre: String, categoria: Categoria, pesos: Int) =
    TipoImporte(Uuid.parse(id), nombre, categoria, Centavos.dePesos(pesos))
