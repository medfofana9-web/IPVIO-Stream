package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rows of a streaming service's page (Med, 24 Dec 2026: "look like Netflix, trending, Top 10 and much more"). */
class ServiceHubLogicTest {
    private val rows = ServiceHubLogic.shelves("Netflix", "2026-12-24", "2025-12-24")

    @Test fun startsWithTrendingThenTheTwoTop10s() {
        assertEquals(listOf("trending", "top_movies", "top_tv"), rows.take(3).map { it.key })
        assertEquals("Top 10 Movies on Netflix Today", rows[1].title)
        assertTrue(rows[1].top && rows[2].top)
        assertEquals(10, ServiceHubLogic.size(rows[1]))
        assertEquals(20, ServiceHubLogic.size(rows[0]))
    }

    @Test fun everyQueryStaysInsideTheServicesSubscriptionCatalog() {
        rows.forEach { s ->
            if (s.kinds != ServiceHubLogic.Kinds.TV) assertTrue(ServiceHubLogic.path(8, false, s).startsWith("discover/movie?watch_region=US&with_watch_providers=8&with_watch_monetization_types=flatrate&include_adult=false&"))
            if (s.kinds != ServiceHubLogic.Kinds.MOVIE) assertTrue(ServiceHubLogic.path(8, true, s).startsWith("discover/tv?watch_region=US&with_watch_providers=8&"))
        }
    }

    @Test fun newOnServiceNeverListsUnreleasedTitles() {
        val new = rows.first { it.key == "new" }
        assertTrue(new.movie.contains("primary_release_date.lte=2026-12-24"))
        assertTrue(new.tv.contains("first_air_date.lte=2026-12-24"))
    }

    @Test fun seriesGenresUseTheSeriesIds() {
        val scifi = rows.first { it.title == "Sci-Fi & Fantasy" }
        assertTrue(scifi.movie.endsWith("with_genres=878"))
        assertTrue(scifi.tv.endsWith("with_genres=10765"))
    }

    @Test fun rowKeysAreUnique() {
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
        assertFalse(rows.any { it.title.isBlank() })
    }
}
