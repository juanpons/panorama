package panorama

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** MCP's error for a resource the server does not have. */
private const val NOT_FOUND = -32002

/**
 * What panorama brings for drome (FS-41, FS-42; TOOLS.md, T-15 and T-16): its template and its
 * skill, served as MCP resources. They are the files of `specs/drome/`, which the build copies
 * byte for byte into the jar under `panorama/drome/` (core/build.gradle.kts, `dromeFiles`);
 * nothing here writes or changes them. Each is read once, from the class path, and served as
 * the text its bytes are in UTF-8.
 */
object Brought {
    class Resource(val uri: String, val path: String, val mediaType: String) {
        val bytes: ByteArray by lazy { load(path) }
        val text: String by lazy { bytes.decodeToString() }
    }

    val resources = listOf(
        Resource("drome://tool.yaml", "tool.yaml", "application/yaml"),
        Resource("skill://panorama/SKILL.md", "skills/panorama/SKILL.md", "text/markdown"),
    )

    private fun load(path: String): ByteArray {
        val name = "/panorama/drome/$path"
        val bytes = Brought::class.java.getResourceAsStream(name)?.use { it.readBytes() }
            ?: error("$name is not in this build: the build copies specs/drome/ into it")
        // A text that does not give its bytes back would not be the file.
        check(bytes.decodeToString().encodeToByteArray().contentEquals(bytes)) { "$name is not UTF-8" }
        return bytes
    }

    /** `resources/list`'s resources: every one, on one page. */
    fun list(): JsonArray = buildJsonArray {
        for (r in resources) add(buildJsonObject {
            put("uri", r.uri)
            put("name", r.path.substringAfterLast('/'))
            put("mimeType", r.mediaType)
            put("size", r.bytes.size)
        })
    }

    /** `resources/read`'s `contents` for `uri`: one text, or a `Fault`. */
    fun read(uri: String?): JsonArray {
        if (uri == null) throw Fault(-32602, "resources/read names its resource in uri, a string")
        val r = resources.firstOrNull { it.uri == uri } ?: throw Fault(
            NOT_FOUND,
            "no resource $uri: panorama's are ${resources.joinToString(" and ") { it.uri }}",
            buildJsonObject { put("uri", uri) },
        )
        return buildJsonArray {
            add(buildJsonObject { put("uri", r.uri); put("mimeType", r.mediaType); put("text", r.text) })
        }
    }
}
