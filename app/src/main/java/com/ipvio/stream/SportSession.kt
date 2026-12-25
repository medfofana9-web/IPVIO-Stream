package com.ipvio.stream

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Fof TV: a game started from the sports area. Knows the channels that can carry each live game, so the player can
 *  - move to the next channel by itself when a stream does not start (failover),
 *  - switch between live games with Up/Down instead of channel numbers,
 *  - show a brief game-switching ticker.
 * Channels that started fine are remembered as "verified".
 */
object SportSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var discoverJob: kotlinx.coroutines.Job? = null

    /** Game keys in Up/Down order. */
    @Volatile private var order: List<String> = emptyList()
    private val cands = ConcurrentHashMap<String, List<Item>>()
    private val pick = ConcurrentHashMap<String, Item>()
    private val gameOfCh = ConcurrentHashMap<String, String>()
    private val failed = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    /** Automatic feed changes per game since it was started or a feed was picked by hand (bounded, see [MAX_AUTO]). */
    private val autoTries = ConcurrentHashMap<String, Int>()
    /** At most this many other same-game feeds are tried by themselves; then the player says so and the picker stays. */
    const val MAX_AUTO = 4

    /** Counts up when the game list changes (overlays recompose). */
    var version by mutableIntStateOf(0)
        private set
    /** Channel shown in the player right now (set by the player), null outside the player. */
    var watching by mutableStateOf<String?>(null)
    /** Player controls or a menu are open: the overlays step aside. */
    var busy by mutableStateOf(false)
    /** Last switch time: the ticker shows for a few seconds after a switch. */
    var switchedAt by mutableStateOf(0L)

    @Volatile private var app: Context? = null
    fun init(c: Context) { app = c.applicationContext }
    fun appCtx(): Context? = app

    private var okSet: MutableSet<String>? = null
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("fof_sport_ok", Context.MODE_PRIVATE)
    private fun ok(c: Context): MutableSet<String> =
        okSet ?: (prefs(c).getStringSet("ids", emptySet())?.toMutableSet() ?: HashSet()).also { okSet = it }

    /** Channel started a picture before: shown as "verified" on the Watch Live page. */
    fun isVerified(c: Context, chId: String) = chId in ok(c)

    /** The player had a picture on this channel. */
    fun started(c: Context, chId: String) {
        if (!owns(chId)) return
        failed.remove(chId)
        val s = ok(c)
        if (s.add(chId)) prefs(c).edit().putStringSet("ids", HashSet(s)).apply()
    }

    @Volatile private var startedAt = 0L
    /** A session older than 6 hours is over (the games have ended). */
    /** Game tile pressed last (focus key); taken over by [start], so Back from the player lands on that tile. */
    @Volatile var lastTile: String? = null
    @Volatile var returnKey: String? = null

    fun owns(chId: String?) = chId != null && System.currentTimeMillis() - startedAt < 6 * 3600_000L && gameOfCh.containsKey(chId)

    /** Ends the session (a channel outside it was started). */
    @Volatile private var initialGame: SportData.Game? = null
    fun attach(id: String?, channels: List<Item>) {
        val key = id?.let { gameOfCh[it] } ?: return
        val merged = (cands[key].orEmpty() + channels).distinctBy { it.url }
        cands[key] = merged
        channels.forEach { gameOfCh[it.id] = key }
    }
    fun rejected(id: String) = id in failed
    /** The channel was started for a game that has not begun: a failure now says nothing about the feed at the start. */
    fun beforeStart(id: String?): Boolean = owns(id) && game(id)?.let { Pregame.notBegun(it) } == true
    fun stop() { initialGame = null; discoverJob?.cancel(); returnKey = null; order = emptyList(); cands.clear(); pick.clear(); gameOfCh.clear(); failed.clear(); autoTries.clear() }

    /** Starts a session for [g] with its [first] channels; other live games are added in the background. */
    fun start(g: SportData.Game, first: List<Item>, live: List<Item>) {
        discoverJob?.cancel()
        // Channels that worked before go first (same reason order otherwise)
        // Order from SportWatch.channels: how surely a feed shows the game, then how well it played here
        initialGame = g
        val sorted = first
        startedAt = System.currentTimeMillis()
        returnKey = lastTile ?: "game:" + g.key
        lastTile = null
        order = listOf(g.key)
        cands.clear(); pick.clear(); gameOfCh.clear(); failed.clear(); autoTries.clear()
        cands[g.key] = sorted
        sorted.firstOrNull()?.let { pick[g.key] = it }
        sorted.forEach { gameOfCh.putIfAbsent(it.id, g.key) }
        switchedAt = System.currentTimeMillis()
        version++
        discoverJob = scope.launch {
            try {
                addLiveGames(g, live, sorted)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app?.let { AutoReport.issue(it, "sports", "game switching lookup failed: " + e.javaClass.simpleName) }
            }
        }
    }

    /** First channel to play for the game, verified channels first. */
    fun firstChannel(): Item? = order.firstOrNull()?.let { pick[it] }

    private suspend fun addLiveGames(start: SportData.Game, live: List<Item>, first: List<Item>) {
        runCatching { SportWatch.prewarm(live) }
        val others = SportFeed.latest.values.filter { it.state == 1 && it.key != start.key }
            .sortedWith(compareBy({ it.league }, { it.start })).take(30)
        val known = (first + SportWatch.channels(SportFeed.latest[start.key] ?: start, live)).distinctBy { it.url }
        val usedIds = known.mapTo(HashSet()) { it.id }
        val usedUrls = known.mapTo(HashSet()) { it.url }
        val feeds = LinkedHashMap<String, List<Item>>()
        for (game in others) {
            val channels = SportWatch.channels(game, live).filter { it.id !in usedIds && it.url !in usedUrls }
            if (channels.isEmpty()) continue
            channels.forEach { usedIds.add(it.id); usedUrls.add(it.url) }
            feeds[game.key] = channels
        }
        kotlinx.coroutines.withContext(Dispatchers.Main) {
            cands[start.key] = known
            known.forEach { gameOfCh.putIfAbsent(it.id, start.key) }
            for ((key, channels) in feeds) {
                cands[key] = channels
                pick.putIfAbsent(key, channels.first())
                channels.forEach { gameOfCh.putIfAbsent(it.id, key) }
            }
            order = listOf(start.key) + feeds.keys
            version++
        }
        val context = app ?: return
        val found = kotlinx.coroutines.withTimeoutOrNull(8_000L) { SportAddons.find(context, start) }.orEmpty()
        if (found.isEmpty()) return
        kotlinx.coroutines.withContext(Dispatchers.Main) {
            val existing = cands[start.key] ?: return@withContext
            val used = cands.values.flatten().mapTo(HashSet()) { it.url }
            val extra = found.filter { !gameOfCh.containsKey(it.id) && used.add(it.url) }
            if (extra.isNotEmpty()) {
                cands[start.key] = existing + extra
                extra.forEach { gameOfCh[it.id] = start.key }
                version++
            }
        }
    }

    /** Up/Down list: one channel per live game. */
    fun zapList(): List<Item> = order.mapNotNull { pick[it] }

    /** Anchor remote navigation to the selected game even when its current feed failed. */
    fun adjacent(chId: String, direction: Int): Item? {
        val gameKey = gameOfCh[chId] ?: return null
        val games = order.filter { pick.containsKey(it) }
        val index = games.indexOf(gameKey)
        if (index < 0 || games.size < 2) return null
        return pick[games[Math.floorMod(index + direction, games.size)]]
    }

    fun retry(chId: String) {
        val gameKey = gameOfCh[chId] ?: return
        cands[gameKey].orEmpty().forEach { failed.remove(it.id) }
        autoTries.remove(gameKey)
    }

    fun game(chId: String?): SportData.Game? = chId?.let { gameOfCh[it] }?.let { key -> SportFeed.latest[key] ?: initialGame?.takeIf { it.key == key } }

    fun games(): List<SportData.Game> = order.mapNotNull { SportFeed.latest[it] }

    fun channelOf(g: SportData.Game): Item? = pick[g.key]

    /** Every stream found for the game that [chId] belongs to (channels that worked before first). */
    fun streams(chId: String?): List<Item> = chId?.let { gameOfCh[it] }?.let { cands[it] }.orEmpty()
        .filter { it.id !in failed && (it.id == chId || !DeadLinks.isDead(it.url)) }
        .distinctBy { it.url }

    /** [ch] becomes the game's stream: Up/Down and the ticker come back to it. */
    fun choose(ch: Item) { gameOfCh[ch.id]?.let { k -> pick[k] = ch; failed.remove(ch.id); autoTries.remove(k) } }

    fun markFailure(id: String) = failed.add(id)

    /** Next channel for the same game after [chId] did not start; null when none is left. */
    fun next(chId: String): Item? {
        val k = gameOfCh[chId] ?: return null
        failed.add(chId)
        // Only feeds of this same game are ever tried (never another game), and only a few in a row
        if ((autoTries[k] ?: 0) >= MAX_AUTO) return null
        val n = pickAfter(k, chId)
        if (n == null) return null
        autoTries[k] = (autoTries[k] ?: 0) + 1
        pick[k] = n
        return n
    }

    /** The feed [next] would try after [chId], without marking anything (for a probe while [chId] is still opening). */
    fun peekNext(chId: String): Item? {
        val k = gameOfCh[chId] ?: return null
        if ((autoTries[k] ?: 0) >= MAX_AUTO) return null
        return pickAfter(k, chId)
    }

    /** First usable feed of game [k] other than [chId] (same order and checks as always), or null. No side effects. */
    private fun pickAfter(k: String, chId: String): Item? {
        val failedUrl = cands[k]?.firstOrNull { it.id == chId }?.url
        val g = SportFeed.latest[k] ?: return null
        if (g.state != 1 && !Pregame.open(g)) return null
        // Before the start a channel is judged by its guide at the start, not by what it shows now
        val at = if (g.state == 1) System.currentTimeMillis() / 1000 else maxOf(g.start, System.currentTimeMillis() / 1000)
        val health = SportHealth.snapshot(app)
        val now = System.currentTimeMillis()
        // Preserve the matcher's order within each tier, even for late arrivals.
        return cands[k]?.sortedBy { ch ->
            val cooling = health[SportHealth.key(g.league, ch.id)]?.cooling(now) == true
            (if (ch.id.startsWith("addonlive:")) 2 else 0) + (if (cooling) 1 else 0)
        }?.firstOrNull { ch ->
            if (ch.id in failed || ch.id == chId || ch.url == failedUrl || DeadLinks.isDead(ch.url)) false
            else {
                val fresh = SportFresh.apply(listOf(ch)).firstOrNull() ?: ch
                val guide = runCatching { SportGuard.entryAt(Xmltv.forChannel(fresh.tvgId), at) }.getOrNull()
                val title = fresh.title
                val verdict = SportGuard.check(title, guide) { SportWatch.showMatches(g, it) }
                !SportGuard.wrongLeague(title, g.league) &&
                    !SportGuard.inactive(title) &&
                    (verdict == SportGuard.Verdict.OK || (verdict == SportGuard.Verdict.GUIDE_INACTIVE && SportWatch.showMatches(g, title))) &&
                    (SportWatch.showMatches(g, title) && SportData.dateFits(g, title) ||
                        guide != null && (SportWatch.showMatches(g, guide.title) || SportWatch.showMatches(g, guide.desc)))
            }
        }
    }
}


internal fun teamColor(t: SportData.Team): Color = runCatching {
    val h = t.color?.removePrefix("#") ?: return Color(0xFF2A2A30)
    if (h.length != 6) Color(0xFF2A2A30) else Color(("FF$h").toLong(16))
}.getOrDefault(Color(0xFF2A2A30))

/**
 * Score bug (top right) for the game on screen, and a ticker of the other live games for a few seconds after a switch.
 * Shown above the player; takes no focus.
 */
@Composable
fun BoxScope.SportPlayerOverlay() {
    SportPrefs.init(androidx.compose.ui.platform.LocalContext.current)
    val ch = SportSession.watching ?: return
    @Suppress("UNUSED_VARIABLE") val v = SportSession.version
    val g = SportSession.game(ch) ?: return
    // Refresh the scores used by the game-switching ticker while the Sports page is closed:
    // every 12 s during the game, else every 30 s
    val gameKey = g.key
    LaunchedEffect(gameKey) {
        while (true) {
            val cur = SportFeed.latest[gameKey] ?: g
            val l = SportData.league(cur.league)
            if (l != null) {
                val fresh = runCatching {
                    if (l.kind == SportData.KIND_TEAM) SportData.fetch(l, SportData.ymd(0, General.zone(), cur.start * 1000), 8_000)
                    else SportData.fetchCurrent(l, 8_000)
                }.getOrNull()
                if (!fresh.isNullOrEmpty()) SportFeed.put(fresh)
            }
            delay(if ((SportFeed.latest[gameKey] ?: cur).state == 1) 4_000L else 30_000L)
        }
    }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(SportSession.switchedAt) { tick++; delay(7000); tick++ }
    val showTicker = System.currentTimeMillis() - SportSession.switchedAt < 7000 && !SportSession.busy
    if (showTicker && tick >= 0) {
        val games = SportSession.games()
        if (games.size > 1) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 34.dp, vertical = 24.dp)) {
            Ticker(games, g.key)
        }
    }
}

@Composable
private fun Ticker(games: List<SportData.Game>, current: String) {
    // Game switcher (Option A): five games across the bottom in team colors with score, clock and channel. The one
    // playing is marked; the games Up and Down land on are labeled, so switching is never a guess.
    val shape = RoundedCornerShape(18.dp)
    val i = games.indexOfFirst { it.key == current }.coerceAtLeast(0)
    val n = games.size
    fun at(d: Int) = games[((i + d) % n + n) % n]
    val shown = if (n >= 5) listOf(-2, -1, 0, 1, 2) else if (n >= 3) listOf(-1, 0, 1) else listOf(0, 1)
    Column(Modifier.fillMaxWidth().clip(shape).background(Color(0xEE0B0E16)).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(raw = true, text = "Live games  ·  ▲ Up / ▼ Down switches", color = Color(0xFFAAAAAA), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            shown.forEach { d ->
                val g = at(d)
                val label = when (d) { 0 -> "NOW PLAYING"; -1 -> "▲ UP"; 1 -> "▼ DOWN"; else -> null }
                val on = d == 0
                val cs = RoundedCornerShape(14.dp)
                Column(Modifier.weight(1f).clip(cs).background(Color(0xFF12161F))
                    .border(if (on) 3.dp else 0.dp, if (on) Color.White else Color.Transparent, cs)) {
                    if (label != null) Text(raw = true, text = label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp,
                        modifier = Modifier.fillMaxWidth().background(if (on) Color(0xFFE50914) else Color(0x66000000)).padding(horizontal = 12.dp, vertical = 4.dp))
                    if (g.solo) Text(raw = true, text = g.title.ifBlank { g.league }, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                        modifier = Modifier.padding(12.dp))
                    else for (t in listOf(g.away, g.home)) Row(
                        Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(teamColor(t), teamColor(t).copy(alpha = 0.5f))))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TeamLogo(t.logo, t.abbr, 24.dp)
                        Text(raw = true, text = t.abbr.ifBlank { t.short }, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                        if (g.state != 0 && !SportPrefs.hideScores) Text(raw = true, text = t.score.orEmpty(), color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    val net = g.tv.ifBlank { g.nets.joinToString(" · ") }
                    Text(raw = true, text = listOf(g.detail, net).filter { it.isNotBlank() }.joinToString("  ·  "), color = Color(0xFFCCCCCC), fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
        }
    }
}

/** Other streams of the game being watched; OK switches, Back closes. */
@Composable
fun GameStreamPicker(title: String, streams: List<Item>, currentId: String?, onWeb: (String) -> Unit, onPick: (Item) -> Unit, onWrongGame: () -> Unit, onClose: () -> Unit, loading: Boolean = false) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.ui.window.Popup(
        alignment = Alignment.CenterEnd, onDismissRequest = onClose,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true)
    ) {
        val fr = remember { androidx.compose.ui.focus.FocusRequester() }
        LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
        val game = SportSession.game(currentId)
        var refresh by remember { mutableIntStateOf(0) }
        var bite by remember(game?.key, refresh) { mutableStateOf<List<String>?>(null) }
        var extra by remember(game?.key, refresh) { mutableStateOf<List<String>?>(null) }
        val live = game?.takeIf { it.state == 1 && !it.solo }
        LaunchedEffect(live?.key, refresh) {
            if (live != null) bite = runCatching { LiveBackup.sportsBite(live) }.getOrDefault(emptyList())
        }
        LaunchedEffect(live?.key, refresh) {
            if (live != null) extra = runCatching { LiveBackup.find(live) }.getOrDefault(emptyList())
        }
        val start = streams.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier.padding(end = 24.dp).width(490.dp).heightIn(max = 458.dp).clip(shape).background(Color(0xF5101013))
                .border(1.dp, Color(0x33FFFFFF), shape).padding(14.dp)
        ) {
            Text("Sources", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, raw = true, modifier = Modifier.padding(start = 6.dp))
            Text(title, color = Color(0xDDFFFFFF), fontSize = 17.sp, maxLines = 2, raw = true, modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
            OptionRow("Wrong game? Try another source", false, if (streams.isEmpty()) Modifier.focusRequester(fr) else Modifier) { onWrongGame() }
            Text("${streams.size} channels  ·  ${bite.orEmpty().size + extra.orEmpty().size} backups" + if (loading || live != null && (bite == null || extra == null)) "  ·  Searching…" else "", color = Color(0x99FFFFFF), fontSize = 14.sp, raw = true, modifier = Modifier.padding(start = 6.dp, bottom = 10.dp))
            androidx.compose.foundation.lazy.LazyColumn(state = smoothListState()) {
                if (live != null) item {
                    val pending = bite == null || extra == null
                    OptionRow(if (pending) "Checking live backups…" else "Refresh live backups", false, Modifier) {
                        if (!pending) refresh++
                    }
                }
                listOf("SportsBite" to bite, "StreamFree" to extra).forEach { (name, urls) ->
                    urls.orEmpty().distinct().forEachIndexed { index, url ->
                        item { OptionRow(name + " " + (index + 1), false, Modifier) { onWeb(url) } }
                    }
                }
                items(streams.size, key = { "channel:" + it }) { i ->
                    val ch = streams[i]
                    val note = when {
                        ch.id == currentId -> "  ·  playing"
                        SportSession.isVerified(ctx, ch.id) -> "  ·  worked before"
                        else -> ""
                    }
                    OptionRow(ch.title + note, ch.id == currentId,
                        if (i == start) Modifier.focusRequester(fr) else Modifier) { onPick(ch) }
                }
            }
        }
    }
}
