package com.korebit.roxy.shared

import kotlinx.serialization.Serializable
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val FORMATO_CORREO = Regex("""[^\s@]+@[^\s@]+\.[^\s@]+""")

@Serializable
data class Vendedor(val id: Uuid, val negocio: String, val correo: String)

@Serializable
data class RegistrarVendedor(val negocio: String, val correo: String, val contrasena: String) {
    fun validar(): List<ErrorCampo> = validacion {
        texto("negocio", negocio, Limites.NOMBRE)
        texto("correo", correo, Limites.CORREO)
        exigir(FORMATO_CORREO.matches(correo.trim()), "correo") { "No parece un correo válido" }
        exigir(contrasena.length in Limites.CONTRASENA, "contrasena") {
            "Debe tener entre ${Limites.CONTRASENA.first} y ${Limites.CONTRASENA.last} caracteres"
        }
    }

    // Sin esto, el toString() generado escribiría la contraseña en cualquier log.
    override fun toString() = "RegistrarVendedor(negocio=$negocio)"
}

@Serializable
data class IniciarSesion(val correo: String, val contrasena: String) {
    override fun toString() = "IniciarSesion"
}

@Serializable
data class Sesion(val token: String, val expiraEn: Instant, val vendedor: Vendedor) {
    override fun toString() = "Sesion(vendedor=${vendedor.id})"
}
