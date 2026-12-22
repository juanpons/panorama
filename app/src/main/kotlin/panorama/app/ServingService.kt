package panorama.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/**
 * Serving, while the app is not on screen (FS-20): a foreground service, so that Android keeps
 * it, with its notification saying where panorama serves. It holds the processor and the
 * Wi-Fi awake while it runs, so that a connection is answered with the screen off.
 *
 * **The notification follows the network** (FS-20; issue #7): it says the address connections
 * reach at that moment, and is drawn again when the phone's networks change. Android says when
 * a network comes, goes or changes its addresses; and since an address may be given a moment
 * after Android says so, the addresses are also looked at every [LOOK_MS] while serving, and the
 * notification drawn again whenever they differ from those it shows. The main screen is told
 * too.
 */
class ServingService : android.app.Service() {
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private val main = Handler(Looper.getMainLooper())

    /** The endpoints the notification shows; null before it is drawn with them. */
    private var shownEndpoints: List<String>? = null
    private var shownProblem: String? = null

    private val look = object : Runnable {
        override fun run() {
            redrawIfChanged()
            main.postDelayed(this, LOOK_MS)
        }
    }

    private val networks = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = networkChanged()
        override fun onLost(network: Network) = networkChanged()
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = networkChanged()
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = networkChanged()
    }
    private var watching = false

    /** Whether Android was told this service is in the foreground: a redraw then only replaces the notification. */
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android asks a service it was told to start in the foreground to say so at once.
        notify(starting = !Panorama.serving)
        if (!Panorama.wantsServing) {
            stopSelf()
            return START_NOT_STICKY
        }
        hold()
        watch()
        Panorama.inBackground({ Panorama.serve() }) { if (Panorama.wantsServing) notify(starting = false) }
        return START_STICKY
    }

    override fun onDestroy() {
        foreground = false
        unwatch()
        release()
        Panorama.inBackground({ Panorama.stopServing() })
        super.onDestroy()
    }

    /** Called on Android's own thread: the addresses are looked at on the main one, now and a little later. */
    private fun networkChanged() {
        main.post { redrawIfChanged() }
        main.postDelayed({ redrawIfChanged() }, 1_500)
    }

    /** Draws the notification again, and tells the screens, when the addresses are not those it shows. */
    private fun redrawIfChanged() {
        if (!Panorama.wantsServing || !Panorama.serving) return
        if (Panorama.endpoints() == shownEndpoints && Panorama.problem == shownProblem) return
        notify(starting = false, redraw = true)
        Panorama.service.changed()
    }

    private fun watch() {
        if (watching) return
        watching = true
        // Every network, not only the default one: Wi-Fi with no internet is still where connections at home reach.
        val every = NetworkRequest.Builder().clearCapabilities().build()
        runCatching { getSystemService(ConnectivityManager::class.java).registerNetworkCallback(every, networks) }
        main.postDelayed(look, LOOK_MS)
    }

    private fun unwatch() {
        if (!watching) return
        watching = false
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networks) }
        main.removeCallbacksAndMessages(null)
    }

    private fun notify(starting: Boolean, redraw: Boolean = false) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Serving", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Says that panorama serves, and where connections reach it"
                setShowBadge(false)
            },
        )
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val endpoints = Panorama.endpoints()
        val problem = Panorama.problem
        val text = notificationText(starting, problem, endpoints)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_serving)
            .setContentTitle("panorama serves")
            // A group of its own, so that Android does not bundle "Keep listening" into it (FS-39).
            .setGroup("panorama.serving")
            .setSortKey("1")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(if (endpoints.size > 1 && !starting && problem == null) "At ${endpoints.joinToString("\n")}" else text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
        if (redraw && foreground) {
            manager.notify(NOTIFICATION, notification)
        } else if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION, notification)
        }
        foreground = true
        if (!starting) {
            shownEndpoints = endpoints
            shownProblem = problem
        }
    }

    @Suppress("DEPRECATION")
    private fun hold() {
        if (wake == null) {
            wake = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "panorama:serving")
                .apply { setReferenceCounted(false); acquire() }
        }
        if (wifi == null) {
            // The high-performance mode is the one that holds with the screen off; its
            // successor, low latency, holds only while the app is in front.
            wifi = getSystemService(WifiManager::class.java)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "panorama:serving")
                .apply { setReferenceCounted(false); acquire() }
        }
    }

    private fun release() {
        runCatching { wake?.release() }
        runCatching { wifi?.release() }
        wake = null
        wifi = null
    }

    companion object {
        const val CHANNEL = "serving"
        const val NOTIFICATION = 1

        /** How often the addresses are looked at while serving, in milliseconds: within FS-20's 10 seconds. */
        const val LOOK_MS = 4_000L

        /** Says again where panorama serves: after the person allows notifications. */
        fun refresh(context: Context) {
            if (Panorama.wantsServing) context.startForegroundService(Intent(context, ServingService::class.java))
        }
    }
}

/** What the serving notification says: starting, why it cannot serve, that no network is reached, or the address. */
fun notificationText(starting: Boolean, problem: String?, endpoints: List<String>): String = when {
    starting -> "Starting"
    problem != null -> problem
    endpoints.isEmpty() -> "No network: connections cannot reach the phone"
    else -> "At ${endpoints.first()}"
}

/** Serving resumes after the phone restarts and is unlocked, and after the app is updated (FS-20). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (Panorama.wantsServing) context.startForegroundService(Intent(context, ServingService::class.java))
    }
}
