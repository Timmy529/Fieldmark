package com.fieldmark.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF2E6A3E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB2F1BC),
    onPrimaryContainer = Color(0xFF00210B),
    secondary = Color(0xFF51634F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD4E8CF),
    onSecondaryContainer = Color(0xFF0F1F10),
    tertiary = Color(0xFF8A5100),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDCBE),
    onTertiaryContainer = Color(0xFF2C1600),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF7FAF2),
    onBackground = Color(0xFF181D18),
    surface = Color(0xFFF7FAF2),
    onSurface = Color(0xFF181D18),
    surfaceVariant = Color(0xFFDDE5D9),
    onSurfaceVariant = Color(0xFF414941),
    outline = Color(0xFF717970),
    outlineVariant = Color(0xFFC1C9BE),
    inverseSurface = Color(0xFF2D322C),
    inverseOnSurface = Color(0xFFEEF2E9),
    inversePrimary = Color(0xFF97D5A2),
    surfaceTint = Color(0xFF2E6A3E),
    surfaceBright = Color(0xFFF7FAF2),
    surfaceDim = Color(0xFFD7DBD3),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1F5EC),
    surfaceContainer = Color(0xFFEBEFE6),
    surfaceContainerHigh = Color(0xFFE6E9E1),
    surfaceContainerHighest = Color(0xFFE0E4DB),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF97D5A2),
    onPrimary = Color(0xFF003919),
    primaryContainer = Color(0xFF145128),
    onPrimaryContainer = Color(0xFFB2F1BC),
    secondary = Color(0xFFB8CCB4),
    onSecondary = Color(0xFF243424),
    secondaryContainer = Color(0xFF3A4B39),
    onSecondaryContainer = Color(0xFFD4E8CF),
    tertiary = Color(0xFFFFB871),
    onTertiary = Color(0xFF4A2800),
    tertiaryContainer = Color(0xFF693C00),
    onTertiaryContainer = Color(0xFFFFDCBE),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF101510),
    onBackground = Color(0xFFDFE4DA),
    surface = Color(0xFF101510),
    onSurface = Color(0xFFDFE4DA),
    surfaceVariant = Color(0xFF414941),
    onSurfaceVariant = Color(0xFFC1C9BE),
    outline = Color(0xFF8B9389),
    outlineVariant = Color(0xFF414941),
    inverseSurface = Color(0xFFDFE4DA),
    inverseOnSurface = Color(0xFF2D322C),
    inversePrimary = Color(0xFF2E6A3E),
    surfaceTint = Color(0xFF97D5A2),
    surfaceBright = Color(0xFF353A34),
    surfaceDim = Color(0xFF101510),
    surfaceContainerLowest = Color(0xFF0B0F0B),
    surfaceContainerLow = Color(0xFF181D18),
    surfaceContainer = Color(0xFF1C211C),
    surfaceContainerHigh = Color(0xFF262B26),
    surfaceContainerHighest = Color(0xFF313630),
)

/**
 * Single-hue sequential ramp (light to dark green) for the state map: more species, deeper
 * green. Index 0 is the lightest step. Tiles also print their count, so color is never the
 * only cue.
 */
@Immutable
data class MapColors(val empty: Color, val ramp: List<Color>, val inkOnLight: Color, val inkOnDark: Color)

private val LightMapColors = MapColors(
    empty = Color(0xFFE6E9E1),
    ramp = listOf(Color(0xFFCDEBD3), Color(0xFF9DD3AA), Color(0xFF66B37D), Color(0xFF3A8F55), Color(0xFF1F6B3A), Color(0xFF0F4A26)),
    inkOnLight = Color(0xFF0F1F10),
    inkOnDark = Color(0xFFFFFFFF),
)

private val DarkMapColors = MapColors(
    empty = Color(0xFF262B26),
    ramp = listOf(Color(0xFF2B5A39), Color(0xFF367047), Color(0xFF46895A), Color(0xFF61A574), Color(0xFF8CC59B), Color(0xFFBFE6C8)),
    inkOnLight = Color(0xFF0F1F10),
    inkOnDark = Color(0xFFFFFFFF),
)

val LocalMapColors = staticCompositionLocalOf { LightMapColors }

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = t.labelSmall.copy(fontSize = 11.sp),
    )
}

@Composable
fun FieldmarkTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalMapColors provides if (darkTheme) DarkMapColors else LightMapColors,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = AppTypography,
            content = content,
        )
    }
}
