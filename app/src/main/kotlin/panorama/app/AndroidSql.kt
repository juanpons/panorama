package panorama.app

import android.database.Cursor
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteProgram
import panorama.Row
import panorama.Sql
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * SQLite on the phone, with Android's own: core's [Sql], as `JdbcSql` is on a desktop.
 *
 * The file is opened as the desktop's is: a rollback journal, never a write-ahead log (Android
 * would otherwise choose one for an app that does not), `synchronous` FULL and
 * `secure_delete`, so that what an erased entry held is overwritten in the file when its
 * erasure commits, and no second file keeps it (FS-14). One thread at a time uses it; the app is
 * the file's only user.
 */
class AndroidSql(file: File) : Sql {
    private val lock = ReentrantLock()
    private val db: SQLiteDatabase = SQLiteDatabase.openDatabase(
        file,
        SQLiteDatabase.OpenParams.Builder()
            .addOpenFlags(SQLiteDatabase.CREATE_IF_NECESSARY)
            .setJournalMode("DELETE")
            .setSynchronousMode("FULL")
            .build(),
    )
    private var depth = 0

    init {
        // A pragma answers a row, which only a query may be given.
        db.rawQuery("PRAGMA secure_delete = ON", null).use { it.moveToFirst() }
    }

    /** Binds each argument by its type: a String, a Long (or an Int), or null. */
    private fun bind(program: SQLiteProgram, args: List<Any?>) {
        args.forEachIndexed { i, a ->
            when (a) {
                null -> program.bindNull(i + 1)
                is String -> program.bindString(i + 1, a)
                is Long -> program.bindLong(i + 1, a)
                is Int -> program.bindLong(i + 1, a.toLong())
                else -> throw IllegalArgumentException("an argument is a String, a Long or null, not ${a::class.simpleName}")
            }
        }
    }

    override fun execute(sql: String, vararg args: Any?): Int = lock.withLock {
        db.compileStatement(sql).use { statement ->
            bind(statement, args.toList())
            statement.executeUpdateDelete()
        }
    }

    override fun <T> query(sql: String, args: List<Any?>, read: (Row) -> T): List<T> = lock.withLock {
        // The arguments are bound with their types, not as strings, as rawQuery's would be.
        val factory = SQLiteDatabase.CursorFactory { _, driver, table, query ->
            bind(query, args)
            SQLiteCursor(driver, table, query)
        }
        db.rawQueryWithFactory(factory, sql, null, "").use { cursor ->
            val row = CursorRow(cursor)
            val out = ArrayList<T>()
            while (cursor.moveToNext()) out.add(read(row))
            out
        }
    }

    /** Android's transaction is exclusive: it holds the write lock from its start, as `Sql` asks. */
    override fun <T> transaction(body: () -> T): T = lock.withLock {
        if (depth > 0) return body()
        db.beginTransaction()
        depth = 1
        try {
            val got = body()
            db.setTransactionSuccessful()
            got
        } finally {
            depth = 0
            db.endTransaction()
        }
    }

    override fun close() = lock.withLock { db.close() }

    private class CursorRow(private val cursor: Cursor) : Row {
        override fun text(column: Int): String? = if (cursor.isNull(column)) null else cursor.getString(column)

        override fun whole(column: Int): Long? = if (cursor.isNull(column)) null else cursor.getLong(column)
    }
}
