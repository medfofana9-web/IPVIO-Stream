package com.ipvio.stream

// Pure rules from addendum 17 (without Android so it can be tested)

/** Pure formatting of the technical info (tested). */
object TechText {
    fun kbps(bps: Int): String = if (bps <= 0) "?" else if (bps >= 1_000_000) "%.1f Mbit/s".format(bps / 1_000_000.0) else "${bps / 1000} kbit/s"
    fun fps(f: Float): String = if (f <= 0f) "?" else if (Math.abs(f - Math.round(f)) < 0.01f) "${Math.round(f)}" else "%.3f".format(f)
    fun secs(ms: Long): String = "%.1f s".format(ms.coerceAtLeast(0L) / 1000.0)
}


/** Pure rules of the app update (tested). */
object UpdateLogic {
    fun isNewer(current: Long, remote: Long): Boolean = remote > current

    /** From a GitHub release list: the finished release with the highest version (drafts skipped). */
    fun newestRelease(a: org.json.JSONArray): org.json.JSONObject? {
        var best: org.json.JSONObject? = null
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (o.optBoolean("draft") || o.optString("tag_name").isBlank()) continue
            if (best == null || isNewerName(best.optString("tag_name"), o.optString("tag_name"))) best = o
        }
        return best
    }

    /** Numbers of a version string: "v1.2.3" → [1, 2, 3], "1.1-beta" → [1, 1]. */
    fun parts(v: String): List<Int> =
        v.trim().trimStart('v', 'V').split('.', '-', '_', ' ').map { it.takeWhile(Char::isDigit) }.takeWhile { it.isNotEmpty() }.map { it.toIntOrNull() ?: 0 }

    /** Is [remote] (e.g. tag "v1.2" of a GitHub release) newer than the installed version [current] ("1.1")? */
    fun isNewerName(current: String, remote: String): Boolean {
        val a = parts(current); val b = parts(remote)
        if (b.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (y != x) return y > x
        }
        return false
    }

    /** APK of a GitHub release: (name, download address); prefers "IPVIO-Stream.apk", otherwise the first APK. */
    fun pickApk(assets: List<Pair<String, String>>): String? {
        val apks = assets.filter { it.first.endsWith(".apk", ignoreCase = true) && it.second.startsWith("https://") }
        return (apks.firstOrNull { it.first.equals("IPVIO-Stream.apk", true) } ?: apks.firstOrNull { it.first.contains("ipvio", true) } ?: apks.firstOrNull())?.second
    }

    /** Check automatically once a day. */
    fun due(lastCheck: Long, now: Long): Boolean = now - lastCheck >= 20 * 3_600_000L || now < lastCheck

    /** The APK address may be given relative to the update address. */
    fun resolve(base: String, apk: String): String =
        if (apk.startsWith("http://") || apk.startsWith("https://")) apk
        else base.substringBeforeLast('/', base) + "/" + apk.trimStart('/')
}


/** Buffer levels for slow internet (addendum 18). Level 0 = Normal, 1 = Large, 2 = Very large. */
object BufferLogic {
    /** Effective level: mode 0 (Automatic) uses the learned level, 1 Normal, 2 Large, 3 Very large. */
    fun level(mode: Int, learned: Int): Int = when (mode) { 0 -> learned.coerceIn(0, 2); 1 -> 0; 2 -> 1; else -> 2 }

    /** Only the automatic mode learns; one level per call, at most 2. */
    fun bump(mode: Int, learned: Int): Int = if (mode == 0) (learned + 1).coerceAtMost(2) else learned

    /**
     * Byte limit of the buffer. The time targets (20-60 s) only work if the byte limit leaves room for them: a 4K movie
     * with 40 Mbit/s is 5 MB per second, so 14 MB hold barely 3 s and the player stalls on every small network hiccup.
     * So the limit grows with the Java heap (12 %, at most [maxBytes]) and honors the device cap even after learning scales the planned value. -1 = use Media3 defaults.
     */
    fun byteLimit(planned: Int, maxHeapBytes: Long, maxBytes: Long = 64L * 1024 * 1024): Int {
        if (planned <= 0) return planned
        val share = minOf(maxHeapBytes / 100 * 12, maxBytes)
        return maxOf(planned.toLong(), share).coerceAtMost(maxBytes).toInt()
    }

    /**
     * Live start threshold: the picture of a live channel or game starts after [base] start ms, plus at most 0.4 s per
     * learned level. The full [scale] added 2 s per level to the start of every stream, for good: one stuttering evening
     * made every later channel switch and sports start 2–4 s slower. Stutter protection stays in the rebuffer value.
     */
    fun liveStartMs(baseStart: Int, level: Int): Int = (baseStart + 400 * level.coerceIn(0, 2)).coerceAtMost(2_000)

    /** Automatic level learned on stutter is forgotten after [LEARN_TTL_MS] (the slow network may be gone). */
    const val LEARN_TTL_MS = 3L * 86_400_000L
    fun learnedNow(learned: Int, learnedAtMs: Long, nowMs: Long): Int =
        if (learned <= 0 || learnedAtMs <= 0L || nowMs < learnedAtMs || nowMs - learnedAtMs >= LEARN_TTL_MS) 0 else learned

    /**
     * Extra wait after a stall for the movie or episode playing now ([AdaptiveLoadControl]): none for the first stall
     * (a single hiccup), 4 s after the second and 8 s after the third within [StallLogic.WINDOW]. Only in the automatic
     * buffer mode (a size chosen by hand is kept) and never for live channels, where a longer wait means a later picture.
     */
    fun stallBoostMs(stallsInWindow: Int, live: Boolean, mode: Int): Int =
        if (live || mode != 0) 0 else when { stallsInWindow >= 3 -> 8_000; stallsInWindow == 2 -> 4_000; else -> 0 }

    /** Whether the extra wait applies to this start decision (only when restarting after a stall, not for HLS live edges). */
    fun holdLonger(rebuffering: Boolean, extraUs: Long, liveOffset: Boolean): Boolean = rebuffering && extraUs > 0 && !liveOffset

    /** [base] = (min ms, max ms, start ms, rebuffer ms, byte limit or -1). */
    fun scale(base: IntArray, level: Int): IntArray {
        if (level <= 0) return base
        val m = level + 1
        val bytes = if (base[4] > 0) minOf(base[4].toLong() * m, 64L * 1024 * 1024).toInt() else base[4]
        return intArrayOf(base[0] * m, base[1] * m, base[2] + 2000 * level, base[3] + 4000 * level, bytes)
    }
}
