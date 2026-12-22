package panorama.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId

/**
 * Android's share for pictures (FS-40): a screenshot's own share, the gallery's, or any app's.
 * Each picture shared is added to a conversation as a photo, turned upright in its pixels and
 * written as a JPEG with no metadata ([upright]), several each as its own entry in the order
 * they were shared.
 *
 * - **With "Keep listening" on** ([ListeningService.listeningFor]), they go to that
 *   conversation with no question.
 * - **With none listening**, they go to the conversation whose screen was opened last
 *   ([Panorama.lastOpened], [shareTo]), remembered when panorama restarts.
 * - **With none opened yet, or its connection removed**, panorama asks which connection, under
 *   "Touch a connection to send the picture" ([shareTitle]), listing them as the main screen
 *   does ([connectionRow]); touching one sends.
 *
 * The screen is see-through and asks nothing else: once the pictures are read, it goes, and
 * the person is back in the app they shared from. A short word then says which connection they
 * were sent to.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return finish()
        val uris = sharedPictures(intent)
        if (uris.isEmpty()) {
            word(this, "Nothing to send: panorama takes pictures.")
            return finish()
        }
        // Read while this screen holds Android's leave to read them, before it goes; and where
        // they go, looked up on the same worker.
        Panorama.inBackground({
            val pictures = uris.map { read(it) }
            val last = Panorama.lastOpened
            val to = shareTo(ListeningService.listeningFor, last, last?.let { Panorama.store.conversationId(it.connection) })
            pictures to to
        }) { got ->
            if (isDestroyed) return@inBackground
            val (pictures, to) = got.getOrElse {
                word(this, "Not sent: ${it.message ?: it::class.simpleName}")
                return@inBackground finish()
            }
            if (to != null) {
                send(applicationContext, to, pictures)
                finish()
            } else {
                ask(pictures)
            }
        }
    }

    private fun read(uri: Uri): ByteArray {
        val stream = contentResolver.openInputStream(uri) ?: throw IllegalStateException("the picture could not be opened")
        return stream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > MOST_BYTES) throw IllegalStateException("a picture is ${MOST_BYTES / (1024 * 1024)} MiB at most")
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
    }

    /** No conversation is listening or stands as opened last: which connection, listed as on the main screen (FS-40, FS-31). */
    private fun ask(pictures: List<ByteArray>) {
        Panorama.inBackground({
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            Panorama.store.overview().map { listed(it, zone, today) }
        }) { got ->
            if (isDestroyed) return@inBackground
            val listed = got.getOrElse { emptyList() }
            if (listed.isEmpty()) {
                word(this, "No connection to send it to: add one in panorama first.")
                return@inBackground finish()
            }
            val rows = column()
            val dialog = AlertDialog.Builder(this)
                .setTitle(shareTitle(pictures.size))
                .setView(ScrollView(this).apply { addView(rows) })
                .setNegativeButton("Cancel", null)
                .setOnDismissListener { finish() }
                .create()
            for (item in listed) {
                rows.addView(
                    connectionRow(item).apply {
                        setOnClickListener {
                            send(applicationContext, item.connection, pictures)
                            dialog.dismiss()
                        }
                    },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
                )
            }
            dialog.show()
        }
    }

    companion object {
        /** The most of one picture that is read: as much as the service keeps of an artifact. */
        private const val MOST_BYTES = 32L * 1024 * 1024

        /** The longer side of a picture sent, at most: a larger one is sent smaller. */
        private const val MOST_SIDE = 4_096

        /** The pictures of a share, in the order they were shared: one, or several. */
        fun sharedPictures(intent: Intent): List<Uri> {
            val streams: List<Uri> = when (intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
                Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                else -> emptyList()
            }
            if (streams.isNotEmpty()) return streams
            val clip = intent.clipData ?: return emptyList()
            return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
        }

        /**
         * Adds each picture to `connection`'s conversation as a photo, in order, on the worker;
         * then says for a moment where they went (FS-40).
         */
        fun send(context: Context, connection: String, pictures: List<ByteArray>) {
            Panorama.inBackground({
                for (picture in pictures) {
                    val jpeg = upright(picture) ?: throw IllegalStateException("a picture could not be read")
                    Panorama.service.personPhoto(connection, jpeg)
                }
            }) { got ->
                got.onSuccess { word(context, if (pictures.size == 1) "Picture sent to $connection" else "${pictures.size} pictures sent to $connection") }
                    .onFailure { word(context, "Not sent to $connection: ${it.message ?: it::class.simpleName}") }
            }
        }

        /**
         * The picture upright in its pixels, as its metadata asks it be shown, written as a JPEG
         * at quality 92 with no metadata (FS-40, FS-22); a transparent part is made white. Null
         * for what is no picture Android reads.
         */
        fun upright(data: ByteArray): ByteArray? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val options = BitmapFactory.Options().apply { inSampleSize = shrinkSample(maxOf(bounds.outWidth, bounds.outHeight), MOST_SIDE) }
            val decoded = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: return null
            val orientation = runCatching {
                ExifInterface(ByteArrayInputStream(data)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            val (turn, mirror) = exifTurn(orientation)
            val matrix = Matrix().apply {
                setRotate(turn.toFloat())
                if (mirror) postScale(-1f, 1f)
            }
            val turned = if (turn == 0 && !mirror) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            val opaque = if (!turned.hasAlpha()) turned else Bitmap.createBitmap(turned.width, turned.height, Bitmap.Config.ARGB_8888).also {
                Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(turned, 0f, 0f, null) }
            }
            try {
                val out = ByteArrayOutputStream()
                if (!opaque.compress(Bitmap.CompressFormat.JPEG, 92, out)) return null
                return out.toByteArray()
            } finally {
                for (b in setOf(decoded, turned, opaque)) b.recycle()
            }
        }

        private fun word(context: Context, text: String) = Toast.makeText(context.applicationContext, text, Toast.LENGTH_SHORT).show()
    }
}

/** A conversation whose screen was opened: its connection, and its conversation's id then. */
data class Opened(val connection: String, val id: String)

/**
 * Where a share goes with no question (FS-40): to the conversation that is listening; with none,
 * to the one whose screen was opened last, while its connection is still the one that was opened
 * (`idNow`, its conversation's id now, is that id). Null when the person is to be asked: none
 * was opened yet, or its connection was removed, even if one of its name was added since.
 */
fun shareTo(listening: String?, last: Opened?, idNow: String?): String? =
    listening ?: last?.takeIf { idNow != null && idNow == it.id }?.connection

/** The question when no conversation is listening or was opened, which says how to send (FS-40). */
fun shareTitle(pictures: Int) = if (pictures == 1) "Touch a connection to send the picture" else "Touch a connection to send the pictures"
