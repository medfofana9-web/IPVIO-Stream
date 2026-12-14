package com.ipvio.stream

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay

object ContentFocus {
    val req = FocusRequester()
    var tab = -1
}

/**
 * Last focused element in the content (cards, buttons). Right from the sidebar goes back there
 * instead of to the element that happens to lie next to the chosen menu entry (round 14).
 */
object ContentMemory {
    var last: FocusRequester? = null
    fun restore(): Boolean = last?.let { runCatching { it.requestFocus() }.getOrDefault(false) } ?: false
}

/** Remembers this element as last focused (see [ContentMemory]). */
@Composable
fun Modifier.trackFocus(): Modifier {
    val fr = remember { FocusRequester() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (ContentMemory.last === fr) ContentMemory.last = null } }
    return this.focusRequester(fr).onFocusChanged { if (it.isFocused) ContentMemory.last = fr }
}

/** Like [trackFocus], but uses the given requester so the element has only ONE focusRequester (two on one node break requestFocus). */
@Composable
fun Modifier.trackFocus(fr: FocusRequester): Modifier {
    androidx.compose.runtime.DisposableEffect(fr) { onDispose { if (ContentMemory.last === fr) ContentMemory.last = null } }
    return this.focusRequester(fr).onFocusChanged { if (it.isFocused) ContentMemory.last = fr }
}

object LastFocus {
    /** Row (its list state) of the card that has focus now; set by the rows. */
    @Volatile var row: Any? = null
    /** Row the pending card was opened from: the same title in another row must not take the focus on the way back. */
    @Volatile var pendingRow: Any? = null
    var pending: String? = null
        set(v) { field = v; pendingRow = if (v != null) row else null }
}

/** Row a card sits in (its list state), for [restoreFocus]. Null outside the home rows. */
val LocalRowId = androidx.compose.runtime.staticCompositionLocalOf<Any?> { null }

/**
 * Picks made at random once per app start and profile, so a screen is the same when you come back to it. Home is built
 * again after Back; picking again there put other rows where the opened one had been (Med, 12 Dec 2026).
 */
object SessionPicks {
    private val m = java.util.concurrent.ConcurrentHashMap<String, Any>()
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> once(key: String, make: () -> T): T = m.getOrPut(key) { make() } as T
}

/**
 * Episode of a series last played in the player. On coming back the detail page opens exactly at this season/episode and
 * highlights it so you can pick another right away (instead of landing on "Resume" again). Read once and deleted.
 */
object DetailReturn {
    private var id: String? = null
    private var season = 0
    private var ep = 0
    fun set(itemId: String, s: Int, e: Int) { if (s > 0 || e > 0) { id = itemId; season = s; ep = e } }
    fun take(itemId: String): Pair<Int, Int>? = if (id == itemId) { id = null; season to ep } else null
}

object HomeFlags {
    var heroDone = false
}

object NavState {
    var tab = 0
}

/**
 * App-wide navigation not bound to a screen:
 * - [homeSignal]: counts up when the app is opened again after the Home key (or app switch) → back to the home screen.
 * - [focusTab]: tab whose content should get the focus after a switch when the whole screen was replaced
 *   (e.g. Start → Search). The old screen's sidebar is already gone and can no longer do that.
 */
object AppNav {
    /** Launch test only (builds named "-test"): stream address to play right after the start. */
    var testUrl by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** Performance test only ("-test" builds): playlist address loaded at the start without the setup screens. */
    var testPlaylist: String? = null
    /** Test builds: tab requested by the journey test (com.fof.tv.TAB broadcast), -1 = none. */
    var testTab by androidx.compose.runtime.mutableIntStateOf(-1)
    /** Test builds only: start the first live game of this league like OK on its card (sports start fixture). */
    var testSport by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** "Watch now" on a catalog title: its title page starts the best addon stream right away. */
    var autoStream: String? = null
    /** Resume of a catalog title: season, episode, position in ms (used with [autoStream]). */
    var autoResume: Triple<Int, Int, Long>? = null
    /** The title [autoResume] belongs to: it is only used on that title's page (a leftover must never pick the episode of another show). */
    var autoResumeId: String? = null
    var homeSignal by androidx.compose.runtime.mutableIntStateOf(0)
    /** Guide / Live TV key on the remote: show what is on now (Sports, Live Now). */
    var onNowSignal by androidx.compose.runtime.mutableIntStateOf(0)
    /** The View settings ask the movie area to open its categories screen (counts up). */
    var openCatsSignal by androidx.compose.runtime.mutableIntStateOf(0)
    /** Same for the "All movies" grid (consumed by the movie area). */
    var openBrowseSignal by androidx.compose.runtime.mutableIntStateOf(0)
    /** View settings preview: scroll the home screen to the first of these block keys ("a|b"); "" = nothing, "top" = to the top. */
    var homeScrollKey by androidx.compose.runtime.mutableStateOf("")
    /** Player open? Then the background refresh postpones reloading the playlist (no stutter in the middle of a movie). */
    /** A player is open (state, so the update prompt waits and comes back after playback). */
    var playing by androidx.compose.runtime.mutableStateOf(false)
    /** Channel to be opened (tapping a reminder notification). */
    var openChannel by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** Title to resume, chosen on the TV's home screen ([HomeRow]). */
    var openResume by androidx.compose.runtime.mutableStateOf<String?>(null)
    @Volatile var leftByUser = false
    @Volatile var focusTab = -1
    /** Open the TV guide at the next start of the player (Live TV > "TV guide"). */
    @Volatile var openGuide = false
}

object RowStates {
    private val m = HashMap<String, LazyListState>()
    // When Home is about to show a row, its first cards are prepared with it (no cards popping in under the highlight
    // after an Up/Down press)
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    fun get(k: String): LazyListState = m.getOrPut(k) {
        LazyListState(prefetchStrategy = androidx.compose.foundation.lazy.LazyListPrefetchStrategy(nestedPrefetchItemCount = 8))
    }
}

/**
 * Up/Down between rows (Med, 13 Dec 2026, onn video: "it doesn't always go up to the tile above or down to the tile
 * below"). The geometric search picked whichever card of the next row was physically closest, so rows of different
 * shapes (game tiles, Top 10, posters) landed on random cards. Now Up/Down always enter a row on the card in its first
 * slot, where every row keeps its selected card (Stremio / Netflix): the card straight above or below.
 */
class RowEntry(private val state: LazyListState) {
    private val reqs = HashMap<Int, FocusRequester>()
    fun put(i: Int, fr: FocusRequester) { reqs[i] = fr }
    fun remove(i: Int, fr: FocusRequester) { if (reqs[i] === fr) reqs.remove(i) }
    /** The card in the first slot: the first card at least half on screen. */
    fun target(): FocusRequester {
        val v = state.layoutInfo.visibleItemsInfo
        val first = v.firstOrNull { it.offset + it.size / 2 >= 0 } ?: v.firstOrNull() ?: return FocusRequester.Default
        return reqs[first.index] ?: FocusRequester.Default
    }
}

@Composable
fun rememberRowEntry(state: LazyListState): RowEntry = remember(state) { RowEntry(state) }

/** On the row's container: Up/Down into the row go to [RowEntry.target]; Left/Right are unchanged. */
fun Modifier.rowEntryGroup(e: RowEntry): Modifier = this
    .focusProperties { enterTo { d -> if (d == FocusDirection.Up || d == FocusDirection.Down) e.target() else FocusRequester.Default } }
    .focusGroup()

/** On each card of the row (index [i] in the LazyRow). */
@Composable
fun Modifier.rowEntryItem(e: RowEntry, i: Int): Modifier {
    val fr = remember { FocusRequester() }
    androidx.compose.runtime.DisposableEffect(e, i) { e.put(i, fr); onDispose { e.remove(i, fr) } }
    return this.focusRequester(fr)
}

@Composable
fun Modifier.restoreFocus(id: String): Modifier {
    val fr = remember { FocusRequester() }
    val rowId = LocalRowId.current
    LaunchedEffect(id) {
        val want = LastFocus.pendingRow
        if (LastFocus.pending == id && (want == null || rowId == null || want === rowId)) {
            // Lazy cards can mount after the row returns, and a row loaded from the network later still. Keep trying for
            // 3 s (only this one card does) instead of giving up after 350 ms and leaving the focus somewhere else.
            repeat(60) {
                delay(50)
                if (LastFocus.pending != id) return@LaunchedEffect
                if (runCatching { fr.requestFocus() }.getOrDefault(false)) {
                    LastFocus.pending = null
                    return@LaunchedEffect
                }
            }
        }
    }
    return this.focusRequester(fr)
}
