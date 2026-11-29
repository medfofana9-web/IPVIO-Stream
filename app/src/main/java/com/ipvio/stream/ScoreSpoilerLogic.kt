package com.ipvio.stream

/**
 * Which score-bearing sports popups may show (pure logic, unit-tested).
 *
 * Med's Mac audit (28 Nov 2026): after a failed NBA game the 76ers–Rockets score kept appearing over two episodes.
 * Rule: inside playback (loading and errors included) a popup that carries a score is hidden unless the score overlay
 * is switched on AND the popup is about the game that is on screen right now. Outside playback nothing changes.
 */
object ScoreSpoilerLogic {
    /** Popup titles whose text carries a score. */
    val SCORE_TITLES = setOf("Score", "Final", "Close game", "Overtime")

    fun carriesScore(title: String) = title in SCORE_TITLES

    /**
     * @param playing the player is open (any content, also while it is still loading or shows an error)
     * @param alertGame key of the game the popup is about, null when unknown
     * @param watchingGame key of the live game playing right now, null for VOD, plain channels or nothing
     * @param overlayOn the user switched the score overlay on
     */
    fun mayShow(title: String, playing: Boolean, alertGame: String?, watchingGame: String?, overlayOn: Boolean): Boolean {
        if (!carriesScore(title) || !playing) return true
        return overlayOn && alertGame != null && alertGame == watchingGame
    }
}
