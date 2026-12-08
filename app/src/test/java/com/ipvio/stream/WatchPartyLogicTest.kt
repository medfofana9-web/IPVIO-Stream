package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchPartyLogicTest {
    @Test fun codesAreSixDigits() {
        repeat(200) { assertTrue(Regex("^[1-9][0-9]{5}$").matches(WatchPartyLogic.newCode())) }
    }

    @Test fun guestFollowsHostWithoutJitter() {
        assertEquals(60_400L, WatchPartyLogic.target(60_000, true, 400))
        assertEquals(60_000L, WatchPartyLogic.target(60_000, false, 400))
        assertFalse(WatchPartyLogic.needsSeek(61_000, 60_400))     // small drift: left alone
        assertTrue(WatchPartyLogic.needsSeek(50_000, 60_400))      // far apart: seek
    }

    @Test fun ageOfHostStateFromServerTime() {
        val now = java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("UTC")).apply { clear(); set(2026, 11, 8, 3, 10, 15) }.timeInMillis
        assertEquals(2_877L, WatchPartyLogic.ageMs("2026-12-08T03:10:12.123456+00:00", now))
        assertEquals(2_880L, WatchPartyLogic.ageMs("2026-12-08 03:10:12.12+00", now))
        assertEquals(3_000L, WatchPartyLogic.ageMs("2026-12-08T03:10:12Z", now))
        assertEquals(3_000L, WatchPartyLogic.ageMs("2026-12-07T22:10:12-05:00", now))
        assertEquals(10_000L, WatchPartyLogic.ageMs("2026-12-08T02:10:12+00:00", now))   // capped
        assertEquals(0L, WatchPartyLogic.ageMs("2026-12-08T03:10:20+00:00", now))        // TV clock behind
        assertEquals(0L, WatchPartyLogic.ageMs("", now))
    }
}
