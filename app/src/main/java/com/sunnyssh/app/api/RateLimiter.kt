package com.sunnyssh.app.api

import kotlin.math.ceil

/** Thread-safe sliding-window rate limiter with an injectable clock for tests. */
class SlidingWindowRateLimiter(
    private val clock: () -> Long = System::currentTimeMillis
) {
    data class Decision(
        val allowed: Boolean,
        val limit: Int,
        val remaining: Int,
        val retryAfterSeconds: Long
    )

    private val windows = HashMap<String, ArrayDeque<Long>>()

    @Synchronized
    fun check(key: String, limit: Int, windowMs: Long): Decision {
        require(limit > 0) { "limit must be positive" }
        require(windowMs > 0) { "windowMs must be positive" }
        val now = clock()
        val q = windows.getOrPut(key) { ArrayDeque() }
        while (q.isNotEmpty() && now - q.first() >= windowMs) q.removeFirst()
        if (q.size >= limit) {
            val retryMs = (windowMs - (now - q.first())).coerceAtLeast(1L)
            return Decision(
                allowed = false,
                limit = limit,
                remaining = 0,
                retryAfterSeconds = ceil(retryMs / 1000.0).toLong().coerceAtLeast(1L)
            )
        }
        q.addLast(now)
        // Opportunistically drop idle buckets to keep memory bounded.
        if (windows.size > 512) {
            val iterator = windows.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key != key && entry.value.isEmpty()) iterator.remove()
            }
        }
        return Decision(allowed = true, limit = limit, remaining = limit - q.size, retryAfterSeconds = 0L)
    }
}
