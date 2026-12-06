package app.tabletkiosk.config

import app.tabletkiosk.core.Text
import app.tabletkiosk.core.asBool
import app.tabletkiosk.core.asInt
import app.tabletkiosk.core.asStr
import app.tabletkiosk.core.parseWindow
import app.tabletkiosk.core.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** Whether a setting may be changed over MQTT / Home Assistant (spec 13.4, appendix A). */
enum class Ha { YES, NO, NEVER }

enum class Section(val title: Text, val icon: String) {
    CONTENT(Text("Контент", "Content"), "content"),
    BROWSER(Text("Браузер", "Browser"), "browser"),
    SESSION(Text("Сеанс", "Session"), "session"),
    BRIDGE(Text("Мост", "Bridge"), "bridge"),
    LOCKDOWN(Text("Блокировка", "Lockdown"), "lock"),
    EXIT(Text("Выход и PIN", "Exit and PIN"), "exit"),
    SCREEN(Text("Экран и питание", "Screen and power"), "screen"),
    SCREENSAVER(Text("Заставка", "Screensaver"), "screensaver"),
    MOTION(Text("Движение", "Motion"), "motion"),
    NETWORK(Text("Сеть", "Network"), "network"),
    REMOTE(Text("Удалённый доступ", "Remote access"), "remote"),
    MQTT(Text("Home Assistant", "Home Assistant"), "mqtt"),
    ALERTS(Text("Оповещения", "Alerts"), "alerts"),
    UPDATES(Text("Обновления", "Updates"), "updates"),
    MAINTENANCE(Text("Обслуживание", "Maintenance"), "maintenance"),
    LOG(Text("Журнал", "Log"), "log"),
    LOOK(Text("Вид", "Appearance"), "look"),
    DEVICE(Text("О планшете", "This tablet"), "device"),
}

sealed interface SType {
    data object Bool : SType
    /** [zeroMeans]: 0 is allowed outside the range and means "off"/"never". */
    data class IntR(val min: Int, val max: Int, val zeroMeans: Text? = null, val unit: Text? = null) : SType
    data class Str(val maxLen: Int = 2000, val multiline: Boolean = false) : SType
    data class Choice(val values: List<Pair<String, Text>>) : SType
    data object StrList : SType
    data object Url : SType
    data object Color : SType
    data object TimeWindow : SType
    /** Structured value edited by a dedicated screen (tiles, playlists, periods). */
    data object Structured : SType
}

data class SettingDef(
    val key: String,
    val type: SType,
    val default: JsonElement,
    val section: Section,
    val title: Text,
    val description: Text?,
    val fullModeOnly: Boolean,
    val lightModeOnly: Boolean,
    val basic: Boolean,
    val ha: Ha,
) {
    /** Returns a human-readable problem, or null if [value] is acceptable for this setting. */
    fun validate(value: JsonElement): String? = when (val t = type) {
        SType.Bool -> if (value.asBool() == null) tr("нужно да или нет", "must be true or false") else null
        is SType.IntR -> {
            val v = value.asInt()
            when {
                v == null -> tr("нужно целое число", "must be an integer")
                v == 0 && t.zeroMeans != null -> null
                v < t.min || v > t.max -> tr("допустимо от ${t.min} до ${t.max}", "allowed range ${t.min}–${t.max}")
                else -> null
            }
        }
        is SType.Str -> {
            val v = value.asStr()
            when {
                v == null -> tr("нужна строка", "must be a string")
                v.length > t.maxLen -> tr("не длиннее ${t.maxLen} знаков", "at most ${t.maxLen} characters")
                else -> null
            }
        }
        is SType.Choice -> {
            val v = value.asStr()
            if (v == null || t.values.none { it.first == v }) {
                tr("допустимо: ", "allowed: ") + t.values.joinToString(", ") { it.first }
            } else null
        }
        SType.StrList -> if (value !is JsonArray || value.any { it.asStr() == null }) tr("нужен список строк", "must be a list of strings") else null
        SType.Url -> {
            val v = value.asStr()
            when {
                v == null -> tr("нужен адрес", "must be an address")
                v.isEmpty() -> null
                !(v.startsWith("https://") || v.startsWith("http://")) -> tr("адрес должен начинаться с https://", "address must start with https://")
                else -> null
            }
        }
        SType.Color -> if (value.asStr()?.matches(Regex("^#[0-9A-Fa-f]{6}$")) != true) tr("цвет в виде #RRGGBB", "colour as #RRGGBB") else null
        SType.TimeWindow -> if (value.asStr()?.let { parseWindow(it) } == null) tr("время в виде 02:00-05:00", "time as 02:00-05:00") else null
        SType.Structured -> null
    }

    /** Converts loosely typed input (e.g. "on", "15") to the canonical JSON form. */
    fun normalize(value: JsonElement): JsonElement = when (type) {
        SType.Bool -> value.asBool()?.let { JsonPrimitive(it) } ?: value
        is SType.IntR -> value.asInt()?.let { JsonPrimitive(it) } ?: value
        is SType.Str, is SType.Choice, SType.Url, SType.Color, SType.TimeWindow ->
            value.asStr()?.let { JsonPrimitive(it.trim().takeIf { _ -> type !is SType.Str } ?: it) } ?: value
        else -> value
    }
}

private class RegistryBuilder {
    val list = mutableListOf<SettingDef>()
    var section: Section = Section.CONTENT

    fun add(
        key: String,
        type: SType,
        default: Any,
        ru: String,
        en: String,
        dRu: String? = null,
        dEn: String? = null,
        full: Boolean = false,
        lightOnly: Boolean = false,
        basic: Boolean = false,
        ha: Ha = Ha.NO,
    ) {
        val def: JsonElement = when (default) {
            is JsonElement -> default
            is Boolean -> JsonPrimitive(default)
            is Number -> JsonPrimitive(default)
            is String -> JsonPrimitive(default)
            is List<*> -> JsonArray(default.map { JsonPrimitive(it.toString()) })
            else -> error("unsupported default for $key")
        }
        list += SettingDef(
            key, type, def, section, Text(ru, en),
            if (dRu != null && dEn != null) Text(dRu, dEn) else null,
            full, lightOnly, basic, ha,
        )
    }

    /** Adds the ".plugged" and ".battery" pair used for power-dependent values (appendix A). */
    fun pair(key: String, type: SType, plugged: Any, battery: Any, ru: String, en: String, basic: Boolean = false, ha: Ha = Ha.NO, full: Boolean = false) {
        add("$key.plugged", type, plugged, "$ru (от сети)", "$en (on charger)", basic = basic, ha = ha, full = full)
        add("$key.battery", type, battery, "$ru (от батареи)", "$en (on battery)", basic = basic, ha = ha, full = full)
    }
}

private fun choice(vararg v: Pair<String, Text>) = SType.Choice(v.toList())
private fun t(ru: String, en: String) = Text(ru, en)
private val SECONDS = t("с", "s")
private val MINUTES = t("мин", "min")
private val PERCENT = t("%", "%")

object Settings {
    val all: List<SettingDef>
    val byKey: Map<String, SettingDef>

    val corners = choice(
        "topLeft" to t("левый верхний", "top left"),
        "topRight" to t("правый верхний", "top right"),
        "bottomLeft" to t("левый нижний", "bottom left"),
        "bottomRight" to t("правый нижний", "bottom right"),
    )

    init {
        val b = RegistryBuilder()
        with(b) {
            // A.1 Tablet and appearance
            section = Section.DEVICE
            add("device.name", SType.Str(40), "", "Имя планшета", "Tablet name",
                "Показывается в веб-панели, журнале и Home Assistant", "Shown in the web panel, log and Home Assistant", basic = true)
            section = Section.LOOK
            add("ui.language", choice("ru" to t("Русский", "Russian"), "en" to t("Английский", "English")), "ru",
                "Язык интерфейса", "Interface language", basic = true)
            add("ui.theme", choice("system" to t("как в системе", "system"), "light" to t("светлая", "light"), "dark" to t("тёмная", "dark")),
                "system", "Тема", "Theme")
            add("ui.accentColor", SType.Color, "#3B6FD4", "Акцентный цвет", "Accent colour")
            add("ui.text.offline", SType.Str(200), "", "Текст «Нет связи»", "\"No connection\" text",
                "Пусто: стандартный текст", "Empty: built-in text")
            add("ui.text.unavailable", SType.Str(200), "", "Текст «Сервис недоступен»", "\"Service unavailable\" text",
                "Пусто: стандартный текст", "Empty: built-in text")
            add("ui.text.stillHere", SType.Str(200), "", "Текст «Вы ещё здесь?»", "\"Are you still there?\" text",
                "Пусто: стандартный текст", "Empty: built-in text")
            add("ui.text.blocked", SType.Str(200), "", "Текст «Страница недоступна»", "\"Page not available\" text",
                "Пусто: стандартный текст", "Empty: built-in text")
            add("ui.text.maintenance", SType.Str(200), "", "Текст «Идёт обслуживание»", "\"Maintenance\" text",
                "Пусто: стандартный текст", "Empty: built-in text")

            // A.2 Content
            section = Section.CONTENT
            add("tiles", SType.Structured, JsonArray(emptyList()), "Плитки", "Tiles",
                "Сайты и приложения на домашнем экране", "Sites and apps on the home screen", basic = true, ha = Ha.NEVER)
            add("home.autoOpenSingleTile", SType.Bool, true, "Открывать единственную плитку сразу", "Open a single tile directly")
            add("home.title", SType.Str(80), "", "Заголовок домашнего экрана", "Home screen title", basic = true)
            add("home.background", SType.Color, "#101418", "Фон домашнего экрана", "Home screen background")
            add("home.tileSize", choice("large" to t("крупные", "large"), "medium" to t("средние", "medium")), "large",
                "Размер плиток", "Tile size")
            add("home.showClock", SType.Bool, false, "Часы на домашнем экране", "Clock on home screen", ha = Ha.YES)
            add("home.showBattery", SType.Bool, false, "Заряд на домашнем экране", "Battery on home screen", ha = Ha.YES)

            // A.3 Browser
            section = Section.BROWSER
            add("browser.allowedUrls", SType.StrList, emptyList<String>(), "Разрешённые адреса", "Allowed addresses",
                "Например shop.example.com, *.example.com, example.com/menu/*. Сайты из плиток разрешены всегда, их сюда добавлять не нужно",
                "E.g. shop.example.com, *.example.com, example.com/menu/*. Sites from the tiles are always allowed; no need to add them",
                basic = true, ha = Ha.NEVER)
            add("browser.strictFrames", SType.Bool, false, "Список адресов и для вложенных окон", "Apply the list to frames too",
                ha = Ha.NEVER)
            add("browser.showBlockedMessage", SType.Bool, true, "Сообщать о заблокированном переходе", "Show a message on blocked navigation")
            add("browser.allowHttpLan", SType.Bool, false, "Разрешить HTTP в локальной сети", "Allow plain HTTP on the local network",
                ha = Ha.NEVER)
            add("browser.zoomPercent", SType.IntR(50, 300, unit = PERCENT), 100, "Масштаб страницы", "Page zoom", basic = true, ha = Ha.YES)
            add("browser.pinchZoom", SType.Bool, false, "Масштаб щипком", "Pinch to zoom")
            add("browser.textSelection", SType.Bool, false, "Выделение текста и долгое нажатие", "Text selection and long press")
            add("browser.pullToRefresh", SType.Bool, false, "Обновление свайпом вниз", "Pull to refresh")
            add("browser.mediaAutoplay", SType.Bool, true, "Автовоспроизведение видео и звука", "Autoplay video and audio")
            add("browser.thirdPartyCookies", SType.Bool, false, "Сторонние cookies", "Third-party cookies")
            add("browser.userAgentSuffix", SType.Str(80), "TabletKiosk", "Суффикс User-Agent", "User-Agent suffix")
            add("browser.keyboardSuggestions", SType.Bool, false, "Подсказки клавиатуры", "Keyboard suggestions", full = true)
            add("browser.cameraEnabled", SType.Bool, false, "Камера для сайта", "Camera for the site", basic = true, ha = Ha.NEVER)
            add("browser.microphoneEnabled", SType.Bool, false, "Микрофон для сайта", "Microphone for the site", basic = true, ha = Ha.NEVER)
            add("browser.mediaOrigins", SType.StrList, emptyList<String>(), "Адреса с доступом к камере и микрофону",
                "Addresses allowed camera and microphone", "Пусто: сайты из плиток", "Empty: the sites from the tiles",
                basic = true, ha = Ha.NEVER)
            add("browser.photoCapture", SType.Bool, false, "Снимок камерой в формах", "Camera photo in upload forms")
            add("browser.loadTimeoutSec", SType.IntR(10, 120, unit = SECONDS), 30, "Тайм-аут загрузки", "Load timeout")
            add("browser.hangCheck", SType.Bool, false, "Проверять зависание страницы", "Detect a hung page",
                "Нужен мост на странице", "Requires the bridge on the page")
            add("browser.reloadEveryHours", SType.IntR(6, 168, zeroMeans = t("выключено", "off"), unit = t("ч", "h")), 24,
                "Перезагружать страницу не реже", "Reload the page at least every", ha = Ha.YES)

            // A.4 Session
            section = Section.SESSION
            add("idle.enabled", SType.Bool, true, "Сбрасывать сеанс при простое", "Reset the session when idle",
                "После паузы стирает введённое и вход на сайтах. Выключите для своей панели, например Home Assistant",
                "After a pause it erases what was typed and any sign-ins. Turn it off for your own dashboard, e.g. Home Assistant",
                basic = true, ha = Ha.YES)
            add("idle.timeoutSec", SType.IntR(15, 3600, unit = SECONDS), 120, "Простой до предупреждения", "Idle time before warning",
                basic = true, ha = Ha.YES)
            add("idle.countdownSec", SType.IntR(5, 60, unit = SECONDS), 15, "Обратный отсчёт", "Countdown", basic = true, ha = Ha.YES)
            add("idle.skipOnStartPage", SType.Bool, true, "Не спрашивать на первой странице сайта", "Skip the warning on the site's first page")
            add("idle.pauseDuringMedia", SType.Bool, true, "Пауза, пока идёт видео или работает камера", "Pause while media or camera is active")
            add("idle.resetOnWake", SType.Bool, false, "Сбрасывать при пробуждении экрана", "Reset when the screen wakes", ha = Ha.YES)
            add("idle.clearCookies", SType.Bool, true, "Очищать cookies", "Clear cookies", basic = true)
            add("idle.clearStorage", SType.Bool, true, "Очищать хранилище страницы", "Clear page storage")
            add("idle.clearFormData", SType.Bool, true, "Очищать данные форм", "Clear form data")
            add("idle.clearHistory", SType.Bool, true, "Очищать историю переходов", "Clear navigation history")
            add("idle.clearFileCache", SType.Bool, false, "Очищать кеш файлов", "Clear file cache")
            add("idle.closeAppOnReset", SType.Bool, true, "Закрывать приложение при сбросе", "Close the app on reset")

            // A.5 Bridge
            section = Section.BRIDGE
            add("bridge.enabled", SType.Bool, false, "Мост для страницы", "Page bridge",
                "Объект window.kiosk для управления планшетом со страницы", "window.kiosk object to control the tablet from the page",
                ha = Ha.NEVER)
            add("bridge.origins", SType.StrList, emptyList<String>(), "Адреса с доступом к мосту", "Addresses allowed the bridge",
                "Например https://shop.example.com", "E.g. https://shop.example.com", ha = Ha.NEVER)
            add("bridge.groups.info", SType.Bool, true, "Мост: сведения", "Bridge: info", ha = Ha.NEVER)
            add("bridge.groups.session", SType.Bool, true, "Мост: сеанс", "Bridge: session", ha = Ha.NEVER)
            add("bridge.groups.screen", SType.Bool, false, "Мост: экран", "Bridge: screen", ha = Ha.NEVER)
            add("bridge.groups.sound", SType.Bool, false, "Мост: звук", "Bridge: sound", ha = Ha.NEVER)
            add("bridge.groups.log", SType.Bool, true, "Мост: журнал", "Bridge: log", ha = Ha.NEVER)
            add("bridge.groups.tiles", SType.Bool, true, "Мост: плитки", "Bridge: tiles", ha = Ha.NEVER)
            add("bridge.soundOrigins", SType.StrList, emptyList<String>(), "Адреса звуков для моста", "Sound addresses for the bridge",
                ha = Ha.NEVER)

            // A.6 Lockdown
            section = Section.LOCKDOWN
            add("lockdown.showPowerMenu", SType.Bool, false, "Меню кнопки питания", "Power button menu", full = true, ha = Ha.NEVER)
            add("lockdown.blockSafeBoot", SType.Bool, true, "Запретить безопасный режим", "Block safe mode", full = true, ha = Ha.NEVER)
            add("lockdown.blockFactoryReset", SType.Bool, true, "Запретить сброс из настроек", "Block factory reset", full = true, ha = Ha.NEVER)
            add("lockdown.blockUsbTransfer", SType.Bool, true, "Запретить передачу файлов по USB", "Block USB file transfer", full = true, ha = Ha.NEVER)
            add("lockdown.blockExternalMedia", SType.Bool, true, "Запретить флешки и карты", "Block external media", full = true, ha = Ha.NEVER)
            add("lockdown.blockAddUsers", SType.Bool, true, "Запретить новых пользователей", "Block adding users", full = true, ha = Ha.NEVER)
            add("lockdown.blockDebugging", SType.Bool, false, "Запретить отладку по USB", "Block USB debugging",
                "Без отладки забытый PIN можно сбросить только через веб-панель или сбросом планшета",
                "Without debugging a forgotten PIN can only be reset from the web panel or by a factory reset",
                full = true, ha = Ha.NEVER)
            add("lockdown.blockVolumeKeys", SType.Bool, true, "Блокировать кнопки громкости", "Block volume keys", full = true, basic = true, ha = Ha.NEVER)
            add("lockdown.blockWifiConfig", SType.Bool, true, "Запретить менять Wi-Fi в обход киоска", "Block Wi-Fi changes outside the kiosk",
                full = true, ha = Ha.NEVER)
            add("lockdown.blockBluetoothConfig", SType.Bool, false, "Запретить менять Bluetooth", "Block Bluetooth changes", full = true, ha = Ha.NEVER)
            add("lockdown.helperPackages", SType.StrList, emptyList<String>(), "Вспомогательные приложения", "Helper apps",
                "Пакеты, которые могут открываться из приложений с плиток", "Packages that tile apps may open", ha = Ha.NEVER)
            add("lockdown.hiddenPackages", SType.StrList, emptyList<String>(), "Скрытые приложения", "Hidden apps", full = true, ha = Ha.NEVER)
            add("lockdown.watchService", SType.Bool, true, "Служба наблюдения", "Watch service",
                "Возвращает киоск, если открылось постороннее приложение", "Brings the kiosk back if another app opens", ha = Ha.NEVER)
            add("lockdown.overlayGestureZone", SType.Bool, true, "Жест выхода поверх приложений", "Exit gesture over apps", ha = Ha.NEVER)
            add("lockdown.screenPinning", SType.Bool, false, "Закрепление экрана", "Screen pinning", lightOnly = true, ha = Ha.NEVER)
            add("lockdown.relockAfterMin", SType.IntR(5, 240, zeroMeans = t("никогда", "never"), unit = MINUTES), 30,
                "Вернуть киоск после выхода через", "Re-lock after exit in", basic = true, ha = Ha.NEVER)
            add("lockdown.adminIdleLockMin", SType.IntR(1, 30, unit = MINUTES), 5, "Закрывать панель администратора через",
                "Close the admin panel after", ha = Ha.NEVER)

            // A.7 Exit gesture
            section = Section.EXIT
            add("exit.taps.enabled", SType.Bool, true, "Касания в углу", "Taps in a corner", basic = true, ha = Ha.NEVER)
            add("exit.taps.corner", corners, "topLeft", "Угол для касаний", "Corner for taps", basic = true, ha = Ha.NEVER)
            add("exit.taps.count", SType.IntR(5, 10), 7, "Число касаний", "Number of taps", basic = true, ha = Ha.NEVER)
            add("exit.taps.windowSec", SType.IntR(2, 8, unit = SECONDS), 4, "Успеть за", "Within", ha = Ha.NEVER)
            add("exit.hold.enabled", SType.Bool, true, "Удержание в углу", "Hold in a corner", basic = true, ha = Ha.NEVER)
            add("exit.hold.corner", corners, "bottomRight", "Угол для удержания", "Corner for hold", basic = true, ha = Ha.NEVER)
            add("exit.hold.seconds", SType.IntR(3, 10, unit = SECONDS), 5, "Длительность удержания", "Hold duration", basic = true, ha = Ha.NEVER)
            add("exit.swipes.enabled", SType.Bool, false, "Серия смахиваний", "Swipe series",
                "Работает только на экранах киоска, не внутри приложений с плиток", "Works on kiosk screens only, not inside tile apps",
                basic = true, ha = Ha.NEVER)
            add("exit.swipes.direction", choice(
                "left" to t("влево", "left"), "right" to t("вправо", "right"), "up" to t("вверх", "up"), "down" to t("вниз", "down"),
            ), "right", "Направление смахиваний", "Swipe direction", basic = true, ha = Ha.NEVER)
            add("exit.swipes.fingers", SType.IntR(1, 3), 2, "Пальцев", "Fingers", basic = true, ha = Ha.NEVER)
            add("exit.swipes.count", SType.IntR(3, 5), 3, "Число смахиваний", "Number of swipes", basic = true, ha = Ha.NEVER)
            add("exit.swipes.windowSec", SType.IntR(2, 6, unit = SECONDS), 3, "Успеть за (смахивания)", "Within (swipes)", ha = Ha.NEVER)
            add("exit.zoneSizeDp", SType.IntR(64, 160, unit = t("dp", "dp")), 96, "Размер зоны жеста", "Gesture zone size", ha = Ha.NEVER)
            add("exit.pinPromptTimeoutSec", SType.IntR(10, 60, unit = SECONDS), 20, "Закрывать ввод PIN через", "Close PIN entry after", ha = Ha.NEVER)

            // A.8 Screen, power, sound
            section = Section.SCREEN
            pair("screen.offAfterSec", SType.IntR(30, 3600, zeroMeans = t("никогда", "never"), unit = SECONDS), 0, 300,
                "Гасить экран через", "Turn the screen off after", basic = true, ha = Ha.YES)
            pair("screen.brightness", SType.IntR(1, 100, unit = PERCENT), 80, 60, "Яркость", "Brightness", basic = true, ha = Ha.YES)
            add("screen.autoBrightness", SType.Bool, false, "Автояркость", "Auto brightness", full = true, ha = Ha.YES)
            add("screen.orientation", choice("auto" to t("авто", "auto"), "landscape" to t("альбомная", "landscape"), "portrait" to t("портретная", "portrait")),
                "auto", "Ориентация", "Orientation", basic = true, ha = Ha.YES)
            add("screen.forceAutoRotate", SType.Bool, true, "Включать системный автоповорот", "Force system auto-rotate", full = true)
            add("power.lowPercent", SType.IntR(5, 50, unit = PERCENT), 20, "Низкий заряд", "Low battery", ha = Ha.YES)
            add("power.criticalPercent", SType.IntR(3, 30, unit = PERCENT), 10, "Критический заряд", "Critical battery", ha = Ha.YES)
            add("power.lowBanner", SType.Bool, false, "Полоса «Низкий заряд»", "\"Low battery\" banner", ha = Ha.YES)
            add("power.criticalScreen", SType.Bool, true, "Экран «Нужно зарядить»", "\"Needs charging\" screen", ha = Ha.YES)
            add("power.stayConnectedInSleep", SType.Bool, false, "Оставаться на связи во сне", "Stay connected while asleep",
                "Команды доходят всегда, но батарея садится быстрее", "Commands always arrive, but the battery drains faster",
                basic = true, ha = Ha.YES)
            add("sound.fixedVolume", SType.Bool, true, "Держать громкость", "Hold volume level")
            add("sound.volumePercent", SType.IntR(0, 100, unit = PERCENT), 50, "Громкость", "Volume", basic = true, ha = Ha.YES)
            add("sound.touchSounds", SType.Bool, false, "Звук касаний", "Touch sounds")

            // A.9 Screensaver
            section = Section.SCREENSAVER
            add("screensaver.enabled", SType.Bool, true, "Заставка", "Screensaver", basic = true, ha = Ha.YES)
            add("screensaver.type", choice(
                "dim" to t("затемнение", "dim"), "clock" to t("часы", "clock"), "image" to t("картинка", "image"),
                "playlist" to t("слайды и видео", "slides and video"), "url" to t("страница", "web page"),
            ), "clock", "Вид заставки", "Screensaver type", basic = true, ha = Ha.YES)
            pair("screensaver.afterSec", SType.IntR(30, 3600, unit = SECONDS), 180, 180, "Заставка через", "Screensaver after",
                basic = true, ha = Ha.YES)
            add("screensaver.brightness", SType.IntR(1, 100, unit = PERCENT), 30, "Яркость заставки", "Screensaver brightness",
                basic = true, ha = Ha.YES)
            add("screensaver.clock.showDate", SType.Bool, true, "Дата на часах", "Date on the clock")
            add("screensaver.clock.showBattery", SType.Bool, false, "Заряд на часах", "Battery on the clock")
            add("screensaver.image", SType.Str(200), "", "Картинка", "Image", "Файл из раздела «Медиа»", "File from Media", basic = true)
            add("screensaver.playlist.items", SType.StrList, emptyList<String>(), "Плейлист", "Playlist",
                "Файлы из раздела «Медиа»", "Files from Media", basic = true)
            add("screensaver.playlist.imageSec", SType.IntR(3, 600, unit = SECONDS), 10, "Показ картинки", "Image duration", ha = Ha.YES)
            add("screensaver.playlist.order", choice("list" to t("по списку", "in order"), "random" to t("случайно", "random")),
                "list", "Порядок", "Order", ha = Ha.YES)
            add("screensaver.playlist.videoSound", SType.Bool, false, "Звук видео", "Video sound", ha = Ha.YES)
            add("screensaver.url", SType.Url, "", "Адрес страницы-заставки", "Screensaver page address", basic = true, ha = Ha.NEVER)
            add("screensaver.mediaLimitMb", SType.IntR(100, 16000, unit = t("МБ", "MB")), 2048, "Лимит медиафайлов", "Media size limit")

            // A.10 Motion
            section = Section.MOTION
            add("motion.enabled", SType.Bool, true, "Пробуждение по движению", "Wake on motion",
                "Фронтальная камера, только во время заставки. Кадры не сохраняются", "Front camera, during the screensaver only. Frames are never stored",
                basic = true, ha = Ha.YES)
            add("motion.onBattery", SType.Bool, false, "Работать от батареи", "Run on battery", ha = Ha.YES)
            add("motion.sensitivity", SType.IntR(1, 5), 3, "Чувствительность", "Sensitivity", ha = Ha.YES)
            add("motion.framesPerSec", SType.IntR(1, 5), 3, "Кадров в секунду", "Frames per second")
            add("motion.cooldownSec", SType.IntR(1, 60, unit = SECONDS), 5, "Пауза после срабатывания", "Cooldown")
            add("motion.stopScreensaver", SType.Bool, true, "Закрывать заставку", "Close the screensaver")
            add("motion.resetIdle", SType.Bool, true, "Сбрасывать счётчик простоя", "Reset the idle timer")
            add("motion.pauseInDark", SType.Bool, true, "Пауза в темноте", "Pause in the dark")

            // A.11 Network
            section = Section.NETWORK
            add("network.waitOnStartSec", SType.IntR(0, 300, unit = SECONDS), 60, "Ждать сеть при запуске", "Wait for network on start")
            add("network.offlineBanner", SType.Bool, true, "Полоса «Нет связи»", "\"No connection\" banner")
            add("network.keepWifiOn", SType.Bool, true, "Держать Wi-Fi включённым", "Keep Wi-Fi on", full = true, basic = true)
            add("network.bluetooth", choice("leave" to t("не трогать", "leave as is"), "keepOn" to t("держать включённым", "keep on"),
                "keepOff" to t("держать выключенным", "keep off")), "leave", "Bluetooth", "Bluetooth", full = true, ha = Ha.YES)

            // A.12 Remote access
            section = Section.REMOTE
            add("remote.enabled", SType.Bool, false, "Удалённый доступ", "Remote access",
                "Общий переключатель для веб-панели, API и MQTT", "Master switch for the web panel, API and MQTT", basic = true, ha = Ha.NEVER)
            add("remote.panel.enabled", SType.Bool, false, "Веб-панель", "Web panel", basic = true, ha = Ha.NEVER)
            add("remote.panel.port", SType.IntR(1024, 65535), 8443, "Порт веб-панели", "Web panel port", ha = Ha.NEVER)
            add("remote.panel.mdns", SType.Bool, true, "Объявлять в сети (mDNS)", "Announce on the network (mDNS)", ha = Ha.NEVER)
            add("remote.panel.sessionTimeoutMin", SType.IntR(5, 240, unit = MINUTES), 30, "Выход из панели по бездействию", "Panel session timeout",
                ha = Ha.NEVER)
            add("remote.api.enabled", SType.Bool, false, "REST API", "REST API", ha = Ha.NEVER)
            add("remote.api.rateLimitPerSec", SType.IntR(1, 50), 10, "Запросов в секунду на токен", "Requests per second per token", ha = Ha.NEVER)

            // A.13 MQTT and Home Assistant
            section = Section.MQTT
            add("mqtt.enabled", SType.Bool, false, "Подключаться к Home Assistant (MQTT)", "Connect to Home Assistant (MQTT)", basic = true, ha = Ha.NEVER)
            add("mqtt.host", SType.Str(200), "", "Адрес брокера", "Broker address", "Например 192.168.1.10", "E.g. 192.168.1.10", basic = true, ha = Ha.NEVER)
            add("mqtt.port", SType.IntR(1, 65535), 1883, "Порт брокера", "Broker port", basic = true, ha = Ha.NEVER)
            add("mqtt.tls", SType.Bool, false, "Шифрование TLS", "TLS encryption", basic = true, ha = Ha.NEVER)
            add("mqtt.username", SType.Str(120), "", "Имя пользователя", "Username", basic = true, ha = Ha.NEVER)
            add("mqtt.clientId", SType.Str(120), "", "Идентификатор клиента", "Client ID", "Пусто: kiosk-<id>", "Empty: kiosk-<id>", ha = Ha.NEVER)
            add("mqtt.baseTopic", SType.Str(120), "", "Базовая тема", "Base topic", "Пусто: kiosk/<id>", "Empty: kiosk/<id>", ha = Ha.NEVER)
            pair("mqtt.stateIntervalSec", SType.IntR(10, 3600, unit = SECONDS), 60, 300, "Интервал состояния", "State interval", ha = Ha.NEVER)
            add("mqtt.ha.discovery", SType.Bool, true, "Автообнаружение Home Assistant", "Home Assistant discovery", basic = true, ha = Ha.NEVER)
            add("mqtt.ha.prefix", SType.Str(60), "homeassistant", "Префикс автообнаружения", "Discovery prefix", ha = Ha.NEVER)
            add("mqtt.commandsEnabled", SType.Bool, true, "Принимать команды", "Accept commands", ha = Ha.NEVER)
            add("mqtt.settingsAllowed", SType.StrList, listOf("*"), "Настройки, доступные из Home Assistant", "Settings available to Home Assistant",
                "* означает все с отметкой «HA: да»", "* means every setting marked \"HA: yes\"", ha = Ha.NEVER)

            // A.14 Alerts
            section = Section.ALERTS
            add("alerts.lowBattery", SType.Bool, true, "Низкий заряд", "Low battery", ha = Ha.YES)
            add("alerts.chargerDisconnected", SType.Bool, false, "Зарядка отключена", "Charger disconnected", ha = Ha.YES)
            add("alerts.offlineMin", SType.IntR(1, 120, zeroMeans = t("выключено", "off"), unit = MINUTES), 5, "Нет сети дольше", "Offline for more than", ha = Ha.YES)
            add("alerts.pageErrors", SType.Bool, true, "Страница не загружается", "Page fails to load", ha = Ha.YES)
            add("alerts.crashes", SType.Bool, true, "Падения страницы и приложений", "Page and app crashes", ha = Ha.YES)
            add("alerts.pinLockout", SType.Bool, true, "Подбор PIN или пароля", "PIN or password guessing", ha = Ha.NEVER)
            add("alerts.protectionWeakened", SType.Bool, true, "Защита ослаблена", "Protection weakened", ha = Ha.NEVER)
            add("alerts.updateFailed", SType.Bool, true, "Обновление не установилось", "Update failed", ha = Ha.YES)
            add("alerts.lowStorageMb", SType.IntR(100, 5000, zeroMeans = t("выключено", "off"), unit = t("МБ", "MB")), 500,
                "Мало памяти, меньше", "Low storage, below", ha = Ha.YES)
            add("alerts.unexpectedShutdown", SType.Bool, true, "Нештатное выключение", "Unexpected shutdown", ha = Ha.YES)
            add("alerts.webhook.url", SType.Url, "", "Вебхук", "Webhook", "POST с JSON на этот адрес", "POST JSON to this address", ha = Ha.NEVER)

            // A.15 Updates and maintenance
            section = Section.UPDATES
            add("update.auto.enabled", SType.Bool, false, "Обновляться автоматически", "Update automatically",
                "Может перестать работать в 2027 году без регистрации в Google", "May stop working in 2027 without Google registration",
                ha = Ha.NEVER)
            add("update.auto.manifestUrl", SType.Url, "", "Адрес описания обновления", "Update manifest address", ha = Ha.NEVER)
            add("update.auto.channel", choice("stable" to t("stable", "stable"), "beta" to t("beta", "beta")), "stable", "Канал", "Channel", ha = Ha.NEVER)
            add("update.auto.checkHours", SType.IntR(1, 168, unit = t("ч", "h")), 6, "Проверять каждые", "Check every")
            add("update.panelUpload", SType.Bool, true, "Обновление через веб-панель", "Updates via the web panel", ha = Ha.NEVER)
            section = Section.MAINTENANCE
            add("maintenance.reboot.enabled", SType.Bool, true, "Перезагружать планшет", "Reboot the tablet", full = true, basic = true, ha = Ha.YES)
            add("maintenance.reboot.everyDays", SType.IntR(1, 30, unit = t("дн.", "days")), 7, "Не реже чем раз в", "At least every",
                full = true, basic = true, ha = Ha.YES)
            add("maintenance.preferredWindow", SType.TimeWindow, "02:00-05:00", "Предпочтительное время", "Preferred time", ha = Ha.YES)
            add("maintenance.minBatteryPercent", SType.IntR(10, 80, unit = PERCENT), 30, "Минимальный заряд", "Minimum battery")
            add("maintenance.idleMin", SType.IntR(1, 60, unit = MINUTES), 10, "Простой перед обслуживанием", "Idle before maintenance")
            add("maintenance.systemUpdates", choice("default" to t("как решит система", "system default"),
                "windowed" to t("в окно", "in a window"), "postpone" to t("отложить на 30 дней", "postpone 30 days")),
                "windowed", "Обновления Android", "Android updates", full = true)
            add("maintenance.systemUpdateWindow", SType.TimeWindow, "02:00-05:00", "Окно обновлений Android", "Android update window", full = true)
            add("maintenance.freezePeriods", SType.Structured, JsonArray(emptyList()), "Периоды заморозки", "Freeze periods", full = true)

            // A.16 Log and statistics
            section = Section.LOG
            add("log.retentionDays", SType.IntR(1, 365, unit = t("дн.", "days")), 30, "Хранить журнал", "Keep the log for")
            add("log.maxSizeMb", SType.IntR(10, 500, unit = t("МБ", "MB")), 50, "Размер журнала не больше", "Log size limit")
            add("log.stripUrlQuery", SType.Bool, true, "Обрезать параметры адресов", "Strip address parameters", ha = Ha.NEVER)
            add("log.pageConsole", SType.Bool, true, "Собирать консоль страницы", "Collect the page console")
            add("log.verbose", SType.Bool, false, "Подробный технический лог", "Verbose technical log",
                "Сам выключается через час", "Turns itself off after an hour")
            add("stats.enabled", SType.Bool, true, "Статистика", "Statistics")
            add("stats.retentionDays", SType.IntR(7, 365, unit = t("дн.", "days")), 90, "Хранить статистику", "Keep statistics for")
        }
        all = b.list
        byKey = all.associateBy { it.key }
    }

    fun section(section: Section): List<SettingDef> = all.filter { it.section == section }
}
