package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineSubsLogicTest {
    @Test fun detectsLanguageMarkersWithoutReplacingActualDialogue() {
        for (line in listOf("[speaking Spanish]", "(in Spanish)", "[SPANISH]", "[speaks in Spanish]")) {
            assertTrue(line, OnlineSubsLogic.isLanguageMarker(line))
        }
        for (line in listOf("[door opening]", "[in Spanish] We need to leave.", "I know what he said.")) {
            assertFalse(line, OnlineSubsLogic.isLanguageMarker(line))
        }
    }

    @Test fun subDlUsesOnlyEnglishSrtFilesForTheExactEpisode() {
        val response = """{"status":true,"subtitles":[{"release_name":"Power WEB-DL","fps":"23.976","unpack_files":[
            {"url":"/subtitle/pack/en1","season":1,"episode":1,"language":"EN","format":"srt","name":"Power.forced.srt"},
            {"url":"/subtitle/pack/en2","season":1,"episode":2,"language":"EN","format":"srt"},
            {"url":"/subtitle/pack/es1","season":1,"episode":1,"language":"ES","format":"srt"},
            {"url":"https://other.example/subtitle/pack/en1","season":1,"episode":1,"language":"EN","format":"srt"}
        ]}]}"""
        val tracks = OnlineSubsLogic.parseSubDl(response, 1, 1)
        assertEquals(listOf("https://dl.subdl.com/subtitle/pack/en1"), tracks.map { it.url })
        assertTrue(tracks.single().forced)
        assertFalse(tracks.single().exact)
    }

    @Test fun addressByImdbIdSeasonAndEpisode() {
        assertEquals("https://opensubtitles-v3.strem.io/subtitles/movie/tt0454848.json", OnlineSubsLogic.url("tt0454848", false, 0, 0))
        assertEquals("https://opensubtitles-v3.strem.io/subtitles/series/tt0903747:2:5.json", OnlineSubsLogic.url("tt0903747", true, 2, 5))
        assertNull(OnlineSubsLogic.url("tt0903747", true, 0, 5))
        assertNull(OnlineSubsLogic.url("../x", false, 0, 0))
    }

    @Test fun parsesAndPicksTheWantedLanguageInServerOrder() {
        val json = """{"subtitles":[
            {"id":"1","url":"https://subs.example/1","lang":"ger"},
            {"id":"2","url":"https://subs.example/2","lang":"eng"},
            {"id":"3","url":"http://insecure.example/3","lang":"eng"},
            {"id":"4","url":"https://subs.example/4","lang":"eng"},
            {"id":"5","url":"https://subs.example/2","lang":"eng"},
            {"id":"6","url":"https://subs.example/6","lang":"pob"}]}"""
        val all = OnlineSubsLogic.parse(json)
        assertEquals(listOf("https://subs.example/2", "https://subs.example/4"), OnlineSubsLogic.pick(all, "en", 3).map { it.url })
        assertEquals(listOf("https://subs.example/1"), OnlineSubsLogic.pick(all, "de", 3).map { it.url })
        assertEquals(listOf("https://subs.example/6"), OnlineSubsLogic.pick(all, "pt", 3).map { it.url })
        assertTrue(OnlineSubsLogic.parse("not json").isEmpty())
    }

    @Test fun onlyRealSubtitleFilesAreKept() {
        assertTrue(OnlineSubsLogic.looksLikeSrt("﻿1\r\n00:00:01,000 --> 00:00:02,000\r\nHi\r\n".toByteArray()))
        assertFalse(OnlineSubsLogic.looksLikeSrt("<html>Too many requests</html>".toByteArray()))
    }

    @Test fun languagesPreferredFirstThenByCount() {
        val all = listOf("eng", "ron", "ron", "ron", "spa", "spa", "eng").mapIndexed { i, l -> OnlineSubsLogic.Sub("https://s/$i", OnlineSubsLogic.lang(l)!!) }
        assertEquals(listOf("en" to 2, "ro" to 3, "es" to 2), OnlineSubsLogic.languages(all, listOf("en", "")))
        assertEquals("English", OnlineSubsLogic.langName("en"))
        assertEquals("Spanish", OnlineSubsLogic.langName("es"))
    }

    @Test fun subtitlesForTheSameReleaseComeFirst() {
        val hint = OnlineSubsLogic.Hint("Inside.Man.2006.1080p.BluRay.x264-SEPTiC.mkv", 23.976f)
        val wrongFps = OnlineSubsLogic.Sub("https://s/1", "en", "Inside.Man.2006.DVDRip.XviD", 25f)
        val sameRelease = OnlineSubsLogic.Sub("https://s/2", "en", "Inside.Man.2006.1080p.BluRay.x264-SEPTiC", 23.976f)
        val unknown = OnlineSubsLogic.Sub("https://s/3", "en", "inside man", 0f)
        val picked = OnlineSubsLogic.pick(listOf(wrongFps, unknown, sameRelease), "en", 3, hint).map { it.url }
        assertEquals(listOf("https://s/2", "https://s/3", "https://s/1"), picked)
        // Without a hint: the server's order
        assertEquals(listOf("https://s/1", "https://s/3", "https://s/2"), OnlineSubsLogic.pick(listOf(wrongFps, unknown, sameRelease), "en", 3).map { it.url })
    }

    @Test fun timingShiftMovesEveryTimeAndNeverBeforeZero() {
        val srt = "1\r\n00:00:01,000 --> 00:00:02,500\r\nHi\r\n\r\n2\r\n01:59:59,900 --> 02:00:00,100\r\nBye\r\n"
        val later = OnlineSubsLogic.shiftSrt(srt, 1500)
        assertTrue(later.contains("00:00:02,500 --> 00:00:04,000"))
        assertTrue(later.contains("02:00:01,400 --> 02:00:01,600"))
        val earlier = OnlineSubsLogic.shiftSrt(srt, -2000)
        assertTrue(earlier.contains("00:00:00,000 --> 00:00:00,500"))
        assertEquals(srt, OnlineSubsLogic.shiftSrt(srt, 0))
    }

    @Test fun frameRateStretchAndSyncLines() {
        assertEquals(1.0, OnlineSubsLogic.fpsScale(23.976f, 23.976f), 0.0)
        assertEquals(25.0 / 23.976, OnlineSubsLogic.fpsScale(25f, 23.976f), 1e-5)
        assertEquals(1.0, OnlineSubsLogic.fpsScale(0f, 23.976f), 0.0)
        val srt = "1\n00:00:10,000 --> 00:00:11,000\n[Laughs]\n\n2\n00:00:12,000 --> 00:00:14,000\n<i>Where were you</i>\nlast night?\n\n3\n00:01:00,000 --> 00:01:02,000\nOK.\n"
        val cues = OnlineSubsLogic.cues(srt)
        assertEquals(3, cues.size)
        assertEquals(12_000L to "Where were you last night?", OnlineSubsLogic.syncLine(cues, 5_000L))
        assertNull(OnlineSubsLogic.syncLine(cues, 13_000L))
        assertTrue(OnlineSubsLogic.retime(srt, 0L, 2.0).contains("00:00:20,000 --> 00:00:22,000"))
    }

    @Test fun releaseKeyIsGroupAndSource() {
        val a = OnlineSubsLogic.releaseKey("Power.S04E02.1080p.WEB-DL.x264-NTb")
        val b = OnlineSubsLogic.releaseKey("Power.S04E03.1080p.WEB-DL.x264-NTb")
        assertEquals(a, b)
        assertTrue(a.startsWith("ntb"))
        assertFalse(a == OnlineSubsLogic.releaseKey("Power.S04E03.720p.HDTV.x264-KILLERS"))
    }
}
