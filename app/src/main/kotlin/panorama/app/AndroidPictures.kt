package panorama.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import panorama.Pictures
import panorama.scaledSize
import java.io.ByteArrayOutputStream

/**
 * Pictures on the phone, with Android's own decoder: core's [Pictures], as `ImageIoPictures` is
 * on a desktop, and to the same size ([scaledSize]).
 *
 * A large picture is decoded at every second, fourth or nth pixel ([sampleSize]), never smaller
 * than asked, and then drawn at the size asked, on white where it is see-through, as a JPEG
 * takes it. As on a desktop, EXIF's orientation is not read: the pixels are scaled as they are
 * stored, and the app's own photos are stored the right way up (FS-22).
 */
class AndroidPictures : Pictures {
    override fun jpeg(data: ByteArray, side: Int): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val (width, height) = scaledSize(bounds.outWidth, bounds.outHeight, side)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(maxOf(bounds.outWidth, bounds.outHeight), side)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: return null
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            Canvas(out).apply {
                drawColor(Color.WHITE)
                drawBitmap(decoded, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            }
            val bytes = ByteArrayOutputStream()
            if (!out.compress(Bitmap.CompressFormat.JPEG, 85, bytes)) return null
            return bytes.toByteArray()
        } finally {
            decoded.recycle()
            out.recycle()
        }
    }
}

/**
 * The power of two a picture whose longer side is `longer` is decoded at, so that it is still
 * at least `side` pixels: 1 for a picture already small enough.
 */
fun sampleSize(longer: Int, side: Int): Int {
    var sample = 1
    while (longer / (sample * 2) >= side) sample *= 2
    return sample
}
