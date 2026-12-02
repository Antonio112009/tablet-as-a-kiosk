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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tabletkiosk.Graph
import app.tabletkiosk.core.shortTime
import app.tabletkiosk.core.tr
import app.tabletkiosk.lockdown.CapState
import app.tabletkiosk.log.Event
import app.tabletkiosk.log.EventQuery
import app.tabletkiosk.log.Level
import app.tabletkiosk.state.StatusReport
import app.tabletkiosk.state.StatusRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun AdminPanel(activity: KioskActivity, screen: AdminScreen) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxSize().safeDrawingPadding()) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                Spacer(Modifier.height(12.dp))
                RailItem(Icons.Default.Dashboard, tr("Обзор", "Overview"), screen == AdminScreen.OVERVIEW) { Graph.controller.openAdmin(AdminScreen.OVERVIEW) }
                RailItem(Icons.Default.Settings, tr("Настройки", "Settings"), screen == AdminScreen.SETTINGS) { Graph.controller.openAdmin(AdminScreen.SETTINGS) }
                RailItem(Icons.Default.Info, tr("Статус", "Status"), screen == AdminScreen.STATUS) { Graph.controller.openAdmin(AdminScreen.STATUS) }
                RailItem(Icons.AutoMirrored.Filled.List, tr("Журнал", "Log"), screen == AdminScreen.LOG) { Graph.controller.openAdmin(AdminScreen.LOG) }
                Spacer(Modifier.weight(1f))
                RailItem(Icons.Default.Close, tr("В киоск", "To kiosk"), false) { Graph.controller.closeAdmin() }
                Spacer(Modifier.height(12.dp))
            }
            Box(Modifier.fillMaxSize()) {
                when (screen) {
                    AdminScreen.OVERVIEW -> Overview(activity)
                    AdminScreen.SETTINGS -> SettingsScreen(activity)
                    AdminScreen.STATUS -> StatusScreen(activity)
                    AdminScreen.LOG -> LogScreen()
                }
            }
        }
    }
}

@Composable
private fun RailItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    NavigationRailItem(selected = selected, onClick = onClick, icon = { Icon(icon, label) }, label = { Text(label) })
}

// ---------------------------------------------------------------- overview (spec 17.3)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Overview(activity: KioskActivity) {
    val ui by Graph.controller.ui.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(3000); refresh++ } }
    val blocks = remember(refresh, ui) { StatusReport.blocks() }
    val problems = blocks.flatMap { it.rows }.filter { it.state == CapState.PROBLEM }
    val warnings = blocks.flatMap { it.rows }.filter { it.state == CapState.WARN }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Spacer(Modifier.height(24.dp))
            Text(Graph.deviceName, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(
                (if (Graph.lockdown.isDeviceOwner) tr("Полный режим", "Full mode") else tr("Облегчённый режим", "Light mode")) +
                    " · " + Graph.state.systemInfo().appVersion,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            val (color, icon, text) = when {
                problems.isNotEmpty() -> Triple(StatusColors.bad, Icons.Default.Error, tr("Проблем: ${problems.size}", "Problems: ${problems.size}"))
                warnings.isNotEmpty() -> Triple(StatusColors.warn, Icons.Default.Warning, tr("Всё работает, есть замечания: ${warnings.size}", "Working, with notes: ${warnings.size}"))
                else -> Triple(StatusColors.ok, Icons.Default.CheckCircle, tr("Всё в порядке", "All good"))
            }
            Card(colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.12f))) {
                Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = color, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(text, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = { Graph.controller.closeAdmin() }, modifier = Modifier.height(56.dp)) {
                    Icon(Icons.Default.Lock, null); Spacer(Modifier.width(8.dp)); Text(tr("Вернуться в киоск", "Back to kiosk"))
                }
                OutlinedButton(onClick = { Graph.browser.reload(); Graph.controller.closeAdmin() }, modifier = Modifier.height(56.dp)) {
                    Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(8.dp)); Text(tr("Перезагрузить страницу", "Reload page"))
                }
                OutlinedButton(onClick = { Graph.controller.closeAdmin(); Graph.controller.resetSession("admin") }, modifier = Modifier.height(56.dp)) {
                    Icon(Icons.Default.RestartAlt, null); Spacer(Modifier.width(8.dp)); Text(tr("Сбросить сеанс", "Reset session"))
                }
                if (!ui.unlocked) {
                    OutlinedButton(onClick = {
                        Graph.lockdown.unlock(activity, Graph.config.current)
                        Graph.controller.markUnlocked()
                    }, modifier = Modifier.height(56.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ExitToApp, null); Spacer(Modifier.width(8.dp)); Text(tr("Выйти из киоска", "Leave the kiosk"))
                    }
                } else {
                    OutlinedButton(onClick = { activity.startActivity(Intent(AndroidSettings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, modifier = Modifier.height(56.dp)) {
                        Text(tr("Настройки Android", "Android settings"))
                    }
                    FilledTonalButton(onClick = { Graph.controller.relock() }, modifier = Modifier.height(56.dp)) {
                        Icon(Icons.Default.Lock, null); Spacer(Modifier.width(8.dp)); Text(tr("Включить киоск", "Lock the kiosk"))
                    }
                }
            }
        }
        if (ui.unlocked) {
            item {
                val minutes = ((ui.relockAt - System.currentTimeMillis()) / 60_000).coerceAtLeast(0)
                Text(
                    if (ui.relockAt > 0) tr("Киоск включится сам через $minutes мин", "The kiosk locks itself in $minutes min")
                    else tr("Киоск не включится сам: нажмите «Включить киоск»", "The kiosk will not lock itself: press \"Lock the kiosk\""),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (problems.isNotEmpty() || warnings.isNotEmpty()) {
            item { Text(tr("Что требует внимания", "Needs attention"), style = MaterialTheme.typography.titleMedium) }
            items(problems + warnings) { row -> ProblemCard(activity, row) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ProblemCard(activity: KioskActivity, row: StatusRow) {
    val color = if (row.state == CapState.PROBLEM) StatusColors.bad else StatusColors.warn
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (row.state == CapState.PROBLEM) Icons.Default.Error else Icons.Default.Warning, null, tint = color)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(row.title, fontWeight = FontWeight.Medium)
                Text(row.value, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            }
            if (row.fixable) TextButton(onClick = { fix(activity, row.id) }) { Text(tr("Исправить", "Fix")) }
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
            // Sideloaded apps first need "Allow restricted settings" on the App info screen.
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

@Composable
private fun StatusScreen(activity: KioskActivity) {
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); refresh++ } }
    val blocks = remember(refresh) { StatusReport.blocks() }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 32.dp)) {
        item { Spacer(Modifier.height(24.dp)); Text(tr("Статус", "Status"), style = MaterialTheme.typography.headlineMedium); Spacer(Modifier.height(8.dp)) }
        for (b in blocks) {
            item {
                Spacer(Modifier.height(16.dp))
                Text(b.title.get(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
            }
            items(b.rows, key = { b.title.en + it.id }) { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(row.state)
                    Spacer(Modifier.width(12.dp))
                    Text(row.title, Modifier.weight(0.4f))
                    Text(row.value, Modifier.weight(0.6f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (row.fixable) TextButton(onClick = { fix(activity, row.id) }) { Text(tr("Исправить", "Fix")) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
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
private fun LogScreen() {
    var level by remember { mutableStateOf<Level?>(null) }
    var category by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    val events = remember { mutableStateListOf<Event>() }
    var exported by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(level, category, text) {
        val list = withContext(Dispatchers.IO) { Graph.log.query(EventQuery(minLevel = level, category = category, text = text, limit = 500)) }
        events.clear(); events.addAll(list)
    }
    LaunchedEffect(level, category, text) {
        Graph.log.events.collect { e ->
            val lvl = Level.entries.first { it.name.equals(e.level, true) }
            if ((level == null || lvl.ordinal >= level!!.ordinal) && (category == null || e.category == category) &&
                (text.isBlank() || e.message.contains(text, true) || e.code.contains(text, true))
            ) events.add(0, e)
        }
    }
    val categories = listOf("lifecycle", "kiosk", "security", "browser", "apps", "session", "power", "network", "remote", "settings", "maintenance", "motion")

    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp)) {
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Журнал", "Log"), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            val ctx = LocalContext.current
            OutlinedButton(onClick = {
                val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
                val f = File(dir, "kiosk-events-${System.currentTimeMillis() / 1000}.jsonl")
                f.writer().use { Graph.log.exportJsonLines(EventQuery(minLevel = level, category = category, text = text), it) }
                exported = f.absolutePath
            }) { Text(tr("Экспорт", "Export")) }
        }
        exported?.let { Text(tr("Сохранено: $it", "Saved: $it"), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(level == null, { level = null }, { Text(tr("Все", "All")) })
            FilterChip(level == Level.WARNING, { level = Level.WARNING }, { Text(tr("Внимание и выше", "Warnings+")) })
            FilterChip(level == Level.PROBLEM, { level = Level.PROBLEM }, { Text(tr("Проблемы", "Problems")) })
            Spacer(Modifier.width(12.dp))
            OutlinedTextField(text, { text = it }, singleLine = true, placeholder = { Text(tr("Поиск", "Search")) }, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistChip(onClick = { category = null }, label = { Text(tr("все разделы", "all categories")) })
            for (c in categories.take(6)) AssistChip(onClick = { category = c }, label = { Text(if (category == c) "• $c" else c) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in categories.drop(6)) AssistChip(onClick = { category = c }, label = { Text(if (category == c) "• $c" else c) })
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            items(events, key = { it.id }) { e ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                    Dot(when (e.level) { "problem" -> CapState.PROBLEM; "warning" -> CapState.WARN; else -> CapState.OK })
                    Spacer(Modifier.width(10.dp))
                    Text(shortTime(e.ts), fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.width(120.dp))
                    Text("${e.category}/${e.code}", fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(230.dp))
                    Text(e.message, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(e.source, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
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

@Suppress("unused")
@Composable
private fun CloseButton(onClick: () -> Unit) = IconButton(onClick) { Icon(Icons.Default.Close, null) }

@Suppress("unused")
private fun Modifier.fullHeight() = this.fillMaxHeight()
