package dev.roninlink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

/**
 * The bike picture on the home screen (0.23.0). The rider picks it once (Settings → Look → Bike photo); it is kept only
 * on the phone (and in the private backup repo), never in the public app: the TVS product photo is TVS's image.
 * Recommended: transparent PNG, side view facing right, about 1600 × 900 px (at least 1200 px wide), under 2 MB.
 */
object BikePhoto {
    const val MAX_W = 1600
    val version = MutableStateFlow(0)

    fun file(c: Context) = File(c.filesDir, "bike_photo.png")
    fun exists(c: Context) = runCatching { file(c).exists() }.getOrDefault(false)

    /** Copy and shrink the picked picture; keeps transparency (PNG). Returns a message for the screen. */
    fun save(c: Context, uri: Uri): String = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) error("not a picture")
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_W) sample *= 2
        val bmp = c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: error("could not read it")
        val scaled = if (bmp.width > MAX_W) Bitmap.createScaledBitmap(bmp, MAX_W, bmp.height * MAX_W / bmp.width, true) else bmp
        file(c).outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
        version.value++
        RideHub.log("PHOTO bike photo set (${scaled.width}×${scaled.height}${if (scaled.hasAlpha()) ", transparent" else ""})")
        Thread { Backup.pushPhoto(c.applicationContext) }.start()
        if (bounds.outWidth < 1200) "Saved. It is small (${bounds.outWidth} px wide): 1600 px looks sharper." else "Saved."
    }.getOrElse { "Could not use that picture: ${it.message}" }

    fun reset(c: Context) { runCatching { file(c).delete() }; version.value++; RideHub.log("PHOTO reset to the drawing") }

    fun load(c: Context): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
        if (!exists(c)) null else BitmapFactory.decodeFile(file(c).path)?.asImageBitmap()
    }.getOrNull()
}
