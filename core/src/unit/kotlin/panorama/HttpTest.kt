package panorama

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The two addresses, asked over HTTP as a connection and the person ask them. */
class HttpTest {
    private lateinit var f: Fixture
    private lateinit var person: String
    private var connections = 0
    private var persons = 0
    private val stops = ArrayList<() -> Unit>()
    private val client = HttpClient.newHttpClient()

    @BeforeTest
    fun start() {
        f = Fixture()
        person = f.store.newPersonToken()
        val http = Http(f.store, f.service)
        val a = http.serveConnections("127.0.0.1", 0)
        val b = http.servePerson("127.0.0.1", 0)
        val port = a.port
        val personPort = b.port
        connections = port
        persons = personPort
        stops += { a.close() }
        stops += { b.close() }
    }

    @AfterTest
    fun stop() {
        stops.forEach { it() }
        f.close()
    }

    private fun ask(method: String, port: Int, path: String, token: String?, body: ByteArray? = null, vararg headers: String): Pair<Int, ByteArray> {
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$path"))
            .method(method, body?.let { HttpRequest.BodyPublishers.ofByteArray(it) } ?: HttpRequest.BodyPublishers.noBody())
        if (token != null) request.header("Authorization", "Bearer $token")
        for (i in headers.indices step 2) request.header(headers[i], headers[i + 1])
        val got = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray())
        return got.statusCode() to got.body()
    }

    private fun json(body: ByteArray): JsonElement = Json.parseToJsonElement(body.toString(Charsets.UTF_8))

    private fun rpc(token: String?, method: String, params: JsonElement, id: Int? = 1): Pair<Int, ByteArray> {
        val message = buildJsonObject {
            put("jsonrpc", "2.0")
            if (id != null) put("id", id)
            put("method", method)
            put("params", params)
        }
        return ask("POST", connections, "/mcp", token, message.toString().toByteArray(), "Content-Type", "application/json", "MCP-Protocol-Version", MODERN)
    }

    @Test
    fun `a connection is who its token names`() {
        val (status, body) = rpc(f.anaToken, "tools/call", call("messages", buildJsonObject {}))
        assertEquals(200, status)
        assertEquals(JsonPrimitive(1), json(body).at("id"))
        assertEquals(0, (json(body).at("result", "structuredContent", "entries") as JsonArray).size)
        assertEquals(401, rpc(null, "tools/list", modern()).first)
        assertEquals(401, rpc("x", "tools/list", modern()).first)
        assertEquals(401, rpc(person, "tools/list", modern()).first)
        assertEquals(401, ask("GET", connections, "/mcp/artifacts/${"0".repeat(64)}", null).first)
        assertEquals(401, ask("GET", connections, "/anything", null).first)
    }

    @Test
    fun `the endpoint answers JSON-RPC, and says what is none`() {
        assertEquals(202, rpc(f.anaToken, "notifications/initialized", buildJsonObject {}, id = null).first)
        val (status, body) = rpc(f.anaToken, "tools/list", modern(version = "1900-01-01"))
        assertEquals(400, status)
        assertEquals(JsonPrimitive(-32022), json(body).at("error", "code"))
        assertEquals(400, ask("POST", connections, "/mcp", f.anaToken, "not json".toByteArray()).first)
        assertEquals(405, ask("GET", connections, "/mcp", f.anaToken).first)
        assertEquals(404, ask("GET", connections, "/elsewhere", f.anaToken).first)
        assertEquals(413, ask("POST", connections, "/mcp", f.anaToken, ByteArray((1 shl 20) + 1) { ' '.code.toByte() }).first)
    }

    @Test
    fun `the artifact routes keep what is sent, to the connection it belongs to`() {
        val data = picture(30, 20, "png")
        val at = "/mcp/artifacts/${sha256Hex(data)}"
        assertEquals(404, ask("HEAD", connections, at, f.anaToken).first)
        assertEquals(200, ask("PUT", connections, at, f.anaToken, data).first)
        assertEquals(200, ask("HEAD", connections, at, f.anaToken).first)
        val (status, body) = ask("GET", connections, at, f.anaToken)
        assertEquals(200 to data.toList(), status to body.toList())
        assertEquals(404, ask("GET", connections, at, f.benToken).first)
        assertEquals(404, ask("HEAD", connections, at, f.benToken).first)
        val other = "/mcp/artifacts/${sha256Hex("never sent".toByteArray())}"
        assertEquals(400, ask("PUT", connections, other, f.anaToken, byteArrayOf(0)).first)
        assertEquals(404, ask("HEAD", connections, other, f.anaToken).first)
        assertEquals(400, ask("PUT", connections, "/mcp/artifacts/short", f.anaToken, data).first)
        assertEquals(405, ask("DELETE", connections, at, f.anaToken).first)
        // Nothing half received is left behind.
        assertTrue(java.io.File(f.state, "artifacts/.incoming").list()!!.isEmpty())
    }

    @Test
    fun `the person's side is at the person's address alone`() {
        assertEquals(404, ask("GET", connections, "/person/conversations", person).first)
        assertEquals(401, ask("GET", persons, "/person/conversations", f.anaToken).first)
        assertEquals(401, ask("GET", persons, "/person/conversations", null).first)
        val (status, body) = ask("GET", persons, "/person/conversations", person)
        assertEquals(200, status)
        assertEquals(listOf<String?>("ana", "ben"), (json(body).at("conversations") as JsonArray).map { it.at("connection").str() })
        assertEquals(404, ask("POST", persons, "/mcp", person, "{}".toByteArray()).first)
        assertEquals(404, ask("GET", persons, "/person/conversations/nobody/entries", person).first)
    }

    @Test
    fun `the person's side adds and removes connections, and empties the service`() {
        val (status, body) = ask("POST", persons, "/person/connections/cy", person)
        assertEquals(200, status)
        assertEquals("cy", json(body).at("connection").str())
        val cy = json(body).at("token").str()!!
        assertEquals(200, rpc(cy, "tools/call", call("post", text("hello"))).first)
        assertEquals(409, ask("POST", persons, "/person/connections/cy", person).first)
        for (bad in listOf("Cy", "person", "a%20b", "")) assertEquals(400, ask("POST", persons, "/person/connections/$bad", person).first, bad)
        assertEquals(404, ask("POST", connections, "/person/connections/dee", person).first)
        assertEquals(401, ask("POST", persons, "/person/connections/dee", f.anaToken).first)
        assertEquals("""{"connection":"cy","removed":true}""", ask("DELETE", persons, "/person/connections/cy", person).second.toString(Charsets.UTF_8))
        assertEquals(401, rpc(cy, "tools/list", modern()).first)
        assertEquals(404, ask("DELETE", persons, "/person/connections/cy", person).first)
        assertEquals(404, ask("GET", persons, "/person/connections/cy", person).first)
        // A photo, so that the reset has an artifact to remove.
        val photo = picture(64, 48, "jpeg")
        assertEquals(200, ask("POST", persons, "/person/conversations/ana/photos", person, photo, "Content-Type", "image/jpeg").first)
        assertEquals(404, ask("GET", persons, "/person/reset", person).first)
        assertEquals("""{"reset":true}""", ask("POST", persons, "/person/reset", person).second.toString(Charsets.UTF_8))
        assertEquals(0, (json(ask("GET", persons, "/person/conversations", person).second).at("conversations") as JsonArray).size)
        assertEquals(401, rpc(f.anaToken, "tools/list", modern()).first)
        assertTrue(java.io.File(f.state, "artifacts").listFiles()!!.all { it.name == ".incoming" })
        assertFalse(f.holds(photo))
        // The person's token stays, and a name used before is given a conversation from 1.
        val again = json(ask("POST", persons, "/person/connections/ana", person).second).at("token").str()!!
        assertEquals(0, (json(rpc(again, "tools/call", call("messages", buildJsonObject {})).second).at("result", "structuredContent", "entries") as JsonArray).size)
        assertEquals("1", json(rpc(again, "tools/call", call("post", text("again"))).second).at("result", "structuredContent", "seq").str())
    }

    @Test
    fun `the person adds a text, a transcript and a photo, and erases`() {
        val entries = "/person/conversations/ana/entries"
        fun entry(body: String) = ask("POST", persons, entries, person, body.toByteArray(), "Content-Type", "application/json")
        assertEquals("""{"seq":1}""", entry("""{"kind":"text","text":"b"}""").second.toString(Charsets.UTF_8))
        assertEquals(200, entry("""{"kind":"voice","text":"turn left"}""").first)
        // No sound is taken (FS-10), nor anything else beside a kind and a text.
        assertEquals(400, entry("""{"kind":"voice","text":"x","audio":"AAAA"}""").first)
        assertEquals(400, entry("""{"kind":"photo","text":"x"}""").first)
        assertEquals(400, entry("""{"kind":"text"}""").first)
        assertEquals(400, entry("""{"kind":"text","text":"${"x".repeat(TEXT_LIMIT + 1)}"}""").first)
        val photo = picture(64, 48, "jpeg")
        val (status, body) = ask("POST", persons, "/person/conversations/ana/photos", person, photo, "Content-Type", "image/jpeg")
        assertEquals(200, status)
        assertEquals("3" to "sha256:${sha256Hex(photo)}", json(body).at("seq").str() to json(body).at("artifact").str())
        assertEquals(400, ask("POST", persons, "/person/conversations/ana/photos", person, "no picture".toByteArray()).first)
        // The connection is given the photo, and fetches it; the other connection is not.
        assertEquals(200 to photo.toList(), ask("GET", connections, "/mcp/artifacts/${sha256Hex(photo)}", f.anaToken).let { it.first to it.second.toList() })
        assertEquals(404, ask("GET", connections, "/mcp/artifacts/${sha256Hex(photo)}", f.benToken).first)
        assertEquals(200, rpc(f.anaToken, "tools/call", call("post", text("mine"))).first)
        val shown = json(ask("GET", persons, "$entries?after=2", person).second).at("entries") as JsonArray
        assertEquals(listOf<String?>("photo", "text"), shown.map { it.at("kind").str() })
        assertEquals(JsonPrimitive(true), shown[1].at("speak"))
        assertEquals("""{"seq":3,"erased":true}""", ask("POST", persons, "$entries/3/erase", person).second.toString(Charsets.UTF_8))
        assertEquals(404, ask("POST", persons, "$entries/9/erase", person).first)
        assertEquals(404, ask("GET", connections, "/mcp/artifacts/${sha256Hex(photo)}", f.anaToken).first)
        assertEquals(400, ask("GET", persons, "$entries?after=x", person).first)
    }
}
