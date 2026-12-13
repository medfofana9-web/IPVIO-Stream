package com.ipvio.stream

import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

// Guests use the FOF TV screens with the guest passcode (no account session; owner data stays locked by the database).
// Web players the guest screens may open full screen (the four movie players and SportsBite)
private val PLAYER_HOSTS = listOf("cinesrc.st", "vidora.ac", "vidlink.pro", "vidfast.vc", "sportsbite.org")
private const val FAMILY_URL = "https://foftv.com/app/#guest"
// The screens moved from GitHub Pages to foftv.com (Dec 2026); the old address forwards there, so both stay allowed
private val SITE_HOSTS = setOf("foftv.com", "www.foftv.com", "medfofana9-web.github.io")

// The UI test jobs install a separate 9.9.9-test binary on a clean emulator.
// They can open the local sample playlist without ever granting an account session.
internal fun sampleLibrary(c: android.content.Context): Boolean =
    BuildConfig.VERSION_NAME == "9.9.9-test" &&
        PlaylistStore.savedUrl(c) == "http://10.0.2.2:8000/test.m3u" &&
        !FofAccount.signedIn && !FofAccount.needsVerification

/** The personal app is never composed while resolving a cached login or viewing the guest site. */
@Composable
fun HouseholdGate(pick: Boolean) {
    val context = LocalContext.current
    val owner = FofAccount.signedInState
    var checking by remember { mutableStateOf(FofAccount.needsVerification) }
    var retry by remember { mutableStateOf(false) }
    var sample by remember { mutableStateOf(sampleLibrary(context) && SignInGate.skipped(context)) }
    var guest by remember { mutableStateOf(false) }
    LaunchedEffect(checking) {
        if (checking) {
            FofAccount.verifySaved(context)
            retry = FofAccount.needsVerification
            checking = false
        }
    }
    DisposableEffect(owner, guest) {
        if (owner && !guest) RemoteHub.start(context) else RemoteHub.stop()
        onDispose { RemoteHub.stop() }
    }
    when {
        sample && sampleLibrary(context) -> App(pick)
        guest -> FamilyViewer { guest = false }
        owner -> App(pick)
        checking -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { FofLogo(96.dp, 64.sp) }
        retry -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            PillButton("Reconnect to verify account", light = true, raw = true) { checking = true }
            PillButton("Sign out", raw = true) { FofAccount.signOut(context); retry = false }
        }
        else -> FofSignInScreen(onSkip = {
            if (sampleLibrary(context)) {
                SignInGate.skip(context, true)
                sample = true
            } else guest = true
        })
    }
}

@Suppress("SetJavaScriptEnabled")
@Composable
private fun FamilyViewer(exit: () -> Unit) {
    val context = LocalContext.current
    // A web player the guest screens asked to open (window.FofTV.play): full screen, controlled by the remote
    var player by remember { mutableStateOf<String?>(null) }
    val viewer = remember {
        runCatching {
            WebView(context).apply {
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.setSupportMultipleWindows(true)
                settings.userAgentString = settings.userAgentString + " FOFTV"   // the screens switch to remote control
                addJavascriptInterface(object {
                    @android.webkit.JavascriptInterface
                    fun play(url: String) {
                        val h = runCatching { Uri.parse(url) }.getOrNull()?.takeIf { it.scheme == "https" }?.host ?: return
                        if (h !in setOf("player.videasy.ws", "strmfree.st", "strmfree.pk", "streamfree.top") && PLAYER_HOSTS.none { h == it || h.endsWith(".$it") }) return
                        post { player = url }
                    }
                }, "FofTV")
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                        val uri = request.url
                        if (uri.scheme != "https") return true
                        if (!request.isForMainFrame) return false
                        return uri.host !in SITE_HOSTS
                    }
                }
                loadUrl(FAMILY_URL)
                isFocusable = true
                isFocusableInTouchMode = true
                requestFocus()   // the remote moves through the page right away
            }
        }.getOrNull()
    }
    // Back closes what is open on the screens first (panel, player, title page); on Home it returns to sign-in
    BackHandler(enabled = player == null) {
        val v = viewer ?: return@BackHandler exit()
        v.evaluateJavascript("(window.fofBack && window.fofBack()) ? 1 : 0") { r -> if (r != "1") exit() }
    }
    player?.let { u -> WebPlayerScreen(u) { player = null; viewer?.requestFocus() } }
    DisposableEffect(viewer) { onDispose { viewer?.stopLoading(); viewer?.destroy() } }
    if (viewer != null) AndroidView(factory = { viewer }, modifier = Modifier.fillMaxSize())
    else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        PillButton("Back to sign-in", raw = true) { exit() }
        PillButton("Open in browser", raw = true) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(FAMILY_URL))) }
                .onFailure { android.widget.Toast.makeText(context, "A web browser is required on this TV.", android.widget.Toast.LENGTH_LONG).show() }
        }
    }
}
