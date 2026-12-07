package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcePriorityTest {
    @Test fun dragonStreamsThenIptvThenOthers() {
        assertEquals(0, StremioLogic.sourcePriority("DragonStreams"))
        assertEquals(0, StremioLogic.sourcePriority("dragonstreams.example"))
        assertEquals(1, StremioLogic.sourcePriority("Your IPTV"))
        assertEquals(2, StremioLogic.sourcePriority("Pengu"))
    }

    @Test fun hdHubAndPenguAreRetired() {
        for (t in listOf("HdHub", "HDHub4u", "hd hub", "🐧 PenguPlay 1080p", "https://pengu.example.org")) assertTrue(t, StremioLogic.retired(t))
        for (t in listOf("DragonStreams", "Your IPTV", "", null)) assertFalse(t.toString(), StremioLogic.retired(t))
    }
}
