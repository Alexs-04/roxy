package com.korebit.roxy.server

import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty

fun main() {
    val configuracion = Configuracion.delEntorno()
    val base = BaseDeDatos.conectar(configuracion)
    embeddedServer(Netty, port = configuracion.puerto, host = configuracion.host) { roxy(base) }
        .start(wait = true)
}

data class Configuracion(
    val host: String,
    val puerto: Int,
    val urlBase: String,
    val usuarioBase: String,
    val contrasenaBase: String,
) {
    override fun toString() = "Configuracion(host=$host, puerto=$puerto)"

    companion object {
        fun delEntorno(entorno: Map<String, String> = System.getenv()): Configuracion {
            fun obligatoria(nombre: String) =
                requireNotNull(entorno[nombre]) { "Falta la variable de entorno $nombre (ver README)" }
            return Configuracion(
                // Solo local por defecto. Para exponerlo, usar HOST=0.0.0.0 detrás de un proxy con HTTPS.
                host = entorno["HOST"] ?: "127.0.0.1",
                puerto = entorno["PORT"]?.toInt() ?: 8080,
                urlBase = obligatoria("DATABASE_URL"),
                usuarioBase = obligatoria("DATABASE_USER"),
                contrasenaBase = obligatoria("DATABASE_PASSWORD"),
            )
        }
    }
}
