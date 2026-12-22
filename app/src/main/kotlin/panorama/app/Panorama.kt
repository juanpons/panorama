package panorama.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import panorama.Http
import panorama.Service
import panorama.Store
import java.io.File
import java.util.concurrent.Executors

/** Opens what the app holds when its process starts, before any screen, service or receiver. */
class PanoramaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Panorama.open(this)
        Arrivals.start(this)
    }
}

/**
 * The app's one panorama: core's [Store], [Service] and [Http] on the phone, with Android's
 * [AndroidSql] and [AndroidPictures], and what the person has switched on.
 *
 * - **The state directory** is `state` in the app's own files, which no other app reads. It
 *   holds what `panorama serve`'s does: tokens as their SHA-256, never a token (FS-2).
 * - **Serving** (FS-17, FS-20) is the connections' address on every interface of the phone at
 *   [CONNECTION_PORT], answered while [ServingService] runs.
 * - **The person's side** (FS-18) is answered only while the setting "Person's side for tests"
 *   is on, and then at the phone's loopback alone, at [PERSON_PORT]. The person's token is
 *   made when it is switched on, and each time the app's process starts with it on; it is held
 *   in this process alone, to be shown by the setting, and a new one replaces it when the
 *   setting is switched off, so that the one shown is refused from then on.
 */
object Panorama {
    /** The port connections reach the phone at. */
    const val CONNECTION_PORT = 8770

    /** The port of the person's side, on the phone's loopback, while it is on for a test. */
    const val PERSON_PORT = 8771

    private const val SERVING = "serving"
    private const val PERSON_SIDE = "personSide"
    private const val LAST_CONNECTION = "lastOpened.connection"
    private const val LAST_ID = "lastOpened.id"

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    lateinit var store: Store
        private set
    lateinit var service: Service
        private set
    private lateinit var http: Http

    /** One thread for what the screens ask of the store, so that none is done on theirs. */
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "panorama-work") }
    private val main = Handler(Looper.getMainLooper())

    private var connections: Http.Listening? = null
    private var person: Http.Listening? = null

    /** Why serving could not start, the last time it was tried; null when it did. */
    @Volatile var problem: String? = null
        private set

    /** The person's token, while the person's side is on; never written anywhere. */
    @Volatile var personToken: String? = null
        private set

    @Synchronized
    fun open(app: Context) {
        if (::store.isInitialized) return
        context = app.applicationContext
        prefs = context.getSharedPreferences("panorama", Context.MODE_PRIVATE)
        val dir = File(context.filesDir, "state").apply { mkdirs() }
        store = Store(AndroidSql(File(dir, "panorama.db")), dir)
        // What a process that was killed left half received.
        store.sweep()
        service = Service(store, AndroidPictures())
        http = Http(store, service)
        if (personSideOn) personToken = store.newPersonToken()
    }

    // --- what the person switched on

    /** Whether the person has switched serving on: it then resumes after a restart. */
    val wantsServing: Boolean get() = prefs.getBoolean(SERVING, false)

    /** Whether the setting "Person's side for tests" is on (FS-18). */
    val personSideOn: Boolean get() = prefs.getBoolean(PERSON_SIDE, false)

    /** Whether the connections' address is answered now. */
    val serving: Boolean get() = connections != null

    /** Switches serving on or off: [ServingService] is started, or stopped. */
    fun setServing(on: Boolean) {
        prefs.edit().putBoolean(SERVING, on).apply()
        val intent = Intent(context, ServingService::class.java)
        if (on) context.startForegroundService(intent) else context.stopService(intent)
        service.changed()
    }

    /** Switches the person's side on, with a new token, or off, its token then refused. */
    fun setPersonSide(on: Boolean, then: () -> Unit) {
        prefs.edit().putBoolean(PERSON_SIDE, on).apply()
        inBackground({
            val token = store.newPersonToken()
            personToken = if (on) token else null
            if (serving) serve()
        }) { then() }
    }

    // --- the conversation opened last, where a share goes (FS-40)

    /**
     * The conversation whose screen was in front last, kept in the preferences so that it is
     * remembered when panorama restarts: its connection and its conversation's id, which a
     * connection of the same name added later does not share. Null before any was opened.
     */
    val lastOpened: Opened?
        get() {
            val connection = prefs.getString(LAST_CONNECTION, null) ?: return null
            val id = prefs.getString(LAST_ID, null) ?: return null
            return Opened(connection, id)
        }

    /** `connection`'s conversation's screen is in front: a share goes there from now on (FS-40). */
    fun opened(connection: String) {
        inBackground({ store.conversationId(connection) }) { got ->
            val id = got.getOrNull() ?: return@inBackground
            prefs.edit().putString(LAST_CONNECTION, connection).putString(LAST_ID, id).apply()
        }
    }

    // --- serving, run by ServingService on the worker

    /** Answers at the connections' address and, where it is on, at the person's side. */
    @Synchronized
    fun serve() {
        problem = null
        try {
            if (connections == null) connections = http.serveConnections("0.0.0.0", CONNECTION_PORT)
            if (personSideOn) {
                if (person == null) person = http.servePerson("127.0.0.1", PERSON_PORT)
            } else {
                person?.close()
                person = null
            }
        } catch (e: Exception) {
            problem = "panorama could not listen at port $CONNECTION_PORT or $PERSON_PORT: ${e.message ?: e::class.simpleName}"
        }
        service.changed()
    }

    /** Answers nowhere. */
    @Synchronized
    fun stopServing() {
        person?.close()
        person = null
        connections?.close()
        connections = null
        service.changed()
    }

    /** The endpoints connections reach the phone at, best first. */
    fun endpoints(): List<String> = Addresses.found().map { Addresses.endpoint(it, CONNECTION_PORT) }

    // --- work off the screens' thread

    /** Runs `work` on the worker, then `then` with what it gave on the main thread. */
    fun <T> inBackground(work: () -> T, then: (Result<T>) -> Unit = {}) {
        worker.execute {
            val got = runCatching(work)
            main.post { then(got) }
        }
    }

    /** Runs `body` on the main thread. */
    fun onMain(body: () -> Unit) {
        main.post(body)
    }

    /** Runs `body` on the main thread, `delay` milliseconds from now. */
    fun onMainLater(delay: Long, body: () -> Unit) {
        main.postDelayed(body, delay)
    }

    /** Runs `body` on the main thread, `delay` milliseconds from now, until [cancel]led. */
    fun later(delay: Long, body: Runnable) {
        main.postDelayed(body, delay)
    }

    /** Drops `body` where it waits to run on the main thread. */
    fun cancel(body: Runnable) {
        main.removeCallbacks(body)
    }
}
