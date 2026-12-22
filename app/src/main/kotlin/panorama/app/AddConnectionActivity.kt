package panorama.app

import android.os.Bundle
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import panorama.Refused

/**
 * "Add connection", from the main screen (FS-19): given a name, it adds the connection and shows
 * its token once, with the endpoint connections reach, each as text that can be copied. The
 * token is held by this screen alone, and is gone when the screen is left: the app never shows
 * it again.
 */
class AddConnectionActivity : Screen() {
    private lateinit var content: LinearLayout
    private lateinit var name: EditText

    /** The connection just added and its token, while this screen shows it; never kept elsewhere. */
    private var added: Pair<String, String>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = column()
        name = EditText(this).apply {
            hint = "A name: a-z, 0-9 and -"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            imeOptions = EditorInfo.IME_ACTION_DONE
            isSingleLine = true
            setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) { add(); true } else false }
        }
        show(content)
    }

    override fun onStart() {
        super.onStart()
        refresh()
    }

    /** Leaving the screen forgets the token it showed: the app never shows it again. */
    override fun onStop() {
        content.removeAllViews()
        if (added != null) {
            added = null
            finish()
        }
        super.onStop()
    }

    private fun refresh() {
        Panorama.inBackground({ Panorama.endpoints() }) { got ->
            if (isDestroyed) return@inBackground
            draw(got.getOrDefault(emptyList()))
        }
    }

    private fun draw(endpoints: List<String>) {
        content.removeAllViews()
        added?.let { (connection, token) ->
            val endpoint = endpoints.firstOrNull() ?: Addresses.endpoint("<the phone's address>", Panorama.CONNECTION_PORT)
            content.addAll(
                label("$connection is added. Its token is shown this once: copy it now.", 16f, bold = true),
                label("Token", 14f),
                copyable(token),
                button("Copy the token") { copy("panorama token", token, secret = true) },
                label("Endpoint", 14f),
                copyable(endpoint),
                button("Copy the endpoint") { copy("panorama endpoint", endpoint, secret = false) },
                label("The connection sends the token as Authorization: Bearer <token>.", 13f),
            )
            if (endpoints.isEmpty()) content.addView(label("The phone has no network that connections reach yet: the address is shown once it has.", 13f))
            if (endpoints.size > 1) {
                content.addView(label("Also reached at:", 14f))
                endpoints.drop(1).forEach { content.addView(copyable(it)) }
            }
            content.addView(button("Done") { added = null; finish() })
            return
        }

        content.addView(label("Add connection", 18f, bold = true))
        content.addView(label("A connection is a program you let reach this phone: a Claude Code session, a drome job. Name it, and its token is shown once.", 14f))
        (name.parent as? LinearLayout)?.removeView(name)
        content.addAll(name, button("Add") { add() })
    }

    private fun add() {
        val wanted = name.text.toString().trim()
        if (wanted.isEmpty()) return say("Give the connection a name.")
        Panorama.inBackground({ Panorama.service.addConnection(wanted) }) { got ->
            if (isDestroyed) return@inBackground
            got.onSuccess { token ->
                name.setText("")
                added = wanted to token
                refresh()
            }.onFailure { e -> say(if (e is Refused) e.message.orEmpty() else "The connection could not be added: ${e::class.simpleName}") }
        }
    }
}
