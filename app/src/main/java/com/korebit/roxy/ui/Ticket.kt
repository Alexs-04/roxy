package com.korebit.roxy.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.korebit.roxy.R
import com.korebit.roxy.shared.Comprobante
import com.korebit.roxy.shared.ContenidoQr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import android.graphics.Canvas as Lienzo

internal val TintaTicket = Color(0xFF13233D)

/** Un punto por módulo, sin margen; quien lo dibuja lo escala. */
internal fun matrizQr(contenido: String): BitMatrix = QRCodeWriter().encode(
    contenido, BarcodeFormat.QR_CODE, 0, 0,
    mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
)

@Composable
internal fun CodigoQr(matriz: BitMatrix, modifier: Modifier) = Canvas(modifier) {
    // Módulos de un número entero de píxeles, para que los bordes queden nítidos.
    val lado = (size.minDimension / matriz.width).toInt().coerceAtLeast(1).toFloat()
    val inicio = (size.minDimension - lado * matriz.width) / 2
    matriz.porCadaPunto { x, y -> drawRect(TintaTicket, Offset(inicio + x * lado, inicio + y * lado), Size(lado, lado)) }
}

private inline fun BitMatrix.porCadaPunto(bloque: (Int, Int) -> Unit) {
    for (y in 0 until height) for (x in 0 until width) if (get(x, y)) bloque(x, y)
}

/** Imagen del comprobante que recibe el cliente. */
internal fun dibujarTicket(contexto: Context, comprobante: Comprobante, negocio: String?): Bitmap {
    val ancho = 1080
    val margen = 80f
    val sansita = checkNotNull(ResourcesCompat.getFont(contexto, R.font.sansita_800))
    val archivo = checkNotNull(ResourcesCompat.getFont(contexto, R.font.archivo_500))
    fun pincel(letra: Typeface, tamano: Float, alineado: Paint.Align = Paint.Align.LEFT) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = letra
            textSize = tamano
            textAlign = alineado
            color = TintaTicket.toArgb()
        }

    val qr = matrizQr(ContenidoQr.escribir(comprobante.id))
    val punto = 560 / qr.width
    val ladoQr = qr.width * punto
    val altoRenglon = 72
    val pie = listOfNotNull(
        comprobante.venceEn?.let { "Vence el ${it.fecha(contexto)}" },
        "Trae tus envases y este código para recuperar tu dinero.",
    )
    val alto = 200 + 70 + ladoQr + 150 + altoRenglon * (comprobante.renglones.size + 1) + 70 + 56 * pie.size + 60
    val imagen = createBitmap(ancho, alto)
    val lienzo = Lienzo(imagen)
    lienzo.drawColor(android.graphics.Color.WHITE)

    val amarillo = Paint().apply { color = 0xFFFFC919.toInt() }
    lienzo.drawRect(0f, 0f, ancho.toFloat(), 200f, amarillo)
    val titulo = pincel(sansita, 68f, Paint.Align.CENTER)
    val encabezado = TextUtils.ellipsize(negocio ?: "Comprobante de importe", titulo, ancho - 2 * margen, TextUtils.TruncateAt.END)
    lienzo.drawText(encabezado.toString(), ancho / 2f, 124f, titulo)

    var y = 270f
    val x0 = (ancho - ladoQr) / 2f
    val tinta = Paint().apply { color = TintaTicket.toArgb() }
    qr.porCadaPunto { x, fila ->
        lienzo.drawRect(x0 + x * punto, y + fila * punto, x0 + (x + 1) * punto, y + (fila + 1) * punto, tinta)
    }
    y += ladoQr + 100f
    lienzo.drawText(comprobante.codigo.valor, ancho / 2f, y, pincel(sansita, 88f, Paint.Align.CENTER))
    y += 50f

    val texto = pincel(archivo, 42f)
    val monto = pincel(archivo, 42f, Paint.Align.RIGHT)
    comprobante.renglones.forEach {
        y += altoRenglon
        val nombre = TextUtils.ellipsize("${it.cantidad} × ${it.nombre}", texto, 660f, TextUtils.TruncateAt.END)
        lienzo.drawText(nombre.toString(), margen, y, texto)
        lienzo.drawText(it.subtotal.corto(), ancho - margen, y, monto)
    }
    y += altoRenglon + 10f
    lienzo.drawText("Total", margen, y, pincel(sansita, 52f))
    lienzo.drawText(comprobante.total.formatear(), ancho - margen, y, pincel(sansita, 52f, Paint.Align.RIGHT))
    y += 34f
    pie.forEach {
        y += 56f
        lienzo.drawText(it, ancho / 2f, y, pincel(archivo, 34f, Paint.Align.CENTER))
    }
    return imagen
}

internal fun textoTicket(contexto: Context, comprobante: Comprobante, negocio: String?) = buildString {
    appendLine("Comprobante ${comprobante.codigo}" + negocio?.let { " de $it" }.orEmpty())
    comprobante.renglones.forEach { appendLine("${it.cantidad} × ${it.nombre}: ${it.subtotal.corto()}") }
    appendLine("Total: ${comprobante.total.formatear()}")
    comprobante.venceEn?.let { appendLine("Vence el ${it.fecha(contexto)}") }
    append("Trae tus envases y este código para recuperar tu dinero.")
}

/** Abre el menú de compartir de Android: WhatsApp, mensajes o lo que tenga el vendedor. */
suspend fun compartir(contexto: Context, comprobante: Comprobante, negocio: String?) {
    val archivo = withContext(Dispatchers.IO) {
        val carpeta = File(contexto.cacheDir, "compartir").apply { mkdirs() }
        File(carpeta, "${comprobante.codigo}.png").also { destino ->
            destino.outputStream().use {
                dibujarTicket(contexto, comprobante, negocio).compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }
    val uri = FileProvider.getUriForFile(contexto, "${contexto.packageName}.archivos", archivo)
    val envio = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, textoTicket(contexto, comprobante, negocio))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    envio.clipData = ClipData.newRawUri(null, uri)
    contexto.startActivity(Intent.createChooser(envio, "Enviar comprobante"))
}
