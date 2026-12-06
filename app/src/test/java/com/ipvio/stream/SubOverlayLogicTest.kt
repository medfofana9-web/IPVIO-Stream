package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Online subtitles drawn by the app: parsing, timing at display time, overlapping lines. */
class SubOverlayLogicTest {
    private val srt = "﻿1\r\n00:00:01,000 --> 00:00:03,000\r\n<i>Hello there.</i>\r\n\r\n" +
        "2\n00:00:02,500 --> 00:00:04,000\n{\\an8}SIGN: EXIT\n\n" +
        "3\n00:00:05,000 --> 00:00:06,500\nFirst line\nsecond line\n\n" +
        "4\n00:00:07,000 --> 00:00:07,000\nZero length\n\n" +
        "5\nno time here\n\n" +
        "6\n00:01:00,5 --> 00:01:02,000\nShort millis\n"

    private val cues = SubOverlayLogic.parse(srt)

    @Test fun parsesBlocksKeepsLineBreaksAndDropsBrokenOnes() {
        assertEquals(4, cues.size)
        assertEquals(1_000L, cues[0].start)
        assertEquals("<i>Hello there.</i>", cues[0].text)
        assertEquals("SIGN: EXIT", cues[1].text)
        assertEquals("First line\nsecond line", cues[2].text)
        assertEquals(60_500L, cues[3].start)
    }

    @Test fun activeLinesAtPositionIncludingOverlap() {
        assertEquals(emptyList<Int>(), SubOverlayLogic.active(cues, 500, 0, 1.0))
        assertEquals(listOf(0), SubOverlayLogic.active(cues, 1_000, 0, 1.0))
        assertEquals(listOf(0, 1), SubOverlayLogic.active(cues, 2_700, 0, 1.0))
        assertEquals(listOf(1), SubOverlayLogic.active(cues, 3_000, 0, 1.0))
        assertEquals(emptyList<Int>(), SubOverlayLogic.active(cues, 4_500, 0, 1.0))
        assertEquals(emptyList<Int>(), SubOverlayLogic.active(emptyList(), 4_500, 0, 1.0))
    }

    @Test fun offsetAndStretchMatchTheOldMovedFiles() {
        // +2 s: the first line now shows from 3 s to 5 s
        assertEquals(emptyList<Int>(), SubOverlayLogic.active(cues, 2_900, 2_000, 1.0))
        assertEquals(listOf(0), SubOverlayLogic.active(cues, 3_000, 2_000, 1.0))
        // Same rule as OnlineSubsLogic.retime, so remembered timings from before still fit
        val retimed = SubOverlayLogic.parse(OnlineSubsLogic.retime(srt, -700, 1.04271))
        for ((i, c) in cues.withIndex().take(3)) {
            assertEquals(retimed[i].start, SubOverlayLogic.shown(c.start, -700, 1.04271))
            assertEquals(retimed[i].end, SubOverlayLogic.shown(c.end, -700, 1.04271))
        }
    }

    @Test fun fileTimeIsTheInverseOfShown() {
        for (t in listOf(0L, 1_234L, 3_600_000L)) {
            val shown = SubOverlayLogic.shown(t, 1_500, 1.001)
            assertTrue(kotlin.math.abs(SubOverlayLogic.fileTime(shown, 1_500, 1.001) - t) <= 1)
        }
        assertEquals(500L, SubOverlayLogic.fileTime(2_000, 1_500, 1.0))
    }

    @Test fun findsTheRightLineInALongFile() {
        val big = (0 until 2_000).joinToString("\n\n") { i ->
            val a = i * 3_000L; val b = a + 2_000L
            fun t(ms: Long) = String.format(java.util.Locale.US, "%02d:%02d:%02d,%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
            "${i + 1}\n${t(a)} --> ${t(b)}\nLine $i"
        }
        val c = SubOverlayLogic.parse(big)
        assertEquals(2_000, c.size)
        assertEquals(listOf(1_234), SubOverlayLogic.active(c, 1_234 * 3_000L + 1_000, 0, 1.0))
        assertEquals(emptyList<Int>(), SubOverlayLogic.active(c, 1_234 * 3_000L + 2_500, 0, 1.0))
    }
}
