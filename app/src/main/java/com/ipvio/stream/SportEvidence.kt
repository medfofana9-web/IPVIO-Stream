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

    /** National networks that carry NBA/WNBA games without the teams' local channels. */
    private val NATIONAL_ONLY = listOf("ESPN", "ESPN2", "ABC", "NBC", "Peacock", "Prime Video", "TNT", "TBS", "truTV")

    /**
     * True when every network listed for a basketball game is a national exclusive (an NBA Cup knockout game on Prime Video,
     * an NBC Tuesday game): the teams' own channels then show something else, so a team channel is not the game.
     * NBA TV is left out on purpose: its games also air on the teams' local channels.
     */
    fun nationalOnly(league: String, nets: List<String>): Boolean {
        if (league != "NBA" && league != "WNBA") return false
        val keys = nets.map { SportNet.key(it) }.filter { it.isNotEmpty() }
        if (keys.isEmpty()) return false
        val national = NATIONAL_ONLY.mapTo(HashSet()) { SportNet.key(it) }
        return keys.all { it in national }
    }
}
