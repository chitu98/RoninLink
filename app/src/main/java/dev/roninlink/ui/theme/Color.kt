package dev.roninlink.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val Amber = Color(0xFFE8A33D)
val AmberDark = Color(0xFF9A6200) // amber readable on light backgrounds

val DarkColors = darkColorScheme(
    primary = Amber, onPrimary = Color(0xFF1F1400),
    primaryContainer = Color(0xFF3D2A0A), onPrimaryContainer = Color(0xFFFFDDB0),
    secondary = Amber, onSecondary = Color(0xFF1F1400),
    background = Color(0xFF0D0F12), onBackground = Color(0xFFE6E8EB),
    surface = Color(0xFF0D0F12), onSurface = Color(0xFFE6E8EB),
    surfaceContainerLowest = Color(0xFF0A0C0E), surfaceContainerLow = Color(0xFF12151A),
    surfaceContainer = Color(0xFF161A20), surfaceContainerHigh = Color(0xFF1C2128),
    surfaceContainerHighest = Color(0xFF232931),
    surfaceVariant = Color(0xFF232931), onSurfaceVariant = Color(0xFF9BA1AA),
    outline = Color(0xFF4A515B), outlineVariant = Color(0xFF2A3038),
    error = Color(0xFFE5534B), onError = Color.White,
)

val LightColors = lightColorScheme(
    primary = AmberDark, onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDB0), onPrimaryContainer = Color(0xFF2C1A00),
    secondary = AmberDark, onSecondary = Color.White,
    background = Color(0xFFF7F7F8), onBackground = Color(0xFF15181C),
    surface = Color(0xFFF7F7F8), onSurface = Color(0xFF15181C),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF9F9FA),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFF0F1F3),
    surfaceContainerHighest = Color(0xFFE8EAED),
    surfaceVariant = Color(0xFFE8EAED), onSurfaceVariant = Color(0xFF5C626B),
    outline = Color(0xFF8A9099), outlineVariant = Color(0xFFDDE0E4),
    error = Color(0xFFC62F28), onError = Color.White,
)

/** Status colours outside Material's scheme: ride grades, link state, warnings. */
@Immutable
data class ExtendedColors(val good: Color, val ok: Color, val bad: Color, val stopped: Color)

val DarkExtended = ExtendedColors(Color(0xFF3DBE6B), Color(0xFFE6A23C), Color(0xFFE5534B), Color(0xFF8A8F98))
val LightExtended = ExtendedColors(Color(0xFF248A4A), Color(0xFFB57514), Color(0xFFC62F28), Color(0xFF6B7079))

val LocalExtendedColors = staticCompositionLocalOf { DarkExtended }
