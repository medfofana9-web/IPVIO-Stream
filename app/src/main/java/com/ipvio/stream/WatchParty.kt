package com.ipvio.stream

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Watch Together: friends and family watch the same movie, episode or live game at the same time, each TV playing it
 * from its own sources (nothing is streamed through the party). The party shares which title, play/pause and the
 * position (tables fof_parties, fof_party_members, fof_party_msgs; only members can see a party).
 *
 * The host's TV owns the shared state: it sends it on play, pause and seek and every 5 s while playing. Every TV can
 * control: a guest's pause, play or skip goes to the host as a realtime broadcast ("ctl"), the host applies it and
 * sends the new state, so all TVs do it together. Guests stay in step: more than 2 s apart they seek, smaller gaps are
 * closed by playing up to 8 % faster or slower for a few seconds (no jump). A guest that is loading makes the host wait
 * ("wait"), and everyone starts again together after a 3-2-1 countdown ("cd"). When the host moves to the next
 * episode, guests follow. Live: everybody stays at the host's distance from the live edge where the stream allows it.
 * Reactions and short messages appear for a few seconds over the picture.
 */
object WatchParty {
    class State(val code: String, val host: Boolean, val itemId: String, val title: String, val kind: String, val season: Int, val ep: Int,
                val live: Boolean, val playing: Boolean, val posMs: Long, val ended: Boolean, val hostName: String = "",
                val stateAt: String = "", val hostDevice: String = "", val hostUid: String = "")
    class Msg(val name: String, val body: String, val at: Long)
    private class Member(val name: String, val device: String, val uid: String)

    var state by mutableStateOf<State?>(null)
        private set
    val members = mutableStateListOf<String>()
    @Volatile private var memberInfo: List<Member> = emptyList()
    val messages = mutableStateListOf<Msg>()
    var error by mutableStateOf<String?>(null)
    /** A guest joined: open this title (MainActivity plays it from this TV's own sources). */
    var openReq by mutableStateOf<State?>(null)
    /** Guest: the host moved to this episode (season to episode); the player switches to it. */
    var epReq by mutableStateOf<Pair<Int, Int>?>(null)
    /** Who everyone is waiting for (a TV that is still loading). */
    var waitingFor by mutableStateOf<List<String>>(emptyList())
        private set
    /** 3, 2, 1 while a synchronised start counts down; 0 otherwise. */
    var countdown by mutableIntStateOf(0)
        private set
    /** Short note over the picture ("Naya paused", "You're the host now"), with the time it was set. */
    var notice by mutableStateOf<Pair<String, Long>?>(null)
        private set
    /** Guest: the host asked "Ready?" (the player shows a Ready button). */
    var readyAsk by mutableStateOf(false)
    /** Host: who has not pressed Ready yet (empty = no ready check running). */
    var notReady by mutableStateOf<List<String>>(emptyList())
        private set
    /** How this TV is doing in the party, for the chip over the picture: "In sync", "Catching up", "Reconnecting …". */
    var syncStatus by mutableStateOf("")
        private set
    /** TVs in the party on an older Fof TV version than this one (names). */
    var outdated by mutableStateOf<List<String>>(emptyList())
        private set
    /** This TV asked [askTo] (a profile that is watching) to watch together; its invite is then accepted at once. */
    @Volatile private var askAt = 0L
    @Volatile private var askTo = ""
    /** Profile id to the time this TV asked it to watch together (for "Asked" on Home and the automatic join). */
    val asked = androidx.compose.runtime.mutableStateMapOf<String, Long>()
    /** Open the party for this title as soon as its player starts ("Continue with Naya"). */
    @Volatile var startOnOpen: String? = null
    /** Everyone can pause, play and skip (host's choice, sent to the guests). */
    var shared by mutableStateOf(true)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private val http by lazy { Net.withTimeouts(10, 0).newBuilder().pingInterval(25, TimeUnit.SECONDS).build() }
    @Volatile private var ws: WebSocket? = null
    @Volatile private var ref = 0
    @Volatile private var app: Context? = null
    /** Ignore the local player events caused by applying the shared state (no echo back). */
    @Volatile private var applyingUntil = 0L

    private fun req(c: Context, method: String, path: String, body: String? = null, prefer: String? = null): Pair<Int, String> {
        val t = FofAccount.tokenFor(c) ?: error("Sign in to use Watch Together.")
        return FofAccount.call(method, path, body, t, prefer)
    }

    private fun me(): String = Profiles.activeName().take(40)
    private fun myDevice(c: Context) = AccountCloud.deviceId(c)
    private fun note(text: String) { main.post { notice = text to System.currentTimeMillis() } }

    /** Starts a party for what is playing; returns the 6-digit code (or null with [error]). */
    suspend fun start(c: Context, itemId: String, title: String, kind: Kind, season: Int, ep: Int, live: Boolean, posMs: Long, playing: Boolean, quiet: Boolean = false): String? = withContext(Dispatchers.IO) {
        error = null
        app = c.applicationContext
        if (!FofAccount.signedIn) { error = "Sign in to your Fof TV account to start a watch party."; return@withContext null }
        repeat(5) {
            val code = WatchPartyLogic.newCode()
            val body = JSONObject().put("code", code).put("host_device", myDevice(c)).put("host_name", me())
                .put("item_id", itemId).put("title", title.take(200)).put("kind", kind.name).put("season", season).put("ep", ep)
                .put("live", live).put("playing", playing).put("pos_ms", posMs)
            val r = runCatching { req(c, "POST", "/rest/v1/fof_parties", body.toString(), "return=minimal") }.getOrNull()
            if (r != null && r.first in 200..299) {
                state = State(code, true, itemId, title, kind.name, season, ep, live, playing, posMs, false, me(), "", myDevice(c), FofAccount.userId.orEmpty())
                members.clear(); messages.clear(); memberInfo = emptyList(); waits.clear(); waitingFor = emptyList(); heldForWait = false
                remember(c, code, inPlayer = true)
                // Nobody is invited yet: the panel invites one person at a time (or everyone for "Continue with …")
                inviteAt = 0L; inviteTo.clear(); invited.clear()
                Presence.soon()
                listen(c, code)
                return@withContext code
            }
            if (r == null) { error = "No connection to the account service."; return@withContext null }
        }
        error = "Could not start the party. Try again."
        null
    }

    /** Joins with a code; the title opens on this TV and follows the host. Null = ok, else a readable error. */
    suspend fun join(c: Context, code: String, open: Boolean = true): String? = withContext(Dispatchers.IO) {
        app = c.applicationContext
        if (!FofAccount.signedIn) return@withContext "Sign in to your Fof TV account to join a watch party."
        val r = runCatching { req(c, "POST", "/rest/v1/rpc/fof_join_party", JSONObject().put("p_code", code).put("p_device", myDevice(c)).put("p_name", me()).toString()) }.getOrNull()
            ?: return@withContext "No connection to the account service."
        val o = runCatching { JSONObject(r.second) }.getOrNull()
        if (o?.optBoolean("ok") != true) {
            forget(c)
            val err = o?.optString("err").orEmpty()
            AutoReport.issue(c, "watch party", "join failed: " + err.ifBlank { "http " + r.first }, "body=" + r.second.take(120))
            return@withContext if (err == "no_party") "No watch party with that code (or it has ended)." else "Could not join."
        }
        val p = load(c, code) ?: return@withContext "Could not read the party.".also { AutoReport.issue(c, "watch party", "join: party could not be read") }
        askAt = 0L; askTo = ""
        if (p.ended || p.host) return@withContext if (p.ended) "Party ended." else "This TV is already hosting."
        // Commit navigation and membership together. Changing state dismisses the invite
        // composable and can cancel its coroutine before another dispatcher switch.
        withContext(Dispatchers.Main) {
            lastUpdate = System.currentTimeMillis()
            receivedAt = 0L
            members.clear(); messages.clear(); waits.clear(); waitingFor = emptyList(); shared = true
            remember(c, code, inPlayer = true)
            state = p
            if (open) openReq = p
            scope.launch {
                val appCtx = c.applicationContext
                if (state?.code != code) return@launch
                listen(appCtx, code)
                loadMembers(appCtx, code)
            }
        }
        null
    }

    private fun parse(c: Context, o: JSONObject) = State(o.optString("code"), o.optString("host_device") == myDevice(c), o.optString("item_id"), o.optString("title"), o.optString("kind"),
        o.optInt("season"), o.optInt("ep"), o.optBoolean("live"), o.optBoolean("playing"), o.optLong("pos_ms"), o.optBoolean("ended"), o.optString("host_name"),
        o.optString("state_at"), o.optString("host_device"), o.optString("host"))

    private fun load(c: Context, code: String): State? = runCatching {
        val r = req(c, "GET", "/rest/v1/fof_parties?select=*&code=eq.$code")
        JSONArray(r.second).optJSONObject(0)?.let { parse(c, it) }
    }.getOrNull()

    private fun loadMembers(c: Context, code: String) {
        val r = runCatching { req(c, "GET", "/rest/v1/fof_party_members?select=name,device,user_id&left_at=is.null&code=eq.$code") }.getOrNull() ?: return
        val a = runCatching { JSONArray(r.second) }.getOrNull() ?: return
        val list = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { Member(it.optString("name"), it.optString("device"), it.optString("user_id")) }
        if (state?.code != code) return
        memberInfo = list
        val names = list.mapNotNull { it.name.ifBlank { null } }
        main.post { if (state?.code == code && members.toList() != names) { members.clear(); members.addAll(names) } }
        // A new guest learns whether everyone may control playback
        if (state?.host == true) cast(code, JSONObject().put("t", "cfg").put("shared", shared))
    }

    /**
     * Leaves (a guest) or, for the host, hands the party to another TV on the same account so it goes on, or ends it
     * ([endForAll], or nobody to hand it to).
     */
    fun leave(c: Context, endForAll: Boolean = false) {
        val s = state ?: return
        val dev = myDevice(c)
        val heir = if (s.host && !endForAll) memberInfo.firstOrNull { it.device.isNotBlank() && it.device != dev && it.uid.isNotBlank() && it.uid == s.hostUid } else null
        state = null; members.clear(); messages.clear(); memberInfo = emptyList(); Presence.autoParty = false
        waits.clear(); waitingFor = emptyList(); heldForWait = false; countdown = 0; readyAsk = false; notReady = emptyList(); inviteAt = 0L; inviteTo.clear(); invited.clear()
        syncStatus = ""; outdated = emptyList(); peers.clear(); connected = false
        runCatching { ws?.close(1000, null) }; ws = null
        forget(c)
        scope.launch {
            runCatching {
                when {
                    heir != null -> req(c, "PATCH", "/rest/v1/fof_parties?code=eq.${s.code}",
                        JSONObject().put("host_device", heir.device).put("host_name", heir.name.take(40)).toString())
                    s.host -> req(c, "PATCH", "/rest/v1/fof_parties?code=eq.${s.code}", JSONObject().put("ended", true).toString())
                    else -> req(c, "PATCH", "/rest/v1/fof_party_members?code=eq.${s.code}&device=eq.$dev",
                        JSONObject().put("left_at", "now").toString())
                }
            }
        }
    }

    /** Someone else would take over as host if this TV leaves (another TV of the same account is in the party). */
    fun canHandOver(c: Context): Boolean {
        val s = state ?: return false
        val dev = myDevice(c)
        return s.host && memberInfo.any { it.device.isNotBlank() && it.device != dev && it.uid == s.hostUid }
    }

    fun send(c: Context, body: String) {
        val s = state ?: return
        scope.launch { runCatching { req(c, "POST", "/rest/v1/fof_party_msgs", JSONObject().put("code", s.code).put("name", me()).put("body", body.take(200)).toString(), "return=minimal") } }
    }

    /** Everyone goes back [ms] ("Did you see that?"): this TV seeks, the party follows like any skip. */
    fun rewind(player: Player, ms: Long = 10_000) { player.seekTo((player.currentPosition - ms).coerceAtLeast(0L)) }

    /** When this TV last sent an invitation for its party (0 = none). */
    @Volatile private var inviteAt = 0L
    /** Who is invited: profile ids in the account, or "*" for everyone. */
    private val inviteTo = java.util.Collections.synchronizedSet(linkedSetOf<String>())
    /** Profile id to the time this TV invited it (for "Invited" in the panel). */
    val invited = androidx.compose.runtime.mutableStateMapOf<String, Long>()

    /**
     * Invite [profileId] (null: everyone on the account): that profile's TV shows "Med invited you" with Join on any
     * screen within about 10 s.
     */
    fun sendInvite(profileId: String? = null) {
        if (state?.host != true) return
        Presence.autoParty = false
        inviteTo.add(profileId ?: "*")
        if (profileId != null) invited[profileId] = System.currentTimeMillis()
        inviteAt = System.currentTimeMillis()
        refreshAt = inviteAt
        Presence.soon()
        app?.let { Presence.publishParty(it) }
    }

    /** Ask [profileId] (who is watching something) to watch together: their TV offers "Let Med join". */
    fun askToJoin(profileId: String) {
        askTo = profileId; askAt = System.currentTimeMillis()
        asked[profileId] = askAt
        Presence.soon()
    }

    /** Asking marker for the presence row ("ask:<time>:<profile id>", 3 minutes), when this TV is not hosting. */
    val askTag: String get() = if (askAt > 0L && System.currentTimeMillis() - askAt < 180_000 && askTo.isNotBlank()) "ask:$askAt:$askTo" else ""

    /** The presence row's marker: an invitation from this TV's party, otherwise a request to join someone. */
    val presenceTag: String get() = inviteTag.ifBlank { askTag }

    /** Recently asked [profileId] to watch together, so its invitation is joined without a question. */
    fun askedRecently(profileId: String): Boolean = asked[profileId]?.let { System.currentTimeMillis() - it < 180_000 } == true

    /** Invitation marker for the presence row: "invite:<time>:<ids or *>" while this TV hosts a party it invited to. */
    val inviteTag: String get() = if (state?.host == true && inviteAt > 0L && inviteTo.isNotEmpty()) "invite:$inviteAt:" + synchronized(inviteTo) { inviteTo.joinToString(",") } else ""

    /** Host: whether guests may pause, play and skip too. */
    fun setEveryoneControls(on: Boolean) {
        shared = on
        val s = state ?: return
        if (s.host) cast(s.code, JSONObject().put("t", "cfg").put("shared", on))
    }

    // ---------------------------------------------------------------- restart

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("fof_party", Context.MODE_PRIVATE)

    private fun remember(c: Context, code: String, inPlayer: Boolean) {
        prefs(c).edit().putString("code", code).putLong("at", System.currentTimeMillis()).putBoolean("in_player", inPlayer)
            .putBoolean("auto", Presence.autoParty).apply()
    }

    private fun forget(c: Context) { prefs(c).edit().clear().apply() }

    /**
     * After the app or TV restarted: back into the party it was in (in the last 10 minutes, while its player was open).
     * A guest's title opens again at the host's spot; the host takes the party up again without opening anything.
     */
    fun resume(c: Context) {
        if (state != null || !FofAccount.signedIn) return
        val p = prefs(c)
        val code = p.getString("code", null) ?: return
        if (!p.getBoolean("in_player", false) || System.currentTimeMillis() - p.getLong("at", 0L) > 10 * 60_000L) { forget(c); return }
        app = c.applicationContext
        scope.launch {
            val s = load(c, code)
            if (s == null || s.ended) { forget(c); return@launch }
            if (s.host) {
                state = s
                Presence.autoParty = p.getBoolean("auto", false)
                lastUpdate = System.currentTimeMillis()
                listen(c, code)
                loadMembers(c, code)
            } else if (join(c, code) == null) note(if (s.hostName.isBlank()) "Back in the watch party" else "Back in ${s.hostName}'s watch party")
        }
    }

    // ---------------------------------------------------------------- player sync

    @Volatile private var lastPush = 0L
    @Volatile private var bound: Player? = null
    /** Guest: when the last state arrived here (for where the host is now). */
    @Volatile private var receivedAt = 0L
    @Volatile private var baseSpeed = 1f

    /** Position to share: for live, the distance from the live edge (or -1 when the stream has none). */
    fun posOf(player: Player, live: Boolean): Long =
        if (!live) player.currentPosition
        else if (player.isCurrentMediaItemLive) player.currentLiveOffset.takeIf { it != C.TIME_UNSET } ?: -1L else -1L

    /** Host: the player's state goes to the party (on play, pause, seek, and every 5 s from [tick]). */
    fun push(c: Context, playing: Boolean, posMs: Long, force: Boolean = false) {
        val s = state ?: return
        if (!s.host || s.ended) return
        val now = System.currentTimeMillis()
        if (!force && now - lastPush < 1_000) return
        lastPush = now
        state = State(s.code, true, s.itemId, s.title, s.kind, s.season, s.ep, s.live, playing, posMs, false, s.hostName, "", s.hostDevice, s.hostUid)
        scope.launch {
            runCatching { req(c, "PATCH", "/rest/v1/fof_parties?code=eq.${s.code}",
                JSONObject().put("playing", playing).put("pos_ms", posMs).put("state_at", "now").toString()) }
        }
    }

    /** Host moved to another episode of the same show: the party (and every guest) moves with it. */
    private fun moveTo(c: Context, season: Int, ep: Int) {
        val s = state ?: return
        state = State(s.code, true, s.itemId, s.title, s.kind, season, ep, s.live, true, 0L, false, s.hostName, "", s.hostDevice, s.hostUid)
        waits.clear(); waitingFor = emptyList(); heldForWait = false
        scope.launch {
            runCatching { req(c, "PATCH", "/rest/v1/fof_parties?code=eq.${s.code}",
                JSONObject().put("season", season).put("ep", ep).put("playing", true).put("pos_ms", 0).put("state_at", "now").toString()) }
        }
    }

    /** Follows the player that plays [itemId] (host sends, guests follow and may control). Returns the detach action. */
    fun attach(c: Context, player: Player, itemId: String, season: Int, ep: Int): () -> Unit {
        app = c.applicationContext
        state?.let { s ->
            if (s.host && s.itemId == itemId && (season > 0 || ep > 0) && (s.season != season || s.ep != ep)) moveTo(c, season, ep)
        }
        bound = player
        baseSpeed = player.playbackParameters.speed
        state?.takeIf { owns(itemId, season, ep) }?.let { remember(c, it.code, inPlayer = true) }
        var waitSent = false
        val waitCheck = Runnable {
            val s = state
            if (s != null && !s.host && !s.live && owns(itemId, season, ep) && player.playbackState == Player.STATE_BUFFERING && !waitSent) {
                waitSent = true
                cast(s.code, JSONObject().put("t", "wait").put("on", true))
            }
        }
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val s = state ?: return
                if (!s.host || !owns(itemId, season, ep) || System.currentTimeMillis() <= applyingUntil) return
                // The host pressed play while everyone waited: no more waiting
                if (isPlaying && heldForWait) { heldForWait = false; waits.clear(); updateHold(c) }
                push(c, isPlaying, posOf(player, s.live), true)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // Guest pressed play or pause: everyone does it
                val s = state ?: return
                if (s.host || s.live || !shared || countdown > 0 || !owns(itemId, season, ep)) return
                if (reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST || System.currentTimeMillis() <= applyingUntil) return
                cast(s.code, JSONObject().put("t", "ctl").put("playing", playWhenReady).put("pos", player.currentPosition))
            }

            override fun onPositionDiscontinuity(o: Player.PositionInfo, n: Player.PositionInfo, reason: Int) {
                if (reason != Player.DISCONTINUITY_REASON_SEEK || !owns(itemId, season, ep) || System.currentTimeMillis() <= applyingUntil) return
                val s = state ?: return
                if (s.host) push(c, player.isPlaying, posOf(player, s.live), true)
                else if (!s.live && shared && countdown == 0 && receivedAt > 0L && kotlin.math.abs(player.currentPosition - hostNow(s)) > 4_000) {
                    // A real skip on this TV (a reload at the same spot is not sent)
                    cast(s.code, JSONObject().put("t", "ctl").put("playing", player.playWhenReady).put("pos", player.currentPosition))
                }
            }

            override fun onPlaybackStateChanged(st: Int) {
                // Guest loading: the others wait for it (after 1 s, so short hiccups do not stop everyone)
                val s = state ?: return
                if (s.host || s.live || !owns(itemId, season, ep)) return
                main.removeCallbacks(waitCheck)
                if (st == Player.STATE_BUFFERING) main.postDelayed(waitCheck, 1_000)
                else if (waitSent) { waitSent = false; cast(s.code, JSONObject().put("t", "wait").put("on", false)) }
            }
        }
        player.addListener(l)
        follower = { s, latencyMs -> if (owns(itemId, season, ep)) apply(player, s, latencyMs) }
        // A host waiting on pause sends no progress events. Apply the initial
        // snapshot once the guest's stream is ready, even if the socket is quiet.
        fun initialSync() {
            val s = state ?: return
            if (!s.host && owns(itemId, season, ep) && player.playbackState == Player.STATE_READY)
                apply(player, s, WatchPartyLogic.ageMs(s.stateAt, System.currentTimeMillis()))
        }
        val initial = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    player.removeListener(this)
                    initialSync()
                }
            }
        }
        if (player.playbackState == Player.STATE_READY) initialSync() else player.addListener(initial)
        // Guest: keep within a fraction of a second of the host between its updates
        val drift = object : Runnable {
            override fun run() {
                keepInStep(player, itemId, season, ep)
                main.postDelayed(this, 1_000)
            }
        }
        main.postDelayed(drift, 1_000)
        return {
            player.removeListener(initial)
            player.removeListener(l)
            main.removeCallbacks(waitCheck); main.removeCallbacks(drift)
            if (waitSent) state?.let { cast(it.code, JSONObject().put("t", "wait").put("on", false)) }
            if (player.playbackParameters.speed != baseSpeed) runCatching { player.setPlaybackSpeed(baseSpeed) }
            follower = null
            if (bound === player) bound = null
            app?.let { a -> state?.let { remember(a, it.code, inPlayer = false) } }
        }
    }

    /** Where the host is now by its last state (guest). */
    private fun hostNow(s: State): Long =
        if (s.playing) s.posMs + (System.currentTimeMillis() - receivedAt).coerceAtLeast(0L) + 400 else s.posMs

    private fun keepInStep(player: Player, itemId: String, season: Int, ep: Int) {
        val s = state
        // Not while the automatic subtitle sync listens: it measures the sound at normal speed
        val follow = s != null && !s.host && !s.live && owns(itemId, season, ep) && countdown == 0 && receivedAt > 0L && !SpeechTap.listening &&
            s.playing && player.isPlaying && System.currentTimeMillis() - receivedAt < 12_000
        if (s == null || !follow) {
            if (s?.host != true && player.playbackParameters.speed != baseSpeed) runCatching { player.setPlaybackSpeed(baseSpeed) }
            if (s != null && !s.host) syncStatus = when {
                reconnecting || !connected -> "Reconnecting …"
                countdown > 0 -> "Starting together"
                !s.playing -> "Paused together"
                !player.isPlaying -> "Loading …"
                else -> syncStatus.ifBlank { "In sync" }
            }
            return
        }
        val gap = hostNow(s) - player.currentPosition
        syncStatus = if (reconnecting || !connected) "Reconnecting …" else if (kotlin.math.abs(gap) <= 400) "In sync" else "Catching up"
        if (kotlin.math.abs(gap) > 2_000) {
            app?.let { AutoReport.issue(it, "watch party", "guest drifted more than 2 s",
                "gap=" + gap + "ms age=" + (System.currentTimeMillis() - receivedAt) + "ms v=" + BuildConfig.VERSION_NAME) }
            applyingUntil = System.currentTimeMillis() + 1_500
            player.setPlaybackSpeed(baseSpeed)
            player.seekTo(hostNow(s))
            return
        }
        val want = WatchPartyLogic.catchUpSpeed(gap) * baseSpeed
        if (kotlin.math.abs(player.playbackParameters.speed - want) > 0.005f) player.setPlaybackSpeed(want)
    }

    // Independent of progress saves, including while paused. Recover missed
    // membership events and keep a pending invitation visible to the other TV.
    private var rosterAt = 0L
    private var refreshAt = 0L
    fun maintain(c: Context) {
        val s = state ?: return
        val now = System.currentTimeMillis()
        if (s.host && now - rosterAt >= 10000L) {
            rosterAt = now
            scope.launch { loadMembers(c.applicationContext, s.code) }
        }
        if (s.host && WatchPartyLogic.renewInvite(inviteTag, now - refreshAt)) {
            refreshAt = now
            Presence.publishParty(c)
        }
        if (!connected && !reconnecting && now - lastUpdate > 15000L) reconnect(c, s.code, "channel unavailable")
    }

    /** Host: periodic state while playing (from the player's tick); guest: safety net for a silent connection. */
    fun tick(c: Context, player: Player, itemId: String, season: Int, ep: Int) {
        val s = state ?: return
        if (owns(itemId, season, ep)) saveTogether(c, player, s)
        if (s.host) syncStatus = if (reconnecting || !connected) "Reconnecting …" else if (waitingFor.isNotEmpty()) "Waiting for " + waitingFor.joinToString(", ") else "In sync"
        if (s.host && owns(itemId, season, ep)) {
            if (player.isPlaying && System.currentTimeMillis() - lastPush > (if (s.live) 10_000 else 5_000)) push(c, true, posOf(player, s.live), true)
            remember(c, s.code, inPlayer = true)
        }
        // A playing host sends every 5 s; after 15 s without any update (60 s while paused) the live connection is taken
        // as dead (it can close without an error, e.g. when its sign-in pass expires): read again, reconnect
        if (!s.host && !s.live && owns(itemId, season, ep) && System.currentTimeMillis() - lastUpdate > (if (s.playing) 15_000L else 60_000L)) {
            lastUpdate = System.currentTimeMillis()
            reconnect(c, s.code, "no update for 15 s")
        }
    }

    fun owns(itemId: String, season: Int, ep: Int): Boolean {
        val s = state ?: return false
        return s.itemId == itemId && (s.season == 0 && s.ep == 0 || (s.season == season && s.ep == ep))
    }

    @Volatile private var follower: ((State, Long) -> Unit)? = null

    /** Guest follows the shared state. [latencyMs]: how old the host's position is. */
    private fun apply(player: Player, s: State, latencyMs: Long) {
        if (s.host) return
        main.post {
            if (bound !== player || state?.code != s.code || state?.host != false) return@post
            if (s.live) {
                // Live: the same distance from the live edge as the host, where this stream can seek
                if (s.posMs < 0 || !player.isCurrentMediaItemLive || !player.isCurrentMediaItemSeekable) return@post
                val mine = player.currentLiveOffset.takeIf { it != C.TIME_UNSET } ?: return@post
                if (kotlin.math.abs(mine - s.posMs) > 3_000) {
                    applyingUntil = System.currentTimeMillis() + 1_500
                    player.seekTo(player.currentPosition + (mine - s.posMs))
                }
                return@post
            }
            if (countdown > 0) return@post
            receivedAt = System.currentTimeMillis() - (latencyMs - 400).coerceAtLeast(0L)
            applyingUntil = System.currentTimeMillis() + 1_500
            val want = WatchPartyLogic.target(s.posMs, s.playing, latencyMs)
            if (WatchPartyLogic.needsSeek(player.currentPosition, want)) player.seekTo(want)
            if (s.playing && !player.playWhenReady) player.play()
            if (!s.playing && player.playWhenReady) player.pause()
        }
    }

    // ---------------------------------------------------------------- wait for everyone, controls, countdown (host)

    /** Guests still loading (device to name and since when). */
    private val waits = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
    @Volatile private var heldForWait = false

    private fun updateHold(c: Context) {
        val s = state ?: return
        if (!s.host) return
        val now = System.currentTimeMillis()
        // A TV that keeps loading for 25 s is not waited for any longer
        waits.entries.removeAll { now - it.value.second > 25_000 }
        val names = waits.values.map { it.first.ifBlank { "another TV" } }.distinct()
        val p = bound
        if (names.isNotEmpty() && p != null && p.playWhenReady && !heldForWait && !s.live) {
            heldForWait = true
            p.pause()
        } else if (names.isEmpty() && heldForWait) {
            heldForWait = false
            if (p != null) startTogether(c, p.currentPosition)
        }
        if (names != waitingFor) {
            waitingFor = names
            cast(s.code, JSONObject().put("t", "hold").put("names", JSONArray(names)))
        }
        if (names.isNotEmpty()) main.postDelayed({ updateHold(c) }, 25_500)
    }

    /** 3-2-1 and everyone plays from [pos] together (host). */
    fun startTogether(c: Context, pos: Long) {
        val s = state ?: return
        if (!s.host || s.live) return
        cast(s.code, JSONObject().put("t", "cd").put("pos", pos))
        runCountdown(pos) { p -> push(c, true, p.currentPosition, true) }
    }

    private fun runCountdown(pos: Long, done: (Player) -> Unit = {}) {
        val p = bound ?: return
        applyingUntil = System.currentTimeMillis() + 4_000
        p.pause()
        if (kotlin.math.abs(p.currentPosition - pos) > 500) p.seekTo(pos)
        countdown = 3
        main.postDelayed({ countdown = 2 }, 1_000)
        main.postDelayed({ countdown = 1 }, 2_000)
        main.postDelayed({
            countdown = 0
            if (bound === p) {
                applyingUntil = System.currentTimeMillis() + 1_000
                p.play()
                receivedAt = System.currentTimeMillis()
                done(p)
            }
        }, 3_000)
    }

    private fun onCast(c: Context, from: String, name: String, m: JSONObject) {
        val s = state ?: return
        when (m.optString("t")) {
            "wait" -> if (s.host) {
                if (m.optBoolean("on")) waits[from] = name to System.currentTimeMillis() else waits.remove(from)
                updateHold(c)
            }
            "ctl" -> if (s.host && shared && !s.live) {
                val p = bound ?: return
                if (!owns(s.itemId, s.season, s.ep)) return
                val playing = m.optBoolean("playing")
                val pos = m.optLong("pos", p.currentPosition)
                val skipped = WatchPartyLogic.needsSeek(p.currentPosition, pos)
                applyingUntil = System.currentTimeMillis() + 1_500
                if (skipped) p.seekTo(pos)
                if (playing) { heldForWait = false; p.play() } else p.pause()
                push(c, playing, pos, true)
                if (name.isNotBlank()) note(if (skipped && pos < s.posMs) "$name went back" else if (skipped) "$name skipped" else if (playing) "$name pressed play" else "$name paused")
            }
            "cfg" -> if (!s.host) shared = m.optBoolean("shared", true)
            "hold" -> if (!s.host) {
                val a = m.optJSONArray("names")
                waitingFor = (0 until (a?.length() ?: 0)).map { a!!.optString(it) }.filter { it.isNotBlank() && it != me() }
            }
            "cd" -> if (!s.host && !s.live) { readyAsk = false; runCountdown(m.optLong("pos")) }
            "hi", "hi2" -> onHello(c, from, name, m)
            "rq" -> if (!s.host) readyAsk = true
            "rqx" -> if (!s.host) readyAsk = false
            "rdy" -> if (s.host) onReady(c, from)
        }
    }

    // ---------------------------------------------------------------- ready check (host asks, everyone presses Ready)

    private val readyFrom = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** Host: everyone pauses and gets a Ready button; when all pressed it, 3-2-1 and everyone plays. */
    fun askReady(c: Context) {
        val s = state ?: return
        if (!s.host || s.live) return
        val p = bound ?: return
        if (memberInfo.isEmpty()) { startTogether(c, p.currentPosition); return }
        applyingUntil = System.currentTimeMillis() + 1_500
        p.pause()
        push(c, false, p.currentPosition, true)
        readyFrom.clear()
        notReady = memberInfo.map { it.name.ifBlank { "another TV" } }.distinct()
        cast(s.code, JSONObject().put("t", "rq"))
    }

    /** Guest pressed Ready. */
    fun sendReady() {
        val s = state ?: return
        readyAsk = false
        cast(s.code, JSONObject().put("t", "rdy"))
    }

    /** Host: stop waiting for Ready and start now. */
    fun startNow(c: Context) {
        notReady = emptyList(); readyFrom.clear()
        state?.let { if (it.host) cast(it.code, JSONObject().put("t", "rqx")) }
        bound?.let { startTogether(c, it.currentPosition) }
    }

    private fun onReady(c: Context, from: String) {
        if (notReady.isEmpty()) return
        readyFrom.add(from)
        val left = memberInfo.filter { it.device !in readyFrom }
        notReady = left.map { it.name.ifBlank { "another TV" } }.distinct()
        if (left.isEmpty()) { notReady = emptyList(); readyFrom.clear(); bound?.let { startTogether(c, it.currentPosition) } }
    }

    // ---------------------------------------------------------------- watched together (Continue with …)

    class Together(val itemId: String, val title: String, val season: Int, val ep: Int, val posMs: Long, val with: String, val at: Long)

    private fun saveTogether(c: Context, player: Player, s: State) {
        if (s.live) return
        val others = (if (s.host) members.toList() else listOf(s.hostName) + members).filter { it.isNotBlank() && it != me() }.distinct()
        if (others.isEmpty() || player.currentPosition < 60_000) return
        val o = JSONObject().put("item", s.itemId).put("title", s.title).put("s", s.season).put("e", s.ep)
            .put("pos", player.currentPosition).put("dur", player.duration).put("with", others.joinToString(", ")).put("at", System.currentTimeMillis())
        Profiles.sp(c, "fof_party_hist").edit().putString("last", o.toString()).apply()
    }

    /** What this profile last watched in a party (last 14 days, not finished), for "Continue with …" on Home. */
    fun lastTogether(c: Context): Together? = runCatching {
        val o = JSONObject(Profiles.sp(c, "fof_party_hist").getString("last", null) ?: return null)
        val dur = o.optLong("dur")
        if (System.currentTimeMillis() - o.optLong("at") > 14 * 86_400_000L) return null
        if (dur > 0 && o.optLong("pos") > dur - 5 * 60_000L) return null
        Together(o.optString("item"), o.optString("title"), o.optInt("s"), o.optInt("e"), o.optLong("pos"), o.optString("with"), o.optLong("at"))
    }.getOrNull()

    fun clearTogether(c: Context) { Profiles.sp(c, "fof_party_hist").edit().remove("last").apply() }

    /** Realtime broadcast to the other TVs in the party (not stored). */
    private fun cast(code: String, m: JSONObject) {
        val w = ws ?: return
        val c = app ?: return
        m.put("from", myDevice(c)).put("name", me())
        runCatching {
            w.send(JSONObject().put("topic", "realtime:party-$code").put("event", "broadcast").put("ref", (++ref).toString())
                .put("payload", JSONObject().put("type", "broadcast").put("event", "fof").put("payload", m)).toString())
        }
    }

    // ---------------------------------------------------------------- realtime

    /** The realtime channel is joined. */
    @Volatile private var connected = false
    /** Other TVs' versions (device to name and version code), from their hello. */
    private val peers = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()

    private fun hello(code: String, answer: Boolean) {
        cast(code, JSONObject().put("t", if (answer) "hi2" else "hi").put("v", BuildConfig.VERSION_CODE.toLong()).put("vn", BuildConfig.VERSION_NAME))
    }

    private fun onHello(c: Context, from: String, name: String, m: JSONObject) {
        val v = m.optLong("v")
        peers[from] = name to v
        if (m.optString("t") == "hi") state?.let { hello(it.code, answer = true) }
        val mine = BuildConfig.VERSION_CODE.toLong()
        outdated = peers.values.filter { it.second in 1 until mine }.map { it.first.ifBlank { "another TV" } }.distinct()
        if (v > mine) {
            note("Your TV has an older Fof TV – updating")
            scope.launch { runCatching { AppUpdate.check(c) } }
        }
        if (v in 1 until mine) AutoReport.issue(c, "watch party", "party with an older version", "mine=" + BuildConfig.VERSION_NAME + " theirs=" + m.optString("vn"))
    }

    /** Last time the party's state arrived (live update or read). */
    @Volatile private var lastUpdate = 0L
    @Volatile private var reconnecting = false
    @Volatile private var lastReconnect = 0L

    /** Reads the party again (a guest follows it, using the real age of the host's position) and reopens the connection. */
    private fun reconnect(c: Context, code: String, why: String = "") {
        if (reconnecting) return
        reconnecting = true
        connected = false
        if (why.isNotBlank()) AutoReport.issue(c, "watch party", "reconnect: $why", "v=" + BuildConfig.VERSION_NAME)
        scope.launch {
            try {
                // At most one reconnect every 5 s, so a channel the server keeps refusing cannot loop
                val wait = lastReconnect + 5_000 - System.currentTimeMillis()
                if (wait > 0) kotlinx.coroutines.delay(wait)
                lastReconnect = System.currentTimeMillis()
                if (state?.code != code) return@launch
                load(c, code)?.let { s -> onState(c, s, 400 + WatchPartyLogic.ageMs(s.stateAt, System.currentTimeMillis())) }
                if (state?.code == code) listen(c, code)
            } finally { reconnecting = false }
        }
    }

    /** A new shared state arrived (live update or read). */
    private fun onState(c: Context, s: State, latencyMs: Long) {
        val cur = state ?: return
        if (s.code != cur.code) return
        lastUpdate = System.currentTimeMillis()
        if (s.ended) {
            if (!cur.host) { main.post { error = "The host ended the watch party." }; leave(c) }
            return
        }
        // The host's own changes come back here: nothing new
        if (cur.host && s.host) return
        state = s
        if (!cur.host && s.host) { note("You're the host now"); return }
        if (!s.host && s.itemId == cur.itemId && (s.season > 0 || s.ep > 0) && (s.season != cur.season || s.ep != cur.ep)) {
            main.post { epReq = s.season to s.ep }
            return
        }
        follower?.invoke(s, latencyMs)
    }

    private fun listen(c: Context, code: String) {
        if (state?.code != code) return
        runCatching { ws?.close(1000, null) }
        val token = FofAccount.tokenFor(c) ?: return
        lastUpdate = System.currentTimeMillis()
        connected = false
        val url = FofAccount.URL.replace("https://", "wss://") + "/realtime/v1/websocket?apikey=" + FofAccount.publicKey + "&vsn=1.0.0"
        ws = http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val changes = JSONArray()
                for (t in listOf("fof_parties", "fof_party_msgs", "fof_party_members"))
                    changes.put(JSONObject().put("event", "*").put("schema", "public").put("table", t).put("filter", "code=eq.$code"))
                val config = JSONObject().put("postgres_changes", changes).put("broadcast", JSONObject().put("self", false).put("ack", false))
                webSocket.send(JSONObject().put("topic", "realtime:party-$code").put("event", "phx_join").put("ref", (++ref).toString())
                    .put("payload", JSONObject().put("access_token", token).put("config", config)).toString())
                Thread {
                    var sent = token
                    while (ws === webSocket) {
                        runCatching { Thread.sleep(25_000) }
                        if (ws !== webSocket) break
                        webSocket.send(JSONObject().put("topic", "phoenix").put("event", "heartbeat").put("payload", JSONObject()).put("ref", (++ref).toString()).toString())
                        // The channel closes when its sign-in pass expires: hand it the renewed pass, as the Supabase
                        // client does (tokenFor renews it about 2 min before it runs out)
                        val fresh = runCatching { FofAccount.tokenFor(c) }.getOrNull()
                        if (fresh != null && fresh != sent) {
                            webSocket.send(JSONObject().put("topic", "realtime:party-$code").put("event", "access_token").put("ref", (++ref).toString())
                                .put("payload", JSONObject().put("access_token", fresh)).toString())
                            sent = fresh
                        }
                    }
                }.apply { isDaemon = true }.start()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val o = runCatching { JSONObject(text) }.getOrNull() ?: return
                if (ws !== webSocket) return
                val event = o.optString("event")
                // The server closed our channel (e.g. expired pass) while the socket stays open: read again, rejoin
                if (o.optString("topic") == "realtime:party-$code" && (event == "phx_close" || event == "phx_error" ||
                        (event == "system" && o.optJSONObject("payload")?.optString("status") == "error"))) {
                    reconnect(c, code, if (event == "system") "server: " + o.optJSONObject("payload")?.optString("message").orEmpty().take(80) else event)
                    return
                }
                // Our channel is joined: say hello with this TV's version (the others answer with theirs)
                if (event == "phx_reply" && o.optString("topic") == "realtime:party-$code") {
                    val ok = o.optJSONObject("payload")?.optString("status") == "ok"
                    if (ok && !connected) { connected = true; main.postDelayed({ hello(code, answer = false) }, 800) }
                    if (!ok) {
                        val why = o.optJSONObject("payload")?.optJSONObject("response")?.toString()?.take(160).orEmpty()
                        // "unmatched topic": the server no longer has our channel on this socket (it answered a heartbeat
                        // pass or a message for it), so nothing arrives until the 15 s watchdog. Join again now (#216).
                        if (why.contains("unmatched topic")) { reconnect(c, code, "channel not joined (unmatched topic)"); return }
                        AutoReport.issue(c, "watch party", "channel join refused", why)
                    }
                }
                if (event == "broadcast") {
                    val p = o.optJSONObject("payload") ?: return
                    if (p.optString("event") != "fof") return
                    val m = p.optJSONObject("payload") ?: return
                    val from = m.optString("from")
                    if (from.isBlank() || from == myDevice(c)) return
                    main.post { onCast(c, from, m.optString("name"), m) }
                    return
                }
                if (event != "postgres_changes") return
                val d = o.optJSONObject("payload")?.optJSONObject("data") ?: return
                val rec = d.optJSONObject("record") ?: return
                when (d.optString("table")) {
                    "fof_parties" -> onState(c, parse(c, rec), 400)
                    "fof_party_msgs" -> main.post {
                        messages.add(Msg(rec.optString("name"), rec.optString("body"), System.currentTimeMillis()))
                        while (messages.size > 20) messages.removeAt(0)
                    }
                    "fof_party_members" -> loadMembers(c, code)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (ws !== webSocket) return
                // Reconnect after a pause while the party is on (the state is read again, so nothing is missed)
                lastReconnect = System.currentTimeMillis()
                reconnect(c, code, "socket failure: " + t.javaClass.simpleName)
            }
        })
    }
}

/** Pure parts (tested). */
object WatchPartyLogic {
    fun renewInvite(tag: String, elapsed: Long): Boolean = tag.isNotBlank() && elapsed >= 20000L
    fun startPosition(host: Long?, local: Long?): Long = (host ?: local ?: 0L).coerceAtLeast(0L)

    private val rnd = java.security.SecureRandom()
    fun newCode(): String = (100000 + rnd.nextInt(900000)).toString()

    /** Where the guest should be: the host's position plus the travel time while playing. */
    fun target(hostPosMs: Long, playing: Boolean, latencyMs: Long): Long = if (playing) hostPosMs + latencyMs else hostPosMs

    /** More than 2.5 s apart: seek (smaller gaps are closed by [catchUpSpeed], so the picture does not jump). */
    fun needsSeek(currentMs: Long, targetMs: Long): Boolean = kotlin.math.abs(currentMs - targetMs) > 2_500

    /**
     * Speed that closes a small gap ([gapMs] = host minus this TV; positive = behind) in a few seconds: within 0.25 s
     * normal speed, otherwise up to 8 % faster or slower (1 s behind is caught up in about 13 s, sound keeps its pitch).
     */
    fun catchUpSpeed(gapMs: Long): Float =
        if (kotlin.math.abs(gapMs) <= 250) 1f else (1f + gapMs / 12_500f).coerceIn(0.92f, 1.08f)

    /**
     * How long ago the host's state was saved ([stateAt] from the server, e.g. "2026-12-08T03:10:12.123456+00:00" or
     * "2026-12-08 03:10:12.12+00"), kept within 0..10 s so a wrong TV clock cannot make the guest jump far. 0 if unreadable.
     */
    fun ageMs(stateAt: String, nowMs: Long): Long {
        val m = Regex("^(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d+))?(?:([+-])(\\d{2}):?(\\d{2})?|Z)?$").find(stateAt.trim()) ?: return 0L
        val g = m.groupValues
        val cal = java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("UTC"))
        cal.clear()
        cal.set(g[1].toInt(), g[2].toInt() - 1, g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toInt())
        var at = cal.timeInMillis + (g[7].padEnd(3, '0').take(3).ifEmpty { "0" }.toLong())
        if (g[8].isNotEmpty()) {
            val off = (g[9].toLong() * 60 + (g[10].ifEmpty { "0" }.toLong())) * 60_000
            at -= if (g[8] == "+") off else -off
        }
        return (nowMs - at).coerceIn(0L, 10_000L)
    }
}
