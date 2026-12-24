package com.ipvio.stream

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Brand-like text color per service on its page and tile (TMDB provider id → color). */
internal val SERVICE_COLORS = mapOf(8 to Color(0xFFE85D67), 9 to Color(0xFF64C9E9), 350 to Color(0xFFE4E2EB), 337 to Color(0xFF87A8FA),
    1899 to Color(0xFFB8A5F5), 15 to Color(0xFF79DCA5), 531 to Color(0xFF8FAEFB), 386 to Color(0xFFF0CF82), 43 to Color(0xFFD8E4EF))

/**
 * A streaming service's page, Netflix-style (Med, 24 Dec 2026): Trending Now, Top 10 movies and series with their rank, New,
 * Popular, Critically Acclaimed and genre rows, all from the service's US subscription catalog ([ServiceHubLogic]). Each row
 * loads when it comes into view and is left out when TMDB has nothing for it. Titles open their page like everywhere else.
 */
@Composable
fun ServiceHubScreen(service: TmdbExtra.Service, onOpen: (Item) -> Unit, onBrowse: (BrowseReq) -> Unit, onBack: () -> Unit) {
    BackHandler { onBack() }
    val shelves = remember(service.id) {
        val day = java.time.LocalDate.now()
        ServiceHubLogic.shelves(service.name, day.toString(), day.minusYears(1).toString())
    }
    val first = remember { FocusRequester() }
    val list = rememberLazyListState()
    val tint = SERVICE_COLORS[service.id] ?: Color.White
    LazyColumn(Modifier.fillMaxSize().background(Bg), state = list, contentPadding = PaddingValues(bottom = dpx(80))) {
        item(key = "head") {
            Box(Modifier.fillMaxWidth().height(dpx(230))
                .background(Brush.verticalGradient(0f to tint.copy(alpha = 0.22f), 1f to Color.Transparent))) {
                Column(Modifier.align(Alignment.BottomStart).padding(start = RowPadX, bottom = dpx(18)), verticalArrangement = Arrangement.spacedBy(dpx(6))) {
                    Text(raw = true, text = service.name, color = tint, fontSize = spx(76), fontWeight = FontWeight.ExtraBold, letterSpacing = (-2.5).sp, maxLines = 1)
                    Text(raw = true, text = "Popular on " + service.name + " in the US · availability from TMDB / JustWatch", color = Muted, fontSize = spx(16), maxLines = 1)
                }
            }
        }
        shelves.forEachIndexed { idx, shelf ->
            item(key = shelf.key) { ServiceShelfRow(service, shelf, if (idx == 0) first else null, onOpen, onBrowse) }
        }
    }
    // The first row's first card takes the focus as soon as it is there
    LaunchedEffect(service.id) {
        repeat(80) { if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; delay(100) }
    }
}

@Composable
private fun ServiceShelfRow(service: TmdbExtra.Service, shelf: ServiceHubLogic.Shelf, firstReq: FocusRequester?,
                            onOpen: (Item) -> Unit, onBrowse: (BrowseReq) -> Unit) {
    val key = "svc:${service.id}:${shelf.key}"
    val titles by produceState(TmdbExtra.cached(key).ifEmpty { null }, key) {
        value = runCatching { TmdbExtra.shelf(service, shelf) }.getOrDefault(emptyList())
    }
    val got = titles
    when {
        got == null -> Text(raw = true, text = shelf.title + " …", color = Muted, fontSize = spx(20), fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = RowPadX, top = dpx(26), bottom = dpx(26)))
        got.isEmpty() -> Unit
        shelf.top -> Top10ShelfRow(shelf.title, got, firstReq, onOpen)
        else -> {
            val req = firstReq ?: remember { FocusRequester() }
            CardRow(shelf.title, got, CARD_POSTER, onOpen, { onBrowse(BrowseReq(shelf.title, got, 8)) },
                RowStates.get("svc|" + key), firstCard = req, raw = true)
        }
    }
}

/** Top 10 row: the covers in rank order with the rank in large type at the bottom left of each cover. */
@Composable
private fun Top10ShelfRow(title: String, list: List<Item>, firstReq: FocusRequester?, onOpen: (Item) -> Unit) {
    val g = LocalCardGrid.current
    Column {
        Text(raw = true, text = title, color = Tok.TextHi, fontSize = spx(25), fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = RowPadX, top = dpx(16)))
        LazyRow(state = RowStates.get("svc|top|$title"), contentPadding = PaddingValues(start = RowPadX, end = RowPadX, top = dpx(24), bottom = dpx(30)),
            horizontalArrangement = Arrangement.spacedBy(g.posterGap)) {
            itemsIndexed(list, key = { _, it -> it.id }) { i, it ->
                Box {
                    RowPosterCard(it, g.poster, (if (i == 0 && firstReq != null) Modifier.focusRequester(firstReq) else Modifier).restoreFocus(it.id),
                        overlay0 = 0, expand = false, plain = true) { onOpen(it) }
                    Text(raw = true, text = (i + 1).toString(), color = Color.White, fontSize = spx(64), fontWeight = FontWeight.Black,
                        letterSpacing = (-3).sp, maxLines = 1,
                        style = TextStyle(shadow = Shadow(Color(0xCC000000), blurRadius = 12f)),
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = dpx(10), bottom = dpx(2)))
                }
            }
        }
    }
}
