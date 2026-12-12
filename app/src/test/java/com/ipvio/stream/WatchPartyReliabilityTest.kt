package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class WatchPartyReliabilityTest {
    @Test fun pausedHostRenewsBeforePresenceExpires() {
        var last = 0L
        for (now in 0L..300000L step 4000L) {
            if (WatchPartyLogic.renewInvite("invite:1:guest", now - last)) last = now
            assertTrue(now - last < 75000L)
        }
        assertFalse(WatchPartyLogic.renewInvite("", 100000))
    }
    @Test fun partyStartBeatsGuestHistory() {
        assertEquals(0L, WatchPartyLogic.startPosition(0L, 90000L))
        assertEquals(42000L, WatchPartyLogic.startPosition(42000L, 15000L))
        assertEquals(15000L, WatchPartyLogic.startPosition(null, 15000L))
        assertEquals(42000L, WatchPartyLogic.target(42000L, false, 1200L))
    }
}