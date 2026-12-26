package com.ipvio.stream

import androidx.compose.foundation.basicMarquee
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

object ZapContext {
    var list: List<Item> = emptyList()
    /** Category from which playback was started (e.g. own channel list "L:3") – the player shows it when switching channels. */
    var key: String? = null
}

/** Remembers the last chosen category / list in Live TV (also across a restart). */
object LiveMemory {
    fun sel(c: android.content.Context): String? = Profiles.sp(c, "ipvio_live").getString("sel", null)
    fun setSel(c: android.content.Context, k: String) { Profiles.sp(c, "ipvio_live").edit().putString("sel", k).apply() }
}

/** Entering a name (new channel list, rename). */
private class NameAsk(val title: String, val initial: String, val onSave: (String) -> Unit)

/** Chosen source in Live TV with several playlists (-1 = all), valid for the running session. */
object LiveSource {
    var k by mutableIntStateOf(-1)
}

/** Held Up/Down key in the channel list: time of the last repeat event (plain field, not state, so writing it never recomposes). */
object LiveHold {
    @Volatile var lastRepeat = 0L
    /** True while the key is held (a repeat arrived within the last 300 ms). */
    fun active(): Boolean = android.os.SystemClock.uptimeMillis() - lastRepeat < 300
}

/** Reads the focused channel only here, so a focus change recomposes the backdrop and not the whole Live TV tab. */
@Composable
private fun FocusedBackdrop(focused: State<Item?>, modifier: Modifier) { LiveBackdrop(focused.value, modifier) }

@Composable
private fun FocusedNowPanel(focused: State<Item?>, fallback: Item?) { LiveNowPanel(focused.value ?: fallback) }

@Composable
fun LiveTab(liveAll: List<Item>, groupsAll: Map<String, List<Item>>, favsAll: List<Item>, onOpen: (Item) -> Unit, onPlayNow: (Item) -> Unit = onOpen) {
    val ctx = LocalContext.current
    // Several playlists: switch source with one press (All → Playlist 1 → Playlist 2 → …)
    val srcNames = PlaylistStore.sourceNames
    var manageCategories by remember { mutableStateOf(false) }
    var plOpen by remember { mutableStateOf(false) }
    var plBack by remember { mutableStateOf(false) }
    val plFocus = remember { FocusRequester() }
    // After closing the selection bring the focus back to the row (otherwise it gets lost)
    LaunchedEffect(plBack) { if (plBack) { plBack = false; runCatching { plFocus.requestFocus() } } }
    val plScope = rememberCoroutineScope()
    val srcK = if (LiveSource.k in srcNames.indices && srcNames.size > 1) LiveSource.k else -1
    val live = remember(liveAll, srcK) { if (srcK < 0) liveAll else liveAll.filter { it.src == srcK } }
    val groups = remember(groupsAll, srcK) {
        if (srcK < 0) groupsAll else LinkedHashMap<String, List<Item>>().also { m ->
            for ((g, l) in groupsAll) { val f = l.filter { it.src == srcK }; if (f.isNotEmpty()) m[g] = f }
        }
    }
    // Genres (sports, movies, documentary, kids, news, music) – detected by category and channel name
    val genres = remember(live) { LiveGenre.split(live) }
    val favs = remember(favsAll, srcK) { if (srcK < 0) favsAll else favsAll.filter { it.src == srcK } }
    CatFavs.init(ctx)
    ChannelLists.init(ctx)
    remember { LiveQuality.init(ctx) }
    // Last chosen category / list (round 14): the same one again after Back from the player and after a restart
    var sel by remember {
        val saved = LiveMemory.sel(ctx)?.takeIf { k ->
            (k == FAV_CAT && favs.isNotEmpty()) || k == "ALL" || k == "HOME" || k in groups || (LiveGenre.isGenreKey(k) && genres.containsKey(k)) || ChannelLists.byKey(k) != null || k == "REC"
        }
        mutableStateOf(saved ?: if (favs.isNotEmpty()) FAV_CAT else "ALL")
    }
    HiddenCats.init(ctx)
    // Channel name search ("SEARCH" entry): text is kept while the tab is open
    var query by remember { mutableStateOf("") }
    var showMulti by remember { mutableStateOf(false) }
    if (showMulti) MultiViewScreen(live) { showMulti = false }
    val searchReq = remember { FocusRequester() }
    // First key of the on-screen keyboard shown in the search (right side)
    val kbFirst = remember { FocusRequester() }
    val favCats = CatFavs.list.filter { it in groups && it !in HiddenCats.list }
    val myLists = ChannelLists.lists.toList()
    // Only built when an own channel list needs it (thousands of channels, not needed for opening the tab)
    val byIdLazy = remember(live) { lazy { live.associateBy { it.id } } }
    // Order: favorites, own channel lists, "New channel list", all channels, categories
    // Recordings (round 20): own category as soon as there are any
    val recs = remember(Recorder.active.size, sel == "REC") { Recorder.list(ctx).map { Recorder.itemOf(it) } }
    val names = (if (PlaylistStore.lists.size > 1) listOf("PL") else emptyList()) + listOf("HOME", "MANAGE_CATS", "GUIDE", "SEARCH", "MULTI", FAV_CAT) +
        // Sports right under the favorites (what this app is used for most), the other genres after "All channels"
        genres.keys.filter { it == "GEN:sport" || it == "GEN:ppv" } +
        (if (recs.isNotEmpty()) listOf("REC") else emptyList()) + myLists.map { ChannelListLogic.key(it) } + listOf("NEW", "ALL") + genres.keys.filter { it != "GEN:sport" && it != "GEN:ppv" } + favCats + groups.keys.filter { it !in favCats && it !in HiddenCats.list } + (if (HiddenCats.list.any { it in groups }) listOf("HIDDEN") else emptyList())
    val curList = ChannelLists.byKey(sel)
    // Own list currently being filled (OK on a channel adds it); declared early because bundling depends on it
    var addTo by remember { mutableStateOf<Int?>(null) }
    // Adding channels opens the name search (stays open: add several channels, change the search text in between)
    var addFocusTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(addFocusTick) { if (addFocusTick > 0) { kotlinx.coroutines.delay(300); runCatching { kbFirst.requestFocus() } } }
    // Name search in the background: typing stays smooth, the previous hits stay visible until the new ones are there
    val searchOn = sel == "SEARCH"
    val searchRes by produceState(if (addTo != null && query.isBlank()) live else emptyList(), live, query, addTo, searchOn) {
        if (!searchOn) return@produceState
        value = if (addTo != null && query.isBlank()) live
            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ChannelSearch.filter(live, query) }
    }
    val rawList = when {
        sel == FAV_CAT -> favs
        sel == "ALL" -> live
        sel == "SEARCH" -> searchRes
        sel == "HOME" -> emptyList()
        LiveGenre.isGenreKey(sel) -> genres[sel].orEmpty()
        sel == "REC" -> recs
        curList != null -> ChannelListLogic.resolve(curList, byIdLazy.value)
        else -> groups[sel].orEmpty()
    }
    // Quality variants of one channel as a single row (not in favorites, own lists, recordings or while filling a list)
    val bundleOn = General.bundleLive && sel != FAV_CAT && sel != "REC" && curList == null && addTo == null
    val bundled = remember(rawList, bundleOn) { if (bundleOn) LiveBundleLogic.bundle(rawList) else null }
    val list = bundled?.list ?: rawList
    val variantsOf = bundled?.variants.orEmpty()
    val firstChan = remember { FocusRequester() }
    // Back from the player: the last watched channel gets the focus (not the sidebar)
    val chanState = remember { androidx.compose.foundation.lazy.grid.LazyGridState() }
    val restoreReq = remember { FocusRequester() }
    val restoreId = remember { LastFocus.pending }
    LaunchedEffect(Unit) {
        val id = restoreId ?: return@LaunchedEffect
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return@LaunchedEffect
        runCatching { chanState.scrollToItem(maxOf(i - 2, 0)) }
        repeat(15) {
            kotlinx.coroutines.delay(80)
            if (restoreReq.tryFocus()) { LastFocus.pending = null; return@LaunchedEffect }
        }
    }
    var askDelete by remember { mutableStateOf(false) }
    val catState = remember { LazyListState() }
    var ask by remember { mutableStateOf<NameAsk?>(null) }
    SideEffect { ContentFocus.tab = 3 }
    // Selection points to a deleted list: back to "All channels"
    LaunchedEffect(sel, myLists.size) { if (ChannelListLogic.idOfKey(sel) != null && curList == null) sel = "ALL" }

    // Add a channel to an own list: in "All channels"/categories OK adds the channel (instead of starting it)
    val addList = addTo?.let { id -> myLists.firstOrNull { it.id == id } }
    fun finishAdd() { val id = addTo; addTo = null; if (id != null) sel = ChannelListLogic.PREFIX + id }
    androidx.activity.compose.BackHandler(enabled = addList != null) { finishAdd() }

    // Without a window and without a keyboard: the list is created right away with a default name (renaming works any time)
    fun newList(first: String?) {
        val id = ChannelLists.create(ctx, Lang.tr("Senderliste " + (myLists.size + 1)), first)
        sel = ChannelListLogic.PREFIX + id
        if (first == null) Toast.makeText(ctx, Lang.tr("List created. Use Add Channels to add your favorites."), Toast.LENGTH_SHORT).show()
    }

    // Round 17b: the selected channel determines the background and the big display on the right ("What is on now")
    // Kept as State and read only in FocusedBackdrop / FocusedNowPanel (see there)
    val focusedState = remember { mutableStateOf<Item?>(null) }
    val chanState2 = smoothListState()
    var lastRepeat by remember { mutableStateOf(0L) }
    // 17c: switch only after a short dwell (no loading of logo and program while paging quickly)
    var focusTarget by remember { mutableStateOf<Item?>(null) }
    // snapshotFlow instead of LaunchedEffect(focusTarget): reading the state in composition would recompose the whole tab on every focus move
    // (held Down key = dozens of recompositions per second on a Fire TV stick)
    LaunchedEffect(Unit) {
        snapshotFlow { focusTarget }.collectLatest { t -> if (focusedState.value != null) kotlinx.coroutines.delay(300); focusedState.value = t }
    }
    Box(Modifier.fillMaxSize()) {
        // Same as the Mac app: no picture behind the page, a category column with a thin edge line, channel cards on the right
        if (sel == "SEARCH") FocusedBackdrop(focusedState, Modifier.fillMaxSize())
        // Bar at the top: this column touches the screen edge, so its icons start at the TV-safe margin; the bar already
        // leaves room above, so the list starts higher and shows as many categories as before
        val atEdge = SidebarPrefs.pos == SidebarPrefs.TOP
        val edgePad = if (atEdge) dpx(47) else 0.dp
        Row(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.width(dpx(280) + edgePad).fillMaxHeight()
                    .drawBehind { drawLine(Color(0xFF111111), androidx.compose.ui.geometry.Offset(size.width - 1f, 0f), androidx.compose.ui.geometry.Offset(size.width - 1f, size.height), 1f) }
                    .padding(start = dpx(12) + edgePad, end = dpx(12)),
                state = catState, verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(top = dpx(if (atEdge) 12 else 40), bottom = dpx(24))
            ) {
                itemsIndexed(names) { _, n ->
                    val ml = ChannelLists.byKey(n)
                    if (n == "MANAGE_CATS") {
                        CatRow("My Categories", -1, false, Modifier, onFocus = {}, onRight = { manageCategories = true },
                            onFav = {}, icon = AIcon.Sliders, raw = true) { manageCategories = true }
                        return@itemsIndexed
                    }
                    if (n == "GUIDE") {
                        // TV guide as in the design: starts the last watched (otherwise first) channel of the selection and opens the guide
                        CatRow("TV-Guide", -1, false, Modifier, onFocus = {}, onRight = { runCatching { firstChan.requestFocus() } }, onFav = {}, icon = AIcon.Grid) {
                            val src = list.ifEmpty { live }
                            val ch = History.ids.firstNotNullOfOrNull { id -> src.firstOrNull { it.id == id } } ?: src.firstOrNull()
                            if (ch != null) { ZapContext.list = src; ZapContext.key = sel; AppNav.openGuide = true; onOpen(ch) }
                        }
                        return@itemsIndexed
                    }
                    if (n == "MULTI") {
                        CatRow(Lang.tr("Mehrfachansicht"), -1, false, Modifier, onFocus = {}, onRight = { runCatching { firstChan.requestFocus() } }, onFav = {}, icon = AIcon.Layers, raw = true) { showMulti = true }
                        return@itemsIndexed
                    }
                    if (n == "SEARCH") {
                        CatRow(
                            Lang.tr("Search channels") + if (query.isNotBlank()) ": $query" else "", -1, sel == "SEARCH",
                            if (sel == "SEARCH") Modifier.focusRequester(ContentFocus.req) else Modifier,
                            onFocus = { sel = "SEARCH" },
                            onRight = { runCatching { kbFirst.requestFocus() } },
                            onFav = {}, icon = AIcon.Edit, raw = true
                        ) { runCatching { kbFirst.requestFocus() } }
                        return@itemsIndexed
                    }
                    if (n == "PL") {
                        // Choose playlist (round 22): "All" (with several shown), filter one of the shown sources
                        // or activate and load another playlist – without going into the settings.
                        val pls = PlaylistStore.lists.toList()
                        val multiView = srcNames.size > 1
                        val opts = (if (multiView) listOf(Lang.tr("All Playlists")) else emptyList()) + pls.map { it.name }
                        val off = if (multiView) 1 else 0
                        val curIdx = if (multiView && srcK < 0) 0 else {
                            val si = if (multiView) srcK else 0
                            val pi = pls.indices.firstOrNull { PlaylistStore.shownIndex(it) == si } ?: PlaylistStore.active
                            pi + off
                        }
                        val lbl = Lang.tr("Playlist") + ": " + (opts.getOrNull(curIdx) ?: "")
                        Box {
                            CatRow(lbl, -1, false, Modifier.focusRequester(plFocus), onFocus = {}, onRight = { runCatching { firstChan.requestFocus() } }, onFav = {}, icon = AIcon.Download, raw = true) { plOpen = true }
                            if (plOpen) OptionPopup(opts, curIdx, { plOpen = false; plBack = true }) { pick ->
                                plOpen = false; plBack = true
                                if (multiView && pick == 0) LiveSource.k = -1
                                else {
                                    val pi = pick - off
                                    val si = PlaylistStore.shownIndex(pi)
                                    if (si >= 0) { if (multiView) LiveSource.k = si }
                                    else {
                                        LiveSource.k = -1
                                        plScope.launch { PlaylistStore.switchTo(ctx, pi) }
                                    }
                                }
                                // The chosen category may not exist in the other playlist: then "All channels"
                                sel = "ALL"
                            }
                        }
                        return@itemsIndexed
                    }
                    if (n == "SRC") {
                        val lbl = Lang.tr("Source") + ": " + (if (srcK < 0) Lang.tr("All") else srcNames[srcK])
                        CatRow(lbl, -1, false, Modifier, onFocus = {}, onRight = { runCatching { firstChan.requestFocus() } }, onFav = {}, icon = AIcon.Sliders, raw = true) {
                            LiveSource.k = if (srcK + 1 >= srcNames.size) -1 else srcK + 1
                            // The chosen category may not exist in the other source: then "All channels"
                            if (sel != FAV_CAT && sel != "ALL" && ChannelLists.byKey(sel) == null) sel = "ALL"
                        }
                        return@itemsIndexed
                    }
                    if (n == "HIDDEN") {
                        var hidMenu by remember { mutableStateOf(false) }
                        val hid = HiddenCats.list.filter { it in groups }
                        Box {
                            CatRow(Lang.tr("Ausgeblendete") + " (" + hid.size + ")", -1, false, Modifier, onFocus = {}, onRight = {}, onFav = {}, icon = AIcon.Sliders, raw = true) { hidMenu = true }
                            if (hidMenu) OptionPopup(listOf("Show all hidden channels") + hid, -1, { hidMenu = false }) { i ->
                                hidMenu = false
                                if (i == 0) HiddenCats.showAll(ctx) else HiddenCats.show(ctx, hid[i - 1])
                            }
                        }
                        return@itemsIndexed
                    }
                    if (n == "NEW") {
                        CatRow("Neue Senderliste", -1, false, Modifier, onFocus = {}, onRight = { runCatching { firstChan.requestFocus() } }, onFav = {}, icon = AIcon.Plus) { newList(null) }
                        return@itemsIndexed
                    }
                    val label = when {
                        n == FAV_CAT -> "Favoriten"
                        n == "HOME" -> "Start"
                        n == "ALL" -> "All Channels"
                        n == "REC" -> "Aufnahmen"
                        LiveGenre.isGenreKey(n) -> LiveGenre.byKey(n)?.label ?: n
                        ml != null -> ml.name
                        else -> n
                    }
                    val icon = when {
                        n == FAV_CAT || n in CatFavs.list -> AIcon.Star
                        n == "REC" -> AIcon.Download
                        n == "HOME" -> AIcon.Live
                        LiveGenre.isGenreKey(n) -> AIcon.Live
                        ml != null -> AIcon.Lists
                        else -> null
                    }
                    val count = when {
                        n == FAV_CAT -> favs.size
                        n == "ALL" -> live.size
                        n == "HOME" -> 0
                        n == "REC" -> recs.size
                        LiveGenre.isGenreKey(n) -> genres[n]?.size ?: 0
                        ml != null -> ChannelListLogic.resolve(ml, byIdLazy.value).size
                        else -> groups[n]?.size ?: 0
                    }
                    var listMenu by remember { mutableStateOf(false) }
                    var catMenu by remember { mutableStateOf(false) }
                    val plainCat = ml == null && n != FAV_CAT && n != "ALL" && n != "REC" && n != "HOME" && !LiveGenre.isGenreKey(n) && groups.containsKey(n)
                    Box {
                        CatRow(
                            label, count, n == sel,
                            if (n == sel) Modifier.focusRequester(ContentFocus.req) else Modifier,
                            onFocus = { sel = n }, onRight = { runCatching { firstChan.requestFocus() } },
                            onFav = { if (ml != null) listMenu = true else if (plainCat) catMenu = true else if (n != FAV_CAT && n != "ALL" && n != "REC" && !LiveGenre.isGenreKey(n)) CatFavs.toggle(ctx, n) },
                            icon = icon, raw = ml != null
                        ) { runCatching { firstChan.requestFocus() } }
                        // Menu of a provider category: favorite on/off, hide
                        if (catMenu && plainCat) OptionPopup(listOf(if (n in CatFavs.list) "Remove from Favorites" else "Add to Favorites", "Kategorie ausblenden"), -1, { catMenu = false }) { i ->
                            catMenu = false
                            if (i == 0) CatFavs.toggle(ctx, n)
                            else { if (sel == n) sel = "ALL"; HiddenCats.hide(ctx, n) }
                        }
                        // Menu of an own list: rename, delete
                        if (listMenu && ml != null) OptionPopup(listOf("Umbenennen", "Liste löschen"), -1, { listMenu = false }) { i ->
                            listMenu = false
                            if (i == 0) ask = NameAsk("Liste umbenennen", ml.name) { ChannelLists.rename(ctx, ml.id, it) }
                            else { ChannelLists.delete(ctx, ml.id); sel = "ALL" }
                        }
                    }
                }
            }
            if (sel == "HOME") Box(Modifier.weight(2f).fillMaxHeight().padding(end = 24.dp)) {
                LiveHome(live, genres, favs, firstChan, onOpen = { ch, l -> ZapContext.list = l; ZapContext.key = "ALL"; onOpen(ch) })
            } else {
            Column(Modifier.weight(if (sel == "SEARCH") 0.9f else 2f).fillMaxHeight().padding(start = dpx(if (sel == "SEARCH") 24 else 36), end = dpx(if (sel == "SEARCH") 24 else 36), top = dpx(40))) {
                // Own list: rename and delete clearly visible above the channels (before only via long OK on the list)
                if (curList != null) Row(
                    Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AppIcon(AIcon.Lists, Accent1, size = 22.dp)
                    Text(raw = true, text = curList.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    PillButton("Add Channels", if (list.isEmpty()) Modifier.focusRequester(firstChan) else Modifier, icon = AIcon.Plus) { addTo = curList.id; query = ""; sel = "SEARCH"; addFocusTick++ }
                    PillButton("Umbenennen", icon = AIcon.Edit) { ask = NameAsk("Liste umbenennen", curList.name) { ChannelLists.rename(ctx, curList.id, it) } }
                    Box {
                        PillButton("Liste löschen", icon = AIcon.Close) { askDelete = true }
                        if (askDelete) OptionPopup(listOf("Löschen", "Cancel"), -1, { askDelete = false }, listOf(AIcon.Close, AIcon.Left)) { i ->
                            askDelete = false
                            if (i == 0) { ChannelLists.delete(ctx, curList.id); sel = "ALL"; LiveMemory.setSel(ctx, "ALL") }
                        }
                    }
                }
                if (addList != null) Row(
                    Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AppIcon(AIcon.Plus, Accent1, size = 22.dp)
                    Text(raw = true, text = Lang.tr("Add to “") + addList.name + Lang.tr("”: press OK on a channel to add or remove it"),
                        color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    PillButton("Done", light = true) { finishAdd() }
                }
                if (sel == "SEARCH") Field(query, { query = it.take(40) }, "Enter a channel name", Modifier.padding(bottom = 12.dp), inner = Modifier.focusRequester(searchReq))
                if (list.isEmpty()) EmptyState(
                    if (sel == FAV_CAT) AIcon.Heart else AIcon.Live,
                    if (sel == FAV_CAT) "No favorites yet" else if (sel == "SEARCH") (if (query.isBlank()) "Search channels" else "No results") else if (curList != null) "This list is empty" else "No channels",
                    when {
                        sel == "SEARCH" -> "Use the keyboard on the right to search channel names and categories."
                        sel == FAV_CAT -> "Hold OK on a channel and choose Add to Favorites."
                        curList != null -> "In All Channels or a category, hold OK on a channel and choose Add to list."
                        else -> "No channels in this category. Select another category on the left."
                    }
                ) else if (FofPrefs.cleanLook && sel != "SEARCH" && addList == null) {
                    // Clean look (Nuvio style): channels as a list on the left, the selected one playing large on the right
                    val chOpen: (Item) -> Unit = { ch ->
                            if (addList != null) {
                                val has = ch.id in addList.ids
                                if (has) ChannelLists.remove(ctx, addList.id, ch.id) else ChannelLists.add(ctx, addList.id, ch.id)
                                Toast.makeText(ctx, (if (has) Lang.tr("Entfernt: ") else Lang.tr("Hinzugefügt: ")) + ch.title, Toast.LENGTH_SHORT).show()
                            } else if (sel == "REC") onPlayNow(ch)   // Recording: play like a movie (seekable)
                            else { ZapContext.list = list; ZapContext.key = sel; LiveMemory.setSel(ctx, sel); onOpen(ch) }
                    }
                    LiveSplit(list, chanState2, firstChan, restoreId, restoreReq, curList, { newList(it) }, { focusTarget = it }, focusedState,
                        variantsOf, { v -> ZapContext.list = list; ZapContext.key = sel; LiveMemory.setSel(ctx, sel); onOpen(v) }, chOpen)
                } else androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(dpx(if (sel == "SEARCH") 400 else 230)),
                    state = chanState,
                    // Held Down/Up key: at most ~9 steps per second, so a weak box is not flooded with scroll animations and rebinds
                    modifier = Modifier.onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionDown || e.key == Key.DirectionUp) && e.nativeKeyEvent.repeatCount > 0) {
                            val now = android.os.SystemClock.uptimeMillis()
                            LiveHold.lastRepeat = now
                            if (now - lastRepeat < 110) true else { lastRepeat = now; false }
                        } else false
                    },
                    verticalArrangement = Arrangement.spacedBy(dpx(14)), horizontalArrangement = Arrangement.spacedBy(dpx(14)),
                    contentPadding = PaddingValues(top = dpx(6), bottom = dpx(40))
                ) {
                    // In own lists the focus moves along with the channel when moving it (key = channel)
                    gridItemsIndexed(list, key = if (curList != null) { ix, ch -> ch.id + "#" + ix } else null, contentType = { _, _ -> "ch" }) { i, ch ->
                        ChannelCard(
                            ch, (if (i == 0) Modifier.focusRequester(firstChan) else Modifier)
                                .then(if (ch.id == restoreId) Modifier.focusRequester(restoreReq) else Modifier), curList,
                            onNewList = { newList(ch.id) },
                            onFocus = { focusTarget = ch },
                            variants = variantsOf[ch.id].orEmpty(),
                            onVariant = { v -> ZapContext.list = list; ZapContext.key = sel; LiveMemory.setSel(ctx, sel); onOpen(v) }
                        ) {
                            if (addList != null) {
                                val has = ch.id in addList.ids
                                if (has) ChannelLists.remove(ctx, addList.id, ch.id) else ChannelLists.add(ctx, addList.id, ch.id)
                                Toast.makeText(ctx, (if (has) Lang.tr("Entfernt: ") else Lang.tr("Hinzugefügt: ")) + ch.title, Toast.LENGTH_SHORT).show()
                            } else if (sel == "REC") onPlayNow(ch)   // Recording: play like a movie (seekable)
                            else { ZapContext.list = list; ZapContext.key = sel; LiveMemory.setSel(ctx, sel); onOpen(ch) }
                        }
                    }
                }
            }
            // Right (channel search only): what is on the selected channel, and the keyboard
            if (sel == "SEARCH") Box(Modifier.weight(1.1f).fillMaxHeight().padding(start = dpx(30), end = dpx(60), top = dpx(150))) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) { FocusedNowPanel(focusedState, list.firstOrNull()) }
                    Spacer(Modifier.height(10.dp))
                    SearchKeyboard(
                        Modifier.fillMaxWidth().padding(bottom = dpx(24)),
                        onKey = { query = (query + it).take(40) },
                        onSpace = { if (query.isNotEmpty() && !query.endsWith(" ")) query += " " },
                        onDelete = { query = query.dropLast(1) },
                        onClear = { query = "" },
                        onPhone = null, onVoice = null,
                        firstKey = kbFirst, onFocusChange = {}, onRight = { true }
                    )
                }
            }
                    }
}
        if (manageCategories) ManageLiveCategories { manageCategories = false; sel = "ALL" }
        ask?.let { a -> NameDialog(a.title, a.initial, onDismiss = { ask = null }) { a.onSave(it); ask = null } }
    }
}

/** Account-wide category picker, with a D-pad friendly list and explicit save. */
@Composable
private fun ManageLiveCategories(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    var available by remember { mutableStateOf<Set<String>?>(null) }
    var chosen by remember { mutableStateOf<Set<String>>(emptySet()) }
    var original by remember { mutableStateOf<Set<String>>(emptySet()) }
    var query by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var savedToAccount by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val all = PlaylistStore.availableLiveCategories(ctx)
        available = all
        original = LiveCats.get(ctx)
        chosen = if (original.isEmpty()) all.orEmpty() else original
        scanning = false
        if (all.isNullOrEmpty()) error = "Full category list unavailable. Refresh your playlist and try again."
    }
    val all = available.orEmpty()
    val shown = remember(all, query) { all.filter { it.contains(query.trim(), ignoreCase = true) }.sortedWith(String.CASE_INSENSITIVE_ORDER) }
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!saving) onDismiss() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !saving, dismissOnClickOutside = false)) {
        Column(Modifier.fillMaxWidth(0.72f).fillMaxHeight(0.88f)
            .background(Color(0xFF151515), RoundedCornerShape(20.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("My Categories", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Press OK to show or hide a category. Save to sync with your Mac and phone.", color = Muted, fontSize = 16.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("Show all", Modifier.focusRequester(first)) { if (!saving && !scanning) { chosen = all; savedToAccount = false; error = "" } }
                PillButton("Suggested") {
                    if (!saving && !scanning) { savedToAccount = false; error = ""; chosen = all.filter { LiveCats.isEvent(it) ||
                        (Regex("sport|espn|nba|wnba|nfl|ncaa|college|premier|epl|bundesliga|champions|uefa|la ?liga|serie a|ligue 1|mls|soccer|news", RegexOption.IGNORE_CASE).containsMatchIn(it)
                        && !Regex("local|backup|multi|replay|radio", RegexOption.IGNORE_CASE).containsMatchIn(it)) }.toSet() }
                }
                Text("${chosen.intersect(all).size} of ${all.size} shown", color = Muted, fontSize = 15.sp)
            }
            Field(query, { query = it.take(80) }, "Find a category")
            if (scanning) Text("Reading provider categories…", color = Color.White)
            if (error.isNotBlank()) Text(error, color = Color(0xFFFFB4AB), fontSize = 15.sp)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                itemsIndexed(shown, key = { _, name -> name }) { _, name ->
                    val visible = name in chosen
                    CatRow((if (visible) "Shown  ·  " else "Hidden  ·  ") + name, -1, visible, Modifier,
                        onFocus = {}, onRight = {}, onFav = {}, raw = true) {
                        if (!saving) { chosen = if (visible) chosen - name else chosen + name; savedToAccount = false; error = "" }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(if (saving) "Saving…" else if (savedToAccount) "Retry applying" else "Save", light = true) {
                    if (!saving && !scanning && all.isNotEmpty()) {
                        if (chosen.intersect(all).isEmpty()) { error = "Keep at least one category visible."; return@PillButton }
                        saving = true; error = ""
                        scope.launch {
                            try {
                                val settings = if (chosen.containsAll(all)) emptySet() else chosen
                                val failure = if (savedToAccount) null else AccountCloud.setLiveCategories(ctx, settings)
                                if (failure != null) error = failure
                                else {
                                    savedToAccount = true
                                    HiddenCats.list.toList().filter { it in chosen }.forEach { HiddenCats.show(ctx, it) }
                                    if (PlaylistStore.reapplyCategories(ctx)) onDismiss()
                                    else error = "Saved to your account. Could not refresh this TV. Retry or reopen FOF TV."
                                }
                            } finally { saving = false }
                        }
                    }
                }
                PillButton("Cancel") { if (!saving) onDismiss() }
            }
        }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(150); runCatching { first.requestFocus() } }
    }
}

/** Small dialog: enter a name (on-screen keyboard), save or cancel. */
@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val fr = remember { FocusRequester() }
    androidx.activity.compose.BackHandler { onDismiss() }
    // Focus on "Save", not in the text field: otherwise the on-screen keyboard opens immediately and "Back" first closes it, only then the window
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(100); runCatching { fr.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color(0xB3000000)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(520.dp).glass(RoundedCornerShape(DS.RadiusL), 2).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Field(text, { text = it.take(ChannelListLogic.MAX_NAME) }, "Name", onDone = { onSave(text) })
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Speichern", Modifier.focusRequester(fr), light = true) { onSave(text) }
                PillButton("Cancel") { onDismiss() }
            }
        }
    }
}

@Composable
private fun CatRow(
    label: String, count: Int, selected: Boolean, modifier: Modifier,
    onFocus: () -> Unit, onRight: () -> Unit, onFav: () -> Unit, icon: AIcon? = null, raw: Boolean = false, onClick: () -> Unit
) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(DS.RadiusS)
    Row(
        modifier.fillMaxWidth().clip(shape)
            .background(if (f) Color(0x33FFFFFF) else if (selected) Accent1.copy(alpha = 0.16f) else Color.Transparent)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight && e.nativeKeyEvent.repeatCount == 0) { onRight(); true } else false
            }
            .favKeys { onFav() }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        Row(Modifier.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) AppIcon(icon, if (icon == AIcon.Star) DS.Gold else Color.White, size = 17.dp)
            Text(label, color = Color.White, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis, raw = raw)
        }
        if (count >= 0) Text("$count", color = Muted, fontSize = 13.sp)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChannelLine(item: Item, modifier: Modifier, inList: ChList?, onNewList: () -> Unit, onFocus: () -> Unit = {}, variants: List<Item> = emptyList(), onVariant: (Item) -> Unit = {}, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    Box {
    if (menu) ChannelMenu(item, inList, onNewList, variants, onVariant) { menu = false }
    val shape = RoundedCornerShape(DS.RadiusM)
    // Wait briefly before loading the guide data: rows that only fly past while scrolling are cancelled and cost nothing
    // While Up/Down is held no guide data is loaded: the row would grow by two lines and the list would re-measure while it scrolls
    val epg by produceState(emptyList<EpgEntry>(), item.id) {
        kotlinx.coroutines.delay(150)
        while (LiveHold.active()) kotlinx.coroutines.delay(120)
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Epg.now(item) }   // off the main thread: the guide lookup must not block scrolling
    }
    val nowE = Epg.current(epg)
    val nextE = epg.firstOrNull { nowE != null && it.start >= nowE.end }
    // Round 17b: the selected channel floats forward as light glass with a shadow (instead of a frame)
    val sc by androidx.compose.animation.core.animateFloatAsState(if (f) focusScale(1.03f) else 1f, FocusMotion, label = "chl")
    Row(
        modifier.fillMaxWidth().height(100.dp)   // fixed height: rows no longer grow when guide data arrives, so the list never re-measures while scrolling
            .graphicsLayer { scaleX = sc; scaleY = sc; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }
            .clip(shape)
            .background(if (f) Color(0x29FFFFFF) else Color(0x0AFFFFFF))
            .border(1.dp, if (f) Color(0x40FFFFFF) else Color.Transparent, shape)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .menuKeys(onMenu = { menu = true }, onLong = { menu = true })
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(DS.RadiusS)).background(DS.Overlay2), contentAlignment = Alignment.Center) {
            if (item.logo != null) AsyncImage(item.logo, null, Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit)
            else Text(raw = true, text = item.title.take(2).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Long names: the highlighted channel scrolls its full name, the others end with "…"
                Text(raw = true, text = item.title, color = Tok.TextHi, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = if (f) TextOverflow.Clip else TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).then(if (f) Modifier.basicMarquee(iterations = 2, initialDelayMillis = 900) else Modifier))
                val lq = remember(item.id) { LiveQuality.get(item.id) ?: item.quality }
                if (lq != null) Box(Modifier.clip(RoundedCornerShape(DS.RadiusXs)).background(Color(0x26FFFFFF)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                    Text(raw = true, text = lq, color = Accent2, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                // Bundled channel: show how many quality variants are behind this row
                if (variants.size > 1) Box(Modifier.clip(RoundedCornerShape(DS.RadiusXs)).background(Color(0x26FFFFFF)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                    Text(raw = true, text = "+" + (variants.size - 1), color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            if (nowE != null) {
                val frac = ((System.currentTimeMillis() / 1000 - nowE.start).toFloat() / (nowE.end - nowE.start)).coerceIn(0f, 1f)
                Text(raw = true, text = "${hhmm(nowE.start)}–${hhmm(nowE.end)}  ${nowE.title}", color = Accent2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(DS.Overlay3)) {
                    Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color(0xFFE60023)))
                }
                if (nextE != null) Text(raw = true, text = "${hhmm(nextE.start)}  ${nextE.title}", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else Text(raw = true, text = item.group, color = Muted, fontSize = 13.sp, maxLines = 1)
        }
        if (Catchup.version >= 0 && Catchup.has(item)) AppIcon(AIcon.Catchup, Accent2, size = 20.dp)
        if (DeadLinks.isDead(item.url)) AppIcon(AIcon.Warning, DS.Gold, size = 20.dp)
        if (Library.isFav(item.id)) AppIcon(AIcon.Star, DS.Gold, size = 20.dp)
    }
    }
}

/**
 * Channel card (same as the Mac app's Live TV): LIVE tag, logo on a faint red wash, the name, what is on now with a
 * red progress line and what comes next. Same keys as [ChannelLine]: OK plays, menu key / hold OK opens the channel menu.
 */
@Composable
private fun ChannelCard(item: Item, modifier: Modifier, inList: ChList?, onNewList: () -> Unit, onFocus: () -> Unit = {}, variants: List<Item> = emptyList(), onVariant: (Item) -> Unit = {}, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    Box {
    if (menu) ChannelMenu(item, inList, onNewList, variants, onVariant) { menu = false }
    val shape = RoundedCornerShape(dpx(6))
    val epg by produceState(emptyList<EpgEntry>(), item.id) {
        kotlinx.coroutines.delay(150)
        while (LiveHold.active()) kotlinx.coroutines.delay(120)
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Epg.now(item) }
    }
    val nowE = Epg.current(epg)
    val nextE = epg.firstOrNull { nowE != null && it.start >= nowE.end }
    val sc by androidx.compose.animation.core.animateFloatAsState(if (f) focusScale(1.04f) else 1f, FocusMotion, label = "chc")
    val ctx = LocalContext.current
    // The channel's own color (from its logo) washes the top of the card; Fof red until it is known
    val tint by produceState(0, item.logo) {
        val u = item.logo ?: return@produceState
        if (Lite.on) return@produceState   // light mode: no picture decoding just for the card color
        kotlinx.coroutines.delay(250)
        while (LiveHold.active()) kotlinx.coroutines.delay(120)
        value = ArtColor.of(ctx, u)
    }
    Column(
        modifier.fillMaxWidth().height(dpx(190))   // fixed height: cards never grow when guide data arrives
            .graphicsLayer { scaleX = sc; scaleY = sc }
            .clip(shape).background(Color(0xFF1C1C1C))
            .border(if (f) 3.dp else 0.dp, if (f) Color.White else Color.Transparent, shape)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .menuKeys(onMenu = { menu = true }, onLong = { menu = true })
            .clickable(onClick = onClick)
    ) {
        Box(
            Modifier.fillMaxWidth().height(dpx(106))
                .background(Brush.verticalGradient(listOf(if (tint != 0) Color(tint).copy(alpha = 0.7f) else Color(0x1FE60023), Color.Transparent)))
                .padding(start = dpx(30), end = dpx(30), top = dpx(28), bottom = dpx(6)),
            contentAlignment = Alignment.Center
        ) {
            if (item.logo != null) AsyncImage(item.logo, null, Modifier.fillMaxWidth().height(dpx(64)), contentScale = ContentScale.Fit)
            // No logo: the channel's own name as a wordmark (without the country prefix), not two letters
            else Text(raw = true, text = channelMark(item.title), color = Color(0xFFDDDDDD), fontSize = spx(22), fontWeight = FontWeight.ExtraBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center, lineHeight = spx(25))
        }
        Text(raw = true, text = item.title, color = Color.White, fontSize = spx(15), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = dpx(12), end = dpx(12), top = dpx(6)))
        if (nowE != null) Column(Modifier.padding(start = dpx(12), end = dpx(12), top = dpx(2))) {
            val frac = ((System.currentTimeMillis() / 1000 - nowE.start).toFloat() / (nowE.end - nowE.start)).coerceIn(0f, 1f)
            Text(raw = true, text = nowE.title, color = Color(0xFFEEEEEE), fontSize = spx(13), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.padding(vertical = dpx(5)).fillMaxWidth().height(dpx(3)).clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF))) {
                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color(0xFFE60023)))
            }
            if (nextE != null) Text(raw = true, text = "${hhmm(nextE.start)}  ${nextE.title}", color = Color(0xFF808080), fontSize = spx(12), maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else Text(raw = true, text = item.group, color = Color(0xFF808080), fontSize = spx(12), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = dpx(12)))
    }
    // LIVE tag top left; favorite / catch-up / variants top right
    Row(Modifier.padding(dpx(10)).clip(RoundedCornerShape(dpx(3))).background(Color(0xFFE60023)).padding(horizontal = dpx(7), vertical = dpx(3)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dpx(5))) {
        Box(Modifier.size(dpx(6)).clip(CircleShape).background(Color.White))
        Text(raw = true, text = "LIVE", color = Color.White, fontSize = spx(11), fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
    }
    Row(Modifier.align(Alignment.TopEnd).padding(dpx(10)), horizontalArrangement = Arrangement.spacedBy(dpx(6)), verticalAlignment = Alignment.CenterVertically) {
        if (variants.size > 1) Text(raw = true, text = "+" + (variants.size - 1), color = Color(0xFF808080), fontSize = spx(11), fontWeight = FontWeight.Bold)
        if (Catchup.version >= 0 && Catchup.has(item)) AppIcon(AIcon.Catchup, Accent2, size = dpx(16))
        if (DeadLinks.isDead(item.url)) AppIcon(AIcon.Warning, DS.Gold, size = dpx(16))
        if (Library.isFav(item.id)) AppIcon(AIcon.Star, DS.Gold, size = dpx(16))
    }
    }
}

/**
 * Menu of a channel (menu key or hold OK): favorite, own lists (add/remove),
 * move within the list, new list. [onNewList] = null hides "New channel list" (player).
 */
@Composable
fun ChannelMenu(item: Item, inList: ChList?, onNewList: (() -> Unit)?, variants: List<Item> = emptyList(), onVariant: (Item) -> Unit = {}, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val acts = ArrayList<Triple<String, AIcon?, () -> Unit>>()
    // Bundled quality variants: pick one to play (best first)
    if (variants.size > 1) for (v in variants) acts.add(Triple(Lang.tr("Qualität") + ": " + (v.quality ?: v.title), AIcon.Play) { onVariant(v) })
    acts.add(Triple(if (Library.isFav(item.id)) "Remove from Favorites" else "Zu Favoriten", AIcon.Star) { Library.toggleFav(ctx, item.id) })
    if (inList != null) {
        acts.add(Triple("Nach oben", AIcon.Up) { ChannelLists.move(ctx, inList.id, item.id, -1) })
        acts.add(Triple("Nach unten", AIcon.Down) { ChannelLists.move(ctx, inList.id, item.id, 1) })
        acts.add(Triple("Remove from “${inList.name}”", AIcon.Close) { ChannelLists.remove(ctx, inList.id, item.id) })
    }
    for (l in ChannelLists.lists.toList()) {
        if (l.id == inList?.id) continue
        if (item.id in l.ids) acts.add(Triple("Remove from “${l.name}”", AIcon.Check) { ChannelLists.remove(ctx, l.id, item.id) })
        else acts.add(Triple("Add to “${l.name}“", AIcon.Plus) { ChannelLists.add(ctx, l.id, item.id) })
    }
    if (onNewList != null) acts.add(Triple("Neue Senderliste …", AIcon.Plus, onNewList))
    OptionPopup(acts.map { it.first }, -1, onClose, acts.map { it.second }) { i -> onClose(); acts[i].third() }
}

/**
 * Reminder while the app is open (also in the player): "In 5 min: Tagesschau · Das Erste" with Switch/Close.
 * Disappears by itself after a minute.
 */
@Composable
fun ReminderCard(r: Reminder, modifier: Modifier, onClose: () -> Unit, onSwitch: () -> Unit) {
    val fr = remember { FocusRequester() }
    var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    androidx.activity.compose.BackHandler { onClose() }
    LaunchedEffect(r.key) {
        kotlinx.coroutines.delay(150)
        runCatching { fr.requestFocus() }
        repeat(4) { kotlinx.coroutines.delay(15_000); nowSec = System.currentTimeMillis() / 1000 }
        onClose()
    }
    val shape = RoundedCornerShape(DS.RadiusL)
    Row(
        modifier.widthIn(max = 760.dp).glass(shape, 2).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AppIcon(AIcon.Bell, Accent2, size = 30.dp)
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(raw = true, text = Reminders.whenText(r, nowSec), color = Accent2, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(raw = true, text = r.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(raw = true, text = r.chTitle, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PillButton("Umschalten", Modifier.focusRequester(fr), light = true) { onSwitch() }
        PillButton("Close") { onClose() }
    }
}


/** Start in the Live TV area: last watched, favorites and a row of channels per genre. */
@Composable
private fun LiveHome(live: List<Item>, genres: Map<String, List<Item>>, favs: List<Item>, firstReq: FocusRequester, onOpen: (Item, List<Item>) -> Unit) {
    val byId = remember(live) { live.associateBy { it.id } }
    val recent = remember(live, History.ids.size) { History.ids.mapNotNull { byId[it] }.take(24) }
    val rows = ArrayList<Pair<String, List<Item>>>()
    if (recent.isNotEmpty()) rows.add("Continue Watching Live" to recent)
    if (favs.isNotEmpty()) rows.add("My Channels" to favs.take(40))
    for ((k, l) in genres) rows.add((LiveGenre.byKey(k)?.label ?: k) to l.take(40))
    if (rows.isEmpty()) rows.add("All Channels" to live.take(40))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(rows, key = { _, r -> r.first }) { ri, r ->
            Column {
                Text(r.first, color = Color(0xFFE5E5E5), fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, top = 12.dp))
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    itemsIndexed(r.second, key = { i, c -> c.id + "#" + i }) { i, c ->
                        LiveCard(c, { onOpen(c, r.second) }, Modifier.width(260.dp).then(if (ri == 0 && i == 0) Modifier.focusRequester(firstReq) else Modifier))
                    }
                }
            }
        }
    }
}

/** "US: TNT East HD" → "TNT East": the name of a channel without country prefix and quality tags, for cards without a logo. */
internal fun channelMark(title: String): String {
    val t = title.replace(Regex("^\\s*(\\[[^\\]]{1,6}\\]|\\|?[A-Z]{2,3}\\s*[:|\\-]\\|?)\\s*"), "")
        .replace(Regex("(?i)\\s*\\b(FHD|UHD|HD|SD|4K|HEVC|H265|RAW|\\(.*?\\))\\s*$"), "").trim()
    return t.ifBlank { title }.take(28)
}

/**
 * Live TV, clean look (Nuvio style): the category's channels as a list (logo, what is on now and next, progress) and the
 * selected channel large on the right. It plays there muted once the highlight rests on it for a moment (720p at most,
 * its own slim player); OK stops the preview first (many providers allow one stream at a time), then opens the channel.
 */
@Composable
private fun LiveSplit(
    list: List<Item>, state: androidx.compose.foundation.lazy.LazyListState, firstChan: FocusRequester, restoreId: String?, restoreReq: FocusRequester,
    curList: ChList?, onNewList: (String) -> Unit, onFocus: (Item) -> Unit, focusedState: State<Item?>,
    variantsOf: Map<String, List<Item>>, onVariant: (Item) -> Unit, onOpenCh: (Item) -> Unit
) {
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<Item?>(null) }
    val shown = focusedState.value ?: list.firstOrNull()
    LaunchedEffect(shown?.id) {
        preview = null
        val ch = shown ?: return@LaunchedEffect
        kotlinx.coroutines.delay(1_200)
        if (ch.kind == Kind.LIVE) preview = ch
    }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(dpx(26))) {
        LazyColumn(Modifier.width(dpx(520)).fillMaxHeight(), state = state, verticalArrangement = Arrangement.spacedBy(dpx(10)),
            contentPadding = PaddingValues(top = dpx(6), bottom = dpx(40))) {
            itemsIndexed(list, key = if (curList != null) { ix, ch -> ch.id + "#" + ix } else null, contentType = { _, _ -> "line" }) { i, ch ->
                ChannelLine(
                    ch, (if (i == 0) Modifier.focusRequester(firstChan) else Modifier).then(if (ch.id == restoreId) Modifier.focusRequester(restoreReq) else Modifier),
                    curList, onNewList = { onNewList(ch.id) }, onFocus = { onFocus(ch) }, variants = variantsOf[ch.id].orEmpty(), onVariant = onVariant
                ) { preview = null; scope.launch { kotlinx.coroutines.delay(250); onOpenCh(ch) } }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(end = dpx(20)), verticalArrangement = Arrangement.spacedBy(dpx(16))) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(dpx(16))).background(Color(0xFF0C1018)), contentAlignment = Alignment.Center) {
                shown?.logo?.let { AsyncImage(it, null, Modifier.size(dpx(180)), contentScale = ContentScale.Fit) }
                preview?.let { ch -> androidx.compose.runtime.key(ch.id) { SecondStream(ch, split = true, audioOn = false, modifier = Modifier.fillMaxSize()) { preview = null } } }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) { LiveNowPanel(shown) }
        }
    }
}
