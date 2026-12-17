package com.ipvio.stream

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.collectLatest

data class PlayReq(
    val title: String, val url: String, val itemId: String, val live: Boolean, val startMs: Long,
    val tmdbId: Int = 0, val season: Int = 0, val episode: Int = 0,
    /** Further sources of the same movie (other quality) – to fall back on errors/stutter and in the quality menu. */
    val alts: List<Variant> = emptyList(),
    /** Short notice at start (e.g. "4K does not suit this device – playing FHD"). */
    val note: String? = null,
    /** Show from the archive (catchup) of a live channel; [itemId] is then the channel. */
    val archive: ArchiveRef? = null
)

/** Digit of a remote control key (0-9) or -1. */
private fun digitOf(k: Key): Int = when (k) {
    Key.Zero, Key.NumPad0 -> 0; Key.One, Key.NumPad1 -> 1; Key.Two, Key.NumPad2 -> 2
    Key.Three, Key.NumPad3 -> 3; Key.Four, Key.NumPad4 -> 4; Key.Five, Key.NumPad5 -> 5
    Key.Six, Key.NumPad6 -> 6; Key.Seven, Key.NumPad7 -> 7; Key.Eight, Key.NumPad8 -> 8
    Key.Nine, Key.NumPad9 -> 9; else -> -1
}

private val SLEEP_MIN = listOf(0, 15, 30, 45, 60, 90, 120)

private enum class Panel { NONE, TRACKS, SUBSTYLE, ONLINESUBS, SUBSYNC, QUALITY, SPEED, ASPECT, MENU, STEP, EPISODES, SLEEP, ARCHIVE, CLOCK }

private class Flash(val icon: PIcon?, val text: String?)

/** A channel tied to its live game: the game, its streams (sure ones first), the sure ids, and whether the channel shows something else. */
private data class AlignedGame(val game: SportData.Game, val streams: List<Item>, val sure: Set<String>, val contradicted: Boolean)

private class MenuEntry(val id: Int, val label: String, val trailing: String?, val chevron: Boolean)

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
private val ASPECTS get() = General.ASPECT_NAMES
private val STEP_OPTIONS = listOf(5, 10, 15, 30, 60)

private fun applyStyle(v: PlayerView) {
    v.subtitleView?.let { styleSubs(it) }
    (v.findViewWithTag<android.view.View>(SUB_LAYER_TAG) as? SubtitleView)?.let { styleSubs(it) }
}

/** Tag of the app's own subtitle layer inside the player view (online subtitles, see SubOverlayLogic). */
private const val SUB_LAYER_TAG = "fof_sub_layer"

private fun styleSubs(sv: SubtitleView) {
    sv.setApplyEmbeddedStyles(false)
    sv.setApplyEmbeddedFontSizes(false)
    val fg = SubStyle.COLORS[AppSettings.subColor].second.toInt()
    val bg = SubStyle.BGS[AppSettings.subBg].second.toInt()
    val edge = when (AppSettings.subEdge) {
        0 -> CaptionStyleCompat.EDGE_TYPE_NONE
        1 -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
        else -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
    }
    sv.setStyle(CaptionStyleCompat(fg, bg, android.graphics.Color.TRANSPARENT, edge, android.graphics.Color.BLACK, null))
    sv.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * SubStyle.SIZES[AppSettings.subSize].second)
}

private fun findActivity(c: Context): ComponentActivity? =
    generateSequence<Context>(c) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<ComponentActivity>().firstOrNull()

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen(req: PlayReq, zapList: List<Item>, liveAll: List<Item>, seriesItem: Item? = null, onBack: () -> Unit) {
    val ctx = LocalContext.current
    CatFavs.init(ctx)
    // Own HTTP settings: follows redirects even from http to https (many IPTV servers do that)
    // and gives up after 10 s connect time or 15 s read time instead of waiting forever.
    // Buffer rules of this player; the wait after a stall can grow while it plays (see AdaptiveLoadControl)
    val loadCtl = remember { Mem.loadControl(ctx, live = req.live && req.archive == null) }
    // The player's own subtitle view [0] and the app's subtitle layer [1] (set when the player view is built)
    val subViews = remember { arrayOfNulls<SubtitleView>(2) }
    val player = remember {
        val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(Net.player)
        ExoPlayer.Builder(ctx, SoftAudio.factory(ctx))
            .setLoadControl(loadCtl)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // "tap://" = live buffer on the device (rewind, recording), everything else as before
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(ctx)
                    .setDataSourceFactory(TapAwareDataSource.Factory(HostFailover.DataSourceWrapper.Factory(StreamHeaders.wrap(DefaultDataSource.Factory(ctx, http)))))
                    // Short network hiccups are retried inside the player (several times) instead of ending in an error
                    .setLoadErrorHandlingPolicy(IptvLoadErrorPolicy())
            )
            .build()
            .also {
                // Frame rate: only switch if the TV can do it seamlessly (no flashing); can be turned off under Settings > Player
                it.videoChangeFrameRateStrategy = if (AppSettings.autoFps) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            }
    }
    val h = remember { Handler(Looper.getMainLooper()) }
    // State for keeping the screen awake: applies only while really playing or buffering
    // (not when paused, ended, on error or in the background). Otherwise the screensaver starts after about 5 minutes.
    var pWhenReady by remember { mutableStateOf(true) }
    var pState by remember { mutableIntStateOf(Player.STATE_IDLE) }
    var pError by remember { mutableStateOf(false) }
    var foreground by remember { mutableStateOf(true) }
    KeepScreenOn("player", AwakeLogic.playerNeedsScreen(pWhenReady, pState, pError, foreground))
    var cur by remember { mutableStateOf(req) }
    var zapSrc by remember { mutableStateOf(zapList) }
    var msg by remember { mutableStateOf<String?>(null) }
    // Playback could not be restored: the message gets "Retry" and "Change source" buttons (no dead end)
    var failed by remember { mutableStateOf(false) }
    // A live channel the provider does not send: shown like a failure, but not reported (not the app's fault, and a report
    // would hold the early-channel build back)
    var deadLive by remember { mutableStateOf(false) }
    // Automatic problem report: a stream that finally did not play (title and reason only, never the link)
    LaunchedEffect(failed) {
        if (failed && BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "failed stream")
        if (failed && !deadLive) AutoReport.issue(ctx, "stream", (if (cur.live) "live " else "vod ") + "'" + cur.title + "' – " + (msg ?: "no picture"),
            runCatching { ReportLogic.sourceKind(cur.url, cur.live) + " · failovers " + StartTrace.failoverCount() + " · " + ReportCtx.all(ctx) }.getOrDefault(""))
    }
    // Watch Together panel (start / code / reactions / leave)
    var partyPanel by remember { mutableStateOf(false) }
    // Network recovery: tries so far (reset once the picture plays) and when the wait for the internet began
    var netTries by remember { mutableIntStateOf(0) }
    val netWaitStart = remember { longArrayOf(0L) }
    var buffering by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(true) }
    // Live (round 14): open straight with the control bar showing channel and show instead of the short info box
    var controls by remember { mutableStateOf(true) }
    var focusSeek by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf(Panel.NONE) }
    // Technical info and subtitle search (OpenSubtitles)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var techOn by remember { mutableStateOf(false) }
    var panelParent by remember { mutableStateOf(Panel.NONE) }
    var lastPanel by remember { mutableStateOf(Panel.NONE) }
    var menuSel by remember { mutableIntStateOf(0) }
    // Settings shows the few things changed while watching; the rest sits under "More settings"
    var menuMore by remember { mutableStateOf(false) }
    var showChannels by remember { mutableStateOf(false) }
    // Second stream (round 22): live player with a second picture; splitMode 0 = picture-in-picture, 1 = split
    var second by remember { mutableStateOf<Item?>(null) }
    // Multiview straight from the player: the channel on screen becomes tile 1
    var multiStart by remember { mutableStateOf<List<Item>?>(null) }
    // Other streams of the same game (sports): the game and its channels while the picker is open
    var streamPick by remember { mutableStateOf<Pair<String, List<Item>>?>(null) }
    // The full channel search for a game runs after the picker is open (it took minutes on budget boxes)
    var streamLoading by remember { mutableStateOf(false) }
    var pickSecond by remember { mutableStateOf(false) }
    // Quick access to the score overlay (switch off, corner, arrangement) without leaving the stream
    var scoreDlg by remember { mutableStateOf(false) }
    DualPrefs.init(ctx)
    val splitMode = DualPrefs.split
    val audioOnSecond = DualPrefs.audioSecond
    val dualSplit = second != null && splitMode == 1
    LaunchedEffect(second, audioOnSecond) { player.volume = if (second != null && audioOnSecond) 0f else 1f }
    LaunchedEffect(showChannels) { if (!showChannels) pickSecond = false }
    var showCats by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }
    // Started from Live TV via "TV guide": show the guide immediately
    LaunchedEffect(Unit) { if (AppNav.openGuide) { AppNav.openGuide = false; if (req.live) { controls = false; showGuide = true } } }
    var inHeader by remember { mutableStateOf(false) }
    val headerFocus = remember { FocusRequester() }
    var focusedCh by remember { mutableStateOf<Item?>(null) }
    var tracksVer by remember { mutableIntStateOf(0) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var speedIdx by remember { mutableIntStateOf(2) }
    var digitBuf by remember { mutableStateOf("") }
    var lastChId by remember { mutableStateOf<String?>(null) }
    var behindSec by remember { mutableLongStateOf(0L) }
    var sleepIdx by remember { mutableIntStateOf(0) }
    var sleepAt by remember { mutableLongStateOf(0L) }
    var aspect by remember { mutableIntStateOf(General.defaultAspect) }
    var interact by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Netflix: after about 90 minutes of autoplay without a key press, ask before the next episode
    var stillAsk by remember { mutableStateOf<Episode?>(null) }
    // End of a movie / the last episode: "More Like This" over the last frame
    var postPlay by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf<Flash?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var infoFor by remember { mutableStateOf("") }
    var badges by remember { mutableStateOf<List<String>>(emptyList()) }
    var retries by remember { mutableIntStateOf(0) }
    var scrubTarget by remember { mutableLongStateOf(-1L) }
    // Seeking pauses the picture (like Netflix); playback goes on from the new spot when the seek is applied
    var resumeAfterScrub by remember { mutableStateOf(false) }
    var scrubStart by remember { mutableLongStateOf(0L) }
    var scrubStamp by remember { mutableLongStateOf(0L) }
    var lastStepT by remember { mutableLongStateOf(0L) }
    var holdStartT by remember { mutableLongStateOf(0L) }
    var lastRepeatT by remember { mutableLongStateOf(0L) }
    var turbo by remember { mutableIntStateOf(0) }
    var ctrlLabel by remember { mutableStateOf("") }
    var segs by remember(cur.itemId, cur.season, cur.episode, cur.url) { mutableStateOf<List<Seg>>(emptyList()) }
    val initialEpisodeSource = remember(cur.itemId, cur.season, cur.episode) { cur.url }
    val markerItem = remember(cur.itemId, cur.url) { cur.itemId + "|" + AccountCloudLogic.hash(cur.url) }
    var introMarkVersion by remember { mutableIntStateOf(0) }
    val savedIntro = remember(markerItem, cur.season, cur.episode, introMarkVersion, IntroMarks.syncRevision, dur) {
        IntroMarks.load(ctx, markerItem, cur.season, cur.episode, dur)
    }
    val savedRecap = remember(markerItem, cur.season, cur.episode, introMarkVersion, IntroMarks.syncRevision, dur) {
        IntroMarks.load(ctx, markerItem, cur.season, cur.episode, dur, "recap")
    }
    var epg by remember { mutableStateOf<List<EpgEntry>>(emptyList()) }
    var banner by remember { mutableStateOf(false) }
    var bannerTick by remember { mutableIntStateOf(0) }
    // Boomer mode: channel permanently unplayable → big friendly message, then back to the tiles
    var boomerFail by remember { mutableStateOf(false) }
    var miniBar by remember { mutableStateOf(false) }
    var miniTick by remember { mutableIntStateOf(0) }
    var nextDismissed by remember { mutableStateOf(false) }
    // Guard: handle "end" only once per episode (the player's end event and the time trigger must not both fire)
    var endGuard by remember { mutableStateOf("") }
    // Live: how often the server ended the stream (reconnect, but not endlessly in circles)
    val liveRecovery = remember { LiveRecoveryBudget() }
    // Address actually played (generated by the portal for Stalker portals)
    var resolvedUrl by remember { mutableStateOf("") }
    // Audio/subtitles: chosen by hand (then no automatic selection for this title any more)
    var manualTracks by remember { mutableStateOf(false) }
    // Sources that already failed for this title; rebuffering pauses (stutter); last seek
    val triedUrls = remember { HashSet<String>() }
    var stalls by remember { mutableStateOf(emptyList<Long>()) }
    // The longer wait after stalls belongs to this title; the next movie, episode or channel starts with the normal one
    LaunchedEffect(cur.itemId, cur.season, cur.episode, cur.live) { loadCtl.extraRebufferMs = 0 }
    var readyOnce by remember { mutableStateOf(false) }
    var lastSeekT by remember { mutableLongStateOf(0L) }
    // Notice at the top (source switched, device/quality) for a few seconds
    var notice by remember { mutableStateOf(req.note) }
    // Started from an own channel list/favorites: show this selection in channel switching, otherwise the channel's category
    var chanCat by remember {
        mutableStateOf(ZapContext.key?.takeIf { k -> (k == FAV_CAT || ChannelLists.byKey(k) != null) && zapList.any { it.id == req.itemId } }
            ?: liveAll.firstOrNull { it.id == req.itemId }?.group ?: "ALL")
    }
    var playCat by remember { mutableStateOf(chanCat) }
    val rootFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    val subsFocus = remember { FocusRequester() }
    val chanFocus = remember { FocusRequester() }
    val catsFocus = remember { FocusRequester() }
    val guideFocus = remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }
    val liveFirst = remember { FocusRequester() }
    val playBtn = remember { FocusRequester() }
    val btn = remember { Panel.entries.associateWith { FocusRequester() } }

    val curItem = remember(cur.itemId, liveAll, zapSrc) { liveAll.firstOrNull { it.id == cur.itemId } ?: zapSrc.firstOrNull { it.id == cur.itemId } }
    val liveSports = cur.live && cur.archive == null &&
        (SportSession.owns(cur.itemId) || curItem?.let { SportLogic.isSportChannel(it) } == true)
    val showMiniScores = liveSports && !controls && panel == Panel.NONE && !showChannels &&
        !showGuide && second == null && multiStart == null && streamPick == null && !partyPanel && !failed && !SportAlerts.preview
    val curIdx = remember(cur.itemId, zapSrc) { zapSrc.indexOfFirst { it.id == cur.itemId } }
    val step = AppSettings.seekStep * 1000L
    val firstFocus = if (cur.live) liveFirst else playBtn

    // Series: episode list for previous/next episode and the episode menu
    val epList = remember(seriesItem) {
        if (seriesItem != null && seriesItem.kind == Kind.SERIES) seriesItem.episodes.sortedWith(compareBy({ it.season }, { it.num }))
        else emptyList()
    }
    val epIdx = if (cur.live) -1 else epList.indexOfFirst { it.season == cur.season && it.num == cur.episode }
    val hasPrev = epIdx > 0
    val hasNext = epIdx >= 0 && epIdx < epList.lastIndex

    // These values change only rarely although pos ticks every 500 ms – hence "derived":
    // the player is only recomposed when the result really changes.
    val hasDur by remember { derivedStateOf { dur > 0 } }
    val activeSeg by remember(savedIntro, savedRecap) { derivedStateOf {
        val p = pos
        segs.firstOrNull { s ->
            p >= s.start && p < s.end - 1000 && when {
                s.label.startsWith("Intro") -> AppSettings.skipIntro && savedIntro == null
                s.label.startsWith("Recap") || s.label.startsWith("Rückblick") -> AppSettings.skipRecap && savedRecap == null
                else -> true
            }
        }
    } }
    val manualIntroActive by remember(savedIntro) {
        derivedStateOf { AppSettings.skipIntro && savedIntro?.contains(pos) == true && activeSeg == null }
    }
    val manualRecapActive by remember(savedRecap) {
        derivedStateOf { AppSettings.skipRecap && savedRecap?.contains(pos) == true && activeSeg == null && !manualIntroActive }
    }
    val showNextCard by remember(hasNext) {
        derivedStateOf { hasNext && !cur.live && dur > 0 && dur - pos < 30_000 && !nextDismissed }
    }

    // Lambdas for timelines etc.: read only when drawing, not when composing.
    // While seeking the marker glides to each new target instead of jumping; during playback it follows the position directly
    // The glide starts from the playing position. It is not an animate*AsState of pos: that read pos while composing, so
    // every position update (every 2 s with the controls hidden) recomposed the whole player and drew a frame (#50)
    val scrubAnim = remember { androidx.compose.animation.core.Animatable(0f) }
    val glideIdle = remember { booleanArrayOf(true) }
    LaunchedEffect(scrubTarget) {
        val t = scrubTarget
        if (t < 0) { glideIdle[0] = true; return@LaunchedEffect }
        if (glideIdle[0]) { glideIdle[0] = false; scrubAnim.snapTo(pos.toFloat()) }
        scrubAnim.animateTo(t.toFloat(), androidx.compose.animation.core.tween(170, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    val posNow: () -> Long = { if (scrubTarget >= 0) scrubAnim.value.toLong() else pos }
    val durNow: () -> Long = { dur }
    val bufNow: () -> Long = { buffered }
    val segsNow: () -> List<Seg> = { segs }

    fun ping() { miniBar = true; miniTick++ }

    fun openChannels() { focusedCh = curItem; showCats = false; chanCat = playCat; showChannels = true }

    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
        // Test builds: the playback scenario checks that the bar's Play button resumes ("bar" = pressed on the control bar)
        if (BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "toggle " + (if (player.playWhenReady) "play" else "pause") + (if (controls) " bar" else ""))
    }

    // Seeking: single press = configured jump size. Holding speeds up in levels (fast seeking).
    // Several jumps are collected and executed only after a short pause.
    // fromBar = true: control bar disappears immediately, only the seek display and a thin timeline remain.
    fun stepSeek(d: Int, amount: Long = step, fromBar: Boolean = true) {
        val dd = player.duration
        val base = if (scrubTarget >= 0) scrubTarget else player.currentPosition
        if (scrubTarget < 0) {
            scrubStart = base
            resumeAfterScrub = player.isPlaying
            if (player.isPlaying) player.pause()
        }
        var t = (base + d * amount).coerceAtLeast(0L)
        if (dd > 0) t = t.coerceAtMost((dd - 1000).coerceAtLeast(0L))
        scrubTarget = t
        scrubStamp = System.currentTimeMillis()
        lastStepT = scrubStamp
        if (fromBar && controls && panel == Panel.NONE) { controls = false }
        ping()
    }

    fun repeatSeek(d: Int) {
        val now = System.currentTimeMillis()
        if (now - lastRepeatT > 700) { holdStartT = now; turbo = 0 }   // new hold phase
        lastRepeatT = now
        val lvl = turboLevel(now - holdStartT)
        turbo = lvl
        val gap = if (lvl == 0) 300L else 220L
        if (now - lastStepT >= gap) stepSeek(d, turboStepMs(lvl, step, player.duration))
    }

    fun switchTo(it: Item, src: List<Item>) {
        if ((cur.live || cur.archive != null) && cur.itemId != it.id) lastChId = cur.itemId
        History.add(ctx, it.id)
        cur = PlayReq(it.title, it.url, it.id, true, 0L)
        zapSrc = src
        showChannels = false
        showCats = false
        showGuide = false
        controls = false
        bannerTick++
    }

    // Fof TV sports: the stream of a game did not start: try the next channel that carries it
    val sportT = remember { longArrayOf(0L) }
    // When the current stream was asked for (start time of a feed, for FeedScore)
    val feedStartT = remember { longArrayOf(System.currentTimeMillis()) }
    val firstFrameLogged = remember { booleanArrayOf(false) }
    LaunchedEffect(cur.url) {
        feedStartT[0] = System.currentTimeMillis()
        firstFrameLogged[0] = false
    }
    fun sportFailover(midGame: Boolean = false): Boolean {
        if (!SportSession.owns(cur.itemId) || !DeviceCaps.online(ctx)) return false
        if (SportSession.markFailure(cur.itemId)) {
            SportHealth.note(ctx, cur.itemId, -6)
            FeedScore.failed(ctx, cur.itemId)
        }
        val n = SportSession.next(cur.itemId) ?: return false
        sportT[0] = System.currentTimeMillis()
        StartTrace.failover()
        notice = (if (midGame) "Feed froze – switched to " else "Stream didn't start – trying ") + n.title
        switchTo(n, SportSession.zapList())
        return true
    }

    fun zap(d: Int) {
        // Sports game: Up/Down goes through the live games, one channel per game
        if (SportSession.owns(cur.itemId)) {
            val next = SportSession.adjacent(cur.itemId, d) ?: return
            SportSession.switchedAt = System.currentTimeMillis()
            switchTo(next, SportSession.zapList())
            return
        }
        if (zapSrc.size < 2) return
        val i = if (curIdx < 0) 0 else curIdx
        switchTo(zapSrc[(i + d + zapSrc.size) % zapSrc.size], zapSrc)
    }

    fun lastChannel() {
        val it = zapSrc.firstOrNull { c -> c.id == lastChId } ?: return
        switchTo(it, zapSrc)
    }

    fun commitDigits() {
        val n = digitBuf.toIntOrNull() ?: 0
        digitBuf = ""
        if (n in 1..zapSrc.size) switchTo(zapSrc[n - 1], zapSrc)
        else if (n > 0) flash = Flash(null, "No channel with that number")
    }

    // Menus: parent = menu that "Left" returns to (NONE = close completely)
    fun openPanel(p: Panel, parent: Panel = Panel.NONE) {
        if (parent == Panel.NONE) { lastPanel = p; focusSeek = false }
        if (p == Panel.MENU && parent == Panel.NONE && panel != Panel.MENU) { menuMore = false; menuSel = 0 }
        panelParent = parent
        panel = p
    }

    fun closePanel() {
        // Back from "More settings" goes to the short Settings list first
        if (panel == Panel.MENU && menuMore) { menuMore = false; menuSel = 0; return }
        val pp = panelParent
        panelParent = Panel.NONE
        panel = if (pp != Panel.NONE) pp else Panel.NONE
    }

    // Live: the same channel in several qualities (4K / Full HD / HD / SD as separate playlist entries), best first.
    // Computed a moment after zapping so fast channel changes cost nothing.
    val liveAlts by produceState(emptyList<Variant>(), cur.itemId, cur.live, liveAll) {
        value = emptyList()
        if (!cur.live || liveAll.isEmpty()) return@produceState
        kotlinx.coroutines.delay(800)
        val me = liveAll.firstOrNull { it.id == cur.itemId } ?: return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val base = LiveBundleLogic.baseName(me.title)
            if (base.isEmpty()) emptyList()
            else liveAll.filter { it.lang == me.lang && LiveBundleLogic.baseName(it.title) == base }
                .sortedByDescending { LiveBundleLogic.rank(it.title, it.quality) }
                .map { v ->
                    val q = when (LiveBundleLogic.rank(v.title, v.quality)) { 8 -> "8K"; 7 -> "4K"; 5 -> "Full HD"; 4 -> "HD"; 2 -> "SD"; else -> "Standard" }
                    Variant(v.url, q + "  ·  " + v.title, v.quality ?: q, v.lang)
                }
        }
    }

    /** Further sources of the running title: for a movie from the playlist, for series the sources of the episode. */
    fun currentAlts(): List<Variant> = when {
        cur.live -> liveAlts
        cur.alts.isNotEmpty() -> cur.alts
        cur.season > 0 || cur.episode > 0 -> epList.firstOrNull { it.season == cur.season && it.num == cur.episode }?.variants.orEmpty()
        else -> emptyList()
    }

    /** Switch to another (preferably smaller) source – after an error or on stutter. true = switched. */
    fun switchSource(reason: String, sameFirst: Boolean = false): Boolean {
        if (cur.live || !PlaybackPrefs.autoFallback) return false
        val alts = currentAlts()
        if (alts.size < 2) return false
        triedUrls.add(cur.url)
        val curI = alts.indexOfFirst { it.url == cur.url }.coerceAtLeast(0)
        val tried = alts.indices.filter { alts[it].url in triedUrls }.toSet()
        val ni = QualityLogic.fallback(alts.map { it.quality }, curI, tried, sameFirst) ?: return false
        // 4K had to give way because of stutter/decoder: counts for the learned device limit (a dead link does not)
        if (!sameFirst && QualityLogic.rank(alts[curI].quality) >= 4 && QualityLogic.rank(alts[ni].quality) < 4) PlaybackPrefs.note4kTrouble(ctx)
        val at = player.currentPosition.coerceAtLeast(0L)
        val t = alts[ni]
        stalls = emptyList()
        cur = cur.copy(url = t.url, startMs = if (at > 0) at else cur.startMs, note = null)
        notice = reason + " – switching to " + (t.quality ?: "another source")
        return true
    }

    /**
     * Last resort for movies and episodes: when every playlist source failed, ask the Stremio addons for the same title
     * and continue at the same position. Their streams become the new alternatives, so later failures switch among them.
     */
    var stremioTried by remember { mutableStateOf(false) }
    // The addons are being asked again right now (see StartWatchLogic.addonFallback, WAIT)
    var stremioAsking by remember { mutableStateOf(false) }
    // ---------------------------------------------------------------- Addon sources of the exact title/episode playing
    // The source picker hands over the list for this very movie/episode (NowSources); every switch below uses it, so a
    // fallback can never land on another show of the same name.
    var srcPanel by remember { mutableStateOf(false) }
    var srcBusy by remember { mutableStateOf(false) }
    /** Source to go back to when a newly chosen one does not start (url and position). */
    var revertTo by remember { mutableStateOf<Pair<String, Long>?>(null) }
    val addonContent = NowSources.owns(cur.itemId, cur.season, cur.episode)
    // Play can start before every addon has answered (Your IPTV is ready first when DragonStreams is slow), and the list
    // handed over then holds only what had arrived. Opening Sources asks the addons again and adds what they find, so
    // DragonStreams is always in this list when it has the title (Power S3 E4 showed "1 source", Your IPTV, 4 Dec 2026).
    var srcFill by remember { mutableIntStateOf(0) }
    var webChoice by remember(cur.itemId, cur.url) { mutableStateOf<String?>(null) }
    var resumeNative by remember { mutableStateOf(false) }
    fun openAlternative(url: String) {
        resumeNative = player.playWhenReady
        player.pause()
        webChoice = url
    }
    var alternatives by remember { mutableStateOf(emptyMap<String,String>()) }
    LaunchedEffect(srcPanel, cur.itemId, cur.season, cur.episode) {
        alternatives = emptyMap()
        if (!srcPanel) return@LaunchedEffect
        val w = NowSources.want ?: return@LaunchedEffect
        val imdbId = NowSources.imdb
        val owner = NowSources.itemId
        fun merge(found: List<Stremio.Source>) {
            if (NowSources.itemId != owner || NowSources.want != w) return
            val have = NowSources.list
            val add = found.filter { f -> have.none { it.key == f.key } }
            if (add.isNotEmpty()) { NowSources.list = have + add; srcFill++ }
        }
        launch {
            val copy = runCatching { ProviderVod.source(ctx, w.series, w.title, w.year, w.season, w.ep) }.getOrNull()
            if (copy != null && srcPanel && kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == true) merge(listOf(copy))
        }
        val id = imdbId ?: return@LaunchedEffect
        launch {
            val tmdb = runCatching { IntroDb.tmdbForImdb(id, w.series) }.getOrNull() ?: return@launch
            if (srcPanel && NowSources.want == w && NowSources.itemId == owner && kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == true)
                alternatives = WebPlayers.names.mapNotNull { name ->
                    WebPlayers.url(name, tmdb, w.series, w.season, w.ep)?.let { name to it }
                }.toMap()
        }
        val r = runCatching {
            Stremio.lookupStreams(if (w.series) Kind.SERIES else Kind.MOVIE, id, w.season, w.ep, onPart = { merge(it) }, refresh = true)
        }.getOrNull()
        r?.let { merge(it.sources) }
    }

    fun playSource(s: Stremio.Source, why: String, revert: Boolean) {
        val at = player.currentPosition.coerceAtLeast(0L)
        val request = cur
        val prev = request.url
        srcBusy = true
        scope.launch {
            val url = if (s.hash == null) s.url else runCatching { Debrid.resolve(s.hash, s.file) }.getOrNull()
            srcBusy = false
            if (cur != request) return@launch
            if (url.isNullOrBlank()) { notice = "This source could not be opened"; return@launch }
            revertTo = if (revert) prev to at else null
            NowSources.currentKey = s.key
            retries = 0; pError = false; msg = null
            cur = cur.copy(url = url, startMs = if (at > 0) at else cur.startMs, note = null)
            notice = why
        }
    }

    /** Next source for the playing title: right content only (no mismatch, nothing reported wrong, nothing tried). */
    fun nextAddonSource(): Stremio.Source? {
        val w = NowSources.want ?: return null
        val cid = NowSources.contentId
        return Stremio.rank(NowSources.list, w, cid).firstOrNull {
            it.key != NowSources.currentKey && (it.url.isEmpty() || it.url !in triedUrls) && it.url != cur.url &&
                !SourceMemory.isWrong(cid, it.key) && StremioLogic.safeForAutomaticPlay(Stremio.match(it, w), it.label)
        }
    }

    // Frozen picture: an addon copy whose sound and clock run on while no new picture has been shown for 10 s (a broken
    // or placeholder video) is left for the next fitting copy, like a copy that never starts. Live TV is not checked.
    LaunchedEffect(cur.url) {
        if (cur.live || !NowSources.owns(cur.itemId, cur.season, cur.episode)) return@LaunchedEffect
        val forUrl = cur.url
        var frames = -1; var pos = -1L; var stuckMs = 0L
        while (cur.url == forUrl) {
            delay(2_000)
            val c = player.videoDecoderCounters
            if (c == null || !player.isPlaying || player.videoFormat == null || panel != Panel.NONE) { frames = -1; stuckMs = 0; continue }
            c.ensureUpdated()
            val f = c.renderedOutputBufferCount
            val p = player.currentPosition
            stuckMs = if (frames >= 0 && f == frames && p - pos >= 1_500) stuckMs + 2_000 else 0
            frames = f; pos = p
            if (stuckMs >= 10_000) {
                val next = nextAddonSource() ?: return@LaunchedEffect
                NowSources.currentKey?.let { SourceHealth.failed(ctx, NowSources.contentId, it) }
                triedUrls.add(cur.url)
                ReportCtx.crumb("frozen picture, next source")
                playSource(next, "The picture froze – trying another copy", revert = false)
                return@LaunchedEffect
            }
        }
    }

    /** "Wrong content": remember this source as wrong for this title/episode and play the next fitting one. */
    fun wrongContent() {
        val key = NowSources.currentKey
        if (key != null) SourceMemory.reportWrong(ctx, NowSources.contentId, key)
        triedUrls.add(cur.url)
        val next = nextAddonSource()
        if (next != null) playSource(next, "Reported – trying another copy", revert = false)
        else { notice = "Reported. No other fitting source – choose one or press Back"; srcPanel = true }
    }

    fun stremioFallback(): Boolean {
        // Addon title: the next source from its own list (same identity), as often as there are fitting sources
        if (NowSources.owns(cur.itemId, cur.season, cur.episode)) {
            triedUrls.add(cur.url)
            // Never started: tried after the others for a while (one-click no longer picks it first because it played before)
            if (!readyOnce) NowSources.currentKey?.let { SourceHealth.failed(ctx, NowSources.contentId, it) }
            val next = nextAddonSource()
            // The list was taken when the source was picked, often before the addons answered (one-click starts a source
            // that played before at once, e.g. the provider's copy). When that one does not start, the list held nothing
            // else and playback gave up ("This stream does not start", Inside Man on Resume): ask the addons now, once.
            val w = NowSources.want
            val imdb = NowSources.imdb
            val step = StartWatchLogic.addonFallback(next != null, stremioTried, Stremio.addons.any { it.streams }, w != null && imdb != null, stremioAsking)
            if (BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "fallback " + step + " candidates=" + NowSources.list.size)
            when (step) {
                StartWatchLogic.Step.PLAY_NEXT -> { playSource(next!!, "Trying another copy", revert = false); return true }
                StartWatchLogic.Step.WAIT -> return true
                StartWatchLogic.Step.GIVE_UP -> return false
                StartWatchLogic.Step.ASK_ADDONS -> {}
            }
            if (w == null || imdb == null) return false
            stremioTried = true
            stremioAsking = true
            val request = cur
            scope.launch {
                val fresh = try {
                    runCatching {
                        // Fresh answers (new links), not the 10-minute cache that may hold the same expired ones
                        Stremio.lookupStreams(if (w.series) Kind.SERIES else Kind.MOVIE, imdb, w.season.coerceAtLeast(1), w.ep.coerceAtLeast(1), refresh = true).sources
                    }.getOrDefault(emptyList()).filter { it.url.isNotBlank() || it.hash != null }
                } finally { stremioAsking = false }
                if (cur != request || NowSources.want != w) return@launch
                NowSources.list = Stremio.rank((NowSources.list + fresh).distinctBy { it.key }, w, NowSources.contentId)
                val n = nextAddonSource()
                if (BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "fallback asked: " + fresh.size + " results")
                if (n != null) playSource(n, "Trying another copy", revert = false)
                else { msg = "No working source in your playlist or your Stremio addons.  " + Lang.tr("Press Back to return."); failed = true }
            }
            return true
        }
        if (stremioTried || cur.live || cur.archive != null || Stremio.addons.none { it.streams }) return false
        stremioTried = true
        val at = player.currentPosition.coerceAtLeast(0L)
        val series = cur.season > 0 || cur.episode > 0
        val base = cur.title.replace(Regex("\\s+S\\d+\\s*E\\d+\\s*$"), "")
        val request = cur
        scope.launch {
            val probe = Item("probe", if (series) Kind.SERIES else Kind.MOVIE, base, null, "", null, "")
            val id = Stremio.imdbFor(probe, null)
            // Playlist title without an IMDb id: found by name, so only streams whose file names confirm the title/episode
            val want = Stremio.Want(series, base, null, request.season.coerceAtLeast(1), request.episode.coerceAtLeast(1))
            val matches = if (id == null) emptyList() else Stremio.streams(probe.kind, id, want.season, want.ep)
                .filter { it.url.isNotBlank() && Stremio.match(it, want) == StremioLogic.VERIFIED }
            if (cur != request) return@launch
            val list = if (id == null) matches else Stremio.rank(matches, want, SourceMemory.contentId(id, series, want.season, want.ep))
                .filterNot { SourceMemory.isWrong(SourceMemory.contentId(id, series, want.season, want.ep), it.key) }
            val s = list.firstOrNull { it.url !in triedUrls && it.url != request.url }
            if (s == null) { msg = "No working source in your playlist or your Stremio addons.  " + Lang.tr("Press Back to return."); return@launch }
            triedUrls.add(request.url)
            retries = 0; pError = false; msg = null
            val q = { n: Int -> when (n) { 3 -> "4K"; 2 -> "FHD"; 1 -> "HD"; else -> null } }
            cur = cur.copy(url = s.url, startMs = if (at > 0) at else cur.startMs, note = null,
                alts = list.map { Variant(it.url, it.label, q(it.q), null) })
            notice = "Playlist source failed – playing from " + s.addon
        }
        return true
    }

    /** Audio and subtitles according to settings and the remembered choice for this title. */
    fun applyTrackPrefs() {
        val mem = TrackMemory.get(ctx, cur.itemId)
        // Important: with headphones (stereo output only) the player used to exclude a 5.1 audio track (often the German one)
        // automatically and took a stereo track in another language. The language counts, the decoder downmixes.
        // The option exists only on DefaultTrackSelector (ExoPlayer's default), not on the generic parameters builder.
        (player.trackSelectionParameters as? androidx.media3.exoplayer.trackselection.DefaultTrackSelector.Parameters)?.let {
            player.trackSelectionParameters = it.buildUpon().setConstrainAudioChannelCountToDeviceCapabilities(false).build()
        }
        var p = player.trackSelectionParameters.buildUpon()
        val audios = TrackLogic.audioPrefs(AppSettings.audioLang, AppSettings.audioLang2, mem?.first)
        p = p.setPreferredAudioLanguages(*audios.toTypedArray())
        val subOn = if (mem != null) mem.second != null else AppSettings.subtitleMode(cur.live) == TrackLogic.SUB_ALWAYS
        val subLang = mem?.second ?: AppSettings.subLangEffective()
        p = p.setPreferredTextLanguages(subLang)
            .setPreferredTextRoleFlags(if (AppSettings.ccPref) C.ROLE_FLAG_CAPTION or C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND else 0)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subOn)
        player.trackSelectionParameters = p.build()
        manualTracks = mem != null
    }

    /**
     * Safety net for the audio language: if the selection changes on its own (headphones on/off, output device changed),
     * the preferred language is chosen again if the player can play it. Not while the audio menu is open.
     */
    var audioFixTries by remember { mutableIntStateOf(0) }
    fun ensureAudio() {
        if (cur.live || panel != Panel.NONE) return
        val prefs = TrackLogic.audioPrefs(AppSettings.audioLang, AppSettings.audioLang2, TrackMemory.get(ctx, cur.itemId)?.first)
        if (prefs.isEmpty()) return
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (groups.size < 2) return
        for (lang in prefs) {
            val g = groups.firstOrNull { gr -> (0 until gr.length).any { TrackLogic.guess(gr.getTrackFormat(it).language, gr.getTrackFormat(it).label) == lang } } ?: continue
            val idx = (0 until g.length).first { TrackLogic.guess(g.getTrackFormat(it).language, g.getTrackFormat(it).label) == lang }
            if (g.isSelected && g.isTrackSelected(idx)) return
            if (g.isTrackSupported(idx)) {
                if (audioFixTries >= 3) return
                audioFixTries++
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, idx)).build()
                return
            }
            // Wanted language exists, but cannot be played by the device with this output
            if (audioFixTries < 3) { audioFixTries++; notice = "Tonspur „" + lang.uppercase() + "” cannot play through this output. Select another audio track." }
            return
        }
    }

    /**
     * Error comes from the audio decoder: choose another playable audio track (preferably the second language, otherwise any) and
     * restart. Returns true if playback continues this way.
     */
    var audioFallbacks by remember { mutableIntStateOf(0) }
    fun audioFallback(): Boolean {
        val e0 = player.playerError as? androidx.media3.exoplayer.ExoPlaybackException ?: return false
        val rf = e0.rendererFormat
        if (rf?.sampleMimeType?.startsWith("audio/") != true) return false
        if (audioFallbacks >= 3) return false
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val prefs = TrackLogic.audioPrefs(AppSettings.audioLang, AppSettings.audioLang2, TrackMemory.get(ctx, cur.itemId)?.first)
        var pick: Pair<androidx.media3.common.Tracks.Group, Int>? = null
        for (lang in prefs.drop(1) + listOf("")) {
            for (g in groups) for (i in 0 until g.length) {
                if (!g.isTrackSupported(i) || g.getTrackFormat(i).id == rf.id) continue
                if (lang.isEmpty() || TrackLogic.guess(g.getTrackFormat(i).language, g.getTrackFormat(i).label) == lang) { pick = g to i; break }
            }
            if (pick != null) break
        }
        val p = pick ?: return false
        audioFallbacks++
        val at = player.currentPosition
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(p.first.mediaTrackGroup, p.second)).build()
        player.prepare()
        player.seekTo(at)
        player.playWhenReady = true
        pError = false
        notice = "This audio track cannot play here; another track was selected."
        return true
    }

    /** "Only for a foreign audio track": subtitles on when the audio is in a language that is not set. */
    fun autoSubs() {
        if (manualTracks || cur.live || AppSettings.subMode != TrackLogic.SUB_FOREIGN) return
        val audio = player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
            ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { TrackLogic.guess(g.getTrackFormat(it).language, g.getTrackFormat(it).label) } }
        val want = TrackLogic.subsWanted(AppSettings.subMode, audio, AppSettings.subLangEffective(), AppSettings.audioLang)
        val off = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        if (want == off) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !want).build()
    }

    /** Chosen by hand in the menu: remember for this title and set as default for the next episode. */
    fun rememberTracks() {
        manualTracks = true
        fun langOf(type: Int): String? = player.currentTracks.groups.firstOrNull { it.type == type && it.isSelected }
            ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { TrackLogic.guess(g.getTrackFormat(it).language, g.getTrackFormat(it).label) } }
        val a = langOf(C.TRACK_TYPE_AUDIO)
        val off = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        val t = if (off) null else langOf(C.TRACK_TYPE_TEXT)
        if (a == null && t == null && !off) return
        TrackMemory.set(ctx, cur.itemId, a, t)
        var p = player.trackSelectionParameters.buildUpon()
        if (a != null) p = p.setPreferredAudioLanguages(*TrackLogic.audioPrefs(AppSettings.audioLang, AppSettings.audioLang2, a).toTypedArray())
        if (t != null) p = p.setPreferredTextLanguages(t)
        player.trackSelectionParameters = p.build()
    }

    /** [push]: send to the account right away (pause, leave, episode or source change); the 5 s tick only saves locally and the sync follows within ~10 s. */
    fun saveProgress(push: Boolean = true) {
        if (cur.live || cur.archive != null) return
        // Duration unknown (some provider streams report none): remember the position anyway, otherwise "Continue watching" would stay on the old episode
        val d = player.duration.coerceAtLeast(0L)
        val p = player.currentPosition
        if (p <= 0) return
        val now = System.currentTimeMillis()
        val si = seriesItem
        var next: Entry? = null
        if (si != null && (cur.season > 0 || cur.episode > 0)) {
            // Progress of this episode (bar/check mark in the episode list)
            EpProgress.put(ctx, cur.itemId, cur.season, cur.episode, p, d)
            // Compute freshly here: this function also runs on the 5-second tick with the state from player start
            val i = epList.indexOfFirst { it.season == cur.season && it.num == cur.episode }
            if (i >= 0 && i < epList.lastIndex) {
                val nx = epList[i + 1]
                val pref = VariantPref.get(ctx, si.id)
                next = Entry(cur.itemId, si.title + " S" + nx.season + "E" + nx.num, pickVariant(nx, pref.first, pref.second, pref.third, PlaybackPrefs.cap(ctx)).url,
                    0L, 0L, now, nx.season, nx.num, true)
            }
        }
        // Movie: remember progress so the detail page shows "Play again" after watching
        if (si == null && cur.season == 0 && cur.episode == 0) EpProgress.put(ctx, cur.itemId, 0, 0, p, d)
        WatchStore.save(ctx, Entry(cur.itemId, cur.title, cur.url, p, d, now, cur.season, cur.episode), next)
        if (push) CloudSync.now(ctx)
    }

    // Addon series (catalog title): the next episode comes from the addons, prepared while this one ends
    val addonSeries = seriesItem?.id?.startsWith("stremio:") == true
    var prepared by remember { mutableStateOf<Pair<Episode, Stremio.Source>?>(null) }
    var preparedList by remember { mutableStateOf<List<Stremio.Source>>(emptyList()) }
    suspend fun addonSourceFor(ep: Episode): Pair<Stremio.Source, List<Stremio.Source>>? {
        val si = seriesItem ?: return null
        val imdb = si.id.removePrefix("stremio:")
        val list = runCatching { Stremio.streams(Kind.SERIES, imdb, ep.season, ep.num) }.getOrDefault(emptyList())
        val w = Stremio.Want(true, si.title, si.year, ep.season, ep.num)
        val now = NowSources.list.firstOrNull { it.key == NowSources.currentKey }
        val s = Stremio.pickLike(list, w, SourceMemory.contentId(imdb, true, ep.season, ep.num), now?.addon, now?.q) ?: return null
        return s to list
    }

    fun playEpisode(ep: Episode) {
        val si = seriesItem ?: return
        fun resetEpisodeSubtitles() {
            readyOnce = false
            SpeechTap.stop()
            SyncAudio.wanted = false
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT).build()
        }
        if (addonSeries) {
            saveProgress()
            scope.launch {
                val ready = prepared?.takeIf { it.first.season == ep.season && it.first.num == ep.num }
                val pick = ready?.let { it.second to preparedList } ?: addonSourceFor(ep)
                if (pick == null) { notice = "No confirmed stream for S" + ep.season + " E" + ep.num + " – open the show to pick one"; return@launch }
                val (src, list) = pick
                val url = if (src.hash == null) src.url else runCatching { Debrid.resolve(src.hash, src.file) }.getOrNull()
                if (url.isNullOrBlank()) { notice = "The next episode could not be opened"; return@launch }
                val imdb = si.id.removePrefix("stremio:")
                NowSources.set(si.id, imdb, Stremio.Want(true, si.title, si.year, ep.season, ep.num), list, src)
                History.add(ctx, si.id)
                scrubTarget = -1L
                prepared = null
                resetEpisodeSubtitles()
                cur = PlayReq(si.title + " S" + ep.season + "E" + ep.num, url, si.id, false, 0L, cur.tmdbId, ep.season, ep.num)
                if (!openStream(player, url, 0L)) { msg = PlayerLogic.MSG_FORMAT; buffering = false; return@launch }
                ping()
            }
            return
        }
        saveProgress()
        val saved = VariantPref.get(ctx, si.id)
        val v = pickVariant(ep, saved.first, saved.second, saved.third, PlaybackPrefs.cap(ctx))
        History.add(ctx, si.id)
        scrubTarget = -1L
        resetEpisodeSubtitles()
        cur = PlayReq(si.title + " S" + ep.season + "E" + ep.num, v.url, si.id, false, 0L, cur.tmdbId, ep.season, ep.num)
        if (!openStream(player, v.url, 0L)) { msg = PlayerLogic.MSG_FORMAT; buffering = false; return }
        ping()
    }

    // The last 3 minutes of an addon episode: the next episode's stream is looked up and chosen now, so it starts at once
    // Derived: reading pos here directly recomposed the whole player on every position update (#50)
    val nearEnd by remember(addonSeries, hasNext) { derivedStateOf { addonSeries && hasNext && dur > 0 && dur - pos in 0..180_000L } }
    LaunchedEffect(nearEnd, epIdx) {
        if (!nearEnd || epIdx < 0) return@LaunchedEffect
        val ep = epList.getOrNull(epIdx + 1) ?: return@LaunchedEffect
        if (prepared?.first?.let { it.season == ep.season && it.num == ep.num } == true) return@LaunchedEffect
        addonSourceFor(ep)?.let { (s, l) -> prepared = ep to s; preparedList = l }
    }

    /** 24/7 show channel: the next episode (in order or shuffled) with a fresh addon link. */
    var marathonAdvancing by remember { mutableStateOf(false) }
    fun marathonNext() {
        if (marathonAdvancing) return
        marathonAdvancing = true
        saveProgress()
        val id = cur.itemId
        scope.launch {
            val p = try { Marathon.next() } finally { marathonAdvancing = false }
            if (!Marathon.owns(id)) return@launch
            if (p == null) { msg = "No more episodes would play.  " + Lang.tr("Press Back to return."); buffering = false; return@launch }
            stremioTried = false; triedUrls.clear()
            val q = { n: Int -> when (n) { 3 -> "4K"; 2 -> "FHD"; 1 -> "HD"; else -> null } }
            cur = PlayReq(p.title, p.url, id, false, 0L, cur.tmdbId, p.season, p.ep,
                alts = p.alts.map { Variant(it.url, it.label, q(it.q), null) })
            flash = Flash(null, (if (Marathon.shuffle) "24/7 shuffle · " else "24/7 · ") + "S" + p.season + "E" + p.ep + (Marathon.upcoming()?.let { " · Up next $it" } ?: ""))
        }
    }

    // ---------------------------------------------------------------- Archive (catchup)
    // Schedule of the channel whose archive show is currently playing (for "Previous/Next show" and continued playback)
    var archProg by remember { mutableStateOf<List<EpgEntry>>(emptyList()) }
    LaunchedEffect(cur.archive?.chId) {
        archProg = emptyList()
        val ch = curItem
        if (cur.archive != null && ch != null) archProg = EpgFull.get(ch)
    }
    val archNow = System.currentTimeMillis() / 1000
    val archPrev = cur.archive?.let { a -> CatchupLogic.neighbour(archProg, a.prog.start, -1)?.takeIf { Catchup.canPlay(curItem, it, archNow) } }
    val archNext = cur.archive?.let { a -> CatchupLogic.neighbour(archProg, a.prog.start, 1)?.takeIf { Catchup.canPlay(curItem, it, archNow) } }

    /** Play a show from the channel's archive [ch] (including the running one from the beginning). */
    fun playArchive(ch: Item, e: EpgEntry) {
        val url = Catchup.urlFor(ch, e)
        if (url == null) { flash = Flash(null, "Unavailable in catch-up TV"); return }
        if (cur.live && cur.itemId != ch.id) lastChId = cur.itemId
        scrubTarget = -1L
        cur = PlayReq(e.title, url, ch.id, false, 0L, archive = ArchiveRef(ch.id, ch.title, e))
        showGuide = false
        showChannels = false
        showCats = false
        panel = Panel.NONE; panelParent = Panel.NONE
        controls = false
        flash = Flash(null, dayLabel(e.start) + "  " + hhmm(e.start))
    }

    /** From the archive back to the live picture of the same channel. */
    fun backToLive() {
        val ch = curItem ?: return
        switchTo(ch, zapSrc)
        flash = Flash(PIcon.Play, "LIVE")
    }

    // Called by the player when a movie/episode has ended (always with the latest state)
    val onEnded by rememberUpdatedState({
        val ch = curItem
        if (endGuard != cur.url) {
            endGuard = cur.url
            if (cur.archive != null && ch != null) {
                // Archive: continue seamlessly with the next show, otherwise back to the live picture
                val nx = archNext
                if (nx != null) playArchive(ch, nx) else backToLive()
            } else if (Marathon.owns(cur.itemId)) marathonNext()
            else if (!cur.live && hasNext && AppSettings.autoNext && !nextDismissed) {
                val nx = epList[epIdx + 1]
                if (System.currentTimeMillis() - interact > 90 * 60_000L) { player.pause(); stillAsk = nx } else playEpisode(nx)
            }
            else if (!cur.live && !hasNext && (WatchParty.state == null || Presence.autoParty && WatchParty.members.isEmpty()) && cur.archive == null) postPlay = true
        }
    })

    var lastBackAt by remember { mutableLongStateOf(0L) }
    fun handleBack() {
        // Duplicate back events (key + system) must not first close the menu and right after that the stream
        val now = System.currentTimeMillis()
        if (now - lastBackAt < 350) return
        lastBackAt = now
        when {
            postPlay -> onBack()
            partyPanel -> partyPanel = false
            scrubTarget >= 0 -> { scrubTarget = -1L; if (resumeAfterScrub) { resumeAfterScrub = false; player.play() } }
            panel != Panel.NONE -> closePanel()
            // Guide: own back step (show → channel → category → close)
            showGuide -> GuideBack.handler?.invoke() ?: run { showGuide = false }
            showCats -> showCats = false
            showChannels -> showChannels = false
            controls -> controls = false
            showNextCard -> nextDismissed = true
            cur.archive != null && curItem != null -> backToLive()
            else -> onBack()
        }
    }

    BackHandler { handleBack() }

    // Phone search shows what is playing now (also after switching / next episode)
    LaunchedEffect(cur) { RemoteHub.nowTitle = cur.title; RemoteHub.nowLive = cur.live }
    // Watch Together: the host's player sends its state, a guest's player follows the host (same title only)
    DisposableEffect(player, cur.itemId, cur.season, cur.episode) {
        val detach = WatchParty.attach(ctx, player, cur.itemId, cur.season, cur.episode)
        onDispose { detach() }
    }
    // "Continue with Naya": the party opens (and invites) as soon as this title plays
    LaunchedEffect(cur.itemId, readyOnce) {
        if (readyOnce && WatchParty.startOnOpen == cur.itemId && WatchParty.state == null) {
            WatchParty.startOnOpen = null
            if (WatchParty.start(ctx, cur.itemId, cur.title, if (cur.season > 0 || cur.episode > 0) Kind.SERIES else Kind.MOVIE,
                cur.season, cur.episode, false, player.currentPosition, player.isPlaying) != null) WatchParty.sendInvite()
        }
    }
    // Watch Together guest: the host moved to another episode of this show – this TV moves with it
    LaunchedEffect(WatchParty.epReq) {
        val r = WatchParty.epReq ?: return@LaunchedEffect
        WatchParty.epReq = null
        if (WatchParty.state?.itemId != cur.itemId || (cur.season == r.first && cur.episode == r.second)) return@LaunchedEffect
        epList.firstOrNull { it.season == r.first && it.num == r.second }?.let { playEpisode(it) }
    }
    fun recoverLive(isStillInterrupted: () -> Boolean) {
        val delayMs = liveRecovery.nextDelay()
        if (delayMs == null) {
            val sports = SportSession.owns(cur.itemId)
            if (sports && sportFailover(midGame = readyOnce)) return
            triedUrls.add(cur.url)
            val alternate = if (sports) null else currentAlts().firstOrNull { it.url !in triedUrls }
            if (alternate != null) {
                StartTrace.failover()
                cur = cur.copy(url = alternate.url, startMs = 0L, note = null)
                notice = "Trying another feed for this channel"
                return
            }
            msg = if (sports) "Could not reconnect to this game. Retry or choose another feed." else "This live feed could not reconnect."
            failed = true
            player.stop()
            return
        }
        val url = cur.url
        val item = player.currentMediaItem
        msg = "Reconnecting live feed…"
        h.postDelayed({
            if (cur.url == url && player.currentMediaItem === item && player.playWhenReady && isStillInterrupted()) {
                player.stop()
                LiveTimeshift.reconnect(player)
            }
        }, delayMs)
    }

    DisposableEffect(Unit) {
        // If the player hangs in buffering for a long time (dead connection without an error): reconnect up to twice
        var bufSince = 0L
        var wdTries = 0
        var watchedUrl: String? = null
        // Bytes received when the wait began: a source that is downloading (e.g. a resume far into a file from a server
        // without range requests, which must read up to the spot) is not dropped after 6 s like one that sends nothing
        var bufBytes = 0L
        val tick = object : Runnable {
            override fun run() {
                // Test builds: playback state and position for emulator checks.
                if (BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "tick stream state=" + player.playbackState + " pos=" + player.currentPosition / 1000)
                saveProgress(push = false)
                WatchParty.tick(ctx, player, cur.itemId, cur.season, cur.episode)
                val nowT = android.os.SystemClock.elapsedRealtime()
                if (watchedUrl != cur.url) {
                    watchedUrl = cur.url
                    bufSince = 0L
                    wdTries = 0
                }
                liveRecovery.observe(nowT, player.isPlaying)
                if (cur.live && cur.archive == null && !readyOnce && SportSession.owns(cur.itemId) && sportT[0] > 0 && System.currentTimeMillis() - sportT[0] > 6_000L && DeviceCaps.online(ctx)) sportFailover()
                if (player.playbackState == Player.STATE_BUFFERING && player.playWhenReady && !pError && !failed && DeviceCaps.online(ctx)) {
                    val receiving = bufSince > 0L && StreamBytes.total.get() - bufBytes > 256 * 1024
                    if (bufSince == 0L) { bufSince = nowT; bufBytes = StreamBytes.total.get() }
                    // Movie/episode that never showed a picture, or still hanging after two reconnects: reloading the same
                    // link rarely helps, so the next source is tried (other quality, next addon stream, next 24/7 episode).
                    // Before this the spinner could stay forever.
                    // Addon movies/episodes have many sources: a source that shows nothing for 12 s is replaced sooner
                    else if ((!cur.live || cur.archive != null) && ((!readyOnce && nowT - bufSince > StartWatchLogic.giveUpMs(NowSources.owns(cur.itemId, cur.season, cur.episode), receiving)) || (wdTries >= 2 && nowT - bufSince > 30_000L))) {
                        bufSince = nowT; bufBytes = StreamBytes.total.get(); wdTries = 0
                        val rv = revertTo
                        if (rv != null && rv.first != cur.url) { revertTo = null; cur = cur.copy(url = rv.first, startMs = rv.second, note = null); notice = "That source did not start – back to the previous one" }
                        else if (switchSource("Source did not start", sameFirst = false)) msg = null
                        else if (Marathon.owns(cur.itemId)) { msg = "This episode will not start – next episode …"; marathonNext() }
                        else if (stremioFallback()) msg = "Looking for another source in your Stremio addons …"
                        else { msg = "This stream does not start."; failed = true; player.stop() }
                    }
                    else if (cur.live && cur.archive == null && readyOnce && SportSession.owns(cur.itemId) && nowT - bufSince > 8_000L &&
                        SportSession.streams(cur.itemId).size > 1 && sportFailover(midGame = true)) {
                        bufSince = 0L; wdTries = 0
                    }
                    else if (nowT - bufSince > (if (cur.live) 15_000L else 30_000L) && (cur.live && cur.archive == null || wdTries < 2)) {
                        wdTries++; bufSince = nowT; bufBytes = StreamBytes.total.get()
                        if (cur.live && cur.archive == null) {
                            recoverLive { player.playbackState == Player.STATE_BUFFERING }
                        } else {
                            msg = "Connection stalled — reconnecting ($wdTries/2)"
                            val at = player.currentPosition
                            player.stop()
                            player.seekTo(at)
                            player.prepare()
                        }
                    }
                } else {
                    bufSince = 0L
                    if (player.playbackState == Player.STATE_READY) wdTries = 0
                }
                h.postDelayed(this, if (readyOnce && !(cur.live && SportSession.owns(cur.itemId))) 5000 else 2000)
            }
        }
        fun showInfo(w: Int, hh: Int) {
            if (w <= 0 || hh <= 0) return
            if (cur.live) {
                // Live: remember picture size and frame rate per channel (shown in the channel list)
                val lf = player.videoFormat
                LiveQuality.put(ctx, cur.itemId, qualityName(maxOf(hh, w * 9 / 16)), if (lf != null && lf.frameRate > 0) Math.round(lf.frameRate) else 0)
                return
            }
            val q = qualityName(maxOf(hh, w * 9 / 16))
            val prev = QualityStore.get(cur.itemId)
            if (prev == null || rankQ(q) > rankQ(prev)) QualityStore.put(ctx, cur.itemId, q)
            val key = cur.url + "|" + q
            if (infoFor == key) return
            infoFor = key
            val vf = player.videoFormat
            val fps = if (vf != null && vf.frameRate > 0) " · ${Math.round(vf.frameRate)} fps" else ""
            val vc = codecName(vf?.sampleMimeType)
            val codec = if (vc.isBlank()) "" else " · $vc"
            val af = player.audioFormat
            val au = if (af != null) " · " + (codecName(af.sampleMimeType).ifBlank { "Audio" }) + (if (af.channelCount > 0) " " + channelLabel(af.channelCount) else "") else ""
            info = "${w}×${hh}  ·  $q$codec$fps$au"
            val b = ArrayList<String>()
            b.add(q)
            if (vc.isNotBlank()) b.add(vc)
            if (af != null && af.channelCount > 2) b.add(channelLabel(af.channelCount))
            badges = b
        }
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                pError = true
                val status = httpStatusOf(e)
                // Report details: error code, HTTP status, kind of stream (from the address shape), format, feeds tried
                runCatching {
                    val vf = player.videoFormat
                    val fmt = listOfNotNull(vf?.sampleMimeType?.substringAfter('/'), vf?.let { if (it.height > 0) "${it.width}x${it.height}" else null })
                    ReportCtx.crumb("error " + e.errorCodeName.removePrefix("ERROR_CODE_"))
                    FrameStats.incident(ctx, FrameStats.Incident.PLAYBACK_ERROR, listOf(
                        e.errorCodeName.removePrefix("ERROR_CODE_") + (if (status > 0) " HTTP $status" else ""),
                        ReportLogic.sourceKind(cur.url, cur.live), fmt.joinToString(" ").ifEmpty { "no format yet" },
                        "ready before " + readyOnce, "failovers " + StartTrace.failoverCount(), ReportCtx.all(ctx)
                    ).joinToString(" · "))
                }.onFailure { FrameStats.incident(ctx, FrameStats.Incident.PLAYBACK_ERROR) }
                Diag.report("Playback: " + e.errorCodeName + (if (status > 0) " (HTTP $status)" else ""))
                val decoder = e.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    e.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    e.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                    e.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
                // Chosen audio track cannot be decoded on this device/output: do not give up, switch the track
                // and keep playing (picture and position stay). Never discard the whole source just because the audio fails.
                if (decoder && audioFallback()) return
                // A newly chosen source did not start: back to the one that was playing, at the same spot
                revertTo?.let { (u, at) ->
                    if (!readyOnce && u != cur.url) {
                        revertTo = null; retries = 0; pError = false
                        cur = cur.copy(url = u, startMs = at, note = null)
                        notice = "That source did not play – back to the previous one"
                        return
                    }
                }
                val liveNow = cur.live && cur.archive == null
                // The internet dropped (not the source): wait for it and resume the same stream at the same spot.
                // Before, a movie gave up after ~9 s (3 quick retries) and then switched source or showed a dead end,
                // and the source was even counted as broken. Bounded: 12 tries with growing pauses, at most 5 min offline.
                val net = PlayerRecoveryLogic.isNetwork(e.errorCode, status)
                val recoveryUrl = cur.url
                val recoveryItem = player.currentMediaItem
                fun stillFailed() = cur.url == recoveryUrl && player.currentMediaItem === recoveryItem && player.playerError === e
                if (net && liveNow && DeviceCaps.online(ctx)) {
                    recoverLive { stillFailed() }
                    return
                }
                if (net && netTries < PlayerRecoveryLogic.MAX_NET_TRIES) {
                    netTries++
                    if (netWaitStart[0] == 0L) netWaitStart[0] = System.currentTimeMillis()
                    val started = netWaitStart[0]
                    val retry = object : Runnable {
                        override fun run() {
                            if (!stillFailed()) return
                            if (!DeviceCaps.online(ctx)) {
                                if (System.currentTimeMillis() - started < PlayerRecoveryLogic.MAX_OFFLINE_MS) {
                                    msg = "No internet connection – playback continues as soon as it is back"
                                    h.postDelayed(this, 2_000L)
                                } else { msg = "The internet connection did not come back."; failed = true }
                                return
                            }
                            msg = "Connection lost – reconnecting …"
                            if (liveNow) LiveTimeshift.reconnect(player) else player.prepare()
                        }
                    }
                    // Movie or episode, TV online, the same source failed again: if the internet itself answers, it is
                    // this source's server (a provider that stopped sending the file mid-show, #82) – go on with another
                    // copy at the same spot instead of a black "reconnecting" screen for minutes.
                    if (PlayerRecoveryLogic.askInternet(netTries, DeviceCaps.online(ctx), liveNow)) {
                        scope.launch {
                            val works = DeviceCaps.internetWorks()
                            if (!stillFailed()) return@launch
                            if (BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "source down " + works + " after " + netTries + " tries")
                            if (works) { ReportCtx.crumb("source down"); giveUp(e, status, decoder, sourceDown = true) }
                            else h.postDelayed(retry, PlayerRecoveryLogic.backoffMs(netTries))
                        }
                        return
                    }
                    h.postDelayed(retry, PlayerRecoveryLogic.backoffMs(netTries))
                    return
                }
                if (liveNow && !readyOnce && DeviceCaps.online(ctx) && sportFailover()) return
                if (liveNow && PlayerRecoveryLogic.reconnectLive(status, decoder, readyOnce)) {
                    recoverLive { stillFailed() }
                } else if (retries < 3 && !liveNow && !isPermanentHttp(status) && !decoder) {
                    retries++
                    msg = "Connection interrupted — retrying ($retries/3)"
                    h.postDelayed({ if (stillFailed()) player.prepare() }, 1500L * retries)
                } else giveUp(e, status, decoder, sourceDown = false)
            }

            /** Finally failed: remember the link (only if the link is the cause) and try another source. */
            private fun giveUp(e: PlaybackException, status: Int, decoder: Boolean, sourceDown: Boolean) {
                // A source that played this evening and then dropped is not a dead link (it may be back tomorrow)
                val counts = !(sourceDown && readyOnce) && DeadLinkLogic.counts(status, decoder, DeviceCaps.online(ctx))
                if (cur.archive == null && counts) DeadLinks.fail(ctx, cur.url, DeadLinkLogic.permanent(status))
                // The next copy gets its own quick tries
                if (sourceDown) { netTries = 0; netWaitStart[0] = 0L }
                if (cur.live && cur.archive == null && SportSession.owns(cur.itemId)) {
                    if (!sportFailover(midGame = readyOnce)) {
                        msg = "Could not play this game. Retry or choose another feed."
                        failed = true
                    }
                    return
                }
                if (switchSource(if (decoder) "Unsupported playback format" else "Source unavailable", sameFirst = !decoder)) { pError = false; msg = null }
                else if (Marathon.owns(cur.itemId)) { msg = "This episode will not play – next episode …"; marathonNext() }
                else if (stremioFallback()) { msg = "Looking for another source in your Stremio addons …" }
                else if (cur.archive != null) msg = "This program is not available in your provider archive. Back returns to live TV."
                else { msg = Lang.tr(playbackErrorText(e.errorCode, status, cur.live, TlsFallback.isHostMismatch(e))); failed = true; if (Boomer.enabled) boomerFail = true }
            }
            override fun onPlaybackStateChanged(state: Int) {
                pState = state
                if (state == Player.STATE_BUFFERING || state == Player.STATE_READY) pError = false
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    msg = null; retries = 0; boomerFail = false; failed = false; netTries = 0; netWaitStart[0] = 0L
                    if (player.duration > 0 && player.currentPosition < player.duration - 3000) endGuard = ""
                    if (!readyOnce) {
                        // With what kind of stream, how long and from where (#116 had only the label, no cause could be told)
                        val startMs = System.currentTimeMillis() - feedStartT[0]
                        if (startMs >= 5_000L) runCatching {
                            FrameStats.incident(ctx, FrameStats.Incident.SLOW_START, listOf(
                                ReportLogic.sourceKind(cur.url, cur.live), "${(startMs / 100) / 10.0} s",
                                if (cur.startMs > 0) "resume" else "from start", "failovers " + StartTrace.failoverCount(), ReportCtx.all(ctx)
                            ).joinToString(" · "))
                        }.onFailure { FrameStats.incident(ctx, FrameStats.Incident.SLOW_START) }
                        readyOnce = true; DeadLinks.ok(ctx, cur.url); SportSession.started(ctx, cur.itemId); revertTo = null
                        if (cur.live && cur.archive == null) {
                            SportHealth.note(ctx, cur.itemId, if (startMs in 1L..3000L) 3 else 1)
                            FeedScore.started(ctx, cur.itemId, startMs)
                            FeedScore.height(ctx, cur.itemId, player.videoSize.height)
                        }
                        // Remember the source that played this title/episode (preferred next time)
                        if (NowSources.owns(cur.itemId, cur.season, cur.episode)) NowSources.currentKey?.let { SourceMemory.played(ctx, NowSources.contentId, it); SourceHealth.ok(ctx, NowSources.contentId, it) }
                        if (BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "ready stream at " + player.currentPosition / 1000 + "s")
                    }
                }
                // Stutter: rebuffering in the middle of playback, not right after seeking
                if (state == Player.STATE_BUFFERING && readyOnce && player.playWhenReady &&
                    System.currentTimeMillis() - lastSeekT > 4000
                ) {
                    val now = System.currentTimeMillis()
                    if (cur.live) {
                        FeedScore.stalled(ctx, cur.itemId)
                        if (cur.archive == null && SportSession.owns(cur.itemId) && DeviceCaps.online(ctx))
                            SportHealth.note(ctx, cur.itemId, -2)
                    }
                    stalls = StallLogic.add(stalls, now)
                    // Wait for more picture before playing on, from this stall on (not only the next time the player opens)
                    val boost = BufferLogic.stallBoostMs(stalls.size, cur.live && cur.archive == null, AppSettings.bufferMode)
                    if (boost > loadCtl.extraRebufferMs) { loadCtl.extraRebufferMs = boost; ReportCtx.crumb("rebuffer wait +" + boost + " ms") }
                    if (StallLogic.tooMany(stalls, now)) {
                        val bandwidth = androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.getSingletonInstance(ctx).bitrateEstimate
                        FrameStats.incident(ctx, FrameStats.Incident.REBUFFERING,
                            "bandwidth ${bandwidth / 1000} kbps · heap tight ${Mem.heapTight()} · dropped frames ${player.videoDecoderCounters?.droppedBufferCount ?: 0}")
                        // Automatic: enlarge the buffer for the next playback (slow internet)
                        val before = AppSettings.bufferLearned
                        AppSettings.learnBuffer(ctx)
                        if (AppSettings.bufferLearned != before) notice = "Ruckelt – Puffer wird beim nächsten Start größer"
                        if (!cur.live) switchSource("Ruckelt")
                        // Sports: a feed that keeps stuttering is swapped for the next-best feed of the same game
                        else { stalls = emptyList(); if (SportSession.owns(cur.itemId) && cur.archive == null) sportFailover(midGame = true) }
                    }
                }
                if (state == Player.STATE_ENDED) {
                    if (cur.live && cur.archive == null) {
                        recoverLive { player.playbackState == Player.STATE_ENDED }
                    } else onEnded()
                }
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) lastSeekT = System.currentTimeMillis()
                // Seek: saved now and sent to the account within a few seconds (repeated seeks while scrubbing share one sync)
                if (reason == Player.DISCONTINUITY_REASON_SEEK) { saveProgress(push = false); CloudSync.kick(ctx, 3_000) }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                liveRecovery.observe(android.os.SystemClock.elapsedRealtime(), isPlaying)
                if (!isPlaying && player.playbackState == Player.STATE_READY) saveProgress()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { pWhenReady = playWhenReady }
            override fun onTracksChanged(tracks: Tracks) {
                tracksVer++
                ensureAudio()
                autoSubs()
                val vf = player.videoFormat
                if (vf != null) showInfo(vf.width, vf.height)
            }
            override fun onRenderedFirstFrame() {
                if (!firstFrameLogged[0]) {
                    firstFrameLogged[0] = true
                    ReportCtx.crumb("first frame " + (System.currentTimeMillis() - feedStartT[0]).coerceAtLeast(0L) + " ms")
                }
                if (cur.live && cur.archive == null) { if (BuildConfig.VERSION_NAME.endsWith("-test")) StartTrace.playingTitle = cur.title; StartTrace.firstFrame(ctx) }
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) { showInfo(videoSize.width, videoSize.height); if (cur.live) FeedScore.height(ctx, cur.itemId, videoSize.height) }
        }
        player.addListener(l)
        player.addListener(CueStats)
        applyTrackPrefs()
        h.postDelayed(tick, 5000)
        AppNav.playing = true
        RemoteHub.player = player
        onDispose {
            AppNav.playing = false
            if (RemoteHub.player === player) RemoteHub.player = null
            // Detail page remembers the last played episode (also after "Next episode")
            if (!cur.live && cur.archive == null) DetailReturn.set(cur.itemId, cur.season, cur.episode)
            saveProgress()
            StartTrace.abandon()
            h.removeCallbacksAndMessages(null)
            player.removeListener(l)
            player.removeListener(CueStats)
            player.release()
            // Release the buffer (a running recording keeps holding it)
            LiveTimeshift.stop()
        }
    }

    // Pauses when the app goes to the background (Home key, other dialog) and continues afterwards.
    val lifecycle = remember(ctx) { findActivity(ctx)?.lifecycle }
    DisposableEffect(lifecycle) {
        var resumeAfter = false
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_START -> foreground = true
                Lifecycle.Event.ON_STOP -> foreground = false
                Lifecycle.Event.ON_PAUSE -> {
                    resumeAfter = player.playWhenReady
                    player.pause()
                    saveProgress()
                }
                Lifecycle.Event.ON_RESUME -> {
                    // Return from standby/other app: if the player hangs after an error, reconnect
                    if (player.playerError != null && resumeAfter) { retries = 0; player.prepare() }
                    if (resumeAfter) {
                        resumeAfter = false
                        if (cur.live) player.seekToDefaultPosition()
                        player.play()
                    }
                    ScreenAwake.apply()
                }
                else -> {}
            }
        }
        lifecycle?.addObserver(obs)
        onDispose { lifecycle?.removeObserver(obs) }
    }

    // Network is back (Wi-Fi drop, router restart): if the player hangs in an error, reconnect immediately
    DisposableEffect(Unit) {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                h.post {
                    val error = player.playerError ?: return@post
                    if (failed || netWaitStart[0] == 0L || !PlayerRecoveryLogic.isNetwork(error.errorCode, httpStatusOf(error))) return@post
                    msg = "Connection restored — loading…"
                    if (cur.live && cur.archive == null) LiveTimeshift.reconnect(player) else player.prepare()
                }
            }
        }
        val ok = cm != null && runCatching { cm.registerDefaultNetworkCallback(cb) }.isSuccess
        onDispose { if (ok) runCatching { cm?.unregisterNetworkCallback(cb) } }
    }
    // Keeping awake not possible: notice instead of silent failure
    var awakeWarn by remember { mutableStateOf(false) }
    LaunchedEffect(ScreenAwake.unavailable) {
        if (ScreenAwake.unavailable) { awakeWarn = true; delay(8000); awakeWarn = false }
    }

    LaunchedEffect(cur.url) {
        sportT[0] = System.currentTimeMillis()
        // Something outside the sports session (other channel, movie): the session ends, Up/Down works as usual again
        if (!SportSession.owns(cur.itemId) && cur.archive == null) SportSession.stop()
        SportSession.watching = cur.itemId
        readyOnce = false; stalls = emptyList(); deadLive = false
        retries = 0; msg = null; boomerFail = false; buffering = true; pos = 0; dur = 0; buffered = 0
        infoFor = ""; info = null; badges = emptyList(); nextDismissed = false
        if (cur.live) bannerTick++
        scrubTarget = -1L; resumeAfterScrub = false
        liveRecovery.reset()
        netTries = 0; netWaitStart[0] = 0L; failed = false; pError = false
        // Recording of another channel keeps running: this needs a second connection to the provider
        if (cur.live && Recorder.active.any { it.running && it.channelId != cur.itemId }) notice = "Recording continues; your provider must allow two simultaneous connections."
        val loaded = player.currentMediaItem?.localConfiguration?.uri?.toString()
        // Stalker portal: fetch the real address from the portal only now (it is valid only briefly)
        val playUrl = if (StalkerLogic.isItem(cur.url)) StalkerApi.resolve(ctx, cur.url) else cur.url
        if (playUrl == null) {
            msg = "Your provider did not return a playable URL. Try again later."; buffering = false
            return@LaunchedEffect
        }
        resolvedUrl = playUrl
        applyTrackPrefs()
        if (cur.live && cur.archive == null) StartTrace.opening()
        if (cur.live && cur.archive == null && (LiveTimeshift.wanted(playUrl) || Recorder.isRecording(cur.itemId))) {
            // Live via the buffer on the device (rewind; with a running recording the same connection)
            if (!LiveTimeshift.start(ctx, player, playUrl)) {
                LiveTimeshift.stop()
                notice = "Not enough free storage for live rewind"
                if (!openStream(player, playUrl, 0L)) { msg = PlayerLogic.MSG_FORMAT; buffering = false }
            }
        } else if (loaded != playUrl) {
            LiveTimeshift.stop()
            // Unknown format (e.g. without a matching module): notice instead of a crash
            if (!openStream(player, playUrl, if (cur.startMs > 0) cur.startMs else 0L)) { msg = PlayerLogic.MSG_FORMAT; buffering = false }
        }
    }
    /**
     * The live game [here] belongs to ([SportWatch.gameForChannel]), with every stream of that game (sure ones first),
     * the ids of the sure ones, and whether [here]'s own name or guide says it is showing something else right now.
     * Fetches today's games of the channel's league first when the sports pages have not loaded them yet.
     */
    suspend fun alignToGame(here: Item): AlignedGame? {
        val t = " " + SportNet.norm(here.title) + " " + SportNet.norm(here.group) + " "
        val leagues = SportData.LEAGUES.filter { l -> l.kind == SportData.KIND_TEAM && SportNet.leagueTags(l.name).any { t.contains(" $it ") } }
        if (leagues.isNotEmpty() && SportFeed.latest.values.none { it.state == 1 && it.league in leagues.map { l -> l.name } }) {
            val fresh = leagues.take(3).flatMap { l -> runCatching { SportData.fetch(l, SportData.ymd(0, General.zone()), 20_000) }.getOrDefault(emptyList()) }
            if (fresh.isNotEmpty()) withContext(Dispatchers.Main) { SportFeed.put(fresh) }
        }
        if (SportFresh.stale()) kotlinx.coroutines.withTimeoutOrNull(4_000L) { SportFresh.refresh() }
        val games = withContext(Dispatchers.Main) { SportFeed.latest.values.toList() }
        return withContext(Dispatchers.Default) {
            runCatching {
                val cg = SportWatch.gameForChannel(here, liveAll, games) ?: return@runCatching null
                val own = cg.hits.firstOrNull { it.ch.id == here.id }
                AlignedGame(cg.game, SportWatch.alignedChannels(cg.game, cg.hits),
                    cg.hits.filter { it.autoEligible }.mapTo(HashSet()) { it.ch.id }, !cg.sure && (own?.why == 6 || SportEvidence.nationalOnly(cg.game.league, cg.game.nets)))
            }.getOrNull()
        }
    }
    // A team channel opened outside the sports area (provider's "NBA ATLANTA HAWKS") while that team plays: tie it to the
    // live game so Other streams and Wrong game work, and when the channel is shown to carry something else (a national-TV
    // exclusive leaves the team feed on another broadcast), move to a feed sure to show the game.
    LaunchedEffect(cur.url) {
        if (!cur.live || cur.archive != null || SportSession.owns(cur.itemId)) return@LaunchedEffect
        val here = curItem ?: return@LaunchedEffect
        val request = cur
        delay(1200)
        val found = kotlinx.coroutines.withTimeoutOrNull(12_000) { alignToGame(here) } ?: return@LaunchedEffect
        if (cur != request || SportSession.owns(cur.itemId)) return@LaunchedEffect
        val (g, list, sure, contradicted) = found
        val name = if (g.solo || g.away.name.isBlank()) g.title else g.away.name + " vs " + g.home.name
        val best = list.firstOrNull { it.id != here.id && it.id in sure }
        if (contradicted && best != null) {
            SportSession.start(g, listOf(best) + list.filter { it.id != best.id } + here, liveAll)
            notice = "${here.title} isn't showing $name. Switched to the game."
            switchTo(best, SportSession.zapList())
        } else {
            SportSession.start(g, listOf(here) + list.filter { it.id != here.id }, liveAll)
            if (contradicted) notice = "${here.title} may not be showing $name. Other streams lists the game's feeds."
        }
    }
    // Online subtitles: once per stream, shortly after it plays, when subtitles are wanted and the stream has none in
    // the wanted language. Found by IMDb id on OpenSubtitles (OnlineSubs); added as up to 3 local files, listed in
    // Audio & Subtitles as "Online 1–3". The stream is opened again at the same spot (a moment of buffering).
    val subtitleRequest = cur
    var onlineSubsFor by remember { mutableStateOf<PlayReq?>(null) }

    /** IMDb id of what plays (addon title, catalog id, or found by name), or null. */
    suspend fun imdbOfCur(): String? {
        val series = cur.season > 0 || cur.episode > 0
        return (if (NowSources.owns(cur.itemId, cur.season, cur.episode)) NowSources.imdb else null)
            ?: cur.itemId.removePrefix("stremio:").substringBefore(':').takeIf { StremioLogic.isImdb(it) }
            ?: Stremio.imdbFor(Item("probe", if (series) Kind.SERIES else Kind.MOVIE,
                cur.title.replace(Regex("\\s+S\\d+\\s*E\\d+\\s*$"), ""), null, "", null, ""), null)
    }

    /** What plays, for choosing subtitles made for this very release (file name from the addon, frame rate). */
    fun subHint(): OnlineSubsLogic.Hint {
        val src = if (NowSources.owns(cur.itemId, cur.season, cur.episode)) NowSources.list.firstOrNull { it.key == NowSources.currentKey } else null
        val name = listOfNotNull(src?.info, src?.label, src?.file, cur.url.substringAfterLast('/').substringBefore('?')).joinToString(" ")
        return OnlineSubsLogic.Hint(name, player.videoFormat?.frameRate?.takeIf { it > 0f } ?: 0f)
    }
    // "Subtitle timing": how far the online subtitles are moved (ms, + = later); reset when new ones are loaded
    var subDelayMs by remember { mutableLongStateOf(0L) }
    // Stretch of the online subtitles (frame rate) found by the automatic sync; 1.0 = none
    var subScale by remember { mutableStateOf(1.0) }
    // What the panel says about the timing ("Made for this video", "In sync with the voices" …)
    var syncInfo by remember { mutableStateOf<String?>(null) }
    // Automatic sync: the subtitle files to check (one per version) and when listening started
    var syncFiles by remember { mutableStateOf<List<Pair<String, java.io.File>>>(emptyList()) }
    var syncStartedAt by remember { mutableLongStateOf(0L) }
    var curHash by remember(subtitleRequest) { mutableStateOf<OnlineSubsLogic.VideoHash?>(null) }

    fun syncKey(lang: String): String {
        val cut = curHash?.let { "${it.hash}:${it.size}" }
            ?: AccountCloudLogic.hash(resolvedUrl.ifEmpty { cur.url })
        return AccountCloudLogic.hash("${cur.itemId}|${cur.season}|${cur.episode}|$cut|$lang")
    }

    /** The downloaded file behind the subtitle track selected now, or null (embedded subtitles, none, or turned off). */
    fun selectedOnlineFileFor(player: Player): java.io.File? {
        if (player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) return null
        val cfgs = player.currentMediaItem?.localConfiguration?.subtitleConfigurations.orEmpty().filter { it.uri.scheme == "file" }
        if (cfgs.isEmpty()) return null
        val label = player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
            ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).label } } ?: return null
        return cfgs.firstOrNull { it.label == label }?.uri?.path?.let { java.io.File(it) }
    }

    fun saveSubtitleMatch(label: String? = null) {
        val configs = player.currentMediaItem?.localConfiguration?.subtitleConfigurations.orEmpty()
        val file = if (label == null) selectedOnlineFileFor(player) else null
        val config = configs.firstOrNull { it.uri.scheme == "file" &&
            (if (label != null) it.label == label else file != null && it.uri.path == file.path) } ?: return
        val lang = config.language ?: return
        val name = config.uri.lastPathSegment ?: return
        SubSyncMemory.put(ctx, syncKey(lang), SubSyncMemory.Match(name, subDelayMs, subScale))
    }

    /**
     * Adds [subs] (one language) to the stream as local files and selects that language; subtitles added before in other
     * languages stay in the list. The stream reopens at the same spot once (the player needs the files in its list, and
     * the automatic sync listens from exactly that spot); later timing changes never reopen it (subtitle layer).
     * Returns how many were added.
     */
    suspend fun addOnlineSubs(
        subs: List<OnlineSubsLogic.Sub>, lang: String, forUrl: String, stillWanted: () -> Boolean = { true }
    ): Int {
        // Made for another frame rate: stretched to this video's, or the voices fall further behind every minute
        val vfps = player.videoFormat?.frameRate?.takeIf { it > 0f } ?: 0f
        val remembered = SubSyncMemory.get(ctx, syncKey(lang))
        val available = mutableListOf<Pair<OnlineSubsLogic.Sub, java.io.File>>()
        for (sub in subs) {
            if (cur.url != forUrl || !stillWanted()) return 0
            val file = OnlineSubs.file(ctx, sub) ?: continue
            available.add(sub to OnlineSubs.fpsFixed(file, if (sub.exact) 1.0 else OnlineSubsLogic.fpsScale(sub.fps, vfps)))
            if (available.size == 3) break
        }
        val downloaded = available.sortedBy { (sub, file) ->
            when {
                file.name == remembered?.file -> 0
                sub.exact -> 1
                else -> 2
            }
        }
        val files = downloaded.map { it.second }
        val now = player.currentMediaItem
        if (files.isEmpty() || cur.url != forUrl || now == null) return 0
        val name = OnlineSubsLogic.langName(lang)
        val exact = downloaded.first().first.exact
        val labels = downloaded.mapIndexed { i, (sub, _) ->
            when {
                sub.forced -> "$name · foreign dialogue only ${i + 1}"
                i == 0 && exact -> "$name · made for this video"
                i == 0 -> "$name · best match"
                else -> "$name · version ${i + 1}"
            }
        }
        val saved = remembered?.takeIf { it.file == files.first().name }
        if (cur.url != forUrl || player.currentMediaItem !== now || !stillWanted()) return 0
        // Online subtitles of other languages stay; this language's are replaced
        val kept = now.localConfiguration?.subtitleConfigurations.orEmpty().filter { c -> c.uri.scheme != "file" || c.language != lang }
        val configs = kept + files.mapIndexed { i, f ->
            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.fromFile(f))
                .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_SUBRIP).setLanguage(lang)
                .setLabel(labels[i])
                .setSelectionFlags(if (i == 0) C.SELECTION_FLAG_DEFAULT else 0).build()
        }
        val item = now.buildUpon().setSubtitleConfigurations(configs).build()
        val at = player.currentPosition.coerceAtLeast(0L)
        val go = player.playWhenReady
        // Not a stall: the short buffering of reopening must not count against the source
        lastSeekT = System.currentTimeMillis()
        StreamHeaders.begin(resolvedUrl.ifEmpty { cur.url })
        // Timing saved for this exact video (by the sync or by hand, on any TV of this profile), else the file's own.
        // No timing is carried over from other episodes: 8 Dec 2026 a borrowed timing left every line seconds late.
        subDelayMs = saved?.offsetMs ?: 0L
        subScale = saved?.scale ?: 1.0
        if (exact || saved != null) {
            syncFiles = emptyList()
            SpeechTap.stop()
            SyncAudio.wanted = false
            syncInfo = if (saved != null) "Using timing saved for this video" else "Made for this video"
        }
        else {
            // Automatic sync: listen from exactly this spot (the reopen starts the sound there). Dolby sound is decoded by
            // the app from this reopen on, so the voices can be heard (SyncAudio)
            SyncAudio.wanted = true
            syncFiles = labels.zip(files)
            SpeechTap.begin(at); syncStartedAt = System.currentTimeMillis()
            syncInfo = "Checking against the voices …"
        }
        player.setMediaItem(item, at)
        player.prepare()
        player.playWhenReady = go
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setPreferredTextLanguages(lang).build()
        ReportCtx.crumb("online subs " + lang + " " + files.size + (if (exact) " exact" else ""))
        return files.size
    }

    /** Selects the subtitle track called [label] (one of the online versions) without touching the video. */
    fun selectTextLabel(label: String) {
        for (g in player.currentTracks.groups) {
            if (g.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until g.length) {
                if (g.getTrackFormat(i).label != label) continue
                if (g.isSelected && g.isTrackSelected(i)) return
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, i)).build()
                return
            }
        }
    }

    /**
     * Moves the online subtitles by [ms] (and stretches them by [scale]). The subtitle layer draws them with the new
     * timing from the next frame on: no new file, no reopening of the stream, no rebuffering.
     */
    fun applySubDelay(ms: Long, scale: Double = subScale, selectLabel: String? = null) {
        subDelayMs = ms; subScale = scale
        selectLabel?.let { selectTextLabel(it) }
        ReportCtx.crumb("sub timing " + ms + " x" + scale)
    }
    fun changeSubDelay(stepMs: Long) {
        subDelayMs = if (stepMs == 0L) 0L else (subDelayMs + stepMs).coerceIn(-60_000L, 60_000L)
        if (stepMs == 0L) subScale = 1.0
        syncInfo = "Timing set by hand"
        SpeechTap.stop(); syncFiles = emptyList()
        saveSubtitleMatch()
    }
    fun hasOnlineSubs(): Boolean = player.currentMediaItem?.localConfiguration?.subtitleConfigurations.orEmpty().any { it.uri.scheme == "file" }

    // "Foreign dialogue only" English lines (Spanish, Italian … spoken in an English show). Candidates are kept as found;
    // the subtitle layer picks the one that lines up with the full subtitles in use and gives it the same timing
    // (6 Dec 2026: drawn untimed, they came 5.4 s early when the main subtitles needed +5.4 s; and only an exact or
    // same-release file was accepted, so most episodes had none). [trusted] = made for this video or this release.
    class ForeignCand(val cues: List<SubOverlayLogic.Cue>, val trusted: Boolean)
    var foreignCands by remember(subtitleRequest) { mutableStateOf<List<ForeignCand>>(emptyList()) }
    var foreignEnglish by remember(subtitleRequest) { mutableStateOf<List<SubOverlayLogic.Cue>>(emptyList()) }
    // Shift from the translation file to the full file in use (null = drawn in its own timing: trusted, nothing to line up with)
    var foreignShift by remember(subtitleRequest) { mutableStateOf<Long?>(null) }
    // Subtitle layer: while an online subtitle is selected, the app draws its lines with the current timing and the
    // player's own subtitle view is hidden; embedded subtitles are drawn by the player as before.
    LaunchedEffect(cur.url) {
        var file: java.io.File? = null
        var cues: List<SubOverlayLogic.Cue> = emptyList()
        var shown: List<String>? = null
        var chosenFor: Pair<Any?, Any?> = null to null
        fun showPlayer() {
            subViews[1]?.let { if (it.visibility != android.view.View.GONE) { it.setCues(emptyList()); it.visibility = android.view.View.GONE } }
            subViews[0]?.let { if (it.visibility != android.view.View.VISIBLE) it.visibility = android.view.View.VISIBLE }
        }
        try {
            showPlayer()
            while (true) {
                val f = if (hasOnlineSubs()) selectedOnlineFileFor(player) else null
                if (f != file) {
                    val changed = file != null && f != null
                    file = f; shown = null
                    if (changed && f != null) {
                        val lang = player.currentMediaItem?.localConfiguration?.subtitleConfigurations.orEmpty()
                            .firstOrNull { it.uri.path == f.path }?.language
                        val saved = lang?.let { SubSyncMemory.get(ctx, syncKey(it)) }?.takeIf { it.file == f.name }
                        subDelayMs = saved?.offsetMs ?: 0L
                        subScale = saved?.scale ?: 1.0
                    }
                    cues = if (f == null) emptyList() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { SubOverlayLogic.parse(f.readText()) }.getOrDefault(emptyList())
                    }
                }
                val layer = subViews[1]
                if (layer == null) { delay(400); continue }
                val at = player.currentPosition
                val regular = SubOverlayLogic.active(cues, at, subDelayMs, subScale).map { cues[it].text }
                val embedded = if (f == null) player.currentCues.cues else emptyList()
                // Pick the translation once per main file / candidate list: the first that lines up with the full
                // subtitles in use (any candidate), else a trusted one in its own timing
                if (foreignCands !== chosenFor.first || cues !== chosenFor.second) {
                    val cands = foreignCands; val main = cues
                    chosenFor = cands to main
                    val aligned = if (main.isEmpty()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        cands.firstNotNullOfOrNull { c -> SubOverlayLogic.alignTo(main, c.cues)?.let { c to it } }
                    }
                    if (aligned != null) { foreignEnglish = aligned.first.cues; foreignShift = aligned.second }
                    else { foreignEnglish = cands.firstOrNull { it.trusted }?.cues.orEmpty(); foreignShift = null }
                    if (cands.isNotEmpty()) ReportCtx.crumb("foreign subs " + (if (aligned != null) "lined up " + aligned.second else if (foreignEnglish.isNotEmpty()) "own timing" else "none fit"))
                }
                val enSelected = foreignEnglish.isNotEmpty() && player.currentTracks.groups.any { group ->
                    group.type == C.TRACK_TYPE_TEXT && (0 until group.length).any { i ->
                        val fmt = group.getTrackFormat(i)
                        group.isTrackSelected(i) && TrackLogic.guess(fmt.language, fmt.label) == "en"
                    }
                }
                val supplement = foreignEnglish.takeIf {
                    enSelected && !player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT) &&
                        regular.all { OnlineSubsLogic.isLanguageMarker(it) } &&
                        embedded.all { cue -> cue.text?.let { OnlineSubsLogic.isLanguageMarker(it) } == true }
                }.orEmpty()
                val fs = foreignShift
                val extra = (if (fs != null) SubOverlayLogic.active(supplement, at, Math.round(fs * subScale) + subDelayMs, subScale)
                    else SubOverlayLogic.active(supplement, at, 0L, 1.0)).map { supplement[it].text }
                if (f == null && extra.isEmpty()) {
                    if (shown != null) shown = null
                    showPlayer()
                    delay(if (foreignEnglish.isEmpty()) 400 else 80)
                    continue
                }
                subViews[0]?.let { if (it.visibility != android.view.View.INVISIBLE) it.visibility = android.view.View.INVISIBLE }
                if (layer.visibility != android.view.View.VISIBLE) layer.visibility = android.view.View.VISIBLE
                val now = extra.ifEmpty { regular }
                if (now != shown) {
                    shown = now
                    layer.setCues(now.map { line ->
                        androidx.media3.common.text.Cue.Builder()
                            .setText(android.text.Html.fromHtml(line.replace("\n", "<br>"), android.text.Html.FROM_HTML_MODE_LEGACY))
                            .build()
                    })
                }
                delay(80)
            }
        } finally { showPlayer() }
    }

    // Automatic sync: once 150 s of sound were heard, each version of the subtitles is lined up with the voices (move and
    // frame-rate stretch); the clearest match is used and remembered for the show. A seek while listening starts over.
    LaunchedEffect(syncFiles, cur.url) {
        val files = syncFiles
        if (files.isEmpty()) return@LaunchedEffect
        val forUrl = cur.url
        var triedEarly = false
        while (true) {
            delay(2_000)
            if (cur.url != forUrl || syncFiles !== files) return@LaunchedEffect
            if (lastSeekT > syncStartedAt + 500) {
                // The viewer jumped: listen again from where the picture is now (the sound restarts with the next reopen)
                SpeechTap.stop(); syncInfo = "Seek: checking again …"
                delay(4_000)
                val at = player.currentPosition.coerceAtLeast(0L)
                SpeechTap.begin(at); syncStartedAt = System.currentTimeMillis(); triedEarly = false
                lastSeekT = System.currentTimeMillis() - 1_000
                player.seekTo(at)
                continue
            }
            val full = SpeechTap.done
            // Early try after 75 s, used only when already clear; otherwise listening goes on to 150 s
            val early = if (full == null && !triedEarly) SpeechTap.snapshot(SpeechTap.EARLY_SECONDS) else null
            if (full == null && early == null) {
                if (!SpeechTap.heardPcm && System.currentTimeMillis() - syncStartedAt > 30_000) {
                    syncInfo = "Couldn't hear the voices (sound goes straight to the TV)"
                    SpeechTap.stop(); syncFiles = emptyList(); return@LaunchedEffect
                }
                continue
            }
            if (early != null) triedEarly = true
            val heard = full ?: early!!
            val fits = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val speech = SubSyncLogic.speech(heard.second)
                files.mapNotNull { (label, f) ->
                    val spans = runCatching { OnlineSubsLogic.spans(f.readText()) }.getOrDefault(emptyList())
                    val fit = SubSyncLogic.align(spans, speech, heard.first, SpeechTap.WIN_MS) ?: return@mapNotNull null
                    if (SubSyncLogic.clear(fit) && full != null &&
                        !SubSyncLogic.consistentAcrossWindows(spans, speech, heard.first, SpeechTap.WIN_MS, fit)) return@mapNotNull null
                    label to fit
                }
            }
            if (cur.url != forUrl) return@LaunchedEffect
            val best = fits.maxByOrNull { it.second.clarity }
            android.util.Log.i("FofSubSync", fits.joinToString { it.first + ": " + it.second.offsetMs + " ms x" + it.second.scale + " clarity=" + String.format(java.util.Locale.US, "%.3f", it.second.clarity) })
            if (full == null && (best == null || !SubSyncLogic.clear(best.second))) continue
            if (best == null || !SubSyncLogic.clear(best.second)) {
                syncInfo = if (best == null) "Couldn't hear the voices (sound goes straight to the TV)" else "Couldn't match the voices clearly · use Sync to a line"
            } else {
                val (label, fit) = best
                subDelayMs = fit.offsetMs; subScale = fit.scale
                saveSubtitleMatch(label)
                applySubDelay(fit.offsetMs, fit.scale, label)
                syncInfo = "In sync with the voices"
                notice = "Subtitles synced to the voices"
                ReportCtx.crumb("auto sync " + fit.offsetMs + " x" + fit.scale + if (full == null) " early" else "")
            }
            SpeechTap.stop()
            syncFiles = emptyList()
            return@LaunchedEffect
        }
    }

    // "Sync to a line": the next line of the subtitle in use is shown; OK when the voice says it sets the timing exactly
    // (also for subtitles that are many seconds off, where 0.5 s steps take too long)
    var syncLine by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var syncMsg by remember { mutableStateOf<String?>(null) }
    fun startSyncLine(after: Long? = null) {
        val cfgs = player.currentMediaItem?.localConfiguration?.subtitleConfigurations.orEmpty().filter { it.uri.scheme == "file" }
        val selLabel = player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
            ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).label } }
        val path = (cfgs.firstOrNull { it.label == selLabel } ?: cfgs.firstOrNull())?.uri?.path ?: run { syncMsg = "Turn on subtitles from the internet first."; return }
        syncLine = null; syncMsg = "Finding the next line …"
        scope.launch {
            val cues = OnlineSubs.cuesOf(java.io.File(path))
            // Next line as the subtitles are timed now, a moment ahead so there is time to read it
            val from = after ?: SubOverlayLogic.fileTime(player.currentPosition + 2_000L, subDelayMs, subScale)
            val line = OnlineSubsLogic.syncLine(cues, from)
            syncLine = line
            syncMsg = if (line == null) "No more lines with words in these subtitles." else null
        }
    }
    fun confirmSync() {
        val line = syncLine ?: return
        // About 0.4 s for the press after hearing the line
        val d = (player.currentPosition - Math.round(line.first * subScale) - 400L).coerceIn(-600_000L, 600_000L)
        subDelayMs = d
        SpeechTap.stop(); syncFiles = emptyList()
        syncInfo = "Synced to a line"
        saveSubtitleMatch()
        applySubDelay(d)
        notice = "Subtitles synced (" + timingText(d) + ")"
        syncLine = null
        closePanel()
    }

    // English subtitles ready for every movie and episode whose stream has none: found and downloaded in the background
    // after the start, offered as "English · online" in Audio & Subtitles (one press, no search). Turned on by
    // themselves only when the subtitle settings want them.
    var onlineEn by remember { mutableStateOf<List<OnlineSubsLogic.Sub>>(emptyList()) }
    // Looked up while the video starts (a few small requests, nothing to the video's server): when the stream turns out to
    // have no subtitles in the wanted language, the files are already on the TV and only the matching step is left
    LaunchedEffect(cur.url) {
        if (cur.live || cur.archive != null) return@LaunchedEffect
        val mem = TrackMemory.get(ctx, cur.itemId)
        if (mem != null && mem.second == null) return@LaunchedEffect
        if (mem == null && AppSettings.subtitleMode(false) == TrackLogic.SUB_OFF) return@LaunchedEffect
        val want = TrackLogic.norm(mem?.second ?: AppSettings.subLangEffective()) ?: return@LaunchedEffect
        val forUrl = cur.url
        runCatching {
            val imdb = imdbOfCur() ?: return@runCatching
            val all = OnlineSubs.all(ctx, imdb, cur.season > 0 || cur.episode > 0, cur.season, cur.episode, null)
            for (lang in listOf(want, "en").distinct()) {
                if (cur.url != forUrl) return@runCatching
                OnlineSubsLogic.pick(all, lang, 3, subHint()).forEach { OnlineSubs.file(ctx, it) }
            }
        }
    }
    LaunchedEffect(subtitleRequest, readyOnce) {
        // Dolby goes straight to the TV again for the next video unless its online subtitles need syncing
        if (onlineSubsFor != subtitleRequest) SyncAudio.wanted = false
        if (!readyOnce || cur.live || cur.archive != null || onlineSubsFor == subtitleRequest) return@LaunchedEffect
        onlineSubsFor = subtitleRequest
        onlineEn = emptyList()
        val forUrl = cur.url
        // Long enough for the stream's own subtitle tracks to be listed
        delay(700)
        runCatching {
            val mem = TrackMemory.get(ctx, cur.itemId)
            val want = TrackLogic.norm(mem?.second ?: AppSettings.subLangEffective())
            val audio = player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { TrackLogic.guess(g.getTrackFormat(it).language, g.getTrackFormat(it).label) } }
            val enabled = if (mem != null) mem.second != null
                else want != null && TrackLogic.subsWanted(AppSettings.subMode, audio, want, AppSettings.audioLang)
            val embedded = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { group ->
                (0 until group.length).filter { group.isTrackSupported(it) }.map { group to it }
            }
            fun language(track: Pair<Tracks.Group, Int>): String? {
                val format = track.first.getTrackFormat(track.second)
                return TrackLogic.guess(format.language, format.label)
            }
            val fullTracks = embedded.filterNot { (group, index) ->
                val format = group.getTrackFormat(index)
                (format.selectionFlags and C.SELECTION_FLAG_FORCED) != 0 || OnlineSubsLogic.isForced(format.label)
            }
            val matching = fullTracks.filter { language(it) == want }
            fun hasActiveTextOverride(): Boolean {
                val overrides = player.trackSelectionParameters.overrides
                return player.currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT && it.mediaTrackGroup in overrides }
            }
            val explicitTextChoice = hasActiveTextOverride()
            if (enabled && !explicitTextChoice && matching.isNotEmpty() && matching.none { (group, index) -> group.isTrackSelected(index) }) {
                val (group, index) = matching.first()
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, index)).build()
            }
            val attach = enabled && !explicitTextChoice && want != null && matching.isEmpty()
            val offerEnglish = fullTracks.none { language(it) == "en" } && (!attach || want != "en")
            val lookForTranslation = enabled && want == "en"
            if (!attach && !offerEnglish && !lookForTranslation) return@runCatching
            // 1. Subtitles sent with this stream by its addon: made for this exact file, used as they are (no sync)
            val withStream = StreamSubs.of(cur.url, resolvedUrl).filterNot { it.forced }
            var attached = false
            if (attach && want != null && withStream.any { it.lang == want }) {
                attached = addOnlineSubs(withStream.filter { it.lang == want }.take(3), want, forUrl) > 0
                if (attached) ReportCtx.crumb("stream subs " + want)
            }
            if (offerEnglish && withStream.any { it.lang == "en" }) {
                onlineEn = withStream.filter { it.lang == "en" }.take(3).filter { OnlineSubs.file(ctx, it) != null }
            }
            if (attached && !lookForTranslation && (!offerEnglish || onlineEn.isNotEmpty())) return@runCatching
            // 2. Online subtitles: "made for this video" (file fingerprint) first, the rest lined up with the voices
            val imdb = imdbOfCur() ?: return@runCatching
            val series = cur.season > 0 || cur.episode > 0
            val hash = OnlineSubs.videoHash(resolvedUrl.ifEmpty { cur.url })
            if (cur != subtitleRequest) return@runCatching
            curHash = hash
            val all = OnlineSubs.all(ctx, imdb, series, cur.season, cur.episode, hash)
            if (cur != subtitleRequest) return@runCatching
            val hint = subHint()
            if (lookForTranslation) {
                val trusted = OnlineSubsLogic.translationCandidates(all, hint)
                // Other English "foreign parts" files too: used only when they line up with the full subtitles in use
                val loose = all.filter { it.forced && it.lang == "en" && trusted.none { t -> t.url == it.url } }
                    .sortedByDescending { OnlineSubsLogic.score(it, hint) }.take(3)
                val found = ArrayList<ForeignCand>()
                for ((sub, isTrusted) in trusted.map { it to true } + loose.map { it to false }) {
                    if (cur != subtitleRequest || found.size >= 4) break
                    val f = OnlineSubs.file(ctx, sub)?.let {
                        OnlineSubs.fpsFixed(it, if (sub.exact) 1.0 else OnlineSubsLogic.fpsScale(sub.fps, hint.fps))
                    } ?: continue
                    val cues = withContext(Dispatchers.IO) { runCatching { SubOverlayLogic.parse(f.readText()) }.getOrDefault(emptyList()) }
                    if (cues.isNotEmpty()) found.add(ForeignCand(cues, isTrusted))
                }
                if (cur == subtitleRequest) foreignCands = found
                ReportCtx.crumb("foreign subs " + found.count { it.trusted } + "+" + found.count { !it.trusted })
            }
            if (attach && !attached && want != null) {
                val remembered = SubSyncMemory.get(ctx, syncKey(want))
                val ranked = OnlineSubsLogic.pick(all.filterNot { it.forced }, want, Int.MAX_VALUE, hint)
                val candidates = ranked.sortedBy { sub ->
                    val base = OnlineSubs.fileName(sub).removeSuffix(".srt")
                    if (remembered?.file?.removeSuffix(".srt")?.substringBefore("_f") == base) 0 else 1
                }
                val n = addOnlineSubs(candidates.take(6), want, forUrl) {
                    cur == subtitleRequest && !hasActiveTextOverride() &&
                    TrackMemory.get(ctx, cur.itemId) == mem &&
                        (mem != null || (TrackLogic.norm(AppSettings.subLangEffective()) == want &&
                            TrackLogic.subsWanted(AppSettings.subMode, audio, want, AppSettings.audioLang)))
                }
                if (n > 0) notice = "${OnlineSubsLogic.langName(want)} subtitles ready"
            }
            if (offerEnglish && onlineEn.isEmpty()) {
                onlineEn = OnlineSubsLogic.pick(all.filterNot { it.forced }, "en", 3, hint).filter { OnlineSubs.file(ctx, it) != null }
            }

        }
    }

    // "Find subtitles online" in Audio & Subtitles: every language OpenSubtitles has for this movie or episode
    var onlineLangs by remember { mutableStateOf<List<Pair<String, Int>>?>(null) }
    var onlineMsg by remember { mutableStateOf<String?>(null) }
    fun findOnlineSubs() {
        onlineLangs = null; onlineMsg = "Looking for subtitles …"
        val forUrl = cur.url
        scope.launch {
            val imdb = runCatching { imdbOfCur() }.getOrNull()
            if (imdb == null) { onlineMsg = "This title could not be identified, so no subtitles can be looked up."; return@launch }
            val series = cur.season > 0 || cur.episode > 0
            val all = OnlineSubs.all(ctx, imdb, series, cur.season, cur.episode, curHash)
            if (cur.url != forUrl) return@launch
            val list = OnlineSubsLogic.languages(all, listOf(AppSettings.subLangEffective(), AppSettings.audioLang, Lang.code(), "en"))
            onlineLangs = list
            onlineMsg = if (list.isEmpty()) "No subtitles found online for this title." else null
        }
    }
    fun pickOnlineSubs(lang: String) {
        val forUrl = cur.url
        onlineMsg = "Loading " + OnlineSubsLogic.langName(lang) + " subtitles …"
        scope.launch {
            val imdb = runCatching { imdbOfCur() }.getOrNull() ?: return@launch
            val series = cur.season > 0 || cur.episode > 0
            // Sent with the stream first (made for this file), else the best online ones
            val fromStream = StreamSubs.of(cur.url, resolvedUrl).filter { it.lang == lang && !it.forced }.take(3)
            val n = if (fromStream.isNotEmpty() && addOnlineSubs(fromStream, lang, forUrl) > 0) fromStream.size
                else addOnlineSubs(OnlineSubsLogic.pick(OnlineSubs.all(ctx, imdb, series, cur.season, cur.episode, curHash), lang, 3, subHint()), lang, forUrl)
            onlineMsg = null
            if (n > 0) {
                notice = OnlineSubsLogic.langName(lang) + " subtitles on"
                // Remember like a choice in the menu (the next episode starts with this language)
                h.postDelayed({ rememberTracks() }, 2_500)
                closePanel()
            } else onlineMsg = "These subtitles could not be loaded. Try another language."
        }
    }
    // Prefer another mapped game feed quickly when the first one never starts.
    // Regular live TV and streams already playing are unaffected.
    // Live channel that sends nothing ([LiveDeadLogic]): another quality of it after 3 s, a clear message after 8 s
    LaunchedEffect(cur.url) {
        if (!cur.live || cur.archive != null) return@LaunchedEffect
        val sports = SportSession.owns(cur.itemId)
        val bytesAtOpen = StreamBytes.total.get()
        val t0 = System.currentTimeMillis()
        delay(LiveDeadLogic.ALT_MS)
        if (readyOnce || player.playbackState == Player.STATE_READY) return@LaunchedEffect
        val other = liveAlts.firstOrNull { it.url != cur.url && it.url !in triedUrls }
        if (LiveDeadLogic.tryOtherFeed(SportsStartupLogic.noData(bytesAtOpen, StreamBytes.total.get()), other != null, DeviceCaps.online(ctx), sports) && other != null) {
            triedUrls.add(cur.url)
            notice = "No picture on this feed – trying " + (other.quality ?: "another feed")
            if (BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "live other feed after " + (System.currentTimeMillis() - t0) / 1000 + "s")
            StartTrace.failover()   // counted in the start report like a sports failover (#111: 3 s hidden in "live 4.6s")
            cur = cur.copy(url = other.url, startMs = 0L, note = null)
            return@LaunchedEffect
        }
        delay(LiveDeadLogic.DEAD_MS - LiveDeadLogic.ALT_MS)
        if (readyOnce || player.playbackState == Player.STATE_READY) return@LaunchedEffect
        if (LiveDeadLogic.dead(SportsStartupLogic.noData(bytesAtOpen, StreamBytes.total.get()), DeviceCaps.online(ctx), sports)) {
            if (BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "live dead after " + (System.currentTimeMillis() - t0) / 1000 + "s")
            deadLive = true
            player.stop()
            msg = "This channel is not sending a picture right now. Up/Down: other channels."
            failed = true
        }
    }
    LaunchedEffect(cur.url) {
        val startupDelay = SportsStartupLogic.nextFeedDelayMs(
            SportSession.isVerified(ctx, cur.itemId), SportSession.streams(cur.itemId).size
        )
        if (cur.live && cur.archive == null && startupDelay != null) {
            // A hanging feed (connection open, almost nothing received) is left after 2.5 s; a feed that sends video, however
            // slow its first picture, gets the full time
            val bytesAtOpen = StreamBytes.total.get()
            // Meanwhile the next feed of the game is asked for its first bytes (only with streams to spare on the login):
            // when it answers and this one still hangs after 1.2 s, the switch happens then instead of after 2.5 s
            val backup = SportSession.peekNext(cur.itemId)?.url?.takeIf {
                FeedProbe.mayProbe(it) && (ConnGuard.acctOf(it) == null || ConnGuard.spare(it))
            }
            val probe = backup?.let { u -> async { FeedProbe.answers(u, SportsStartupLogic.EARLY_MS) } }
            delay(SportsStartupLogic.EARLY_MS)
            if (probe != null) {
                val answered = withTimeoutOrNull(200L) { probe.await() } == true
                probe.cancel()
                if (SportsStartupLogic.leaveEarly(
                        SportsStartupLogic.earlyNoData(bytesAtOpen, StreamBytes.total.get()), answered,
                        readyOnce || player.playbackState == Player.STATE_READY, DeviceCaps.online(ctx)
                    ) && SportsStartupLogic.shouldTryNext(readyOnce, SportSession.owns(cur.itemId), SportSession.streams(cur.itemId).size)
                ) {
                    if (BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "sports early switch")
                    if (sportFailover()) return@LaunchedEffect
                }
            }
            delay(SportsStartupLogic.NO_DATA_MS - SportsStartupLogic.EARLY_MS)
            val noData = SportsStartupLogic.noData(bytesAtOpen, StreamBytes.total.get())
            if (!(noData && SportsStartupLogic.shouldTryNext(readyOnce, SportSession.owns(cur.itemId), SportSession.streams(cur.itemId).size))) {
                delay((startupDelay - SportsStartupLogic.NO_DATA_MS).coerceAtLeast(0L))
            }
            if (SportsStartupLogic.shouldTryNext(
                    readyOnce, SportSession.owns(cur.itemId), SportSession.streams(cur.itemId).size
                ) && player.playbackState != Player.STATE_READY && DeviceCaps.online(ctx)) {
                sportFailover()
            }
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            if (!cur.live) {
                // Every update redraws the player: with the controls hidden every 2 s is enough (skip intro, next episode)
                val p = player.currentPosition
                if (controls || kotlin.math.abs(p - pos) >= 1_900) pos = p
                // Intro fingerprint: where the sound heard since the last seek belongs (IntroTap)
                if (player.isPlaying) IntroTap.anchor(p)
                dur = player.duration.coerceAtLeast(0)
                if (controls) buffered = player.bufferedPosition
                // Some servers never report the end: move to the next episode myself shortly before the end
                if (!cur.live && cur.archive == null && hasNext && AppSettings.autoNext && !nextDismissed && dur > 0 && dur - pos in 0..700L && player.isPlaying) onEnded()
            }
            delay(500)
        }
    }
    LaunchedEffect(scrubStamp) {
        if (scrubTarget >= 0) {
            delay(450)
            val t = scrubTarget
            if (t >= 0) {
                player.seekTo(t); pos = t
                if (BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "seek to " + t / 1000 + "s")
            }
            scrubTarget = -1L
            turbo = 0
            if (resumeAfterScrub) { resumeAfterScrub = false; player.play() }
        }
    }
    LaunchedEffect(cur.itemId, cur.season, cur.episode, cur.url, hasDur, AppSettings.skipIntro, AppSettings.skipRecap) {
        if (cur.live || cur.archive != null || !hasDur || (!AppSettings.skipIntro && !AppSettings.skipRecap)) return@LaunchedEffect
        // Episode databases cannot establish that timings match a replacement cut.
        // The replacement can still use its own manual markers or a fresh audio match.
        if (cur.url != initialEpisodeSource) return@LaunchedEffect
        val item = cur
        // Direct episode lookup first, without waiting for IMDb-to-TMDB conversion.
        val imdb = item.itemId.removePrefix("stremio:").substringBefore(':')
        var found = if (StremioLogic.isImdb(imdb)) IntroDb.skipDb(imdb, item.season, item.episode, dur) else emptyList()
        if (found.isNotEmpty() && cur == item) segs = found + segs.filter { s -> found.none { it.label == s.label } }
        if (found.none { it.label.startsWith("Intro") }) {
            val tid = if (item.tmdbId > 0) item.tmdbId else if (StremioLogic.isImdb(imdb)) IntroDb.tmdbForImdb(imdb, item.season > 0) else 0
            val more = if (tid > 0) IntroDb.get(tid, item.season, item.episode, dur) else emptyList()
            found = found + more.filter { m -> found.none { it.label == m.label } }
        }
        if (cur.url != item.url || cur.itemId != item.itemId || cur.season != item.season || cur.episode != item.episode) return@LaunchedEffect
        // Never let late database results overwrite a known explicit episode marker.
        segs = found + segs.filter { s0 -> found.none { it.label == s0.label } }
        found.firstOrNull { it.label.startsWith("Intro") }?.let { IntroTap.known(it.start, it.end) }
        // A known intro teaches the show's intro length, so episodes without times jump right too
        if (cur.season > 0) found.firstOrNull { it.label.startsWith("Intro") }?.let { IntroLearn.saveIfNone(ctx, cur.itemId, it.end - it.start) }
    }
    // Intro by sound (IntroPrint): the first minutes of each episode are fingerprinted; when the show's intro is known
    // (two episodes heard, or database times), the theme is recognised while it plays and becomes an ordinary intro
    // section, so "Skip intro" shows by itself and OK lands where the theme ends
    DisposableEffect(cur.itemId, cur.season, cur.episode, cur.url) {
        val showId = cur.itemId
        val episodeNumber = cur.episode
        val seasonKey = cur.itemId + "|s" + cur.season
        onDispose {
            IntroTap.finish()?.let { (k, print, known) -> if (k == seasonKey) IntroPrints.finished(ctx, k, showId, episodeNumber, print, known) }
        }
    }
    LaunchedEffect(cur.itemId, cur.season, cur.episode, cur.url, hasDur, AppSettings.skipIntro) {
        if (cur.live || cur.archive != null || cur.season <= 0 || cur.episode <= 0 || !hasDur || !AppSettings.skipIntro) return@LaunchedEffect
        val request = cur
        val seasonKey = cur.itemId + "|s" + cur.season
        val win = IntroSkipLogic.window(dur)
        IntroTap.start(seasonKey, (win / IntroPrintLogic.HOP_MS).toInt())
        val tpl = withContext(Dispatchers.IO) { IntroPrints.template(ctx, seasonKey, cur.itemId) } ?: return@LaunchedEffect
        if (BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "intro template " + tpl.size / 10 + "s")
        while (player.currentPosition < win) {
            delay(1_000)
            if (segs.any { it.label.startsWith("Intro") }) return@LaunchedEffect
            val (from, recent) = IntroTap.recent(60) ?: continue
            val j = withContext(Dispatchers.Default) { IntroPrintLogic.locate(tpl, recent) } ?: continue
            if (cur != request) return@LaunchedEffect
            val now = player.currentPosition
            if (kotlin.math.abs((from + recent.size).toLong() * IntroPrintLogic.HOP_MS - now) > 5_000L) continue
            // A frame stands for the 0.5 s before it: the theme began about 0.5 s before its first frame
            val startMs = ((from - j).toLong() * IntroPrintLogic.HOP_MS - 500L).coerceAtLeast(0L)
            val endMs = (from - j + tpl.size).toLong() * IntroPrintLogic.HOP_MS
            SegLogic.clean(SegLogic.INTRO, startMs, endMs, dur)?.let { (a, b) ->
                if (!IntroSkipLogic.active(a, b, now, dur)) return@let
                segs = segs + Seg("Intro überspringen", a, b)
                IntroTap.known(a, b)
                if (BuildConfig.VERSION_NAME.endsWith("-test")) android.util.Log.i("FofPlay", "intro heard from " + a / 1000 + "s to " + b / 1000 + "s")
            }
            if (segs.any { it.label.startsWith("Intro") }) return@LaunchedEffect
        }
    }
    // Only a user-confirmed window for this exact episode may be used as a fallback.
    LaunchedEffect(manualIntroActive, AppSettings.autoSkipIntro) {
        if (manualIntroActive && AppSettings.autoSkipIntro) savedIntro?.let { if (IntroSkipLogic.active(it.startMs, it.endMs, player.currentPosition, player.duration)) player.seekTo(it.endMs) }
    }
    LaunchedEffect(manualRecapActive, AppSettings.autoSkipRecap) {
        if (manualRecapActive && AppSettings.autoSkipRecap) savedRecap?.let { if (IntroSkipLogic.active(it.startMs, it.endMs, player.currentPosition, player.duration)) player.seekTo(it.endMs) }
    }
    // Optional: skip the intro automatically
    LaunchedEffect(activeSeg, AppSettings.autoSkipIntro, AppSettings.autoSkipOutro) {
        val s = activeSeg
        if (s != null && AppSettings.autoSkipIntro && s.label.startsWith("Intro") && IntroSkipLogic.active(s.start, s.end, player.currentPosition, player.duration)) player.seekTo(s.end)
        // Credits start: go straight to the next episode (only if the credits time is known)
        if (s != null && AppSettings.autoSkipOutro && s.label.startsWith("Abspann") && hasNext && !nextDismissed && player.isPlaying) playEpisode(epList[epIdx + 1])
    }
    // A verified skip stays visible for the whole segment, not just its first ten seconds.
    val segVisible = activeSeg != null
    // Skip: credits = straight to the next episode (hardly anyone wants to watch seconds of credits afterwards).
    // Then close the menu and restore focus, otherwise you got stuck in the menu.
    fun skipSeg(sg: Seg) {
        if (!IntroSkipLogic.active(sg.start, sg.end, player.currentPosition, player.duration)) return
        controls = false
        if (sg.label.startsWith("Abspann") && hasNext) playEpisode(epList[epIdx + 1])
        else {
            // Keep playing after the jump (the release of OK used to reach the play/pause toggle and stopped the video)
            player.seekTo(sg.end); player.playWhenReady = true; player.play()
            scope.launch { delay(450); if (!player.playWhenReady || !player.isPlaying && player.playbackState == androidx.media3.common.Player.STATE_READY) player.play() }
        }
        runCatching { rootFocus.requestFocus() }
    }
    // Episode title (TMDB, otherwise name from the playlist) for the overlay and control bar
    var epName by remember(cur.itemId, cur.season, cur.episode) { mutableStateOf<String?>(null) }
    var epBanner by remember { mutableStateOf(false) }
    LaunchedEffect(cur.itemId, cur.season, cur.episode) {
        if (cur.live || (cur.season <= 0 && cur.episode <= 0)) return@LaunchedEffect
        epBanner = false
        var name: String? = null
        if (cur.tmdbId > 0) name = runCatching { MetaRepo.season(cur.tmdbId, cur.season, null).firstOrNull { it.num == cur.episode }?.name }.getOrNull()
        if (name.isNullOrBlank()) {
            val t = epList.firstOrNull { it.season == cur.season && it.num == cur.episode }?.title?.trim()
            name = t?.takeIf { it.isNotBlank() && !Regex("[Ss]\\d{1,3}\\s*[Ee]\\d{1,4}").containsMatchIn(it) && !it.equals(seriesItem?.title, true) }
        }
        epName = name
        epBanner = true
        delay(5000)
        epBanner = false
    }
    LaunchedEffect(cur.url) {
        epg = emptyList()
        val it = curItem
        if (cur.live && it != null) {
            while (true) { epg = Epg.now(it); delay(60_000) }
        }
    }
    // Hide the control bar after a configurable time without a key press. Every key press restarts the timer.
    LaunchedEffect(controls, panel, showChannels, showGuide, playing) {
        if (controls && panel == Panel.NONE && !showChannels && !showGuide && (playing || cur.live)) {
            snapshotFlow { interact }.collectLatest {
                delay(AppSettings.hideSec * 1000L)
                controls = false
            }
        }
    }
    LaunchedEffect(controls) { if (!controls) { lastPanel = Panel.NONE; focusSeek = false; ctrlLabel = "" } }
    LaunchedEffect(controls, panel, showChannels, showCats, showGuide) {
        delay(40)
        // Focus is tried up to 6 times: lists sometimes need a moment until the target is drawn.
        // Without focus the keys would go nowhere and the list seems "stuck".
        repeat(12) {
            val ok = runCatching {
                when {
                    panel != Panel.NONE -> panelFocus.requestFocus()
                    showGuide -> guideFocus.requestFocus()
                    showChannels && showCats -> catsFocus.requestFocus()
                    showChannels -> chanFocus.requestFocus()
                    // The button the panel came from may not be on the bar (opened from Settings or a remote key): first button then
                    controls -> runCatching { (if (lastPanel != Panel.NONE) btn.getValue(lastPanel) else if (focusSeek && !cur.live) seekFocus else firstFocus).requestFocus() }
                        .getOrDefault(false) || firstFocus.requestFocus()
                    else -> rootFocus.requestFocus()
                }
            }.getOrDefault(false)
            if (ok) return@LaunchedEffect
            delay(70)
        }
    }
    // Channel list and TV guide close themselves when no key is pressed for a while.
    LaunchedEffect(showChannels) {
        if (showChannels) snapshotFlow { interact }.collectLatest { delay(15_000); showChannels = false }
    }
    LaunchedEffect(showGuide) {
        if (showGuide) snapshotFlow { interact }.collectLatest { delay(180_000); showGuide = false }
    }
    LaunchedEffect(showChannels) { if (!showChannels) inHeader = false }
    LaunchedEffect(sleepAt) {
        if (sleepAt > 0L) {
            delay((sleepAt - System.currentTimeMillis()).coerceAtLeast(0L))
            if (sleepAt > 0L) {
                player.pause()
                sleepAt = 0L; sleepIdx = 0
                flash = Flash(PIcon.Pause, "Sleep-Timer")
            }
        }
    }
    // Distance to the live picture: for HLS from the player, otherwise as the sum of the pause time
    LaunchedEffect(cur.url, cur.live) {
        behindSec = 0L
        while (cur.live) {
            delay(1000)
            if (LiveTimeshift.active) { behindSec = LiveTimeshift.behindMs(player) / 1000; continue }
            val off = player.currentLiveOffset
            if (off != C.TIME_UNSET) behindSec = if (off > 3000) off / 1000 else 0L
            else if (!player.playWhenReady && player.playbackState == Player.STATE_READY) behindSec++
        }
    }
    LaunchedEffect(cur.itemId, cur.url) { audioFixTries = 0 }
    LaunchedEffect(cur.itemId, cur.season, cur.episode) {
        triedUrls.clear()
        stremioTried = false
        applyTrackPrefs()
    }
    LaunchedEffect(notice) { if (notice != null) { delay(5000); notice = null } }
    LaunchedEffect(digitBuf) {
        if (digitBuf.isNotEmpty()) { delay(1800); commitDigits() }
    }
    LaunchedEffect(flash) { if (flash != null) { delay(900); flash = null } }
    webChoice?.let { url ->
        fun closeAlternative() {
            webChoice = null
            if (resumeNative) player.play()
        }
        WebPlayerScreen(url, title = if (cur.live) null else NowSources.want?.title,
            onSources = { closeAlternative() }, onNext = { val urls = alternatives.values.toList(); if (urls.isNotEmpty()) webChoice = urls[(urls.indexOf(url) + 1) % urls.size] }, onClose = { closeAlternative() })
    }
    if (srcPanel && webChoice == null) {
        val w = NowSources.want
        if (w == null) srcPanel = false
        else PlayerSourcePicker(
            remember(srcFill, NowSources.currentKey) { Stremio.rank(NowSources.list, w, NowSources.contentId) }, w, NowSources.contentId, NowSources.currentKey, srcBusy,
            web = alternatives, onWeb = { openAlternative(it) },
            onPick = { s -> srcPanel = false; if (s.key != NowSources.currentKey) playSource(s, "Switching to " + s.addon, revert = true) },
            onWrong = { srcPanel = false; wrongContent() },
            onRetry = { srcPanel = false; retries = 0; pError = false; msg = null; player.prepare(); player.play() },
            onClose = { srcPanel = false }
        )
    }
    if (webChoice == null) streamPick?.let { (title, list) ->
        GameStreamPicker(title, list, cur.itemId, onWeb = { openAlternative(it) }, onPick = { ch ->
            streamPick = null
            if (ch.id != cur.itemId) {
                SportSession.attach(cur.itemId, list)
                SportSession.choose(ch)
                switchTo(ch, if (SportSession.owns(ch.id)) SportSession.zapList() else zapSrc)
            }
        }, onWrongGame = {
            streamPick = null
            val next = SportSession.next(cur.itemId)
            val here = curItem
            if (next != null) {
                notice = "Wrong game reported. Trying another matchup source."
                switchTo(next, SportSession.zapList())
            } else if (SportSession.game(cur.itemId) == null && here != null && cur.live) {
                // Not tied to a game yet: find this channel's live game and go to a feed sure to show it
                notice = "Wrong game reported. Finding the game…"
                val request = cur
                scope.launch {
                    val found = kotlinx.coroutines.withTimeoutOrNull(15_000) { alignToGame(here) }
                    if (cur != request) return@launch
                    val best = found?.streams?.firstOrNull { it.id != here.id && it.id in found.sure }
                    if (found != null && best != null) {
                        SportSession.start(found.game, listOf(best) + found.streams.filter { it.id != best.id }, liveAll)
                        notice = "Switched to a feed of the game."
                        switchTo(best, SportSession.zapList())
                    } else {
                        controls = true
                        notice = "No other matched streams for this game."
                    }
                }
            } else {
                player.pause()
                controls = true
                notice = "No other matched streams for this game."
            }
        }, onClose = { streamPick = null }, loading = streamLoading)
    }
    multiStart?.let { ms ->
        MultiViewScreen(liveAll, start = ms, onExit = { sel ->
            multiStart = null
            // Leaving Multiview: the game with the sound keeps playing here
            if (sel != null && sel.id != cur.itemId) switchTo(sel, if (SportSession.owns(sel.id)) SportSession.zapList() else zapSrc)
            else { player.prepare(); player.play() }
        })
    }
    // Sports overlays (score bug, ticker) step aside while menus are open; gone when the player closes
    SideEffect { SportSession.busy = controls || panel != Panel.NONE || showChannels || showGuide }
    DisposableEffect(Unit) { onDispose { SportSession.watching = null; SportSession.busy = false; Marathon.stop() } }

    LaunchedEffect(info) { if (info != null) { delay(6000); info = null } }
    LaunchedEffect(bannerTick) { if (bannerTick > 0 && !controls) { banner = true; delay(4000); banner = false } }
    LaunchedEffect(miniTick) { if (miniTick > 0) { delay(1800); miniBar = false } }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { e ->
                interact = System.currentTimeMillis()
                // Handle back ourselves: otherwise Compose first only removes the focus and the menu stays open
                if (e.key == Key.Back) {
                    if (e.type == KeyEventType.KeyUp) handleBack()
                    true
                } else false
            }
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                // Retry / Change source buttons are shown: the remote moves between them
                // A dead live channel's message: Up/Down still change channels
                val k0 = e.key
                if (failed && cur.live && cur.archive == null && (k0 == Key.DirectionUp || k0 == Key.DirectionDown || k0 == Key.ChannelUp || k0 == Key.ChannelDown)) {
                    failed = false; msg = null
                    zap(if (k0 == Key.DirectionUp || k0 == Key.ChannelUp) -1 else 1)
                    return@onKeyEvent true
                }
                if (failed || partyPanel) return@onKeyEvent false
                val k = e.key
                if (e.nativeKeyEvent.repeatCount > 0) {
                    if ((k == Key.DirectionLeft || k == Key.DirectionRight) && !cur.live && !controls && panel == Panel.NONE && !showChannels && !showGuide) {
                        repeatSeek(if (k == Key.DirectionRight) 1 else -1)
                    }
                    return@onKeyEvent (k == Key.DirectionLeft || k == Key.DirectionRight)
                }
                // Boomer mode: only left/right (switch channel); everything else does nothing, no menu opens
                if (Boomer.enabled && cur.live && cur.archive == null) {
                    when (k) {
                        Key.DirectionLeft, Key.MediaPrevious -> zap(-1)
                        Key.DirectionRight, Key.MediaNext -> zap(1)
                        else -> {}
                    }
                    return@onKeyEvent true
                }
                when {
                    k == Key.MediaPlayPause || k == Key.Spacebar -> { togglePlay(); true }
                    k == Key.MediaPlay -> { player.play(); true }
                    k == Key.MediaPause -> { player.pause(); true }
                    k == Key.MediaFastForward && !cur.live -> { stepSeek(1); true }
                    k == Key.MediaRewind && !cur.live -> { stepSeek(-1); true }
                    // Live with buffer: seek keys jump within the buffer (not beyond the live picture)
                    // Live TV without a buffer: Rewind jumps back to the previous channel
                    k == Key.MediaRewind && cur.live && cur.archive == null && !LiveTimeshift.active && lastChId != null -> { lastChannel(); true }
                    k == Key.MediaRewind && cur.live && LiveTimeshift.active -> { LiveTimeshift.seekBy(player, -step); flash = Flash(PIcon.Replay, "−" + step / 1000 + " s"); true }
                    k == Key.MediaFastForward && cur.live && LiveTimeshift.active -> { LiveTimeshift.seekBy(player, step); flash = Flash(PIcon.Forward, "+" + step / 1000 + " s"); true }
                    // Fast-forward on live TV (nothing to skip): open Multiview with this channel as tile 1
                    k == Key.MediaFastForward && cur.live && cur.archive == null -> {
                        curItem?.let { ci -> second = null; controls = false; player.stop(); multiStart = listOf(ci) }; true
                    }
                    k == Key.MediaNext && cur.live -> { zap(1); true }
                    k == Key.MediaPrevious && cur.live -> { zap(-1); true }
                    k == Key.MediaNext && cur.archive != null -> { val ch = curItem; val nx = archNext; if (ch != null && nx != null) playArchive(ch, nx) else backToLive(); true }
                    k == Key.MediaPrevious && cur.archive != null -> { val ch = curItem; val pv = archPrev; if (ch != null && pv != null) playArchive(ch, pv); true }
                    k == Key.MediaNext && Marathon.owns(cur.itemId) -> { marathonNext(); true }
                    k == Key.MediaNext && !cur.live && hasNext -> { playEpisode(epList[epIdx + 1]); true }
                    k == Key.MediaPrevious && !cur.live && hasPrev -> { playEpisode(epList[epIdx - 1]); true }
                    cur.live && panel == Panel.NONE && !showChannels && !showGuide && digitOf(k) >= 0 -> {
                        val d = digitOf(k)
                        if (digitBuf.isEmpty() && d == 0) lastChannel()
                        else if (digitBuf.length < 4) { digitBuf += d }
                        true
                    }
                    !cur.live && !controls && panel == Panel.NONE && !showChannels && !showGuide && digitOf(k) >= 0 && player.duration > 0 -> {
                        // Digit key jumps to 0–90 % of the movie
                        val n = digitOf(k)
                        player.seekTo(player.duration * n / 10)
                        flash = Flash(null, (n * 10).toString() + " %")
                        ping()
                        true
                    }
                    cur.live && digitBuf.isNotEmpty() && (k == Key.DirectionCenter || k == Key.Enter) -> { commitDigits(); true }
                    // Close-game popup: OK switches to that game
                    (k == Key.DirectionCenter || k == Key.Enter) && !controls && panel == Panel.NONE && !showChannels && !showGuide &&
                        SportAlerts.current?.game != null -> {
                        val g = SportAlerts.current?.game
                        SportAlerts.current = null
                        val ch = g?.let { SportSession.channelOf(it) } ?: g?.let { SportWatch.channels(it, liveAll).firstOrNull() }
                        if (ch != null) { SportSession.switchedAt = System.currentTimeMillis(); switchTo(ch, if (SportSession.owns(ch.id)) SportSession.zapList() else zapSrc) }
                        true
                    }
                    controls || panel != Panel.NONE || showChannels || showGuide -> false
                    else -> when (k) {
                        Key.DirectionLeft -> { if (cur.live) openChannels() else stepSeek(-1); true }
                        Key.DirectionRight -> { if (cur.live) { controls = false; showGuide = true } else stepSeek(1); true }
                        Key.DirectionCenter, Key.Enter -> {
                            val seg = activeSeg
                            if (seg != null && segVisible) { skipSeg(seg); true }
                            else if (showNextCard) { playEpisode(epList[epIdx + 1]); true }
                            else if (manualIntroActive && savedIntro != null) {
                                player.seekTo(savedIntro.endMs); player.playWhenReady = true; player.play(); true
                            }
                            else if (manualRecapActive && savedRecap != null) {
                                player.seekTo(savedRecap.endMs); player.playWhenReady = true; player.play(); true
                            }
                            else if (cur.live) { controls = true; true }
                            // Like YouTube, Netflix & co.: during/shortly after seeking, OK confirms the target position and keeps playing
                            // instead of pausing (that happened because one wants to "confirm" the seek).
                            else if (scrubTarget >= 0) {
                                val t = scrubTarget
                                player.seekTo(t); pos = t
                                scrubTarget = -1L; turbo = 0; resumeAfterScrub = false
                                player.play()
                                true
                            }
                            else if (System.currentTimeMillis() - lastStepT < 1500L) {
                                if (!player.isPlaying) player.play()
                                true
                            }
                            else {
                                val was = player.isPlaying
                                togglePlay()
                                flash = Flash(if (was) PIcon.Pause else PIcon.Play, null)
                                if (was) { focusSeek = false; controls = true }
                                true
                            }
                        }
                        Key.DirectionUp -> { if (cur.live) zap(-1) else { focusSeek = true; controls = true }; true }
                        Key.DirectionDown -> { if (cur.live) zap(1) else { focusSeek = false; controls = true }; true }
                        Key.Menu -> { focusSeek = false; controls = true; true }
                        else -> false
                    }
                }
            }
            .focusable()
    ) {
        // ---------------------------------------------------------------- Video
        // Aspect ratio (in the shrunken guide picture always "Fit"). Zoom: picture area larger than the screen, centered;
        // 4:3: area in 4:3 aspect ratio, centered.
        val am = if (showGuide) 0 else aspect
        val videoMod = if (showGuide) Modifier.align(Alignment.TopStart).padding(top = 20.dp, start = 24.dp).size(width = 400.dp, height = 225.dp).clip(RoundedCornerShape(4.dp))
        else when (am) {
            3, 4 -> {
                val z = if (am == 3) 1.15f else 1.33f
                Modifier.fillMaxSize().layout { m, c ->
                    val w = (c.maxWidth * z).toInt(); val hh = (c.maxHeight * z).toInt()
                    val pl = m.measure(androidx.compose.ui.unit.Constraints.fixed(w, hh))
                    layout(c.maxWidth, c.maxHeight) { pl.place((c.maxWidth - w) / 2, (c.maxHeight - hh) / 2) }
                }
            }
            5 -> Modifier.align(Alignment.Center).fillMaxHeight().aspectRatio(4f / 3f)
            else -> Modifier.fillMaxSize()
        }
        // Subtitles sit above the control bar while it shows (they ran into the buttons): bar height over screen height
        val screenH = LocalConfiguration.current.screenHeightDp
        val subLift = remember(screenH) { (PT.MarginY.value + 214f) / screenH.coerceAtLeast(300) }
        val subPad = remember { floatArrayOf(-1f) }
        AndroidView(
            factory = { c ->
                // From fof_player_view.xml: no controller placeholder, so the hidden PlayerControlView is not built
                // (2.7-3.0 s freezes on Fire TV when the player opened). No controls, no buffering spinner, and the last
                // picture stays while the stream reopens at the same spot (adding or timing subtitles), as before.
                (android.view.LayoutInflater.from(c).inflate(R.layout.fof_player_view, android.widget.FrameLayout(c), false) as PlayerView).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setKeepContentOnPlayerReset(true)
                    this.player = player
                    // The app's own subtitle layer (online subtitles with their timing), same place and style as the player's
                    val layer = SubtitleView(c).apply { tag = SUB_LAYER_TAG; visibility = android.view.View.GONE }
                    addView(layer, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
                    subViews[0] = subtitleView; subViews[1] = layer
                }
            },
            update = { v ->
                // apply only if something really changed (saves work on every redraw)
                val styleKey = "$am|${AppSettings.subSize}|${AppSettings.subColor}|${AppSettings.subBg}|${AppSettings.subEdge}"
                if (v.tag != styleKey) {
                    v.tag = styleKey
                    v.resizeMode = when (am) {
                        1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        2, 5 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                    applyStyle(v)
                }
                val lift = if (controls && !cur.live && panel == Panel.NONE && !showGuide) subLift.coerceIn(0.08f, 0.6f)
                    else SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION
                if (subPad[0] != lift) { subPad[0] = lift; v.subtitleView?.setBottomPaddingFraction(lift); subViews[1]?.setBottomPaddingFraction(lift) }
            },
            modifier = if (dualSplit) Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(0.5f) else videoMod
        )
        if (liveSports && scoreDlg) ScoreOverlayDialog { scoreDlg = false }
        // The small score box in the bottom right is gone (the game switcher shows the scores)
        second?.let { s2 ->
            SecondStream(
                s2, dualSplit, audioOnSecond,
                if (dualSplit) Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.5f)
                else pipModifier()
            )
        }
        // Phone/tablet (round 20): tap shows or hides the control bar, double-tap left/right seeks,
        // double-tap in the middle pauses. No effect on the TV (no touch).
        Box(
            Modifier.fillMaxSize().pointerInput(cur.live) {
                detectTapGestures(
                    onTap = {
                        interact = System.currentTimeMillis()
                        if (!Boomer.enabled && panel == Panel.NONE && !showChannels && !showGuide) controls = !controls
                    },
                    onDoubleTap = { o ->
                        interact = System.currentTimeMillis()
                        val third = size.width / 3f
                        val dir = if (o.x < third) -1 else if (o.x > third * 2) 1 else 0
                        when {
                            Boomer.enabled -> { if (dir != 0 && cur.live) zap(dir) }
                            dir == 0 -> togglePlay()
                            !cur.live -> stepSeek(dir)
                            LiveTimeshift.active -> { LiveTimeshift.seekBy(player, dir * step); flash = Flash(if (dir < 0) PIcon.Replay else PIcon.Forward, (if (dir < 0) "−" else "+") + step / 1000 + " s") }
                            else -> zap(dir)
                        }
                    }
                )
            }
        )

        // ---------------------------------------------------------------- Watch Together
        WatchPartyOverlay(Modifier.align(Alignment.BottomStart))
        WatchPartyCountdown(Modifier.align(Alignment.Center))
        if (!cur.live) RecapCard(seriesItem, cur.itemId, cur.season, cur.episode, Modifier.align(Alignment.BottomStart))
        if (partyPanel) WatchPartyPanel(Modifier.align(Alignment.CenterEnd), title = cur.title, start = {
            WatchParty.start(ctx, cur.itemId, cur.title, if (cur.live) Kind.LIVE else if (cur.season > 0 || cur.episode > 0) Kind.SERIES else Kind.MOVIE,
                cur.season, cur.episode, cur.live && cur.archive == null, WatchParty.posOf(player, cur.live && cur.archive == null), player.isPlaying)
        }, startTogether = { WatchParty.startTogether(ctx, player.currentPosition) }, rewind = { WatchParty.rewind(player) },
            askReady = { WatchParty.askReady(ctx) }) { partyPanel = false }
        WatchPartyReady(Modifier.align(Alignment.Center))
        WatchPartyInviteToast(Modifier.align(Alignment.TopCenter))
        WatchPartyAskCard(Modifier.align(Alignment.BottomEnd)) {
            WatchParty.start(ctx, cur.itemId, cur.title, if (cur.live) Kind.LIVE else if (cur.season > 0 || cur.episode > 0) Kind.SERIES else Kind.MOVIE,
                cur.season, cur.episode, cur.live && cur.archive == null, WatchParty.posOf(player, cur.live && cur.archive == null), player.isPlaying)
        }

        // ---------------------------------------------------------------- Messages
        // Until the first picture of a movie/episode started from Play: the title's picture stays (no black player,
        // no spinner, no empty progress bar); the hand-over to the video fades
        val coverOn = !readyOnce && !cur.live && msg == null && StartCover.owns(cur.itemId, cur.title)
        val coverA by androidx.compose.animation.core.animateFloatAsState(if (coverOn) 1f else 0f,
            androidx.compose.animation.core.tween(if (Lite.on) 180 else 320), label = "cover")
        if (coverA > 0.01f) StartCover.View(Modifier.fillMaxSize().graphicsLayer { alpha = coverA }, notice?.takeIf { it.startsWith("Trying") || it.startsWith("Reported") } ?: "Starting")
        // The line only after 600 ms of buffering: live channels rebuffer for a moment again and again, and the line's
        // endless animation then kept the player drawing every frame for hours (#80/#89: 50 fps, LoadLine in the samples)
        var lineOn by remember { mutableStateOf(false) }
        LaunchedEffect(buffering) { lineOn = false; if (buffering) { delay(600); lineOn = true } }
        if (buffering && lineOn && msg == null && !showGuide && !coverOn) {
            LoadLine(Modifier.align(Alignment.Center))
        }
        msg?.takeIf { !Boomer.enabled }?.let { m ->
            Column(
                Modifier.align(Alignment.Center).widthIn(max = 760.dp).glass(RoundedCornerShape(DS.RadiusM), 2)
                    .padding(horizontal = 28.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(m, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                if (failed) {
                    val retryFocus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { delay(100); runCatching { retryFocus.requestFocus() } }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        // Same title, same source, same spot
                        PillButton("Retry", Modifier.focusRequester(retryFocus), light = true, raw = true) {
                            failed = false; msg = null; retries = 0; netTries = 0; netWaitStart[0] = 0L; pError = false
                            liveRecovery.reset()
                            SportSession.retry(cur.itemId)
                            triedUrls.clear()
                            player.playWhenReady = true
                            if (cur.live && cur.archive == null) LiveTimeshift.reconnect(player) else player.prepare()
                        }
                        // Other sources of exactly this movie/episode (addon streams or the playlist's other qualities)
                        val game = SportSession.game(cur.itemId)
                        val gameSources = SportSession.streams(cur.itemId)
                        if (game != null || gameSources.any { it.id != cur.itemId } || addonContent || currentAlts().size > 1) {
                            PillButton("Change source", raw = true) {
                                if (game == null) { failed = false; msg = null }
                                when {
                                    game != null -> {
                                        val matchup = game.title.ifBlank { "${game.away.name} vs ${game.home.name}" }
                                        controls = false
                                        val request = cur
                                        streamPick = matchup to gameSources
                                        streamLoading = true
                                        scope.launch {
                                            try {
                                                val all = withContext(Dispatchers.Default) { SportWatch.pickerChannels(game, liveAll) }
                                                if (cur == request && streamPick != null) {
                                                    streamPick = matchup to (gameSources + all).distinctBy { it.url }
                                                }
                                            } finally {
                                                streamLoading = false
                                            }
                                        }
                                    }
                                    addonContent -> { controls = false; srcPanel = true }
                                    else -> openPanel(Panel.QUALITY)
                                }
                            }
                        }
                    }
                }
            }
        }
        flash?.let { fl ->
            if (fl.icon != null) {
                Box(
                    Modifier.align(Alignment.Center).size(96.dp).clip(CircleShape).background(Color(0x99000000)),
                    contentAlignment = Alignment.Center
                ) { PlayerIcon(fl.icon, Color.White, size = 44.dp) }
            }
            if (fl.text != null) {
                Text(
                    fl.text, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(DS.RadiusM)).background(Color(0x99000000))
                        .padding(horizontal = 24.dp, vertical = 12.dp)
                )
            }
        }
        if (!cur.live) {
            ScrubCard({ scrubTarget }, { scrubStart }, { turbo }, { dur }, Modifier.align(Alignment.Center))
        }
        if (AppSettings.showInfo && !showGuide && !cur.live && !controls) {
            info?.let {
                Text(
                    it, color = Color(0xD9FFFFFF), fontSize = 13.sp, fontWeight = FontWeight.Medium, style = TNUM,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = PT.MarginX, top = PT.MarginY)
                        .clip(RoundedCornerShape(DS.RadiusS)).background(Color(0x80000000)).padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        // Episode title when an episode starts
        if (epBanner && !controls && panel == Panel.NONE && !showGuide && !cur.live) {
            Column(
                Modifier.align(Alignment.TopStart).padding(start = PT.MarginX, top = PT.MarginY)
                    .clip(RoundedCornerShape(DS.RadiusS)).background(Color(0x80000000)).padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text("Season " + cur.season + " · Episode " + cur.episode, color = Color(0xB3FFFFFF), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                epName?.let { Text(it, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, raw = true) }
            }
        }

        // Mini timeline while seeking (when the control bar is not visible)
        if (!controls && !cur.live) {
            MiniSeekDock({ (miniBar || scrubTarget >= 0) && dur > 0 }, posNow, durNow, bufNow, segsNow)
        }

        notice?.takeIf { !Boomer.enabled }?.let { n ->
            Text(
                n, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = PT.MarginY + 48.dp)
                    .clip(RoundedCornerShape(DS.RadiusS)).background(Color(0xCC1F2937)).padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }
        if (awakeWarn) {
            Text(
                "Unable to keep the screen awake — the screensaver may start.",
                color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = PT.MarginY)
                    .clip(RoundedCornerShape(DS.RadiusS)).background(Color(0xCC8B1A1A)).padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }

        if (digitBuf.isNotEmpty()) {
            Text(
                digitBuf, color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = PT.MarginY, end = PT.MarginX)
                    .clip(RoundedCornerShape(DS.RadiusM)).background(Color(0xCC000000)).padding(horizontal = 28.dp, vertical = 12.dp)
            )
        }

        // Short channel banner when switching
        if (banner && cur.live && !Boomer.enabled && !controls && !showChannels && !showGuide) {
            LiveBanner(curItem, cur.title, if (curIdx >= 0) curIdx + 1 else 0, epg, Modifier.align(Alignment.BottomStart))
        }
        if (Boomer.enabled) BoomerPlayerOverlay(cur.title, bannerTick, boomerFail) { onBack() }

        if (panel == Panel.SUBSTYLE) {
            val fg = Color(SubStyle.COLORS[AppSettings.subColor].second.toInt())
            val bg = Color(SubStyle.BGS[AppSettings.subBg].second.toInt())
            Text(
                "This is how your subtitles will appear", color = fg, fontSize = (22 * SubStyle.SIZES[AppSettings.subSize].second).sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 90.dp, end = 480.dp).background(bg).padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        if (AppSettings.clockOn && !controls && panel == Panel.NONE) PClock()
        if (techOn) PTechOverlay(player)

        // ---------------------------------------------------------------- Skip & next episode
        val seg0 = activeSeg?.takeIf { segVisible || controls }
        if ((seg0 != null || manualIntroActive || manualRecapActive || showNextCard) && panel == Panel.NONE && !showChannels && !showGuide) {
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = PT.MarginX, bottom = if (controls) 236.dp else 84.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Only ONE button: credits marker and "Next episode" show the same thing and are merged
                val outro = seg0 != null && seg0.label.startsWith("Abspann") && hasNext
                if (seg0 != null && !outro) PSkipPill(Lang.tr(seg0.label) + (if (!controls) "  (OK)" else "")) { skipSeg(seg0) }
                else if (manualIntroActive && savedIntro != null) PSkipPill("Skip Intro" + (if (!controls) "  (OK)" else "")) {
                    player.seekTo(savedIntro.endMs); player.playWhenReady = true; player.play()
                }
                else if (manualRecapActive && savedRecap != null) PSkipPill("Skip Recap" + (if (!controls) "  (OK)" else "")) {
                    player.seekTo(savedRecap.endMs); player.playWhenReady = true; player.play()
                }
                // No intro times known: early in an episode the bar opens on this button (Down, then OK); when the bar
                // opened because OK paused, Play keeps the focus so the next OK resumes
                if (outro || (showNextCard && hasNext && !controls)) {
                    NextPill({ (dur - pos).coerceAtLeast(0L) }, AppSettings.autoNext, !controls) { playEpisode(epList[epIdx + 1]) }
                }
            }
        }

        if (postPlay) PostPlay(seriesItem ?: curItem ?: CatalogItems.get(cur.itemId), seriesItem?.title ?: cur.title,
            onOpen = { OpenTitle.req = it; onBack() }, onClose = { onBack() })
        stillAsk?.let { nx -> StillWatching(seriesItem?.title ?: cur.title, nx,
            onContinue = { stillAsk = null; interact = System.currentTimeMillis(); playEpisode(nx) },
            onStop = { stillAsk = null; onBack() }) }

        // ---------------------------------------------------------------- Control bar
        AnimatedVisibility(
            // No control bar under the TV guide: otherwise focus could slip from the guide into this menu
            // Hidden behind the Audio & Subtitles panel (nothing shows through it)
            // and behind the Episodes strip along the bottom
            visible = controls && !showGuide && panel !in setOf(Panel.TRACKS, Panel.SUBSYNC, Panel.ONLINESUBS, Panel.SUBSTYLE, Panel.EPISODES),
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(120))
        ) {
            Box(Modifier.fillMaxSize()) {
                // Dimming at the top and bottom
                Box(
                    Modifier.fillMaxWidth().height(200.dp).align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(PT.ScrimTop, Color.Transparent)))
                )
                Box(
                    Modifier.fillMaxWidth().height(320.dp).align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color(0x85000000), 1f to PT.ScrimBottom))
                )

                val playingGame = if (cur.live) SportSession.game(cur.itemId) else null
                if (playingGame != null) {
                    Column(Modifier.align(Alignment.TopStart).padding(start = PT.MarginX, top = PT.MarginY).fillMaxWidth(.72f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(if (playingGame.solo) playingGame.title else playingGame.away.short.ifBlank { playingGame.away.name } + " vs " + playingGame.home.short.ifBlank { playingGame.home.name },
                            color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, raw = true)
                        Text(listOf(playingGame.league, curItem?.title ?: cur.title).filter { it.isNotBlank() }.joinToString("  ·  "),
                            color = Color(0xDEFFFFFF), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, raw = true)
                    }
                }
                // Title and episode
                // line ("S4 · E10 · Episode name"), no eyebrow and no boxed chips
                if (!cur.live) {
                    val baseTitle = if (cur.season > 0 && cur.episode > 0) cur.title.substringBeforeLast(" S" + cur.season + "E" + cur.episode) else cur.title
                    Column(
                        Modifier.align(Alignment.TopStart).padding(start = PT.MarginX, top = PT.MarginY, end = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(baseTitle, color = Color.White, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, raw = cur.archive != null)
                        cur.archive?.let { a ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                PChip("Catch-up", icon = AIcon.Catchup, raw = true)
                                PChip(a.chTitle, raw = true)
                                PChip(dayLabel(a.prog.start) + "  " + hhmm(a.prog.start) + "–" + hhmm(a.prog.end), raw = true)
                            }
                        }
                        if (cur.season > 0 && cur.episode > 0) {
                            Text(
                                listOfNotNull("S" + cur.season + " · E" + cur.episode, epName).joinToString("  ·  "),
                                color = Color(0xD9FFFFFF), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, raw = true
                            )
                        }
                    }
                }

                // Badges top right
                Row(
                    Modifier.align(Alignment.TopEnd).padding(end = PT.MarginX, top = PT.MarginY),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    if (cur.live && Recorder.isRecording(cur.itemId)) PChip("● REC", raw = true)
                    if (cur.live) PLiveChip(behindSec = behindSec)
                    else if (badges.isNotEmpty()) Text(badges.take(2).joinToString("  ·  "), color = PT.T2, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.5.sp, maxLines = 1, raw = true)
                }

                val setLabel: (String) -> Unit = { ctrlLabel = it }

                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(start = PT.MarginX, end = PT.MarginX, bottom = PT.MarginY)
                ) {
                    if (cur.live) {
                        if (playingGame == null)
                        LiveInfoBlock(curItem, cur.title, if (curIdx >= 0) curIdx + 1 else 0, epg)
                        Spacer(Modifier.height(20.dp))
                        val fav = Library.isFav(cur.itemId)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()).onPreviewKeyEvent { e ->
                                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) { controls = false; true } else false
                            },
                            horizontalArrangement = Arrangement.spacedBy(PT.BtnGap), verticalAlignment = Alignment.CenterVertically
                        ) {
                            PRoundButton(Modifier.focusRequester(liveFirst), label = "Channels", onLabel = setLabel, onClick = { openChannels() }) {
                                PlayerIcon(PIcon.Channels, it)
                            }
                            PRoundButton(label = "TV Guide", onLabel = setLabel, onClick = { controls = false; showGuide = true }) {
                                PlayerIcon(PIcon.Guide, it)
                            }
                            // Only when behind live (otherwise it does nothing and just crowds the bar)
                            if (LiveTimeshift.active || behindSec > 0L) PRoundButton(label = "Return to live", onLabel = setLabel, onClick = {
                                if (LiveTimeshift.active) LiveTimeshift.goLive(player)
                                else if (player.isCurrentMediaItemSeekable) player.seekToDefaultPosition()
                                else { player.stop(); player.prepare() }
                                player.play()
                                behindSec = 0L
                                controls = false
                                flash = Flash(PIcon.Play, "LIVE")
                            }) {
                                PlayerIcon(PIcon.Play, it)
                            }
                            // Live buffer: 30 s back (the remote's seek keys jump by the step size)
                            if (LiveTimeshift.active) {
                                PRoundButton(label = "Rewind 30 seconds", onLabel = setLabel, onClick = {
                                    LiveTimeshift.seekBy(player, -30_000L); flash = Flash(PIcon.Replay, "−30 s")
                                }) { PlayerIcon(PIcon.Replay, it) }
                            }
                            // Recording of the running show (from the buffer, without a second connection)
                            if (cur.archive == null && TapLogic.tappable(resolvedUrl.ifEmpty { cur.url })) {
                                val recOn = Recorder.isRecording(cur.itemId)
                                PRoundButton(label = if (recOn) "Aufnahme beenden" else "Aufnehmen", onLabel = setLabel, onClick = {
                                    val ch = curItem
                                    if (ch == null) flash = Flash(null, "Unknown channel")
                                    else if (recOn) { Recorder.stopFor(ctx, ch.id); flash = Flash(null, "Aufnahme beendet") }
                                    else {
                                        val ok = LiveTimeshift.active || LiveTimeshift.start(ctx, player, resolvedUrl.ifEmpty { cur.url })
                                        val t = LiveTimeshift.tap
                                        val r = if (ok && t != null) Recorder.start(ctx, ch, Epg.current(epg), t) else null
                                        flash = Flash(null, if (r != null) "Aufnahme gestartet" else "Zu wenig freier Speicher")
                                    }
                                }) { c -> Box(Modifier.size(20.dp).clip(CircleShape).background(if (recOn) Color(0xFFFF3B30) else c)) }
                            }
                            if (Catchup.has(curItem)) {
                                PRoundButton(label = "Start from beginning", onLabel = setLabel, onClick = {
                                    val ch = curItem
                                    val e = Epg.current(epg)
                                    if (ch != null && e != null) playArchive(ch, e) else flash = Flash(null, "Program information unavailable")
                                }) { AppIcon(AIcon.Catchup, it, size = 26.dp) }
                                PRoundButton(Modifier.focusRequester(btn.getValue(Panel.ARCHIVE)), label = "Archiv: verpasste Sendungen", onLabel = setLabel, onClick = { openPanel(Panel.ARCHIVE) }) {
                                    AppIcon(AIcon.History, it, size = 26.dp)
                                }
                            }
                            // With own channel lists: choose where to (favorites or an own list); otherwise toggle favorite directly
                            Box {
                                var favMenu by remember { mutableStateOf(false) }
                                PRoundButton(
                                    label = if (ChannelLists.lists.isNotEmpty()) "Favoriten & Listen" else if (fav) "Remove from Favorites" else "Add to Favorites", onLabel = setLabel,
                                    onClick = { if (ChannelLists.lists.isNotEmpty() && curItem != null) favMenu = true else Library.toggleFav(ctx, cur.itemId) }
                                ) { c -> PlayerIcon(if (fav) PIcon.StarOn else PIcon.StarOff, if (fav && c == Color.White) PT.Gold else c) }
                                val ci = curItem
                                if (favMenu && ci != null) ChannelMenu(ci, null, null) { favMenu = false }
                            }
                            PRoundButton(Modifier.focusRequester(btn.getValue(Panel.TRACKS)), label = "Audio & Subtitles", onLabel = setLabel, onClick = { openPanel(Panel.TRACKS) }) {
                                PlayerIcon(PIcon.AudioSubs, it)
                            }
                            // Picture format, second picture, quality, score overlay and "open externally" live in Settings:
                            // the bar keeps what is used while watching
                            // Same game on another channel: every stream found for the game being watched (only while games are live)
                            if (cur.live && cur.archive == null && (SportSession.owns(cur.itemId) || SportFeed.latest.values.any { it.state == 1 })) PRoundButton(label = "Sources", onLabel = setLabel, onClick = {
                                val here = curItem
                                fun nameOf(x: SportData.Game?) = x?.let { if (it.solo || it.away.name.isBlank()) it.title else it.away.name + " vs " + it.home.name } ?: here?.title ?: "This game"
                                // Open at once with what is known for the game (found when it started); the rest comes in below
                                var list = SportSession.streams(cur.itemId).ifEmpty { listOfNotNull(here) }
                                var g = SportSession.game(cur.itemId)
                                if (list.isEmpty()) { notice = "No matched streams found for this game"; return@PRoundButton }
                                controls = false
                                streamPick = nameOf(g) to list
                                streamLoading = true
                                scope.launch {
                                    kotlinx.coroutines.withTimeoutOrNull(20_000) {
                                        if (g == null && here != null) {
                                            // Not started from a game (e.g. the provider's team channel): find the live game this
                                            // channel belongs to by its team, then list every stream of that game, sure ones first
                                            val found = alignToGame(here)
                                            if (found != null) {
                                                g = found.game
                                                list = found.streams.filter { it.id in found.sure } + here + found.streams.filter { it.id !in found.sure }
                                                list = list.distinctBy { it.id }
                                                SportSession.start(found.game, listOf(here) + list.filter { it.id != here.id }, liveAll)
                                                if (streamPick != null) streamPick = nameOf(g) to list
                                            }
                                        } else if (SportFresh.stale()) kotlinx.coroutines.withTimeoutOrNull(4_000L) { SportFresh.refresh() }
                                        // Every channel carrying the game, like the Mac app: the sure matches first, then team channels and networks
                                        g?.let { gg ->
                                            val all = withContext(Dispatchers.Default) { runCatching { SportWatch.prewarm(liveAll); SportWatch.pickerChannels(gg, liveAll) }.getOrDefault(emptyList()) }
                                            val merged = (list + all).distinctBy { it.url }
                                            if (streamPick != null && merged.size > list.size) streamPick = nameOf(gg) to merged
                                        }
                                    }
                                    streamLoading = false
                                }
                            }) {
                                AppIcon(AIcon.Lists, it, size = 26.dp)
                            }
                            // Multiview from here (also with the Fast-forward key on live TV)
                            if (cur.live && cur.archive == null) PRoundButton(label = "Multiview", onLabel = setLabel, onClick = {
                                curItem?.let { ci -> second = null; controls = false; player.stop(); multiStart = listOf(ci) }
                            }) {
                                AppIcon(AIcon.Grid, it, size = 26.dp)
                            }
                            PRoundButton(Modifier.focusRequester(btn.getValue(Panel.MENU)), label = "Settings", onLabel = setLabel, onClick = { openPanel(Panel.MENU) }) {
                                PlayerIcon(PIcon.Settings, it)
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(top = 12.dp).height(20.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(ctrlLabel.ifEmpty { "Senderliste" }, color = Muted, fontSize = 14.sp, maxLines = 1)
                            Text("Up/Down changes channels", color = Muted, fontSize = 14.sp, maxLines = 1)
                        }
                    } else {
                        val stepS = (step / 1000).toString()
                        PSeekBar(
                            Modifier.fillMaxWidth().focusRequester(seekFocus),
                            pos = posNow, dur = durNow, buffered = bufNow, segs = segsNow,
                            scrubbing = { scrubTarget >= 0 },
                            onFocus = { if (it) ctrlLabel = "Timeline · Left/Right seeks $stepS s · Hold to seek faster" },
                            onDown = { runCatching { firstFocus.requestFocus() } },
                            onSeekKey = { stepSeek(it) },
                            onRepeat = { repeatSeek(it) }
                        )
                        // Times on the bar's own line: elapsed left, remaining and the end time right
                        PTimeRow(posNow, durNow, if (AppSettings.showEndTime) ({ SPEEDS[speedIdx] }) else null)
                        Spacer(Modifier.height(16.dp))
                        val arch = cur.archive != null
                        val prevLabel = if (arch) (archPrev?.let { "Previous program: " + hhmm(it.start) + "  " + it.title } ?: "Previous program")
                            else if (hasPrev) "Previous episode: Season " + epList[epIdx - 1].season + ", Episode " + epList[epIdx - 1].num else "Previous episode"
                        val nextLabel = if (arch) (archNext?.let { "Next program: " + hhmm(it.start) + "  " + it.title } ?: "Next program: Live TV")
                            else if (hasNext) "Next episode: Season " + epList[epIdx + 1].season + ", Episode " + epList[epIdx + 1].num else "Next episode"
                        // Player redesign (27 Nov 2026): quiet white icons, no circles at rest; the focused button turns white and
                        // shows its name right under it. Watching controls in the middle, options on the right as rounded
                        // squares, catch-up actions on the left. Sizes keep the middle and right groups apart on a 960 dp screen.
                        val tBtn = 48.dp
                        val oBtn = 46.dp
                        // Website look (Med, 13 Dec 2026, option A): one calm row of text pills under the bar instead of the
                        // three icon groups. Left/Right on the bar still seeks; the same panels and focus targets as before.
                        if (LmLook.ON) Row(
                            Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp) { runCatching { seekFocus.requestFocus() }; true }
                                else if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) { controls = false; true }
                                else false
                            },
                            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically
                        ) {
                            PPill(if (playing) "Pause" else "Play", Modifier.focusRequester(playBtn), icon = { PlayerIcon(if (playing) PIcon.Pause else PIcon.Play, it, size = 20.dp) }) { togglePlay() }
                            if (arch) {
                                PPill("Return to live") { backToLive() }
                                PPill("Missed shows", Modifier.focusRequester(btn.getValue(Panel.ARCHIVE))) { openPanel(Panel.ARCHIVE) }
                            }
                            PPill("Audio & Subtitles", Modifier.focusRequester(btn.getValue(Panel.TRACKS))) { openPanel(Panel.TRACKS) }
                            if (epList.size > 1) PPill("Episodes", Modifier.focusRequester(btn.getValue(Panel.EPISODES))) { openPanel(Panel.EPISODES) }
                            if (arch) { if (archNext != null) PPill("Next program ›") { val ch = curItem; val nx = archNext; if (ch != null && nx != null) playArchive(ch, nx) } }
                            else if (hasNext) PPill("Next episode ›") { playEpisode(epList[epIdx + 1]) }
                            if (addonContent || currentAlts().size > 1) PPill("Sources") { if (addonContent) { controls = false; srcPanel = true } else openPanel(Panel.QUALITY) }
                            if (FofAccount.signedInState) PPill("Watch together") { controls = false; partyPanel = true }
                            PPill("Settings", Modifier.focusRequester(btn.getValue(Panel.MENU))) { openPanel(Panel.MENU) }
                        } else
                        Box(
                            Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp) { runCatching { seekFocus.requestFocus() }; true }
                                else if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) { controls = false; true }
                                else false
                            }
                        ) {
                            if (arch) Row(Modifier.align(Alignment.CenterStart), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                PRoundButton(size = oBtn, label = "Return to live", onLabel = setLabel, square = true, showLabel = true, onClick = { backToLive() }) {
                                    AppIcon(AIcon.Live, it, size = 24.dp)
                                }
                                PRoundButton(Modifier.focusRequester(btn.getValue(Panel.ARCHIVE)), size = oBtn, label = "Archiv: verpasste Sendungen", onLabel = setLabel,
                                    square = true, showLabel = true, onClick = { openPanel(Panel.ARCHIVE) }) {
                                    AppIcon(AIcon.History, it, size = 24.dp)
                                }
                            }
                            Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                PRoundButton(size = tBtn, enabled = if (arch) archPrev != null else hasPrev, label = prevLabel, onLabel = setLabel, showLabel = true, onClick = {
                                    val ch = curItem
                                    val pv = archPrev
                                    if (arch) { if (ch != null && pv != null) playArchive(ch, pv) }
                                    else if (hasPrev) playEpisode(epList[epIdx - 1])
                                }) {
                                    PlayerIcon(PIcon.PrevEp, it)
                                }
                                PRoundButton(size = tBtn, label = "Rewind $stepS seconds", onLabel = setLabel, showLabel = true, onClick = { stepSeek(-1, fromBar = false) }) { c ->
                                    Box(contentAlignment = Alignment.Center) {
                                        PlayerIcon(PIcon.Replay, c, size = 30.dp)
                                        Text(stepS, color = c, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.offset(y = 2.dp))
                                    }
                                }
                                PRoundButton(
                                    Modifier.focusRequester(playBtn), size = 60.dp,
                                    label = if (playing) "Pause" else "Play", onLabel = setLabel, showLabel = true, onClick = { togglePlay() }
                                ) { PlayerIcon(if (playing) PIcon.Pause else PIcon.Play, it, size = 30.dp) }
                                PRoundButton(size = tBtn, label = "Forward $stepS seconds", onLabel = setLabel, showLabel = true, onClick = { stepSeek(1, fromBar = false) }) { c ->
                                    Box(contentAlignment = Alignment.Center) {
                                        PlayerIcon(PIcon.Forward, c, size = 30.dp)
                                        Text(stepS, color = c, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.offset(y = 2.dp))
                                    }
                                }
                                PRoundButton(size = tBtn, enabled = arch || hasNext, label = nextLabel, onLabel = setLabel, showLabel = true, onClick = {
                                    val ch = curItem
                                    val nx = archNext
                                    if (arch) { if (ch != null && nx != null) playArchive(ch, nx) else backToLive() }
                                    else if (hasNext) playEpisode(epList[epIdx + 1])
                                }) {
                                    PlayerIcon(PIcon.NextEp, it)
                                }
                            }
                            Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                PRoundButton(Modifier.focusRequester(btn.getValue(Panel.TRACKS)), size = oBtn, label = "Audio & Subtitles", onLabel = setLabel,
                                    square = true, showLabel = true, onClick = { openPanel(Panel.TRACKS) }) {
                                    PlayerIcon(PIcon.AudioSubs, it, size = 24.dp)
                                }
                                if (epList.size > 1) {
                                    PRoundButton(Modifier.focusRequester(btn.getValue(Panel.EPISODES)), size = oBtn, label = "Episodes", onLabel = setLabel,
                                        square = true, showLabel = true, onClick = { openPanel(Panel.EPISODES) }) {
                                        PlayerIcon(PIcon.Episodes, it, size = 24.dp)
                                    }
                                }
                                // Sources of exactly this movie/episode: addon streams, or the playlist's other qualities
                                if (addonContent || currentAlts().size > 1) PRoundButton(size = oBtn, label = "Sources", onLabel = setLabel, square = true, showLabel = true, onClick = {
                                    if (addonContent) { controls = false; srcPanel = true } else openPanel(Panel.QUALITY)
                                }) { AppIcon(AIcon.Lists, it, size = 24.dp) }
                                // Watch together with friends and family (signed-in TVs)
                                if (FofAccount.signedInState) PRoundButton(size = oBtn, label = "Watch together", onLabel = setLabel, square = true, showLabel = true,
                                    onClick = { controls = false; partyPanel = true }) {
                                    AppIcon(AIcon.Person, it, size = 24.dp)
                                }
                                PRoundButton(Modifier.focusRequester(btn.getValue(Panel.MENU)), size = oBtn, label = "Settings", onLabel = setLabel,
                                    square = true, showLabel = true, onClick = { openPanel(Panel.MENU) }) {
                                    PlayerIcon(PIcon.Settings, it, size = 24.dp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // ---------------------------------------------------------------- Channel list & TV guide
        if (showChannels) {
            ChannelOverlay(
                liveAll, cur.itemId, curItem,
                chanCat, { chanCat = it },
                showCats, { showCats = it },
                focusedCh, { focusedCh = it },
                inHeader, { inHeader = it },
                chanFocus, catsFocus, headerFocus,
                { showChannels = false }
            ) { item, list ->
                playCat = chanCat
                if (pickSecond) { pickSecond = false; second = item; showChannels = false; showCats = false }
                else switchTo(item, list)
            }
        }

        if (showGuide) {
            Guide(
                zapSrc, cur.itemId, guideFocus, onClose = { showGuide = false }, onArchive = { ch, e -> playArchive(ch, e) },
                all = liveAll.ifEmpty { zapSrc }, onPickIn = { ch, src -> switchTo(ch, src) }
            ) { switchTo(it, zapSrc) }
        }

        // ---------------------------------------------------------------- Menus
        if (panel != Panel.NONE) {
            val back = if (panelParent != Panel.NONE) "Left = Back" else "Left closes this menu"
            when (panel) {
                Panel.TRACKS -> TracksPanel(
                    player, tracksVer, { tracksVer++; h.postDelayed({ rememberTracks() }, 400) }, panelFocus, subsFocus,
                    { closePanel() }, { openPanel(Panel.SUBSTYLE, Panel.TRACKS) },
                    onOnline = if (cur.live || cur.archive != null) null else ({ findOnlineSubs(); openPanel(Panel.ONLINESUBS, Panel.TRACKS) }),
                    onEnglish = if (onlineEn.isEmpty()) null else ({ onlineEn = emptyList(); pickOnlineSubs("en") }),
                    timingMs = if (hasOnlineSubs()) subDelayMs else null,
                    onTimingStep = { changeSubDelay(it) },
                    onSyncLine = if (hasOnlineSubs()) ({ startSyncLine(); openPanel(Panel.SUBSYNC, Panel.TRACKS) }) else null,
                    styleLabel = SubStyle.SIZES[AppSettings.subSize].first,
                    syncInfo = if (hasOnlineSubs()) syncInfo else null
                )

                Panel.SUBSYNC -> PSimplePanel(480.dp, "Sync to a line", back, { closePanel() }) {
                    Column(verticalArrangement = Arrangement.spacedBy(PT.RowGap)) {
                        val line = syncLine
                        Text(if (line != null) "Press OK when you hear:" else (syncMsg ?: ""), color = Muted, fontSize = 15.sp)
                        if (line != null) Text("\u201C" + line.second.take(140) + "\u201D", color = Color.White, fontSize = 24.sp,
                            fontWeight = FontWeight.SemiBold, lineHeight = 30.sp, raw = true, modifier = Modifier.padding(vertical = 8.dp))
                        PPanelRow("I hear it now", false, Modifier.focusRequester(panelFocus)) { confirmSync() }
                        PPanelRow("Another line", false) { startSyncLine(after = (line?.first ?: SubOverlayLogic.fileTime(player.currentPosition, subDelayMs, subScale)) + 1L) }
                        PPanelRow("Now: " + timingText(subDelayMs), false, trailing = "Reset") { changeSubDelay(0) }
                        Text("Keep watching; the line usually comes within a few seconds. Subtitles that drift further off over time were made for another video; try \"version 2\".",
                            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                }

                Panel.ONLINESUBS -> PSimplePanel(480.dp, "Subtitles online", back, { closePanel() }) {
                    val langs = onlineLangs
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(PT.RowGap), modifier = Modifier.heightIn(max = 520.dp)) {
                        onlineMsg?.let { m -> item { Text(m, color = Muted, fontSize = 15.sp, modifier = Modifier.padding(8.dp).focusRequester(panelFocus).focusable()) } }
                        if (langs != null) itemsIndexed(langs) { i, (code, n) ->
                            PPanelRow(OnlineSubsLogic.langName(code), false, if (i == 0 && onlineMsg == null) Modifier.focusRequester(panelFocus) else Modifier,
                                trailing = n.toString()) { pickOnlineSubs(code) }
                        }
                        item { Text("From OpenSubtitles. Only the title's IMDb number is sent.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
                    }
                    LaunchedEffect(langs, onlineMsg) { delay(150); runCatching { panelFocus.requestFocus() } }
                }

                Panel.SUBSTYLE -> PSimplePanel(440.dp, "Subtitle appearance", back, { closePanel() }) {
                    Column(verticalArrangement = Arrangement.spacedBy(PT.RowGap)) {
                        PPanelRow("Size", false, Modifier.focusRequester(panelFocus), trailing = SubStyle.SIZES[AppSettings.subSize].first, chevron = true) {
                            AppSettings.setSub(ctx, (AppSettings.subSize + 1) % SubStyle.SIZES.size, AppSettings.subColor, AppSettings.subBg, AppSettings.subEdge)
                        }
                        PPanelRow("Text color", false, trailing = SubStyle.COLORS[AppSettings.subColor].first, chevron = true) {
                            AppSettings.setSub(ctx, AppSettings.subSize, (AppSettings.subColor + 1) % SubStyle.COLORS.size, AppSettings.subBg, AppSettings.subEdge)
                        }
                        PPanelRow("Background", false, trailing = SubStyle.BGS[AppSettings.subBg].first, chevron = true) {
                            AppSettings.setSub(ctx, AppSettings.subSize, AppSettings.subColor, (AppSettings.subBg + 1) % SubStyle.BGS.size, AppSettings.subEdge)
                        }
                        PPanelRow("Text edge", false, trailing = SubStyle.EDGES[AppSettings.subEdge], chevron = true) {
                            AppSettings.setSub(ctx, AppSettings.subSize, AppSettings.subColor, AppSettings.subBg, (AppSettings.subEdge + 1) % SubStyle.EDGES.size)
                        }
                        Text("Press OK to cycle through options. The preview updates immediately.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                }

                Panel.QUALITY -> PSimplePanel(440.dp, "Videoqualität", back, { closePanel() }) {
                    val video = remember(tracksVer) { collectTracks(player, C.TRACK_TYPE_VIDEO) }
                    val videoAuto = player.trackSelectionParameters.overrides.keys.none { it.type == C.TRACK_TYPE_VIDEO }
                    // Several sources of the same title (4K/FHD/HD as separate entries): switch by hand here
                    val alts = remember(cur.url, cur.itemId, cur.season, cur.episode, liveAlts) { currentAlts() }
                    val altsShown = alts.size > 1
                    if (altsShown) {
                        PColumnHeader("Source")
                        val curI = alts.indexOfFirst { it.url == cur.url }.coerceAtLeast(0)
                        alts.forEachIndexed { i, a ->
                            PPanelRow(
                                a.label.ifBlank { a.quality ?: "Source ${i + 1}" }, i == curI,
                                if (i == curI) Modifier.focusRequester(panelFocus) else Modifier,
                                trailingIcon = if (DeadLinks.isDead(a.url)) AIcon.Warning else null
                            ) {
                                if (a.url != cur.url) {
                                    val at = player.currentPosition.coerceAtLeast(0L)
                                    stalls = emptyList()
                                    cur = cur.copy(url = a.url, startMs = if (cur.live) 0L else at, note = null)
                                }
                                closePanel()
                            }
                        }
                        if (video.size >= 2) PColumnHeader("Bildspur")
                    }
                    if (altsShown && video.size < 2) {
                        // sources only – no picture tracks to choose from
                    } else if (video.size < 2) {
                        Text(
                            "No options available (fixed quality).", color = Muted, fontSize = 15.sp,
                            modifier = Modifier.focusRequester(panelFocus).focusable().padding(16.dp)
                        )
                    } else {
                        val labels = listOf("Automatic") + video.map { it.label }
                        val sel = if (videoAuto) 0 else 1 + video.indexOfFirst { it.selected }.coerceAtLeast(0)
                        val trackFocus = remember { FocusRequester() }
                        PChoiceList(labels, sel, if (altsShown) trackFocus else panelFocus) { i ->
                            player.trackSelectionParameters = if (i == 0) {
                                player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
                            } else {
                                val t = video[i - 1]
                                player.trackSelectionParameters.buildUpon()
                                    .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.idx)).build()
                            }
                            tracksVer++
                        }
                    }
                }

                Panel.ARCHIVE -> {
                    // Like the channel list: channels with archive | days | shows (Back closes via the player)
                    val archChannels = remember(zapSrc, liveAll, Catchup.version) {
                        zapSrc.filter { Catchup.has(it) }.ifEmpty { liveAll.filter { Catchup.has(it) } }
                    }
                    ArchivePanel(curItem, archChannels, cur.archive?.prog?.start, panelFocus, { closePanel() }) { ch, e -> playArchive(ch, e) }
                }

                Panel.SPEED -> PSimplePanel(400.dp, "Playback speed", back, { closePanel() }) {
                    PChoiceList(SPEEDS.map { speedLabel(it) }, speedIdx, panelFocus) { i ->
                        speedIdx = i
                        player.setPlaybackSpeed(SPEEDS[i])
                    }
                }

                Panel.SLEEP -> PSimplePanel(400.dp, "Sleep-Timer", back, { closePanel() }) {
                    PChoiceList(SLEEP_MIN.map { if (it == 0) "Aus" else "$it min" }, sleepIdx, panelFocus) { i ->
                        sleepIdx = i
                        sleepAt = if (i == 0) 0L else System.currentTimeMillis() + SLEEP_MIN[i] * 60_000L
                    }
                }

                Panel.ASPECT -> PSimplePanel(440.dp, "Aspect ratio", back, { closePanel() }) {
                    PChoiceList(ASPECTS, aspect, panelFocus) { aspect = it; flash = Flash(null, ASPECTS[it]) }
                }

                Panel.CLOCK -> PSimplePanel(440.dp, "On-screen clock", back, { closePanel() }) {
                    val poss = listOf("Oben rechts", "Oben links", "Unten rechts", "Unten links")
                    val sizes = listOf("Klein", "Mittel", "Groß")
                    val ops = listOf(20, 30, 40, 50, 60, 70, 80, 90, 100)
                    Column(verticalArrangement = Arrangement.spacedBy(PT.RowGap)) {
                        ClockSample(Modifier.align(Alignment.CenterHorizontally))
                        PPanelRow("Show", false, Modifier.focusRequester(panelFocus), trailing = if (AppSettings.clockOn) "An" else "Aus", chevron = true) {
                            AppSettings.setClock(ctx, !AppSettings.clockOn, AppSettings.clockPos, AppSettings.clockOpacity, AppSettings.clockSize)
                        }
                        PPanelRow("Ort", false, trailing = poss[AppSettings.clockPos], chevron = true) {
                            AppSettings.setClock(ctx, AppSettings.clockOn, (AppSettings.clockPos + 1) % 4, AppSettings.clockOpacity, AppSettings.clockSize)
                        }
                        PPanelRow("Schrift: Deckkraft", false, trailing = "${AppSettings.clockOpacity} %", chevron = true) {
                            val i = ops.indexOf(AppSettings.clockOpacity).let { if (it < 0) 5 else it }
                            AppSettings.setClock(ctx, AppSettings.clockOn, AppSettings.clockPos, ops[(i + 1) % ops.size], AppSettings.clockSize)
                        }
                        PPanelRow("Größe", false, trailing = sizes[AppSettings.clockSize], chevron = true) {
                            AppSettings.setClock(ctx, AppSettings.clockOn, AppSettings.clockPos, AppSettings.clockOpacity, (AppSettings.clockSize + 1) % 3)
                        }
                        PPanelRow("Hintergrund", false, trailing = if (AppSettings.clockBg) "An" else "Aus", chevron = true) {
                            AppSettings.setClockBg(ctx, !AppSettings.clockBg, AppSettings.clockBgOpacity)
                        }
                        if (AppSettings.clockBg) PPanelRow("Hintergrund: Deckkraft", false, trailing = "${AppSettings.clockBgOpacity} %", chevron = true) {
                            val i = ops.indexOf(AppSettings.clockBgOpacity).let { if (it < 0) 1 else it }
                            AppSettings.setClockBg(ctx, true, ops[(i + 1) % ops.size])
                        }
                        Text("Press OK to cycle through options. The preview updates immediately.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                }

                Panel.STEP -> PSimplePanel(400.dp, "Sprungweite", back, { closePanel() }) {
                    Text("Applies to Left/Right, hold-to-seek, and the timeline.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 12.dp))
                    PChoiceList(STEP_OPTIONS.map { "$it s" }, STEP_OPTIONS.indexOf(AppSettings.seekStep).coerceAtLeast(0), panelFocus) { i ->
                        AppSettings.setPlayer(ctx, AppSettings.skipIntro, AppSettings.showInfo, STEP_OPTIONS[i])
                    }
                }

                Panel.MENU -> PSimplePanel(440.dp, if (menuMore) "More settings" else "Settings", if (menuMore) "Left = Back" else back, { closePanel() }) {
                    val all = buildList<MenuEntry> {
                        if (cur.live) add(MenuEntry(20, "Zusatzbild", second?.title ?: "Aus", false))
                        if (cur.live && second != null) {
                            add(MenuEntry(21, "Anordnung", if (splitMode == 1) "Geteilt" else "Bild-in-Bild", false))
                            add(MenuEntry(22, "Audio from", if (audioOnSecond) "Zusatzbild" else "Hauptstream", false))
                            if (splitMode == 0) {
                                add(MenuEntry(24, "Fenstergröße", DualPrefs.SIZE_NAMES[DualPrefs.size], false))
                                add(MenuEntry(25, "Position", DualPrefs.CORNER_NAMES[DualPrefs.corner], false))
                            }
                            add(MenuEntry(23, "Streams tauschen", null, false))
                        }
                        if (liveSports) add(MenuEntry(30, "Score overlay", null, true))
                        add(MenuEntry(0, "Sprungweite", "${step / 1000} s", true))
                        add(MenuEntry(1, "Subtitle appearance", null, true))
                        add(MenuEntry(2, "Videoqualität", currentAlts().size.takeIf { it > 1 }?.let { "$it sources" }, true))
                        add(MenuEntry(3, "Playback speed", speedLabel(SPEEDS[speedIdx]), true))
                        add(MenuEntry(4, "Aspect ratio", ASPECTS[aspect].substringBefore(" ("), true))
                        if (epList.size > 1) add(MenuEntry(5, "Auto-play next episode", if (AppSettings.autoNext) "An" else "Aus", false))
                        if (epList.size > 1) add(MenuEntry(13, "Abspann überspringen", if (AppSettings.autoSkipOutro) "An" else "Aus", false))
                        if (!cur.live && cur.season > 0 && cur.episode > 0) {
                            add(MenuEntry(31, "Mark Intro Start", null, false))
                            add(MenuEntry(32, "Mark Intro End", null, false))
                            if (savedIntro != null || IntroMarks.hasStart(ctx, markerItem, cur.season, cur.episode))
                                add(MenuEntry(33, "Clear Intro Markers", null, false))
                            add(MenuEntry(34, "Mark Recap Start", null, false))
                            add(MenuEntry(35, "Mark Recap End", null, false))
                            if (savedRecap != null || IntroMarks.hasStart(ctx, markerItem, cur.season, cur.episode, "recap"))
                                add(MenuEntry(36, "Clear Recap Markers", null, false))
                        }
                        add(MenuEntry(6, "Show end time", if (AppSettings.showEndTime) "An" else "Aus", false))
                        add(MenuEntry(10, "On-screen clock", if (AppSettings.clockOn) "An" else "Aus", true))
                        add(MenuEntry(11, "Technik-Info", if (techOn) "An" else "Aus", false))
                                        add(MenuEntry(8, "Sleep-Timer", if (sleepIdx == 0) "Aus" else SLEEP_MIN[sleepIdx].toString() + " min", true))
                        if (cur.live && lastChId != null) add(MenuEntry(9, "Letzter Kanal", null, false))
                        add(MenuEntry(7, "Extern öffnen", null, false))
                    }
                    // The short list: what is changed while watching (and the live-only picture options); the rest below
                    val mainOrder = listOf(20, 21, 22, 24, 25, 23, 30, 3, 5, 13, 2, 4, 8, 9)
                    val entries = if (menuMore) all.filter { it.id !in mainOrder }
                        else all.filter { it.id in mainOrder }.sortedBy { mainOrder.indexOf(it.id) } + MenuEntry(99, "More settings", null, true)
                    val focusAt = menuSel.coerceIn(0, entries.lastIndex)
                    // Switching between the short list and "More settings": a fresh list, focus on its first row
                    val menuState = androidx.compose.runtime.key(menuMore) { rememberLazyListState(maxOf(focusAt - 3, 0)) }
                    LaunchedEffect(menuMore) { delay(60); runCatching { panelFocus.requestFocus() } }
                    // Starts so that the last chosen row is drawn (otherwise focus cannot find it and keys go nowhere)
                    LazyColumn(state = menuState, verticalArrangement = Arrangement.spacedBy(PT.RowGap)) {
                        itemsIndexed(entries) { i, e ->
                            PPanelRow(
                                e.label, false, if (i == focusAt) Modifier.focusRequester(panelFocus) else Modifier,
                                trailing = e.trailing, chevron = e.chevron
                            ) {
                                menuSel = i
                                when (e.id) {
                                    99 -> { menuMore = true; menuSel = 0 }
                                    30 -> { closePanel(); scoreDlg = true }
                                    0 -> openPanel(Panel.STEP, Panel.MENU)
                                    1 -> openPanel(Panel.SUBSTYLE, Panel.MENU)
                                    2 -> openPanel(Panel.QUALITY, Panel.MENU)
                                    3 -> openPanel(Panel.SPEED, Panel.MENU)
                                    4 -> openPanel(Panel.ASPECT, Panel.MENU)
                                    8 -> openPanel(Panel.SLEEP, Panel.MENU)
                                    10 -> openPanel(Panel.CLOCK, Panel.MENU)
                                    11 -> techOn = !techOn
                                    13 -> AppSettings.setAutoOutro(ctx, !AppSettings.autoSkipOutro)
                                    31 -> {
                                        IntroMarks.markStart(ctx, markerItem, cur.season, cur.episode, player.currentPosition)
                                        introMarkVersion++; notice = "Intro start marked. Mark the end when it finishes."
                                        closePanel()
                                    }
                                    32 -> {
                                        val ok = IntroMarks.finish(ctx, markerItem, cur.season, cur.episode, player.currentPosition, player.duration)
                                        introMarkVersion++
                                        notice = if (ok) "Skip Intro saved for this episode." else "Mark the intro start first, then its end."
                                        closePanel()
                                    }
                                    33 -> {
                                        IntroMarks.clear(ctx, markerItem, cur.season, cur.episode)
                                        introMarkVersion++; notice = "Intro markers cleared."
                                        closePanel()
                                    }
                                    34 -> {
                                        IntroMarks.markStart(ctx, markerItem, cur.season, cur.episode, player.currentPosition, "recap")
                                        introMarkVersion++; notice = "Recap start marked. Mark the end when it finishes."
                                        closePanel()
                                    }
                                    35 -> {
                                        val ok = IntroMarks.finish(ctx, markerItem, cur.season, cur.episode, player.currentPosition, player.duration, "recap")
                                        introMarkVersion++
                                        notice = if (ok) "Skip Recap saved for this episode." else "Mark the recap start first, then its end."
                                        closePanel()
                                    }
                                    36 -> {
                                        IntroMarks.clear(ctx, markerItem, cur.season, cur.episode, "recap")
                                        introMarkVersion++; notice = "Recap markers cleared."
                                        closePanel()
                                    }
                                    9 -> { panel = Panel.NONE; panelParent = Panel.NONE; lastChannel() }
                                    20 -> {
                                        if (second != null) second = null
                                        else { pickSecond = true; panel = Panel.NONE; panelParent = Panel.NONE; controls = false; openChannels() }
                                    }
                                    21 -> DualPrefs.set(ctx, split = 1 - DualPrefs.split)
                                    22 -> DualPrefs.set(ctx, audio = !DualPrefs.audioSecond)
                                    24 -> DualPrefs.set(ctx, size = (DualPrefs.size + 1) % DualPrefs.SIZES.size)
                                    25 -> DualPrefs.set(ctx, corner = (DualPrefs.corner + 1) % DualPrefs.CORNER_NAMES.size)
                                    23 -> {
                                        val s2 = second; val m = curItem
                                        if (s2 != null && m != null) { second = m; panel = Panel.NONE; panelParent = Panel.NONE; switchTo(s2, zapSrc) }
                                    }
                                    5 -> AppSettings.setPlayerExtra(ctx, !AppSettings.autoNext, AppSettings.hideSec, AppSettings.showEndTime, AppSettings.autoSkipIntro)
                                    6 -> AppSettings.setPlayerExtra(ctx, AppSettings.autoNext, AppSettings.hideSec, !AppSettings.showEndTime, AppSettings.autoSkipIntro)
                                    else -> {
                                        player.pause()
                                        openExternal(ctx, resolvedUrl.ifEmpty { cur.url }, cur.title)
                                        panel = Panel.NONE
                                        panelParent = Panel.NONE
                                    }
                                }
                            }
                        }
                    }
                }

                Panel.EPISODES -> EpisodesPanel(epList, cur.season, cur.episode, panelFocus, { closePanel() }, seriesItem) { ep ->
                    panel = Panel.NONE
                    panelParent = Panel.NONE
                    controls = false
                    playEpisode(ep)
                }

                Panel.NONE -> {}
            }
        }
    }
}

/** Centered seek display: only direction and the time actually queued ("+0:30"), without a counter. */
@Composable
private fun ScrubCard(target: () -> Long, start: () -> Long, turbo: () -> Int, total: () -> Long, modifier: Modifier) {
    val t = target()
    if (t < 0) return
    val delta = t - start()
    val d = total()
    val shape = RoundedCornerShape(DS.RadiusL)
    Row(
        modifier.clip(shape).background(Color(0xE612141C)).border(1.dp, Color(0x1FFFFFFF), shape)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
    ) {
        PlayerIcon(if (delta >= 0) PIcon.Forward else PIcon.Replay, Color.White, size = 32.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Where playback will continue, big; the jump and the speed level small underneath
            Text(fmtTime(t) + (if (d > 0) "  /  " + fmtTime(d) else ""), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, style = TNUM, maxLines = 1)
            val lv = turbo()
            Text(fmtDelta(delta) + (if (lv > 0) "   " + "›".repeat(lv + 1) else ""), color = if (lv > 0) Accent2 else Color(0xB3FFFFFF),
                fontSize = 15.sp, fontWeight = FontWeight.Bold, style = TNUM, maxLines = 1, raw = true)
        }
    }
}

/** Timeline at the bottom while seeking and the big control bar is not open. */
@Composable
private fun BoxScope.MiniSeekDock(
    visible: () -> Boolean, pos: () -> Long, dur: () -> Long, buffered: () -> Long, segs: () -> List<Seg>
) {
    if (!visible()) return
    Box(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(200.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, PT.ScrimBottom)))
    )
    PMiniSeek(
        pos, dur, buffered, segs,
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = PT.MarginX, vertical = PT.MarginY)
    )
}

/**
 * "Next episode" as the only pill in the style of "Skip intro". If automatic continuation is running,
 * it counts down in the last 10 seconds. OK starts the episode immediately.
 */
@Composable
private fun NextPill(remain: () -> Long, auto: Boolean, showOk: Boolean, onClick: () -> Unit) {
    val r = remain()
    val label = if (auto && r in 1..10_000L) Lang.tr("Next episode") + " · " + ((r + 999) / 1000) + " s" else Lang.tr("Next episode")
    PSkipPill(label + (if (showOk) "  (OK)" else ""), onClick = onClick)
}

/**
 * Open a stream. Media3 throws an IllegalStateException on setting if no source is built in for the format
 * (formerly with .mpd without the DASH module: crash on this line). false = not playable.
 */
internal fun openStream(player: androidx.media3.exoplayer.ExoPlayer, url: String, startMs: Long): Boolean = try {
    StreamHeaders.begin(url)
    player.setMediaItem(MediaItem.fromUri(url), startMs)
    player.prepare()
    player.playWhenReady = true
    true
} catch (e: IllegalStateException) {
    false
} catch (e: IllegalArgumentException) {
    false
} catch (e: Exception) {
    false
}


/** Netflix-style "Are you still watching?" over the paused picture after a long autoplay run. */
@Composable
private fun StillWatching(title: String, next: Episode, onContinue: () -> Unit, onStop: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    androidx.activity.compose.BackHandler(onBack = onStop)
    Box(Modifier.fillMaxSize().background(Color(0xD9000000)), contentAlignment = Alignment.CenterStart) {
        Column(Modifier.padding(start = 96.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("Are you still watching $title?", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold, raw = true)
            Text("Next: Season ${next.season}, Episode ${next.num}", color = Color(0xB3FFFFFF), fontSize = 20.sp, raw = true)
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PSkipPill("Continue Watching", Modifier.focusRequester(first), onContinue)
                PSkipPill("Back to Browse", Modifier, onStop)
            }
        }
    }
}
