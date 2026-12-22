package panorama.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import java.time.LocalDate
import java.time.ZoneId

/**
 * The main screen, shaped as a messaging app's (FS-31, FS-19): every connection by name, the
 * one with the newest entry first, each with the start of that entry and its time, and marked
 * with how many of its entries the person has not seen. Touching one opens its conversation;
 * holding one offers to remove it, which asks first. "Add connection" adds one.
 *
 * Above the list: serving, switched on and off, with the addresses connections reach (FS-20),
 * a word when the person's side is on for a test (FS-18), and "Mute" (FS-25).
 */
class MainActivity : Activity() {
    private lateinit var content: LinearLayout
    private var listening: AutoCloseable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = column()
        // The title is drawn on the screen itself, as drome's is (FS-37), in place of the bar's.
        actionBar?.hide()
        show(content)
    }

    override fun onStart() {
        super.onStart()
        listening = Panorama.service.listen { Panorama.onMain { if (!isDestroyed) refresh() } }
        refresh()
    }

    override fun onStop() {
        listening?.close()
        listening = null
        super.onStop()
    }

    /** Builds the screen again from what the store holds now. */
    private fun refresh() {
        Panorama.inBackground({
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            Panorama.store.overview().map { listed(it, zone, today) } to Panorama.endpoints()
        }) { got ->
            if (isDestroyed) return@inBackground
            val (listed, endpoints) = got.getOrElse { emptyList<Listed>() to emptyList() }
            draw(listed, endpoints)
        }
    }

    private fun draw(listed: List<Listed>, endpoints: List<String>) {
        content.removeAllViews()
        content.addView(title())

        if (Panorama.personSideOn) {
            content.addView(
                label("Person's side for tests is on: a test may erase every connection, conversation and photo panorama holds.", 15f, bold = true).apply {
                    setBackgroundColor(Color.rgb(0xB0, 0x3A, 0x2E))
                    setTextColor(Color.WHITE)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
                },
            )
        }

        val serving = Switch(this).apply {
            text = "Serving"
            textSize = 18f
            isChecked = Panorama.wantsServing
            setPadding(0, dp(8), 0, dp(8))
            setOnClickListener { switchServing(isChecked) }
        }
        content.addView(serving)
        when {
            !Panorama.wantsServing -> content.addView(label("Connections cannot reach panorama while serving is off.", 14f))
            Panorama.problem != null -> content.addView(label(Panorama.problem!!, 14f))
            endpoints.isEmpty() -> content.addView(label("The phone has no network that connections reach.", 14f))
            else -> {
                content.addView(label(if (Panorama.serving) "Connections reach panorama at:" else "Starting, at:", 14f))
                endpoints.forEach { content.addView(copyable(it)) }
            }
        }
        if (Panorama.wantsServing && !leftOutOfBatteryOptimisation()) {
            content.addView(label("Android may stop panorama serving while the screen is off.", 14f))
            content.addView(button("Leave panorama out of battery optimisation") { askBattery() })
        }

        content.addView(
            Switch(this).apply {
                text = "Mute: posts are not read aloud"
                textSize = 15f
                isChecked = Arrivals.muted
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { Arrivals.setMuted(isChecked) }
            },
        )

        content.addView(label("Connections", 18f, bold = true).apply { setPadding(0, dp(16), 0, dp(4)) })
        if (listed.isEmpty()) {
            content.addView(
                label(
                    "No connection yet. Touch \"Add connection\" and give it a name: panorama shows the token, once, " +
                        "with the address a program such as Claude Code or a drome job uses to reach this phone.",
                    14f,
                ),
            )
        }
        listed.forEach { content.addView(row(it)) }
        if (listed.isNotEmpty()) content.addView(label("Hold a connection to remove it.", 12f).apply { setTextColor(Color.GRAY) })

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(16), 0, 0) }
        buttons.addAll(
            button("Add connection") { startActivity(Intent(this, AddConnectionActivity::class.java)) },
            button("Settings") { startActivity(Intent(this, SettingsActivity::class.java)) },
        )
        content.addView(buttons)
    }

    /**
     * The title, as drome's (FS-37): panorama's icon, then PANORAMA in capitals in drome's
     * terracotta and drome's face, over a rule of the same colour, as drome's title has.
     */
    private fun title(): LinearLayout {
        val icon = ImageView(this).apply {
            setImageDrawable(getDrawable(R.mipmap.ic_launcher))
            contentDescription = null
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(12) }
        }
        val word = TextView(this).apply {
            text = "PANORAMA"
            textSize = 32f
            letterSpacing = 0.08f
            includeFontPadding = false
            setTextColor(TERRACOTTA)
            typeface = titleFace(this@MainActivity)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addAll(icon, word)
        }
        val rule = android.view.View(this).apply {
            setBackgroundColor(TERRACOTTA)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(3)).apply { topMargin = dp(6) }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(8))
            contentDescription = "panorama"
            addAll(row, rule)
        }
    }

    /** One connection as [connectionRow] draws it: touched, its conversation opens; held, it may be removed. */
    private fun row(item: Listed) = connectionRow(item).apply {
        isLongClickable = true
        setOnClickListener {
            startActivity(Intent(this@MainActivity, ConversationActivity::class.java).putExtra(ConversationActivity.CONNECTION, item.connection))
        }
        setOnLongClickListener { remove(item.connection); true }
    }

    /** Removes the connection and everything of it (FS-19, FS-3), once the person confirms. */
    private fun remove(connection: String) {
        AlertDialog.Builder(this)
            .setTitle("Remove $connection?")
            .setMessage(
                "Its messages and photos go with it, from this phone, for good, and its token stops working at once. " +
                    "A connection added again as $connection starts an empty conversation.",
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Remove") { _, _ ->
                Panorama.inBackground({ Panorama.service.removeConnection(connection) }) { got ->
                    Arrivals.clearNotification(connection)
                    // Removed, it is listened for no more (FS-3, FS-39).
                    if (got.isSuccess && ListeningService.listeningFor == connection) ListeningService.stop(applicationContext)
                    if (isDestroyed) return@inBackground
                    got.onFailure { say(it.message ?: "$connection could not be removed") }
                    refresh()
                }
            }
            .show()
    }

    private fun switchServing(on: Boolean) {
        Panorama.setServing(on)
        if (!on) return
        // Asked for only now, when serving first needs it (FS-29).
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), ASK_NOTIFICATIONS)
        } else {
            askBatteryLater()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != ASK_NOTIFICATIONS) return
        // The notification posted before it was allowed is posted again, to be seen.
        ServingService.refresh(this)
        askBatteryLater()
    }

    private fun leftOutOfBatteryOptimisation() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    /**
     * Serving switched on asks to be left out of battery optimisation, while panorama is not
     * (FS-20): each time, not once ever, and a moment later, once the screen is in front again
     * after the question of notifications.
     */
    private fun askBatteryLater() {
        content.postDelayed({ if (!isDestroyed && Panorama.wantsServing) askBattery() }, 400)
    }

    private fun askBattery() {
        if (leftOutOfBatteryOptimisation()) return
        runCatching {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }

    private companion object {
        const val ASK_NOTIFICATIONS = 1

        /** drome's terracotta, the colour its title gives its icon (FS-35, FS-37). */
        val TERRACOTTA = Color.rgb(0xD4, 0x59, 0x29)
    }
}
