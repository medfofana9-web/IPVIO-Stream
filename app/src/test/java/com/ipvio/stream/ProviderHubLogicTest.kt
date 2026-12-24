package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Test

/** The streaming services page lists movies and series in turn (Med, 24 Dec 2026: services did not open). */
class ProviderHubLogicTest {
    @Test fun moviesAndSeriesAlternate() {
        assertEquals(listOf("m1", "s1", "m2", "s2", "m3"), ProviderHubLogic.interleave(listOf("m1", "m2", "m3"), listOf("s1", "s2")))
    }

    @Test fun oneEmptyListGivesTheOther() {
        assertEquals(listOf("s1", "s2"), ProviderHubLogic.interleave(emptyList(), listOf("s1", "s2")))
        assertEquals(emptyList<String>(), ProviderHubLogic.interleave(emptyList<String>(), emptyList()))
    }

    @Test fun aTitleInBothListsShowsOnce() {
        assertEquals(listOf("a", "b", "c"), ProviderHubLogic.interleave(listOf("a", "c"), listOf("b", "a")))
    }
}
