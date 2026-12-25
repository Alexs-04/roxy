package com.korebit.roxy.data

import com.korebit.roxy.shared.Changes
import com.korebit.roxy.shared.CreateReceipt
import com.korebit.roxy.shared.DepositType
import com.korebit.roxy.shared.ErrorApi
import com.korebit.roxy.shared.ErrorCode
import com.korebit.roxy.shared.RegisterRefund
import com.korebit.roxy.shared.RegisterSeller
import com.korebit.roxy.shared.SaveDepositType
import com.korebit.roxy.shared.Session
import com.korebit.roxy.shared.SignIn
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

/** The server answered with an error; [error] is `null` if it did not come from our API. */
class ServerException(val status: HttpStatusCode, val error: ErrorApi?) :
    Exception(error?.message ?: "El servidor respondió ${status.value}") {
    val code: ErrorCode? get() = error?.code

    /** A 401 without a body means the token is no longer valid; with a body, a wrong password. */
    val sessionExpired get() = status == HttpStatusCode.Unauthorized && error == null
}

class RoxyApi(url: String) {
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

    suspend fun register(data: RegisterSeller): Session =
        send(HttpMethod.Post, "v1/sellers") { setBody(data) }.body()

    suspend fun signIn(data: SignIn): Session =
        send(HttpMethod.Post, "v1/session") { setBody(data) }.body()

    suspend fun signOut(token: String) {
        send(HttpMethod.Delete, "v1/session", token)
    }

    suspend fun changes(token: String, since: Long): Changes =
        send(HttpMethod.Get, "v1/changes?since=$since", token).body()

    suspend fun saveType(token: String, id: String, data: SaveDepositType) {
        send(HttpMethod.Put, "v1/deposit-types/$id", token) { setBody(data) }
    }

    suspend fun uploadPhoto(token: String, id: String, photo: ByteArray): DepositType =
        send(HttpMethod.Put, "v1/deposit-types/$id/photo", token) {
            contentType(ContentType.Application.OctetStream)
            setBody(photo)
        }.body()

    suspend fun downloadPhoto(token: String, id: String): ByteArray =
        send(HttpMethod.Get, "v1/deposit-types/$id/photo", token).bodyAsBytes()

    suspend fun createReceipt(token: String, id: String, data: CreateReceipt) {
        send(HttpMethod.Put, "v1/receipts/$id", token) { setBody(data) }
    }

    suspend fun refund(token: String, receiptId: String, data: RegisterRefund) {
        send(HttpMethod.Post, "v1/receipts/$receiptId/refunds", token) { setBody(data) }
    }

    private suspend fun send(
        httpMethod: HttpMethod,
        path: String,
        token: String? = null,
        configure: HttpRequestBuilder.() -> Unit = {},
    ): HttpResponse {
        val response = http.request(path) {
            method = httpMethod
            token?.let { bearerAuth(it) }
            configure()
        }
        if (response.status.isSuccess()) return response
        throw ServerException(response.status, runCatching { response.body<ErrorApi>() }.getOrNull())
    }
}
