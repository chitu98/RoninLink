package dev.roninlink

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager

/**
 * Opens Maps or the assistant from the i-button while the phone is locked in a pocket (rider 3 Dec 2026: 6 of 7 "NAV
 * to Work" picks did nothing with the screen off and locked; the one with the screen on worked).
 *
 * Shows over the lock screen and turns the screen on, asks Android to dismiss the keyguard (no prompt when the
 * phone is unlocked by Smart Lock / Extend Unlock, e.g. a trusted helmet intercom), then starts the target.
 * When the phone is really locked the target is started anyway and the rider is told to unlock once.
 */
class WakeActivity : Activity() {
    companion object {
        private const val EXTRA_TARGET = "target"
        private const val EXTRA_WHAT = "what"

        fun launch(c: Context, target: Intent, what: String): Boolean = runCatching {
            c.startActivity(
                Intent(c, WakeActivity::class.java).putExtra(EXTRA_TARGET, target).putExtra(EXTRA_WHAT, what)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS),
            )
            true
        }.getOrElse { RideHub.log("WAKE $what could not start: ${it.javaClass.simpleName}"); false }
    }

    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val what = intent.getStringExtra(EXTRA_WHAT) ?: "app"
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!km.isKeyguardLocked) { go(what, "unlocked"); return }
        if (Build.VERSION.SDK_INT >= 26) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { go(what, "lock screen dismissed") }
                override fun onDismissCancelled() { go(what, "lock screen stayed") }
                override fun onDismissError() { go(what, "lock screen error") }
            })
            // a secure lock shows the unlock prompt: do not wait for it, start the target and tell the rider
            window.decorView.postDelayed({
                if (!started) {
                    go(what, "phone locked")
                    if (km.isDeviceLocked) RideService.instance?.speakLocked(what)
                }
            }, 1_500)
        } else go(what, "old Android")
    }

    private fun go(what: String, how: String) {
        if (started) return
        started = true
        @Suppress("DEPRECATION") val target = intent.getParcelableExtra<Intent>(EXTRA_TARGET)
        runCatching { target?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            .onSuccess { RideHub.log("WAKE $what started ($how)") }
            .onFailure { RideHub.log("WAKE $what failed: ${it.javaClass.simpleName} ($how)") }
        // 0.23.0 (7 Dec 20:22 and 20:33: "lock screen stayed", HOME and WORK never navigated and only a voice said why)
        if (how == "lock screen dismissed" || how == "unlocked") runCatching { Prefs.setBool(this, "unlockSeen", true) }
        if (how == "lock screen stayed" || how == "lock screen error") runCatching { RideService.instance?.speakLocked(what) }
        finish()
    }
}
