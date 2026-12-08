package dev.roninlink.ui.theme

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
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
    /** 0.24.0 (rider 8 Dec: "darker or black"): black and near-black first, then the greys; 3 is the mockup's #202125. */
    val backgrounds = listOf(
        "Black" to Color(0xFF000000), "Night" to Color(0xFF0B0B0D), "Dark" to Color(0xFF141518), "Grey" to Color(0xFF202125),
        "Light grey" to Color(0xFF2D2E33),
    )
    /** Text stays light on every background, so a custom background is kept at or below this brightness (HSV value). */
    const val BG_MAX_VALUE = 0.30f

    val accent = MutableStateFlow(accents[0].second)
    val background = MutableStateFlow(backgrounds[3].second)

    private fun p(c: Context) = c.getSharedPreferences("look", Context.MODE_PRIVATE)
    private val oldBackgrounds = listOf(0xFF141518, 0xFF1A1B1E, 0xFF202125, 0xFF26272B, 0xFF2D2E33)

    fun load(c: Context) = runCatching {
        val p = p(c)
        // 0.24.0: colours are stored as ARGB; older versions kept an index into the preset lists
        accent.value = if (p.contains("accentArgb")) Color(p.getInt("accentArgb", 0) or 0xFF000000.toInt())
            else accents.getOrElse(p.getInt("accent", 0)) { accents[0] }.second
        background.value = if (p.contains("backgroundArgb")) clampBackground(Color(p.getInt("backgroundArgb", 0) or 0xFF000000.toInt()))
            else Color(oldBackgrounds.getOrElse(p.getInt("background", 2)) { oldBackgrounds[2] })
    }

    fun setAccent(c: Context, color: Color) { accent.value = color.copy(alpha = 1f); p(c).edit().putInt("accentArgb", accent.value.toArgb()).apply() }
    fun setBackground(c: Context, color: Color) { background.value = clampBackground(color); p(c).edit().putInt("backgroundArgb", background.value.toArgb()).apply() }

    fun accentName(color: Color): String = accents.firstOrNull { it.second.toArgb() == color.toArgb() }?.first ?: hex(color)
    fun backgroundName(color: Color): String = backgrounds.firstOrNull { it.second.toArgb() == color.toArgb() }?.first ?: hex(color)
    fun hex(color: Color) = "#%06X".format(color.toArgb() and 0xFFFFFF)

    fun clampBackground(color: Color): Color {
        val hsv = FloatArray(3); android.graphics.Color.colorToHSV(color.toArgb(), hsv)
        if (hsv[2] <= BG_MAX_VALUE) return color.copy(alpha = 1f)
        hsv[2] = BG_MAX_VALUE
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    private fun Color.lift(n: Int): Color {
        fun ch(v: Float) = ((v * 255 + n).coerceIn(0f, 255f)) / 255f
        return Color(ch(red), ch(green), ch(blue), alpha)
    }

    fun scheme(a: Color, bg: Color): ColorScheme {
        val text = Color(0xFFF2F2F3)
        // text on the accent (buttons, switches, badges): dark on light accents, white on dark ones
        val onA = if (a.luminance() > 0.35f) Color(0xFF1B1400) else Color.White
        return darkColorScheme(
            primary = a, onPrimary = onA,
            primaryContainer = bg.lift(24), onPrimaryContainer = text,
            secondary = a, onSecondary = onA,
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
