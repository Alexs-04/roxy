package com.korebit.roxy.server

import com.korebit.roxy.shared.CATALOGO_INICIAL
import com.korebit.roxy.shared.Cambios
import com.korebit.roxy.shared.Categoria
import com.korebit.roxy.shared.Centavos
import com.korebit.roxy.shared.CodigoComprobante
import com.korebit.roxy.shared.CodigoError
import com.korebit.roxy.shared.Comprobante
import com.korebit.roxy.shared.CrearComprobante
import com.korebit.roxy.shared.ErrorApi
import com.korebit.roxy.shared.EstadoComprobante
import com.korebit.roxy.shared.GuardarTipoImporte
import com.korebit.roxy.shared.IniciarSesion
import com.korebit.roxy.shared.PiezasDevueltas
import com.korebit.roxy.shared.RegistrarDevolucion
import com.korebit.roxy.shared.RegistrarVendedor
import com.korebit.roxy.shared.Renglon
import com.korebit.roxy.shared.Sesion
import com.korebit.roxy.shared.TipoImporte
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

/** PostgreSQL real, temporal y propio de los tests; no toca ninguna base instalada. */
private val fuente by lazy { EmbeddedPostgres.start().postgresDatabase }

private class RelojFijo(var ahora: Instant = Instant.parse("2026-12-24T12:00:00Z")) : Clock {
    override fun now() = ahora
}

class ServidorTest {
    private val reloj = RelojFijo()
    private val contrasena = "secreta123"

    private fun probar(intentosPorMinuto: Int = 1_000, bloque: suspend ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application { roxy(BaseDeDatos.conectar(fuente), Contrasenas(1_000), reloj, intentosPorMinuto) }
            bloque()
        }

    private fun ApplicationTestBuilder.cliente(token: String? = null) = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            contentType(ContentType.Application.Json)
            token?.let { bearerAuth(it) }
        }
    }

    private suspend fun ApplicationTestBuilder.registrar(correo: String = "${Uuid.random()}@tienda.mx"): Sesion {
        val respuesta = cliente().post("/v1/vendedores") {
            setBody(RegistrarVendedor("Abarrotes Lupita", correo, contrasena))
        }
        assertEquals(HttpStatusCode.Created, respuesta.status)
        return respuesta.body()
    }

    private suspend fun ApplicationTestBuilder.vendedor() = cliente(registrar().token)

    private suspend fun HttpClient.cambios(desde: Long = 0, limite: Int = 200): Cambios =
        get("/v1/cambios?desde=$desde&limite=$limite").body()

    private suspend fun HttpClient.catalogo() = cambios().tiposImporte

    private suspend fun HttpClient.comprobantes() = cambios().comprobantes

    private fun devolucion(cantidad: Int = 3, renglon: Int = 0) =
        RegistrarDevolucion(Uuid.random(), reloj.ahora, listOf(PiezasDevueltas(renglon, cantidad)))

    private suspend fun HttpClient.cobro(venceEn: Instant? = null): CrearComprobante {
        val tipo = catalogo().first()
        return CrearComprobante(
            CodigoComprobante.generar(),
            listOf(Renglon(tipo.id, tipo.nombre, tipo.valor, 3)),
            reloj.ahora,
            venceEn,
        )
    }

    private suspend fun HttpClient.crear(datos: CrearComprobante, id: Uuid = Uuid.random()) =
        put("/v1/comprobantes/$id") { setBody(datos) }

    private suspend fun HttpClient.devolver(id: Uuid, datos: RegistrarDevolucion) =
        post("/v1/comprobantes/$id/devolucion") { setBody(datos) }

    private suspend fun assertError(estado: HttpStatusCode, codigo: CodigoError, respuesta: HttpResponse): ErrorApi {
        assertEquals(estado, respuesta.status)
        return respuesta.body<ErrorApi>().also { assertEquals(codigo, it.codigo) }
    }

    @Test
    fun `el vendedor nuevo recibe el catalogo inicial`() = probar {
        val catalogo = vendedor().catalogo()
        assertEquals(CATALOGO_INICIAL, catalogo)
    }

    @Test
    fun `sesion completa`() = probar {
        val correo = "Lupita.${Uuid.random()}@Tienda.mx"
        registrar(correo)
        val anonimo = cliente()
        assertError(
            HttpStatusCode.Conflict,
            CodigoError.CORREO_EN_USO,
            anonimo.post("/v1/vendedores") { setBody(RegistrarVendedor("Otra", correo.uppercase(), contrasena)) },
        )
        for (malo in listOf(IniciarSesion(correo, "incorrecta"), IniciarSesion("nadie@tienda.mx", contrasena))) {
            assertError(
                HttpStatusCode.Unauthorized,
                CodigoError.CREDENCIALES_INVALIDAS,
                anonimo.post("/v1/sesion") { setBody(malo) },
            )
        }
        val sesion: Sesion = anonimo.post("/v1/sesion") { setBody(IniciarSesion(" $correo ", contrasena)) }.body()
        val cliente = cliente(sesion.token)
        assertEquals(HttpStatusCode.OK, cliente.get("/v1/cambios").status)
        assertEquals(HttpStatusCode.NoContent, cliente.delete("/v1/sesion").status)
        assertEquals(HttpStatusCode.Unauthorized, cliente.get("/v1/cambios").status)
    }

    @Test
    fun `sin token o con la sesion vencida no hay acceso`() = probar {
        assertEquals(HttpStatusCode.Unauthorized, cliente().get("/v1/cambios").status)
        assertEquals(HttpStatusCode.Unauthorized, cliente("inventado").get("/v1/cambios").status)
        val cliente = vendedor()
        reloj.ahora += 91.days
        assertEquals(HttpStatusCode.Unauthorized, cliente.get("/v1/cambios").status)
    }

    @Test
    fun `limita los intentos de acceso`() = probar(intentosPorMinuto = 2) {
        val estados = List(3) { cliente().post("/v1/sesion") { setBody(IniciarSesion("a@b.mx", "x")) }.status }
        assertEquals(
            listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Unauthorized, HttpStatusCode.TooManyRequests),
            estados,
        )
    }

    @Test
    fun `crea y edita importes propios`() = probar {
        val cliente = vendedor()
        val id = Uuid.random()
        val caja = GuardarTipoImporte("Caja de madera", Categoria.OTRO, Centavos(4_550))
        repeat(2) { cliente.put("/v1/tipos-importe/$id") { setBody(caja) } }
        cliente.put("/v1/tipos-importe/$id") { setBody(caja.copy(valor = Centavos.dePesos(60), activo = false)) }
        assertEquals(
            listOf(TipoImporte(id, "Caja de madera", Categoria.OTRO, Centavos.dePesos(60), activo = false)),
            cliente.catalogo().filter { it.id == id },
        )
        val error = assertError(
            HttpStatusCode.UnprocessableEntity,
            CodigoError.DATOS_INVALIDOS,
            cliente.put("/v1/tipos-importe/$id") { setBody(caja.copy(nombre = "", valor = Centavos(-1))) },
        )
        assertEquals(listOf("nombre", "valor"), error.campos.map { it.campo })
    }

    @Test
    fun `guarda la foto del producto`() = probar {
        val cliente = vendedor()
        val id = cliente.catalogo().first().id
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        suspend fun subir(bytes: ByteArray) = cliente.put("/v1/tipos-importe/$id/foto") {
            contentType(ContentType.Application.OctetStream)
            setBody(bytes)
        }
        assertError(HttpStatusCode.NotFound, CodigoError.NO_ENCONTRADO, cliente.get("/v1/tipos-importe/$id/foto"))
        val guardado: TipoImporte = subir(png).body()
        assertNotNull(guardado.fotoActualizadaEn)
        val foto = cliente.get("/v1/tipos-importe/$id/foto")
        assertEquals(ContentType.Image.PNG, foto.contentType())
        assertContentEquals(png, foto.bodyAsBytes())

        assertError(
            HttpStatusCode.UnprocessableEntity,
            CodigoError.DATOS_INVALIDOS,
            subir("<script>".toByteArray()),
        )
        assertError(
            HttpStatusCode.PayloadTooLarge,
            CodigoError.DATOS_INVALIDOS,
            subir(png + ByteArray(2 * 1024 * 1024)),
        )
    }

    @Test
    fun `cobra, consulta y devuelve`() = probar {
        val cliente = vendedor()
        val id = Uuid.random()
        val creado: Comprobante = cliente.crear(cliente.cobro(venceEn = reloj.ahora + 30.days), id).body()
        assertTrue(creado.devoluciones.isEmpty())
        assertEquals(creado, cliente.get("/v1/comprobantes/$id").body())
        val dictado = creado.codigo.valor.lowercase().removePrefix("rx-")
        assertEquals(creado, cliente.get("/v1/comprobantes/codigo/$dictado").body())

        reloj.ahora += 1.days
        cliente.devolver(id, devolucion(cantidad = 1))
        val parcial: Comprobante = cliente.get("/v1/comprobantes/$id").body()
        assertEquals(listOf(2), parcial.pendientes)
        assertEquals(EstadoComprobante.VIGENTE, parcial.estado(reloj.ahora))
        assertError(HttpStatusCode.Conflict, CodigoError.YA_DEVUELTO, cliente.devolver(id, devolucion(cantidad = 3)))

        val devuelto: Comprobante = cliente.devolver(id, devolucion(cantidad = 2)).body()
        assertEquals(EstadoComprobante.DEVUELTO, devuelto.estado(reloj.ahora))
        assertEquals(listOf(devuelto), cliente.comprobantes())
    }

    @Test
    fun `los cambios llegan por tramos y sin huecos`() = probar {
        val cliente = vendedor()
        val ids = List(5) { Uuid.random() }
        ids.forEach { cliente.crear(cliente.cobro(), it) }
        cliente.devolver(ids[0], devolucion())

        val recibidos = mutableListOf<Uuid>()
        var tramo = cliente.cambios(limite = 3)
        assertEquals(3, tramo.tiposImporte.size)
        while (true) {
            recibidos += tramo.comprobantes.map { it.id }
            if (!tramo.hayMas) break
            tramo = cliente.cambios(tramo.revision, limite = 3)
        }
        // El devuelto cambió al final, así que llega al último y una sola vez.
        assertEquals(ids.drop(1) + ids[0], recibidos)

        val alDia = cliente.cambios(tramo.revision)
        assertEquals(Cambios(tramo.revision, emptyList(), emptyList(), hayMas = false), alDia)
        cliente.devolver(ids[1], devolucion(cantidad = 1))
        assertEquals(listOf(ids[1]), cliente.cambios(tramo.revision).comprobantes.map { it.id })
    }

    @Test
    fun `no se puede devolver dos veces, pero si reintentar`() = probar {
        val cliente = vendedor()
        val id = Uuid.random()
        cliente.crear(cliente.cobro(), id)
        val devolucion = devolucion()
        val primera: Comprobante = cliente.devolver(id, devolucion).body()
        assertEquals(primera, cliente.devolver(id, devolucion).body())
        val error = assertError(
            HttpStatusCode.Conflict,
            CodigoError.YA_DEVUELTO,
            cliente.devolver(id, devolucion.copy(id = Uuid.random())),
        )
        assertEquals(primera, error.comprobante)
    }

    @Test
    fun `de varias devoluciones simultaneas solo gana una`() = probar {
        val cliente = vendedor()
        val id = Uuid.random()
        cliente.crear(cliente.cobro(), id)
        val estados = coroutineScope {
            List(8) { async { cliente.devolver(id, devolucion(cantidad = 2)).status } }.awaitAll()
        }
        assertEquals(1, estados.count { it == HttpStatusCode.OK }, "$estados")
        assertEquals(7, estados.count { it == HttpStatusCode.Conflict }, "$estados")
    }

    @Test
    fun `un comprobante vencido exige confirmacion`() = probar {
        val cliente = vendedor()
        val id = Uuid.random()
        cliente.crear(cliente.cobro(venceEn = reloj.ahora + 1.days), id)
        reloj.ahora += 2.days
        val devolucion = devolucion()
        assertError(HttpStatusCode.Conflict, CodigoError.VENCIDO, cliente.devolver(id, devolucion))
        assertEquals(HttpStatusCode.OK, cliente.devolver(id, devolucion.copy(aceptarVencido = true)).status)
    }

    @Test
    fun `reenviar un cobro no lo duplica ni lo altera`() = probar {
        val cliente = vendedor()
        val id = Uuid.random()
        val cobro = cliente.cobro()
        val respuestas = coroutineScope { List(4) { async { cliente.crear(cobro, id) } }.awaitAll() }
        assertTrue(respuestas.all { it.status == HttpStatusCode.OK })
        assertEquals(1, cliente.comprobantes().size)

        val ajeno = cobro.copy(renglones = cobro.renglones.map { it.copy(tipoImporteId = Uuid.random()) })
        assertError(HttpStatusCode.UnprocessableEntity, CodigoError.DATOS_INVALIDOS, cliente.crear(ajeno))
        val alterado = cobro.copy(renglones = cobro.renglones.map { it.copy(cantidad = 99) })
        assertError(HttpStatusCode.Conflict, CodigoError.ID_EN_USO, cliente.crear(alterado, id))
        assertError(HttpStatusCode.Conflict, CodigoError.CODIGO_EN_USO, cliente.crear(cobro))
    }

    @Test
    fun `cambiar el precio no altera lo ya cobrado`() = probar {
        val cliente = vendedor()
        val id = Uuid.random()
        val creado: Comprobante = cliente.crear(cliente.cobro(), id).body()
        val tipo = cliente.catalogo().first()
        cliente.put("/v1/tipos-importe/${tipo.id}") {
            setBody(GuardarTipoImporte("Otro nombre", tipo.categoria, tipo.valor + Centavos.dePesos(5)))
        }
        assertNotEquals(tipo, cliente.catalogo().first { it.id == tipo.id })
        assertEquals(creado, cliente.get("/v1/comprobantes/$id").body())
    }

    @Test
    fun `un vendedor no ve ni toca lo de otro`() = probar {
        val dueno = vendedor()
        val intruso = vendedor()
        val id = Uuid.random()
        val cobro = dueno.cobro()
        dueno.crear(cobro, id)
        val tipo = dueno.catalogo().first()

        val ajeno = HttpStatusCode.NotFound to CodigoError.NO_ENCONTRADO
        val devolucion = devolucion()
        assertError(ajeno.first, ajeno.second, intruso.get("/v1/comprobantes/$id"))
        assertError(ajeno.first, ajeno.second, intruso.get("/v1/comprobantes/codigo/${cobro.codigo}"))
        assertError(ajeno.first, ajeno.second, intruso.devolver(id, devolucion))
        assertEquals(emptyList(), intruso.comprobantes())
                assertError(HttpStatusCode.Conflict, CodigoError.ID_EN_USO, intruso.crear(intruso.cobro(), id))
        intruso.put("/v1/tipos-importe/${tipo.id}") {
            setBody(GuardarTipoImporte("Robado", Categoria.OTRO, Centavos(1)))
        }
        assertEquals(tipo, dueno.catalogo().first { it.id == tipo.id })
    }

    @Test
    fun `responde con claridad a peticiones mal formadas`() = probar {
        val cliente = vendedor()
        val malo = cliente.put("/v1/comprobantes/${Uuid.random()}") { setBody("""{"codigo":"XX"}""") }
        assertError(HttpStatusCode.BadRequest, CodigoError.DATOS_INVALIDOS, malo)
        val textoPlano = cliente.put("/v1/comprobantes/${Uuid.random()}") {
            contentType(ContentType.Text.Plain)
            setBody("hola")
        }
        assertError(HttpStatusCode.UnsupportedMediaType, CodigoError.DATOS_INVALIDOS, textoPlano)
        assertError(HttpStatusCode.NotFound, CodigoError.NO_ENCONTRADO, cliente.get("/v1/comprobantes/no-es-uuid"))
        assertError(
            HttpStatusCode.UnprocessableEntity,
            CodigoError.DATOS_INVALIDOS,
            cliente.get("/v1/cambios?limite=0"),
        )
    }
}
