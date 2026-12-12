package com.ipvio.stream

import androidx.compose.foundation.background
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Watch together sheet (people first, 8 Dec 2026): slides in on the right so the picture stays visible. The other
 * profiles on the account are listed with what they are doing (online, watching something, offline) and an Invite
 * button each – Invite starts the party when needed and invites only that person. Party controls sit in one quiet row.
 */
@Composable
fun WatchPartyPanel(modifier: Modifier, title: String, start: suspend () -> String?, startTogether: () -> Unit, rewind: () -> Unit, askReady: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = WatchParty.state
    var busy by remember { mutableStateOf(false) }
    var chat by remember { mutableStateOf(false) }
    var showCode by remember { mutableStateOf(false) }
    var enterCode by remember { mutableStateOf(false) }
    var joinError by remember { mutableStateOf<String?>(null) }
    if (enterCode) {
        androidx.activity.compose.BackHandler { enterCode = false }
        JoinPartyDialog { enterCode = false; if (WatchParty.state != null) onClose() }
        return
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { Presence.refresh(ctx); delay(120); runCatching { first.requestFocus() } }
    LaunchedEffect(Unit) { while (true) { delay(5_000); Presence.refresh(ctx) } }
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(WatchParty.invited.values.maxOrNull()) {
        clock = System.currentTimeMillis()
        delay(15100)
        clock = System.currentTimeMillis()
    }
    val me = Profiles.activeName()
    val inParty = (if (s?.host == true) WatchParty.members.toList() else listOfNotNull(s?.hostName) + WatchParty.members).filter { it.isNotBlank() && it != me }.distinct()
    val online = Presence.others.filter { it.name.isNotBlank() && it.name != me }.distinctBy { it.profileId }
    // Profiles not online: (name, account profile id). An invite waits for them until they open Fof TV.
    val offline = Profiles.list.filter { it.id != Profiles.active }.mapNotNull { p ->
        val n = Profiles.displayName(p)
        val cid = AccountCloud.cloudId(ctx, p.id)
        if (cid == null || cid == Presence.myId || n == me || online.any { it.name == n || (cid != null && it.profileId == cid) }) null else n to cid
    }.distinctBy { it.first }

    fun invite(profileId: String) {
        if (busy) return
        busy = true
        scope.launch {
            if (WatchParty.state == null) start()
            if (WatchParty.state?.host == true) WatchParty.sendInvite(profileId)
            busy = false
        }
    }

    val shape = RoundedCornerShape(28.dp)
    // TVs crop a few percent of the picture's edges (overscan): the sheet keeps well clear of the right edge
    Column(modifier.padding(start = 28.dp, top = 40.dp, bottom = 40.dp, end = 72.dp).width(540.dp).clip(shape).background(Color(0xF20E0F14)).border(1.dp, Color(0x14FFFFFF), shape)
        .padding(horizontal = 32.dp, vertical = 30.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Watch together", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, raw = true)
        Text(PresenceLogic.cleanTitle(title) + "  ·  " + when {
            s == null -> "invite someone to watch with you"
            inParty.isEmpty() -> "waiting for your guest"
            else -> "watching with " + inParty.joinToString(", ")
        }, color = Color(0x99FFFFFF), fontSize = 15.sp, raw = true)
        joinError?.let { Text(it, color = DS.Gold, fontSize = 14.sp, raw = true) }
        WatchParty.error?.let { Text(it, color = DS.Gold, fontSize = 14.sp, raw = true) }
        if (WatchParty.waitingFor.isNotEmpty()) Text("Waiting for " + WatchParty.waitingFor.joinToString(", ") + " to load", color = DS.Gold, fontSize = 14.sp, raw = true)
        if (WatchParty.outdated.isNotEmpty()) Text(WatchParty.outdated.joinToString(", ") + "'s TV has an older Fof TV. Update it from the bell for the best sync.", color = DS.Gold, fontSize = 14.sp, raw = true)
        Spacer(Modifier.height(10.dp))

        // People on the account
        var firstSet = false
        online.forEach { w ->
            val joined = w.name in inParty
            val invitedAt = WatchParty.invited[w.profileId]
            val receiptKey = WatchParty.inviteTag.split(':').getOrNull(1).orEmpty() + ":" + Presence.myId
            val status = when {
                joined -> "Accepted · watching with you"
                w.invite.isNotBlank() -> "Invited you to " + PresenceLogic.cleanTitle(w.title).ifBlank { "watch" }
                invitedAt != null && w.avatar == "declined:$receiptKey" -> "Declined · invite again"
                invitedAt != null && w.avatar == "seen:$receiptKey" -> "Delivered · waiting for " + w.name
                invitedAt != null && Presence.publishedTag == WatchParty.inviteTag && Presence.publishedTag.isNotEmpty() -> "Sent · delivery unconfirmed"
                invitedAt != null -> Presence.sendResult?.takeIf { it.first == WatchParty.inviteTag }?.second
                    ?: PresenceLogic.pendingStatus((clock - invitedAt).coerceAtLeast(0L))
                !w.watching -> "Online" + (if (w.device.isNotBlank()) " · " + w.device else "")
                else -> "Watching " + PresenceLogic.cleanTitle(w.title) + (if (w.season > 0 || w.ep > 0) " S" + w.season + " E" + w.ep else "")
            }
            val action: (() -> Unit)? = when {
                joined -> null
                w.invite.isNotBlank() -> ({ if (!busy) { busy = true; scope.launch { joinError = WatchParty.join(ctx, w.party); busy = false; if (joinError == null) onClose() } } })
                s != null && !s.host -> null
                else -> ({ invite(w.profileId) })
            }
            val label = when {
                w.invite.isNotBlank() -> "Join"
                invitedAt != null -> "Invite again"
                else -> "Invite"
            }
            val fm = if (!firstSet && action != null) { firstSet = true; Modifier.focusRequester(first) } else Modifier
            PersonRow(w.name, status, dot = if (joined) Color(0xFF3ECF6E) else if (w.watching) Color(0xFFE5A023) else Color(0xFF3ECF6E), dim = false) {
                if (action != null) SheetButton(label, primary = true, modifier = fm, onClick = action)
            }
        }
        offline.forEach { (n, cid) ->
            val invitedAt = cid?.let { WatchParty.invited[it] }
            val canInvite = cid != null && (s == null || s.host)
            PersonRow(n, if (invitedAt != null) "Offline · delivery unconfirmed" else "No recent activity", dot = null, dim = invitedAt == null) {
                if (canInvite) {
                    val fm = if (!firstSet) { firstSet = true; Modifier.focusRequester(first) } else Modifier
                    SheetButton(if (invitedAt != null) "Invite again" else "Invite", primary = true, modifier = fm) { invite(cid!!) }
                }
            }
        }
        if (online.isEmpty() && offline.isEmpty()) Text("Nobody else on your account is online right now.", color = Color(0x99FFFFFF), fontSize = 15.sp, raw = true)

        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
        Spacer(Modifier.height(10.dp))

        // Party controls: one quiet row
        val ctlFirst = if (!firstSet) { firstSet = true; Modifier.focusRequester(first) } else Modifier
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (s == null) {
                SheetButton("Join by code", modifier = ctlFirst) { enterCode = true }
                SheetButton("Host") { if (!busy) { busy = true; scope.launch { start(); busy = false; showCode = true } } }
                SheetButton("Close") { onClose() }
            } else {
                if (s.host) {
                    SheetButton("Ready", modifier = ctlFirst) { askReady(); onClose() }
                    SheetButton("3 · 2 · 1") { startTogether(); onClose() }
                }
                SheetButton("−10s", modifier = if (!s.host) ctlFirst else Modifier) { rewind(); onClose() }
                SheetButton(if (chat) "Hide chat" else "Chat") { chat = !chat }
                if (s.host && WatchParty.canHandOver(ctx)) SheetButton("Leave") { WatchParty.leave(ctx); onClose() }
                SheetButton(if (s.host) "End" else "Leave") { WatchParty.leave(ctx, endForAll = s.host); onClose() }
            }
        }
        if (s != null && chat) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WatchPartyLogicUi.REACTIONS.forEach { r -> SheetButton(r) { WatchParty.send(ctx, r) } }
            }
            var msg by remember { mutableStateOf("") }
            val sendMsg = { val t = msg.trim().take(140); if (t.isNotEmpty()) { WatchParty.send(ctx, t); msg = "" } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Field(msg, { msg = it.take(140) }, "Say something", onDone = { sendMsg() }) }
                SheetButton("Send") { sendMsg() }
            }
        }
        if (s != null && s.host) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SheetButton(if (WatchParty.shared) "Everyone controls playback" else "Only you control playback", quiet = true) { WatchParty.setEveryoneControls(!WatchParty.shared) }
                Text("Code  " + s.code.chunked(3).joinToString(" "), color = Color.White, fontSize = 16.sp, raw = true)
            }
        } else if (s == null && showCode) Text("Starting …", color = Color(0x99FFFFFF), fontSize = 14.sp, raw = true)
    }
}

/** One person in the sheet: initial with a status dot, name, what they are doing, and an action on the right. */
@Composable
private fun PersonRow(name: String, status: String, dot: Color?, dim: Boolean, action: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(48.dp).then(if (dim) Modifier.alpha(0.45f) else Modifier)) {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(WatchPartyLogicUi.avatarColor(name)), contentAlignment = Alignment.Center) {
                Text(name.take(1).uppercase(), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, raw = true)
            }
            if (dot != null) Box(Modifier.align(Alignment.BottomEnd).size(14.dp).clip(CircleShape).background(Color(0xFF0E0F14)).padding(2.5.dp).clip(CircleShape).background(dot))
        }
        Column(Modifier.weight(1f).then(if (dim) Modifier.alpha(0.6f) else Modifier)) {
            Text(name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, raw = true)
            Text(status, color = Color(0x99FFFFFF), fontSize = 14.sp, maxLines = 1, raw = true)
        }
        action()
    }
}

/** Calm pill for the sheet: soft fill at rest, white when focused (the only bright thing on the sheet). */
@Composable
private fun SheetButton(label: String, primary: Boolean = false, quiet: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    val scale by animateFloatAsState(if (f) 1.06f else 1f, tween(160), label = "sheetBtn")
    Box(modifier.graphicsLayer { scaleX = scale; scaleY = scale }.clip(shape)
        .background(if (f) Color.White else if (primary) Color(0x29FFFFFF) else if (quiet) Color.Transparent else Color(0x14FFFFFF))
        .onFocusChanged { f = it.isFocused }.trackFocus().clickable(onClick = onClick)
        .padding(horizontal = if (quiet) 12.dp else 18.dp, vertical = 10.dp)) {
        Text(label, color = if (f) Color.Black else if (quiet) Color(0xB3FFFFFF) else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, raw = true)
    }
}

object WatchPartyLogicUi {
    val REACTIONS = listOf("👍", "😂", "😮", "🔥", "❤️", "👏")
    private val COLORS = listOf(0xFFD0527A, 0xFF2563EB, 0xFF2E9D5B, 0xFFF08C2B, 0xFF7C4DFF, 0xFF00A3A3)
    /** The same colour for a name on every TV (as on Home's Watching now). */
    fun avatarColor(name: String): Color = Color(COLORS[(name.lowercase().hashCode() and 0x7fffffff) % COLORS.size])
}

/** Over the picture: the party chip and the latest reactions and messages (each for a few seconds). */
@Composable
fun WatchPartyOverlay(modifier: Modifier) {
    val s = WatchParty.state ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1_000); now = System.currentTimeMillis() } }
    Column(modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WatchParty.notice?.takeIf { now - it.second < 4_000 }?.let { (t, _) ->
            Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0xCC111218)).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(t, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, raw = true)
            }
        }
        if (WatchParty.waitingFor.isNotEmpty()) Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0xCC111218)).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("Waiting for " + WatchParty.waitingFor.joinToString(", ") + " …", color = Color.White, fontSize = 18.sp, raw = true)
        }
        WatchParty.messages.filter { now - it.at < 6_000 }.takeLast(3).forEach { m ->
            Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0xCC111218)).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(m.name + "  " + m.body, color = Color.White, fontSize = 18.sp, raw = true)
            }
        }
        // Joined from "Watching now" (or someone joined this TV's quiet party): who you watch with, in sync
        val others = (if (s.host) WatchParty.members.toList() else listOf(s.hostName) + WatchParty.members).filter { it.isNotBlank() && it != Profiles.activeName() }.distinct()
        if (others.isNotEmpty()) Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0xAA000000)).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Watching with " + others.joinToString(", "), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, raw = true)
            val st = WatchParty.syncStatus.ifBlank { "In sync" }
            val good = st == "In sync" || st.startsWith("Paused") || st.startsWith("Starting")
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (good) Color(0xFF3ECF6E) else if (st.startsWith("Reconnect")) Color(0xFFE5484D) else Color(0xFFE5A023)))
            Text(st, color = Color(0xCCFFFFFF), fontSize = 14.sp, raw = true)
        } else if (!(s.host && Presence.autoParty)) Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0x99111218)).padding(horizontal = 14.dp, vertical = 6.dp)) {
            Text("Watch party " + s.code + "  ·  " + (WatchParty.members.size + 1) + " watching", color = Color(0xCCFFFFFF), fontSize = 14.sp, raw = true)
        }
    }
}

/** 3, 2, 1 in the middle of the picture while everyone starts together. */
@Composable
fun WatchPartyCountdown(modifier: Modifier) {
    val n = WatchParty.countdown
    if (n <= 0) return
    Box(modifier.size(180.dp).clip(RoundedCornerShape(50)).background(Color(0xB3000000)), contentAlignment = Alignment.Center) {
        Text(n.toString(), color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Black, raw = true)
    }
}

/** Join: the parties of the other profiles on this account (one press), or a 6-digit code from another account. */
@Composable
fun JoinPartyDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Presence.refresh(ctx) }
    val live = Presence.watchingNow.filter { it.party.isNotBlank() }
    Box(Modifier.fillMaxSize().background(Color(0xE6000000)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(520.dp).glass(RoundedCornerShape(DS.RadiusL), 2).padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (busy) Text("Joining …", color = Color.White, fontSize = 22.sp, raw = true)
            if (!busy && live.isNotEmpty()) {
                val first = remember { FocusRequester() }
                LaunchedEffect(live.size) { delay(80); runCatching { first.requestFocus() } }
                live.forEachIndexed { i, w ->
                    PillButton("Join " + w.name + " – " + w.title + (if (w.season > 0 || w.ep > 0) " S" + w.season + " E" + w.ep else ""),
                        if (i == 0) Modifier.focusRequester(first) else Modifier, light = i == 0, raw = true) {
                        busy = true
                        scope.launch {
                            val e = WatchParty.join(ctx, w.party)
                            busy = false
                            if (e == null) onClose() else err = e
                        }
                    }
                }
                Text("Or join another account with its code:", color = Color(0x99FFFFFF), fontSize = 14.sp, raw = true)
            }
            if (!busy) PinPad("Join a watch party", "Enter the 6-digit code from the host's TV.", err, { code ->
                busy = true
                scope.launch {
                    val e = WatchParty.join(ctx, code)
                    busy = false
                    if (e == null) onClose() else err = e
                }
            }, onClose, minLen = 6, maxLen = 6, raw = true)
        }
    }
}

/** In the player: "Ready?" for guests, "Waiting for … to press Ready" for the host. */
@Composable
fun WatchPartyReady(modifier: Modifier) {
    val ctx = LocalContext.current
    val s = WatchParty.state ?: return
    val ask = !s.host && WatchParty.readyAsk
    val wait = s.host && WatchParty.notReady.isNotEmpty()
    if (!ask && !wait) return
    val first = remember { FocusRequester() }
    LaunchedEffect(ask, wait) { delay(80); runCatching { first.requestFocus() } }
    val shape = RoundedCornerShape(PT.PanelRadius)
    Column(modifier.width(520.dp).clip(shape).background(PT.PanelBg).border(1.dp, Color(0x1AFFFFFF), shape).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (ask) {
            Text(s.hostName.ifBlank { "The host" } + " asks: ready?", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, raw = true)
            PillButton("I'm ready", Modifier.focusRequester(first), light = true, raw = true) { WatchParty.sendReady() }
        } else {
            Text("Waiting for " + WatchParty.notReady.joinToString(", ") + " to press Ready", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, raw = true)
            PillButton("Start now", Modifier.focusRequester(first), light = true, raw = true) { WatchParty.startNow(ctx) }
        }
    }
}

/** In the player, while watching something else: another profile's invitation (open Watch together to join). */
@Composable
fun WatchPartyInviteToast(modifier: Modifier) {
    val ctx = LocalContext.current
    if (WatchParty.state != null) return
    val w = Presence.others.firstOrNull { it.invite.isNotBlank() && it.invite !in WatchPartyInvites.dismissed } ?: return
    LaunchedEffect(w.invite) { Presence.acknowledge(ctx, w) }
    Box(modifier.padding(28.dp).clip(RoundedCornerShape(50)).background(Color(0xE6111218)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(50))
        .padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(w.name + " invited you to watch " + w.title + "  ·  open Watch together to join", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, raw = true)
    }
}

object WatchPartyInvites {
    /** Invitations closed with "Not now" (or accepted) on this TV, by party and invite time. */
    val dismissed = mutableStateListOf<String>()
}

/** Anywhere outside the player: "Med invited you to watch …" with Join (one press) and Not now. */
@Composable
fun WatchPartyInvitePopup() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    if (WatchParty.state != null) return
    val w = Presence.others.firstOrNull { it.invite.isNotBlank() && it.invite !in WatchPartyInvites.dismissed } ?: return
    var busy by remember(w.invite) { mutableStateOf(false) }
    var err by remember(w.invite) { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(w.invite) {
        Presence.acknowledge(ctx, w)
        // This TV asked them to watch together: their invitation is the answer, join without asking again
        if (WatchParty.askedRecently(w.profileId)) {
            busy = true
            val e = WatchParty.join(ctx, w.party)
            busy = false
            if (e == null) WatchPartyInvites.dismissed.add(w.invite) else err = e
        }
        delay(120); runCatching { first.requestFocus() }
    }
    androidx.activity.compose.BackHandler { Presence.acknowledge(ctx, w, true); WatchPartyInvites.dismissed.add(w.invite) }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(560.dp).glass(RoundedCornerShape(DS.RadiusL), 2).padding(32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(w.name + " invited you", color = Color(0xB3FFFFFF), fontSize = 17.sp, raw = true)
            Text(w.title + (if (w.season > 0 || w.ep > 0) "  ·  S" + w.season + " E" + w.ep else ""), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, raw = true)
            Text("Watch together, in sync – either TV can pause, play or skip.", color = Color(0xB3FFFFFF), fontSize = 15.sp, raw = true)
            err?.let { Text(it, color = DS.Gold, fontSize = 15.sp, raw = true) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(if (busy) "Joining …" else "Join " + w.name, Modifier.focusRequester(first), light = true, raw = true) {
                    if (busy) return@PillButton
                    busy = true
                    scope.launch {
                        val e = WatchParty.join(ctx, w.party)
                        busy = false
                        if (e == null) WatchPartyInvites.dismissed.add(w.invite) else err = e
                    }
                }
                PillButton("Not now", raw = true) { Presence.acknowledge(ctx, w, true); WatchPartyInvites.dismissed.add(w.invite) }
            }
        }
    }
}

/** In the player: someone asked to watch together with you ("Let Med join" invites them into this title's party). */
@Composable
fun WatchPartyAskCard(modifier: Modifier, start: suspend () -> String?) {
    val scope = rememberCoroutineScope()
    val w = Presence.others.firstOrNull { it.ask.isNotBlank() && it.ask !in WatchPartyInvites.dismissed } ?: return
    if (WatchParty.state != null && WatchParty.state?.host != true) return
    if (w.name in WatchParty.members) return
    var busy by remember(w.ask) { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(w.ask) { delay(120); runCatching { first.requestFocus() }; delay(30_000); WatchPartyInvites.dismissed.add(w.ask) }
    androidx.activity.compose.BackHandler { WatchPartyInvites.dismissed.add(w.ask) }
    val shape = RoundedCornerShape(28.dp)
    Column(modifier.padding(40.dp).width(520.dp).clip(shape).background(Color(0xF20E0F14)).border(1.dp, Color(0x14FFFFFF), shape).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(w.name + " wants to watch with you", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, raw = true)
        Text("Their TV opens this at your spot, in sync. Either of you can pause or skip.", color = Color(0x99FFFFFF), fontSize = 15.sp, raw = true)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SheetButton(if (busy) "Letting " + w.name + " in …" else "Let " + w.name + " join", primary = true, modifier = Modifier.focusRequester(first)) {
                if (busy) return@SheetButton
                busy = true
                scope.launch {
                    if (WatchParty.state == null) start()
                    if (WatchParty.state?.host == true) WatchParty.sendInvite(w.profileId)
                    WatchPartyInvites.dismissed.add(w.ask)
                    busy = false
                }
            }
            SheetButton("Not now") { WatchPartyInvites.dismissed.add(w.ask) }
        }
    }
}

/** Never requests focus on arrival. The remote can focus the compact tag to invite again. */
@Composable
fun PresencePin(modifier: Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rows = Presence.lastRows
    val mine = Presence.myId ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(10000); now = System.currentTimeMillis() } }
    var seen by remember(mine) { mutableStateOf("") }
    val incoming = rows.firstOrNull {
        it.avatar != seen && now - it.at in -75000L until 75000L && PresenceLogic.signalKind(it.avatar, mine, now).isNotEmpty()
    }
    val target = Profiles.list.firstOrNull { it.id != Profiles.active && it.name.trim().equals("Naya", true) }
    if (incoming == null && (mine != AccountCloud.ownerCloudId || target == null)) return
    val id = incoming?.profileId ?: target?.let { AccountCloud.cloudId(ctx, it.id) } ?: return
    val row = incoming ?: rows.firstOrNull { it.profileId == id }
    val age = row?.let { now - it.at } ?: Long.MAX_VALUE
    val online = age in -75000L until 75000L
    val kind = incoming?.let { PresenceLogic.signalKind(it.avatar, mine, now) }.orEmpty()
    val name = incoming?.name ?: target?.name.orEmpty()
    var expanded by remember(id, online) { mutableStateOf(online) }
    LaunchedEffect(id, online) { delay(8000); expanded = false }
    // Option A, the name tag: face, name, and one quiet line under it
    val arrived = online && expanded && kind.isEmpty()
    val head = if (arrived) "$name just came online" else name
    val sub = when {
        kind == "ready" -> "Is ready to watch"
        kind == "together" -> "Invited you to watch"
        arrived -> row?.device?.takeIf { it.isNotBlank() }?.let { "On $it" } ?: "Online now"
        online -> "Online" + (row?.device?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
        else -> PresenceLogic.lastOnline(row?.at ?: 0L, now, java.util.TimeZone.getDefault())
    }
    val big = online && (expanded || kind.isNotEmpty())
    var focus by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun notice(s: String) = android.widget.Toast.makeText(ctx, s, android.widget.Toast.LENGTH_SHORT).show()
    val shape = RoundedCornerShape(50)
    Row(modifier.clip(shape).background(Color(0xEB141418))
        .border(if (focus) 2.dp else 1.dp, if (focus) Color.White else Color(0x24FFFFFF), shape)
        .onFocusChanged { focus = it.isFocused }
        .then(if (!online) Modifier else Modifier.clickable {
            if (!busy && row != null && System.currentTimeMillis() - row.at < 75000L) {
                when {
                    kind == "ready" -> seen = row.avatar
                    !Presence.sharing(ctx) -> notice("Turn on sharing to invite")
                    WatchParty.state != null -> notice("Use Watch Together in the player")
                    else -> {
                        busy = true
                        scope.launch {
                            val ok = runCatching { Presence.inviteWhileBrowsing(ctx, id, kind == "together") }.getOrDefault(false)
                            busy = false
                            if (ok) { seen = row.avatar; expanded = false }
                            notice(if (!ok) "Could not send. Try again." else if (kind == "together") "Accepted · Pick a title together" else "Invitation sent to " + name)
                        }
                    }
                }
            }
        }).animateContentSize(tween(260)).padding(start = 6.dp, end = if (big) 8.dp else 18.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val face = if (big) 44.dp else 34.dp
        Box(Modifier.size(face)) {
            Box(Modifier.fillMaxSize().alpha(if (online) 1f else 0.45f).background(WatchPartyLogicUi.avatarColor(name), CircleShape), contentAlignment = Alignment.Center) {
                Text(name.take(1).uppercase(), color = Color.White, fontSize = if (big) 19.sp else 15.sp, fontWeight = FontWeight.SemiBold, raw = true)
            }
            if (online) Box(Modifier.align(Alignment.BottomEnd).size(12.dp).background(Color(0xFF141418), CircleShape).padding(2.dp).background(Color(0xFF30D158), CircleShape))
        }
        Column(Modifier.alpha(if (online) 1f else 0.6f).widthIn(max = 300.dp)) {
            Text(head.take(48), raw = true, color = Color.White, fontSize = if (big) 17.sp else 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(sub, raw = true, color = Color(0xA6FFFFFF), fontSize = if (big) 14.sp else 13.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (online && (expanded || focus || kind.isNotEmpty())) {
            Box(Modifier.background(Color.White, shape).padding(horizontal = 14.dp, vertical = 7.dp)) {
                Text(if (busy) "…" else if (kind == "ready") "OK" else if (kind.isEmpty()) "Invite" else "Accept",
                    color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, raw = true)
            }
        }
    }
}
