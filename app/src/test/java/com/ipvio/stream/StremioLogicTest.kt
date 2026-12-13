package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StremioLogicTest {
    @Test fun failed_vod_host_is_excluded_without_removing_other_providers() {
        assertTrue(StremioLogic.retired("🎬CNC Verse 😮‍💨 720p • CNCVerse Bridge"))
        assertTrue(StremioLogic.retired("https://cnc-verse.example/manifest.json"))
        assertTrue(!StremioLogic.retired("CineSrc"))
        assertTrue(StremioLogic.retired("st.111477.xyz"))
        assertTrue(StremioLogic.retired("https://ST.111477.XYZ:443/a/manifest.json"))
        assertTrue(StremioLogic.failedVodHost("https://st.111477.xyz/movie.mp4"))
        assertTrue(!StremioLogic.retired("https://st.111477.xyz.example.com/movie.mp4"))
        assertTrue(!StremioLogic.retired("DragonStreams"))
    }

    @Test fun base_from_pasted_links() {
        assertEquals("https://addon.example.com/abc", StremioLogic.base("stremio://addon.example.com/abc/manifest.json"))
        assertEquals("https://addon.example.com", StremioLogic.base(" https://addon.example.com/manifest.json "))
        assertEquals("https://addon.example.com/x", StremioLogic.base("addon.example.com/x/"))
        assertNull(StremioLogic.base(""))
        assertNull(StremioLogic.base("hello"))
    }

    @Test fun stream_addresses() {
        assertEquals("https://a.io/stream/movie/tt0111161.json", StremioLogic.streamUrl("https://a.io", Kind.MOVIE, "tt0111161", 0, 0))
        assertEquals("https://a.io/stream/series/tt0903747:2:5.json", StremioLogic.streamUrl("https://a.io", Kind.SERIES, "tt0903747", 2, 5))
    }

    @Test fun survivorLookupPrefersExactTitleAndYearOverSpinOffs() {
        val hits = listOf(
            StremioLogic.ImdbHit("tt2345678", "Australian Survivor", 2016, "series"),
            StremioLogic.ImdbHit("tt0239195", "Survivor", 2000, "series"),
            StremioLogic.ImdbHit("tt4567890", "Survivor", 1987, "movie"),
            StremioLogic.ImdbHit("tt9876543", "Survivor", 2020, "series")
        )
        assertEquals("tt0239195", StremioLogic.chooseImdb("Survivor", 2000, true, hits))
        assertEquals("tt0239195", StremioLogic.chooseImdb("Survivor (US)", 2000, true, hits))
        assertNull(StremioLogic.chooseImdb("Survivor South Africa", 2000, true, hits))
        assertEquals("tt4567890", StremioLogic.chooseImdb("Survivor", 1987, false, hits))
    }

    @Test fun alternateImdbRetryIsBoundedAndOnlyUsesValidNewIds() {
        assertEquals("tt0239195", StremioLogic.alternateImdb("tt1234567", "tt0239195"))
        assertNull(StremioLogic.alternateImdb("tt0239195", "tt0239195"))
        assertNull(StremioLogic.alternateImdb("tt0239195", "tmdb:231"))
        assertNull(StremioLogic.alternateImdb("tt0239195", null))
    }

    @Test fun titles_labels_quality() {
        assertEquals("Breaking Bad", StremioLogic.cleanTitle("EN - Breaking Bad [4K] (2008)"))
        assertEquals(2008, StremioLogic.year("2008–2013"))
        assertTrue(StremioLogic.isImdb("tt0111161"))
        assertEquals("Torrentio 4K · Movie.2160p.mkv", StremioLogic.label("Torrentio\n4K", "Movie.2160p.mkv\n👤 12"))
        assertEquals(3, StremioLogic.quality("Movie 2160p"))
        assertEquals(2, StremioLogic.quality("1080p WEB"))
    }
}
