package com.ipvio.stream

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File

/**
 * Subtitles from the internet for movies and episodes whose stream has none in the wanted language. Source: the free
 * OpenSubtitles addon of Stremio (opensubtitles-v3.strem.io; no account, no key), asked by IMDb id. Only the IMDb id,
 * season and episode and, for plain video files, the file's fingerprint and size ([videoHash]) are sent – never the
 * stream address. The files are saved in the app's cache (at most [KEEP]) and
 * handed to the player as local files, so the stream's own request headers never go to the subtitle server.
 */
object OnlineSubs {
    private const val KEEP = 40
    private const val MAX_BYTES = 2_000_000
    private const val LOOKUP_CACHE_SIZE = 120
    private val found = LinkedHashMap<String, List<OnlineSubsLogic.Sub>>(16, 0.75f, true)
    private val subtitleClient by lazy {
        Net.withTimeouts(4, 6).newBuilder().callTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build()
    }

    // Timing is applied when lines are shown (SubOverlayLogic); moved copies of the files are no longer written

    /**
     * OpenSubtitles' fingerprint of a video file (size plus the sums of its first and last 64 KB): subtitles uploaded for
     * exactly this file come back marked, and those match the voices without syncing. Two small range requests; null
     * for anything that is not a plain file on a server that answers range requests (live channels, HLS).
     */
    private val hashes = LinkedHashMap<String, OnlineSubsLogic.VideoHash?>(16, 0.75f, true)
    suspend fun videoHash(url: String): OnlineSubsLogic.VideoHash? = withContext(Dispatchers.IO) {
        if (!url.startsWith("http") || ".m3u8" in url.lowercase()) return@withContext null
        synchronized(hashes) { if (hashes.containsKey(url)) return@withContext hashes[url] }
        val chunk = 65536L
        val client = Net.withTimeouts(5, 6).newBuilder().callTimeout(10, java.util.concurrent.TimeUnit.SECONDS).build()
        fun range(from: Long, to: Long): Pair<ByteArray, Long>? {
            val b = Request.Builder().url(url).header("Range", "bytes=$from-$to")
            StreamHeaders.headersFor(url).forEach { (k, v) -> b.header(k, v) }
            if (StreamHeaders.headersFor(url).keys.none { it.equals("User-Agent", true) }) b.header("User-Agent", "Mozilla/5.0 (Linux; Android) FofTV")
            return client.newCall(b.build()).execute().use { r ->
                if (r.code != 206) return@use null
                val total = r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: return@use null
                val bytes = r.body?.byteStream()?.use { it.readNBytesCompat((to - from + 1).toInt()) } ?: return@use null
                bytes to total
            }
        }
        val h = runCatching {
            val (head, size) = range(0, chunk - 1) ?: return@runCatching null
            if (size < chunk * 2) return@runCatching null
            val (tail, tailSize) = range(size - chunk, size - 1) ?: return@runCatching null
            if (head.size.toLong() != chunk || tail.size.toLong() != chunk || tailSize != size) return@runCatching null
            OnlineSubsLogic.osHash(size, head, tail)
        }.getOrNull()
        if (h != null) synchronized(hashes) {
            hashes[url] = h
            if (hashes.size > LOOKUP_CACHE_SIZE) hashes.remove(hashes.keys.first())
        }
        h
    }

    private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
        val out = ByteArray(n); var got = 0
        while (got < n) { val k = read(out, got, n - got); if (k <= 0) break; got += k }
        return if (got == n) out else out.copyOf(got)
    }

    /** A copy stretched for the video's frame rate ([OnlineSubsLogic.fpsScale]); the file itself when no stretch is needed. */
    suspend fun fpsFixed(original: File, scale: Double): File = withContext(Dispatchers.IO) {
        if (scale == 1.0) return@withContext original
        runCatching {
            val f = File(original.parentFile, original.nameWithoutExtension + "_f" + Math.round(scale * 10000) + ".srt")
            if (!f.isFile) f.writeText(OnlineSubsLogic.retime(original.readText(), 0L, scale))
            f
        }.getOrDefault(original)
    }

    /** The cues of the (unmoved) subtitle file behind [f], for "Sync to a line". */
    suspend fun cuesOf(f: File): List<Pair<Long, String>> = withContext(Dispatchers.IO) {
        runCatching { OnlineSubsLogic.cues(originalOf(f).readText()) }.getOrDefault(emptyList())
    }

    /** The downloaded original behind a (possibly moved) subtitle file. */
    fun originalOf(f: File): File = File(f.parentFile, f.name.replace(Regex("_d-?\\d+(_k\\d+)?\\.srt$"), ".srt"))

    /** Search the built-in provider and subtitle add-ons configured on this TV. */
    suspend fun all(c: Context, imdb: String, series: Boolean, season: Int, ep: Int,
                    hash: OnlineSubsLogic.VideoHash? = null): List<OnlineSubsLogic.Sub> = coroutineScope {
        Stremio.ensure(c)
        val generic = OnlineSubsLogic.url(imdb, series, season, ep) ?: return@coroutineScope emptyList()
        val builtIn = async {
            val matched = hash?.let { OnlineSubsLogic.url(imdb, series, season, ep, it) }
                ?.let { lookup(it) }.orEmpty()
            if (matched.any { it.exact && !it.forced && it.lang == "en" } && matched.any { it.exact && it.forced && it.lang == "en" }) matched
            else matched + lookup(generic)
        }
        val suffix = generic.removePrefix(OnlineSubsLogic.BASE)
        val alternatives = Stremio.addons.filter { it.subtitles && it.base.startsWith("https://") }
            .map { addon -> async { lookup(addon.base.trimEnd('/') + suffix, trustExact = false) } }
        val subdl = async { subDl(c, imdb, series, season, ep) }
        (builtIn.await() + alternatives.awaitAll().flatten() + subdl.await()).distinctBy { it.url }
    }

    fun subDlKey(c: Context): String =
        c.applicationContext.getSharedPreferences("fof_subdl", Context.MODE_PRIVATE).getString("api_key", "").orEmpty()

    fun setSubDlKey(c: Context, key: String) {
        c.applicationContext.getSharedPreferences("fof_subdl", Context.MODE_PRIVATE).edit().putString("api_key", key.trim()).apply()
    }

    enum class SubDlConnection { Connected, Rejected, RateLimited, Unavailable }

    /** Verify a key before replacing the working device setting. Never display the request URL. */
    suspend fun checkSubDlKey(key: String): SubDlConnection = withContext(Dispatchers.IO) {
        val url = "https://api.subdl.com/api/v1/me".toHttpUrl().newBuilder()
            .addQueryParameter("api_key", key.trim()).build()
        try {
            subtitleClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
                when (response.code) {
                    401, 403 -> SubDlConnection.Rejected
                    429 -> SubDlConnection.RateLimited
                    in 200..299 -> {
                        val body = response.body?.boundedBytes() ?: return@use SubDlConnection.Unavailable
                        val json = org.json.JSONObject(body.toString(Charsets.UTF_8))
                        if (json.optBoolean("status", true)) SubDlConnection.Connected else SubDlConnection.Rejected
                    }
                    else -> SubDlConnection.Unavailable
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            SubDlConnection.Unavailable
        }
    }

    private suspend fun subDl(c: Context, imdb: String, series: Boolean, season: Int, ep: Int): List<OnlineSubsLogic.Sub> =
        withContext(Dispatchers.IO) {
            val key = subDlKey(c)
            if (key.isBlank()) return@withContext emptyList()
            val cacheKey = "subdl:${AccountCloudLogic.hash(key)}:$imdb:$season:$ep"
            synchronized(found) { found[cacheKey] }?.let { return@withContext it }
            val builder = "https://api.subdl.com/api/v1/subtitles".toHttpUrl().newBuilder()
                .addQueryParameter("api_key", key).addQueryParameter("imdb_id", imdb)
                .addQueryParameter("type", if (series) "tv" else "movie")
                .addQueryParameter("languages", "EN").addQueryParameter("unpack", "1")
            if (series) builder.addQueryParameter("season_number", season.toString()).addQueryParameter("episode_number", ep.toString())
            val result = runCatching {
                subtitleClient.newCall(Request.Builder().url(builder.build()).build()).execute().use { response ->
                    if (!response.isSuccessful) emptyList()
                    else response.body?.boundedBytes()?.let {
                        OnlineSubsLogic.parseSubDl(it.toString(Charsets.UTF_8), if (series) season else null, ep)
                    }.orEmpty()
                }
            }.getOrDefault(emptyList())
            if (result.isNotEmpty()) synchronized(found) {
                found[cacheKey] = result
                if (found.size > LOOKUP_CACHE_SIZE) found.remove(found.keys.first())
            }
            result
        }

    private suspend fun lookup(url: String, trustExact: Boolean = true): List<OnlineSubsLogic.Sub> =
        withContext(Dispatchers.IO) {
            synchronized(found) { found[url] } ?: runCatching {
                val request = Request.Builder().url(url).header("User-Agent", "FofTV").build()
                subtitleClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) emptyList()
                    else response.body?.boundedBytes()?.let { OnlineSubsLogic.parse(it.toString(Charsets.UTF_8), trustExact) }.orEmpty()
                }
            }.getOrDefault(emptyList()).also { list ->
                if (list.isNotEmpty()) synchronized(found) {
                    found[url] = list
                    if (found.size > LOOKUP_CACHE_SIZE) found.remove(found.keys.first())
                }
            }
        }

    internal fun fileName(sub: OnlineSubsLogic.Sub): String =
        "s" + AccountCloudLogic.hash(sub.url) + ".srt"

    /** The subtitle as a local file (downloaded once). Null when it could not be loaded. */
    suspend fun file(c: Context, s: OnlineSubsLogic.Sub): File? = withContext(Dispatchers.IO) {
        val dir = File(c.cacheDir, "subs").apply { mkdirs() }
        val f = File(dir, fileName(s))
        if (f.isFile && f.length() > 0) return@withContext f.also { it.setLastModified(System.currentTimeMillis()) }
        runCatching {
            val req = Request.Builder().url(s.url).header("User-Agent", "FofTV").build()
            subtitleClient.newCall(req).execute().use { r ->
                val body = r.body ?: return@use null
                if (!r.isSuccessful) return@use null
                val bytes = body.boundedBytes() ?: return@use null
                // WebVTT (common for subtitles sent with a stream) is turned into SRT, the format the player and sync use
                val srt = if (OnlineSubsLogic.looksLikeVtt(bytes)) OnlineSubsLogic.vttToSrt(String(bytes, Charsets.UTF_8)).toByteArray() else bytes
                if (!OnlineSubsLogic.looksLikeSrt(srt)) return@use null
                val temp = File.createTempFile("sub", ".part", dir)
                try {
                    temp.writeBytes(srt)
                    f.takeIf { temp.renameTo(it) || it.isFile }
                } finally {
                    temp.delete()
                }
            }
        }.getOrNull().also {
            // Keep the newest files only
            dir.listFiles { f -> f.extension == "srt" }?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() }
        }
    }
    private fun okhttp3.ResponseBody.boundedBytes(): ByteArray? {
        if (contentLength() > MAX_BYTES) return null
        val input = source()
        if (input.request(MAX_BYTES + 1L)) return null
        return input.readByteArray()
    }

}

/** Pure part (tested in OnlineSubsLogicTest). */
object OnlineSubsLogic {
    const val BASE = "https://opensubtitles-v3.strem.io"

    /** [release]: file and release names the subtitle was made for; [fps]: its frame rate (0 = unknown). */
    class Sub(val url: String, val lang: String, val release: String = "", val fps: Float = 0f, val exact: Boolean = false, val forced: Boolean = false)

    /** OpenSubtitles fingerprint: 16 hex digits and the file size. */
    class VideoHash(val hash: String, val size: Long)

    /** Size plus the first and last 64 KB read as little-endian 64-bit numbers, all added up (overflow ignored). */
    fun osHash(size: Long, head: ByteArray, tail: ByteArray): VideoHash {
        var h = size
        for (part in listOf(head, tail)) {
            val bb = java.nio.ByteBuffer.wrap(part).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            while (bb.remaining() >= 8) h += bb.long
        }
        return VideoHash(String.format("%016x", h), size)
    }

    /** What is playing: its file/release name (from the addon) and the video's frame rate (0 = unknown). */
    class Hint(val name: String, val fps: Float)

    fun url(imdb: String, series: Boolean, season: Int, ep: Int, hash: VideoHash? = null): String? {
        if (!Regex("tt\\d{5,}").matches(imdb)) return null
        val extra = if (hash == null) "" else "/videoHash=${hash.hash}&videoSize=${hash.size}"
        return if (series) {
            if (season < 1 || ep < 1) null else "$BASE/subtitles/series/$imdb:$season:$ep$extra.json"
        } else "$BASE/subtitles/movie/$imdb$extra.json"
    }

    // OpenSubtitles' own codes that are not ISO 639-2
    private val EXTRA = mapOf("pob" to "pt", "pb" to "pt", "spn" to "es", "ze" to "zh", "zht" to "zh", "zhe" to "zh")

    fun lang(code: String?): String? {
        val c = code?.trim()?.lowercase() ?: return null
        return EXTRA[c] ?: TrackLogic.norm(c)
    }

    private val forcedLabel = Regex("""(?i)(?:^|[^a-z])(?:forced|foreign[ ._-]+(?:parts?|dialogue)[ ._-]+only|non[ ._-]+english[ ._-]+only)(?:$|[^a-z])""")
    fun isForced(label: String?): Boolean = label != null && forcedLabel.containsMatchIn(label)

    private val languageMarker = Regex(
        """(?i)^\s*[\[(]\s*(?:(?:speaking|speaks|talking|talks)\s+(?:in\s+)?[a-z][a-z -]*|in\s+[a-z][a-z -]*|spanish|español)\s*[\])]\s*[.:]?\s*$"""
    )

    /** Caption indicating the language without transcribing what was said. */
    internal fun isLanguageMarker(text: CharSequence): Boolean = languageMarker.matches(text)

    fun parse(json: String, trustExact: Boolean = true): List<Sub> = runCatching {
        val a = org.json.JSONObject(json).optJSONArray("subtitles") ?: return emptyList()
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val u = o.optString("url")
            val l = lang(o.optString("lang")) ?: return@mapNotNull null
            val rel = listOf("subtitleFileName", "movieReleaseName", "releaseGroup", "releaseFormat").joinToString(" ") { o.optString(it) }
            val fps = o.optInt("fpsMilli", 0) / 1000f
            // "m": how OpenSubtitles matched it, "h" = made for exactly this file (by its fingerprint)
            if (!u.startsWith("https://")) null else Sub(u, l, rel.trim(), fps, exact = trustExact && o.optString("m") == "h", forced = o.optBoolean("foreignPartsOnly") || o.optBoolean("forced") || isForced(rel))
        }
    }.getOrDefault(emptyList())

    /** Use individual English SRTs and require exact episode metadata for season packs. */
    internal fun parseSubDl(json: String, season: Int?, episode: Int): List<Sub> = runCatching {
        val root = org.json.JSONObject(json)
        if (!root.optBoolean("status")) return emptyList()
        val records = root.optJSONArray("subtitles") ?: return emptyList()
        val downloadPath = Regex("""/subtitle/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+""")
        buildList {
            for (i in 0 until records.length()) {
                val record = records.optJSONObject(i) ?: continue
                val files = record.optJSONArray("unpack_files") ?: continue
                for (j in 0 until files.length()) {
                    val file = files.optJSONObject(j) ?: continue
                    if (!file.optString("format").equals("srt", true) || lang(file.optString("language")) != "en") continue
                    if (season != null && (file.optInt("season") != season || file.optInt("episode") != episode)) continue
                    val path = file.optString("url").removePrefix("https://dl.subdl.com")
                    if (!downloadPath.matches(path)) continue
                    val release = listOf(record.optString("release_name"), file.optString("release_name"), file.optString("name"))
                        .filter { it.isNotBlank() }.joinToString(" ")
                    add(Sub("https://dl.subdl.com$path", "en", release, record.optString("fps").toFloatOrNull() ?: 0f, forced = isForced(release)))
                }
            }
        }.distinctBy { it.url }
    }.getOrDefault(emptyList())

    /**
     * The first [max] in [lang], those made for the same release as what plays first ([hint]): same frame rate (a
     * subtitle for 25 fps drifts further off on a 23.976 fps video every minute), same source (Blu-ray, WEB, HDTV, DVD),
     * same release group, same resolution. Then the server's order (most downloaded first). No duplicates.
     */
    fun pick(all: List<Sub>, lang: String, max: Int, hint: Hint? = null): List<Sub> {
        val want = lang(lang) ?: return emptyList()
        val l = all.filter { it.lang == want }.distinctBy { it.url }
        return l.withIndex().sortedWith(compareBy({ if (it.value.forced) 1 else 0 }, { if (it.value.exact) 0 else 1 }, { if (hint == null) 0 else -score(it.value, hint) }, { it.index }))
            .map { it.value }.take(max)
    }

    private val SOURCES = listOf(
        "bluray" to listOf("bluray", "blu-ray", "bdrip", "brrip", "bdremux", "remux"),
        "web" to listOf("web-dl", "webdl", "webrip", "web"),
        "hdtv" to listOf("hdtv"),
        "dvd" to listOf("dvdrip", "dvd")
    )
    private val RES = listOf("2160p", "1080p", "720p", "480p")
    private fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9-]+")).filter { it.isNotEmpty() }.toSet()
    private fun source(w: Set<String>) = SOURCES.firstOrNull { (_, keys) -> keys.any { it in w } }?.first
    /** Last word after "-" in a scene name ("Inside.Man.2006.720p.HDDVD.x264-SEPTiC" -> "septic"). */
    private fun group(s: String) = Regex("-([A-Za-z0-9]{2,})(?:\\.[a-z0-9]{2,4})?(?:\\s|$)").findAll(s).lastOrNull()?.groupValues?.get(1)?.lowercase()

    /** "septic/hddvd": release group and source of a subtitle's release name, the part that decides its timing. */
    internal fun releaseKey(name: String): String = listOfNotNull(group(name), source(words(name))).joinToString("/")

    /** Accept a translation from the same release group and source when a video hash match is unavailable. */
    internal fun translationCandidates(all: List<Sub>, hint: Hint): List<Sub> {
        val releaseGroup = group(hint.name)
        val releaseSource = source(words(hint.name))
        return all.filter { sub ->
            sub.forced && sub.lang == "en" && (sub.exact ||
                (releaseGroup != null && releaseSource != null && group(sub.release) == releaseGroup &&
                    source(words(sub.release)) == releaseSource && sub.fps > 0f && hint.fps > 0f &&
                    kotlin.math.abs(sub.fps - hint.fps) < 0.1f))
        }.sortedByDescending { it.exact }.distinctBy { it.url }.take(3)
    }

    /** How well a subtitle fits what plays (higher = better); 0 when nothing is known. */
    fun score(sub: Sub, hint: Hint): Int {
        var p = 0
        if (hint.fps > 0f && sub.fps > 0f) p += if (kotlin.math.abs(hint.fps - sub.fps) < 0.1f) 4 else -6
        val a = words(sub.release); val b = words(hint.name)
        val sa = source(a); val sb = source(b)
        if (sa != null && sb != null) p += if (sa == sb) 2 else -1
        val ga = group(sub.release); val gb = group(hint.name)
        if (ga != null && ga == gb) p += 3
        val ra = RES.firstOrNull { it in a }; val rb = RES.firstOrNull { it in b }
        if (ra != null && ra == rb) p += 1
        return p
    }

    /**
     * The subtitle text with every time moved by [ms] (positive = later, negative = earlier; never before 0:00), for
     * "Subtitle timing" in the player. SRT times look like 00:01:02,345.
     */
    fun shiftSrt(text: String, ms: Long): String = retime(text, ms, 1.0)

    /** Every time × [scale] (frame-rate fix, see [fpsScale]) and then moved by [ms]. */
    fun retime(text: String, ms: Long, scale: Double): String {
        if (ms == 0L && scale == 1.0) return text
        return TIME.replace(text) { m ->
            val (h, mi, se, f) = m.destructured
            val raw = ((h.toLong() * 60 + mi.toLong()) * 60 + se.toLong()) * 1000 + f.toLong()
            val t = (Math.round(raw * scale) + ms).coerceAtLeast(0L)
            String.format(java.util.Locale.US, "%02d:%02d:%02d,%03d", t / 3_600_000, t / 60_000 % 60, t / 1000 % 60, t % 1000)
        }
    }
    private val TIME = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{3})")

    /**
     * Stretch for a subtitle made for another frame rate: one timed for a 25 fps release runs 4 % fast against a
     * 23.976 fps video (the voices fall further behind every minute). 1.0 when unknown or the same.
     */
    fun fpsScale(subFps: Float, videoFps: Float): Double {
        if (subFps <= 0f || videoFps <= 0f || kotlin.math.abs(subFps - videoFps) < 0.1f) return 1.0
        val r = subFps.toDouble() / videoFps
        return if (r in 0.9..1.1) r else 1.0
    }

    /** The cues of an SRT: start time (ms) and text on one line. */
    fun cues(text: String): List<Pair<Long, String>> {
        val out = ArrayList<Pair<Long, String>>()
        for (block in text.replace("\r", "").split(Regex("\n\\s*\n"))) {
            val lines = block.trim().lines()
            val ti = lines.indexOfFirst { "-->" in it }
            if (ti < 0) continue
            val m = TIME.find(lines[ti]) ?: continue
            val (h, mi, se, f) = m.destructured
            val start = ((h.toLong() * 60 + mi.toLong()) * 60 + se.toLong()) * 1000 + f.toLong()
            val words = lines.drop(ti + 1).joinToString(" ").replace(Regex("<[^>]+>|\\{[^}]*\\}"), "").trim()
            if (words.isNotEmpty()) out.add(start to words)
        }
        return out
    }

    /** Start and end (ms) of every cue with words, for the automatic sync. */
    fun spans(text: String): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        for (block in text.replace("\r", "").split(Regex("\n\\s*\n"))) {
            val lines = block.trim().lines()
            val ti = lines.indexOfFirst { "-->" in it }
            val words = lines.drop(ti + 1).joinToString(" ").trim()
            // Sound labels ("[Laughs]", "(music)") are not speech
            if (ti < 0 || words.none(Char::isLetter) || words.startsWith("[") || words.startsWith("(") || words.startsWith("♪")) continue
            val ts = TIME.findAll(lines[ti]).toList()
            if (ts.size < 2) continue
            fun ms(m: MatchResult): Long { val (h, mi, se, f) = m.destructured; return ((h.toLong() * 60 + mi.toLong()) * 60 + se.toLong()) * 1000 + f.toLong() }
            val a = ms(ts[0]); val b = ms(ts[1])
            if (b > a) out.add(a to b)
        }
        return out
    }

    /** A line to sync with: the first after [fromMs] with at least 3 words and no sound label ("[Laughs]"). */
    fun syncLine(cues: List<Pair<Long, String>>, fromMs: Long): Pair<Long, String>? =
        cues.firstOrNull { it.first >= fromMs && it.second.split(' ').count { w -> w.any(Char::isLetter) } >= 3 && !it.second.trim().startsWith("[") && !it.second.trim().startsWith("(") }

    /** Languages on offer with how many subtitles each: the [preferred] ones first (in that order), then by count. */
    fun languages(all: List<Sub>, preferred: List<String>): List<Pair<String, Int>> {
        val pref = preferred.mapNotNull { lang(it) }.distinct()
        return all.groupingBy { it.lang }.eachCount().entries
            .sortedWith(compareBy<Map.Entry<String, Int>>({ pref.indexOf(it.key).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { -it.value }, { it.key }))
            .map { it.key to it.value }
    }

    /** "English", "Romanian" … for a language code (two or three letters); the code itself when unknown. */
    fun langName(code: String): String {
        val n = runCatching { java.util.Locale(code).getDisplayLanguage(java.util.Locale.ENGLISH) }.getOrNull()
        return if (n.isNullOrBlank() || n.equals(code, true)) code.uppercase() else n
    }

    /** A subtitle file, not an error page: an SRT starts with a cue number (after an optional BOM). */
    fun looksLikeVtt(bytes: ByteArray): Boolean =
        String(bytes, 0, minOf(bytes.size, 20), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\r', '\n').startsWith("WEBVTT")

    /** WebVTT to SRT: numbered cues, comma before the milliseconds, hours added where missing, tags and notes dropped. */
    fun vttToSrt(text: String): String {
        val out = StringBuilder()
        var n = 0
        val time = Regex("""((?:\d+:)?\d{1,2}:\d{2})\.(\d{3})\s*-->\s*((?:\d+:)?\d{1,2}:\d{2})\.(\d{3})""")
        fun full(t: String) = t.split(':').let { if (it.size == 2) "00:" + it[0].padStart(2, '0') + ":" + it[1] else it[0].padStart(2, '0') + ":" + it[1] + ":" + it[2] }
        for (block in text.replace("\r", "").split(Regex("\n\\s*\n"))) {
            val lines = block.trim().lines()
            val ti = lines.indexOfFirst { "-->" in it }
            if (ti < 0) continue
            val m = time.find(lines[ti]) ?: continue
            val words = lines.drop(ti + 1).map { it.replace(Regex("<(?!/?[ibu]>)[^>]+>"), "") }.filter { it.isNotBlank() }
            if (words.isEmpty()) continue
            n++
            out.append(n).append('\n')
                .append(full(m.groupValues[1])).append(',').append(m.groupValues[2]).append(" --> ")
                .append(full(m.groupValues[3])).append(',').append(m.groupValues[4]).append('\n')
                .append(words.joinToString("\n")).append("\n\n")
        }
        return out.toString()
    }

    fun looksLikeSrt(bytes: ByteArray): Boolean {
        val head = String(bytes, 0, minOf(bytes.size, 200), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\r', '\n', '\t')
        return head.isNotEmpty() && head[0].isDigit() && "-->" in String(bytes, 0, minOf(bytes.size, 400), Charsets.UTF_8)
    }
}

/**
 * Subtitles an addon sends along with a stream link (Stremio "subtitles" on the stream). They are made for that exact
 * file, so the player uses them first and never syncs them. Kept per link for this session, like [StreamHeaders].
 */
object StreamSubs {
    private const val MAX = 500
    private val byUrl = java.util.concurrent.ConcurrentHashMap<String, List<OnlineSubsLogic.Sub>>()

    fun remember(url: String, subs: List<OnlineSubsLogic.Sub>) {
        if (subs.isEmpty()) return
        if (byUrl.size > MAX) byUrl.clear()
        byUrl[url] = subs
    }

    fun of(vararg urls: String): List<OnlineSubsLogic.Sub> = urls.firstNotNullOfOrNull { byUrl[it] }.orEmpty()

    /** Stremio subtitle entries ({url, lang}) as exact subtitles; entries without an https link or language are skipped. */
    fun parse(arr: org.json.JSONArray): List<OnlineSubsLogic.Sub> = (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val url = o.optString("url").takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return@mapNotNull null
        val lang = TrackLogic.norm(o.optString("lang")) ?: return@mapNotNull null
        val label = (o.optString("id") + " " + o.optString("label")).lowercase()
        OnlineSubsLogic.Sub(url, lang, exact = true, forced = "forced" in label)
    }.distinctBy { it.url }
}
