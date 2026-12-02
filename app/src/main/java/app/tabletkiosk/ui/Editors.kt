package app.tabletkiosk.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.wifi.ScanResult
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.provider.Settings as AndroidSettings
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tabletkiosk.Graph
import app.tabletkiosk.config.Config
import app.tabletkiosk.config.Source
import app.tabletkiosk.config.Tile
import app.tabletkiosk.core.asStrList
import app.tabletkiosk.core.randomId
import app.tabletkiosk.core.tr
import app.tabletkiosk.log.Level
import app.tabletkiosk.secrets.PinCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

// ---------------------------------------------------------------- exit gesture draft and test (spec 12.1)

/** Gesture settings changed on the tablet wait here until the gesture has been performed once. */
object GestureDraft {
    private val changes = mutableStateMapOf<String, JsonElement>()
    fun stage(key: String, value: JsonElement) { changes[key] = value }
    fun value(key: String): JsonElement? = changes[key]
    fun hasChanges() = changes.isNotEmpty()
    fun clear() = changes.clear()
    fun effective(): Config = Config(Graph.config.current.values + changes)
    fun commit(): Boolean {
        if (changes.isEmpty()) return true
        val r = Graph.config.update(changes.toMap(), Source.DEVICE)
        if (r.ok) changes.clear() else Graph.controller.toast(r.errors.values.first())
        return r.ok
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GestureTestScreen() {
    val cfg = GestureDraft.effective()
    var size by remember { mutableStateOf(IntSize.Zero) }
    var progress by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    val density = LocalDensity.current.density
    val detector = remember {
        ExitGestureDetector { kind ->
            done = true
            progress = tr("Жест распознан: ", "Gesture recognised: ") + when (kind) {
                GestureKind.TAPS -> tr("касания", "taps"); GestureKind.HOLD -> tr("удержание", "hold"); GestureKind.SWIPES -> tr("смахивания", "swipes")
            }
            if (GestureDraft.hasChanges() && GestureDraft.commit()) {
                Graph.log.log(Level.WARNING, "security", "exit_gesture_changed", "Exit gesture changed after a successful test")
                progress += tr(" · изменения сохранены", " · changes saved")
            }
        }
    }
    detector.onProgress = { kind, n, of ->
        progress = when (kind) {
            GestureKind.TAPS -> tr("Касаний: $n из $of", "Taps: $n of $of")
            GestureKind.HOLD -> tr("Держите $of с…", "Hold for $of s…")
            GestureKind.SWIPES -> tr("Смахиваний: $n из $of", "Swipes: $n of $of")
        }
    }
    val corner = { c: String -> Settings_cornerName(c) }
    Box(
        Modifier.fillMaxSize().background(Color(0xFF0E1A2B)).onSizeChanged { size = it }
            .pointerInteropFilter { ev -> detector.onTouch(ev, size.width, size.height, density, cfg); true },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(40.dp)) {
            Text(tr("Проверка жеста выхода", "Exit gesture test"), color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(16.dp))
            val lines = buildList {
                if (cfg.bool("exit.taps.enabled")) add(tr("${cfg.int("exit.taps.count")} касаний в углу «${corner(cfg.str("exit.taps.corner"))}» за ${cfg.int("exit.taps.windowSec")} с",
                    "${cfg.int("exit.taps.count")} taps in the ${corner(cfg.str("exit.taps.corner"))} corner within ${cfg.int("exit.taps.windowSec")} s"))
                if (cfg.bool("exit.hold.enabled")) add(tr("удержание ${cfg.int("exit.hold.seconds")} с в углу «${corner(cfg.str("exit.hold.corner"))}»",
                    "hold ${cfg.int("exit.hold.seconds")} s in the ${corner(cfg.str("exit.hold.corner"))} corner"))
                if (cfg.bool("exit.swipes.enabled")) add(tr("${cfg.int("exit.swipes.count")} смахивания ${cfg.int("exit.swipes.fingers")} пальц. (${cfg.str("exit.swipes.direction")})",
                    "${cfg.int("exit.swipes.count")} swipes with ${cfg.int("exit.swipes.fingers")} finger(s) (${cfg.str("exit.swipes.direction")})"))
            }
            lines.forEach { Text("• $it", color = Color(0xFFCFD6E0), fontSize = 18.sp, textAlign = TextAlign.Center) }
            Spacer(Modifier.height(28.dp))
            Text(progress.ifBlank { tr("Выполните жест", "Perform the gesture") }, color = if (done) Color(0xFF8BE28B) else Color.White, fontSize = 22.sp)
            Spacer(Modifier.height(28.dp))
            FilledTonalButton(onClick = { Graph.controller.setGestureTest(false) }) { Text(if (done) tr("Готово", "Done") else tr("Закрыть", "Close")) }
        }
    }
}

@Suppress("FunctionName")
private fun Settings_cornerName(c: String): String =
    app.tabletkiosk.config.Settings.corners.values.firstOrNull { it.first == c }?.second?.get() ?: c

// ---------------------------------------------------------------- dialogs

object PinChange {
    var open by mutableStateOf(false)

    @Composable
    fun Dialog() {
        if (!open) return
        Box(Modifier.fillMaxSize().background(Color(0xF2101418)), contentAlignment = Alignment.Center) {
            PinSetup(tr("Новый PIN", "New PIN"), onDone = { pin ->
                Graph.secrets.setPin(pin)
                Graph.log.log(Level.WARNING, "security", "pin_changed", "PIN changed on the tablet")
                Graph.controller.toast(tr("PIN изменён", "PIN changed"))
                open = false
            }, onCancel = { open = false })
        }
    }
}

object SecretDialog {
    enum class Kind { PANEL_PASSWORD, MQTT_PASSWORD }
    private var kind by mutableStateOf<Kind?>(null)
    fun show(k: Kind) { kind = k }

    @Composable
    fun Dialog() {
        val k = kind ?: return
        var value by remember(k) { mutableStateOf("") }
        var error by remember(k) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { kind = null },
            title = { Text(if (k == Kind.PANEL_PASSWORD) tr("Пароль веб-панели", "Web panel password") else tr("Пароль брокера MQTT", "MQTT broker password")) },
            text = {
                Column {
                    OutlinedTextField(value, { value = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        supportingText = { if (k == Kind.PANEL_PASSWORD) Text(tr("Не короче 10 символов", "At least 10 characters")) })
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when (k) {
                        Kind.PANEL_PASSWORD -> {
                            if (value.length < 10) { error = tr("Слишком короткий", "Too short"); return@TextButton }
                            Graph.secrets.setPanelPassword(value)
                            Graph.log.log(Level.WARNING, "security", "panel_password_changed", "Web panel password set on the tablet")
                        }
                        Kind.MQTT_PASSWORD -> {
                            Graph.secrets.mqttPassword = value
                            Graph.mqtt.reconnect()
                        }
                    }
                    kind = null
                }) { Text(tr("Сохранить", "Save")) }
            },
            dismissButton = { TextButton(onClick = { kind = null }) { Text(tr("Отмена", "Cancel")) } },
        )
    }
}

object Confirm {
    private var text by mutableStateOf<String?>(null)
    private var action: (() -> Unit)? = null
    fun ask(t: String, a: () -> Unit) { text = t; action = a }

    @Composable
    fun Dialog() {
        val t = text ?: return
        AlertDialog(
            onDismissRequest = { text = null },
            text = { Text(t) },
            confirmButton = { TextButton(onClick = { text = null; action?.invoke() }) { Text(tr("Да", "Yes")) } },
            dismissButton = { TextButton(onClick = { text = null }) { Text(tr("Отмена", "Cancel")) } },
        )
    }
}

/** Dangerous actions ask for the PIN again and say what will happen (spec 17.4). */
object PinConfirm {
    private var text by mutableStateOf<String?>(null)
    private var action: (() -> Unit)? = null
    fun ask(t: String, a: () -> Unit) { text = t; action = a }

    @Composable
    fun Dialog() {
        val t = text ?: return
        var pin by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        AlertDialog(
            onDismissRequest = { text = null },
            title = { Text(tr("Подтвердите PIN", "Confirm with PIN")) },
            text = {
                Column {
                    Text(t)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(pin, { pin = it.filter { c -> c.isDigit() } }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        when (withContext(Dispatchers.Default) { Graph.secrets.checkPin(pin) }) {
                            PinCheck.Ok -> { text = null; action?.invoke() }
                            is PinCheck.LockedOut -> { error = tr("Ввод заблокирован", "Entry blocked"); Graph.log.log(Level.PROBLEM, "security", "pin_lockout", "PIN entry blocked") }
                            else -> error = tr("Неверный PIN", "Wrong PIN")
                        }
                    }
                }) { Text(tr("Подтвердить", "Confirm")) }
            },
            dismissButton = { TextButton(onClick = { text = null }) { Text(tr("Отмена", "Cancel")) } },
        )
    }
}

object MqttTest {
    var result by mutableStateOf<String?>(null)
    fun run(cfg: Config) {
        result = tr("Проверяем…", "Testing…")
        Graph.io.launch {
            val r = Graph.mqtt.testConnection(cfg.str("mqtt.host"), cfg.int("mqtt.port"), cfg.bool("mqtt.tls"), cfg.str("mqtt.username"), Graph.secrets.mqttPassword)
            result = when (r) {
                "ok" -> tr("Подключено", "Connected")
                "auth" -> tr("Неверный логин или пароль", "Wrong username or password")
                "unreachable" -> tr("Брокер недоступен", "Broker unreachable")
                else -> tr("Ошибка: ", "Error: ") + r
            }
        }
    }
}

// ---------------------------------------------------------------- page header used by sub-screens

@Composable
fun SubHeader(title: String, onClose: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад", "Back")) }
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        actions()
    }
}

// ---------------------------------------------------------------- tiles (spec 8.1)

@Composable
fun TilesEditor(onClose: () -> Unit) {
    val cfg by Graph.config.config.collectAsStateWithLifecycle()
    val tiles = remember { mutableStateListOf<Tile>().apply { addAll(Graph.config.current.tiles) } }
    var adding by remember { mutableStateOf<String?>(null) } // "site" or "app"
    var error by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current

    fun save() {
        val r = Graph.config.update(mapOf("tiles" to Config.tilesJson(tiles.toList())), Source.DEVICE)
        if (r.ok) { Graph.controller.settingsApplied(); onClose() } else error = r.errors.values.first()
    }

    Column(Modifier.fillMaxSize()) {
        SubHeader(tr("Плитки", "Tiles"), onClose) {
            TextButton(onClick = { adding = "site" }) { Text(tr("+ Сайт", "+ Site")) }
            TextButton(onClick = { adding = "app" }) { Text(tr("+ Приложение", "+ App")) }
            FilledTonalButton(onClick = { save() }) { Text(tr("Сохранить", "Save")) }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 32.dp)) }
        Text(
            tr("Если плитка одна, она открывается сразу. Порядок: стрелками.", "A single tile opens directly. Order: use the arrows."),
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 32.dp),
        )
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            itemsIndexed(tiles, key = { _, t -> t.id }) { i, t ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (t.isSite) Icons.Default.Language else Icons.Default.Apps, null)
                    Spacer(Modifier.width(12.dp))
                    var title by remember(t.id) { mutableStateOf(t.title) }
                    OutlinedTextField(title, { title = it; tiles[i] = t.copy(title = it) }, singleLine = true, label = { Text(tr("Название", "Title")) }, modifier = Modifier.weight(0.35f))
                    Spacer(Modifier.width(8.dp))
                    if (t.isSite) {
                        var url by remember(t.id) { mutableStateOf(t.url) }
                        OutlinedTextField(url, { url = it.trim(); tiles[i] = t.copy(url = it.trim()) }, singleLine = true, label = { Text(tr("Адрес", "Address")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.weight(0.65f))
                    } else {
                        Text(InstalledApps.label(ctx, t.packageName) + "\n" + t.packageName, Modifier.weight(0.65f), fontSize = 14.sp)
                    }
                    IconButton(onClick = { if (i > 0) { val x = tiles.removeAt(i); tiles.add(i - 1, x) } }) { Icon(Icons.Default.KeyboardArrowUp, null) }
                    IconButton(onClick = { if (i < tiles.lastIndex) { val x = tiles.removeAt(i); tiles.add(i + 1, x) } }) { Icon(Icons.Default.KeyboardArrowDown, null) }
                    IconButton(onClick = { tiles.removeAt(i) }) { Icon(Icons.Default.Delete, tr("Удалить", "Delete")) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
    when (adding) {
        "site" -> {
            var url by remember { mutableStateOf("https://") }
            AlertDialog(
                onDismissRequest = { adding = null },
                title = { Text(tr("Новый сайт", "New site")) },
                text = { OutlinedTextField(url, { url = it.trim() }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)) },
                confirmButton = {
                    TextButton(onClick = {
                        if (url.startsWith("https://") || url.startsWith("http://")) {
                            tiles += Tile(randomId(), "site", title = url.removePrefix("https://").substringBefore('/'), url = url); adding = null
                        }
                    }) { Text(tr("Добавить", "Add")) }
                },
                dismissButton = { TextButton(onClick = { adding = null }) { Text(tr("Отмена", "Cancel")) } },
            )
        }
        "app" -> AppPicker(onPick = { e -> tiles += Tile(randomId(), "app", title = e.label, packageName = e.packageName); adding = null }, onDismiss = { adding = null })
    }
    @Suppress("UNUSED_EXPRESSION") cfg
}

@Composable
fun AppPicker(onPick: (AppEntry) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var system by remember { mutableStateOf(false) }
    val apps = remember(system) { InstalledApps.entries(ctx, system) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Приложение", "App"), Modifier.weight(1f))
                Text(tr("системные", "system"), fontSize = 14.sp); Switch(system, { system = it })
            }
        },
        text = {
            LazyColumn(Modifier.height(420.dp)) {
                items(apps, key = { it.packageName }) { a ->
                    Column(Modifier.fillMaxWidth().clickable { onPick(a) }.padding(vertical = 10.dp)) {
                        Text(a.label); Text(a.packageName, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена", "Cancel")) } },
    )
}

// ---------------------------------------------------------------- Wi-Fi (spec 11.2)

@SuppressLint("MissingPermission")
@Composable
fun WifiScreen(activity: KioskActivity, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val wifi = remember { ctx.applicationContext.getSystemService(WifiManager::class.java) }
    val results = remember { mutableStateListOf<ScanResult>() }
    var connecting by remember { mutableStateOf<ScanResult?>(null) }
    val state by Graph.state.state.collectAsStateWithLifecycle()
    val full = Graph.lockdown.isDeviceOwner

    LaunchedEffect(Unit) {
        activity.requestRuntimePermissions(arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.ACCESS_FINE_LOCATION))
        while (true) {
            @Suppress("DEPRECATION") runCatching { wifi.startScan() }
            delay(2500)
            val list = runCatching { wifi.scanResults }.getOrDefault(emptyList())
                .filter { it.wifiSsid != null && it.SSID.isNotBlank() }
                .groupBy { it.SSID }.map { (_, v) -> v.maxBy { it.level } }.sortedByDescending { it.level }
            results.clear(); results.addAll(list)
            delay(10_000)
        }
    }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Wi-Fi", onClose) {
            if (!full) TextButton(onClick = {
                runCatching { activity.startActivity(Intent(AndroidSettings.Panel.ACTION_INTERNET_CONNECTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text(tr("Системная панель", "System panel")) }
        }
        Text(
            if (state.transport == "wifi") tr("Подключено: ${state.wifiSsid} · ${state.ip}", "Connected: ${state.wifiSsid} · ${state.ip}") else tr("Не подключено к Wi-Fi", "Not connected to Wi-Fi"),
            modifier = Modifier.padding(horizontal = 32.dp), fontWeight = FontWeight.Medium,
        )
        if (results.isEmpty()) {
            Text(tr("Поиск сетей… Если список пуст, нужен доступ к устройствам поблизости или к местоположению.",
                "Scanning… If the list stays empty, nearby devices or location access is needed."),
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(32.dp))
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            items(results, key = { it.BSSID }) { r ->
                Row(Modifier.fillMaxWidth().clickable { connecting = r }.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(r.SSID, Modifier.weight(1f))
                    Text("${r.level} dBm" + if (isSecure(r)) " · 🔒" else "", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
    connecting?.let { r ->
        var password by remember(r.BSSID) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { connecting = null },
            title = { Text(r.SSID) },
            text = {
                if (isSecure(r)) OutlinedTextField(password, { password = it }, singleLine = true, label = { Text(tr("Пароль", "Password")) },
                    visualTransformation = PasswordVisualTransformation())
                else Text(tr("Открытая сеть", "Open network"))
            },
            confirmButton = {
                TextButton(onClick = {
                    connect(wifi, r, password, full, activity)
                    connecting = null
                }) { Text(tr("Подключить", "Connect")) }
            },
            dismissButton = { TextButton(onClick = { connecting = null }) { Text(tr("Отмена", "Cancel")) } },
        )
    }
}

private fun isSecure(r: ScanResult) = r.capabilities.contains("WPA") || r.capabilities.contains("SAE") || r.capabilities.contains("WEP")

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private fun connect(wifi: WifiManager, r: ScanResult, password: String, full: Boolean, activity: KioskActivity) {
    if (full) {
        // The device owner is exempt from the addNetwork restriction (spec 11.2).
        val conf = WifiConfiguration().apply {
            SSID = "\"${r.SSID}\""
            if (isSecure(r)) {
                if (r.capabilities.contains("SAE") && !r.capabilities.contains("PSK")) setSecurityParams(WifiConfiguration.SECURITY_TYPE_SAE)
                else setSecurityParams(WifiConfiguration.SECURITY_TYPE_PSK)
                preSharedKey = "\"$password\""
            } else setSecurityParams(WifiConfiguration.SECURITY_TYPE_OPEN)
        }
        val id = wifi.addNetwork(conf)
        val ok = id >= 0 && wifi.enableNetwork(id, true)
        Graph.log.log(if (ok) Level.INFO else Level.WARNING, "network", "wifi_connect", "Wi-Fi ${r.SSID}: ${if (ok) "connecting" else "failed"}")
        Graph.controller.toast(if (ok) tr("Подключение к ${r.SSID}…", "Connecting to ${r.SSID}…") else tr("Не удалось подключиться", "Could not connect"))
    } else {
        val suggestion = android.net.wifi.WifiNetworkSuggestion.Builder().setSsid(r.SSID).apply {
            if (isSecure(r)) { if (r.capabilities.contains("SAE")) setWpa3Passphrase(password) else setWpa2Passphrase(password) }
        }.build()
        val status = wifi.addNetworkSuggestions(listOf(suggestion))
        Graph.controller.toast(if (status == WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS) tr("Сеть добавлена; система подключится к ней", "Network added; the system will connect") else tr("Не удалось добавить сеть", "Could not add the network"))
        @Suppress("UNUSED_EXPRESSION") activity
    }
}

// ---------------------------------------------------------------- media (spec 10.2)

@Composable
fun MediaScreen(onClose: () -> Unit) {
    val cfg by Graph.config.config.collectAsStateWithLifecycle()
    var files by remember { mutableStateOf(Graph.media.files()) }
    val playlist = cfg.raw("screensaver.playlist.items").asStrList() ?: emptyList()
    Column(Modifier.fillMaxSize()) {
        SubHeader(tr("Медиафайлы заставки", "Screensaver media"), onClose)
        Text(tr("Загрузка файлов: в веб-панели, раздел «Медиа». Здесь можно выбрать картинку и состав плейлиста.",
            "Upload files in the web panel, Media section. Here you choose the image and the playlist."),
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 32.dp))
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            items(files, key = { it.name }) { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(f.name in playlist, { on ->
                        val next = if (on) playlist + f.name else playlist - f.name
                        Graph.config.update(mapOf("screensaver.playlist.items" to JsonArray(next.map { JsonPrimitive(it) })), Source.DEVICE)
                    })
                    Text(tr("в плейлисте", "in playlist"), fontSize = 13.sp)
                    Spacer(Modifier.width(16.dp))
                    if (!Graph.media.isVideo(f.name)) {
                        RadioButton(cfg.str("screensaver.image") == f.name, { Graph.config.set("screensaver.image", f.name) })
                        Text(tr("картинка", "image"), fontSize = 13.sp)
                    }
                    Spacer(Modifier.width(16.dp))
                    Text(f.name, Modifier.weight(1f))
                    Text(app.tabletkiosk.core.formatBytes(f.length()), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    IconButton(onClick = { Graph.media.delete(f.name); files = Graph.media.files() }) { Icon(Icons.Default.Delete, null) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

// ---------------------------------------------------------------- configuration export/import (spec 18.4)

@Composable
fun ConfigScreen(activity: KioskActivity, onClose: () -> Unit) {
    var url by remember { mutableStateOf("https://") }
    var message by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<Pair<Config, List<app.tabletkiosk.config.ConfigDiff>>?>(null) }
    var allowRemote by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        SubHeader(tr("Конфигурация", "Configuration"), onClose)
        Column(Modifier.padding(horizontal = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = {
                val dir = activity.getExternalFilesDir(null) ?: activity.filesDir
                val f = File(dir, "kiosk-config.json")
                f.writeText(Graph.config.exportJson())
                message = tr("Сохранено: ${f.absolutePath}. Секреты (PIN, пароли, токены) не включаются.", "Saved: ${f.absolutePath}. Secrets (PIN, passwords, tokens) are not included.")
            }) { Text(tr("Экспортировать в файл", "Export to a file")) }
            Text(tr("Импорт по адресу HTTPS", "Import from an HTTPS address"), fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(url, { url = it.trim() }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = {
                    scope.launch {
                        val text = withContext(Dispatchers.IO) {
                            runCatching {
                                require(url.startsWith("https://"))
                                val c = URL(url).openConnection() as HttpURLConnection
                                c.connectTimeout = 10_000; c.readTimeout = 15_000
                                c.inputStream.bufferedReader().use { it.readText() }.also { c.disconnect() }
                            }
                        }
                        text.onSuccess { t ->
                            Graph.config.parseImport(t).onSuccess { cfg -> preview = cfg to Graph.config.diff(cfg) }
                                .onFailure { message = tr("Файл не подходит: ", "Invalid file: ") + it.message }
                        }.onFailure { message = tr("Не удалось загрузить: ", "Download failed: ") + it.message }
                    }
                }) { Text(tr("Загрузить", "Load")) }
            }
            message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        preview?.let { (cfg, diff) ->
            Text(tr("Изменится параметров: ${diff.size}", "Settings that will change: ${diff.size}"), modifier = Modifier.padding(32.dp, 16.dp, 32.dp, 4.dp), fontWeight = FontWeight.Medium)
            Row(Modifier.padding(horizontal = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(allowRemote, { allowRemote = it })
                Text(tr("Разрешить импорту включить удалённый доступ", "Allow the import to switch on remote access"))
            }
            LazyColumn(Modifier.weight(1f).padding(horizontal = 32.dp)) {
                items(diff) { d ->
                    Text("${d.key}: ${d.old} → ${d.new}", fontSize = 13.sp)
                }
            }
            Row(Modifier.padding(32.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = {
                    val r = Graph.config.applyImport(cfg, Source.IMPORT, confirmedOnDevice = allowRemote)
                    message = if (r.ok) tr("Применено: ${r.applied.size}", "Applied: ${r.applied.size}") else r.errors.entries.joinToString { "${it.key}: ${it.value}" }
                    preview = null
                    Graph.controller.settingsApplied()
                }) { Text(tr("Применить", "Apply")) }
                OutlinedButton(onClick = { preview = null }) { Text(tr("Отмена", "Cancel")) }
            }
        }
    }
}
