package panorama

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** The most bytes of UTF-8 a text may have (FS-6). */
const val TEXT_LIMIT = 65_536

/** The most bytes an artifact may have (FS-13). */
const val ARTIFACT_LIMIT = 32L shl 20

/** What an entry's `image` names: an artifact of its conversation. */
data class Image(val digest: String, val bytes: Long, val type: String?)

data class Entry(
    val seq: Long,
    /** True for the person's entry; any other is its conversation's connection's. */
    val person: Boolean,
    val at: String,
    val kind: String,
    val text: String?,
    val image: Image?,
    val speak: Boolean,
    val erased: Boolean,
)

/**
 * A conversation as the main screen lists it (FS-31): its connection, its last number, how many
 * of the connection's entries arrived since the person last had it open, and its newest entry,
 * whoever added it; null when it has none.
 */
data class Conversation(val connection: String, val last: Long, val unseen: Long, val newest: Entry?)

/** Why a command of `panorama` is refused, in one line. */
open class Refused(message: String) : Exception(message)

/** Refused because the connection is already there (FS-30: 409 at the person's side). */
class AlreadyThere(message: String) : Refused(message)

/** Refused because there is no such connection (FS-30: 404 at the person's side). */
class NotThere(message: String) : Refused(message)

fun sha256Hex(data: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(data))

fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

private val DIGEST = Regex("[0-9a-f]{64}")
private val NAME = Regex("[a-z0-9-]{1,64}")
private val AT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

fun isDigest(text: String) = DIGEST.matches(text)

/** `image/jpeg` or `image/png` for bytes that begin as one, else null (FS-12). */
fun imageType(head: ByteArray): String? = when {
    head.size >= 3 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte() -> "image/jpeg"
    head.size >= 8 && head.copyOf(8).contentEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) -> "image/png"
    else -> null
}

/**
 * What panorama holds, in its state directory: one SQLite file, `panorama.db`, with the
 * connections, the person's token, the conversations and their entries, and each artifact as a
 * file, `artifacts/<connection>/<hex>`.
 *
 * - **No token is kept** (FS-2): a token is kept as its SHA-256.
 * - **A conversation is its connection's** (FS-3): made when the connection is added, under its
 *   name, and removed with it, entries, artifacts and all. Each one made is given an `id` of its
 *   own, so that what was begun for a connection since removed is not given to a new one of the
 *   same name. Its entries are numbered in the transaction that adds them (FS-5).
 * - **An artifact is its conversation's** (FS-13): what the connection sent, or a photo the
 *   person added. The same bytes sent by two connections are two files.
 * - **Erasure** (FS-14) empties the entry's row and removes its artifact's file when no other
 *   entry that is not erased names it. The database is opened so that what a row loses is
 *   overwritten in the file (`Sql`'s maker sets `secure_delete`, and no write-ahead log); a
 *   file is overwritten with zeros before it is removed.
 * - **What the person has seen** (FS-31) is kept as the number of the conversation's entry they
 *   last saw: the app's main screen marks the connection's entries above it.
 */
class Store(private val sql: Sql, private val dir: File) {
    private val random = SecureRandom()
    private val artifacts = File(dir, "artifacts")
    private val incoming = File(artifacts, ".incoming")

    init {
        sql.transaction {
            migrate()
            for (table in SCHEMA) sql.execute(table)
            addColumns()
        }
        incoming.mkdirs()
        endOrphans()
    }

    fun close() = sql.close()

    /** Removes what a service that was killed left half received. Only `serve` and the app call it. */
    fun sweep() {
        incoming.listFiles()?.forEach { it.delete() }
    }

    fun <T> together(body: () -> T): T = sql.transaction(body)

    private fun now(): String = AT.format(Instant.now())

    private fun newId(): String = hex(ByteArray(8).also(random::nextBytes))

    // --- who asks

    private fun newToken(): String = hex(ByteArray(32).also(random::nextBytes))

    /** Adds the connection `name`, with a new, empty conversation: its token, given once. */
    fun addConnection(name: String): String = sql.transaction {
        if (!NAME.matches(name)) throw Refused("'$name' is no connection's name: a name is 1 to 64 of the characters a-z, 0-9 and -")
        if (name == "person") throw Refused("'person' is not a connection's name: it is who holds the phone")
        if (sql.query("SELECT 1 FROM connection WHERE name = ?", listOf(name)) { 1 }.isNotEmpty()) {
            throw AlreadyThere("there is already a connection '$name'")
        }
        // Nothing of a conversation of that name before is given to it (FS-3).
        endConversation(name)
        val token = newToken()
        sql.execute("INSERT INTO connection (name, token_sha256) VALUES (?, ?)", name, sha256Hex(token.toByteArray()))
        sql.execute("INSERT INTO conversation (connection, id, last, seen, added) VALUES (?, ?, 0, 0, ?)", name, newId(), now())
        token
    }

    /**
     * Removes the connection `name` and everything of it (FS-3): its token is refused from then
     * on, and its conversation, its entries and its artifacts are gone, the files overwritten.
     */
    fun removeConnection(name: String) {
        sql.transaction {
            if (sql.execute("DELETE FROM connection WHERE name = ?", name) == 0) throw NotThere("there is no connection '$name'")
            endConversation(name)
        }
    }

    /** Removes the conversation of `name`, its entries and its artifacts' rows and files. Inside a transaction. */
    private fun endConversation(name: String) {
        for (table in listOf("entry", "artifact", "conversation")) sql.execute("DELETE FROM $table WHERE connection = ?", name)
        // Every file of its folder, whether a row named it or not: nothing of it is left.
        val folder = File(artifacts, name)
        folder.listFiles()?.forEach(::wipe)
        folder.delete()
    }

    /** Ends each conversation whose connection is not there: what an older panorama kept of a removed caller. */
    private fun endOrphans() {
        sql.transaction {
            val orphans = sql.query("SELECT connection FROM conversation WHERE connection NOT IN (SELECT name FROM connection)") { it.text(0)!! }
            orphans.forEach(::endConversation)
        }
        // A folder no conversation names: left by a removal stopped half way.
        val names = sql.query("SELECT connection FROM conversation") { it.text(0)!! }.toSet()
        artifacts.listFiles()?.filter { it.isDirectory && it != incoming && it.name !in names }?.forEach { folder ->
            sql.transaction {
                if (sql.query("SELECT 1 FROM conversation WHERE connection = ?", listOf(folder.name)) { 1 }.isEmpty()) {
                    folder.listFiles()?.forEach(::wipe)
                    folder.delete()
                }
            }
        }
    }

    /**
     * Removes every connection, conversation, entry and artifact (FS-30); the person's token
     * stays. A connection added afterwards, under any name, has a new conversation numbered
     * from 1. The rows are overwritten as they go (`secure_delete`), and each artifact's file as
     * erasure does.
     */
    fun reset() {
        sql.transaction {
            for (table in listOf("entry", "artifact", "conversation", "connection")) sql.execute("DELETE FROM $table")
            artifacts.listFiles()?.filter { it.isDirectory && it != incoming }?.forEach { folder ->
                folder.listFiles()?.forEach(::wipe)
                folder.delete()
            }
        }
    }

    /** The connections there are, by name. */
    fun connections(): List<String> = sql.query("SELECT name FROM connection ORDER BY name") { it.text(0)!! }

    /** A new token for the person; the one before it is refused from then on. */
    fun newPersonToken(): String {
        val token = newToken()
        sql.execute("INSERT OR REPLACE INTO person (id, token_sha256) VALUES (1, ?)", sha256Hex(token.toByteArray()))
        return token
    }

    fun connectionOf(token: String): String? =
        sql.query("SELECT name FROM connection WHERE token_sha256 = ?", listOf(sha256Hex(token.toByteArray()))) { it.text(0) }.firstOrNull()

    fun isPerson(token: String): Boolean =
        sql.query("SELECT 1 FROM person WHERE token_sha256 = ?", listOf(sha256Hex(token.toByteArray()))) { 1 }.isNotEmpty()

    // --- conversations and entries

    /** Every conversation, by its connection's name, with its last number. */
    fun conversations(): List<Pair<String, Long>> =
        sql.query("SELECT connection, last FROM conversation ORDER BY connection") { it.text(0)!! to it.whole(1)!! }

    /**
     * Every conversation as the main screen lists it (FS-31): the one with the newest entry
     * first, one with none by when its connection was added, the newest first.
     */
    fun overview(): List<Conversation> = sql.query(
        """SELECT c.connection, c.last,
                  (SELECT COUNT(*) FROM entry u WHERE u.connection = c.connection AND u.seq > c.seen AND u.person = 0),
                  e.seq, e.person, e.at, e.kind, e.text, e.image, e.image_bytes, e.image_type, e.speak, e.erased
           FROM conversation c LEFT JOIN entry e ON e.connection = c.connection AND e.seq = c.last
           ORDER BY COALESCE(e.at, c.added) DESC, c.connection""",
    ) { r ->
        val newest = r.whole(3)?.let { seq ->
            val image = r.text(8)?.let { Image(it, r.whole(9) ?: 0, r.text(10)) }
            Entry(seq, r.whole(4) == 1L, r.text(5)!!, r.text(6)!!, r.text(7), image, r.whole(11) == 1L, r.whole(12) == 1L)
        }
        Conversation(r.text(0)!!, r.whole(1)!!, r.whole(2)!!, newest)
    }

    /** The person has seen `connection`'s conversation up to `seq`: its mark counts what arrives after (FS-31). */
    fun seen(connection: String, seq: Long) {
        sql.execute("UPDATE conversation SET seen = ? WHERE connection = ? AND seen < ?", seq, connection, seq)
    }

    fun hasConversation(connection: String): Boolean =
        sql.query("SELECT 1 FROM conversation WHERE connection = ?", listOf(connection)) { 1 }.isNotEmpty()

    /**
     * Which conversation `connection` has now: an id that a conversation made for a connection of
     * the same name later does not share; null when it has none.
     */
    fun conversationId(connection: String): String? =
        sql.query("SELECT id FROM conversation WHERE connection = ?", listOf(connection)) { it.text(0) }.firstOrNull()

    /** The number of the entry the conversation took with this idempotency key, if it took one. */
    fun seqOfKey(connection: String, key: String): Long? =
        sql.query("SELECT seq FROM entry WHERE connection = ? AND key = ?", listOf(connection, key)) { it.whole(0)!! }.firstOrNull()

    /**
     * Adds an entry to the conversation: its number, the conversation's next. With a key the
     * conversation has taken, that entry's number, and nothing is added (FS-5).
     */
    fun add(connection: String, person: Boolean, kind: String, text: String?, image: Image?, speak: Boolean, key: String? = null): Long =
        sql.transaction {
            if (key != null) seqOfKey(connection, key)?.let { return@transaction it }
            check(sql.execute("UPDATE conversation SET last = last + 1 WHERE connection = ?", connection) == 1) { "there is no conversation $connection" }
            val seq = sql.query("SELECT last FROM conversation WHERE connection = ?", listOf(connection)) { it.whole(0)!! }.single()
            sql.execute(
                "INSERT INTO entry (connection, seq, person, at, kind, text, image, image_bytes, image_type, speak, key) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                connection, seq, if (person) 1L else 0L, now(), kind, text,
                image?.digest, image?.bytes, image?.type, if (speak) 1L else 0L, key,
            )
            seq
        }

    /** The conversation's entries above `after`, in order. */
    fun entries(connection: String, after: Long): List<Entry> =
        sql.query(
            "SELECT seq, person, at, kind, text, image, image_bytes, image_type, speak, erased FROM entry WHERE connection = ? AND seq > ? ORDER BY seq",
            listOf(connection, after),
        ) { r ->
            val image = r.text(5)?.let { Image(it, r.whole(6) ?: 0, r.text(7)) }
            Entry(r.whole(0)!!, r.whole(1) == 1L, r.text(2)!!, r.text(3)!!, r.text(4), image, r.whole(8) == 1L, r.whole(9) == 1L)
        }

    /** The conversation's entry `seq`; null when it has none. */
    fun entry(connection: String, seq: Long): Entry? = entries(connection, seq - 1).firstOrNull()?.takeIf { it.seq == seq }

    fun hasEntriesAbove(connection: String, after: Long): Boolean =
        sql.query("SELECT 1 FROM entry WHERE connection = ? AND seq > ? LIMIT 1", listOf(connection, after)) { 1 }.isNotEmpty()

    /**
     * Erases the entry: its text and its image are gone for good, its number stays. False when
     * the conversation has no such entry.
     */
    fun erase(connection: String, seq: Long): Boolean = sql.transaction {
        val found = sql.query("SELECT image FROM entry WHERE connection = ? AND seq = ?", listOf(connection, seq)) { it.text(0) }
        if (found.isEmpty()) return@transaction false
        sql.execute("UPDATE entry SET text = NULL, image = NULL, image_bytes = NULL, image_type = NULL, erased = 1 WHERE connection = ? AND seq = ?", connection, seq)
        val digest = found.single()
        if (digest != null && sql.query("SELECT 1 FROM entry WHERE connection = ? AND image = ? AND erased = 0 LIMIT 1", listOf(connection, digest)) { 1 }.isEmpty()) {
            sql.execute("DELETE FROM artifact WHERE connection = ? AND digest = ?", connection, digest)
            wipe(file(connection, digest))
        }
        true
    }

    // --- artifacts

    private fun file(connection: String, digest: String) = File(File(artifacts, connection), digest)

    /** Overwrites the file before it is removed, so that its bytes are not left where it was. */
    private fun wipe(file: File) {
        try {
            if (file.isFile) {
                java.io.RandomAccessFile(file, "rw").use { f ->
                    val zeros = ByteArray(1 shl 16)
                    var left = f.length()
                    while (left > 0) {
                        val n = minOf(left, zeros.size.toLong()).toInt()
                        f.write(zeros, 0, n)
                        left -= n
                    }
                    f.fd.sync()
                }
            }
        } catch (_: java.io.IOException) {
            // It is removed all the same.
        }
        file.delete()
    }

    /** A new file to receive a body into, beside the artifacts and on their file system. */
    fun newIncoming(): File {
        incoming.mkdirs()
        return File(incoming, hex(ByteArray(12).also(random::nextBytes)))
    }

    /**
     * Keeps the received file as the conversation's artifact `digest`: what names it. With
     * `conversation`, the id [conversationId] gave when the body began to arrive, it is kept only
     * in that conversation: one removed or reset meanwhile keeps nothing of it, and a connection
     * added later under the same name is not given it.
     */
    fun keep(connection: String, received: File, digest: String, bytes: Long, type: String?, conversation: String? = null): Image = sql.transaction {
        val now = conversationId(connection)
        if (now == null || (conversation != null && now != conversation)) {
            received.delete()
            throw IllegalStateException("the conversation $connection was removed while the body was received")
        }
        val target = file(connection, digest)
        target.parentFile.mkdirs()
        Files.move(received.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        sql.execute("INSERT OR REPLACE INTO artifact (connection, digest, bytes, type) VALUES (?, ?, ?, ?)", connection, digest, bytes, type)
        Image(digest, bytes, type)
    }

    /** The conversation's artifact `digest`, and its file: one the connection sent, or one an entry that is not erased names. */
    fun artifact(connection: String, digest: String): Pair<Image, File>? {
        if (!isDigest(digest)) return null
        val image = sql.query("SELECT bytes, type FROM artifact WHERE connection = ? AND digest = ?", listOf(connection, digest)) {
            Image(digest, it.whole(0)!!, it.text(1))
        }.firstOrNull() ?: return null
        val file = file(connection, digest)
        return if (file.isFile) image to file else null
    }

    // --- the schema

    private fun hasTable(name: String) =
        sql.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", listOf(name)) { 1 }.isNotEmpty()

    private fun columns(table: String): Set<String> = sql.query("PRAGMA table_info($table)") { it.text(1)!! }.toSet()

    /**
     * A state directory an older panorama wrote, before `specs-v6`, names callers and threads:
     * its tables and columns are renamed to connections and conversations. A thread whose caller
     * was removed is ended afterwards, as a removed connection's conversation is now.
     */
    private fun migrate() {
        if (!hasTable("caller")) return
        sql.execute("ALTER TABLE caller RENAME TO connection")
        if (hasTable("thread")) {
            sql.execute("ALTER TABLE thread RENAME TO conversation")
            sql.execute("ALTER TABLE conversation RENAME COLUMN caller TO connection")
        }
        if (hasTable("entry")) sql.execute("ALTER TABLE entry RENAME COLUMN caller TO connection")
        if (hasTable("artifact")) sql.execute("ALTER TABLE artifact RENAME COLUMN caller TO connection")
    }

    /** The columns a conversation gained with `specs-v6`, given to one an older panorama made. */
    private fun addColumns() {
        val has = columns("conversation")
        if ("id" !in has) {
            sql.execute("ALTER TABLE conversation ADD COLUMN id TEXT")
            sql.execute("UPDATE conversation SET id = lower(hex(randomblob(8))) WHERE id IS NULL")
        }
        if ("seen" !in has) {
            sql.execute("ALTER TABLE conversation ADD COLUMN seen INTEGER NOT NULL DEFAULT 0")
            // What was there before is not marked as new.
            sql.execute("UPDATE conversation SET seen = last")
        }
        if ("added" !in has) sql.execute("ALTER TABLE conversation ADD COLUMN added TEXT NOT NULL DEFAULT ''")
    }

    private companion object {
        val SCHEMA = listOf(
            "CREATE TABLE IF NOT EXISTS connection (name TEXT PRIMARY KEY, token_sha256 TEXT NOT NULL UNIQUE)",
            "CREATE TABLE IF NOT EXISTS person (id INTEGER PRIMARY KEY CHECK (id = 1), token_sha256 TEXT NOT NULL)",
            """CREATE TABLE IF NOT EXISTS conversation (connection TEXT PRIMARY KEY, last INTEGER NOT NULL DEFAULT 0, id TEXT,
                seen INTEGER NOT NULL DEFAULT 0, added TEXT NOT NULL DEFAULT '')""",
            """CREATE TABLE IF NOT EXISTS entry (
                connection TEXT NOT NULL, seq INTEGER NOT NULL, person INTEGER NOT NULL, at TEXT NOT NULL, kind TEXT NOT NULL,
                text TEXT, image TEXT, image_bytes INTEGER, image_type TEXT, speak INTEGER NOT NULL DEFAULT 1, key TEXT,
                erased INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (connection, seq))""",
            "CREATE UNIQUE INDEX IF NOT EXISTS entry_key ON entry (connection, key) WHERE key IS NOT NULL",
            "CREATE TABLE IF NOT EXISTS artifact (connection TEXT NOT NULL, digest TEXT NOT NULL, bytes INTEGER NOT NULL, type TEXT, PRIMARY KEY (connection, digest))",
        )
    }
}
