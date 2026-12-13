package com.ipvio.stream

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Phone search: the TV serves a small web page ([RemoteLogic.page]); on the phone you search movies, series and channels
 * and start them on the TV. This object connects the phone's requests ([handle]) with the app:
 * search in the loaded playlist, start via [playReq] (MainActivity), control of the running player.
 */
object RemoteHub {
    class Play(val id: String, val season: Int, val ep: Int)

    /** Requested by the phone, picked up by MainActivity. */
    var playReq by mutableStateOf<Play?>(null)
    /** Counts up when the phone presses "Stop" (MainActivity then closes the player). */
    var closeTick by mutableIntStateOf(0)
        private set
    /** Is the server running? (for the display) */
    var active by mutableStateOf(false)
        private set
    var server: PhoneImport? = null
        private set

    /** The running player while the screen is open (set by PlayerScreen). */
    @Volatile var player: Player? = null
    @Volatile var nowTitle: String = ""
    @Volatile var nowLive: Boolean = false

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var appCtx: Context? = null
    /** Last time a phone used the page (any call but the state poll) and sent a sign-in: progress on the TV sign-in screen. */
    @Volatile var phoneAt = 0L
    @Volatile var phoneSignInAt = 0L

    /** Context for the volume button when commands come from the account ("Play on TV") and the phone page is off. */
    fun attach(ctx: Context) { if (appCtx == null) appCtx = ctx.applicationContext }

    fun start(ctx: Context): PhoneImport? {
        appCtx = ctx.applicationContext
        server?.let { if (active) return it }
        val s = PhoneImport { }
        s.onList = { name, bytes -> main.post { if (FofAccount.signedIn) appCtx?.let { ListImportApply.run(it, name, bytes) } } }
        s.api = { name, q ->
            // The phone opened the page or used it: close the QR card on the TV (it would otherwise stay in front of the player).
            // "state" is polled all the time and must not count.
            if (name != "state") { phoneAt = System.currentTimeMillis(); main.post { RemoteUi.show = false } }
            runCatching { handle(name, q) }.getOrNull()
        }
        // Avatar photo from the phone page, and the saved photos shown on that page
        s.apiPost = { what, q, body -> appCtx?.let { c -> runCatching {
            if (what == "acct") {
                phoneSignInAt = System.currentTimeMillis()
                val o = org.json.JSONObject(String(body, Charsets.UTF_8))
                kotlinx.coroutines.runBlocking { AccountWeb.go(c, o.keys().asSequence().associateWith { k -> o.optString(k) }) }
            } else if (FofAccount.signedIn) AccountWeb.avatarUpload(c, q, body) else null
        }.getOrNull() } }
        s.image = { path ->
            val id = Regex("^p(\\d{1,3})\\.jpg$").find(path.substringBefore('?'))?.groupValues?.get(1)?.toIntOrNull()
            if (!FofAccount.signedIn) null else appCtx?.let { c -> id?.let { ProfileAvatars.photoBytes(c, it) } }?.let { it to "image/jpeg" }
        }
        if (!s.start()) return null
        server = s
        active = true
        return s
    }

    fun stop() {
        server?.stop()
        server = null
        active = false
    }

    /** Run on the main thread and wait (the player may only be touched there). */
    private fun <T> onMain(def: T, f: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return f()
        var r = def
        val l = CountDownLatch(1)
        main.post { try { r = f() } catch (_: Throwable) { } finally { l.countDown() } }
        l.await(2, TimeUnit.SECONDS)
        return r
    }

    private fun itemJson(i: Item) = RemoteLogic.item(i.id, i.title, i.year, qualityOf(i), i.group)

    /** Live channel for the phone: like [itemJson] plus favorite flag and the running show (from the loaded XMLTV, no network). */
    private fun liveJson(i: Item): String {
        val cur = Epg.current(Xmltv.forChannel(i.tvgId))
        return RemoteLogic.live(itemJson(i), Library.isFav(i.id), cur?.title, cur?.start ?: 0L, cur?.end ?: 0L)
    }

    private fun handle(name: String, q: Map<String, String>): String? {
        if (!FofAccount.signedIn) return if (name == "acct") """{"signedIn":false,"avatars":[]}""" else null
        val all = PlaylistStore.channels
        return when (name) {
            "search" -> {
                if (all.isEmpty()) return "{\"loading\":true}"
                val (m, s, l) = SearchCache.build(all).find(q["q"].orEmpty().take(80))
                "{\"nm\":${m.size},\"ns\":${s.size},\"nl\":${l.size}," +
                    "\"m\":" + RemoteLogic.arr(m.take(LIMIT).map(::itemJson)) +
                    ",\"s\":" + RemoteLogic.arr(s.take(LIMIT).map(::itemJson)) +
                    ",\"l\":" + RemoteLogic.arr(l.take(LIMIT).map(::liveJson)) + "}"
            }
            "resume" -> {
                val byId = all.associateBy { it.id }
                RemoteLogic.arr(WatchStore.entries.mapNotNull { e ->
                    val it = byId[e.itemId] ?: return@mapNotNull null
                    if (it.kind == Kind.LIVE) return@mapNotNull null
                    var s = e.season; var n = e.ep
                    if (it.kind == Kind.SERIES && s == 0 && n == 0) ResumeLogic.seasonEp(e.title)?.let { p -> s = p.first; n = p.second }
                    val pct = if (e.dur > 0) (e.pos * 100 / e.dur).toInt() else 0
                    RemoteLogic.resume(it.id, it.title, if (it.kind == Kind.SERIES) "s" else "m", s, n, pct)
                }.take(LIMIT))
            }
            // Fof TV settings website (/s)
            "cfg" -> { val c = appCtx ?: return "{\"err\":\"TV not ready\"}"; SettingsWeb.state(c) }
            "cfgset" -> { val c = appCtx ?: return "{\"err\":\"TV not ready\"}"; SettingsWeb.set(c, q["k"].orEmpty(), q["id"].orEmpty().take(500), q["v"].orEmpty().take(20)) }
            // Family account (phone settings page): state, sign up / sign in with name, avatar and invite code, invite, share
            "acct" -> { val c = appCtx ?: return "{\"err\":\"TV not ready\"}"; AccountWeb.state(c) }
            "acctgo" -> "{\"err\":\"Update this page: reload it on the phone.\"}"
            "acctinv" -> { val c = appCtx ?: return "{\"err\":\"TV not ready\"}"; kotlinx.coroutines.runBlocking { AccountWeb.invite(c, q["n"]?.toIntOrNull() ?: 1) } }
            "avstate" -> { val c = appCtx ?: return "{\"err\":\"TV not ready\"}"; AccountWeb.avatarState(c) }
            "acctprob" -> { val c = appCtx ?: return "{\"err\":\"TV not ready\"}"; kotlinx.coroutines.runBlocking { AccountWeb.problems(c) } }
            "acctshare" -> { val c = appCtx ?: return "{\"err\":\"TV not ready\"}"; kotlinx.coroutines.runBlocking { AccountWeb.share(c) } }
            "acctout" -> { val c = appCtx ?: return "{\"err\":\"TV not ready\"}"; main.post { FofAccount.signOut(c) }; "{\"ok\":true}" }
            // Stremio addon link pasted on the phone (Settings > Stremio addons on the TV shows it afterwards)
            "addon" -> {
                val c = appCtx ?: return "{\"err\":\"TV not ready\"}"
                val err = kotlinx.coroutines.runBlocking { Stremio.add(c, q["u"].orEmpty().take(500)) }
                if (err == null) "{\"ok\":true}" else "{\"err\":" + RemoteLogic.q(err) + "}"
            }
            "cats" -> {
                val g = all.filter { it.kind == Kind.LIVE }.groupingBy { it.group }.eachCount()
                RemoteLogic.arr(g.entries.sortedBy { it.key.lowercase() }.map { "{\"g\":" + RemoteLogic.q(it.key) + ",\"n\":" + it.value + "}" })
            }
            "channels" -> {
                val g = q["g"].orEmpty()
                RemoteLogic.arr(all.filter { it.kind == Kind.LIVE && it.group == g }.take(CHANNEL_LIMIT).map(::liveJson))
            }
            // Configure: live categories with their visible/hidden state (same setting as "hide category" on the TV)
            "groups" -> {
                val c = appCtx ?: return null
                HiddenCats.init(c)
                val hidden = HiddenCats.list.toSet()
                val g = all.filter { it.kind == Kind.LIVE }.groupingBy { it.group }.eachCount()
                RemoteLogic.arr(g.entries.sortedBy { it.key.lowercase() }.map { "{\"g\":" + RemoteLogic.q(it.key) + ",\"n\":" + it.value + ",\"h\":" + (it.key in hidden) + "}" })
            }
            "hide" -> {
                val c = appCtx ?: return null
                val g = q["g"] ?: return null
                val hide = q["h"] == "1"
                main.post { if (hide) HiddenCats.hide(c, g) else HiddenCats.show(c, g) }
                "{\"ok\":true}"
            }
            // Favorite live channels (same favorites as on the TV)
            "favs" -> {
                val byId = all.associateBy { it.id }
                RemoteLogic.arr(Library.favs.toList().mapNotNull { byId[it] }.filter { it.kind == Kind.LIVE }.take(CHANNEL_LIMIT).map(::liveJson))
            }
            // Toggle a live favorite from the phone
            "fav" -> {
                val id = q["id"] ?: return null
                val c = appCtx ?: return null
                if (all.none { it.id == id && it.kind == Kind.LIVE }) return null
                main.post { Library.toggleFav(c, id) }
                "{\"ok\":true,\"f\":" + !Library.isFav(id) + "}"
            }
            // The user's own channel lists (created on the TV)
            "lists" -> RemoteLogic.arr(ChannelLists.lists.map { "{\"i\":" + it.id + ",\"g\":" + RemoteLogic.q(it.name) + ",\"n\":" + it.ids.size + "}" })
            "list" -> {
                val l = ChannelLists.lists.firstOrNull { it.id == q["i"]?.toIntOrNull() } ?: return null
                val byId = all.associateBy { it.id }
                RemoteLogic.arr(l.ids.mapNotNull { byId[it] }.filter { it.kind == Kind.LIVE }.take(CHANNEL_LIMIT).map(::liveJson))
            }
            "eps" -> {
                val i = all.firstOrNull { it.id == q["id"] && it.kind == Kind.SERIES } ?: return null
                var full = LazySeries.full(i)
                // Series with a placeholder: fetch episodes now (this call does not run on the main thread)
                if (LazySeries.isStub(full)) {
                    val ctx = appCtx
                    if (ctx != null) kotlinx.coroutines.runBlocking { LazySeries.load(ctx, i) }?.let { full = it }
                }
                RemoteLogic.arr(full.episodes.take(EPISODE_LIMIT).map { RemoteLogic.episode(it.season, it.num, it.title) })
            }
            "play" -> {
                val id = q["id"] ?: return null
                if (all.none { it.id == id }) return null
                playReq = Play(id, q["s"]?.toIntOrNull() ?: 0, q["e"]?.toIntOrNull() ?: 0)
                "{\"ok\":true}"
            }
            "ctl" -> control(q["c"].orEmpty(), q["v"].orEmpty())
            "state" -> onMain(RemoteLogic.state(false, "", false, 0, 0, false)) {
                val p = player
                if (p == null) RemoteLogic.state(false, "", false, 0, 0, false)
                else {
                    val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
                    RemoteLogic.state(true, nowTitle, p.playWhenReady, p.currentPosition / 1000, dur / 1000, nowLive)
                }
            }
            else -> null
        }
    }

    internal fun control(c: String, v: String): String {
        val idle = "{\"idle\":true}"
        when (c) {
            "stop" -> { if (player == null) return idle; closeTick++ }
            "pause" -> if (!onMain(false) { player?.let { it.playWhenReady = !it.playWhenReady; true } ?: false }) return idle
            "skip" -> {
                val d = RemoteLogic.clampSkip(v.toIntOrNull() ?: 0) * 1000L
                if (!onMain(false) {
                    val p = player
                    if (p == null) false
                    else {
                        val to = (p.currentPosition + d).coerceAtLeast(0)
                        val dur = p.duration
                        p.seekTo(if (dur != C.TIME_UNSET && dur > 0) to.coerceAtMost(dur) else to)
                        true
                    }
                }) return idle
            }
            "vol" -> {
                val am = appCtx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                am?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    if ((v.toIntOrNull() ?: 1) < 0) AudioManager.ADJUST_LOWER else AudioManager.ADJUST_RAISE,
                    AudioManager.FLAG_SHOW_UI
                )
            }
        }
        return "{\"ok\":true}"
    }

    private const val LIMIT = 60
    private const val CHANNEL_LIMIT = 800
    private const val EPISODE_LIMIT = 5000
}
