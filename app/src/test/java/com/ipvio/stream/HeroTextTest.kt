package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeroTextTest {
    @Test fun shortDescriptionStaysWhole() {
        assertEquals("A short story.", TitleText.sentences("  A short   story. ", 150))
    }

    @Test fun longDescriptionEndsOnASentence() {
        val s = "Thirty-four days before she's sent to prison, Theranos founder Elizabeth Holmes invites a skeptical film crew to document her every move. " +
            "What follows is an intimate portrait of a woman who still believes in her own story, told over the final weeks before the gates close."
        assertEquals("Thirty-four days before she's sent to prison, Theranos founder Elizabeth Holmes invites a skeptical film crew to document her every move.",
            TitleText.sentences(s, 150))
    }

    @Test fun oneVeryLongSentenceIsCutAtAWord() {
        val s = "word ".repeat(60).trim()
        val r = TitleText.sentences(s, 150)
        assertTrue(r.endsWith("…") && r.length <= 150)
    }

    @Test fun runtimeReadsLikeTheApp() {
        assertEquals("2 h 55 min", TitleText.runtime(175))
        assertEquals("2 h", TitleText.runtime(120))
        assertEquals("45 min", TitleText.runtime(45))
    }
}
