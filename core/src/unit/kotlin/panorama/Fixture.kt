package panorama

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import panorama.desktop.ImageIoPictures
import panorama.desktop.open
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO

/** A panorama on a state directory of the test's own, with the connections `ana` and `ben`. */
class Fixture : AutoCloseable {
    val state: File = Files.createTempDirectory("panorama-test-").toFile()
    val store: Store = open(state)
    val service = Service(store, ImageIoPictures())
    val anaToken = store.addConnection("ana")
    val benToken = store.addConnection("ben")

    override fun close() {
        store.close()
        state.deleteRecursively()
    }

    /** Keeps `data` as an artifact `connection` sent, as the route does. */
    fun send(connection: String, data: ByteArray): Image {
        val file = store.newIncoming()
        file.writeBytes(data)
        return store.keep(connection, file, sha256Hex(data), data.size.toLong(), imageType(data.copyOf(minOf(8, data.size))))
    }

    /** Whether any file of the state directory holds `needle`. */
    fun holds(needle: ByteArray): Boolean = state.walkTopDown().filter { it.isFile }.any { file ->
        val data = file.readBytes()
        (0..data.size - needle.size).any { i -> needle.indices.all { data[i + it] == needle[it] } }
    }
}

const val V = "io.modelcontextprotocol/protocolVersion"
const val CAPS = "io.modelcontextprotocol/clientCapabilities"
const val TASKS_EXTENSION = "io.modelcontextprotocol/tasks"

/** `params` as the modern revision sends them, declaring tasks or not. */
fun modern(params: JsonObject = JsonObject(emptyMap()), tasks: Boolean = false, key: String? = null, version: String = MODERN) =
    JsonObject(params + ("_meta" to buildJsonObject {
        put(V, version)
        putJsonObject(CAPS) { if (tasks) putJsonObject("extensions") { putJsonObject(TASKS_EXTENSION) {} } }
        if (key != null) put("drome/idempotencyKey", key)
    }))

fun call(tool: String, arguments: JsonObject, tasks: Boolean = false, key: String? = null) =
    modern(buildJsonObject { put("name", tool); put("arguments", arguments) }, tasks, key)

fun text(value: String) = buildJsonObject { put("text", value) }

fun named(image: Image) = buildJsonObject {
    putJsonObject("image") { put("artifact", "sha256:${image.digest}"); put("bytes", image.bytes) }
}

fun JsonElement?.at(vararg path: Any): JsonElement? = path.fold(this) { e, p ->
    when (p) {
        is String -> (e as? JsonObject)?.get(p)
        is Int -> (e as? kotlinx.serialization.json.JsonArray)?.getOrNull(p)
        else -> null
    }
}

fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.content

fun picture(width: Int, height: Int, format: String, colour: Color = Color(40, 120, 200)): ByteArray {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    g.color = colour
    g.fillRect(0, 0, width, height)
    g.dispose()
    val out = ByteArrayOutputStream()
    ImageIO.write(image, format, out)
    return out.toByteArray()
}
