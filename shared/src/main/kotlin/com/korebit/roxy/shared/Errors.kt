package com.korebit.roxy.shared

import kotlinx.serialization.Serializable

@Serializable
enum class ErrorCode {
    INVALID_DATA,
    INVALID_CREDENTIALS,
    EMAIL_IN_USE,
    NOT_FOUND,
    ID_IN_USE,
    CODE_IN_USE,
    ALREADY_REFUNDED,
    EXPIRED,
    INTERNAL,
}

@Serializable
data class FieldError(val field: String, val message: String)

@Serializable
data class ErrorApi(
    val code: ErrorCode,
    val message: String,
    val fields: List<FieldError> = emptyList(),
    /** The conflicting receipt, so the app can show, for example, when it was refunded. */
    val receipt: Receipt? = null,
)

internal class Validation {
    val errors = mutableListOf<FieldError>()

    inline fun ensure(condition: Boolean, field: String, message: () -> String) {
        if (!condition) errors += FieldError(field, message())
    }

    fun text(field: String, value: String, max: Int) {
        ensure(value.isNotBlank() && value.length <= max, field) { "Es obligatorio, máximo $max caracteres" }
        ensure(value.none(Char::isISOControl), field) { "Contiene caracteres no permitidos" }
    }
}

internal inline fun validation(block: Validation.() -> Unit): List<FieldError> = Validation().apply(block).errors
