package com.ipvio.stream

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext

// These are web pages, never IPTV channels. Consult them only on a viewer request.
internal object LiveBackup {
    private const val API = "https://strmfree.pk/api/v1/"
    private val player = Regex("""https://(?:strmfree\.st|strmfree\.pk|streamfree\.top)/embed/[a-z0-9_-]+/[a-zA-Z0-9_-]+""")
    private val variant = Regex("""(?:(?:480|720|1080|2160)p\d*|4k\d*)?""", RegexOption.IGNORE_CASE)
    private val keyPattern = Regex("[a-zA-Z0-9_-]{1,180}")
    private var cached: Pair<Long, JSONObject>? = null

    private const val SCHEDULE = "https://sportsbite.org/api/schedule?status=live&limit=100"
    private const val DAY = "https://sportsbite.org/api/schedule?date="
    private val scheduleCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, JSONObject>>()
    private fun page(url: String): JSONObject? {
        val now = android.os.SystemClock.elapsedRealtime()
        scheduleCache[url]?.let { if (now - it.first < 30_000L) return it.second }
        val json = runCatching { read(url) }.getOrNull() ?: return null
        if (scheduleCache.size >= 5) scheduleCache.clear()
        scheduleCache[url] = now to json
        return json
    }
    suspend fun sportsBite(g: SportData.Game): List<String> = withContext(Dispatchers.IO) {
        if (g.state != 1 || g.solo) return@withContext emptyList<String>()
        val day = java.time.Instant.ofEpochSecond(g.start).toString().take(10)
        fun matchesFrom(json: JSONObject?): List<String> {
            val rows = json?.optJSONArray("events") ?: return emptyList()
            val result = linkedSetOf<String>()
            fun add(url: String) {
                if (url.startsWith("https://embed.sportsbite.org/") && url.none { it.isWhitespace() }) result.add(url)
            }
            for (i in 0 until rows.length()) {
                val event = rows.optJSONObject(i) ?: continue
                if (event.optString("status").lowercase() in setOf("ended","finished","cancelled","postponed","final")) continue
                val teams = event.optJSONObject("teams")
                val home = teams?.optJSONObject("home")?.optString("name").orEmpty()
                val away = teams?.optJSONObject("away")?.optString("name").orEmpty()
                val title = if (home.isNotBlank() && away.isNotBlank()) "$home vs $away" else event.optString("title")
                val stamp = event.optLong("start_timestamp", event.optLong("start_time", 0L))
                val time = if (stamp < 100000000000L) stamp * 1000L else stamp
                if (time > 0 && kotlin.math.abs(time - g.start * 1000L) > 5400000L) continue
                if (!SportData.matches(g, title)) continue
                val streams = event.optJSONArray("streams")
                if (streams != null) for (j in 0 until streams.length()) add(streams.optJSONObject(j)?.optString("embed_url").orEmpty())
                add(event.optString("embed_url"))
            }
            return result.take(5)
        }
        val now = matchesFrom(page(SCHEDULE))
        if (now.isNotEmpty()) return@withContext now
        (1..2).map { number -> async {
            matchesFrom(page(DAY + day + "&limit=100&page=" + number))
        } }.awaitAll().flatten().distinct().take(5)
    }

    private fun read(path: String): JSONObject {
        val conn = URL(if (path == SCHEDULE || path.startsWith(DAY)) path else API + path).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 3000
            conn.readTimeout = 3500
            check(conn.responseCode == 200)
            val body = conn.inputStream.bufferedReader().use { reader ->
                val buf = CharArray(8192)
                val text = StringBuilder()
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    check(text.length + n <= 2_000_000)
                    text.append(buf, 0, n)
                }
                text.toString()
            }
            return JSONObject(body)
        } finally { conn.disconnect() }
    }

    @Synchronized private fun catalog(): JSONObject {
        val now = android.os.SystemClock.elapsedRealtime()
        cached?.let { if (now - it.first < 60_000) return it.second }
        return read("streams").also { cached = now to it }
    }

    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("[^a-z0-9]+"), " ")
        .replace(Regex("\\b(fc|afc|cf|sc)\\b"), " ").replace(Regex("\\s+"), " ").trim()

    suspend fun find(g: SportData.Game): List<String> = withContext(Dispatchers.IO) {
        if (g.state != 1 || g.solo) return@withContext emptyList<String>()
        val category = when (SportData.sportOf(g)) {
            "basketball" -> "basketball"
            "soccer" -> "soccer"
            "nfl" -> "football"
            "boxing" -> "combat"
            else -> return@withContext emptyList<String>()
        }
        fun names(t: SportData.Team) = listOf(t.name, t.short).map { norm(it) }.filter { it.length >= 3 }
        val home = names(g.home)
        val away = names(g.away)
        val rows = catalog().getJSONArray("streams")
        val key = (0 until rows.length()).mapNotNull { i ->
            val r = rows.optJSONObject(i) ?: return@mapNotNull null
            if (r.optString("category") != category || r.optLong("match_timestamp") !in (g.start-2700)..(g.start+2700)) return@mapNotNull null
            val sides = r.optString("name").lowercase().split(Regex("""\s+(?:vs?\.?|at|@|-|–)\s+""")).map { norm(it) }
            if (sides.size != 2 || sides[0] == sides[1]) return@mapNotNull null
            val (a,b) = sides
            if ((a in home && b in away) == (b in home && a in away)) return@mapNotNull null
            r.optString("stream_key").takeIf { keyPattern.matches(it) }
        }.singleOrNull() ?: return@withContext emptyList<String>()
        val response = read("sources/" + key)
        if (response.optString("stream_key") != key) return@withContext emptyList<String>()
        val sources = response.getJSONArray("sources")
        val base = "/embed/" + category + "/" + key
        (0 until sources.length()).mapNotNull { i ->
            val row = sources.optJSONObject(i) ?: return@mapNotNull null
            val url = row.optString("url")
            if (row.opt("live") != true || !player.matches(url)) return@mapNotNull null
            val path = URL(url).path
            url.takeIf { path.startsWith(base) && variant.matches(path.removePrefix(base)) }
        }.distinctBy { URL(it).path }.take(5)
    }
}
