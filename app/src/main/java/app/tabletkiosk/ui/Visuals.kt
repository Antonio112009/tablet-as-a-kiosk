package app.tabletkiosk.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.graphics.vector.ImageVector
import app.tabletkiosk.config.Section
import app.tabletkiosk.core.Text
import app.tabletkiosk.log.Event

/** Icons for settings sections (user request: clear, recognisable icons). */
fun Section.vector(): ImageVector = when (this) {
    Section.CONTENT -> Icons.Default.Apps
    Section.BROWSER -> Icons.Default.Language
    Section.SESSION -> Icons.Default.Timer
    Section.BRIDGE -> Icons.Default.Cable
    Section.LOCKDOWN -> Icons.Default.Lock
    Section.EXIT -> Icons.Default.TouchApp
    Section.SCREEN -> Icons.Default.Brightness6
    Section.SCREENSAVER -> Icons.Default.Wallpaper
    Section.MOTION -> Icons.Default.DirectionsWalk
    Section.NETWORK -> Icons.Default.Wifi
    Section.REMOTE -> Icons.Default.Cloud
    Section.MQTT -> Icons.Default.Home
    Section.ALERTS -> Icons.Default.NotificationsActive
    Section.UPDATES -> Icons.Default.SystemUpdate
    Section.MAINTENANCE -> Icons.Default.Build
    Section.LOG -> Icons.Default.Description
    Section.LOOK -> Icons.Default.Palette
    Section.DEVICE -> Icons.Default.TabletAndroid
}

/** Human names for log categories. */
val CATEGORY_TITLES: Map<String, Text> = linkedMapOf(
    "lifecycle" to Text("Запуск и работа", "Lifecycle"),
    "kiosk" to Text("Киоск", "Kiosk"),
    "security" to Text("Безопасность", "Security"),
    "browser" to Text("Сайт", "Website"),
    "apps" to Text("Приложения", "Apps"),
    "session" to Text("Посетители", "Visitors"),
    "power" to Text("Экран и питание", "Screen and power"),
    "network" to Text("Сеть", "Network"),
    "remote" to Text("Удалённое управление", "Remote control"),
    "settings" to Text("Настройки", "Settings"),
    "maintenance" to Text("Обслуживание", "Maintenance"),
    "motion" to Text("Движение", "Motion"),
)

fun categoryIcon(category: String): ImageVector = when (category) {
    "lifecycle" -> Icons.Default.PowerSettingsNew
    "kiosk" -> Icons.Default.Lock
    "security" -> Icons.Default.Security
    "browser" -> Icons.Default.Language
    "apps" -> Icons.Default.Apps
    "session" -> Icons.Default.TouchApp
    "power" -> Icons.Default.Bolt
    "network" -> Icons.Default.Wifi
    "remote" -> Icons.Default.Cloud
    "settings" -> Icons.Default.Settings
    "maintenance" -> Icons.Default.Build
    "motion" -> Icons.Default.DirectionsWalk
    else -> Icons.AutoMirrored.Filled.Message
}

/** Short human titles for log events; the stored English message stays as the detail. */
private val EVENT_TITLES: Map<String, Text> = mapOf(
    "app_start" to Text("Киоск запущен", "Kiosk started"),
    "app_restarted" to Text("Киоск перезапустился после остановки", "Kiosk restarted after a stop"),
    "app_restart" to Text("Перезапуск киоска", "Kiosk restart"),
    "device_boot" to Text("Планшет включён", "Tablet started"),
    "unexpected_shutdown" to Text("Планшет выключился неожиданно", "Tablet switched off unexpectedly"),
    "app_crash" to Text("Сбой приложения киоска", "Kiosk app crashed"),
    "crash_loop" to Text("Повторяющиеся сбои: безопасная конфигурация", "Repeated crashes: safe configuration"),
    "update_installed" to Text("Обновление установлено", "Update installed"),
    "update_installing" to Text("Устанавливается обновление", "Installing an update"),
    "update_downloaded" to Text("Обновление загружено", "Update downloaded"),
    "update_uploaded" to Text("Обновление загружено через панель", "Update uploaded via the panel"),
    "update_failed" to Text("Обновление не установилось", "Update failed"),
    "update_check_failed" to Text("Не удалось проверить обновления", "Update check failed"),
    "service_stopped" to Text("Фоновая служба остановлена", "Background service stopped"),
    "memory_low" to Text("Мало памяти", "Low memory"),
    "low_storage" to Text("Мало места на накопителе", "Low storage"),
    "lock_task_on" to Text("Блокировка включена", "Lockdown on"),
    "lock_task_off" to Text("Блокировка выключена", "Lockdown off"),
    "kiosk_unlocked" to Text("Администратор разблокировал планшет", "Administrator unlocked the tablet"),
    "kiosk_locked" to Text("Киоск снова заблокирован", "Kiosk locked again"),
    "admin_login" to Text("Вход в панель администратора", "Administrator signed in"),
    "admin_timeout" to Text("Панель администратора закрыта по бездействию", "Admin panel closed after inactivity"),
    "exit_gesture" to Text("Жест выхода", "Exit gesture"),
    "exit_gesture_kind" to Text("Жест выхода", "Exit gesture"),
    "wizard_done" to Text("Мастер настройки завершён", "Setup wizard finished"),
    "watch_connected" to Text("Служба наблюдения работает", "Watch service running"),
    "watch_disconnected" to Text("Служба наблюдения остановлена", "Watch service stopped"),
    "device_owner_removed" to Text("Управление устройством снято", "Device management removed"),
    "provisioned" to Text("Планшет настроен", "Tablet provisioned"),
    "admin_enabled" to Text("Права администратора выданы", "Device admin enabled"),
    "pin_wrong" to Text("Неверный PIN", "Wrong PIN"),
    "pin_lockout" to Text("Ввод PIN заблокирован после ошибок", "PIN entry blocked after mistakes"),
    "pin_set" to Text("PIN задан", "PIN set"),
    "pin_changed" to Text("PIN изменён", "PIN changed"),
    "pin_reset_adb" to Text("PIN сброшен с компьютера", "PIN reset from a computer"),
    "panel_login" to Text("Вход в веб-панель", "Web panel sign-in"),
    "panel_password_wrong" to Text("Неверный пароль веб-панели", "Wrong web panel password"),
    "panel_lockout" to Text("Вход в веб-панель заблокирован", "Web panel sign-in blocked"),
    "panel_password_changed" to Text("Пароль веб-панели изменён", "Web panel password changed"),
    "token_created" to Text("Создан токен API", "API token created"),
    "token_deleted" to Text("Удалён токен API", "API token deleted"),
    "exit_gesture_changed" to Text("Жест выхода изменён", "Exit gesture changed"),
    "page_error" to Text("Сайт не загрузился", "The site did not load"),
    "page_recovered" to Text("Сайт снова загружается", "The site loads again"),
    "page_hung" to Text("Страница зависла и перезагружена", "Page hung and was reloaded"),
    "navigation_blocked" to Text("Переход на запрещённый адрес заблокирован", "Blocked a disallowed address"),
    "render_gone" to Text("Сбой отображения страницы", "Page renderer stopped"),
    "ssl_error" to Text("Ошибка сертификата сайта", "Site certificate error"),
    "media_denied" to Text("Сайту отказано в камере или микрофоне", "Camera/microphone denied to the site"),
    "memory_reload" to Text("Страница перезагружена из-за нехватки памяти", "Page reloaded for low memory"),
    "page_log" to Text("Сообщение от сайта", "Message from the site"),
    "app_started" to Text("Приложение открыто", "App opened"),
    "app_closed" to Text("Приложение закрылось", "App closed"),
    "app_crash_loop" to Text("Приложение закрывается слишком часто", "App keeps closing"),
    "app_unavailable" to Text("Приложение недоступно", "App unavailable"),
    "app_start_failed" to Text("Приложение не запустилось", "App failed to start"),
    "foreign_app" to Text("Открылось постороннее приложение: возврат в киоск", "Foreign app opened: back to the kiosk"),
    "session_started" to Text("Посетитель начал работу", "A visitor started"),
    "session_reset" to Text("Сеанс посетителя сброшен", "Visitor session reset"),
    "screensaver_on" to Text("Заставка включена", "Screensaver on"),
    "screensaver_off" to Text("Заставка выключена", "Screensaver off"),
    "screen_sleep" to Text("Экран гаснет по бездействию", "Screen sleeping after inactivity"),
    "screen_on" to Text("Экран включён", "Screen on"),
    "screen_off" to Text("Экран погашен", "Screen off"),
    "charger_connected" to Text("Зарядка подключена", "Charger connected"),
    "charger_disconnected" to Text("Зарядка отключена", "Charger disconnected"),
    "battery_low" to Text("Низкий заряд", "Low battery"),
    "battery_critical" to Text("Критически низкий заряд", "Critical battery"),
    "sleep_disconnect" to Text("Сон от батареи: связь отключена", "Asleep on battery: remote access paused"),
    "network_lost" to Text("Сеть пропала", "Network lost"),
    "network_back" to Text("Сеть вернулась", "Network back"),
    "offline" to Text("Долго не было сети", "Long network outage"),
    "wifi_connect" to Text("Подключение к Wi-Fi", "Wi-Fi connection"),
    "wifi_reenabled" to Text("Wi-Fi снова включён", "Wi-Fi switched back on"),
    "panel_started" to Text("Веб-панель запущена", "Web panel started"),
    "panel_failed" to Text("Веб-панель не запустилась", "Web panel failed to start"),
    "mqtt_connected" to Text("Подключено к Home Assistant", "Connected to Home Assistant"),
    "mqtt_setting_rejected" to Text("Home Assistant: параметр отклонён", "Home Assistant: setting rejected"),
    "mqtt_retained_command_ignored" to Text("Home Assistant: сохранённая команда пропущена", "Home Assistant: retained command ignored"),
    "mqtt_empty_command_ignored" to Text("Home Assistant: пустая команда пропущена", "Home Assistant: empty command ignored"),
    "command" to Text("Удалённая команда", "Remote command"),
    "command_failed" to Text("Удалённая команда не выполнена", "Remote command failed"),
    "setting_changed" to Text("Изменена настройка", "Setting changed"),
    "provision_import" to Text("Импорт начальной конфигурации", "Initial configuration import"),
    "config_restored" to Text("Настройки восстановлены из копии", "Settings restored from a backup"),
    "media_added" to Text("Добавлены файлы заставки", "Screensaver files added"),
    "media_deleted" to Text("Удалён файл заставки", "Screensaver file deleted"),
    "maintenance_on" to Text("Режим обслуживания включён", "Maintenance mode on"),
    "maintenance_off" to Text("Режим обслуживания выключен", "Maintenance mode off"),
    "task_run" to Text("Плановое обслуживание", "Scheduled maintenance"),
    "task_overdue" to Text("Обслуживание сильно просрочено", "Maintenance long overdue"),
    "reboot_requested" to Text("Запрошена перезагрузка", "Reboot requested"),
    "motion_detected" to Text("Замечено движение", "Motion detected"),
    "permissions_result" to Text("Ответ на запрос разрешений", "Permissions answer"),
    "log_shared" to Text("Журнал отправлен администратором", "Log shared by the administrator"),
)

/** Event titles in the tablet's language, for the web panel. */
fun eventTitleMap(): Map<String, String> = EVENT_TITLES.mapValues { it.value.get() }

fun Event.title(): String = when {
    code == "setting_changed" -> EVENT_TITLES.getValue(code).get()
    code == "page_error" -> EVENT_TITLES.getValue(code).get() + (message.substringAfter(": ", "").takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
    else -> EVENT_TITLES[code]?.get() ?: message
}

/** For "setting changed" events: which setting, in words. */
fun Event.subtitle(): String? {
    if (code == "setting_changed") {
        val key = (data as? kotlinx.serialization.json.JsonObject)?.get("key")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
        val def = key?.let { app.tabletkiosk.config.Settings.byKey[it] } ?: return message
        val new = (data as? kotlinx.serialization.json.JsonObject)?.get("new")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
        return def.title.get() + (new?.let { " → ${it.trim('"').take(60)}" } ?: "")
    }
    if (!EVENT_TITLES.containsKey(code)) return null
    if (code == "page_log") return message
    // Only details that add something to the Russian title: app, address, command, reason, count.
    val d = data as? kotlinx.serialization.json.JsonObject ?: return null
    fun v(k: String) = (d[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }
    return listOfNotNull(
        v("package")?.let { app.tabletkiosk.ui.InstalledApps.label(app.tabletkiosk.Graph.app, it) },
        v("url"), v("command"), v("reason"), v("ip"),
    ).joinToString(" · ").ifBlank { null }
}
