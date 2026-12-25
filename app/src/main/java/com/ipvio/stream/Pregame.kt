package com.ipvio.stream

/**
 * When a game can be started before the score feed calls it live (T-316, Med 25 Dec 2026: Spurs at Knicks was listed for
 * 12:00, ESPN still said "scheduled" at 12:03, and the app offered no way to watch the warmups).
 *
 * ESPN switches a game to live at the tip-off or kickoff, often ten minutes after the listed time. From [LEAD_SEC] before
 * the listed start the game plays like a live one, and until [LATE_SEC] after it a game still marked "scheduled" stays on
 * the page. Pure logic, tested in PregameTest.
 */
internal object Pregame {
    const val LEAD_SEC = 2 * 3600L
    const val LATE_SEC = 3600L

    /** [state]: 0 = scheduled, 1 = live, 2 = final. [called]: postponed, delayed or canceled. */
    fun open(state: Int, start: Long, called: Boolean, now: Long): Boolean =
        state == 0 && !called && start > 0 && now in (start - LEAD_SEC)..(start + LATE_SEC)

    fun open(g: SportData.Game, now: Long = System.currentTimeMillis() / 1000): Boolean =
        open(g.state, g.start, statusKind(g) in 3..4, now)

    /** Still to come: scheduled games, and those past their listed start that the score feed has not switched to live yet. */
    fun upcoming(g: SportData.Game, now: Long = System.currentTimeMillis() / 1000): Boolean =
        g.state == 0 && (statusKind(g) == 0 || statusKind(g) == 5 && open(g, now))

    /** Not under way yet (the feed is allowed to run a quarter of an hour late): a channel without a picture proves nothing. */
    fun notBegun(g: SportData.Game, now: Long = System.currentTimeMillis() / 1000): Boolean = g.state == 0 && now < g.start + 900

    /** A press on the game starts it: live, or close enough to its start. */
    fun playable(g: SportData.Game): Boolean = g.state == 1 || open(g)

    fun label(live: Boolean, start: Long, now: Long): String = if (live || now >= start) "Watch live" else "Watch pregame"
}
