package dev.roninlink

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import dev.roninlink.protocol.Fuel
import dev.roninlink.protocol.Telemetry
import dev.roninlink.ui.theme.RoninTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 0.25.2 (rider 8 Dec 2026: "how can you miss these details"): draws the real pages with sample bike data and saves
 * them as PNGs in app/build/screenshots, so every build's pages can be compared with the approved mockups before a
 * release. Not a gate: CI runs this in its own step and uploads the pictures as the "screenshots" artifact.
 * Phone size: Galaxy S23 (411 × 891 dp).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun sampleData() {
        val ctx = RuntimeEnvironment.getApplication()
        RideHub.link.value = Link.READY
        RideHub.telemetry.value = Telemetry(
            speedKmh = 0, odometerKm = 14080.0, fuelRaw = 4, rpm = 1450, gear = 0, intakeC = 27, engineC = 62,
            batteryV = 13.9, tripAKm = 80.2, tripBKm = 178.7, dteKm = 140,
        )
        RideHub.fuelLive.value = dev.roninlink.protocol.SmoothScore.LiveFuel(usedMl = 208.0, idleMl = 7.0, rideKmPerL = 39.4, instantKmPerL = 41.0, km = 8.2)
        RideHub.smoothLive.value = 92
        Prefs.setPetrolPrice(ctx, 103.0)
        if (Refuels.load(ctx).isEmpty()) {
            val day = 86_400_000L
            val now = System.currentTimeMillis()
            Refuels.add(ctx, Fuel.Refuel(now - 19 * day, 13297.0, true, 5.0, "Petrol", 103.0))
            Refuels.add(ctx, Fuel.Refuel(now - 10 * day, 13641.0, true, 8.5, "Petrol", 103.0))
            Refuels.add(ctx, Fuel.Refuel(now - 3 * day, 13902.0, true, 6.0, "Petrol", 103.0))
        }
        listOf("READY", "WARMUP EASY at 38 C", "STOP stats RIDE 8.2KM | RANGE 174KM", "RIDE score=92 km=8.2 fuel=208ml kmpl=39.4",
            "FRAMES Ride 812 frames at 120 Hz, 1.8% slow, worst 34 ms", "MENU picked WORK", "NAV turn right in 400 m").forEach { RideHub.log(it) }
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        // pages run endless timers (countdowns, blink loops): a running clock never goes idle, so step it by hand
        rule.mainClock.autoAdvance = false
        rule.setContent { RoninTheme { Surface(Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) { content() } } } }
        repeat(15) { rule.mainClock.advanceTimeBy(100) }     // let slide / fade animations finish
        // the pages never go fully idle (timers, live values), so draw the window directly instead of waiting
        var bmp: Bitmap? = null
        rule.activityRule.scenario.onActivity { a ->
            val v = a.window.decorView
            bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                .also { v.draw(android.graphics.Canvas(it)) }
        }
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun home() = shot("01-home") { RideTab() }
    @Test fun bike() = shot("02-bike") { BikeTab() }
    @Test fun settings() = shot("03-settings") { SettingsTab() }
    @Test fun settingsVoice() = shot("04-settings-voice") { SettingsTab(start = SettingsRegistry.FEATURES) }
    @Test fun settingsLook() = shot("05-settings-look") { SettingsTab(start = "Look") }
    @Test fun log() = shot("06-log") { ToolsTab("Log") }
    @Test fun fuel() = shot("07-fuel") { RideTab(start = "fuel") }
    @Test fun rides() = shot("08-rides") { RideTab(start = "rides") }
    @Test fun lab() = shot("09-lab") { ToolsTab("Lab") }
}
