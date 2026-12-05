package dev.roninlink

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

/**
 * Spoken alerts through Android text-to-speech. Audio goes to whatever is connected, so with the helmet intercom
 * paired it is heard in the helmet. Uses the navigation-guidance audio usage so it ducks music like Maps does.
 * Voice, speed and pitch come from Prefs (0.19: rider 3 Dec 2026 "can we change voice").
 */
class Speaker(context: Context) : TextToSpeech.OnInitListener {
    private val app = context.applicationContext
    private var ready = false
    private val pending = ArrayList<String>()
    private val tts = TextToSpeech(app, this)
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (!ready) { RideHub.log("TTS not available (status $status)"); return }
        tts.language = Locale.forLanguageTag("en-IN")
        tts.setAudioAttributes(attrs)
        applyPrefs()
        val queued = synchronized(pending) { pending.toList().also { pending.clear() } }
        queued.forEach { say(it) }
    }

    /** Voice, speed and pitch from Prefs; call after the rider changes them. */
    fun applyPrefs() {
        if (!ready) return
        runCatching {
            Prefs.voiceName(app).takeIf { it.isNotBlank() }?.let { name -> tts.voices?.firstOrNull { it.name == name }?.let { tts.voice = it } }
            tts.setSpeechRate(Prefs.voiceRate(app))
            tts.setPitch(Prefs.voicePitch(app))
        }.onFailure { RideHub.log("TTS voice not applied: ${it.javaClass.simpleName}") }
    }

    /** English voices installed on the phone: (id, readable name), offline ones first. */
    fun voices(): List<Pair<String, String>> = if (!ready) emptyList() else runCatching {
        tts.voices.orEmpty().filter { it.locale.language == "en" }
            .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.locale.country != "IN" }, { it.name }))
            .map { v ->
                val country = v.locale.displayCountry.ifBlank { v.locale.country }
                v.name to "${country.ifBlank { "English" }} · ${v.name.substringAfterLast('-').ifBlank { v.name }}" + if (v.isNetworkConnectionRequired) " (online)" else ""
            }
    }.getOrDefault(emptyList())

    /**
     * Speak only when one of the chosen Bluetooth devices (Settings → Voice) is connected; none chosen = always
     * (rider 4 Dec 2026: without the helmet the phone speaker talked).
     */
    fun allowed(): Boolean {
        val want = Prefs.voiceDevices(app)
        if (want.isEmpty()) return true
        return runCatching {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any { d ->
                d.type in BT_TYPES && d.productName?.toString()?.trim().let { n -> n != null && n in want }
            }
        }.getOrDefault(true)
    }

    private val BT_TYPES = setOf(
        android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        26 /* TYPE_BLE_HEADSET */, 27 /* TYPE_BLE_SPEAKER */,
    )

    /** Stop what is being said (MODE long hold). */
    fun stop() { if (ready) runCatching { tts.stop() } }

    private var mutedLogAt = 0L

    fun say(text: String) {
        if (!allowed()) {
            val now = System.currentTimeMillis()      // 0.22.1: say why nothing was heard (at most once a minute)
            if (now - mutedLogAt > 60_000) { mutedLogAt = now; RideHub.log("TTS muted: no chosen voice device connected (Settings → Voice)") }
            return
        }
        if (!ready) { synchronized(pending) { pending += text }; return }
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, "ronin-${System.nanoTime()}")
    }

    /** Say [text] now, cutting off what is being said (spoken menu: each item replaces the last). */
    fun sayNow(text: String) {
        if (!ready || !allowed()) return
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ronin-${System.nanoTime()}")
    }

    /**
     * A beep on the same audio path as the voice (heard in the helmet). Starts with [leadMs] of silence so a
     * sleeping Bluetooth headset wakes up before the tone (0.17.2's short ToneGenerator beeps were not heard).
     */
    fun beep(freqHz: Int = 1200, ms: Int = 220, count: Int = 1, leadMs: Int = 300) {
        if (!allowed()) return
        Thread {
            runCatching {
                val rate = 16_000
                val tone = rate * ms / 1000; val gap = rate * 120 / 1000; val lead = rate * leadMs / 1000
                val total = lead + count * tone + (count - 1) * gap
                val pcm = ShortArray(total)
                for (k in 0 until count) {
                    val start = lead + k * (tone + gap)
                    for (i in 0 until tone) {
                        val fade = minOf(1.0, i / 160.0, (tone - i) / 160.0)
                        pcm[start + i] = (sin(2 * PI * freqHz * i / rate) * 12_000 * fade).toInt().toShort()
                    }
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(total * 2).build()
                track.write(pcm, 0, total)
                track.play()
                Thread.sleep((total * 1000L / rate) + 100)
                track.release()
            }
        }.start()
    }
}
