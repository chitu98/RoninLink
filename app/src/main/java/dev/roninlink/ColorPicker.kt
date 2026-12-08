package dev.roninlink

import dev.roninlink.ui.theme.SoftField
import dev.roninlink.ui.theme.PillButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roninlink.ui.theme.Corner
import dev.roninlink.ui.theme.muted

/** HSV colour of [c]: hue 0..360, saturation 0..1, brightness 0..1. */
internal fun hsvOf(c: Color): FloatArray = FloatArray(3).also { android.graphics.Color.colorToHSV(c.toArgb(), it) }
internal fun hsvColor(h: Float, s: Float, v: Float): Color = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))

/** "#1A2B3C" or "1A2B3C" -> colour, null if not a colour. */
internal fun parseHex(t: String): Color? = t.trim().removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }

/** One slider over a gradient track (hue rainbow, saturation, brightness). */
@Composable
private fun GradientSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, colors: List<Color>, onChange: (Float) -> Unit) {
    Column {
        Text(label, fontSize = 12.sp, color = muted)
        Box(Modifier.fillMaxWidth().height(36.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(12.dp).background(Brush.horizontalGradient(colors), CircleShape))
            Slider(value = value, onValueChange = onChange, valueRange = range,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent))
        }
    }
}

/**
 * Colour picker (0.24.0, rider 8 Dec: "colour picker for accent and background"): hue, saturation and brightness
 * sliders, a hex field and a preview. [maxValue] caps the brightness (backgrounds stay dark so the text stays readable).
 */
@Composable
fun ColorPickerDialog(title: String, start: Color, maxValue: Float = 1f, onPick: (Color) -> Unit, onDismiss: () -> Unit) {
    val hsv0 = remember { hsvOf(start) }
    var h by remember { mutableFloatStateOf(hsv0[0]) }
    var s by remember { mutableFloatStateOf(hsv0[1]) }
    var v by remember { mutableFloatStateOf(hsv0[2].coerceAtMost(maxValue)) }
    val color = hsvColor(h, s, v)
    var hex by remember { mutableStateOf(dev.roninlink.ui.theme.Look.hex(color)) }
    fun sync() { hex = dev.roninlink.ui.theme.Look.hex(hsvColor(h, s, v)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(52.dp).background(color, RoundedCornerShape(14.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp)))
                    SoftField(value = hex, singleLine = true, label = { Text("Hex") }, modifier = Modifier.weight(1f),
                        onValueChange = { t ->
                            hex = t
                            parseHex(t)?.let { c -> val x = hsvOf(c); h = x[0]; s = x[1]; v = x[2].coerceAtMost(maxValue) }
                        })
                }
                GradientSlider("Colour", h, 0f..360f, (0..6).map { hsvColor(it * 60f, 1f, 1f) }) { h = it; sync() }
                GradientSlider("Strength", s, 0f..1f, listOf(hsvColor(h, 0f, v.coerceAtLeast(0.2f)), hsvColor(h, 1f, v.coerceAtLeast(0.2f)))) { s = it; sync() }
                GradientSlider(if (maxValue < 1f) "Darker ↔ lighter" else "Brightness", v, 0f..maxValue,
                    listOf(Color.Black, hsvColor(h, s, maxValue))) { v = it; sync() }
                if (maxValue < 1f) Text("Backgrounds stay dark so text is always readable.", fontSize = 12.sp, color = muted)
            }
        },
        confirmButton = { PillButton(shape = Corner, onClick = { onPick(color) }) { Text("Use", fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A row of round swatches plus a "+" swatch that opens [ColorPickerDialog]. */
@Composable
fun SwatchRow(presets: List<Color>, selected: Color, onSelect: (Color) -> Unit, onCustom: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        val custom = presets.none { it.toArgb() == selected.toArgb() }
        presets.forEach { c ->
            val on = c.toArgb() == selected.toArgb()
            Box(Modifier.size(34.dp).then(if (on) Modifier.border(2.dp, Color.White, CircleShape) else Modifier).padding(3.dp)
                .background(c, CircleShape).border(1.dp, Color(0x33FFFFFF), CircleShape).clickable { onSelect(c) })
        }
        Box(Modifier.size(34.dp).then(if (custom) Modifier.border(2.dp, Color.White, CircleShape) else Modifier).padding(3.dp)
            .background(if (custom) selected else Color.Transparent, CircleShape)
            .border(1.dp, Color(0x66FFFFFF), CircleShape).clickable { onCustom() }, contentAlignment = Alignment.Center) {
            Text("+", fontSize = 18.sp, color = Color.White)
        }
    }
}
