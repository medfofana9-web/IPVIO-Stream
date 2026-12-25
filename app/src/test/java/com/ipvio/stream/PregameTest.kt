package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PregameTest {
    private val start = 1_798_218_000L   // listed start

    private fun open(state: Int, now: Long, called: Boolean = false) = Pregame.open(state, start, called, now)

    @Test fun opensForTheWarmups() {
        assertFalse(open(0, start - 2 * 3600 - 1))
        assertTrue(open(0, start - 2 * 3600))
        assertTrue(open(0, start - 60))
    }

    @Test fun staysOpenWhileTheScoreFeedIsLate() {
        assertTrue(open(0, start + 180))
        assertTrue(open(0, start + 12 * 60))
        assertFalse(open(0, start + 3601))
    }

    @Test fun onlyScheduledGames() {
        assertFalse(open(1, start))
        assertFalse(open(2, start))
        assertFalse(open(0, start, called = true))
        assertFalse(Pregame.open(0, 0L, false, 100L))
    }

    @Test fun label() {
        assertEquals("Watch pregame", Pregame.label(false, start, start - 1))
        assertEquals("Watch live", Pregame.label(false, start, start))
        assertEquals("Watch live", Pregame.label(true, start, start - 1))
    }
}
