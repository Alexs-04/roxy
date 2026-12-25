package com.korebit.roxy.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val Ink = Color(0xFF13233D)
private val CrateYellow = Color(0xFFFFC919)
private val JugBlue = Color(0xFF0A57C2)

/** `primaryContainer` is the crate yellow: only for each screen's main action. */
internal val LightScheme = lightColorScheme(
    primary = JugBlue,
    onPrimary = Color.White,
    primaryContainer = CrateYellow,
    onPrimaryContainer = Ink,
    secondaryContainer = Color(0xFFD3E3F8),
    onSecondaryContainer = Ink,
    background = Color(0xFFEAF1F7),
    onBackground = Ink,
    surface = Color(0xFFEAF1F7),
    onSurface = Ink,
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

internal val DarkScheme = darkColorScheme(
    primary = Color(0xFF8DBBFF),
    onPrimary = Ink,
    primaryContainer = Color(0xFFF7BF14),
    onPrimaryContainer = Ink,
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

/** Domain colors Material does not cover. */
@Immutable
data class RoxyColors(
    /** Background of each crate slot; light in both themes so the bottles stand out. */
    val slot: Color,
    val onSlot: Color,
    val onSlotVariant: Color,
    val refunded: Color,
)

internal val LightColors = RoxyColors(
    slot = Color(0xFFFFF4D0),
    onSlot = Ink,
    onSlotVariant = Color(0xFF5C5535),
    refunded = Color(0xFF14734A),
)

internal val DarkColors = RoxyColors(
    slot = Color(0xFFEBDDB0),
    onSlot = Ink,
    onSlotVariant = Color(0xFF544D2E),
    refunded = Color(0xFF6FDBA6),
)

val LocalRoxyColors = staticCompositionLocalOf { LightColors }
