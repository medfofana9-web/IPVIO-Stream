package com.ipvio.stream

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sports overview, split view (Fof TV, Nuvio look): the day's games as team-color cards on the left (Live now, Coming up,
 * Final), the selected game large on the right. A live game plays there muted once you rest on it for a moment
 * (720p at most, its own slim player); OK opens it full screen, other games open their game page.
 */
@Composable
internal fun SportSplit(games0: List<SportData.Game>, hub: HubCtx) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // The lists are sorted once per change of the games (and every 5 minutes), not on every move of the highlight: `sel`
    // changes with each key and recomposes this page, which re-filtered and re-sorted every game each time (#91)
    val tick = System.currentTimeMillis() / 300_000
    val lists by remember(games0, tick) {
        androidx.compose.runtime.derivedStateOf {
            val nowS = System.currentTimeMillis() / 1000
            val all = games0.map { SportFeed.latest[it.key] ?: it }
            listOf(all,
                all.filter { it.state == 1 && !it.solo }.sortedWith(compareBy({ if (SportFavs.isFavGame(it) || SportHubFavs.isFavGame(it)) 0 else 1 }, { it.start })),
                all.filter { it.state == 0 && !it.solo && it.start >= nowS - 3 * 3600 }.sortedBy { it.start }.take(30),
                all.filter { it.state == 2 && !it.solo }.sortedByDescending { it.start }.take(20))
        }
    }
    val (games, liveG, soon, finals) = lists
    var sel by remember { mutableStateOf<SportData.Game?>(null) }
    val listState = rememberLazyListState()
    val returnFocus = remember { FocusRequester() }
    var returnGame by remember { mutableStateOf(HubMemory.returnGame) }
    val returnIndex = liveG.indexOfFirst { it.key == returnGame }
    LaunchedEffect(returnGame, returnIndex) {
        if (returnIndex >= 0) {
            listState.scrollToItem(returnIndex + 1)
            androidx.compose.runtime.withFrameNanos { }
            if (runCatching { returnFocus.requestFocus() }.getOrDefault(false)) {
                HubMemory.returnGame = null
                returnGame = null
            }
        }
    }
    // Pinned channels (ESPN, NBA TV …) at the top of the list; resting on one plays it in the big preview
    val pinVer = SportPins.version
    // Resolved in the background: it scans the whole playlist (it froze the page on the main thread, #71/#73/#75)
    val pins by produceState(SportPins.cached(hub.live, pinVer) ?: SportPins.list(ctx).map { it to null as Item? }, hub.live, pinVer) {
        value = withContext(Dispatchers.Default) { SportPins.resolveAll(ctx, hub.live, pinVer) }
    }
    var selCh by remember { mutableStateOf<Item?>(null) }
    var picking by remember { mutableStateOf(false) }
    val onNow = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    LaunchedEffect(pins) {
        pins.mapNotNull { it.second }.forEach { ch ->
            runCatching { Epg.current(withContext(Dispatchers.IO) { Epg.now(ch) }) }.getOrNull()?.let { onNow[ch.id] = it.title }
        }
    }
    val shown = sel?.let { SportFeed.latest[it.key] ?: it } ?: liveG.firstOrNull() ?: soon.firstOrNull() ?: finals.firstOrNull()
    var preview by remember { mutableStateOf<Item?>(null) }
    var previewFeeds by remember(shown?.key, selCh?.id) { mutableStateOf(emptyList<Item>()) }
    var opening by remember { mutableStateOf(false) }
    val pageOpen = hub.nav.stack.isNotEmpty()
    LaunchedEffect(shown?.key, shown?.state, selCh?.id, opening, pageOpen) {
        preview = null
        if (opening || pageOpen) return@LaunchedEffect
        selCh?.let { delay(900); preview = it; return@LaunchedEffect }
        val g = shown ?: return@LaunchedEffect
        if (g.state != 1) return@LaunchedEffect
        delay(1_200)
        previewFeeds = withContext(Dispatchers.Default) { SportWatch.channels(g, hub.live) }
        preview = previewFeeds.firstOrNull()
    }
    fun open(g: SportData.Game, chooseSource: Boolean = false) {
        if (opening) return
        val playing = preview
        val feeds = if (shown?.key == g.key && selCh == null && playing != null) {
            listOf(playing) + previewFeeds.filter { it.id != playing.id }
        } else emptyList()
        opening = true
        preview = null
        scope.launch {
            // Allow the preview composition to dispose its player before opening live playback.
            if (playing != null) delay(250)
            try {
                when {
                    g.state != 1 -> hub.open(g)
                    chooseSource -> hub.nav.open(HubPage.Watch(g))
                    else -> {
                        HubMemory.returnGame = g.key
                        hub.watch(g, feeds)?.join()
                    }
                }
            } finally {
                opening = false
            }
        }
    }
    LaunchedEffect(shown?.key, selCh?.id) {
        val pc = selCh
        if (pc != null) AppGlow.set(pinColor(pc.title), pinColor(pc.title))
        else shown?.let { AppGlow.set(splitColor(it.home), splitColor(it.away)) }
    }
    // The channel index is built as soon as the page opens, so the sources list and the preview come up at once
    LaunchedEffect(hub.live) { withContext(Dispatchers.Default) { runCatching { SportWatch.prewarm(hub.live) } } }
    if (games.isEmpty()) { HubLoading("Loading games…"); return }
    Row(Modifier.fillMaxSize().padding(start = DS.PageX, end = DS.PageX, top = dpx(8)), horizontalArrangement = Arrangement.spacedBy(dpx(26))) {
        LazyColumn(Modifier.width(dpx(560)).fillMaxHeight(), state = listState, verticalArrangement = Arrangement.spacedBy(dpx(12)), contentPadding = PaddingValues(top = dpx(4), bottom = dpx(60))) {
            fun section(key: String, title: String, l: List<SportData.Game>, dot: Boolean) {
                if (l.isEmpty()) return
                item(key = "h_$key") {
                    Row(Modifier.padding(top = dpx(8), bottom = dpx(2)), verticalAlignment = Alignment.CenterVertically) {
                        if (dot) { Box(Modifier.size(dpx(10)).clip(RoundedCornerShape(50)).background(Color(0xFFE50914))); Spacer(Modifier.width(dpx(8))) }
                        Text(raw = true, text = title, color = Color.White, fontSize = spx(18), fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                        Spacer(Modifier.weight(1f))
                        Text(raw = true, text = "${l.size} " + if (l.size == 1) "game" else "games", color = Color(0xFF9A9A9A), fontSize = spx(14))
                    }
                }
                items(l, key = { key + "|" + it.key }) { g ->
                    SplitGameCard(SportFeed.latest[g.key] ?: g, modifier = if (key == "live" && returnGame == g.key) Modifier.focusRequester(returnFocus) else Modifier, playing = preview != null && shown?.key == g.key,
                        onFocus = { sel = g; selCh = null }, onLong = { open(g, chooseSource = true) }) { open(g) }
                }
            }
            section("live", "LIVE NOW", liveG, true)
            item(key = "pins_h") {
                Text(raw = true, text = "YOUR CHANNELS", color = Color.White, fontSize = spx(18), fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                    modifier = Modifier.padding(top = dpx(8), bottom = dpx(2)))
            }
            items(pins, key = { "pin|" + it.first }) { (pin, ch) ->
                PinTile(SportPins.label(pin, ch), ch, ch?.let { onNow[it.id] }, playing = preview != null && preview?.id == ch?.id && selCh != null,
                    onFocus = { selCh = ch; if (ch == null) preview = null },
                    onLong = { SportPins.remove(ctx, pin) }) {
                    if (ch != null) { preview = null; val all = pins.mapNotNull { it.second }; scope.launch { delay(250); hub.play(ch, all) } }
                }
            }
            item(key = "pins_add") { PinAdd { picking = true } }
            section("soon", "COMING UP", soon, false)
            section("final", "FINAL", finals, false)
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(dpx(14))) {
            val g = shown
            val pc = selCh
            if (pc != null) {
                PinPanel(pc, onNow[pc.id], preview) { preview = null }
                return@Column
            }
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(dpx(16))).background(Color(0xFF0C1018))) {
                if (g != null) {
                    // Behind the video (and instead of it when nothing plays): the two team colors with their logos
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).fillMaxHeight().background(Brush.verticalGradient(listOf(splitColor(g.away), Color(0xFF0C1018)))), contentAlignment = Alignment.Center) {
                            TeamLogo(g.away.logo, g.away.abbr, dpx(150))
                        }
                        Box(Modifier.weight(1f).fillMaxHeight().background(Brush.verticalGradient(listOf(splitColor(g.home), Color(0xFF0C1018)))), contentAlignment = Alignment.Center) {
                            TeamLogo(g.home.logo, g.home.abbr, dpx(150))
                        }
                    }
                    preview?.let { ch -> androidx.compose.runtime.key(ch.id) { SecondStream(ch, split = true, audioOn = false, modifier = Modifier.fillMaxSize()) { preview = null } } }
                    // Score line on the picture
                    Row(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000))))
                            .padding(start = dpx(26), end = dpx(26), top = dpx(60), bottom = dpx(20)),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column(Modifier.weight(1f)) {
                            for (t in listOf(g.away, g.home)) Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(raw = true, text = t.short.ifBlank { t.name }, color = Color.White, fontSize = spx(32), fontWeight = FontWeight.ExtraBold, maxLines = 1)
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(raw = true, text = whenText(g), color = Color.White, fontSize = spx(24), fontWeight = FontWeight.Bold)
                            if (g.note.isNotBlank()) Text(raw = true, text = g.note, color = Color(0xFFCCCCCC), fontSize = spx(16), maxLines = 1)
                        }
                    }
                }
            }
            if (g != null) Row(horizontalArrangement = Arrangement.spacedBy(dpx(14))) {
                InfoPanel("GAME", listOf(g.league, g.venue, g.away.name + " at " + g.home.name).filter { it.isNotBlank() }.joinToString(" · "), Modifier.weight(1f))
                InfoPanel("WATCHING ON", (preview?.title ?: g.tv.ifBlank { g.nets.joinToString(" · ") }).ifBlank { "Finding a channel…" } +
                    if (g.state == 1) "\nOK: watch live · hold OK: choose a channel" else "\nOK: game page", Modifier.width(dpx(300)))
            }
        }
    }
    if (picking) PinPicker(hub.live, { picking = false }) { SportPins.add(ctx, it); picking = false }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun SplitGameCard(g: SportData.Game, modifier: Modifier, playing: Boolean, onFocus: () -> Unit, onLong: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(dpx(14))
    Row(
        modifier.fillMaxWidth().height(dpx(96)).clip(shape).background(Color(0xFF141A26))
            .border(3.dp, if (f) Color(0xFF5AA0FF) else Color.Transparent, shape)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .trackFocus()
            .combinedClickable(onClick = onClick, onLongClick = onLong)
    ) {
        Box(Modifier.width(dpx(52)).fillMaxHeight().background(Color(0xFF0D1119)), contentAlignment = Alignment.Center) {
            TeamLogo(SportData.leagueOf(g)?.let { SportData.leagueLogos[it.path] }, g.league, dpx(30))
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            for (t in listOf(g.away, g.home)) Row(
                Modifier.weight(1f).fillMaxWidth().background(splitColor(t).copy(alpha = 0.15f)).padding(horizontal = dpx(12)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TeamLogo(t.logo, t.abbr, dpx(28))
                Spacer(Modifier.width(dpx(10)))
                Column(Modifier.weight(1f)) {
                    Text(raw = true, text = t.short.ifBlank { t.name }, color = Color.White, fontSize = spx(22), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Column(Modifier.width(dpx(140)).fillMaxHeight().background(Color(0xFF10151F)).padding(horizontal = dpx(12)), verticalArrangement = Arrangement.Center) {
            when {
                playing -> Text(raw = true, text = "▶ PLAYING", color = Color(0xFF8FBAFF), fontSize = spx(11), fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.border(1.5.dp, Color(0xFF5AA0FF), RoundedCornerShape(dpx(4))).padding(horizontal = dpx(5), vertical = dpx(1)))
                g.state == 1 -> LiveChip()
            }
            if (g.state != 1) Text(raw = true, text = whenText(g), color = Color.White, fontSize = spx(17), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = dpx(4)))
            val net = g.tv.ifBlank { g.nets.joinToString(" · ") }
            if (net.isNotBlank()) Text(raw = true, text = net, color = Color(0xFF9A9A9A), fontSize = spx(12), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LiveChip() {
    Text(raw = true, text = "● LIVE", color = Color.White, fontSize = spx(11), fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.clip(RoundedCornerShape(dpx(4))).background(Color(0xFFE50914)).padding(horizontal = dpx(6), vertical = dpx(1)))
}

@Composable
private fun InfoPanel(title: String, body: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(dpx(14))).background(Color(0xFF141A26)).padding(horizontal = dpx(18), vertical = dpx(14))) {
        Text(raw = true, text = title, color = Color(0xFF9A9A9A), fontSize = spx(13), fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Spacer(Modifier.height(dpx(6)))
        Text(raw = true, text = body, color = Color.White, fontSize = spx(16), maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

private fun whenText(g: SportData.Game): String = when {
    g.state == 1 -> g.detail.ifBlank { "Live" }
    g.state == 2 -> "Final"
    statusKind(g) == 3 || statusKind(g) == 4 -> statusText(g)
    else -> SportShowcase.time(g.start)
}

/** ESPN team color ("0b6e7f"), darkened a little so white text stays readable; grey when unknown. */
private fun splitColor(t: SportData.Team): Color = runCatching {
    val v = t.color!!.removePrefix("#").toLong(16)
    val c = Color((0xFF000000 or v).toInt())
    Color(c.red * 0.8f, c.green * 0.8f, c.blue * 0.8f)
}.getOrDefault(Color(0xFF2A3142))

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun PinTile(name: String, ch: Item?, now: String?, playing: Boolean, onFocus: () -> Unit, onLong: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(dpx(14))
    Row(
        Modifier.fillMaxWidth().height(dpx(82)).clip(shape).background(Color(0xFF141A26))
            .border(3.dp, if (f) Color.White else Color.Transparent, shape)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .trackFocus()
            .combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(dpx(12)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(14))
    ) {
        Box(Modifier.width(dpx(96)).fillMaxHeight().clip(RoundedCornerShape(dpx(9))).background(pinColor(name)), contentAlignment = Alignment.Center) {
            if (ch?.logo.isNullOrBlank()) Text(raw = true, text = name.uppercase(), color = Color.White, fontSize = spx(17), fontWeight = FontWeight.Black, maxLines = 1)
            else TeamLogo(ch?.logo, name.take(4), dpx(48))
        }
        Column(Modifier.weight(1f)) {
            Text(raw = true, text = name, color = Color.White, fontSize = spx(20), fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = when { ch == null -> "Not in your playlist · hold OK to unpin"; now != null -> "● $now"; else -> ch.title }
            Text(raw = true, text = sub, color = if (now != null && ch != null) Color(0xFFCCCCCC) else Color(0xFF9A9A9A), fontSize = spx(14), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (playing) Text(raw = true, text = "▶ PLAYING", color = Color(0xFF8FBAFF), fontSize = spx(11), fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.border(1.5.dp, Color(0xFF5AA0FF), RoundedCornerShape(dpx(4))).padding(horizontal = dpx(5), vertical = dpx(1)))
    }
}

@Composable
private fun PinAdd(onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(dpx(12))
    Box(
        Modifier.fillMaxWidth().height(dpx(48)).clip(shape).background(if (f) Color.White else Color(0x0FFFFFFF))
            .onFocusChanged { f = it.isFocused }.trackFocus().clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(raw = true, text = "+ Pin a channel", color = if (f) Color.Black else Color(0xFFAAAAAA), fontSize = spx(16), fontWeight = FontWeight.SemiBold) }
}

private fun pinColor(name: String): Color = when {
    name.contains("espn", true) -> Color(0xFFC8102E)
    name.contains("nba", true) -> Color(0xFF1D428A)
    name.contains("nfl", true) -> Color(0xFF013369)
    name.contains("tnt", true) || name.contains("tbs", true) -> Color(0xFF2A2A30)
    name.contains("fox", true) -> Color(0xFF003F7D)
    else -> Color(0xFF2A3142)
}

/** Big panel for a pinned channel: its picture once the highlight rests on it, what is on, how to start it. */
@Composable
private fun PinPanel(ch: Item, now: String?, preview: Item?, onEnd: () -> Unit) {
    val name = SportPins.base(ch.title).uppercase()
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(dpx(16)))
        .background(Brush.linearGradient(listOf(pinColor(ch.title), Color(0xFF0C1018))))) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { TeamLogo(ch.logo, name.take(4), dpx(160)) }
        if (preview?.id == ch.id) androidx.compose.runtime.key(ch.id) { SecondStream(ch, split = true, audioOn = false, modifier = Modifier.fillMaxSize()) { onEnd() } }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000))))
                .padding(start = dpx(26), end = dpx(26), top = dpx(60), bottom = dpx(20))
        ) {
            Text(raw = true, text = "Pinned channel", color = Color(0xFFDDDDDD), fontSize = spx(18))
            Text(raw = true, text = ch.title, color = Color.White, fontSize = spx(40), fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (now != null) Row(verticalAlignment = Alignment.CenterVertically) { LiveChip(); Spacer(Modifier.width(dpx(10))); Text(raw = true, text = now, color = Color.White, fontSize = spx(20), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    InfoPanel("PINNED", "OK: watch full screen · hold OK: unpin", Modifier.fillMaxWidth())
}

/** Choose a channel to pin (sports channels first, all channels if the playlist has none). */
@Composable
private fun PinPicker(live: List<Item>, onClose: () -> Unit, onPick: (Item) -> Unit) {
    val pool = remember(live) { live.filter { SportLogic.isSportChannel(it) }.ifEmpty { live } }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.clip(RoundedCornerShape(dpx(16))).background(Color(0xFF10141C)).padding(dpx(16)),
            verticalArrangement = Arrangement.spacedBy(dpx(8))
        ) {
            Text(raw = true, text = "Pin a channel", color = Color.White, fontSize = spx(22), fontWeight = FontWeight.Bold)
            LazyColumn(Modifier.height(dpx(460)).width(dpx(560)), verticalArrangement = Arrangement.spacedBy(dpx(4))) {
                items(pool.size) { i ->
                    val c = pool[i]
                    FRow({ onPick(c) }, req = if (i == 0) first else null) {
                        TeamLogo(c.logo, c.title.take(2), dpx(30))
                        Text(raw = true, text = c.title, color = Color.White, fontSize = spx(16), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
