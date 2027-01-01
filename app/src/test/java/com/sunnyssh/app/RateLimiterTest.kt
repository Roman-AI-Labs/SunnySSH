package com.sunnyssh.app

import com.sunnyssh.app.api.SlidingWindowRateLimiter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RateLimiterTest {
    @Test
    fun slidingWindowEnforcesLimitAndReportsRetryAfter() {
        var now = 1_000_000L
        val limiter = SlidingWindowRateLimiter { now }
        assertTrue(limiter.check("ip1", 3, 60_000).allowed)
        now += 10_000
        assertTrue(limiter.check("ip1", 3, 60_000).allowed)
        now += 10_000
        assertTrue(limiter.check("ip1", 3, 60_000).allowed)

        val denied = limiter.check("ip1", 3, 60_000)
        assertFalse(denied.allowed)
        assertEquals(0, denied.remaining)
        assertEquals(40L, denied.retryAfterSeconds) // oldest at t+0 expires 60s after t+0, now t+20s

        now += 39_000 // t+59s
        assertFalse(limiter.check("ip1", 3, 60_000).allowed)
        now += 1_000 // t+60s: first entry expires
        val allowed = limiter.check("ip1", 3, 60_000)
        assertTrue(allowed.allowed)
        // [t+10s, t+20s, t+60s] are now in the window; oldest at t+0 was evicted.
        assertEquals(0, allowed.remaining)
    }

    @Test
    fun bucketsAreIndependentPerKey() {
        var now = 500_000L
        val limiter = SlidingWindowRateLimiter { now }
        assertTrue(limiter.check("a", 1, 60_000).allowed)
        assertFalse(limiter.check("a", 1, 60_000).allowed)
        assertTrue(limiter.check("b", 1, 60_000).allowed)
        assertTrue(limiter.check("a:endpoint", 1, 60_000).allowed)
    }
}
