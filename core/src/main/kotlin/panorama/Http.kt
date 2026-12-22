package panorama

import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveStream
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** The largest request taken at `/mcp` and for a person's entry: a text, in JSON, with room to spare. */
private const val BODY_LIMIT = 1L shl 20

/** How much of a body that is refused is still read, so that whoever sends it hears the refusal. */
private const val DRAIN_LIMIT = 256L shl 20

private val ARTIFACT = Regex("/mcp/artifacts/([^/]+)")
private val CONVERSATION = Regex("/person/conversations/([a-z0-9-]{1,64})/(entries|photos)")
private val ERASE = Regex("/person/conversations/([a-z0-9-]{1,64})/entries/([0-9]{1,18})/erase")
private val CONNECTION = Regex("/person/connections/([^/]*)")

/** A body received into a file: its SHA-256 and its size. */
private class Received(val file: File, val digest: String, val bytes: Long, val head: ByteArray)

/**
 * panorama over HTTP: the connections' address and, where it is served, the person's (FS-16).
 *
 * - **The connections' address** answers `POST /mcp`, one JSON-RPC request each, and the artifact
 *   routes under it, `/mcp/artifacts/<hex>` (FS-13; TOOLS.md, T-12), to a connection's token as
 *   `Authorization: Bearer`; any other request there is answered 401 (FS-2). Nothing under
 *   `/person` is answered there: 404, whatever it carries.
 * - **The person's address** answers the routes of the person's side to the person's token, and
 *   401 to anything else.
 */
class Http(private val store: Store, private val service: Service) {

    /** Serves the connections' address until it is closed. */
    fun serveConnections(host: String, port: Int): Listening = serve(host, port) { atConnections(it) }

    /** Serves the person's side until it is closed. */
    fun servePerson(host: String, port: Int): Listening = serve(host, port) { person(it) }

    private fun serve(host: String, port: Int, handle: suspend (ApplicationCall) -> Unit): Listening {
        val module: Application.() -> Unit = {
            intercept(ApplicationCallPipeline.Call) {
                try {
                    // The store blocks its thread, so no request is answered on the engine's own.
                    withContext(Dispatchers.IO) { handle(call) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // What went wrong, and never what was sent: a text may be erased tomorrow.
                    System.err.println("panorama: ${call.request.httpMethod.value} ${call.request.path()}: ${e::class.simpleName}")
                    runCatching { call.json(HttpStatusCode.InternalServerError, error("panorama could not answer: ${e::class.simpleName}")) }
                }
                finish()
            }
        }
        val server = embeddedServer(CIO, port = port, host = host, module = module)
        server.start(wait = false)
        val taken = runBlocking { server.engine.resolvedConnectors().first().port }
        return Listening(taken, server)
    }

    /** An address served: the port it took. Closing it stops answering there, within 2 seconds. */
    class Listening internal constructor(val port: Int, private val server: EmbeddedServer<*, *>) : AutoCloseable {
        override fun close() = server.stop(100, 2000)
    }

    // --- what every answer is made of

    private fun error(why: String) = buildJsonObject { put("error", why) }

    private suspend fun ApplicationCall.json(status: HttpStatusCode, body: JsonElement, close: Boolean = false) {
        if (close) response.header("Connection", "close")
        respondText(body.toString(), ContentType.Application.Json, status)
    }

    private suspend fun ApplicationCall.empty(status: HttpStatusCode) = respondBytes(ByteArray(0), null, status)

    private fun ApplicationCall.bearer(): String? {
        val value = request.header("Authorization") ?: return null
        val space = value.indexOf(' ')
        if (space < 0 || !value.substring(0, space).equals("Bearer", ignoreCase = true)) return null
        return value.substring(space + 1).trim().takeIf { it.isNotEmpty() }
    }

    private fun ApplicationCall.declaredLength(): Long? = request.header("Content-Length")?.toLongOrNull()

    private fun ApplicationCall.hasBody(): Boolean = (declaredLength() ?: 0) > 0 || request.header("Transfer-Encoding") != null

    /**
     * Answers a request that is refused before its body is read. A sender that waits to be told
     * to go on (`Expect: 100-continue`) is answered at once and sends nothing; any other has
     * its body read and dropped first, so that it reads the answer and not a closed connection.
     */
    private suspend fun ApplicationCall.refuse(status: HttpStatusCode, why: String) {
        if (hasBody() && request.header("Expect") == null) {
            runCatching {
                receiveStream().use { input ->
                    val buffer = ByteArray(1 shl 16)
                    var left = DRAIN_LIMIT
                    while (left > 0) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        left -= n
                    }
                }
            }
        }
        json(status, error(why), close = true)
    }

    /** The whole body, or null when it is over `limit` bytes. */
    private fun whole(input: InputStream, limit: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > limit) return null
        }
    }

    /** The body, received into a file of the store's; null, the file removed, when it is over the artifact limit. */
    private suspend fun ApplicationCall.received(): Received? {
        val file = store.newIncoming()
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var head = ByteArray(0)
            receiveStream().use { input ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > ARTIFACT_LIMIT) {
                            // The rest is read and dropped: its sender then reads the refusal.
                            var left = DRAIN_LIMIT
                            while (left > 0) {
                                val m = input.read(buffer)
                                if (m < 0) break
                                left -= m
                            }
                            break
                        }
                        if (head.size < 8) head = (head + buffer.copyOf(n)).copyOf(minOf(8, head.size + n))
                        digest.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                    }
                }
            }
            if (total > ARTIFACT_LIMIT) {
                file.delete()
                return null
            }
            return Received(file, hex(digest.digest()), total, head)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    private fun tooLarge() = "the body is over ${ARTIFACT_LIMIT shr 20} MiB, the most an artifact may be"

    // --- the connection's address

    private suspend fun atConnections(call: ApplicationCall) {
        val path = call.request.path()
        val method = call.request.httpMethod
        // The person's side is not here, whoever asks (FS-16).
        if (path == "/person" || path.startsWith("/person/")) return call.refuse(HttpStatusCode.NotFound, "there is nothing at $path")
        // Who asks, before anything is read of what is asked (FS-2).
        val connection = call.bearer()?.let { store.connectionOf(it) }
        if (connection == null) {
            call.response.header("WWW-Authenticate", "Bearer")
            return call.refuse(HttpStatusCode.Unauthorized, "unauthorized: the request carries no token of a connection of this panorama")
        }
        val artifact = ARTIFACT.matchEntire(path)
        when {
            path == "/mcp" && method == HttpMethod.Post -> mcp(call, connection)
            path == "/mcp" -> call.refuse(HttpStatusCode.MethodNotAllowed, "panorama answers POST at /mcp")
            artifact != null -> artifact(call, connection, artifact.groupValues[1])
            else -> call.refuse(HttpStatusCode.NotFound, "there is nothing at $path")
        }
    }

    private fun rpcError(id: JsonElement, code: Int, message: String, data: JsonObject? = null) = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("error", buildJsonObject {
            put("code", code)
            put("message", message)
            if (data != null) put("data", data)
        })
    }

    private suspend fun mcp(call: ApplicationCall, connection: String) {
        if ((call.declaredLength() ?: 0) > BODY_LIMIT) return call.refuse(HttpStatusCode.PayloadTooLarge, "a request is $BODY_LIMIT bytes at most")
        val body = call.receiveStream().use { whole(it, BODY_LIMIT) }
            ?: return call.json(HttpStatusCode.PayloadTooLarge, error("a request is $BODY_LIMIT bytes at most"), close = true)
        val message = runCatching { Json.parseToJsonElement(body.toString(Charsets.UTF_8)) }.getOrNull()
            ?: return call.json(HttpStatusCode.BadRequest, rpcError(JsonNull, -32700, "the body is not JSON"))
        val id = message["id"] ?: JsonNull
        val method = message["method"].string
        if (message !is JsonObject || method == null) {
            return call.json(HttpStatusCode.BadRequest, rpcError(id, -32600, "a request is one JSON-RPC object that names its method"))
        }
        // A notification asks for no answer.
        if ("id" !in message) return call.empty(HttpStatusCode.Accepted)
        val params = when (val p = message["params"]) {
            null, JsonNull -> JsonObject(emptyMap())
            is JsonObject -> p
            else -> return call.json(HttpStatusCode.BadRequest, rpcError(id, -32602, "a request's params are an object"))
        }
        try {
            val result = service.answer(connection, method, params, call.request.header("MCP-Protocol-Version"))
            call.json(HttpStatusCode.OK, buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", id)
                put("result", result)
            })
        } catch (e: Fault) {
            call.json(HttpStatusCode.BadRequest, rpcError(id, e.code, e.message ?: "", e.data))
        }
    }

    /** `HEAD`, `GET` and `PUT /mcp/artifacts/<hex>` (FS-13; TOOLS.md, T-12). */
    private suspend fun artifact(call: ApplicationCall, connection: String, name: String) {
        when (call.request.httpMethod) {
            HttpMethod.Put -> {
                if ((call.declaredLength() ?: 0) > ARTIFACT_LIMIT) return call.refuse(HttpStatusCode.PayloadTooLarge, tooLarge())
                if (!isDigest(name)) return call.refuse(HttpStatusCode.BadRequest, "an artifact's address is its SHA-256, 64 characters of lower-case hex")
                // The conversation the body is for: one removed meanwhile, and another of the same name, is not given it.
                val conversation = store.conversationId(connection)
                val got = call.received() ?: return call.json(HttpStatusCode.PayloadTooLarge, error(tooLarge()), close = true)
                if (got.digest != name) {
                    got.file.delete()
                    return call.json(HttpStatusCode.BadRequest, error("the body's SHA-256 is ${got.digest}, not the $name of its address: nothing is stored"))
                }
                val kept = store.keep(connection, got.file, got.digest, got.bytes, imageType(got.head), conversation)
                call.json(HttpStatusCode.OK, buildJsonObject { put("artifact", "sha256:${kept.digest}"); put("bytes", kept.bytes) })
            }
            HttpMethod.Get, HttpMethod.Head -> {
                val (image, file) = store.artifact(connection, name) ?: return call.refuse(HttpStatusCode.NotFound, "you have no artifact $name")
                if (call.request.httpMethod == HttpMethod.Head) return call.empty(HttpStatusCode.OK)
                call.respondOutputStream(image.type?.let(ContentType::parse) ?: ContentType.Application.OctetStream, HttpStatusCode.OK) {
                    file.inputStream().use { it.copyTo(this) }
                }
            }
            else -> call.refuse(HttpStatusCode.MethodNotAllowed, "an artifact is sent with PUT and read with GET or HEAD")
        }
    }

    // --- the person's side (FUNCTIONAL-SPECS.md, "The person's side, with no phone")

    private suspend fun person(call: ApplicationCall) {
        if (call.bearer()?.let { store.isPerson(it) } != true) {
            call.response.header("WWW-Authenticate", "Bearer")
            return call.refuse(HttpStatusCode.Unauthorized, "unauthorized: the request does not carry the person's token")
        }
        val path = call.request.path()
        val method = call.request.httpMethod
        val nothing: suspend () -> Unit = { call.refuse(HttpStatusCode.NotFound, "the person's side has nothing at ${method.value} $path") }
        if (path == "/person/conversations" && method == HttpMethod.Get) {
            return call.json(HttpStatusCode.OK, buildJsonObject {
                putJsonArray("conversations") {
                    store.conversations().forEach { (connection, last) -> add(buildJsonObject { put("connection", connection); put("last", last) }) }
                }
            })
        }
        if (path == "/person/reset") {
            if (method != HttpMethod.Post) return nothing()
            service.reset()
            return call.json(HttpStatusCode.OK, buildJsonObject { put("reset", true) })
        }
        CONNECTION.matchEntire(path)?.let { m -> return personConnection(call, method, m.groupValues[1], nothing) }
        ERASE.matchEntire(path)?.let { m ->
            if (method != HttpMethod.Post) return nothing()
            val (connection, seq) = m.groupValues[1] to m.groupValues[2].toLong()
            if (!service.personErases(connection, seq)) return call.refuse(HttpStatusCode.NotFound, "the conversation $connection has no entry $seq")
            return call.json(HttpStatusCode.OK, buildJsonObject { put("seq", seq); put("erased", true) })
        }
        val m = CONVERSATION.matchEntire(path) ?: return nothing()
        val (connection, what) = m.groupValues[1] to m.groupValues[2]
        if (!store.hasConversation(connection)) return call.refuse(HttpStatusCode.NotFound, "there is no conversation $connection")
        when {
            what == "entries" && method == HttpMethod.Get -> {
                val after = when (val a = call.request.queryParameters["after"]) {
                    null -> 0L
                    else -> a.toLongOrNull()?.takeIf { it >= 0 } ?: return call.json(HttpStatusCode.BadRequest, error("after is an entry's number"))
                }
                call.json(HttpStatusCode.OK, buildJsonObject {
                    putJsonArray("entries") { store.entries(connection, after).forEach { add(service.entryJson(connection, it, forPerson = true)) } }
                })
            }
            what == "entries" && method == HttpMethod.Post -> personEntry(call, connection)
            what == "photos" && method == HttpMethod.Post -> personPhoto(call, connection)
            else -> nothing()
        }
    }

    /**
     * `POST /person/connections/<name>` adds the connection and answers its token, once; `DELETE`
     * removes it and everything of it (FS-30, FS-3), each as the command of the same name does.
     * 409 for a name already added, 400 for one that is no name, 404 for one not there to remove.
     */
    private suspend fun personConnection(call: ApplicationCall, method: HttpMethod, name: String, nothing: suspend () -> Unit) {
        when (method) {
            HttpMethod.Post -> try {
                val token = service.addConnection(name)
                call.json(HttpStatusCode.OK, buildJsonObject { put("connection", name); put("token", token) })
            } catch (e: AlreadyThere) {
                call.refuse(HttpStatusCode.Conflict, e.message ?: "")
            } catch (e: Refused) {
                call.refuse(HttpStatusCode.BadRequest, e.message ?: "")
            }
            HttpMethod.Delete -> try {
                service.removeConnection(name)
                call.json(HttpStatusCode.OK, buildJsonObject { put("connection", name); put("removed", true) })
            } catch (e: Refused) {
                call.refuse(HttpStatusCode.NotFound, e.message ?: "")
            }
            else -> nothing()
        }
    }

    /** The person's text, or the transcript of what they said: a kind and a text, and nothing else (FS-10). */
    private suspend fun personEntry(call: ApplicationCall, connection: String) {
        if ((call.declaredLength() ?: 0) > BODY_LIMIT) return call.refuse(HttpStatusCode.PayloadTooLarge, "an entry is $BODY_LIMIT bytes at most")
        val body = call.receiveStream().use { whole(it, BODY_LIMIT) }
            ?: return call.json(HttpStatusCode.PayloadTooLarge, error("an entry is $BODY_LIMIT bytes at most"), close = true)
        val got = runCatching { Json.parseToJsonElement(body.toString(Charsets.UTF_8)) }.getOrNull() as? JsonObject
        val kind = got?.get("kind").string
        val text = got?.get("text").string
        if (got == null || got.keys != setOf("kind", "text") || kind !in setOf("text", "voice") || text.isNullOrEmpty()) {
            return call.json(
                HttpStatusCode.BadRequest,
                error("an entry is {\"kind\": \"text\" or \"voice\", \"text\": <a text that is not empty>} and nothing else: panorama takes no sound"),
            )
        }
        personTextProblem(text)?.let { return call.json(HttpStatusCode.BadRequest, error("message-too-long: $it")) }
        val seq = service.personAdds(connection, kind!!, text)
        call.json(HttpStatusCode.OK, buildJsonObject { put("seq", seq) })
    }

    /** The person's photo, the body a JPEG or a PNG: an artifact of the conversation, and an entry that names it (FS-11). */
    private suspend fun personPhoto(call: ApplicationCall, connection: String) {
        if ((call.declaredLength() ?: 0) > ARTIFACT_LIMIT) return call.refuse(HttpStatusCode.PayloadTooLarge, tooLarge())
        val conversation = store.conversationId(connection)
        val got = call.received() ?: return call.json(HttpStatusCode.PayloadTooLarge, error(tooLarge()), close = true)
        val type = imageType(got.head)
        if (type == null) {
            got.file.delete()
            return call.json(HttpStatusCode.BadRequest, error("a photo is a JPEG or a PNG"))
        }
        val seq = store.together {
            val image = store.keep(connection, got.file, got.digest, got.bytes, type, conversation)
            store.add(connection, true, "photo", null, image, speak = false)
        }
        service.entryAdded()
        call.json(HttpStatusCode.OK, buildJsonObject { put("seq", seq); put("artifact", "sha256:${got.digest}") })
    }
}
