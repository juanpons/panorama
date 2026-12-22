package panorama

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.buildJsonObject

/** What the core gives the app: the connections and the main screen's list, the person's text, a word on each change, the size of a scaled picture. */
class ForTheAppTest {
    private fun Fixture.tool(connection: String, name: String, arguments: kotlinx.serialization.json.JsonObject, key: String? = null) =
        kotlinx.coroutines.runBlocking { service.answer(connection, "tools/call", call(name, arguments, key = key), MODERN) }

    @Test
    fun `the connections are listed by name, a removed one not`() = Fixture().use { f ->
        f.store.addConnection("cy")
        f.store.removeConnection("ben")
        assertEquals(listOf("ana", "cy"), f.store.connections())
        // Its conversation went with it (FS-3).
        assertEquals(listOf("ana", "cy"), f.store.conversations().map { it.first })
    }

    @Test
    fun `the main screen's list puts the newest entry first, and marks what the person has not seen`() = Fixture().use { f ->
        // With no entry, by when the connection was added, the newest first.
        Thread.sleep(5)
        f.store.addConnection("cy")
        assertEquals(listOf("cy", "ben", "ana"), f.store.overview().map { it.connection })
        assertNull(f.store.overview().first().newest)

        f.store.add("ben", false, "text", "one", null, true)
        Thread.sleep(5)
        f.store.add("ben", false, "text", "two", null, true)
        val ben = f.store.overview().first()
        assertEquals("ben", ben.connection)
        assertEquals(2, ben.unseen)
        assertEquals("two", ben.newest?.text)

        // Seen, the mark is gone; the person's own entries are never marked.
        f.store.seen("ben", 2)
        f.service.personAdds("ben", "text", "mine")
        assertEquals(0, f.store.overview().first { it.connection == "ben" }.unseen)
        // A number seen before is not gone back to.
        f.store.seen("ben", 1)
        assertEquals(0, f.store.overview().first { it.connection == "ben" }.unseen)

        Thread.sleep(5)
        f.store.add("ana", false, "text", "three", null, true)
        val first = f.store.overview().first()
        assertEquals("ana", first.connection)
        assertEquals(1, first.unseen)
        assertEquals("three", first.newest?.text)
    }

    @Test
    fun `the person's text is added as theirs, and the listeners are told`() = Fixture().use { f ->
        var told = 0
        val listening = f.service.listen { told++ }
        assertEquals(1, f.service.personAdds("ana", "text", "hello from the phone"))
        assertEquals(2, f.service.personAdds("ana", "voice", "turn left"))
        val entries = f.store.entries("ana", 0)
        assertEquals(listOf("text", "voice"), entries.map { it.kind })
        assertEquals(listOf(true, true), entries.map { it.person })
        assertEquals(listOf(false, false), entries.map { it.speak })
        assertEquals(2, told)
        f.service.reset()
        assertEquals(3, told)
        listening.close()
        f.service.changed()
        assertEquals(3, told)
        assertFailsWith<IllegalArgumentException> { f.service.personAdds("ana", "photo", "x") }
        Unit
    }

    @Test
    fun `a text the person would add is not empty, and 65536 bytes at most`() {
        assertNull(personTextProblem("a"))
        assertNull(personTextProblem("é".repeat(TEXT_LIMIT / 2)))
        assertEquals("the text is empty", personTextProblem(""))
        assertEquals("the text is 65537 bytes, and a text is 65536 bytes at most", personTextProblem("a".repeat(TEXT_LIMIT + 1)))
    }

    @Test
    fun `a picture is scaled to its longer side, its proportions kept`() {
        assertEquals(1568 to 1176, scaledSize(4000, 3000, 1568))
        assertEquals(1176 to 1568, scaledSize(3000, 4000, 1568))
        assertEquals(800 to 600, scaledSize(800, 600, 1568))
        assertEquals(1568 to 1, scaledSize(10000, 2, 1568))
    }

    @Test
    fun `each post a connection adds is told, once, and a post repeated by its key is not`() = Fixture().use { f ->
        val told = mutableListOf<Pair<String, Long>>()
        val listening = f.service.listenPosts { connection, seq -> told += connection to seq }
        f.tool("ana", "post", text("one"))
        f.tool("ana", "post", text("again"), key = "k")
        f.tool("ana", "post", text("again"), key = "k")
        f.tool("ben", "post", named(f.send("ben", picture(20, 10, "png"))))
        f.tool("ana", "post", buildJsonObject { })
        f.service.personAdds("ana", "text", "mine")
        assertEquals(listOf("ana" to 1L, "ana" to 2L, "ben" to 1L), told)
        assertEquals("again", f.store.entry("ana", 2)?.text)
        assertNull(f.store.entry("ana", 9))
        listening.close()
        f.tool("ana", "post", text("unheard"))
        assertEquals(3, told.size)
    }

    @Test
    fun `the person's photo is an artifact of the conversation, and an entry that names it`() = Fixture().use { f ->
        var told = 0
        f.service.listen { told++ }
        val jpeg = picture(40, 30, "jpg")
        assertEquals(1, f.service.personPhoto("ana", jpeg))
        val entry = f.store.entry("ana", 1)!!
        assertEquals("photo", entry.kind)
        assertTrue(entry.person)
        assertEquals(Image(sha256Hex(jpeg), jpeg.size.toLong(), "image/jpeg"), entry.image)
        assertContentEquals(jpeg, f.store.artifact("ana", sha256Hex(jpeg))!!.second.readBytes())
        assertEquals(1, told)
        assertFailsWith<Refused> { f.service.personPhoto("ana", "not a picture".toByteArray()) }
        assertFailsWith<Refused> { f.service.personPhoto("cy", jpeg) }
        // Nothing is left half received.
        assertTrue(f.state.resolve("artifacts/.incoming").listFiles().orEmpty().isEmpty())
        assertEquals(1, f.store.entries("ana", 0).size)
    }

    @Test
    fun `the person erases an entry, and the listeners are told`() = Fixture().use { f ->
        val jpeg = picture(40, 30, "jpg")
        f.service.personAdds("ana", "text", "secret")
        f.service.personPhoto("ana", jpeg)
        var told = 0
        f.service.listen { told++ }
        assertTrue(f.service.personErases("ana", 1))
        assertTrue(f.service.personErases("ana", 2))
        assertFalse(f.service.personErases("ana", 3))
        assertEquals(2, told)
        assertEquals(listOf(true, true), f.store.entries("ana", 0).map { it.erased })
        assertNull(f.store.artifact("ana", sha256Hex(jpeg)))
        assertFalse(f.holds("secret".toByteArray()))
        assertFalse(f.holds(jpeg))
    }
}
