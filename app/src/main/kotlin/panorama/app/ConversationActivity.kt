package panorama.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.OrientationEventListener
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import panorama.Entry

/**
 * A conversation's screen, for hands and eyes busy elsewhere, in three parts (FS-22, FS-23,
 * FS-32, FS-33), held upright:
 *
 * - **Above, the back camera's picture.** Touching it takes a photo and sends it at once, the
 *   right way up in its pixels, with no metadata ([BackCamera.upright]); "Photo sent" shows for
 *   a moment. The camera is open only while this screen is in front (FS-28).
 * - **Between, "Listen" and "Keep listening".** Touching "Listen" listens until the first pause
 *   after something is said, and sends the transcript, as an entry of kind `voice`, at once;
 *   with nothing said for ten seconds it stops and sends nothing, and touched again it stops
 *   and sends what was heard so far ([Ears.listen]); it stops when the screen is left.
 *   "Keep listening" sends each utterance at its pause, except while the phone reads aloud, and
 *   goes on while another app or screen is in front ([ListeningService], FS-39): it is off when
 *   the screen opens unless this conversation is still listening, and goes off when switched
 *   off, at the notification's "Stop", when another conversation's screen opens or when the
 *   phone's screen turns off. While on, it keeps the screen on while the screen is in front.
 *   What is being heard, and then what was sent, shows under them.
 * - **Below, the connection's latest post** ([Arrivals.shownNow]): its latest image, with an X
 *   at its top left that takes it away, and under it its latest text. Touching this part stops
 *   the reading aloud (FS-25); touching an image when nothing is being read opens it full
 *   screen.
 *
 * Under them, "Messages", of the size of "Listen", opens the whole conversation, and "Mute"
 * stops posts being read aloud. The arrow at the top left goes back (FS-34). While the screen
 * is in front, what the conversation holds is seen (FS-31), and its notification is taken
 * away (FS-26).
 *
 * A permission is asked for only when the person first touches what needs it (FS-29); refused,
 * that part says so and how to allow it, and the rest goes on.
 */
class ConversationActivity : Screen() {
    private lateinit var connection: String
    private val prefs by lazy { getSharedPreferences("panorama", MODE_PRIVATE) }

    private lateinit var preview: TextureView
    private lateinit var cameraWord: TextView
    private lateinit var camera: BackCamera
    private lateinit var orientation: OrientationEventListener
    private var held = -1
    private var taking = false

    private lateinit var talk: Button
    private lateinit var keep: Switch
    private lateinit var status: TextView
    private lateinit var ears: Ears

    private lateinit var latestText: TextView
    private lateinit var latestScroll: ScrollView
    private lateinit var latestImage: ImageView
    private lateinit var latestImageBox: FrameLayout
    private lateinit var latestHint: TextView
    private var latestShown: Entry? = null
    private lateinit var mute: Switch

    private var listening: AutoCloseable? = null
    private var keeping: AutoCloseable? = null
    private var inFront = false
    private val clear = Runnable { if (!isDestroyed) status.text = "" }
    private val sentGone = Runnable { if (!isDestroyed) cameraWord.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        connection = intent.getStringExtra(CONNECTION) ?: return finish()
        title = connection
        show(build(), scrolls = false)
        camera = BackCamera(this, preview) { word -> cameraSays(word) }
        ears = Ears(
            this,
            heard = ::sendSaid,
            hearing = ::showHearing,
            problem = { earsSay(it, stays = it == Ears.NO_ENGLISH) },
            ended = ::listenEnded,
        )
        orientation = object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees != ORIENTATION_UNKNOWN) held = degrees
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val other = intent.getStringExtra(CONNECTION)
        if (other != null && other != connection) {
            // A notification of another conversation: open that one.
            startActivity(Intent(this, ConversationActivity::class.java).putExtra(CONNECTION, other))
            finish()
        }
    }

    override fun onStart() {
        super.onStart()
        listening = Panorama.service.listen { Panorama.onMain { if (!isDestroyed) refresh() } }
        keeping = ListeningService.watch(object : ListeningService.Watcher {
            override fun hearing(said: String) {
                if (said.isEmpty() || ListeningService.listeningFor == connection) showHearing(said)
            }
            override fun says(word: String, stays: Boolean) {
                if (!isDestroyed && ListeningService.listeningFor == connection) earsSay(word, stays)
            }
            override fun changed() {
                if (!isDestroyed) drawKeep()
            }
        })
        refresh()
    }

    override fun onResume() {
        super.onResume()
        inFront = true
        Arrivals.inFront = connection
        ListeningService.onScreen(connection, inFront = true)
        Panorama.opened(connection)
        Arrivals.clearNotification(connection)
        mute.isChecked = Arrivals.muted
        // Another conversation's screen opens: its "Keep listening" goes off (FS-32, FS-39).
        val other = ListeningService.listeningFor
        if (other != null && other != connection) ListeningService.stop(this)
        drawKeep()
        orientation.enable()
        drawCamera()
        if (camera.allowed()) camera.open()
        drawMicrophone()
    }

    override fun onPause() {
        inFront = false
        if (Arrivals.inFront == connection) Arrivals.inFront = null
        ListeningService.onScreen(connection, inFront = false)
        orientation.disable()
        camera.close()
        // Left or turned off: "Listen" stops (FS-28). "Keep listening" goes on, shown in the
        // notification shade, and goes off by itself when the phone's screen turns off (FS-39).
        ears.stop()
        super.onPause()
    }

    override fun onStop() {
        listening?.close()
        listening = null
        keeping?.close()
        keeping = null
        super.onStop()
    }

    override fun onDestroy() {
        if (::ears.isInitialized) ears.close()
        super.onDestroy()
    }

    // --- the screen

    private fun build(): View {
        preview = TextureView(this)
        cameraWord = TextView(this).apply {
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(0xB0, 0, 0, 0))
            setPadding(dp(16), dp(12), dp(16), dp(12))
            visibility = View.GONE
        }
        val cameraPart = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            contentDescription = "The camera's picture: touch it to send a photo to $connection"
            addView(preview, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(cameraWord, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            setOnClickListener { touchCamera() }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        talk = Button(this).apply {
            text = LISTEN
            isAllCaps = false
            textSize = 17f
            setOnClickListener { touchListen() }
            layoutParams = halfRow()
        }
        keep = Switch(this).apply {
            text = "Keep listening"
            textSize = 15f
            setPadding(dp(12), 0, 0, 0)
            setOnClickListener { touchKeep(isChecked) }
            layoutParams = halfRow()
        }
        status = TextView(this).apply {
            textSize = 14f
            maxLines = 3
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(4))
            addView(LinearLayout(this@ConversationActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addAll(talk, keep)
            })
            addView(status)
        }

        latestText = TextView(this).apply {
            textSize = 20f
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setTextIsSelectable(false)
        }
        latestScroll = ScrollView(this).apply {
            addView(latestText)
            visibility = View.GONE
        }
        latestImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener { touchLatest(openImage = true) }
        }
        // The X at the image's top left takes the image away, leaving the text (FS-33).
        val close = TextView(this).apply {
            text = "✕"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(0xB0, 0, 0, 0)) }
            contentDescription = "Take the image away"
            setOnClickListener { dropImage() }
        }
        latestImageBox = FrameLayout(this).apply {
            visibility = View.GONE
            addView(latestImage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(close, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(8), 0, 0) })
        }
        latestHint = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            text = "What $connection posts shows here."
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
        }
        val latestPart = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            contentDescription = "What $connection posted last: touch to stop the reading"
            addAll(latestImageBox, latestScroll, latestHint)
            setOnClickListener { touchLatest(openImage = false) }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        // A touch anywhere on the text stops the reading too, as the part around it does.
        latestText.setOnClickListener { touchLatest(openImage = false) }
        // A touch on a link opens it in the browser (FS-38); while the post is read, it stops the reading first (FS-25).
        latestText.touchLinks(first = { Arrivals.speaking.also { if (it) Arrivals.stopReading() } })

        mute = Switch(this).apply {
            text = "Mute"
            textSize = 15f
            setPadding(dp(12), 0, 0, 0)
            setOnClickListener { Arrivals.setMuted(isChecked) }
            layoutParams = halfRow()
        }
        // "Messages" takes the place "Listen" takes in the row above, so the two are of one size (FS-21).
        val messages = button("Messages") { startActivity(Intent(this@ConversationActivity, MessagesActivity::class.java).putExtra(CONNECTION, connection)) }.apply {
            textSize = 17f
            layoutParams = halfRow()
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(4))
            addAll(messages, mute)
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addAll(cameraPart, middle, divider(), latestPart, bottom)
        }
    }

    /** Half of a row of the screen: "Listen" and "Messages", each with its switch beside it. */
    private fun halfRow() = LinearLayout.LayoutParams(0, dp(64), 1f)

    private fun divider() = View(this).apply {
        setBackgroundColor(Color.rgb(0xC8, 0xCA, 0xD0))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
    }

    /** Reads what the conversation holds again: the latest post below, and all of it seen. */
    private fun refresh() {
        Panorama.inBackground({
            if (!Panorama.store.hasConversation(connection)) return@inBackground null
            // Open, so seen (FS-31).
            val last = Panorama.store.conversations().firstOrNull { it.first == connection }?.second ?: 0
            if (last > 0) Panorama.store.seen(connection, last)
            val shown = Arrivals.shownNow(connection) ?: return@inBackground null
            Triple(shown.first, shown.second, shown.first?.image?.let { picture(connection, it.digest, PICTURE_SIDE) })
        }) { got ->
            if (isDestroyed) return@inBackground
            val value = got.getOrNull()
            if (got.isSuccess && value == null) {
                say("$connection was removed, with its conversation.")
                return@inBackground finish()
            }
            val (image, text, bitmap) = value ?: return@inBackground
            drawLatest(image, text, bitmap)
        }
    }

    /** The latest image, if one is shown, and under it the latest text (FS-33). */
    private fun drawLatest(image: Entry?, text: Entry?, bitmap: Bitmap?) {
        latestShown = image
        val words = text?.text?.takeIf { it.isNotBlank() }
        val withImage = image != null
        latestHint.visibility = if (!withImage && words == null) View.VISIBLE else View.GONE

        latestImageBox.visibility = if (withImage) View.VISIBLE else View.GONE
        latestImage.setImageBitmap(if (withImage) bitmap else null)
        latestImage.contentDescription = if (withImage) "An image from $connection; touch to see it full screen" else null
        latestImageBox.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 2f)

        latestScroll.visibility = if (words != null) View.VISIBLE else View.GONE
        latestText.text = words?.let(::linked) ?: ""
        latestText.textSize = if (withImage) 17f else 20f
        // Under an image, the text takes a third of the part; alone, all of it.
        latestScroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, if (withImage) 1f else 3f)
        latestScroll.scrollTo(0, 0)
    }

    private fun touchLatest(openImage: Boolean) {
        if (Arrivals.speaking) return Arrivals.stopReading()
        val image = latestShown?.image ?: return
        if (openImage) startActivity(PictureActivity.intent(this, connection, image.digest))
    }

    private fun dropImage() {
        Panorama.inBackground({ Arrivals.dropImage(connection) }) { if (!isDestroyed) refresh() }
    }

    // --- the camera

    private fun drawCamera() {
        when {
            camera.allowed() -> cameraWord.visibility = View.GONE
            asked(Manifest.permission.CAMERA) -> cameraSays(CAMERA_NOT_ALLOWED, stays = true)
            else -> cameraSays("Touch to turn the camera on, and then touch its picture to send a photo to $connection.", stays = true)
        }
    }

    private fun cameraSays(word: String, stays: Boolean = true) {
        cameraWord.removeCallbacks(sentGone)
        cameraWord.text = word
        cameraWord.visibility = View.VISIBLE
        if (!stays) cameraWord.postDelayed(sentGone, SENT_MS)
    }

    private fun touchCamera() {
        if (!camera.allowed()) return askOrExplain(Manifest.permission.CAMERA, ASK_CAMERA)
        if (taking) return
        taking = true
        val turn = uprightTurn(camera.sensor, held)
        camera.take { jpeg ->
            if (jpeg == null) {
                taking = false
                if (!isDestroyed) cameraSays("No photo was taken: try again.", stays = false)
                return@take
            }
            cameraSays("Sending…", stays = true)
            Panorama.inBackground({
                val upright = BackCamera.upright(jpeg, turn) ?: throw IllegalStateException("the photo could not be read")
                Panorama.service.personPhoto(connection, upright)
            }) { got ->
                taking = false
                if (isDestroyed) return@inBackground
                got.onSuccess { cameraSays("Photo sent", stays = false) }
                    .onFailure { cameraSays("Not sent: ${it.message ?: it::class.simpleName}", stays = false) }
            }
        }
    }

    // --- the microphone

    private fun drawMicrophone() {
        if (!ears.allowed() && asked(Manifest.permission.RECORD_AUDIO)) earsSay(Ears.MICROPHONE_NOT_ALLOWED)
    }

    /** "Listen": listens until the first pause after something is said; touched again, stops and sends (FS-23). */
    private fun touchListen() {
        if (!ears.allowed()) return askOrExplain(Manifest.permission.RECORD_AUDIO, ASK_MICROPHONE)
        if (ears.listeningOnce) return ears.stopListening()
        if (ListeningService.listeningFor == connection) return earsSay("\"Keep listening\" is on: what you say is sent at each pause.")
        status.removeCallbacks(clear)
        if (ears.listen()) {
            talk.text = "Listening… touch to send"
            talk.isActivated = true
        }
    }

    /** "Listen" has stopped, whether or not something was sent. */
    private fun listenEnded() {
        if (isDestroyed) return
        talk.text = LISTEN
        talk.isActivated = false
    }

    private fun touchKeep(on: Boolean) {
        if (!on) {
            ListeningService.stop(this)
            return drawKeep()
        }
        if (!ears.allowed()) {
            keep.isChecked = false
            return askOrExplain(Manifest.permission.RECORD_AUDIO, ASK_MICROPHONE)
        }
        // "Listen" gives way, as before; the service listens from now on, here and away (FS-39).
        ears.stop()
        if (!ListeningService.start(this, connection)) earsSay("The phone would not let panorama listen: touch \"Keep listening\" again.")
        else earsSay(ListeningService.LISTENING, stays = true)
        drawKeep()
    }

    /** The switch says whether this conversation is listening; while it is, the screen stays on (FS-32). */
    private fun drawKeep() {
        val on = ListeningService.listeningFor == connection
        keep.isChecked = on
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (!on && status.text.toString() == ListeningService.LISTENING) status.text = ""
    }

    private fun showHearing(said: String) {
        if (isDestroyed) return
        if (said.isNotEmpty()) status.text = "Hearing: $said" else if (status.text.startsWith("Hearing")) status.text = ""
    }

    private fun sendSaid(text: String) {
        val problem = panorama.personTextProblem(text)
        if (problem != null) return earsSay("Not sent: $problem.")
        Panorama.inBackground({ Panorama.service.personAdds(connection, "voice", text) }) { got ->
            if (isDestroyed) return@inBackground
            got.onSuccess { earsSay("Sent: “$text”") }.onFailure { earsSay("Not sent: ${it.message ?: it::class.simpleName}") }
        }
    }

    private fun earsSay(word: String, stays: Boolean = false) {
        status.removeCallbacks(clear)
        status.text = word
        if (!stays) status.postDelayed(clear, SAID_MS)
    }

    // --- permissions, asked when first needed (FS-29)

    private fun asked(permission: String) = prefs.getBoolean("asked.$permission", false)

    private fun askOrExplain(permission: String, code: Int) {
        if (!asked(permission) || shouldShowRequestPermissionRationale(permission)) {
            prefs.edit().putBoolean("asked.$permission", true).apply()
            requestPermissions(arrayOf(permission), code)
        } else {
            explain(permission)
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun explain(permission: String) {
        if (permission == Manifest.permission.CAMERA) cameraSays(CAMERA_NOT_ALLOWED, stays = true) else earsSay(Ears.MICROPHONE_NOT_ALLOWED, stays = true)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            ASK_CAMERA -> if (granted) {
                cameraWord.visibility = View.GONE
                if (inFront) camera.open()
            } else {
                explain(Manifest.permission.CAMERA)
            }
            ASK_MICROPHONE -> if (granted) earsSay("The microphone is allowed: touch \"Listen\" to talk.") else explain(Manifest.permission.RECORD_AUDIO)
        }
    }

    companion object {
        const val CONNECTION = "connection"
        private const val ASK_CAMERA = 11
        private const val ASK_MICROPHONE = 12
        private const val SENT_MS = 1_500L
        private const val SAID_MS = 4_000L
        private const val PICTURE_SIDE = 1_600
        private const val LISTEN = "Listen"

        private const val CAMERA_NOT_ALLOWED =
            "The camera is not allowed. To allow it: Android's Settings › Apps › panorama › Permissions › Camera › Allow only while using the app. Touch here to open them."
    }
}
