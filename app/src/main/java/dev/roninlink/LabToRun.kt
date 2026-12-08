package dev.roninlink

import dev.roninlink.ui.theme.PillButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roninlink.ui.theme.Corner
import dev.roninlink.ui.theme.accent
import dev.roninlink.ui.theme.cardBorder
import dev.roninlink.ui.theme.cardColors
import dev.roninlink.ui.theme.muted

/** Prefs key: a remote bench scenario was opened at least once. */
fun benchRanKey(id: String) = "bench_ran_$id"

/**
 * Top of Lab (0.22.2, rider 5 Dec 2026: "doesn't allow to load test and find them to run"): every test not run yet in
 * one list, downloaded Lab tests (Run here) and remote bench scenarios (Open: jumps to Bike → Cluster → Test bench).
 */
@Composable
fun ToRunCard(ready: Boolean, busy: Boolean) {
    val ctx = LocalContext.current
    val recipes by RideHub.recipes.collectAsState()
    val runs by RideHub.recipeRuns.collectAsState()
    val remoteSc by Bench.remote.collectAsState()
    val goTo by RideHub.goTo.collectAsState()
    var note by remember { mutableStateOf("") }
    val svc = RideService.instance
    @Suppress("UNUSED_EXPRESSION") runs; @Suppress("UNUSED_EXPRESSION") goTo   // re-read the marks after a run / open
    val deleted = Prefs.testsDeleted(ctx)
    val done = Prefs.testsDone(ctx)
    val labOpen = recipes.filter { it.id !in deleted && it.id !in done && Prefs.recipeRan(ctx, it.id) == 0L }
    val benchOpen = remoteSc.filter { !Prefs.bool(ctx, benchRanKey(it.id), false) }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("To run (${labOpen.size + benchOpen.size})", fontWeight = FontWeight.Bold)
            if (labOpen.isEmpty() && benchOpen.isEmpty()) Text("Nothing new. All tests have run.", fontSize = 13.sp, color = muted)
            benchOpen.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(s.title, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("Test bench (Bike → Cluster)", fontSize = 11.sp, color = muted)
                    }
                    PillButton(shape = Corner, onClick = { RideHub.goTo.value = "bench:${s.id}" }) { Text("Open") }
                }
            }
            labOpen.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(r.title.replace(Regex("^(NEW · |✓ done · )"), ""), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("Lab test · ${r.steps.size} steps (below under Downloaded tests)", fontSize = 11.sp, color = muted)
                    }
                    PillButton(shape = Corner, enabled = ready && !busy, onClick = { note = svc?.runRecipe(r) ?: "" }) { Text("Run") }
                }
            }
            if (deleted.isNotEmpty()) Text("${deleted.size} downloaded test(s) deleted: Restore under Downloaded tests.", fontSize = 12.sp, color = muted)
            if (note.isNotEmpty()) Text(note, fontSize = 12.sp, color = accent)
        }
    }
}
