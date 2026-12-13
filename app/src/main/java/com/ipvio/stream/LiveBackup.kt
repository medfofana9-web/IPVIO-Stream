package com.ipvio.stream

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// These are web pages, never IPTV channels. Consult them only on a viewer request.
internal object LiveBackup {
    private const val API = "https://strmfree.pk/api/v1/"
    private val player = Regex("""https://(?:strmfree\.st|strmfree\.pk|streamfree\.top)/embed/[a-z0-9_-]+/[a-zA-Z0-9_-]+""")
    private val variant = Regex("""(?:(?:480|720|1080|2160)p\d*|4k\d*)?""", RegexOption.IGNORE_CASE)
    private val keyPattern = Regex("[a-zA-Z0-9_-]{1,180}")
    private var cached: Pair<Long, JSONObject>? = null

    private fun read(path: String): JSONObject {
        val conn = URL(API + path).openConnection() as HttpURLConnection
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
