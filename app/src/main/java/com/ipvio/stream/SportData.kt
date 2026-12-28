package com.ipvio.stream

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Results for the sports area. Source: the public but unofficial ESPN addresses (site.api.espn.com).
 * No key needed. The addresses can change without notice: on an error the sports area keeps the last
 * data or shows an error state. Fetched only while the sports area is open (and by the score alerts).
 */
object SportData {
    data class Team(val name: String, val short: String, val abbr: String, val logo: String?, val score: String?, val winner: Boolean,
        val record: String? = null, val color: String? = null, val id: String = "")

    /** One entrant of a field event (F1 session, golf tournament): position, name, flag, main value, extra info. */
    class Entrant(val pos: String, val name: String, val flag: String?, val value: String, val extra: String, val id: String = "")

    /** [state]: 0 = not started yet, 1 = running, 2 = finished. [detail] e.g. "2nd half 67'" or "Q3 4:12". */
    data class Game(
        val id: String, val league: String, val catName: String, val start: Long, val state: Int, val detail: String,
        val home: Team, val away: Team,
        /** ESPN status name (e.g. STATUS_POSTPONED), game clock, period, score per period, venue, note (e.g. "World Series - Game 5"), TV (US). */
        val statusName: String = "", val clock: String = "", val period: Int = 0,
        val homeLines: List<String> = emptyList(), val awayLines: List<String> = emptyList(),
        val venue: String = "", val note: String = "", val tv: String = "",
        /** Competition shown as group header (tournament, fight card, cricket series); empty = league name. */
        val group: String = "",
        /** Field event without home/away (F1 session, golf): [title] and [field] instead of two teams. */
        val solo: Boolean = false, val title: String = "", val field: List<Entrant> = emptyList(),
        /** End of a multi-day event (golf, cricket test), 0 = unknown. */
        val end: Long = 0L,
        /** All networks carrying the game (national and local), used to find the channel in the playlist. */
        val nets: List<String> = emptyList()
    ) {
        val groupName: String get() = group.ifBlank { league }
        val key: String get() = "$league|$id"
    }

    const val KIND_TEAM = 0
    const val KIND_TENNIS = 1
    const val KIND_RACE = 2
    const val KIND_FIGHT = 3
    const val KIND_GOLF = 4
    const val KIND_CRICKET = 5
    const val KIND_BOXING = 6
    @Volatile var boxingFeedUrl = ""

    /** [sport] = key of [SPORTS]; [kind] decides how the scoreboard is read. */
    class League(val name: String, val path: String, val catName: String, val sport: String = "soccer", val kind: Int = KIND_TEAM)

    /** The ten sports of the hub in display order (key, German label). */
    class Sport(val key: String, val label: String)

    val SPORTS = listOf(
        Sport("basketball", "Basketball"), Sport("soccer", "Soccer"), Sport("nfl", "NFL"), Sport("boxing", "Boxing")
    )

    /**
     * Fof TV follows three sports only: soccer (all top leagues and cups), basketball (NBA, WNBA, college) and football
     * (NFL, college). Fewer leagues = fewer requests, so the sports area loads fast. The other definitions stay for later.
     */
    private val FOLLOW = setOf("soccer", "basketball", "nfl", "boxing")
    val LEAGUES get() = ALL_LEAGUES_F

    private val ALL_LEAGUES = listOf(
        // Fof TV (US): soccer first, the biggest competitions on top; national teams during international breaks
        League("Premier League", "soccer/eng.1", "Fußball"),
        League("Champions League", "soccer/uefa.champions", "Fußball"),
        League("MLS", "soccer/usa.1", "Fußball"),
        League("LaLiga", "soccer/esp.1", "Fußball"),
        League("Serie A", "soccer/ita.1", "Fußball"),
        League("Bundesliga", "soccer/ger.1", "Fußball"),
        League("Ligue 1", "soccer/fra.1", "Fußball"),
        League("Europa League", "soccer/uefa.europa", "Fußball"),
        League("Liga MX", "soccer/mex.1", "Fußball"),
        League("Nations League", "soccer/uefa.nations", "Fußball"),
        League("Concacaf Nations League", "soccer/concacaf.nations.league", "Fußball"),
        League("International Friendlies", "soccer/fifa.friendly", "Fußball"),
        League("2. Bundesliga", "soccer/ger.2", "Fußball"),
        League("Conference League", "soccer/uefa.europa.conf", "Fußball"),
        League("Club World Cup", "soccer/fifa.cwc", "Fußball"),
        League("Concacaf Champions Cup", "soccer/concacaf.champions", "Fußball"),
        League("Copa Libertadores", "soccer/conmebol.libertadores", "Fußball"),
        League("Championship", "soccer/eng.2", "Fußball"),
        League("FA Cup", "soccer/eng.fa", "Fußball"),
        League("Carabao Cup", "soccer/eng.league_cup", "Fußball"),
        League("Copa del Rey", "soccer/esp.copa_del_rey", "Fußball"),
        League("Coppa Italia", "soccer/ita.coppa_italia", "Fußball"),
        League("DFB-Pokal", "soccer/ger.dfb_pokal", "Fußball"),
        League("Coupe de France", "soccer/fra.coupe_de_france", "Fußball"),
        League("Eredivisie", "soccer/ned.1", "Fußball"),
        League("Liga Portugal", "soccer/por.1", "Fußball"),
        League("Scottish Premiership", "soccer/sco.1", "Fußball"),
        League("Süper Lig", "soccer/tur.1", "Fußball"),
        League("Belgian Pro League", "soccer/bel.1", "Fußball"),
        League("Saudi Pro League", "soccer/ksa.1", "Fußball"),
        League("Brasileirão", "soccer/bra.1", "Fußball"),
        League("Liga Profesional Argentina", "soccer/arg.1", "Fußball"),
        League("NWSL", "soccer/usa.nwsl", "Fußball"),
        League("Women's Super League", "soccer/eng.w.1", "Fußball"),
        League("U.S. Open Cup", "soccer/usa.open", "Fußball"),
        League("NBA", "basketball/nba", "Basketball", "basketball"),
        League("WNBA", "basketball/wnba", "Basketball", "basketball"),
        League("College Basketball", "basketball/mens-college-basketball", "Basketball", "basketball"),
        League("Women's College Basketball", "basketball/womens-college-basketball", "Basketball", "basketball"),
        League("NFL", "football/nfl", "American Football", "nfl"),
        League("College Football", "football/college-football", "American Football", "nfl"),
        League("NHL", "hockey/nhl", "Eishockey", "nhl"),
        League("MLB", "baseball/mlb", "Baseball", "mlb"),
        League("ATP", "tennis/atp", "Tennis", "tennis", KIND_TENNIS),
        League("WTA", "tennis/wta", "Tennis", "tennis", KIND_TENNIS),
        League("Formel 1", "racing/f1", "Motorsport", "f1", KIND_RACE),
        League("UFC", "mma/ufc", "Kampfsport", "ufc", KIND_FIGHT),
        League("Boxing", "boxing/feed", "Boxing", "boxing", KIND_BOXING),
        League("PGA Tour", "golf/pga", "Golf", "golf", KIND_GOLF),
        League("Cricket", "cricket", "Rugby & Cricket", "cricket", KIND_CRICKET)
    )

    /** Popular competitions for the overview (shown if active). */
    private val ALL_LEAGUES_F by lazy { ALL_LEAGUES.filter { it.sport in FOLLOW && (it.sport != "nfl" || it.path == "football/nfl") } }

    val POPULAR = listOf("Premier League", "Champions League", "NBA", "NFL", "LaLiga", "MLS", "WNBA", "College Football", "College Basketball", "Serie A", "Bundesliga", "Ligue 1")

    fun league(name: String): League? = LEAGUES.firstOrNull { it.name == name }
    fun leagueOf(g: Game): League? = league(g.league)
    fun sportOf(g: Game): String = leagueOf(g)?.sport ?: ""
    fun kindOf(g: Game): Int = leagueOf(g)?.kind ?: KIND_TEAM
    fun sportLabel(key: String): String = SPORTS.firstOrNull { it.key == key }?.label ?: key

    /** League logos as delivered by the scoreboard (path → URL). No URL is built by hand. */
    val leagueLogos = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Did the last fetch work? (For the hint in the sports area.) */
    @Volatile var lastOk = true

    private val cache = HashMap<String, Pair<Long, List<Game>>>()

    /** Folder for the last ESPN answers: after a restart or an update the sports pages show them at once, then refresh. */
    @Volatile private var diskDir: java.io.File? = null

    fun initDisk(c: Context) { diskDir = java.io.File(c.cacheDir, "espn").apply { mkdirs() } }

    private fun diskFile(key: String): java.io.File? = diskDir?.let { java.io.File(it, Integer.toHexString(key.hashCode()) + ".json") }

    /** Last saved answer of [l] for [ymd] (at most 12 hours old), parsed; it counts as stale, so the next fetch replaces it. */
    fun peekDisk(l: League, ymd: String): List<Game>? = runCatching {
        val dayParam = l.kind == KIND_TEAM
        val key = l.path + "|" + (if (dayParam) ymd else "now")
        val f = diskFile(key)?.takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < 12 * 3600_000L } ?: return null
        val g = parse(f.readText(), l)
        synchronized(cache) { if (!cache.containsKey(key)) cache[key] = 0L to g }
        if (dayParam) g else g.filter { onDay(it, ymd, General.zone()) }
    }.getOrNull()

    /** Loads today's games of every switched-on league in the background (app start), so Sports opens with data. */
    suspend fun warmUp(leagues: List<League>) = withContext(Dispatchers.IO) {
        val today = ymd(0, General.zone())
        kotlinx.coroutines.coroutineScope {
            leagues.forEach { l -> launch { runCatching { fetch(l, today, 60_000) } } }
        }
    }

    /** Drop loaded scoreboards (after switching spoiler-free mode, so scores disappear or come back right away). */
    fun clearCache() { synchronized(cache) { cache.clear() } }

    /** Day as yyyyMMdd in the chosen time zone; [dayOffset] -1 = yesterday, 0 = today, 1 = tomorrow. */
    fun ymd(dayOffset: Int, tz: TimeZone, nowMs: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance(tz)
        cal.timeInMillis = nowMs
        cal.add(Calendar.DAY_OF_YEAR, dayOffset)
        return String.format(Locale.US, "%04d%02d%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
    }

    /** Start and end (seconds) of the day [ymd] in [tz]. */
    fun dayRange(ymd: String, tz: TimeZone): Pair<Long, Long> {
        val f = SimpleDateFormat("yyyyMMdd", Locale.US)
        f.timeZone = tz
        val s = (f.parse(ymd)?.time ?: 0L) / 1000
        return s to s + 86_400
    }

    fun parseDate(s: String): Long {
        for (f in listOf("yyyy-MM-dd'T'HH:mm'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")) {
            try {
                val d = SimpleDateFormat(f, Locale.US)
                d.timeZone = TimeZone.getTimeZone("UTC")
                return (d.parse(s)?.time ?: continue) / 1000
            } catch (_: Exception) { }
        }
        return 0L
    }

    private fun stateOf(type: JSONObject?): Int = when (type?.optString("state")) { "in" -> 1; "post" -> 2; else -> 0 }

    private fun objs(a: JSONArray?): List<JSONObject> {
        if (a == null) return emptyList()
        val r = ArrayList<JSONObject>()
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { r.add(it) }
        return r
    }

    private fun team(c: JSONObject): Team {
        val t = c.optJSONObject("team")
        val name = t?.optString("displayName").orEmpty()
        val short = t?.optString("shortDisplayName").orEmpty().ifBlank { name }
        // Spoiler-free mode (Settings > Sports): no score, no winner
        val score = if (SportPrefs.hideScores) null else c.optString("score", "").takeIf { it.isNotBlank() }
        val rec = c.optJSONArray("records")?.optJSONObject(0)?.optString("summary")?.takeIf { it.isNotBlank() }
        val logo = t?.optString("logo")?.takeIf { it.isNotBlank() }
            ?: t?.optJSONArray("logos")?.optJSONObject(0)?.optString("href")?.takeIf { it.isNotBlank() }
        return Team(name, short, t?.optString("abbreviation").orEmpty(), logo, score, !SportPrefs.hideScores && c.optBoolean("winner", false),
            rec, t?.optString("color")?.takeIf { it.isNotBlank() }, t?.optString("id").orEmpty())
    }

    /** A person as competitor (tennis player, fighter): name, short name and flag. */
    private fun athlete(c: JSONObject, score: String?): Team {
        val a = c.optJSONObject("athlete") ?: c.optJSONObject("roster")
        val name = a?.optString("displayName").orEmpty().ifBlank { a?.optString("fullName").orEmpty() }
        val short = a?.optString("shortName").orEmpty().ifBlank { name }
        val flag = a?.optJSONObject("flag")?.optString("href")?.takeIf { it.isNotBlank() }
        val rec = c.optJSONArray("records")?.optJSONObject(0)?.optString("summary")?.takeIf { it.isNotBlank() }
        return Team(name, short, "", flag, score, c.optBoolean("winner", false), rec, null, c.optString("id"))
    }

    private fun lines(c: JSONObject): List<String> {
        val a = c.optJSONArray("linescores") ?: return emptyList()
        return (0 until a.length()).map { a.optJSONObject(it)?.optString("displayValue").orEmpty() }
    }

    private fun rememberLogo(o: JSONObject, l: League) {
        val logo = o.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("logos")?.optJSONObject(0)?.optString("href")
        if (!logo.isNullOrBlank()) leagueLogos[l.path] = logo
    }

    /** Reads the response of a scoreboard. Unknown or incomplete entries are skipped. */
    fun parse(json: String, l: League): List<Game> {
        val o = JSONObject(json)
        rememberLogo(o, l)
        return when (l.kind) {
            KIND_TENNIS -> parseTennis(o, l)
            KIND_RACE -> parseRace(o, l)
            KIND_FIGHT -> parseFight(o, l)
            KIND_BOXING -> parseBoxing(o)
            KIND_GOLF -> parseGolf(o, l)
            KIND_CRICKET -> parseCricket(o, l)
            else -> parseTeams(o, l)
        }
    }

    /** Every network name of a competition: "broadcasts" (names per market) and "geoBroadcasts" (media short names). */
    private fun networks(comp: JSONObject): List<String> {
        val out = LinkedHashSet<String>()
        comp.optJSONArray("broadcasts")?.let { b ->
            for (i in 0 until b.length()) b.optJSONObject(i)?.optJSONArray("names")?.let { n -> for (j in 0 until n.length()) n.optString(j).takeIf { it.isNotBlank() }?.let(out::add) }
        }
        comp.optJSONArray("geoBroadcasts")?.let { b ->
            for (i in 0 until b.length()) b.optJSONObject(i)?.optJSONObject("media")?.optString("shortName")?.takeIf { it.isNotBlank() }?.let(out::add)
        }
        return out.toList()
    }

    private fun parseTeams(o: JSONObject, l: League): List<Game> {
        val out = ArrayList<Game>()
        val events = o.optJSONArray("events") ?: return out
        for (i in 0 until events.length()) {
            try {
                val e = events.optJSONObject(i) ?: continue
                val comp = e.optJSONArray("competitions")?.optJSONObject(0) ?: continue
                val cs = objs(comp.optJSONArray("competitors"))
                val homeC = cs.firstOrNull { it.optString("homeAway") == "home" } ?: continue
                val awayC = cs.firstOrNull { it.optString("homeAway") == "away" } ?: continue
                val type = e.optJSONObject("status")?.optJSONObject("type")
                val st = e.optJSONObject("status")
                val tv = comp.optJSONArray("broadcasts")?.optJSONObject(0)?.optJSONArray("names")?.optString(0).orEmpty()
                out.add(Game(
                    e.optString("id", "$i"), l.name, l.catName, parseDate(e.optString("date")), stateOf(type), type?.optString("shortDetail").orEmpty(),
                    team(homeC), team(awayC),
                    statusName = type?.optString("name").orEmpty(), clock = st?.optString("displayClock").orEmpty(), period = st?.optInt("period", 0) ?: 0,
                    homeLines = lines(homeC), awayLines = lines(awayC),
                    venue = comp.optJSONObject("venue")?.optString("fullName").orEmpty(),
                    note = comp.optJSONArray("notes")?.optJSONObject(0)?.optString("headline").orEmpty(), tv = tv,
                    nets = networks(comp)
                ))
            } catch (_: Exception) { }
        }
        return out
    }

    /** Tennis: events = tournaments, groupings = draws (singles, doubles), competitions = matches. Score = sets won, lines = games per set. */
    private fun parseTennis(o: JSONObject, l: League): List<Game> {
        val out = ArrayList<Game>()
        for (e in objs(o.optJSONArray("events"))) {
            val groups = objs(e.optJSONArray("groupings"))
            for (gr in groups) {
                val draw = gr.optJSONObject("grouping")?.optString("displayName").orEmpty()
                for (c in objs(gr.optJSONArray("competitions"))) {
                    try {
                        val cs = objs(c.optJSONArray("competitors")).sortedBy { it.optInt("order", 9) }
                        if (cs.size < 2) continue
                        val type = c.optJSONObject("status")?.optJSONObject("type")
                        val state = stateOf(type)
                        fun sets(x: JSONObject): Int = objs(x.optJSONArray("linescores")).count { it.optBoolean("winner") }
                        fun games(x: JSONObject): List<String> = objs(x.optJSONArray("linescores")).map { s ->
                            val v = s.opt("value")
                            val n = (v as? Number)?.toInt()?.toString() ?: s.optString("displayValue")
                            val tb = s.optInt("tiebreak", -1)
                            if (tb >= 0) "$n($tb)" else n
                        }
                        val a = athlete(cs[0], if (state == 0) null else sets(cs[0]).toString())
                        val b = athlete(cs[1], if (state == 0) null else sets(cs[1]).toString())
                        if (a.name.isBlank() || b.name.isBlank()) continue
                        out.add(Game(
                            c.optString("id"), l.name, l.catName, parseDate(c.optString("date")), state, type?.optString("shortDetail").orEmpty(), a, b,
                            statusName = type?.optString("name").orEmpty(), period = c.optJSONObject("status")?.optInt("period", 0) ?: 0,
                            homeLines = games(cs[0]), awayLines = games(cs[1]),
                            venue = listOf(c.optJSONObject("venue")?.optString("fullName").orEmpty(), c.optJSONObject("venue")?.optString("court").orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
                            note = c.optJSONObject("round")?.optString("displayName").orEmpty(),
                            group = e.optString("name") + (if (draw.isNotBlank()) " · $draw" else "")
                        ))
                    } catch (_: Exception) { }
                }
            }
        }
        return out
    }

    private val SESSION = mapOf("FP1" to "1. Training", "FP2" to "2. Training", "FP3" to "3. Training", "Qual" to "Qualifying", "Race" to "Rennen", "SS" to "Sprint-Qualifying", "Sprint" to "Sprint")

    /** F1: one event per race weekend, competitions = sessions. Every session becomes its own entry with the classification as field. */
    private fun parseRace(o: JSONObject, l: League): List<Game> {
        val out = ArrayList<Game>()
        for (e in objs(o.optJSONArray("events"))) {
            val circuit = e.optJSONObject("circuit")?.optString("fullName").orEmpty()
            for (c in objs(e.optJSONArray("competitions"))) {
                try {
                    val type = c.optJSONObject("status")?.optJSONObject("type")
                    val ab = c.optJSONObject("type")?.optString("abbreviation").orEmpty()
                    val field = objs(c.optJSONArray("competitors")).sortedBy { it.optInt("order", 999) }.map { x ->
                        val a = x.optJSONObject("athlete")
                        Entrant(x.optInt("order", 0).takeIf { it > 0 }?.toString().orEmpty(), a?.optString("displayName").orEmpty().ifBlank { a?.optString("fullName").orEmpty() },
                            a?.optJSONObject("flag")?.optString("href")?.takeIf { it.isNotBlank() }, "", "", x.optString("id"))
                    }.filter { it.name.isNotBlank() }
                    val empty = Team("", "", "", null, null, false)
                    out.add(Game(
                        c.optString("id").ifBlank { e.optString("id") + ab }, l.name, l.catName, parseDate(c.optString("date")), stateOf(type),
                        type?.optString("shortDetail").orEmpty(), empty, empty,
                        statusName = type?.optString("name").orEmpty(), venue = circuit, note = SESSION[ab] ?: ab,
                        tv = c.optJSONArray("broadcasts")?.optJSONObject(0)?.optJSONArray("names")?.optString(0).orEmpty(),
                        group = e.optString("name"), solo = true, title = e.optString("name"), field = field
                    ))
                } catch (_: Exception) { }
            }
        }
        return out
    }

    /** UFC: one event per fight card, competitions = fights (two athletes, no score). */
    private fun parseFight(o: JSONObject, l: League): List<Game> {
        val out = ArrayList<Game>()
        for (e in objs(o.optJSONArray("events"))) {
            for (c in objs(e.optJSONArray("competitions"))) {
                try {
                    val cs = objs(c.optJSONArray("competitors")).sortedBy { it.optInt("order", 9) }
                    if (cs.size < 2) continue
                    val st = c.optJSONObject("status")
                    val type = st?.optJSONObject("type")
                    val state = stateOf(type)
                    val per = st?.optInt("period", 0) ?: 0
                    val clock = st?.optString("displayClock").orEmpty()
                    val detail = if (state == 2 && per > 0) "R$per $clock".trim() else type?.optString("shortDetail").orEmpty()
                    val a = athlete(cs[0], null)
                    val b = athlete(cs[1], null)
                    if (a.name.isBlank() || b.name.isBlank()) continue
                    out.add(Game(
                        c.optString("id"), l.name, l.catName, parseDate(c.optString("date").ifBlank { e.optString("date") }), state, detail, a, b,
                        statusName = type?.optString("name").orEmpty(), clock = clock, period = per,
                        venue = c.optJSONObject("venue")?.optString("fullName").orEmpty(),
                        note = c.optJSONObject("type")?.optString("abbreviation").orEmpty(),
                        tv = c.optString("broadcast"), group = e.optString("name")
                    ))
                } catch (_: Exception) { }
            }
        }
        return out
    }

    /** Golf: one tournament per event, the field is the leaderboard (order, total to par, current round). */
    private fun parseGolf(o: JSONObject, l: League): List<Game> {
        val out = ArrayList<Game>()
        for (e in objs(o.optJSONArray("events"))) {
            try {
                val c = e.optJSONArray("competitions")?.optJSONObject(0) ?: continue
                val st = c.optJSONObject("status") ?: e.optJSONObject("status")
                val type = st?.optJSONObject("type")
                val field = objs(c.optJSONArray("competitors")).sortedBy { it.optInt("order", 999) }.take(150).map { x ->
                    val a = x.optJSONObject("athlete")
                    val rounds = objs(x.optJSONArray("linescores")).filter { it.optString("displayValue").isNotBlank() }
                    val last = rounds.lastOrNull()
                    val extra = if (last != null) "R" + last.optInt("period", rounds.size) + " " + last.optString("displayValue") else ""
                    Entrant(x.optInt("order", 0).takeIf { it > 0 }?.toString().orEmpty(), a?.optString("displayName").orEmpty().ifBlank { a?.optString("fullName").orEmpty() },
                        a?.optJSONObject("flag")?.optString("href")?.takeIf { it.isNotBlank() }, x.optString("score"), extra, x.optString("id"))
                }.filter { it.name.isNotBlank() }
                val empty = Team("", "", "", null, null, false)
                out.add(Game(
                    e.optString("id"), l.name, l.catName, parseDate(e.optString("date")), stateOf(type), type?.optString("detail").orEmpty(), empty, empty,
                    statusName = type?.optString("name").orEmpty(), period = st?.optInt("period", 0) ?: 0,
                    venue = c.optJSONObject("venue")?.optString("fullName").orEmpty(),
                    group = e.optString("name"), solo = true, title = e.optString("name"), field = field,
                    end = parseDate(e.optString("endDate"))
                ))
            } catch (_: Exception) { }
        }
        return out
    }

    /** Cricket (ESPN header scoreboard: all current series). Score is text like "261 & 90/2 (17.5 ov)". */
    private fun parseCricket(o: JSONObject, l: League): List<Game> {
        val out = ArrayList<Game>()
        for (sp in objs(o.optJSONArray("sports"))) for (lg in objs(sp.optJSONArray("leagues"))) {
            val series = lg.optString("name")
            for (e in objs(lg.optJSONArray("events"))) {
                try {
                    val cs = objs(e.optJSONArray("competitors"))
                    if (cs.size < 2) continue
                    val hc = cs.firstOrNull { it.optString("homeAway") == "home" } ?: cs[0]
                    val ac = cs.firstOrNull { it.optString("homeAway") == "away" && it !== hc } ?: cs.first { it !== hc }
                    fun t(c: JSONObject): Team {
                        val name = c.optString("displayName")
                        return Team(name, name, c.optString("abbreviation"), c.optString("logo").takeIf { it.isNotBlank() },
                            c.optString("score").takeIf { it.isNotBlank() }, c.optBoolean("winner", false), null, null, c.optString("id"))
                    }
                    val fs = e.optJSONObject("fullStatus")
                    val state = when (e.optString("status")) { "in" -> 1; "post" -> 2; else -> 0 }
                    val sum = fs?.optString("summary").orEmpty().ifBlank { e.optString("summary") }
                    out.add(Game(
                        e.optString("id"), l.name, l.catName, parseDate(e.optString("date")), state,
                        if (state == 0) "" else sum, t(hc), t(ac),
                        statusName = fs?.optJSONObject("type")?.optString("name").orEmpty(), period = e.optInt("period", 0),
                        venue = e.optString("location"), note = e.optString("description"), group = series,
                        end = parseDate(e.optString("endDate"))
                    ))
                } catch (_: Exception) { }
            }
        }
        return out
    }

    /** Normalized account-configured fight feed. Dates are UTC and LIVE requires an explicit status. */
    private fun parseBoxing(o: JSONObject): List<Game> =
        objs(o.optJSONArray("events")).mapNotNull { e ->
            val id = e.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
            val a = e.optJSONObject("a") ?: return@mapNotNull null
            val b = e.optJSONObject("b") ?: return@mapNotNull null
            fun fighter(x: JSONObject): Team {
                val name = x.optString("name").trim()
                val photo = x.optString("photo").takeIf { it.startsWith("https://") }
                return Team(name, name, "", photo, null, false, id = x.optString("id"))
            }
            val h = fighter(b); val v = fighter(a)
            if (h.name.isBlank() || v.name.isBlank() || h.name == v.name) return@mapNotNull null
            val start = runCatching { java.time.Instant.parse(e.optString("start")).epochSecond }.getOrDefault(0L)
            if (start <= 0L) return@mapNotNull null
            val state = when (e.optString("status").lowercase(Locale.US)) {
                "live" -> 1; "final" -> 2; "scheduled" -> 0; else -> return@mapNotNull null
            }
            val detail = if (state == 1) "Live" else if (state == 2) "Final" else "Scheduled"
            Game("boxing:$id", "Boxing", "Boxing", start, state, detail, h, v,
                venue = e.optString("venue"), group = e.optString("card").ifBlank { "Boxing" },
                title = v.name + " vs " + h.name, note = e.optString("note"))
        }.distinctBy { it.id }

    /** Fallback from the account's own TV guide, not from guessed PPV channels. */
    private val boxingTag = Regex("""\b(boxing|boxen|pugilism)\b""", RegexOption.IGNORE_CASE)
    private val notBoxing = Regex("""\b(ufc|mma|wwe|wrestling|kickboxing|replay|highlights|recap|classic|encore|tba|tbd)\b""", RegexOption.IGNORE_CASE)
    private val versus = Regex("""\s+(?:vs\.?|v\.)\s+""", RegexOption.IGNORE_CASE)
    fun boxingGuide(slots: List<SportLogic.Slot>, now: Long): List<Game> = slots.mapNotNull { s ->
        val p = s.prog
        val label = p.title.trim()
        val scope = label + " " + s.ch.group + " " + s.ch.title
        if (p.end <= now || !boxingTag.containsMatchIn(scope) || notBoxing.containsMatchIn(scope)) return@mapNotNull null
        val cleaned = label.replace(Regex("""^.*?\bboxing\s*[:|-]\s*""", RegexOption.IGNORE_CASE), "")
        val pair = cleaned.split(versus, limit = 2)
        if (pair.size != 2) return@mapNotNull null
        val names = pair.map { it.trim() }
        if (names.any { it.length !in 3..70 || !it.any(Char::isLetter) } || names[0] == names[1]) return@mapNotNull null
        fun fighter(n: String) = Team(n, n, "", null, null, false)
        val key = names.map { norm(it) }.sorted().joinToString("|") + "|" + p.start / 3600
        val live = p.start <= now
        Game("guide:$key", "Boxing", "Boxing", p.start, if (live) 1 else 0,
            if (live) "On now · TV guide" else "Scheduled · TV guide", fighter(names[1]), fighter(names[0]),
            group = "Boxing · TV guide", title = names.joinToString(" vs "), note = "Broadcast time from TV guide", end = p.end)
    }.distinctBy { it.id }

    suspend fun boxingCurrent(l: League, maxAgeMs: Long = 120_000): List<Game> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis() / 1000
        val url = boxingFeedUrl
        val listed = if (url.startsWith("https://")) load(l, "boxing|$url", null, maxOf(maxAgeMs, 120_000L)) else emptyList()
        val guide = boxingGuide(SportWatch.slots, now)
        val keys = listed.map { g -> listOf(norm(g.away.name), norm(g.home.name)).sorted().joinToString("|") }.toSet()
        (listed + guide.filter { g -> listOf(norm(g.away.name), norm(g.home.name)).sorted().joinToString("|") !in keys })
            .filter { it.start >= now - 86400 && it.start <= now + 30 * 86400 }.sortedBy { it.start }
    }

    private fun urlFor(l: League, ymd: String?): String = when (l.kind) {
        KIND_BOXING -> boxingFeedUrl
        KIND_CRICKET -> "https://site.web.api.espn.com/apis/v2/scoreboard/header?sport=cricket"
        // The changing last parameter (10-second step) gets a fresh answer past ESPN's edge cache, so live scores never lag
        KIND_TEAM -> "https://site.api.espn.com/apis/site/v2/sports/${l.path}/scoreboard?dates=$ymd&_=" + System.currentTimeMillis() / 2_000
        // Tennis, F1, UFC, golf: the scoreboard shows the current events; days are filtered afterwards
        else -> "https://site.api.espn.com/apis/site/v2/sports/${l.path}/scoreboard"
    }

    /** Is the game on day [ymd]? Multi-day events (golf, cricket tests) count on every day they cover. */
    fun onDay(g: Game, ymd: String, tz: TimeZone): Boolean {
        val (s, e) = dayRange(ymd, tz)
        val end = if (g.end > g.start) g.end else g.start
        return g.start < e && end >= s
    }

    /**
     * Fetches the games of [l] on day [ymd] (at most every [maxAgeMs] per league and day). On an error the last state is kept.
     * Event sports (tennis, F1, UFC, golf, cricket) have no day parameter: their current events are filtered by day.
     */
    suspend fun fetch(l: League, ymd: String, maxAgeMs: Long = 40_000): List<Game> = withContext(Dispatchers.IO) {
        if (l.kind == KIND_BOXING) return@withContext boxingCurrent(l, maxAgeMs).filter { onDay(it, ymd, General.zone()) }
        val dayParam = l.kind == KIND_TEAM
        val key = l.path + "|" + (if (dayParam) ymd else "now")
        val all = load(l, key, if (dayParam) ymd else null, maxAgeMs)
        if (dayParam) all else all.filter { onDay(it, ymd, General.zone()) }
    }

    /** Last loaded games of [l] for [ymd] regardless of their age (null = never loaded): shown at once while fresh data loads. */
    fun peek(l: League, ymd: String): List<Game>? {
        val dayParam = l.kind == KIND_TEAM
        val key = l.path + "|" + (if (dayParam) ymd else "now")
        val all = synchronized(cache) { cache[key] }?.second ?: return null
        return if (dayParam) all else all.filter { onDay(it, ymd, General.zone()) }
    }

    /** Current events of an event sport without day filter (fight card, tournament, race weekend). */
    suspend fun fetchCurrent(l: League, maxAgeMs: Long = 40_000): List<Game> = withContext(Dispatchers.IO) {
        if (l.kind == KIND_BOXING) boxingCurrent(l, maxAgeMs) else if (l.kind == KIND_TEAM) emptyList() else load(l, l.path + "|now", null, maxAgeMs)
    }

    private val diskAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun load(l: League, key: String, ymd: String?, maxAgeMs: Long): List<Game> {
        val now = System.currentTimeMillis()
        val hit = synchronized(cache) { cache[key] }
        if (hit != null && now - hit.first < maxAgeMs) return hit.second
        return try {
            val req = Request.Builder().url(urlFor(l, ymd)).header("User-Agent", "IPVIO-Stream").build()
            Net.withTimeouts(8, 12).newCall(req).execute().use { r ->
                if (!r.isSuccessful) { lastOk = false; return hit?.second ?: emptyList() }
                val body = r.body?.string().orEmpty()
                val g = parse(body, l)
                // The saved copy is only for a fast first paint after a restart: once a minute is plenty (live polling is every 3 s)
                if (now - (diskAt[key] ?: 0L) > 60_000L) { diskAt[key] = now; runCatching { diskFile(key)?.writeText(body) } }
                synchronized(cache) {
                    if (cache.size > 300) cache.clear()
                    cache[key] = now to g
                }
                lastOk = true
                g
            }
        } catch (_: Exception) {
            lastOk = false
            hit?.second ?: emptyList()
        }
    }

    /** Was there ever an answer for this league and day? (Distinguishes "no games" from "not reachable".) */
    fun hasData(l: League, ymd: String): Boolean = if (l.kind == KIND_BOXING) true else synchronized(cache) { cache.containsKey(l.path + "|" + (if (l.kind == KIND_TEAM) ymd else "now")) }

    // ───────── Matching to your channels ─────────

    private val GENERIC = setOf("fc", "sc", "real", "club", "city", "united", "borussia", "athletic", "atletico", "sporting", "inter", "new", "los", "san", "the")

    private val RX_MARKS = Regex("\\p{M}+")
    private val RX_NONALNUM = Regex("[^a-z0-9 ]")
    private val RX_SPACES = Regex("\\s+")

    // Letters NFD does not split ("Bodø/Glimt" → "bodo glimt", "Æ" → "ae") are folded first
    private fun fold(s: String): String = TextFold.fold(s)

    /** The form [norm] had before letters like ø were folded: only to find favorites and picks saved back then. */
    fun normLegacy(s: String): String =
        Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(RX_MARKS, "")
            .replace(RX_NONALNUM, " ").replace(RX_SPACES, " ").trim()

    fun norm(s: String): String =
        Normalizer.normalize(fold(s), Normalizer.Form.NFD).replace(RX_MARKS, "")
            .replace(RX_NONALNUM, " ").replace(RX_SPACES, " ").trim()

    // Channel titles are normalized again and again (every card, every recomposition): remember the result
    private val normCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun normCached(s: String): String {
        normCache[s]?.let { return it }
        if (normCache.size > 30_000) normCache.clear()
        return norm(s).also { normCache[s] = it }
    }

    private val keysCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    fun keysCached(t: Team): List<String> {
        val k = t.id + "|" + t.name + "|" + t.short
        return keysCache.getOrPut(k) { if (keysCache.size > 5_000) keysCache.clear(); keys(t) }
    }

    /** Search terms for a team: short name, full name, last and first word (if not too general). */
    fun keys(t: Team): List<String> {
        val out = ArrayList<String>()
        val short = norm(t.short)
        val full = norm(t.name)
        out.add(short); out.add(full)
        val last = full.split(" ").lastOrNull().orEmpty()
        if (last.length >= 5 && last !in GENERIC) out.add(last)
        val first = full.split(" ").firstOrNull().orEmpty()
        if (first.length >= 5 && first !in GENERIC) out.add(first)
        return out.filter { it.length >= 3 }.distinct()
    }

    fun has(text: String, key: String) = (" $text ").contains(" $key ")

    // Results of [matches] per game and text: the guide is matched again every minute with the same titles
    private val matchMemo = object : LinkedHashMap<String, Boolean>(4096, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?) = size > 40_000
    }

    /** A team matchup needs both names. A field event needs its specific event title. */
    fun matches(g: Game, text: String): Boolean {
        val k = g.key + "\u0000" + g.home.name + "\u0000" + g.away.name + "\u0000" + g.title + "\u0000" + text
        synchronized(matchMemo) { matchMemo[k] }?.let { return it }
        val r = matchesNow(g, text)
        synchronized(matchMemo) { matchMemo[k] = r }
        return r
    }

    private fun matchesNow(g: Game, text: String): Boolean {
        if (SportGuard.nonGame(text) || SportGuard.wrongLeague(text, g.league)) return false
        val n = normCached(text)
        if (g.solo) {
            val event = normCached(g.title)
            return event.contains(' ') && event != normCached(g.league) &&
                event !in genericEventTitles && has(n, event)
        }
        if (g.league == "Boxing" && notBoxing.containsMatchIn(text)) return false
        if (g.league == "NFL") return SportNet.nflMatch(text, g.home.name, g.home.abbr, g.away.name, g.away.abbr)
        fun keys(team: Team): List<String> {
            if (g.league == "Bundesliga") {
                val club = normCached(team.name)
                if (has(club, "leverkusen")) return listOf("leverkusen", "b04")
                if (has(club, "bremen")) return listOf("werder", "bremen", "svw")
            }
            if (g.league.contains("Serie A", true) && listOf(team.name, team.short).any {
                    normCached(it) in setOf("inter", "internazionale", "internazionale milano", "inter milan", "inter milano")
                }) {
                if (has(n, "inter miami") || has(n, "inter turku")) return emptyList()
                return listOf("inter", "internazionale")
            }
            return eventKeys(team)
        }
        val home = keys(g.home)
        val away = keys(g.away)
        val shared = home.intersect(away.toSet())
        val padded = " $n "
        fun spans(keys: List<String>): Sequence<IntRange> = keys.asSequence().filterNot { it in shared }.flatMap { key ->
            val token = " $key "
            generateSequence(padded.indexOf(token).takeIf { it >= 0 }) { start ->
                padded.indexOf(token, start + 1).takeIf { it >= 0 }
            }.map { start -> (start + 1)..(start + key.length) }
        }
        val awaySpans = spans(away).toList()
        if (spans(home).any { homeSpan ->
            awaySpans.any { awaySpan -> homeSpan.last < awaySpan.first || awaySpan.last < homeSpan.first }
        }) return true
        return codesMatch(g, text)
    }

    /** US leagues whose team codes providers write in guides ("Live in 3 hours: DET @ ORL", "NBA: CLE @ NY"). */
    private val CODE_LEAGUES = setOf("NBA", "WNBA", "NFL", "NHL", "MLB")
    /** A code pair in its original capitals: "DET @ ORL", "DET at ORL", "DET vs. ORL", "DET v ORL". */
    private val CODE_PAIR = Regex("""(?<![A-Za-z])([A-Z]{2,4})\s*(?:@|at|vs\.?|v\.?)\s*([A-Z]{2,4})(?![A-Za-z])""")
    private val OTHER_LEAGUE = Regex("""(?<![A-Za-z])(NBA|WNBA|NFL|NHL|MLB|NCAA[A-Z]*|MLS)(?![A-Za-z])""")
    /** Codes providers use besides ESPN's (ESPN "GS" = "GSW", "NY" = "NYK" …). */
    private val CODE_ALIASES = mapOf(
        "GS" to setOf("GSW"), "NY" to setOf("NYK"), "NO" to setOf("NOP", "NOR"), "SA" to setOf("SAS"),
        "UTAH" to setOf("UTA"), "WSH" to setOf("WAS"), "PHX" to setOf("PHO"), "BKN" to setOf("BRK"), "CHA" to setOf("CHO"),
        "JAX" to setOf("JAC"), "LAR" to setOf("LA"), "TB" to setOf("TAM"), "NJ" to setOf("NJD"), "LV" to setOf("LAS", "VGK"),
        "KC" to setOf("KCC"), "SF" to setOf("SFO"), "NE" to setOf("NWE"), "GB" to setOf("GNB")
    )

    private fun codes(t: Team): Set<String> {
        val a = t.abbr.trim().uppercase()
        if (a.length !in 2..4) return emptySet()
        return setOf(a) + CODE_ALIASES[a].orEmpty()
    }

    /**
     * The provider's own guide naming the matchup by team codes. Both codes are needed, side by side around "@"/"at"/"vs",
     * in either order, and a text naming another league ("NFL: DET @ CHI" for an NBA game) never counts.
     */
    fun codesMatch(g: Game, text: String): Boolean {
        if (g.solo || g.league !in CODE_LEAGUES) return false
        val h = codes(g.home); val a = codes(g.away)
        if (h.isEmpty() || a.isEmpty() || h.intersect(a).isNotEmpty()) return false
        if (OTHER_LEAGUE.findAll(text).any { it.value != g.league }) return false
        return CODE_PAIR.findAll(text).any { m ->
            val x = m.groupValues[1]; val y = m.groupValues[2]
            (x in a && y in h) || (x in h && y in a)
        }
    }

    private val genericEventTitles = setOf("formula 1", "formula one", "grand prix", "pga tour", "lpga tour", "ufc fight night")

    private val eventKeysMemo = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    private fun eventKeys(team: Team): List<String> = eventKeysMemo.getOrPut(team.name + "\u0000" + team.short) { eventKeysNow(team) }.also {
        if (eventKeysMemo.size > 5_000) eventKeysMemo.clear()
    }

    private fun eventKeysNow(team: Team): List<String> {
        val full = normCached(team.name)
        val short = normCached(team.short)
        val first = full.substringBefore(' ')
        // A city on its own is ambiguous even when it is the last word (Real Madrid vs Atlético Madrid).
        val ambiguousShort = full != short && (short == first || short == "madrid")
        // Event titles often shorten a club ("LASK" for "LASK Linz", "Bodø/Glimt" for "FK Bodø/Glimt"): distinctive words count
        // too. Words both teams share are dropped in [matches], and both teams must still appear.
        val words = (full.split(' ') + short.split(' ')).filter { it.length >= 4 && it.any { c -> !c.isDigit() } && it !in EVENT_GENERIC }
        return (listOf(full, short.takeUnless { ambiguousShort }.orEmpty()) + words).filter { it.length >= 3 }.distinct()
    }

    private val EVENT_GENERIC = GENERIC + setOf("atletico", "olympique", "racing", "dynamo", "dinamo", "rovers", "wanderers", "albion",
        "county", "town", "west", "north", "south", "east", "saint", "star", "young", "boys", "madrid", "milan", "manchester", "london",
        "glasgow", "sheffield", "bristol", "munich", "lisbon")

    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val RX_DAY_MON = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\b""", RegexOption.IGNORE_CASE)
    private val RX_MON_DAY = Regex("""\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\s+(\d{1,2})\b""", RegexOption.IGNORE_CASE)

    /**
     * Event channels often carry the day of their match ("Porto - Napoli @ 4 Nov"). A dated channel only counts for a game
     * on that day (one day either side for time zones), like the Mac app; undated channels always pass.
     */
    fun dateFits(g: Game, title: String): Boolean {
        val m1 = RX_DAY_MON.find(title)
        val m2 = if (m1 == null) RX_MON_DAY.find(title) else null
        val (day, mon) = when {
            m1 != null -> m1.groupValues[1].toInt() to MONTHS.indexOf(m1.groupValues[2].lowercase().take(3))
            m2 != null -> m2.groupValues[2].toInt() to MONTHS.indexOf(m2.groupValues[1].lowercase().take(3))
            else -> return true
        }
        if (g.start <= 0L || mon < 0 || day !in 1..31) return true
        val gd = java.time.Instant.ofEpochSecond(g.start).atZone(java.time.ZoneOffset.UTC).toLocalDate()
        for (y in listOf(gd.year - 1, gd.year, gd.year + 1)) {
            val d = runCatching { java.time.LocalDate.of(y, mon + 1, day) }.getOrNull() ?: continue
            if (kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(gd, d)) <= 1) return true
        }
        return false
    }

    /** Soccer competition (every league of the "soccer" sport): channels follow the Mac app's stricter rules. */
    fun isSoccer(g: Game): Boolean = league(g.league)?.sport == "soccer"

    /** Names that stand for one soccer club on a team channel: full and short name only, never a city word ("Manchester"). */
    fun soccerTeamKeys(t: Team): List<String> = listOf(normCached(t.name), normCached(t.short)).filter { it.length >= 3 && it !in EVENT_GENERIC }.distinct()

    // Only shortlist candidates. The standard guard still checks both clubs, sport and date.
    private class FixtureIndex(val items: List<Item>, val words: Map<String, IntArray>)
    @Volatile private var soccerIndex: FixtureIndex? = null
    private val indexLock = Any()
    private fun fixtureIndex(live: List<Item>): FixtureIndex = soccerIndex?.takeIf { it.items === live } ?: synchronized(indexLock) {
        soccerIndex?.takeIf { it.items === live } ?: FixtureIndex(live,
            TeamIndex.build(live.map { normCached(it.title) })).also { soccerIndex = it }
    }

    /**
     * Builds the soccer fixture index in the background when the sports lookups are prepared, so the first OK press on a
     * soccer game does not build it over every channel (#345: 2-4.7 s of matching after a cold start).
     */
    internal fun warmFixtureIndex(live: List<Item>) {
        if (live.size >= 300) fixtureIndex(live)
    }

    internal fun fixtureIndexReady(live: List<Item>): Boolean = soccerIndex?.items === live

    private fun shortlist(g: Game, live: List<Item>): List<Item> {
        if (g.solo || !isSoccer(g) || live.size < 300) return live
        val keys = eventKeys(g.home) + eventKeys(g.away)
        if (keys.isEmpty() || keys.any { it.substringBefore(' ').length < 2 }) return live
        val index = fixtureIndex(live)
        val terms = when (g.league) {
            "Serie A" -> keys + listOf("inter","internazionale")
            "Bundesliga" -> keys + listOf("b04", "svw", "werder", "bremen", "leverkusen")
            else -> keys
        }
        return TeamIndex.candidates(index.words, terms, live.size).map { live[it] }
    }

    private val chanCache = HashMap<String, Pair<Int, List<Item>>>()

    /** Channels of [live] whose name shows this game. The result is remembered per game as long as the channel list stays the same. */
    fun channelsFor(g: Game, live: List<Item>): List<Item> {
        val k = g.key
        val sig = listOf(
            System.identityHashCode(live), live.size,
            g.home.name.hashCode(), g.home.short.hashCode(),
            g.away.name.hashCode(), g.away.short.hashCode(),
            g.title.hashCode(), g.start.hashCode()
        ).fold(17) { acc, n -> acc * 31 + n }
        synchronized(chanCache) { chanCache[k]?.let { if (it.first == sig) return it.second } }
        val r = shortlist(g, live).filter { matches(g, it.title) && dateFits(g, it.title) }
        synchronized(chanCache) { if (chanCache.size > 600) chanCache.clear(); chanCache[k] = sig to r }
        return r
    }
}

/** Favorite teams (per profile). Key = normalized team name. Details for the hub (logo, league) are in [SportHubFavs]. */
object SportFavs {
    val keys = mutableStateListOf<String>()
    private var inited = false
    private fun prefs(c: Context) = Profiles.sp(c, "ipvio_sportfavs")

    fun init(c: Context) {
        if (inited) return
        inited = true
        keys.addAll((prefs(c).getString("k", "") ?: "").split("|").filter { it.isNotBlank() })
    }

    fun key(t: SportData.Team) = SportData.norm(t.name)
    private fun legacyKey(t: SportData.Team) = SportData.normLegacy(t.name)
    // has() runs for every game card while composing (Sports page, close-game card, score box): both names are
    // normalized with regexes, which froze the main thread on Fire TV (#88, #92, #93: SportData.normLegacy). Same
    // results, each name normalized once.
    private val legacyCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun legacyCached(name: String): String {
        legacyCache[name]?.let { return it }
        if (legacyCache.size > 5_000) legacyCache.clear()
        return SportData.normLegacy(name).also { legacyCache[name] = it }
    }
    fun has(t: SportData.Team) = t.name.isNotBlank() && (SportData.normCached(t.name) in keys || legacyCached(t.name) in keys)
    fun isFavGame(g: SportData.Game) = !g.solo && (has(g.home) || has(g.away))

    fun toggle(c: Context, t: SportData.Team) {
        init(c)
        val k = key(t)
        val old = legacyKey(t)
        if (!keys.remove(k) && !(old != k && keys.remove(old))) keys.add(k)
        prefs(c).edit().putString("k", keys.joinToString("|")).apply()
        CloudSync.kick(c)
    }

    fun reload(c: Context) { inited = false; keys.clear(); init(c) }
}

/** Channel chosen by hand per game ("Correct channel", per profile). Key = game ID|league, value = channel ID. */
object SportFix {
    val map = androidx.compose.runtime.mutableStateMapOf<String, String>()
    private var inited = false
    private fun prefs(c: Context) = Profiles.sp(c, "ipvio_sportfix")
    fun key(g: SportData.Game) = g.id + "|" + g.league

    fun init(c: Context) {
        if (inited) return
        inited = true
        (prefs(c).getString("m", "") ?: "").split("\n").forEach { l ->
            val i = l.indexOf('\t')
            if (i > 0) map[l.substring(0, i)] = l.substring(i + 1)
        }
    }

    fun set(c: Context, g: SportData.Game, chId: String?) {
        init(c)
        if (chId == null) map.remove(key(g)) else map[key(g)] = chId
        prefs(c).edit().putString("m", map.entries.joinToString("\n") { it.key + "\t" + it.value }).apply()
    }
}

/** Which leagues appear in the sports area (per profile). Default: all. Deselected leagues are not queried either. */
object SportLeagues {
    val off = androidx.compose.runtime.mutableStateListOf<String>()
    private var inited = false
    private fun prefs(c: Context) = Profiles.sp(c, "ipvio_sportleagues")

    fun init(c: Context) {
        if (inited) return
        inited = true
        off.addAll((prefs(c).getString("off", "") ?: "").split("|").filter { it.isNotBlank() })
        // Enable the newly promoted NFL category once for existing profiles, without resetting other preferences.
        if (!prefs(c).getBoolean("fof_nfl_enabled_v1", false)) {
            off.removeAll { it == "NFL" }
            prefs(c).edit().putString("off", off.joinToString("|")).putBoolean("fof_nfl_enabled_v1", true).apply()
        }
        // Fof TV (US): cricket and the German second division start switched off (once; can be turned on under Leagues)
        if (!prefs(c).getBoolean("fof_def1", false)) {
            listOf("Cricket", "2. Bundesliga").forEach { if (it !in off) off.add(it) }
            prefs(c).edit().putString("off", off.joinToString("|")).putBoolean("fof_def1", true).apply()
        }
    }

    fun on(l: SportData.League) = l.name !in off
    fun enabled(): List<SportData.League> = SportData.LEAGUES.filter { on(it) }

    fun toggle(c: Context, l: SportData.League) {
        init(c)
        if (!off.remove(l.name)) off.add(l.name)
        prefs(c).edit().putString("off", off.joinToString("|")).apply()
    }

    /** Taste setup: the leagues that are off for this profile, all at once. */
    fun setOff(c: Context, names: List<String>) {
        init(c)
        off.clear(); off.addAll(names.distinct())
        prefs(c).edit().putString("off", off.joinToString("|")).putBoolean("fof_def1", true).apply()
    }

    /** Read again after the account brought newer data (CloudSync). */
    fun reload(c: Context) { inited = false; off.clear(); init(c) }
}
