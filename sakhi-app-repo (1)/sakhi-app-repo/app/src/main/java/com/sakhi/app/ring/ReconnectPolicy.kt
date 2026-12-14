package com.sakhi.app.ring

/**
 * Reconnection schedule required by the product spec:
 * 2 s, 5 s, 10 s, 30 s, then every 60 s.
 */
object ReconnectPolicy {

    val SCHEDULE_MS: LongArray = longArrayOf(2_000L, 5_000L, 10_000L, 30_000L, 60_000L)

    /** [attempt] is 1-based: the first retry waits 2 s. */
    fun delayForAttempt(attempt: Int): Long {
        if (attempt <= 0) return SCHEDULE_MS.first()
        val index = (attempt - 1).coerceAtMost(SCHEDULE_MS.lastIndex)
        return SCHEDULE_MS[index]
    }

    /** Short, honest label for the UI, e.g. "retrying in 5 s". */
    fun describeNextDelay(attempt: Int): String {
        val ms = delayForAttempt(attempt)
        val seconds = ms / 1000
        return "retrying in $seconds s"
    }
}
