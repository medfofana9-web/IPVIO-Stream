package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Test

class PresenceClockTest {
    @Test fun sendingHasADeadline() {
        assertEquals("Sending…", PresenceLogic.pendingStatus(14999))
        assertEquals("No confirmation · invite again", PresenceLogic.pendingStatus(15000))
    }
    @Test fun offsetsAndFractions() {
        val now = 20799L * 86400000L
        for (s in listOf("2026-12-12T00:00:00Z", "2026-12-12T00:00:00.000123+00:00",
            "2026-12-11T19:00:00-05:00", "2026-12-12 00:00:00+00:00")) {
            assertEquals(now, PresenceLogic.timestamp(s))
        }
        assertEquals("Offline", PresenceLogic.lastSeen(PresenceLogic.timestamp("bad"), now))
        assertEquals("Offline", PresenceLogic.lastSeen(0L, now))
        assertEquals("Seen 12m ago", PresenceLogic.lastSeen(now - 720000, now))
    }
}
