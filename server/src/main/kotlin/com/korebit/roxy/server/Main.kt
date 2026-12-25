package com.korebit.roxy.server

import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty

fun main() {
    val config = ServerConfig.fromEnvironment()
    val database = ServerDatabase.connect(config)
    embeddedServer(Netty, port = config.port, host = config.host) { roxy(database) }
        .start(wait = true)
}

data class ServerConfig(
    val host: String,
    val port: Int,
    val databaseUrl: String,
    val databaseUser: String,
    val databasePassword: String,
) {
    override fun toString() = "ServerConfig(host=$host, port=$port)"

    companion object {
        fun fromEnvironment(environment: Map<String, String> = System.getenv()): ServerConfig {
            fun required(name: String) =
                requireNotNull(environment[name]) { "Missing environment variable $name (see README)" }
            return ServerConfig(
                // Local only by default. To expose it, use HOST=0.0.0.0 behind an HTTPS proxy.
                host = environment["HOST"] ?: "127.0.0.1",
                port = environment["PORT"]?.toInt() ?: 8080,
                databaseUrl = required("DATABASE_URL"),
                databaseUser = required("DATABASE_USER"),
                databasePassword = required("DATABASE_PASSWORD"),
            )
        }
    }
}
