package panorama

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

const val MODERN = "2026-07-28"

/** The revision before, opened with `initialize`, which panorama answers too (TOOLS.md, T-14). */
const val OLDER = "2025-06-18"
const val VERSION = "0.1.0"

private const val META_VERSION = "io.modelcontextprotocol/protocolVersion"
private const val META_CAPABILITIES = "io.modelcontextprotocol/clientCapabilities"
private const val META_SERVER = "io.modelcontextprotocol/serverInfo"
private const val TASKS = "io.modelcontextprotocol/tasks"
private const val KEY = "drome/idempotencyKey"
private const val CLASS = "drome/class"
private const val COMPLAINT = "drome/complaint"
private const val UNSUPPORTED_VERSION = -32022
private const val UNKNOWN = -32602

/** The longest a read that is no task is held, in seconds (FS-9). */
const val MAX_HOLD = 300L

/** The longer side of a photo as an answer shows it, in pixels, and how many it shows (FS-11). */
const val BLOCK_SIDE = 1568
const val BLOCKS = 4

/** How often a client is asked to ask about a waiting read. */
private const val POLL_MS = 250

/** A task nobody has asked about for this long is forgotten. */
private const val FORGET_MS = 24L * 3600 * 1000

private const val INSTRUCTIONS =
    "panorama puts you in reach of a person holding a phone. post shows them a text or an image, and reads the text aloud; " +
        "messages reads what they sent you, their texts, what they said and their photos, each numbered from 1 in the order it was added. " +
        "You cannot start their camera or their microphone: they send when they choose, so read with messages, and wait with its `wait`."

/**
 * What is wrong with a text the person would add, in a few words; null when nothing is. A text
 * is not empty, and is [TEXT_LIMIT] bytes of UTF-8 at most.
 */
fun personTextProblem(text: String): String? {
    if (text.isEmpty()) return "the text is empty"
    val bytes = text.toByteArray(Charsets.UTF_8).size
    return if (bytes > TEXT_LIMIT) "the text is $bytes bytes, and a text is $TEXT_LIMIT bytes at most" else null
}

/** A JSON-RPC error: what a request that is no tool's own failure is answered with. */
class Fault(val code: Int, message: String, val data: JsonObject? = null) : Exception(message)

internal val JsonElement?.string: String? get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
internal val JsonElement?.whole: Long? get() = (this as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
internal val JsonElement?.flag: Boolean? get() = (this as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
internal val JsonElement?.present: Boolean get() = this != null && this !is JsonNull
internal operator fun JsonElement?.get(member: String): JsonElement? = (this as? JsonObject)?.get(member)

private fun now(): String = Instant.now().toString()

/** A waiting read, kept as a task: it lives in this process, and is its connection's alone. */
private class Task(val connection: String, val conversation: String?, val after: Long, val key: String?, val created: String) {
    var cancelled = false
    var asked = System.currentTimeMillis()
}

/**
 * panorama as an MCP server (FS-1 to FS-12; drome's specs/TOOLS.md): what each request of a
 * connection is answered, whatever carried it. The protocol is written by hand, with drome's agora
 * as its model: the revision 2026-07-28, stateless, with no `initialize`, and the revision
 * 2025-06-18 with it.
 *
 * - **Its tools** are `post` and `messages`, on the connection's own conversation (FS-4). Each answers
 *   `structuredContent`, the same object as its first text; a refusal is an error result whose
 *   text begins with its word and whose `structuredContent` holds it as `error`.
 * - **A read that waits** (FS-9): `messages` with `wait` and nothing above `after` is, to a
 *   call that declares the tasks extension, a task that completes at the next entry; to any
 *   other call the read is held for `wait` seconds, 300 at most. A task keeps no result: each
 *   `tasks/get` reads the conversation again, so what was erased meanwhile is not given.
 */
class Service(private val store: Store, private val pictures: Pictures) {
    private val random = SecureRandom()
    private val tasks = HashMap<String, Task>()

    /** Counts the entries added: a held read waits for it to move. */
    private val added = MutableStateFlow(0L)

    /** Who is told of each change: the app's screens. */
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /**
     * Calls `listener`, on the thread that made the change, after each change to what the
     * service holds: an entry added or erased, a connection added or removed, a reset. Closing the
     * answer stops it.
     */
    fun listen(listener: () -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }

    /** Tells the listeners that what the service holds changed. */
    fun changed() {
        for (listener in listeners) runCatching { listener() }
    }

    /** Who is told of each post a connection adds: the app, which reads it aloud and notifies it. */
    private val posts = CopyOnWriteArrayList<(String, Long) -> Unit>()

    /**
     * Calls `listener` with the connection and the entry's number, on the thread that added it,
     * after each entry a connection's `post` adds: not for a post answered by a key the
     * conversation had taken, which adds nothing. Closing the answer stops it.
     */
    fun listenPosts(listener: (connection: String, seq: Long) -> Unit): AutoCloseable {
        posts.add(listener)
        return AutoCloseable { posts.remove(listener) }
    }

    private fun posted(connection: String, seq: Long) {
        entryAdded()
        for (listener in posts) runCatching { listener(connection, seq) }
    }

    /** Says that an entry was added, by a connection or by the person: held reads look again. */
    fun entryAdded() {
        added.update { it + 1 }
        changed()
    }

    /**
     * The person adds a text, or the transcript of what they said (`kind` `text` or `voice`),
     * to `connection`'s conversation: its number. Whoever calls it has checked the text: not empty, and
     * [TEXT_LIMIT] bytes at most (see [personTextProblem]).
     */
    fun personAdds(connection: String, kind: String, text: String): Long {
        require(kind == "text" || kind == "voice") { "the person adds a text or a transcript" }
        val seq = store.add(connection, true, kind, text, null, speak = false)
        entryAdded()
        return seq
    }

    /**
     * The person adds a photo to `connection`'s conversation (FS-11, FS-22): `data`, a JPEG or a
     * PNG, kept as the conversation's artifact, and an entry of kind `photo` naming it. Its
     * number; [Refused] for bytes that are neither, or a conversation that is not there.
     */
    fun personPhoto(connection: String, data: ByteArray): Long {
        val type = imageType(data.copyOf(minOf(8, data.size))) ?: throw Refused("a photo is a JPEG or a PNG")
        if (data.size > ARTIFACT_LIMIT) throw Refused("a photo is $ARTIFACT_LIMIT bytes at most")
        val conversation = store.conversationId(connection) ?: throw NotThere("there is no conversation $connection")
        val file = store.newIncoming()
        val seq = try {
            file.writeBytes(data)
            store.together {
                val image = store.keep(connection, file, sha256Hex(data), data.size.toLong(), type, conversation)
                store.add(connection, true, "photo", null, image, speak = false)
            }
        } finally {
            file.delete()
        }
        entryAdded()
        return seq
    }

    /**
     * The person erases the entry `seq` of `connection`'s conversation (FS-14, FS-27): false when
     * it has none. The listeners are told.
     */
    fun personErases(connection: String, seq: Long): Boolean {
        val erased = store.erase(connection, seq)
        if (erased) changed()
        return erased
    }

    /**
     * Adds the connection `name`, with a new, empty conversation: its token, given once. The
     * listeners are told.
     */
    fun addConnection(name: String): String {
        val token = store.addConnection(name)
        changed()
        return token
    }

    /**
     * Removes the connection `name` and everything of it (FS-3): its conversation's tasks are
     * forgotten, and a read of it held meanwhile is answered with no entries. The listeners are
     * told.
     */
    fun removeConnection(name: String) {
        synchronized(tasks) {
            store.removeConnection(name)
            tasks.values.removeIf { it.connection == name }
        }
        entryAdded()
    }

    /**
     * Empties the service (FS-30): the store loses every connection, conversation, entry and artifact,
     * every waiting read's task is forgotten, and a read held meanwhile is answered with no
     * entries, so that nothing of a conversation before the reset reaches a connection added after it.
     */
    fun reset() {
        synchronized(tasks) {
            store.reset()
            tasks.clear()
        }
        entryAdded()
    }

    // --- the tools, as `tools/list` gives them

    private val image = buildJsonObject {
        put("type", "object")
        put("description", "An artifact: bytes named by their SHA-256.")
        putJsonObject("properties") {
            putJsonObject("artifact") { put("type", "string"); put("description", "sha256:<hex>, the SHA-256 of the bytes.") }
            putJsonObject("bytes") { put("type", "integer"); put("description", "How many bytes they are.") }
            putJsonObject("mediaType") { put("type", "string") }
        }
        putJsonArray("required") { add("artifact"); add("bytes") }
    }

    private val entrySchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("seq") { put("type", "integer"); put("description", "The entry's number in the conversation, from 1.") }
            putJsonObject("from") { put("type", "string"); put("description", "person, or your own name for what you posted.") }
            putJsonObject("at") { put("type", "string"); put("description", "When it was added, RFC 3339 in UTC.") }
            putJsonObject("kind") {
                put("type", "string")
                putJsonArray("enum") { add("text"); add("voice"); add("photo") }
                put("description", "text; voice, whose text is the transcript of what the person said; or photo.")
            }
            putJsonObject("text") { put("type", "string") }
            put("image", image)
            putJsonObject("erased") { put("type", "boolean"); put("description", "True, with no text or image, for an entry the person erased.") }
        }
        putJsonArray("required") { add("seq"); add("from"); add("at"); add("kind") }
    }

    val tools: JsonArray = buildJsonArray {
        add(buildJsonObject {
            put("name", "post")
            put(
                "description",
                "Show a text, an image, or both to the person holding the phone; the answer is the entry's number in your conversation, seq. " +
                    "The text is read aloud to them unless speak is false. An image is an artifact you sent first: PUT its bytes, a JPEG or a PNG " +
                    "of 32 MiB at most, to <this endpoint>/artifacts/<the SHA-256 of the bytes, in hex> with your token, then name it here as " +
                    "{\"artifact\": \"sha256:<hex>\", \"bytes\": <their size>}. Give a text, an image, or both. A text longer than 65536 bytes of " +
                    "UTF-8 is refused message-too-long. The person answers in their own time: read what they send with messages.",
            )
            putJsonObject("inputSchema") {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("text") { put("type", "string"); put("description", "What to show the person, and to read aloud to them.") }
                    put("image", image)
                    putJsonObject("speak") { put("type", "boolean"); put("default", true); put("description", "False to show the text without reading it aloud.") }
                }
                put("additionalProperties", false)
            }
            putJsonObject("outputSchema") {
                put("type", "object")
                putJsonObject("properties") { putJsonObject("seq") { put("type", "integer") } }
                putJsonArray("required") { add("seq") }
            }
        })
        add(buildJsonObject {
            put("name", "messages")
            put(
                "description",
                "Read the entries of your conversation with the person numbered above `after` (0, or left out, for all), oldest first: what the person " +
                    "sent, a text, the transcript of what they said (kind voice) or a photo, and what you posted. A photo's image names an artifact, " +
                    "fetched with GET <this endpoint>/artifacts/<hex> and your token; the newest four photos of an answer are also shown in it as " +
                    "images, scaled down. An entry the person erased is given with erased true and no text or image. With `wait`, when there is " +
                    "nothing above `after` yet: a client that declares tasks is given a task that completes at the next entry; any other is answered " +
                    "after at most that many seconds, 300 at most. To follow the conversation, call again with `after` set to the last seq you were given.",
            )
            putJsonObject("inputSchema") {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("after") { put("type", "integer"); put("minimum", 0); put("default", 0); put("description", "The number above which entries are given.") }
                    putJsonObject("wait") { put("type", "integer"); put("minimum", 0); put("description", "Seconds to wait for an entry when there is none.") }
                }
                put("additionalProperties", false)
            }
            putJsonObject("outputSchema") {
                put("type", "object")
                putJsonObject("properties") { putJsonObject("entries") { put("type", "array"); put("items", entrySchema) } }
                putJsonArray("required") { add("entries") }
            }
        })
    }

    // --- results

    private fun done(structured: JsonObject, blocks: List<JsonObject> = emptyList()) = buildJsonObject {
        put("resultType", "complete")
        putJsonArray("content") {
            add(buildJsonObject { put("type", "text"); put("text", structured.toString()) })
            blocks.forEach { add(it) }
        }
        put("structuredContent", structured)
        put("isError", false)
    }

    /** A tool's own refusal: a result, never a JSON-RPC error, its text beginning with its word (T-5). */
    private fun refusal(word: String, why: String, klass: String, complaint: String? = null, more: JsonObjectBuilder.() -> Unit = {}) = buildJsonObject {
        put("resultType", "complete")
        putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "$word: $why") }) }
        putJsonObject("structuredContent") { put("error", word); more() }
        put("isError", true)
        putJsonObject("_meta") {
            put(CLASS, klass)
            if (complaint != null) putJsonObject(COMPLAINT) { put("artifact", "sha256:$complaint"); put("reason", why) }
        }
    }

    private fun badArguments(why: String) = refusal("bad-arguments", why, "underspecified")

    /** An entry as a connection is given it; the person's side adds `speak` (FS-7). */
    fun entryJson(connection: String, e: Entry, forPerson: Boolean = false) = buildJsonObject {
        put("seq", e.seq)
        put("from", if (e.person) "person" else connection)
        put("at", e.at)
        put("kind", e.kind)
        if (e.erased) {
            put("erased", true)
        } else {
            e.text?.let { put("text", it) }
            e.image?.let { i ->
                putJsonObject("image") {
                    put("artifact", "sha256:${i.digest}")
                    put("bytes", i.bytes)
                    i.type?.let { put("mediaType", it) }
                }
            }
        }
        if (forPerson && !e.person) put("speak", e.speak)
    }

    /** The entries above `after`, with an image block for each of the newest four photos (FS-11). */
    private fun read(connection: String, after: Long): JsonObject {
        val found = store.entries(connection, after)
        val blocks = found.filter { it.kind == "photo" && it.image != null && !it.erased }.takeLast(BLOCKS).mapNotNull { e ->
            val data = store.artifact(connection, e.image!!.digest)?.second?.let { runCatching { it.readBytes() }.getOrNull() } ?: return@mapNotNull null
            val jpeg = runCatching { pictures.jpeg(data, BLOCK_SIDE) }.getOrNull() ?: return@mapNotNull null
            buildJsonObject {
                put("type", "image")
                put("data", Base64.getEncoder().encodeToString(jpeg))
                put("mimeType", "image/jpeg")
            }
        }
        return done(buildJsonObject { putJsonArray("entries") { found.forEach { add(entryJson(connection, it)) } } }, blocks)
    }

    // --- post

    private fun post(connection: String, args: JsonObject, key: String?): JsonObject {
        // One post, once: a key the conversation has taken answers its entry, whatever else is sent.
        if (key != null) store.seqOfKey(connection, key)?.let { return done(buildJsonObject { put("seq", it) }) }
        val text = when (val t = args["text"]) {
            null, JsonNull -> null
            else -> t.string ?: return badArguments("text is what to show the person, a string")
        }?.takeIf { it.isNotEmpty() }
        val speak = when (val s = args["speak"]) {
            null, JsonNull -> true
            else -> s.flag ?: return badArguments("speak is true or false")
        }
        val named = args["image"].takeIf { it.present }
        if (text == null && named == null) return badArguments("post takes a text, an image, or both, and was given neither")
        if (text != null) {
            val bytes = text.toByteArray(Charsets.UTF_8).size
            if (bytes > TEXT_LIMIT) {
                return refusal("message-too-long", "the text is $bytes bytes, and a text is $TEXT_LIMIT bytes at most", "underspecified") {
                    put("bytes", bytes)
                    put("maxBytes", TEXT_LIMIT)
                }
            }
        }
        if (named == null) {
            val seq = store.add(connection, false, "text", text, null, speak, key)
            posted(connection, seq)
            return done(buildJsonObject { put("seq", seq) })
        }
        val digest = named["artifact"].string?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.takeIf(::isDigest)
        val size = named["bytes"].whole
        if (digest == null || size == null) {
            return badArguments("image names an artifact you sent, as {\"artifact\": \"sha256:<hex>\", \"bytes\": <its size>}")
        }
        // The artifact is looked for and the entry added together, so that no erasure comes between.
        var added: Long? = null
        val answer = store.together {
            val (kept, _) = store.artifact(connection, digest)
                ?: return@together refusal(
                    "artifact-not-found",
                    "you sent no artifact sha256:$digest: PUT its bytes to <this endpoint>/artifacts/$digest first",
                    "underspecified",
                ) { put("artifact", "sha256:$digest") }
            if (kept.bytes != size) {
                return@together badArguments("the artifact sha256:$digest is ${kept.bytes} bytes, and image gives its bytes as $size")
            }
            if (kept.type == null) {
                return@together refusal("not-an-image", "the artifact sha256:$digest is neither a JPEG nor a PNG", "capability", complaint = digest) {
                    put("artifact", "sha256:$digest")
                }
            }
            val seq = store.add(connection, false, "text", text, kept, speak, key)
            added = seq
            done(buildJsonObject { put("seq", seq) })
        }
        added?.let { posted(connection, it) }
        return answer
    }

    // --- messages, and the read that waits

    private fun taskWire(id: String, t: Task, connection: String): JsonObject {
        val completed = !t.cancelled && store.hasEntriesAbove(connection, t.after)
        return buildJsonObject {
            put("taskId", id)
            put("status", if (t.cancelled) "cancelled" else if (completed) "completed" else "working")
            put("statusMessage", if (t.cancelled) "cancelled" else if (completed) "done" else "waiting for an entry above ${t.after}")
            put("createdAt", t.created)
            put("lastUpdatedAt", now())
            put("ttlMs", JsonNull)
            put("pollIntervalMs", POLL_MS)
            if (completed) put("result", read(connection, t.after))
        }
    }

    private fun withType(wire: JsonObject, type: String) = JsonObject(wire + ("resultType" to JsonPrimitive(type)))

    private suspend fun messages(connection: String, args: JsonObject, key: String?, declares: Boolean): JsonObject {
        val after = when (val a = args["after"]) {
            null, JsonNull -> 0L
            else -> a.whole?.takeIf { it >= 0 } ?: return badArguments("after is an entry's number, a whole number that is not negative")
        }
        val wait = when (val w = args["wait"]) {
            null, JsonNull -> 0L
            else -> w.whole?.takeIf { it >= 0 } ?: return badArguments("wait is a whole number of seconds that is not negative")
        }
        if (wait == 0L) return read(connection, after)
        if (declares) {
            synchronized(tasks) {
                // The call sent again with the key of a task that is kept: that task, and no other (T-8).
                if (key != null) {
                    val conversation = store.conversationId(connection)
                    tasks.entries.firstOrNull { it.value.connection == connection && it.value.conversation == conversation && it.value.key == key }?.let { (id, t) ->
                        t.asked = System.currentTimeMillis()
                        return withType(taskWire(id, t, connection), "task")
                    }
                }
            }
            if (store.hasEntriesAbove(connection, after)) return read(connection, after)
            synchronized(tasks) {
                val old = System.currentTimeMillis() - FORGET_MS
                tasks.values.removeIf { it.asked < old }
                val id = hex(ByteArray(16).also(random::nextBytes))
                val t = Task(connection, store.conversationId(connection), after, key, now())
                tasks[id] = t
                return withType(taskWire(id, t, connection), "task")
            }
        }
        // Held, for a client that declares no tasks (T-7): answered with what was added, or with
        // none once the seconds have passed.
        val until = System.nanoTime() + minOf(wait, MAX_HOLD) * 1_000_000_000
        // The conversation read: one removed or reset meanwhile gives nothing, not even to a
        // connection added again under its name (FS-3, FS-30).
        val conversation = store.conversationId(connection)
        while (true) {
            // Read before looking, so that an entry added between the look and the wait wakes it.
            val seen = added.value
            if (store.conversationId(connection) != conversation) return done(buildJsonObject { putJsonArray("entries") {} })
            val left = (until - System.nanoTime()) / 1_000_000
            if (left <= 0 || store.hasEntriesAbove(connection, after)) return read(connection, after)
            withTimeoutOrNull(left) { added.first { it != seen } }
        }
    }

    private suspend fun call(connection: String, params: JsonObject, declares: Boolean): JsonObject {
        val name = params["name"].string ?: throw Fault(UNKNOWN, "a call names its tool: this server's tools are post and messages")
        val args = when (val a = params["arguments"]) {
            null, JsonNull -> JsonObject(emptyMap())
            is JsonObject -> a
            else -> return badArguments("a call's arguments are an object")
        }
        val key = params["_meta"][KEY].string
        return when (name) {
            "post" -> post(connection, args, key)
            "messages" -> messages(connection, args, key, declares)
            else -> throw Fault(UNKNOWN, "no tool $name: this server's tools are post and messages")
        }
    }

    private fun task(connection: String, params: JsonObject, cancel: Boolean): JsonObject {
        val id = params["taskId"].string.orEmpty()
        val t = synchronized(tasks) { tasks[id]?.takeIf { it.connection == connection && it.conversation == store.conversationId(connection) } }
            ?: throw Fault(UNKNOWN, "no task $id: a task lives in the panorama process that made it, and is its connection's alone")
        synchronized(t) {
            t.asked = System.currentTimeMillis()
            if (cancel) {
                // A task that has not completed is cancelled, and stays so (T-9).
                if (!t.cancelled && !store.hasEntriesAbove(connection, t.after)) t.cancelled = true
                return buildJsonObject { put("resultType", "complete") }
            }
            return withType(taskWire(id, t, connection), "complete")
        }
    }

    // --- the two revisions

    private fun unsupported(requested: String?) = Fault(
        UNSUPPORTED_VERSION,
        "Unsupported protocol version",
        buildJsonObject {
            putJsonArray("supported") { add(MODERN); add(OLDER) }
            put("requested", requested)
        },
    )

    private fun serverInfo() = buildJsonObject { put("name", "panorama"); put("version", VERSION) }

    /**
     * The answer to one request of the connection `connection`: its result, or a `Fault`. `header` is
     * the request's `MCP-Protocol-Version`, which the revision before sends once its handshake
     * is made. A request that names its version in `_meta` is the modern revision's.
     */
    suspend fun answer(connection: String, method: String, params: JsonObject, header: String?): JsonObject {
        val version = params["_meta"][META_VERSION].string
        return when {
            version != null -> modern(connection, method, params, version)
            header == null || header == OLDER || method == "initialize" -> older(connection, method, params)
            else -> throw unsupported(header)
        }
    }

    private suspend fun modern(connection: String, method: String, params: JsonObject, version: String): JsonObject {
        if (version != MODERN) throw unsupported(version)
        return when (method) {
            "server/discover" -> buildJsonObject {
                put("resultType", "complete")
                putJsonArray("supportedVersions") { add(MODERN); add(OLDER) }
                putJsonObject("capabilities") {
                    putJsonObject("tools") {}
                    putJsonObject("resources") {}
                    putJsonObject("extensions") { putJsonObject(TASKS) {} }
                }
                putJsonObject("_meta") { put(META_SERVER, serverInfo()) }
                put("instructions", INSTRUCTIONS)
            }
            "ping" -> buildJsonObject { put("resultType", "complete") }
            "tools/list" -> buildJsonObject { put("resultType", "complete"); put("tools", tools) }
            "resources/list" -> buildJsonObject { put("resultType", "complete"); put("resources", Brought.list()) }
            "resources/read" -> buildJsonObject { put("resultType", "complete"); put("contents", Brought.read(params["uri"].string)) }
            "tools/call" -> call(connection, params, declares = params["_meta"][META_CAPABILITIES]["extensions"][TASKS].present)
            "tasks/get" -> task(connection, params, cancel = false)
            "tasks/cancel" -> task(connection, params, cancel = true)
            else -> throw Fault(-32601, "no method $method")
        }
    }

    /**
     * The revision before (T-14). `initialize` is answered 2025-06-18 whatever version it asks
     * for, as that revision has a server answer a version it does not speak; no session is
     * opened. Every call is answered as the same call of the modern revision that declares no
     * tasks is: a read that waits is held.
     */
    private suspend fun older(connection: String, method: String, params: JsonObject): JsonObject = when (method) {
        "initialize" -> buildJsonObject {
            put("protocolVersion", OLDER)
            putJsonObject("capabilities") {
                putJsonObject("tools") { put("listChanged", false) }
                putJsonObject("resources") { put("listChanged", false); put("subscribe", false) }
            }
            put("serverInfo", serverInfo())
            put("instructions", INSTRUCTIONS)
        }
        "ping" -> JsonObject(emptyMap())
        "tools/list" -> buildJsonObject { put("tools", tools) }
        "resources/list" -> buildJsonObject { put("resources", Brought.list()) }
        "resources/read" -> buildJsonObject { put("contents", Brought.read(params["uri"].string)) }
        "tools/call" -> call(connection, params, declares = false)
        else -> throw Fault(-32601, "no method $method")
    }
}
