package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class SportHealthTest {
    @Test fun leagueAndRecovery() {
        val t = 1000000000L
        assertNotEquals(SportHealth.key("NBA", "1"), SportHealth.key("NFL", "1"))
        val failure = SportHealth.Record().observe(-6, t)
        assertTrue(failure.cooling(t + 1))
        assertFalse(failure.cooling(t + SportHealth.COOL_MS))
        assertFalse(failure.recent(t + SportHealth.KEEP_MS))
        assertFalse(failure.observe(3, t + 1).cooling(t + 2))
        assertTrue(failure.observe(-2, t + 1).cooling(t + 2))
        assertEquals(3, failure.observe(3, t + SportHealth.KEEP_MS).quality)
    }
}
