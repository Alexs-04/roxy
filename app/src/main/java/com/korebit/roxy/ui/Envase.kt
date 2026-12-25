package com.korebit.roxy.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.korebit.roxy.shared.Categoria
import java.io.File

/** La foto del producto si el vendedor puso una; si no, la ilustración de su categoría. */
@Composable
fun ImagenProducto(foto: Any?, categoria: Categoria, modifier: Modifier = Modifier) {
    if (foto is File || foto is ByteArray) {
        AsyncImage(
            model = foto,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Envase(categoria, modifier)
    }
}

/** Dibujado sobre un lienzo de 100 × 150 que se escala al tamaño disponible. */
@Composable
fun Envase(categoria: Categoria, modifier: Modifier = Modifier) = Canvas(modifier) {
    val escala = minOf(size.width / 100f, size.height / 150f)
    withTransform({
        translate((size.width - 100 * escala) / 2, (size.height - 150 * escala) / 2)
        scale(escala, escala, Offset.Zero)
    }) {
        when (categoria) {
            Categoria.REFRESCO -> refresco()
            Categoria.CERVEZA -> cerveza()
            Categoria.AGUA -> garrafon()
            Categoria.OTRO -> caja()
        }
    }
}

private val Brillo = Color.White.copy(alpha = 0.32f)

private fun DrawScope.bloque(color: Color, x: Float, y: Float, ancho: Float, alto: Float, radio: Float = 0f) =
    drawRoundRect(color, Offset(x, y), Size(ancho, alto), CornerRadius(radio))

private fun DrawScope.refresco() {
    val botella = Path().apply {
        moveTo(42f, 16f)
        lineTo(58f, 16f)
        cubicTo(58f, 34f, 73f, 36f, 73f, 56f)
        cubicTo(73f, 66f, 69f, 70f, 69f, 78f)
        cubicTo(69f, 88f, 73f, 92f, 73f, 102f)
        lineTo(73f, 138f)
        cubicTo(73f, 144f, 70f, 146f, 65f, 146f)
        lineTo(35f, 146f)
        cubicTo(30f, 146f, 27f, 144f, 27f, 138f)
        lineTo(27f, 102f)
        cubicTo(27f, 92f, 31f, 88f, 31f, 78f)
        cubicTo(31f, 70f, 27f, 66f, 27f, 56f)
        cubicTo(27f, 36f, 42f, 34f, 42f, 16f)
        close()
    }
    drawPath(botella, Color(0xFFB9CBD6))
    clipPath(botella) {
        bloque(Color(0xFF47190F), 20f, 34f, 60f, 120f)
        bloque(Color(0xFFD62839), 20f, 72f, 60f, 32f)
        bloque(Color.White, 20f, 84f, 60f, 5f)
        bloque(Brillo, 34f, 20f, 6f, 130f, 3f)
    }
    bloque(Color(0xFFD62839), 40f, 5f, 20f, 12f, 3f)
}

private fun DrawScope.cerveza() {
    val botella = Path().apply {
        moveTo(43f, 12f)
        lineTo(57f, 12f)
        lineTo(58f, 42f)
        cubicTo(60f, 58f, 75f, 60f, 75f, 78f)
        lineTo(75f, 139f)
        cubicTo(75f, 144f, 72f, 146f, 67f, 146f)
        lineTo(33f, 146f)
        cubicTo(28f, 146f, 25f, 144f, 25f, 139f)
        lineTo(25f, 78f)
        cubicTo(25f, 60f, 40f, 58f, 42f, 42f)
        close()
    }
    drawPath(botella, Color(0xFF8A4412))
    clipPath(botella) {
        bloque(Color(0xFFF6F1E4), 20f, 86f, 60f, 38f)
        bloque(Color(0xFF1D3F8F), 20f, 98f, 60f, 14f)
        bloque(Color(0xFFF6F1E4), 40f, 26f, 20f, 10f)
        bloque(Brillo, 32f, 60f, 6f, 90f, 3f)
    }
    bloque(Color(0xFFC9CED6), 40f, 4f, 20f, 9f, 2f)
}

private fun DrawScope.garrafon() {
    val cuerpo = Path().apply {
        moveTo(39f, 18f)
        lineTo(61f, 18f)
        lineTo(61f, 28f)
        cubicTo(63f, 38f, 90f, 38f, 90f, 56f)
        lineTo(90f, 136f)
        cubicTo(90f, 143f, 87f, 146f, 80f, 146f)
        lineTo(20f, 146f)
        cubicTo(13f, 146f, 10f, 143f, 10f, 136f)
        lineTo(10f, 56f)
        cubicTo(10f, 38f, 37f, 38f, 39f, 28f)
        close()
    }
    drawPath(cuerpo, Color(0xFF6DB3E8))
    clipPath(cuerpo) {
        bloque(Color(0xFF3F8FD2), 0f, 50f, 100f, 100f)
        for (y in listOf(66f, 82f, 118f, 132f)) bloque(Color(0xFF2B75B8), 0f, y, 100f, 4f)
        bloque(Color.White, 22f, 90f, 56f, 22f, 4f)
        bloque(Color(0xFF0A57C2), 30f, 98f, 40f, 6f, 3f)
        bloque(Brillo, 17f, 48f, 7f, 90f, 3.5f)
    }
    bloque(Color(0xFFF2F6FA), 36f, 8f, 28f, 12f, 3f)
}

private fun DrawScope.caja() {
    val azul = Color(0xFF2F6FB5)
    val sombra = Color(0xFF1D4B80)
    bloque(azul, 6f, 62f, 88f, 80f, 6f)
    bloque(sombra, 32f, 70f, 36f, 10f, 5f)
    for (fila in 0..1) for (columna in 0..3) bloque(sombra, 14f + columna * 19f, 90f + fila * 24f, 14f, 17f, 2f)
    bloque(Brillo, 6f, 62f, 88f, 4f, 2f)
}
