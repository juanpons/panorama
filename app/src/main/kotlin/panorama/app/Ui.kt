package panorama.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.PersistableBundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.URLSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

/** The app's screens are made of Android's own views, in code: no library is needed for so few. */

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

fun Context.column(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(16), dp(12), dp(16), dp(12))
}

fun Context.label(text: CharSequence, size: Float = 16f, bold: Boolean = false): TextView = TextView(this).apply {
    this.text = text
    textSize = size
    if (bold) setTypeface(typeface, Typeface.BOLD)
    setPadding(0, dp(6), 0, dp(6))
}

/** A text the person may select and copy: a token, an address. */
fun Context.copyable(text: CharSequence): TextView = label(text, 15f).apply {
    typeface = Typeface.MONOSPACE
    setTextIsSelectable(true)
}

fun Context.button(text: CharSequence, onClick: () -> Unit): Button = Button(this).apply {
    this.text = text
    isAllCaps = false
    setOnClickListener { onClick() }
}

fun ViewGroup.addAll(vararg views: View) = views.forEach { addView(it) }

/** Copies `text` to the clipboard; a secret is marked so, and Android does not show it in its preview. */
fun Context.copy(name: String, text: String, secret: Boolean) {
    val clip = ClipData.newPlainText(name, text)
    if (secret) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
}

fun Context.say(text: CharSequence) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

/**
 * Shows `content` as the screen, kept clear of the status bar, the navigation bar and the
 * keyboard, in a scrolling view where `scrolls`.
 */
fun Activity.show(content: View, scrolls: Boolean = true) {
    val root = if (scrolls) ScrollView(this).apply { addView(content) } else content
    root.setOnApplyWindowInsetsListener { view, insets ->
        val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
        view.setPadding(bars.left, 0, bars.right, bars.bottom)
        WindowInsets.CONSUMED
    }
    setContentView(root)
}

/**
 * A screen opened from another (FS-34): the arrow at the top left of its bar goes back to the
 * screen it was opened from, as Android's own back does. Every screen but the main one is one.
 */
abstract class Screen : Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (item.itemId != android.R.id.home) return super.onOptionsItemSelected(item)
        finish()
        return true
    }
}

/** `text` as posted, with each web address in it a link (FS-38). */
fun linked(text: String): CharSequence {
    val found = addresses(text)
    if (found.isEmpty()) return text
    return SpannableString(text).apply {
        for (at in found) setSpan(URLSpan(text.substring(at)), at.first, at.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

/** Opens `address` in the phone's browser (FS-38); the app itself fetches nothing. */
fun Context.openLink(address: String) {
    val view = Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE)
    try {
        startActivity(view)
    } catch (_: ActivityNotFoundException) {
        say("No browser on this phone opens $address")
    }
}

/**
 * A touch on a link of this text opens it in the phone's browser (FS-38); any other touch goes
 * to the views as before, so the text's own touch, or its list's, still works. `first` is asked
 * before a link is opened, and opens nothing when it answers true. Holding a link calls `onHold`,
 * as holding anywhere else of a list's row does.
 */
@SuppressLint("ClickableViewAccessibility")
fun TextView.touchLinks(first: () -> Boolean = { false }, onHold: (() -> Unit)? = null) {
    var pressed: URLSpan? = null
    var held = false
    val hold = Runnable {
        held = true
        onHold?.invoke()
    }
    setOnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = linkAt(event.x, event.y)
                held = false
                if (pressed != null && onHold != null) view.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                pressed != null
            }
            MotionEvent.ACTION_UP -> {
                view.removeCallbacks(hold)
                val link = pressed
                pressed = null
                if (link != null && !held && linkAt(event.x, event.y) === link && !first()) context.openLink(link.url)
                link != null
            }
            MotionEvent.ACTION_CANCEL -> {
                view.removeCallbacks(hold)
                val was = pressed != null
                pressed = null
                was
            }
            else -> pressed != null
        }
    }
}

/** The link under the point (`x`, `y`) of this view, if the point is on a link's letters. */
private fun TextView.linkAt(x: Float, y: Float): URLSpan? {
    val spanned = text as? Spanned ?: return null
    val layout = layout ?: return null
    val inX = x - totalPaddingLeft + scrollX
    val inY = y - totalPaddingTop + scrollY
    if (inY < 0 || inY > layout.height) return null
    val line = layout.getLineForVertical(inY.toInt())
    if (inX < layout.getLineLeft(line) || inX > layout.getLineRight(line)) return null
    val offset = layout.getOffsetForHorizontal(line, inX)
    return spanned.getSpans(offset, offset, URLSpan::class.java).firstOrNull()
}

/** Where the app carries the face of its title, TeX Gyre Pagella Bold (FS-37). */
const val TITLE_FACE = "fonts/texgyrepagella-bold.otf"

/** The face of the main screen's title: TeX Gyre Pagella Bold, which the app carries; Android's serif, bold, if it is missing. */
fun titleFace(context: Context): Typeface =
    runCatching { Typeface.createFromAsset(context.assets, TITLE_FACE) }.getOrNull()
        ?: Typeface.create(Typeface.SERIF, Typeface.BOLD)
