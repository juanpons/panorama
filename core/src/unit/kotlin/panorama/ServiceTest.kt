package panorama

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.awt.Color
import java.io.ByteArrayInputStream
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServiceTest {
    private val none = JsonObject(emptyMap())

    private fun Fixture.ask(connection: String, method: String, params: JsonObject, header: String? = MODERN) =
        runBlocking { service.answer(connection, method, params, header) }

    private fun Fixture.tool(connection: String, name: String, arguments: JsonObject, tasks: Boolean = false, key: String? = null) =
        ask(connection, "tools/call", call(name, arguments, tasks, key))

    private fun seq(result: JsonObject) = result.at("structuredContent", "seq").str()

    private fun entries(result: JsonObject) = result.at("structuredContent", "entries") as JsonArray

    private fun refused(result: JsonObject, word: String) {
        assertEquals(JsonPrimitive(true), result["isError"], "$result")
        assertEquals("complete", result["resultType"].str())
        assertEquals(word, result.at("structuredContent", "error").str())
        assertTrue(result.at("content", 0, "text").str()!!.startsWith(word), "$result")
        assertNotNull(result.at("_meta", "drome/class"))
    }

    @Test
    fun `it keeps the rules of every tool`() = Fixture().use { f ->
        // T-1, T-2: a modern request with no handshake, and server/discover.
        val found = f.ask("ana", "server/discover", modern())
        assertEquals(listOf<String?>(MODERN, OLDER), (found["supportedVersions"] as JsonArray).map { it.str() })
        // T-3: a version it does not speak, in the request or in its header alone.
        val e = assertFailsWith<Fault> { f.ask("ana", "tools/list", modern(version = "1900-01-01"), "1900-01-01") }
        assertEquals(-32022, e.code)
        assertEquals(listOf<String?>(MODERN, OLDER), (e.data!!["supported"] as JsonArray).map { it.str() })
        assertEquals(-32022, assertFailsWith<Fault> { f.ask("ana", "tools/list", none, "1900-01-01") }.code)
        // T-14: the revision before, opened with initialize, its tools listed and called so.
        val opened = f.ask("ana", "initialize", buildJsonObject { put("protocolVersion", OLDER) }, null)
        assertEquals(OLDER, opened["protocolVersion"].str())
        assertEquals(OLDER, f.ask("ana", "initialize", buildJsonObject { put("protocolVersion", "2025-11-25") }, null)["protocolVersion"].str())
        assertEquals(2, (f.ask("ana", "tools/list", none, OLDER)["tools"] as JsonArray).size)
        val posted = f.ask("ana", "tools/call", buildJsonObject { put("name", "post"); put("arguments", text("older")) }, OLDER)
        assertEquals("1", seq(posted))
        // T-4: every tool describes itself.
        val listed = f.ask("ana", "tools/list", modern())["tools"] as JsonArray
        assertEquals(listOf<String?>("post", "messages"), listed.map { it.at("name").str() })
        for (t in listed) {
            assertTrue(t.at("description").str()!!.isNotBlank())
            assertEquals("object", t.at("inputSchema", "type").str())
        }
        // T-5: a result says it is complete; a tool that is not there is no tool's failure.
        assertEquals("complete", f.tool("ana", "messages", none)["resultType"].str())
        assertEquals(-32602, assertFailsWith<Fault> { f.tool("ana", "erase", none) }.code)
        assertEquals(-32601, assertFailsWith<Fault> { f.ask("ana", "nothing", modern()) }.code)
    }

    @Test
    fun `post adds a text, an image, or both, and refuses the rest`() = Fixture().use { f ->
        val png = f.send("ana", picture(8, 8, "png"))
        assertEquals("1", seq(f.tool("ana", "post", text("hello"))))
        assertEquals("2", seq(f.tool("ana", "post", named(png))))
        assertEquals("3", seq(f.tool("ana", "post", JsonObject(text("look") + named(png)))))
        assertEquals("4", seq(f.tool("ana", "post", text("é".repeat(TEXT_LIMIT / 2)))))
        refused(f.tool("ana", "post", none), "bad-arguments")
        refused(f.tool("ana", "post", text("")), "bad-arguments")
        refused(f.tool("ana", "post", buildJsonObject { put("text", 3) }), "bad-arguments")
        refused(f.tool("ana", "post", buildJsonObject { put("text", "x"); put("speak", "no") }), "bad-arguments")
        val long = f.tool("ana", "post", text("é".repeat(TEXT_LIMIT / 2) + "x"))
        refused(long, "message-too-long")
        val said = long.at("content", 0, "text").str()!!
        assertTrue("65537" in said && "65536" in said, said)
        assertEquals(4, f.store.entries("ana", 0).size)
        val entry = f.store.entries("ana", 0)[1]
        assertEquals(Triple("text", null, png), Triple(entry.kind, entry.text, entry.image))
    }

    @Test
    fun `an image is an artifact its connection sent, and a picture`() = Fixture().use { f ->
        val png = f.send("ana", picture(8, 8, "png"))
        // Another connection's artifact is none of this one's.
        refused(f.tool("ben", "post", named(png)), "artifact-not-found")
        refused(f.tool("ana", "post", named(png.copy(bytes = png.bytes + 1))), "bad-arguments")
        refused(f.tool("ana", "post", buildJsonObject { put("image", "sha256:${png.digest}") }), "bad-arguments")
        val words = f.send("ana", "a hundred bytes of text".toByteArray())
        val no = f.tool("ana", "post", named(words))
        refused(no, "not-an-image")
        assertEquals("sha256:${words.digest}", no.at("_meta", "drome/complaint", "artifact").str())
        assertTrue(f.store.entries("ana", 0).isEmpty() && f.store.entries("ben", 0).isEmpty())
    }

    @Test
    fun `one post, once`() = Fixture().use { f ->
        assertEquals("1", seq(f.tool("ana", "post", text("a"), key = "k")))
        assertEquals("2", seq(f.tool("ana", "post", text("b"))))
        assertEquals("1", seq(f.tool("ana", "post", text("a"), key = "k")))
        // The key is the conversation's: another connection's post with it is its own.
        assertEquals("1", seq(f.tool("ben", "post", text("c"), key = "k")))
        assertEquals(2, f.store.entries("ana", 0).size)
    }

    @Test
    fun `messages gives a connection its own conversation, with no speak`() = Fixture().use { f ->
        f.tool("ana", "post", buildJsonObject { put("text", "from ana"); put("speak", false) })
        f.tool("ben", "post", text("from ben"))
        f.store.add("ana", true, "voice", "turn left", null, false)
        val found = entries(f.tool("ana", "messages", none))
        assertEquals(listOf<Pair<String?, String?>>("from ana" to "ana", "turn left" to "person"), found.map { it.at("text").str() to it.at("from").str() })
        assertEquals(listOf<String?>("text", "voice"), found.map { it.at("kind").str() })
        assertTrue(found.all { it.at("speak") == null && it.at("at").str()!!.endsWith("Z") })
        assertEquals(1, entries(f.tool("ana", "messages", buildJsonObject { put("after", 1) })).size)
        assertEquals(1, entries(f.tool("ben", "messages", none)).size)
        refused(f.tool("ana", "messages", buildJsonObject { put("after", -1) }), "bad-arguments")
        refused(f.tool("ana", "messages", buildJsonObject { put("wait", "long") }), "bad-arguments")
        // The person's side is given speak with a connection's entry, and with it alone.
        val shown = f.store.entries("ana", 0).map { f.service.entryJson("ana", it, forPerson = true) }
        assertEquals(listOf(JsonPrimitive(false), null), shown.map { it["speak"] })
    }

    @Test
    fun `an answer shows its newest four photos, scaled`() = Fixture().use { f ->
        val colours = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW, Color.MAGENTA, Color.CYAN)
        colours.forEachIndexed { i, c ->
            val data = picture(if (i == 5) 4000 else 640, if (i == 5) 3000 else 480, "jpeg", c)
            f.store.add("ana", true, "photo", null, f.send("ana", data), false)
        }
        val result = f.tool("ana", "messages", buildJsonObject { put("after", 1) })
        assertEquals(5, entries(result).size)
        assertEquals("image/jpeg", entries(result)[0].at("image", "mediaType").str())
        val blocks = (result["content"] as JsonArray).filter { it.at("type").str() == "image" }
        assertEquals(4, blocks.size)
        val seen = blocks.map { ImageIO.read(ByteArrayInputStream(Base64.getDecoder().decode(it.at("data").str()))) }
        assertEquals(listOf(640 to 480, 640 to 480, 640 to 480, 1568 to 1176), seen.map { it.width to it.height })
        for ((image, colour) in seen.zip(colours.drop(2))) {
            val middle = Color(image.getRGB(image.width / 2, image.height / 2))
            assertTrue(listOf(middle.red - colour.red, middle.green - colour.green, middle.blue - colour.blue).all { it in -40..40 }, "$middle is not $colour")
        }
        // An erased photo is neither named nor shown.
        f.store.erase("ana", 6)
        val after = f.tool("ana", "messages", buildJsonObject { put("after", 5) })
        assertEquals(JsonPrimitive(true), entries(after)[0].at("erased"))
        assertNull(entries(after)[0].at("image"))
        assertEquals(1, (after["content"] as JsonArray).size)
    }

    @Test
    fun `a read that waits is a task for a client that declares tasks`() = Fixture().use { f ->
        val read = buildJsonObject { put("after", 0); put("wait", 2) }
        val task = f.tool("ana", "messages", read, tasks = true, key = "k1")
        assertEquals("task" to "working", task["resultType"].str() to task["status"].str())
        assertEquals(JsonNull, task["ttlMs"])
        val id = task["taskId"].str()!!
        // T-8: the same key, the same task.
        assertEquals(id, f.tool("ana", "messages", read, tasks = true, key = "k1")["taskId"].str())
        val get = modern(buildJsonObject { put("taskId", id) }, tasks = true)
        assertEquals("working", f.ask("ana", "tasks/get", get)["status"].str())
        // Another connection's task is none of this one's.
        assertEquals(-32602, assertFailsWith<Fault> { f.ask("ben", "tasks/get", get) }.code)
        f.store.add("ana", true, "text", "late", null, false)
        val got = f.ask("ana", "tasks/get", get)
        assertEquals("completed", got["status"].str())
        assertEquals("late", got.at("result", "structuredContent", "entries", 0, "text").str())
        // T-9: a cancelled task stays cancelled; one that completed stays completed.
        val other = f.tool("ana", "messages", buildJsonObject { put("after", 1); put("wait", 2) }, tasks = true)
        val otherGet = modern(buildJsonObject { put("taskId", other["taskId"].str()) }, tasks = true)
        assertEquals("complete", f.ask("ana", "tasks/cancel", otherGet)["resultType"].str())
        assertEquals("cancelled", f.ask("ana", "tasks/get", otherGet)["status"].str())
        f.store.add("ana", true, "text", "later", null, false)
        assertEquals("cancelled", f.ask("ana", "tasks/get", otherGet)["status"].str())
        f.ask("ana", "tasks/cancel", get)
        assertEquals("completed", f.ask("ana", "tasks/get", get)["status"].str())
        // With something to give, a read that waits is answered in the call.
        assertEquals("complete", f.tool("ana", "messages", read, tasks = true)["resultType"].str())
    }

    @Test
    fun `a read that waits is held for a client that declares none`() = Fixture().use { f ->
        // With nothing added: answered with none once its second has passed, never a task (T-7).
        val began = System.nanoTime()
        val got = f.tool("ana", "messages", buildJsonObject { put("wait", 1) })
        assertEquals("complete", got["resultType"].str())
        assertEquals(0, entries(got).size)
        assertTrue(System.nanoTime() - began >= 900_000_000)
        // With an entry meanwhile: answered at the entry. The revision before is held the same.
        runBlocking {
            val held = async {
                f.service.answer("ana", "tools/call", buildJsonObject {
                    put("name", "messages")
                    put("arguments", buildJsonObject { put("wait", 30) })
                }, OLDER)
            }
            delay(200)
            f.store.add("ana", true, "text", "now", null, false)
            f.service.entryAdded()
            val answered = withTimeout(5000) { held.await() }
            assertEquals("now", answered.at("structuredContent", "entries", 0, "text").str())
        }
    }
    @Test
    fun `a removed connection's waiting reads end, and give a connection added again nothing of before`() = Fixture().use { f ->
        val task = f.tool("ana", "messages", buildJsonObject { put("wait", 30) }, tasks = true, key = "k")
        val get = modern(buildJsonObject { put("taskId", task["taskId"].str()) }, tasks = true)
        runBlocking {
            val held = async { f.tool("ana", "messages", buildJsonObject { put("wait", 30) }) }
            delay(200)
            f.service.removeConnection("ana")
            f.service.addConnection("ana")
            f.service.personAdds("ana", "text", "for the new ana")
            val answered = withTimeout(5000) { held.await() }
            assertEquals(0, entries(answered).size)
        }
        // The task was the conversation removed: the new one is not given it, by its id or its key.
        assertEquals(-32602, assertFailsWith<Fault> { f.ask("ana", "tasks/get", get) }.code)
        val again = f.tool("ana", "messages", buildJsonObject { put("wait", 30) }, tasks = true, key = "k")
        assertEquals("complete", again["resultType"].str())
        assertEquals("for the new ana", entries(again).single().jsonObject["text"].str())
    }
}
