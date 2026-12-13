package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Test

class FixtureLookupTest {
    @Test fun bremenLeverkusenMatchesOutsideSportsGroupsAndRefreshes() {
        val g = SportData.Game("test", "Bundesliga", "", 1797186600L, 1, "HT",
            SportData.Team("Werder Bremen", "Bremen", "SVW", null, null, false),
            SportData.Team("Bayer Leverkusen", "Leverkusen", "B04", null, null, false))
        val names = listOf("DAZN CA 53: Werder Bremen vs. Leverkusen",
            "Peacock 13: Werder Bremen vs. Bayer Leverkusen (Español)",
            "Bundesliga 03: Werder Bremen vs. Leverkusen",
            "SVW vs B04", "Bayern Munich vs Werder Bremen", "Bayer Leverkusen vs Mainz",
            "Werder Bremen vs Leverkusen Replay", "Werder Bremen vs Leverkusen @ 8 Sep")
        val live = List(900) { i -> Item("ch$i", Kind.LIVE, names.getOrNull(i) ?: "Film $i", null, "test:$i", null, "Other") }
        assertEquals(live.take(4), SportData.channelsFor(g, live))
        val changed = live.mapIndexed { i, ch -> if (i == 1) ch.copy(title = "Werder Bremen vs Mainz") else ch }
        assertEquals(listOf(live[0],live[2],live[3]), SportData.channelsFor(g, changed))
    }
}
