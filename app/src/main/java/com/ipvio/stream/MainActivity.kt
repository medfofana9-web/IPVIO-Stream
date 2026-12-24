package com.ipvio.stream

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.Alignment
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import coil.Coil
import coil.ImageLoader
import coil.memory.MemoryCache

private var syncTick = -1

class MainActivity : ComponentActivity() {
    /** Escape (keyboards, desktop remotes) works like Back everywhere. */
    private var ambientSwallow = -1

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN) Busy.last = System.currentTimeMillis()
        // Ambient screen: a key wakes it and is used up (up and down of that key)
        if (event.action == android.view.KeyEvent.ACTION_DOWN && Ambient.key()) { ambientSwallow = event.keyCode; return true }
        if (event.action == android.view.KeyEvent.ACTION_UP && ambientSwallow == event.keyCode) { ambientSwallow = -1; return true }
        // "What's on now": the remote's Guide / Live TV key opens Sports with the games on now (outside the player)
        if ((event.keyCode == android.view.KeyEvent.KEYCODE_GUIDE || event.keyCode == android.view.KeyEvent.KEYCODE_TV) && !AppNav.playing) {
            if (event.action == android.view.KeyEvent.ACTION_UP) AppNav.onNowSignal++
            return true
        }
        // Menu (☰) twice quickly: send a lag report of what this TV measured right now (LagReport)
        if (event.keyCode == android.view.KeyEvent.KEYCODE_MENU && event.action == android.view.KeyEvent.ACTION_UP && LagReport.onMenuUp(this)) return true
        if (event.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == android.view.KeyEvent.ACTION_UP) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Create the Compose states of these objects on the main thread before the account sync can touch them first on a
        // background thread: a state created there after the welcome screen's snapshot crashed it ("Reading a state that
        // was created after the snapshot was taken", auto-report #63, ProfileAvatars.version read in FofWelcome).
        // Same for the states the report threads read (frame metrics thread, freeze watch): see StateWarmUp
        StateWarmUp.run()
        ReportCtx.initDisplay(this)
        // Real frame times on this TV (summaries go to the account's problem list)
        FrameStats.install(this)
        FreezeWatch.install(this)
        // Load settings early so colors and size are right in the very first frame.
        Profiles.init(this)
        val pick = Profiles.needsPicker(this)
        if (!pick) AppSettings.init(this)
        General.init(this)
        Boomer.init(this)
        HomeLayout.init(this); BoomerLayout.init(this); FofPrefs.init(this); SportSession.init(this)
        // Sports scores load in the background shortly after start, so the sports page opens with games instead of waiting
        SportData.initDisk(this)
        if (General.sportLive) lifecycleScope.launch {
            // After Home's first seconds (its rows and posters come first); the stores are already read in the background
            kotlinx.coroutines.delay(6000)
            SportLeagues.init(this@MainActivity)
            SportData.warmUp(SportLeagues.enabled())
        }
        // Family account: take over the owner's setup (playlist, addons) shortly after start, then every 3 hours
        FofAccount.init(this)
        lifecycleScope.launch {
            kotlinx.coroutines.delay(10_000)
            while (true) { if (FofAccount.signedIn) runCatching { FofAccount.sync(this@MainActivity) }; kotlinx.coroutines.delay(3 * 3600_000L) }
        }
        // Sources of Continue watching and the addons are checked in the background (SourceCheck), so Resume starts a
        // source that works; never while something plays
        lifecycleScope.launch {
            kotlinx.coroutines.delay(90_000)
            while (true) {
                if (FofAccount.signedIn && Reminders.foreground && !AppNav.playing) runCatching { SourceCheck.maybeRun(applicationContext) }
                kotlinx.coroutines.delay(5 * 60_000L)
            }
        }
        // Extra audio decoder (AC3/DTS): checked in the background so the first player never waits for it
        SoftAudio.warmUp(this)
        FontWarmUp.start()
        // Personal data (Continue watching, watched, My List, favorites) follows the signed-in person: every 2 minutes
        // while the app is open (cheap: only a time stamp is fetched when nothing changed); also on return and on leaving
        lifecycleScope.launch {
            kotlinx.coroutines.delay(4_000)
            while (true) {
                // Every 20 s: the profile in use (one small request when nothing changed), so progress from another TV
                // shows within seconds; every 2 minutes also the account (still allowed? profiles, PINs, addons)
                if (FofAccount.signedIn && Reminders.foreground) {
                    if (++syncTick % 6 == 0) AccountCloud.run(applicationContext)
                    // Frame summary every ~5 minutes of use
                    if (syncTick % 15 == 0) FrameStats.flush(applicationContext)
                    // With the realtime feed up, changes arrive instantly: the check then runs once a minute as a fallback
                    if (!LiveSync.live || syncTick % 3 == 0) CloudSync.run(applicationContext)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { LiveSync.ensure(applicationContext) } }
                }
                kotlinx.coroutines.delay(20_000)
            }
        }
        // Prepare Search after Home settles and the playlist is actually available.
        // A fixed one-shot delay missed slow provider loads and left first Search opening cold.
        lifecycleScope.launch(Dispatchers.Default) {
            kotlinx.coroutines.delay(8_000)
            repeat(24) {
                val channels = PlaylistStore.channels
                if (channels.isNotEmpty()) {
                    runCatching { SearchCache.build(channels); SearchCache.suggest(channels) }
                    return@launch
                }
                kotlinx.coroutines.delay(2_500)
            }
        }
        Catalog.init(this); Catalog.preload()
        CatalogItems.init(this); TmdbExtra.init(this)
        // Fof TV: the settings website is always reachable on the local network (address: phone icon in the menu)
        RemoteHub.attach(this)
        SidebarPrefs.init(this)
        Config.init(this)
        LiveSettings.init(this)
        Recorder.attach(this)
        MobilePrefs.apply(this)
        // Fresh start (not just a rotated/recreated screen): "Resume last watched at start" may apply again.
        // The process often lives on after quitting; the marker flag therefore stayed set from the first start and nothing was opened any more.
        if (savedInstanceState == null) General.startupHandled = false
        // WorkManager sets up its database on first use: off the main thread, so the first screen is not delayed
        val app = applicationContext
        Thread({ runCatching { Updater.apply(app) } }, "updater-apply").start()
        CrashLog.install(this)
        Coil.setImageLoader(
            ImageLoader.Builder(this)
                .memoryCache {
                    val t = Mem.tier(this)
                    MemoryCache.Builder(this).let { b -> Mem.imageCacheBytes(t)?.let { b.maxSizeBytes(it) } ?: b.maxSizePercent(Mem.imageCachePercent(t)) }.build()
                }
                // Saved pictures: a fixed cap (Coil's default grows to 250 MB) – 60 MB on budget boxes, 150 MB otherwise.
                // Same folder as before, so Settings > Storage still shows and clears it.
                .diskCache {
                    coil.disk.DiskCache.Builder().directory(cacheDir.resolve("image_cache"))
                        .maxSizeBytes(if (Mem.tier(this) <= 1) 60L * 1024 * 1024 else 150L * 1024 * 1024).build()
                }
                .allowRgb565(true)
                .crossfade(false)
                .build()
        )
        ScreenAwake.attach(this)
        intent?.getStringExtra(Reminders.EXTRA_CH)?.let { AppNav.openChannel = it }
        intent?.getStringExtra(HomeRow.EXTRA)?.let { AppNav.openResume = it }
        if (BuildConfig.VERSION_NAME.endsWith("-test")) intent?.getStringExtra("fof_test_url")?.let { AppNav.testUrl = it }
        if (BuildConfig.VERSION_NAME.endsWith("-test") && intent?.getBooleanExtra("fof_taste", false) == true) Taste.testForce = true
        MainSampler.register(this)
        if (BuildConfig.VERSION_NAME.endsWith("-test")) intent?.getIntExtra("fof_profile_start", 0)?.takeIf { it > 0 }?.let { MainSampler.run(it, "start") }
        // Stores read when a title page opens: loaded from disk in the background now, so the first open does not wait
        // on the disk (episode progress) or on the keystore (debrid token)
        run {
            val app = applicationContext
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    // The profile list is UI state: set up on the main thread, then only file names are used here
                    val id = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { Profiles.init(app); Profiles.active }
                    listOf("ipvio_eprog", "ipvio_watch", "ipvio_hist", "ipvio_lib", "fof_flags", "fof_catalog_items",
                        "ipvio_sportleagues", "ipvio_sportfavs", "ipvio_sportfix", "fof_sportlearn", "ipvio_sporthub", "fof_sport")
                        .forEach { app.getSharedPreferences(Profiles.scopedName(it, id), MODE_PRIVATE).all }
                    app.getSharedPreferences("fof_stremio", MODE_PRIVATE).all
                    Debrid.init(app)
                }
            }
        }
        // Performance test: load the given playlist once, without the setup screens and without asking for languages
        if (BuildConfig.VERSION_NAME.endsWith("-test")) intent?.getStringExtra("fof_test_playlist")?.let { u ->
            val app = applicationContext
            lifecycleScope.launch {
                if (PlaylistStore.savedUrl(app) != u) PlaylistStore.load(app, u, true, ask = false)
            }
        }
        setContent { HouseholdGate(pick) }
        // The start picture behind the app (windowBackground) is covered by the app from the first frame on; without it
        // the screen is not filled once more on every frame
        window.decorView.post { window.decorView.postDelayed({ runCatching { window.setBackgroundDrawable(null) } }, 1500) }
    }

    /** Reminder tapped while the app is already running: open the channel. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(Reminders.EXTRA_CH)?.let { AppNav.openChannel = it }
        intent.getStringExtra(HomeRow.EXTRA)?.let { AppNav.openResume = it }
    }

    override fun onStart() {
        SportPlan.kick()   // back in front: bring the game plan up to date at once
        super.onStart()
        FreezeWatch.front(true)
        Reminders.foreground = true
        Presence.foreground = true
        CastInbox.start(applicationContext)   // "Play on TV" from the iPhone / Mac app, while the app is in front
    }

    override fun onStop() {
        FreezeWatch.front(false)
        Reminders.foreground = false
        Presence.foreground = false
        FrameStats.flush(applicationContext)
        // Leaving the app or the TV goes to sleep: save where this person stopped right away
        CloudSync.now(applicationContext)
        LiveSync.stop()
        CastInbox.stop()
        super.onStop()
    }

    /** Home key (or app switch) by the user – not on the screensaver and not on trailer/external player. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        AppNav.leftByUser = true
        leftAt = android.os.SystemClock.elapsedRealtime()
    }

    /**
     * Back in the app: to the home screen only after a long break (30 min, like Netflix). Android also reports "left by
     * the user" when the app opens another screen on top (voice search, installer, system settings): coming back from
     * those used to throw away the screen, row and title you were on.
     */
    override fun onRestart() {
        super.onRestart()
        if (AppNav.leftByUser) {
            AppNav.leftByUser = false
            if (android.os.SystemClock.elapsedRealtime() - leftAt > 30 * 60_000L) AppNav.homeSignal++
        }
    }
    private var leftAt = 0L

    override fun onResume() {
        super.onResume()
        // After standby or app switch set the window flag again in case the system dropped it
        ScreenAwake.apply()
        // Back in the app: pick up what this person watched on another TV, and addons added on another TV
        AccountCloud.kick(applicationContext, 0)
        CloudSync.now(applicationContext)
        Thread { runCatching { LiveSync.ensure(applicationContext) } }.start()
    }

    override fun onDestroy() {
        ScreenAwake.detach(this)
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        @Suppress("DEPRECATION")
        val low = TRIM_MEMORY_RUNNING_LOW
        if (level >= low) Mem.trim(this)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        Mem.trim(this)
    }
}

/**
 * Home, Movies and TV Shows (Med, 13 Dec 2026 onn video: "going up and down can be even smoother"): the rows just below
 * and above the screen are built ahead of time, so a row is ready before Down slides it in instead of being built in
 * the frame it appears (that was the small hitch on every Down press).
 */
@OptIn(ExperimentalFoundationApi::class)
@androidx.compose.runtime.Composable
fun tabListState(): androidx.compose.foundation.lazy.LazyListState =
    rememberLazyListState(cacheWindow = androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow(ahead = if (Lite.on) 240.dp else 420.dp, behind = if (Lite.on) 120.dp else 220.dp))

/** Every other list and grid (details, sports, Live TV, browse, categories): the next screenful is built ahead too. */
@OptIn(ExperimentalFoundationApi::class)
@androidx.compose.runtime.Composable
fun smoothListState(): androidx.compose.foundation.lazy.LazyListState =
    rememberLazyListState(cacheWindow = androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow(ahead = if (Lite.on) 200.dp else 320.dp, behind = if (Lite.on) 96.dp else 160.dp))

@OptIn(ExperimentalFoundationApi::class)
@androidx.compose.runtime.Composable
fun smoothGridState(): androidx.compose.foundation.lazy.grid.LazyGridState =
    androidx.compose.foundation.lazy.grid.rememberLazyGridState(cacheWindow = androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow(ahead = if (Lite.on) 200.dp else 320.dp, behind = if (Lite.on) 96.dp else 160.dp))

@OptIn(ExperimentalFoundationApi::class)
val SmoothSpec = object : BringIntoViewSpec {
    // Spring (no restart from standstill per press): lists, details, search and menus move evenly under quick presses.
    // Stiffness 520 (was 1100), the same quarter-second glide as Home, so the whole app moves alike (Med, 13 Dec 2026).
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
        androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 520f)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val peek = 90f
        val leading = offset
        val trailing = offset + size
        return when {
            leading >= 0f && trailing <= containerSize -> 0f
            leading < 0f && trailing > containerSize -> 0f
            leading < 0f -> leading - peek
            else -> trailing - containerSize + peek
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun App(pick: Boolean = false) {
    // Display size: the design is for 960 dp width. On devices with more dp (e.g. Fire TV) it is scaled up automatically.
    val cfg = LocalConfiguration.current
    val base = LocalDensity.current
    val factor = ThemeMath.uiFactor(Look.uiScale, cfg.screenWidthDp, cfg.screenHeightDp)
    val tf = General.textFactor()
    val scaled = remember(base.density, base.fontScale, factor, tf) { Density(base.density * factor, base.fontScale * tf) }
    CompositionLocalProvider(
        LocalDensity provides scaled,
        LocalBringIntoViewSpec provides SmoothSpec,
        LocalOverscrollFactory provides null
    ) {
        val c = LocalContext.current
        var picked by remember { mutableStateOf(!pick) }
        // First time on a profile (or "Your taste" in Manage Profiles): a few questions to tailor it
        var tasting by remember { mutableStateOf(false) }
        LaunchedEffect(picked) { if (picked && Taste.needed(c)) tasting = true }
        if (!picked) ProfilePicker { id -> MainSampler.mark("profile picked"); Profiles.select(c, id); FofAccount.reload(c); AppSettings.init(c); Parental.init(c); LangFilter.init(c); Boomer.init(c); HomeLayout.init(c); BoomerLayout.init(c); picked = true }
        else if (tasting) TasteSetup { tasting = false }
        else {
            LaunchedEffect(Unit) { delay(10_000); runCatching { SportAlerts.run(c.applicationContext) } }   // after the start: the playlist and the home screen come first
            LaunchedEffect(Unit) { delay(15_000); runCatching { GameDay.run(c.applicationContext) } }   // Fof Game Day: reminders and close-game alerts
            LaunchedEffect(Unit) { runCatching { SportPlan.run(c.applicationContext) } }   // daily game plan: games matched to channels ahead of time
            Box(Modifier.fillMaxSize()) {
                // Under the screensaver the screen stays composed (nothing is lost) but is not drawn: the GPU drew all of
                // Home first and the screensaver on top, every frame (#53: 98-100 % slow frames, GPU 70-81 %)
                Box(Modifier.fillMaxSize().drawWithContent { if (!Ambient.on) drawContent() }) { AppContent() }
                SportPlayerOverlay(); SportAlertHost(); QuickMenuHost(); AmbientHost()
            }
        }
        // New version available: dialog with one button (above every screen)
        UpdatePromptHost()
        // The app closed by an error in the last 30 minutes: show why (once), so it can be reported
        LastCrashNotice()
        // Short animated Fof TV logo on a cold start (Netflix-style opening, our own mark)
        LaunchIntro()
    }
}

/** "Adjust screen": margin all around (in percent of width/height) in case the TV cuts off edges. */
fun Modifier.fitScreenInset(on: Boolean): Modifier = if (!on || (General.fitX == 0 && General.fitY == 0)) this else this.layout { m, c ->
    val dx = (c.maxWidth * General.fitX / 100f).toInt()
    val dy = (c.maxHeight * General.fitY / 100f).toInt()
    val inner = c.copy(maxWidth = (c.maxWidth - 2 * dx).coerceAtLeast(0), maxHeight = (c.maxHeight - 2 * dy).coerceAtLeast(0), minWidth = 0, minHeight = 0)
    val pl = m.measure(inner)
    layout(c.maxWidth, c.maxHeight) { pl.place(dx, dy) }
}

private val SE_RE = Regex("""S(\d+)E(\d+)""")

@Composable
private fun AppContent() {
    val ctx = LocalContext.current
    remember {
        AppSettings.init(ctx); WatchStore.init(ctx); History.init(ctx); Library.init(ctx); QualityStore.init(ctx)
        PlaybackPrefs.init(ctx); DeadLinks.init(ctx); ChannelLists.init(ctx); Reminders.init(ctx); Reminders.schedule(ctx); 0
    }
    // Interrupted in the middle of adding last time (crash, power loss): the add screen automatically continues loading
    val resumeAdd = remember { PlaylistStore.pending(ctx)?.autoResume == true }
    // Signed in to an account: straight into the app – the account's playlist loads in the background (AccountCloud)
    var adding by remember { mutableStateOf((PlaylistStore.savedUrl(ctx) == null && !FofAccount.signedIn) || resumeAdd) }
    LaunchedEffect(FofAccount.signedInState) { if (FofAccount.signedInState && adding && !resumeAdd && PlaylistStore.pending(ctx) == null) adding = false }
    // Top detail page (Item or PersonRef) plus back stack, so Back retraces Movie → Person → Movie
    var top by remember { mutableStateOf<Any?>(null) }
    // A player return must not fade out and reconstruct the previous card grid.
    // Keep its remembered list state and focused card visible immediately.
    var returningFromPlayer by remember { mutableStateOf(false) }
    val trail = remember { mutableStateListOf<Any>() }
    val detail = top as? Item
    val personTop = top as? PersonRef
    fun pushTop(x: Any) { returningFromPlayer = false; top?.let { trail.add(it) }; top = x }
    fun popTop() { returningFromPlayer = false; top = trail.removeLastOrNull() }
    var browse by remember { mutableStateOf<BrowseState?>(null) }
    var cats by remember { mutableStateOf<CatReq?>(null) }
    // A streaming service's page (Home → Streaming services), Netflix-style rows
    var hub by remember { mutableStateOf<TmdbExtra.Service?>(null) }
    var playing by remember { mutableStateOf<PlayReq?>(null) }
    var tab by remember { mutableStateOf(SettingsLogic.resolveStartTab(General.startTab, AppSettings.menuOrder.toList(), AppSettings.menuHidden.toList())) }
    val gridState = remember(browse) { LazyGridState() }
    val states = listOf(
        tabListState(), tabListState(), tabListState(),
        smoothListState(), smoothListState(), smoothListState(), smoothListState(),
        smoothListState(), smoothListState(), smoothListState(), smoothListState(), smoothListState()
    )

    // New app version on GitHub? Check silently once a day; a find appears in the bell at the top right.
    // Fof TV: also every hour while the app stays open, and each time it comes back to the front (Fire TV keeps apps in memory)
    LaunchedEffect(Unit) {
        delay(3_000)   // only after the start, the playlist takes priority
        runCatching { AppUpdate.startCheck(ctx) }
        while (true) {
            delay(15 * 60_000L)
            runCatching { AppUpdate.startCheck(ctx) }
        }
    }
    val updScope = rememberCoroutineScope()
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) updScope.launch { runCatching { AppUpdate.startCheck(ctx) } }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { General.cleanupLegacy(ctx) }
        if (resumeAdd) return@LaunchedEffect
        PlaylistStore.savedUrl(ctx)?.let { u ->
            // Restore the last validated local playlist first, regardless of refresh schedule.
            // A network change or an unreachable provider must not block startup.
            val cached = PlaylistStore.load(ctx, u, false, skipNetworkWhenCached = true)
            val lastFail = withContext(Dispatchers.IO) { General.lastRefreshFail(ctx) }
            if (cached && SettingsLogic.startRefreshDue(General.plan(), General.lastRefresh, lastFail, System.currentTimeMillis(), General.zone())) {
                // Defer network refresh until the cached catalog has been displayed, and start it in a pause of the remote
                // (download and parse compete with navigation for the CPU on a Fire TV stick)
                kotlinx.coroutines.delay(20_000)
                do {
                    snapshotFlow { !AppNav.playing }.first { it }
                    Busy.quiet(15_000)
                } while (AppNav.playing)
                if (!PlaylistStore.loading && DeviceCaps.online(ctx)) {
                    val refreshed = PlaylistStore.load(ctx, u, false, skipNetworkWhenCached = false, ask = false)
                    // load() keeps the saved list on failure; remember the failure so the next start does not try again at once
                    if (refreshed && PlaylistStore.error == null && PlaylistStore.lastLoadFromNetwork) General.markRefreshed(ctx)
                    else withContext(Dispatchers.IO) { General.markRefreshFailed(ctx) }
                }
            }
        }
    }

    // Back in the app after the Home key: to the home screen (a running playback and adding stay as they are)
    LaunchedEffect(AppNav.homeSignal) {
        if (AppNav.homeSignal > 0 && playing == null && !adding) {
            val changed = top != null || browse != null || cats != null || hub != null || tab != 0
            top = null; trail.clear(); browse = null; cats = null; hub = null
            if (changed) AppNav.focusTab = 0
            if (tab != 0) { tab = 0; CatMemory.reset() }
        }
    }

    // Left the add screen without anything loaded (e.g. resuming cancelled): load the saved playlist
    var wasAdding by remember { mutableStateOf(adding) }
    LaunchedEffect(adding) {
        if (wasAdding && !adding && PlaylistStore.channels.isEmpty() && !PlaylistStore.loading) {
            PlaylistStore.savedUrl(ctx)?.let { PlaylistStore.load(ctx, it, false, true) }
        }
        wasAdding = adding
    }

    val all = PlaylistStore.channels
    val liveAll = remember(all) { all.filter { it.kind == Kind.LIVE } }
    // Do not fall into the screensaver while downloading and parsing the playlist
    KeepScreenOn("playlist", PlaylistStore.loading)
    // Genre detection in the background; restarts cleanly with every new list (reload, language filter, parental control)
    LaunchedEffect(all) { kotlinx.coroutines.delay(8_000); Classifier.restart(ctx, all) }   // after the first screen is up, and debounced while the list is still changing

    fun startChecked(item: Item, title: String, url: String, startMs: Long) {
        returningFromPlayer = false
        History.add(ctx, item.id)
        val sm = SE_RE.find(title)
        val season = sm?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val ep = sm?.groupValues?.get(2)?.toIntOrNull() ?: 0
        val tmdb = MetaRepo.cached(item)?.tmdbId?.takeIf { it > 0 } ?: 0
        var playUrl = url
        var alts = emptyList<Variant>()
        var note: String? = null
        if (item.kind == Kind.MOVIE && !item.id.startsWith("rec:")) {
            // Same movie in other qualities (own entries of the provider): choose to suit the device, the rest as fallbacks
            val list = Sources.alternatives(item, all)
            if (list.size > 1) {
                alts = Sources.asVariants(list)
                val chosen = alts.indexOfFirst { it.url == url }.coerceAtLeast(0)
                val cap = PlaybackPrefs.cap(ctx)
                val best = QualityLogic.order(alts.map { it.quality }, cap).first()
                val rc = QualityLogic.rank(alts[chosen].quality)
                // Quality chosen explicitly on the detail page takes precedence over the automatic mode
                val vp = VariantPref.get(ctx, item.id)
                // Explicitly chosen source (detail page, round 14) before explicitly chosen quality before automatic
                val fixedSrc = vp.third?.let { l -> alts.indexOfFirst { it.label == l } }?.takeIf { it >= 0 }
                val fixed = vp.first?.let { q -> alts.indexOfFirst { it.quality == q } }?.takeIf { it >= 0 }
                if (fixedSrc != null && !DeadLinks.isDead(alts[fixedSrc].url)) {
                    playUrl = alts[fixedSrc].url
                } else if (fixed != null) {
                    playUrl = alts[fixed].url
                } else if (PlaybackPrefs.quality == QualityLogic.AUTO && rc > cap && QualityLogic.rank(alts[best].quality) <= cap) {
                    playUrl = alts[best].url
                    note = (alts[chosen].quality ?: "Diese Qualität") + " passt nicht zu diesem Gerät – spiele " + (alts[best].quality ?: "SD")
                } else if (DeadLinks.isDead(url)) {
                    // chosen source is known to be broken: take another one right away
                    alts.indices.firstOrNull { it != chosen && !DeadLinks.isDead(alts[it].url) }?.let { playUrl = alts[it].url; note = "Quelle gestört – spiele eine andere" }
                }
            }
        }
        playing = PlayReq(title, playUrl, item.id, item.kind == Kind.LIVE, startMs, tmdb, season, ep, alts, note)
    }

    // Shared provider login: a new stream only starts while one of its streams is free (see ConnGuard)
    var limitHit by remember { mutableStateOf<Pair<ConnGuard.State, () -> Unit>?>(null) }
    val guardScope = rememberCoroutineScope()
    fun start(item: Item, title: String, url: String, startMs: Long = 0L) {
        if (ConnLogic.acctOf(url) == null) { if (item.kind == Kind.LIVE) StartTrace.allowed(); startChecked(item, title, url, startMs); return }
        guardScope.launch {
            val replacing = playing != null
            val full = ConnGuard.blockedBy(url, replacing = replacing)
            if (full == null) { ConnGuard.changed(replacing); if (item.kind == Kind.LIVE) StartTrace.allowed(); startChecked(item, title, url, startMs) }
            else {
                // In the report's steps: a slow "guard" step is then the time the stream-limit message was open (#142)
                ReportCtx.crumb("stream limit " + full.active + "/" + full.max)
                limitHit = full to { ConnGuard.invalidate(); start(item, title, url, startMs) }
            }
        }
    }
    limitHit?.let { (s, retry) ->
        StreamLimitDialog(s, onRetry = { limitHit = null; retry() }, onClose = { limitHit = null })
    }

    /** EPG (sidebar/tile): start the last watched channel (otherwise the first) and show the TV guide right away. */
    fun openEpg() {
        val ch = History.ids.firstNotNullOfOrNull { id -> liveAll.firstOrNull { it.id == id } } ?: liveAll.firstOrNull() ?: return
        AppNav.focusTab = -1
        ZapContext.list = liveAll; ZapContext.key = "ALL"
        AppNav.openGuide = true
        start(ch, ch.title, ch.url)
    }

    /** Switch area; "EPG" is not a screen of its own but opens the TV guide in the player. */
    // Area switched (tile, "Show all", sidebar): put the focus into the new content.
    // Otherwise it falls back to the first element, which is the sidebar – it expands by itself (round 15).
    var jumpTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(jumpTick) {
        if (jumpTick == 0) return@LaunchedEffect
        val id = tab
        delay(150)
        repeat(20) {
            if (ContentFocus.tab == id && runCatching { ContentFocus.req.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            delay(120)
        }
    }
    fun goTab(id: Int) {
        if (id == MenuLogic.EPG) { openEpg(); return }
        // Live TV opens the channel cards like the Mac app; the TV guide is one entry away ("TV-Guide" in the categories)
        // Selecting another area must reveal it even if the current screen
        // is a detail, Browse overlay, or a failed full-screen Live TV player.
        // A stale overlay used to cover Search and keep playback errors visible
        // after tapping Settings or Sports.
        if (playing != null) {
            playing = null
            AppNav.openGuide = false
        }
        returningFromPlayer = false
        top = null
        trail.clear()
        browse = null
        cats = null
        hub = null
        tab = id; CatMemory.reset()
        jumpTick++
    }

    val openScope = rememberCoroutineScope()
    // All Resume entry points must use the same fresh-episode path. Loading an
    // Xtream/Stalker episode only when the detail page is visited is why
    // Resume could replay an expired URL but manual episode selection worked.
    var pendingResume by remember { mutableStateOf<String?>(null) }
    // The fresh-source lookup of a Resume; Back cancels it, so a late answer never starts playback behind the user
    var resumeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun resumeSaved(e: Entry, i: Item) {
        if (pendingResume != null) return
        LastFocus.pending = i.id
        if (i.id.startsWith("stremio:")) {
            AppNav.autoStream = i.id
            AppNav.autoResume = Triple(e.season, e.ep, e.pos)
            AppNav.autoResumeId = i.id
            pushTop(i)
            return
        }
        pendingResume = i.id
        resumeJob = openScope.launch {
            try {
                val fresh = WatchStore.targetFresh(ctx, i, e)
                kotlinx.coroutines.yield()   // cancelled by Back meanwhile: stop here
                if (fresh.second.isNotBlank()) {
                    if (i.kind != Kind.LIVE) pushTop(i)
                    start(i, fresh.first, fresh.second, e.pos)
                } else {
                    // Same source picker used by tapping the episode row.
                    // Preserve the watched position while obtaining a new URL.
                    AppNav.autoStream = i.id
                    AppNav.autoResume = Triple(e.season, e.ep, e.pos)
                    AppNav.autoResumeId = i.id
                    pushTop(i)
                }
            } finally {
                pendingResume = null; resumeJob = null
            }
        }
    }
    // A title chosen in "Continue watching" on the TV's home screen (HomeRow): resumed like from the app's own row
    LaunchedEffect(AppNav.openResume, all.isNotEmpty()) {
        val id = AppNav.openResume ?: return@LaunchedEffect
        WatchStore.init(ctx)
        val e = WatchStore.entries.firstOrNull { it.itemId == id }
        if (e == null) { AppNav.openResume = null; return@LaunchedEffect }
        val i = all.firstOrNull { it.id == id } ?: CatalogItems.get(id)
            ?: if (id.startsWith("stremio:")) Item(id, if (e.season > 0) Kind.SERIES else Kind.MOVIE, HomeRowLogic.title(e), null, "", null, "Stremio") else null
        // A playlist title: wait until the playlist is loaded
        if (i == null) { if (all.isNotEmpty()) AppNav.openResume = null; return@LaunchedEffect }
        AppNav.openResume = null
        resumeSaved(e, i)
    }
    val openNow: (Item) -> Unit = { i ->
        CatalogItems.put(ctx, i)
        if (i.kind == Kind.SERIES) NewEpisodes.dismiss(ctx, i.id)
        LastFocus.pending = i.id
        if (i.kind == Kind.LIVE) start(i, i.title, i.url) else pushTop(i)
    }
    // Fof TV: movies and series come from the Stremio addons (DragonStreams, Pengu …); the IPTV provider is for Live TV and sports.
    // A catalog title therefore opens as it is – it is not matched to a copy in the provider's playlist.
    val open: (Item) -> Unit = { i -> openNow(i) }

    // Launch test: play a test stream like a live channel
    LaunchedEffect(AppNav.testUrl) {
        val u = AppNav.testUrl ?: return@LaunchedEffect
        AppNav.testUrl = null
        adding = false
        start(Item("fof-test", Kind.LIVE, "Test stream", null, u, null, "Test"), "Test stream", u)
    }
    // Test builds: OK on the first live game of a league, through the same path as the Home live tile (sports fixture)
    LaunchedEffect(AppNav.testSport, liveAll) {
        val league = AppNav.testSport ?: return@LaunchedEffect
        if (liveAll.isEmpty()) return@LaunchedEffect
        AppNav.testSport = null
        // Own scope: clearing the request above restarts this effect, which must not cancel the start
        openScope.launch {
        val l = SportData.league(league) ?: return@launch
        // Today and yesterday: a late game is still "yesterday" in the US while the device clock may already be past midnight
        val g = listOf(0, -1).firstNotNullOfOrNull { d ->
            val ymd = SportData.ymd(d, General.zone())
            val all = runCatching { SportData.fetch(l, ymd, 0) }.onFailure { android.util.Log.i("FofStart", "fixture: fetch failed " + it) }.getOrDefault(emptyList())
            android.util.Log.i("FofStart", "fixture: $ymd ${General.zone().id} games=${all.size} states=" + all.joinToString(",") { it.state.toString() } + " ok=" + SportData.lastOk)
            all.firstOrNull { it.state == 1 }
        }
        if (g == null) { android.util.Log.i("FofStart", "fixture: no live $league game"); return@launch }
        android.util.Log.i("FofStart", "fixture: game " + g.away.name + " at " + g.home.name)
        StartTrace.ok("fixture")
        val chans = SportWatch.startupChannels(ctx.applicationContext, g, liveAll)
        StartTrace.picked(chans.size)
        android.util.Log.i("FofStart", "fixture: candidates " + chans.joinToString(" | ") { it.title })
        if (chans.isEmpty()) return@launch
        SportSession.start(g, chans, liveAll)
        ZapContext.list = SportSession.zapList().ifEmpty { chans }; ZapContext.key = null
        val ch = SportSession.firstChannel() ?: chans.first()
        top = null; trail.clear(); browse = null; cats = null; hub = null; adding = false
        start(ch, ch.title, ch.url)
        }
    }
    LaunchedEffect(AppNav.onNowSignal) { if (AppNav.onNowSignal > 0) goTab(MenuLogic.SPORT) }
    // "More Like This" at the end of a movie: the player closes itself, then the chosen title's page opens
    LaunchedEffect(OpenTitle.req, playing) {
        val it = OpenTitle.req ?: return@LaunchedEffect
        if (playing != null) return@LaunchedEffect
        OpenTitle.req = null
        pushTop(it)
    }
    // Reminder notification tapped: open the channel as soon as the list is loaded
    LaunchedEffect(AppNav.openChannel, liveAll) {
        val id = AppNav.openChannel ?: return@LaunchedEffect
        val ch = liveAll.firstOrNull { it.id == id } ?: return@LaunchedEffect
        AppNav.openChannel = null
        General.startupHandled = true
        top = null; browse = null; cats = null; hub = null; adding = false
        start(ch, ch.title, ch.url)
    }
    // Phone search: title the phone wants to start (movie, episode, channel), as soon as the playlist is loaded
    // Joined a watch party: open the host's title here, from this TV's own sources (the party then keeps it in sync)
    LaunchedEffect(WatchParty.openReq) {
        val p = WatchParty.openReq ?: return@LaunchedEffect
        WatchParty.openReq = null
        val kind = runCatching { Kind.valueOf(p.kind) }.getOrDefault(Kind.MOVIE)
        if (p.itemId.startsWith("stremio:")) {
            val item = CatalogItems.get(p.itemId) ?: Item(p.itemId, kind, p.title.substringBefore(" S").ifBlank { p.title }, null, "", null, "")
            // Joining from another stream must reveal the selected title.
            playing = null
            AppNav.autoStream = p.itemId; AppNav.autoResume = Triple(p.season, p.ep, p.posMs); AppNav.autoResumeId = p.itemId
            pushTop(item)
        } else RemoteHub.playReq = RemoteHub.Play(p.itemId, p.season, p.ep)
    }
    LaunchedEffect(RemoteHub.playReq, all) {
        val r = RemoteHub.playReq ?: return@LaunchedEffect
        val it = all.firstOrNull { x -> x.id == r.id } ?: return@LaunchedEffect
        RemoteHub.playReq = null
        RemoteUi.show = false
        General.startupHandled = true
        top = null; trail.clear(); browse = null; cats = null; hub = null; adding = false
        val partyPos = WatchParty.state?.takeIf { !it.host && WatchParty.owns(r.id, r.season, r.ep) }?.posMs
        when (it.kind) {
            Kind.LIVE -> { ZapContext.list = emptyList(); ZapContext.key = null; start(it, it.title, it.url) }
            Kind.MOVIE -> {
                // Already started? Then continue where you left off (as on the TV)
                val we = WatchStore.entries.firstOrNull { w -> w.itemId == it.id && !w.next }
                start(it, it.title, it.url, WatchPartyLogic.startPosition(partyPos, we?.pos))
            }
            Kind.SERIES -> {
                val ep = LazySeries.full(it).episodes.firstOrNull { e -> e.season == r.season && e.num == r.ep }
                if (ep != null) {
                    // Same episode already started: continue at the remembered position
                    val we = WatchStore.entries.firstOrNull { w -> w.itemId == it.id && !w.next && w.season == ep.season && w.ep == ep.num }
                    start(it, it.title + " S" + ep.season + "E" + ep.num, pickVariant(ep, null, null, null, PlaybackPrefs.cap(ctx)).url, WatchPartyLogic.startPosition(partyPos, we?.pos))
                }
            }
        }
    }
    // "Stop" on the phone: close the player
    // Watch Together invitations reach this TV on every screen (outside the player every 10 s, inside it every 30 s)
    LaunchedEffect(FofAccount.signedInState, playing == null) {
        while (FofAccount.signedInState) {
            if (Presence.foreground && (!Ambient.on || playing != null)) {
                if (playing != null) WatchParty.maintain(ctx)
                if (playing == null) Presence.online(ctx)
                Presence.refresh(ctx)
            }
            kotlinx.coroutines.delay(if (WatchParty.state != null) 4000L else 8000L)
        }
    }
    LaunchedEffect(RemoteHub.closeTick) { if (RemoteHub.closeTick > 0 && playing != null) playing = null }
    // Test builds only (the receiver is registered there): the journey test opens a tab
    LaunchedEffect(AppNav.testTab) {
        val t = AppNav.testTab
        if (t >= 0) {
            AppNav.testTab = -1
            // The performance test can be inside "Show all" / an episode
            // detail. A tab broadcast must test the requested destination,
            // not leave a Browse overlay obscuring Search.
            top = null; trail.clear(); browse = null; cats = null; hub = null; playing = null
            goTab(t)
        }
    }
    // Reminders while the app is open: card with "Switch" (instead of a notification)
    var remindNow by remember { mutableStateOf<Reminder?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            if (remindNow == null) Reminders.pending(System.currentTimeMillis() / 1000).firstOrNull()?.let { r ->
                Reminders.markDone(ctx, r); remindNow = r
            }
            delay(15_000)
        }
    }

    // Settings "Play last channel / last movie or series at start" (once per app start).
    // What counts is what ran last: a channel or a movie / series.
    LaunchedEffect(all.isNotEmpty()) {
        if (all.isNotEmpty() && !General.startupHandled) {
            General.startupHandled = true
            val lastId = History.ids.firstOrNull()
            val last = if (lastId == null || playing != null) null else all.firstOrNull { it.id == lastId }
            if (last != null && last.kind == Kind.LIVE && General.resumeLive) start(last, last.title, last.url)
            else if (last != null && last.kind != Kind.LIVE && General.resumeVod) {
                // only with a remembered position (fully watched movies do not start from the beginning; for series possibly the next episode)
                val e = WatchStore.entries.firstOrNull { it.itemId == last.id }
                if (e != null) {
                    val t = WatchStore.targetFresh(ctx, last, e)
                    if (t.second.isNotBlank()) {
                        pushTop(last)
                        start(last, t.first, t.second, e.pos)
                    } else {
                        AppNav.autoStream = last.id
                        AppNav.autoResume = Triple(e.season, e.ep, e.pos)
                        AppNav.autoResumeId = last.id
                        pushTop(last)
                    }
                }
            }
        }
    }

    // With the glow on, the glow paints the background itself (one full-screen fill less per frame)
    val glow = FofPrefs.cleanLook && playing == null && !LmLook.ON
    BoxWithConstraints(Modifier.fillMaxSize().then(if (glow) Modifier else Modifier.background(Bg)).fitScreenInset(playing == null)) {
        if (glow) AppGlowLayer()
        // Scale of the design from the available width (see Design)
        val dk = maxWidth.value / Design.WIDTH
        SideEffect { if (Design.k != dk) Design.k = dk }
        val p = playing
        val d = detail
        val b = browse
        val c = cats
        when {
            p != null -> {
                val zap = if (p.live || p.archive != null) {
                    val ctxList = ZapContext.list
                    if (ctxList.any { it.id == p.itemId }) ctxList
                    else {
                        val g = liveAll.firstOrNull { it.id == p.itemId }?.group
                        liveAll.filter { it.group == g }
                    }
                } else emptyList()
                val seriesBase = remember(p.itemId, all) {
                    // Playlist series, or an addon series (catalog title): its episodes give next episode and the watched marks
                    if (p.live || p.archive != null) null
                    else (all.firstOrNull { it.id == p.itemId } ?: CatalogItems.get(p.itemId)?.takeIf { it.kind == Kind.SERIES })?.let { LazySeries.full(it) }
                }
                // Series with a placeholder (e.g. Resume from the home screen): fetch episodes in the background, the player uses them right after
                val seriesItem by produceState(seriesBase, seriesBase) {
                    value = seriesBase
                    val b = seriesBase
                    if (b != null && LazySeries.isStub(b)) LazySeries.load(ctx, b)?.let { value = it }
                }
                // New start from outside (e.g. reminder "Switch") during playback: rebuild the player
                key(p) {
                    PlayerScreen(p, zap, liveAll, seriesItem) {
                        // Live: back in Live TV on the last watched channel (also after switching in the player)
                        // Sports game: back on the game tile that started it (not on some channel)
                        val tile = SportSession.returnKey?.takeIf { SportSession.owns(p.itemId) }
                        if (tile != null) LastFocus.pending = tile
                        else if (p.live || p.archive != null) LastFocus.pending = History.ids.firstOrNull { id -> liveAll.any { it.id == id } }
                        returningFromPlayer = true
                        playing = null
                    }
                    // The player opens out of black instead of cutting in (not after the start screen: it continues it)
                    if (!StartCover.owns(p.itemId, "")) BlackFade(220)
                }
            }
            // Round 17: every screen fades in softly (screenEnter); the player deliberately without an effect
            personTop != null -> key(personTop.id) { Box(Modifier.fillMaxSize().screenEnter()) { PersonScreen(personTop, all, onOpen = { pushTop(it) }, onBack = { popTop() }) } }
            d != null -> key(d.id) { Box(Modifier.fillMaxSize().then(if (returningFromPlayer) Modifier else Modifier.screenEnter())) {
                DetailScreen(
                    d, all, onPlay = { url, t, pos -> start(d, t, url, pos) },
                    onPerson = { pushTop(it) }, onOpenItem = { pushTop(it) }, onBack = { popTop() }
                )
            } }
            b != null -> Box(Modifier.fillMaxSize().then(if (returningFromPlayer) Modifier else Modifier.screenEnter())) { BrowseScreen(
                b, gridState, tab, onOpen = open,
                onBack = { browse = null },
                onGoTab = { if (it != MenuLogic.EPG) { browse = null; cats = null; hub = null }; goTab(it) },
                // Started from the cinema view: put the title's detail page underneath so "Back" lands there (not in the cinema view again)
                all = all, onPlay = { i, t, url, pos -> if (i.kind != Kind.LIVE) pushTop(i); start(i, t, url, pos) }, onPerson = { pushTop(it) }
            ) }
            c != null -> Box(Modifier.fillMaxSize().then(if (returningFromPlayer) Modifier else Modifier.screenEnter())) { CategoriesScreen(
                c, tab,
                onPick = { name, list, sort -> browse = BrowseState(BrowseReq(name, list, sort)) },
                onOpen = open,
                onBack = { cats = null },
                onGoTab = { if (it != MenuLogic.EPG) cats = null; goTab(it) }
            ) }
            hub != null -> hub?.let { h -> key(h.id) { Box(Modifier.fillMaxSize().then(if (returningFromPlayer) Modifier else Modifier.screenEnter())) {
                ServiceHubScreen(h, onOpen = open, onBrowse = { browse = BrowseState(it) }, onBack = { hub = null })
            } } }
            adding -> Box(Modifier.fillMaxSize().screenEnter()) { AddPlaylistScreen { adding = false } }
            // Boomer mode: very simple home screen with big channel tiles instead of the normal UI
            Boomer.enabled -> BoomerHome(
                all, PlaylistStore.loading,
                onPlay = { ch, list ->
                    ZapContext.list = list; ZapContext.key = null
                    start(ch, ch.title, ch.url)
                },
                // Movie: starts immediately (Back leads to the detail page underneath); series: episode list
                onVod = { i ->
                    LastFocus.pending = i.id
                    if (i.kind == Kind.SERIES) pushTop(i) else { pushTop(i); start(i, i.title, i.url) }
                },
                onResume = { e, i -> resumeSaved(e, i) }
            )
            tab == 4 -> Box(Modifier.fillMaxSize().then(if (returningFromPlayer) Modifier else Modifier.screenEnter())) { SearchScreen(
                tab = tab, state = states[4],
                onOpen = open,
                onBrowse = { browse = BrowseState(it) },
                onTab = { goTab(it) }
            ) }
            else -> Box(Modifier.fillMaxSize().then(if (returningFromPlayer) Modifier else Modifier.screenEnter(tab))) { HomeScreen(
                tab = tab, onTab = { goTab(it) }, states = states,
                onOpen = open,
                onPlayNow = { i -> openScope.launch {
                    CatalogItems.put(ctx, i)
                    LastFocus.pending = i.id
                    // Catalog title: the title page opens and starts the best addon stream at once (one-click play)
                    if (i.id.startsWith("stremio:")) { AppNav.autoStream = i.id; AppNav.autoResume = null; AppNav.autoResumeId = null }
                    // Not in the playlist: the detail page offers the addon streams
                    if (i.kind == Kind.SERIES || i.url.isBlank()) pushTop(i) else { if (i.kind != Kind.LIVE && !i.id.startsWith("rec:")) pushTop(i); start(i, i.title, i.url) }
                } },
                onResume = { e, i -> resumeSaved(e, i) },
                onBrowse = { browse = BrowseState(it) },
                onCategories = { cats = it },
                onAdd = { adding = true },
                onService = { hub = it }
            ) }
        }
        if (pendingResume != null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            HubLoading("Finding a fresh episode stream…")
            androidx.activity.compose.BackHandler { resumeJob?.cancel(); resumeJob = null; pendingResume = null; LastFocus.pending = null }
        }
        if (RemoteUi.show) RemoteOverlay(Modifier.align(Alignment.Center))
        // Live preview of the View settings: bar at the bottom, the real app stays visible
        if (ViewLive.active) ViewLivePanel(ctx, goTab = { goTab(it) }, closeCats = { cats = null; browse = null }) {
            ViewLive.active = false
            SettingsNav.openPage = 3
            goTab(MenuLogic.SETTINGS)
        }
        // Leaving the player: the screen behind comes up out of black instead of cutting in
        val wasPlaying = remember { booleanArrayOf(false) }
        var closeTick by remember { mutableIntStateOf(0) }
        SideEffect { if (wasPlaying[0] && p == null) closeTick++; wasPlaying[0] = p != null }
        if (closeTick > 0 && p == null) key(closeTick) { BlackFade(260) }
        // Genre detection in the background: unobtrusive at the top right, never in the player
        if (p == null && !adding) {
            MetaBadge(Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 22.dp))
            if (FofAccount.signedInState) PresencePin(Modifier.align(Alignment.TopEnd).padding(top = 58.dp, end = 22.dp))
        }
        // Watch Together: another profile's invitation, with Join, on any screen outside the player
        if (p == null && !adding) WatchPartyInvitePopup()
        remindNow?.let { r ->
            ReminderCard(r, Modifier.align(Alignment.TopCenter).padding(top = 24.dp), onClose = { remindNow = null }) {
                remindNow = null
                val ch = liveAll.firstOrNull { it.id == r.chId }
                if (ch != null) { top = null; browse = null; cats = null; hub = null; start(ch, ch.title, ch.url) }
            }
        }
    }
}


private object IntroState { var shown = false }

/**
 * Cold-start intro (about 1.8 s): the red Fof TV mark grows out of black with a red light behind it, the word mark
 * fades in, then everything fades away. Shown once per app start, never takes focus, skipped with animation "Off".
 */
@Composable
private fun LaunchIntro() {
    var on by remember { mutableStateOf(!IntroState.shown && Look.motion != 0) }
    if (!on) return
    val t = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        IntroState.shown = true
        t.animateTo(1f, androidx.compose.animation.core.tween(1800, easing = androidx.compose.animation.core.LinearEasing))
        on = false
    }
    val v = t.value
    val grow = (v / 0.45f).coerceIn(0f, 1f)
    val ease = 1f - (1f - grow) * (1f - grow) * (1f - grow)
    val fadeOut = ((v - 0.78f) / 0.22f).coerceIn(0f, 1f)
    val word = ((v - 0.3f) / 0.25f).coerceIn(0f, 1f)
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - fadeOut }.background(Color.Black), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = ease * 0.9f; scaleX = 0.6f + ease * 0.6f; scaleY = 0.6f + ease * 0.6f }
            .background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0x66E60023), Color(0x1AE60023), Color.Transparent), radius = 700f)))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BrandMark(Modifier.size(150.dp).graphicsLayer { val k = 0.55f + ease * 0.45f + fadeOut * 0.25f; scaleX = k; scaleY = k; alpha = grow })
            Spacer(Modifier.height(22.dp))
            Text("FOF TV", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black, letterSpacing = 6.sp, raw = true,
                modifier = Modifier.graphicsLayer { alpha = word; translationY = (1f - word) * 18f })
        }
    }
}

/** Black that fades away: softens a hard cut between two screens (one cheap layer, gone after [ms]). */
@Composable
fun BlackFade(ms: Int) {
    val a = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(Unit) { a.animateTo(0f, tween(ms, easing = FastOutSlowInEasing)) }
    if (a.value > 0.01f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = a.value }.background(Color.Black))
}
