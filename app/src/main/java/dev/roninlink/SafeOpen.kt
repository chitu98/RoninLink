package dev.roninlink

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * The only way the app opens another screen or shares a file (0.22.7, 7 Dec 2026: "Share crash" crashed the app 3 times
 * because crash reports are outside the folder Android lets the app share). Never throws: a failure is logged and shown
 * as a short message. tools/audit.sh fails the build if code outside this file calls getUriForFile or startActivity
 * directly (except Actions.kt / WakeActivity.kt, which handle their own failures).
 */
object SafeOpen {
    /** Open [intent]; false (and a message) when Android cannot. */
    fun open(c: Context, intent: Intent, what: String = "that screen"): Boolean = runCatching {
        c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.getOrElse {
        RideHub.log("OPEN failed ($what): ${it.javaClass.simpleName}")
        runCatching { Toast.makeText(c, "Could not open $what", Toast.LENGTH_SHORT).show() }
        false
    }

    /** Share [file] (copied into the shareable cache/export folder first). */
    fun share(c: Context, file: File, mime: String, title: String): Boolean = runCatching {
        val dir = File(c.cacheDir, "export").apply { mkdirs() }
        val out = if (file.parentFile?.canonicalPath == dir.canonicalPath) file else File(dir, file.name).also { file.copyTo(it, overwrite = true) }
        val uri = FileProvider.getUriForFile(c, "${c.packageName}.files", out)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (mime == "text/plain") putExtra(Intent.EXTRA_TEXT, runCatching { out.readText().take(20_000) }.getOrDefault(""))
        }
        c.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.getOrElse {
        RideHub.log("SHARE failed (${file.name}): ${it.javaClass.simpleName}")
        runCatching { Toast.makeText(c, "Could not share", Toast.LENGTH_SHORT).show() }
        false
    }
}
