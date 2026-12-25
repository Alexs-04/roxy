package com.korebit.roxy.shared

import kotlinx.serialization.Serializable

@Serializable
enum class CodigoError {
    DATOS_INVALIDOS,
    CREDENCIALES_INVALIDAS,
    CORREO_EN_USO,
    NO_ENCONTRADO,
    ID_EN_USO,
    CODIGO_EN_USO,
    YA_DEVUELTO,
    VENCIDO,
    INTERNO,
}

@Serializable
data class ErrorCampo(val campo: String, val mensaje: String)

@Serializable
data class ErrorApi(
    val codigo: CodigoError,
    val mensaje: String,
    val campos: List<ErrorCampo> = emptyList(),
    /** El comprobante en conflicto, para que la app muestre, por ejemplo, cuándo se devolvió. */
    val comprobante: Comprobante? = null,
)

internal class Validacion {
    val errores = mutableListOf<ErrorCampo>()

    inline fun exigir(condicion: Boolean, campo: String, mensaje: () -> String) {
        if (!condicion) errores += ErrorCampo(campo, mensaje())
    }

    fun texto(campo: String, valor: String, maximo: Int) {
        exigir(valor.isNotBlank() && valor.length <= maximo, campo) { "Es obligatorio, máximo $maximo caracteres" }
        exigir(valor.none(Char::isISOControl), campo) { "Contiene caracteres no permitidos" }
    }
}

internal inline fun validacion(bloque: Validacion.() -> Unit): List<ErrorCampo> = Validacion().apply(bloque).errores
