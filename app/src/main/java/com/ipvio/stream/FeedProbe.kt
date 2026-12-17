package com.ipvio.stream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Asks the next feed of a sports game for its first bytes while the current feed is still opening, so a feed that hangs
 * can be left after about a second instead of 2.5-5 s (17 Dec 2026). The probe reads only a little and is closed at once;
 * nothing of it reaches the player. Only plain streams are probed (a playlist link would need a second request), and only
 * when the shared login has room to spare ([ConnGuard.spare]), so the family stream limit is never touched.
 */
object FeedProbe {
    /** Pure check: a direct http(s) stream that one request can answer. */
    fun mayProbe(url: String): Boolean {
        val u = url.trim().lowercase()
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false
        val path = u.substringBefore('?').substringBefore('#')
        return !path.endsWith(".m3u8") && !path.endsWith(".m3u") && !path.endsWith(".mpd")
    }

    /** True when [url] sends [SportsStartupLogic.PROBE_BYTES] within [withinMs]. Never throws. */
    suspend fun answers(url: String, withinMs: Long): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val client = Net.player.newBuilder().callTimeout(withinMs, TimeUnit.MILLISECONDS).build()
            val req = Request.Builder().url(url).header("User-Agent", LiveTaps.UA)
                .apply { StreamHeaders.headersFor(url).forEach { (k, v) -> if (StreamHeaders.allowed(k)) header(k, v) } }
                .build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use false
                val ins = r.body?.byteStream() ?: return@use false
                val buf = ByteArray(16 * 1024)
                var got = 0L
                while (got < SportsStartupLogic.PROBE_BYTES) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    got += n
                }
                got >= SportsStartupLogic.PROBE_BYTES
            }
        }.getOrDefault(false)
    }
}
