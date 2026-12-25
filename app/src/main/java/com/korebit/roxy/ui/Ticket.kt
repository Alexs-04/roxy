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
import com.korebit.roxy.shared.QrContent
import com.korebit.roxy.shared.Receipt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import android.graphics.Canvas as AndroidCanvas

internal val TicketInk = Color(0xFF13233D)

/** One pixel per module and no margin; whoever draws it scales it. */
internal fun qrMatrix(content: String): BitMatrix = QRCodeWriter().encode(
    content, BarcodeFormat.QR_CODE, 0, 0,
    mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
)

@Composable
internal fun QrCode(matrix: BitMatrix, modifier: Modifier) = Canvas(modifier) {
    // Modules span a whole number of pixels to keep their edges sharp.
    val side = (size.minDimension / matrix.width).toInt().coerceAtLeast(1).toFloat()
    val start = (size.minDimension - side * matrix.width) / 2
    matrix.forEachModule { x, y -> drawRect(TicketInk, Offset(start + x * side, start + y * side), Size(side, side)) }
}

private inline fun BitMatrix.forEachModule(block: (Int, Int) -> Unit) {
    for (y in 0 until height) for (x in 0 until width) if (get(x, y)) block(x, y)
}

/** The receipt image sent to the customer. */
internal fun drawTicket(context: Context, receipt: Receipt, businessName: String?): Bitmap {
    val width = 1080
    val margin = 80f
    val displayFont = checkNotNull(ResourcesCompat.getFont(context, R.font.sansita_800))
    val bodyFont = checkNotNull(ResourcesCompat.getFont(context, R.font.archivo_500))
    fun paint(font: Typeface, size: Float, align: Paint.Align = Paint.Align.LEFT) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = font
            textSize = size
            textAlign = align
            color = TicketInk.toArgb()
        }

    val qr = qrMatrix(QrContent.encode(receipt.id))
    val module = 560 / qr.width
    val qrSide = qr.width * module
    val rowHeight = 72
    val footer = listOfNotNull(
        receipt.expiresAt?.let { "Vence el ${it.date(context)}" },
        "Trae tus envases y este código para recuperar tu dinero.",
    )
    val height = 200 + 70 + qrSide + 150 + rowHeight * (receipt.lines.size + 1) + 70 + 56 * footer.size + 60
    val image = createBitmap(width, height)
    val canvas = AndroidCanvas(image)
    canvas.drawColor(android.graphics.Color.WHITE)

    val yellow = Paint().apply { color = 0xFFFFC919.toInt() }
    canvas.drawRect(0f, 0f, width.toFloat(), 200f, yellow)
    val title = paint(displayFont, 68f, Paint.Align.CENTER)
    val headerText = businessName ?: "Comprobante de importe"
    val header = TextUtils.ellipsize(headerText, title, width - 2 * margin, TextUtils.TruncateAt.END)
    canvas.drawText(header.toString(), width / 2f, 124f, title)

    var y = 270f
    val x0 = (width - qrSide) / 2f
    val ink = Paint().apply { color = TicketInk.toArgb() }
    qr.forEachModule { x, row ->
        canvas.drawRect(x0 + x * module, y + row * module, x0 + (x + 1) * module, y + (row + 1) * module, ink)
    }
    y += qrSide + 100f
    canvas.drawText(receipt.code.value, width / 2f, y, paint(displayFont, 88f, Paint.Align.CENTER))
    y += 50f

    val text = paint(bodyFont, 42f)
    val amount = paint(bodyFont, 42f, Paint.Align.RIGHT)
    receipt.lines.forEach {
        y += rowHeight
        val name = TextUtils.ellipsize("${it.quantity} × ${it.name}", text, 660f, TextUtils.TruncateAt.END)
        canvas.drawText(name.toString(), margin, y, text)
        canvas.drawText(it.subtotal.short(), width - margin, y, amount)
    }
    y += rowHeight + 10f
    canvas.drawText("Total", margin, y, paint(displayFont, 52f))
    canvas.drawText(receipt.total.format(), width - margin, y, paint(displayFont, 52f, Paint.Align.RIGHT))
    y += 34f
    footer.forEach {
        y += 56f
        canvas.drawText(it, width / 2f, y, paint(bodyFont, 34f, Paint.Align.CENTER))
    }
    return image
}

internal fun ticketText(context: Context, receipt: Receipt, businessName: String?) = buildString {
    appendLine("Comprobante ${receipt.code}" + businessName?.let { " de $it" }.orEmpty())
    receipt.lines.forEach { appendLine("${it.quantity} × ${it.name}: ${it.subtotal.short()}") }
    appendLine("Total: ${receipt.total.format()}")
    receipt.expiresAt?.let { appendLine("Vence el ${it.date(context)}") }
    append("Trae tus envases y este código para recuperar tu dinero.")
}

/** Opens Android's share sheet: WhatsApp, SMS or whatever the seller has. */
suspend fun share(context: Context, receipt: Receipt, businessName: String?) {
    val file = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "shared").apply { mkdirs() }
        File(folder, "${receipt.code}.png").also { target ->
            target.outputStream().use {
                drawTicket(context, receipt, businessName).compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val sendIntent = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, ticketText(context, receipt, businessName))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    sendIntent.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(sendIntent, "Enviar comprobante"))
}
