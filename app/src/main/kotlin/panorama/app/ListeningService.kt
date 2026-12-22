package panorama.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import android.widget.RemoteViews
import java.util.concurrent.CopyOnWriteArrayList

/**
 * "Keep listening" (FS-32, FS-39): a foreground service of type `microphone`, so that it goes on
 * listening for its conversation while another app, Android's home screen or another of
 * panorama's screens is in front. Android allows it the microphone only because it is started
 * from the conversation's screen, while that screen is in front.
 *
 * - **What is said** at each pause is added to the conversation as an entry of kind `voice`,
 *   at once ([Ears], in its keeping mode). While the phone reads a post aloud it does not
 *   listen, so nothing the phone says is sent ([Arrivals.listenReading]).
 * - **Android's notification shade says so**, naming the connection, with a "Stop" that
 *   switches it off ([StopListening]). Touching the notification opens the conversation's
 *   screen.
 *   The notification is on a channel and in a group of its own, so that Android does not
 *   bundle it with "panorama serves", and its collapsed view holds the "Stop" itself, so that
 *   it is touched without expanding anything.
 * - **It stops** at that "Stop", when it is switched off on the conversation's screen, when
 *   another conversation's screen opens ([stop], called by that screen), when the phone's
 *   screen turns off, and when its connection is removed or it cannot listen.
 * - **It stops by itself** away from its conversation's screen ([onScreen]) after one minute in
 *   which nothing was sent and no post was read aloud ([Quiet]), and then says "panorama
 *   stopped listening" aloud, unless "Mute" is on.
 *
 * The conversation's screen shows its switch from [listeningFor], and what is heard and sent
 * through [watch].
 */
class ListeningService : android.app.Service() {
    private var ears: Ears? = null
    private var connection: String? = null
    private var reading: AutoCloseable? = null
    private var screenWatched = false
    private val quiet = Quiet()
    private val look = object : Runnable {
        override fun run() {
            if (listeningFor == null) return
            val away = onScreen != connection
            if (quiet.tick(SystemClock.elapsedRealtime(), away, Arrivals.speaking)) return quietTooLong()
            Panorama.later(Quiet.LOOK_MS, this)
        }
    }
    private var looking = false

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // The phone's screen turned off: "Keep listening" goes off (FS-32, FS-39).
            if (intent.action == Intent.ACTION_SCREEN_OFF) finish()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val asked = intent?.getStringExtra(CONNECTION)
        // Android asks a service started in the foreground to say so at once, even one that then stops.
        val shown = runCatching { foreground(asked ?: connection ?: "") }.isSuccess
        if (asked == null || !shown || !allowed()) {
            finish()
            return START_NOT_STICKY
        }
        if (asked != connection) {
            ears?.keep(false)
            connection = asked
        }
        listeningFor = asked
        watchScreen()
        if (reading == null) reading = Arrivals.listenReading { now -> if (now) ears?.hush() else ears?.unhush() }
        val ears = ears ?: Ears(
            this,
            heard = ::send,
            hearing = { said -> tell { it.hearing(said) } },
            problem = ::problem,
        ).also { ears = it }
        if (Arrivals.speaking) ears.hush()
        if (!ears.keep(true)) {
            finish()
            return START_NOT_STICKY
        }
        if (!looking) {
            looking = true
            Panorama.later(Quiet.LOOK_MS, look)
        }
        tell { it.says(LISTENING, stays = true) }
        tell { it.changed() }
        // Not restarted by Android: the microphone is opened again only by the person (FS-28).
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Panorama.cancel(look)
        looking = false
        reading?.close()
        reading = null
        if (screenWatched) runCatching { unregisterReceiver(screenOff) }
        screenWatched = false
        ears?.close()
        ears = null
        connection = null
        listeningFor = null
        tell { it.hearing("") }
        tell { it.changed() }
        super.onDestroy()
    }

    /** A minute quiet away from its screen: it stops, and says so aloud unless "Mute" is on (FS-39). */
    private fun quietTooLong() {
        looking = false
        finish()
        tell { it.says(STOPPED_QUIET, stays = true) }
        if (!Arrivals.muted) Arrivals.sayAloud(STOPPED_ALOUD)
    }

    private fun allowed() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Stops listening, and the service with it. */
    private fun finish() {
        ears?.keep(false)
        listeningFor = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        tell { it.changed() }
    }

    private fun watchScreen() {
        if (screenWatched) return
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
        screenWatched = true
    }

    /** Why the phone cannot listen: said on the screen; and when it has stopped listening, the service stops. */
    private fun problem(word: String) {
        tell { it.says(word, stays = true) }
        Panorama.onMain { if (ears?.keeping != true && listeningFor != null) finish() }
    }

    /** What was said at a pause, sent to the conversation as an entry of kind `voice` (FS-32). */
    private fun send(text: String) {
        val to = connection ?: return
        val problem = panorama.personTextProblem(text)
        if (problem != null) return tell { it.says("Not sent: $problem.", stays = false) }
        Panorama.inBackground({
            runCatching { Panorama.service.personAdds(to, "voice", text) }.onFailure { failure ->
                // Its connection was removed: nothing more is listened for it.
                if (!Panorama.store.hasConversation(to)) throw Gone(failure)
            }.getOrThrow()
        }) { got ->
            got.onSuccess {
                quiet.sent(SystemClock.elapsedRealtime())
                tell { it.says("Sent: “$text”", stays = false) }
            }
                .onFailure { failure ->
                    val why = (failure as? Gone)?.cause ?: failure
                    tell { it.says("Not sent: ${why.message ?: why::class.simpleName}", stays = false) }
                    if (failure is Gone && connection == to) finish()
                }
        }
    }

    private class Gone(cause: Throwable) : Exception(cause)

    /** The notification of a foreground service of type `microphone`, naming the connection, with "Stop" (FS-39). */
    private fun foreground(connection: String) {
        val manager = getSystemService(NotificationManager::class.java)
        // The first channel was of low importance, which ColorOS showed folded into "panorama
        // serves", with no "Stop" (the run of listen-share, "Found" 1). Its importance cannot be
        // raised, so this is a new one, which makes no sound.
        runCatching { manager.deleteNotificationChannel(OLD_CHANNEL) }
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Keep listening", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Says that panorama is listening for a connection, with a Stop"
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
            },
        )
        val open = PendingIntent.getActivities(
            this, connection.hashCode(),
            arrayOf(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                Intent(this, ConversationActivity::class.java).putExtra(ConversationActivity.CONNECTION, connection),
            ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getBroadcast(
            this, 0,
            Intent(this, StopListening::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Collapsed as expanded, the "Stop" is in the view itself, not only among the actions,
        // which a shade shows only once the notification is expanded.
        val view = RemoteViews(packageName, R.layout.listening_notification).apply {
            setTextViewText(R.id.listening_title, listeningTitle(connection))
            setTextViewText(R.id.listening_text, listeningText(connection))
            setOnClickPendingIntent(R.id.listening_stop, stop)
        }
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_serving)
            .setContentTitle(listeningTitle(connection))
            .setContentText(listeningText(connection))
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(view)
            .setCustomBigContentView(view)
            .setCustomHeadsUpContentView(view)
            .setGroup(GROUP)
            .setSortKey("0")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
        startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
    }

    /** What the conversation's screen is told while "Keep listening" runs. */
    interface Watcher {
        /** What is being heard so far, or "" when nothing is. */
        fun hearing(said: String)

        /** A word for the screen: what was sent, or why nothing was; `stays` when it is not taken away after a moment. */
        fun says(word: String, stays: Boolean)

        /** "Keep listening" went on or off, or to another conversation. */
        fun changed()
    }

    companion object {
        private const val OLD_CHANNEL = "listening"
        private const val CHANNEL = "listening-stop"
        /** A group of its own: Android bundles an app's notifications that are in none. */
        const val GROUP = "panorama.listening"
        private const val NOTIFICATION = 3
        private const val CONNECTION = "connection"
        const val LISTENING = "Listening: what you say is sent each time you stop."
        const val STOPPED_QUIET = "\"Keep listening\" stopped: nothing was said for a minute."
        const val STOPPED_ALOUD = "panorama stopped listening"

        /** The connection whose conversation's screen is in front; null for none ([onScreen]). */
        @Volatile var onScreen: String? = null
            private set

        /** A conversation's screen came to the front, or left it: away from it, "Keep listening" may stop by itself. */
        fun onScreen(connection: String, inFront: Boolean) {
            if (inFront) onScreen = connection else if (onScreen == connection) onScreen = null
        }

        private val watchers = CopyOnWriteArrayList<Watcher>()

        /** The connection "Keep listening" listens for; null while it is off. */
        @Volatile var listeningFor: String? = null
            private set

        /** Switches "Keep listening" on for `connection`, from its conversation's screen, in front; false when Android refuses. */
        fun start(context: Context, connection: String): Boolean {
            listeningFor = connection
            val started = runCatching {
                context.startForegroundService(Intent(context, ListeningService::class.java).putExtra(CONNECTION, connection))
            }.isSuccess
            if (!started) listeningFor = null
            return started
        }

        /** Switches "Keep listening" off, wherever it listens. */
        fun stop(context: Context) {
            if (listeningFor == null) return
            listeningFor = null
            context.stopService(Intent(context, ListeningService::class.java))
            tell { it.changed() }
        }

        /** Calls `watcher` on the main thread for what "Keep listening" hears and does, until closed. */
        fun watch(watcher: Watcher): AutoCloseable {
            watchers.add(watcher)
            return AutoCloseable { watchers.remove(watcher) }
        }

        private fun tell(what: (Watcher) -> Unit) = Panorama.onMain { for (w in watchers) runCatching { what(w) } }
    }
}

/** The shade's "Stop" (FS-39): "Keep listening" goes off. */
class StopListening : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = ListeningService.stop(context)
}

/** The title of the notification while "Keep listening" listens away from its screen (FS-39). */
fun listeningTitle(connection: String) = "Listening for $connection"

fun listeningText(connection: String) = "What you say is sent to $connection each time you stop."
