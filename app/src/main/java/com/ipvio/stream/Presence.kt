package com.ipvio.stream

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Watching now: while a movie or episode plays, this profile's title and position go to the account (table
 * fof_presence, see docs/supabase/presence.sql) about every 25 s; Home shows what the OTHER profiles are playing,
 * with Join. Only title, episode and position are shared, never the stream address. Each profile can turn it off.
 */
object Presence {
    data class Now(val profileId: String, val name: String, val avatar: String, val itemId: String, val title: String,
                   val season: Int, val ep: Int, val posMs: Long, val durMs: Long, val img: String, val device: String, val at: Long, val party: String = "") {
        /**
         * Invitation from this profile's party to the profile on this TV ("" = none); changes with every new invite.
         * Marker "invite:<time>:<profile ids or *>" (an older "invite:<time>" invites everyone).
         */
        val invite: String get() {
            if (party.isBlank() || !avatar.startsWith("invite")) return ""
            val to = avatar.split(':').getOrNull(2).orEmpty()
            return if (to.isEmpty() || to == "*" || (myId != null && myId in to.split(','))) "$party/$avatar" else ""
        }
        /** Playing something now (rows without a title are profiles that are only online). */
        val watching: Boolean get() = itemId.isNotBlank()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var lastBeat = 0L
    /** The quiet watch party this TV opened for what it plays, so another profile's Join follows it in sync. */
    @Volatile var autoParty = false
    var others by mutableStateOf<List<Now>>(emptyList())
        private set
    /** The other profiles that are playing something (the online-only rows left out). */
    val watchingNow: List<Now> get() = others.filter { it.watching }
    /** This TV's active profile in the account (to tell which invitations are for it). */
    @Volatile var myId: String? = null
        private set
    @Volatile private var lastOnline = 0L

    /**
     * Online on this TV without playing (Home, a title page …): a row with no title every 30 s, so Watch together can show
     * this profile as online and invite it. While something plays, [beat] keeps the row.
     */
    fun online(c: Context) {
        val now = System.currentTimeMillis()
        if (now - lastOnline < 30_000 || now - lastBeat < 25_000 || !FofAccount.signedIn || !sharing(c)) return
        lastOnline = now
        val app = c.applicationContext
        scope.launch {
            runCatching {
                val cid = AccountCloud.cloudId(app, Profiles.active) ?: return@runCatching
                val t = FofAccount.tokenFor(app) ?: return@runCatching
                val p = Profiles.list.firstOrNull { it.id == Profiles.active }
                val body = JSONObject().put("profile_id", cid).put("name", (p?.let { Profiles.displayName(it) } ?: "").take(40))
                    .put("avatar", WatchParty.inviteTag).put("item_id", "").put("title", "").put("season", 0).put("ep", 0)
                    .put("pos_ms", 0).put("dur_ms", 0).put("device", AccountCloud.deviceName(app).take(60))
                    .put("party", WatchParty.state?.takeIf { it.host }?.code.orEmpty()).put("updated_at", PresenceLogic.iso(now))
                FofAccount.call("POST", "/rest/v1/fof_presence?on_conflict=profile_id", body.toString(), t, "resolution=merge-duplicates,return=minimal")
            }
        }
    }

    private fun prefs(c: Context) = Profiles.sp(c, "fof_share")
    fun sharing(c: Context): Boolean = prefs(c).getBoolean("watching", true)
    fun setSharing(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("watching", on).apply()
        if (!on) clear(c)
    }

    /** The next resume point is sent at once (a party was just started, so Home on the other TVs shows Join soon). */
    fun soon() { lastBeat = 0L; lastOnline = 0L }

    /** Called with every saved resume point (about every 5 s while playing); sends at most every 25 s. */
    fun beat(c: Context, e: Entry) {
        val now = System.currentTimeMillis()
        if (now - lastBeat < 25_000 || !FofAccount.signedIn || !sharing(c)) return
        lastBeat = now
        val app = c.applicationContext
        scope.launch {
            runCatching {
                val cid = AccountCloud.cloudId(app, Profiles.active) ?: return@runCatching
                val t = FofAccount.tokenFor(app) ?: return@runCatching
                // Quiet party for Join (in sync): one per title, only opened by this TV, ended when the title changes (the
                // next episode of the same show keeps the party; the guests move with it)
                val ps = WatchParty.state
                if (ps != null && ps.host && autoParty && ps.itemId != e.itemId) { WatchParty.leave(app, endForAll = true); autoParty = false }
                if (WatchParty.state == null) {
                    val kind = if (e.season > 0 || e.ep > 0) Kind.SERIES else Kind.MOVIE
                    if (WatchParty.start(app, e.itemId, e.title, kind, e.season, e.ep, false, e.pos, true, quiet = true) != null) autoParty = true
                }
                val party = WatchParty.state?.takeIf { it.host }?.code.orEmpty()
                val p = Profiles.list.firstOrNull { it.id == Profiles.active }
                val body = JSONObject().put("profile_id", cid)
                    .put("name", (p?.let { Profiles.displayName(it) } ?: "").take(40))
                    // "invite": a party started on purpose; the other TVs show an invitation (the field was unused)
                    .put("avatar", WatchParty.inviteTag)
                    .put("item_id", e.itemId.take(300)).put("title", PresenceLogic.cleanTitle(e.title).take(200))
                    .put("season", e.season).put("ep", e.ep).put("pos_ms", e.pos).put("dur_ms", e.dur)
                    .put("device", AccountCloud.deviceName(app).take(60)).put("party", party).put("updated_at", PresenceLogic.iso(now))
                FofAccount.call("POST", "/rest/v1/fof_presence?on_conflict=profile_id", body.toString(), t, "resolution=merge-duplicates,return=minimal")
            }
        }
    }

    /** Stop showing this profile as watching (sharing turned off). */
    fun clear(c: Context) {
        val app = c.applicationContext
        scope.launch {
            runCatching {
                val cid = AccountCloud.cloudId(app, Profiles.active) ?: return@runCatching
                val t = FofAccount.tokenFor(app) ?: return@runCatching
                FofAccount.call("DELETE", "/rest/v1/fof_presence?profile_id=eq.$cid", null, t)
            }
        }
    }

    /** What the other profiles play right now (rows updated in the last 75 s). */
    suspend fun refresh(c: Context) = withContext(Dispatchers.IO) {
        val app = c.applicationContext
        if (!FofAccount.signedIn) { others = emptyList(); return@withContext }
        runCatching {
            val t = FofAccount.tokenFor(app) ?: return@runCatching
            val mine = AccountCloud.cloudId(app, Profiles.active)
            myId = mine
            val since = PresenceLogic.iso(System.currentTimeMillis() - 75_000)
            val (code, res) = FofAccount.call("GET", "/rest/v1/fof_presence?select=*&updated_at=gt." + java.net.URLEncoder.encode(since, "UTF-8") + "&order=updated_at.desc", null, t)
            if (code !in 200..299) return@runCatching
            val a = JSONArray(res)
            others = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("profile_id") != mine }.map { o ->
                Now(o.optString("profile_id"), o.optString("name"), o.optString("avatar"), o.optString("item_id"), o.optString("title"),
                    o.optInt("season"), o.optInt("ep"), o.optLong("pos_ms"), o.optLong("dur_ms"), o.optString("img"), o.optString("device"), 0L, o.optString("party"))
            }
        }
    }
}

object PresenceLogic {
    private val ISO = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
    fun iso(ms: Long): String = synchronized(ISO) { ISO.format(java.util.Date(ms)) }
    /** "Reasonable Doubt S2E4" → "Reasonable Doubt" (the episode is sent separately). */
    fun cleanTitle(t: String): String = t.replace(Regex("\\s+S\\d{1,2}\\s*E\\d{1,3}.*$", RegexOption.IGNORE_CASE), "").trim()
    fun minutesLeft(pos: Long, dur: Long): Int = if (dur <= 0 || pos >= dur) 0 else ((dur - pos) / 60_000L).toInt()
}
