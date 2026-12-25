package com.korebit.roxy.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val Tinta = Color(0xFF13233D)
private val AmarilloReja = Color(0xFFFFC919)
private val AzulGarrafon = Color(0xFF0A57C2)

/** `primaryContainer` es el amarillo de la reja: solo para la acción principal de cada pantalla. */
internal val EsquemaClaro = lightColorScheme(
    primary = AzulGarrafon,
    onPrimary = Color.White,
    primaryContainer = AmarilloReja,
    onPrimaryContainer = Tinta,
    secondaryContainer = Color(0xFFD3E3F8),
    onSecondaryContainer = Tinta,
    background = Color(0xFFEAF1F7),
    onBackground = Tinta,
    surface = Color(0xFFEAF1F7),
    onSurface = Tinta,
    onSurfaceVariant = Color(0xFF4C5D78),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFDCE6F0),
    outline = Color(0xFF6E7F99),
    outlineVariant = Color(0xFFC9D6E3),
    error = Color(0xFFB3261E),
    onError = Color.White,
)

internal val EsquemaOscuro = darkColorScheme(
    primary = Color(0xFF8DBBFF),
    onPrimary = Tinta,
    primaryContainer = Color(0xFFF7BF14),
    onPrimaryContainer = Tinta,
    secondaryContainer = Color(0xFF2A4470),
    onSecondaryContainer = Color(0xFFE3ECF8),
    background = Color(0xFF10203A),
    onBackground = Color(0xFFE3ECF8),
    surface = Color(0xFF10203A),
    onSurface = Color(0xFFE3ECF8),
    onSurfaceVariant = Color(0xFFA9BAD3),
    surfaceContainerLowest = Color(0xFF1A2D4D),
    surfaceContainerLow = Color(0xFF1A2D4D),
    surfaceContainer = Color(0xFF1A2D4D),
    surfaceContainerHigh = Color(0xFF223759),
    surfaceContainerHighest = Color(0xFF2B4166),
    outline = Color(0xFF7F93B2),
    outlineVariant = Color(0xFF314868),
    error = Color(0xFFFFB4A9),
    onError = Color(0xFF5F1410),
)

/** Colores del dominio que Material no contempla. */
@Immutable
data class ColoresRoxy(
    /** Fondo de cada compartimento de la reja; claro en ambos temas para que resalten los envases. */
    val hueco: Color,
    val sobreHueco: Color,
    val sobreHuecoSuave: Color,
    val devuelto: Color,
)

internal val ColoresClaros = ColoresRoxy(
    hueco = Color(0xFFFFF4D0),
    sobreHueco = Tinta,
    sobreHuecoSuave = Color(0xFF5C5535),
    devuelto = Color(0xFF14734A),
)

internal val ColoresOscuros = ColoresRoxy(
    hueco = Color(0xFFEBDDB0),
    sobreHueco = Tinta,
    sobreHuecoSuave = Color(0xFF544D2E),
    devuelto = Color(0xFF6FDBA6),
)

val LocalColoresRoxy = staticCompositionLocalOf { ColoresClaros }
