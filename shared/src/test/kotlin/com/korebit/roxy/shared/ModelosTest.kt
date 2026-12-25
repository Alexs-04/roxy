package com.korebit.roxy.shared

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

class ModelosTest {
    private val ahora = Instant.parse("2026-12-24T12:00:00Z")

    private fun renglon(pesos: Int, cantidad: Int) =
        Renglon(Uuid.random(), "Envase", Centavos.dePesos(pesos), cantidad)

    private fun comprobante(venceEn: Instant? = null) =
        Comprobante(Uuid.random(), CodigoComprobante.generar(), listOf(renglon(10, 3), renglon(120, 1)), ahora, venceEn)

    @Test
    fun `formatea pesos mexicanos`() {
        assertEquals("$0.05 MXN", Centavos(5).formatear())
        assertEquals("$10.00 MXN", Centavos.dePesos(10).formatear())
        assertEquals("$1,234,567.89 MXN", Centavos(123_456_789).formatear())
        assertEquals("-$100.00 MXN", Centavos(-10_000).formatear())
    }

    @Test
    fun `suma el total de los renglones`() = assertEquals(Centavos.dePesos(150), comprobante().total)

    @Test
    fun `el estado depende de la vigencia y la devolucion`() {
        val conVigencia = comprobante(venceEn = ahora + 30.days)
        assertEquals(EstadoComprobante.VIGENTE, conVigencia.estado(ahora + 30.days - 1.milliseconds))
        assertEquals(EstadoComprobante.VENCIDO, conVigencia.estado(ahora + 30.days))
        assertEquals(EstadoComprobante.VIGENTE, comprobante().estado(ahora + 3650.days))
        val devuelto = conVigencia.copy(
            devoluciones = listOf(devolucion(0 to 3), devolucion(1 to 1)),
        )
        assertEquals(EstadoComprobante.DEVUELTO, devuelto.estado(ahora + 60.days))
    }

    private fun devolucion(vararg piezas: Pair<Int, Int>) =
        Devolucion(Uuid.random(), ahora + 1.days, piezas.map { (renglon, cantidad) -> PiezasDevueltas(renglon, cantidad) })

    @Test
    fun `una devolucion parcial deja el resto pendiente`() {
        val parcial = comprobante().copy(devoluciones = listOf(devolucion(0 to 1), devolucion(0 to 1, 1 to 1)))
        assertEquals(listOf(1, 0), parcial.pendientes)
        assertEquals(Centavos.dePesos(10), parcial.totalPendiente)
        assertEquals(EstadoComprobante.VIGENTE, parcial.estado(ahora))
        assertTrue(parcial.admite(listOf(PiezasDevueltas(0, 1))))
        for (exceso in listOf(PiezasDevueltas(0, 2), PiezasDevueltas(1, 1), PiezasDevueltas(2, 1), PiezasDevueltas(-1, 1))) {
            assertTrue(!parcial.admite(listOf(exceso)), "$exceso")
        }
    }

    @Test
    fun `valida las piezas de una devolucion`() {
        fun errores(vararg piezas: PiezasDevueltas) =
            RegistrarDevolucion(Uuid.random(), ahora, piezas.toList()).validar().map { it.campo }
        assertEquals(emptyList(), errores(PiezasDevueltas(0, 1), PiezasDevueltas(1, 1)))
        assertEquals(listOf("piezas"), errores())
        assertEquals(listOf("piezas"), errores(PiezasDevueltas(0, 0)))
        assertEquals(listOf("piezas"), errores(PiezasDevueltas(0, 1), PiezasDevueltas(0, 1)))
    }

    @Test
    fun `lee el codigo como lo teclee el vendedor`() {
        val codigo = CodigoComprobante("RX-7K4M2P")
        for (texto in listOf("RX-7K4M2P", "rx7k4m2p", " 7k4 m2p ", "7K4-M2P")) {
            assertEquals(codigo, CodigoComprobante.leer(texto), texto)
        }
        // Un cuerpo que empieza con RX no debe confundirse con el prefijo.
        assertEquals(CodigoComprobante("RX-RX4M2P"), CodigoComprobante.leer("rx4m2p"))
        for (texto in listOf("", "RX-", "7K4M2", "7K4M2PP", "7K4M20", "ñK4M2P")) {
            assertNull(CodigoComprobante.leer(texto), texto)
        }
    }

    @Test
    fun `los codigos generados son legibles`() = repeat(1_000) {
        val codigo = CodigoComprobante.generar()
        assertEquals(codigo, CodigoComprobante.leer(codigo.valor))
    }

    @Test
    fun `rechaza un codigo invalido al deserializar`() {
        assertEquals(CodigoComprobante("RX-7K4M2P"), Json.decodeFromString("\"RX-7K4M2P\""))
        assertFails { Json.decodeFromString<CodigoComprobante>("\"cualquier cosa\"") }
    }

    @Test
    fun `el QR conserva el id y rechaza otros QR`() {
        val id = Uuid.random()
        assertEquals(id, ContenidoQr.leer(ContenidoQr.escribir(id)))
        for (texto in listOf("https://example.com", "roxy:comprobante:123", id.toString())) {
            assertNull(ContenidoQr.leer(texto), texto)
        }
    }

    @Test
    fun `el comprobante sobrevive a JSON`() {
        val original = comprobante(venceEn = ahora + 1.days).copy(devoluciones = listOf(devolucion(0 to 2)))
        assertEquals(original, Json.decodeFromString(Json.encodeToString(original)))
    }

    @Test
    fun `valida los datos de entrada`() {
        val valido = GuardarTipoImporte("Caja", Categoria.OTRO, Centavos.dePesos(50))
        assertTrue(valido.validar().isEmpty())
        assertEquals(listOf("nombre"), valido.copy(nombre = " ").validar().map { it.campo })
        assertEquals(listOf("nombre"), valido.copy(nombre = "a\u0000b").validar().map { it.campo })
        assertEquals(listOf("valor"), valido.copy(valor = Centavos(0)).validar().map { it.campo })

        val cobro = CrearComprobante(CodigoComprobante.generar(), listOf(renglon(10, 1)), ahora)
        assertTrue(cobro.validar(ahora).isEmpty())
        assertEquals(listOf("renglones"), cobro.copy(renglones = emptyList()).validar(ahora).map { it.campo })
        assertEquals(
            listOf("renglones[0].cantidad"),
            cobro.copy(renglones = listOf(renglon(10, 0))).validar(ahora).map { it.campo },
        )
        assertEquals(listOf("creadoEn"), cobro.copy(creadoEn = ahora + 2.days).validar(ahora).map { it.campo })
        assertEquals(listOf("venceEn"), cobro.copy(venceEn = ahora).validar(ahora).map { it.campo })
    }

    @Test
    fun `el catalogo inicial es valido`() = assertTrue(CATALOGO_INICIAL.all {
        GuardarTipoImporte(it.nombre, it.categoria, it.valor).validar().isEmpty()
    })

    @Test
    fun `la contrasena no aparece en toString`() {
        assertTrue("secreta123" !in RegistrarVendedor("Tienda", "a@b.mx", "secreta123").toString())
        assertTrue("secreta123" !in IniciarSesion("a@b.mx", "secreta123").toString())
    }
}
