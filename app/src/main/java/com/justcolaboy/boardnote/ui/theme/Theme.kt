package com.justcolaboy.boardnote.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = Color(0xFF075CCA), onPrimary = Color.White,
    primaryContainer = Color(0xFFE2F0FF), onPrimaryContainer = Color(0xFF03468F),
    secondary = Color(0xFF286578), secondaryContainer = Color(0xFFDDEEF4),
    onSecondaryContainer = Color(0xFF163E4D),
    tertiary = Color(0xFF85520D), tertiaryContainer = Color(0xFFFFECCA),
    onTertiaryContainer = Color(0xFF633B00),
    background = Color.White, onBackground = Color(0xFF222344),
    surface = Color.White, onSurface = Color(0xFF222344),
    surfaceVariant = Color(0xFFE9EDF5), onSurfaceVariant = Color(0xFF586476),
    surfaceContainer = Color(0xFFEDF0F8), surfaceContainerLow = Color(0xFFF5F6FC),
    surfaceContainerHigh = Color(0xFFE9EDF5),
    outline = Color(0xFF727F91), outlineVariant = Color(0xFFDDE4ED)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB7B8FF), onPrimary = Color(0xFF232374),
    primaryContainer = Color(0xFF323478), onPrimaryContainer = Color(0xFFE7E7FF),
    secondary = Color(0xFF95D5E6), secondaryContainer = Color(0xFF1C3E4B),
    onSecondaryContainer = Color(0xFFC8EDF7),
    tertiary = Color(0xFFFBC472), tertiaryContainer = Color(0xFF482E10),
    onTertiaryContainer = Color(0xFFFFDBA6),
    background = Color(0xFF141423), onBackground = Color(0xFFF1F4F8),
    surface = Color(0xFF202034), onSurface = Color(0xFFF1F4F8),
    surfaceVariant = Color(0xFF1B2430), onSurfaceVariant = Color(0xFFA1ACBA),
    surfaceContainer = Color(0xFF19222D), surfaceContainerLow = Color(0xFF111922),
    surfaceContainerHigh = Color(0xFF202B39),
    outline = Color(0xFF8796A9), outlineVariant = Color(0xFF303D4D)
)

private val BoardShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

enum class ThemeMode(val label: String) {
    System("跟随系统"), Light("浅色"), Dark("深色"), EyeComfort("护眼")
}

@Composable
fun BoardNoteTheme(darkTheme: Boolean = isSystemInDarkTheme(), eyeComfort: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = when {
            eyeComfort -> LightColors.copy(background = Color(0xFFF5EFDF), surface = Color(0xFFFAF4E5),
                surfaceContainerLow = Color(0xFFF5EEDB), surfaceContainer = Color(0xFFF0E8D3))
            darkTheme -> DarkColors
            else -> LightColors
        },
        typography = BoardTypography,
        shapes = BoardShapes,
        content = content
    )
}
