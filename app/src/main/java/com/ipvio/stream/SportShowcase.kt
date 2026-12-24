package com.ipvio.stream

import com.ipvio.stream.Premium.premiumShadow
import com.ipvio.stream.Premium.premiumSheen
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll

/**
 * Fof TV sports showcase (Nuvio style): wide game tiles in the two team colors with big logos and "VS"
 * (or the score), a LIVE badge and the start time; the title line and time sit under the tile.
 * Rows: Live now, then one row per sport.
 */
internal object SportShowcase {
    /** Team name size on a game tile: 16 up to 7 letters, then smaller so 9–11 letters still fit ("BARCELONA"), at least 11. */
    fun nameSize(name: String): Float = if (name.length <= 7) 16f else maxOf(11f, 16f * 7.5f / name.length)

    /** English row title per sport key. */
    fun title(sport: String): String = when (sport) {
        "soccer" -> "Soccer"; "basketball" -> "Basketball"; "nfl" -> "NFL"; "nhl" -> "Hockey"
        "tennis" -> "Tennis"; "f1" -> "Formula 1"; "mlb" -> "Baseball"; "ufc" -> "UFC / MMA"
        "cricket" -> "Cricket"; "golf" -> "Golf"; else -> sport.replaceFirstChar { it.uppercase() }
    }

    fun time(sec: Long): String = runCatching {
        val f = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.US)
        f.timeZone = General.zone()
        f.format(java.util.Date(sec * 1000))
    }.getOrDefault("")

    fun line(g: SportData.Game): String =
        if (g.solo) g.title.ifBlank { g.league } else g.away.short.ifBlank { g.away.name } + " vs " + g.home.short.ifBlank { g.home.name }

    fun sub(g: SportData.Game): String = when (g.state) {
        1 -> g.detail.ifBlank { "Live" }
        2 -> "Final" + (if (g.detail.isNotBlank() && g.detail != "Final") " · " + g.detail else "")
        else -> time(g.start)
    }
}

/** Darkened team color, so white text stays readable on any color. */
private fun deep(c: Color, f: Float = 0.62f) = Color(c.red * f, c.green * f, c.blue * f, 1f)

@Composable
internal fun GameTile(g: SportData.Game, hub: HubCtx, modifier: Modifier = Modifier, place: String = "tile") =
    GameTileCard(g, modifier, place) { if (g.state == 1) hub.watch(g) else hub.open(g) }

/** The matchup tile itself (also used by the Live sports row on the home screen). */
@Composable
internal fun GameTileCard(g: SportData.Game, modifier: Modifier = Modifier, place: String = "tile", onClick: () -> Unit) {
    // Focus memory per row: the same game in Top 10, My teams and Coming Up shared one key, so restoring focus could land
    // on its copy in another row (the page jumped between rows)
    val fkey = "$place:game:" + g.key
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) (if (Premium.on) Premium.cardScale() else focusScale(1.055f)) else 1f, FocusMotion, label = "gametile")
    val pf = Premium.on && f
    val shape = RoundedCornerShape(dpx(18))
    val live = g.state == 1
    // Wider cinematic matchup tile: bigger logos, scoreboard and readable league context.
    val w = dpx(388); val h = dpx(222)
    Column(modifier.width(w), verticalArrangement = Arrangement.spacedBy(dpx(10))) {
        Box(
            // Flat card (no gradients): cleaner, and cheaper to draw on a TV
            // Premium (T-315): soft shadow, still sheen and a thin edge on the focused tile, drawn above its neighbours
            Modifier.then(if (pf) Modifier.zIndex(1f) else Modifier).size(w, h).premiumShadow(pf, dpx(18)).graphicsLayer { scaleX = sc; scaleY = sc }.clip(shape).premiumSheen(pf)
                // Light mode (budget boxes): one flat color under the team colors, no sheen, border only on focus
                .then(if (Lite.on) Modifier.background(if (f) Color(0xFF2A2A2A) else Color(0xFF1A1A1A)) else Modifier.background(FofGlass.body(1, f)))
                // Team colors: away on the left, home on the right, fading into the card (one gradient, cheap to draw)
                .then(teamTint(g)?.let { Modifier.background(it) } ?: Modifier)
                .then(if (Lite.on) Modifier else Modifier.background(FofGlass.sheen(1, f)))
                .then(if (pf) Modifier.border(Premium.edgeWidth, Premium.edge, shape)
                    else if (Lite.on) { if (f) Modifier.border(3.dp, Color.White, shape) else Modifier } else Modifier.border(if (f) 2.dp else 1.dp, if (f) FofGlass.rim() else FofGlass.edge(false), shape))
                .onFocusChanged { f = it.isFocused }
                .trackFocus()
                .restoreFocus(fkey)
                .clickable { SportSession.lastTile = fkey; onClick() }
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = dpx(16), vertical = dpx(12)), verticalAlignment = Alignment.CenterVertically) {
                if (live) {
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(Color(0xB0E02B39))
                            .border(1.dp, Color(0x99FF8590), RoundedCornerShape(50))
                            .padding(horizontal = dpx(10), vertical = dpx(5)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(dpx(6))
                    ) {
                        Box(Modifier.size(dpx(7)).clip(RoundedCornerShape(50)).background(Color.White))
                        Text(raw = true, text = "LIVE", color = Color.White, fontSize = spx(12), fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                    }
                } else {
                    // One clear label per state: started (no live data), final, postponed/canceled; scheduled games show only their time
                    val k = statusKind(g)
                    val label = when { k == 5 -> "STARTED"; g.state == 2 -> "FINAL"; k == 3 || k == 4 -> statusText(g).uppercase(); else -> null }
                    if (label != null) Text(raw = true, text = label, color = if (k == 3 || k == 4) Color(0xFFFFB020) else Color(0xCCFFFFFF), fontSize = spx(13), fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.weight(1f))
                // Live: the match clock or period ("48'", "Q3 5:12") instead of the start time
                val clock = if (live) g.detail.takeIf { it.isNotBlank() && it.length <= 14 } else null
                Text(raw = true, text = (clock ?: SportShowcase.time(g.start)).uppercase(), color = Color(0xE6FFFFFF), fontSize = spx(13), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                if (SportHubFavs.isFavGame(g) || SportFavs.isFavGame(g)) AppIcon(AIcon.Star, DS.Gold, size = dpx(16)) else Spacer(Modifier.width(dpx(40)))
            }
            if (g.solo) {
                Column(Modifier.align(Alignment.Center).padding(horizontal = dpx(20)), horizontalAlignment = Alignment.CenterHorizontally) {
                    val l = SportData.leagueOf(g)
                    TeamLogo(l?.let { SportData.leagueLogos[it.path] }, g.league, dpx(72))
                    Spacer(Modifier.height(dpx(10)))
                    Text(raw = true, text = g.title.ifBlank { g.league }.uppercase(), color = Color.White, fontSize = spx(17), fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            } else {
                Row(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = dpx(14)), verticalAlignment = Alignment.CenterVertically) {
                    TileSide(g.away, Modifier.weight(1f))
                    Column(Modifier.width(dpx(118)), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(raw = true, text = SportShowcase.title(SportData.sportOf(g)).uppercase(), color = Color(0xB3FFFFFF), fontSize = spx(10),
                            fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, maxLines = 1)
                        // A missing score is shown as VS, never as 0 – 0
                        val showScore = g.state != 0 && !SportPrefs.hideScores && !g.away.score.isNullOrBlank() && !g.home.score.isNullOrBlank()
                        Text(raw = true, text = if (showScore) g.away.score + " – " + g.home.score else "VS", color = Color.White,
                            fontSize = spx(if (showScore) 37 else 35), fontWeight = FontWeight.ExtraBold, letterSpacing = if (showScore) 0.sp else 2.sp, maxLines = 1)
                    }
                    TileSide(g.home, Modifier.weight(1f))
                }
            }
            Text(raw = true, text = g.league.uppercase(), color = Color(0x99FFFFFF), fontSize = spx(10), fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
                maxLines = 1, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = dpx(12)))
        }
        // One line under the tile: the full matchup (the tile shortens long names); state and time are on the tile
        Text(raw = true, text = SportShowcase.line(g), color = Tok.TextHi, fontSize = spx(17), fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = dpx(4)))
    }
}

@Composable
private fun TileSide(t: SportData.Team, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        TeamLogo(t.logo, t.abbr.ifBlank { t.short }, dpx(74))
        Spacer(Modifier.height(dpx(12)))
        // Long names get a smaller size instead of being cut ("BARCELO…"); only very long ones still end in "…"
        val name = t.short.ifBlank { t.name }.uppercase()
        Text(raw = true, text = name, color = Color.White, fontSize = spx(SportShowcase.nameSize(name)), fontWeight = FontWeight.Bold,
            letterSpacing = if (name.length > 8) 0.sp else 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/**
 * Game card of the Mac app's Sports page: LIVE tag with the clock (or Final / the start time) and the network on top,
 * then one line per team – logo, name, score; the losing side in grey. OK watches a live game with a channel, otherwise
 * opens the Match Center (same as [GameTile]).
 */
@Composable
internal fun MacGameCard(g: SportData.Game, hub: HubCtx, modifier: Modifier = Modifier, place: String = "grid") {
    val fkey = "$place:game:" + g.key
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) focusScale(1.02f) else 1f, FocusMotion, label = "macgame")
    val shape = RoundedCornerShape(dpx(8))
    val live = g.state == 1
    Column(
        modifier.graphicsLayer { scaleX = sc; scaleY = sc }.clip(shape).background(Color(0xFF1C1C1C))
            .border(if (f) 3.dp else 0.dp, if (f) Color.White else Color.Transparent, shape)
            .onFocusChanged { f = it.isFocused }
            .trackFocus()
            .restoreFocus(fkey)
            .clickable { SportSession.lastTile = fkey; if (live) hub.watch(g) else hub.open(g) }
            .padding(horizontal = dpx(18), vertical = dpx(16))
    ) {
        Row(Modifier.fillMaxWidth().height(dpx(24)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(10))) {
            if (live) Row(
                Modifier.clip(RoundedCornerShape(dpx(3))).background(Color(0xFFE60023)).padding(horizontal = dpx(7), vertical = dpx(3)),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(5))
            ) {
                Box(Modifier.size(dpx(6)).clip(RoundedCornerShape(50)).background(Color.White))
                Text(raw = true, text = "LIVE", color = Color.White, fontSize = spx(11), fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
            }
            val k = statusKind(g)
            val whenText = when {
                live -> g.detail.ifBlank { "Live" }
                g.state == 2 -> "Final"
                k == 3 || k == 4 -> statusText(g)
                else -> SportShowcase.time(g.start)
            }
            Text(raw = true, text = whenText, color = Color(0xFFB3B3B3), fontSize = spx(13), maxLines = 1)
            Spacer(Modifier.weight(1f))
            if (SportHubFavs.isFavGame(g) || SportFavs.isFavGame(g)) AppIcon(AIcon.Star, DS.Gold, size = dpx(14))
            val net = g.tv.ifBlank { g.nets.joinToString(" · ") }.ifBlank { g.league }
            Text(raw = true, text = net, color = Color(0xFF808080), fontSize = spx(13), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = dpx(170)))
        }
        Spacer(Modifier.height(dpx(10)))
        if (g.solo) {
            Row(Modifier.height(dpx(76)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(12))) {
                TeamLogo(SportData.leagueOf(g)?.let { SportData.leagueLogos[it.path] }, g.league, dpx(30))
                Text(raw = true, text = g.title.ifBlank { g.league }, color = Color.White, fontSize = spx(17), fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        } else {
            val showScore = g.state != 0 && !SportPrefs.hideScores
            val a = g.away.score?.toIntOrNull(); val h = g.home.score?.toIntOrNull()
            MacTeamLine(g.away, showScore, g.state == 2 && a != null && h != null && a < h)
            MacTeamLine(g.home, showScore, g.state == 2 && a != null && h != null && h < a)
        }
    }
}

@Composable
private fun MacTeamLine(t: SportData.Team, showScore: Boolean, lost: Boolean) {
    val ink = if (lost) Color(0xFF8C8C8C) else Color.White
    Row(Modifier.fillMaxWidth().height(dpx(38)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(12))) {
        TeamLogo(t.logo, t.abbr.ifBlank { t.short }, dpx(30))
        Text(raw = true, text = t.short.ifBlank { t.name }, color = ink, fontSize = spx(17), fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (showScore && !t.score.isNullOrBlank()) Text(raw = true, text = t.score, color = ink, fontSize = spx(22), fontWeight = FontWeight.ExtraBold)
    }
}

/** One showcase row: title (with "See all") and wide game tiles. */
@Composable
internal fun GameTileRow(title: String, games: List<SportData.Game>, hub: HubCtx, onMore: (() -> Unit)?) {
    Column {
        HubSectionTitle(title, raw = true, action = if (onMore != null) "See all" else null, onAction = onMore)
        Spacer(Modifier.height(dpx(10)))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(dpx(18)), contentPadding = PaddingValues(vertical = dpx(10))) {
            items(games.take(30), key = { title + it.key }) { g -> GameTile(g, hub, place = title) }
        }
    }
}

/** Soccer and NBA games of the coming week for the top of the sports page (ESPN date range: one request per league). */
internal object SportAhead {
    class Week(val soccer: List<SportData.Game>, val nba: List<SportData.Game>, val football: List<SportData.Game> = emptyList())

    private const val MAX_AGE = 30 * 60_000L
    @Volatile private var last = Week(emptyList(), emptyList())

    /** Week ahead besides soccer: NBA and WNBA, NFL and college football (college basketball has too many games per day). */
    private val AHEAD_OTHER = setOf("NBA", "WNBA", "NFL")

    fun cached(): Week = last

    suspend fun load(): Week = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val tz = General.zone()
        val range = SportData.ymd(0, tz) + "-" + SportData.ymd(7, tz)
        val now = System.currentTimeMillis() / 1000
        val ls = SportData.LEAGUES.filter { SportLeagues.on(it) && it.kind == SportData.KIND_TEAM && (it.sport == "soccer" || it.name in AHEAD_OTHER) }
        val got = kotlinx.coroutines.coroutineScope {
            ls.map { l -> async { l to runCatching { SportData.fetch(l, range, MAX_AGE) }.getOrDefault(emptyList()) } }.awaitAll()
        }
        fun keep(l: List<SportData.Game>) = l.filter { it.state == 1 || (it.state == 0 && it.start > now - 3 * 3600) }.distinctBy { it.key }
        val w = Week(keep(got.filter { it.first.sport == "soccer" }.flatMap { it.second }),
            keep(got.filter { it.first.sport == "basketball" }.flatMap { it.second }),
            keep(got.filter { it.first.sport == "nfl" }.flatMap { it.second }))
        if (w.soccer.isNotEmpty() || w.nba.isNotEmpty() || w.football.isNotEmpty()) last = w
        w
    }
}

/** Pure: "1d428a" / "#1D428A" → ARGB, null when missing or not a color. */
internal fun teamArgb(hex: String?): Int? {
    val h = hex?.trim()?.removePrefix("#") ?: return null
    if (h.length != 6) return null
    return h.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
}

private val tintCache = java.util.concurrent.ConcurrentHashMap<String, androidx.compose.ui.graphics.Brush>()

/** Away color at the left edge and home color at the right edge, both deep and soft; null without team colors. */
private fun teamTint(g: SportData.Game): androidx.compose.ui.graphics.Brush? {
    if (g.solo) return null
    val a = teamArgb(g.away.color); val h = teamArgb(g.home.color)
    if (a == null && h == null) return null
    return tintCache.getOrPut(g.away.color + "|" + g.home.color) {
        val ca = a?.let { Color(it).copy(alpha = 0.42f) } ?: Color.Transparent
        val ch = h?.let { Color(it).copy(alpha = 0.42f) } ?: Color.Transparent
        androidx.compose.ui.graphics.Brush.horizontalGradient(0f to ca, 0.45f to Color.Transparent, 0.55f to Color.Transparent, 1f to ch)
    }
}

/**
 * Home "Live Now" card of the website (look.css .lmlive): small and flat. LIVE and the clock in red on top, one line per
 * team (logo, name, score), league and network at the bottom. About a third of the matchup tile's area, so more games
 * fit and the row draws less while scrolling.
 */
@Composable
internal fun WebLiveCard(g: SportData.Game, modifier: Modifier = Modifier, place: String = "home-live", fill: Boolean = false, onClick: () -> Unit) {
    val fkey = "$place:game:" + g.key
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) focusScale(1.05f) else 1f, FocusMotion, label = "weblive")
    val shape = RoundedCornerShape(dpx(12))
    val live = g.state == 1
    Column(
        (if (fill) modifier else modifier.width(dpx(292))).height(dpx(184)).graphicsLayer { scaleX = sc; scaleY = sc }.clip(shape)
            .background(if (f) Color(0xFF1C1C1F) else Color(0xFF0F0F11))
            .border(if (f) 2.5.dp else 1.dp, if (f) Color.White else Color(0x17FFFFFF), shape)
            .onFocusChanged { f = it.isFocused }
            .trackFocus()
            .restoreFocus(fkey)
            .clickable { SportSession.lastTile = fkey; onClick() }
            .padding(horizontal = dpx(16), vertical = dpx(14)),
        verticalArrangement = Arrangement.spacedBy(dpx(8))
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(7))) {
            if (live) Box(Modifier.size(dpx(7)).clip(RoundedCornerShape(50)).background(Color(0xFFE50914)))
            val clock = g.detail.takeIf { it.isNotBlank() }
            Text(raw = true, text = if (live) "LIVE" + (clock?.let { " · $it" } ?: "") else (clock ?: SportShowcase.time(g.start)),
                color = if (live) Color(0xFFFF4D55) else Color(0xB3FFFFFF), fontSize = spx(13), fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.6.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val showScore = g.state != 0 && !SportPrefs.hideScores
        if (g.solo) Text(raw = true, text = g.title.ifBlank { g.league }, color = Color.White, fontSize = spx(16), fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        else listOf(g.away, g.home).forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(10))) {
                TeamLogo(t.logo, t.abbr.ifBlank { t.short }, dpx(32))
                Text(raw = true, text = t.short.ifBlank { t.name }, color = Color.White, fontSize = spx(19), fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (showScore && !t.score.isNullOrBlank()) Text(raw = true, text = t.score!!, color = Color.White, fontSize = spx(19), fontWeight = FontWeight.ExtraBold, maxLines = 1)
            }
        }
        Spacer(Modifier.weight(1f))
        val net = g.nets.take(2).joinToString(", ").ifBlank { g.tv }
        Text(raw = true, text = g.league + (if (net.isNotBlank()) " · $net" else ""), color = Color(0x6BFFFFFF), fontSize = spx(12),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
