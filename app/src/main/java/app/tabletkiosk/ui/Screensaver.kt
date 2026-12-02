package app.tabletkiosk.ui

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import app.tabletkiosk.Graph
import app.tabletkiosk.browser.UrlRules
import app.tabletkiosk.config.Config
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

/** Screensaver kinds (spec 10.1). The first touch only closes it (handled by the activity). */
@Composable
fun Screensaver(cfg: Config) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (cfg.str("screensaver.type")) {
            "dim" -> Unit
            "clock" -> MovingClock(cfg)
            "image" -> ImageSaver(cfg.str("screensaver.image"))
            "playlist" -> PlaylistSaver(cfg)
            "url" -> UrlSaver(cfg.str("screensaver.url"))
        }
    }
}

@Composable
private fun MovingClock(cfg: Config) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); tick++ } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Shift the clock once a minute against burn-in (spec 10.1).
        val rnd = remember(tick) { Random(tick + 17) }
        val dx = ((rnd.nextFloat() - 0.5f) * maxWidth.value * 0.5f).dp
        val dy = ((rnd.nextFloat() - 0.5f) * maxHeight.value * 0.5f).dp
        Box(Modifier.align(Alignment.Center).offset(dx, dy)) {
            androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Clock(Modifier, 120, showDate = cfg.bool("screensaver.clock.showDate"))
                if (cfg.bool("screensaver.clock.showBattery")) {
                    val s = Graph.state.current
                    androidx.compose.material3.Text("${s.batteryPercent}%", color = Color(0xFF8A929E), fontSize = androidx.compose.ui.unit.TextUnit(22f, androidx.compose.ui.unit.TextUnitType.Sp))
                }
            }
        }
    }
}

private fun decode(file: File, maxSide: Int = 1920): ImageBitmap? = runCatching {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, opts)
    var sample = 1
    while (opts.outWidth / sample > maxSide || opts.outHeight / sample > maxSide) sample *= 2
    BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

@Composable
private fun ImageSaver(name: String) {
    var bmp by remember(name) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(name) { bmp = withContext(Dispatchers.IO) { Graph.media.file(name)?.let { decode(it) } } }
    bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
}

@Composable
private fun PlaylistSaver(cfg: Config) {
    val names = cfg.list("screensaver.playlist.items").filter { Graph.media.file(it) != null }
    if (names.isEmpty()) return
    val order = remember(names, cfg.str("screensaver.playlist.order")) {
        if (cfg.str("screensaver.playlist.order") == "random") names.shuffled() else names
    }
    var index by remember(order) { mutableIntStateOf(0) }
    val current = order[index % order.size]
    val next = { index = (index + 1) % order.size }
    if (Graph.media.isVideo(current)) {
        VideoItem(Graph.media.file(current)!!, cfg.bool("screensaver.playlist.videoSound"), single = order.size == 1, onEnd = next)
    } else {
        var bmp by remember(current) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(current) {
            bmp = withContext(Dispatchers.IO) { Graph.media.file(current)?.let { decode(it) } }
            delay(cfg.int("screensaver.playlist.imageSec") * 1000L)
            if (order.size > 1) next()
        }
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
    }
}

@Composable
private fun VideoItem(file: File, sound: Boolean, single: Boolean, onEnd: () -> Unit) {
    val ctx = LocalContext.current
    val player = remember(file) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            volume = if (sound) 1f else 0f
            repeatMode = if (single) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) onEnd() }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { onEnd() }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { c ->
            PlayerView(c).apply {
                useController = false
                this.player = player
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
        },
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun UrlSaver(url: String) {
    if (url.isBlank()) return
    val host = UrlRules.hostOf(url)
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                // Its own window, no bridge, stays on the screensaver's host (spec 10.1).
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                        request.isForMainFrame && UrlRules.hostOf(request.url.toString()) != host

                    // Without this a renderer crash would take the whole kiosk down.
                    override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                        app.tabletkiosk.Graph.log.log(app.tabletkiosk.log.Level.WARNING, "browser", "render_gone", "Screensaver page renderer stopped")
                        (view.parent as? ViewGroup)?.removeView(view)
                        view.destroy()
                        app.tabletkiosk.Graph.controller.stopScreensaver("renderer")
                        return true
                    }
                }
                loadUrl(url)
            }
        },
        onRelease = { it.destroy() },
    )
}
