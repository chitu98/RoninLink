package dev.roninlink

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Spoken alerts through Android text-to-speech. Audio goes to whatever is connected, so with the helmet intercom
 * paired it is heard in the helmet. Uses the navigation-guidance audio usage so it ducks music like Maps does.
 */
class Speaker(context: Context) : TextToSpeech.OnInitListener {
    private var ready = false
    private val pending = ArrayList<String>()
    private val tts = TextToSpeech(context.applicationContext, this)

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (!ready) { RideHub.log("TTS not available (status $status)"); return }
        tts.language = Locale.forLanguageTag("en-IN")
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        val queued = synchronized(pending) { pending.toList().also { pending.clear() } }
        queued.forEach { say(it) }
    }

    /** Stop what is being said (MODE long hold). */
    fun stop() { if (ready) runCatching { tts.stop() } }

    fun say(text: String) {
        if (!ready) { synchronized(pending) { pending += text }; return }
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, "ronin-${System.nanoTime()}")
    }
}
