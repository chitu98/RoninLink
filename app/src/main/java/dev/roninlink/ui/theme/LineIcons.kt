package dev.roninlink.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Thin line icons on a 24-unit grid (0.23.0, the reference design's clean icons). Drawn white; Icon(tint = …) recolours.
 * Our own simple shapes, no icon library.
 */
object LineIcons {
    private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r},${cy}a$r,$r 0 1,0 ${2 * r},0a$r,$r 0 1,0 ${-2 * r},0"
    private fun rrect(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r},${y}h${w - 2 * r}a$r,$r 0 0,1 $r,$r" + "v${h - 2 * r}a$r,$r 0 0,1 ${-r},$r" + "h${-(w - 2 * r)}a$r,$r 0 0,1 ${-r},${-r}" + "v${-(h - 2 * r)}a$r,$r 0 0,1 $r,${-r}z"

    private fun icon(name: String, vararg paths: String): ImageVector {
        val b = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        paths.forEach { d ->
            b.addPath(pathData = addPathNodes(d), fill = null, stroke = SolidColor(Color.White), strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
        return b.build()
    }

    val Home = icon("home", "M3 11l9-7 9 7", "M5 10v10h14V10", "M10 20v-5h4v5")
    val Work = icon("work", rrect(3f, 7f, 18f, 13f, 2f), "M9 7V5h6v2M3 13h18")
    val Rides = icon("rides", "M4 18a8 8 0 1 1 16 0", "M12 18l4-6")
    val Fuel = icon("fuel", "M5 21V5a2 2 0 0 1 2-2h6a2 2 0 0 1 2 2v16M3 21h14M15 9h2l2 2v6a1.5 1.5 0 0 1-3 0v-3h-1M8 7h4")
    val Trips = icon("trips", "M4 20c5 0 3-16 8-16s3 16 8 16", circle(4f, 20f, 1.2f), circle(20f, 20f, 1.2f))
    val Chain = icon("chain", rrect(2f, 9f, 8f, 6f, 3f), rrect(8f, 9f, 8f, 6f, 3f), rrect(14f, 9f, 8f, 6f, 3f))
    val Place = icon("place", "M12 21s-7-6.5-7-12a7 7 0 0 1 14 0c0 5.5-7 12-7 12z", circle(12f, 9f, 2.5f))
    val Signal = icon("signal", "M5 12a10 10 0 0 1 14 0M8 15a6 6 0 0 1 8 0", circle(12f, 18f, 1f))
    val NoSignal = icon("nosignal", "M5 12a10 10 0 0 1 14 0M8 15a6 6 0 0 1 8 0", "M4 4l16 16")
    val Parked = icon("parked", rrect(4f, 3f, 16f, 18f, 3f), "M9 17V7h4a3 3 0 0 1 0 6H9")
    val Bike = icon("bike", circle(6f, 16f, 3.5f), circle(18f, 16f, 3.5f), "M6 16l4-7h5l3 7M10 9l2 7")
    val Settings = icon("settings", circle(12f, 12f, 3f), "M12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9l2.1 2.1M17 17l2.1 2.1M4.9 19.1L7 17M17 7l2.1-2.1")
    val Tools = icon("tools", "M14.7 6.3a4 4 0 0 0-5.4 5.4L3 18l3 3 6.3-6.3a4 4 0 0 0 5.4-5.4l-2.5 2.5-2.4-.6-.6-2.4z")
    val Temp = icon("temp", "M10 14V5a2 2 0 1 1 4 0v9a4 4 0 1 1-4 0z", "M12 9v7")
    val Battery = icon("battery", rrect(3f, 7f, 16f, 10f, 2f), "M21 10v4M7 12h6")
    val Riding = icon("riding", "M4 18a8 8 0 1 1 16 0", "M12 18l3-7")
}
