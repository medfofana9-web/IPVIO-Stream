package com.ipvio.stream

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal val youtubeTrailerId = Regex("[A-Za-z0-9_-]{11}")

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun TrailerDialog(title: String, videoId: String, onClose: () -> Unit) {
    val control = remember { FocusRequester() }
    var player by remember { mutableStateOf<WebView?>(null) }
    val toggle = { player?.evaluateJavascript("togglePlayback()", null); Unit }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF111114)).padding(24.dp)
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.MediaPlayPause) false
                    else {
                        if (event.type == KeyEventType.KeyUp) toggle()
                        true
                    }
                },
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, Modifier.weight(1f), color = Color.White, fontSize = 22.sp, raw = true)
                HeroButton("Play / Pause", AIcon.Play, false, Modifier.focusRequester(control), onClick = toggle)
                HeroButton("Close", AIcon.Check, false, onClick = onClose)
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                AndroidView(
                    modifier = Modifier.aspectRatio(16f / 9f, matchHeightConstraintsFirst = true),
                    factory = { context ->
                        WebView(context).apply {
                            isFocusable = false
                            isFocusableInTouchMode = false
                            descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                    request.isForMainFrame || request.url.scheme != "https"
                            }
                            val origin = "https://${context.packageName}"
                            loadDataWithBaseURL("$origin/", trailerPage(videoId, origin), "text/html", "UTF-8", null)
                            player = this
                        }
                    },
                    onRelease = { it.stopLoading(); it.destroy() }
                )
            }
        }
        LaunchedEffect(Unit) { control.requestFocus() }
    }
}

private fun trailerPage(videoId: String, origin: String) = """
    <!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
    <style>
      html,body,iframe { width:100%; height:100%; margin:0; border:0; background:#000; color:#fff }
      #status { position:absolute; inset:0; margin:0; display:grid; place-items:center; font:18px sans-serif; pointer-events:none }
      #status[hidden] { display:none }
    </style>
    <iframe id="trailer" title="Trailer" src="https://www.youtube-nocookie.com/embed/$videoId?enablejsapi=1&origin=$origin&autoplay=1&playsinline=1&rel=0&fs=0"
      allow="autoplay; encrypted-media" sandbox="allow-scripts allow-same-origin allow-presentation"></iframe>
    <p id="status">Loading trailer…</p>
    <script>
      let player, ready = false;
      const status = document.querySelector('#status');
      const timeout = setTimeout(unavailable, 15000);
      function unavailable() {
        status.textContent = 'Trailer unavailable';
        status.hidden = false;
      }
      function onYouTubeIframeAPIReady() {
        player = new YT.Player('trailer', { events: {
          onReady: () => { ready = true; clearTimeout(timeout); status.hidden = true; },
          onError: () => { ready = false; clearTimeout(timeout); unavailable(); }
        } });
      }
      function togglePlayback() {
        if (!ready) return;
        if ([YT.PlayerState.PLAYING, YT.PlayerState.BUFFERING].includes(player.getPlayerState())) player.pauseVideo();
        else player.playVideo();
      }
    </script>
    <script src="https://www.youtube.com/iframe_api"></script>
""".trimIndent()
