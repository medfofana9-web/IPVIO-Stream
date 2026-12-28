package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Right after the start several screens ask for the sports channel index at once (#140, #298). */
class SportWatchPrewarmTest {
    @Test
    fun sameListAskedAtOnceIsBuiltOnce() {
        val live = (0 until 4_000).map {
            Item("prewarm$it", Kind.LIVE, "US: NBA TEAM CHANNEL $it FHD", null, "http://example.test/$it.ts", null, "US| NBA")
        }
        val before = SportWatch.prepVersion
        val go = CountDownLatch(1)
        val done = CountDownLatch(6)
        repeat(6) { thread { go.await(); runCatching { SportWatch.prewarm(live) }; done.countDown() } }
        go.countDown()
        assertEquals("finished", true, done.await(60, TimeUnit.SECONDS))
        assertEquals(before + 1, SportWatch.prepVersion)
        SportWatch.prewarm(live)
        assertEquals(before + 1, SportWatch.prepVersion)
    }

    /** #345: the soccer fixture index is built with the lookups, not on the first OK press. */
    @Test
    fun prewarmAlsoBuildsTheSoccerFixtureIndex() {
        val live = (0 until 500).map {
            Item("fixture$it", Kind.LIVE, "UK: EPL $it: Arsenal vs Chelsea", null, "http://example.test/f$it.ts", null, "UK| EPL")
        }
        SportWatch.prewarm(live)
        assertEquals(true, SportData.fixtureIndexReady(live))
    }
}
