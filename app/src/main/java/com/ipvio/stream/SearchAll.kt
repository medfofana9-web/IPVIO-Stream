package com.ipvio.stream

import kotlinx.coroutines.ensureActive
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Pure matching rules of the search over everything (no Android, testable). */
object SearchAllLogic {
    /** Words that only join a matchup ("lakers vs celtics") and must not have to match. */
    private val JOIN = setOf("vs", "v", "at", "and", "game", "the")

    /**
     * What to keep in "Recent searches" when a result is opened: the typed search with its last word completed from the
     * title ("inside m" + Inside Man → "inside man", "dipl" + The Diplomat → "diplomat"), or the search as typed when that
     * word is already whole. Null for a half word that the title does not complete (a typo found by tolerance, "inse"),
     * so the list no longer fills with fragments.
     */
    fun historyTerm(q: String, title: String): String? {
        val t = q.trim().replace(Regex("\\s+"), " ")
        if (t.length < 2) return null
        val head = t.substringBeforeLast(' ', "")
        val last = t.substringAfterLast(' ').lowercase()
        val words = title.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() }
        if (words.any { it == last }) return t
        val done = words.firstOrNull { it.startsWith(last) } ?: return null
        return (if (head.isEmpty()) "" else "$head ") + done
    }

    fun tokens(q: String): List<String> = ChannelSearch.norm(q).split(' ').filter { it.isNotEmpty() && it !in JOIN }

    /** Every word of the query occurs as the start of a word in [hay] ("lak" finds "Lakers", "celt" finds "Celtics"). */
    fun matches(hay: String, tokens: List<String>): Boolean {
        if (tokens.isEmpty()) return false
        val words = ChannelSearch.norm(hay).split(' ')
        return tokens.all { t -> words.any { it.startsWith(t) || typo(t, it) } || (t.length >= 4 && words.any { t in it }) }
    }

    /** Genre the query names ("comedy", "scifi", "horor"), or null. Aliases cover common spellings. */
    fun genre(q: String, genres: List<String>): String? {
        val t = ChannelSearch.norm(q).replace(" ", "")
        if (t.length < 3) return null
        val alias = mapOf("scifi" to "Sci-Fi", "sciencefiction" to "Sci-Fi", "reality" to "Reality-TV", "realitytv" to "Reality-TV",
            "docs" to "Documentary", "documentaries" to "Documentary", "cartoon" to "Animation", "cartoons" to "Animation", "anime" to "Animation",
            "kids" to "Family", "romcom" to "Romance", "scary" to "Horror")
        alias[t]?.let { a -> return genres.firstOrNull { it == a } }
        return genres.firstOrNull { g -> val n = ChannelSearch.norm(g).replace(" ", ""); n == t || (t.length >= 4 && n.startsWith(t)) || typo(t, n) || (t.endsWith("s") && n == t.dropLast(1)) }
    }

    /** Typo tolerance: 1 edit for words of 5+ letters, 2 for 9+ (also against the word's prefix while typing). */
    fun typo(t: String, w: String): Boolean {
        val max = when { t.length >= 9 -> 2; t.length >= 5 -> 1; else -> 0 }
        if (max == 0 || w.length < t.length - max) return false
        if (dist(t, w, max) <= max) return true
        return w.length > t.length && dist(t, w.substring(0, t.length), max) <= max
    }

    /** Levenshtein distance with early exit once every cell exceeds [max]. */
    fun dist(a: String, b: String, max: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > max) return max + 1
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i; var best = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (cur[j] < best) best = cur[j]
            }
            if (best > max) return max + 1
            val tmp = prev; prev = cur; cur = tmp
        }
        return prev[b.length]
    }

    /** Common short forms people type on a remote, searched by the full title. */
    private val ABBR = mapOf(
        "got" to "game of thrones", "hotd" to "house of the dragon", "lotr" to "the lord of the rings", "twd" to "the walking dead",
        "b99" to "brooklyn nine-nine", "ahs" to "american horror story", "svu" to "law & order special victims unit",
        "himym" to "how i met your mother", "iasip" to "its always sunny in philadelphia", "oitnb" to "orange is the new black",
        "tlou" to "the last of us", "rhoa" to "real housewives of atlanta", "bcs" to "better call saul",
        "gotg" to "guardians of the galaxy",
        "tmnt" to "teenage mutant ninja turtles", "pob" to "power book", "p valley" to "p-valley"
    )

    fun expand(q: String): String = ABBR[q.trim().lowercase()] ?: q

    /** Shorter forms of a query that found nothing: without the last letter, then without the last word, then the longest word. */
    fun retries(q: String): List<String> {
        val t = q.trim()
        val out = ArrayList<String>()
        if (t.length >= 4) out.add(t.dropLast(1))
        val w = t.split(' ').filter { it.isNotBlank() }
        if (w.size >= 2) { out.add(w.dropLast(1).joinToString(" ")); w.maxByOrNull { it.length }?.takeIf { it.length >= 4 }?.let { out.add(it) } }
        return out.distinct().filter { it.length >= 2 && it != t }
    }

    /** Title order: exact title first, then titles starting with the query, then the rest (stable, keeps the source order). */
    fun titleRank(title: String, q: String): Int {
        val t = ChannelSearch.norm(title).trim(); val n = ChannelSearch.norm(q).trim()
        if (n.isEmpty()) return 3
        return when {
            t == n || t.removePrefix("the ") == n.removePrefix("the ") -> 0
            t.startsWith(n) -> 1
            matches(title, tokens(q)) -> 2
            else -> 3
        }
    }

    /** Exact matches first; the same title and year from two sources is shown once. */
    fun <T> order(list: List<T>, q: String, title: (T) -> String, year: (T) -> String): List<T> =
        list.distinctBy { ChannelSearch.norm(title(it)).trim() + "|" + year(it) }.sortedBy { titleRank(title(it), q) }

    /** Live first, then upcoming (soonest first), then finished (latest first). */
    fun rank(state: Int, start: Long): Long = when (state) { 1 -> -1L; 0 -> start; else -> Long.MAX_VALUE / 2 - start }
}

/** Search over the sports data: games of the next days, teams and leagues (ESPN, cached). */
object SearchSports {
    private const val DAYS = 3
    private const val MAX_AGE = 5 * 60_000L

    /** Games of all switched-on leagues: today and the next days, plus the current events of event sports. */
    @Volatile private var memo: Pair<Long, List<SportData.Game>>? = null
    private val lock = kotlinx.coroutines.sync.Mutex()

    suspend fun games(): List<SportData.Game> = lock.withLock {
        memo?.let { if (System.currentTimeMillis() - it.first < 3 * 60_000L) return@withLock it.second }
        val r = load()
        memo = System.currentTimeMillis() to r
        r
    }

    private suspend fun load(): List<SportData.Game> = withContext(Dispatchers.IO) {
        val tz = General.zone()
        val range = SportData.ymd(0, tz) + "-" + SportData.ymd(DAYS - 1, tz)
        val leagues = SportData.LEAGUES.filter { SportLeagues.on(it) }
        val fetched = runCatching {
            coroutineScope {
                leagues.map { l ->
                    async {
                        runCatching { if (l.kind == SportData.KIND_TEAM) SportData.fetch(l, range, MAX_AGE) else SportData.fetchCurrent(l, MAX_AGE) }
                            .getOrDefault(emptyList())
                    }
                }.awaitAll().flatten()
            }
        }.getOrDefault(emptyList()).distinctBy { it.key }
        // The shared score map is UI state: written and read on the main thread
        withContext(Dispatchers.Main) {
            SportFeed.put(fetched)
            (fetched + SportFeed.latest.values.toList()).distinctBy { it.key }.map { SportFeed.latest[it.key] ?: it }
        }
    }

    private fun hay(t: SportData.Team) = t.name + " " + t.short + " " + t.abbr

    fun findGames(all: List<SportData.Game>, q: String): List<SportData.Game> {
        val tk = SearchAllLogic.tokens(q)
        return all.filter { g -> SearchAllLogic.matches(hay(g.home) + " " + hay(g.away) + " " + g.title + " " + g.league + " " + g.note, tk) }
            .sortedBy { SearchAllLogic.rank(it.state, it.start) }.take(24)
    }

    fun findTeams(all: List<SportData.Game>, q: String): List<Pair<SportData.League, SportData.Team>> {
        val tk = SearchAllLogic.tokens(q)
        val out = LinkedHashMap<String, Pair<SportData.League, SportData.Team>>()
        for (g in all) {
            if (g.solo) continue
            val l = SportData.leagueOf(g) ?: continue
            for (t in listOf(g.home, g.away)) {
                if (t.name.isBlank() || !SearchAllLogic.matches(hay(t), tk)) continue
                out.getOrPut(l.name + "|" + t.id.ifBlank { t.name }) { l to t }
            }
        }
        return out.values.take(20)
    }

    fun findLeagues(q: String): List<SportData.League> {
        val tk = SearchAllLogic.tokens(q)
        return SportData.LEAGUES.filter { SearchAllLogic.matches(it.name + " " + it.catName + " " + it.sport, tk) }
    }
}

/**
 * Search over the TV guide: shows on now or later today on the playlist's channels.
 * Built for big guides (20,000+ channels, ~80 shows each): no copy per title (case-insensitive contains on the original
 * text), stops at once when a newer query starts (cooperative cancellation), and collects at most 200 hits.
 * The first version normalized every title of the whole guide on each keystroke and kept running after the next
 * keystroke; on a Fire TV that ran out of CPU and memory and Android closed the app.
 */
object SearchGuide {
    suspend fun shows(live: List<Item>, q: String): List<GuideSearchLogic.Hit> {
        val words = SearchAllLogic.tokens(q).filter { it.length >= 2 }
        if (words.isEmpty() || q.trim().length < 3) return emptyList()
        val now = System.currentTimeMillis() / 1000
        val until = now + 12 * 3600
        val out = ArrayList<GuideSearchLogic.Hit>()
        val seen = HashSet<String>()
        for ((n, c) in live.withIndex()) {
            if (n % 256 == 0) kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val id = c.tvgId ?: continue
            if (!seen.add(id.lowercase())) continue
            for (e in Xmltv.forChannel(id)) {
                if (e.end <= now || e.start >= until) continue
                val t = e.title
                if (words.all { t.contains(it, ignoreCase = true) }) out.add(GuideSearchLogic.Hit(c, e))
            }
            if (out.size >= 200) break
        }
        return out.sortedBy { it.entry!!.start }.take(24)
    }
}

/** The first card of a row takes the requester the keyboard jumps to. */
private fun Modifier.first(i: Int, r: FocusRequester?): Modifier = if (i == 0 && r != null) focusRequester(r) else this

@Composable
internal fun ResultTitle(text: String) {
    // Same section title as Home and Sports (no accent bar)
    Text(text, color = Color.White, fontSize = spx(DS.SectionTitleSp), fontWeight = FontWeight.Bold, raw = true,
        modifier = Modifier.padding(start = DS.PageX, top = 22.dp))
}

/** Catalog titles (movies or shows) as poster cards that open the title page. */
@Composable
internal fun SearchTitleRow(title: String, list: List<Item>, cardW: Int, first: FocusRequester?, onFocus: (Item) -> Unit, onOpen: (Item) -> Unit) {
    if (list.isEmpty()) return
    Column {
        ResultTitle(title)
        LazyRow(contentPadding = PaddingValues(horizontal = DS.PageX, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            itemsIndexed(list, key = { _, it -> "title|" + it.id }) { i, x ->
                // Redesign "Screen 1": the title (and year) under every poster
                Column(Modifier.width(cardW.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RowPosterCard(x, cardW.dp, Modifier.first(i, first).restoreFocus(x.id).onFocusChanged { if (it.hasFocus) onFocus(x) }, expand = false) { onOpen(x) }
                    Text(x.title, color = Color.White, fontSize = spx(15), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, raw = true)
                    x.year?.let { Text(it.toString(), color = Muted, fontSize = spx(13), maxLines = 1, raw = true) }
                }
            }
        }
    }
}

/** Games: the same matchup tiles as the sports area. */
@Composable
internal fun SearchGameRow(games: List<SportData.Game>, first: FocusRequester?, onGame: (SportData.Game) -> Unit) {
    if (games.isEmpty()) return
    Column {
        ResultTitle("Games")
        LazyRow(contentPadding = PaddingValues(horizontal = DS.PageX, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            itemsIndexed(games, key = { _, it -> "game|" + it.key }) { i, g -> GameTileCard(g, Modifier.first(i, first), place = "search") { onGame(g) } }
        }
    }
}

/** Teams and leagues as round-logo pills; OK opens their page in the sports area. */
@Composable
internal fun SearchTeamRow(
    teams: List<Pair<SportData.League, SportData.Team>>, leagues: List<SportData.League>, first: FocusRequester?,
    onTeam: (SportData.League, SportData.Team) -> Unit, onLeague: (SportData.League) -> Unit
) {
    if (teams.isEmpty() && leagues.isEmpty()) return
    Column {
        ResultTitle(if (teams.isEmpty()) "Leagues" else if (leagues.isEmpty()) "Teams" else "Teams & leagues")
        LazyRow(contentPadding = PaddingValues(horizontal = DS.PageX, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(teams, key = { i, _ -> "t$i" }) { i, (l, t) ->
                SearchChip(t.name, l.name, t.logo, t.abbr, Modifier.first(i, first)) { onTeam(l, t) }
            }
            itemsIndexed(leagues, key = { i, _ -> "l$i" }) { i, l ->
                SearchChip(l.name, l.catName, null, l.name, Modifier.first(if (teams.isEmpty()) i else 1, first)) { onLeague(l) }
            }
        }
    }
}

/** TV guide hits: show title, channel and time; OK plays the channel. */
@Composable
internal fun SearchShowRow(hits: List<GuideSearchLogic.Hit>, first: FocusRequester?, onPlay: (Item) -> Unit) {
    if (hits.isEmpty()) return
    val now = System.currentTimeMillis() / 1000
    Column {
        ResultTitle("On TV")
        LazyRow(contentPadding = PaddingValues(horizontal = DS.PageX, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(hits, key = { i, _ -> "e$i" }) { i, h ->
                val e = h.entry!!
                val onNow = e.start <= now && e.end > now
                val sub = if (onNow) h.channel.title + " · until " + hhmm(e.end) else hhmm(e.start) + " · " + h.channel.title
                val done = if (onNow && e.end > e.start) ((now - e.start).toFloat() / (e.end - e.start)).coerceIn(0f, 1f) else null
                SearchChip(e.title, sub, h.channel.logo, h.channel.title, Modifier.first(i, first), wide = true, progress = done) { onPlay(h.channel) }
            }
        }
    }
}

@Composable
private fun SearchChip(title: String, sub: String, logo: String?, fallback: String, modifier: Modifier = Modifier, wide: Boolean = false, progress: Float? = null, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) focusScale(1.05f) else 1f, FocusMotion, label = "searchchip")
    val shape = RoundedCornerShape(dpx(14))
    Row(
        modifier.width(dpx(if (wide) 340 else 280)).height(dpx(84)).graphicsLayer { scaleX = sc; scaleY = sc }
            .clip(shape).background(Surf)
            .border(if (f) 3.dp else 1.dp, if (f) Color.White else DS.Hairline, shape)
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = dpx(14)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dpx(12))
    ) {
        // TV guide hits (wide): the channel logo large on a light tile so it can be read from the sofa
        if (wide) Box(Modifier.size(dpx(60)).clip(RoundedCornerShape(dpx(12))).background(Color(0xFFF2F3F6)), contentAlignment = Alignment.Center) {
            TeamLogo(logo, fallback, dpx(50))
        } else Box(Modifier.size(dpx(52)).clip(RoundedCornerShape(50)).background(DS.Overlay2), contentAlignment = Alignment.Center) {
            TeamLogo(logo, fallback, dpx(40))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = spx(17), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, raw = true)
            Text(sub, color = Muted, fontSize = spx(14), maxLines = 1, overflow = TextOverflow.Ellipsis, raw = true)
            // How far the show on now has got
            if (progress != null) Box(Modifier.padding(top = dpx(6)).fillMaxWidth().height(dpx(3)).clip(RoundedCornerShape(50)).background(Color(0x1FFFFFFF))) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color(0xFFE50914)))
            }
        }
    }
}
