package com.ipvio.stream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The main player's inner layout must not build views the app never shows: Media3's controller placeholder
 * (PlayerControlView, 2.7-3.0 s freezes on Fire TV, #81) and the buffering spinner (an AnimatedVectorDrawable inflated
 * on the main thread when the player opened, #148). The app draws its own controls and loading line in Compose.
 */
class PlayerLayoutTest {
    private fun layout(): String {
        val rel = "src/main/res/layout/fof_player_content.xml"
        val f = listOf(File(rel), File("app/$rel")).firstOrNull { it.isFile }
        assertTrue("fof_player_content.xml not found from " + File(".").absolutePath, f != null)
        return f!!.readText()
    }

    @Test fun noControllerPlaceholder() {
        assertFalse(layout().contains("@id/exo_controller_placeholder"))
    }

    @Test fun noBufferingSpinner() {
        val s = layout()
        assertFalse(s.contains("@id/exo_buffering"))
        assertFalse(s.contains("<ProgressBar"))
    }

    @Test fun pictureAndSubtitlesStay() {
        val s = layout()
        assertTrue(s.contains("@id/exo_content_frame"))
        assertTrue(s.contains("@id/exo_shutter"))
        assertTrue(s.contains("@id/exo_subtitles"))
    }
}
