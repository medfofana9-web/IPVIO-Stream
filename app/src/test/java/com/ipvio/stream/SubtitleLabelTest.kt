package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class SubtitleLabelTest {
    // Through subtitleLabelOf: building a Media3 Format in a plain JVM test throws ("not mocked"), which failed CI
    private fun sub(lang: String?, label: String?) = subtitleLabelOf(label, lang)

    @Test fun sdhGetsItsLanguage() {
        PlayerLocale.locale = Locale.ENGLISH
        assertEquals("English (SDH)", sub("en", "SDH"))
        assertEquals("Spanish (SDH)", sub("es", "SDH"))
        assertEquals("English (SDH)", sub(null, "SDH"))
    }

    @Test fun namedLabelsStay() {
        PlayerLocale.locale = Locale.ENGLISH
        assertEquals(null, sub("en", "English · best match"))
        assertEquals("English", sub("en", null))
    }
}
