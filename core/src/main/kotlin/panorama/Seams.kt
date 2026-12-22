package panorama

/**
 * What only a device or only a desktop can do, as the core asks for it. A desktop's are in
 * `panorama.desktop` (JDBC, `javax.imageio`); the app gives Android's own.
 */

/** One SQLite database, used by one thread at a time. */
interface Sql {
    /** Runs a statement that gives no rows: how many rows it changed. */
    fun execute(sql: String, vararg args: Any?): Int

    /** Runs a query: `read` of each row, in order. An argument is a String, a Long or null. */
    fun <T> query(sql: String, args: List<Any?> = emptyList(), read: (Row) -> T): List<T>

    /**
     * Runs `body` as one transaction that holds the write lock from its start: committed when
     * it returns, rolled back when it throws. A transaction inside one is part of it.
     */
    fun <T> transaction(body: () -> T): T

    fun close()
}

/** A row of a query, its columns numbered from 0. */
interface Row {
    fun text(column: Int): String?
    fun whole(column: Int): Long?
}

/**
 * The width and height a picture of `width` by `height` is given so that its longer side is at
 * most `side` pixels, its proportions kept: unchanged when it is already small enough. A
 * desktop's [Pictures] and the app's give the same size.
 */
fun scaledSize(width: Int, height: Int, side: Int): Pair<Int, Int> {
    val longer = maxOf(width, height)
    if (longer <= side) return width to height
    return maxOf(1, Math.round(width.toDouble() * side / longer).toInt()) to maxOf(1, Math.round(height.toDouble() * side / longer).toInt())
}

/** Pictures, read and scaled. */
interface Pictures {
    /**
     * `data` as a JPEG whose longer side is at most `side` pixels, its proportions kept; null
     * when `data` is no picture this can read.
     */
    fun jpeg(data: ByteArray, side: Int): ByteArray?
}
