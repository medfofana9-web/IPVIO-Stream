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
    @Test fun nameTagLastOnline() {
        val now = 20799L * 86400000L   // 7:00 PM on Fri Dec 11 2026 in Indianapolis
        val zone = java.util.TimeZone.getTimeZone("America/Indiana/Indianapolis")
        assertEquals("Last online 6:48 PM", PresenceLogic.lastOnline(now - 720000, now, zone))
        assertEquals("Last online yesterday 7:00 PM", PresenceLogic.lastOnline(now - 86400000L, now, zone))
        assertEquals("Last online Tue 7:00 PM", PresenceLogic.lastOnline(now - 3 * 86400000L, now, zone))
        assertEquals("Last online Dec 1", PresenceLogic.lastOnline(now - 10 * 86400000L, now, zone))
        assertEquals("Offline", PresenceLogic.lastOnline(0L, now, zone))
    }
}
