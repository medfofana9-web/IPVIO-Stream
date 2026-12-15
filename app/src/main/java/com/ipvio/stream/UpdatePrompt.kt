package com.ipvio.stream

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun UpdatePromptHost() {
    val ctx = LocalContext.current
    val upd = AppUpdate.available ?: return
    if (AppUpdate.dismissedFor == upd.name || SportSession.watching != null || AppNav.playing) return
    val scope = rememberCoroutineScope()
    var status by remember(upd) { mutableStateOf<AppUpdate.InstallStatus?>(null) }
    val step = status
    val busy = step is AppUpdate.InstallStatus.Downloading || step == AppUpdate.InstallStatus.Preparing
    val failed = step is AppUpdate.InstallStatus.Failed
    val handedOff = step == AppUpdate.InstallStatus.HandedOff
    val focus = remember { FocusRequester() }
    val current = remember(ctx) { AppUpdate.currentName(ctx) }
    val notes = remember(upd) { upd.notes.replace(Regex("""\s*\(#\d+\)(?=\s*(?:·|$))"""), "").trim() }
    // Not over the screensaver (#290, #291, #292): the dialog is a window of its own, so it was built and drawn on top of
    // the idle artwork. It shows when a key ends the screensaver; a running download keeps its progress on screen.
    val hidden = Ambient.on && !busy
    LaunchedEffect(upd, busy, handedOff, hidden) {
        if (!busy && !hidden) { delay(100); runCatching { focus.requestFocus() } }
    }
    if (hidden) return

    Dialog(
        onDismissRequest = { if (!busy) AppUpdate.dismissedFor = upd.name },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color(0xC9000000)).padding(24.dp), contentAlignment = Alignment.Center) {
            val shape = RoundedCornerShape(24.dp)
            Column(
                Modifier.widthIn(max = 620.dp).fillMaxWidth().clip(shape)
                    .background(Brush.verticalGradient(listOf(Color(0xFF222734), Color(0xFF11141C))))
                    .border(1.dp, Color(0xFF3C4353), shape)
                    .verticalScroll(rememberScrollState()).padding(30.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.size(54.dp).background(Color(0xFF333B4C), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                        AppIcon(AIcon.Download, Color(0xFFDBE7FF), size = 27.dp)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Update verfügbar", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                        Text("Fof TV  ${upd.name}", color = Color(0xFFC6D6F3), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, raw = true)
                    }
                }
                if (current.isNotBlank()) Text("Installed version  $current", color = Color(0xFFA9B2C5), fontSize = 14.sp, raw = true)
                if (notes.isNotBlank()) {
                    Column(
                        Modifier.fillMaxWidth().background(Color(0xFF171B25), RoundedCornerShape(14.dp)).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("What’s new", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, raw = true)
                        Text(notes, color = Color(0xFFCED5E4), fontSize = 15.sp, lineHeight = 21.sp, maxLines = 4, overflow = TextOverflow.Ellipsis, raw = true)
                    }
                }
                when (step) {
                    is AppUpdate.InstallStatus.Downloading -> UpdateProgress("Downloading update", step.percent)
                    AppUpdate.InstallStatus.Preparing -> UpdateProgress("Preparing the Android installer")
                    AppUpdate.InstallStatus.HandedOff -> Text("Confirm the update in the Android installer. If you canceled it, you can try again here.", color = Color(0xFFCED5E4), fontSize = 15.sp, lineHeight = 21.sp, raw = true)
                    is AppUpdate.InstallStatus.Failed -> Text(step.message, color = Color(0xFFFFC199), fontSize = 15.sp, lineHeight = 21.sp)
                    null -> Text("Deine Playlists und Einstellungen bleiben erhalten. Android fragt vor der Installation einmal nach.", color = Color(0xFFB7C0D2), fontSize = 15.sp, lineHeight = 21.sp)
                }
                if (!busy) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                    PillButton("Später") { AppUpdate.dismissedFor = upd.name }
                    PillButton(if (failed || handedOff) "Try again" else "Jetzt aktualisieren", light = true, modifier = Modifier.focusRequester(focus), icon = AIcon.Download) {
                        if (status is AppUpdate.InstallStatus.Downloading || status == AppUpdate.InstallStatus.Preparing) return@PillButton
                        status = AppUpdate.InstallStatus.Downloading(-1)
                        scope.launch { AppUpdate.installUpdate(ctx, upd) { status = it } }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateProgress(label: String, percent: Int = -1) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, raw = true)
            if (percent >= 0) Text("${percent.coerceIn(0, 100)}%", color = Color(0xFFC6D6F3), fontSize = 16.sp, raw = true)
        }
        if (percent >= 0) {
            val fraction = percent.coerceIn(0, 100) / 100f
            val shape = RoundedCornerShape(50)
            Box(Modifier.fillMaxWidth().height(6.dp).clip(shape).background(Color(0xFF394459))
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) }) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Color(0xFF97B6F4)))
            }
        }
    }
}
