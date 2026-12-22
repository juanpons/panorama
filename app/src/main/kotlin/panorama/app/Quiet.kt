package panorama.app

/**
 * When "Keep listening" stops by itself (FS-39): away from its conversation's screen, after
 * [limitMs] in which nothing was sent from it and no post was read aloud. On its screen it never
 * does, as the person sees it there.
 *
 * The count starts when the screen is left, and starts again at each thing sent and at the end
 * of each reading aloud. Times are milliseconds of one clock that does not go back.
 */
class Quiet(private val limitMs: Long = ONE_MINUTE_MS) {
    /** Since when it has been quiet away from its screen; null while on it, or while reading aloud. */
    private var since: Long? = null

    /** Looked at often: true once it has been quiet away from its screen for the whole of the limit. */
    fun tick(now: Long, away: Boolean, reading: Boolean): Boolean {
        if (!away || reading) {
            since = null
            return false
        }
        val from = since ?: now.also { since = it }
        return now - from >= limitMs
    }

    /** Something was sent from it: the count starts again. */
    fun sent(now: Long) {
        if (since != null) since = now
    }

    companion object {
        const val ONE_MINUTE_MS = 60_000L

        /** How often [tick] is called. */
        const val LOOK_MS = 1_000L
    }
}
