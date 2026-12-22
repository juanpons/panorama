package panorama

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The template and the skill panorama brings for drome (FS-41, FS-42). */
class BroughtTest {
    private val none = JsonObject(emptyMap())

    /** The tests run in core/; the files are the repository's. */
    private fun file(path: String) = File("../specs/drome/$path")

    private fun Fixture.ask(method: String, params: JsonObject, header: String? = MODERN) =
        runBlocking { service.answer("ana", method, params, header) }

    private fun read(uri: String) = buildJsonObject { put("uri", uri) }

    @Test
    fun `the build carries the files of specs-drome byte for byte`() {
        assertContentEquals(file("tool.yaml").readBytes(), Brought.resources[0].bytes)
        assertContentEquals(file("skills/panorama/SKILL.md").readBytes(), Brought.resources[1].bytes)
        for (r in Brought.resources) assertContentEquals(r.bytes, r.text.encodeToByteArray())
    }

    @Test
    fun `both revisions list the two resources and read each as its file`() = Fixture().use { f ->
        val wanted = mapOf(
            "drome://tool.yaml" to ("application/yaml" to "tool.yaml"),
            "skill://panorama/SKILL.md" to ("text/markdown" to "skills/panorama/SKILL.md"),
        )
        f.ask("initialize", buildJsonObject { put("protocolVersion", OLDER) }, null).let {
            assertNotNull(it.at("capabilities", "resources"))
        }
        assertNotNull(f.ask("server/discover", modern()).at("capabilities", "resources"))
        for ((header, params) in listOf(MODERN to { p: JsonObject -> modern(p) }, OLDER to { p: JsonObject -> p })) {
            val listed = f.ask("resources/list", params(none), header)
            assertNull(listed["nextCursor"])
            val resources = listed["resources"] as JsonArray
            assertEquals(wanted.mapValues { it.value.first }, resources.associate { it.at("uri").str()!! to it.at("mimeType").str() })
            for ((uri, kind) in wanted) {
                val contents = f.ask("resources/read", params(read(uri)), header)["contents"] as JsonArray
                assertEquals(1, contents.size)
                assertEquals(uri, contents.at(0, "uri").str())
                assertEquals(kind.first, contents.at(0, "mimeType").str())
                assertNull(contents.at(0, "blob"))
                assertContentEquals(file(kind.second).readBytes(), contents.at(0, "text").str()!!.encodeToByteArray())
            }
        }
    }

    @Test
    fun `a resource it does not have is not found`() = Fixture().use { f ->
        val e = assertFailsWith<Fault> { f.ask("resources/read", modern(read("skill://panorama/other.md"))) }
        assertEquals(-32002, e.code)
        assertEquals("skill://panorama/other.md", e.data!!["uri"].str())
        assertEquals(-32602, assertFailsWith<Fault> { f.ask("resources/read", modern()) }.code)
    }
}
