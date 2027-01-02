package org.geckoos

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.os.Build
import java.io.File

/** One downscaled RGB_565 bitmap, held only while the home screen is visible. */
object Wallpaper {
    private const val MAX_SHORT_SIDE = 720

    fun file(c: Context) = File(c.filesDir, "wallpaper.jpg")

    private fun scale(w: Int, h: Int) = minOf(1f, MAX_SHORT_SIDE.toFloat() / minOf(w, h))

    /** Call off the main thread. */
    fun save(c: Context, uri: Uri) {
        val bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
                val s = scale(info.size.width, info.size.height)
                d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1),
                    (info.size.height * s).toInt().coerceAtLeast(1))
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (minOf(o.outWidth, o.outHeight) / (sample * 2) >= MAX_SHORT_SIDE) sample *= 2
            o.inJustDecodeBounds = false
            o.inSampleSize = sample
            c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o)!! }
        }
        val temp = File(c.filesDir, "wallpaper.tmp")
        temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bitmap.recycle()
        check(temp.renameTo(file(c)))
    }

    fun load(c: Context): Bitmap? = file(c).takeIf { it.exists() }?.let {
        BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        })
    }
}
