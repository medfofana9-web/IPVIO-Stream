package com.ipvio.stream

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Calendar (Fof TV): new episodes of your shows (favorites, My List, Continue Watching), new movies, your teams' games.
 * Episode dates come from TMDB (cached for 6 hours), games from ESPN like the sports area. Times in the TV's time zone.
 */
object CalendarData {
    /** kind: 0 show, 1 movie, 2 game. [sec] = start in epoch seconds (0 = only the day is known). */
    class Entry(val day: LocalDate, val sec: Long, val title: String, val sub: String, val kind: Int, val image: String?,
                val item: Item?, val game: SportData.Game? = null, val mine: Boolean = true)

    private var cache: Pair<Long, List<Entry>>? = null
    private var airing: Pair<Long, List<Entry>>? = null

    private fun json(url: String): JSONObject? = runCatching {
        Net.base.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.string()?.let { JSONObject(it) } else null }
    }.getOrNull()
    private fun img(p: String?) = p?.takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/w500$it" }
    private fun date(s: String?) = runCatching { LocalDate.parse(s) }.getOrNull()

    fun clear() { cache = null }

    private fun imdbOf(i: Item): String? = i.id.removePrefix("stremio:").takeIf { i.id.startsWith("stremio:") && StremioLogic.isImdb(it) }

    /** Episodes of a show from Cinemeta (free, no key); only catalog titles (stremio:tt...). */
    private fun cinemetaShow(s: Item, from: LocalDate, to: LocalDate): List<Entry> {
        val tt = imdbOf(s) ?: return emptyList()
        val m = json("https://v3-cinemeta.strem.io/meta/series/$tt.json")?.optJSONObject("meta") ?: return emptyList()
        val vs = m.optJSONArray("videos") ?: return emptyList()
        val bg = m.optString("background").takeIf { it.startsWith("http") }
        return (0 until vs.length()).mapNotNull { i ->
            val v = vs.getJSONObject(i)
            val se = v.optInt("season"); if (se <= 0) return@mapNotNull null
            val d = runCatching { java.time.OffsetDateTime.parse(v.optString("released")).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate() }.getOrNull() ?: return@mapNotNull null
            if (d < from || d > to) return@mapNotNull null
            Entry(d, 0, s.title, "S$se · E${v.optInt("episode")}", 0, v.optString("thumbnail").takeIf { it.startsWith("http") } ?: bg, s)
        }
    }

    /** A followed movie's release date from Cinemeta. */
    private fun cinemetaMovie(mv: Item, from: LocalDate, to: LocalDate): Entry? {
        val tt = imdbOf(mv) ?: return null
        val m = json("https://v3-cinemeta.strem.io/meta/movie/$tt.json")?.optJSONObject("meta") ?: return null
        val d = runCatching { java.time.OffsetDateTime.parse(m.optString("released")).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate() }.getOrNull() ?: return null
        if (d < from || d > to) return null
        return Entry(d, 0, mv.title, "Movie", 1, m.optString("background").takeIf { it.startsWith("http") }, mv)
    }

    /** My calendar: this and next month for your shows, upcoming movies, your teams' next 7 days. */
    suspend fun mine(ctx: android.content.Context, shows: List<Item>, movies: List<Item>): List<Entry> = withContext(Dispatchers.IO) {
        cache?.let { if (System.currentTimeMillis() - it.first < 6 * 3600_000L) return@withContext it.second }
        val hasKey = MetaRepo.enabled()   // without a TMDB key: games still show, shows/movies use Cinemeta's dates
        val key = Config.TMDB_KEY
        val out = ArrayList<Entry>()
        val from = LocalDate.now().minusDays(45); val to = LocalDate.now().plusDays(75)
        coroutineScope {
            val showJobs = shows.distinctBy { it.id }.take(30).map { s -> async {
                if (!hasKey) return@async cinemetaShow(s, from, to)
                val m = MetaRepo.basic(ctx, s) ?: return@async cinemetaShow(s, from, to)
                val tv = json("https://api.themoviedb.org/3/tv/${m.tmdbId}?api_key=$key&language=en-US") ?: return@async emptyList()
                val season = (tv.optJSONObject("next_episode_to_air") ?: tv.optJSONObject("last_episode_to_air"))?.optInt("season_number") ?: return@async emptyList()
                val se = json("https://api.themoviedb.org/3/tv/${m.tmdbId}/season/$season?api_key=$key&language=en-US") ?: return@async emptyList()
                val eps = se.optJSONArray("episodes") ?: return@async emptyList()
                val net = tv.optJSONArray("networks")?.optJSONObject(0)?.optString("name").orEmpty()
                (0 until eps.length()).mapNotNull { i ->
                    val e = eps.getJSONObject(i)
                    val d = date(e.optString("air_date")) ?: return@mapNotNull null
                    Entry(d, 0, s.title, "S${e.optInt("season_number")} · E${e.optInt("episode_number")}" + (if (net.isNotBlank()) " · $net" else ""),
                        0, img(e.optString("still_path")) ?: m.backdrop, s)
                }
            } }
            // Followed movies: their own release date (any key)
            val followedMovies = movies.distinctBy { it.id }.take(30).map { mv -> async { cinemetaMovie(mv, from, to.plusDays(300)) } }
            val movieJob = async {
                if (!hasKey) return@async emptyList<Entry>()
                val up = json("https://api.themoviedb.org/3/movie/upcoming?api_key=$key&language=en-US&region=US")?.optJSONArray("results")
                (0 until (up?.length() ?: 0)).mapNotNull { i ->
                    val o = up!!.getJSONObject(i)
                    val d = date(o.optString("release_date")) ?: return@mapNotNull null
                    Entry(d, 0, o.optString("title"), "In theaters", 1, img(o.optString("backdrop_path")), null, mine = false)
                }
            }
            val gameJob = async {
                val zone = General.zone()
                (0..6).map { d -> async {
                    val ymd = SportData.ymd(d, zone)
                    SportLeagues.enabled().filter { it.kind == SportData.KIND_TEAM }.map { l -> async { runCatching { SportData.fetch(l, ymd) }.getOrDefault(emptyList()) } }.awaitAll().flatten()
                } }.awaitAll().flatten().filter { SportFavs.isFavGame(it) || SportHubFavs.isFavGame(it) }.distinctBy { it.key }.map { g ->
                    Entry(Instant.ofEpochSecond(g.start).atZone(ZoneId.systemDefault()).toLocalDate(), g.start,
                        g.away.short + " at " + g.home.short, g.league, 2, null, null, g)
                }
            }
            out += showJobs.awaitAll().flatten(); out += followedMovies.awaitAll().filterNotNull()
            out += movieJob.await().filter { e -> out.none { it.kind == 1 && it.title.equals(e.title, true) } }; out += gameJob.await()
        }
        val r = out.sortedWith(compareBy({ it.day }, { it.sec }))
        if (r.isNotEmpty()) cache = System.currentTimeMillis() to r
        r
    }

    /** Airing today: what TMDB lists as on TV today (US), matched to your playlist when the title is there. */
    suspend fun airingToday(byTitle: Map<String, Item>): List<Entry> = withContext(Dispatchers.IO) {
        airing?.let { if (System.currentTimeMillis() - it.first < 3 * 3600_000L) return@withContext it.second }
        if (!MetaRepo.enabled()) return@withContext emptyList()
        val a = json("https://api.themoviedb.org/3/tv/airing_today?api_key=${Config.TMDB_KEY}&language=en-US&timezone=America/New_York")?.optJSONArray("results")
        val today = LocalDate.now()
        val r = (0 until (a?.length() ?: 0)).map { i ->
            val o = a!!.getJSONObject(i)
            val t = o.optString("name")
            Entry(today, 0, t, "Airing today", 0, img(o.optString("backdrop_path")), byTitle[t.lowercase(Locale.ROOT)], mine = false)
        }
        if (r.isNotEmpty()) airing = System.currentTimeMillis() to r
        r
    }
}

