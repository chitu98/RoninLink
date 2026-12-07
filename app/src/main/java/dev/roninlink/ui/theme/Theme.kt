package dev.roninlink.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** 0.23.0: always the grey look; accent and background level come from [Look] (Settings → Look). */
@Composable
@Suppress("UNUSED_PARAMETER")
fun RoninTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    val a by Look.accent.collectAsState()
    val b by Look.background.collectAsState()
    CompositionLocalProvider(LocalExtendedColors provides DarkExtended) {
        MaterialTheme(colorScheme = Look.scheme(a, b), typography = AppTypography, shapes = AppShapes, content = content)
    }
}

object RoninTheme {
    val ext: ExtendedColors
        @Composable @ReadOnlyComposable get() = LocalExtendedColors.current
}

/** Secondary text colour (replaces Color.Gray). */
val muted: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant

/** Accent (replaces the old private Amber). */
val accent: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary

/** Card look: one step lighter than the background, no border (0.23.0, reference design). */
@Composable
fun cardColors() = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)

@Composable
fun cardBorder(): BorderStroke? = null
