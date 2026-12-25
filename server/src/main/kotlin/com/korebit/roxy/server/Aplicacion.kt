package com.korebit.roxy.server

import com.korebit.roxy.shared.CodigoComprobante
import com.korebit.roxy.shared.CodigoError
import com.korebit.roxy.shared.ErrorApi
import com.korebit.roxy.shared.ErrorCampo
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

private const val MAXIMO_FOTO = 2L * 1024 * 1024
private const val MAXIMO_JSON = 128L * 1024
private val LIMITE_ACCESO = RateLimitName("acceso")

fun Application.roxy(
    base: BaseDeDatos,
    contrasenas: Contrasenas = Contrasenas(),
    reloj: Clock = Clock.System,
    intentosPorMinuto: Int = 10,
) {
    val cuentas = Cuentas(base, contrasenas, reloj)
    val catalogo = Catalogo(base, reloj)
    val comprobantes = RegistroComprobantes(base, reloj)
    monitor.subscribe(ApplicationStopped) { base.close() }

    install(CallLogging)
    install(ContentNegotiation) { json() }
    install(RequestBodyLimit) {
        bodyLimit { call -> if (call.request.path().endsWith("/foto")) MAXIMO_FOTO else MAXIMO_JSON }
    }
    install(RateLimit) {
        // Frena a quien intente adivinar contraseñas.
        register(LIMITE_ACCESO) {
            rateLimiter(limit = intentosPorMinuto, refillPeriod = 1.minutes)
            requestKey { it.request.origin.remoteHost }
        }
    }
    install(StatusPages) {
        exception<ErrorDeNegocio> { call, causa -> call.respond(causa.estado, causa.error) }
        exception<BadRequestException> { call, _ ->
            call.respond(
                HttpStatusCode.BadRequest,
                ErrorApi(CodigoError.DATOS_INVALIDOS, "La petición no tiene el formato esperado"),
            )
        }
        exception<ContentTransformationException> { call, _ ->
            call.respond(
                HttpStatusCode.UnsupportedMediaType,
                ErrorApi(CodigoError.DATOS_INVALIDOS, "Tipo de contenido no soportado"),
            )
        }
        exception<PayloadTooLargeException> { call, _ ->
            call.respond(
                HttpStatusCode.PayloadTooLarge,
                ErrorApi(CodigoError.DATOS_INVALIDOS, "El contenido es demasiado grande"),
            )
        }
        exception<Throwable> { call, causa ->
            call.application.log.error("Error no controlado", causa)
            call.respond(HttpStatusCode.InternalServerError, ErrorApi(CodigoError.INTERNO, "Algo falló en el servidor"))
        }
    }
    install(Authentication) {
        bearer { authenticate { credencial -> cuentas.autenticar(credencial.token) } }
    }

    routing {
        get("/salud") { call.respondText("ok") }
        route("/v1") {
            rateLimit(LIMITE_ACCESO) {
                post("/vendedores") { call.respond(HttpStatusCode.Created, cuentas.registrar(call.receive())) }
                post("/sesion") { call.respond(cuentas.iniciarSesion(call.receive())) }
            }
            authenticate {
                delete("/sesion") {
                    cuentas.cerrarSesion(call.vendedor())
                    call.respond(HttpStatusCode.NoContent)
                }
                get("/cambios") {
                    val desde = call.numero("desde", porDefecto = 0, rango = 0L..Long.MAX_VALUE)
                    val limite = call.numero("limite", porDefecto = 200, rango = 1L..200L).toInt()
                    call.respond(comprobantes.cambios(call.vendedor().id, desde, limite))
                }
                rutasCatalogo(catalogo)
                rutasComprobantes(comprobantes)
            }
        }
    }
}

private fun Route.rutasCatalogo(catalogo: Catalogo) = route("/tipos-importe") {
    put("/{id}") { call.respond(catalogo.guardar(call.vendedor().id, call.id(), call.receive())) }
    put("/{id}/foto") { call.respond(catalogo.guardarFoto(call.vendedor().id, call.id(), call.receive())) }
    get("/{id}/foto") {
        val foto = catalogo.foto(call.vendedor().id, call.id())
        call.response.header("X-Content-Type-Options", "nosniff")
        call.respondBytes(foto.contenido, foto.tipoContenido)
    }
}

private fun Route.rutasComprobantes(comprobantes: RegistroComprobantes) = route("/comprobantes") {
    get("/codigo/{codigo}") {
        val codigo = CodigoComprobante.leer(call.parameters["codigo"].orEmpty()) ?: noEncontrado("Código inválido")
        call.respond(comprobantes.obtener(call.vendedor().id, codigo))
    }
    get("/{id}") { call.respond(comprobantes.obtener(call.vendedor().id, call.id())) }
    put("/{id}") { call.respond(comprobantes.crear(call.vendedor().id, call.id(), call.receive())) }
    post("/{id}/devolucion") { call.respond(comprobantes.devolver(call.vendedor().id, call.id(), call.receive())) }
}

private fun ApplicationCall.vendedor(): VendedorActual = checkNotNull(principal())

private fun ApplicationCall.id(): Uuid =
    parameters["id"]?.let { runCatching { Uuid.parse(it) }.getOrNull() } ?: noEncontrado("Identificador inválido")

private fun ApplicationCall.numero(nombre: String, porDefecto: Long, rango: LongRange): Long {
    val texto = request.queryParameters[nombre] ?: return porDefecto
    val numero = texto.toLongOrNull()?.takeIf { it in rango }
    return numero ?: datosInvalidos(ErrorCampo(nombre, "Debe estar entre ${rango.first} y ${rango.last}"))
}
