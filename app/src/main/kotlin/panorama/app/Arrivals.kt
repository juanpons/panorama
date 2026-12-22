package panorama.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import panorama.Entry
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * What the app does with each post a connection adds, whether or not a screen is open:
 *
 * - **The latest post** (FS-33): for each conversation, the entry its screen's lower part
 *   shows, kept as its number in the app's preferences, under the conversation's id, so that a
 *   connection added again under a removed one's name starts with nothing: its latest image and
 *   its latest text, taken in order by [latestAfter]; the X takes the image away.
 * - **Reading aloud** (FS-25): a post with `speak` and a text is read in English by Android's
 *   text-to-speech, in parts it takes, unless "Mute" is on; its web addresses are left out, and
 *   a text of addresses alone is not read (FS-38). Who listens for speech is told
 *   when the phone starts and stops reading ([listenReading]), so that "Keep listening" does
 *   not send what the phone says (FS-32).
 * - **A notification** (FS-26) for a post whose conversation is not on screen ([inFront]),
 *   naming the connection with the start of the post; touching it opens the conversation's
 *   screen, above the main screen. Opening the conversation takes it away.
 *
 * Everything but speaking and notifying runs on [Panorama]'s worker.
 */
object Arrivals {
    private const val CHANNEL = "posts"
    private const val NOTIFICATION = 2
    private const val MUTE = "mute"
    private const val RETRY_MS = 500L

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var latest: SharedPreferences

    /** The connection whose conversation's screen, or Messages screen, is in front; null for none. */
    @Volatile var inFront: String? = null

    // --- reading aloud

    private var tts: TextToSpeech? = null
    private var ready = false
    private val waiting = mutableListOf<String>()
    private var next = 0L
    private val unfinished = HashSet<String>()
    /** Each part being read, by its utterance's id, while it may still be tried again once. */
    private val parts = HashMap<String, String>()
    private val reading = CopyOnWriteArrayList<(Boolean) -> Unit>()

    /** Whether the phone is reading a post aloud now. */
    var speaking = false
        private set

    fun start(app: Context) {
        context = app.applicationContext
        prefs = context.getSharedPreferences("panorama", Context.MODE_PRIVATE)
        latest = context.getSharedPreferences("latest", Context.MODE_PRIVATE)
        // The engine is started now, not by the first post: a post that started it was lost
        // (the run of app-2, "Found" 3).
        Panorama.onMain { if (tts == null) tts = engine() }
        Panorama.service.listenPosts { connection, seq -> Panorama.inBackground({ arrived(connection, seq) }) { got -> got.getOrNull()?.let { (entry, conversationShown) -> onMain(connection, entry, conversationShown) } } }
    }

    /** Whether "Mute" is on: no post is read aloud. */
    val muted: Boolean get() = prefs.getBoolean(MUTE, false)

    fun setMuted(on: Boolean) {
        prefs.edit().putBoolean(MUTE, on).apply()
        if (on) stopReading()
    }

    /** Calls `listener` on the main thread with true when the phone starts reading aloud, and false when it stops. */
    fun listenReading(listener: (Boolean) -> Unit): AutoCloseable {
        reading.add(listener)
        return AutoCloseable { reading.remove(listener) }
    }

    /** Says `text` aloud in English, as a post's text is read; not a post, and "Mute" is the caller's to look at. */
    fun sayAloud(text: String) = speak(text)

    /** Stops reading aloud, and drops what was still to be read. */
    fun stopReading() {
        waiting.clear()
        unfinished.clear()
        parts.clear()
        tts?.stop()
        setSpeaking(false)
    }

    // --- a post arrives

    /** On the worker: brings the latest post up to date, and gives the entry and whether its screen is in front. */
    private fun arrived(connection: String, seq: Long): Pair<Entry, Boolean>? {
        catchUp(connection)
        val entry = Panorama.store.entry(connection, seq) ?: return null
        return entry to (inFront == connection)
    }

    private fun onMain(connection: String, entry: Entry, onScreen: Boolean) {
        // Read without its web addresses; a text of addresses alone is not read (FS-38).
        val text = entry.text?.let(::spokenText)
        if (entry.speak && text != null && !muted && !entry.erased) speak(text)
        if (!onScreen && inFront != connection) notify(connection, entry)
    }

    // --- the latest post, on the worker

    /**
     * What the lower part of `connection`'s conversation's screen shows: the latest image shown,
     * and the latest text, each null for none; null altogether for no conversation. Takes first
     * any post it has not taken yet.
     */
    fun shownNow(connection: String): Pair<Entry?, Entry?>? {
        catchUp(connection)
        val id = Panorama.store.conversationId(connection) ?: return null
        val now = read(id)
        val get = { seq: Long -> seq.takeIf { it > 0 }?.let { Panorama.store.entry(connection, it) }?.takeIf { !it.erased } }
        return get(now.image) to get(now.text)
    }

    /** The X at the image's top left: the image goes, and the text stays (FS-33). */
    fun dropImage(connection: String) {
        catchUp(connection)
        val id = Panorama.store.conversationId(connection) ?: return
        latest.edit().putLong("$id.image", 0).commit()
    }

    private fun read(id: String) = Latest(latest.getLong("$id.image", 0), latest.getLong("$id.text", 0))

    @Synchronized
    private fun catchUp(connection: String) {
        val id = Panorama.store.conversationId(connection) ?: return
        val upTo = latest.getLong("$id.upTo", 0)
        val posts = Panorama.store.entries(connection, upTo)
        if (posts.isEmpty()) return
        val now = posts.fold(read(id), ::latestAfter)
        latest.edit()
            .remove("$id.shown")
            .putLong("$id.upTo", posts.last().seq)
            .putLong("$id.image", now.image)
            .putLong("$id.text", now.text)
            .commit()
        forgetRemoved()
    }

    /** What is kept for a conversation that has ended goes with it. */
    private fun forgetRemoved() {
        val ids = Panorama.store.connections().mapNotNull { Panorama.store.conversationId(it) }.toSet()
        val gone = latest.all.keys.filter { it.substringBefore('.') !in ids }
        if (gone.isNotEmpty()) latest.edit().apply { gone.forEach { remove(it) } }.commit()
    }

    // --- speaking, on the main thread

    private fun speak(text: String) {
        if (tts == null) tts = engine()
        if (ready) say(text) else waiting += text
    }

    /** Android's text-to-speech, in English; what arrives before it is ready waits for it. */
    private fun engine(): TextToSpeech {
        val made = TextToSpeech(context) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.language = Locale.US
                waiting.toList().also { waiting.clear() }.forEach(::say)
            } else {
                // No engine: nothing is read, and the next post tries again.
                waiting.clear()
                tts?.shutdown()
                tts = null
            }
        }
        made.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        made.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Panorama.onMain { setSpeaking(true) }

            override fun onDone(utteranceId: String) = finished(utteranceId)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) = failed(utteranceId)

            override fun onError(utteranceId: String, errorCode: Int) = failed(utteranceId)

            override fun onStop(utteranceId: String, interrupted: Boolean) = finished(utteranceId)
        })
        return made
    }

    private fun say(text: String) {
        val max = minOf(TextToSpeech.getMaxSpeechInputLength(), 3_900)
        for (part in spokenParts(text, max)) sayPart(part, retry = true)
        if (unfinished.isNotEmpty()) setSpeaking(true)
    }

    /** Queues one part; one the engine refuses or fails is tried once more, after a moment. */
    private fun sayPart(part: String, retry: Boolean) {
        val engine = tts ?: return
        val id = "post-${next++}"
        unfinished += id
        if (retry) parts[id] = part
        if (engine.speak(part, TextToSpeech.QUEUE_ADD, Bundle(), id) != TextToSpeech.SUCCESS) failed(id)
    }

    private fun finished(id: String) = Panorama.onMain {
        parts.remove(id)
        unfinished.remove(id)
        if (unfinished.isEmpty()) setSpeaking(false)
    }

    /** A part that was not read: tried once more, unless reading was stopped meanwhile. */
    private fun failed(id: String) = Panorama.onMain {
        val part = parts.remove(id)
        val again = part != null && id in unfinished && !muted
        if (!again) {
            unfinished.remove(id)
            if (unfinished.isEmpty()) setSpeaking(false)
            return@onMain
        }
        // Still unfinished meanwhile, so that "Keep listening" stays hushed.
        Panorama.onMainLater(RETRY_MS) {
            val stopped = id !in unfinished || muted
            unfinished.remove(id)
            if (!stopped) sayPart(part!!, retry = false)
            if (unfinished.isEmpty()) setSpeaking(false)
        }
    }

    private fun setSpeaking(now: Boolean) {
        if (speaking == now) return
        speaking = now
        for (listener in reading) runCatching { listener(now) }
    }

    // --- notifying, on the main thread

    private fun notify(connection: String, entry: Entry) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Posts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A connection posted while its conversation was not on screen"
            },
        )
        val open = PendingIntent.getActivities(
            context, connection.hashCode(),
            arrayOf(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                Intent(context, ConversationActivity::class.java).putExtra(ConversationActivity.CONNECTION, connection),
            ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val start = startOf(entry)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_serving)
            .setContentTitle(connection)
            .setContentText(start)
            .setStyle(Notification.BigTextStyle().bigText(start))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setShowWhen(true)
            .build()
        runCatching { manager.notify(connection, NOTIFICATION, notification) }
    }

    /** Takes away the notification of `connection`'s posts: its conversation is on screen, or gone. */
    fun clearNotification(connection: String) {
        context.getSystemService(NotificationManager::class.java).cancel(connection, NOTIFICATION)
    }
}
