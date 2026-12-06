package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class LiveBundleLifecycleTest {
    private fun channel(id: String, title: String) =
        Item(id, Kind.LIVE, title, null, "https://example.invalid/$id", null, "Sports")

    @Test fun keepsQualityOrderAndStableTies() {
        val input = listOf(channel("sd", "Sports SD"), channel("hd1", "Sports HD"),
            channel("hd2", "Sports HD"), channel("uhd", "Sports 4K"))
        val result = LiveBundleLogic.bundle(input)
        assertEquals(listOf("uhd"), result.list.map { it.id })
        assertEquals(listOf("uhd", "hd1", "hd2", "sd"), result.variants.getValue("uhd").map { it.id })
    }

    @Test fun memoryTrimDropsLargeListCache() {
        val list = (1..301).map { channel(it.toString(), "Channel $it HD") }
        LiveBundleLogic.clear()
        val first = LiveBundleLogic.bundle(list)
        assertSame(first, LiveBundleLogic.bundle(list))
        LiveBundleLogic.clear()
        val second = LiveBundleLogic.bundle(list)
        assertNotSame(first, second)
        assertEquals(first.list, second.list)
    }
}
