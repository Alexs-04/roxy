package com.korebit.roxy.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.korebit.roxy.MainActivity
import com.korebit.roxy.RoxyApp
import com.korebit.roxy.shared.Centavos
import com.korebit.roxy.shared.CodigoComprobante
import com.korebit.roxy.shared.ContenidoQr
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Recorre la app como lo haría el vendedor. Deja capturas en app/build/capturas. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es-rMX-w393dp-h852dp-420dpi")
class PantallasTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    /** Robolectric no ejecuta el inicializador del manifiesto. */
    @Before
    fun prepararWorkManager() = WorkManagerTestInitHelper.initializeTestWorkManager(compose.activity)

    private val repositorio get() = (compose.activity.application as RoxyApp).contenedor.repositorio

    private fun esperar(que: SemanticsMatcher) =
        compose.waitUntil(10_000) { compose.onAllNodes(que).fetchSemanticsNodes().isNotEmpty() }

    private fun tocar(texto: String) {
        val boton = hasText(texto) and hasClickAction()
        esperar(boton)
        compose.onAllNodes(boton).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun tocarIcono(descripcion: String) {
        esperar(hasContentDescription(descripcion))
        compose.onNode(hasContentDescription(descripcion)).performClick()
        compose.waitForIdle()
    }

    private fun capturar(nombre: String) {
        compose.waitForIdle()
        guardar(nombre, compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap())
    }

    private fun guardar(nombre: String, imagen: Bitmap) {
        val archivo = File("build/capturas/$nombre.png").apply { parentFile?.mkdirs() }
        archivo.outputStream().use { imagen.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun recorrido(sufijo: String) {
        esperar(hasText("No tienes importes por devolver"))
        capturar("1-inicio-vacio-$sufijo")

        tocar("Cobrar importe")
        esperar(hasText("Envase Coca-Cola 2 L"))
        compose.onNode(hasText("Cobrar")).assertIsNotEnabled()
        repeat(3) { tocar("Envase Coca-Cola 2 L") }
        tocar("Garrafón Epura 20 L")
        esperar(hasText("\$150"))
        capturar("2-cobrar-$sufijo")
        tocar("Cobrar")

        esperar(hasText("Recibir envases"))
        capturar("3-comprobante-$sufijo")
        val cobro = runBlocking { repositorio.comprobantes(true, "").first().single().comprobante }
        assertEquals(Centavos.dePesos(150), cobro.total)

        tocarIcono("Atrás")
        esperar(hasText("Tienes \$150 por devolver"))
        tocar("Recibir envases")
        compose.onNode(hasSetTextAction()).performTextInput(cobro.codigo.valor.removePrefix("RX-").lowercase())
        capturar("4-recibir-$sufijo")
        tocar("Buscar")

        esperar(hasText("Devolver \$150"))
        tocarIcono("Quitar Envase Coca-Cola 2 L")
        esperar(hasText("Devolver \$140"))
        capturar("5-devolver-$sufijo")
        tocar("Devolver \$140")
        esperar(hasText("Entrega \$140 al cliente"))
        esperar(hasText("Le falta regresar 1 envase con el mismo código."))
        capturar("6-entregado-$sufijo")
        tocar("Listo")

        esperar(hasText("Tienes \$10 por devolver"))
        esperar(hasText("Falta 1 de 4"))
        capturar("7-inicio-$sufijo")

        tocar("Importes")
        esperar(hasText("Tus importes"))
        capturar("8-catalogo-$sufijo")
        tocar("Nuevo importe")
        tocar("Otro")
        tocar("Guardar")
        esperar(hasText("Escribe el monto en pesos, por ejemplo 10 o 12.50"))
        campo("Producto").performTextInput("Reja de madera")
        campo("Importe").performScrollTo().performTextReplacement("45.5")
        capturar("9-editar-$sufijo")
        tocar("Guardar")
        esperar(hasText("\$45.50"))

        tocar("Ajustes")
        esperar(hasText("Apariencia"))
        capturar("10-ajustes-$sufijo")
        tocar("Crear cuenta")
        tocar("Crear cuenta")
        esperar(hasText("No parece un correo válido") or hasText("Es obligatorio, máximo 254 caracteres"))
        capturar("11-cuenta-$sufijo")
    }

    private fun campo(etiqueta: String) = compose.onNode(
        hasSetTextAction() and SemanticsMatcher("etiqueta $etiqueta") { nodo ->
            nodo.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == etiqueta }
        },
    )

    private fun <T> androidx.compose.ui.semantics.SemanticsConfiguration.getOrNull(
        clave: androidx.compose.ui.semantics.SemanticsPropertyKey<T>,
    ): T? = getOrElseNullable(clave) { null }

    @Test
    fun `recorrido en modo claro`() = recorrido("claro")

    @Test
    @Config(qualifiers = "+night")
    fun `recorrido en modo oscuro`() = recorrido("oscuro")

    @Test
    @Config(fontScale = 1.6f)
    fun `con letra grande todo sigue visible`() {
        tocar("Cobrar importe")
        tocar("Envase Coca-Cola 2 L")
        capturar("letra-grande-cobrar")
        tocar("Cobrar")
        esperar(hasText("Recibir envases"))
        capturar("letra-grande-comprobante")
    }

    @Test
    fun `la imagen que recibe el cliente tiene un QR legible`() {
        val comprobante = runBlocking {
            repositorio.sembrarCatalogo()
            val tipos = repositorio.catalogo.first()
            repositorio.comprobante(repositorio.cobrar(tipos.associateWith { 2 }, Vigencia.MES.duracion)).first()!!
        }.comprobante
        val imagen = dibujarTicket(compose.activity, comprobante, "Abarrotes Lupita")
        guardar("ticket", imagen)

        val puntos = IntArray(imagen.width * imagen.height)
        imagen.getPixels(puntos, 0, imagen.width, 0, 0, imagen.width, imagen.height)
        val leido = QRCodeReader().decode(
            BinaryBitmap(HybridBinarizer(RGBLuminanceSource(imagen.width, imagen.height, puntos))),
        )
        assertEquals(comprobante.id, ContenidoQr.leer(leido.text))
        assertEquals(comprobante.codigo, CodigoComprobante.leer(comprobante.codigo.valor))
    }

    @Test
    fun `lee el precio como lo teclee el vendedor`() {
        assertEquals(Centavos(1_000), leerPesos("10"))
        assertEquals(Centavos(1_050), leerPesos(" \$10.5 "))
        assertEquals(Centavos(125_000), leerPesos("1,250.00"))
        for (texto in listOf("", "diez", "10.555", "1e99")) assertNull(leerPesos(texto), texto)
    }
}
