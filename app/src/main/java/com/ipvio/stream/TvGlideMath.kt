package com.ipvio.stream

import kotlin.math.abs
import kotlin.math.exp

/** Time-based, bounded horizontal row following; independent of Android and the frame clock. */
internal object TvGlideMath {
    const val SETTLED_PX = 0.5f

    fun step(distance: Float, elapsedMs: Float, lite: Boolean): Float {
        val dt = elapsedMs.coerceIn(1f, 50f)
        // On budget hardware a long easing tail means extra layout passes after the key press.
        // Full motion retains the existing 85 ms curve; Lite settles sooner without a position jump.
        val tau = if (lite) 50f else 85f
        val finish = if (lite) 3f else 2f
        return if (abs(distance) < finish) distance else distance * (1f - exp(-dt / tau))
    }
}
