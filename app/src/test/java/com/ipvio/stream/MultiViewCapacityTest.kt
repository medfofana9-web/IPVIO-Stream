package com.ipvio.stream
import org.junit.Assert.assertEquals
import org.junit.Test
class MultiViewCapacityTest {
    @Test fun neverCreatesInvisibleThirdTile() {
        assertEquals(2, MultiViewLogic.safeSlots(3, 2))
        assertEquals(2, MultiViewLogic.safeSlots(4, 0))
        assertEquals(4, MultiViewLogic.safeSlots(4, 1))
        assertEquals(2, MultiViewLogic.safeSlots(2, 2))
    }
}
