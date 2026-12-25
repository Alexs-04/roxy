package com.korebit.roxy.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.korebit.roxy.R

/** Sansita is inspired by food packaging; used for titles, amounts and main actions. */
val Sansita = FontFamily(
    Font(R.font.sansita_700, FontWeight.Bold),
    Font(R.font.sansita_800, FontWeight.ExtraBold),
)

private val Archivo = FontFamily(
    Font(R.font.archivo_400, FontWeight.Normal),
    Font(R.font.archivo_500, FontWeight.Medium),
    Font(R.font.archivo_600, FontWeight.SemiBold),
)

private fun title(size: Int, line: Int, weight: FontWeight = FontWeight.Bold) =
    TextStyle(fontFamily = Sansita, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private fun text(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Archivo, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

val Typography = Typography(
    displaySmall = title(38, 42, FontWeight.ExtraBold),
    headlineLarge = title(32, 37, FontWeight.ExtraBold),
    headlineMedium = title(27, 32),
    headlineSmall = title(23, 28),
    titleLarge = title(22, 28),
    titleMedium = text(17, 23, FontWeight.SemiBold),
    titleSmall = text(15, 20, FontWeight.SemiBold),
    bodyLarge = text(17, 25),
    bodyMedium = text(15, 21),
    bodySmall = text(13, 18),
    labelLarge = text(16, 20, FontWeight.SemiBold),
    labelMedium = text(13, 17, FontWeight.Medium),
    labelSmall = text(12, 16, FontWeight.Medium),
)
