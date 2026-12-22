package panorama.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** The colour of a mark of entries not seen, and of their time. */
private val MARK = Color.rgb(0x1E, 0x8E, 0x3E)

/**
 * One connection as the main screen lists it (FS-31), and as a share asks among them (FS-40): its
 * name and the newest entry's time, the start of that entry, and its mark. The caller says what a
 * touch does.
 */
fun Context.connectionRow(item: Listed): LinearLayout {
    val name = TextView(this).apply {
        text = item.connection
        textSize = 17f
        setTypeface(typeface, Typeface.BOLD)
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }
    val time = TextView(this).apply {
        text = item.time
        textSize = 12f
        setTextColor(if (item.unseen > 0) MARK else Color.GRAY)
    }
    val top = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addAll(name, time)
    }
    val newest = TextView(this).apply {
        text = item.newest.ifEmpty { "No messages yet" }
        textSize = 14f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(Color.GRAY)
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }
    val bottom = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(newest)
        if (item.unseen > 0) addView(mark(item.unseen))
    }
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(4), dp(10), dp(4), dp(10))
        isClickable = true
        contentDescription = buildString {
            append(item.connection)
            if (item.unseen > 0) append(", ${item.unseen} not seen")
        }
        addAll(top, bottom)
    }
}

/** How many entries the person has not seen, as a round mark. */
private fun Context.mark(count: Long) = TextView(this).apply {
    text = if (count > 99) "99+" else count.toString()
    textSize = 12f
    setTypeface(typeface, Typeface.BOLD)
    setTextColor(Color.WHITE)
    gravity = Gravity.CENTER
    minWidth = dp(22)
    minHeight = dp(22)
    setPadding(dp(6), 0, dp(6), 0)
    background = GradientDrawable().apply { cornerRadius = dp(11).toFloat(); setColor(MARK) }
    contentDescription = "$count not seen"
}
