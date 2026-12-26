package com.ipvio.stream

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MenuIcon(id: Int, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(26.dp)) {
        val s = size.minDimension
        // Stroke width in proportion to size (like the outline icons in the design)
        val sw = Stroke(width = maxOf(1.4.dp.toPx(), s * 0.085f), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = sw.width
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(x1 * s, y1 * s), Offset(x2 * s, y2 * s), strokeWidth = w, cap = StrokeCap.Round)
        fun rect(x: Float, y: Float, rw: Float, rh: Float, r: Float) =
            drawRoundRect(color, topLeft = Offset(x * s, y * s), size = Size(rw * s, rh * s), cornerRadius = CornerRadius(r * s), style = sw)
        // Icons as in the design draft (outline style)
        when (id) {
            0 -> { // Home: house
                val p = Path().apply {
                    moveTo(.12f * s, .5f * s); lineTo(.5f * s, .15f * s); lineTo(.88f * s, .5f * s)
                    moveTo(.22f * s, .44f * s); lineTo(.22f * s, .86f * s); lineTo(.78f * s, .86f * s); lineTo(.78f * s, .44f * s)
                }
                drawPath(p, color, style = sw)
            }
            1 -> { // Movies: film strip
                rect(.14f, .14f, .72f, .72f, .1f)
                line(.32f, .14f, .32f, .86f); line(.68f, .14f, .68f, .86f)
                line(.14f, .38f, .32f, .38f); line(.14f, .62f, .32f, .62f)
                line(.68f, .38f, .86f, .38f); line(.68f, .62f, .86f, .62f)
            }
            2 -> { // Series: clapperboard
                rect(.12f, .38f, .76f, .48f, .08f)
                val p = Path().apply {
                    moveTo(.12f * s, .38f * s); lineTo(.16f * s, .2f * s); lineTo(.86f * s, .12f * s); lineTo(.88f * s, .3f * s); close()
                }
                drawPath(p, color, style = sw)
                line(.36f, .17f, .42f, .34f); line(.6f, .14f, .66f, .32f)
            }
            3 -> { // Live TV: television with antenna
                rect(.1f, .3f, .8f, .56f, .1f)
                line(.34f, .12f, .5f, .3f); line(.66f, .12f, .5f, .3f)
            }
            4 -> { // Search: magnifying glass
                drawCircle(color, radius = .26f * s, center = Offset(.44f * s, .44f * s), style = sw)
                line(.63f, .63f, .86f, .86f)
            }
            5 -> { // Settings: gear
                val c = Offset(.5f * s, .5f * s)
                for (k in 0 until 8) {
                    val a = Math.toRadians(k * 45.0)
                    val cx = kotlin.math.cos(a).toFloat(); val cy = kotlin.math.sin(a).toFloat()
                    drawLine(color, Offset(c.x + cx * .3f * s, c.y + cy * .3f * s), Offset(c.x + cx * .4f * s, c.y + cy * .4f * s), strokeWidth = w * 1.5f, cap = StrokeCap.Round)
                }
                drawCircle(color, radius = .27f * s, center = c, style = sw)
                drawCircle(color, radius = .1f * s, center = c, style = sw)
            }
            6 -> { // EPG: list with dots
                for (y in listOf(.26f, .5f, .74f)) {
                    drawCircle(color, radius = .055f * s, center = Offset(.18f * s, y * s))
                    line(.34f, y, .88f, y)
                }
            }
            7 -> { // Favorites: heart
                val p = Path().apply {
                    moveTo(.5f * s, .84f * s)
                    cubicTo(.08f * s, .56f * s, .06f * s, .2f * s, .3f * s, .18f * s)
                    cubicTo(.42f * s, .17f * s, .48f * s, .26f * s, .5f * s, .32f * s)
                    cubicTo(.52f * s, .26f * s, .58f * s, .17f * s, .7f * s, .18f * s)
                    cubicTo(.94f * s, .2f * s, .92f * s, .56f * s, .5f * s, .84f * s)
                    close()
                }
                drawPath(p, color, style = sw)
            }
            8 -> { // My List: bookmark
                val p = Path().apply {
                    moveTo(.26f * s, .12f * s); lineTo(.74f * s, .12f * s); lineTo(.74f * s, .88f * s)
                    lineTo(.5f * s, .68f * s); lineTo(.26f * s, .88f * s); close()
                }
                drawPath(p, color, style = sw)
            }
            9 -> { // History: clock with hands
                drawCircle(color, radius = .38f * s, center = Offset(.5f * s, .5f * s), style = sw)
                line(.5f, .5f, .5f, .28f)
                line(.5f, .5f, .66f, .6f)
            }
            10 -> { // Sport: ball with seams
                val c = Offset(.5f * s, .5f * s)
                drawCircle(color, radius = .36f * s, center = c, style = sw)
                drawArc(color, 200f, 140f, false, topLeft = Offset(.14f * s, .02f * s), size = Size(.72f * s, .5f * s), style = sw)
                drawArc(color, 20f, 140f, false, topLeft = Offset(.14f * s, .48f * s), size = Size(.72f * s, .5f * s), style = sw)
            }
            else -> {
                for (y in listOf(.26f, .5f, .74f)) line(.12f, y, .88f, y)
            }
        }
    }
}

// Sidebar (round 14): collapsed only icons (always visible), with focus it expands over the content and shows the texts
private val SidebarBg: Color get() = if (KidsMode.on) Look.bg else Color.Black
private val SidebarInk = Color(0xFFCFCFD6)

/** Position and style of the sidebar (round 20): left, right or top; icons only or always with text. */
object SidebarPrefs {
    const val LEFT = 0
    const val RIGHT = 1
    const val TOP = 2
    val POS_NAMES = listOf("Links", "Rechts", "Oben")
    var pos by mutableIntStateOf(TOP)
        private set
    /** Always with text (otherwise icons only, texts when entering). */
    var labels by mutableStateOf(false)
        private set

    fun init(c: android.content.Context) {
        val p = Profiles.sp(c, "ipvio_side")
        // Netflix on TV: a slim icon rail on the left that opens with labels; the top pill stays as an option
        // One-time (Mac look): the slim icon rail on the left, like the Mac app
        if (!p.getBoolean("mac_v1", false)) p.edit().putInt("pos", LEFT).putBoolean("labels", false).putBoolean("mac_v1", true).apply()
        // One-time (premium look, Dec 2026): the menu as the centered bar at the top, like the Apple TV app and the Mac app.
        // Left or right stay available in Settings.
        if (!p.getBoolean("premium_v1", false)) p.edit().putInt("pos", TOP).putBoolean("premium_v1", true).apply()
        // One-time (TV look, decided by Med 2 Dec 2026): back to the slim rail on the left that opens with labels when
        // you press Left, like Netflix and Google TV. The top bar was the Mac's layout. Top or right stay in Settings.
        if (!p.getBoolean("tv_rail_v1", false)) p.edit().putInt("pos", LEFT).putBoolean("labels", false).putBoolean("tv_rail_v1", true).apply()
        // Cinema navigation: a single, explicit migration; users can still choose a side rail afterwards.
        if (!p.getBoolean("cinema_nav_v1", false)) p.edit().putInt("pos", TOP).putBoolean("cinema_nav_v1", true).apply()
        pos = p.getInt("pos", TOP).coerceIn(LEFT, TOP)
        labels = p.getBoolean("labels", false)
    }

    fun set(c: android.content.Context, pos: Int = this.pos, labels: Boolean = this.labels) {
        this.pos = pos.coerceIn(LEFT, TOP); this.labels = labels
        Profiles.sp(c, "ipvio_side").edit().putInt("pos", this.pos).putBoolean("labels", labels).apply()
    }

    fun align(): Alignment = when (pos) { RIGHT -> Alignment.CenterEnd; TOP -> Alignment.TopCenter; else -> Alignment.CenterStart }
}

/** TV-safe side margin: 5 % of the 1658 px design width (many TVs crop the picture's edges, "overscan"). */
val TvSafeX: androidx.compose.ui.unit.Dp get() = dpx(83)

/** Free strip above the bar at the top, so its pill stays visible on TVs that crop the upper edge. */
private val TopBarInset: androidx.compose.ui.unit.Dp get() = dpx(24)

/** Height of the bar at the top, with the free strip above it. */
val TopBarH: androidx.compose.ui.unit.Dp get() = dpx(76) + TopBarInset

/** Space for the sidebar at the content (left, right or top). */
fun Modifier.sidebarPad(underBar: Boolean = false): Modifier = when (SidebarPrefs.pos) {
    SidebarPrefs.RIGHT -> this.padding(end = DS.SidebarW)
    // Premium Home (T-315): the big picture runs under the top bar, which floats over it
    SidebarPrefs.TOP -> if (underBar) this else this.padding(top = TopBarH)
    else -> this.padding(start = DS.SidebarW)
}

/** Distance from the left to the content (only with the bar on the left). */
val SideStart: androidx.compose.ui.unit.Dp get() = if (SidebarPrefs.pos == SidebarPrefs.LEFT) DS.SidebarW else 0.dp

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Sidebar(tab: Int, onTab: (Int) -> Unit, modifier: Modifier, activeFocus: FocusRequester,
    profileFocus: FocusRequester? = null, onProfile: (() -> Unit)? = null, onFocusIn: (Boolean) -> Unit
) {
    var focusIn by remember { mutableStateOf(false) }   // = the sidebar has focus
    val ctxS = androidx.compose.ui.platform.LocalContext.current
    val pos = SidebarPrefs.pos
    // While the View live preview is open the app is only looked at: the bar does not open by itself (only "always with text" does)
    val expanded = (focusIn && !ViewLive.active) || SidebarPrefs.labels
    val fm = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    // Kids profile: no Live TV and no Sports in the menu (only movies and shows, adult titles hidden by the profile lock)
    val kids = remember(Profiles.active) { Parental.isKids(ctxS, Profiles.active) }
    val visible0 = AppSettings.menuOrder.filter { it in 0 until MenuLogic.COUNT && it !in AppSettings.menuHidden && !(kids && (it == 3 || it == MenuLogic.SPORT || it == MenuLogic.EPG)) }
    val visible = if (pos == SidebarPrefs.TOP) CinemaNav.order(visible0) else visible0
    val activeVisible = tab in visible
    // Back into the content: the direction away from the bar
    val outKey = when (pos) { SidebarPrefs.RIGHT -> Key.DirectionLeft; SidebarPrefs.TOP -> Key.DirectionDown; else -> Key.DirectionRight }
    val onPick: (Int) -> Unit = { id ->
        AppNav.focusTab = id
        HeaderFocus.returnTo = null
        onTab(id)
        scope.launch {
            delay(200)
            // As long as the sidebar still has the focus, keep trying: first the content's target,
            // then "into the content". A single attempt fails if the list is still loading.
            var n = 0
            while (focusIn && n < 14) {
                val ok = ContentFocus.tab == id && runCatching { ContentFocus.req.requestFocus() }.getOrDefault(false)
                if (ok) AppNav.focusTab = -1
                if (!ok && n >= 4) runCatching {
                    fm.moveFocus(when (pos) { SidebarPrefs.RIGHT -> FocusDirection.Left; SidebarPrefs.TOP -> FocusDirection.Down; else -> FocusDirection.Right })
                }
                delay(100)
                n++
            }
        }
    }
    val group = Modifier
        .focusProperties { enterTo { if (activeVisible) activeFocus else FocusRequester.Default } }
        // Back to the last selected element in the content (not to the element next to the menu entry)
        .onPreviewKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key == outKey) {
                ContentMemory.restore() || runCatching { ContentFocus.req.requestFocus() }.getOrDefault(false)
            } else false
        }
        .focusGroup()
        .onFocusChanged { focusIn = it.hasFocus; onFocusIn(it.hasFocus) }

    if (pos == SidebarPrefs.TOP) {
        // A single quiet navigation bar; unlike the former floating pill it never blurs or covers content.
        // Premium Home: the bar floats over the picture on a soft dark fade instead of a solid band (one gradient, no blur)
        val floatBar = Premium.on && tab == MenuLogic.HOME && !KidsMode.on
        Row(
            modifier.fillMaxWidth().height(TopBarH)
                .then(if (floatBar) Modifier.background(Brush.verticalGradient(0f to Color(0xCC000000), 1f to Color(0x00000000)))
                    else Modifier.background(if (KidsMode.on) Look.bg else Color(0xFF080809)))
                .padding(start = TvSafeX, end = TvSafeX, top = TopBarInset),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("FOF TV", raw = true, color = Color.White, fontSize = spx(24), fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Spacer(Modifier.width(dpx(30)))
            Row(
                Modifier.weight(1f).height(dpx(60)).then(group)
                    .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dpx(5))
            ) {
                // Premium (T-315): the tabs sit together in one quiet pill (flat fill and a thin edge, no blur)
                if (Premium.on) Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF1C1C20)).border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(50)).padding(dpx(4)),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(2))
                ) {
                    visible.forEach { id ->
                        PillTab(MENU_LABELS[id], id == tab, if (id == tab) Modifier.focusRequester(activeFocus) else Modifier) { onPick(id) }
                    }
                } else visible.forEach { id ->
                    PillTab(MENU_LABELS[id], id == tab, if (id == tab) Modifier.focusRequester(activeFocus) else Modifier) { onPick(id) }
                }
                if (profileFocus != null && onProfile != null) SidebarProfile(false, profileFocus, onProfile, horizontal = true)
                PillIcon(AIcon.Phone) { RemoteUi.show = true }
            }
        }
        return
    }

    val right = pos == SidebarPrefs.RIGHT
    val w by animateDpAsState(if (expanded) DS.SidebarOpenW else DS.SidebarCollapsedW, if (Look.motion == 0) snap() else tween(220), label = "sideW")
    Box(modifier.fillMaxHeight()) {
        // Expanded (only with "icons only"): darken the content behind so the texts are well readable
        // The whole page dims (not only a strip next to the menu): cards beside the open menu looked covered, not set back
        if (focusIn && !SidebarPrefs.labels) Box(
            Modifier.fillMaxWidth().fillMaxHeight().align(if (right) Alignment.CenterEnd else Alignment.CenterStart)
                .background(
                    if (right) Brush.horizontalGradient(0f to Color(0x99000000), 0.6f to Color(0xB3000000), 1f to Color(0xF2000000))
                    else Brush.horizontalGradient(0f to Color(0xF2000000), 0.4f to Color(0xB3000000), 1f to Color(0x99000000))
                )
        )
        Column(
            Modifier.width(w).fillMaxHeight().align(if (right) Alignment.CenterEnd else Alignment.CenterStart)
                // TV look: the page's picture runs under the closed rail (a soft dark fade, no hard edge); the open rail is a
                // solid dark panel so the labels read well. One brush per state, no blur (cheap on Fire TV / onn).
                .background(
                    if (expanded || KidsMode.on) SolidColor(if (KidsMode.on) SidebarBg else Color(0xF708080A))
                    else if (right) Brush.horizontalGradient(0f to Color.Transparent, 1f to Color(0xD9000000))
                    else Brush.horizontalGradient(0f to Color(0xD9000000), 1f to Color.Transparent)
                )
                .then(group)
                .padding(start = dpx(10), end = dpx(10), top = dpx(40))
        ) {
            if (profileFocus != null && onProfile != null) {
                SidebarProfile(expanded, profileFocus, onProfile)
                Spacer(Modifier.height(dpx(16)))
            } else {
                Box(Modifier.padding(start = dpx(12)).size(dpx(40)), contentAlignment = Alignment.Center) { BrandMark(Modifier.fillMaxSize()) }
                Spacer(Modifier.height(dpx(30)))
            }
            Column(verticalArrangement = Arrangement.spacedBy(dpx(6))) {
                visible.filter { it != MenuLogic.SETTINGS }.forEachIndexed { index, id ->
                    val focus = if (id == tab) Modifier.focusRequester(activeFocus) else Modifier
                    val up = if (index == 0 && profileFocus != null) Modifier.focusProperties { this.up = profileFocus } else Modifier
                    SideItem(id, MENU_LABELS[id], id == tab, expanded, focus.then(up)) { onPick(id) }
                }
            }
            // At the bottom (where the Mac app has the profile): Settings, then phone search (QR code)
            Spacer(Modifier.weight(1f))
            if (MenuLogic.SETTINGS in visible) SideItem(MenuLogic.SETTINGS, MENU_LABELS[MenuLogic.SETTINGS], tab == MenuLogic.SETTINGS, expanded,
                if (tab == MenuLogic.SETTINGS) Modifier.focusRequester(activeFocus) else Modifier) { onPick(MenuLogic.SETTINGS) }
            Spacer(Modifier.height(dpx(6)))
            PhoneSearchItem(expanded, Modifier.padding(bottom = dpx(20)))
        }
    }
}

@Composable
private fun SidebarProfile(expanded: Boolean, requester: FocusRequester, onClick: () -> Unit, horizontal: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val size = if (horizontal) Modifier.width(dpx(if (expanded) 140 else 72)) else Modifier.fillMaxWidth()
    Row(
        size.height(dpx(48)).clip(RoundedCornerShape(dpx(10)))
            .background(if (focused) Color.White else Color.Transparent)
            .focusRequester(requester).onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = "Profiles" }
            .clickable(onClick = onClick).padding(horizontal = dpx(14)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dpx(12))
    ) {
        ActiveAvatar(dpx(36))
        if (expanded) Text("Profiles", raw = true, color = if (focused) Color(0xFF0B0F19) else Color.White,
            fontSize = spx(17), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** "Phone search" button: opens the card with the QR code (see [RemoteOverlay]). */
@Composable
private fun PhoneSearchItem(expanded: Boolean, modifier: Modifier, horizontal: Boolean = false) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(dpx(10))
    val ink = if (f) Color(0xFF0B0F19) else if (RemoteHub.active) Accent1 else SidebarInk
    Row(
        (if (horizontal) modifier.height(dpx(48)) else modifier.fillMaxWidth().height(dpx(48))).clip(shape)
            .background(if (f) SolidColor(Color.White) else SolidColor(Color.Transparent))
            .onFocusChanged { f = it.isFocused }
            .clickable { RemoteUi.show = true }
            .padding(start = dpx(20), end = if (horizontal) dpx(20) else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIcon(AIcon.Phone, ink, size = dpx(24))
        if (expanded) {
            Spacer(Modifier.width(dpx(18)))
            Text("Handy-Suche", color = if (f) Color(0xFF0B0F19) else Color(0xFFCFCFD6), fontSize = spx(17),
                fontWeight = if (f) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
private fun SideItem(id: Int, label: String, active: Boolean, expanded: Boolean, modifier: Modifier, horizontal: Boolean = false, onClick: () -> Unit) {
    var fRaw by remember { mutableStateOf(false) }
    val f = fRaw && !ViewLive.active
    val shape = RoundedCornerShape(dpx(10))
    // Same as the website and Mac app (web-sources.css rail): active = white icon on a soft white tile, focus = white surface with dark ink
    val ink = if (f) Color(0xFF0B0F19) else if (active) (if (KidsMode.on) Look.accent1 else Color.White) else SidebarInk
    Row(
        (if (horizontal) modifier.height(dpx(48)) else modifier.fillMaxWidth().height(dpx(48))).clip(shape)
            .background(
                if (f) SolidColor(Color.White)
                else if (active) SolidColor(if (KidsMode.on) Look.accent1.copy(alpha = .2f) else Color(0x1FFFFFFF))
                else SolidColor(Color.Transparent)
            )
            .onFocusChanged { fRaw = it.isFocused }
            .clickable(onClick = onClick)
            .padding(start = dpx(20), end = if (horizontal) dpx(20) else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MenuIcon(id, ink, Modifier.size(dpx(24)))
        if (expanded) {
            Spacer(Modifier.width(dpx(18)))
            Text(label, color = if (f) Color(0xFF0B0F19) else if (active) Color.White else Color(0xFFDADAE0), fontSize = spx(18),
                fontWeight = if (active || f) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        }
    }
}


/** Cinema navigation: underline = current page; white surface = remote focus. */
@Composable
private fun PillTab(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var fRaw by remember { mutableStateOf(false) }
    val f = fRaw && !ViewLive.active
    val p = Premium.on
    val shape = if (p) RoundedCornerShape(50) else RoundedCornerShape(dpx(8))
    Box(
        // Premium: the selected tab is a white pill; the current tab without focus a light pill (no underline)
        modifier.height(dpx(if (p) 46 else 52)).clip(shape)
            .background(if (f) (if (p) Color.White else DS.FocusFill) else if (p && active) Color(0x2EFFFFFF) else Color.Transparent)
            .onFocusChanged { fRaw = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = dpx(if (p) 20 else 12)),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (f) (if (p) Color(0xFF0B0B0D) else DS.FocusInk) else if (active) Color.White else Color(0xFFC5C5C9),
            fontSize = spx(19), fontWeight = if (active || f) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
        if (active && !f && !p) Box(Modifier.align(Alignment.BottomCenter).width(dpx(26)).height(2.dp).background(Color.White))
    }
}

@Composable
private fun PillIcon(icon: AIcon, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        Modifier.size(dpx(42)).clip(CircleShape).background(if (f) DS.FocusFill else Color.Transparent)
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { AppIcon(icon, if (f) DS.FocusInk else if (RemoteHub.active) Accent1 else Color(0xFFB4B4B8), size = dpx(20)) }
}
