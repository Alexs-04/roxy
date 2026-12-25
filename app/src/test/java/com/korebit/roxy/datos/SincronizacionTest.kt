package com.korebit.roxy.datos

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.korebit.roxy.server.BaseDeDatos
import com.korebit.roxy.server.Contrasenas
import com.korebit.roxy.server.roxy
import com.korebit.roxy.shared.Categoria
import com.korebit.roxy.shared.Centavos
import com.korebit.roxy.shared.GuardarTipoImporte
import com.korebit.roxy.shared.IniciarSesion
import com.korebit.roxy.shared.PiezasDevueltas
import com.korebit.roxy.shared.RegistrarVendedor
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.uuid.Uuid

/** Varios teléfonos contra el servidor de verdad, con su PostgreSQL. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class SincronizacionTest {
    @get:Rule
    val temporal = TemporaryFolder()

    private val correo = "${Uuid.random()}@tienda.mx"
    private val registro = RegistrarVendedor("Abarrotes Lupita", correo, "secreta123")
    private val entrada = IniciarSesion(correo, "secreta123")

    private inner class Telefono(reloj: Clock = Clock.System) {
        private val carpeta: File = temporal.newFolder()
        private val contexto = ApplicationProvider.getApplicationContext<Application>()
        private val base = Room.inMemoryDatabaseBuilder(contexto, BaseLocal::class.java).build()
        val preferencias = Preferencias(PreferenceDataStoreFactory.create { File(carpeta, "p.preferences_pb") })
        val fotos = Fotos(contexto, File(carpeta, "fotos"))
        val datos = Repositorio(base, fotos, reloj, alCambiar = {})
        val sync = Sincronizador(base, ApiRoxy(servidor), preferencias, fotos, alEntrar = {})
        val sinRed = Sincronizador(base, ApiRoxy("http://127.0.0.1:1"), preferencias, fotos, alEntrar = {})

        init {
            runBlocking { datos.sembrarCatalogo() }
        }

        suspend fun sincronizar() = assertEquals(EstadoSync.AlDia, sync.sincronizar())
        suspend fun catalogo() = datos.catalogo.first()
        suspend fun cobro(id: String) = assertNotNull(datos.comprobante(id).first())
        suspend fun cobrar(piezas: Int) = datos.cobrar(mapOf(catalogo().first() to piezas), vigencia = null)
        suspend fun devolver(id: String, piezas: Int) =
            datos.devolver(id, listOf(PiezasDevueltas(0, piezas)), aceptarVencido = false)
    }

    @Test
    fun `lo hecho sin cuenta se sube al crearla y aparece en otro telefono`() = runBlocking {
        val uno = Telefono()
        val cobro = uno.cobrar(3)
        assertEquals(ResultadoDevolucion.Hecha, uno.devolver(cobro, 1))
        uno.datos.guardarTipo(null, GuardarTipoImporte("Caja", Categoria.OTRO, Centavos(4_550)), foto = JPEG)
        uno.sync.registrar(registro)
        uno.sincronizar()
        assertEquals(0, uno.sync.cambiosPorSubir.first())

        val dos = Telefono()
        dos.sync.iniciarSesion(entrada)
        dos.sincronizar()
        assertEquals(uno.cobro(cobro).comprobante, dos.cobro(cobro).comprobante)
        assertEquals(uno.datos.resumen.first(), dos.datos.resumen.first())
        // Los tres precargados no se duplican al juntar los dos teléfonos.
        assertEquals(uno.catalogo().map { it.id to it.nombre }, dos.catalogo().map { it.id to it.nombre })
        assertEquals(4, dos.catalogo().size)
        val caja = dos.catalogo().single { it.nombre == "Caja" }
        assertContentEquals(JPEG, dos.fotos.archivo(assertNotNull(caja.fotoArchivo)).readBytes())
    }

    @Test
    fun `dos telefonos sin conexion no pueden devolver los mismos envases`() = runBlocking {
        val uno = Telefono().apply { sync.registrar(registro) }
        val cobro = uno.cobrar(3)
        uno.sincronizar()
        val dos = Telefono().apply { sync.iniciarSesion(entrada) }
        dos.sincronizar()

        uno.devolver(cobro, 2)
        dos.devolver(cobro, 2)
        uno.sincronizar()
        dos.sincronizar()
        uno.sincronizar()

        assertEquals(listOf(1), uno.cobro(cobro).comprobante.pendientes)
        assertEquals(uno.cobro(cobro).comprobante, dos.cobro(cobro).comprobante)
        assertTrue(uno.cobro(cobro).rechazadas.isEmpty())
        assertEquals(1, dos.cobro(cobro).rechazadas.size)
        assertEquals(0, dos.sync.cambiosPorSubir.first())
    }

    @Test
    fun `una edicion local pendiente no se pierde al bajar cambios`() = runBlocking {
        val uno = Telefono().apply { sync.registrar(registro) }
        uno.sincronizar()
        val dos = Telefono().apply { sync.iniciarSesion(entrada) }
        dos.sincronizar()
        val tipo = uno.catalogo().first()
        suspend fun Telefono.precio(pesos: Int) =
            datos.guardarTipo(tipo.id, GuardarTipoImporte(tipo.nombre, tipo.categoria, Centavos.dePesos(pesos)), null)

        uno.precio(20)
        uno.sincronizar()
        dos.precio(25)
        dos.sincronizar()
        uno.sincronizar()
        assertEquals(listOf(2_500L, 2_500L), listOf(uno, dos).map { it.catalogo().first().valorCentavos })
    }

    @Test
    fun `sin conexion se sigue trabajando y no se pierde nada`() = runBlocking {
        val aislado = Telefono().apply { sync.registrar(registro) }
        val cobro = aislado.cobrar(2)
        assertEquals(EstadoSync.SinConexion, aislado.sinRed.sincronizar())
        assertEquals(ResultadoDevolucion.Hecha, aislado.devolver(cobro, 2))
        assertEquals(ResultadoDevolucion.YaDevuelto, aislado.devolver(cobro, 1))
        assertEquals(2, aislado.sync.cambiosPorSubir.first())
        aislado.sincronizar()
        assertEquals(0, aislado.sync.cambiosPorSubir.first())
    }

    @Test
    fun `un comprobante vencido solo se devuelve si el vendedor lo acepta`() = runBlocking {
        var ahora = Clock.System.now() - 40.days
        val uno = Telefono(reloj = object : Clock { override fun now() = ahora }).apply { sync.registrar(registro) }
        val cobro = uno.datos.cobrar(mapOf(uno.catalogo().first() to 1), vigencia = 30.days)
        ahora = Clock.System.now()
        assertEquals(ResultadoDevolucion.Vencido, uno.devolver(cobro, 1))
        val piezas = listOf(PiezasDevueltas(0, 1))
        assertEquals(ResultadoDevolucion.Hecha, uno.datos.devolver(cobro, piezas, aceptarVencido = true))
        uno.sincronizar()
        assertEquals(listOf(0), uno.cobro(cobro).comprobante.pendientes)
    }

    @Test
    fun `una sesion invalida pide volver a entrar sin borrar los cobros`() = runBlocking {
        val uno = Telefono().apply { sync.registrar(registro) }
        val cobro = uno.cobrar(1)
        uno.preferencias.cambiarToken("caducado")
        assertTrue(uno.sync.sincronizar() is EstadoSync.Error)
        assertEquals(true, uno.sync.cuenta.first()?.sesionVencida)

        val otra = registro.copy(correo = "otra-$correo")
        assertFailsWith<OtraCuentaException> { uno.sync.registrar(otra) }
        uno.sync.iniciarSesion(entrada)
        uno.sincronizar()
        assertEquals(false, uno.cobro(cobro).porSubir)
    }

    @Test
    fun `cerrar sesion limpia el telefono pero no la cuenta`() = runBlocking {
        val uno = Telefono().apply { sync.registrar(registro) }
        val cobro = uno.cobrar(1)
        uno.sincronizar()
        uno.sync.cerrarSesion()
        assertEquals(null, uno.datos.comprobante(cobro).first())
        assertEquals(null, uno.sync.cuenta.first())
        uno.sync.iniciarSesion(entrada)
        uno.sincronizar()
        assertEquals(1, uno.cobro(cobro).comprobante.pendientes.single())
    }

    private companion object {
        val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3)

        // Robolectric expone cada recurso dos veces y el buscador de la librería lo toma como error.
        val postgres: EmbeddedPostgres by lazy {
            EmbeddedPostgres.builder().setPgBinaryResolver { sistema, arquitectura ->
                SincronizacionTest::class.java.getResourceAsStream("/postgres-$sistema-$arquitectura.txz".lowercase())
            }.start()
        }
        val motor by lazy {
            embeddedServer(Netty, port = 0, host = "127.0.0.1") {
                roxy(BaseDeDatos.conectar(postgres.postgresDatabase), Contrasenas(1_000), intentosPorMinuto = 1_000)
            }.start()
        }
        val servidor: String by lazy {
            "http://127.0.0.1:${runBlocking { motor.engine.resolvedConnectors().first().port }}"
        }

        @JvmStatic
        @AfterClass
        fun apagar() {
            motor.stop(0, 0)
            postgres.close()
        }
    }
}
