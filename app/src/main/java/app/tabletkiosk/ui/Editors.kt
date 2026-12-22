package app.tabletkiosk.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.wifi.ScanResult
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.material.icons.filled.Tune
import app.tabletkiosk.browser.TileHealth
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.SignalWifi0Bar
import androidx.compose.material.icons.filled.NetworkWifi1Bar
import androidx.compose.material.icons.filled.NetworkWifi2Bar
import androidx.compose.material.icons.filled.NetworkWifi3Bar
import androidx.compose.material.icons.filled.SignalWifi4Bar
import app.tabletkiosk.browser.UrlRules
import app.tabletkiosk.browser.TileIcons
import app.tabletkiosk.browser.SiteDetector
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.draw.clip
import androidx.compose.material3.CircularProgressIndicator
import android.graphics.BitmapFactory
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
                progress += tr("\nИзменения сохранены", "\nChanges saved")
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
    Box(Modifier.fillMaxSize().background(Color(0xFF0E1A2B)), contentAlignment = Alignment.Center) {
        // The gesture is read on a layer under the text: the filter takes every touch it gets, so the
        // "Done" button has to lie above it, or it never receives a tap.
        Box(
            Modifier.fillMaxSize().onSizeChanged { size = it }
                .pointerInteropFilter { ev -> detector.onTouch(ev, size.width, size.height, density, cfg); true },
        )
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
            Text(progress.ifBlank { tr("Выполните жест", "Perform the gesture") }, color = if (done) Color(0xFF8BE28B) else Color.White, fontSize = 22.sp,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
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
                    OutlinedTextField(value, { Graph.controller.onAdminActivity(); value = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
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
                    OutlinedTextField(pin, { Graph.controller.onAdminActivity(); pin = it.filter { c -> c.isDigit() } }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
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
    Box(Modifier.padding(horizontal = 12.dp)) { PageHeader(title, null, onClose, actions) }
}

// ---------------------------------------------------------------- tiles (spec 8.1)

private data class TileDraft(val tile: Tile, val isNew: Boolean)

/**
 * What the kiosk shows: sites and apps as tiles. Two big "add" buttons, cards with an icon and a
 * plain description, and a save bar that appears only when something changed.
 */
@Composable
fun TilesEditor(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val original = remember { Graph.config.current.tiles }
    val tiles = remember { mutableStateListOf<Tile>().apply { addAll(original) } }
    var editing by remember { mutableStateOf<TileDraft?>(null) }
    var picking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val changed = tiles.toList() != original

    fun save() {
        val r = Graph.config.update(mapOf("tiles" to Config.tilesJson(tiles.toList())) + TileIcons.settingsFor(tiles.toList(), Graph.config.current), Source.DEVICE)
        if (r.ok) {
            TileIcons.cleanup(ctx, tiles.toList())
            Graph.controller.settingsApplied(); Graph.controller.toast(tr("Сохранено", "Saved")); onClose()
        } else error = r.errors.values.first()
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { PageHeader(tr("Что показывает киоск", "What the kiosk shows"), Icons.Default.Apps, onClose) }
            item {
                Text(
                    tr("Одна плитка открывается сразу на весь экран. Если плиток несколько, посетитель видит домашний экран и выбирает сам.",
                        "A single tile opens full screen right away. With several tiles the visitor sees a home screen and chooses."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            item {
                // Same height for both, even when one subtitle wraps to two lines.
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AddButton(Icons.Default.Language, tr("Добавить сайт", "Add a website"), tr("Адрес в интернете", "A web address"), Modifier.weight(1f)) {
                        editing = TileDraft(Tile(randomId(), "site", url = "https://"), isNew = true)
                    }
                    AddButton(Icons.Default.Apps, tr("Добавить приложение", "Add an app"), tr("Установленное на планшете", "Installed on this tablet"), Modifier.weight(1f)) {
                        picking = true
                    }
                }
            }
            if (tiles.isEmpty()) {
                item {
                    Text(tr("Пока ничего не выбрано", "Nothing chosen yet"), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center)
                }
            }
            itemsIndexed(tiles, key = { _, t -> t.id }) { i, t ->
                TileCard(
                    t, first = i == 0, last = i == tiles.lastIndex, single = tiles.size == 1,
                    onUp = { val x = tiles.removeAt(i); tiles.add(i - 1, x) },
                    onDown = { val x = tiles.removeAt(i); tiles.add(i + 1, x) },
                    onEdit = { editing = TileDraft(t, isNew = false) },
                    onDelete = { tiles.removeAt(i) },
                )
            }
            // Hidden while there are unsaved tiles: leaving the screen would lose them.
            if (!changed) item {
                SectionCard {
                    NavRow(Icons.Default.Tune, tr("Домашний экран и браузер", "Home screen and browser"),
                        tr("Заголовок, масштаб страницы, разрешённые адреса, камера", "Title, page zoom, allowed addresses, camera")) {
                        SettingsState.nav = SettingsNav.Page(app.tabletkiosk.config.SettingGroup.CONTENT)
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
        if (changed || error != null) {
            Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(error ?: tr("Есть несохранённые изменения", "Unsaved changes"), Modifier.weight(1f),
                        color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    OutlinedButton(onClick = { tiles.clear(); tiles.addAll(original); error = null }) { Text(tr("Отменить", "Discard")) }
                    Spacer(Modifier.width(12.dp))
                    FilledTonalButton(onClick = { save() }, enabled = tiles.isNotEmpty()) { Text(tr("Сохранить", "Save")) }
                }
            }
        }
    }

    editing?.let { d ->
        SiteDialog(d.tile, d.isNew, onDismiss = { editing = null }) { updated ->
            val idx = tiles.indexOfFirst { it.id == updated.id }
            if (idx >= 0) tiles[idx] = updated else tiles += updated
            editing = null; error = null
        }
    }
    if (picking) AppPicker(onPick = { e ->
        tiles += Tile(randomId(), "app", title = e.label, packageName = e.packageName)
        picking = false; error = null
    }, onDismiss = { picking = false })
}

@Composable
internal fun AddButton(icon: ImageVector, title: String, subtitle: String, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier.fillMaxHeight().clickable(onClick = onClick), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun TileCard(t: Tile, first: Boolean, last: Boolean, single: Boolean, onUp: () -> Unit, onDown: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    val appIcon = remember(t.packageName, t.icon) {
        if (t.isApp) runCatching { ctx.packageManager.getApplicationIcon(t.packageName).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        else TileIcons.file(ctx, t)?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
    }
    val installed = remember(t.packageName) { t.isSite || runCatching { ctx.packageManager.getApplicationInfo(t.packageName, 0) }.isSuccess }
    // Whether the site opens from the tablet (checked in the background, see TileHealth).
    val healthAll by TileHealth.results.collectAsStateWithLifecycle()
    val broken = healthAll[t.id]?.takeIf { t.isSite && it.url == t.url && !it.ok }
    SectionCard {
        Row(Modifier.fillMaxWidth().clickable(onClick = onEdit).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (appIcon != null) Image(appIcon, null, Modifier.size(44.dp)) else IconBadge(if (t.isSite) Icons.Default.Language else Icons.Default.Apps, size = 44)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title.ifBlank { if (t.isApp) InstalledApps.label(ctx, t.packageName) else t.url }, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Text(
                    (if (t.isSite) tr("Сайт · ", "Website · ") + t.url else tr("Приложение · ", "App · ") + InstalledApps.label(ctx, t.packageName)) +
                        (if (!installed) tr(" · не установлено", " · not installed") else "") +
                        (if (single) tr(" · открывается сразу", " · opens directly") else ""),
                    fontSize = 13.sp, color = if (installed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                broken?.let {
                    Text(tr("Не открывается: ", "Does not open: ") + it.reason, fontSize = 13.sp, color = MaterialTheme.colorScheme.error,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = onUp, enabled = !first) { Icon(Icons.Default.KeyboardArrowUp, tr("Выше", "Up")) }
            IconButton(onClick = onDown, enabled = !last) { Icon(Icons.Default.KeyboardArrowDown, tr("Ниже", "Down")) }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, tr("Удалить", "Delete"), tint = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
internal fun SiteDialog(tile: Tile, isNew: Boolean, onDismiss: () -> Unit, onDone: (Tile) -> Unit) {
    val ctx = LocalContext.current
    var url by remember { mutableStateOf(tile.url) }
    var title by remember { mutableStateOf(tile.title) }
    // A name typed by hand is never replaced by the detected one.
    var titleEdited by remember { mutableStateOf(!isNew && tile.title.isNotBlank()) }
    var error by remember { mutableStateOf<String?>(null) }
    var check by remember { mutableStateOf<SiteCheck>(SiteCheck.Idle) }
    // Icon found for the address in the field; saved only when the dialog is confirmed.
    var iconPng by remember { mutableStateOf<ByteArray?>(null) }
    val savedIcon = remember(tile.id) { TileIcons.file(ctx, tile)?.let { f -> BitmapFactory.decodeFile(f.path)?.asImageBitmap() } }
    val iconBitmap = remember(iconPng) { iconPng?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }

    if (tile.isSite) LaunchedEffect(url) {
        val address = normalizeSiteUrl(url)
        if (address == null) { check = SiteCheck.Idle; return@LaunchedEffect }
        // An existing tile is checked as soon as the dialog opens, so a site that stopped opening shows up.
        // https is tried first and plain http when https does not answer.
        val untouched = !isNew && url == tile.url
        if (!untouched) delay(900) // wait until typing pauses
        check = SiteCheck.Checking
        SiteDetector.detect(address)
            .onSuccess { info ->
                iconPng = info.icon
                if (!titleEdited) title = info.title ?: UrlRules.hostOf(info.finalUrl).orEmpty()
                check = SiteCheck.Found(
                    info.title, info.finalUrl.takeIf { it.trimEnd('/') != info.openedUrl.trimEnd('/') },
                    forAddress = address, openedUrl = info.openedUrl,
                )
            }
            .onFailure { e -> iconPng = null; check = SiteCheck.Failed(e.message ?: e.javaClass.simpleName) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(if (tile.isSite) Icons.Default.Language else Icons.Default.Apps, null) },
        title = { Text(if (isNew) tr("Новый сайт", "New website") else tr("Плитка", "Tile")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tile.isSite) {
                    OutlinedTextField(url, { Graph.controller.onAdminActivity(); url = it.trim(); error = null }, singleLine = true, label = { Text(tr("Адрес сайта", "Website address")) },
                        placeholder = { Text("https://example.com") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth())
                    SiteCheckRow(check, iconBitmap ?: savedIcon.takeIf { check is SiteCheck.Idle })
                }
                OutlinedTextField(title, { Graph.controller.onAdminActivity(); title = it; titleEdited = it.isNotBlank() }, singleLine = true,
                    label = { Text(tr("Название на плитке", "Name on the tile")) },
                    supportingText = {
                        Text(if (tile.isSite) tr("Подставляется с сайта; можно изменить", "Taken from the site; you can change it")
                        else tr("Можно оставить пустым", "May be left empty"))
                    }, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                var u = url
                var icon = tile.icon
                if (tile.isSite) {
                    u = normalizeSiteUrl(url) ?: run { error = tr("Проверьте адрес: например https://example.com", "Check the address: e.g. https://example.com"); return@TextButton }
                    // The site answered only on http: keep the address that works.
                    (check as? SiteCheck.Found)?.let { f -> if (f.forAddress == u) u = f.openedUrl }
                    iconPng?.let { png -> icon = TileIcons.save(ctx, tile.id, png) ?: icon }
                    if (u != tile.url && iconPng == null) icon = "" // another site: the old icon does not fit
                }
                onDone(tile.copy(url = if (tile.isSite) u else tile.url, icon = icon,
                    title = title.ifBlank { if (tile.isSite) UrlRules.hostOf(u) ?: "" else tile.title }))
            }) { Text(if (isNew) tr("Добавить", "Add") else tr("Готово", "Done")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена", "Cancel")) } },
    )
}

private sealed interface SiteCheck {
    data object Idle : SiteCheck
    data object Checking : SiteCheck
    data class Found(val title: String?, val redirectedTo: String?, val forAddress: String, val openedUrl: String) : SiteCheck
    data class Failed(val reason: String) : SiteCheck
}

/** What happens to a site that only works on plain http. */
private fun httpNote(openedUrl: String): String? = when {
    !openedUrl.startsWith("http://") -> null
    SiteDetector.isHttpLan(openedUrl) ->
        if (Graph.config.current.bool("browser.allowHttpLan")) tr("Сайт работает по http (без шифрования)", "The site uses plain http (no encryption)")
        else tr("Сайт работает только по http — при сохранении киоск разрешит HTTP в локальной сети", "The site only works on http — saving will allow HTTP on the local network")
    else -> tr("Сайт без https — киоск открывает такие только в локальной сети", "The site has no https — the kiosk opens such sites only on the local network")
}

/** "example.com" → "https://example.com"; null when it does not look like a web address. */
private fun normalizeSiteUrl(input: String): String? {
    val u = input.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
    val host = UrlRules.hostOf(u) ?: return null
    return u.takeIf { host.contains('.') || host == "localhost" }
}

/** Result of opening the address from the tablet, under the address field. */
@Composable
private fun SiteCheckRow(check: SiteCheck, icon: androidx.compose.ui.graphics.ImageBitmap?) {
    if (check is SiteCheck.Idle && icon == null) return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            when {
                check is SiteCheck.Checking -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                icon != null -> Image(icon, null, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
                check is SiteCheck.Failed -> Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error)
                else -> Icon(Icons.Default.Language, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            when (check) {
                SiteCheck.Idle -> Text(tr("Иконка сайта", "Site icon"), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SiteCheck.Checking -> Text(tr("Открываю сайт с планшета…", "Opening the site from the tablet…"), fontSize = 14.sp)
                is SiteCheck.Found -> {
                    Text(tr("Сайт открывается", "The site opens") + (check.title?.let { " · $it" } ?: ""), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (icon == null) tr("Иконки у сайта нет — будет значок глобуса", "The site has no icon — a globe will be shown")
                        else check.redirectedTo?.let { tr("Перенаправляет на ", "Redirects to ") + it } ?: tr("Название и иконка взяты с сайта", "Name and icon taken from the site"),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    httpNote(check.openedUrl)?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary) }
                }
                is SiteCheck.Failed -> {
                    Text(tr("Не удалось открыть сайт с планшета", "Could not open the site from the tablet"), fontSize = 14.sp, color = MaterialTheme.colorScheme.error)
                    Text(check.reason + tr(". Плитку всё равно можно добавить.", ". You can still add the tile."), fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** App chooser with icons and search. */
@Composable
fun AppPicker(onPick: (AppEntry) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var system by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val apps = remember(system) { InstalledApps.entries(ctx, system) }
    val shown = apps.filter { query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Выберите приложение", "Choose an app")) },
        text = {
            Column {
                OutlinedTextField(query, { Graph.controller.onAdminActivity(); query = it }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
                    placeholder = { Text(tr("Поиск", "Search")) }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { system = !system }.padding(vertical = 4.dp)) {
                    Switch(system, { system = it }); Spacer(Modifier.width(8.dp)); Text(tr("Показать системные", "Show system apps"), fontSize = 14.sp)
                }
                LazyColumn(Modifier.height(380.dp)) {
                    items(shown, key = { it.packageName }) { a ->
                        val icon = remember(a.packageName) { runCatching { ctx.packageManager.getApplicationIcon(a.packageName).toBitmap(72, 72).asImageBitmap() }.getOrNull() }
                        Row(Modifier.fillMaxWidth().clickable { onPick(a) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (icon != null) Image(icon, null, Modifier.size(40.dp)) else IconBadge(Icons.Default.Apps)
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text(a.label, fontSize = 16.sp)
                                Text(a.packageName, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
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

    // Networks already saved on the tablet: SSID → network id (the device owner may read them; a light-mode
    // app only sees its own suggestions, which the system joins by itself).
    val saved = remember { mutableStateMapOf<String, Int>() }
    fun refreshSaved() {
        saved.clear()
        @Suppress("DEPRECATION")
        if (full) runCatching { wifi.configuredNetworks }.getOrNull()?.forEach { saved[it.SSID.trim('"')] = it.networkId }
        else runCatching { wifi.networkSuggestions }.getOrNull()?.forEach { sg -> sg.ssid?.let { saved[it] = -1 } }
    }
    val current = state.wifiSsid.trim('"').takeIf { state.transport == "wifi" && it.isNotBlank() && it != "<unknown ssid>" }

    LaunchedEffect(Unit) {
        activity.requestRuntimePermissions(arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.ACCESS_FINE_LOCATION))
        while (true) {
            @Suppress("DEPRECATION") runCatching { wifi.startScan() }
            delay(2500)
            refreshSaved()
            val list = runCatching { wifi.scanResults }.getOrDefault(emptyList())
                .filter { it.wifiSsid != null && it.SSID.isNotBlank() }
                .groupBy { it.SSID }.map { (_, v) -> v.maxBy { it.level } }.sortedByDescending { it.level }
            results.clear(); results.addAll(list)
            delay(10_000)
        }
    }
    // The network in use first, then saved ones, then the rest by signal.
    val ordered = results.sortedWith(compareByDescending<ScanResult> { it.SSID == current }.thenByDescending { it.SSID in saved }.thenByDescending { it.level })
    Column(Modifier.fillMaxSize()) {
        SubHeader("Wi-Fi", onClose) {
            if (!full) TextButton(onClick = {
                runCatching { activity.startActivity(Intent(AndroidSettings.Panel.ACTION_INTERNET_CONNECTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text(tr("Системная панель", "System panel")) }
        }
        if (current == null) {
            Text(tr("Сейчас планшет не подключён к Wi-Fi", "The tablet is not connected to Wi-Fi now"),
                modifier = Modifier.padding(horizontal = 32.dp), fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.error)
        }
        if (results.isEmpty()) {
            Text(tr("Поиск сетей… Если список пуст, нужен доступ к устройствам поблизости или к местоположению.",
                "Scanning… If the list stays empty, nearby devices or location access is needed."),
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(32.dp))
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ordered, key = { it.BSSID }) { r ->
                val isCurrent = r.SSID == current
                val savedId = saved[r.SSID]
                val bars = runCatching { wifi.calculateSignalLevel(r.level) * 4 / wifi.maxSignalLevel.coerceAtLeast(1) }.getOrDefault(2)
                Card(
                    Modifier.fillMaxWidth().clickable {
                        when {
                            isCurrent -> Graph.controller.toast(tr("Уже подключено к ${r.SSID}", "Already connected to ${r.SSID}"))
                            savedId != null && savedId >= 0 -> connectSaved(wifi, r.SSID, savedId)
                            savedId != null -> Graph.controller.toast(tr("Сеть сохранена, система подключится к ней сама", "The network is saved; the system joins it by itself"))
                            else -> connecting = r
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(wifiBarsIcon(bars), null, tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.SSID, fontSize = 17.sp, fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal)
                            Text(
                                when {
                                    isCurrent -> tr("Подключено", "Connected") + (state.ip.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                                    savedId != null -> tr("Сохранена · нажмите, чтобы подключиться", "Saved · tap to connect")
                                    isSecure(r) -> tr("Защищена паролем", "Password protected")
                                    else -> tr("Открытая сеть", "Open network")
                                },
                                fontSize = 13.sp,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        when {
                            isCurrent -> Icon(Icons.Default.CheckCircle, tr("Подключено", "Connected"), tint = MaterialTheme.colorScheme.primary)
                            isSecure(r) -> Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    connecting?.let { r ->
        var password by remember(r.BSSID) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { connecting = null },
            title = { Text(r.SSID) },
            text = {
                if (isSecure(r)) OutlinedTextField(password, { Graph.controller.onAdminActivity(); password = it }, singleLine = true, label = { Text(tr("Пароль", "Password")) },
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

private fun wifiBarsIcon(bars: Int): ImageVector = when (bars.coerceIn(0, 4)) {
    4 -> Icons.Default.SignalWifi4Bar
    3 -> Icons.Default.NetworkWifi3Bar
    2 -> Icons.Default.NetworkWifi2Bar
    1 -> Icons.Default.NetworkWifi1Bar
    else -> Icons.Default.SignalWifi0Bar
}

/** A network already saved on the tablet (full mode): no password needed. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private fun connectSaved(wifi: WifiManager, ssid: String, networkId: Int) {
    val ok = wifi.enableNetwork(networkId, true)
    Graph.log.log(if (ok) Level.INFO else Level.WARNING, "network", "wifi_connect", "Wi-Fi $ssid (saved): ${if (ok) "connecting" else "failed"}")
    Graph.controller.toast(if (ok) tr("Подключение к $ssid…", "Connecting to $ssid…") else tr("Не удалось подключиться", "Could not connect"))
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
                OutlinedTextField(url, { Graph.controller.onAdminActivity(); url = it.trim() }, singleLine = true, modifier = Modifier.weight(1f))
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
