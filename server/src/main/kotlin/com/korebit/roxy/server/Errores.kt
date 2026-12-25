package com.korebit.roxy.server

import com.korebit.roxy.shared.CodigoError
import com.korebit.roxy.shared.Comprobante
import com.korebit.roxy.shared.ErrorApi
import com.korebit.roxy.shared.ErrorCampo
import io.ktor.http.HttpStatusCode

/** Error esperado que se responde tal cual a la app. */
class ErrorDeNegocio(val estado: HttpStatusCode, val error: ErrorApi) : Exception(error.mensaje)

fun noEncontrado(mensaje: String): Nothing =
    throw ErrorDeNegocio(HttpStatusCode.NotFound, ErrorApi(CodigoError.NO_ENCONTRADO, mensaje))

fun conflicto(codigo: CodigoError, mensaje: String, comprobante: Comprobante? = null): Nothing =
    throw ErrorDeNegocio(HttpStatusCode.Conflict, ErrorApi(codigo, mensaje, comprobante = comprobante))

fun datosInvalidos(vararg campos: ErrorCampo): Nothing = throw ErrorDeNegocio(
    HttpStatusCode.UnprocessableEntity,
    ErrorApi(CodigoError.DATOS_INVALIDOS, "Revisa los datos marcados", campos.toList()),
)

fun exigirValido(errores: List<ErrorCampo>) {
    if (errores.isNotEmpty()) datosInvalidos(*errores.toTypedArray())
}
