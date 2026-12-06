package com.ipvio.stream

import java.text.Normalizer
import java.util.Locale

/**
 * Finds the channel for a game without the TV guide (pure logic, testable):
 *  - network: ESPN says which network carries the game ("ESPN", "TNT", "FanDuel SN IN"); that name is
 *    compared with the channel names of the playlist after removing country and quality tags.
 *  - team channel: providers often have one channel per team ("NBA: Indiana Pacers" in a group "USA | NBA TEAMS").
 *    A channel that names one of the two teams and carries the league's tag counts as that team's feed.
 */
object SportNet {
    private val MARKS = Regex("\\p{M}+")
    private val NONALNUM = Regex("[^a-z0-9 ]")
    private val SPACES = Regex("\\s+")

    fun norm(s: String): String =
        Normalizer.normalize(TextFold.fold(s), Normalizer.Form.NFD).replace(MARKS, "")
            .replace('&', ' ').replace(NONALNUM, " ").replace(SPACES, " ").trim()

    /** Words that say nothing about which network a channel is (country, quality, feed). */
    private val NOISE = setOf(
        "us", "usa", "uk", "ca", "canada", "en", "eng", "hd", "fhd", "uhd", "sd", "4k", "hevc", "h265", "raw", "50fps", "60fps",
        "backup", "alt", "vip", "premium", "channel", "live", "hq", "lq", "the", "ppv", "am", "na", "ny",
        // Coast feeds ("US: TNT East", "TBS (West)") carry the same national game
        "east", "west", "eastern", "western", "pacific", "feed"
    )

    private val STATES = mapOf(
        "al" to "alabama", "az" to "arizona", "ca" to "california", "co" to "colorado", "fl" to "florida", "ga" to "georgia",
        "il" to "illinois", "in" to "indiana", "ia" to "iowa", "ks" to "kansas", "ky" to "kentucky", "la" to "louisiana",
        "md" to "maryland", "ma" to "massachusetts", "mi" to "michigan", "mn" to "minnesota", "mo" to "missouri",
        "nc" to "north carolina", "nj" to "new jersey", "nm" to "new mexico", "oh" to "ohio", "ok" to "oklahoma",
        "or" to "oregon", "pa" to "pennsylvania", "sc" to "south carolina", "tn" to "tennessee", "tx" to "texas",
        "ut" to "utah", "wa" to "washington", "wi" to "wisconsin", "socal" to "socal", "sun" to "sun", "se" to "southeast",
        "sw" to "southwest", "nw" to "northwest", "det" to "detroit", "cin" to "cincinnati", "cle" to "cleveland"
    )

    /**
     * Network or channel name in a comparable form: "FanDuel SN IN" → "fanduelsportsindiana", "US| ESPN 2 HD" → "espn2",
     * "Bally Sports Indiana" → "fanduelsportsindiana" (renamed in 2024).
     */
    fun key(name: String): String {
        // "+" marks a streaming service and must stay: "Paramount+" is not "Paramount Network", "ESPN+" is not "ESPN"
        var s = " " + norm(name.replace("+", " plus ")) + " "
        s = s.replace(" bally sports ", " fanduel sports ").replace(" bally ", " fanduel sports ")
            .replace(" fanduel sn ", " fanduel sports ").replace(" fdsn ", " fanduel sports ").replace(" fds ", " fanduel sports ")
            .replace(" sports network ", " sports ").replace(" network ", " ")
            .replace(" nbcsn ", " nbc sports ").replace(" nbcs ", " nbc sports ")
            .replace(" tnt sports ", " tnt ").replace(" truetv ", " trutv ").replace(" tru tv ", " trutv ")
            .replace(" amazon prime video ", " prime video ").replace(" amazon prime ", " prime video ")
            .replace(" espn deportes ", " espndeportes ")
            .replace(" fs1 ", " fox sports 1 ").replace(" fs2 ", " fox sports 2 ").replace(" fox sports one ", " fox sports 1 ")
            .replace(" espn news ", " espnews ").replace(" nbatv ", " nba tv ").replace(" mlbn ", " mlb ").replace(" mlb network ", " mlb ")
            .replace(" nfln ", " nfl ").replace(" nfl network ", " nfl ").replace(" nhln ", " nhl ").replace(" nhl network ", " nhl ")
            .replace(" btn ", " big ten ").replace(" big ten network ", " big ten ").replace(" b1g ", " big ten ")
            .replace(" accn ", " acc ").replace(" secn ", " sec ").replace(" acc network ", " acc ").replace(" sec network ", " sec ")
            .replace(" mnmt ", " monumental ").replace(" sny ", " snysports ").replace(" snysports sports ", " snysports ")
            .replace(" peacock live tv ", " peacock ")
            // Fubo and ViX under their many names ("fuboTV", "Fubo Sports Network", "ViX+", "ViX Premium")
            .replace(" fubotv ", " fubo ").replace(" fubo tv ", " fubo ").replace(" fubo sports ", " fubo ")
            .replace(" vix plus ", " vix ").replace(" vix premium ", " vix ")
        val words = s.trim().split(' ').filter { it.isNotEmpty() && it !in NOISE }.toMutableList()
        // A trailing state code after a regional network ("fanduel sports in") is spelled out
        if (words.size >= 2 && words.contains("sports")) {
            val last = words.last()
            STATES[last]?.let { words[words.lastIndex] = it }
        }
        return words.joinToString("")
    }

    /** Looser form for a second try: without "sports", "sportsnet", "network" ("Altitude Sports" = "Altitude"). */
    fun looseKey(name: String): String {
        val k = key(name)
        return k.replace("sportsnet", "").replace("sports", "").replace("network", "").ifEmpty { k }
    }

    /** All network keys of a game (national and local broadcasts). Streaming-only services stay in, event channels use them. */
    fun keys(networks: List<String>): List<String> = networks.map { key(it) }.filter { it.length >= 2 }.distinct()

    /** Does this channel carry this network? Exact after cleaning, so "ESPN" never matches "ESPN2" or "ESPNews". */
    fun channelIs(channelTitle: String, netKey: String): Boolean {
        if (netKey.isEmpty()) return false
        val ck = key(stripPrefix(channelTitle))
        return ck == netKey
    }

    /** Provider prefixes such as "US:", "USA |", "[US]", "US - " before the channel name. */
    private val PREFIX = Regex("^\\s*(\\[[^]]{1,8}]|\\|[^|]{1,8}\\||[A-Za-z]{2,4}\\s*[:|]|[A-Za-z]{2,3}\\s+-\\s+)\\s*")
    fun stripPrefix(t: String): String {
        var s = t
        repeat(2) { s = s.replace(PREFIX, "") }
        return s
    }

    private val COUNTRY = Regex("""^\s*\[?([A-Za-z]{2,3})\]?\s*[|:]""")
    /** Country tags providers put in front of channels and groups (not US; league tags like "NBA:" are not countries). */
    private val COUNTRIES = setOf("au", "aus", "uk", "gb", "ca", "can", "ie", "ir", "nz", "za", "in", "ind", "pk", "ar", "arg", "br", "bra",
        "mx", "mex", "es", "esp", "pt", "por", "fr", "fra", "de", "ger", "deu", "it", "ita", "nl", "ned", "be", "bel", "ch", "at", "aut",
        "se", "swe", "no", "nor", "dk", "den", "fi", "fin", "pl", "pol", "tr", "tur", "gr", "gre", "ro", "rom", "hu", "cz", "sk", "hr",
        "rs", "ba", "bg", "ru", "rus", "ua", "ukr", "il", "ae", "uae", "sa", "ksa", "qa", "eg", "ma", "dz", "tn", "ng", "ke", "gh", "jp",
        "kr", "cn", "hk", "tw", "th", "my", "sg", "ph", "id", "vn", "lat", "ex", "af", "al", "am", "arb", "ara", "cl", "co", "pe", "ve", "ec")
    /**
     * Channel or group of another country ("AU | Paramount+", "UK: Sky Sports", "CA | TSN"): a US network the scoreboard lists
     * ("Paramount+") is never that country's channel of the same name.
     */
    fun foreign(title: String, group: String): Boolean {
        for (t in listOf(title, group)) {
            val code = COUNTRY.find(t)?.groupValues?.get(1)?.lowercase() ?: continue
            if (code in COUNTRIES) return true
        }
        return false
    }

    /** League tags that mark a channel or group as belonging to a league. */
    fun leagueTags(league: String): List<String> = when (league) {
        "NBA" -> listOf("nba")
        "WNBA" -> listOf("wnba")
        "NFL" -> listOf("nfl", "nfl sunday ticket", "sunday ticket")
        "NHL" -> listOf("nhl")
        "MLB" -> listOf("mlb")
        "MLS" -> listOf("mls")
        "College Football" -> listOf("ncaaf", "ncaa", "college football", "cfb")
        "College Basketball", "Women's College Basketball" -> listOf("ncaab", "ncaa", "college basketball", "cbb", "march madness")
        else -> listOf(norm(league)).filter { it.length >= 3 }
    }

    // Full team identity, never a city by itself: LA and New York have two NFL teams.
    private val NFL_ALIASES = listOf(setOf("jax", "jac"), setOf("lar", "la", "stl"), setOf("lac", "sd"),
        setOf("was", "wsh"), setOf("tb", "tam"), setOf("lv", "las", "oak"), setOf("kc", "kcc"),
        setOf("sf", "sfo"), setOf("ne", "nwe"), setOf("gb", "gnb"), setOf("no", "nor"), setOf("ari", "arz"))
    fun nflCodes(abbr: String): Set<String> {
        val key = norm(abbr)
        return if (key.length !in 2..4) emptySet() else NFL_ALIASES.firstOrNull { key in it } ?: setOf(key)
    }
    fun nflNames(name: String): Set<String> {
        val full = norm(name)
        return setOf(full, full.substringAfterLast(' ')).filter { it.length >= 3 }.toSet()
    }
    private val NFL_OTHER = Regex("""\b(nba|wnba|nhl|mlb|ncaa\w*|college football|cfl|ufl)\b""")
    private val NFL_NOT_LIVE = Regex("""\b(replay|replays|recap|recaps|highlights|radio|pregame|postgame|redzone|red zone|no event|no game|off air|offline)\b""")
    fun nflRejected(text: String): Boolean = norm(text).let { NFL_OTHER.containsMatchIn(it) || NFL_NOT_LIVE.containsMatchIn(it) }
    /** Two distinct team names or an explicit pair of team codes. */
    fun nflMatch(title: String, home: String, homeCode: String, away: String, awayCode: String): Boolean {
        if (nflRejected(title)) return false
        val n = " " + norm(title) + " "
        val h = nflNames(home); val a = nflNames(away)
        if ((h - a).any { n.contains(" $it ") } && (a - h).any { n.contains(" $it ") }) return true
        val hc = nflCodes(homeCode); val ac = nflCodes(awayCode)
        return Regex("""(?i)(?<![a-z0-9])([a-z]{2,4})\s*(?:@|at|vs\.?|v\.?|-)\s*([a-z]{2,4})(?![a-z0-9])""")
            .findAll(title).any { m ->
                val x = m.groupValues[1].lowercase(); val y = m.groupValues[2].lowercase()
                (x in hc && y in ac) || (x in ac && y in hc)
            }
    }
    /** A dedicated team feed is a candidate, not proof it is showing the game. */
    fun nflTeamOf(title: String, group: String, home: String, homeCode: String, away: String, awayCode: String): Int {
        if (!hasTag("$title $group", leagueTags("NFL")) || nflRejected("$title $group")) return 0
        val noise = setOf("us", "usa", "nfl", "sunday", "ticket", "team", "teams", "tv", "channel", "feed",
            "live", "hd", "fhd", "uhd", "sd", "4k", "1080p", "720p", "60fps", "50fps", "hevc", "backup", "alt", "vip", "premium")
        val clean = norm(title).split(' ').filter { it !in noise && !it.matches(Regex("""\d{1,3}""")) }.joinToString(" ")
        val h = clean in nflNames(home) || clean in nflCodes(homeCode)
        val a = clean in nflNames(away) || clean in nflCodes(awayCode)
        return if (h == a) 0 else if (h) 1 else 2
    }

    fun hasTag(text: String, tags: List<String>): Boolean {
        val n = " " + norm(text) + " "
        return tags.any { n.contains(" $it ") }
    }

    /**
     * Which team a channel belongs to: 0 = none, 1 = home, 2 = away (only one of them named).
     * [homeKeys]/[awayKeys] are normalized search words of each team (full name, short name …).
     */
    fun teamOf(channelTitle: String, homeKeys: List<String>, awayKeys: List<String>): Int {
        val n = " " + norm(stripPrefix(channelTitle)) + " "
        val h = homeKeys.any { it.length >= 3 && n.contains(" $it ") }
        val a = awayKeys.any { it.length >= 3 && n.contains(" $it ") }
        return when {
            h && !a -> 1
            a && !h -> 2
            else -> 0
        }
    }
}
