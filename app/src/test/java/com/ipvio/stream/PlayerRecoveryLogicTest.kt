package com.ipvio.stream

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerRecoveryLogicTest {
    @Test fun codesMatchMedia3() {
        assertTrue(PlayerRecoveryLogic.isNetwork(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, 0))
        assertTrue(PlayerRecoveryLogic.isNetwork(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, 0))
        assertTrue(PlayerRecoveryLogic.isNetwork(PlaybackException.ERROR_CODE_TIMEOUT, 0))
        assertTrue(PlayerRecoveryLogic.isNetwork(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, 0))
    }

    @Test fun sourceErrorsAreNotNetwork() {
        // The server answered (expired link, not found): that is the source, not the internet
        assertFalse(PlayerRecoveryLogic.isNetwork(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 403))
        assertFalse(PlayerRecoveryLogic.isNetwork(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, 503))
        assertFalse(PlayerRecoveryLogic.isNetwork(PlaybackException.ERROR_CODE_DECODING_FAILED, 0))
    }

    @Test fun aLiveFeedThatPlayedIsReconnectedAfterARefusal() {
        // #192: an event feed answered HTTP 403/404 after 28 min of play; the game ended instead of reconnecting
        assertTrue(PlayerRecoveryLogic.reconnectLive(403, decoder = false, playedBefore = true))
        assertTrue(PlayerRecoveryLogic.reconnectLive(404, decoder = false, playedBefore = true))
        // Before the first picture a refusal still means the channel is gone (next feed or a clear message at once)
        assertFalse(PlayerRecoveryLogic.reconnectLive(403, decoder = false, playedBefore = false))
        assertTrue(PlayerRecoveryLogic.reconnectLive(503, decoder = false, playedBefore = false))
        assertFalse(PlayerRecoveryLogic.reconnectLive(0, decoder = true, playedBefore = true))
    }

    @Test fun backoffIsBounded() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 15000L, 15000L), (1..6).map { PlayerRecoveryLogic.backoffMs(it) })
    }

    @Test fun aMovieSourceThatKeepsFailingWhileOnlineIsCheckedAfterTwoTries() {
        // #82: a 4K provider file stopped mid-show; the TV was online and showed "reconnecting" for minutes
        assertFalse(PlayerRecoveryLogic.askInternet(1, online = true, live = false))
        assertFalse(PlayerRecoveryLogic.askInternet(2, online = true, live = false))
        assertTrue(PlayerRecoveryLogic.askInternet(3, online = true, live = false))
        // Offline: wait for the internet as before; live channels keep their own reconnect
        assertFalse(PlayerRecoveryLogic.askInternet(5, online = false, live = false))
        assertFalse(PlayerRecoveryLogic.askInternet(5, online = true, live = true))
    }

    @Test fun liveRecoveryStopsAfterThreeAttemptsAcrossShortReadySpells() {
        val budget = LiveRecoveryBudget()
        assertEquals(1000L, budget.nextDelay())
        budget.observe(1_000, playing = true)
        budget.observe(50_000, playing = false)
        assertEquals(2000L, budget.nextDelay())
        assertEquals(4000L, budget.nextDelay())
        assertEquals(null, budget.nextDelay())
    }

    @Test fun tenSecondsOfPlaybackOrExplicitResetRestoresLiveRecovery() {
        val budget = LiveRecoveryBudget()
        repeat(3) { budget.nextDelay() }
        budget.observe(10_000, playing = true)
        budget.observe(19_999, playing = true)
        // Just under 10 s of picture is not enough
        assertEquals(null, budget.nextDelay())
        budget.observe(30_000, playing = true)
        budget.observe(40_000, playing = true)
        assertEquals(1000L, budget.nextDelay())
        budget.reset()
        assertEquals(1000L, budget.nextDelay())
    }

    /** A provider that ends the connection every 15 s but comes back each time keeps playing (playback test "live-drop"). */
    @Test fun feedThatDropsEvery15SecondsNeverRunsOut() {
        val budget = LiveRecoveryBudget()
        var t = 0L
        repeat(40) {
            budget.observe(t, playing = true)
            budget.observe(t + 15_000, playing = true)
            budget.observe(t + 15_000, playing = false)
            assertEquals(1000L, budget.nextDelay())
            t += 16_000
        }
    }

    @Test fun subtitleDefaultDoesNotOverrideSavedModes() {
        assertEquals(TrackLogic.SUB_ALWAYS, TrackLogic.initialSubtitleMode(null))
        assertEquals(TrackLogic.SUB_OFF, TrackLogic.initialSubtitleMode(TrackLogic.SUB_OFF))
        assertEquals(TrackLogic.SUB_FOREIGN, TrackLogic.initialSubtitleMode(TrackLogic.SUB_FOREIGN))
    }

}
