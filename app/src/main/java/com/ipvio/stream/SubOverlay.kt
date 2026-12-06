package com.ipvio.stream

/**
 * Online subtitles drawn by the app instead of the player (see the subtitle layer in PlayerScreen). The downloaded
 * file stays in the stream's subtitle list, so Audio & Subtitles, remembered choices and automatic selection work as
 * before; only the drawing moves here. The timing (move and frame-rate stretch from "Subtitle timing", "Sync to a line"
 * and the automatic sync) is applied when a line is shown, so changing it is instant and never reopens the video.
 * Before this every timing change wrote a new file and reopened the stream (a short rebuffer, every time, including
 * once in the middle of nearly every movie when the automatic sync finished). Pure logic, tested in SubOverlayLogicTest.
 */
object SubOverlayLogic {
    class Cue(val start: Long, val end: Long, val text: String)

    private val TIME = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})")
    private val BLOCKS = Regex("\n\\s*\n")
    private val ASS_TAGS = Regex("\\{\\\\[^}]*\\}")

    /** The lines of an SRT file with their times, sorted by start. Blocks without words or a valid time are skipped. */
    fun parse(srt: String): List<Cue> {
        val out = ArrayList<Cue>()
        for (block in srt.replace("\r", "").removePrefix("﻿").split(BLOCKS)) {
            val lines = block.trim().lines()
            val ti = lines.indexOfFirst { "-->" in it }
            if (ti < 0) continue
            val ts = TIME.findAll(lines[ti]).toList()
            if (ts.size < 2) continue
            val a = ms(ts[0]); val b = ms(ts[1])
            val text = lines.drop(ti + 1).joinToString("\n") { it.trim() }.replace(ASS_TAGS, "").trim()
            if (b > a && text.isNotEmpty()) out.add(Cue(a, b, text))
        }
        out.sortBy { it.start }
        return out
    }

    private fun ms(m: MatchResult): Long {
        val (h, mi, se, f) = m.destructured
        return ((h.toLong() * 60 + mi.toLong()) * 60 + se.toLong()) * 1000 + f.padEnd(3, '0').toLong()
    }

    /** When a line timed [t] in the file is shown: the same rule as the moved files before ([OnlineSubsLogic.retime]). */
    fun shown(t: Long, offsetMs: Long, scale: Double): Long = (Math.round(t * scale) + offsetMs).coerceAtLeast(0L)

    /** Where a picture time falls in the file's own timing (inverse of [shown]), e.g. for "Sync to a line". */
    fun fileTime(posMs: Long, offsetMs: Long, scale: Double): Long =
        if (scale <= 0.0) posMs - offsetMs else Math.round((posMs - offsetMs) / scale)

    /** Indices of the lines on screen at picture time [posMs] (overlapping lines included, in file order). */
    fun active(cues: List<Cue>, posMs: Long, offsetMs: Long, scale: Double): List<Int> {
        if (cues.isEmpty()) return emptyList()
        // Last line that has started (starts are sorted and [shown] keeps the order)
        var lo = 0; var hi = cues.size - 1; var last = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (shown(cues[mid].start, offsetMs, scale) <= posMs) { last = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (last < 0) return emptyList()
        // A few earlier lines may still be on screen (two speakers at once, a sign over dialogue)
        val out = ArrayList<Int>(2)
        var i = last
        while (i >= 0 && last - i < LOOK_BACK) {
            if (shown(cues[i].end, offsetMs, scale) > posMs) out.add(i)
            i--
        }
        out.reverse()
        return out
    }

    private const val LOOK_BACK = 8
}
