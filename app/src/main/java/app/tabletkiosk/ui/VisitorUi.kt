package app.tabletkiosk.ui

import android.graphics.drawable.Drawable
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tabletkiosk.Graph
import app.tabletkiosk.browser.BrowserState
import app.tabletkiosk.browser.ErrorKind
import app.tabletkiosk.config.Config
import app.tabletkiosk.config.Tile
import app.tabletkiosk.core.shortTime
import app.tabletkiosk.core.tr
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun KioskRoot(activity: KioskActivity) {
    val cfg by Graph.config.config.collectAsStateWithLifecycle()
    val ui by Graph.controller.ui.collectAsStateWithLifecycle()
    val br by Graph.browser.state.collectAsStateWithLifecycle()
    val device by Graph.state.state.collectAsStateWithLifecycle()

    key(cfg.language) {
        KioskTheme(cfg) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (ui.wizard) {
                    WizardScreen(activity)
                    return@Box
                }
                // Content layer
                when (ui.surface) {
                    Surface.SITE -> SiteLayer(activity, cfg, br)
                    else -> HomeScreen(cfg, ui, device.batteryPercent)
                }
                // Banners and short messages for the visitor
                Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                    if (ui.surface == Surface.SITE && !device.online && br.error == null && cfg.bool("network.offlineBanner")) {
                        Banner(cfg.str("ui.text.offline").ifBlank { tr("Нет связи", "No connection") }, Color(0xFF8A1C1C))
                    }
                    if (ui.lowBatteryBanner) Banner(tr("Низкий заряд: ${device.batteryPercent}%", "Low battery: ${device.batteryPercent}%"), Color(0xFF8A5A00))
                    if (ui.safeMode) Banner(tr("Безопасная конфигурация после сбоев", "Safe configuration after crashes"), Color(0xFF5A3A8A))
                    if (ui.unlocked) Banner(tr("Киоск снят администратором", "Kiosk unlocked by the administrator"), Color(0xFF1C4E8A))
                }
                ui.toast?.let { Toast(it, Modifier.align(Alignment.BottomCenter)) }
                if (ui.appUnavailable) {
                    InfoScreen(Icons.Default.CloudOff, tr("Приложение временно недоступно", "The app is temporarily unavailable"), cfg.str("ui.text.unavailable"))
                }
                if (ui.idleWarningEndsAt > 0) IdleWarning(cfg, ui.idleWarningEndsAt)
                ui.message?.let { MessageOverlay(it) }
                ui.maintenance?.let { text ->
                    InfoScreen(Icons.Default.Build, text.ifBlank { cfg.str("ui.text.maintenance").ifBlank { tr("Идёт обслуживание", "Maintenance in progress") } }, "", blockTouches = true)
                }
                if (ui.batteryCritical) {
                    InfoScreen(Icons.Default.BatteryAlert, tr("Планшет нужно зарядить", "Please charge the tablet"), "${device.batteryPercent}%", blockTouches = true)
                }
                AnimatedVisibility(ui.screensaver, enter = fadeIn(), exit = fadeOut()) { Screensaver(cfg) }
                if (ui.dimmed) Box(Modifier.fillMaxSize().background(Color.Black))
                if (ui.pinPrompt) PinPrompt(setup = ui.pinSetupRequired)
                if (ui.admin != null) AdminPanel(activity, ui.admin!!)
                if (ui.gestureTest) GestureTestScreen()
            }
        }
    }
}

// ---------------------------------------------------------------- site

@Composable
private fun SiteLayer(activity: KioskActivity, cfg: Config, br: BrowserState) {
    val bridgeKey = cfg.bool("bridge.enabled") to cfg.list("bridge.origins")
    Box(Modifier.fillMaxSize().background(Color.White)) {
        key(br.generation, bridgeKey) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = {
                    Graph.browser.create(activity).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    }.also { Graph.browser.onWebViewAttached() }
                },
                update = { wv -> Graph.browser.applySettings(wv, cfg) },
                onRelease = { wv ->
                    Graph.browser.detach(wv)
                    runCatching { wv.stopLoading(); wv.destroy() }
                },
            )
        }
        br.error?.let { err ->
            val title = if (err.kind == ErrorKind.OFFLINE) cfg.str("ui.text.offline").ifBlank { tr("Нет связи", "No connection") }
            else cfg.str("ui.text.unavailable").ifBlank { tr("Сервис временно недоступен", "Service temporarily unavailable") }
            ErrorScreen(
                if (err.kind == ErrorKind.OFFLINE) Icons.Default.WifiOff else Icons.Default.CloudOff,
                title, tr("Пробуем подключиться…", "Trying to reconnect…"), "${shortTime(err.at)} · ${err.code}",
            )
        }
        if (br.loading && br.error == null && br.url.isNotEmpty()) {
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(3.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)))
        }
    }
}

@Composable
fun ErrorScreen(icon: ImageVector, title: String, subtitle: String, code: String) {
    Box(Modifier.fillMaxSize().background(Color(0xFF101418)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Icon(icon, null, tint = Color(0xFFB0B8C4), modifier = Modifier.size(72.dp))
            Spacer(Modifier.height(24.dp))
            Text(title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Color(0xFFB0B8C4), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(subtitle, color = Color(0xFFB0B8C4), fontSize = 18.sp)
            }
        }
        Text(code, color = Color(0xFF6B7380), fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp))
    }
}

@Composable
private fun InfoScreen(icon: ImageVector, title: String, subtitle: String, blockTouches: Boolean = false) {
    Box(
        Modifier.fillMaxSize().background(Color(0xF0101418)).then(if (blockTouches) Modifier.clickable(enabled = true, onClick = {}) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Icon(icon, null, tint = Color(0xFFB0B8C4), modifier = Modifier.size(72.dp))
            Spacer(Modifier.height(24.dp))
            Text(title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(subtitle, color = Color(0xFFB0B8C4), fontSize = 18.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Banner(text: String, color: Color) {
    Box(Modifier.fillMaxWidth().background(color).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, fontSize = 15.sp)
    }
}

@Composable
private fun Toast(text: String, modifier: Modifier) {
    Surface(modifier.padding(bottom = 48.dp), shape = RoundedCornerShape(24.dp), color = Color(0xE6202428)) {
        Text(text, color = Color.White, fontSize = 17.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp))
    }
}

@Composable
private fun IdleWarning(cfg: Config, endsAt: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(endsAt) {
        while (true) { now = System.currentTimeMillis(); delay(200) }
    }
    val left = ((endsAt - now + 999) / 1000).coerceAtLeast(0)
    Box(Modifier.fillMaxSize().background(Color(0xCC000000)).clickable { Graph.controller.onUserActivity() }, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Text(cfg.str("ui.text.stillHere").ifBlank { tr("Вы ещё здесь?", "Are you still there?") },
                color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            Text("$left", color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.height(28.dp))
            Button(
                onClick = { Graph.controller.onUserActivity() },
                modifier = Modifier.fillMaxWidth(0.5f).height(88.dp),
                shape = RoundedCornerShape(20.dp),
            ) { Text(tr("Продолжить", "Continue"), fontSize = 26.sp) }
        }
    }
}

@Composable
private fun MessageOverlay(m: VisitorMessage) {
    Box(Modifier.fillMaxSize().background(Color(0xE6101418)).clickable(enabled = true) {}, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 720.dp).padding(32.dp)) {
            Text(m.text, color = Color.White, fontSize = 30.sp, textAlign = TextAlign.Center)
            if (m.dismissible) {
                Spacer(Modifier.height(28.dp))
                Button(onClick = { Graph.controller.hideMessage() }, modifier = Modifier.height(72.dp), shape = RoundedCornerShape(18.dp)) {
                    Text(tr("Закрыть", "Close"), fontSize = 22.sp)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- home screen (spec 8.1)

@Composable
private fun HomeScreen(cfg: Config, ui: UiState, battery: Int) {
    val bg = parseColor(cfg.str("home.background"), Color(0xFF101418))
    val tiles = cfg.tiles
    Box(Modifier.fillMaxSize().background(bg)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 32.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(cfg.str("home.title"), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (cfg.bool("home.showClock")) Clock(Modifier, 22)
                if (cfg.bool("home.showBattery")) {
                    Spacer(Modifier.width(16.dp))
                    Text("$battery%", color = Color(0xFFB0B8C4), fontSize = 18.sp)
                }
            }
            Spacer(Modifier.height(28.dp))
            if (tiles.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(tr("Плитки не настроены", "No tiles configured"), color = Color(0xFF8A929E), fontSize = 20.sp)
                }
            } else {
                val minSize = if (cfg.str("home.tileSize") == "large") 220.dp else 160.dp
                LazyVerticalGrid(columns = GridCells.Adaptive(minSize), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    items(tiles, key = { it.id }) { t -> TileCard(t, minSize) }
                }
            }
        }
    }
}

@Composable
private fun TileCard(t: Tile, size: androidx.compose.ui.unit.Dp) {
    val ctx = LocalContext.current
    val installed = remember(t.packageName) { t.isSite || runCatching { ctx.packageManager.getApplicationInfo(t.packageName, 0) }.isSuccess }
    val icon: Drawable? = remember(t.packageName, t.icon) {
        if (t.isApp) runCatching { ctx.packageManager.getApplicationIcon(t.packageName) }.getOrNull() else null
    }
    val title = t.title.ifBlank { if (t.isApp) InstalledApps.label(ctx, t.packageName) else t.url.removePrefix("https://").substringBefore('/') }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color(0x22FFFFFF),
        modifier = Modifier.height(size * 0.85f).clickable(enabled = installed) { Graph.controller.openTile(t.id) },
    ) {
        Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (icon != null) {
                Image(icon.toBitmap(192, 192).asImageBitmap(), null, Modifier.size(size * 0.38f), alpha = if (installed) 1f else 0.35f)
            } else {
                Icon(Icons.Default.Language, null, tint = Color.White, modifier = Modifier.size(size * 0.32f))
            }
            Spacer(Modifier.height(14.dp))
            Text(title, color = if (installed) Color.White else Color(0xFF8A929E), fontSize = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            if (!installed) Text(tr("недоступно", "unavailable"), color = Color(0xFF8A929E), fontSize = 14.sp)
        }
    }
}

@Composable
fun Clock(modifier: Modifier, sizeSp: Int, showDate: Boolean = false) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        val locale = LocalConfiguration.current.locales[0]
        Text(SimpleDateFormat("HH:mm", locale).format(Date(now)), color = Color.White, fontSize = sizeSp.sp, fontWeight = FontWeight.Light)
        if (showDate) {
            val fmt = SimpleDateFormat("EEEE, d MMMM", if (app.tabletkiosk.core.Lang.isRussian) Locale.forLanguageTag("ru") else Locale.ENGLISH)
            Text(fmt.format(Date(now)), color = Color(0xFFB0B8C4), fontSize = (sizeSp / 4).sp)
        }
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, modifier.height(52.dp), enabled = enabled, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors()) { Text(text) }
}
