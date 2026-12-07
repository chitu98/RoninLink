package dev.roninlink

import dev.roninlink.ui.theme.ExtendedColors
import dev.roninlink.ui.theme.RoninTheme
import dev.roninlink.ui.theme.muted
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.roninlink.protocol.Slice


private fun Slice.Grade.color(e: ExtendedColors) = when (this) {
    Slice.Grade.GOOD -> e.good; Slice.Grade.OK -> e.ok; Slice.Grade.BAD -> e.bad; Slice.Grade.STOPPED -> e.stopped
}

/**
 * Red/amber/green strip of a ride in 15 s slices, with the speed drawn over it (rider 2 Dec 2026). Tap a slice to
 * see its speed, gear, rpm, sweet-spot share and the points it lost.
 */
@Composable
fun RideTimelineView(slices: List<Slice>, startMs: Long) {
    if (slices.size < 2) return
    var picked by remember(slices) { mutableStateOf<Int?>(null) }
    val ext = RoninTheme.ext
    val maxSpeed = (slices.maxOf { it.speed }).coerceAtLeast(20).toFloat()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Canvas(
            Modifier.fillMaxWidth().height(44.dp).pointerInput(slices) {
                detectTapGestures { o -> picked = (o.x / size.width * slices.size).toInt().coerceIn(0, slices.lastIndex) }
            },
        ) {
            val w = size.width / slices.size
            slices.forEachIndexed { i, s ->
                drawRect(s.grade.color(ext), Offset(i * w, 0f), Size(w + 0.5f, size.height))
            }
            val path = Path()
            slices.forEachIndexed { i, s ->
                val x = i * w + w / 2; val y = size.height * (1 - s.speed / maxSpeed) * 0.9f + size.height * 0.05f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, Color.White, style = Stroke(width = 2.dp.toPx()))
            picked?.let { drawRect(Color.Black, Offset(it * w, 0f), Size(w, size.height), style = Stroke(2.dp.toPx())) }
        }
        val counts = slices.groupingBy { it.grade }.eachCount()
        val moving = slices.count { it.grade != Slice.Grade.STOPPED }.coerceAtLeast(1)
        Text(
            "Smooth %d%% · off the sweet spot %d%% · rough %d%% (white line = speed)".format(
                (counts[Slice.Grade.GOOD] ?: 0) * 100 / moving, (counts[Slice.Grade.OK] ?: 0) * 100 / moving, (counts[Slice.Grade.BAD] ?: 0) * 100 / moving,
            ), fontSize = 11.sp, color = muted,
        )
        picked?.let { i ->
            val s = slices[i]
            val t = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(startMs + i * 15_000L))
            Text(
                "$t · %d km/h · gear %d · %,d rpm · sweet spot %d%%%s".format(
                    s.speed, s.gear, s.rpm, s.sweetPct, if (s.points >= 0.1) " · lost %.1f pts".format(s.points) else "",
                ), fontSize = 12.sp, color = s.grade.color(ext),
            )
        }
    }
}

/**
 * A column whose items are rearranged by dragging the small ≡ handle in each item's top-right corner. [onOrder] gets
 * the new order when the drag ends. 0.22.2 (rider 5 Dec 2026, Lab cards stuck on top of each other): before, a long
 * press anywhere on a card started the drag, so scrolling or holding a button could move a card, and a drag that was
 * cut off (scroll, tab swipe) left it floating. Now only the handle drags, and the drag always ends cleanly.
 */
@Composable
fun ReorderColumn(keys: List<String>, onOrder: (List<String>) -> Unit, item: @Composable (String) -> Unit) {
    var order by remember(keys) { mutableStateOf(keys) }
    val heights = remember { mutableStateMapOf<String, Int>() }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragY by remember { mutableStateOf(0f) }
    val gap = with(LocalDensity.current) { 12.dp.toPx() }
    fun end() { if (dragKey != null) { dragKey = null; dragY = 0f; onOrder(order) } }
    // 0.22.6: a slot whose card shows nothing (live ride when parked, Coach when off) takes no space and has no ≡
    val content = remember { mutableStateMapOf<String, Int>() }
    Column {
        order.forEachIndexed { idx, k ->
            key(k) {
                val dragging = dragKey == k
                val empty = content[k] == 0
                Box(
                    Modifier.fillMaxWidth()
                        .padding(top = if (empty || idx == 0) 0.dp else 12.dp)
                        .onSizeChanged { heights[k] = it.height }
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (dragging) dragY else 0f
                            if (dragging) { scaleX = 1.02f; scaleY = 1.02f; alpha = 0.92f; shadowElevation = 12.dp.toPx() }
                        },
                ) {
                    // 0.22.3: one slot may hold several cards (Lab extras): keep them below each other, not stacked
                    Column(Modifier.fillMaxWidth().onSizeChanged { content[k] = it.height }, verticalArrangement = Arrangement.spacedBy(12.dp)) { item(k) }
                    if (!empty) Box(
                        Modifier.align(Alignment.TopEnd).padding(4.dp).size(36.dp)
                            .pointerInput(k) {
                                try {
                                    detectDragGestures(
                                        onDragStart = { dragKey = k; dragY = 0f },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragY += amount.y
                                            val i = order.indexOf(k)
                                            val next = order.getOrNull(i + 1)
                                            val prev = order.getOrNull(i - 1)
                                            if (next != null && dragY > (heights[next] ?: 0) / 2f + gap) {
                                                order = order.toMutableList().apply { add(i + 1, removeAt(i)) }
                                                dragY -= (heights[next] ?: 0) + gap
                                            } else if (prev != null && dragY < -((heights[prev] ?: 0) / 2f + gap)) {
                                                order = order.toMutableList().apply { add(i - 1, removeAt(i)) }
                                                dragY += (heights[prev] ?: 0) + gap
                                            }
                                        },
                                        onDragEnd = { end() },
                                        onDragCancel = { end() },
                                    )
                                } finally { if (dragKey == k) end() }      // gesture cut off: never leave a card floating
                            },
                        contentAlignment = Alignment.Center,
                    ) { Text("≡", fontSize = 20.sp, color = muted) }
                }
            }
        }
    }
}
