package panorama.app

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import panorama.personTextProblem
import java.time.LocalDate
import java.time.ZoneId

/**
 * A conversation's Messages screen (FS-21, FS-24, FS-27): every entry in the order of their
 * numbers, scrolling, the connection's on the left and the person's on the right, each with its
 * time. A text is its text; a photo or a posted image a picture, which opens full screen when
 * touched; a transcript is marked "Said"; an erased entry reads "Erased". Texts, transcripts
 * and erased entries are in boxes with rounded corners, pictures square. Holding an entry that
 * is not erased offers "Erase", which erases it with no further question. The text box sends the person's text, whether
 * or not the connection has posted anything.
 *
 * While it is in front, what it shows is seen (FS-31), and a post to this conversation raises
 * no notification. A conversation removed meanwhile closes it.
 */
class MessagesActivity : Screen() {
    private lateinit var connection: String
    private lateinit var list: ListView
    private lateinit var box: EditText
    private val adapter = Entries()
    private var listening: AutoCloseable? = null

    /** Pictures already decoded, by digest, at most about 32 MiB of them. */
    private val pictures = object : LruCache<String, Bitmap>(32 shl 20) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val loading = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        connection = intent.getStringExtra(ConversationActivity.CONNECTION) ?: return finish()
        title = "$connection · Messages"
        list = ListView(this).apply {
            adapter = this@MessagesActivity.adapter
            divider = null
            transcriptMode = AbsListView.TRANSCRIPT_MODE_NORMAL
            isStackFromBottom = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            setOnItemLongClickListener { _, _, position, _ -> offerErase(this@MessagesActivity.adapter.getItem(position)); true }
        }
        box = EditText(this).apply {
            hint = "A text for $connection"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 5
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(dp(8), dp(4), dp(8), dp(4))
            addAll(box, button("Send") { send() })
        }
        val hint = label("Hold an entry to erase it.", 12f).apply {
            setTextColor(Color.GRAY)
            setPadding(dp(12), 0, dp(12), 0)
        }
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addAll(list, hint, bottom)
        }
        show(screen, scrolls = false)
    }

    override fun onStart() {
        super.onStart()
        listening = Panorama.service.listen { Panorama.onMain { if (!isDestroyed) refresh() } }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        Arrivals.inFront = connection
        Arrivals.clearNotification(connection)
    }

    override fun onPause() {
        if (Arrivals.inFront == connection) Arrivals.inFront = null
        super.onPause()
    }

    override fun onStop() {
        listening?.close()
        listening = null
        super.onStop()
    }

    private fun refresh() {
        Panorama.inBackground({
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            if (!Panorama.store.hasConversation(connection)) return@inBackground null
            val entries = Panorama.store.entries(connection, 0)
            // Shown, so seen (FS-31).
            entries.lastOrNull()?.let { Panorama.store.seen(connection, it.seq) }
            entries.map { shown(connection, it, zone, today) }
        }) { got ->
            if (isDestroyed) return@inBackground
            val rows = got.getOrDefault(emptyList())
            if (rows == null) {
                say("$connection was removed, with its conversation.")
                return@inBackground finish()
            }
            adapter.show(rows)
        }
    }

    private fun send() {
        val text = box.text.toString().trim()
        if (text.isEmpty()) return
        personTextProblem(text)?.let { return say("Not sent: $it.") }
        Panorama.inBackground({
            if (!Panorama.store.hasConversation(connection)) throw IllegalStateException("$connection was removed")
            Panorama.service.personAdds(connection, "text", text)
        }) { got ->
            if (isDestroyed) return@inBackground
            got.onSuccess { box.setText("") }
                .onFailure { say("Not sent: ${it.message ?: it::class.simpleName}") }
        }
    }

    /** Holding an entry offers "Erase"; choosing it erases the entry for good, with no further question (FS-27, FS-14). */
    private fun offerErase(row: Shown) {
        if (row.erased) return
        AlertDialog.Builder(this)
            .setItems(arrayOf("Erase")) { _, _ -> erase(row) }
            .show()
    }

    private fun erase(row: Shown) {
        Panorama.inBackground({ Panorama.service.personErases(connection, row.seq) }) { got ->
            if (isDestroyed) return@inBackground
            got.onFailure { say("Not erased: ${it.message ?: it::class.simpleName}") }
        }
    }

    /** Decodes the picture `digest` off the main thread, and shows the entries again once it is. */
    private fun load(digest: String) {
        if (!loading.add(digest)) return
        Panorama.inBackground({ picture(connection, digest, THUMBNAIL) }) { got ->
            loading.remove(digest)
            if (isDestroyed) return@inBackground
            got.getOrNull()?.let { pictures.put(digest, it); adapter.notifyDataSetChanged() }
        }
    }

    /** The entries, one row each. */
    private inner class Entries : BaseAdapter() {
        private var rows: List<Shown> = emptyList()

        fun show(rows: List<Shown>) {
            this.rows = rows
            notifyDataSetChanged()
        }

        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = rows[position].seq
        override fun hasStableIds() = true

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = rows[position]
            val holder = (convertView as? LinearLayout) ?: LinearLayout(this@MessagesActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(4), dp(12), dp(4))
                val wrapped = { LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT) }
                addView(TextView(this@MessagesActivity).apply { textSize = 12f }, wrapped())
                addView(
                    ImageView(this@MessagesActivity).apply {
                        adjustViewBounds = true
                        scaleType = ImageView.ScaleType.FIT_START
                        maxWidth = dp(260)
                        maxHeight = dp(260)
                        setPadding(0, dp(2), 0, dp(2))
                    },
                    wrapped(),
                )
                addView(
                    TextView(this@MessagesActivity).apply {
                        textSize = 16f
                        setPadding(dp(12), dp(8), dp(12), dp(8))
                    },
                    wrapped(),
                )
            }
            val head = holder.getChildAt(0) as TextView
            val picture = holder.getChildAt(1) as ImageView
            val body = holder.getChildAt(2) as TextView

            head.text = buildString {
                append(row.who)
                if (row.spoken) append(" · said")
                append(" · ${row.time} · ${row.seq}")
            }

            val image = row.image
            if (image == null) {
                picture.visibility = View.GONE
                picture.setImageDrawable(null)
                picture.setOnClickListener(null)
                picture.isClickable = false
            } else {
                picture.visibility = View.VISIBLE
                val bitmap = pictures.get(image.digest)
                if (bitmap == null) {
                    picture.setImageDrawable(null)
                    picture.minimumHeight = dp(120)
                    picture.minimumWidth = dp(160)
                    picture.setBackgroundColor(Color.rgb(0xD0, 0xD2, 0xD8))
                    load(image.digest)
                } else {
                    picture.setImageBitmap(bitmap)
                    picture.minimumHeight = 0
                    picture.minimumWidth = 0
                    picture.background = null
                }
                picture.contentDescription = if (row.person) "Your photo; touch to see it full screen" else "An image from $connection; touch to see it full screen"
                picture.setOnClickListener { startActivity(PictureActivity.intent(this@MessagesActivity, connection, image.digest)) }
                // A touch opens it; holding it still offers to erase the entry.
                picture.setOnLongClickListener { offerErase(row); true }
            }

            val words = when {
                row.erased -> "Erased"
                row.spoken -> "🎤 ${row.body}"
                else -> row.body
            }
            body.visibility = if (words.isEmpty()) View.GONE else View.VISIBLE
            // A connection's text shows its web addresses as links (FS-38); holding one still offers "Erase".
            val links = !row.person && !row.erased && !row.spoken
            body.text = if (links) linked(words) else words
            body.setLinkTextColor(Color.rgb(0x1A, 0x4F, 0x9C))
            body.touchLinks(onHold = { offerErase(row) })
            body.setTypeface(null, if (row.erased || row.spoken) Typeface.ITALIC else Typeface.NORMAL)
            // A box with rounded corners (FS-21); the picture above keeps its square ones.
            val (ink, paper) = when {
                row.erased -> Color.DKGRAY to Color.rgb(0xF0, 0xF0, 0xF0)
                row.person -> Color.WHITE to Color.rgb(0x2E, 0x5E, 0x8C)
                else -> Color.BLACK to Color.rgb(0xE4, 0xE6, 0xEB)
            }
            body.setTextColor(ink)
            body.background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(paper) }
            holder.gravity = if (row.person) Gravity.END else Gravity.START
            return holder
        }
    }

    private companion object {
        /** The longer side, in pixels, a picture is decoded at for the list. */
        const val THUMBNAIL = 720
    }
}
