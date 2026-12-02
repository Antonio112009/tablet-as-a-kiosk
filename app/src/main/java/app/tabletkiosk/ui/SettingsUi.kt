package app.tabletkiosk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tabletkiosk.Graph
import app.tabletkiosk.config.Config
import app.tabletkiosk.config.SType
import app.tabletkiosk.config.Section
import app.tabletkiosk.config.SettingDef
import app.tabletkiosk.config.Settings
import app.tabletkiosk.config.Source
import app.tabletkiosk.core.asBool
import app.tabletkiosk.core.asInt
import app.tabletkiosk.core.asStr
import app.tabletkiosk.core.asStrList
import app.tabletkiosk.core.tr
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** Sections shown in the simple view (appendix A.17). */
private val BASIC_SECTIONS = listOf(Section.CONTENT, Section.EXIT, Section.SCREEN, Section.SCREENSAVER, Section.NETWORK, Section.MQTT, Section.REMOTE, Section.DEVICE)

sealed interface SubScreen {
    data object Tiles : SubScreen
    data object Wifi : SubScreen
    data object Media : SubScreen
    data object Config : SubScreen
}

@Composable
fun SettingsScreen(activity: KioskActivity) {
    val cfg by Graph.config.config.collectAsStateWithLifecycle()
    var all by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var section by remember { mutableStateOf(Section.CONTENT) }
    var editing by remember { mutableStateOf<SettingDef?>(null) }
    var sub by remember { mutableStateOf<SubScreen?>(null) }

    DisposableEffect(sub) {
        activity.adminBack = if (sub != null) ({ sub = null }) else null
        onDispose { activity.adminBack = null }
    }
    when (sub) {
        SubScreen.Tiles -> { TilesEditor(onClose = { sub = null }); return }
        SubScreen.Wifi -> { WifiScreen(activity, onClose = { sub = null }); return }
        SubScreen.Media -> { MediaScreen(onClose = { sub = null }); return }
        SubScreen.Config -> { ConfigScreen(activity, onClose = { sub = null }); return }
        null -> Unit
    }

    val full = Graph.lockdown.isDeviceOwner
    val visibleSections = if (all) Section.entries else BASIC_SECTIONS
    val defs: List<SettingDef> = if (query.isNotBlank()) {
        Settings.all.filter { (all || it.basic) && (it.title.get().contains(query, true) || it.key.contains(query, true) || it.description?.get()?.contains(query, true) == true) }
    } else {
        Settings.section(section).filter { all || it.basic }
    }

    Row(Modifier.fillMaxSize()) {
        // Sections column
        Column(Modifier.width(260.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 16.dp)) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Все настройки", "All settings"), Modifier.weight(1f), fontSize = 15.sp)
                Switch(all, { all = it; if (!all && section !in BASIC_SECTIONS) section = Section.CONTENT })
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn {
                items(visibleSections) { s ->
                    val selected = s == section && query.isBlank()
                    Text(
                        s.title.get(),
                        Modifier.fillMaxWidth().clickable { section = s; query = "" }
                            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
        // Parameters column
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 28.dp)) {
            item {
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(tr("Поиск по настройкам", "Search settings")) })
                Spacer(Modifier.height(16.dp))
                if (query.isBlank()) {
                    Text(section.title.get(), style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(12.dp))
                    SectionActions(activity, section, cfg) { sub = it }
                }
            }
            items(defs, key = { it.key }) { def ->
                SettingRow(def, cfg, full) { editing = def }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
    editing?.let { def -> EditDialog(def, cfg) { editing = null } }
}

@Composable
private fun SettingRow(def: SettingDef, cfg: Config, fullMode: Boolean, onEdit: () -> Unit) {
    val unavailable = (def.fullModeOnly && !fullMode) || (def.lightModeOnly && fullMode)
    val changed = !cfg.isDefault(def.key)
    val alpha = if (unavailable) 0.45f else 1f
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .clickable(enabled = !unavailable && def.type != SType.Bool) { onEdit() }
            .padding(vertical = 10.dp),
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
        when (def.type) {
            SType.Bool -> Switch(
                checked = cfg.bool(def.key),
                enabled = !unavailable,
                onCheckedChange = { v -> applyOrToast(def.key, JsonPrimitive(v)) },
            )
            else -> Text(displayValue(def, cfg.raw(def.key)), color = MaterialTheme.colorScheme.primary.copy(alpha = alpha), fontSize = 15.sp)
        }
    }
}

fun displayValue(def: SettingDef, v: JsonElement): String = when (val t = def.type) {
    is SType.IntR -> {
        val i = v.asInt() ?: 0
        if (i == 0 && t.zeroMeans != null) t.zeroMeans.get() else "$i${t.unit?.get()?.let { " $it" } ?: ""}"
    }
    is SType.Choice -> t.values.firstOrNull { it.first == v.asStr() }?.second?.get() ?: v.asStr().orEmpty()
    SType.StrList -> v.asStrList()?.let { if (it.isEmpty()) "—" else if (it == listOf("*")) tr("все", "all") else it.joinToString(", ").take(40) } ?: "—"
    SType.Structured -> (v as? JsonArray)?.size?.let { tr("$it шт.", "$it items") } ?: ""
    else -> v.asStr().orEmpty().ifBlank { "—" }.take(40)
}

private fun applyOrToast(key: String, value: JsonElement): Boolean {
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
private fun EditDialog(def: SettingDef, cfg: Config, onDismiss: () -> Unit) {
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
                        OutlinedTextField(text, { text = it.filter { c -> c.isDigit() } }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            suffix = { t.unit?.let { Text(it.get()) } },
                            supportingText = { Text(tr("от ${t.min} до ${t.max}", "${t.min} to ${t.max}") + (t.zeroMeans?.let { tr("; 0 — ${it.get()}", "; 0 — ${it.get()}") } ?: "")) })
                        if (t.zeroMeans != null) TextButton(onClick = { text = "0" }) { Text(t.zeroMeans.get()) }
                    }
                    SType.StrList -> OutlinedTextField(text, { text = it }, minLines = 4, modifier = Modifier.fillMaxWidth(),
                        supportingText = { Text(tr("по одному в строке", "one per line")) })
                    else -> OutlinedTextField(text, { text = it }, singleLine = (def.type as? SType.Str)?.multiline != true, modifier = Modifier.fillMaxWidth())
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
private fun SectionActions(activity: KioskActivity, section: Section, cfg: Config, open: (SubScreen) -> Unit) {
    val update by Graph.updater.state.collectAsStateWithLifecycle()
    val items = mutableListOf<Triple<String, String?, () -> Unit>>()
    when (section) {
        Section.CONTENT -> items += Triple(tr("Плитки: сайты и приложения", "Tiles: sites and apps"), tr("Сейчас: ${cfg.tiles.size}", "Now: ${cfg.tiles.size}")) { open(SubScreen.Tiles) }
        Section.EXIT -> {
            items += Triple(tr("Проверить жест", "Test gesture"),
                if (GestureDraft.hasChanges()) tr("Есть несохранённые изменения жеста: выполните его, чтобы сохранить", "Unsaved gesture changes: perform the gesture to save them") else null,
            ) { Graph.controller.setGestureTest(true) }
            items += Triple(tr("Сменить PIN", "Change PIN"), null) { PinChange.open = true }
            if (GestureDraft.hasChanges()) items += Triple(tr("Отменить изменения жеста", "Discard gesture changes"), null) { GestureDraft.clear() }
        }
        Section.SCREENSAVER -> items += Triple(tr("Медиафайлы заставки", "Screensaver media"), tr("Загрузка файлов: через веб-панель", "Upload files from the web panel")) { open(SubScreen.Media) }
        Section.NETWORK -> items += Triple("Wi-Fi", tr("Подключение к сети", "Connect to a network")) { open(SubScreen.Wifi) }
        Section.REMOTE -> {
            items += Triple(
                tr("Пароль веб-панели", "Web panel password"),
                if (Graph.secrets.isPanelPasswordSet) tr("задан", "set") else tr("не задан: панель не откроется", "not set: the panel will not open"),
            ) { SecretDialog.show(SecretDialog.Kind.PANEL_PASSWORD) }
            val s = Graph.state.current
            items += Triple(tr("Адрес панели", "Panel address"), "https://${s.ip.ifBlank { "?" }}:${cfg.int("remote.panel.port")}") {}
        }
        Section.MQTT -> {
            items += Triple(tr("Пароль брокера", "Broker password"), if (Graph.secrets.mqttPassword != null) tr("задан", "set") else tr("не задан", "not set")) {
                SecretDialog.show(SecretDialog.Kind.MQTT_PASSWORD)
            }
            items += Triple(tr("Проверить подключение", "Test connection"), MqttTest.result) { MqttTest.run(cfg) }
        }
        Section.UPDATES -> {
            items += Triple(tr("Проверить обновление сейчас", "Check for an update now"), update.lastResult.ifBlank { null }) {
                Graph.io.launch { Graph.updater.checkNow() }
            }
            if (Graph.updater.hasDownloaded()) items += Triple(tr("Установить загруженное обновление", "Install the downloaded update"), null) { Graph.updater.installDownloaded() }
        }
        Section.DEVICE -> {
            items += Triple(tr("Экспорт и импорт конфигурации", "Export and import configuration"), null) { open(SubScreen.Config) }
            items += Triple(tr("Повторить мастер настройки", "Run the setup wizard again"), null) { Graph.controller.startWizard() }
            items += Triple(tr("Перезапустить киоск", "Restart the kiosk"), null) { Graph.restartApp("admin") }
            if (Graph.lockdown.isDeviceOwner) {
                items += Triple(tr("Перезагрузить планшет", "Reboot the tablet"), null) { Confirm.ask(tr("Перезагрузить планшет?", "Reboot the tablet?")) { Graph.lockdown.reboot() } }
                items += Triple(tr("Снять управление устройством", "Remove device management"),
                    tr("Снимает все ограничения и статус владельца устройства", "Removes every restriction and the device owner status")) {
                    PinConfirm.ask(tr("Все запреты будут сняты, планшет перестанет быть киоском. Вернуть полный режим можно только сбросом планшета.",
                        "All restrictions will be removed and the tablet stops being a kiosk. Full mode can only be restored by a factory reset.")) {
                        Graph.lockdown.removeDeviceOwner(activity)
                    }
                }
            }
            items += Triple(tr("Сбросить настройки к исходным", "Reset settings to defaults"), tr("Плитки, имя и язык сохраняются", "Tiles, name and language are kept")) {
                PinConfirm.ask(tr("Все настройки, кроме плиток, имени и языка, вернутся к исходным.", "All settings except tiles, name and language will return to defaults.")) {
                    Graph.config.resetToDefaults(Source.DEVICE)
                }
            }
        }
        else -> Unit
    }
    if (items.isEmpty()) return
    SectionCard {
        items.forEachIndexed { i, (title, subtitle, action) ->
            ActionRow(title, subtitle, action)
            if (i < items.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
    Spacer(Modifier.height(16.dp))
    PinChange.Dialog()
    SecretDialog.Dialog()
    Confirm.Dialog()
    PinConfirm.Dialog()
}


@Suppress("unused")
private val shape = RoundedCornerShape(12.dp)
