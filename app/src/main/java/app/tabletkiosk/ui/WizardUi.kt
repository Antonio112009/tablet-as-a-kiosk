package app.tabletkiosk.ui

import android.Manifest
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tabletkiosk.Graph
import app.tabletkiosk.browser.TileIcons
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Language
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.Icons
import app.tabletkiosk.config.Config
import app.tabletkiosk.config.Source
import app.tabletkiosk.config.Tile
import app.tabletkiosk.core.randomId
import app.tabletkiosk.core.tr
import app.tabletkiosk.lockdown.CapState
import app.tabletkiosk.log.Level
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private const val STEPS = 8

/** First-run wizard (spec 5.4). Every step is a separate screen with Back and Next. */
@Composable
fun WizardScreen(activity: KioskActivity) {
    var step by remember { mutableIntStateOf(1) }
    val cfg by Graph.config.config.collectAsStateWithLifecycle()
    val pinAlreadySet = remember { Graph.secrets.isPinSet }
    var imported by remember { mutableStateOf(false) }

    fun next() {
        step = when {
            step == 4 && imported -> STEPS // an imported configuration carries its own answers
            else -> (step + 1).coerceAtMost(STEPS)
        }
    }
    fun back() { step = (step - 1).coerceAtLeast(1) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(tr("Настройка киоска", "Kiosk setup"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { step / STEPS.toFloat() }, modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth())
            Spacer(Modifier.height(24.dp))
            Box(Modifier.weight(1f).widthIn(max = 760.dp).fillMaxWidth()) {
                when (step) {
                    1 -> LanguageStep(cfg)
                    2 -> ModeStep(activity)
                    3 -> PinStep(pinAlreadySet) { next() }
                    4 -> ContentStep(cfg) { imported = it; next() }
                    5 -> AudienceStep(cfg)
                    6 -> CheckStep(cfg)
                    7 -> GestureStep(cfg)
                    8 -> FinishStep()
                }
            }
            Row(Modifier.widthIn(max = 760.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if (step > 1) OutlinedButton(onClick = { back() }, modifier = Modifier.height(52.dp)) { Text(tr("Назад", "Back")) } else Spacer(Modifier.width(1.dp))
                when (step) {
                    3 -> if (Graph.secrets.isPinSet) FilledTonalButton(onClick = { next() }, modifier = Modifier.height(52.dp)) { Text(tr("Далее", "Next")) }
                    4 -> FilledTonalButton(onClick = { next() }, enabled = cfg.tiles.isNotEmpty(), modifier = Modifier.height(52.dp)) { Text(tr("Далее", "Next")) }
                    STEPS -> FilledTonalButton(onClick = {
                        Graph.log.log(Level.INFO, "kiosk", "wizard_done", "Setup wizard finished")
                        Graph.controller.finishWizard()
                    }, enabled = Graph.secrets.isPinSet && cfg.tiles.isNotEmpty(), modifier = Modifier.height(52.dp)) { Text(tr("Включить киоск", "Start the kiosk")) }
                    else -> FilledTonalButton(onClick = { next() }, modifier = Modifier.height(52.dp)) { Text(tr("Далее", "Next")) }
                }
            }
        }
    }
}

@Composable
private fun StepTitle(title: String, subtitle: String? = null) {
    Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
    subtitle?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun LanguageStep(cfg: Config) {
    Column {
        StepTitle("Язык / Language")
        for ((code, title) in listOf("ru" to "Русский", "en" to "English")) {
            Row(Modifier.fillMaxWidth().selectable(cfg.language == code) { Graph.config.set("ui.language", code) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(cfg.language == code, { Graph.config.set("ui.language", code) })
                Text(title, fontSize = 20.sp)
            }
        }
    }
}

@Composable
private fun ModeStep(activity: KioskActivity) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }
    val full = Graph.lockdown.isDeviceOwner
    val caps = remember(tick) { Graph.lockdown.capabilities(Graph.config.current) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        if (full) {
            StepTitle(tr("Полный режим", "Full mode"),
                tr("Приложение назначено владельцем устройства. Блокировку держит сама система: шторка, кнопки «Домой» и «Недавние», безопасный режим и сброс закрыты.",
                    "The app is the device owner. The system itself holds the lockdown: shade, Home and Recents, safe mode and factory reset are closed."))
        } else {
            StepTitle(tr("Облегчённый режим", "Light mode"),
                tr("Планшет не сброшен и не настроен через компьютер, поэтому блокировка слабее: шторку и меню кнопки питания закрыть полностью нельзя. Для работы с клиентами рекомендуется полный режим (tools/provision.sh). Выдайте разрешения ниже; каждый шаг можно пропустить.",
                    "The tablet was not reset and provisioned from a computer, so the lockdown is weaker: the shade and the power menu cannot be fully closed. Full mode is recommended for customers (tools/provision.sh). Grant the permissions below; every step can be skipped."))
        }
        for (c in caps.filter { it.id in setOf("home", "watch", "overlay", "battery", "perm:camera", "perm:mic", "perm:writeSettings") }) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Dot(c.state)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.title.get())
                    c.detail?.let { Text(it.get(), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (c.fixable) TextButton(onClick = { fix(activity, c.id) }) { Text(if (c.state == CapState.OK) "" else tr("Настроить", "Set up")) }
            }
        }
        if (!full) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = {
                activity.requestRuntimePermissions(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
            }) { Text(tr("Выдать камеру и микрофон", "Grant camera and microphone")) }
        }
    }
}

@Composable
private fun PinStep(alreadySet: Boolean, onDone: () -> Unit) {
    var changing by remember { mutableStateOf(!alreadySet) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        StepTitle(tr("PIN администратора", "Administrator PIN"),
            tr("Нужен, чтобы выйти из киоска. Запишите его: забытый PIN сбрасывается только через веб-панель или компьютер.",
                "Needed to leave the kiosk. Write it down: a forgotten PIN can only be reset from the web panel or a computer."))
        if (!changing) {
            Text(tr("PIN уже задан", "The PIN is already set"))
            TextButton(onClick = { changing = true }) { Text(tr("Задать новый", "Set a new one")) }
        } else {
            Box(Modifier.background(Color(0xFF101418), RoundedCornerShape(24.dp)).padding(12.dp)) {
                PinSetup(tr("Придумайте PIN", "Choose a PIN"), onDone = { pin ->
                    Graph.secrets.setPin(pin)
                    Graph.log.log(Level.WARNING, "security", "pin_set", "PIN set in the setup wizard")
                    changing = false
                    onDone()
                }, onCancel = null)
            }
        }
    }
}

@Composable
private fun ContentStep(cfg: Config, onImported: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    var importUrl by remember { mutableStateOf("https://") }
    var importing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var site by remember { mutableStateOf<Tile?>(null) }
    val scope = rememberCoroutineScope()
    val tiles = cfg.tiles

    fun save(list: List<Tile>) {
        val r = Graph.config.update(mapOf("tiles" to Config.tilesJson(list)) + TileIcons.settingsFor(list, Graph.config.current), Source.DEVICE)
        if (r.ok) TileIcons.cleanup(ctx, list)
        message = if (r.ok) null else r.errors.values.first()
    }

    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column { // keeps the title's own spacing
            StepTitle(tr("Что показывать", "What to show"),
                tr("Одна плитка откроется сразу на весь экран, из нескольких посетитель выберет сам.", "A single tile opens full screen; with several, the visitor chooses."))
        }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AddButton(Icons.Default.Language, tr("Добавить сайт", "Add a website"), tr("Адрес в интернете", "A web address"), Modifier.weight(1f)) { site = Tile(randomId(), "site", url = "https://") }
            AddButton(Icons.Default.Apps, tr("Добавить приложение", "Add an app"), tr("Установленное на планшете", "Installed on this tablet"), Modifier.weight(1f)) { picking = true }
        }
        tiles.forEachIndexed { i, t ->
            TileCard(
                t, first = i == 0, last = i == tiles.lastIndex, single = tiles.size == 1,
                onUp = { save(tiles.toMutableList().apply { add(i - 1, removeAt(i)) }) },
                onDown = { save(tiles.toMutableList().apply { add(i + 1, removeAt(i)) }) },
                onEdit = { site = t }, onDelete = { save(tiles - t) },
            )
        }
        if (!importing) TextButton(onClick = { importing = true }) { Text(tr("У меня есть готовая конфигурация", "I have a ready configuration")) }
        else Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(importUrl, { importUrl = it.trim() }, singleLine = true, label = { Text(tr("Адрес файла конфигурации", "Configuration file address")) }, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = {
                    scope.launch {
                        val text = withContext(Dispatchers.IO) {
                            runCatching {
                                require(importUrl.startsWith("https://"))
                                val c = URL(importUrl).openConnection() as HttpURLConnection
                                c.connectTimeout = 10_000; c.readTimeout = 15_000
                                c.inputStream.bufferedReader().use { it.readText() }
                            }
                        }
                        text.mapCatching { Graph.config.parseImport(it).getOrThrow() }
                            .onSuccess { c ->
                                val r = Graph.config.applyImport(c, Source.IMPORT, confirmedOnDevice = false)
                                message = if (r.ok) tr("Импортировано: ${r.applied.size} параметров", "Imported: ${r.applied.size} settings") else r.errors.values.first()
                                if (r.ok && Graph.config.current.tiles.isNotEmpty()) onImported(true)
                            }
                            .onFailure { message = tr("Ошибка: ", "Error: ") + it.message }
                    }
                }) { Text(tr("Импорт", "Import")) }
            }
        message?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.primary) }
    }
    if (picking) AppPicker(onPick = { e -> save(tiles + Tile(randomId(), "app", title = e.label, packageName = e.packageName)); picking = false }, onDismiss = { picking = false })
    site?.let { t ->
        SiteDialog(t, isNew = tiles.none { it.id == t.id }, onDismiss = { site = null }) { done ->
            save(if (tiles.any { it.id == done.id }) tiles.map { if (it.id == done.id) done else it } else tiles + done)
            site = null
        }
    }
}

/**
 * Who uses the tablet decides whether the kiosk "starts over" after a pause. For visitors it must:
 * the next person should not see what the previous one typed. On a personal dashboard (Home Assistant
 * on a wall) the same reset signs the owner out every couple of minutes, so it is turned off.
 */
@Composable
private fun AudienceStep(cfg: Config) {
    val visitors = cfg.bool("idle.enabled")
    Column(Modifier.verticalScroll(rememberScrollState())) {
        StepTitle(tr("Кто пользуется планшетом", "Who uses the tablet"),
            tr("От этого зависит, стирает ли киоск вход на сайтах после паузы. Изменить можно позже: Настройки → Посетители и сеанс.",
                "This decides whether the kiosk erases sign-ins after a pause. You can change it later in Settings → Visitors and session."))
        AudienceOption(
            selected = visitors, icon = Icons.Default.Groups,
            title = tr("Посетители", "Visitors"),
            text = tr("После пары минут без касаний киоск начинает заново: стирает введённое и вход на сайтах, чтобы следующий человек не увидел чужое.",
                "After a couple of minutes without a touch the kiosk starts over: it erases what was typed and any sign-ins, so the next person sees nothing of the previous one."),
        ) { Graph.config.set("idle.enabled", true) }
        Spacer(Modifier.height(12.dp))
        AudienceOption(
            selected = !visitors, icon = Icons.Default.Person,
            title = tr("Только я: своя панель", "Only me: my own dashboard"),
            text = tr("Например, Home Assistant на стене. Вход на сайтах сохраняется, сколько бы планшет ни простоял.",
                "For example Home Assistant on a wall. Sign-ins are kept, however long the tablet sits idle."),
        ) { Graph.config.set("idle.enabled", false) }
    }
}

@Composable
private fun AudienceOption(selected: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).selectable(selected, onClick = onClick),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            RadioButton(selected, onClick)
        }
    }
}

@Composable
private fun CheckStep(cfg: Config) {
    val results = remember { mutableStateListOf<Pair<String, Boolean?>>() }
    LaunchedEffect(Unit) {
        results.clear()
        val s = Graph.state.current
        results += tr("Сеть", "Network") to s.online
        val site = cfg.tiles.firstOrNull { it.isSite }
        if (site != null) {
            results += tr("Сайт открывается", "The site opens") to null
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val c = URL(site.url).openConnection() as HttpURLConnection
                    c.connectTimeout = 10_000; c.readTimeout = 10_000; c.instanceFollowRedirects = true
                    val code = c.responseCode; c.disconnect(); code in 200..399
                }.getOrDefault(false)
            }
            results[results.lastIndex] = tr("Сайт открывается", "The site opens") to ok
        }
        for (t in cfg.tiles.filter { it.isApp }) {
            val installed = runCatching { Graph.app.packageManager.getApplicationInfo(t.packageName, 0) }.isSuccess
            results += tr("Приложение ${t.title}", "App ${t.title}") to installed
        }
        if (cfg.bool("browser.cameraEnabled")) {
            results += tr("Камера доступна", "Camera available") to
                (Graph.app.checkSelfPermission(Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        }
    }
    Column {
        StepTitle(tr("Проверка", "Check"))
        results.forEach { (title, ok) ->
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Dot(when (ok) { true -> CapState.OK; false -> CapState.PROBLEM; null -> CapState.NOT_AVAILABLE })
                Spacer(Modifier.width(12.dp))
                Text(title + if (ok == null) "…" else "", fontSize = 18.sp)
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun GestureStep(cfg: Config) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var status by remember { mutableStateOf(tr("Попробуйте жест на этой области", "Try the gesture on this area")) }
    var ok by remember { mutableStateOf(false) }
    val density = LocalDensity.current.density
    val detector = remember { ExitGestureDetector { ok = true; status = tr("Получилось! Запомните этот жест.", "Done! Remember this gesture.") } }
    detector.onProgress = { kind, n, of ->
        if (!ok) status = when (kind) {
            GestureKind.TAPS -> tr("Касаний: $n из $of", "Taps: $n of $of")
            GestureKind.HOLD -> tr("Держите…", "Keep holding…")
            GestureKind.SWIPES -> tr("Смахиваний: $n из $of", "Swipes: $n of $of")
        }
    }
    Column(Modifier.fillMaxSize()) {
        StepTitle(tr("Жест выхода", "Exit gesture"),
            tr("${cfg.int("exit.taps.count")} быстрых касаний в левом верхнем углу или удержание ${cfg.int("exit.hold.seconds")} с в правом нижнем. Изменить можно в настройках «Выход и PIN».",
                "${cfg.int("exit.taps.count")} quick taps in the top-left corner or a ${cfg.int("exit.hold.seconds")} s hold in the bottom-right. Change it in \"Exit and PIN\" settings."))
        Box(
            Modifier.fillMaxWidth().weight(1f).background(if (ok) Color(0x332E7D32) else Color(0x22808080), RoundedCornerShape(16.dp))
                .onSizeChanged { size = it }
                .pointerInteropFilter { ev -> detector.onTouch(ev, size.width, size.height, density, cfg); true },
            contentAlignment = Alignment.Center,
        ) {
            Text(status, fontSize = 20.sp)
            Box(Modifier.align(Alignment.TopStart).size(cfg.int("exit.zoneSizeDp").dp).background(Color(0x223B6FD4)))
            Box(Modifier.align(Alignment.BottomEnd).size(cfg.int("exit.zoneSizeDp").dp).background(Color(0x223B6FD4)))
        }
    }
}

@Composable
private fun FinishStep() {
    Column {
        StepTitle(tr("Всё готово", "All set"),
            tr("После нажатия «Включить киоск» планшет покажет выбранный контент. Настройки откроются жестом и PIN-кодом.",
                "After \"Start the kiosk\" the tablet shows the chosen content. Settings open with the gesture and the PIN."))
        if (!Graph.secrets.isPinSet) Text(tr("Не задан PIN: вернитесь на шаг 3.", "No PIN set: go back to step 3."), color = MaterialTheme.colorScheme.error)
        if (Graph.config.current.tiles.isEmpty()) Text(tr("Не выбран контент: вернитесь на шаг 4.", "No content chosen: go back to step 4."), color = MaterialTheme.colorScheme.error)
    }
}
