package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsStartupLogicTest {
    @Test fun multipleUnverifiedFeedsGetFastFallback() {
        assertEquals(4_500L, SportsStartupLogic.nextFeedDelayMs(false, 3))
        assertTrue(SportsStartupLogic.shouldTryNext(false, true, 3))
    }

    @Test fun previouslyWorkingFeedGetsSlightlyLongerGrace() {
        assertEquals(7_500L, SportsStartupLogic.nextFeedDelayMs(true, 2))
    }

    @Test fun oneFeedDoesNotPointlesslyRetryAnother() {
        assertNull(SportsStartupLogic.nextFeedDelayMs(false, 1))
        assertFalse(SportsStartupLogic.shouldTryNext(false, true, 1))
    }

    @Test fun neverFailoverPlayingFeedOrNonGameContent() {
        assertFalse(SportsStartupLogic.shouldTryNext(true, true, 4))
        assertFalse(SportsStartupLogic.shouldTryNext(false, false, 4))
    }

    /** #62: a dead feed that sent a few bytes (headers, a playlist) kept its full time; only real video counts as data. */
    @Test fun aFewBytesStillCountAsNoData() {
        assertTrue(SportsStartupLogic.noData(1_000L, 1_000L))
        assertTrue(SportsStartupLogic.noData(1_000L, 1_000L + 4 * 1024))
        assertTrue(SportsStartupLogic.noData(0L, SportsStartupLogic.NO_DATA_BYTES - 1))
        assertFalse(SportsStartupLogic.noData(0L, SportsStartupLogic.NO_DATA_BYTES))
        assertFalse(SportsStartupLogic.noData(5_000L, 5_000L + 300 * 1024))
    }

    /** Dead live channel: another feed after 3 s when there is one, the message after 8 s; never for sports or offline. */
    @Test fun deadLiveChannelIsKnownWithinSeconds() {
        assertTrue(LiveDeadLogic.tryOtherFeed(noData = true, hasOther = true, online = true, sports = false))
        assertFalse(LiveDeadLogic.tryOtherFeed(noData = true, hasOther = false, online = true, sports = false))
        assertFalse(LiveDeadLogic.tryOtherFeed(noData = false, hasOther = true, online = true, sports = false))
        assertTrue(LiveDeadLogic.dead(noData = true, online = true, sports = false))
        assertFalse(LiveDeadLogic.dead(noData = true, online = false, sports = false))
        assertFalse(LiveDeadLogic.dead(noData = true, online = true, sports = true))
        assertTrue(LiveDeadLogic.ALT_MS < LiveDeadLogic.DEAD_MS && LiveDeadLogic.DEAD_MS <= 8_000L)
    }

    @Test fun hangingFeedIsLeftEarlyOnlyWithAWorkingBackup() {
        assertTrue(SportsStartupLogic.EARLY_MS < SportsStartupLogic.NO_DATA_MS)
        assertTrue(SportsStartupLogic.earlyNoData(0L, 4_000L))
        assertFalse(SportsStartupLogic.earlyNoData(0L, 40_000L))
        assertTrue(SportsStartupLogic.leaveEarly(hanging = true, backupAnswered = true, readyOnce = false, online = true))
        assertFalse(SportsStartupLogic.leaveEarly(hanging = true, backupAnswered = false, readyOnce = false, online = true))
        assertFalse(SportsStartupLogic.leaveEarly(hanging = false, backupAnswered = true, readyOnce = false, online = true))
        assertFalse(SportsStartupLogic.leaveEarly(hanging = true, backupAnswered = true, readyOnce = true, online = true))
        assertFalse(SportsStartupLogic.leaveEarly(hanging = true, backupAnswered = true, readyOnce = false, online = false))
    }

    @Test fun onlyPlainStreamsAreProbed() {
        assertTrue(FeedProbe.mayProbe("http://host:8080/live/u/p/123.ts"))
        assertTrue(FeedProbe.mayProbe("https://host/live/u/p/123"))
        assertFalse(FeedProbe.mayProbe("http://host/live/u/p/123.m3u8"))
        assertFalse(FeedProbe.mayProbe("https://cdn/x/index.m3u8?token=1"))
        assertFalse(FeedProbe.mayProbe("addonlive:abc"))
        assertFalse(FeedProbe.mayProbe("magnet:?xt=urn"))
    }
}
