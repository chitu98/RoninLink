package dev.roninlink

import dev.roninlink.ui.theme.PillButton
import dev.roninlink.ui.theme.TonalButton
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roninlink.ui.theme.Corner
import dev.roninlink.ui.theme.RoninTheme
import dev.roninlink.ui.theme.muted
import java.io.File

/**
 * Safe mode (0.22.5, rider 6 Dec 2026: "if I can't open the app, how do I share the status?"). Runs in its own process
 * (":safe"), where [App] starts nothing: no bike service, no wake-ups. Opened from the app icon's long-press menu, or by
 * itself after 3 crashes in 10 minutes. Shows the last crash and Android's stop reasons, with Share and the way out.
 */
class SafeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { dev.roninlink.ui.theme.Look.load(this) }
        val crash = runCatching { CrashGuard.lastCrash(this) }.getOrNull()
        val exits = runCatching { CrashGuard.exitSummary(this) }.getOrDefault(emptyList())
        setContent {
            RoninTheme {
                Surface(Modifier.fillMaxSize()) {
                    var note by remember { mutableStateOf("") }
                    Column(
                        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("RoninLink safe mode", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text("The bike connection is not running. Share the crash, then open the app normally.", fontSize = 13.sp, color = muted)
                        PillButton(shape = Corner, enabled = crash != null, onClick = { crash?.let { share(it) } }) { Text("Share crash") }
                        TonalButton(shape = Corner, onClick = {
                            runCatching { BikePresence.off(this@SafeActivity) }
                            Prefs.setBool(this@SafeActivity, "presenceAutoOff", true)
                            note = "Wake up near the bike is off."
                        }) { Text("Turn off Wake up near the bike") }
                        TonalButton(shape = Corner, onClick = {
                            CrashGuard.leaveSafeMode(this@SafeActivity)      // a file, deleted before the app opens (0.22.7)
                            SafeOpen.open(this@SafeActivity, Intent(this@SafeActivity, MainActivity::class.java), "the app")
                            finishAndRemoveTask()
                        }) { Text("Open normally") }
                        TonalButton(shape = Corner, onClick = {
                            SafeOpen.open(this@SafeActivity, Intent(Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://github.com/chitu98/RoninLink/releases/download/latest/RoninLink-debug.apk")), "the browser")
                        }) { Text("Install update") }
                        if (note.isNotEmpty()) Text(note, fontSize = 13.sp)
                        Text("Last crash", fontWeight = FontWeight.Bold)
                        Text(crash?.let { runCatching { it.readLines().take(40).joinToString("\n") }.getOrDefault("") } ?: "No crash report saved.",
                            fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        Text("Why the app stopped (Android)", fontWeight = FontWeight.Bold)
                        Text(exits.joinToString("\n").ifBlank { "Nothing recorded." }, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }

    private fun share(f: File) = runCatching {
        val out = File(File(cacheDir, "export").apply { mkdirs() }, f.name)
        out.writeText(f.readText() + "\n\n--- Android stop reasons ---\n" + CrashGuard.exitSummary(this).joinToString("\n"))
        SafeOpen.share(this, out, "text/plain", "Share RoninLink crash")
    }
}
