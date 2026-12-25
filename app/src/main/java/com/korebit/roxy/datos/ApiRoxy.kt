package com.korebit.roxy.datos

import com.korebit.roxy.shared.Cambios
import com.korebit.roxy.shared.CodigoError
import com.korebit.roxy.shared.CrearComprobante
import com.korebit.roxy.shared.ErrorApi
import com.korebit.roxy.shared.GuardarTipoImporte
import com.korebit.roxy.shared.IniciarSesion
import com.korebit.roxy.shared.RegistrarDevolucion
import com.korebit.roxy.shared.RegistrarVendedor
import com.korebit.roxy.shared.Sesion
import com.korebit.roxy.shared.TipoImporte
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/** El servidor respondió con un error; [error] es `null` si no venía de nuestra API. */
class ErrorServidor(val estado: HttpStatusCode, val error: ErrorApi?) :
    Exception(error?.mensaje ?: "El servidor respondió ${estado.value}") {
    val codigo: CodigoError? get() = error?.codigo

    /** Sin cuerpo es el 401 de un token que ya no sirve; con cuerpo, una contraseña incorrecta. */
    val sesionVencida get() = estado == HttpStatusCode.Unauthorized && error == null
}

class ApiRoxy(url: String) {
    private val http = HttpClient(OkHttp) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            requestTimeoutMillis = 30_000
        }
        defaultRequest {
            url(if (url.endsWith("/")) url else "$url/")
            contentType(ContentType.Application.Json)
        }
    }

    suspend fun registrar(datos: RegistrarVendedor): Sesion =
        llamar(HttpMethod.Post, "v1/vendedores") { setBody(datos) }.body()

    suspend fun iniciarSesion(datos: IniciarSesion): Sesion =
        llamar(HttpMethod.Post, "v1/sesion") { setBody(datos) }.body()

    suspend fun cerrarSesion(token: String) {
        llamar(HttpMethod.Delete, "v1/sesion", token)
    }

    suspend fun cambios(token: String, desde: Long): Cambios =
        llamar(HttpMethod.Get, "v1/cambios?desde=$desde", token).body()

    suspend fun guardarTipo(token: String, id: String, datos: GuardarTipoImporte) {
        llamar(HttpMethod.Put, "v1/tipos-importe/$id", token) { setBody(datos) }
    }

    suspend fun subirFoto(token: String, id: String, foto: ByteArray): TipoImporte =
        llamar(HttpMethod.Put, "v1/tipos-importe/$id/foto", token) {
            contentType(ContentType.Application.OctetStream)
            setBody(foto)
        }.body()

    suspend fun bajarFoto(token: String, id: String): ByteArray =
        llamar(HttpMethod.Get, "v1/tipos-importe/$id/foto", token).bodyAsBytes()

    suspend fun crearComprobante(token: String, id: String, datos: CrearComprobante) {
        llamar(HttpMethod.Put, "v1/comprobantes/$id", token) { setBody(datos) }
    }

    suspend fun devolver(token: String, comprobanteId: String, datos: RegistrarDevolucion) {
        llamar(HttpMethod.Post, "v1/comprobantes/$comprobanteId/devolucion", token) { setBody(datos) }
    }

    private suspend fun llamar(
        metodo: HttpMethod,
        ruta: String,
        token: String? = null,
        configurar: HttpRequestBuilder.() -> Unit = {},
    ): HttpResponse {
        val respuesta = http.request(ruta) {
            method = metodo
            token?.let { bearerAuth(it) }
            configurar()
        }
        if (respuesta.status.isSuccess()) return respuesta
        throw ErrorServidor(respuesta.status, runCatching { respuesta.body<ErrorApi>() }.getOrNull())
    }
}
