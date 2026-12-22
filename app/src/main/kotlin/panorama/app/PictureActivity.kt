package panorama.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView

/**
 * A picture of a conversation full screen (FS-21): a photo, or an image a connection posted.
 * Touching it, or the arrow at its top left (FS-34), goes back.
 */
class PictureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val connection = intent.getStringExtra(CONNECTION) ?: return finish()
        val digest = intent.getStringExtra(DIGEST) ?: return finish()
        val view = ImageView(this).apply {
            setBackgroundColor(Color.BLACK)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "A picture of $connection's conversation; touch to close"
            setOnClickListener { finish() }
        }
        val back = TextView(this).apply {
            text = "←"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = "Back"
            setOnClickListener { finish() }
        }
        setContentView(
            FrameLayout(this).apply {
                addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                addView(back, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP or Gravity.START).apply { setMargins(dp(4), dp(28), 0, 0) })
            },
        )
        val side = maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        Panorama.inBackground({ picture(connection, digest, side) }) { got ->
            if (isDestroyed) return@inBackground
            val bitmap = got.getOrNull()
            if (bitmap == null) {
                say("The picture is no longer there: it was erased.")
                return@inBackground finish()
            }
            view.setImageBitmap(bitmap)
        }
    }

    companion object {
        private const val CONNECTION = "connection"
        private const val DIGEST = "digest"

        fun intent(context: Context, connection: String, digest: String): Intent =
            Intent(context, PictureActivity::class.java).putExtra(CONNECTION, connection).putExtra(DIGEST, digest)
    }
}

/**
 * The conversation's artifact `digest` as a picture whose longer side is about `side` pixels at
 * most, decoded at a power of two ([sampleSize]); null when it is not there or not a picture.
 * Run off the main thread.
 */
fun picture(connection: String, digest: String, side: Int): Bitmap? {
    val (_, file) = Panorama.store.artifact(connection, digest) ?: return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(maxOf(bounds.outWidth, bounds.outHeight), side) }
    return BitmapFactory.decodeFile(file.path, options)
}
