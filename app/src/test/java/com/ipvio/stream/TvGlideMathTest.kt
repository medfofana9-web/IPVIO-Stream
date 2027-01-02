package com.ipvio.stream

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvGlideMathTest {
    @Test fun stepPreservesDirectionAndCannotOvershoot() {
        for (lite in listOf(false, true)) for (dt in listOf(1f, 16f, 33f, 50f, 200f)) {
            val right = TvGlideMath.step(300f, dt, lite)
            val left = TvGlideMath.step(-300f, dt, lite)
            assertTrue(right > 0f && right <= 300f)
            assertEquals(-right, left, 0.001f)
        }
    }

    @Test fun settlesSmallRemainderAndCapsDelayedFrame() {
        assertEquals(0.75f, TvGlideMath.step(0.75f, 16f, false), 0f)
        assertEquals(-2.5f, TvGlideMath.step(-2.5f, 16f, true), 0f)
        assertEquals(TvGlideMath.step(300f, 50f, true), TvGlideMath.step(300f, 200f, true), 0f)
        assertEquals(0f, TvGlideMath.step(0f, 16f, true), 0f)
    }

    @Test fun liteConvergesInFewerFramesAtTvFrameRates() {
        fun frames(lite: Boolean, dt: Float): Int {
            var remainder = 300f
            var frames = 0
            while (abs(remainder) > TvGlideMath.SETTLED_PX && frames < 100) {
                remainder -= TvGlideMath.step(remainder, dt, lite)
                frames++
            }
            assertTrue(abs(remainder) <= TvGlideMath.SETTLED_PX)
            return frames
        }
        for (dt in listOf(16f, 33f, 50f)) assertTrue(frames(true, dt) < frames(false, dt))
    }
}
