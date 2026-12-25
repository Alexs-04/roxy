package com.korebit.roxy.server

import com.korebit.roxy.shared.ErrorApi
import com.korebit.roxy.shared.ErrorCode
import com.korebit.roxy.shared.FieldError
import com.korebit.roxy.shared.Receipt
import io.ktor.http.HttpStatusCode

/** Expected error, sent to the app as is. */
class BusinessException(val status: HttpStatusCode, val error: ErrorApi) : Exception(error.message)

fun notFound(message: String): Nothing =
    throw BusinessException(HttpStatusCode.NotFound, ErrorApi(ErrorCode.NOT_FOUND, message))

fun conflict(code: ErrorCode, message: String, receipt: Receipt? = null): Nothing =
    throw BusinessException(HttpStatusCode.Conflict, ErrorApi(code, message, receipt = receipt))

fun invalidData(vararg fields: FieldError): Nothing = throw BusinessException(
    HttpStatusCode.UnprocessableEntity,
    ErrorApi(ErrorCode.INVALID_DATA, "Revisa los datos marcados", fields.toList()),
)

fun ensureValid(errors: List<FieldError>) {
    if (errors.isNotEmpty()) invalidData(*errors.toTypedArray())
}
