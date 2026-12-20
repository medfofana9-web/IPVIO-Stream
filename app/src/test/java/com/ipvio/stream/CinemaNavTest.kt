package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaNavTest {
    @Test fun cinemaOrderKeepsEveryVisibleDestinationOnce() {
        val visible = MenuLogic.DEFAULT_ORDER
        val result = CinemaNav.order(visible)
        assertEquals(listOf(0, 1, 2, MenuLogic.SPORT, 3, MenuLogic.MYLIST), result.take(6))
        assertEquals(visible.toSet(), result.toSet())
        assertEquals(visible.size, result.size)
        assertEquals(MenuLogic.SETTINGS, result.last())
    }

    @Test fun parentalAndCustomVisibilityNeverReintroducesHiddenRoutes() {
        val visible = listOf(MenuLogic.HOME, 1, 2, MenuLogic.MYLIST, MenuLogic.SEARCH, MenuLogic.SETTINGS)
        val result = CinemaNav.order(visible + MenuLogic.HOME)
        assertEquals(visible, result)
        assertTrue(MenuLogic.SPORT !in result && 3 !in result && MenuLogic.EPG !in result)
    }
}
