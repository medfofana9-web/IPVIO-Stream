package com.ipvio.stream

/**
 * How strongly a matched channel proves that it carries a game (pure logic, unit-tested).
 *
 * Reasons ([SportWatch.Hit.why]): 0 = picked by hand for this game, 1 = TV guide entry naming both teams, 2 = channel
 * name naming both teams (event feed, "NBA 05: 76ers vs. Rockets") or an addon stream for the game, 3 = a network ESPN lists
 * for this game, 4 = a team's own channel, 5 = a channel learned for one of the teams, 6 = a guess.
 *
 * Med, 28 Nov 2026: "A team name or a network name alone is insufficient evidence that a feed carries the current game."
 * So team channels and learned team picks (4, 5) no longer start or take over playback by themselves; they stay on the
 * manual lists ("Other streams", Watch Live). A team channel whose guide names this game is promoted to 1 by SportGuard.
 * A listed network (3) is the broadcaster ESPN reports for this very game, checked against the channel's guide, so it
 * stays automatic, but after the feeds that name both teams.
 */
object SportEvidence {
    fun autoEligible(why: Int) = why in 0..3

    /** Play and failover order: hand pick, event feed naming both teams, guide match, listed network, learned, team, guess. */
    fun prio(why: Int) = when (why) { 0 -> 0; 2 -> 1; 1 -> 2; 3 -> 3; 5 -> 4; 4 -> 5; else -> 6 }
}
