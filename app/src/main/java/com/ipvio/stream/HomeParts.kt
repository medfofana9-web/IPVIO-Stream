package com.ipvio.stream

import com.ipvio.stream.Premium.premiumShadow
import com.ipvio.stream.Premium.premiumSheen
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.wrapContentSize
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.requiredWidth

/*
 * Building blocks of the home screen and of Movies/Series after the user's design (picture 1 and 2).
 * All measures in design pixels (dpx/spx, see Design): same proportions as in the design on every screen.
 */

/**
 * Side margin of the rows. With the bar at the top the rows start at the screen edge, so they keep the 5 % TV-safe margin:
 * many TVs crop 2-3 % of each edge (Med, 26 Dec 2026: "2025" and "Play" lost their left side at the former 1.4 %).
 * With a side bar the bar already holds that space (design: cards 22-24 px after the sidebar).
 */
val RowPadX: Dp get() = if (SidebarPrefs.pos == SidebarPrefs.TOP) TvSafeX else dpx(24)

/** Card colors of the design draft. */
private val CardBg = Color(0xFF141418)
private val CardLine = Tok.Line
private val SoftInk = Tok.TextLow

/** Card widths: rows fill the width with equally wide cards (channels/landscape 7, poster 9, continue watching 4). */
class CardGrid(val land: Dp, val poster: Dp, val chan: Dp, val gap: Dp, val wide: Dp, val posterGap: Dp)

/** Scrolls the list of the current tab fully to the top (so the header with the focus becomes visible). */
val LocalScrollTop = compositionLocalOf<(suspend () -> Unit)?> { null }

val LocalCardGrid = compositionLocalOf { CardGrid(183.dp, 141.dp, 183.dp, 16.dp, 330.dp, 12.dp) }

fun cardGrid(contentW: Dp, size: Int = General.cardSize, perRow: Int = 0): CardGrid {
    val gap = dpx(16)
    val pgap = dpx(14)
    fun col(n: Int, g: Dp) = (contentW - g * (n - 1)) / n
    // "View" button: small = more cards per row, large = fewer
    // Website card sizes (Med, 13 Dec 2026: "tiles not too big"): wide cards about 6 across, like the website's rows
    val land = (if (LmLook.ON) intArrayOf(8, 7, 6) else intArrayOf(7, 5, 4))[size.coerceIn(0, 2)]
    // Lemovie look: more, smaller posters per row. 5 across (the "large" view, sized for wide cards) made each poster
    // half the screen high on the TV (Med, 12 Dec 2026) and gave the graphics chip twice the picture area to draw.
    val poster = if (perRow > 0) perRow else (if (LmLook.ON) intArrayOf(10, 9, 8) else intArrayOf(9, 7, 5))[size.coerceIn(0, 2)]
    val wide = (if (LmLook.ON) intArrayOf(6, 5, 4) else intArrayOf(5, 4, 3))[size.coerceIn(0, 2)]
    return CardGrid(col(land, gap), col(poster, pgap), col(land, gap), gap, col(wide, gap), pgap)
}

/** Landscape image from TMDB in a suitable size for cards (w780 instead of w1280). */
fun cardBackdrop(url: String): String = url.replace("/t/p/w1280/", "/t/p/w780/")

/** "2016 | Abenteuer | 1h 47min | ★ 7.6" as in the design draft. */
@Composable
fun HeroMetaLine(item: Item, m: Meta?, dots: Boolean = false) {
    val parts = ArrayList<Pair<String, Boolean>>()   // text, raw (do not translate)
    // Image 1: „2016 | Abenteuer | 1h 47min | ★ 7.6“; image 2: „Drama · 2023 · 2 Staffeln“
    if (dots) m?.genres?.firstOrNull()?.let { parts.add(it to true) }
    (m?.year ?: item.year?.toString())?.let { parts.add(it to true) }
    if (!dots) m?.genres?.firstOrNull()?.let { parts.add(it to true) }
    if (item.kind == Kind.SERIES) seriesCountText(item).takeIf { it.isNotBlank() }?.let { parts.add(it to false) }
    else m?.runtime?.takeIf { it > 0 }?.let { parts.add((if (it >= 60) "${it / 60}h ${it % 60}min" else "$it min") to true) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(14))) {
        parts.forEachIndexed { i, (p, raw) ->
            if (i > 0) {
                if (dots) Box(Modifier.size(dpx(4)).clip(CircleShape).background(Color(0x99FFFFFF)))
                else Box(Modifier.width(1.dp).height(dpx(16)).background(Color(0x66FFFFFF)))
            }
            Text(p, color = Color(0xFFD4D4DA), fontSize = spx(if (dots) 15 else 16), raw = raw, maxLines = 1)
        }
        if (!dots && m != null && (m.imdbRating != null || m.rtRating != null || m.rating != null)) {
            if (parts.isNotEmpty()) Box(Modifier.width(1.dp).height(dpx(16)).background(Color(0x66FFFFFF)))
            ScoreRow(m, 17)
        }
    }
}

/** "3 seasons · 64 episodes" (big picture and expanded card). */
fun seriesCountText(item: Item): String {
    if (XtreamLogic.isLazy(item)) return ""
    val e = item.episodes.size
    // No season known yet (addon series before its episode list loads): no "0 seasons"
    if (seasonCount(item) <= 0) return if (e > 0) Lang.tr(if (e == 1) "1 Episode" else "$e Episoden") else ""
    return if (e > 0) Lang.tr(seasonsText(item)) + " · " + Lang.tr(if (e == 1) "1 Episode" else "$e Episoden") else Lang.tr(seasonsText(item))
}

/**
 * Ratings: IMDb (yellow) and Rotten Tomatoes (tomato + percent) if available; otherwise the TMDB rating with a star.
 * [sp] = font size in design pixels.
 */
@Composable
fun ScoreRow(m: Meta, sp: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(sp * 0.6f))) {
        m.imdbRating?.let {
            Text(raw = true, text = "IMDb $it", color = Color.Black, fontSize = spx(sp * 0.9f), fontWeight = FontWeight.ExtraBold, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(dpx(5))).background(Color(0xFFF5C518)).padding(horizontal = dpx(sp * 0.5f), vertical = dpx(sp * 0.12f)))
        }
        m.rtRating?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(sp * 0.3f))) {
                AppIcon(AIcon.Tomato, Color(0xFFFA320A), size = dpx(sp * 1.1f))
                Text(raw = true, text = it, color = Color.White, fontSize = spx(sp), fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        if (m.imdbRating == null && m.rtRating == null) m.rating?.let { r ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(sp * 0.3f))) {
                AppIcon(AIcon.Star, Accent1, size = dpx(sp * 1.1f))
                Text(raw = true, text = String.format("%.1f", r), color = Accent1, fontSize = spx(sp), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Meta with IMDb/RT rating: fetches the detailed data (once, then remembered on the device). */
@Composable
fun rememberFullMeta(item: Item, base: Meta?, enabled: Boolean = true): Meta? {
    val ctx = LocalContext.current
    val v by produceState(base, item.id, base?.tmdbId, enabled) {
        value = base
        if (enabled && item.kind != Kind.LIVE && (base != null || !MetaRepo.enabled() || MetaRepo.missed(item)) && MetaRepo.usable(item)) MetaRepo.extended(ctx, item)?.let { value = it }
    }
    return v
}

/**
 * Big button in the top picture (round 14): when not selected all are equally calm (dark glass, "Watch now" with a colored icon),
 * only the selected button is filled (white, dark text). Before, "Watch now" was always colored and looked selected.
 */
@Composable
fun HeroButton(text: String, icon: AIcon, primary: Boolean, modifier: Modifier = Modifier, h: Int = 50, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val pulse = rememberPulse()
    val s by animateFloatAsState(if (f) focusScale(1.07f) else 1f, FocusMotion, label = "herobtn")
    // Lemovie look (12 Dec 2026): a slanted plate. Play/Resume is Fof red, the others near-black with a hairline edge;
    // the focused one turns white. The shape is only filled and outlined (no clip layer).
    val shape = RoundedCornerShape(dpx(9))
    val ink = if (f || primary) Color(0xFF0A0A0C) else Color.White
    Row(
        modifier.graphicsLayer { val k = s * pulse.scale; scaleX = k; scaleY = k }.height(dpx(h))
            .background(if (f || primary) Color.White else Color(0xB3222224), shape)
            .then(if (f || primary) Modifier else Modifier.border(1.dp, Color(0x33FFFFFF), shape))
            .onFocusChanged { f = it.isFocused }
            .trackFocus()
            .clickable(onClick = { pulse.pulse(); onClick() })
            .padding(horizontal = dpx(h * 0.6f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dpx(h * 0.28f))
    ) {
        AppIcon(icon, ink, size = dpx(h * 0.36f))
        Text(raw = true, text = Lang.tr(text), color = ink, fontSize = spx(h * 0.34f), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Fof red of the Lemovie look. */
val LmRed = Color(0xFFE50914)

/** Parallelogram for the slanted buttons (about 14 degrees). */
val SlantShape = androidx.compose.foundation.shape.GenericShape { sz, _ ->
    val k = sz.height * 0.25f
    moveTo(k, 0f); lineTo(sz.width, 0f); lineTo(sz.width - k, sz.height); lineTo(0f, sz.height); close()
}

/** Small type tag on posters and above titles (FILM, SERIES …). */
@Composable
fun LmChip(text: String, modifier: Modifier = Modifier, red: Boolean = false) {
    Text(raw = true, text = text, color = Color.White, fontSize = spx(11), fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp, maxLines = 1,
        modifier = modifier.background(if (red) LmRed else Color(0xB8000000), RoundedCornerShape(dpx(4))).padding(horizontal = dpx(6), vertical = dpx(3)))
}

/** Uniform button of the detail page (seasons, director, read more …): same look and height as the main buttons. */
@Composable
fun DetailPill(text: String, modifier: Modifier = Modifier, light: Boolean = false, icon: AIcon? = null, trailing: AIcon? = null, h: Int = 44, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val pulse = rememberPulse()
    val s by animateFloatAsState(if (f) focusScale(1.06f) else 1f, FocusMotion, label = "detpill")
    val shape = RoundedCornerShape(50)
    val ink = if (f) DS.FocusInk else Color.White
    Row(
        modifier.graphicsLayer { val k = s * pulse.scale; scaleX = k; scaleY = k }.height(dpx(h)).clip(shape)
            .background(if (f) DS.FocusFill else if (light) Color(0x66FFFFFF) else Color(0x33FFFFFF))
            .then(if (f) Modifier else Modifier.background(FofGlass.sheen(0, false)))
            .border(1.dp, if (f) DS.FocusFill else if (light) Color(0xB3FFFFFF) else Color(0x40FFFFFF), shape)
            .onFocusChanged { f = it.isFocused }
            .trackFocus()
            .clickable(onClick = { pulse.pulse(); onClick() })
            .padding(horizontal = dpx(h * 0.6f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dpx(h * 0.28f))
    ) {
        if (icon != null) AppIcon(icon, ink, size = dpx(h * 0.4f))
        Text(text, color = ink, fontSize = spx(h * 0.34f), fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (trailing != null) AppIcon(trailing, ink, size = dpx(h * 0.4f))
    }
}

/** Head of a row: title left, "Show all →" right (selectable; Down = first card). */
@Composable
fun RowTitle(
    title: String, linkReq: FocusRequester?, firstCard: FocusRequester?, raw: Boolean = false,
    /** First row of the screen: Up = profile (far top right), Left = last button at the top of the picture. */
    upReq: FocusRequester? = null, leftReq: FocusRequester? = null,
    /** State of the card row below: if the first card is shifted/not composed, scroll to the start first */
    rowState: LazyListState? = null,
    onAll: (() -> Unit)?
) {
    Row(
        Modifier.fillMaxWidth().padding(start = RowPadX + dpx(5), end = RowPadX + dpx(4), top = dpx(34)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dpx(12))
    ) {
        // TV look (2 Dec 2026): a larger, brighter row title that reads from the couch (the Mac's was light grey, 26 sp);
        // the "Show all" link right after it (no side marker)
        // Website rows (web-sources.css): plain white title, no red slash, semi-bold
        Text(title, color = Color(0xFFF5F5F7), fontSize = spx(DS.SectionTitleSp + 4), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false), raw = raw)
        // Clean look (Nuvio style): no "Show all" stop above the row (one less focus stop and scroll per row); a "See all"
        // card at the end of the row opens the whole category instead
        if (onAll != null && !FofPrefs.cleanLook) {
            var f by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(50)
            val scope = rememberCoroutineScope()
            val scrollTop = LocalScrollTop.current
            val bring = remember { BringIntoViewRequester() }
            val dens = androidx.compose.ui.platform.LocalDensity.current
            val fm = androidx.compose.ui.platform.LocalFocusManager.current
            Row(
                (if (linkReq != null) Modifier.focusRequester(linkReq) else Modifier)
                    .bringIntoViewRequester(bring)
                    .clip(shape).background(if (f) DS.FocusFill else Color.Transparent)
                    .onFocusChanged {
                        f = it.isFocused
                        // Bring the row with some space above into view so the highlight never gets stuck at the edge
                        if (it.isFocused) scope.launch {
                            val px = with(dens) { dpx(60).toPx() }
                            bring.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -px, px * 3f, px))
                        }
                    }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) false
                        else if (firstCard != null && ev.key == Key.DirectionDown) {
                            // The row is shifted under the highlight while paging: then the first card is not composed and the
                            // focus request fails. This used to leave you stuck on "Show all" ("Down" had no effect).
                            if (!firstCard.tryFocus()) scope.launch {
                                rowState?.scrollToItem(0)
                                repeat(3) { withFrameNanos { } }
                                // Still no first card (an empty or still loading row): move on down like any other key
                                // press, instead of keeping the focus on "Show all" (you could not scroll further down)
                                if (!firstCard.tryFocus() && !fm.moveFocus(FocusDirection.Down)) {
                                    val px = with(dens) { dpx(60).toPx() }
                                    bring.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, px * 3f, px * 8f))
                                    repeat(2) { withFrameNanos { } }
                                    fm.moveFocus(FocusDirection.Down)
                                }
                            }
                            true
                        }
                        else if (upReq != null && ev.key == Key.DirectionUp) {
                            // Header (profile, settings) is at the top of the list: scroll up first, then focus
                            scope.launch {
                                runCatching { scrollTop?.invoke() }
                                withFrameNanos { }
                                runCatching { upReq.requestFocus() }
                            }
                            true
                        }
                        else if (leftReq != null && ev.key == Key.DirectionLeft) runCatching { leftReq.requestFocus() }.getOrDefault(false)
                        else if (upReq == null && ev.key == Key.DirectionUp) {
                            // Default "Up" can fail when the row above is not composed yet (screen stays, focus stuck):
                            // scroll that row into view first, then move on
                            if (!fm.moveFocus(FocusDirection.Up)) scope.launch {
                                val px = with(dens) { dpx(60).toPx() }
                                bring.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -px * 5f, px * 3f, px))
                                repeat(2) { withFrameNanos { } }
                                fm.moveFocus(FocusDirection.Up)
                            }
                            true
                        }
                        else false
                    }
                    .trackFocus()
                    .clickable(onClick = onAll)
                    .padding(horizontal = dpx(10), vertical = dpx(4)),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(10))
            ) {
                Text("Alle anzeigen", color = if (f) DS.FocusInk else Color(0xFF808080), fontSize = spx(15), fontWeight = FontWeight.Medium)
                AppIcon(AIcon.Right, if (f) DS.FocusInk else Color(0xFF808080), size = dpx(13))
            }
        }
        Spacer(Modifier.weight(1f))
    }
}

/** A quick-access tile: gradient, icon, title, subtitle, arrow and an own motif on the right (no movie cover). */
class QuickTile(
    val title: String, val sub: String, val icon: Int, val c1: Color, val c2: Color, val iconColor: Color,
    /** Round 15: real image from the own library (scene image of a top title) instead of the drawn shape */
    val image: String? = null,
    /** Live TV: channel logos (favorites, recently watched) */
    val logos: List<String> = emptyList(),
    val onClick: () -> Unit
)

/** Five equally wide tiles across the whole row. */
@Composable
fun QuickTiles(tiles: List<QuickTile>) {
    Row(
        Modifier.fillMaxWidth().padding(start = RowPadX + dpx(2), end = RowPadX, top = dpx(18))
            .onFocusChanged { if (it.hasFocus) Billboard.cardFocus = false },
        horizontalArrangement = Arrangement.spacedBy(dpx(16))
    ) {
        tiles.forEach { t -> QuickTileCard(t, Modifier.weight(1f)) }
    }
}

@Composable
private fun QuickTileCard(t: QuickTile, modifier: Modifier) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) focusScale(1.05f) else 1f, FocusMotion, label = "qt")
    val shape = RoundedCornerShape(dpx(12))
    Box(
        modifier.height(dpx(88)).graphicsLayer { scaleX = s; scaleY = s }.focusGlow(f, shape).clip(shape)
            .background(Brush.horizontalGradient(listOf(t.c1, t.c2)))
            .border(if (f) 2.dp else 1.dp, if (f) Color.White else t.iconColor.copy(alpha = .22f), shape)
            .onFocusChanged { f = it.isFocused }
            .trackFocus()
            .clickable(onClick = t.onClick)
    ) {
        // Motif on the right (drawn, matching the area), softly blended into the gradient
        if (t.image != null) AsyncImage(cardBackdrop(t.image), null, Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.72f), contentScale = ContentScale.Crop)
        else if (t.logos.isNotEmpty()) Row(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = dpx(46)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(8))
        ) {
            t.logos.take(3).forEach { u ->
                Box(Modifier.size(dpx(52)).clip(CircleShape).background(Color(0x33FFFFFF)).padding(dpx(8)), contentAlignment = Alignment.Center) {
                    AsyncImage(u, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
        }
        else Canvas(Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.62f)) { tileArt(t.icon, t.iconColor) }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to t.c1, 0.38f to t.c1.copy(alpha = .85f), 0.7f to t.c1.copy(alpha = .15f), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0x55000000))))
        Row(
            Modifier.fillMaxSize().padding(start = dpx(22), end = dpx(20)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dpx(16))
        ) {
            MenuIcon(t.icon, t.iconColor, Modifier.size(dpx(34)))
            Column(Modifier.weight(1f)) {
                Text(t.title, color = Color.White, fontSize = spx(18), fontWeight = FontWeight.Bold, maxLines = 1)
                Text(t.sub, color = Tok.TextMid, fontSize = spx(14), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            AppIcon(AIcon.Right, Color.White, size = dpx(18))
        }
    }
}

/** Motifs of the tiles: large, cropped shapes in the tile color (Live TV, Movies, Series, Favorites, My list). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.tileArt(id: Int, c: Color) {
    val w = size.width; val h = size.height
    val line = Stroke(width = h * 0.045f, cap = StrokeCap.Round)
    val soft = c.copy(alpha = .22f); val mid = c.copy(alpha = .45f); val strong = c.copy(alpha = .7f)
    when (id) {
        3 -> { // Live TV: screen with broadcast waves
            drawRoundRect(soft, Offset(w * .38f, h * .22f), Size(w * .5f, h * .62f), CornerRadius(h * .08f))
            drawRoundRect(strong, Offset(w * .38f, h * .22f), Size(w * .5f, h * .62f), CornerRadius(h * .08f), style = line)
            for (k in 1..3) drawArc(mid, -60f, 120f, false, Offset(w * .2f - k * h * .16f, h * .5f - k * h * .16f - h * .06f),
                Size(k * h * .32f + h * .12f, k * h * .32f + h * .12f), style = line)
            drawCircle(strong, h * .06f, Offset(w * .63f, h * .53f))
        }
        1 -> { // Movies: film reel and film strip
            val cx = w * .72f; val cy = h * .5f; val r = h * .46f
            drawCircle(soft, r, Offset(cx, cy)); drawCircle(strong, r, Offset(cx, cy), style = line)
            for (k in 0 until 6) {
                val a = Math.toRadians(k * 60.0)
                drawCircle(mid, r * .2f, Offset(cx + (r * .55f * Math.cos(a)).toFloat(), cy + (r * .55f * Math.sin(a)).toFloat()))
            }
            drawRoundRect(mid, Offset(w * .2f, h * .62f), Size(w * .34f, h * .26f), CornerRadius(h * .04f), style = line)
            for (k in 0 until 5) drawRect(mid, Offset(w * .23f + k * w * .065f, h * .68f), Size(w * .03f, h * .05f))
        }
        2 -> { // Series: staggered screens with play symbol
            for (k in 2 downTo 0) {
                val o = k * h * .14f
                drawRoundRect(if (k == 0) soft else c.copy(alpha = .12f), Offset(w * .36f + o, h * .2f - o * .4f), Size(w * .46f, h * .6f), CornerRadius(h * .07f))
                drawRoundRect(if (k == 0) strong else mid, Offset(w * .36f + o, h * .2f - o * .4f), Size(w * .46f, h * .6f), CornerRadius(h * .07f), style = line)
            }
            val p = Path().apply { moveTo(w * .54f, h * .36f); lineTo(w * .54f, h * .64f); lineTo(w * .54f + h * .26f, h * .5f); close() }
            drawPath(p, strong)
        }
        7 -> { // Favorites: large heart, small hearts
            fun heart(cx: Float, cy: Float, r: Float, col: Color, fill: Boolean) {
                val p = Path().apply {
                    moveTo(cx, cy + r * .9f)
                    cubicTo(cx - r * 1.3f, cy + r * .1f, cx - r * 1.1f, cy - r * 1f, cx, cy - r * .45f)
                    cubicTo(cx + r * 1.1f, cy - r * 1f, cx + r * 1.3f, cy + r * .1f, cx, cy + r * .9f)
                    close()
                }
                if (fill) drawPath(p, col) else drawPath(p, col, style = line)
            }
            heart(w * .7f, h * .52f, h * .5f, soft, true); heart(w * .7f, h * .52f, h * .5f, strong, false)
            heart(w * .36f, h * .3f, h * .16f, mid, true); heart(w * .45f, h * .78f, h * .11f, mid, true)
        }
        8 -> { // My List: bookmark stack
            for (k in 0..2) {
                val x = w * .44f + k * h * .3f; val top = h * .14f + k * h * .05f
                val p = Path().apply { moveTo(x, top); lineTo(x + h * .34f, top); lineTo(x + h * .34f, h * .92f); lineTo(x + h * .17f, h * .74f); lineTo(x, h * .92f); close() }
                drawPath(p, if (k == 2) soft else c.copy(alpha = .12f)); drawPath(p, if (k == 2) strong else mid, style = line)
            }
        }
        else -> drawCircle(soft, h * .45f, Offset(w * .7f, h * .5f))
    }
}

/** Channel card (design): logo, name, running show, start/end time and progress. */
@Composable
fun ChannelNowCard(item: Item, modifier: Modifier, onClick: () -> Unit) {
    MainSampler.firstCard()   // any Home card counts as "home usable" (perf-test: home posters after restart)
    val ctx = LocalContext.current
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) focusScale(1.06f) else 1f, FocusMotion, label = "chnow")
    val shape = RoundedCornerShape(dpx(6))
    val epg by produceState(emptyList<EpgEntry>(), item.id) { value = Epg.now(item) }
    val nowE = Epg.current(epg)
    Column(
        modifier.height(dpx(110)).graphicsLayer { scaleX = s; scaleY = s }.clip(shape)
            .background(Color(0xFF1C1C1C))
            .border(if (f) 3.dp else 0.dp, if (f) Color.White else Color.Transparent, shape)
            .onFocusChanged { f = it.isFocused }
            .trackFocus()
            .favKeys { Library.toggleFav(ctx, item.id) }
            .clickable(onClick = onClick)
            .padding(start = dpx(14), end = dpx(14), top = dpx(12), bottom = dpx(10))
    ) {
        // Logo left, all texts left-aligned to its right: channel, what is on now, start and end time
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(12))) {
            Box(Modifier.size(dpx(58)), contentAlignment = Alignment.Center) {
                if (item.logo != null) AsyncImage(item.logo, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else Text(raw = true, text = item.title.take(3).uppercase(), color = Color.White, fontSize = spx(22), fontWeight = FontWeight.ExtraBold)
                if (Library.isFav(item.id)) AppIcon(AIcon.Star, DS.Gold, Modifier.align(Alignment.TopEnd), dpx(14))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dpx(2))) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(8))) {
                    LiveTag()
                    Text(raw = true, text = item.title, color = Color.White, fontSize = spx(15), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (nowE != null) {
                    Text(raw = true, text = nowE.title, color = Color(0xFFD0D0D6), fontSize = spx(13), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(raw = true, text = hhmm(nowE.start) + " – " + hhmm(nowE.end), color = Color(0xFFA0A0A8), fontSize = spx(13), maxLines = 1)
                } else Text("Live", color = Color(0xFFA0A0A8), fontSize = spx(13), maxLines = 1)
            }
        }
        Spacer(Modifier.height(dpx(8)))
        val frac = if (nowE == null) 0f else ((System.currentTimeMillis() / 1000 - nowE.start).toFloat() / (nowE.end - nowE.start).coerceAtLeast(1)).coerceIn(0f, 1f)
        Box(Modifier.fillMaxWidth().height(dpx(3)).clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF))) {
            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color(0xFFE60023)))
        }
    }
}

/** Row with channel cards (home "Live TV"). */
@Composable
fun ChannelNowRow(title: String, list: List<Item>, onOpen: (Item) -> Unit, onAll: () -> Unit) {
    CardRow(title, list, CARD_POSTER, onOpen, onAll, RowStates.get("${NavState.tab}|chnow"))
}

/** Poster without text (design "Top 10 · Trending"). Without an image: title on a colored surface. */
@Composable
fun PosterTile(item: Item, modifier: Modifier, onClick: () -> Unit) {
    val st = rememberMetaState(item)
    val m = st.meta
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) focusScale(1.07f) else 1f, FocusMotion, label = "ptile")
    val shape = RoundedCornerShape(dpx(8))
    val rowF = LocalRowFocus.current
    val dimA by animateFloatAsState(if (rowF && !f && !FofPrefs.cleanLook) 0.5f else 1f, tween(if (Look.motion == 0) 0 else 320), label = "dim")
    val img: String? = when {
        item.kind == Kind.LIVE -> item.logo
        item.id.startsWith("stremio:") && item.logo != null -> item.logo
        m?.poster != null -> cardPoster(m.poster)
        st.done -> item.logo
        else -> null
    }
    Box(
        modifier.aspectRatio(2f / 3f).graphicsLayer { scaleX = s; scaleY = s }.focusGlow(f, shape).clip(shape)
            .background(remember(item, Surf2) { Brush.linearGradient(listOf(colorFor(item).copy(alpha = .75f), Surf2)) })
            .border(1.dp, if (f) Color(0x40FFFFFF) else CardLine, shape)
            .billboardFocus(item) { f = it }
            .trackFocus()
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        // A title without artwork, or whose image fails to load, shows its name instead of an empty box
        var imgFailed by remember(img) { mutableStateOf(false) }
        if ((img == null && (st.done || item.id.startsWith("stremio:"))) || imgFailed) ArtPlaceholder(item, Modifier.fillMaxSize())
        if (img != null && !imgFailed) AsyncImage(img, item.title, Modifier.fillMaxSize(), contentScale = if (item.kind == Kind.LIVE) ContentScale.Fit else ContentScale.Crop, onError = { imgFailed = true })
        if (item.kind != Kind.SERIES && DeadLinks.isDead(item.url)) AppIcon(AIcon.Warning, DS.Gold, Modifier.align(Alignment.TopStart).padding(dpx(8)), dpx(18))
        // 17c: darkening as a simple surface on top (cheaper than transparency of the whole card)
        Box(Modifier.fillMaxSize().drawBehind { val d = 1f - dimA; if (d > 0.01f) drawRect(Color.Black.copy(alpha = d)) })
    }
}

/** Landscape card (design picture 2): image, title below, genre, seasons or year and ★ rating. */
@Composable
fun LandscapeCard(item: Item, modifier: Modifier, onClick: () -> Unit) {
    MainSampler.firstCard()   // any Home card counts as "home usable" (perf-test: home posters after restart)
    val st = rememberMetaState(item)
    val m = st.meta
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) focusScale(1.045f) else 1f, FocusMotion, label = "land")
    val shape = RoundedCornerShape(dpx(14))
    val rowF = LocalRowFocus.current
    val dimA by animateFloatAsState(if (rowF && !f && !FofPrefs.cleanLook) 0.5f else 1f, tween(if (Look.motion == 0) 0 else 320), label = "dim")
    val img = m?.backdrop?.let { cardBackdrop(it) } ?: m?.poster?.let { cardPoster(it) } ?: item.logo
    if (FofPrefs.cleanLook) {
        val ns by animateFloatAsState(if (f) focusScale(1.06f) else 1f, if (Look.motion == 0) snap() else FocusMotion, label = "nv")
        Box(
            modifier.aspectRatio(16f / 9f).graphicsLayer { scaleX = ns; scaleY = ns }.clip(shape).background(Surf2)
                .then(if (f) Modifier.border(3.dp, Color.White, shape) else Modifier)
                .billboardFocus(item) { f = it }
                .trackFocus()
                .clickable(onClick = onClick)
        ) {
            if (img == null) ArtPlaceholder(item, Modifier.fillMaxSize(), showTitle = false)
            else AsyncImage(img, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (Lite.on) {
                // Lite (#49, #56, decided by Med 29 Nov 2026): a plain dark strip behind the title instead of a gradient over
                // the lower half of every card – less to fill on each scroll frame on 2–3 GB TVs
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xB3000000))) {
                    Text(raw = true, text = item.title, color = Color.White, fontSize = spx(22), fontWeight = FontWeight.ExtraBold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, lineHeight = spx(24),
                        modifier = Modifier.padding(start = dpx(14), end = dpx(14), top = dpx(8), bottom = dpx(10)))
                }
            } else {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color(0xCC000000))))
                Text(raw = true, text = item.title, color = Color.White, fontSize = spx(22), fontWeight = FontWeight.ExtraBold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, lineHeight = spx(24),
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = dpx(14), end = dpx(14), bottom = dpx(12)))
            }
        }
        return
    }
    Box(
        modifier.aspectRatio(1.55f).graphicsLayer { scaleX = s; scaleY = s }.focusGlow(f, shape).clip(shape)
            .background(remember(item, Surf2) { Brush.linearGradient(listOf(colorFor(item).copy(alpha = .75f), Surf2)) })
            .border(if (f) 2.dp else 1.dp, if (f) Color.White else CardLine, shape)
            .billboardFocus(item) { f = it }
            .trackFocus()
            .clickable(onClick = onClick)
    ) {
        if (img == null) ArtPlaceholder(item, Modifier.fillMaxSize(), showTitle = false)
        else AsyncImage(img, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.20f to Color.Transparent, 0.65f to Color(0x99070709), 1f to Color(0xFA070709))))
        // A readable content-type capsule works even when artwork is visually busy.
        Text(
            raw = true, text = if (item.kind == Kind.SERIES) "SERIES" else "MOVIE",
            color = Color.White, fontSize = spx(11), fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
            modifier = Modifier.align(Alignment.TopStart).padding(dpx(11))
                .clip(RoundedCornerShape(50)).background(Color(0xB0080910))
                .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(50))
                .padding(horizontal = dpx(10), vertical = dpx(5))
        )
        if (item.kind != Kind.SERIES && DeadLinks.isDead(item.url)) AppIcon(AIcon.Warning, DS.Gold, Modifier.align(Alignment.TopEnd).padding(dpx(9)), dpx(18))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = dpx(12), end = dpx(12), bottom = dpx(10))) {
            Text(raw = true, text = item.title, color = Color.White, fontSize = spx(18), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            m?.genres?.firstOrNull()?.let { Text(raw = true, text = it, color = SoftInk, fontSize = spx(13), maxLines = 1) }
            Row(Modifier.padding(top = dpx(4)), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (item.kind == Kind.SERIES) seasonsText(item) else (m?.year ?: item.year?.toString() ?: "Film"),
                    color = SoftInk, fontSize = spx(12), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    raw = item.kind != Kind.SERIES
                )
                m?.rating?.let {
                    AppIcon(AIcon.Star, Accent1, size = dpx(14))
                    Spacer(Modifier.width(dpx(5)))
                    Text(raw = true, text = String.format("%.1f", it), color = Color.White, fontSize = spx(13), fontWeight = FontWeight.SemiBold)
                }
            }
        }
        // 17c: darkening as a simple surface on top (cheaper than transparency of the whole card)
        Box(Modifier.fillMaxSize().drawBehind { val d = 1f - dimA; if (d > 0.01f) drawRect(Color.Black.copy(alpha = d)) })
    }
}

/** "2 Staffeln" (landscape cards have little room). */
fun seasonsText(item: Item): String { val n = seasonCount(item); return if (n <= 0) "" else if (n == 1) "1 Staffel" else "$n Staffeln" }

const val CARD_POSTER = 0
const val CARD_LAND = 1
/** Top 10 row: cover with a huge rank number in front (round 17b) */
const val CARD_TOP10 = 2
/** TryBox-style spotlight: wide picture card with the title logo and Play / More info. */
const val CARD_SPOT = 3

/** Row with title and "Show all →": channel, landscape or poster cards in equally wide columns. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun CardRow(
    title: String, list: List<Item>, style: Int, onOpen: (Item) -> Unit, onAll: (() -> Unit)?,
    state: LazyListState, linkReq: FocusRequester = remember { FocusRequester() }, firstCard: FocusRequester = remember { FocusRequester() },
    raw: Boolean = false, upReq: FocusRequester? = null, leftReq: FocusRequester? = null
) {
    // Kids profile: every row shows only family and animation titles (a row with none is left out)
    if (KidsMode.on) {
        val kids = remember(list) { list.filter { KidsMode.ok(it) } }
        if (kids.size < list.size) {
            if (kids.isNotEmpty()) CardRow(title, kids, style, onOpen, onAll, state, linkReq, firstCard, raw, upReq, leftReq)
            return
        }
    }
    val g = LocalCardGrid.current
    val live = list.firstOrNull()?.kind == Kind.LIVE
    // Lemovie look: posters (Option B, 12 Dec 2026); the clean look's wide cards only without it
    @Suppress("NAME_SHADOWING") val style = if (FofPrefs.cleanLook && !live && !LmLook.ON) CARD_LAND else style
    val visibleCards = remember(list) { list.take(60) }
    val duplicateCardIds = remember(visibleCards) {
        visibleCards.groupingBy { it.id }.eachCount().filterValues { it > 1 }.keys
    }
    // Highlight sits in the first slot of the row (Fof TV, Netflix-style); the row slides under it
    // Kept as a State and read only by the glide: reading it here rebuilt the whole row on every Left/Right press
    val cur = remember { mutableIntStateOf(-1) }
    CenterGlide(state, cur)
    Column {
        RowTitle(title, linkReq, firstCard, raw = raw, upReq = upReq, leftReq = leftReq, rowState = state, onAll = onAll)
        // Enough space above/below for the enlargement on highlight (otherwise the cover is cropped)
        // If the row has focus, the other
        // cards step back (LocalRowFocus); sideways the calm scrolling (SmoothSpec) applies, not the holding of the home screen.
        var rowFocused by remember { mutableStateOf(false) }
        val entry = rememberRowEntry(state)
        Box(Modifier.onFocusChanged {
            rowFocused = it.hasFocus
            // Do not keep laying out a shelf after focus has moved to another row or the header.
            if (!it.hasFocus) cur.intValue = -1
        }.rowEntryGroup(entry)) {
        // Sideways only CenterGlide moves the row (one glide per press); two scrollers at once made it jerky
        CompositionLocalProvider(LocalRowFocus provides (!FofPrefs.cleanLook && rowFocused), LocalRowId provides state, androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides NoBringSpec) {
        LazyRow(
            // The card before the selected one must not peek out as a thin slice at the left edge (onn photo, 13 Dec 2026)
            Modifier.drawWithContent { clipRect(left = dpx(12).toPx()) { this@drawWithContent.drawContent() } },
            state = state,
            contentPadding = PaddingValues(start = RowPadX, end = RowPadX, top = dpx(30), bottom = dpx(30)),
            horizontalArrangement = Arrangement.spacedBy(if (live || style == CARD_LAND || style == CARD_SPOT) g.gap else g.posterGap)
        ) {
            // Stable identity prevents a live row refresh or reorder from
            // transferring another card's focus/animation state to this slot.
            itemsIndexed(visibleCards, key = { i, item ->
                if (item.id in duplicateCardIds) item.id + "#" + i else item.id
            }, contentType = { i, item ->
                when {
                    item.kind == Kind.LIVE -> "live"
                    style == CARD_TOP10 -> "editorial"
                    else -> style
                }
            }) { i, it ->
                val fr = (if (i == 0) Modifier.focusRequester(firstCard) else Modifier).rowEntryItem(entry, i)
                // Up/Down go straight to the row above/below (same column). "Show all" is reached with Right on the last card
                val last = i == minOf(list.size, 60) - 1
                val track = Modifier.onPreviewKeyEvent { ev ->
                    if (last && onAll != null && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight) runCatching { linkReq.requestFocus() }.getOrDefault(false)
                    else false
                }.onFocusChanged { st -> if (st.hasFocus) { cur.intValue = i; LastFocus.row = state } }
                when {
                    it.kind == Kind.LIVE -> ChannelNowCard(it, track.width(g.chan).then(fr)) { onOpen(it) }
                    style == CARD_LAND -> LandscapeCard(it, track.width(g.land).restoreFocus(it.id).then(fr)) { onOpen(it) }
                    style == CARD_SPOT -> SpotlightCard(it, track.width(g.land * 1.45f).restoreFocus(it.id).then(fr)) { onOpen(it) }
                    // Keep the curated order without enormous decorative rank numerals.
                    style == CARD_TOP10 -> RowPosterCard(it, g.poster, track.restoreFocus(it.id).then(fr), overlay0 = 0, expand = false, plain = true) { onOpen(it) }
                    // 17c: on the home screen no preview expands (the info is already shown large at the top)
                    // Netflix: resting on a card opens it into a wide scene preview (title, match, year, genres)
                    // overlay 3: the preview opens over its neighbors (the row itself never re-lays-out while it animates)
                    else -> RowPosterCard(it, g.poster, track.restoreFocus(it.id).then(fr), overlay0 = 0, expand = false) { onOpen(it) }
                }
            }
            if (FofPrefs.cleanLook && onAll != null && !live) item(key = "seeall") {
                val shape = RoundedCornerShape(dpx(14))
                var f by remember { mutableStateOf(false) }
                Box(
                    Modifier.width(g.land).aspectRatio(16f / 9f).clip(shape).background(Color(0xFF1A1E28))
                        .then(if (f) Modifier.border(3.dp, Color.White, shape) else Modifier)
                        .onFocusChanged { f = it.isFocused; if (f) cur.intValue = -1 }.clickable { onAll() },
                    contentAlignment = Alignment.Center
                ) { Text("See all", color = Color.White, fontSize = spx(24), fontWeight = FontWeight.Bold) }
            }
        }
        }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
val NoBringSpec = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * Fof TV: centers the selected card with one short glide per key press (instead of a controller that nudges the row
 * every frame). Holding the key starts each glide from where the last one is, so the row flows evenly.
 */
@Composable
fun CenterGlide(state: LazyListState, cur: androidx.compose.runtime.IntState) {
    // Netflix-style: the selected card always sits in the first slot of the row. Every row keeps its card in the same
    // place, so Up/Down lands in the same column.
    // One follower for the row's whole life: each frame it covers a share of the remaining distance (time-based, so
    // it is the same at any frame rate). A new press only moves the target – the motion carries on instead of
    // restarting from standstill (restarting a tween on every press made held keys stutter and lag behind).
    val target = cur
    LaunchedEffect(state) {
        var stuckC = -1
        var stuckD = 0f
        while (true) {
            snapshotFlow { target.value to glideDistance(state, target.value) }.first { (c, d) ->
                c >= 0 && d != null && kotlin.math.abs(d) > TvGlideMath.SETTLED_PX && !(c == stuckC && kotlin.math.abs(d - stuckD) < 1f)
            }
            var last = 0L
            while (true) {
                if (target.value < 0) break
                if (Look.motion == 0) {
                    val c = target.value
                    val d = glideDistance(state, c) ?: break
                    if (kotlin.math.abs(d) <= TvGlideMath.SETTLED_PX) break
                    state.scrollBy(d)
                    stuckC = c; stuckD = glideDistance(state, c) ?: 0f
                    break
                }
                val now = withFrameNanos { it }
                // The remote can move focus again during the frame wait. Read the current target
                // and current layout here, so no step is sent towards a card that has lost focus.
                val c = target.value
                val d = glideDistance(state, c) ?: break
                if (kotlin.math.abs(d) <= TvGlideMath.SETTLED_PX) break
                val dt = if (last == 0L) 16f else (now - last) / 1_000_000f
                last = now
                val step = if (Look.motion == 0) d else TvGlideMath.step(d, dt, Lite.on)
                val used = state.scrollBy(step)
                // Start or end of the row: it cannot move further, wait for the next press
                if (kotlin.math.abs(used) < 0.25f) { stuckC = c; stuckD = d; break }
            }
        }
    }
}

/** Distance from the row's first slot to card [cur]; estimated from the nearest visible card while it is off screen. */
private fun glideDistance(state: LazyListState, cur: Int): Float? {
    if (cur < 0) return null
    val info = state.layoutInfo
    val v = info.visibleItemsInfo
    if (v.isEmpty()) return null
    v.firstOrNull { it.index == cur }?.let { return it.offset.toFloat() }
    val near = if (cur > v.last().index) v.last() else v.first()
    return near.offset + (cur - near.index).toFloat() * (near.size + info.mainAxisItemSpacing)
}

/**
 * Keeps the selected entry of a row in the middle of the screen: the row slides through under the highlight instead of
 * the highlight wandering to the edge. A controller (40 % of the remaining distance per frame) also follows the card that is just expanding.
 * At the start and end of the row it naturally cannot go further than the edge.
 */
@Composable
fun CenterFollow(state: LazyListState, cur: Int) {
    LaunchedEffect(cur) {
        if (cur < 0) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow {
            val info = state.layoutInfo
            info.visibleItemsInfo.firstOrNull { x -> x.index == cur }?.let { x -> x.offset + x.size / 2f - info.viewportSize.width / 2f }
        }.collectLatest { d ->
            if (d != null && kotlin.math.abs(d) > 1.5f) state.scrollBy(d * 0.4f)
        }
    }
}

/**
 * Poster in a row (round 14): if it stays selected briefly, it softly expands into a large scene image and shows
 * title, year, genre, runtime or seasons, rating, quality (HD/4K) and the beginning of the description.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun RowPosterCard(item: Item, baseW: Dp, modifier: Modifier, overlay0: Int = 0, aspect: Float = 1.5f, expand: Boolean = true, rank: Int = 0, plain: Boolean = false, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val lowRam = remember(ctx) { Mem.tier(ctx) == 0 }
    // Clean look (Nuvio style): calm focus (small scale, white frame), no dimming, no preview; title and year under the poster
    val clean = FofPrefs.cleanLook || Lite.on
    MainSampler.firstCard()
    // Premium (T-315, Med 24 Dec 2026, option B): resting on a poster opens it into a wide preview with its picture and
    // info, over its neighbours (the row never re-lays-out). Opens after 1 s of rest, never while moving through a row.
    // Lite keeps the poster in its own slot. OK opens full details without decoding a second artwork on dwell.
    val prem = Premium.on && clean && !plain && !Lite.on
    val overlay = if (prem) 3 else if (clean) 0 else overlay0
    val st = rememberMetaState(item)
    val m = st.meta
    var f by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    // overlay 3 = automatic: the middle of the row grows to both sides, left edge to the right, right edge to the left.
    // Position is remembered without state (otherwise all cards would be recomputed on every scroll frame).
    var mode by remember { mutableIntStateOf(3) }
    val pos = remember { floatArrayOf(0.5f) }
    val viewW = androidx.compose.ui.platform.LocalView.current
    // Even with animation "Off" the preview expands (then without motion, see snap below)
    // Preview style (View > Preview on highlight): info on the poster (default) or wide scene image
    val wide = prem || General.previewStyle == 1
    val canOpen = if (prem) m?.backdrop != null && !ViewLive.active else expand && !Lite.on && !clean && (if (wide) m?.backdrop != null else m != null)
    // View settings live preview: one card shows its highlighted state so the preview style can be judged on a real title
    val demo = ViewLive.active && ViewLive.tab == 0 && ViewLive.demoId == item.id
    val fx = f || demo
    val geo = remember { floatArrayOf(0f, 0f) }
    LaunchedEffect(ViewLive.active, ViewLive.tab, ViewLive.demoId, canOpen) {
        if (ViewLive.active && ViewLive.tab == 0 && ViewLive.demoId == null && canOpen) {
            kotlinx.coroutines.delay(1_000)
            val vh = viewW.height.coerceAtLeast(1)
            if (ViewLive.demoId == null && geo[1] > vh * 0.04f && geo[1] < vh * 0.62f && geo[0] in 0.05f..0.45f) ViewLive.demoId = item.id
        }
    }
    LaunchedEffect(fx, canOpen) {
        if (fx && canOpen) {
            // Expand only after a longer dwell (look at the cover in peace); nothing happens while paging through
            kotlinx.coroutines.delay(if (prem) 1000 else if (wide) 1500 else 1300)
            // Premium: the selected card sits in the row's first slot (CenterGlide), so it always opens to the right
            if (overlay == 3) mode = if (prem) 1 else if (pos[0] < 0.36f) 1 else if (pos[0] > 0.64f) 2 else 3
            open = true
        } else open = false
    }
    val h = baseW * aspect
    // As soon as focus leaves, the outgoing preview stops targeting an open scene.
    val previewOpen = open && fx && canOpen
    // A single progress value 0..1 controls width, scene image and text: even and without stutter
    val p by animateFloatAsState(
        if (previewOpen) 1f else 0f,
        // Lite never opens the expanded preview; snap closed when switching to Lite.
        if (Look.motion == 0 || Lite.on) snap() else tween(if (prem || Look.motion == 1) 420 else 650, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "pp"
    )
    val w = if (wide) baseW + (h * (16f / 9f) - baseW) * p else baseW
    val s by animateFloatAsState(
        if (fx && (!previewOpen || !wide)) (if (Premium.on) Premium.cardScale() else focusScale(
            if (wide) 1.05f else if (clean) 1.06f else if (lowRam && !expand) 1.045f else 1.12f
        )) else 1f,
        if (Look.motion == 0 || Lite.on) snap() else if (lowRam || clean) tween(110)
        else androidx.compose.animation.core.spring(), label = "ps")
    // 17b: in the selected row the other cards step back
    val rowF = LocalRowFocus.current
    val dimA by animateFloatAsState(if (rowF && !f && !clean) 0.5f else 1f,
        if (Look.motion == 0 || lowRam) snap() else tween(180), label = "dim")
    val shape = RoundedCornerShape(dpx(10))
    // The expanded scene image draws its own frame
    // Image only. The focus sits on the poster slot (bottom), not on the wide card: otherwise Right/Left skips
    // the covered neighbor (bug "jumps 2 titles").
    // Lemovie look: the surface under the poster is only filled until the poster is there (it covered it completely)
    var posterIn by remember(item.id) { mutableStateOf(false) }
    val visual: @Composable (Modifier) -> Unit = { mod ->
    Box(
        // Clean look: scale and rounded clip in one drawing layer (two layers per card on every frame before)
        // Premium (T-315): soft shadow under the focused card (drawn before its layer), still sheen and thin edge on it
        (if (clean && Premium.on) mod.premiumShadow(fx, dpx(10)).graphicsLayer { scaleX = s; scaleY = s; this.shape = shape; clip = true }.premiumSheen(fx)
        else if (clean) mod.graphicsLayer { scaleX = s; scaleY = s; this.shape = shape; clip = true }
        else mod.graphicsLayer { scaleX = s; scaleY = s }.focusGlow(f, shape).clip(shape))
            // Clean look: a flat surface under the poster (the gradient was painted on every frame and then covered by the image)
            .then(if (clean && LmLook.ON && posterIn) Modifier else if (clean) Modifier.background(Surf2) else Modifier.background(remember(item, Surf2) { Brush.linearGradient(listOf(colorFor(item).copy(alpha = .75f), Surf2)) }))
            .border(if (clean && f && !Premium.on) 3.dp else 1.dp, if (f) (if (Premium.on) Premium.edge else if (clean) Color.White else Color(0x40FFFFFF)) else CardLine, shape)
    ) {
        // Poster at the bottom, the scene image fades in above it with the progress (no crossfade switch)
        val img: String? = when {
            item.id.startsWith("stremio:") && item.logo != null -> item.logo
            m?.poster != null -> cardPoster(m.poster)
            st.done -> item.logo
            else -> null
        }
        // Placeholder lies under the image: if the image is missing or does not load, it stays visible
        var imgFailed by remember(img) { mutableStateOf(false) }
        if ((img == null && (st.done || item.id.startsWith("stremio:"))) || imgFailed) ArtPlaceholder(item, Modifier.fillMaxSize())
        if (img != null && !imgFailed) AsyncImage(img, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { imgFailed = true; posterIn = false }, onSuccess = { posterIn = true })
        if (wide && p > 0.01f && m?.backdrop != null) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = p }) {
                AsyncImage(cardBackdrop(m.backdrop), item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.1f to Color.Transparent, 0.75f to Color(0xE6050507), 1f to Color(0xF7050507))))
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xB3050507), 0.7f to Color.Transparent)))
            }
            // Fade in the text only when the card is almost open
            val ta = ((p - 0.55f) / 0.45f).coerceIn(0f, 1f)
            if (ta > 0f) PreviewInfo(item, m, previewOpen, Modifier.align(Alignment.BottomStart).padding(dpx(18)).graphicsLayer { alpha = ta })
        }
        // New style: the poster stays where it is. A dark gradient fades in from below, on it title, rating, genre and beginning
        // of the description (fade-in only, no size change: nothing shifts or covers the neighbors).
        if (!wide && p > 0.01f && m != null) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = p }
                .background(Brush.verticalGradient(0.45f to Color.Transparent, 0.72f to Color(0xB3050507), 1f to Color(0xF2050507))))
            val ta = ((p - 0.35f) / 0.65f).coerceIn(0f, 1f)
            if (ta > 0f) PosterInfo(item, m, previewOpen, baseW, Modifier.align(Alignment.BottomStart).padding(dpx(12))
                .graphicsLayer { alpha = ta; translationY = (1f - ta) * 14.dp.toPx() })
        }
        if (item.kind != Kind.SERIES && DeadLinks.isDead(item.url)) AppIcon(AIcon.Warning, DS.Gold, Modifier.align(Alignment.TopStart).padding(dpx(8)), dpx(18))
        // Netflix-style badges: TOP 10 corner tag, red "New Episodes" / "Recently Added" strip at the bottom
        // Top 10 row: the rank in a red corner badge on a normal poster (same size as every other tile, Med 13 Dec 2026)
        if (plain || !f) Unit
        else if (rank > 0 && p < 0.5f) Text(raw = true, text = "#$rank", color = Color.White, fontSize = spx(15), fontWeight = FontWeight.Black, maxLines = 1,
            modifier = Modifier.align(Alignment.TopEnd).background(LmRed, RoundedCornerShape(bottomStart = dpx(8))).padding(horizontal = dpx(9), vertical = dpx(4)))
        else if (item.id in Top10.ids && p < 0.5f) Top10Tag(Modifier.align(Alignment.TopEnd))
        val strip = when {
            item.kind == Kind.SERIES && item.id in NewEpIds.value -> "New Episodes"
            (m?.year ?: item.year?.toString())?.take(4)?.toIntOrNull()?.let { it >= THIS_YEAR } == true -> "New"
            else -> null
        }
        if (strip != null && f && p < 0.5f && !plain) RedStrip(strip, Modifier.align(Alignment.BottomCenter))
        if (clean && LmLook.ON && f && !plain && (item.kind == Kind.MOVIE || item.kind == Kind.SERIES)) {
            LmChip(if (item.kind == Kind.SERIES) "SERIES" else "FILM", Modifier.align(Alignment.TopStart).padding(dpx(7)))
            val r = m?.rating?.takeIf { it > 0.0 }
            if (r != null && strip == null) Text(raw = true, text = "★ " + String.format(java.util.Locale.US, "%.1f", r), color = Color(0xFFF5C518), fontSize = spx(12), fontWeight = FontWeight.ExtraBold, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).padding(dpx(7)).background(Color(0xB8000000), RoundedCornerShape(dpx(4))).padding(horizontal = dpx(6), vertical = dpx(2)))
        }
        // Red progress line for anything started (Continue Watching look on every card)
        val progress = ProgressById.value[item.id]
        if (progress != null && progress in 0.01f..0.99f) {
            // Track and fill drawn in one pass (the clip made an extra layer per card)
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = dpx(10), vertical = dpx(8)).height(dpx(4)).drawBehind {
                val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
                drawRoundRect(Color(0x80FFFFFF), cornerRadius = r)
                drawRoundRect(Color.White, size = size.copy(width = size.width * progress), cornerRadius = r)
            })
        }
        // 17c: darkening as a simple surface on top (cheaper than transparency of the whole card)
        Box(Modifier.fillMaxSize().drawBehind { val d = 1f - dimA; if (d > 0.01f) drawRect(Color.Black.copy(alpha = d)) })
    }
    }
    // Position only for the View settings live preview (otherwise this ran for every card on every scroll frame)
    val focusMod = (if (ViewLive.active) Modifier.onGloballyPositioned { c -> geo[0] = (c.positionInRoot().x + c.size.width / 2f) / viewW.width.coerceAtLeast(1); geo[1] = c.positionInRoot().y } else Modifier)
        .billboardFocus(item) { f = it }.trackFocus()
        .then(if (item.kind == Kind.MOVIE || item.kind == Kind.SERIES) Modifier.quickActions(item, onClick) else Modifier)
        .clickable(onClick = onClick)
    // Netflix: covers only, no title or year under them (also less text to lay out while scrolling)
    // Premium: the grown card and its shadow are drawn above the neighbors
    if (clean && !prem) Box(modifier.width(w).height(h).then(if (Premium.on && fx) Modifier.zIndex(1f) else Modifier).then(focusMod)) { visual(Modifier.fillMaxSize()) }
    else if (overlay == 0) Box(modifier.width(w).height(h).then(focusMod)) { visual(Modifier.fillMaxSize()) }
    else {
        // In the layout the card always takes only its own space (nothing shifts) and expands over it: middle to both
        // sides, left columns to the right, right ones to the left. (requiredWidth always centers, hence wrapContentSize.)
        val eff = if (overlay == 3) mode else overlay
        Box(
            modifier.width(baseW).height(h).zIndex(if (fx || p > 0.01f) 1f else 0f)
                // Not for premium: it ran for every card on every scroll frame, and premium does not need the position
                .then(if (prem) Modifier else Modifier.onGloballyPositioned { c -> pos[0] = (c.positionInRoot().x + c.size.width / 2f) / viewW.width.coerceAtLeast(1) })
                .then(focusMod)
        ) {
            Box(Modifier.wrapContentSize(align = if (eff == 2) Alignment.CenterEnd else if (eff == 1) Alignment.CenterStart else Alignment.Center, unbounded = true)) {
                visual(Modifier.width(w).height(h))
            }
        }
    }
}

/** Info on the poster (preview style "Info on the poster"): only title, ratings, year and genre, font follows the card width. */
@Composable
private fun PosterInfo(item: Item, base: Meta, load: Boolean, baseW: Dp, modifier: Modifier) {
    val m = rememberFullMeta(item, base, load) ?: base
    val k = (baseW.value / 150f).coerceIn(0.85f, 1.6f)
    val soft = Tok.TextMid
    Column(modifier, verticalArrangement = Arrangement.spacedBy((4f * k).dp)) {
        Text(raw = true, text = item.title, color = Color.White, fontSize = (16f * k).sp, lineHeight = (19f * k).sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((8f * k).dp)) {
            ScoreRow(m, (11f * k).toInt().coerceAtLeast(10))
            (m.year ?: item.year?.toString())?.let { Text(raw = true, text = it, color = soft, fontSize = (12f * k).sp, maxLines = 1) }
        }
        m.genres.take(2).takeIf { it.isNotEmpty() }?.let { Text(raw = true, text = it.joinToString(" · "), color = Tok.TextLow, fontSize = (12f * k).sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Info in the expanded card (round 15: larger font, IMDb and Rotten Tomatoes rating, seasons and episodes). */
@Composable
private fun PreviewInfo(item: Item, base: Meta, load: Boolean, modifier: Modifier) {
    val m = rememberFullMeta(item, base, load) ?: base
    val soft = Tok.TextMid
    Column(modifier, verticalArrangement = Arrangement.spacedBy(dpx(8))) {
        TitleOrLogo(item, m)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(14))) {
            ScoreRow(m, 18)
            (m.year ?: item.year?.toString())?.let { Text(raw = true, text = it, color = soft, fontSize = spx(19), fontWeight = FontWeight.Medium) }
            if (item.kind == Kind.SERIES) Text(seriesCountText(item), color = soft, fontSize = spx(19), maxLines = 1)
            else m.runtime?.takeIf { it > 0 }?.let { Text(raw = true, text = if (it >= 60) "${it / 60}h ${it % 60}min" else "$it min", color = soft, fontSize = spx(19)) }
            (item.quality ?: QualityStore.get(item.id))?.let { q -> PreviewQualityBadge(q) }
        }
        m.genres.take(3).takeIf { it.isNotEmpty() }?.let { Text(raw = true, text = it.joinToString(" · "), color = Tok.TextLow, fontSize = spx(17), maxLines = 1) }
        m.overview?.let { Text(raw = true, text = it, color = Tok.TextMid, fontSize = spx(18), lineHeight = spx(25), maxLines = 3, overflow = TextOverflow.Ellipsis) }
    }
}

/** Small badge "4K", "FHD", "HD" (outline, no fill). */
@Composable
fun PreviewQualityBadge(q: String) {
    val t = q.uppercase().let { if (it.contains("2160") || it.contains("UHD")) "4K" else it }.take(6)
    Text(raw = true, text = t, color = Color.White, fontSize = spx(16), fontWeight = FontWeight.Bold,
        modifier = Modifier.border(1.dp, Color(0x99FFFFFF), RoundedCornerShape(dpx(4))).padding(horizontal = dpx(6), vertical = dpx(1)))
}

/** Cards as a grid (favorites, My list): rows of equally wide cards. */
@Composable
fun CardGridRows(list: List<Item>, style: Int, firstReq: FocusRequester?, onOpen: (Item) -> Unit) {
    val g = LocalCardGrid.current
    val live = list.firstOrNull()?.kind == Kind.LIVE
    // Lemovie look: posters (Option B, 12 Dec 2026); the clean look's wide cards only without it
    @Suppress("NAME_SHADOWING") val style = if (FofPrefs.cleanLook && !live && !LmLook.ON) CARD_LAND else style
    // same column count as cardGrid ("Ansicht" button)
    val sz = General.cardSize.coerceIn(0, 2)
    val perRow = if (style == CARD_LAND || live) intArrayOf(7, 5, 4)[sz] else intArrayOf(9, 7, 5)[sz]
    val gap = if (style == CARD_LAND || live) g.gap else g.posterGap
    Column(Modifier.padding(start = RowPadX, end = RowPadX, top = dpx(12)), verticalArrangement = Arrangement.spacedBy(gap)) {
        list.chunked(perRow).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEachIndexed { c, it ->
                    val fr = if (r == 0 && c == 0 && firstReq != null) Modifier.focusRequester(firstReq) else Modifier
                    when {
                        it.kind == Kind.LIVE -> ChannelNowCard(it, Modifier.width(g.chan).then(fr)) { onOpen(it) }
                        style == CARD_LAND -> LandscapeCard(it, Modifier.width(g.land).restoreFocus(it.id).then(fr)) { onOpen(it) }
                        else -> PosterTile(it, Modifier.width(g.poster).restoreFocus(it.id).then(fr)) { onOpen(it) }
                    }
                }
            }
        }
    }
}

/**
 * Favorites > Channels (round 15): wide card with logo, channel name, NOW marker, title and description of the running show,
 * time and progress. Before, only the channel name was shown.
 */
@Composable
fun ChannelDetailCard(item: Item, modifier: Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) focusScale(1.04f) else 1f, FocusMotion, label = "chd")
    val shape = RoundedCornerShape(dpx(12))
    val epg by produceState<List<EpgEntry>?>(null, item.id) { value = Epg.now(item) }
    val nowE = epg?.let { Epg.current(it) }
    Column(
        modifier.height(dpx(172)).graphicsLayer { scaleX = s; scaleY = s }.focusGlow(f, shape).clip(shape)
            .background(if (f) Tok.CardFocus else CardBg)
            .border(if (f) 3.dp else 1.dp, if (f) Color.White else CardLine, shape)
            .onFocusChanged { f = it.isFocused }
            .trackFocus()
            .favKeys { Library.toggleFav(ctx, item.id) }
            .clickable(onClick = onClick)
            .padding(dpx(16))
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(dpx(16))) {
            Box(Modifier.size(dpx(78)).clip(RoundedCornerShape(dpx(10))).background(Color(0x1FFFFFFF)).padding(dpx(8)), contentAlignment = Alignment.Center) {
                if (item.logo != null) AsyncImage(item.logo, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else Text(raw = true, text = item.title.take(3).uppercase(), color = Color.White, fontSize = spx(22), fontWeight = FontWeight.ExtraBold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dpx(4))) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(8))) {
                    Text(raw = true, text = item.title, color = Tok.TextLow, fontSize = spx(15), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (nowE != null) Text("JETZT", color = OnAccent, fontSize = spx(11), fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.clip(RoundedCornerShape(dpx(4))).background(Accent1).padding(horizontal = dpx(6), vertical = dpx(1)))
                }
                Text(
                    raw = true, text = nowE?.title ?: if (epg == null) "" else "Kein Programm verfügbar",
                    color = Color.White, fontSize = spx(21), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (nowE != null) Text(raw = true, text = hhmm(nowE.start) + " – " + hhmm(nowE.end) + "  ·  " + ((nowE.end - nowE.start) / 60) + " Min", color = Tok.TextLow, fontSize = spx(14), maxLines = 1)
                if (nowE != null && nowE.desc.isNotBlank()) Text(raw = true, text = nowE.desc, color = Tok.TextMid, fontSize = spx(15), lineHeight = spx(20), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        val frac = if (nowE == null) 0f else ((System.currentTimeMillis() / 1000 - nowE.start).toFloat() / (nowE.end - nowE.start).coerceAtLeast(1)).coerceIn(0f, 1f)
        Box(Modifier.padding(top = dpx(10)).fillMaxWidth().height(dpx(4)).clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF))) {
            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Accent1))
        }
    }
}

/** Favorites > Channels: three wide cards per row (two for "Large"). */
@Composable
fun ChannelDetailRows(list: List<Item>, firstReq: FocusRequester?, onOpen: (Item) -> Unit) {
    val perRow = intArrayOf(4, 3, 2)[General.cardSize.coerceIn(0, 2)]
    Column(Modifier.padding(start = RowPadX, end = RowPadX, top = dpx(12)), verticalArrangement = Arrangement.spacedBy(dpx(16))) {
        list.chunked(perRow).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(dpx(16))) {
                row.forEachIndexed { c, it ->
                    ChannelDetailCard(it, Modifier.weight(1f).then(if (r == 0 && c == 0 && firstReq != null) Modifier.focusRequester(firstReq) else Modifier)) { onOpen(it) }
                }
                // fill missing slots so all cards stay equally wide
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Outlined rank number of the Top 10 row (drawn as a stroke, like TryBox / Netflix). */
@Composable
fun Top10Number(rank: Int) {
    androidx.compose.foundation.text.BasicText(
        rank.toString(),
        Modifier.padding(bottom = dpx(2)),
        style = androidx.compose.ui.text.TextStyle(
            // Quiet (Option B): a thin grey outline that sits behind the cover instead of competing with it
            color = Color(0x6BFFFFFF),
            fontSize = spx(if (rank == 10) 190 else 230),
            fontWeight = FontWeight.Black,
            letterSpacing = (-14).sp,
            lineHeight = spx(200),
            drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 5f)
        ),
        maxLines = 1
    )
}

/**
 * TryBox-style spotlight card ("We think you'll love this!"): wide scene picture, the official title logo at the
 * bottom left and Play / More info under it. OK opens the title (Play lives on the detail page).
 */
@Composable
fun SpotlightCard(item: Item, modifier: Modifier, onClick: () -> Unit) {
    MainSampler.firstCard()   // any Home card counts as "home usable" (perf-test: home posters after restart)
    val m = rememberMeta(item)
    val full = rememberFullMeta(item, m)
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) focusScale(1.035f) else 1f, FocusMotion, label = "spot")
    val shape = RoundedCornerShape(dpx(16))
    val rowF = LocalRowFocus.current
    val dimA by animateFloatAsState(if (rowF && !f && !FofPrefs.cleanLook) 0.55f else 1f, tween(if (Look.motion == 0) 0 else 320), label = "spotDim")
    val img = m?.backdrop?.let { cardBackdrop(it) } ?: m?.poster?.let { cardPoster(it) } ?: item.logo
    Box(
        modifier.aspectRatio(1.78f).graphicsLayer { scaleX = s; scaleY = s }.focusGlow(f, shape).clip(shape)
            .background(remember(item, Surf2) { Brush.linearGradient(listOf(colorFor(item).copy(alpha = .75f), Surf2)) })
            .border(if (f) 3.dp else 0.dp, if (f) Color.White else Color.Transparent, shape)
            .billboardFocus(item) { f = it }
            .trackFocus()
            .clickable(onClick = onClick)
    ) {
        if (img == null) ArtPlaceholder(item, Modifier.fillMaxSize(), showTitle = false)
        else AsyncImage(img, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0x99000000), 0.55f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xCC000000))))
        Column(Modifier.align(Alignment.BottomStart).padding(start = dpx(22), bottom = dpx(20)), verticalArrangement = Arrangement.spacedBy(dpx(14))) {
            HeroTitle(item, full, 34, dpx(260), dpx(80))
            Row(horizontalArrangement = Arrangement.spacedBy(dpx(10))) {
                SpotChip("Play", AIcon.Play, true)
                SpotChip("More info", AIcon.Info, false)
            }
        }
        Box(Modifier.fillMaxSize().drawBehind { val d = 1f - dimA; if (d > 0.01f) drawRect(Color.Black.copy(alpha = d)) })
    }
}

@Composable
private fun SpotChip(text: String, icon: AIcon, primary: Boolean) {
    val shape = RoundedCornerShape(50)
    val ink = if (primary) Color(0xFF0A0A0C) else Color.White
    Row(
        Modifier.height(dpx(38)).clip(shape).background(if (primary) Color.White else Color(0x66505056)).padding(horizontal = dpx(16)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(8))
    ) {
        AppIcon(icon, ink, size = dpx(16))
        Text(text, color = ink, fontSize = spx(15), fontWeight = FontWeight.SemiBold, maxLines = 1, raw = true)
    }
}

/**
 * Watch progress per title and the titles with new episodes, worked out once per change of the lists. Every card used
 * to search both lists while it was built, so a glide through a row (and every progress save) paid it per card.
 */
internal val ProgressById = androidx.compose.runtime.derivedStateOf {
    val m = HashMap<String, Float>()
    for (e in WatchStore.entries) if (!e.next && e.dur > 0L && e.pos > 0L && e.itemId !in m) m[e.itemId] = (e.pos.toFloat() / e.dur).coerceIn(0f, 1f)
    m
}
internal val NewEpIds = androidx.compose.runtime.derivedStateOf { NewEpisodes.list.mapTo(HashSet()) { it.id } }

/** Current year, read once (not per card and frame). */
val THIS_YEAR: Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)

/** Titles in today's Top 10 (for the corner tag on every card in the app). */
object Top10 { var ids by mutableStateOf<Set<String>>(emptySet()) }

/** Netflix-style "TOP 10" corner tag. */
@Composable
fun Top10Tag(modifier: Modifier = Modifier) {
    Column(
        modifier.width(dpx(30)).background(Color(0xFFE60023), RoundedCornerShape(bottomStart = dpx(4))).padding(vertical = dpx(3)),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(raw = true, text = "TOP", color = Color.White, fontSize = spx(8), lineHeight = spx(9), fontWeight = FontWeight.Black, maxLines = 1)
        Text(raw = true, text = "10", color = Color.White, fontSize = spx(13), lineHeight = spx(14), fontWeight = FontWeight.Black, maxLines = 1)
    }
}

/** Netflix-style red strip at the bottom of a cover ("New Episodes", "Recently Added"). */
@Composable
fun RedStrip(text: String, modifier: Modifier = Modifier) {
    Text(raw = true, text = text, color = Color.White, fontSize = spx(12), fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = modifier.background(Color(0xFFE60023), RoundedCornerShape(topStart = dpx(4), topEnd = dpx(4)))
            .padding(horizontal = dpx(9), vertical = dpx(3)))
}

/** Title logo when TMDB has one, otherwise the title in bold (expanded card preview). */
@Composable
private fun TitleOrLogo(item: Item, m: Meta) {
    Box(Modifier.heightIn(max = dpx(70))) { HeroTitle(item, m, 28, dpx(320), dpx(70)) }
}

/**
 * Netflix-style "% Match": the title's audience score, lifted when its genres are among this profile's liked genres
 * and lowered for genres the profile said no to. Null without a score.
 */
fun matchPercent(c: android.content.Context, m: Meta): Int? {
    val r = m.rating ?: return null
    val liked = Taste.genres(c); val no = Taste.genresNo(c)
    val hit = m.genres.count { g -> liked.any { it.equals(g, true) } }
    val miss = m.genres.count { g -> no.any { it.equals(g, true) } }
    return (r * 9.0 + 12 + hit * 6 - miss * 12).toInt().coerceIn(40, 99)
}

/**
 * Focus request that reports whether it landed. Newer Compose versions no longer throw when nothing can take the focus –
 * they return false – so `runCatching { requestFocus() }.isFailure` missed failed requests (a "Down" that went nowhere).
 */
internal fun FocusRequester.tryFocus(): Boolean = runCatching { val r: Any? = requestFocus(); r != false }.getOrDefault(false)

// ------------------------------------------------------------------ Web look on the TV (Med, 13 Dec 2026)
// The TV Home's top picture matches the website and Mac app (web-sources.css "Web cinema layout"): centered title,
// one meta line, two lines of description, a white Play pill and grey pills, small centered dots and three more picks
// stacked on the right. Everything stays native and cheap to draw: no blur, no shadows, no per-frame animation.

/** "2026 · Movie · ★ 7.4 · Horror · 109 min", centered under the title like the website. */
@Composable
fun WebMetaLine(item: Item, m: Meta?) {
    val parts = ArrayList<String>()
    (m?.year ?: item.year?.toString())?.take(4)?.let { parts.add(it) }
    parts.add(Lang.tr(if (item.kind == Kind.SERIES) "Series" else "Movie"))
    m?.rating?.takeIf { it > 0.0 }?.let { parts.add("★ " + String.format(java.util.Locale.US, "%.1f", it)) }
    m?.genres?.firstOrNull()?.let { parts.add(it) }
    if (item.kind != Kind.SERIES) m?.runtime?.takeIf { it > 0 }?.let { parts.add("$it min") }
    Text(raw = true, text = parts.joinToString("  ·  "), color = Color.White, fontSize = spx(17), fontWeight = FontWeight.SemiBold, maxLines = 1)
}

/** The website's hero buttons: rounded pills. Play is white; the others are light glass. The selected one is white,
 *  slightly larger and ringed, so it is always clear where the remote is. */
@Composable
fun WebPill(text: String, icon: AIcon?, primary: Boolean, modifier: Modifier = Modifier, h: Int = 52, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) focusScale(1.035f) else 1f, FocusMotion, label = "webpill")
    // Premium (T-315): full pill shape like the Apple TV app
    val rad = if (Premium.on) dpx(h) / 2 else dpx(9)
    val shape = RoundedCornerShape(rad)
    val ink = if (f || primary) Color(0xFF111111) else Color.White
    val ringPad = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.toPx() }
    Row(
        modifier.graphicsLayer { scaleX = s; scaleY = s }
            .drawBehind {
                if (f) drawRoundRect(Color(0x99FFFFFF), topLeft = Offset(-ringPad, -ringPad), size = Size(size.width + ringPad * 2, size.height + ringPad * 2),
                    cornerRadius = CornerRadius(rad.toPx() + ringPad), style = Stroke(ringPad * 0.6f))
            }
            .height(dpx(h)).widthIn(min = dpx(120))
            .background(if (f || primary) Color.White else Color(0xB3222224), shape)
            .then(if (f || primary) Modifier else Modifier.border(1.dp, Color(0x2BFFFFFF), shape))
            .onFocusChanged { f = it.isFocused }
            .trackFocus()
            .clickable(onClick = onClick)
            .padding(horizontal = dpx(22)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dpx(10), Alignment.CenterHorizontally)
    ) {
        if (icon != null) AppIcon(icon, ink, size = dpx(h * 0.34f))
        Text(raw = true, text = Lang.tr(text), color = ink, fontSize = spx(h * 0.34f), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Option B hero title (Med, 17 Dec 2026): clean bold type, left-aligned, lines balanced so no lonely word wraps. */
@Composable
fun HeroTextTitle(title: String) {
    // Premium (T-315): larger, tighter type on a wider line
    val p = Premium.on
    Text(raw = true, text = title, color = Color.White, fontSize = spx(if (p) 86 else 64), lineHeight = spx(if (p) 86 else 66), fontWeight = FontWeight.ExtraBold,
        letterSpacing = (if (p) -2.8 else -1.6).sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = dpx(if (p) 860 else 560)),
        style = androidx.compose.ui.text.TextStyle(lineBreak = androidx.compose.ui.text.style.LineBreak.Heading))
}

/** Option B meta line: "2026 · Documentary · 2 h 55 min · ★ 7.9", the year in white, the rest quieter. */
@Composable
fun HeroMetaB(item: Item, m: Meta?) {
    val year = (m?.year ?: item.year?.toString())?.take(4)
    val rest = ArrayList<String>()
    rest.add(m?.genres?.firstOrNull() ?: Lang.tr(if (item.kind == Kind.SERIES) "Series" else "Movie"))
    if (item.kind != Kind.SERIES) m?.runtime?.takeIf { it > 0 }?.let { rest.add(TitleText.runtime(it)) }
    m?.rating?.takeIf { it > 0.0 }?.let { rest.add("★ " + String.format(java.util.Locale.US, "%.1f", it)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (year != null) Text(raw = true, text = "$year  ·  ", color = Color.White, fontSize = spx(17), fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(raw = true, text = rest.joinToString("  ·  "), color = Color(0xB8FFFFFF), fontSize = spx(17), fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Round icon button next to the hero pills (Option B "Details"): glass at rest, white and ringed when selected. */
@Composable
fun WebRoundButton(icon: AIcon, label: String, h: Int = 50, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) focusScale(1.07f) else 1f, if (Look.motion == 0) snap() else tween(120), label = "webround")
    val ringPad = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.toPx() }
    Box(
        Modifier.graphicsLayer { scaleX = s; scaleY = s }
            .drawBehind {
                if (f) drawCircle(Color(0x99FFFFFF), radius = size.minDimension / 2 + ringPad, style = Stroke(ringPad * 0.6f))
            }
            .size(dpx(h))
            .background(if (f) Color.White else Color(0x2BFFFFFF), CircleShape)
            .then(if (f) Modifier else Modifier.border(1.dp, Color(0x2BFFFFFF), CircleShape))
            .onFocusChanged { f = it.isFocused }
            .trackFocus()
            .semantics { contentDescription = label }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { AppIcon(icon, if (f) Color(0xFF111111) else Color.White, size = dpx(h * 0.44f)) }
}

/** One of the three picks stacked at the right of the top picture: its scene, dimmed, with its title logo. */
@Composable
fun WebHeroPick(item: Item, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) focusScale(1.05f) else 1f, if (Look.motion == 0) snap() else tween(120), label = "webpick")
    val shape = RoundedCornerShape(dpx(14))
    val m = rememberMeta(item)
    Box(
        modifier.graphicsLayer { scaleX = s; scaleY = s }
            .aspectRatio(2.32f).clip(shape).background(Color(0xFF13171C))
            .border(if (f) 2.5.dp else 1.dp, if (f) Color.White else Color(0x17FFFFFF), shape)
            .onFocusChanged { f = it.isFocused }
            .trackFocus()
            .clickable(onClick = onClick)
    ) {
        m?.backdrop?.let { AsyncImage(cardBackdrop(it), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        // Same dimming as the website (picture at 69 %), as one flat layer instead of image transparency
        Box(Modifier.fillMaxSize().background(Color(0x4F000000)))
        Box(Modifier.align(Alignment.BottomStart).padding(start = dpx(16), bottom = dpx(12))) {
            HeroTitle(item, m, 20, dpx(190), dpx(52))
        }
    }
}


/** One entry of the website's "Top 10 on FOF" list as a row tile: rank, small cover, title, year and rating. */
@Composable
fun WebTop10Tile(item: Item, rank: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) focusScale(1.04f) else 1f, if (Look.motion == 0) snap() else tween(120), label = "webtop10")
    val shape = RoundedCornerShape(dpx(12))
    val m = rememberMeta(item)
    Row(
        modifier.width(dpx(440)).height(dpx(150)).graphicsLayer { scaleX = s; scaleY = s }.clip(shape)
            .background(if (f) Color(0xFF1C1F24) else Color(0xFF10151B))
            .border(if (f) 2.5.dp else 1.dp, if (f) Color.White else Color(0x14FFFFFF), shape)
            .onFocusChanged { f = it.isFocused }
            .trackFocus()
            .clickable(onClick = onClick)
            .padding(horizontal = dpx(18), vertical = dpx(14)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dpx(16))
    ) {
        Text(raw = true, text = "%02d".format(rank), color = Color(0xFFF5F5F7), fontSize = spx(26), fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Box(Modifier.width(dpx(82)).fillMaxHeight().clip(RoundedCornerShape(dpx(6))).background(Color(0xFF1A1E24))) {
            m?.poster?.let { AsyncImage(cardPoster(it), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dpx(5))) {
            Text(raw = true, text = item.title, color = Color.White, fontSize = spx(20), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull((m?.year ?: item.year?.toString())?.take(4), m?.rating?.takeIf { it > 0.0 }?.let { "★ " + String.format(java.util.Locale.US, "%.1f", it) })
            if (meta.isNotEmpty()) Text(raw = true, text = meta.joinToString("  ·  "), color = Color(0x9EFFFFFF), fontSize = spx(16), fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}


/** Title page buttons: the website's pills in the web look, the slanted plates otherwise. */
@Composable
fun DetailHeroButton(text: String, icon: AIcon, primary: Boolean, modifier: Modifier = Modifier, h: Int = 50, onClick: () -> Unit) {
    if (LmLook.ON) WebPill(text, icon, primary, modifier, h, onClick) else HeroButton(text, icon, primary, modifier, h, onClick)
}

/** Title page meta of the website (.lmd .meta and .dgen): "★ 7.4 · 2026 · 109 min", then up to three genres. */
@Composable
fun WebDetailMeta(item: Item, m: Meta?, seasons: Int) {
    val parts = ArrayList<String>()
    m?.rating?.takeIf { it > 0.0 }?.let { parts.add("★ " + String.format(java.util.Locale.US, "%.1f", it)) }
    (m?.year ?: item.year?.toString())?.take(4)?.let { parts.add(it) }
    if (item.kind == Kind.SERIES) { if (seasons > 0) parts.add("$seasons " + Lang.tr(if (seasons == 1) "Season" else "Seasons")) }
    else m?.runtime?.takeIf { it > 0 }?.let { parts.add(if (it >= 60) "${it / 60}h ${it % 60}min" else "$it min") }
    Column(verticalArrangement = Arrangement.spacedBy(dpx(6))) {
        if (parts.isNotEmpty()) Text(raw = true, text = parts.joinToString("  ·  "), color = Color.White, fontSize = spx(17), fontWeight = FontWeight.SemiBold, maxLines = 1)
        val g = m?.genres?.take(3).orEmpty()
        if (g.isNotEmpty()) Text(raw = true, text = g.joinToString("  ·  "), color = Color(0x9EFFFFFF), fontSize = spx(15), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
