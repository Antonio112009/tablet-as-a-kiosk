package app.tabletkiosk.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SmartScreen
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tabletkiosk.Graph
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Translate
import app.tabletkiosk.config.Section
import app.tabletkiosk.core.tr
import app.tabletkiosk.lockdown.CapState
import app.tabletkiosk.log.Event
import app.tabletkiosk.log.EventQuery
import app.tabletkiosk.log.Level
import app.tabletkiosk.remote.MqttStatus
import app.tabletkiosk.state.StatusReport
import app.tabletkiosk.state.StatusRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun AdminPanel(activity: KioskActivity, screen: AdminScreen) {
    var languageDialog by remember { mutableStateOf(false) }
    if (languageDialog) LanguageDialog { languageDialog = false }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxSize().safeDrawingPadding()) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                Spacer(Modifier.height(12.dp))
                RailItem(Icons.Default.Dashboard, tr("Обзор", "Overview"), screen == AdminScreen.OVERVIEW) { Graph.controller.openAdmin(AdminScreen.OVERVIEW) }
                RailItem(Icons.Default.Settings, tr("Настройки", "Settings"), screen == AdminScreen.SETTINGS) {
                    if (screen == AdminScreen.SETTINGS) SettingsState.open(SettingsNav.Home)
                    Graph.controller.openAdmin(AdminScreen.SETTINGS)
                }
                RailItem(Icons.Default.Info, tr("Статус", "Status"), screen == AdminScreen.STATUS) { Graph.controller.openAdmin(AdminScreen.STATUS) }
                RailItem(Icons.AutoMirrored.Filled.List, tr("Журнал", "Log"), screen == AdminScreen.LOG) { Graph.controller.openAdmin(AdminScreen.LOG) }
                RailItem(Icons.Default.Translate, tr("Язык", "Language"), false) { languageDialog = true }
                Spacer(Modifier.weight(1f))
                RailItem(Icons.Default.Close, tr("В киоск", "To kiosk"), false) { Graph.controller.closeAdmin() }
                Spacer(Modifier.height(12.dp))
            }
            Box(Modifier.fillMaxSize()) {
                when (screen) {
                    AdminScreen.OVERVIEW -> Overview(activity)
                    AdminScreen.SETTINGS -> SettingsScreen(activity)
                    AdminScreen.STATUS -> StatusScreen(activity)
                    AdminScreen.LOG -> LogScreen(activity)
                }
            }
        }
    }
}

@Composable
private fun RailItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    NavigationRailItem(selected = selected, onClick = onClick, icon = { Icon(icon, label) }, label = { Text(label) })
}

/** Interface language: each language is named in itself, so it can be found without reading the current one. */
@Composable
private fun LanguageDialog(onDismiss: () -> Unit) {
    val current = Graph.config.current.language
    var chosen by remember { mutableStateOf(current) }
    CompactDialog(
        title = tr("Язык", "Language"), icon = Icons.Default.Translate, onDismiss = onDismiss,
        buttons = {
            TextButton(onClick = onDismiss) { Text(tr("Отмена", "Cancel")) }
            TextButton(onClick = {
                if (chosen != current) Graph.config.set("ui.language", chosen)
                onDismiss()
            }) { Text(tr("Готово", "Done")) }
        },
    ) {
        ChoiceRow("Русский", null, chosen == "ru") { chosen = "ru" }
        ChoiceRow("English", null, chosen == "en") { chosen = "en" }
        Spacer(Modifier.height(8.dp))
        Text(
            tr("Для всего киоска: этой панели и экранов для посетителей. Сайты не переводятся.",
                "For the whole kiosk: this panel and the visitor screens. Websites are not translated."),
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** How long the tablet stays unlocked: minutes, 0 = until the kiosk is turned back on by hand. */
@Composable
private fun UnlockDialog(onDismiss: () -> Unit, onUnlock: (minutes: Int) -> Unit) {
    val setMin = Graph.config.current.int("lockdown.relockAfterMin").takeIf { it > 0 } ?: 30
    val options = listOf(setMin, 120, 0).distinct()
    var chosen by remember { mutableIntStateOf(options.first()) }
    CompactDialog(
        title = tr("Выключить киоск", "Turn the kiosk off"), icon = Icons.Default.LockOpen, onDismiss = onDismiss,
        buttons = {
            TextButton(onClick = onDismiss) { Text(tr("Отмена", "Cancel")) }
            TextButton(onClick = { onUnlock(chosen); onDismiss() }) { Text(tr("Выключить", "Turn off")) }
        },
    ) {
        Text(
            tr("Откроется обычный рабочий стол планшета: «Домой», приложения и настройки Android снова работают.",
                "The tablet's usual home screen opens: Home, apps and Android settings work again."),
            fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        for (m in options) {
            when (m) {
                0 -> ChoiceRow(tr("Надолго", "For a long time"),
                    tr("Пока вы сами не включите киоск. Переживёт перезагрузку", "Until you turn the kiosk back on. Survives a reboot"), chosen == 0) { chosen = 0 }
                else -> ChoiceRow(
                    if (m % 60 == 0) tr("На ${m / 60} ч", "For ${m / 60} h") else tr("На $m мин", "For $m min"),
                    tr("Потом киоск включится сам", "Then the kiosk turns itself back on"), chosen == m,
                ) { chosen = m }
            }
        }
    }
}

private fun goTo(nav: SettingsNav) {
    SettingsState.open(nav, fromOverview = true)
    Graph.controller.openAdmin(AdminScreen.SETTINGS)
}

// ---------------------------------------------------------------- overview (spec 17.3)

@Composable
private fun Overview(activity: KioskActivity) {
    var unlockDialog by remember { mutableStateOf(false) }
    if (unlockDialog) UnlockDialog(onDismiss = { unlockDialog = false }) { minutes ->
        Graph.lockdown.unlock(activity, Graph.config.current, long = minutes == 0)
        Graph.controller.markUnlocked(minutes)
    }
    val ui by Graph.controller.ui.collectAsStateWithLifecycle()
    val cfg by Graph.config.config.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(3000); refresh++ } }
    val rows = remember(refresh, ui) { StatusReport.blocks().flatMap { it.rows } }
    val problems = rows.filter { it.state == CapState.PROBLEM }
    val warnings = rows.filter { it.state == CapState.WARN && it.fixable }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Spacer(Modifier.height(20.dp))
            Text(Graph.deviceName, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(
                (if (Graph.lockdown.isDeviceOwner) tr("Полный режим", "Full mode") else tr("Облегчённый режим", "Light mode")) +
                    " · " + sectionSummary(Section.CONTENT, cfg),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item { HealthBanner(problems.size, warnings.size) }
        item { GroupLabel(tr("Действия", "Actions")) }
        item {
            SectionCard {
                if (!ui.unlocked) {
                    ActionItem(Icons.Default.Lock, tr("Вернуться в киоск", "Back to the kiosk"),
                        tr("Закрыть эту панель. Посетитель снова видит киоск.", "Close this panel. The visitor sees the kiosk again.")) { Graph.controller.closeAdmin() }
                    Divider72()
                    ActionItem(Icons.Default.Refresh, tr("Обновить страницу", "Reload the page"),
                        tr("Загрузить сайт заново, если он завис или показывает старое.", "Load the site again if it hangs or shows old content.")) {
                        Graph.browser.reload(); Graph.controller.closeAdmin()
                    }
                    Divider72()
                    ActionItem(Icons.Default.RestartAlt, tr("Начать заново для следующего посетителя", "Start over for the next visitor"),
                        tr("Стереть всё, что ввёл посетитель, и вернуться к началу: к плиткам или к первой странице сайта.", "Erase what the visitor entered and go back to the beginning: the tiles or the site's first page.")) {
                        Graph.controller.closeAdmin(); Graph.controller.resetSession("admin")
                    }
                    Divider72()
                    ActionItem(Icons.Default.LockOpen, tr("Выключить киоск", "Turn the kiosk off"),
                        tr("Пользоваться планшетом как обычно: на время или надолго.", "Use the tablet as usual: for a while or for a long time.")) {
                        unlockDialog = true
                    }
                } else {
                    val minutes = ((ui.relockAt - System.currentTimeMillis()) / 60_000).coerceAtLeast(0)
                    ActionItem(Icons.Default.Lock, tr("Включить киоск снова", "Turn the kiosk back on"),
                        if (ui.relockAt > 0) tr("Сейчас киоск выключен. Он включится сам через $minutes мин.", "The kiosk is off now. It turns itself back on in $minutes min.")
                        else tr("Сейчас киоск выключен надолго, до включения вручную.", "The kiosk is off for a long time, until turned on by hand.")) { Graph.controller.relock() }
                    Divider72()
                    ActionItem(Icons.Default.Settings, tr("Открыть настройки Android", "Open Android settings"),
                        tr("Системные настройки планшета: Wi-Fi, Bluetooth, звук и другое.", "The tablet's system settings: Wi-Fi, Bluetooth, sound and more.")) {
                        activity.startActivity(Intent(AndroidSettings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
        }
        item { GroupLabel(tr("Частые настройки", "Common settings")) }
        item {
            SectionCard {
                ActionItem(Icons.Default.Apps, tr("Что показывает киоск", "What the kiosk shows"), sectionSummary(Section.CONTENT, cfg)) { goTo(SettingsNav.Tiles) }
                Divider72()
                ActionItem(Icons.Default.TouchApp, tr("Выход и PIN", "Exit and PIN"), sectionSummary(Section.EXIT, cfg)) { goTo(SettingsNav.Exit) }
                Divider72()
                ActionItem(Icons.Default.Wifi, "Wi-Fi", sectionSummary(Section.NETWORK, cfg)) { goTo(SettingsNav.Wifi) }
            }
        }
        if (problems.isNotEmpty() || warnings.isNotEmpty()) {
            item { GroupLabel(tr("Требует внимания", "Needs attention")) }
            items(problems + warnings) { row -> ProblemCard(activity, row) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun HealthBanner(problems: Int, warnings: Int) {
    val (color, icon, text) = when {
        problems > 0 -> Triple(StatusColors.bad, Icons.Default.Error, tr("Есть проблемы: $problems", "Problems: $problems"))
        warnings > 0 -> Triple(StatusColors.warn, Icons.Default.Warning, tr("Работает, есть замечания: $warnings", "Working, with notes: $warnings"))
        else -> Triple(StatusColors.ok, Icons.Default.CheckCircle, tr("Всё в порядке", "All good"))
    }
    Card(colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.12f)), shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(16.dp))
            Text(text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun GroupLabel(text: String) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp, top = 4.dp))

@Composable
private fun Divider72() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(start = 72.dp))

@Composable
private fun ActionItem(icon: ImageVector, title: String, explanation: String, onClick: () -> Unit) = NavRow(icon, title, explanation, onClick)

@Composable
private fun ProblemCard(activity: KioskActivity, row: StatusRow) {
    val color = if (row.state == CapState.PROBLEM) StatusColors.bad else StatusColors.warn
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(if (row.state == CapState.PROBLEM) Icons.Default.Error else Icons.Default.Warning, tint = color)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(row.title, fontWeight = FontWeight.Medium)
                Text(row.value, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            }
            if (row.fixable) FilledTonalButton(onClick = { fix(activity, row.id) }) { Text(tr("Исправить", "Fix")) }
        }
    }
}

/** "Fix" buttons (spec 15.1, 17.3): each leads to the right system screen or permission. */
fun fix(activity: KioskActivity, id: String) {
    val pkg = Uri.parse("package:${activity.packageName}")
    val ld = Graph.lockdown
    fun open(i: Intent) = runCatching { activity.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    when (id) {
        "home" -> ld.homeRoleIntent()?.let { runCatching { activity.startActivity(it) } }
        "watch" -> if (!ld.tryEnableWatchService()) {
            open(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
            Graph.controller.notice(
                "Меню ⋮ → «Разрешить ограниченные настройки», затем Спецвозможности → Kiosk",
                "Menu ⋮ → \"Allow restricted settings\", then Accessibility → Kiosk",
            )
        }
        "overlay" -> open(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
        "battery" -> open(Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
        "perm:camera" -> activity.requestRuntimePermissions(arrayOf(Manifest.permission.CAMERA))
        "perm:mic" -> activity.requestRuntimePermissions(arrayOf(Manifest.permission.RECORD_AUDIO))
        "perm:writeSettings" -> open(Intent(AndroidSettings.ACTION_MANAGE_WRITE_SETTINGS, pkg))
    }
}

// ---------------------------------------------------------------- status (spec 15.1)

private data class Glance(val icon: ImageVector, val label: String, val value: String, val state: CapState)

@Composable
private fun StatusScreen(activity: KioskActivity) {
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); refresh++ } }
    val blocks = remember(refresh) { StatusReport.blocks() }
    val all = blocks.flatMap { it.rows }
    val attention = all.filter { it.state == CapState.PROBLEM || it.state == CapState.WARN }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val s by Graph.state.state.collectAsStateWithLifecycle()
    val ui by Graph.controller.ui.collectAsStateWithLifecycle()
    val mq by Graph.mqtt.info.collectAsStateWithLifecycle()
    val cfg by Graph.config.config.collectAsStateWithLifecycle()

    val glance = listOf(
        Glance(Icons.Default.Security, tr("Защита", "Protection"),
            if (ui.unlocked) tr("разблокирован", "unlocked") else if (Graph.lockdown.isDeviceOwner) tr("полный режим", "full mode") else tr("облегчённый", "light"),
            if (ui.unlocked) CapState.WARN else if (Graph.lockdown.isDeviceOwner) CapState.OK else CapState.WARN),
        Glance(if (s.online) Icons.Default.Wifi else Icons.Default.WifiOff, tr("Сеть", "Network"),
            if (s.online) s.wifiSsid.ifBlank { s.transport } else tr("нет сети", "offline"), if (s.online) CapState.OK else CapState.PROBLEM),
        Glance(if (s.plugged) Icons.Default.BatteryChargingFull else Icons.Default.BatteryFull, tr("Батарея", "Battery"),
            "${s.batteryPercent}%" + if (s.plugged) tr(", заряжается", ", charging") else "",
            when {
                s.batteryPercent <= cfg.int("power.criticalPercent") && !s.plugged -> CapState.PROBLEM
                s.batteryPercent <= cfg.int("power.lowPercent") && !s.plugged -> CapState.WARN
                else -> CapState.OK
            }),
        Glance(Icons.Default.SmartScreen, tr("Экран", "Screen"),
            if (ui.screensaver) tr("заставка", "screensaver") else sectionSummary(Section.CONTENT, cfg), CapState.OK),
        Glance(Icons.Default.Cloud, tr("Связь", "Remote"),
            when {
                mq.status == MqttStatus.CONNECTED -> "Home Assistant"
                Graph.server.running -> tr("веб-панель", "web panel")
                cfg.bool("remote.enabled") -> tr("ошибка", "error")
                else -> tr("выключена", "off")
            }, if (mq.status == MqttStatus.ERROR) CapState.PROBLEM else CapState.OK),
        Glance(Icons.Default.SystemUpdate, tr("Версия", "Version"), Graph.state.systemInfo().appVersion, CapState.OK),
    )

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Spacer(Modifier.height(20.dp))
            Text(tr("Статус", "Status"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                glance.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEach { g -> GlanceTile(g, Modifier.weight(1f)) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        if (attention.isNotEmpty()) {
            item { GroupLabel(tr("Требует внимания", "Needs attention")) }
            items(attention, key = { "a:" + it.id }) { row -> ProblemCard(activity, row) }
        }
        item { GroupLabel(tr("Подробно", "Details")) }
        for (b in blocks) {
            item(key = "b:" + b.title.en) {
                val isOpen = open[b.title.en] == true
                val worst = b.rows.maxOfOrNull { it.state.severity() } ?: 0
                Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.fillMaxWidth().clickable { open[b.title.en] = !isOpen }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Dot(stateOf(worst))
                        Spacer(Modifier.width(12.dp))
                        Text(b.title.get(), Modifier.weight(1f), fontWeight = FontWeight.Medium, fontSize = 16.sp)
                        Icon(if (isOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                    }
                    if (isOpen) {
                        b.rows.forEach { row ->
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Dot(row.state)
                                Spacer(Modifier.width(12.dp))
                                Text(row.title, Modifier.weight(0.45f), fontSize = 14.sp)
                                Text(row.value, Modifier.weight(0.55f), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
}

private fun CapState.severity() = when (this) { CapState.PROBLEM -> 3; CapState.WARN -> 2; CapState.OK -> 1; CapState.NOT_AVAILABLE -> 0 }
private fun stateOf(severity: Int) = when (severity) { 3 -> CapState.PROBLEM; 2 -> CapState.WARN; else -> CapState.OK }

@Composable
private fun GlanceTile(g: Glance, modifier: Modifier) {
    val color = when (g.state) { CapState.PROBLEM -> StatusColors.bad; CapState.WARN -> StatusColors.warn; else -> MaterialTheme.colorScheme.primary }
    Card(modifier, shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(g.icon, null, tint = color, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(g.label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            Text(g.value, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (g.state == CapState.PROBLEM) StatusColors.bad else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
fun Dot(state: CapState) {
    val c = when (state) {
        CapState.OK -> StatusColors.ok
        CapState.WARN -> StatusColors.warn
        CapState.PROBLEM -> StatusColors.bad
        CapState.NOT_AVAILABLE -> Color(0xFF8A929E)
    }
    Box(Modifier.size(12.dp).background(c, CircleShape))
}

// ---------------------------------------------------------------- log (spec 15.2)

@Composable
private fun LogScreen(activity: KioskActivity) {
    var level by remember { mutableStateOf<Level?>(null) }
    var category by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    val events = remember { mutableStateListOf<Event>() }
    val expanded = remember { mutableStateMapOf<Long, Boolean>() }

    LaunchedEffect(level, category, text) {
        val list = withContext(Dispatchers.IO) { Graph.log.query(EventQuery(minLevel = level, category = category, text = text.ifBlank { null }, limit = 500)) }
        events.clear(); events.addAll(list)
    }
    LaunchedEffect(level, category, text) {
        Graph.log.events.collect { e ->
            val lvl = Level.entries.first { it.name.equals(e.level, true) }
            if ((level == null || lvl.ordinal >= level!!.ordinal) && (category == null || e.category == category) &&
                (text.isBlank() || e.message.contains(text, true) || e.title().contains(text, true))
            ) events.add(0, e)
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Журнал", "Log"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            FilledTonalButton(onClick = { exporting = true }) {
                Icon(Icons.Default.Share, null); Spacer(Modifier.width(8.dp)); Text(tr("Экспорт", "Export"))
            }
        }
        Spacer(Modifier.height(12.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(null to tr("Все", "All"), Level.WARNING to tr("Важные", "Important"), Level.PROBLEM to tr("Проблемы", "Problems")).forEachIndexed { i, (l, label) ->
                SegmentedButton(selected = level == l, onClick = { level = l }, shape = SegmentedButtonDefaults.itemShape(i, 3)) { Text(label) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { Graph.controller.onAdminActivity(); text = it }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
                placeholder = { Text(tr("Поиск", "Search")) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(28.dp))
            Spacer(Modifier.width(8.dp))
            Box {
                OutlinedButton(onClick = { menu = true }) {
                    Icon(Icons.Default.FilterList, null); Spacer(Modifier.width(6.dp))
                    Text(category?.let { CATEGORY_TITLES[it]?.get() } ?: tr("Все разделы", "All categories"), maxLines = 1)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(tr("Все разделы", "All categories")) }, onClick = { category = null; menu = false })
                    CATEGORY_TITLES.forEach { (k, t) ->
                        DropdownMenuItem(text = { Text(t.get()) }, leadingIcon = { Icon(categoryIcon(k), null) }, onClick = { category = k; menu = false })
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            var lastDay = ""
            for (e in events) {
                val day = dayLabel(e.ts)
                if (day != lastDay) {
                    lastDay = day
                    item(key = "d:$day:${e.id}") {
                        Text(day, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 16.dp, bottom = 6.dp, start = 4.dp))
                    }
                }
                item(key = e.id) { EventRow(e, expanded[e.id] == true) { expanded[e.id] = expanded[e.id] != true } }
            }
            if (events.isEmpty()) item { Text(tr("Записей нет", "No entries"), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    if (exporting) ExportDialog(activity, level, category) { exporting = false }
}

private fun dayLabel(ts: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = ts }
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    return when {
        same(cal, today) -> tr("Сегодня", "Today")
        same(cal, yesterday) -> tr("Вчера", "Yesterday")
        else -> SimpleDateFormat("d MMMM", if (app.tabletkiosk.core.Lang.isRussian) Locale.forLanguageTag("ru") else Locale.ENGLISH).format(Date(ts))
    }
}

@Composable
private fun EventRow(e: Event, open: Boolean, onToggle: () -> Unit) {
    val (icon, color) = when (e.level) {
        "problem" -> Icons.Default.Error to StatusColors.bad
        "warning" -> Icons.Default.Warning to StatusColors.warn
        else -> categoryIcon(e.category) to MaterialTheme.colorScheme.primary
    }
    Card(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable(onClick = onToggle), shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = if (e.level == "problem") StatusColors.bad.copy(alpha = 0.06f) else MaterialTheme.colorScheme.surface),
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Top) {
            IconBadge(icon, tint = color, size = 34)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.title(), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                val sub = listOfNotNull(CATEGORY_TITLES[e.category]?.get(), e.subtitle()).joinToString(" · ")
                Text(sub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (open) 10 else 1, overflow = TextOverflow.Ellipsis)
                if (open) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${tr("Код", "Code")}: ${e.category}/${e.code}\n${tr("Источник", "Source")}: ${e.source}" +
                            (e.data?.let { "\n" + it.toString().take(600) } ?: ""),
                        fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(e.ts)), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Export: choose the period and the format, then share (Bluetooth, e-mail, messengers) or save to Downloads. */
@Composable
private fun ExportDialog(activity: KioskActivity, level: Level?, category: String?, onDismiss: () -> Unit) {
    var period by remember { mutableIntStateOf(1) } // 0: 24 h, 1: 7 days, 2: everything
    var csv by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun build(): File = withContext(Dispatchers.IO) {
        val since = when (period) { 0 -> System.currentTimeMillis() - 86_400_000L; 1 -> System.currentTimeMillis() - 7 * 86_400_000L; else -> null }
        val q = EventQuery(since = since, minLevel = level, category = category)
        val dir = File(activity.cacheDir, "exports").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
        val f = File(dir, "kiosk-log-${Graph.deviceName}-$stamp.${if (csv) "csv" else "jsonl"}")
        f.writer().use { if (csv) Graph.log.exportCsv(q, it) else Graph.log.exportJsonLines(q, it) }
        f
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Share, null) },
        title = { Text(tr("Экспорт журнала", "Export the log")) },
        text = {
            Column {
                Text(tr("За какой период", "Period"), fontWeight = FontWeight.Medium)
                listOf(tr("Последние 24 часа", "Last 24 hours"), tr("Последние 7 дней", "Last 7 days"), tr("Весь журнал", "The whole log")).forEachIndexed { i, label ->
                    Row(Modifier.fillMaxWidth().selectable(period == i) { period = i }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(period == i, { period = i }); Text(label)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(tr("Формат", "Format"), fontWeight = FontWeight.Medium)
                Row(Modifier.fillMaxWidth().selectable(csv) { csv = true }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(csv, { csv = true }); Text(tr("Таблица (CSV, открывается в Excel)", "Table (CSV, opens in Excel)"))
                }
                Row(Modifier.fillMaxWidth().selectable(!csv) { csv = false }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(!csv, { csv = false }); Text(tr("Для техподдержки (JSON)", "For support (JSON)"))
                }
                if (level != null || category != null) {
                    Text(tr("Учитываются фильтры журнала", "Current log filters apply"), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                result?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.primary) }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                FilledTonalButton(onClick = {
                    scope.launch {
                        val f = build()
                        activity.shareFile(f, if (csv) "text/csv" else "application/json", tr("Отправить журнал", "Send the log"))
                        onDismiss()
                    }
                }) { Icon(Icons.Default.Share, null); Spacer(Modifier.width(8.dp)); Text(tr("Поделиться: Bluetooth, почта…", "Share: Bluetooth, e-mail…")) }
                TextButton(onClick = {
                    scope.launch {
                        val f = build()
                        result = activity.saveToDownloads(f, if (csv) "text/csv" else "application/json")
                    }
                }) { Icon(Icons.Default.Download, null); Spacer(Modifier.width(8.dp)); Text(tr("Сохранить в «Загрузки»", "Save to Downloads")) }
                TextButton(onClick = onDismiss) { Text(tr("Закрыть", "Close")) }
            }
        },
    )
}

@Composable
fun SectionCard(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) { Column(Modifier.padding(vertical = 4.dp)) { content() } }
}

@Composable
fun ActionRow(title: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
            subtitle?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
