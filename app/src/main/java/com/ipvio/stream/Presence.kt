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
        /** This profile asks the profile on this TV to watch together ("" = no). */
        val ask: String get() {
            if (!avatar.startsWith("ask:")) return ""
            val to = avatar.split(':').getOrNull(2).orEmpty()
            return if (myId != null && to == myId) "$profileId/$avatar" else ""
        }
        /** Playing something now (rows without a title are profiles that are only online). */
        val watching: Boolean get() = itemId.isNotBlank()
    }

    @Volatile var foreground = false
    var lastRows by mutableStateOf<List<Now>>(emptyList())
        private set
    @Volatile private var signal = ""
    var publishedTag by mutableStateOf("")
        private set
    var sendResult by mutableStateOf<Pair<String, String>?>(null)
        private set

    // A paused player may never save a resume point. Publish the party immediately.
    fun publishParty(c: Context) {
        val party = WatchParty.state?.takeIf { it.host } ?: return
        val tag = WatchParty.inviteTag
        val app = c.applicationContext
        val profile = Profiles.active
        val name = Profiles.list.firstOrNull { it.id == profile }?.let { Profiles.displayName(it) }.orEmpty()
        if (sendResult?.first != tag) sendResult = null
        scope.launch {
            val result = runCatching {
                if (!sharing(app)) return@runCatching "Turn on sharing to invite"
                val cid = AccountCloud.cloudId(app, profile) ?: return@runCatching "Profile not synced"
                val token = FofAccount.tokenFor(app) ?: return@runCatching "Sign in again to invite"
                repeat(2) { attempt ->
                    if (attempt > 0) kotlinx.coroutines.delay(1200)
                    if (Profiles.active != profile || !sharing(app) || WatchParty.inviteTag != tag ||
                        WatchParty.state?.code != party.code) return@launch
                    val body = JSONObject().put("profile_id", cid).put("name", name.take(40))
                        .put("avatar", tag).put("party", party.code).put("item_id", party.itemId.take(300))
                        .put("title", PresenceLogic.cleanTitle(party.title).take(200))
                        .put("season", party.season).put("ep", party.ep).put("pos_ms", party.posMs)
                        .put("device", AccountCloud.deviceName(app).take(60))
                        .put("updated_at", PresenceLogic.iso(System.currentTimeMillis()))
                    val code = runCatching {
                        FofAccount.call("POST", "/rest/v1/fof_presence?on_conflict=profile_id",
                            body.toString(), token, "resolution=merge-duplicates,return=minimal").first
                    }.getOrDefault(0)
                    if (code in 200..299) return@runCatching "Sent · delivery unconfirmed"
                    if (code == 401 || code == 403) return@runCatching "Check profile sign-in"
                    if (code in 400..499 && code != 429) return@runCatching "Invite failed · server $code"
                }
                "Connection failed · invite again"
            }.getOrDefault("Invite failed · try again")
            if (WatchParty.inviteTag == tag) sendResult = tag to result
        }
    }

    @Volatile private var receipt = ""
    fun acknowledge(c: Context, w: Now, declined: Boolean = false) {
        val stamp = w.avatar.split(':').getOrNull(1)?.toLongOrNull() ?: return
        if (w.invite.isBlank()) return
        receipt = "${if (declined) "declined" else "seen"}:$stamp:${w.profileId}"
        signal = ""
        soon()
        // Acknowledge while paused without replacing title or playback position.
        val app = c.applicationContext
        val id = myId ?: return
        val tag = receipt
        scope.launch {
            runCatching {
                val token = FofAccount.tokenFor(app) ?: return@runCatching
                if (!sharing(app) || receipt != tag || AccountCloud.cloudId(app, Profiles.active) != id ||
                    WatchParty.state != null) return@runCatching
                val body = JSONObject().put("avatar", tag).put("updated_at", PresenceLogic.iso(System.currentTimeMillis()))
                FofAccount.call("PATCH", "/rest/v1/fof_presence?profile_id=eq.$id", body.toString(), token, "return=minimal")
            }
        }
    }
    private fun marker(): String = WatchParty.presenceTag.ifBlank {
        signal.takeIf { PresenceLogic.signalKind(it, it.substringAfterLast(':'), System.currentTimeMillis()).isNotEmpty() }.orEmpty().ifBlank { receipt }
    }

    // A targeted invitation while browsing. Do not replace a synchronized party.
    suspend fun inviteWhileBrowsing(c: Context, to: String, accept: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!foreground || !sharing(c) || WatchParty.state != null || WatchParty.presenceTag.isNotEmpty()) return@withContext false
        val mine = AccountCloud.cloudId(c, Profiles.active) ?: return@withContext false
        val token = FofAccount.tokenFor(c) ?: return@withContext false
        val now = System.currentTimeMillis()
        val tag = (if (accept) "ready:" else "together:") + now + ":" + to
        val body = JSONObject().put("profile_id", mine).put("name", Profiles.activeName().take(40))
            .put("avatar", tag).put("item_id", "").put("title", "").put("party", "")
            .put("season", 0).put("ep", 0).put("pos_ms", 0).put("dur_ms", 0)
            .put("device", AccountCloud.deviceName(c).take(60)).put("updated_at", PresenceLogic.iso(now))
        val code = FofAccount.call("POST", "/rest/v1/fof_presence?on_conflict=profile_id", body.toString(), token, "resolution=merge-duplicates,return=minimal").first
        if (code in 200..299) { signal = tag; lastOnline = now; true } else false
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
        if (!foreground || now - lastOnline < 30_000 || now - lastBeat < 25_000 || !FofAccount.signedIn || !sharing(c)) return
        lastOnline = now
        val app = c.applicationContext
        scope.launch {
            runCatching {
                val cid = AccountCloud.cloudId(app, Profiles.active) ?: return@runCatching
                val t = FofAccount.tokenFor(app) ?: return@runCatching
                val p = Profiles.list.firstOrNull { it.id == Profiles.active }
                val body = JSONObject().put("profile_id", cid).put("name", (p?.let { Profiles.displayName(it) } ?: "").take(40))
                    .put("avatar", marker()).put("item_id", "").put("title", "").put("season", 0).put("ep", 0)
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
        if (!on) { signal = ""; clear(c) }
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
                // No hidden party any more (8 Dec 2026): a party exists only when someone invites; Join on Home asks the
                // person watching to let you in (WatchParty.askToJoin), and their invitation is then joined at once
                val party = WatchParty.state?.takeIf { it.host }?.code.orEmpty()
                val p = Profiles.list.firstOrNull { it.id == Profiles.active }
                val body = JSONObject().put("profile_id", cid)
                    .put("name", (p?.let { Profiles.displayName(it) } ?: "").take(40))
                    // "invite": a party started on purpose; the other TVs show an invitation (the field was unused)
                    .put("avatar", marker())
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
        if (!FofAccount.signedIn) { others = emptyList(); lastRows = emptyList(); return@withContext }
        runCatching {
            val t = FofAccount.tokenFor(app) ?: return@runCatching
            val mine = AccountCloud.cloudId(app, Profiles.active)
            myId = mine
            val (code, res) = FofAccount.call("GET", "/rest/v1/fof_presence?select=*&order=updated_at.desc", null, t)
            if (code !in 200..299) error("Presence unavailable")
            val a = JSONArray(res)
            val allRows = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            publishedTag = allRows.firstOrNull { it.optString("profile_id") == mine }?.optString("avatar").orEmpty()
            val rows = allRows.filter { it.optString("profile_id") != mine }.map { o ->
                Now(o.optString("profile_id"), o.optString("name"), o.optString("avatar"), o.optString("item_id"), o.optString("title"),
                    o.optInt("season"), o.optInt("ep"), o.optLong("pos_ms"), o.optLong("dur_ms"), o.optString("img"), o.optString("device"), PresenceLogic.timestamp(o.optString("updated_at")), o.optString("party"))
            }
            lastRows = rows
            others = rows.filter { System.currentTimeMillis() - it.at in -75000L until 75000L }
        }.onFailure { others = others.filter { System.currentTimeMillis() - it.at < 75000L } }
    }
}

object PresenceLogic {
    fun pendingStatus(elapsed: Long): String =
        if (elapsed in 0L until 15000L) "Sending…" else "No confirmation · invite again"

    // PostgREST returns timestamptz with a numeric offset. Older Android Instant
    // parsers only accept Z. Keep the offset and any fractional seconds.
    fun timestamp(raw: String): Long = runCatching {
        java.time.OffsetDateTime.parse(raw.trim().replaceFirst(' ', 'T')).toInstant().toEpochMilli()
    }.getOrDefault(0L)

    fun lastSeen(at: Long, now: Long): String {
        if (at <= 0 || at > now) return "Offline"
        val minutes = (now - at) / 60000L
        return when {
            minutes < 1 -> "Seen just now"
            minutes < 60 -> "Seen " + minutes + "m ago"
            minutes < 1440 -> "Seen " + minutes / 60 + "h ago"
            minutes < 43200 -> "Seen " + minutes / 1440 + "d ago"
            else -> "Offline"
        }
    }

    /** The name tag's quiet line: "Last online 9:14 PM", "Last online yesterday 9:14 PM", "Last online Tue 9:14 PM", "Last online Dec 3". */
    fun lastOnline(at: Long, now: Long, zone: java.util.TimeZone): String {
        if (at <= 0 || at > now + 75000L) return "Offline"
        fun day(t: Long) = java.util.Calendar.getInstance(zone, java.util.Locale.US).apply {
            timeInMillis = t; set(java.util.Calendar.HOUR_OF_DAY, 12); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val days = Math.round((day(now) - day(at)) / 86_400_000.0)
        fun fmt(p: String) = java.text.SimpleDateFormat(p, java.util.Locale.US).apply { timeZone = zone }.format(java.util.Date(at)).replace('\u202F', ' ').replace('\u00A0', ' ')
        return when {
            days <= 0 -> "Last online " + fmt("h:mm a")
            days == 1L -> "Last online yesterday " + fmt("h:mm a")
            days < 7 -> "Last online " + fmt("EEE h:mm a")
            else -> "Last online " + fmt("MMM d")
        }
    }

    fun signalKind(tag: String, mine: String?, now: Long): String {
        val parts = tag.split(':')
        if (parts.size != 3 || parts[2] != mine || parts[0] !in listOf("together", "ready")) return ""
        val at = parts[1].toLongOrNull() ?: return ""
        return if (at in (now - 89999L)..(now + 89999L)) parts[0] else ""
    }
    private val ISO = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
    fun iso(ms: Long): String = synchronized(ISO) { ISO.format(java.util.Date(ms)) }
    /** "Reasonable Doubt S2E4" → "Reasonable Doubt" (the episode is sent separately). */
    fun cleanTitle(t: String): String = t.replace(Regex("\\s+S\\d{1,2}\\s*E\\d{1,3}.*$", RegexOption.IGNORE_CASE), "").trim()
    fun minutesLeft(pos: Long, dur: Long): Int = if (dur <= 0 || pos >= dur) 0 else ((dur - pos) / 60_000L).toInt()
}
