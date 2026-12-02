package app.tabletkiosk.state

import app.tabletkiosk.Graph
import app.tabletkiosk.core.Text
import app.tabletkiosk.core.formatBytes
import app.tabletkiosk.core.formatDuration
import app.tabletkiosk.core.isoTime
import app.tabletkiosk.core.jsonOf
import app.tabletkiosk.core.shortTime
import app.tabletkiosk.core.tr
import app.tabletkiosk.lockdown.CapState
import app.tabletkiosk.remote.MqttStatus
import app.tabletkiosk.remote.WebServer
import kotlinx.serialization.json.JsonObject

data class StatusRow(val id: String, val title: String, val value: String, val state: CapState, val fixable: Boolean = false)

data class StatusBlock(val title: Text, val rows: List<StatusRow>)

/** Status screen contents (spec 15.1), shared by the tablet, the web panel and REST. */
object StatusReport {

    /** One line per site tile: does it open from the tablet (TileHealth), checked every 5 minutes. */
    private fun siteRows(c: app.tabletkiosk.config.Config): List<StatusRow> {
        val results = app.tabletkiosk.browser.TileHealth.results.value
        return c.tiles.filter { it.isSite }.map { t ->
            val r = results[t.id]?.takeIf { it.url == t.url }
            val name = t.title.ifBlank { app.tabletkiosk.browser.UrlRules.hostOf(t.url) ?: t.url }
            StatusRow(
                "tile:${t.id}", tr("Сайт «$name»", "Site \"$name\""),
                when {
                    r == null -> tr("проверяется…", "checking…")
                    r.ok -> tr("открывается · ${shortTime(r.at)}", "opens · ${shortTime(r.at)}")
                    else -> "${r.reason} · ${t.url}"
                },
                if (r == null || r.ok) CapState.OK else CapState.PROBLEM,
            )
        }
    }

    fun blocks(): List<StatusBlock> {
        val c = Graph.config.current
        val s = Graph.state.current
        val ui = Graph.controller.state
        val br = Graph.browser.state.value
        val sys = Graph.state.systemInfo()
        val now = System.currentTimeMillis()
        val ok = CapState.OK
        val warn = CapState.WARN
        val bad = CapState.PROBLEM

        val kiosk = StatusBlock(
            Text("Киоск", "Kiosk"),
            listOf(
                StatusRow("mode", tr("Режим", "Mode"), if (Graph.lockdown.isDeviceOwner) tr("полный", "full") else tr("облегчённый", "light"),
                    if (Graph.lockdown.isDeviceOwner) ok else warn),
                StatusRow("locked", tr("Заблокирован", "Locked"), if (ui.unlocked) tr("нет, администратор вышел", "no, administrator left") else tr("да", "yes"),
                    if (ui.unlocked) warn else ok),
                StatusRow("surface", tr("На экране", "On screen"), when (ui.surface) {
                    app.tabletkiosk.ui.Surface.HOME -> tr("домашний экран", "home screen")
                    app.tabletkiosk.ui.Surface.SITE -> tr("сайт", "site")
                    app.tabletkiosk.ui.Surface.APP -> tr("приложение", "app") + " " + s.foregroundPackage
                }, ok),
                // What the visitor sees now; whether each site opens is the per-tile lines under "Network".
                StatusRow("url", tr("Открыт адрес", "Open address"),
                    if (ui.surface != app.tabletkiosk.ui.Surface.SITE) "—"
                    else Graph.redactUrl(br.url).ifBlank { "—" } + (br.error?.let { tr(" · не загрузился (${it.code})", " · did not load (${it.code})") } ?: ""),
                    if (ui.surface == app.tabletkiosk.ui.Surface.SITE && br.error != null) warn else ok),
                StatusRow("uptime", tr("Работает", "Running for"), formatDuration(now - s.appStartedAt), ok),
                StatusRow("safe", tr("Безопасная конфигурация", "Safe configuration"), if (ui.safeMode) tr("включена после сбоев", "on after crashes") else tr("нет", "no"),
                    if (ui.safeMode) bad else ok),
            ),
        )

        val protection = StatusBlock(
            Text("Защита и разрешения", "Protection and permissions"),
            Graph.lockdown.capabilities(c).map {
                StatusRow(it.id, it.title.get(), it.detail?.get() ?: when (it.state) {
                    CapState.OK -> tr("в порядке", "OK")
                    CapState.NOT_AVAILABLE -> tr("недоступно", "not available")
                    else -> tr("внимание", "attention")
                }, it.state, it.fixable)
            },
        )

        val network = StatusBlock(
            Text("Сеть", "Network"),
            listOf(
                StatusRow("net", tr("Подключение", "Connection"), if (s.online) "${s.transport}${if (s.wifiSsid.isNotBlank()) " · ${s.wifiSsid}" else ""}" else tr("нет сети", "offline"),
                    if (s.online) ok else bad),
                StatusRow("rssi", tr("Сигнал Wi-Fi", "Wi-Fi signal"), if (s.wifiRssi != 0) "${s.wifiRssi} dBm" else "—", if (s.wifiRssi < -80 && s.wifiRssi != 0) warn else ok),
                StatusRow("ip", "IP", s.ip.ifBlank { "—" }, ok),
            ) + siteRows(c) + listOf(
                StatusRow("lastOffline", tr("Последний обрыв", "Last outage"), if (s.lastOfflineAt > 0) shortTime(s.lastOfflineAt) else "—", ok),
            ),
        )

        val power = StatusBlock(
            Text("Питание и экран", "Power and screen"),
            listOf(
                StatusRow("battery", tr("Заряд", "Battery"), "${s.batteryPercent}%" + if (s.plugged) tr(", заряжается", ", charging") else "",
                    when {
                        s.batteryPercent <= c.int("power.criticalPercent") && !s.plugged -> bad
                        s.batteryPercent <= c.int("power.lowPercent") && !s.plugged -> warn
                        else -> ok
                    }),
                StatusRow("temp", tr("Температура батареи", "Battery temperature"), "%.1f °C".format(s.batteryTempC), if (s.batteryTempC > 45) warn else ok),
                StatusRow("screen", tr("Экран", "Screen"), (if (s.screenOn) tr("включён", "on") else tr("погашен", "off")) +
                    (if (ui.screensaver) tr(", заставка", ", screensaver") else ""), ok),
                StatusRow("brightness", tr("Яркость", "Brightness"), "${c.power("screen.brightness", s.plugged)}%", ok),
                StatusRow("timeouts", tr("Простой → заставка → сон", "Idle → screensaver → sleep"),
                    "${c.int("idle.timeoutSec")} c · ${c.power("screensaver.afterSec", s.plugged)} c · " +
                        c.power("screen.offAfterSec", s.plugged).let { if (it == 0) tr("никогда", "never") else "$it c" }, ok),
            ),
        )

        val memory = StatusBlock(
            Text("Память", "Storage and memory"),
            listOf(
                StatusRow("storage", tr("Свободно на накопителе", "Free storage"), "${formatBytes(s.freeStorageBytes)} / ${formatBytes(s.totalStorageBytes)}",
                    if (s.freeStorageBytes < c.int("alerts.lowStorageMb") * 1048576L) bad else ok),
                StatusRow("appMem", tr("Память приложения", "App memory"), formatBytes(s.appMemoryBytes), ok),
                StatusRow("media", tr("Медиафайлы", "Media files"), formatBytes(Graph.media.totalBytes()), ok),
                StatusRow("log", tr("Журнал", "Log"), "${Graph.log.count()} · ${formatBytes(Graph.log.sizeBytes())}", ok),
            ),
        )

        val mq = Graph.mqtt.info.value
        val remote = StatusBlock(
            Text("Удалённый доступ", "Remote access"),
            listOf(
                StatusRow("remote", tr("Удалённый доступ", "Remote access"), if (c.bool("remote.enabled")) tr("включён", "on") else tr("выключен", "off"), ok),
                StatusRow("panel", tr("Веб-панель", "Web panel"),
                    when {
                        !c.bool("remote.enabled") || !c.bool("remote.panel.enabled") -> tr("выключена", "off")
                        !Graph.secrets.isPanelPasswordSet -> tr("пароль не задан: панель не откроется", "no password: the panel will not open")
                        Graph.server.running -> "https://${s.ip.ifBlank { "?" }}:${Graph.server.port}"
                        Graph.server.lastError.isNotBlank() -> tr("ошибка: ", "error: ") + Graph.server.lastError
                        else -> tr("не запущена (сон)", "not running (asleep)")
                    },
                    if (c.bool("remote.panel.enabled") && c.bool("remote.enabled") && !Graph.secrets.isPanelPasswordSet) warn else ok),
                StatusRow("fingerprint", tr("Отпечаток сертификата", "Certificate fingerprint"),
                    if (c.bool("remote.enabled") && c.bool("remote.panel.enabled")) Graph.server.fingerprint().take(47) + "…" else "—", ok),
                StatusRow("mqtt", "MQTT / Home Assistant", when (mq.status) {
                    MqttStatus.DISABLED -> tr("выключено", "off")
                    MqttStatus.CONNECTING -> tr("подключается…", "connecting…")
                    MqttStatus.CONNECTED -> tr("подключено ", "connected ") + mq.detail
                    MqttStatus.SLEEPING -> tr("отключено на время сна", "disconnected while asleep")
                    MqttStatus.ERROR -> tr("ошибка: ", "error: ") + when (mq.detail) {
                        "auth" -> tr("неверный логин или пароль", "wrong username or password")
                        "unreachable" -> tr("брокер недоступен", "broker unreachable")
                        else -> mq.detail
                    }
                }, if (mq.status == MqttStatus.ERROR) bad else ok),
                StatusRow("tokens", tr("Токенов API", "API tokens"), Graph.secrets.tokens().size.toString(), ok),
            ),
        )

        val upd = Graph.updater.state.value
        val updates = StatusBlock(
            Text("Обновления и обслуживание", "Updates and maintenance"),
            listOf(
                StatusRow("version", tr("Версия", "Version"), "${sys.appVersion} (${sys.appVersionCode})", ok),
                StatusRow("lastCheck", tr("Последняя проверка", "Last check"), if (upd.lastCheck > 0) "${shortTime(upd.lastCheck)} · ${upd.lastResult}" else "—",
                    if (upd.lastResult.startsWith("error") || upd.lastResult.startsWith("install failed")) warn else ok),
                StatusRow("available", tr("Доступна версия", "Available version"), upd.availableVersion.ifBlank { "—" } + if (upd.downloaded) tr(" (загружена)", " (downloaded)") else "", ok),
            ) + Graph.maintenance.status().filter { it.enabled && it.periodMs > 0 }.map { t ->
                StatusRow("task:${t.task.name}", t.task.title.get(), tr("последний раз ", "last ") + shortTime(t.lastRun) + if (t.overdue3x) tr(" — сильно просрочено", " — long overdue") else "",
                    if (t.overdue3x) warn else ok)
            },
        )

        val system = StatusBlock(
            Text("Система", "System"),
            listOf(
                StatusRow("model", tr("Модель", "Model"), "${sys.manufacturer} ${sys.model}", ok),
                StatusRow("android", "Android", "${sys.androidVersion} (API ${sys.sdk})", ok),
                StatusRow("patch", tr("Исправления безопасности", "Security patch"), sys.securityPatch, ok),
                StatusRow("webview", "WebView", sys.webViewVersion, ok),
                StatusRow("id", tr("Идентификатор планшета", "Tablet ID"), Graph.deviceId, ok),
                StatusRow("name", tr("Имя", "Name"), Graph.deviceName, ok),
            ),
        )

        val motion = StatusBlock(
            Text("Движение", "Motion"),
            listOf(StatusRow("motion", tr("Детектор", "Detector"), Graph.motion.status.value.text.get(), ok)),
        )

        return listOf(kiosk, protection, network, power, memory, remote, updates, motion, system)
    }

    fun problems(): List<StatusRow> = blocks().flatMap { it.rows }.filter { it.state == CapState.PROBLEM }

    fun build(@Suppress("UNUSED_PARAMETER") server: WebServer? = null): JsonObject {
        val blocks = blocks()
        return jsonOf(
            "device" to Graph.deviceName,
            "deviceId" to Graph.deviceId,
            "time" to isoTime(System.currentTimeMillis()),
            "problems" to blocks.flatMap { it.rows }.count { it.state == CapState.PROBLEM },
            "warnings" to blocks.flatMap { it.rows }.count { it.state == CapState.WARN },
            "state" to Graph.mqtt.stateJson(),
            "blocks" to blocks.map { b ->
                mapOf("title" to b.title.get(), "rows" to b.rows.map { r ->
                    mapOf("id" to r.id, "title" to r.title, "value" to r.value, "state" to r.state.name.lowercase(), "fixable" to r.fixable)
                })
            },
        )
    }
}
