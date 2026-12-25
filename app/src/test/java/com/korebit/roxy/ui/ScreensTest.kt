package com.korebit.roxy.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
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
import com.korebit.roxy.shared.Cents
import com.korebit.roxy.shared.QrContent
import com.korebit.roxy.shared.ReceiptCode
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

/** Walks through the app as the seller would. Leaves screenshots in app/build/screenshots. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es-rMX-w393dp-h852dp-420dpi")
class ScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    /** Robolectric does not run the initializer declared in the manifest. */
    @Before
    fun setUpWorkManager() = WorkManagerTestInitHelper.initializeTestWorkManager(compose.activity)

    private val repository get() = (compose.activity.application as RoxyApp).container.repository

    private fun waitFor(what: SemanticsMatcher) =
        compose.waitUntil(10_000) { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(text: String) {
        val button = hasText(text) and hasClickAction()
        waitFor(button)
        compose.onAllNodes(button).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun tapIcon(description: String) {
        waitFor(hasContentDescription(description))
        compose.onNode(hasContentDescription(description)).performClick()
        compose.waitForIdle()
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        save(name, compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap())
    }

    private fun save(name: String, image: Bitmap) {
        val file = File("build/screenshots/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun walkthrough(suffix: String) {
        waitFor(hasText("No tienes importes por devolver"))
        capture("1-home-empty-$suffix")

        tap("Cobrar importe")
        waitFor(hasText("Envase Coca-Cola 2 L"))
        compose.onNode(hasText("Cobrar")).assertIsNotEnabled()
        repeat(3) { tap("Envase Coca-Cola 2 L") }
        tap("Garrafón Epura 20 L")
        waitFor(hasText("\$150"))
        capture("2-charge-$suffix")
        tap("Cobrar")

        waitFor(hasText("Recibir envases"))
        capture("3-receipt-$suffix")
        val receipt = runBlocking { repository.receipts(true, "").first().single().receipt }
        assertEquals(Cents.ofPesos(150), receipt.total)

        tapIcon("Atrás")
        waitFor(hasText("Tienes \$150 por devolver"))
        tap("Recibir envases")
        compose.onNode(hasSetTextAction()).performTextInput(receipt.code.value.removePrefix("RX-").lowercase())
        capture("4-receive-$suffix")
        tap("Buscar")

        waitFor(hasText("Devolver \$150"))
        tapIcon("Quitar Envase Coca-Cola 2 L")
        waitFor(hasText("Devolver \$140"))
        capture("5-refund-$suffix")
        tap("Devolver \$140")
        waitFor(hasText("Entrega \$140 al cliente"))
        waitFor(hasText("Le falta regresar 1 envase con el mismo código."))
        capture("6-handed-over-$suffix")
        tap("Listo")

        waitFor(hasText("Tienes \$10 por devolver"))
        waitFor(hasText("Falta 1 de 4"))
        capture("7-home-$suffix")

        tap("Importes")
        waitFor(hasText("Tus importes"))
        capture("8-catalog-$suffix")
        tap("Nuevo importe")
        tap("Otro")
        tap("Guardar")
        waitFor(hasText("Escribe el monto en pesos, por ejemplo 10 o 12.50"))
        field("Producto").performTextInput("Reja de madera")
        field("Importe").performScrollTo().performTextReplacement("45.5")
        capture("9-edit-$suffix")
        tap("Guardar")
        waitFor(hasText("\$45.50"))

        tap("Ajustes")
        waitFor(hasText("Apariencia"))
        capture("10-settings-$suffix")
        tap("Crear cuenta")
        tap("Crear cuenta")
        waitFor(hasText("No parece un correo válido") or hasText("Es obligatorio, máximo 254 caracteres"))
        capture("11-account-$suffix")
    }

    private fun field(label: String) = compose.onNode(
        hasSetTextAction() and SemanticsMatcher("label $label") { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
        },
    )

    private fun <T> androidx.compose.ui.semantics.SemanticsConfiguration.getOrNull(
        key: androidx.compose.ui.semantics.SemanticsPropertyKey<T>,
    ): T? = getOrElseNullable(key) { null }

    @Test
    fun `walkthrough in light mode`() = walkthrough("light")

    @Test
    @Config(qualifiers = "+night")
    fun `walkthrough in dark mode`() = walkthrough("dark")

    @Test
    @Config(fontScale = 1.6f)
    fun `everything stays visible with large text`() {
        tap("Cobrar importe")
        tap("Envase Coca-Cola 2 L")
        capture("large-text-charge")
        tap("Cobrar")
        waitFor(hasText("Recibir envases"))
        capture("large-text-receipt")
    }

    @Test
    fun `the image sent to the customer has a readable QR`() {
        val receipt = runBlocking {
            repository.seedCatalog()
            val types = repository.catalog.first()
            repository.receipt(repository.charge(types.associateWith { 2 }, Validity.MONTH.duration)).first()!!
        }.receipt
        val image = drawTicket(compose.activity, receipt, "Abarrotes Lupita")
        save("ticket", image)

        val pixels = IntArray(image.width * image.height)
        image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
        val decoded = QRCodeReader().decode(
            BinaryBitmap(HybridBinarizer(RGBLuminanceSource(image.width, image.height, pixels))),
        )
        assertEquals(receipt.id, QrContent.parse(decoded.text))
        assertEquals(receipt.code, ReceiptCode.parse(receipt.code.value))
    }

    @Test
    fun `parses the price however the seller types it`() {
        assertEquals(Cents(1_000), parsePesos("10"))
        assertEquals(Cents(1_050), parsePesos(" \$10.5 "))
        assertEquals(Cents(125_000), parsePesos("1,250.00"))
        for (text in listOf("", "diez", "10.555", "1e99")) assertNull(parsePesos(text), text)
    }
}
