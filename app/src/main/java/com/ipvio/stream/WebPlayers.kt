package com.ipvio.stream

import android.annotation.SuppressLint
import android.net.Uri
import android.view.KeyEvent
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Web players (Dec 2026): Vidora, CineSrc, VidLink and VidFast, the same four the Mac and the website use. They come
 * after DragonStreams in the sources panel, play when nothing else has the title, and bring their own English
 * subtitles. They play in a full-screen web view; the remote's OK pauses and plays, Left and Right jump 10 s.
 */
object WebPlayers {
    val names = listOf("CineSrc", "Vidora", "VidLink", "VidFast", "Videasy")   // fastest to start first
    private val hosts = mapOf("Vidora" to "https://vidora.ac", "CineSrc" to "https://cinesrc.st", "VidLink" to "https://vidlink.pro", "VidFast" to "https://vidfast.vc", "Videasy" to "https://player.videasy.ws")

    fun url(name: String, tmdb: Int, series: Boolean, season: Int, ep: Int): String? {
        val host = hosts[name] ?: return null
        if (tmdb <= 0 || (series && (season <= 0 || ep <= 0))) return null
        val cine = name == "CineSrc"
        val path = (if (cine || name == "Videasy") "/embed" else "") + (if (series) "/tv/" else "/movie/") + tmdb
        return when {
            !series -> host + path
            cine -> "$host$path?s=$season&e=$ep"
            else -> "$host$path/$season/$ep"
        }
    }
}

// Remote keys reach the page's video element (the players draw their own controls for the mouse, not for a remote)
private const val TOGGLE = "(function(){var v=document.querySelector('video');if(!v)return false;if(v.paused)v.play();else v.pause();return true})()"
private fun seek(s: Int) = "(function(){var v=document.querySelector('video');if(v)v.currentTime=Math.max(0,v.currentTime+($s))})()"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPlayerScreen(
    url: String, title: String? = null, onSources: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null, onClose: () -> Unit
) {
    val context = LocalContext.current
    val home = remember(url) { Uri.parse(url).host.orEmpty().split('.').takeLast(2).joinToString(".") }
    val shared = remember(url, title) {
        val uri = Uri.parse(url)
        if (title == null || uri.scheme != "https" || uri.host != "cinesrc.st" || uri.port != -1) null
        else runCatching {
            fun asset(name: String) = context.assets.open(name).bufferedReader().use { it.readText() }
            fun quoted(s: String) = org.json.JSONObject.quote(s).replace("<", "\\u003c")
            val season = uri.getQueryParameter("s")?.toIntOrNull() ?: 0
            val episode = uri.getQueryParameter("e")?.toIntOrNull() ?: 0
            """<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
            <style>*{box-sizing:border-box}body{margin:0;color:white;background:black;font:16px sans-serif}
            button{color:inherit;font:inherit}.grow{flex:1}.ic-back10:before{content:'↶10'}.ic-fwd10:before{content:'10↷'}
            ${asset("guest.css")}</style>
            <body class="tv"><div id="player"></div><script>
            function fmt(s){return new Date(Math.floor(s)*1000).toISOString().slice(s<3600?14:11,19)}
            ${asset("web-sources.js")}
            document.addEventListener('keydown', e=>{
                if(WebSources.remote(e.key)){e.preventDefault();e.stopImmediatePropagation()}
            },true);
            WebSources.mountTv(${quoted(url)},${quoted(title)},$season,$episode);
            </script>"""
        }.getOrNull()
    }
    val view = remember(url, shared) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.setSupportMultipleWindows(false)   // ad pop-ups never open
            setBackgroundColor(android.graphics.Color.BLACK)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                // The page stays on the player's own site; ads that try to take over the whole screen are refused
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    if (!r.isForMainFrame) return false
                    if (shared != null) {
                        when (r.url.toString()) {
                            "https://fof.invalid/close" -> onClose()
                            "https://fof.invalid/sources" -> onSources?.invoke()
                            "https://fof.invalid/next" -> onNext?.invoke()
                        }
                        return true
                    }
                    val h = r.url.host.orEmpty()
                    return r.url.scheme != "https" || !(h == home || h.endsWith(".$home"))
                }
            }
            setOnKeyListener { v, code, e ->
                if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                val w = v as WebView
                if (shared != null) {
                    // Let the focused frame receive the D-pad in original-controls mode.
                    val key = when (code) {
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "MediaPlayPause"
                        KeyEvent.KEYCODE_MEDIA_REWIND -> "ArrowLeft"
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "ArrowRight"
                        else -> return@setOnKeyListener false
                    }
                    w.evaluateJavascript("WebSources.remote('$key')", null)
                    return@setOnKeyListener true
                }
                when (code) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { w.evaluateJavascript(TOGGLE, null); true }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> { w.evaluateJavascript(seek(-10), null); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { w.evaluateJavascript(seek(10), null); true }
                    else -> false
                }
            }
            isFocusable = true
            isFocusableInTouchMode = true
            if (shared == null) loadUrl(url)
            else loadDataWithBaseURL("https://fof.invalid/", shared, "text/html", "UTF-8", null)
            requestFocus()
        }
    }
    DisposableEffect(view) { onDispose { view.stopLoading(); view.destroy() } }
    val back: () -> Unit = {
        if (shared == null) onClose()
        else view.evaluateJavascript("WebSources.remote('Back')") { if (it != "true") onClose() }
    }
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler { back() }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        }
    }
}
