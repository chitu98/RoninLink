package dev.roninlink.ui.theme

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The app's look (0.23.0, rider 7 Dec 2026: "grey background and clean icons", "option to choose the accent colour",
 * "make the grey lighter or darker"). One accent colour + one background level; every grey is derived from the
 * background so the contrast stays the same at any level.
 */
object Look {
    val accents = listOf(
        "Yellow" to Color(0xFFF2B33D), "Green" to Color(0xFF3DDC84), "Blue" to Color(0xFF4DA3FF),
        "Red" to Color(0xFFFF6B5E), "Purple" to Color(0xFFB388FF), "White" to Color(0xFFE8EAED),
    )
    /** Darker → lighter; 2 is the mockup's #202125. */
    val backgrounds = listOf(0xFF141518, 0xFF1A1B1E, 0xFF202125, 0xFF26272B, 0xFF2D2E33).map { Color(it) }

    val accent = MutableStateFlow(0)
    val background = MutableStateFlow(2)

    private fun p(c: Context) = c.getSharedPreferences("look", Context.MODE_PRIVATE)
    fun load(c: Context) {
        accent.value = p(c).getInt("accent", 0).coerceIn(accents.indices)
        background.value = p(c).getInt("background", 2).coerceIn(backgrounds.indices)
    }
    fun setAccent(c: Context, i: Int) { accent.value = i.coerceIn(accents.indices); p(c).edit().putInt("accent", accent.value).apply() }
    fun setBackground(c: Context, i: Int) { background.value = i.coerceIn(backgrounds.indices); p(c).edit().putInt("background", background.value).apply() }

    private fun Color.lift(n: Int): Color {
        fun ch(v: Float) = ((v * 255 + n).coerceIn(0f, 255f)) / 255f
        return Color(ch(red), ch(green), ch(blue), alpha)
    }

    fun scheme(accentIndex: Int, bgIndex: Int): ColorScheme {
        val a = accents.getOrElse(accentIndex) { accents[0] }.second
        val bg = backgrounds.getOrElse(bgIndex) { backgrounds[2] }
        val text = Color(0xFFF2F2F3)
        return darkColorScheme(
            primary = a, onPrimary = Color(0xFF1B1400),
            primaryContainer = bg.lift(24), onPrimaryContainer = text,
            secondary = a, onSecondary = Color(0xFF1B1400),
            background = bg, onBackground = text,
            surface = bg, onSurface = text,
            surfaceContainerLowest = bg.lift(-6), surfaceContainerLow = bg.lift(6),
            surfaceContainer = bg.lift(12), surfaceContainerHigh = bg.lift(18), surfaceContainerHighest = bg.lift(24),
            surfaceVariant = bg.lift(24), onSurfaceVariant = Color(0xFFA3A5AB),
            outline = bg.lift(48), outlineVariant = bg.lift(22),
            error = Color(0xFFE5534B), onError = Color.White,
        )
    }
}
