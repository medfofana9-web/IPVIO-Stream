package com.ipvio.stream

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

/**
 * Watch Live: connects an ESPN event with the channels of your playlist. ESPN delivers no streams; the channel comes only from
 * your own channel list, in this order:
 *  1. chosen by hand ("Assign channel", [SportFix]),
 *  2. TV guide: a show on one of your channels around the start time whose title names both teams (or the race / tournament),
 *  3. channel name: the channel itself names both teams (event channels of some providers).
 * No URL is ever built; playing uses the normal player.
 */
object SportWatch {
    /** [why]: 0 = chosen by hand, 1 = TV guide, 2 = channel name, 3 = network, 4 = team channel, 5 = learned. [show] = detail text. */
    class Hit(val ch: Item, val why: Int, val show: String) {
        /** Hand pick, guide, channel name and ESPN-listed network play automatically; team, learned and guesses stay manual ([SportEvidence]). */
        val autoEligible: Boolean get() = SportEvidence.autoEligible(why)
    }

    /**
     * Play order: a hand pick, then the network ESPN lists for the game (the actual broadcaster – the card shows it),
     * then event channels naming both teams, then TV guide matches (a guide entry can be wrong: a channel listed the
     * game but showed another match), learned picks, team channels, guesses.
     */
    private fun prio(why: Int) = SportEvidence.prio(why)

    /** Sports shows from the TV guide (now and the next 48 h), computed by the hub once a minute. */
    @Volatile var slots: List<SportLogic.Slot> = emptyList()
        private set
    var version by mutableIntStateOf(0)
        private set

    // Callers sort off the main thread; sorting the whole 48 h guide here froze Sports on a Fire TV (auto-reports #64-#66,
    // TimSort with boxed Long compares inside setSlots). An already sorted list is only checked, in one pass.
    fun setSlots(s: List<SportLogic.Slot>) { slots = if (sortedByStart(s)) s else s.sortedBy { it.prog.start }; version++ }

    fun sortedByStart(s: List<SportLogic.Slot>): Boolean {
        for (k in 1 until s.size) if (s[k - 1].prog.start > s[k].prog.start) return false
        return true
    }

    /** Guide slots that start between [lo] and [hi] (slots are sorted by start, so this stays fast with a 30-hour guide). */
    private fun slotsBetween(lo: Long, hi: Long): List<SportLogic.Slot> {
        val all = slots
        var a = 0; var b = all.size
        while (a < b) { val m = (a + b) ushr 1; if (all[m].prog.start < lo) a = m + 1 else b = m }
        var e = a
        while (e < all.size && all[e].prog.start <= hi) e++
        return all.subList(a, e)
    }

    private val RACE = Regex("""formel\s?1|formula\s?1|\bf1\b|grand\s?prix""", RegexOption.IGNORE_CASE)
    private val GOLF = Regex("""\bgolf\b|\bpga\b""", RegexOption.IGNORE_CASE)
    private val UFC = Regex("""\bufc\b""", RegexOption.IGNORE_CASE)

    /** Does a show text belong to this event? */
    fun showMatches(g: SportData.Game, text: String): Boolean = when (SportData.kindOf(g)) {
        SportData.KIND_RACE -> RACE.containsMatchIn(text)
        SportData.KIND_GOLF -> GOLF.containsMatchIn(text)
        SportData.KIND_FIGHT -> UFC.containsMatchIn(text) || SportData.matches(g, text)
        else -> SportData.matches(g, text)
    }

    private val cache = HashMap<String, Pair<Int, List<Hit>>>()

    // Event channels ("DAZN 3: Arsenal – Spurs") are sports channels: matching names only there keeps big playlists fast
    private var sportSig = 0
    private var sportList: List<Item> = emptyList()
    private fun sportChannels(live: List<Item>): List<Item> {
        val sig = contentSig(live)
        synchronized(this) {
            if (sig != sportSig) { sportList = live.filter { SportLogic.isSportChannel(it) }; sportSig = sig }
            return sportList
        }
    }

    // Match sports categories and event-shaped names in one stable list so the per-game cache can reuse the scan.
    private var evSig = 0
    private var evList: List<Item> = emptyList()
    private val EVENT_NAME = Regex("""\b(vs\.?|v|at|@|-|–)\b|\|.*\S""", RegexOption.IGNORE_CASE)
    private fun eventChannels(live: List<Item>): List<Item> {
        val sig = contentSig(live)
        synchronized(this) {
            if (sig != evSig) {
                val sports = sportChannels(live).toHashSet()
                evList = live.filter { c ->
                    c in sports || (c.kind == Kind.LIVE && c.title.length > 12 && EVENT_NAME.containsMatchIn(c.title))
                }
                evSig = sig
            }
            return evList
        }
    }

    @Volatile private var lastInput: List<Item>? = null
    /** Last sources found per game: the Watch page opens with them at once and refreshes in the background. */
    val lastHits = java.util.concurrent.ConcurrentHashMap<String, List<Hit>>()

    /** New provider names arrived: prepare the lookups again for the list the screens last used. */
    fun rewarm() { lastInput?.let { prewarm(it) } }

    /** Prepares the list of sports channels in the background (otherwise the first opening of the hub filters all channels on the main thread). */
    fun prewarm(live0: List<Item>) {
        lastInput = live0
        val live = SportFresh.apply(live0)
        eventChannels(live)
        val sig = sigOf(live)
        prepare(live, sig)
    }

    private val prepLock = Any()
    /**
     * Builds the lookups once per list. Home's live row, the game plan, the hub and an OK press all ask right after the
     * start; without the lock each built the same index at the same time on a slow TV, and every finished copy bumped
     * [prepVersion], so all games were matched again (#140, #298: 4-10 s until a channel was picked).
     */
    private fun prepare(live: List<Item>, sig: Int) {
        val asked = System.nanoTime()
        synchronized(prepLock) {
            if (prep?.sig == sig) return
            val t = System.nanoTime()
            build(live, sig)?.let { prep = it; prepVersion++ }
            val s = System.nanoTime()
            runCatching { SportData.warmFixtureIndex(live) }
            // Cold-start picks of 6-9 s (#345): the report's steps show how long a press waited for another build, how
            // long this build took and how long the soccer fixture index took
            ReportCtx.crumb("sports index w" + (t - asked) / 1_000_000 + " b" + (s - t) / 1_000_000 + " s" + (System.nanoTime() - s) / 1_000_000)
        }
    }

    /**
     * Prepared lookups per channel list: channels by cleaned network name ("US| ESPN HD" → "espn", plus a looser form)
     * and the sports channels with their cleaned title and group (for team channels). Built once per list, off the main thread.
     */
    /**
     * [team]: sports channels with normalized title and group. [byWord]: for each word of those titles, the channels whose
     * title has it – the team directory: "NBA DETROIT PISTONS" is found from "detroit" or "pistons" at once instead of by
     * scanning every sports channel for every game on every press.
     */
    private class Prep(val sig: Int, val net: Map<String, List<Item>>, val team: List<Triple<Item, String, String>>,
                       val byWord: Map<String, IntArray> = emptyMap())
    @Volatile private var prep: Prep? = null
    @Volatile private var building = 0
    var prepVersion by mutableIntStateOf(0)
        private set
    private val worker by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }
    private fun sigOf(live: List<Item>) = contentSig(live)
    /** Same channels = same index, even when the list is a new object (it was rebuilt on every open of a game before). */
    internal fun contentSig(live: List<Item>): Int = live.size * 31 + (live.firstOrNull()?.id?.hashCode() ?: 0) * 17 + (live.lastOrNull()?.id?.hashCode() ?: 0) + (live.getOrNull(live.size / 2)?.id?.hashCode() ?: 0) * 7 + SportFresh.version * 131

    private fun build(live: List<Item>, sig: Int): Prep? = runCatching {
        val m = HashMap<String, MutableList<Item>>()
        for (c in live) if (c.kind == Kind.LIVE && !SportNet.foreign(c.title, c.group)) {
            val t = SportNet.stripPrefix(c.title)
            m.getOrPut(SportNet.key(t)) { ArrayList(2) }.add(c)
            m.getOrPut("~" + SportNet.looseKey(t)) { ArrayList(2) }.add(c)
        }
        val team = sportChannels(live).map { c -> Triple(c, " " + SportNet.norm(SportNet.stripPrefix(c.title)) + " ", " " + SportNet.norm(c.group) + " ") }
        Prep(sig, m, team, TeamIndex.build(team.map { it.second }))
    }.getOrNull()

    /** Ready lookups for this list, or null while they are built in the background (then team and network matches wait). */
    private fun prepFor(live: List<Item>): Prep? {
        val sig = sigOf(live)
        prep?.let { if (it.sig == sig) return it }
        synchronized(this) {
            if (building != sig) {
                building = sig
                worker.execute { prepare(live, sig) }
            }
        }
        return null
    }

    /** Team channels: sports channels whose name or group carries the league tag and name exactly one of the two teams. */
    private fun teamChannels(g: SportData.Game, pr: Prep): List<Pair<Item, Int>> {
        if (g.solo) return emptyList()
        if (g.league == "NFL") {
            return pr.team.mapNotNull { (c, _, _) ->
                val side = SportNet.nflTeamOf(c.title, c.group, g.home.name, g.home.abbr, g.away.name, g.away.abbr)
                if (side == 0) null else c to side
            }.sortedBy { it.second }
        }
        val tags = SportNet.leagueTags(g.league).map { " $it " }
        if (tags.isEmpty()) return emptyList()
        val soccer = SportData.isSoccer(g)
        // Soccer (like the Mac app): only a club's full or short name, never a city word ("Manchester"), and only a channel
        // that is just the team ("Napoli TV"), never an event channel of another match ("Porto - Napoli", "AEK - Real Madrid")
        val hk = (if (soccer) SportData.soccerTeamKeys(g.home) else SportData.keysCached(g.home)).filter { it.length >= 3 }.map { " $it " }
        val ak = (if (soccer) SportData.soccerTeamKeys(g.away) else SportData.keysCached(g.away)).filter { it.length >= 3 }.map { " $it " }
        val out = ArrayList<Pair<Item, Int>>()
        // Only channels whose title has the first word of a team key can contain that key (keys match whole words)
        val cand = TeamIndex.candidates(pr.byWord, hk + ak, pr.team.size)
        for (ix in cand) {
            val (c, title, group) = pr.team[ix]
            if (soccer && (EVENT_NAME.containsMatchIn(c.title) || c.title.contains(':') || title.trim().length > maxOf(g.home.name.length, g.away.name.length) + 12)) continue
            if (tags.none { group.contains(it) || title.contains(it) }) continue
            val h = hk.any { title.contains(it) }
            val a = ak.any { title.contains(it) }
            if (h != a) out.add(c to (if (h) 1 else 2))
        }
        // Favorite team first, otherwise the home team (the home broadcast is usually the main one)
        val favAway = SportFavs.has(g.away) && !SportFavs.has(g.home)
        return out.sortedBy { if (favAway) (if (it.second == 2) 0 else 1) else (if (it.second == 1) 0 else 1) }
    }

    /** Words a provider uses for a soccer competition's own section ("Live | UEFA Champions League", "Live | EPL", "Live | La Liga"). */
    private val SECTION = mapOf(
        "NBA" to listOf("nba", "league pass"),
        "NFL" to listOf("nfl", "sunday ticket"),
        "Premier League" to listOf("premier league", "epl", "english premier"),
        "Champions League" to listOf("champions league", "ucl"),
        "Europa League" to listOf("europa league", "uel"),
        "Conference League" to listOf("conference league", "europa conf", "uecl"),
        "LaLiga" to listOf("la liga", "laliga"),
        "Serie A" to listOf("serie a"),
        "Bundesliga" to listOf("bundesliga"),
        "2. Bundesliga" to listOf("2 bundesliga", "bundesliga 2"),
        "Ligue 1" to listOf("ligue 1", "ligue1"),
        "MLS" to listOf("mls"),
        "Liga MX" to listOf("liga mx"),
        "FA Cup" to listOf("fa cup"),
        "Nations League" to listOf("nations league"),
        "International Friendlies" to listOf("friendly", "friendlies"),
        "Club World Cup" to listOf("club world cup")
    )

    /**
     * 0 = a channel of the provider's section for this competition that shows the game (sure match by name or guide),
     * so "Live | UEFA Champions League" feeds come before every other source; 1 = anything else.
     */
    private fun sectionRank(g: SportData.Game, h: Hit): Int {
        if (h.why != 2 && h.why != 1 && h.why != 0) return 1
        if (g.league != "NBA" && g.league != "NFL" && !SportData.isSoccer(g)) return 1
        val words = SECTION[g.league] ?: listOf(SportNet.norm(g.league)).filter { it.length >= 3 }
        val grp = " " + SportNet.norm(h.ch.group) + " "
        val ttl = " " + SportNet.norm(h.ch.title) + " "
        // "Bundesliga" must not take "2. Bundesliga" feeds and the other way round
        val other2 = g.league == "Bundesliga" && (grp.contains(" 2 bundesliga ") || ttl.contains(" 2 bundesliga "))
        return if (!other2 && words.any { w -> grp.contains(" $w ") || ttl.contains(" $w ") }) 0 else 1
    }

    /** 0 = a channel of a network listed for the game that is sure to show it (event feed naming both teams, or the network itself). */
    private fun netRank(g: SportData.Game, h: Hit): Int {
        // Only feeds that name the game get the network boost; the network channel itself follows them (it may show another game)
        if (g.nets.isEmpty()) return 1
        if (h.why != 2 && h.why != 1) return 1
        val ck = SportNet.key(SportNet.stripPrefix(h.ch.title))
        return if (SportNet.keys(g.nets).any { k -> k.length >= 3 && ck.contains(k) }) 0 else 1
    }

    private val FEED_NO = Regex("""^\d{1,3}$""")
    private val feedCache = HashMap<String, Pair<Int, List<Item>>>()
    /** "Paramount+ 01" … "Paramount+ 40": live channels that are the network plus only a feed number. */
    private fun netFeeds(live: List<Item>, net: String): List<Item> {
        val k = SportNet.key(net)
        if (k.length < 3) return emptyList()
        val sig = sigOf(live)
        synchronized(feedCache) { feedCache[k]?.let { if (it.first == sig) return it.second } }
        val r = live.filter { c ->
            if (c.kind != Kind.LIVE || SportNet.foreign(c.title, c.group)) return@filter false
            val ck = SportNet.key(SportNet.stripPrefix(c.title))
            ck.startsWith(k) && FEED_NO.matches(ck.removePrefix(k))
        }.take(40)
        synchronized(feedCache) { if (feedCache.size > 40) feedCache.clear(); feedCache[k] = sig to r }
        return r
    }

    /**
     * "Other streams" in the player: the sure matches (like the Mac app), then the numbered feeds of the game's network.
     * Never channels of other matches.
     */
    fun pickerChannels(g: SportData.Game, live: List<Item>): List<Item> {
        val ranked = resolve(g, live).filter { it.autoEligible && it.why != 3 }.map { it.ch }
        // The category index misses short fixture names and ungrouped event channels.
        val exact = (if (SportData.isSoccer(g)) emptyList() else SportData.channelsFor(g, SportFresh.apply(live))).map { Hit(it, 2, "") }.toMutableList()
        guard(g, exact)
        return (ranked + exact.filter { it.autoEligible }.map { it.ch })
            .filterNot { SportSession.rejected(it.id) || DeadLinks.isDead(it.url) }.distinctBy { it.url }
    }

    /**
     * The live game a channel opened outside the sports area belongs to (e.g. "US: NBA ATLANTA HAWKS" from the provider's
     * team section). A sure match (hand pick, guide, event name, listed network) wins; otherwise the channel must be the team
     * channel of exactly one live game. [sure] is false when the channel is only that team's feed (it may show another
     * event, e.g. a national-TV exclusive). Null when no live game, or more than one, claims the channel.
     */
    class ChannelGame(val game: SportData.Game, val sure: Boolean, val hits: List<Hit>)

    fun gameForChannel(ch: Item, live0: List<Item>, games: Collection<SportData.Game>): ChannelGame? {
        prewarm(live0)
        val live = SportFresh.apply(live0)
        val pr = prepFor(live)
        val sure = ArrayList<ChannelGame>()
        val team = ArrayList<ChannelGame>()
        for (g in games) {
            if (g.state != 1) continue
            val hits = resolve(g, live)
            val hit = hits.firstOrNull { it.ch.id == ch.id }
            if (hit != null && hit.autoEligible) { sure.add(ChannelGame(g, true, hits)); continue }
            if (pr != null && teamChannels(g, pr).any { it.first.id == ch.id }) team.add(ChannelGame(g, false, hits))
        }
        return sure.singleOrNull() ?: if (sure.isEmpty()) team.singleOrNull() else null
    }

    /**
     * Streams for the player's picker once [gameForChannel] found the game: every channel sure to show it first (ranked like
     * automatic playback), then team feeds and numbered network feeds as manual backups. Never channels of other matches.
     */
    fun alignedChannels(g: SportData.Game, hits: List<Hit>): List<Item> =
        ranked(g, hits.filter { it.autoEligible || it.why in 4..5 || it.show.endsWith(" feed") || it.show.startsWith("Unconfirmed broadcast") }).map { it.ch }

    fun resolve(g: SportData.Game, live0: List<Item>): List<Hit> {
        // Today's channel names from the provider (event channels are renamed every day)
        val live = SportFresh.apply(live0)
        val fixed = SportFix.map[SportFix.key(g)]
        val learned = SportLearn.lookup(g)
        val pr = prepFor(live)
        // Recalculate when addon results, TV networks or game state change.
        // Otherwise an early empty result can remain cached after a match airs.
        val fullSig = listOf(
            contentSig(live), live.size, version,
            SportAddons.version, SportAddons.cached(g).size,
            fixed?.hashCode() ?: 0, learned.hashCode(), SportLearn.version,
            if (pr != null) 1 else 0,
            g.nets.hashCode(), g.tv.hashCode(), g.state,
            g.start.hashCode(), g.end.hashCode(), (System.currentTimeMillis() / 30_000L).toInt()
        ).fold(17) { acc, n -> acc * 31 + n }
        synchronized(cache) { cache[g.key]?.let { if (it.first == fullSig) return it.second.filterNot { h -> g.state == 1 && DeadLinks.isDead(h.ch.url) } } }
        val out = ArrayList<Hit>()
        if (fixed != null) live.firstOrNull { it.id == fixed }?.let { out.add(Hit(it, 0, "")) }
        val soccer = SportData.isSoccer(g)
        val boxing = g.league == "Boxing"
        learned.forEach { id -> live.firstOrNull { it.id == id }?.let { ch ->
            // Soccer: a channel picked for another match (one network, many games at once) is no proof for this one
            val sure = (!soccer && !boxing) || SportData.matches(g, ch.title) ||
                SportNet.teamOf(ch.title, SportData.soccerTeamKeys(g.home), SportData.soccerTeamKeys(g.away)) != 0
            out.add(if (sure) Hit(ch, 5, "") else Hit(ch, 6, "Picked before for another game"))
        } }
        // Event channels that name both teams ("NBA 01: Pacers vs Celtics") are the most exact
        SportData.channelsFor(g, if (soccer) live else eventChannels(live)).forEach { out.add(Hit(it, 2, "")) }
        val multiDay = g.end > g.start
        for (s in slotsBetween(g.start - 90 * 60, if (multiDay) maxOf(g.end, g.start + 90 * 60) else g.start + 90 * 60)) {
            val nearStart = kotlin.math.abs(s.prog.start - g.start) <= 90 * 60 ||
                (multiDay && s.prog.start in g.start..g.end && g.state != 2)
            if (!nearStart) continue
            val exact = SportData.matches(g, s.prog.title)
            // A running game: an entry naming both teams counts even when the guide starts it later than the real kickoff
            // (the provider listed Napoli @ Manchester City at 4:00 for a 3:00 game); other entries must be on now
            if (g.state == 1 && !s.live && !(exact && s.prog.start - g.start in 0..90 * 60)) continue
            if (exact) out.add(Hit(s.ch, 1, s.prog.title))
            else if (showMatches(g, s.prog.title)) out.add(Hit(s.ch, 6, s.prog.title))
        }
        // A provider can attach guide data to just one quality of a channel.
        val guideMatches = out.filter { it.why == 1 }.associateBy { channelFamily(it.ch) }
        if (guideMatches.isNotEmpty()) {
            val at = if (g.state == 1) System.currentTimeMillis() / 1000 else g.start
            val exactIds = out.mapTo(HashSet()) { it.ch.id }
            for (ch in live) {
                if (ch.id in exactIds) continue
                val guideMatch = guideMatches[channelFamily(ch)] ?: continue
                val ownGuide = SportGuard.entryAt(Xmltv.forChannel(ch.tvgId), at)
                if (SportGuard.inactive(ch.title)) continue
                if (ownGuide != null && !SportData.matches(g, ownGuide.title)) continue
                out.add(Hit(ch, 1, guideMatch.show))
            }
        }
        // Streams of the game from the addons (Pengu …): exact, so before the network guesses
        if (!boxing) SportAddons.cached(g).forEach { out.add(Hit(it, 2, "Addon")) }
        if (pr != null && !boxing) {
            teamChannels(g, pr).forEach { (c, t) -> out.add(Hit(c, 4, if (t == 1) g.home.name else g.away.name)) }
            // ESPN often lists no TV for games it does not carry itself (e.g. USA vs Haiti on TBS/truTV): then the usual US
            // networks of that competition are tried, so the game is never "no channel found" while it is on TV
            // Networks ESPN lists for this game count as a match; the usual rights holders are only a guess (manual)
            for (n in g.nets.distinct()) (pr.net[SportNet.key(n)] ?: pr.net["~" + SportNet.looseKey(n)])?.forEach { out.add(Hit(it, 3, n)) }
            // Numbered feeds of a listed network ("US| Paramount+ 03") without a match name: may show any of that night's games,
            // so they are offered (right after the sure matches), not auto-played
            for (n in g.nets.distinct()) netFeeds(live, n).forEach { out.add(Hit(it, 6, "$n feed")) }
            for (n in SportRights.usual(g).filter { it !in g.nets }.distinct()) (pr.net[SportNet.key(n)] ?: pr.net["~" + SportNet.looseKey(n)])?.forEach { out.add(Hit(it, 6, "Usually on $n")) }
            // Still nothing: the networks that carry this sport in the US (tried in order by the player)
            if (out.none { it.autoEligible }) for (n in SportRights.fallback(g)) (pr.net[SportNet.key(n)] ?: pr.net["~" + SportNet.looseKey(n)])?.forEach { out.add(Hit(it, 6, "Usually on $n")) }
        }
        // Event identity first: a guessed channel (network, team, learned) whose own name or guide entry says it is off
        // air or shows another matchup never plays automatically – it stays on the list, labeled unconfirmed
        guard(g, out)
        // Working channels before ones marked broken; the rest of the list is the backup order for the player
        // The network on the game card (Paramount+) is tried first: its event feed for this game, then the network channel
        // Soccer: the provider's section for the competition first, then the listed network (Paramount+), then the rest
        val r = out.filter { g.state != 1 || it.autoEligible }.sortedWith(compareBy<Hit>({ if (it.autoEligible) 0 else 1 }, { if (it.show == "Addon") 1 else 0 }, { sectionRank(g, it) }, { netRank(g, it) }, { prio(it.why) }))
            .distinctBy { it.ch.id }.sortedBy { if (DeadLinks.isDead(it.ch.url)) 1 else 0 }
        synchronized(cache) { if (cache.size > 800) cache.clear(); cache[g.key] = fullSig to r }
        return r.filterNot { g.state == 1 && DeadLinks.isDead(it.ch.url) }
    }

    private data class ChannelFamily(val source: Int, val group: String, val language: String, val name: String)

    private fun channelFamily(ch: Item) = ChannelFamily(ch.src, ch.group, ch.lang, LiveBundleLogic.baseName(ch.title))

    /** See [SportGuard]: demotes guessed hits (network 3, team 4, learned 5) that the channel itself contradicts. */
    private fun guard(g: SportData.Game, out: MutableList<Hit>) {
        if (g.state == 2) return
        val nowS = System.currentTimeMillis() / 1000
        val at = if (g.state == 1) nowS else g.start
        for (i in out.indices) {
            val h = out[i]
            if (h.why !in 0..5) continue
            val guide = runCatching { SportGuard.entryAt(Xmltv.forChannel(h.ch.tvgId), at) }.getOrNull()
            // Before kickoff a team channel saying "Live in 2 hours" is expected: only its guide at kickoff counts
            val title = if (g.state == 1) h.ch.title else ""
            if (SportGuard.nonGame(title) || SportGuard.wrongLeague(title, g.league)) {
                out[i] = Hit(h.ch, 6, "Not the live matchup")
                continue
            }
            // Exact event names and guide matches keep their rank unless the current guide explicitly contradicts them.
            // Generic or missing guide data does not invalidate an exact event title.
            if (h.why == 3) {
                val confirmed = guide != null && SportGuard.check(title, guide) { showMatches(g, it) } == SportGuard.Verdict.OK &&
                    (showMatches(g, guide.title) || showMatches(g, guide.desc))
                if (confirmed) out[i] = Hit(h.ch, 1, guide!!.title)
                else out[i] = Hit(h.ch, 6, "Unconfirmed broadcast · choose manually")
                continue
            }
            when (SportGuard.check(title, guide) { showMatches(g, it) }) {
                // The team's own channel whose guide names this game ("NBA: Pistons at Magic", "DET @ ORL"): as good as
                // an exact match, so it is tried with the event feeds instead of after them
                SportGuard.Verdict.OK -> if (h.why == 4 && guide != null && (showMatches(g, guide.title) || showMatches(g, guide.desc)))
                    out[i] = Hit(h.ch, 1, guide.title)
                SportGuard.Verdict.INACTIVE -> out[i] = Hit(h.ch, 6, "No event on this channel now")
                SportGuard.Verdict.GUIDE_INACTIVE -> out[i] = Hit(h.ch, 6, "Guide: no event on this channel")
                SportGuard.Verdict.OTHER_EVENT -> out[i] = Hit(h.ch, 6, "Guide shows another event: " + guide?.title.orEmpty())
            }
        }
    }

    /**
     * Automatic playback and recovery use event-specific evidence or a channel assigned for this game.
     * Network, team and learned suggestions remain available on the manual Watch Live page.
     */
    fun channels(g: SportData.Game, live0: List<Item>): List<Item> {
        return ranked(g, resolve(g, live0).filter { it.autoEligible }).map { it.ch }
    }

    /** Best source first: working links, guide/event evidence, the game's own network, then how well a feed played before. */
    fun ranked(g: SportData.Game, hits: List<Hit>): List<Hit> {
        val c = SportSession.appCtx()
        val health = SportHealth.snapshot(c)
        val now = System.currentTimeMillis()
        fun history(h: Hit) = health[SportHealth.key(g.league, h.ch.id)]?.takeIf { it.recent(now) }
        return hits.sortedWith(compareBy<Hit>(
            { if (DeadLinks.isDead(it.ch.url)) 1 else 0 },
            { if (it.autoEligible) 0 else 1 },
            { if (it.why == 3) 1 else 0 },
            { if (it.show == "Addon") 1 else 0 },
            { if (it.why != 0 && history(it)?.cooling(now) == true) 1 else 0 },
            { sectionRank(g, it) },
            { netRank(g, it) },
            { prio(it.why) },
            { -(history(it)?.quality ?: 0) },
            { if (c != null) -FeedScore.score(c, it.ch.id) else 0 }
        ))
    }

    /** Start from a matched feed immediately. If there is none, let either refresh supply one. */
    suspend fun startupChannels(ctx: android.content.Context?, g: SportData.Game, live: List<Item>): List<Item> {
        suspend fun match(): List<Item> = withContext(Dispatchers.Default) {
            prewarm(live)
            channels(g, live)
        }

        val t0 = System.nanoTime()
        val ready = match()
        ReportCtx.crumb("sports match " + (System.nanoTime() - t0) / 1_000_000 + " ms " + ready.size)
        if (ready.isNotEmpty() || g.state == 2) return ready
        return withTimeoutOrNull(3_000L) {
            coroutineScope {
                val completed = Channel<Unit>(2)
                val nameLookup = launch {
                    try {
                        SportFresh.awaitRefresh()
                    } finally {
                        completed.trySend(Unit)
                    }
                }
                val addonLookup = launch {
                    try {
                        if (ctx != null) SportAddons.find(ctx, g)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ctx?.let { AutoReport.issue(it, "sports", "add-on lookup failed: " + e.javaClass.simpleName) }
                    } finally {
                        completed.trySend(Unit)
                    }
                }
                try {
                    repeat(2) {
                        completed.receive()
                        val found = match()
                        if (found.isNotEmpty()) return@coroutineScope found
                    }
                    emptyList()
                } finally {
                    nameLookup.cancel()
                    addonLookup.cancel()
                }
            }
        }.orEmpty()
    }

}

/** Watch Live page: the event, all matching channels with reason and availability, play, assign by hand. */
@Composable
internal fun WatchPage(g0: SportData.Game, hub: HubCtx) {
    val ctx = LocalContext.current
    SportFix.init(ctx)
    val g = SportFeed.latest[g0.key] ?: g0
    val prepVersion = SportWatch.prepVersion
    val addonVersion = SportAddons.version
    val epgVersion = SportWatch.version
    var addonPending by remember(g.key) { mutableStateOf(false) }
    var retry by remember(g.key) { mutableIntStateOf(0) }
    // Matching a game against thousands of channels must never happen in
    // composition. Until the first lookup is complete show an actual
    // searching state, not the misleading "no matching channel" message.
    val freshVersion = SportFresh.version
    LaunchedEffect(g.key, retry) {
        if (retry > 0) withContext(Dispatchers.IO) { SportFresh.refresh(force = true) }
        else SportFresh.awaitRefresh()
    }
    val hitsState = remember(g.key) { mutableStateOf<List<SportWatch.Hit>?>(SportWatch.lastHits[g.key]) }
    val hitsLoading by hitsState
    LaunchedEffect(g.key, g.state, retry, g.nets, hub.live, prepVersion, addonVersion, epgVersion, freshVersion) {
        hitsState.value = withContext(Dispatchers.Default) {
            try {
                SportWatch.prewarm(hub.live)
                SportWatch.ranked(g, SportWatch.resolve(g, hub.live))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AutoReport.issue(ctx, "sports", "source matching failed: " + e.javaClass.simpleName)
                emptyList()
            }
        }.also { SportWatch.lastHits[g.key] = it }
    }
    val hits = hitsLoading.orEmpty().distinctBy { it.ch.url }
    val automatic = hits.filter { it.autoEligible }
    val manual = hits.filterNot { it.autoEligible }
    LaunchedEffect(g.key, g.state, retry) {
        if (g.state == 2) {
            addonPending = false
            return@LaunchedEffect
        }
        var refresh = retry > 0
        do {
            addonPending = true
            try {
                withTimeoutOrNull(5_000L) { SportAddons.find(ctx, g, refresh) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AutoReport.issue(ctx, "sports", "add-on lookup failed: " + e.javaClass.simpleName)
            } finally { addonPending = false }
            if (hitsState.value.orEmpty().any { it.autoEligible } || g.state != 1) break
            delay(12_000L)
            refresh = true
        } while (true)
    }
    val searching = hitsLoading == null || (hits.isEmpty() && addonPending)
    LaunchedEffect(g.key, searching, automatic.isEmpty()) {
        if (g.state == 1 && !searching && automatic.isEmpty() && SportAddons.report(g) != null) {
            FrameStats.incident(ctx, FrameStats.Incident.SPORTS_NO_MATCH)
        }
    }
    var pick by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    HubPageFrame("Live ansehen", g.groupName, { hub.nav.pop() }, first, rawTitle = false) {
        val clean = FofPrefs.cleanLook
        if (clean) WatchHeader(g)
        HubPanel(Modifier.fillMaxWidth(), plain = clean) {
            if (!clean) MatchHeader(g, 90)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(12))) {
                if (automatic.isNotEmpty() && g.state != 2) HeroButton("Live ansehen", AIcon.Play, true, Modifier, 46) { hub.watch(g) }
                // Finished game: play it from the provider's archive (catch-up) on the matched channel, when the provider offers it
                val replay = remember(g.key, g.state, hits) {
                    if (g.state != 2) null else {
                        val now = System.currentTimeMillis() / 1000
                        val e = EpgEntry(if (g.solo) g.title else g.away.short + " at " + g.home.short, "", g.start - 300, minOf(g.start + 4 * 3600, now - 60))
                        automatic.firstNotNullOfOrNull { h -> Catchup.urlFor(h.ch, e)?.let { u -> h.ch.copy(url = u, title = "Replay: " + e.title) } }
                    }
                }
                if (replay != null) HeroButton("Watch replay", AIcon.Catchup, true, Modifier, 46) { hub.play(replay, listOf(replay)) }
                // Joined late: start the running game from the beginning (provider archive)
                val fromStart = remember(g.key, g.state, hits) {
                    if (g.state != 1) null else {
                        val now = System.currentTimeMillis() / 1000
                        val e = EpgEntry(if (g.solo) g.title else g.away.short + " at " + g.home.short, "", g.start - 300, now - 60)
                        automatic.firstNotNullOfOrNull { h -> Catchup.urlFor(h.ch, e)?.let { u -> h.ch.copy(url = u, title = "From the start: " + e.title) } }
                    }
                }
                if (fromStart != null) FilterPill("Watch from the start", false, Modifier.trackFocus(), aicon = AIcon.Rewind) { hub.play(fromStart, listOf(fromStart)) }
                // Upcoming: reminder switches the TV to the game when it starts
                if (g.state == 0) {
                    GameDay.init(ctx)
                    val on = GameDay.has(g)
                    FilterPill(if (on) "Auto-tune on" else "Auto-tune at start", on, Modifier.trackFocus(), aicon = AIcon.Bell) { GameDay.toggle(ctx, g) }
                }
                FilterPill(if (clean) "Choose a channel" else "Choose an IPTV channel", false, Modifier.focusRequester(first), aicon = AIcon.Edit) { pick = true }
                if (g.state != 2) FilterPill(if (clean) "Find more" else "Retry sources", false, Modifier.trackFocus(), aicon = AIcon.Refresh) { retry++ }
                if (SportFix.map.containsKey(SportFix.key(g))) FilterPill("Automatisch zuordnen", false, Modifier.trackFocus(), aicon = AIcon.Refresh) { SportFix.set(ctx, g, null) }
                FilterPill("Mehr Infos", false, Modifier.trackFocus(), aicon = AIcon.Info) { hub.nav.open(HubPage.Match(g)) }
            }
        }
        if (g.state == 1 && !g.solo) {
            var attempt by remember(g.key) { mutableIntStateOf(0) }
            var links by remember(g.key) { mutableStateOf(emptyList<String>()) }
            var label by remember(g.key) { mutableStateOf("Find live backups") }
            var selected by remember(g.key) { mutableStateOf<String?>(null) }
            var pending by remember(g.key) { mutableStateOf(false) }
            LaunchedEffect(g.key, attempt, retry) {
                pending = true
                try {
                    links = LiveBackup.find(g)
                    label = if (links.isEmpty()) "No live backup · Retry" else "Refresh backups"
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { label = "Backups unavailable · Retry"; links = emptyList() }
                finally { pending = false }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(dpx(10))) {
                FilterPill(if (pending) "Checking backups…" else label, false, Modifier.trackFocus(), aicon = AIcon.Refresh) {
                    if (!pending) attempt++
                }
            }
            var sportsBite by remember(g.key) { mutableStateOf(emptyList<String>()) }
            LaunchedEffect(g.key, attempt, retry) {
                sportsBite = try { LiveBackup.sportsBite(g) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
            }
            sportsBite.chunked(3).forEachIndexed { group, batch ->
                Row(horizontalArrangement = Arrangement.spacedBy(dpx(10))) {
                    batch.forEachIndexed { index, url ->
                        PillButton("SportsBite " + (group * 3 + index + 1), raw = true) { selected = url }
                    }
                }
            }
            links.chunked(3).forEachIndexed { group, batch ->
                Row(horizontalArrangement = Arrangement.spacedBy(dpx(10))) {
                    batch.forEachIndexed { index, url ->
                        PillButton("StreamFree " + (group * 3 + index + 1), raw = true) { selected = url }
                    }
                }
            }
            selected?.let { url -> WebPlayerScreen(url) { selected = null } }
        }
        val reports = SportAddons.report(g)
        if (clean) {
            if (!searching && addonPending) Text("Looking for more matchup feeds…", color = Muted, fontSize = spx(15), raw = true)
        } else Text(
            "IPTV: " + when {
                hub.live.isEmpty() -> "no channels loaded"
                hitsLoading == null -> "checking guide and channel names"
                automatic.any { it.show != "Addon" } -> "matched"
                else -> "no confirmed feed"
            } + (reports?.let { "\n" + it } ?: ""),
            color = Muted, fontSize = spx(14), raw = true, modifier = Modifier.padding(vertical = dpx(8))
        )
        if (searching) HubLoading("Still checking sources…")
        else if (hits.isEmpty()) HubEmpty(
            AIcon.Live, "Choose a source",
            "No confirmed IPTV channel yet. Check the live backups above or select Find more."
        ) else LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = dpx(30)), verticalArrangement = Arrangement.spacedBy(dpx(4))) {
            val sources = automatic + manual
            if (automatic.isNotEmpty()) item(key = "matched-heading") {
                Text("Matched feeds · ${automatic.size}", color = Color.White, fontSize = spx(20), fontWeight = FontWeight.Bold, raw = true)
            }
            itemsIndexed(sources, key = { _, h -> h.ch.id }) { i, h ->
                if (i == automatic.size) Text("Unconfirmed channels · ${manual.size}", color = Muted, fontSize = spx(18), fontWeight = FontWeight.SemiBold, raw = true, modifier = Modifier.padding(top = dpx(12), bottom = dpx(6)))
                if (clean) SourceRow(h, best = i == 0 && h.autoEligible) { hub.watchOn(g, h.ch, automatic.map { it.ch }) }
                else FRow({ hub.watchOn(g, h.ch, automatic.map { it.ch }) }) {
                    TeamLogo(h.ch.logo, h.ch.title.take(2), dpx(44))
                    Column(Modifier.weight(1f)) {
                        Text(raw = true, text = h.ch.title, color = Tok.TextHi, fontSize = spx(18), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val why = when (h.why) {
                            0 -> Lang.tr("Von dir zugeordnet")
                            1 -> Lang.tr("Laut TV-Guide") + ": " + h.show
                            3 -> "On " + h.show
                            4 -> "Team channel: " + h.show
                            5 -> "Your usual channel"
                            6 -> h.show + " · matchup unconfirmed"
                            else -> Lang.tr("Sendername passt")
                        }
                        Text(raw = true, text = why, color = Muted, fontSize = spx(14), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val dead = DeadLinks.isDead(h.ch.url)
                    val verified = !dead && SportSession.isVerified(ctx, h.ch.id)
                    Box(Modifier.size(dpx(10)).clip(RoundedCornerShape(50)).background(if (dead) DS.Gold else Accent2))
                    if (verified) Text(raw = true, text = "Played before", color = Accent2, fontSize = spx(15), fontWeight = FontWeight.Bold)
                    else Text(if (dead) "Gestört" else "Verfügbar", color = if (dead) DS.Gold else Accent2, fontSize = spx(15), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    if (pick) ChannelPicker(g, hub.live, { pick = false }) { id ->
        SportFix.set(ctx, g, id)
        hub.live.firstOrNull { it.id == id }?.let { SportLearn.learn(ctx, g, it) }
        pick = false
    }
}

/** Choose a channel by hand (sports channels first, all channels if the playlist has none). */
@Composable
internal fun ChannelPicker(g: SportData.Game, live: List<Item>, onClose: () -> Unit, onPick: (String) -> Unit) {
    val pool = remember(live) { live.filter { SportLogic.isSportChannel(it) }.ifEmpty { live } }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.clip(RoundedCornerShape(DS.RadiusM)).background(Bg).border(1.dp, Tok.Line, RoundedCornerShape(DS.RadiusM)).padding(dpx(16)),
            verticalArrangement = Arrangement.spacedBy(dpx(8))
        ) {
            Text("Sender zuordnen", color = Tok.TextHi, fontSize = spx(20), fontWeight = FontWeight.Bold)
            Text(raw = true, text = if (g.solo) g.title else g.home.name + " – " + g.away.name, color = Muted, fontSize = spx(14), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (pool.isEmpty()) Text("Keine Sender in der Playlist.", color = Muted, fontSize = spx(15), modifier = Modifier.focusRequester(first))
            LazyColumn(Modifier.height(dpx(420)).width(dpx(520)), verticalArrangement = Arrangement.spacedBy(dpx(4))) {
                itemsIndexed(pool, key = { i, c -> c.id + "#" + i }) { i, c ->
                    FRow({ onPick(c.id) }, req = if (i == 0) first else null) {
                        TeamLogo(c.logo, c.title.take(2), dpx(30))
                        Text(raw = true, text = c.title, color = Color.White, fontSize = spx(16), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
