package com.korebit.roxy.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.korebit.roxy.R

/** Sansita viene de los empaques de comida; se usa en títulos, montos y la acción principal. */
val Sansita = FontFamily(
    Font(R.font.sansita_700, FontWeight.Bold),
    Font(R.font.sansita_800, FontWeight.ExtraBold),
)

private val Archivo = FontFamily(
    Font(R.font.archivo_400, FontWeight.Normal),
    Font(R.font.archivo_500, FontWeight.Medium),
    Font(R.font.archivo_600, FontWeight.SemiBold),
)

private fun titulo(tamano: Int, linea: Int, peso: FontWeight = FontWeight.Bold) =
    TextStyle(fontFamily = Sansita, fontWeight = peso, fontSize = tamano.sp, lineHeight = linea.sp)

private fun texto(tamano: Int, linea: Int, peso: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Archivo, fontWeight = peso, fontSize = tamano.sp, lineHeight = linea.sp)

val Typography = Typography(
    displaySmall = titulo(38, 42, FontWeight.ExtraBold),
    headlineLarge = titulo(32, 37, FontWeight.ExtraBold),
    headlineMedium = titulo(27, 32),
    headlineSmall = titulo(23, 28),
    titleLarge = titulo(22, 28),
    titleMedium = texto(17, 23, FontWeight.SemiBold),
    titleSmall = texto(15, 20, FontWeight.SemiBold),
    bodyLarge = texto(17, 25),
    bodyMedium = texto(15, 21),
    bodySmall = texto(13, 18),
    labelLarge = texto(16, 20, FontWeight.SemiBold),
    labelMedium = texto(13, 17, FontWeight.Medium),
    labelSmall = texto(12, 16, FontWeight.Medium),
)
