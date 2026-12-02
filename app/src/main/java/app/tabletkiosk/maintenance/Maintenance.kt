package app.tabletkiosk.maintenance

import android.content.Context
import app.tabletkiosk.Graph
import app.tabletkiosk.core.Text
import app.tabletkiosk.core.inWindow
import app.tabletkiosk.log.Level
import app.tabletkiosk.ui.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

enum class Task(val title: Text) {
    PAGE_RELOAD(Text("Перезагрузка страницы", "Page reload")),
    UPDATE_CHECK(Text("Проверка обновлений", "Update check")),
    UPDATE_INSTALL(Text("Установка обновления", "Update install")),
    REBOOT(Text("Перезагрузка планшета", "Tablet reboot")),
}

data class TaskStatus(val task: Task, val enabled: Boolean, val lastRun: Long, val periodMs: Long, val due: Boolean, val overdue3x: Boolean)

/**
 * Maintenance by conditions rather than by the clock (spec 14.5): tablets are charged when needed
 * and may sleep on battery at night, so each task has a period and runs at the first suitable moment.
 */
class Maintenance(private val context: Context) {

    private val prefs = context.getSharedPreferences("maintenance", 0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running = false

    private fun lastRun(t: Task): Long = prefs.getLong(t.name, 0).takeIf { it > 0 } ?: System.currentTimeMillis().also { prefs.edit().putLong(t.name, it).apply() }

    private fun markRun(t: Task) = prefs.edit().putLong(t.name, System.currentTimeMillis()).apply()

    private fun period(t: Task): Long {
        val c = Graph.config.current
        return when (t) {
            Task.PAGE_RELOAD -> c.int("browser.reloadEveryHours") * 3_600_000L
            Task.UPDATE_CHECK -> c.int("update.auto.checkHours") * 3_600_000L
            Task.UPDATE_INSTALL -> 0L
            Task.REBOOT -> c.int("maintenance.reboot.everyDays") * 86_400_000L
        }
    }

    private fun enabled(t: Task): Boolean {
        val c = Graph.config.current
        return when (t) {
            Task.PAGE_RELOAD -> c.int("browser.reloadEveryHours") > 0
            Task.UPDATE_CHECK -> c.bool("update.auto.enabled") && c.str("update.auto.manifestUrl").isNotBlank()
            Task.UPDATE_INSTALL -> Graph.updater.hasDownloaded()
            Task.REBOOT -> c.bool("maintenance.reboot.enabled") && Graph.lockdown.isDeviceOwner
        }
    }

    fun status(): List<TaskStatus> = Task.entries.map { t ->
        val last = lastRun(t)
        val p = period(t)
        val age = System.currentTimeMillis() - last
        TaskStatus(t, enabled(t), last, p, p > 0 && age >= p, p > 0 && age >= 3 * p)
    }

    /** A moment when the tablet is not being used (spec 14.5). */
    fun suitableNow(needNetwork: Boolean): Boolean {
        val c = Graph.config.current
        val s = Graph.state.current
        val ui = Graph.controller.state
        if (ui.admin != null || ui.wizard || ui.pinPrompt) return false
        val idleMs = System.currentTimeMillis() - Graph.controller.lastActivityAt
        val idle = idleMs >= c.int("maintenance.idleMin") * 60_000L || ui.screensaver || (!s.screenOn && s.plugged)
        val power = s.plugged || s.batteryPercent > c.int("maintenance.minBatteryPercent")
        val net = !needNetwork || s.online
        return idle && power && net
    }

    private fun waitForWindow(t: Task): Boolean {
        val s = Graph.state.current
        val window = Graph.config.current.preferredWindow ?: return false
        if (!s.plugged) return false
        val cal = Calendar.getInstance()
        val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        if (inWindow(window, minute)) return false
        // Charging outside the window: wait for it unless the task is already late by a full period.
        val age = System.currentTimeMillis() - lastRun(t)
        return age < 2 * period(t)
    }

    fun onCharging() = scope.launch { delay(5_000); tick() }

    fun onWake() = scope.launch {
        val page = Task.PAGE_RELOAD
        if (enabled(page) && System.currentTimeMillis() - lastRun(page) >= period(page)) {
            // The tablet slept through the reload: do it as soon as it wakes (spec 14.4).
            delay(3_000)
            reloadPage()
        }
    }

    fun tick() {
        if (running) return
        running = true
        try {
            for (st in status()) {
                if (!st.enabled) continue
                if (st.task != Task.UPDATE_INSTALL && !st.due) continue
                if (st.overdue3x && st.task == Task.REBOOT) {
                    Graph.log.log(Level.WARNING, "maintenance", "task_overdue", "${st.task.name} is three periods late")
                }
                val needNet = st.task == Task.UPDATE_CHECK
                if (!suitableNow(needNet)) continue
                if (st.task != Task.UPDATE_INSTALL && waitForWindow(st.task)) continue
                run(st.task, st.overdue3x)
            }
        } finally {
            running = false
        }
    }

    private fun run(t: Task, late: Boolean) {
        Graph.log.log(Level.INFO, "maintenance", "task_run", "Maintenance: ${t.name}")
        when (t) {
            Task.PAGE_RELOAD -> reloadPage()
            Task.UPDATE_CHECK -> {
                markRun(t)
                Graph.io.launch { Graph.updater.checkNow() }
            }
            Task.UPDATE_INSTALL -> Graph.updater.installDownloaded()
            Task.REBOOT -> {
                markRun(t)
                if (late) Graph.controller.setMaintenance(true, "")
                scope.launch {
                    if (late) delay(5_000)
                    Graph.markCleanShutdown()
                    if (!Graph.lockdown.reboot()) Graph.controller.setMaintenance(false)
                }
            }
        }
    }

    private fun reloadPage() {
        markRun(Task.PAGE_RELOAD)
        if (Graph.controller.state.surface == Surface.SITE) Graph.browser.retryNow()
    }

    fun runNow(t: Task) = run(t, false)
}
