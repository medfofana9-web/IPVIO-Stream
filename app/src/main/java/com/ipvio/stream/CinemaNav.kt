package com.ipvio.stream

/** Main navigation order shared with the Cinema design. Only visible/authorized destinations can be displayed. */
internal object CinemaNav {
    private val primary = listOf(MenuLogic.HOME, 1, 2, MenuLogic.SPORT, 3, MenuLogic.MYLIST)
    fun order(visible: List<Int>): List<Int> {
        val tail = visible.filter { it !in primary && it != MenuLogic.SEARCH && it != MenuLogic.SETTINGS }
        return (primary.filter { it in visible } + tail + listOf(MenuLogic.SEARCH, MenuLogic.SETTINGS).filter { it in visible }).distinct()
    }
}
