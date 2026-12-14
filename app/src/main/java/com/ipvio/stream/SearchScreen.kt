package com.ipvio.stream

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val S_SORT_AZ = 6
private const val S_SORT_PLAYLIST = 8

/** Index of the current list – is kept when leaving and coming back. */
internal object SearchCache {
    // Reading never takes a lock: the screen used to call get() on the main thread while a background thread held the
    // same lock for seconds building the index of a big playlist, so the first key press froze the app until Android
    // closed it ("app not responding, input dispatching timed out")
    @Volatile private var idx: SearchIndex? = null
    private val idxLock = Any()
    fun get(all: List<Item>): SearchIndex? = idx?.takeIf { it.all === all }
    fun build(all: List<Item>): SearchIndex = get(all) ?: synchronized(idxLock) { get(all) ?: SearchIndex(all).also { idx = it; MainSampler.mark("search: index ready (" + all.size + " titles)") } }

    @Volatile private var sug: Pair<List<Item>, WordSuggest>? = null
    private val sugLock = Any()
    fun suggest(all: List<Item>): WordSuggest =
        sug?.takeIf { it.first === all }?.second ?: synchronized(sugLock) { sug?.takeIf { it.first === all }?.second ?: WordSuggest(all).also { sug = all to it } }
}

/** Search (tab 4): "Recently watched" separated into movies, series and Live TV. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    tab: Int, state: LazyListState,
    onOpen: (Item) -> Unit, onBrowse: (BrowseReq) -> Unit, onTab: (Int) -> Unit
) {
    ReportPlace("search")
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all = PlaylistStore.channels
    // Build the index in the background; searches also run in the background and only after a short typing pause
    // Cold Search opens while a large playlist is still indexing. Building
    // these indexes on Main blocks D-pad input on TV sticks.
    val index by produceState(SearchCache.get(all), all) {
        value = withContext(Dispatchers.Default) { safely(null) { SearchCache.build(all) } }
    }
    val byId = index?.byId.orEmpty()
    val suggestIdx by produceState<WordSuggest?>(null, all) {
        value = withContext(Dispatchers.Default) { safely(null) { SearchCache.suggest(all) } }
    }
    val firstSugg = remember { FocusRequester() }
    val hist = History.ids.mapNotNull { byId[it] }
    // Smaller cards than elsewhere so more hits are visible next to the keyboard
    val cardW = (AppSettings.cardW * 0.8f).toInt().coerceAtLeast(110)
    val firstRes = remember { FocusRequester() }
    val firstHistory = remember { FocusRequester() }
    val sideFocus = remember { FocusRequester() }
    var inSidebar by remember { mutableStateOf(false) }

    SideEffect { NavState.tab = tab; ContentFocus.tab = tab }
    var canVoice by remember { mutableStateOf(VoiceSearch.available(ctx)) }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let {
            SearchState.query = it
            AppSettings.addSearch(ctx, it)
        }
    }
    var fieldFocused by remember { mutableStateOf(false) }
    var focusItem by remember { mutableStateOf<Item?>(null) }
    // When opening the search go straight to the search field (not when returning from a detail page: then to the chosen title).
    // Only stop when the field REALLY has the focus – the sidebar still holds it briefly when switching.
    LaunchedEffect(Unit) {
        if (LastFocus.pending != null) return@LaunchedEffect
        AppNav.focusTab = -1
        repeat(20) {
            delay(100)
            if (fieldFocused) return@LaunchedEffect
            runCatching { ContentFocus.req.requestFocus() }
        }
    }
    BackHandler(enabled = inSidebar && tab != 0) { onTab(0) }

    val q = SearchState.query.trim()
    // The preview should never show a focused title from the previous query.
    LaunchedEffect(q, SearchState.filter) { focusItem = null }
    // A new search starts at the top of the results (the list kept the scroll position of the previous one) – only while
    // typing, so returning from a title page keeps its place
    // Any change of the search after the screen opened, and also when the list was only scrolled within its first row:
    // the old check (first visible row > 0) missed that, and the first row stayed half hidden under the filter chips
    var shownQ by remember { mutableStateOf(q) }
    // When the search last changed (0 = not since the screen opened, e.g. back from a title page)
    var typedAt by remember { mutableLongStateOf(0L) }
    // The results list holds the focus (the viewer is moving through the hits): then nothing jumps
    var inResults by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        if (q == shownQ) return@LaunchedEffect
        shownQ = q
        typedAt = System.currentTimeMillis()
        if (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0) runCatching { state.scrollToItem(0) }
    }
    val none = Triple(emptyList<Item>(), emptyList<Item>(), emptyList<Item>())
    // A result always belongs to exactly one input: while still searching it says "Searching …" instead of "No hits"
    val found by produceState("" to none, q, index) {
        val idx = index ?: return@produceState
        if (q.length < 2) { value = q to none; return@produceState }
        delay(250)
        val results = withContext(Dispatchers.Default) {
            safely(none) {
                val (movies, series, channels) = idx.find(q)
                Triple(PlaylistLogic.firstPerKey(movies) { it.mk + "|" + it.lang }, series, channels)
            }
        }
        value = q to results
    }
    val searching = q.length >= 2 && found.first != q
    val (rm0, rs0, rl0) = if (q.length < 2 || searching) none else found.second
    // 0 all, 1 movies, 2 shows, 3 Live TV: switching only hides sections, the search itself keeps running
    val fl = SearchState.filter.coerceIn(0, 3)
    // Word suggestions for the word being typed
    val sugg = remember(SearchState.query, suggestIdx) { suggestIdx?.suggest(WordSuggest.lastWord(SearchState.query)).orEmpty() }
    // Sports hub filter: live channels that look like sports channels (the hub itself opens with the button)
    val rl = when (fl) { 0, 3 -> rl0; 4 -> remember(rl0) { rl0.filter { SearchSport.isSport(it) } }; else -> emptyList() }
    val rs = if ((fl == 0 || fl == 2) && FofPrefs.providerVod) rs0 else emptyList()
    // The same movie in several versions only once (the source is chosen on the detail page)
    val rmAll: List<Item> = rm0
    val rm = if ((fl == 0 || fl == 1) && FofPrefs.providerVod) rmAll else emptyList()
    // Fof TV: one search over everything – catalog movies and shows (Cinemeta), people, games, teams and leagues (ESPN),
    // channels and what is on TV. Each source loads on its own after a short typing pause; a slow one never holds up the rest.
    SportLeagues.init(ctx); SportFavs.init(ctx); SportPrefs.init(ctx)
    val live = remember(all) { all.filter { it.kind == Kind.LIVE } }
    LaunchedEffect(Unit) { Stremio.ensure(ctx) }
    val typing = q.isNotEmpty()
    LaunchedEffect(typing) {
        if (typing) runCatching { SearchSports.games() }
    }
    val cm by produceState(q to (emptyList<Item>() to emptyList<Item>()), q) {
        if (q.length < 2) { value = q to (emptyList<Item>() to emptyList()); return@produceState }
        delay(300)
        val r = safely(emptyList<Item>() to emptyList<Item>()) {
            // Common abbreviations ("got", "lotr") are searched by their full title; a query without any hit is tried
            // again in shorter forms (a typo at the end, one wrong word), so a small slip still finds the title
            suspend fun both(t: String) = kotlinx.coroutines.coroutineScope {
                val m = async { Catalog.search(Kind.MOVIE, t) }; val s = async { Catalog.search(Kind.SERIES, t) }
                m.await().distinctBy { it.id } to s.await().distinctBy { it.id }
            }
            var used = SearchAllLogic.expand(q)
            var got = both(used)
            for (alt in SearchAllLogic.retries(used)) {
                if (got.first.isNotEmpty() || got.second.isNotEmpty()) break
                used = alt; got = both(alt)
            }
            SearchAllLogic.order(got.first, used, { it.title }, { "${it.year ?: 0}" }) to
                SearchAllLogic.order(got.second, used, { it.title }, { "${it.year ?: 0}" })
        }
        value = q to r
    }
    val person by produceState<Pair<String, List<Item>>?>(null, q) {
        value = null
        if (q.length < 3) return@produceState
        delay(450)
        value = withContext(Dispatchers.IO) {
            runCatching { TmdbExtra.person(q) }.getOrNull()?.let { (n, l) -> n to l.distinctBy { it.id } }
        }
    }
    val sport by produceState(Triple(emptyList<SportData.Game>(), emptyList<Pair<SportData.League, SportData.Team>>(), emptyList<SportData.League>()), q) {
        value = Triple(emptyList(), emptyList(), emptyList())
        if (q.length < 2) return@produceState
        delay(300)
        value = withContext(Dispatchers.Default) {
            safely(Triple(emptyList(), emptyList(), emptyList())) {
                val g = SearchSports.games()
                Triple(SearchSports.findGames(g, q), SearchSports.findTeams(g, q), SearchSports.findLeagues(q))
            }
        }
    }
    // A genre name ("comedy", "horror", "sci fi"): popular titles of that genre, movies and shows
    val genreHit by produceState<Triple<String, List<Item>, List<Item>>?>(null, q) {
        value = null
        val g = SearchAllLogic.genre(q, (Catalog.genres(Kind.MOVIE) + Catalog.genres(Kind.SERIES)).map { it.title }.distinct()) ?: return@produceState
        delay(300)
        value = safely<Triple<String, List<Item>, List<Item>>?>(null) {
            val m = Catalog.genres(Kind.MOVIE).firstOrNull { it.title == g }?.let { Catalog.items(it) }.orEmpty()
            val s = Catalog.genres(Kind.SERIES).firstOrNull { it.title == g }?.let { Catalog.items(it) }.orEmpty()
            Triple(g, m, s)
        }
    }
    val shows by produceState(emptyList<GuideSearchLogic.Hit>(), q, live) {
        value = emptyList()
        if (q.length < 3) return@produceState
        delay(350)
        value = withContext(Dispatchers.Default) {
            safely(emptyList()) { SearchGuide.shows(live, q) }
        }
    }
    val cmReady = q.length >= 2 && cm.first == q
    val cmM = if ((fl == 0 || fl == 1) && cmReady) cm.second.first else emptyList()
    val cmS = if ((fl == 0 || fl == 2) && cmReady) cm.second.second else emptyList()
    val cmMAll = if (cmReady) cm.second.first else emptyList()
    val cmSAll = if (cmReady) cm.second.second else emptyList()
    val per = person?.takeIf { fl == 0 || fl == 1 || fl == 2 }
    val (sg, st, sl) = if (fl == 0 || fl == 4) sport else Triple(emptyList(), emptyList(), emptyList())
    val sh = if (fl == 0 || fl == 3) shows else emptyList()
    // Live games play at once on the best matching channel (failover and score bug from the sports session);
    // other games open their page in the sports area
    val onGame: (SportData.Game) -> Unit = { g ->
        AppSettings.addSearch(ctx, q)
        scope.launch {
            val chans = if (g.state == 1) withContext(Dispatchers.Default) { SportWatch.prewarm(live); SportWatch.channels(g, live) } else emptyList()
            if (chans.isNotEmpty()) {
                SportSession.start(g, chans, live)
                ZapContext.list = SportSession.zapList().ifEmpty { chans }; ZapContext.key = null
                onOpen(SportSession.firstChannel() ?: chans[0])
            } else { openInHub(HubPage.Match(g)); onTab(MenuLogic.SPORT) }
        }
    }
    // Movies and shows in one grid, best match first (exact title, then title start), like Netflix
    val both = remember(cmM, cmS, q) {
        (cmM + cmS).withIndex().sortedWith(compareBy({ SearchAllLogic.titleRank(it.value.title, q) }, { it.index % 30 })).map { it.value }.take(30)
    }
    // Empty search: popular titles of the catalog instead of an empty page
    val top by produceState(emptyList<Item>()) {
        fun mix(m: List<Item>, s: List<Item>) = (0 until maxOf(m.size, s.size)).flatMap { listOfNotNull(m.getOrNull(it), s.getOrNull(it)) }.distinctBy { it.id }.take(20)
        value = mix(Catalog.cached(Catalog.popular(Kind.MOVIE)), Catalog.cached(Catalog.popular(Kind.SERIES)))
        if (value.isEmpty()) value = safely(emptyList()) { mix(Catalog.items(Catalog.popular(Kind.MOVIE)), Catalog.items(Catalog.popular(Kind.SERIES))) }
    }
    val openTop: (Item) -> Unit = { i -> onOpen(i) }
    // Top results: the best matches (one grid row); the other movies and shows follow in their own rows, never twice
    val topRes = remember(both) { both.take(6) }
    val firstKey = when {
        sg.any { it.state == 1 } -> "games"; cmM.isNotEmpty() || cmS.isNotEmpty() -> "cmm"; per != null -> "person"
        sg.isNotEmpty() -> "games"; st.isNotEmpty() || sl.isNotEmpty() -> "teams"
        rm.isNotEmpty() -> "rm"; rs.isNotEmpty() -> "rs"; rl.isNotEmpty() -> "rl"; sh.isNotEmpty() -> "shows"; else -> ""
    }
    fun fr(k: String) = if (firstKey == k) firstRes else null
    // The results arrive in parts: the playlist (Live TV) at once, movies and shows from the internet a moment later, and
    // they go ABOVE it. The list keeps the row that was on top in view, so the best matches ended up above the screen and
    // had to be scrolled to (Med, 28 Nov). Every time a part arrives while typing, the list goes back to the top.
    val resultParts = listOf(both.size, cmS.size, cmM.size, per?.second?.size ?: 0, sg.size, st.size + sl.size, rm.size, rs.size, rl.size, sh.size)
    LaunchedEffect(resultParts) {
        if (typedAt == 0L || inResults || System.currentTimeMillis() - typedAt > 15_000) return@LaunchedEffect
        if (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0) runCatching { state.scrollToItem(0) }
        // Test builds: where the list stands once this part is shown (perf-test checks the last one is the top, "0/0")
        if (BuildConfig.VERSION_NAME.endsWith("-test")) {
            delay(400)
            android.util.Log.i("FofSearch", "list top " + state.firstVisibleItemIndex + "/" + state.firstVisibleItemScrollOffset + " parts " + resultParts)
        }
    }
    val hasResults = firstKey.isNotEmpty() || (q.length < 2 && top.isNotEmpty())
    var movingToResults by remember { mutableStateOf(false) }
    fun browseResults(): Boolean {
        if (!hasResults) return false
        if (runCatching { firstRes.requestFocus() }.getOrDefault(false)) return true
        if (!movingToResults) scope.launch {
            movingToResults = true
            try {
                state.scrollToItem(0)
                repeat(4) {
                    withFrameNanos { }
                    if (runCatching { firstRes.requestFocus() }.getOrDefault(false)) return@launch
                }
            } finally {
                movingToResults = false
            }
        }
        return true
    }
    // Remember what was searched: after a short pause with results, and when leaving Search – only when the last word is
    // a whole word of a title found ("dipl", "inse" filled Recent searches with fragments)
    val shownTitles = rememberUpdatedState((cmS.take(10) + cmM.take(10) + rm.take(10) + rs.take(10) + rl.take(10)).map { it.title })
    fun whole(t: String): Boolean {
        val n = t.trim().replace(Regex("\\s+"), " ")
        return shownTitles.value.any { SearchAllLogic.historyTerm(n, it) == n }
    }
    LaunchedEffect(q, hasResults) { if (q.trim().length >= 3 && hasResults) { delay(3000); if (whole(q)) AppSettings.addSearch(ctx, q) } }
    DisposableEffect(Unit) { onDispose { SearchState.query.trim().takeIf { it.length >= 3 && whole(it) }?.let { AppSettings.addSearch(ctx, it) } } }
    /** Opening a result keeps the search with its last word completed from the title ("inside m" → "inside man"). */
    fun keepFor(i: Item) { SearchAllLogic.historyTerm(q, i.title)?.let { AppSettings.addSearch(ctx, it) } }
    // Back: in the search field (keyboard already closed) first to the recent searches or hits, otherwise into the sidebar
    BackHandler(enabled = !inSidebar) {
        // Back from the results returns to the keyboard (where the search is typed); from the keyboard to the menu
        val target = if (!fieldFocused) ContentFocus.req else null
        // requestFocus returns false (no exception) when the target is not on screen: then go on to the sidebar instead of doing nothing
        val moved = target != null && runCatching { target.requestFocus() }.getOrDefault(false)
        if (!moved) runCatching { sideFocus.requestFocus() }
    }

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize().sidebarPad()) {
            // Left: input, quick filters, suggestions and last searches above the keyboard, the keyboard at the bottom
            Column(
                // Search option B (Med, 13 Dec 2026): the keyboard sits on its own calm panel beside the results
                Modifier.width(if (LmLook.ON) 370.dp else 350.dp).fillMaxHeight()
                    .then(if (LmLook.ON) Modifier.background(Color(0xFF0A0D12)).padding(start = DS.PageX, end = 20.dp, top = 22.dp, bottom = 12.dp)
                        else Modifier.padding(start = DS.PageX, top = 16.dp, bottom = 12.dp)),
                verticalArrangement = Arrangement.spacedBy(if (LmLook.ON) 12.dp else 8.dp)
            ) {
                if (AppSettings.systemKeyboard) {
                    // The device's own keyboard (e.g. Gboard) in a normal text field: OK or a tap opens it
                    Field(
                        SearchState.query, { SearchState.query = it.take(60) }, "Search movies, TV shows, or channels…",
                        Modifier.fillMaxWidth(),
                        inner = Modifier.focusRequester(ContentFocus.req).onFocusChanged { fieldFocused = it.isFocused || it.hasFocus },
                        onDone = { SearchState.query.trim().takeIf { it.length >= 2 }?.let { AppSettings.addSearch(ctx, it) } }
                    )
                } else {
                QueryBox(SearchState.query, Modifier.fillMaxWidth())
                // Own on-screen keyboard (instead of the TV's keyboard): hits appear while typing
                SearchKeyboard(
                    Modifier.fillMaxWidth(),
                    onKey = { SearchState.query = (SearchState.query + it).take(60) },
                    onSpace = { if (SearchState.query.isNotEmpty() && !SearchState.query.endsWith(" ")) SearchState.query += " " },
                    onDelete = { SearchState.query = SearchState.query.dropLast(1) },
                    onClear = { SearchState.query = "" },
                    onPhone = { RemoteUi.show = true },
                    onVoice = if (canVoice) ({ runCatching { voice.launch(VoiceSearch.intent()) }.onFailure { canVoice = false } }) else null,
                    firstKey = ContentFocus.req,
                    onFocusChange = { fieldFocused = it },
                    onRight = ::browseResults
                )
                }
                if (hasResults) {
                    MiniChip("Browse results →", false, Modifier.onPreviewKeyEvent { event ->
                        event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight && browseResults()
                    }, raw = true) { browseResults() }
                }
                // Below the keyboard: word suggestions while typing, then the remembered searches as a short list
                if (sugg.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    sugg.forEachIndexed { i, w ->
                        MiniChip(w.replaceFirstChar { it.uppercase() }, false, if (i == 0) Modifier.focusRequester(firstSugg) else Modifier, raw = true) {
                            SearchState.query = WordSuggest.apply(SearchState.query, w)
                        }
                    }
                }
                // Remembered searches (kept until removed, synced): OK searches again, the small x removes one. The one
                // being shown is left out; as many as fit under the keyboard.
                val recent = AppSettings.searchHistory.filter { !it.equals(q, true) }.take(if (sugg.isEmpty()) 5 else 3)
                if (recent.isNotEmpty()) {
                    Text("RECENT", color = Color(0xFFA3AABB), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp,
                        modifier = Modifier.padding(top = 6.dp), raw = true)
                    recent.forEachIndexed { i, term ->
                        RecentRow(term, if (i == 0) Modifier.focusRequester(firstHistory) else Modifier,
                            onClick = { SearchState.query = term; AppSettings.addSearch(ctx, term) },
                            onRemove = { AppSettings.removeSearch(ctx, term) })
                    }
                }
            }
            // Right: info panel of the highlighted title on top, the hits below
            Column(Modifier.weight(1f).fillMaxHeight()) {
                // Tabs with how many each holds (counted over everything found, whatever tab is open)
                if (q.length >= 2) Row(Modifier.padding(start = DS.PageX, top = 22.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    val counts = listOf(null, cmMAll.size + rmAll.size, cmSAll.size + rs0.size, rl0.size + shows.size)
                    listOf("All", "Movies", "TV Shows", "Live TV").forEachIndexed { i, n -> SearchTab(n, counts[i], fl == i) { SearchState.filter = i } }
                }
                if (q.length < 2 && top.isNotEmpty()) Text("Popular now", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 24.dp, top = 18.dp, bottom = 4.dp), raw = true)
                val preview = focusItem?.takeIf {
                    when (fl) {
                        1 -> it.kind == Kind.MOVIE
                        2 -> it.kind == Kind.SERIES
                        3, 4 -> it.kind == Kind.LIVE
                        else -> true
                    }
                } ?: topRes.firstOrNull() ?: rm.firstOrNull() ?: rs.firstOrNull() ?: rl.firstOrNull()
                if (false && q.length >= 2 && preview != null) {   // option B: no info panel, results only
                    SearchInfoPanel(
                        preview,
                        Modifier.fillMaxWidth().padding(start = 24.dp, end = DS.PageX)
                            .height(142.dp).clipToBounds()
                    )
                    Spacer(Modifier.height(12.dp))
                }
                CompositionLocalProvider(LocalSearchFocus provides { focusItem = it }) {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth().clipToBounds().onFocusChanged { inResults = it.hasFocus }, state = state,
                        contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (fl == 4) item(key = "hubbtn") {
                    Row(Modifier.padding(horizontal = DS.PageX, vertical = 6.dp)) {
                        PillButton("Sports Hub öffnen", icon = AIcon.Live) { onTab(MenuLogic.SPORT) }
                    }
                }
                if (q.length < 2) {
                    if (top.isNotEmpty()) item(key = "top") { SearchGrid(top, cardW, firstRes.takeIf { firstKey == "" }, openTop) }
                    val hm = hist.filter { it.kind == Kind.MOVIE }
                    val hs = hist.filter { it.kind == Kind.SERIES }
                    val hl = hist.filter { it.kind == Kind.LIVE }
                    if (hm.isNotEmpty()) item(key = "hm") {
                        SearchRow("Recently watched · Movies", hm.take(30), cardW, onOpen) {
                            onBrowse(BrowseReq("Recently watched · Movies", hm, S_SORT_PLAYLIST))
                        }
                    }
                    if (hs.isNotEmpty()) item(key = "hs") {
                        SearchRow("Recently watched · TV Shows", hs.take(30), cardW, onOpen) {
                            onBrowse(BrowseReq("Recently watched · TV Shows", hs, S_SORT_PLAYLIST))
                        }
                    }
                    if (hl.isNotEmpty()) item(key = "hl") {
                        SearchRow("Recently watched · Live TV", hl.take(30), cardW, onOpen) {
                            onBrowse(BrowseReq("Recently watched · Live TV", hl, S_SORT_PLAYLIST))
                        }
                    }
                } else {
                    val openS: (Item) -> Unit = { i -> keepFor(i); onOpen(i) }
                    if (searching) item {
                        Text("Searching …", color = Muted, fontSize = 16.sp, modifier = Modifier.padding(horizontal = DS.PageX, vertical = 16.dp))
                    } else if (cmReady && rm.isEmpty() && rs.isEmpty() && rl.isEmpty() && cmM.isEmpty() && cmS.isEmpty() && per == null && sg.isEmpty() && st.isEmpty() && sl.isEmpty() && sh.isEmpty()) item {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            EmptyState(AIcon.Info, "No results", "Check the spelling or try part of the title. Search also recognizes small typos.")
                        }
                    }
                    val report: (Item) -> Unit = { focusItem = it }
                    if (sg.any { it.state == 1 }) item(key = "games") { SearchGameRow(sg, fr("games"), onGame) }
                    // Redesign "Screen 1": the best match as a large card with the next two beside it, then rows by type,
                    // shows then movies, best match first in each
                    if (both.isNotEmpty()) item(key = "best") {
                        if (LmLook.ON) SearchHeroResult(both[0], fr("cmm"), report, openS) else SearchTopResult(both, cardW, fr("cmm"), report, openS)
                    }
                    val showsFirst = cmS.isNotEmpty() && (cmM.isEmpty() || both.firstOrNull()?.kind == Kind.SERIES)
                    if (cmS.isNotEmpty()) item(key = "cmm") { SearchTitleRow("TV Shows", cmS, cardW, null, report, openS) }
                    if (cmM.isNotEmpty()) item(key = "cmm2") { SearchTitleRow("Movies", cmM, cardW, null, report, openS) }
                    if (per != null) item(key = "person") { SearchTitleRow(per.first, per.second, cardW, fr("person"), report, openS) }
                    if (sg.isNotEmpty() && sg.none { it.state == 1 }) item(key = "games") { SearchGameRow(sg, fr("games"), onGame) }
                    if (st.isNotEmpty() || sl.isNotEmpty()) item(key = "teams") {
                        SearchTeamRow(st, sl, fr("teams"),
                            onTeam = { l, t -> AppSettings.addSearch(ctx, q); openInHub(HubPage.Team(l, t)); onTab(MenuLogic.SPORT) },
                            onLeague = { l -> AppSettings.addSearch(ctx, q); openInHub(HubPage.League(l)); onTab(MenuLogic.SPORT) })
                    }
                    if (rm.isNotEmpty()) item(key = "rm") {
                        SearchRow("Movies", rm, cardW, openS, if (firstKey == "rm") firstRes else null) {
                            AppSettings.addSearch(ctx, q); onBrowse(BrowseReq("Search “$q” · Movies", rm, S_SORT_AZ))
                        }
                    }
                    if (rs.isNotEmpty()) item(key = "rs") {
                        SearchRow("TV Shows", rs, cardW, openS, if (firstKey == "rs") firstRes else null) {
                            AppSettings.addSearch(ctx, q); onBrowse(BrowseReq("Search “$q” · TV Shows", rs, S_SORT_AZ))
                        }
                    }
                    if (rl.isNotEmpty()) item(key = "rl") {
                        SearchRow("Live TV", rl, cardW, openS, if (firstKey == "rl") firstRes else null) {
                            AppSettings.addSearch(ctx, q); onBrowse(BrowseReq("Search “$q” · Live TV", rl, S_SORT_AZ))
                        }
                    }
                    genreHit?.let { (g, gm, gs) ->
                        if (gm.isNotEmpty() && (fl == 0 || fl == 1)) item(key = "genre_m") { SearchTitleRow("$g movies", gm, cardW, null, report, openS) }
                        if (gs.isNotEmpty() && (fl == 0 || fl == 2)) item(key = "genre_s") { SearchTitleRow("$g shows", gs, cardW, null, report, openS) }
                    }
                    if (sh.isNotEmpty()) item(key = "shows") { SearchShowRow(sh, fr("shows")) { ch -> keepFor(ch); onOpen(ch) } }
                }
                    }
                }
            }
        }
        Sidebar(
            tab,
            { id -> if (id == tab) scope.launch { state.scrollToItem(0) }; onTab(id) },
            Modifier.align(SidebarPrefs.align()), sideFocus
        ) { inSidebar = it }
    }
}

@Composable
private fun SearchRowHeader(title: String, count: Int, headerReq: FocusRequester, firstCard: FocusRequester, rowState: androidx.compose.foundation.lazy.LazyListState, onAll: () -> Unit) {
    val sc = rememberCoroutineScope()
    val key = NavState.tab.toString() + "|" + title
    LaunchedEffect(Unit) {
        if (PillMemory.key == key) {
            delay(250)
            runCatching { headerReq.requestFocus() }
            PillMemory.key = null
        }
    }
    // Redesign "Screen 1": the row's name first, how many, and "View all" at the right end
    Row(Modifier.fillMaxWidth().padding(start = DS.PageX, end = DS.PageX, top = 22.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = spx(DS.SectionTitleSp), fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(12.dp))
        Text(count.toString(), color = Color(0xFF7D8496), fontSize = 16.sp, raw = true)
        Spacer(Modifier.weight(1f))
        SmallPill("View all", Modifier.focusRequester(headerReq).onPreviewKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                // First card not in view (row shifted sideways) or not yet composed: first to the start, then highlight.
                // Before, the focus got stuck here because the failure was swallowed.
                if (!firstCard.tryFocus()) sc.launch {
                    rowState.scrollToItem(0)
                    repeat(3) { withFrameNanos { } }
                    runCatching { firstCard.requestFocus() }
                }
                true
            } else false
        }, trailing = AIcon.Right) { PillMemory.key = key; onAll() }
    }
}

@Composable
private fun SearchAllTile(live: Boolean, w: Dp, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) focusScale(1.08f) else 1f, FocusMotion, label = "searchalltile")
    if (live) {
        val shape = RoundedCornerShape(DS.RadiusM)
        Column(
            Modifier.width(w).graphicsLayer { scaleX = s; scaleY = s }.focusGlow(f, shape).clip(shape).background(Surf)
                .border(1.dp, FofGlass.edge(false), shape)
                .onFocusChanged { f = it.isFocused }
                .clickable(onClick = onClick)
        ) {
            Box(Modifier.fillMaxWidth().height(110.dp), contentAlignment = Alignment.Center) {
                IconLabel(null, "View all", Color.White, 17.sp, FontWeight.Bold, trailing = AIcon.Right)
            }
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(" ", fontSize = 15.sp, maxLines = 1)
                Text(" ", fontSize = 13.sp, maxLines = 1)
            }
        }
    } else {
        val shape = RoundedCornerShape(DS.RadiusM)
        Column(
            Modifier.width(w).graphicsLayer { scaleX = s; scaleY = s }
                .onFocusChanged { f = it.isFocused }
                .clickable(onClick = onClick)
        ) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(2f / 3f).focusGlow(f, shape).clip(shape).background(Surf)
                    .border(1.dp, FofGlass.edge(false), shape),
                contentAlignment = Alignment.Center
            ) {
                IconLabel(null, "View all", Color.White, 18.sp, FontWeight.Bold, trailing = AIcon.Right)
            }
            Text(" ", fontSize = 15.sp, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
            Text(" ", fontSize = 13.sp, maxLines = 1)
        }
    }
}

@Composable
private fun SearchRow(
    title: String, list: List<Item>, cardW: Int, onOpen: (Item) -> Unit,
    firstReq: FocusRequester? = null, onAll: () -> Unit
) {
    val rowState = RowStates.get("${NavState.tab}|$title")
    val liveRow = list.firstOrNull()?.kind == Kind.LIVE
    val headerReq = remember { FocusRequester() }
    val firstCard = firstReq ?: remember { FocusRequester() }
    val report = LocalSearchFocus.current
    Column {
        SearchRowHeader(title, list.size, headerReq, firstCard, rowState, onAll)
        Box(
            Modifier.onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp && e.nativeKeyEvent.repeatCount == 0) {
                    headerReq.tryFocus()
                } else false
            }
        ) {
            LazyRow(
                state = rowState,
                contentPadding = PaddingValues(horizontal = DS.PageX, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                itemsIndexed(list.take(60)) { i, x ->
                    val fr = (if (i == 0) Modifier.focusRequester(firstCard) else Modifier).onFocusChanged { if (it.hasFocus) report(x) }
                    if (x.kind == Kind.LIVE) LiveCard(x, { onOpen(x) }, Modifier.width((cardW * 4 / 3).dp).then(fr))
                    else PosterCard(x, { onOpen(x) }, Modifier.width(cardW.dp).restoreFocus(x.id).then(fr))
                }
                item { SearchAllTile(liveRow, if (liveRow) (cardW * 4 / 3).dp else cardW.dp, onAll) }
            }
        }
    }
}

/** Display of the input (read only: typing is done with the on-screen keyboard on the left). */
@Composable
private fun QueryBox(text: String, modifier: Modifier) {
    if (LmLook.ON) {
        // Search option B: a rounded search field with the magnifier, the typed text and a caret
        Row(
            modifier.height(52.dp).clip(RoundedCornerShape(50)).background(Color(0x10FFFFFF)).border(1.dp, Color(0x1CFFFFFF), RoundedCornerShape(50))
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MenuIcon(4, Color(0x99FFFFFF), Modifier.size(22.dp))
            if (text.isEmpty()) Text("Search movies and shows", color = Color(0x80FFFFFF), fontSize = 18.sp, maxLines = 1, raw = true)
            else Text(text, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, raw = true)
            Box(Modifier.width(2.dp).height(24.dp).background(Color.White))
        }
        return
    }
    // Netflix: magnifier and the typed text on a plain line, no box
    Row(
        modifier.height(54.dp).drawBehind { drawLine(Color(0xFF5A5A5A), androidx.compose.ui.geometry.Offset(0f, size.height - 1f), androidx.compose.ui.geometry.Offset(size.width, size.height - 1f), 2f) },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MenuIcon(4, Color(0xFF8C8C8C), Modifier.size(24.dp))
        if (text.isEmpty()) Text("Search", color = Color(0xFF8C8C8C), fontSize = 22.sp, maxLines = 1, raw = true)
        else Text(text, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, raw = true)
    }
}

/** Heuristic for the sports hub filter: channel name or category looks like sports. */
internal object SearchSport {
    private val WORDS = listOf("sport", "dazn", "espn", "eurosport", "bein", "arena", "sky sport", "nba", "nfl", "nhl", "ufc", "f1", "fußball", "fussball", "football", "soccer", "tennis", "golf")
    fun isSport(i: Item): Boolean {
        val t = (i.title + " " + i.group).lowercase()
        return WORDS.any { it in t }
    }
}

private val KB_SYMBOLS = listOf("-/:;()&@\"", ".,?!'+=_%", "#*<>[]{}~")
// Special letters for other languages (German, French, Spanish, Turkish, Nordic, Slavic ...)
private val KB_SPECIAL = listOf("äöüßéèêàâç", "ñışğčćšžđå", "øæœíóúáãõ")
private const val KB_COLS = 7
private const val KB_ALPHA = "abcdefghijklmnopqrstuvwxyz"
private val KB_NUMBERS = "1234567890" + KB_SYMBOLS.joinToString("")
private val KB_ACCENTS = KB_SPECIAL.joinToString("")

/**
 * A–Z on-screen keyboard in 7 columns (redesign "Screen 1", 28 Nov 2026): letters in order, the layer key ("123" for
 * numbers and symbols) and backspace in the last row, then space, special letters, phone, voice and clear. Right on the
 * last key of a row goes to the results.
 */
@Composable
internal fun SearchKeyboard(
    modifier: Modifier, onKey: (String) -> Unit, onSpace: () -> Unit, onDelete: () -> Unit, onClear: () -> Unit,
    onPhone: (() -> Unit)?, onVoice: (() -> Unit)?,
    firstKey: FocusRequester, onFocusChange: (Boolean) -> Unit, onRight: () -> Boolean
) {
    var symbols by remember { mutableStateOf(false) }
    var special by remember { mutableStateOf(false) }
    val chars = if (symbols) KB_NUMBERS else if (special) KB_ACCENTS else KB_ALPHA
    // Characters, then the layer key and backspace, in rows of KB_COLS
    val keys: List<String> = chars.map { it.toString() } + listOf(if (symbols) "abc" else "123", "⌫")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        keys.chunked(KB_COLS).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEachIndexed { c, k ->
                    val m = Modifier.weight(1f).then(if (r == 0 && c == 0) Modifier.focusRequester(firstKey) else Modifier)
                    val right = if (c == row.lastIndex) onRight else null
                    when (k) {
                        "⌫" -> KbKey("", m, onFocusChange, right, icon = AIcon.Backspace) { onDelete() }
                        "123", "abc" -> KbKey(k, m, onFocusChange, right) { symbols = !symbols; special = false }
                        else -> KbKey(k, m, onFocusChange, right) { onKey(k) }
                    }
                }
                // A short last row keeps the key width of the rows above
                repeat(KB_COLS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            KbKey("Leer", Modifier.weight(2.4f), onFocusChange, null) { onSpace() }
            KbKey(if (special) "abc" else "äöü", Modifier.weight(1.4f), onFocusChange, null) { special = !special; symbols = false }
            if (onPhone != null) KbKey("", Modifier.weight(1f), onFocusChange, null, icon = AIcon.Phone) { onPhone() }
            if (onVoice != null) KbKey("", Modifier.weight(1f), onFocusChange, null, icon = AIcon.Mic) { onVoice() }
            KbKey("Alles", Modifier.weight(1.6f), onFocusChange, onRight) { onClear() }
        }
    }
}

@Composable
private fun KbKey(label: String, modifier: Modifier, onFocusChange: (Boolean) -> Unit, onRight: (() -> Boolean)?, icon: AIcon? = null, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) focusScale(1.08f) else 1f, FocusMotion, label = "kbkey")
    val shape = RoundedCornerShape(8.dp)
    Box(
        // Dark key boxes, light letters; the selected key is white with dark text
        modifier.height(if (LmLook.ON) 44.dp else 40.dp).graphicsLayer { scaleX = sc; scaleY = sc }.clip(if (LmLook.ON) RoundedCornerShape(12.dp) else shape)
            .background(if (f) DS.FocusFill else if (!LmLook.ON) Color(0xFF1B2030) else if (label.length > 1 || icon != null) Color(0x0FFFFFFF) else Color.Transparent)
            .onPreviewKeyEvent { e ->
                if (onRight != null && e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) onRight() else false
            }
            .onFocusChanged { if (f != it.isFocused) { f = it.isFocused; onFocusChange(it.isFocused) } }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (icon != null) AppIcon(icon, if (f) DS.FocusInk else Color(0xFFE6E8EE), size = 18.dp)
            if (label.isNotEmpty()) Text(label, color = if (f) DS.FocusInk else Color(0xFFE6E8EE), fontSize = if (label.length > 1) 14.sp else if (LmLook.ON) 20.sp else 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

private val LocalSearchFocus = compositionLocalOf<(Item) -> Unit> { {} }

/** Info panel above the hits (like the cinema view): picture, title, format, year, rating, genres and description of the highlighted title. */
@Composable
private fun SearchInfoPanel(item: Item?, modifier: Modifier) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(DS.RadiusL)
    Box(modifier.glass(shape, 2)) {
        if (item == null) {
            Text("Select a title to preview its description, rating, and format.", color = Muted, fontSize = 16.sp,
                modifier = Modifier.align(Alignment.Center).padding(24.dp))
            return@Box
        }
        // Wait a moment so quickly moving across the hits does not load anything
        val meta by produceState<Meta?>(null, item.id) {
            value = null
            if (item.kind == Kind.LIVE) return@produceState
            delay(200)
            value = MetaRepo.basic(ctx, item) ?: MetaRepo.cached(item)
        }
        val epg by produceState(emptyList<EpgEntry>(), item.id) {
            value = emptyList()
            if (item.kind != Kind.LIVE) return@produceState
            delay(200)
            value = kotlinx.coroutines.withContext(Dispatchers.Default) { Epg.now(item) }
        }
        val m = meta
        val nowE = Epg.current(epg)
        Row(Modifier.fillMaxSize().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val img = m?.poster ?: item.logo
            Box(Modifier.fillMaxHeight().aspectRatio(if (item.kind == Kind.LIVE) 1f else 2f / 3f).clip(RoundedCornerShape(DS.RadiusS)).background(DS.Overlay2)) {
                if (img != null) coil.compose.AsyncImage(img, null, Modifier.fillMaxSize(), contentScale = if (item.kind == Kind.LIVE) androidx.compose.ui.layout.ContentScale.Fit else androidx.compose.ui.layout.ContentScale.Crop)
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                FofEyebrow(if (item.kind == Kind.MOVIE) "MOVIE" else if (item.kind == Kind.SERIES) "SERIES" else "LIVE TV", compact = true)
                Text(raw = true, text = item.title, color = Color.White, fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                val parts = ArrayList<String>()
                parts.add(when (item.kind) { Kind.MOVIE -> "Movie"; Kind.SERIES -> "TV Show"; else -> "Live" })
                (item.year?.toString() ?: m?.year)?.let { parts.add(it) }
                m?.runtime?.takeIf { it > 0 }?.let { parts.add("$it min") }
                (item.quality)?.let { parts.add(it) }
                m?.genres?.take(3)?.let { parts.addAll(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    m?.score()?.let { sc ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(AIcon.Star, DS.Gold, size = 16.dp)
                            Text(raw = true, text = String.format(java.util.Locale.US, "%.1f", sc), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(raw = true, text = parts.joinToString("  ·  "), color = Muted, fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                val body = when {
                    item.kind == Kind.LIVE && nowE != null -> hhmm(nowE.start) + " – " + hhmm(nowE.end) + "  " + nowE.title
                    item.kind == Kind.LIVE -> item.group
                    else -> m?.overview.orEmpty()
                }
                if (body.isNotBlank()) Text(raw = true, text = body, color = Color(0xFFD5D8E2), fontSize = 15.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Best match of a search (redesign "Screen 1"): a large picture card of the first title (scene picture, kind, title, year,
 * genres, length) and the next two as compact rows beside it. OK opens the title.
 */
@Composable
private fun SearchTopResult(best: List<Item>, cardW: Int, first: FocusRequester?, onFocus: (Item) -> Unit, onOpen: (Item) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = DS.PageX, end = DS.PageX, top = 16.dp, bottom = 4.dp)) {
        val h = (cardW * 1.4f).dp
        val bigW = minOf(maxWidth * 0.58f, h * 16f / 9f)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TopResultCard(best[0], Modifier.width(bigW).height(h).then(if (first != null) Modifier.focusRequester(first) else Modifier), onFocus, onOpen)
            val more = best.drop(1).take(2)
            if (more.isNotEmpty()) Column(Modifier.weight(1f).height(h), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                more.forEach { MatchRow(it, Modifier.weight(1f).fillMaxWidth(), onFocus, onOpen) }
                if (more.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private fun kindLabel(i: Item) = when (i.kind) { Kind.MOVIE -> "Movie"; Kind.SERIES -> "TV Show"; else -> "Live TV" }

@Composable
private fun TopResultCard(item: Item, modifier: Modifier, onFocus: (Item) -> Unit, onOpen: (Item) -> Unit) {
    val m = rememberMeta(item)
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) focusScale(1.03f) else 1f, FocusMotion, label = "topres")
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.restoreFocus(item.id).graphicsLayer { scaleX = sc; scaleY = sc }.clip(shape).background(Surf2)
            .border(if (f) 3.dp else 1.dp, if (f) Color.White else DS.Hairline, shape)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus(item) }
            .clickable { onOpen(item) }
    ) {
        val img = m?.backdrop?.let { cardBackdrop(it) } ?: m?.poster ?: item.logo
        if (img != null) coil.compose.AsyncImage(img, item.title, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0xF0080A12))))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("TOP RESULT · " + kindLabel(item).uppercase(), color = Color(0xFFFFB4B8), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp, raw = true)
            Text(item.title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, raw = true)
            val parts = listOfNotNull(m?.year ?: item.year?.toString(), m?.genres?.take(2)?.takeIf { it.isNotEmpty() }?.joinToString(", "),
                m?.runtime?.takeIf { it > 0 }?.let { r -> if (r >= 60) "${r / 60}h ${r % 60}m" else "$r min" }, item.quality)
            if (parts.isNotEmpty()) Text(parts.joinToString(" · "), color = Color(0xFFC9CEDA), fontSize = 15.sp, maxLines = 1, raw = true)
        }
    }
}

@Composable
private fun MatchRow(item: Item, modifier: Modifier, onFocus: (Item) -> Unit, onOpen: (Item) -> Unit) {
    val m = rememberMeta(item)
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.restoreFocus(item.id).clip(shape).background(if (f) DS.FocusFill else Color(0x0DFFFFFF))
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus(item) }
            .clickable { onOpen(item) }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.fillMaxHeight().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Surf2)) {
            val img = m?.poster ?: item.logo
            if (img != null) coil.compose.AsyncImage(img, item.title, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(item.title, color = if (f) DS.FocusInk else Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, raw = true)
            val sub = listOfNotNull(kindLabel(item), m?.year ?: item.year?.toString(), m?.genres?.firstOrNull()).joinToString(" · ")
            Text(sub, color = if (f) DS.FocusInk.copy(alpha = 0.75f) else Color(0xFFA3AABB), fontSize = 14.sp, maxLines = 1, raw = true)
        }
    }
}

/** A remembered search under the keyboard: the term (OK searches again) and a small x at the end (removes it). */
@Composable
private fun RecentRow(term: String, modifier: Modifier, onClick: () -> Unit, onRemove: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    var fx by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier.weight(1f).height(34.dp).clip(shape).background(if (f) DS.FocusFill else Color.Transparent)
                .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AppIcon(AIcon.History, if (f) DS.FocusInk else Color(0xFF7D8496), size = 15.dp)
            Text(term, color = if (f) DS.FocusInk else Color(0xFFD4D8E2), fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, raw = true)
        }
        Box(
            Modifier.size(34.dp).clip(shape).background(if (fx) Color(0xFFC8102E) else Color.Transparent)
                .onFocusChanged { fx = it.isFocused }.clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) { Text("✕", color = if (fx) Color.White else Color(0xFF7D8496), fontSize = 13.sp, fontWeight = FontWeight.Bold, raw = true) }
    }
}

/** A result tab ("Movies 12"): bold white with a red line under it when open; white box when highlighted. */
@Composable
private fun SearchTab(label: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.clip(shape).background(if (f) DS.FocusFill else Color.Transparent)
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, color = if (f) DS.FocusInk else if (selected) Color.White else Color(0xFFA3AABB), fontSize = 17.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, raw = true)
            if (count != null && count > 0) Text(count.toString(), color = if (f) DS.FocusInk else Color(0xFF7D8496), fontSize = 15.sp, maxLines = 1, raw = true)
        }
        Box(Modifier.padding(top = 6.dp).width(28.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
            .background(if (selected && !f) Color(0xFFE50914) else Color.Transparent))
    }
}

/** Compact chip for the quick filters, suggestions and last searches above the keyboard (no check mark). */
@Composable
private fun MiniChip(label: String, selected: Boolean, modifier: Modifier = Modifier, raw: Boolean = false, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box(
        modifier.height(32.dp).clip(shape)
            .background(if (f) DS.FocusFill else if (selected) DS.Overlay3 else Surf)
            .then(if (f) Modifier else Modifier.background(FofGlass.sheen(0, false)))
            .border(DS.Border, if (f) DS.FocusFill else if (selected) Color(0x99FFFFFF) else DS.Hairline, shape)
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (f) DS.FocusInk else Color.White, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, raw = raw)
    }
}

/**
 * Runs one search source in the background. A source that fails (network, bad data, out of memory) gives [fallback]
 * instead of closing the app; only cancellation (a newer keystroke) passes through.
 */
private suspend fun <T> safely(fallback: T, block: suspend kotlinx.coroutines.CoroutineScope.() -> T): T =
    try { withContext(Dispatchers.Default, block) }
    catch (e: kotlinx.coroutines.CancellationException) { throw e }
    catch (e: Throwable) { android.util.Log.w("FofSearch", "search source failed", e); fallback }

/** Poster grid of the search (Netflix style): rows of cards that fill the width, no row titles. */
@Composable
private fun SearchGrid(list: List<Item>, cardW: Int, first: FocusRequester?, onOpen: (Item) -> Unit) {
    val report = LocalSearchFocus.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 24.dp, end = DS.PageX)) {
        val gap = 16
        val cols = ((maxWidth.value + gap) / (cardW + gap)).toInt().coerceIn(1, 7)
        val w = ((maxWidth.value - gap * (cols - 1)) / cols).dp
        Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            list.chunked(cols).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap.dp)) {
                    row.forEachIndexed { c, x ->
                        val m = if (r == 0 && c == 0 && first != null) Modifier.focusRequester(first) else Modifier
                        RowPosterCard(x, w, m.restoreFocus(x.id).onFocusChanged { if (it.hasFocus) report(x) }, expand = false) { onOpen(x) }
                    }
                }
            }
        }
    }
}


/**
 * Search option B (Med, 13 Dec 2026): the best match fills the top of the results like the top of Home – its scene
 * picture melting into the page, TOP RESULT, the title, the website's info lines, two lines of description and the
 * website's pills (Watch opens its page and starts the best stream, Details opens the page, My List).
 */
@Composable
private fun SearchHeroResult(item: Item, first: FocusRequester?, onFocus: (Item) -> Unit, onOpen: (Item) -> Unit) {
    val ctx = LocalContext.current
    val m = rememberFullMeta(item, rememberMeta(item))
    // Without a scene picture the block shrinks to its text and buttons (no empty dark band)
    Box(Modifier.fillMaxWidth().then(if (m?.backdrop != null) Modifier.height(330.dp) else Modifier.padding(top = 6.dp, bottom = 18.dp))) {
        m?.backdrop?.let { bg ->
            Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }) {
                coil.compose.AsyncImage(cardBackdrop(bg), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop, alignment = Alignment.TopEnd)
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xFF07090C), 0.18f to Color(0xCC07090C), 0.6f to Color.Transparent)))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color(0xFF07090C))))
            }
        }
        Column(Modifier.align(Alignment.CenterStart).padding(start = DS.PageX, top = if (m?.backdrop != null) 24.dp else 8.dp).widthIn(max = 430.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("TOP RESULT · " + kindLabel(item).uppercase(), color = Color(0xFFFF6B74), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.6.sp, raw = true)
            Text(item.title, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 40.sp, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, raw = true)
            if (item.kind != Kind.LIVE) WebDetailMeta(item, m, item.episodes.map { it.season }.distinct().size)
            m?.overview?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color(0xD9FFFFFF), fontSize = 15.sp, lineHeight = 22.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, raw = true)
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                WebPill("Watch", AIcon.Play, true, (if (first != null) Modifier.focusRequester(first) else Modifier).restoreFocus(item.id)
                    .onFocusChanged { if (it.isFocused) onFocus(item) }, 46) {
                    if (item.id.startsWith("stremio:")) AppNav.autoStream = item.id
                    onOpen(item)
                }
                WebPill("Details", null, false, Modifier, 46) { onOpen(item) }
                if (item.kind != Kind.LIVE) {
                    var saved by remember(item.id) { mutableStateOf(Library.isWatch(item.id)) }
                    WebPill(if (saved) "In My List" else "My List", if (saved) AIcon.Check else AIcon.Plus, false, Modifier, 46) {
                        Library.toggleWatch(ctx, item.id); saved = Library.isWatch(item.id)
                    }
                }
            }
        }
    }
}
