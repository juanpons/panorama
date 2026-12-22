package panorama.app

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.Switch

/**
 * The settings. "Permissions and notifications" opens Android's own page for panorama, where
 * its camera, microphone and notification permissions and its battery use are changed (FS-36).
 * Then "Person's side for tests" (FS-18), off when the app is installed.
 * Switching it on asks first, saying that a test may erase everything the app holds; while it
 * is on, the person's side is answered at the phone's loopback alone, and its token is shown
 * here as text that can be copied.
 */
class SettingsActivity : Screen() {
    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = column()
        show(content)
    }

    override fun onStart() {
        super.onStart()
        draw()
    }

    override fun onStop() {
        content.removeAllViews()
        super.onStop()
    }

    private fun draw() {
        content.removeAllViews()
        val on = Panorama.personSideOn
        val switch = Switch(this).apply {
            text = "Person's side for tests"
            textSize = 18f
            isChecked = on
            setPadding(0, dp(8), 0, dp(8))
            setOnClickListener {
                if (isChecked) {
                    // Not on until the person confirms.
                    isChecked = false
                    confirm()
                } else {
                    Panorama.setPersonSide(false) { if (!isDestroyed) draw() }
                }
            }
        }
        content.addAll(
            button("Permissions and notifications") {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            },
            label("Android's page for panorama: its camera, microphone and notifications, and its battery use.", 14f),
            switch,
            label(
                "For a test of the app from a computer over USB: the person's side of part 1, answered at the phone's own loopback, " +
                    "${LOOPBACK}:${Panorama.PERSON_PORT}, and nowhere on the network.",
                14f,
            ),
        )
        if (!on) return
        val token = Panorama.personToken
        content.addAll(
            label("The person's token", 16f, bold = true).apply { setPadding(0, dp(16), 0, dp(4)) },
            copyable(token ?: "Being made…"),
        )
        if (token != null) content.addView(button("Copy the token") { copy("panorama person's token", token, secret = true) })
        content.addAll(
            label("Reach it from the computer with:", 14f),
            copyable("adb forward tcp:${Panorama.PERSON_PORT} tcp:${Panorama.PERSON_PORT}\nadb forward tcp:${Panorama.CONNECTION_PORT} tcp:${Panorama.CONNECTION_PORT}"),
        )
        if (!Panorama.wantsServing) content.addView(label("Serving is off: nothing is answered until it is switched on.", 14f))
    }

    private fun confirm() {
        AlertDialog.Builder(this)
            .setTitle("Switch on the person's side for tests?")
            .setMessage(
                "A test given the person's side may erase every connection, conversation and photo panorama holds. " +
                    "Switch it on only for a test, on a phone whose conversations you can lose.",
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Switch on") { _, _ -> Panorama.setPersonSide(true) { if (!isDestroyed) draw() } }
            .show()
    }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
    }
}
