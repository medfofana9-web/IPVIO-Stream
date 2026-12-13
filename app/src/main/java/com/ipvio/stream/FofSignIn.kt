package com.ipvio.stream

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Pure rules of the TV sign-in screen (unit-tested). */
object SignInLogic {
    /**
     * Forgot password by emailed code. Off until the account service sends its own emails (custom SMTP) with a
     * reset template that contains the 6-digit code ({{ .Token }}); the built-in sender only sends a link, and only to
     * the project's team members.
     */
    const val RESET_BY_CODE = false

    /** An activation code on screen is valid this long, then a new one is made. */
    const val CODE_TTL_MS = 10 * 60_000L

    fun left(startedAt: Long, now: Long): Long = (CODE_TTL_MS - (now - startedAt)).coerceAtLeast(0)
    fun clock(ms: Long): String { val s = (ms + 999) / 1000; return "%d:%02d".format(s / 60, s % 60) }

    /** Null = ok, else what to fix (checked before anything is sent). */
    fun check(mail: String, pw: String, confirm: String?, create: Boolean): String? {
        val m = mail.trim()
        if (!Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(m)) return "Enter your email address."
        if (pw.isEmpty()) return "Enter your password."
        if (create && pw.length < 8) return "Use at least 8 characters for the password."
        if (create && confirm != pw) return "The two passwords are different."
        return null
    }

    /** Phone progress: 0 waiting for the phone, 1 phone opened the page, 2 phone sent the sign-in. */
    fun phoneStep(codeAt: Long, phoneAt: Long, signInAt: Long): Int = when {
        signInAt >= codeAt && signInAt > 0 -> 2
        phoneAt >= codeAt && phoneAt > 0 -> 1
        else -> 0
    }
}

/** First screen on a TV that is not signed in: Sign in, Create account, or use this TV without an account. */
object SignInGate {
    private fun prefs(c: Context) = FofAccount.devicePrefs(c)
    /** "Use without an account" chosen on this TV: the welcome screen is not shown again on launch. */
    fun skipped(c: Context) = prefs(c).getBoolean("welcome_skipped", false)
    fun skip(c: Context, v: Boolean) { prefs(c).edit().putBoolean("welcome_skipped", v).apply() }
}

private val FIT_W = 1120.dp
private val FIT_H = 680.dp

@Composable
fun FofSignInScreen(start: String = "welcome", onSkip: (() -> Unit)?, onClose: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    var mode by remember { mutableStateOf(start) }   // welcome, signin, create
    if (mode != "welcome" || onClose != null) BackHandler { if (mode != "welcome" && start == "welcome") mode = "welcome" else onClose?.invoke() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Welcome matches the website and Mac sign-in (plain dark stage, red FOF TV wordmark); the phone panels keep the wall
        if (mode == "welcome") Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF18181B), Color(0xFF080809)), radius = 1400f)))
        else PosterWall()
        if (mode == "welcome") Text("FOF TV", color = WebRed, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, raw = true,
            modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 56.dp, vertical = 40.dp))
        else FofLogo(40.dp, 26.sp, Modifier.align(Alignment.TopStart).padding(horizontal = 48.dp, vertical = 28.dp))
        AnimatedContent(mode, transitionSpec = { fadeIn(androidx.compose.animation.core.tween(260)) togetherWith fadeOut(androidx.compose.animation.core.tween(180)) },
            modifier = Modifier.fillMaxSize(), label = "signin") { m ->
            // The panels are laid out at one fixed size and scaled down to fit, so nothing is cut off on a 960×540 dp TV
            // (the two cards side by side need about 1120×680 dp)
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val s = minOf(1f, maxWidth / FIT_W, (maxHeight - 96.dp) / FIT_H)
                Box(Modifier.requiredSize(FIT_W, FIT_H).graphicsLayer { scaleX = s; scaleY = s }, contentAlignment = Alignment.Center) {
                    if (m == "welcome" && BuildConfig.VERSION_NAME == "9.9.9-test") TestWelcome({ mode = "signin" }, onSkip)
                    else if (m == "welcome") Welcome({ mode = "signin" }, onSkip)
                    else SignInPanel(create = m == "create", { mode = if (m == "create") "signin" else "create" })
                }
            }
        }
    }
    // Signed in (on the phone or here): the account's profiles come next
    LaunchedEffect(FofAccount.signedInState) { if (FofAccount.signedInState) { SignInGate.skip(ctx, false); AccountCloud.refreshPins(ctx); onClose?.invoke() } }
}

/** Same sign-in card as the website and the Mac app: Sign In (email, password), then Guest (passcode on the next screen). */
@Composable
private fun Welcome(onPhone: () -> Unit, onSkip: (() -> Unit)?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    var mail by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.width(540.dp).clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF19191C), Color(0xFF101012))))
                .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(18.dp))
                .padding(horizontal = 60.dp, vertical = 52.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Sign In", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold, raw = true)
            Spacer(Modifier.height(10.dp))
            Field(mail, { mail = it.trim(); err = null }, "Email", inner = Modifier.focusRequester(first))
            Field(pw, { pw = it; err = null }, "Password", password = true)
            Spacer(Modifier.height(6.dp))
            PillButton(if (busy) "Signing in …" else "Sign In", Modifier.fillMaxWidth(), light = true, raw = true) {
                if (busy) return@PillButton
                SignInLogic.check(mail, pw, null, false)?.let { err = it; return@PillButton }
                if (!DeviceCaps.online(ctx)) { err = "This TV is offline. Check the internet connection and try again."; return@PillButton }
                busy = true
                scope.launch {
                    err = FofAccount.signUpOrIn(ctx, mail, pw, false)
                    if (err == null) FofAccount.reload(ctx)
                    busy = false
                }
            }
            err?.let { Text(it, color = DS.Gold, fontSize = 16.sp, raw = true) }
            if (onSkip != null) {
                Spacer(Modifier.height(16.dp))
                OutlineWide(if (BuildConfig.VERSION_NAME == "9.9.9-test") "Sample library" else "Guest") { onSkip() }
            }
        }
        Spacer(Modifier.height(22.dp))
        SmallPill("Sign in with your phone instead") { onPhone() }
    }
}

/** The website's Guest button: full width, outlined, white text; fills white when the remote is on it. */
@Composable
private fun OutlineWide(text: String, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.fillMaxWidth().height(58.dp).clip(shape)
            .background(if (f) Color.White else Color.Transparent)
            .border(1.dp, if (f) Color.White else Color(0x40FFFFFF), shape)
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(text, color = if (f) Color(0xFF111111) else Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, raw = true) }
}

/** Emulator test build only: the earlier two-button welcome, so the UI test jobs' key presses (OK, Back, Down, OK) still reach "Sample library". */
@Composable
private fun TestWelcome(onSignIn: () -> Unit, onSkip: (() -> Unit)?) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        PillButton("Sign in", Modifier.focusRequester(first), light = true, raw = true) { onSignIn() }
        if (onSkip != null) { Spacer(Modifier.height(24.dp)); PillButton("Sample library", raw = true) { onSkip() } }
    }
}

private val WebRed = Color(0xFFE60023)

@Composable
private fun SignInPanel(create: Boolean, onSwitch: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var forgot by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (create) "Create your Fof TV account" else "Sign in to Fof TV", color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold, raw = true)
        Spacer(Modifier.height(8.dp))
        Text(if (create) "One account for the whole home. Up to 10 profiles, each with its own history and lists." else "Your profiles, addons and Continue Watching come along.",
            color = Color(0xB3FFFFFF), fontSize = 19.sp, raw = true)
        Spacer(Modifier.height(36.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.Top) {
            PhoneCard(create)
            if (forgot) ForgotCard { forgot = false } else Column(Modifier.width(520.dp).height(470.dp).glass(RoundedCornerShape(DS.RadiusL), 1).padding(30.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Or on this TV", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, raw = true)
                var mail by remember { mutableStateOf("") }
                var pw by remember { mutableStateOf("") }
                var pw2 by remember { mutableStateOf("") }
                var err by remember { mutableStateOf<String?>(null) }
                var busy by remember { mutableStateOf(false) }
                Field(mail, { mail = it.trim(); err = null }, "Email")
                Field(pw, { pw = it; err = null }, "Password", password = true)
                if (create) Field(pw2, { pw2 = it; err = null }, "Password again", password = true)
                err?.let { Text(it, color = DS.Gold, fontSize = 16.sp, raw = true) }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton(if (busy) (if (create) "Creating …" else "Signing in …") else (if (create) "Create account" else "Sign in"), light = true, raw = true) {
                        if (busy) return@PillButton
                        SignInLogic.check(mail, pw, if (create) pw2 else null, create)?.let { err = it; return@PillButton }
                        if (!DeviceCaps.online(ctx)) { err = "This TV is offline. Check the internet connection and try again."; return@PillButton }
                        busy = true
                        scope.launch {
                            err = FofAccount.signUpOrIn(ctx, mail, pw, create)
                            // Created but the service wants a confirmed email first: say so plainly
                            if (err == null && !FofAccount.signedIn) err = "Check your email to confirm the account, then sign in."
                            if (err == null) FofAccount.reload(ctx)
                            busy = false
                        }
                    }
                    PillButton(if (create) "I have an account" else "Create account", raw = true) { onSwitch() }
                }
                if (!create && SignInLogic.RESET_BY_CODE) SmallPill("Forgot password?") { forgot = true }
            }
        }
    }
}

/** QR and short code for the phone, with progress, expiry and a new code on demand. */
@Composable
private fun PhoneCard(create: Boolean) {
    val ctx = LocalContext.current
    val ip = remember { PhoneImport.localIp() }
    var nonce by remember { mutableIntStateOf(0) }
    var codeAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val server = remember(nonce) { if (nonce > 0) RemoteHub.stop(); RemoteHub.start(ctx) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(nonce) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    val left = SignInLogic.left(codeAt, now)
    val step = SignInLogic.phoneStep(codeAt, RemoteHub.phoneAt, RemoteHub.phoneSignInAt)
    Column(Modifier.width(520.dp).height(470.dp).glass(RoundedCornerShape(DS.RadiusL), 1).padding(30.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("With your phone (fastest)", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, raw = true)
        when {
            ip == null -> Text("This TV is not on Wi-Fi, so the phone can't reach it. Use email and password on the right.", color = DS.Gold, fontSize = 17.sp, raw = true, textAlign = TextAlign.Center)
            server == null -> {
                Text("The sign-in code could not be started.", color = DS.Gold, fontSize = 17.sp, raw = true)
                PillButton("Try again", raw = true) { nonce++; codeAt = System.currentTimeMillis() }
            }
            left == 0L -> {
                Spacer(Modifier.height(60.dp))
                Text("This code has expired.", color = Color.White, fontSize = 20.sp, raw = true)
                PillButton("Get a new code", light = true, raw = true) { nonce++; codeAt = System.currentTimeMillis() }
            }
            else -> {
                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).padding(10.dp)) { QrImage("http://$ip:${server.port}/in?code=${server.code}", 210.dp) }
                Text("Scan with your phone camera" + (if (create) ", then create your account" else ", then sign in"), color = Color(0xB3FFFFFF), fontSize = 16.sp, raw = true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Code", color = Color(0x99FFFFFF), fontSize = 16.sp, raw = true)
                    Text(server.code, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, raw = true)
                    Text("· expires in " + SignInLogic.clock(left), color = Color(0x99FFFFFF), fontSize = 16.sp, raw = true)
                }
                Text(when (step) { 2 -> "Signing in from your phone …"; 1 -> "Phone connected. Finish on your phone."; else -> "Waiting for your phone …" },
                    color = if (step > 0) DS.Gold else Color(0x80FFFFFF), fontSize = 17.sp, raw = true)
            }
        }
    }
}

/** Forgot password on the TV: email → 6-digit code from the email → new password (twice). Signs the TV in when done. */
@Composable
private fun ForgotCard(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var mail by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.width(520.dp).height(470.dp).glass(RoundedCornerShape(DS.RadiusL), 1).padding(30.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Reset your password", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, raw = true)
        if (!sent) {
            Text("We'll email you a 6-digit code.", color = Color(0xB3FFFFFF), fontSize = 16.sp, raw = true)
            Field(mail, { mail = it.trim(); err = null }, "Email")
        } else {
            Text("Enter the code from the email sent to $mail, then a new password.", color = Color(0xB3FFFFFF), fontSize = 16.sp, raw = true)
            Field(code, { code = it.filter { ch -> ch.isDigit() }.take(8); err = null }, "Code", number = true)
            Field(pw, { pw = it; err = null }, "New password", password = true)
            Field(pw2, { pw2 = it; err = null }, "New password again", password = true)
        }
        err?.let { Text(it, color = DS.Gold, fontSize = 16.sp, raw = true) }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(if (busy) "One moment …" else if (!sent) "Send code" else "Set password", light = true, raw = true) {
                if (busy) return@PillButton
                if (!sent) {
                    SignInLogic.check(mail, "x", null, false)?.let { err = it; return@PillButton }
                    busy = true
                    scope.launch { err = FofAccount.sendReset(mail); if (err == null) sent = true; busy = false }
                } else {
                    if (code.length < 6) { err = "Enter the 6-digit code from the email."; return@PillButton }
                    SignInLogic.check(mail, pw, pw2, true)?.let { err = it; return@PillButton }
                    busy = true
                    scope.launch {
                        err = FofAccount.resetWithCode(ctx, mail, code, pw)
                        if (err == null) FofAccount.reload(ctx)
                        busy = false
                    }
                }
            }
            if (sent) PillButton("Send again", raw = true) { scope.launch { err = FofAccount.sendReset(mail) ?: "A new code is on its way." } }
            PillButton("Back", raw = true) { onBack() }
        }
    }
}
