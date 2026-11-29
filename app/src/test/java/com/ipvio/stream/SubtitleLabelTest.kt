package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class SubtitleLabelTest {
    @Test fun sdhGetsItsLanguage() {
        PlayerLocale.locale = Locale.ENGLISH
        assertEquals("English (SDH)", subtitleName("en", "SDH", false))
        assertEquals("Spanish (SDH)", subtitleName("es", "SDH", false))
        assertEquals("English (SDH)", subtitleName(null, "SDH", false))
        assertEquals("English (SDH)", subtitleName("en", null, true))
    }

    @Test fun namedLabelsStay() {
        PlayerLocale.locale = Locale.ENGLISH
        assertEquals(null, subtitleName("en", "English · best match", false))
        assertEquals("English", subtitleName("en", null, false))
        assertEquals(null, subtitleName(null, "Track 3", false))
    }
}
