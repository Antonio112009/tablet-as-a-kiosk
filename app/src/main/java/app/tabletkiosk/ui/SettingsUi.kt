package app.tabletkiosk.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tabletkiosk.Graph
import kotlinx.coroutines.delay
import app.tabletkiosk.config.SettingGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.ScrollState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import app.tabletkiosk.config.Config
import app.tabletkiosk.config.SType
import app.tabletkiosk.config.Section
import app.tabletkiosk.config.SettingDef
import app.tabletkiosk.config.Settings
import app.tabletkiosk.config.Source
import app.tabletkiosk.core.asInt
import app.tabletkiosk.core.asStr
import app.tabletkiosk.core.asStrList
import app.tabletkiosk.core.tr
import app.tabletkiosk.remote.MqttStatus
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** Where the administrator is inside Settings: a drill-down instead of two columns. */
sealed interface SettingsNav {
    data object Home : SettingsNav
    data class Page(val group: SettingGroup) : SettingsNav
    data object Tiles : SettingsNav
    data object Exit : SettingsNav
    data object Wifi : SettingsNav
    data object Media : SettingsNav
    data object Config : SettingsNav
}

private fun SettingsNav.parent(): SettingsNav = when (this) {
    SettingsNav.Home, SettingsNav.Tiles -> SettingsNav.Home
    is SettingsNav.Page -> if (group == SettingGroup.CONTENT) SettingsNav.Tiles else SettingsNav.Home
    SettingsNav.Exit -> SettingsNav.Page(SettingGroup.EXIT)
    SettingsNav.Wifi -> SettingsNav.Page(SettingGroup.NETWORK)
    SettingsNav.Media -> SettingsNav.Page(SettingGroup.SCREEN)
    SettingsNav.Config -> SettingsNav.Page(SettingGroup.DEVICE)
}

/** Remembered while the process lives, so closing and reopening the panel keeps the place. */
object SettingsState {
    var nav by mutableStateOf<SettingsNav>(SettingsNav.Home)

    /** Setting to scroll to and highlight, chosen in the search. */
    var focus by mutableStateOf<String?>(null)

    /** Screen opened by a shortcut on the overview: Back from it returns there. */
    private var entry: SettingsNav? = null

    fun open(target: SettingsNav, fromOverview: Boolean = false) {
        nav = target
        entry = target.takeIf { fromOverview }
    }

    fun openGroup(g: SettingGroup) {
        // Tiles are what people come for, so they open at once; the rest of the group is one tap further.
        nav = if (g == SettingGroup.CONTENT) SettingsNav.Tiles else SettingsNav.Page(g)
    }

    fun openSetting(def: SettingDef) {
        focus = def.key
        nav = when {
            def.section == Section.EXIT -> SettingsNav.Exit
            def.type == SType.Structured -> SettingsNav.Tiles
            else -> SettingsNav.Page(SettingGroup.of(def.section))
        }
    }

    fun back() {
        focus = null
        if (nav == entry || nav == SettingsNav.Home) {
            entry = null
            nav = SettingsNav.Home
            Graph.controller.openAdmin(AdminScreen.OVERVIEW)
        } else nav = nav.parent()
    }
}

@Composable
fun SettingsScreen(activity: KioskActivity) {
    val nav = SettingsState.nav
    val back = { SettingsState.back() }
    DisposableEffect(Unit) {
        activity.adminBack = back
        onDispose { activity.adminBack = null }
    }
    when (nav) {
        SettingsNav.Home -> SettingsHome()
        is SettingsNav.Page -> GroupPage(activity, nav.group, onBack = back)
        SettingsNav.Tiles -> TilesEditor(onClose = back)
        SettingsNav.Exit -> ExitSettingsScreen(onBack = back)
        SettingsNav.Wifi -> WifiScreen(activity, onClose = back)
        SettingsNav.Media -> MediaScreen(onClose = back)
        SettingsNav.Config -> ConfigScreen(activity, onClose = back)
    }
    PinChange.Dialog()
    SecretDialog.Dialog()
    Confirm.Dialog()
    PinConfirm.Dialog()
}

// ---------------------------------------------------------------- home: list of sections

@Composable
private fun SettingsHome() {
    val cfg by Graph.config.config.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Spacer(Modifier.height(20.dp))
            Text(tr("Настройки", "Settings"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                query, { Graph.controller.onAdminActivity(); query = it }, Modifier.fillMaxWidth(), singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) },
                placeholder = { Text(tr("Найти настройку", "Find a setting")) },
                shape = RoundedCornerShape(28.dp),
            )
        }
        if (query.isNotBlank()) {
            val q = query.trim()
            val actions = searchActions().filter { (it.title + " " + it.words).contains(q, true) }
            val found = Settings.all.filter {
                (it.type != SType.Structured || it.key == "tiles") &&
                    (it.title.get().contains(q, true) || it.description?.get()?.contains(q, true) == true || it.key.contains(q, true))
            }
            if (actions.isNotEmpty()) item {
                SectionCard {
                    actions.forEachIndexed { i, a ->
                        NavRow(a.icon, a.title, a.place) { a.run() }
                        if (i < actions.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
            if (found.isNotEmpty()) item {
                SectionCard {
                    found.forEachIndexed { i, def ->
                        NavRow(def.section.vector(), def.title.get(), SettingGroup.of(def.section).title.get() + " · " + displayValue(def, cfg.raw(def.key))) {
                            SettingsState.openSetting(def)
                        }
                        if (i < found.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
            if (actions.isEmpty() && found.isEmpty()) item { SectionCard { Text(tr("Ничего не найдено", "Nothing found"), Modifier.padding(20.dp)) } }
        } else {
            item {
                SectionCard {
                    SettingGroup.entries.forEachIndexed { i, g ->
                        NavRow(g.main.vector(), g.title.get(), sectionSummary(g.main, cfg)) { SettingsState.openGroup(g) }
                        if (i < SettingGroup.entries.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(start = 72.dp))
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** Things to do rather than settings to change, so the search finds them too. [words] are extra search words. */
private class SearchAction(val icon: ImageVector, val title: String, val words: String, val place: String, val run: () -> Unit)

private fun searchActions(): List<SearchAction> = buildList {
    fun place(g: SettingGroup) = g.title.get()
    for (g in SettingGroup.entries) add(SearchAction(g.main.vector(), g.title.get(), g.sections.joinToString(" ") { it.title.get() }, tr("Раздел", "Section")) { SettingsState.openGroup(g) })
    add(SearchAction(Icons.Default.Key, tr("Сменить PIN", "Change PIN"), tr("пароль код", "password code"), place(SettingGroup.EXIT)) { PinChange.open = true })
    add(SearchAction(Icons.Default.Lock, tr("Проверить жест", "Test the gesture"), tr("выход касания", "exit taps"), place(SettingGroup.EXIT)) { Graph.controller.setGestureTest(true) })
    add(SearchAction(Icons.Default.Wifi, "Wi-Fi", tr("вайфай сеть подключиться", "network connect"), place(SettingGroup.NETWORK)) { SettingsState.nav = SettingsNav.Wifi })
    add(SearchAction(Icons.Default.Key, tr("Пароль веб-панели", "Web panel password"), "", place(SettingGroup.NETWORK)) { SecretDialog.show(SecretDialog.Kind.PANEL_PASSWORD) })
    add(SearchAction(Icons.Default.Wallpaper, tr("Картинки и видео заставки", "Screensaver images and video"), tr("слайды", "slides"), place(SettingGroup.SCREEN)) { SettingsState.nav = SettingsNav.Media })
    add(SearchAction(Icons.Default.ImportExport, tr("Экспорт и импорт настроек", "Export and import settings"), tr("перенести копия", "backup move"), place(SettingGroup.DEVICE)) { SettingsState.nav = SettingsNav.Config })
    add(SearchAction(Icons.Default.AutoFixHigh, tr("Повторить мастер настройки", "Run the setup wizard again"), "", place(SettingGroup.DEVICE)) { Graph.controller.startWizard() })
    add(SearchAction(Icons.Default.RestartAlt, tr("Перезапустить киоск", "Restart the kiosk"), "", place(SettingGroup.DEVICE)) {
        Confirm.ask(tr("Перезапустить киоск?", "Restart the kiosk?")) { Graph.restartApp("admin") }
    })
    if (Graph.lockdown.isDeviceOwner) add(SearchAction(Icons.Default.PowerSettingsNew, tr("Перезагрузить планшет", "Reboot the tablet"), tr("выключить", "restart"), place(SettingGroup.DEVICE)) {
        Confirm.ask(tr("Перезагрузить планшет?", "Reboot the tablet?")) { Graph.lockdown.reboot() }
    })
}

@Composable
private fun GroupTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
}

/** One line telling what is set now, so the administrator rarely has to open a section. */
fun sectionSummary(s: Section, c: Config): String = sectionSummaryRaw(s, c).let {
    // Addresses, network and device names keep their own spelling.
    if (s == Section.CONTENT || s == Section.NETWORK || s == Section.DEVICE) it else it.replaceFirstChar { ch -> ch.uppercase() }
}

private fun sectionSummaryRaw(s: Section, c: Config): String {
    val plugged = Graph.state.current.plugged
    fun secs(v: Int) = if (v <= 0) tr("никогда", "never") else if (v % 60 == 0) tr("${v / 60} мин", "${v / 60} min") else tr("$v с", "$v s")
    return when (s) {
        Section.CONTENT -> when (c.tiles.size) {
            0 -> tr("Ничего не выбрано", "Nothing chosen")
            1 -> c.tiles[0].let { t -> if (t.isSite) t.url.removePrefix("https://").removePrefix("http://").trimEnd('/') else t.title.ifBlank { t.packageName } }
            else -> {
                // Russian plural: 2–4 плитки, 5–20 плиток, 21 плитка, 22 плитки…
                val n = c.tiles.size
                val word = when {
                    n % 10 == 1 && n % 100 != 11 -> "плитка"
                    n % 10 in 2..4 && n % 100 !in 12..14 -> "плитки"
                    else -> "плиток"
                }
                tr("$n $word на домашнем экране", "$n tiles on the home screen")
            }
        }
        Section.EXIT -> buildList {
            if (c.bool("exit.taps.enabled")) add(tr("${c.int("exit.taps.count")} касаний", "${c.int("exit.taps.count")} taps"))
            if (c.bool("exit.hold.enabled")) add(tr("удержание ${c.int("exit.hold.seconds")} с", "${c.int("exit.hold.seconds")} s hold"))
            if (c.bool("exit.swipes.enabled")) add(tr("смахивания", "swipes"))
        }.joinToString(" · ") + " · PIN"
        Section.SCREEN -> tr("Гаснет: ", "Sleeps: ") + secs(c.power("screen.offAfterSec", plugged)) + " · " + tr("яркость ", "brightness ") +
            "${c.power("screen.brightness", plugged)}%"
        Section.SCREENSAVER -> if (!c.bool("screensaver.enabled")) tr("Выключена", "Off")
        else displayValue(Settings.byKey.getValue("screensaver.type"), c.raw("screensaver.type")) + tr(" через ", " after ") +
            secs(c.power("screensaver.afterSec", plugged))
        Section.NETWORK -> Graph.state.current.let { st -> if (st.online) st.wifiSsid.ifBlank { st.transport } + " · " + st.ip else tr("Нет сети", "Offline") }
        Section.MQTT -> when (Graph.mqtt.info.value.status) {
            MqttStatus.DISABLED -> tr("Не подключено", "Not connected")
            MqttStatus.CONNECTED -> tr("Подключено", "Connected")
            MqttStatus.CONNECTING -> tr("Подключается…", "Connecting…")
            MqttStatus.SLEEPING -> tr("Отключено на время сна", "Paused while asleep")
            MqttStatus.ERROR -> tr("Ошибка подключения", "Connection error")
        }
        Section.REMOTE -> if (!c.bool("remote.enabled")) tr("Выключен", "Off")
        else if (c.bool("remote.panel.enabled")) tr("Веб-панель включена", "Web panel on") else tr("Включён", "On")
        Section.DEVICE -> Graph.deviceName + " · " + (if (Graph.lockdown.isDeviceOwner) tr("полный режим", "full mode") else tr("облегчённый режим", "light mode"))
        Section.BROWSER -> tr("Масштаб ", "Zoom ") + "${c.int("browser.zoomPercent")}%" + if (c.bool("browser.cameraEnabled")) tr(" · камера", " · camera") else ""
        Section.SESSION -> if (c.bool("idle.enabled")) tr("Сброс через ", "Reset after ") + secs(c.int("idle.timeoutSec") + c.int("idle.countdownSec"))
        else tr("Не сбрасывать", "Never reset")
        Section.BRIDGE -> if (c.bool("bridge.enabled")) tr("Включён", "On") else tr("Выключен", "Off")
        Section.LOCKDOWN -> if (Graph.lockdown.isDeviceOwner) tr("Системная блокировка", "System lockdown") else tr("Облегчённая блокировка", "Light lockdown")
        Section.MOTION -> if (c.bool("motion.enabled")) tr("Будит при подходе (на зарядке)", "Wakes on approach (on charger)") else tr("Выключено", "Off")
        Section.ALERTS -> if (c.str("alerts.webhook.url").isNotBlank()) tr("Вебхук и Home Assistant", "Webhook and Home Assistant") else tr("Через Home Assistant", "Via Home Assistant")
        Section.UPDATES -> tr("Версия ", "Version ") + Graph.state.systemInfo().appVersion + if (c.bool("update.auto.enabled")) tr(" · автообновление", " · auto") else ""
        Section.MAINTENANCE -> if (c.bool("maintenance.reboot.enabled")) tr("Перезагрузка раз в ${c.int("maintenance.reboot.everyDays")} дн.", "Reboot every ${c.int("maintenance.reboot.everyDays")} days")
        else tr("Без перезагрузки", "No reboot")
        Section.LOG -> tr("Хранить ${c.int("log.retentionDays")} дн.", "Keep ${c.int("log.retentionDays")} days")
        Section.LOOK -> displayValue(Settings.byKey.getValue("ui.language"), c.raw("ui.language")) + " · " + displayValue(Settings.byKey.getValue("ui.theme"), c.raw("ui.theme"))
    }
}

@Composable
fun NavRow(icon: ImageVector, title: String, subtitle: String?, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            subtitle?.takeIf { it.isNotBlank() }?.let {
                Text(it, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun IconBadge(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary, size: Int = 40) {
    Box(Modifier.size(size.dp).background(tint.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.55f).dp))
    }
}

/** Header for every page inside Settings: back arrow, icon, title. */
@Composable
fun PageHeader(title: String, icon: ImageVector?, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад", "Back")) }
        icon?.let { IconBadge(it); Spacer(Modifier.width(12.dp)) }
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        actions()
    }
}

// ---------------------------------------------------------------- one group

/**
 * One group: for every section its actions and everyday settings, then "For specialists" with the rare
 * ones. A plain scrolling column rather than a lazy one, so the search can scroll to any row.
 */
@Composable
private fun GroupPage(activity: KioskActivity, group: SettingGroup, onBack: () -> Unit) {
    val cfg by Graph.config.config.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<SettingDef?>(null) }
    val focus = SettingsState.focus
    val scroll = remember(group) { ScrollState(0) }
    val full = Graph.lockdown.isDeviceOwner
    // The exit gestures and the tiles have screens of their own.
    val bySection = group.sections.map { s -> s to if (s == Section.EXIT) emptyList() else Settings.section(s).filter { it.type != SType.Structured } }
    val rare = bySection.map { (s, defs) -> s to defs.filter { !it.basic } }.filter { it.second.isNotEmpty() }
    var expanded by remember(group) { mutableStateOf(rare.any { (_, defs) -> defs.any { it.key == focus } }) }

    @Composable
    fun rows(defs: List<SettingDef>) = SectionCard {
        defs.forEachIndexed { i, def ->
            SettingRow(def, cfg, full, focused = def.key == focus) { editing = def }
            if (i < defs.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(horizontal = 16.dp))
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageHeader(group.title.get(), group.main.vector(), onBack)
        for ((section, defs) in bySection) {
            val basic = defs.filter { it.basic }
            if (basic.isEmpty() && section !in SECTIONS_WITH_ACTIONS) continue
            if (group.sections.size > 1) GroupTitle(section.title.get())
            SectionActions(activity, section, cfg)
            if (basic.isNotEmpty()) rows(basic)
        }
        if (rare.isNotEmpty()) {
            SectionCard {
                Row(
                    Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Для специалистов", "For specialists"), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        Text(tr("Редкие параметры: ${rare.sumOf { it.second.size }}. Обычно их менять не нужно", "Rare settings: ${rare.sumOf { it.second.size }}. Usually best left alone"),
                            fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (expanded) for ((section, defs) in rare) {
                if (rare.size > 1) GroupTitle(section.title.get())
                rows(defs)
            }
        }
        Spacer(Modifier.height(32.dp))
    }
    editing?.let { def -> EditDialog(def, cfg) { editing = null } }
}

/** Sections that have something above their settings (see SectionActions). */
private val SECTIONS_WITH_ACTIONS = setOf(Section.EXIT, Section.SCREENSAVER, Section.NETWORK, Section.REMOTE, Section.MQTT, Section.UPDATES, Section.DEVICE)

@Composable
private fun SettingRow(def: SettingDef, cfg: Config, fullMode: Boolean, focused: Boolean, onEdit: () -> Unit) {
    // Found by the search: scroll here and light the row up for a moment.
    val requester = remember { BringIntoViewRequester() }
    val glow by animateFloatAsState(if (focused) 0.18f else 0f, tween(600), label = "found")
    if (focused) LaunchedEffect(def.key) {
        delay(200)
        requester.bringIntoView()
        delay(2500)
        if (SettingsState.focus == def.key) SettingsState.focus = null
    }
    val unavailable = (def.fullModeOnly && !fullMode) || (def.lightModeOnly && fullMode)
    val value = GestureDraft.value(def.key) ?: cfg.raw(def.key)
    val changed = value != def.default
    val alpha = if (unavailable) 0.45f else 1f
    val isBool = def.type == SType.Bool
    val checked = (value as? JsonPrimitive)?.content == "true"
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).bringIntoViewRequester(requester)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = glow))
            .clickable(enabled = !unavailable) { if (isBool) applyOrToast(def.key, JsonPrimitive(!checked)) else onEdit() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(def.title.get(), fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
                if (changed) {
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(6.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                }
            }
            val sub = when {
                unavailable && def.fullModeOnly -> tr("Только в полном режиме", "Full mode only")
                unavailable -> tr("Только в облегчённом режиме", "Light mode only")
                else -> def.description?.get()
            }
            sub?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)) }
        }
        Spacer(Modifier.width(16.dp))
        if (isBool) {
            Switch(checked = checked, enabled = !unavailable, onCheckedChange = { v -> applyOrToast(def.key, JsonPrimitive(v)) })
        } else {
            Text(
                displayValue(def, value), color = MaterialTheme.colorScheme.primary.copy(alpha = alpha), fontSize = 15.sp,
                modifier = Modifier.widthIn(max = 200.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

fun displayValue(def: SettingDef, v: JsonElement): String = when (val t = def.type) {
    is SType.IntR -> {
        val i = v.asInt() ?: 0
        if (i == 0 && t.zeroMeans != null) t.zeroMeans.get() else "$i${t.unit?.get()?.let { " $it" } ?: ""}"
    }
    is SType.Choice -> t.values.firstOrNull { it.first == v.asStr() }?.second?.get() ?: v.asStr().orEmpty()
    SType.Bool -> if ((v as? JsonPrimitive)?.content == "true") tr("да", "yes") else tr("нет", "no")
    SType.StrList -> v.asStrList()?.let { if (it.isEmpty()) "—" else if (it == listOf("*")) tr("все", "all") else it.joinToString(", ").take(40) } ?: "—"
    SType.Structured -> (v as? JsonArray)?.size?.let { tr("$it шт.", "$it items") } ?: ""
    else -> v.asStr().orEmpty().ifBlank { "—" }.take(40)
}

fun applyOrToast(key: String, value: JsonElement): Boolean {
    if (key.startsWith("exit.")) {
        // Exit gesture changes must be tried on the test screen before they are saved (spec 12.1).
        GestureDraft.stage(key, value)
        return true
    }
    val r = Graph.config.update(mapOf(key to value), Source.DEVICE)
    if (!r.ok) Graph.controller.toast(r.errors.values.first())
    else Graph.controller.settingsApplied()
    return r.ok
}

@Composable
fun EditDialog(def: SettingDef, cfg: Config, onDismiss: () -> Unit) {
    val current = GestureDraft.value(def.key) ?: cfg.raw(def.key)
    var text by remember {
        mutableStateOf(
            when (def.type) {
                SType.StrList -> current.asStrList()?.joinToString("\n") ?: ""
                is SType.IntR -> current.asInt()?.toString() ?: ""
                else -> current.asStr() ?: ""
            },
        )
    }
    var choice by remember { mutableStateOf(current.asStr() ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    fun build(): JsonElement = when (def.type) {
        SType.StrList -> JsonArray(text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { JsonPrimitive(it) })
        is SType.IntR -> JsonPrimitive(text.trim().toIntOrNull() ?: -1)
        is SType.Choice -> JsonPrimitive(choice)
        else -> JsonPrimitive(text.trim())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(def.title.get()) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                def.description?.let { Text(it.get(), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(12.dp)) }
                when (val t = def.type) {
                    is SType.Choice -> t.values.forEach { (value, title) ->
                        Row(Modifier.fillMaxWidth().selectable(choice == value) { choice = value }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(choice == value, { choice = value })
                            Text(title.get())
                        }
                    }
                    is SType.IntR -> {
                        OutlinedTextField(
                            text, { Graph.controller.onAdminActivity(); text = it.filter { c -> c.isDigit() } }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            suffix = { t.unit?.let { Text(it.get()) } },
                            supportingText = { Text(tr("от ${t.min} до ${t.max}", "${t.min} to ${t.max}") + (t.zeroMeans?.let { tr("; 0 — ${it.get()}", "; 0 — ${it.get()}") } ?: "")) },
                        )
                        if (t.zeroMeans != null) TextButton(onClick = { text = "0" }) { Text(t.zeroMeans.get()) }
                    }
                    SType.StrList -> OutlinedTextField(text, { Graph.controller.onAdminActivity(); text = it }, minLines = 4, modifier = Modifier.fillMaxWidth(),
                        supportingText = { Text(tr("по одному в строке", "one per line")) })
                    else -> OutlinedTextField(text, { Graph.controller.onAdminActivity(); text = it }, singleLine = (def.type as? SType.Str)?.multiline != true, modifier = Modifier.fillMaxWidth())
                }
                error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = build()
                def.validate(def.normalize(v))?.let { error = it; return@TextButton }
                if (applyOrToast(def.key, v)) onDismiss() else error = tr("Не сохранено", "Not saved")
            }) { Text(tr("Сохранить", "Save")) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { applyOrToast(def.key, def.default); onDismiss() }) { Text(tr("По умолчанию", "Default")) }
                TextButton(onClick = onDismiss) { Text(tr("Отмена", "Cancel")) }
            }
        },
    )
}

/** Section-specific screens and actions placed above the parameters. */
@Composable
private fun SectionActions(activity: KioskActivity, section: Section, cfg: Config) {
    val update by Graph.updater.state.collectAsStateWithLifecycle()
    val mqtt by Graph.mqtt.info.collectAsStateWithLifecycle()
    data class Action(val icon: ImageVector, val title: String, val subtitle: String?, val onClick: (() -> Unit)?)
    val items = mutableListOf<Action>()
    when (section) {
        Section.EXIT -> items += Action(Icons.Default.TouchApp, tr("Жест выхода и PIN", "Exit gesture and PIN"), sectionSummary(Section.EXIT, cfg)) { SettingsState.nav = SettingsNav.Exit }
        Section.SCREENSAVER -> items += Action(
            Icons.Default.Wallpaper, tr("Картинки и видео заставки", "Screensaver images and video"),
            tr("Файлов: ${Graph.media.files().size}. Загрузка — в веб-панели", "Files: ${Graph.media.files().size}. Upload from the web panel"),
        ) { SettingsState.nav = SettingsNav.Media }
        Section.NETWORK -> items += Action(Icons.Default.Wifi, "Wi-Fi", sectionSummary(Section.NETWORK, cfg)) { SettingsState.nav = SettingsNav.Wifi }
        Section.REMOTE -> {
            items += Action(
                Icons.Default.Key, tr("Пароль веб-панели", "Web panel password"),
                if (Graph.secrets.isPanelPasswordSet) tr("Задан. Нажмите, чтобы сменить", "Set. Tap to change") else tr("Не задан: панель не откроется", "Not set: the panel will not open"),
            ) { SecretDialog.show(SecretDialog.Kind.PANEL_PASSWORD) }
            val s = Graph.state.current
            items += Action(Icons.Default.Link, tr("Адрес панели", "Panel address"), "https://${s.ip.ifBlank { "?" }}:${cfg.int("remote.panel.port")}", null)
        }
        Section.MQTT -> {
            items += Action(
                Icons.Default.Key, tr("Пароль брокера", "Broker password"),
                if (Graph.secrets.mqttPassword != null) tr("Задан", "Set") else tr("Не задан", "Not set"),
            ) { SecretDialog.show(SecretDialog.Kind.MQTT_PASSWORD) }
            items += Action(Icons.Default.Sync, tr("Проверить подключение", "Test connection"), MqttTest.result ?: sectionSummary(Section.MQTT, cfg).also { mqtt.status }) { MqttTest.run(cfg) }
        }
        Section.UPDATES -> {
            items += Action(Icons.Default.Sync, tr("Проверить обновление сейчас", "Check for an update now"), update.lastResult.ifBlank { null }) {
                Graph.io.launch { Graph.updater.checkNow() }
            }
            if (Graph.updater.hasDownloaded()) items += Action(Icons.Default.SystemUpdate, tr("Установить загруженное обновление", "Install the downloaded update"), null) { Graph.updater.installDownloaded() }
        }
        Section.DEVICE -> {
            items += Action(Icons.Default.ImportExport, tr("Экспорт и импорт настроек", "Export and import settings"), tr("Перенести настройки на другой планшет", "Move settings to another tablet")) {
                SettingsState.nav = SettingsNav.Config
            }
            items += Action(Icons.Default.AutoFixHigh, tr("Повторить мастер настройки", "Run the setup wizard again"), null) { Graph.controller.startWizard() }
            items += Action(Icons.Default.RestartAlt, tr("Перезапустить киоск", "Restart the kiosk"), tr("Приложение закроется и откроется снова", "The app closes and opens again")) {
                Graph.restartApp("admin")
            }
            if (Graph.lockdown.isDeviceOwner) {
                items += Action(Icons.Default.PowerSettingsNew, tr("Перезагрузить планшет", "Reboot the tablet"), null) {
                    Confirm.ask(tr("Перезагрузить планшет?", "Reboot the tablet?")) { Graph.lockdown.reboot() }
                }
                items += Action(
                    Icons.Default.LockOpen, tr("Снять управление устройством", "Remove device management"),
                    tr("Отключить киоск совсем: снять все ограничения. Потом приложение можно удалить", "Turn the kiosk off for good: remove every restriction. The app can then be uninstalled"),
                ) {
                    PinConfirm.ask(
                        tr("Все запреты будут сняты, планшет перестанет быть киоском. Вернуть полный режим можно только повторной настройкой с компьютера.",
                            "All restrictions will be removed and the tablet stops being a kiosk. Full mode can only be restored by provisioning again from a computer."),
                    ) { Graph.lockdown.removeDeviceOwner(activity) }
                }
            }
            items += Action(Icons.Default.SettingsBackupRestore, tr("Сбросить настройки к исходным", "Reset settings to defaults"), tr("Плитки, имя и язык сохраняются", "Tiles, name and language are kept")) {
                PinConfirm.ask(tr("Все настройки, кроме плиток, имени и языка, вернутся к исходным.", "All settings except tiles, name and language will return to defaults.")) {
                    Graph.config.resetToDefaults(Source.DEVICE)
                }
            }
        }
        else -> Unit
    }
    if (items.isEmpty()) return
    SectionCard {
        items.forEachIndexed { idx, a ->
            NavRow(a.icon, a.title, a.subtitle, a.onClick)
            if (idx < items.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(start = 72.dp))
        }
    }
}
