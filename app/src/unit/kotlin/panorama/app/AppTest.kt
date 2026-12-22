package panorama.app

import panorama.Conversation
import panorama.Entry
import panorama.Image
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What of the app runs on the JVM alone: what it shows, and where. Android's own parts need the phone. */
class AppTest {
    private val zone = ZoneId.of("Europe/Madrid")
    private val today = LocalDate.of(2026, 11, 26)

    private fun entry(seq: Long, person: Boolean, kind: String, text: String?, image: Image? = null, erased: Boolean = false, at: String = "2026-11-26T08:05:09.123Z") =
        Entry(seq, person, at, kind, text, image, speak = !person, erased = erased)

    @Test
    fun `a text is shown as its text, the person's as theirs, with the hour today`() {
        val connection = shown("desk", entry(1, false, "text", "hello"), zone, today)
        assertEquals(Shown(1, false, "desk", "09:05", "hello"), connection)
        val person = shown("desk", entry(2, true, "text", "hello from the phone"), zone, today)
        assertEquals(Shown(2, true, "You", "09:05", "hello from the phone"), person)
    }

    @Test
    fun `an entry of another day is shown with its date`() {
        val got = shown("desk", entry(1, false, "text", "old", at = "2026-11-24T23:30:00.000Z"), zone, today)
        assertEquals("2026-11-25 00:30", got.time)
    }

    @Test
    fun `what is not a text is said in a few words, for the main screen and a notification`() {
        val image = Image("ab".repeat(32), 10, "image/png")
        assertEquals("Erased", bodyOf(entry(1, true, "text", null, erased = true)))
        assertEquals("A photo", bodyOf(entry(2, true, "photo", null, image)))
        assertEquals("Said: turn left", bodyOf(entry(3, true, "voice", "turn left")))
        assertEquals("An image", bodyOf(entry(4, false, "text", null, image)))
        assertEquals("look\n(and an image)", bodyOf(entry(5, false, "text", "look", image)))
        assertEquals("look (and an image)", startOf(entry(5, false, "text", "look", image)))
    }

    @Test
    fun `the Messages screen shows a picture as a picture, a transcript as spoken, and an erased entry as erased`() {
        val image = Image("ab".repeat(32), 10, "image/jpeg")
        val photo = shown("desk", entry(1, true, "photo", null, image), zone, today)
        assertEquals(image, photo.image)
        assertEquals("", photo.body)
        val posted = shown("desk", entry(2, false, "text", "look", image), zone, today)
        assertEquals(image to "look", posted.image to posted.body)
        val said = shown("desk", entry(3, true, "voice", "turn left"), zone, today)
        assertTrue(said.spoken)
        assertEquals("turn left", said.body)
        val erased = shown("desk", entry(4, true, "photo", null, null, erased = true), zone, today)
        assertTrue(erased.erased)
        assertEquals(null, erased.image)
        assertEquals("Erased", erased.body)
    }

    @Test
    fun `the lower part shows the latest image with the latest text under it, until the X`() {
        val one = entry(1, false, "text", "one")
        val first = entry(2, false, "text", null, Image("cd".repeat(32), 10, "image/png"))
        val two = entry(3, false, "text", "two")
        val second = entry(4, false, "text", null, Image("ef".repeat(32), 10, "image/png"))
        // BS-35: "one"; the first image with "one"; with "two"; the second image with "two".
        var latest = latestAfter(Latest(), one)
        assertEquals(Latest(0, 1), latest)
        latest = latestAfter(latest, first)
        assertEquals(Latest(2, 1), latest)
        latest = latestAfter(latest, two)
        assertEquals(Latest(2, 3), latest)
        latest = latestAfter(latest, second)
        assertEquals(Latest(4, 3), latest)
        // The X takes the image away and leaves the text.
        latest = latest.copy(image = 0)
        assertEquals(Latest(0, 3), latest)
        // What the person sends changes nothing; a post with both shows both.
        assertEquals(latest, latestAfter(latest, entry(5, true, "text", "mine")))
        assertEquals(Latest(6, 6), latestAfter(latest, entry(6, false, "text", "and this", Image("ab".repeat(32), 10, "image/png"))))
        assertTrue(Latest().empty)
    }

    @Test
    fun `a long post is read in parts the phone takes, cut at sentences`() {
        assertEquals(listOf("hello"), spokenParts(" hello ", 100))
        val long = (1..40).joinToString(" ") { "Sentence number $it is here." }
        val parts = spokenParts(long, 200)
        assertTrue(parts.all { it.length <= 200 })
        assertTrue(parts.all { it.endsWith(".") })
        assertEquals(long, parts.joinToString(" "))
        val words = spokenParts("word ".repeat(100), 37)
        assertTrue(words.all { it.length <= 37 && !it.startsWith(" ") })
        assertEquals(100, words.joinToString(" ").split(" ").size)
        assertEquals(listOf("abcde", "fghij"), spokenParts("abcdefghij", 5))
    }

    @Test
    fun `a photo is turned by the sensor's orientation and the phone's`() {
        // Upright in the hand, with the usual sensor: a quarter turn.
        assertEquals(90, uprightTurn(90, 0))
        assertEquals(90, uprightTurn(90, 10))
        assertEquals(90, uprightTurn(90, 350))
        // Sideways, its top to the left (the listener says 270) or to the right (90).
        assertEquals(0, uprightTurn(90, 270))
        assertEquals(180, uprightTurn(90, 90))
        assertEquals(270, uprightTurn(90, 180))
        // Lying flat: as held upright.
        assertEquals(90, uprightTurn(90, -1))
        assertEquals(270, uprightTurn(270, 0))
    }

    @Test
    fun `the photo is the largest 4 by 3 within the limit, and the preview its shape`() {
        val sizes = listOf(4000 to 3000, 3264 to 2448, 3840 to 2160, 1920 to 1080, 640 to 480)
        assertEquals(3264 to 2448, photoSize(sizes, 8_400_000))
        assertEquals(3840 to 2160, photoSize(listOf(4000 to 2000, 3840 to 2160), 8_400_000))
        assertEquals(640 to 480, photoSize(listOf(9000 to 6000, 640 to 480), 100))
        assertEquals(1440 to 1080, previewSize(listOf(1920 to 1080, 1440 to 1080, 640 to 480, 4000 to 3000), 3264 to 2448, 1920))
        assertEquals(1920 to 1080, previewSize(listOf(1920 to 1080, 1280 to 720), 3000 to 2000, 1920))
    }

    @Test
    fun `the Wi-Fi's address comes first, then a VPN's, and the mobile network's never`() {
        val got = Addresses.ordered(
            listOf("rmnet_data0" to "10.1.2.3", "tun0" to "100.101.102.103", "wlan0" to "192.168.1.40", "eth0" to "192.168.5.5", "wlan0" to "192.168.1.40"),
        )
        assertEquals(listOf("192.168.1.40", "100.101.102.103", "192.168.5.5"), got)
        assertEquals("http://192.168.1.40:8770/mcp", Addresses.endpoint("192.168.1.40", Panorama.CONNECTION_PORT))
    }

    @Test
    fun `a picture is decoded at a power of two that keeps it at least as large as asked`() {
        assertEquals(1, sampleSize(1568, 1568))
        assertEquals(1, sampleSize(3000, 1568))
        assertEquals(2, sampleSize(4000, 1568))
        assertEquals(4, sampleSize(8000, 1568))
        assertEquals(1, sampleSize(100, 1568))
    }
    @Test
    fun `the main screen shows a connection's newest entry on one line, the person's as theirs, and its mark`() {
        val none = listed(Conversation("bench", 0, 0, null), zone, today)
        assertEquals(Listed("bench", 0, "", ""), none)
        val two = listed(Conversation("bench", 2, 2, entry(2, false, "text", "two")), zone, today)
        assertEquals(Listed("bench", 2, "two", "09:05"), two)
        val mine = listed(Conversation("desk", 3, 0, entry(3, true, "text", "on my\nway")), zone, today)
        assertEquals("You: on my way", mine.newest)
        val long = listed(Conversation("desk", 1, 1, entry(1, false, "text", "a".repeat(200))), zone, today)
        assertEquals(PREVIEW, long.newest.length)
        assertTrue(long.newest.endsWith("…"))
        assertEquals("Said: turn left", listed(Conversation("desk", 1, 0, entry(1, true, "voice", "turn left")), zone, today).newest.removePrefix("You: "))
    }

    @Test
    fun `the notification says the address of the moment, or that there is no network`() {
        assertEquals("At http://192.168.1.76:8770/mcp", notificationText(false, null, listOf("http://192.168.1.76:8770/mcp", "http://100.64.0.2:8770/mcp")))
        assertEquals("No network: connections cannot reach the phone", notificationText(false, null, emptyList()))
        assertEquals("Starting", notificationText(true, null, emptyList()))
        assertEquals("panorama could not listen", notificationText(false, "panorama could not listen", listOf("http://192.168.1.76:8770/mcp")))
    }

    @Test
    fun `a web address runs from http or https to the next space or the end`() {
        val text = "Earplugs: https://example.com/earplugs.jpg have a look"
        assertEquals(listOf("https://example.com/earplugs.jpg"), addresses(text).map { text.substring(it) })
        val two = "see http://a.example/x?y=1&z=2,\nthen https://b.example"
        assertEquals(listOf("http://a.example/x?y=1&z=2,", "https://b.example"), addresses(two).map { two.substring(it) })
        assertEquals(emptyList(), addresses("ftp://example.com and example.com and https:// alone"))
    }

    @Test
    fun `a text is read without its addresses, and one of addresses alone is not read`() {
        assertEquals("Earplugs: have a look", spokenText("Earplugs: https://example.com/earplugs.jpg have a look"))
        assertEquals(null, spokenText("https://example.com/earplugs.jpg"))
        assertEquals(null, spokenText("  https://a.example \n http://b.example  "))
        assertEquals("first\nsecond", spokenText("first https://a.example\nhttps://b.example second"))
        assertEquals("no address here", spokenText("no address here"))
    }

    @Test
    fun `a shared picture is turned and mirrored as its EXIF orientation asks`() {
        assertEquals(0 to false, exifTurn(1))
        assertEquals(0 to false, exifTurn(0))
        assertEquals(0 to true, exifTurn(2))
        assertEquals(180 to false, exifTurn(3))
        assertEquals(180 to true, exifTurn(4))
        assertEquals(90 to true, exifTurn(5))
        assertEquals(90 to false, exifTurn(6))
        assertEquals(270 to true, exifTurn(7))
        assertEquals(270 to false, exifTurn(8))
        assertEquals(0 to false, exifTurn(9))
    }

    @Test
    fun `a shared picture larger than the most is decoded smaller, by a power of two`() {
        assertEquals(1, shrinkSample(2_400, 4_096))
        assertEquals(1, shrinkSample(4_096, 4_096))
        assertEquals(2, shrinkSample(4_097, 4_096))
        assertEquals(2, shrinkSample(8_000, 4_096))
        assertEquals(4, shrinkSample(12_000, 4_096))
    }

    @Test
    fun `the shade names the connection listened for`() {
        assertEquals("Listening for desk", listeningTitle("desk"))
        assertTrue(listeningText("desk").contains("desk"))
    }

    @Test
    fun `the share's list says how to send`() {
        assertEquals("Touch a connection to send the picture", shareTitle(1))
        assertEquals("Touch a connection to send the pictures", shareTitle(3))
    }

    @Test
    fun `on its screen keep listening never stops by itself`() {
        val quiet = Quiet()
        for (t in 0L..600_000L step 1_000) assertFalse(quiet.tick(t, away = false, reading = false))
    }

    @Test
    fun `away from its screen keep listening stops after one quiet minute, counted from leaving`() {
        assertEquals(60_000L, Quiet.ONE_MINUTE_MS)
        val quiet = Quiet()
        assertFalse(quiet.tick(0, away = false, reading = false))
        assertFalse(quiet.tick(10_000, away = true, reading = false))
        assertFalse(quiet.tick(69_000, away = true, reading = false))
        assertTrue(quiet.tick(70_000, away = true, reading = false))
    }

    @Test
    fun `what is sent and what is read aloud start the minute again`() {
        val quiet = Quiet()
        assertFalse(quiet.tick(0, away = true, reading = false))
        quiet.sent(50_000)
        assertFalse(quiet.tick(109_000, away = true, reading = false))
        assertTrue(quiet.tick(110_000, away = true, reading = false))

        val read = Quiet()
        assertFalse(read.tick(0, away = true, reading = false))
        assertFalse(read.tick(55_000, away = true, reading = true))
        assertFalse(read.tick(90_000, away = true, reading = true))
        // The count starts again when the reading ends.
        assertFalse(read.tick(100_000, away = true, reading = false))
        assertFalse(read.tick(159_000, away = true, reading = false))
        assertTrue(read.tick(160_000, away = true, reading = false))
    }

    @Test
    fun `coming back to its screen and leaving again starts the minute again`() {
        val quiet = Quiet()
        assertFalse(quiet.tick(0, away = true, reading = false))
        assertFalse(quiet.tick(50_000, away = false, reading = false))
        assertFalse(quiet.tick(60_000, away = true, reading = false))
        assertFalse(quiet.tick(119_000, away = true, reading = false))
        assertTrue(quiet.tick(120_000, away = true, reading = false))
    }

    @Test
    fun `a share goes to the listening conversation, else to the one opened last`() {
        val desk = Opened("desk", "id-desk")
        assertEquals("desk", shareTo("desk", null, null))
        // Listening wins over the one opened last.
        assertEquals("desk", shareTo("desk", Opened("bench", "id-bench"), "id-bench"))
        assertEquals("desk", shareTo(null, desk, "id-desk"))
        assertEquals("bench", shareTo(null, Opened("bench", "id-bench"), "id-bench"))
    }

    @Test
    fun `a share asks when none was opened, or the one opened last was removed`() {
        assertEquals(null, shareTo(null, null, null))
        // Removed: its connection has no conversation now.
        assertEquals(null, shareTo(null, Opened("bench", "id-bench"), null))
        // Removed and added again under its name: another conversation, so it asks.
        assertEquals(null, shareTo(null, Opened("bench", "id-bench"), "id-bench-2"))
    }
}
