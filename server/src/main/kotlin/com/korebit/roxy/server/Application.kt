package com.korebit.roxy.server

import com.korebit.roxy.shared.ErrorApi
import com.korebit.roxy.shared.ErrorCode
import com.korebit.roxy.shared.FieldError
import com.korebit.roxy.shared.ReceiptCode
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.auth.principal
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.ContentTransformationException
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid

private const val MAX_PHOTO_BYTES = 2L * 1024 * 1024
private const val MAX_JSON_BYTES = 128L * 1024
private val SIGN_IN_LIMIT = RateLimitName("sign-in")

fun Application.roxy(
    database: ServerDatabase,
    passwordHasher: PasswordHasher = PasswordHasher(),
    clock: Clock = Clock.System,
    attemptsPerMinute: Int = 10,
) {
    val accounts = Accounts(database, passwordHasher, clock)
    val catalog = Catalog(database, clock)
    val receipts = ReceiptLedger(database, clock)
    monitor.subscribe(ApplicationStopped) { database.close() }

    install(CallLogging)
    install(ContentNegotiation) { json() }
    install(RequestBodyLimit) {
        bodyLimit { call -> if (call.request.path().endsWith("/photo")) MAX_PHOTO_BYTES else MAX_JSON_BYTES }
    }
    install(RateLimit) {
        // Slows down anyone trying to guess passwords.
        register(SIGN_IN_LIMIT) {
            rateLimiter(limit = attemptsPerMinute, refillPeriod = 1.minutes)
            requestKey { it.request.origin.remoteHost }
        }
    }
    install(StatusPages) {
        exception<BusinessException> { call, cause -> call.respond(cause.status, cause.error) }
        exception<BadRequestException> { call, _ ->
            call.respond(
                HttpStatusCode.BadRequest,
                ErrorApi(ErrorCode.INVALID_DATA, "La petición no tiene el formato esperado"),
            )
        }
        exception<ContentTransformationException> { call, _ ->
            call.respond(
                HttpStatusCode.UnsupportedMediaType,
                ErrorApi(ErrorCode.INVALID_DATA, "Tipo de contenido no soportado"),
            )
        }
        exception<PayloadTooLargeException> { call, _ ->
            call.respond(
                HttpStatusCode.PayloadTooLarge,
                ErrorApi(ErrorCode.INVALID_DATA, "El contenido es demasiado grande"),
            )
        }
        exception<Throwable> { call, cause ->
            call.application.log.error("Unhandled error", cause)
            call.respond(HttpStatusCode.InternalServerError, ErrorApi(ErrorCode.INTERNAL, "Algo falló en el servidor"))
        }
    }
    install(Authentication) {
        bearer { authenticate { credential -> accounts.authenticate(credential.token) } }
    }

    routing {
        get("/health") { call.respondText("ok") }
        route("/v1") {
            rateLimit(SIGN_IN_LIMIT) {
                post("/sellers") { call.respond(HttpStatusCode.Created, accounts.register(call.receive())) }
                post("/session") { call.respond(accounts.signIn(call.receive())) }
            }
            authenticate {
                delete("/session") {
                    accounts.signOut(call.seller())
                    call.respond(HttpStatusCode.NoContent)
                }
                get("/changes") {
                    val since = call.number("since", default = 0, range = 0L..Long.MAX_VALUE)
                    val limit = call.number("limit", default = 200, range = 1L..200L).toInt()
                    call.respond(receipts.changes(call.seller().id, since, limit))
                }
                catalogRoutes(catalog)
                receiptRoutes(receipts)
            }
        }
    }
}

private fun Route.catalogRoutes(catalog: Catalog) = route("/deposit-types") {
    put("/{id}") { call.respond(catalog.save(call.seller().id, call.id(), call.receive())) }
    put("/{id}/photo") { call.respond(catalog.savePhoto(call.seller().id, call.id(), call.receive())) }
    get("/{id}/photo") {
        val photo = catalog.photo(call.seller().id, call.id())
        call.response.header("X-Content-Type-Options", "nosniff")
        call.respondBytes(photo.content, photo.contentType)
    }
}

private fun Route.receiptRoutes(receipts: ReceiptLedger) = route("/receipts") {
    get("/code/{code}") {
        val code = ReceiptCode.parse(call.parameters["code"].orEmpty()) ?: notFound("Código inválido")
        call.respond(receipts.find(call.seller().id, code))
    }
    get("/{id}") { call.respond(receipts.find(call.seller().id, call.id())) }
    put("/{id}") { call.respond(receipts.create(call.seller().id, call.id(), call.receive())) }
    post("/{id}/refunds") { call.respond(receipts.refund(call.seller().id, call.id(), call.receive())) }
}

private fun ApplicationCall.seller(): CurrentSeller = checkNotNull(principal())

private fun ApplicationCall.id(): Uuid =
    parameters["id"]?.let { runCatching { Uuid.parse(it) }.getOrNull() } ?: notFound("Identificador inválido")

private fun ApplicationCall.number(name: String, default: Long, range: LongRange): Long {
    val text = request.queryParameters[name] ?: return default
    val number = text.toLongOrNull()?.takeIf { it in range }
    return number ?: invalidData(FieldError(name, "Debe estar entre ${range.first} y ${range.last}"))
}
