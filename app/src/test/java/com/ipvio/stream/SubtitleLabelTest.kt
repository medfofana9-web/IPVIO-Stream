package com.ipvio.stream

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class SubtitleLabelTest {
    private fun sub(lang: String?, label: String?) =
        Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage(lang).setLabel(label).build()

    @Test fun sdhGetsItsLanguage() {
        PlayerLocale.locale = Locale.ENGLISH
        assertEquals("English (SDH)", subtitleLabel(sub("en", "SDH")))
        assertEquals("Spanish (SDH)", subtitleLabel(sub("es", "SDH")))
        assertEquals("English (SDH)", subtitleLabel(sub(null, "SDH")))
    }

    @Test fun namedLabelsStay() {
        PlayerLocale.locale = Locale.ENGLISH
        assertEquals(null, subtitleLabel(sub("en", "English · best match")))
        assertEquals("English", subtitleLabel(sub("en", null)))
    }
}
