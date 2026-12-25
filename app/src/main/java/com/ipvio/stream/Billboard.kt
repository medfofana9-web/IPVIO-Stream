package com.ipvio.stream

import androidx.compose.animation.Crossfade
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/*
 * Round 17b – "Cinematic Remake" of the home screen (design "IPVIO Cinematic Remake", picture 1):
 *  - The whole screen shows the scene image of the selected title (soft crossfade, slow zoom).
 *  - Top left are title, ratings, year, genre, length and description of this title (billboard).
 *  - The selected row stays in the lower half (PivotSpec), rows above disappear.
 *  - In the selected row the other cards step back (darkened), the selected one grows.
 */

/** Last selected movie/series (set by the cards); the home screen shows it in the background. */
object Billboard {
    var focused by mutableStateOf<Item?>(null)
    /** true while the focus is on a title card (not in the big picture, on the tiles or in the sidebar). */
    var cardFocus by mutableStateOf(false)
    /** Position of the selected card (to compute the top edge of its row, see hiding in HomeScreen). */
    var focusCo: LayoutCoordinates? = null
    /** true while the background with the info at the top is really shown (then the big picture pauses). */
    var active by mutableStateOf(false)
    fun mark(item: Item) {
        if (item.kind == Kind.LIVE) return
        cardFocus = true
        if (focused?.id != item.id) focused = item
    }
}

/** Like onFocusChanged for title cards: reports the focus, marks the title for the background and remembers the card's position. */
fun Modifier.billboardFocus(item: Item, onFocus: (Boolean) -> Unit): Modifier = composed {
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // onPlaced, not onGloballyPositioned (6 Dec 2026): the latter ran for every visible card on every frame while Home
    // scrolled up or down. The coordinates object stays the same, and its position is read live when needed.
    this.onPlaced { holder[0] = it }.onFocusChanged { s ->
        onFocus(s.isFocused)
        if (s.isFocused) { Billboard.mark(item); Billboard.focusCo = holder[0] }
    }
}

/** true while the row containing a card has the focus (the other cards are darkened). */
val LocalRowFocus = compositionLocalOf { false }

/**
 * Keeps the selected element of a list at a fixed height ([pivot] = fraction of the height where the top edge sits).
 * Very large elements (the big picture at the top) are only brought into view as far as necessary, as before.
 */
@OptIn(ExperimentalFoundationApi::class)
class PivotSpec(private val pivot: Float, private val keepFirst: Boolean = false, private val list: () -> androidx.compose.foundation.lazy.LazyListState) : BringIntoViewSpec {
    @Suppress("OVERRIDE_DEPRECATION")
    // A spring, not a tween: each Down press only moves the target and the list keeps its speed. A 300 ms tween started
    // again from standstill on every press (accelerate, brake, accelerate …), which made held or quick presses look uneven.
    // Stiffness 520 (was 1500): one press now glides for about a quarter second like Stremio instead of snapping in ~0.1 s.
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
        if (Look.motion == 0) tween(1) else androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 520f)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (size >= containerSize * 0.45f) return SmoothSpec.calculateScrollDistance(offset, size, containerSize)
        // [keepFirst]: a button inside the first element (the featured game) shows that element from its top edge; the pivot
        // scrolled its upper half, with the first team's name, behind the tabs
        if (keepFirst) {
            val s = list(); val top = s.layoutInfo.visibleItemsInfo.firstOrNull()
            if (top != null && top.index == 0 && offset + size <= top.offset + top.size) {
                val back = -s.firstVisibleItemScrollOffset.toFloat()
                return if (back > -2f) 0f else back
            }
        }
        val d = offset - containerSize * pivot
        // 17c: At the start/end of the list it cannot go further – then ask for nothing more (otherwise the list keeps trying endlessly,
        // which keeps the Fire TV busy permanently). Ignore small remainders.
        val st = list()
        if (d < 0f && !st.canScrollBackward) return 0f
        if (d > 0f && !st.canScrollForward) return 0f
        return if (kotlin.math.abs(d) < 2f) 0f else d
    }
}

/**
 * Fof TV: the title the focus has rested on for [ms]. While the remote is held or pressed quickly the big picture and its
 * info stay put, so no full-screen image is loaded, decoded and cross-faded for every card passed (that made scrolling stutter).
 */
@Composable
fun <T> rememberSettled(value: T, ms: Long): T {
    var settled by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (settled == null) { settled = value; return@LaunchedEffect }
        kotlinx.coroutines.delay(ms)
        settled = value
    }
    return settled
}

/** Full-screen background with the scene image of the title; without an image a gradient from the title color. */
@Composable
fun BillboardBackdrop(item0: Item?, modifier: Modifier = Modifier) {
    val item = rememberSettled(item0, 450)
    // One cached layer: picture and both gradients are painted once and reused every frame while the rows move on
    // top (measured on an onn 4K: the graphics chip was the bottleneck, with four full-screen fills per frame)
    val clean = FofPrefs.cleanLook
    val actx = androidx.compose.ui.platform.LocalContext.current
    Box(modifier.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.background(if (clean) Color.Transparent else Bg)) {
        // 17c: calm picture (no constant zoom), medium image size (w780) instead of full resolution – saves memory and computing time
        // Lite (2-3 GB TVs): no crossfade, as Lite promises; two full-screen pictures per frame for 320 ms on every title
        // change made Home and TV Shows GPU-bound (#49, #56)
        Crossfade(item, animationSpec = tween(if (Look.motion == 0 || Lite.on) 0 else 320), label = "bb") { it0 ->
            if (it0 != null) {
                val m = rememberMeta(it0)
                val url = m?.backdrop?.let { b -> cardBackdrop(b) } ?: m?.poster?.let { p -> cardPoster(p) }
                if (url != null) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopEnd)
                else ArtPlaceholder(it0, Modifier.fillMaxSize(), showTitle = false)
            }
        }
        val end = if (clean) Bg.copy(alpha = 0f) else Bg
        if (Lite.on) {
            // Lite (#49, #56, decided by Med 29 Nov 2026): one fade from the top right (picture) to the bottom left (text and
            // rows) instead of two full-screen gradients; the layer is repainted on every title change
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(
                0f to Color.Transparent, 0.42f to Bg.copy(alpha = .55f), 0.7f to Bg.copy(alpha = .88f), 1f to if (clean) Bg.copy(alpha = .7f) else Bg,
                start = androidx.compose.ui.geometry.Offset(Float.POSITIVE_INFINITY, 0f),
                end = androidx.compose.ui.geometry.Offset(0f, Float.POSITIVE_INFINITY))))
        } else {
            // Gradients: strong on the left (text), at the bottom into the background (rows), subtle at the top
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Bg, 0.24f to Bg.copy(alpha = .94f), 0.48f to Bg.copy(alpha = .5f), 0.72f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Bg.copy(alpha = .5f), 0.16f to Color.Transparent, 0.38f to Color.Transparent, 0.58f to Bg.copy(alpha = if (clean) .6f else .82f), 0.82f to end)))
        }
        // Each title brings its own mood: a deep glow in the artwork's color
        val mm = item?.let { rememberMeta(it) }
        val moodUrl = mm?.backdrop?.let { cardBackdrop(it) } ?: mm?.poster?.let { cardPoster(it) }
        if (clean) androidx.compose.runtime.LaunchedEffect(moodUrl) { if (moodUrl != null) AppGlow.art(actx, moodUrl) }
        else MoodGlow(moodUrl)
    }
}

/** Info about the selected title at the top left (like the big picture, but for every selected title). */
@Composable
fun BillboardInfo(item0: Item, modifier: Modifier = Modifier) {
    val item = rememberSettled(item0, 350)
    Crossfade(item, animationSpec = tween(if (Look.motion == 0) 0 else 220), label = "bbi", modifier = modifier) { c ->
        val m = rememberFullMeta(c, rememberMeta(c))
        Column(Modifier.widthIn(max = dpx(980)), verticalArrangement = Arrangement.spacedBy(dpx(14))) {
            Kicker(Lang.tr(kindLabel(c.kind)) + (qualityOf(c)?.let { q -> "  ·  " + q.uppercase() } ?: ""))
            // The info block must fit into the space above the selected row: title always single-line (long titles smaller),
            // description at most two lines. Otherwise it runs into the row title.
            val tsz = if (c.title.length <= 24) 84 else if (c.title.length <= 34) 66 else 54
            // Apple TV style: the official title logo when there is one, otherwise the title in large type
            HeroTitle(c, m, tsz, dpx(620), dpx(150))
            HeroMetaLine(c, m, dots = false)
            m?.overview?.takeIf { it.isNotBlank() }?.let {
                Text(raw = true, text = TitleText.short(it, 170), color = Tok.TextMid, fontSize = spx(20), lineHeight = spx(29), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Netflix-style type tag over the title: a red "F" and the kind in spaced grey letters. */
@Composable
fun Kicker(text: String, raw: Boolean = true) {
    // Lemovie look: a red tag ("MOVIE", "SERIES") instead of the F and spaced grey letters
    if (LmLook.ON) { LmChip((if (raw) text else Lang.tr(text)).uppercase(), red = true); return }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(10))) {
        Text(raw = true, text = "F", color = Color(0xFFE60023), fontSize = spx(24), fontWeight = FontWeight.Black)
        Text(raw = raw, text = text.uppercase(), color = Color(0xFFB3B3B3), fontSize = spx(15), fontWeight = FontWeight.Bold, letterSpacing = 4.sp, maxLines = 1)
    }
}

