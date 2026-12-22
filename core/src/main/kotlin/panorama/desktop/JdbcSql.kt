package panorama.desktop

import panorama.Row
import panorama.Sql
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * SQLite through JDBC, on a desktop: one connection, used by one thread at a time.
 *
 * The file is written with a rollback journal and `secure_delete`, never a write-ahead log:
 * what an erased entry held is overwritten in the file when its erasure commits, and no second
 * file keeps it (FS-14). A command of `panorama` may open the same file while a service has it:
 * each waits for the other's transaction, 30 seconds at most.
 */
class JdbcSql(file: File) : Sql {
    private val lock = ReentrantLock()
    private val connection: Connection = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}")
    private var depth = 0

    init {
        connection.createStatement().use { s ->
            s.execute("PRAGMA busy_timeout = 30000")
            s.execute("PRAGMA journal_mode = DELETE")
            s.execute("PRAGMA secure_delete = ON")
            s.execute("PRAGMA synchronous = FULL")
        }
    }

    private fun prepared(sql: String, args: List<Any?>): PreparedStatement {
        val statement = connection.prepareStatement(sql)
        args.forEachIndexed { i, a ->
            when (a) {
                null -> statement.setNull(i + 1, java.sql.Types.NULL)
                is String -> statement.setString(i + 1, a)
                is Long -> statement.setLong(i + 1, a)
                is Int -> statement.setLong(i + 1, a.toLong())
                else -> throw IllegalArgumentException("an argument is a String, a Long or null, not ${a::class.simpleName}")
            }
        }
        return statement
    }

    override fun execute(sql: String, vararg args: Any?): Int = lock.withLock {
        prepared(sql, args.toList()).use { s ->
            s.execute()
            maxOf(s.updateCount, 0)
        }
    }

    override fun <T> query(sql: String, args: List<Any?>, read: (Row) -> T): List<T> = lock.withLock {
        prepared(sql, args).use { s ->
            s.executeQuery().use { rows ->
                val row = JdbcRow(rows)
                val out = ArrayList<T>()
                while (rows.next()) out.add(read(row))
                out
            }
        }
    }

    override fun <T> transaction(body: () -> T): T = lock.withLock {
        if (depth > 0) return body()
        connection.createStatement().use { it.execute("BEGIN IMMEDIATE") }
        depth = 1
        try {
            val got = body()
            connection.createStatement().use { it.execute("COMMIT") }
            got
        } catch (e: Throwable) {
            runCatching { connection.createStatement().use { it.execute("ROLLBACK") } }
            throw e
        } finally {
            depth = 0
        }
    }

    override fun close() = lock.withLock { connection.close() }

    private class JdbcRow(private val rows: ResultSet) : Row {
        override fun text(column: Int): String? = rows.getString(column + 1)

        override fun whole(column: Int): Long? {
            val value = rows.getLong(column + 1)
            return if (rows.wasNull()) null else value
        }
    }
}
