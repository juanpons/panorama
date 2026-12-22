package panorama

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StoreTest {
    @Test
    fun `a token names its connection, and is kept only as its digest`() = Fixture().use { f ->
        assertEquals("ana", f.store.connectionOf(f.anaToken))
        assertEquals("ben", f.store.connectionOf(f.benToken))
        assertNull(f.store.connectionOf("x"))
        assertFalse(f.holds(f.anaToken.toByteArray()), "the state directory holds ana's token")
        assertTrue(f.holds(sha256Hex(f.anaToken.toByteArray()).toByteArray()))
    }

    @Test
    fun `a name is checked, and a connection is added once`() = Fixture().use { f ->
        for (name in listOf("", "Ana", "a b", "person", "a".repeat(65), "ana")) {
            assertFailsWith<Refused>(name) { f.store.addConnection(name) }
        }
        f.store.addConnection("a".repeat(64))
        f.store.addConnection("desk-2")
        assertFailsWith<Refused> { f.store.removeConnection("nobody") }
        Unit
    }

    @Test
    fun `a removed connection is gone with everything of it, and one added again starts anew`() = Fixture().use { f ->
        val png = picture(20, 10, "png")
        f.store.add("ana", false, "text", "gone with ana", f.send("ana", png), true)
        val before = f.store.conversationId("ana")
        f.store.removeConnection("ana")
        assertNull(f.store.connectionOf(f.anaToken))
        assertEquals(listOf("ben" to 0L), f.store.conversations())
        assertFalse(f.store.hasConversation("ana"))
        assertNull(f.store.conversationId("ana"))
        assertFalse(f.holds("gone with ana".toByteArray()))
        assertFalse(f.holds(png))
        assertFalse(java.io.File(f.state, "artifacts/ana").exists())
        // Added again, the name has a new conversation, empty and numbered from 1, and a new token.
        val again = f.store.addConnection("ana")
        assertEquals("ana", f.store.connectionOf(again))
        assertNull(f.store.connectionOf(f.anaToken))
        assertNotNull(f.store.conversationId("ana"))
        assertTrue(f.store.conversationId("ana") != before)
        assertEquals(emptyList(), f.store.entries("ana", 0))
        assertNull(f.store.artifact("ana", sha256Hex(png)))
        assertEquals(1, f.store.add("ana", false, "text", "b", null, true))
    }

    @Test
    fun `a body still arriving for a conversation that ended is not kept in the one after it`() = Fixture().use { f ->
        val png = picture(20, 10, "png")
        val begun = f.store.conversationId("ana")
        f.store.removeConnection("ana")
        f.store.addConnection("ana")
        val file = f.store.newIncoming().apply { writeBytes(png) }
        assertFailsWith<IllegalStateException> { f.store.keep("ana", file, sha256Hex(png), png.size.toLong(), "image/png", begun) }
        assertFalse(file.exists())
        assertNull(f.store.artifact("ana", sha256Hex(png)))
    }

    @Test
    fun `a reset removes every connection, conversation, entry and artifact, and keeps the person's token`() = Fixture().use { f ->
        val person = f.store.newPersonToken()
        val png = picture(20, 10, "png")
        f.store.add("ana", false, "text", "kept until the reset", f.send("ana", png), true)
        f.store.removeConnection("ben")
        assertFailsWith<AlreadyThere> { f.store.addConnection("ana") }
        assertFailsWith<NotThere> { f.store.removeConnection("ben") }
        f.store.reset()
        assertEquals(emptyList(), f.store.conversations())
        assertNull(f.store.connectionOf(f.anaToken))
        assertNull(f.store.artifact("ana", sha256Hex(png)))
        assertFalse(f.holds(png))
        assertTrue(f.store.isPerson(person))
        f.store.addConnection("ben")
        assertEquals(emptyList(), f.store.entries("ben", 0))
        assertEquals(1, f.store.add("ben", false, "text", "again", null, true))
    }

    @Test
    fun `the person's token is the last one made`() = Fixture().use { f ->
        val first = f.store.newPersonToken()
        assertTrue(f.store.isPerson(first))
        val second = f.store.newPersonToken()
        assertFalse(f.store.isPerson(first))
        assertTrue(f.store.isPerson(second))
        assertFalse(f.store.isPerson(f.anaToken))
        assertFalse(f.holds(second.toByteArray()))
    }

    @Test
    fun `entries are numbered from 1 in each conversation, and a key is taken once`() = Fixture().use { f ->
        assertEquals(1, f.store.add("ana", false, "text", "one", null, true, key = "k"))
        assertEquals(2, f.store.add("ana", true, "voice", "two", null, false))
        assertEquals(1, f.store.add("ben", false, "text", "ben's", null, true, key = "k"))
        assertEquals(1, f.store.add("ana", false, "text", "one again", null, true, key = "k"))
        assertEquals(listOf<String?>("one", "two"), f.store.entries("ana", 0).map { it.text })
        assertEquals(listOf(2L), f.store.entries("ana", 1).map { it.seq })
        assertTrue(f.store.hasEntriesAbove("ana", 1))
        assertFalse(f.store.hasEntriesAbove("ana", 2))
    }

    @Test
    fun `entries added from many threads at once are numbered without gaps`() = Fixture().use { f ->
        val threads = (0 until 8).map { t ->
            Thread { repeat(25) { f.store.add("ana", t % 2 == 0, "text", "$t-$it", null, true) } }.also(Thread::start)
        }
        threads.forEach(Thread::join)
        assertEquals((1L..200L).toList(), f.store.entries("ana", 0).map { it.seq })
    }

    @Test
    fun `an artifact is its connection's`() = Fixture().use { f ->
        val data = picture(20, 10, "png")
        val image = f.send("ana", data)
        assertEquals("image/png", image.type)
        assertEquals(data.toList(), f.store.artifact("ana", image.digest)!!.second.readBytes().toList())
        assertNull(f.store.artifact("ben", image.digest))
        assertNull(f.store.artifact("ana", "../" + image.digest))
        assertNull(f.send("ana", "plain text".toByteArray()).type)
    }

    @Test
    fun `an erased entry keeps its number and loses its text and its image for good`() = Fixture().use { f ->
        val secret = "a secret nobody must find again"
        val photo = picture(64, 48, "png", java.awt.Color(200, 10, 90))
        f.store.add("ana", true, "text", "a", null, false)
        f.store.add("ana", true, "text", secret, null, false)
        f.store.add("ana", true, "photo", null, f.send("ana", photo), false)
        assertTrue(f.holds(secret.toByteArray()))
        assertTrue(f.holds(photo))
        assertTrue(f.store.erase("ana", 2))
        assertTrue(f.store.erase("ana", 3))
        assertFalse(f.store.erase("ana", 9))
        val found = f.store.entries("ana", 0)
        assertEquals(listOf(1L, 2L, 3L), found.map { it.seq })
        assertEquals(listOf(false, true, true), found.map { it.erased })
        assertTrue(found.drop(1).all { it.text == null && it.image == null })
        assertNull(f.store.artifact("ana", sha256Hex(photo)))
        assertFalse(f.holds(secret.toByteArray()), "the state directory still holds the erased text")
        assertFalse(f.holds(photo), "the state directory still holds the erased photo")
    }

    @Test
    fun `an artifact another entry still names outlives an erasure`() = Fixture().use { f ->
        val image = f.send("ana", picture(8, 8, "png"))
        f.store.add("ana", false, "text", null, image, true)
        f.store.add("ana", false, "text", "again", image, true)
        f.store.erase("ana", 1)
        assertNotNull(f.store.artifact("ana", image.digest))
        f.store.erase("ana", 2)
        assertNull(f.store.artifact("ana", image.digest))
    }

    @Test
    fun `what is held is there when the directory is opened again`() {
        val f = Fixture()
        try {
            val image = f.send("ana", picture(8, 8, "png"))
            f.store.add("ana", false, "text", "kept", image, true)
            f.store.close()
            val again = panorama.desktop.open(f.state)
            try {
                assertEquals("ana", again.connectionOf(f.anaToken))
                val entry = again.entries("ana", 0).single()
                assertEquals("kept" to image, entry.text to entry.image)
                assertNotNull(again.artifact("ana", image.digest))
            } finally {
                again.close()
            }
        } finally {
            f.state.deleteRecursively()
        }
    }
    @Test
    fun `a state directory of callers and threads is opened as connections and conversations`() {
        val state = java.nio.file.Files.createTempDirectory("panorama-old-").toFile()
        try {
            val old = panorama.desktop.JdbcSql(java.io.File(state, "panorama.db"))
            listOf(
                "CREATE TABLE caller (name TEXT PRIMARY KEY, token_sha256 TEXT NOT NULL UNIQUE)",
                "CREATE TABLE person (id INTEGER PRIMARY KEY CHECK (id = 1), token_sha256 TEXT NOT NULL)",
                "CREATE TABLE thread (caller TEXT PRIMARY KEY, last INTEGER NOT NULL DEFAULT 0)",
                """CREATE TABLE entry (caller TEXT NOT NULL, seq INTEGER NOT NULL, person INTEGER NOT NULL, at TEXT NOT NULL, kind TEXT NOT NULL,
                    text TEXT, image TEXT, image_bytes INTEGER, image_type TEXT, speak INTEGER NOT NULL DEFAULT 1, key TEXT,
                    erased INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (caller, seq))""",
                "CREATE UNIQUE INDEX entry_key ON entry (caller, key) WHERE key IS NOT NULL",
                "CREATE TABLE artifact (caller TEXT NOT NULL, digest TEXT NOT NULL, bytes INTEGER NOT NULL, type TEXT, PRIMARY KEY (caller, digest))",
            ).forEach { old.execute(it) }
            old.execute("INSERT INTO caller VALUES ('ana', ?)", sha256Hex("t".toByteArray()))
            // ana's thread, and gone's, whose caller was removed when threads stayed.
            old.execute("INSERT INTO thread VALUES ('ana', 1), ('gone', 1)")
            old.execute("INSERT INTO entry (caller, seq, person, at, kind, text) VALUES ('ana', 1, 0, '2026-11-26T07:00:00.000Z', 'text', 'kept'), ('gone', 1, 0, '2026-11-26T07:00:00.000Z', 'text', 'left behind')")
            val png = picture(20, 10, "png")
            old.execute("INSERT INTO artifact VALUES ('gone', ?, ?, 'image/png')", sha256Hex(png), png.size.toLong())
            java.io.File(state, "artifacts/gone").apply { mkdirs() }.resolve(sha256Hex(png)).writeBytes(png)
            old.close()

            val store = Store(panorama.desktop.JdbcSql(java.io.File(state, "panorama.db")), state)
            try {
                assertEquals("ana", store.connectionOf("t"))
                assertEquals(listOf("ana" to 1L), store.conversations())
                assertEquals("kept", store.entries("ana", 0).single().text)
                // What was there before is not marked as new.
                assertEquals(0, store.overview().single().unseen)
                assertNotNull(store.conversationId("ana"))
                assertEquals(2, store.add("ana", true, "text", "next", null, false))
                assertFalse(java.io.File(state, "artifacts/gone").exists())
            } finally {
                store.close()
            }
            val bytes = state.walkTopDown().filter { it.isFile }.map { it.readBytes() }.toList()
            assertTrue(bytes.none { b -> String(b, Charsets.ISO_8859_1).contains("left behind") })
        } finally {
            state.deleteRecursively()
        }
    }
}
