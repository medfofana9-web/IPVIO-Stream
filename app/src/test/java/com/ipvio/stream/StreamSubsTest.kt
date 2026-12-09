package com.ipvio.stream

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamSubsTest {
    @Test
    fun streamSubtitlesAreExactAndNormalized() {
        val subs = StreamSubs.parse(JSONArray("""[
            {"url":"https://cdn.example/ep1.eng.vtt","lang":"eng"},
            {"url":"https://cdn.example/ep1.forced.srt","lang":"en","id":"forced"},
            {"url":"","lang":"fre"},
            {"url":"https://cdn.example/ep1.unknown.srt","lang":"und"}
        ]"""))
        assertEquals(2, subs.size)
        assertEquals("en", subs[0].lang)
        assertTrue(subs.all { it.exact })
        assertTrue(subs[1].forced)
    }

    @Test
    fun vttBecomesSrtTheSyncCanRead() {
        val vtt = "WEBVTT\n\nNOTE made by hand\n\n1\n00:01.500 --> 00:04.000 line:90%\n<c.yellow>Hello</c> <i>there</i>\n\n01:02:03.250 --> 01:02:05.000\nSecond line\n"
        val bytes = vtt.toByteArray()
        assertTrue(OnlineSubsLogic.looksLikeVtt(bytes))
        val srt = OnlineSubsLogic.vttToSrt(vtt)
        assertEquals("1\n00:00:01,500 --> 00:00:04,000\nHello <i>there</i>\n\n2\n01:02:03,250 --> 01:02:05,000\nSecond line\n\n", srt)
        assertTrue(OnlineSubsLogic.looksLikeSrt(srt.toByteArray()))
        assertEquals(listOf(1_500L to "Hello there", 3_723_250L to "Second line"), OnlineSubsLogic.cues(srt))
    }
}
