package com.netradio.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Palette derived from the launcher icon (charcoal + lime): a calm green-teal family
// with mint containers, so the top bar, nav bar, buttons and accents all share one hue.
private val LightColors = lightColorScheme(
    primary = Color(0xFF256D52),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC6EED7),
    onPrimaryContainer = Color(0xFF0A2B1D),
    secondary = Color(0xFF4F635A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD2E8DD),
    onSecondaryContainer = Color(0xFF0D1F19),
    tertiary = Color(0xFF5A6B22),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDCEFA3),
    onTertiaryContainer = Color(0xFF172000),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF5F8F6),
    onBackground = Color(0xFF191C1A),
    surface = Color(0xFFF5F8F6),
    onSurface = Color(0xFF191C1A),
    surfaceVariant = Color(0xFFDDE5E0),
    onSurfaceVariant = Color(0xFF404944),
    outline = Color(0xFF707B75),
    outlineVariant = Color(0xFFC0C9C4),
    inverseSurface = Color(0xFF2E312F),
    inverseOnSurface = Color(0xFFEFF1EE),
    inversePrimary = Color(0xFFA1D1B9),
    surfaceDim = Color(0xFFD5DBD8),
    surfaceBright = Color(0xFFF5F8F6),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F4F1),
    surfaceContainer = Color(0xFFEAEFEC),
    surfaceContainerHigh = Color(0xFFE4E9E6),
    surfaceContainerHighest = Color(0xFFDFE4E1)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF93D5B4),
    onPrimary = Color(0xFF003824),
    primaryContainer = Color(0xFF0C4E37),
    onPrimaryContainer = Color(0xFFC6EED7),
    secondary = Color(0xFFB1CCBD),
    onSecondary = Color(0xFF1C352A),
    secondaryContainer = Color(0xFF334B40),
    onSecondaryContainer = Color(0xFFCDE8D8),
    tertiary = Color(0xFFB4CE67),
    onTertiary = Color(0xFF243300),
    tertiaryContainer = Color(0xFF3B4A14),
    onTertiaryContainer = Color(0xFFD0EA82),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF111412),
    onBackground = Color(0xFFE1E3E0),
    surface = Color(0xFF111412),
    onSurface = Color(0xFFE1E3E0),
    surfaceVariant = Color(0xFF404944),
    onSurfaceVariant = Color(0xFFC0C9C4),
    outline = Color(0xFF8A948E),
    outlineVariant = Color(0xFF404944),
    inverseSurface = Color(0xFFE1E3E0),
    inverseOnSurface = Color(0xFF2E312F),
    inversePrimary = Color(0xFF256D52),
    surfaceDim = Color(0xFF111412),
    surfaceBright = Color(0xFF373A38),
    surfaceContainerLowest = Color(0xFF0C0F0D),
    surfaceContainerLow = Color(0xFF191C1A),
    surfaceContainer = Color(0xFF1D201E),
    surfaceContainerHigh = Color(0xFF272B28),
    surfaceContainerHighest = Color(0xFF323633)
)

@Composable
fun NetRadioTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    val colors = if (darkTheme) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, content = content)
}
