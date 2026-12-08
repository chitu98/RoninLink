package dev.roninlink

import dev.roninlink.ui.theme.SoftField
import dev.roninlink.ui.theme.PillButton
import dev.roninlink.ui.theme.TonalButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roninlink.ui.theme.Corner
import dev.roninlink.ui.theme.accent
import dev.roninlink.ui.theme.cardBorder
import dev.roninlink.ui.theme.cardColors
import dev.roninlink.ui.theme.muted
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Steps for the switch finder: what the rider does while the app watches every byte. */
private val FINDER_STEPS = listOf(
    "Hold the FRONT brake lever", "Press the REAR brake pedal", "Pull the CLUTCH lever", "LEFT indicator on",
    "RIGHT indicator on", "HAZARD lights on", "HIGH beam on", "PASS (flash) the headlight", "Press the HORN",
    "Put the SIDE STAND down", "KILL switch to off", "Change the cluster INFO page (its button)",
)

/** Lab: find which bytes the bike's switches move, and where a number the cluster shows lives (parked only). */
@Composable
fun BikeFinderCard(ready: Boolean) {
    val scope = rememberCoroutineScope()
    val t by RideHub.telemetry.collectAsState()
    var running by remember { mutableStateOf<String?>(null) }
    var prompt by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(mapOf<String, List<String>>()) }
    var value by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<String>?>(null) }
    val parked = (t.speedKmh ?: 0) == 0
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Bike finder", fontWeight = FontWeight.Bold)
            Text(
                "Parked, ignition on. Tap a step: 5 s don't touch anything, then do what it says for 6 s. The app lists the bytes " +
                    "that moved only then (saved in the log as FINDER lines).", fontSize = 12.sp, color = muted,
            )
            if (!ready) Text("Connect the bike first.", fontSize = 12.sp, color = accent)
            if (!parked) Text("Only while stopped.", fontSize = 12.sp, color = accent)
            running?.let { Text(prompt, fontWeight = FontWeight.Bold, color = accent) }
            FINDER_STEPS.forEach { step ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TonalButton(shape = Corner, enabled = ready && parked && running == null, onClick = {
                        running = step
                        scope.launch {
                            val f = RideHub.finder
                            f.startBaseline(); prompt = "Don't touch anything… (5 s)"; delay(5_000)
                            f.startAction(); prompt = "NOW: $step (6 s)"; RideService.instance?.say(step.lowercase()); delay(6_000)
                            val r = f.switchResult(); f.stop()
                            results = results + (step to r)
                            RideHub.log("FINDER $step: " + (r.joinToString("; ").ifBlank { "nothing changed" }))
                            running = null; prompt = ""
                        }
                    }) { Text(step, fontSize = 13.sp) }
                }
                results[step]?.let { r ->
                    Text(if (r.isEmpty()) "  nothing changed" else r.joinToString("\n") { "  $it" }, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
            Text("Value finder", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            Text("Type a number the cluster shows now (avg speed, top speed, engine hours, service km …).", fontSize = 12.sp, color = muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftField(value, { value = it.filter { c -> c.isDigit() || c == '.' }.take(8) }, label = { Text("Number") },
                    singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                PillButton(shape = Corner, enabled = ready && value.toDoubleOrNull() != null, onClick = {
                    val v = value.toDouble()
                    found = RideHub.finder.findValue(v)
                    RideHub.log("VALUE $value: " + (found.orEmpty().joinToString("; ").ifBlank { "not found" }))
                }) { Text("Find") }
            }
            found?.let { f -> Text(if (f.isEmpty()) "Not found in the bike's data." else f.joinToString("\n"), fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
        }
    }
}
