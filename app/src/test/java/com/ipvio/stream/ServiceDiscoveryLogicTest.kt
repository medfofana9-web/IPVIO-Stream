package com.ipvio.stream

import org.junit.Assert.*
import org.junit.Test

class ServiceDiscoveryLogicTest {
    @Test fun providerCollectionsAreRestricted() {
        val date = "2026-12-21"
        val path = ServiceDiscoveryLogic.path(8, false, "genre-28", date, 2)!!
        assertTrue(path.contains("watch_region=US&with_watch_providers=8&with_watch_monetization_types=flatrate&include_adult=false"))
        assertTrue(path.endsWith("page=2&with_genres=28"))
        assertNull(ServiceDiscoveryLogic.path(999, false, "popular", date))
        assertNull(ServiceDiscoveryLogic.path(8, true, "genre-28", date))
        assertNull(ServiceDiscoveryLogic.path(8, true, "genre-35&include_adult=true", date))
        assertNull(ServiceDiscoveryLogic.path(8, true, "popular", date, 21))
        assertNull(ServiceDiscoveryLogic.path(8, true, "new", "bad"))
        assertTrue(ServiceDiscoveryLogic.path(8, true, "new", date)!!.contains("first_air_date.lte=$date"))
        assertTrue(ServiceDiscoveryLogic.path(8, false, "rated", date)!!.contains("vote_count.gte=100"))
        assertEquals(14, ServiceDiscoveryLogic.genres(false).size)
        assertEquals(10, ServiceDiscoveryLogic.genres(true).size)
    }
}
