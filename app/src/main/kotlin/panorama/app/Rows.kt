package panorama.app

import panorama.Conversation
import panorama.Entry
import panorama.Image
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** One entry as the Messages screen shows it (FS-21). */
data class Shown(
    val seq: Long,
    /** True for the person's own entry, shown on the other side from the connection's. */
    val person: Boolean,
    /** "You", or the connection's name. */
    val who: String,
    /** Its time on the phone's clock: the hour alone today, with the date on another day. */
    val time: String,
    val body: String,
    /** The picture it carries, a photo or a posted image; null with none, or once erased. */
    val image: Image? = null,
    /** True for a transcript, marked as spoken. */
    val spoken: Boolean = false,
    val erased: Boolean = false,
)

/** One connection as the main screen lists it (FS-31). */
data class Listed(
    val connection: String,
    /** How many of the connection's entries the person has not seen; 0 for no mark. */
    val unseen: Long,
    /** The start of its newest entry, "You: " before the person's own; empty with none. */
    val newest: String,
    /** That entry's time, as [Shown.time]; empty with none. */
    val time: String,
)

private val HOUR = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

/** How long the start of an entry the main screen shows is, at most, in characters. */
const val PREVIEW = 80

/** `at`, RFC 3339, on the phone's clock: the hour alone on `today`, with the date on another day. */
fun timeOf(at: String, zone: ZoneId, today: LocalDate): String {
    val time = runCatching { Instant.parse(at).atZone(zone) }.getOrNull() ?: return at
    return if (time.toLocalDate() == today) HOUR.format(time) else DAY.format(time)
}

/**
 * What an entry says, in a few words where it is not a text: a text is its text, a transcript
 * what was said, a picture "A photo" or "An image". The main screen and a notification show
 * this; the Messages screen shows the picture itself beside it.
 */
fun bodyOf(entry: Entry): String {
    val text = entry.text?.takeIf { it.isNotEmpty() }
    return when {
        entry.erased -> "Erased"
        entry.kind == "photo" -> "A photo"
        entry.kind == "voice" -> "Said: ${text.orEmpty()}"
        entry.image != null && text != null -> "$text\n(and an image)"
        entry.image != null -> "An image"
        else -> text.orEmpty()
    }
}

/** `entry` of `connection`'s conversation as the screen shows it, in `zone`, `today` being the phone's date. */
fun shown(connection: String, entry: Entry, zone: ZoneId, today: LocalDate): Shown {
    val body = if (entry.erased) "Erased" else entry.text.orEmpty()
    return Shown(
        entry.seq, entry.person, if (entry.person) "You" else connection, timeOf(entry.at, zone, today), body,
        image = entry.image.takeIf { !entry.erased }, spoken = entry.kind == "voice" && !entry.erased, erased = entry.erased,
    )
}

/** The start of what an entry says, on one line, [PREVIEW] characters at most: for the main screen and a notification. */
fun startOf(entry: Entry): String {
    val line = bodyOf(entry).replace(Regex("\\s+"), " ").trim()
    return if (line.length > PREVIEW) line.take(PREVIEW - 1).trimEnd() + "…" else line
}

/**
 * What the lower part of a conversation's screen shows (FS-33): the connection's latest image,
 * if one is shown, and under it its latest text, each the number of the entry it comes from,
 * 0 for none.
 */
data class Latest(val image: Long = 0, val text: Long = 0) {
    /** Nothing is shown. */
    val empty get() = image == 0L && text == 0L
}

/**
 * What the lower part shows once the connection's `post` arrives, `latest` being what it
 * showed (FS-33): a post's image replaces the image, and its text the text; what the post does
 * not carry stays. A post with both shows both. An erased post changes nothing.
 */
fun latestAfter(latest: Latest, post: Entry): Latest {
    if (post.person || post.erased) return latest
    val image = if (post.image != null) post.seq else latest.image
    val text = if (!post.text.isNullOrBlank()) post.seq else latest.text
    return Latest(image, text)
}

/** A web address (FS-38): `http://` or `https://`, then everything up to the next space or the text's end. */
private val ADDRESS = Regex("https?://\\S+")

/** Where each web address in `text` is (FS-38), in order. */
fun addresses(text: String): List<IntRange> = ADDRESS.findAll(text).map { it.range }.toList()

/**
 * What of `text` is read aloud (FS-38): the text with each web address left out, and the spaces
 * it leaves closed up; null when nothing but addresses, and spaces, is left.
 */
fun spokenText(text: String): String? {
    val words = text.replace(ADDRESS, "")
        .lines()
        .joinToString("\n") { it.replace(Regex("[ \\t]+"), " ").trim() }
        .trim()
    return words.takeIf { it.isNotBlank() }
}

/**
 * `text` in parts the phone's text-to-speech takes, each `max` characters at most: cut after
 * the last end of a sentence, or else the last space, before the limit.
 */
fun spokenParts(text: String, max: Int): List<String> {
    require(max > 1)
    val parts = mutableListOf<String>()
    var rest = text.trim()
    while (rest.length > max) {
        val window = rest.substring(0, max)
        val sentence = Regex("[.!?;:\\n]\\s").findAll(window).lastOrNull()?.range?.first?.plus(1)
        val cut = sentence?.takeIf { it > max / 4 } ?: window.lastIndexOf(' ').takeIf { it > max / 4 } ?: max
        parts += rest.substring(0, cut).trim()
        rest = rest.substring(cut).trim()
    }
    if (rest.isNotEmpty()) parts += rest
    return parts.filter { it.isNotEmpty() }
}

/**
 * How far, in degrees clockwise, a picture from the back camera is turned to be the right way
 * up (FS-22): its sensor's orientation, and the phone's own as Android's orientation listener
 * gives it, rounded to the nearest quarter turn; -1, the phone lying flat, counts as upright.
 */
fun uprightTurn(sensor: Int, phone: Int): Int {
    val held = if (phone < 0) 0 else ((phone + 45) / 90 * 90) % 360
    return (sensor + held) % 360
}

/** `conversation` as the main screen lists it: its newest entry's start on one line, and its time. */
fun listed(conversation: Conversation, zone: ZoneId, today: LocalDate): Listed {
    val newest = conversation.newest ?: return Listed(conversation.connection, conversation.unseen, "", "")
    val start = startOf(newest)
    return Listed(conversation.connection, conversation.unseen, if (newest.person) "You: $start" else start, timeOf(newest.at, zone, today))
}

/** The largest size, width to height, of 4:3, or else of any shape, of `most` pixels at most; the smallest when none is. */
fun photoSize(sizes: List<Pair<Int, Int>>, most: Long): Pair<Int, Int>? {
    val area = { s: Pair<Int, Int> -> s.first.toLong() * s.second }
    val fitting = sizes.filter { area(it) <= most }
    val fourThirds = fitting.filter { abs(it.first * 3 - it.second * 4) <= it.second / 50 }
    return fourThirds.ifEmpty { fitting }.maxByOrNull(area) ?: sizes.minByOrNull(area)
}

/** The largest preview of the photo's shape whose longer side is `longest` at most; else the nearest shape. */
fun previewSize(sizes: List<Pair<Int, Int>>, photo: Pair<Int, Int>, longest: Int): Pair<Int, Int>? {
    val ratio = photo.first.toDouble() / photo.second
    val shape = { s: Pair<Int, Int> -> abs(s.first.toDouble() / s.second - ratio) }
    val small = sizes.filter { maxOf(it.first, it.second) <= longest }.ifEmpty { sizes }
    return small.filter { shape(it) < 0.02 }.maxByOrNull { it.first.toLong() * it.second } ?: small.minByOrNull(shape)
}

/**
 * How a picture is turned to be shown as its EXIF orientation asks (FS-40): degrees clockwise,
 * and whether it is then mirrored left to right. 1, or a value EXIF does not give, is as stored.
 */
fun exifTurn(orientation: Int): Pair<Int, Boolean> = when (orientation) {
    2 -> 0 to true
    3 -> 180 to false
    4 -> 180 to true
    5 -> 90 to true
    6 -> 90 to false
    7 -> 270 to true
    8 -> 270 to false
    else -> 0 to false
}

/** The power of two a picture whose longer side is `longer` is decoded at, so that it is `most` pixels at most. */
fun shrinkSample(longer: Int, most: Int): Int {
    require(most > 0)
    var sample = 1
    while (longer / sample > most) sample *= 2
    return sample
}
