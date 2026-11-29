package com.ipvio.stream

import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup

/**
 * Counts subtitle/caption changes of the main player for the idle-draw report. A player that keeps drawing at the
 * video's frame rate with no key and no app code in the samples (#80, #89) is most likely the subtitle view redrawing
 * for live closed captions; the report could not tell whether captions were on. Only a counter, no text is kept.
 */
object CueStats : Player.Listener {
    @Volatile var changes = 0L
        private set

    override fun onCues(cueGroup: CueGroup) { changes++ }
}
