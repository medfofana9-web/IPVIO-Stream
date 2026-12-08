package com.ipvio.stream

import androidx.compose.foundation.background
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

/** Player panel: start a party for what is playing, who is watching, shared controls, reactions, leave or end. */
@Composable
fun WatchPartyPanel(modifier: Modifier, start: suspend () -> String?, startTogether: () -> Unit, rewind: () -> Unit, askReady: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = WatchParty.state
    var busy by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(s?.code) { delay(80); runCatching { first.requestFocus() } }
    // Same look as the other player panels (player redesign, 27 Nov 2026): opaque dark card, hairline edge
    val shape = RoundedCornerShape(PT.PanelRadius)
    Column(modifier.width(620.dp).clip(shape).background(PT.PanelBg).border(1.dp, Color(0x1AFFFFFF), shape).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Watch together", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, raw = true)
        if (s == null) {
            Text("Everyone on your account sees Join on their Home screen – no code needed. Each TV plays from its own sources, in sync.",
                color = Color(0xB3FFFFFF), fontSize = 16.sp, raw = true)
            WatchParty.error?.let { Text(it, color = DS.Gold, fontSize = 15.sp, raw = true) }
            // Invitations from the other profiles: one press joins (this title closes, theirs opens in sync)
            Presence.others.filter { it.invite.isNotBlank() }.forEach { w ->
                PillButton("Join " + w.name + " – " + w.title, raw = true) {
                    if (!busy) { busy = true; scope.launch { WatchParty.join(ctx, w.party); busy = false; onClose() } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(if (busy) "Starting …" else "Start and invite", Modifier.focusRequester(first), light = true, icon = AIcon.Person, raw = true) {
                    if (busy) return@PillButton
                    busy = true
                    scope.launch { start(); busy = false }
                }
                PillButton("Close", raw = true) { onClose() }
            }
        } else {
            val others = (if (s.host) WatchParty.members.toList() else listOf(s.hostName) + WatchParty.members)
                .filter { it.isNotBlank() && it != Profiles.activeName() }.distinct()
            Text(if (others.isEmpty()) "Waiting for someone to join from their Home screen" else "Watching with " + others.joinToString(", "),
                color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, raw = true)
            if (WatchParty.waitingFor.isNotEmpty()) Text("Waiting for " + WatchParty.waitingFor.joinToString(", ") + " to load …", color = DS.Gold, fontSize = 15.sp, raw = true)
            if (s.host) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PillButton("Send invite", Modifier.focusRequester(first), light = true, raw = true) { WatchParty.sendInvite() }
                    PillButton("Ready check", raw = true) { askReady(); onClose() }
                    PillButton("Start together  3 · 2 · 1", raw = true) { startTogether(); onClose() }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallPill("Back 10 s for everyone") { rewind(); onClose() }
                    SmallPill(if (WatchParty.shared) "Everyone can pause and skip: On" else "Everyone can pause and skip: Off") { WatchParty.setEveryoneControls(!WatchParty.shared) }
                }
            } else {
                SmallPill("Back 10 s for everyone") { rewind(); onClose() }
                Text(if (WatchParty.shared) "Pause, play or skip here and every TV does it too." else "Only " + s.hostName.ifBlank { "the host" } + " controls playback.",
                color = Color(0xB3FFFFFF), fontSize = 15.sp, raw = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                WatchPartyLogicUi.REACTIONS.forEachIndexed { i, r ->
                    SmallPill(r, if (i == 0 && !s.host) Modifier.focusRequester(first) else Modifier) { WatchParty.send(ctx, r) }
                }
            }
            // Text chat: short messages appear over the picture for everyone in the party
            var msg by remember { mutableStateOf("") }
            val sendMsg = { val t = msg.trim().take(140); if (t.isNotEmpty()) { WatchParty.send(ctx, t); msg = "" } }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Field(msg, { msg = it.take(140) }, "Say something …", onDone = { sendMsg() }) }
                PillButton("Send", raw = true) { sendMsg() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (s.host && WatchParty.canHandOver(ctx)) {
                    PillButton("Leave – " + others.firstOrNull().orEmpty().ifBlank { "they" } + " keeps watching", raw = true) { WatchParty.leave(ctx); onClose() }
                    PillButton("End for everyone", raw = true) { WatchParty.leave(ctx, endForAll = true); onClose() }
                } else PillButton(if (s.host) "End the party" else "Leave the party", raw = true) { WatchParty.leave(ctx); onClose() }
                PillButton("Close", raw = true) { onClose() }
            }
            if (s.host) Text("Someone on another Fof TV account? They join with code " + s.code.chunked(3).joinToString(" ") + " (profile circle → Join a watch party).",
                color = Color(0x80FFFFFF), fontSize = 13.sp, raw = true)
        }
    }
}

object WatchPartyLogicUi {
    val REACTIONS = listOf("👍", "😂", "😮", "🔥", "❤️", "👏")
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
            Text("● in sync", color = Color(0xFF7BE39A), fontSize = 14.sp, raw = true)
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
    val live = Presence.others.filter { it.party.isNotBlank() }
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
    if (WatchParty.state != null) return
    val w = Presence.others.firstOrNull { it.invite.isNotBlank() && it.invite !in WatchPartyInvites.dismissed } ?: return
    var shownFor by remember { mutableStateOf("") }
    LaunchedEffect(w.invite) { shownFor = w.invite; delay(12_000); WatchPartyInvites.dismissed.add(w.invite) }
    if (shownFor != w.invite) return
    Box(modifier.padding(28.dp).clip(RoundedCornerShape(50)).background(Color(0xE6111218)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(50))
        .padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(w.name + " invited you to watch " + w.title + "  ·  open Watch together to join", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, raw = true)
    }
}

object WatchPartyInvites {
    /** Invitations closed with "Not now" (or shown in the player) on this TV, by party and invite time. */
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
    LaunchedEffect(w.invite) { delay(120); runCatching { first.requestFocus() } }
    androidx.activity.compose.BackHandler { WatchPartyInvites.dismissed.add(w.invite) }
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
                PillButton("Not now", raw = true) { WatchPartyInvites.dismissed.add(w.invite) }
            }
        }
    }
}
