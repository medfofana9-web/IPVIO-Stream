package com.ipvio.stream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Med's sequence: failed game → episode → movie → different game (28 Nov 2026 Mac audit, 76ers–Rockets over Power). */
class ScoreSpoilerLogicTest {
    private val sixers = "NBA|401"
    private val other = "NBA|402"

    @Test
    fun hiddenByDefaultOnSportsOverview() {
        assertTrue(SportPrefs.DEFAULT_HIDE_SCORES)
    }

    @Test
    fun hiddenByDefaultInsidePlayback() {
        // Overlay off (the default): no score popup inside playback, not even for the game on screen
        for (t in listOf("Score", "Final", "Close game", "Overtime"))
            assertFalse(t, ScoreSpoilerLogic.mayShow(t, playing = true, alertGame = sixers, watchingGame = sixers, overlayOn = false))
    }

    @Test
    fun failedGameThenEpisodeThenMovieThenOtherGame() {
        // The failed game's player is closed; an episode plays (no live game on screen): its score never shows
        assertFalse(ScoreSpoilerLogic.mayShow("Score", true, sixers, null, overlayOn = true))
        // A movie: same
        assertFalse(ScoreSpoilerLogic.mayShow("Final", true, sixers, null, overlayOn = true))
        // A different game: the old game's late update must not show over it
        assertFalse(ScoreSpoilerLogic.mayShow("Score", true, sixers, other, overlayOn = true))
        // Only the game on screen, with the overlay on
        assertTrue(ScoreSpoilerLogic.mayShow("Score", true, other, other, overlayOn = true))
    }

    @Test
    fun unknownGameNeverShowsInPlayback() {
        assertFalse(ScoreSpoilerLogic.mayShow("Final", true, null, null, overlayOn = true))
        assertFalse(ScoreSpoilerLogic.mayShow("Final", true, null, sixers, overlayOn = true))
    }

    @Test
    fun outsidePlaybackAndNonScorePopupsUnchanged() {
        assertTrue(ScoreSpoilerLogic.mayShow("Score", playing = false, alertGame = sixers, watchingGame = null, overlayOn = false))
        assertTrue(ScoreSpoilerLogic.mayShow("Game time", playing = true, alertGame = sixers, watchingGame = null, overlayOn = false))
    }
}
