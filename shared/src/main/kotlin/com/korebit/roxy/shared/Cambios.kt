package com.korebit.roxy.shared

import kotlinx.serialization.Serializable

/** Lo que cambió en la cuenta del vendedor desde la última revisión que conoce la app. */
@Serializable
data class Cambios(
    /** Se manda en la siguiente consulta para recibir solo lo posterior. */
    val revision: Long,
    val tiposImporte: List<TipoImporte>,
    val comprobantes: List<Comprobante>,
    /** `true` si no cupo todo y hay que volver a pedir desde [revision]. */
    val hayMas: Boolean,
)
