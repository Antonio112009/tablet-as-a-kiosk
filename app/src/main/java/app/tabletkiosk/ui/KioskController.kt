package app.tabletkiosk.ui

import android.content.Context
import android.content.Intent
import app.tabletkiosk.Graph
import app.tabletkiosk.config.Config
import app.tabletkiosk.config.Tile
import app.tabletkiosk.core.tr
import app.tabletkiosk.log.Level
import app.tabletkiosk.log.TechLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class Surface { HOME, SITE, APP }

enum class AdminScreen { OVERVIEW, SETTINGS, STATUS, LOG }

data class VisitorMessage(val text: String, val dismissible: Boolean, val until: Long = 0)

data class UiState(
    /** The kiosk app was opened while the kiosk is turned off: ask whether to turn it back on. */
    val reenableOffer: Boolean = false,
    val surface: Surface = Surface.HOME,
    val siteTileId: String? = null,
    val appTileId: String? = null,
    val screensaver: Boolean = false,
    val idleWarningEndsAt: Long = 0,
    val pinPrompt: Boolean = false,
    val pinSetupRequired: Boolean = false,
    val admin: AdminScreen? = null,
    val wizard: Boolean = false,
    val gestureTest: Boolean = false,
    val message: VisitorMessage? = null,
    val maintenance: String? = null,
    val batteryCritical: Boolean = false,
    val lowBatteryBanner: Boolean = false,
    val toast: String? = null,
    val toastAt: Long = 0,
    val appUnavailable: Boolean = false,
    val safeMode: Boolean = false,
    val keepScreenOn: Boolean = true,
    val dimmed: Boolean = false,
    val unlocked: Boolean = false,
    val relockAt: Long = 0,
)

/**
 * Owns what the visitor and the administrator see (spec 6.6, 8, 9.1, 12, 17). All methods run on
 * the main thread; remote callers go through [app.tabletkiosk.commands.CommandBus].
 */
class KioskController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()
    val state: UiState get() = _ui.value

    private val cfg: Config get() = Graph.config.current

    @Volatile
    var lastActivityAt: Long = System.currentTimeMillis()
        private set
    private var lastAdminActivityAt = System.currentTimeMillis()
    private var sessionStartedAt = 0L
    private var sessionDirty = false
    private var idlePausedUntil = 0L
    private var reloadWhenIdle = false

    /** Reload the page at the first moment nobody is using the tablet (spec 16.3). */
    fun reloadWhenIdle() { reloadWhenIdle = true }
    var activityVisible = false
    private var tickJob: Job? = null

    // App tile relaunch backoff (spec 8.2)
    private val appCrashTimes = ArrayDeque<Long>()
    private var relaunchJob: Job? = null
    private var lastAppLaunchAt = 0L

    /** Why the kiosk is about to come back in front of a tile app; anything else counts as the app closing. */
    private var expectedReturn: String? = null
    /** App tile the visitor was in when the idle warning brought the kiosk back (spec 8.3). */
    private var idleReturnTileId: String? = null

    private val devicePrefs get() = context.getSharedPreferences("device", 0)

    /**
     * The wizard shows only until setup has been completed once. A PIN reset over adb must not
     * expose it to visitors (spec 12.4): the new PIN is asked at the next exit gesture instead.
     */
    val setupDone: Boolean
        get() = devicePrefs.getBoolean("setupDone", false) || Graph.secrets.isPinSet.also { if (it) devicePrefs.edit().putBoolean("setupDone", true).apply() }

    fun expectReturn(reason: String) { expectedReturn = reason }

    fun start() {
        // Turned off "for a long time" before a restart or reboot: it stays off.
        if (Graph.lockdown.unlockedLong) _ui.update { it.copy(unlocked = true, relockAt = 0) }
        tickJob?.cancel()
        tickJob = scope.launch {
            while (isActive) {
                runCatching { tick() }.onFailure { TechLog.e("controller", "tick failed", it) }
                delay(500)
            }
        }
        scope.launch {
            Graph.state.state.collect { s ->
                val critical = s.batteryPercent <= cfg.int("power.criticalPercent") && !s.plugged && cfg.bool("power.criticalScreen")
                val recovered = s.batteryPercent > maxOf(15, cfg.int("power.criticalPercent") + 5) || s.plugged
                val low = s.batteryPercent <= cfg.int("power.lowPercent") && !s.plugged && cfg.bool("power.lowBanner")
                _ui.update {
                    it.copy(
                        batteryCritical = if (it.batteryCritical) !recovered else critical,
                        lowBatteryBanner = low,
                    )
                }
            }
        }
        if (!setupDone) _ui.update { it.copy(wizard = true) }
    }

    // ---------------------------------------------------------------- activity and idle

    fun onUserActivity(fromKioskWindow: Boolean = true) {
        val now = System.currentTimeMillis()
        lastActivityAt = now
        lastAdminActivityAt = now
        if (fromKioskWindow || state.surface == Surface.APP) {
            if (!sessionDirty) {
                sessionDirty = true
                sessionStartedAt = now
                Graph.log.statIncrement("sessions")
                Graph.log.log(Level.INFO, "session", "session_started", "Session started")
            }
            Graph.log.statIncrement("touches")
        }
        if (state.idleWarningEndsAt > 0 || state.dimmed || !state.keepScreenOn) {
            _ui.update { it.copy(idleWarningEndsAt = 0, dimmed = false, keepScreenOn = true) }
        }
        // "Continue" after being brought back from an app tile: return to the same app as it was.
        val back = idleReturnTileId
        if (back != null && fromKioskWindow) {
            idleReturnTileId = null
            cfg.tiles.firstOrNull { it.id == back }?.let { launchApp(it, clearTask = false) }
        }
    }

    /**
     * Activity seen by the watch service inside another app. Only the tile app currently in front
     * counts: system UI (status bar clock, shade) and other packages must not keep a session alive.
     */
    fun onAppActivity(pkg: String) {
        val s = state
        if (s.surface != Surface.APP || activityVisible) return
        val tile = cfg.tiles.firstOrNull { it.id == s.appTileId } ?: return
        if (pkg == tile.packageName || pkg in cfg.list("lockdown.helperPackages")) onUserActivity(fromKioskWindow = false)
    }

    fun setIdlePaused(paused: Boolean) {
        idlePausedUntil = if (paused) System.currentTimeMillis() + 10 * 60_000 else 0
        onUserActivity()
    }

    fun onScreenTurnedOn() {
        lastActivityAt = System.currentTimeMillis()
        _ui.update { it.copy(keepScreenOn = true, dimmed = false) }
        if (cfg.bool("idle.resetOnWake") && sessionDirty) resetSession("wake")
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        val s = state
        val c = cfg

        s.toast?.let { if (now - s.toastAt > 3000) _ui.update { it.copy(toast = null) } }
        s.message?.let { m -> if (m.until in 1..now) _ui.update { it.copy(message = null) } }
        if (s.unlocked && s.relockAt in 1..now) relock()

        // Administrator panel closes itself (spec 12.3).
        if (s.admin != null || s.pinPrompt) {
            val limit = if (s.pinPrompt && s.admin == null) c.int("exit.pinPromptTimeoutSec") * 1000L else c.int("lockdown.adminIdleLockMin") * 60_000L
            if (now - lastAdminActivityAt > limit) {
                Graph.log.log(Level.INFO, "kiosk", "admin_timeout", "Admin panel closed after inactivity")
                _ui.update { it.copy(admin = null, pinPrompt = false, gestureTest = false) }
                lastActivityAt = now
                resumeSingleAppTile()
            }
            return
        }
        // Idle inside a tile app (spec 8.3): only the watch service sees touches there.
        if (s.surface == Surface.APP && !activityVisible && !s.wizard && !s.unlocked) {
            val watching = app.tabletkiosk.watch.WatchService.instance != null
            if (c.bool("idle.enabled") && watching && sessionDirty && now >= idlePausedUntil &&
                now - lastActivityAt >= c.int("idle.timeoutSec") * 1000L
            ) {
                idleReturnTileId = s.appTileId
                expectedReturn = "idle"
                _ui.update { it.copy(idleWarningEndsAt = now + c.int("idle.countdownSec") * 1000L) }
                bringToFront()
            }
            return
        }
        if (s.wizard || s.unlocked || !activityVisible) return

        val plugged = Graph.state.current.plugged
        val idleMs = now - lastActivityAt
        if (reloadWhenIdle && !sessionDirty && idleMs > 60_000 && s.surface == Surface.SITE) {
            reloadWhenIdle = false
            Graph.log.log(Level.INFO, "browser", "memory_reload", "Page reloaded after repeated low-memory warnings")
            Graph.browser.retryNow()
        }
        val idleEnabled = c.bool("idle.enabled") && s.surface != Surface.APP
        val idleTimeout = c.int("idle.timeoutSec") * 1000L
        val countdown = c.int("idle.countdownSec") * 1000L
        val paused = now < idlePausedUntil || (c.bool("idle.pauseDuringMedia") && Graph.browser.state.value.cameraInUse)

        // 1. "Are you still there?" and session reset
        if (idleEnabled && !paused && sessionDirty) {
            if (s.idleWarningEndsAt == 0L && idleMs >= idleTimeout && !s.screensaver) {
                _ui.update { it.copy(idleWarningEndsAt = now + countdown) }
                Graph.bridgeEvent("idleWarning", null)
            } else if (s.idleWarningEndsAt in 1..now) {
                resetSession("idle")
            }
        }

        // 2. Screensaver: never before the session reset (spec 9.1).
        val resetPoint = if (idleEnabled) idleTimeout + countdown else 0L
        val saverAfter = maxOf(c.power("screensaver.afterSec", plugged) * 1000L, resetPoint)
        val saverOn = c.bool("screensaver.enabled") && !s.batteryCritical && s.message == null && s.maintenance == null
        if (saverOn && !s.screensaver && idleMs >= saverAfter && s.idleWarningEndsAt == 0L && !paused) {
            startScreensaver("idle")
        }

        // 3. Sleep: never before the screensaver.
        val offAfter = c.power("screen.offAfterSec", plugged) * 1000L
        if (offAfter > 0 && s.keepScreenOn && Graph.state.current.screenOn) {
            val sleepAt = maxOf(offAfter, if (saverOn) saverAfter else 0L, resetPoint)
            if (idleMs >= sleepAt && !paused) goToSleep()
        }
    }

    private fun goToSleep() {
        Graph.log.log(Level.INFO, "power", "screen_sleep", "Screen going to sleep after inactivity")
        if (Graph.lockdown.screenOff()) {
            _ui.update { it.copy(keepScreenOn = true) }
        } else {
            // Light mode: release the keep-on flag and let the system timeout switch it off.
            _ui.update { it.copy(keepScreenOn = false, dimmed = true) }
        }
    }

    // ---------------------------------------------------------------- session

    fun resetSession(reason: String) {
        val c = cfg
        val duration = if (sessionStartedAt > 0) System.currentTimeMillis() - sessionStartedAt else 0
        Graph.log.log(Level.INFO, "session", "session_reset", "Session reset ($reason)", mapOf("reason" to reason, "durationMs" to duration))
        if (duration > 0) Graph.log.statIncrement("sessionMs", duration)
        sessionDirty = false
        sessionStartedAt = 0
        _ui.update { it.copy(idleWarningEndsAt = 0, message = it.message?.takeIf { m -> !m.dismissible }) }
        Graph.browser.clearSession(c)
        Graph.bridgeEvent("sessionReset", null)
        val fromApp = idleReturnTileId != null || state.surface == Surface.APP
        idleReturnTileId = null
        val closeApp = fromApp && c.bool("idle.closeAppOnReset")
        if (state.surface == Surface.APP && closeApp) {
            expectedReturn = "idle"
            bringToFront()
        }
        // A fresh task so the next visitor starts on the app's first screen (spec 8.3).
        goToStart(clearTask = closeApp)
        // After an idle reset the screensaver and sleep keep counting from the last touch (spec 9.1).
        if (reason != "idle") lastActivityAt = System.currentTimeMillis()
    }

    /** Start position: the single tile if there is one, otherwise the home screen. */
    fun goToStart(clearTask: Boolean = false) {
        val tiles = cfg.tiles
        if (tiles.size == 1 && cfg.bool("home.autoOpenSingleTile")) {
            if (tiles[0].isApp) launchApp(tiles[0], clearTask) else openTile(tiles[0].id, fromStart = true)
        } else home()
    }

    /** After the PIN prompt or the admin panel: a single app tile goes back on screen (spec 8.2). */
    private fun resumeSingleAppTile() {
        val tiles = cfg.tiles
        val s = state
        if (s.surface == Surface.HOME && tiles.size == 1 && tiles[0].isApp && cfg.bool("home.autoOpenSingleTile") &&
            !s.unlocked && !s.wizard && s.admin == null && !s.pinPrompt
        ) launchApp(tiles[0], clearTask = false)
    }

    /** The watch service saw a foreign app: back to the kiosk without counting it as a crash. */
    fun returnFromForeign() {
        expectedReturn = "foreign"
        bringToFront()
    }

    fun home() {
        Graph.browser.leave()
        _ui.update { it.copy(surface = Surface.HOME, siteTileId = null, appTileId = null, appUnavailable = false) }
        if (cfg.tiles.size == 1 && cfg.bool("home.autoOpenSingleTile") && cfg.tiles[0].isSite) openTile(cfg.tiles[0].id, fromStart = true)
    }

    /** Tiles were edited (on the tablet or remotely): with several tiles, show the visitor the choice. */
    fun onTilesChanged() {
        if (state.surface == Surface.SITE && cfg.tiles.size > 1) home()
    }

    fun openTile(id: String, fromStart: Boolean = false): Boolean {
        val tile = cfg.tiles.firstOrNull { it.id == id } ?: return false
        return if (tile.isSite) {
            if (state.siteTileId != tile.id) Graph.browser.leave() // no error page of the previous site
            _ui.update { it.copy(surface = Surface.SITE, siteTileId = tile.id, appTileId = null) }
            Graph.browser.load(tile.url)
            true
        } else {
            launchApp(tile, clearTask = false)
        }
    }

    private var startedOnce = false

    /** First appearance of the kiosk window after the process started. */
    fun goToStartIfFresh() {
        if (startedOnce) return
        startedOnce = true
        if (!state.wizard) goToStart()
    }

    fun currentTile(): Tile? = state.siteTileId?.let { id -> cfg.tiles.firstOrNull { it.id == id } }

    fun startUrlForCurrent(): String = currentTile()?.url ?: cfg.startUrl

    private fun launchApp(tile: Tile, clearTask: Boolean): Boolean {
        val pm = context.packageManager
        val intent = runCatching {
            if (tile.launchIntent.isNotBlank()) Intent.parseUri(tile.launchIntent, Intent.URI_INTENT_SCHEME) else pm.getLaunchIntentForPackage(tile.packageName)
        }.getOrNull()
        if (intent == null) {
            Graph.log.log(Level.WARNING, "apps", "app_unavailable", "App ${tile.packageName} is not available", mapOf("package" to tile.packageName))
            _ui.update { it.copy(surface = Surface.HOME, appUnavailable = cfg.tiles.size == 1) }
            return false
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (clearTask) intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return runCatching {
            lastAppLaunchAt = System.currentTimeMillis()
            context.startActivity(intent)
            _ui.update { it.copy(surface = Surface.APP, appTileId = tile.id, siteTileId = null, appUnavailable = false) }
            Graph.log.log(Level.INFO, "apps", "app_started", "Started ${tile.packageName}", mapOf("package" to tile.packageName))
            true
        }.getOrElse {
            Graph.log.log(Level.WARNING, "apps", "app_start_failed", "Could not start ${tile.packageName}: ${it.message}")
            false
        }
    }

    /**
     * Called when the kiosk window comes back while an app tile was in front: the app was
     * closed, crashed or the visitor pressed Back (spec 8.2).
     */
    /** "Turn the kiosk back on?" was answered with "Not now". */
    fun dismissReenableOffer() = _ui.update { it.copy(reenableOffer = false) }

    fun onKioskResumed() {
        // Someone opened the kiosk app while it is turned off: offer to turn it back on.
        if (state.unlocked && state.admin == null && !state.pinPrompt) _ui.update { it.copy(reenableOffer = true) }
        val s = state
        val reason = expectedReturn
        expectedReturn = null
        if (s.surface != Surface.APP || s.admin != null || s.unlocked || s.wizard) return
        val tile = cfg.tiles.firstOrNull { it.id == s.appTileId }
        _ui.update { it.copy(surface = Surface.HOME, appTileId = null) }
        when (reason) {
            // Exit gesture over the app: the PIN prompt decides; cancel or closing the panel relaunches it.
            "admin" -> return
            // Idle warning is on screen: "Continue" or the session reset decides what happens.
            "idle" -> return
            "foreign" -> {
                relaunchJob?.cancel()
                relaunchJob = scope.launch { delay(500); resumeSingleAppTile() }
                return
            }
        }
        if (tile == null || cfg.tiles.size != 1) return
        val now = System.currentTimeMillis()
        // Only quick exits count towards a crash loop; a visitor pressing Home after using the app does not.
        if (now - lastAppLaunchAt < 30_000) appCrashTimes.addLast(now)
        while (appCrashTimes.isNotEmpty() && now - appCrashTimes.first() > 10 * 60_000) appCrashTimes.removeFirst()
        Graph.log.log(Level.WARNING, "apps", "app_closed", "App ${tile.packageName} left the screen", mapOf("count10min" to appCrashTimes.size))
        val delays = listOf(2000L, 2000L, 5000L, 15000L, 30000L)
        val unavailable = appCrashTimes.size >= 5 && now - lastAppLaunchAt < 30_000
        if (unavailable) Graph.log.log(Level.PROBLEM, "apps", "app_crash_loop", "App ${tile.packageName} closed 5 times in 10 minutes")
        _ui.update { it.copy(appUnavailable = unavailable) }
        relaunchJob?.cancel()
        relaunchJob = scope.launch {
            delay(if (unavailable) 60_000 else delays[(appCrashTimes.size - 1).coerceIn(0, delays.lastIndex)])
            lastAppLaunchAt = 0
            if (state.surface == Surface.HOME && state.admin == null && !state.pinPrompt && !state.unlocked) launchApp(tile, clearTask = false)
        }
    }

    fun bringToFront() {
        val i = Intent(context, KioskActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
        runCatching { context.startActivity(i) }
    }

    // ---------------------------------------------------------------- screensaver and screen

    fun startScreensaver(reason: String) {
        if (state.screensaver) return
        _ui.update { it.copy(screensaver = true, idleWarningEndsAt = 0) }
        Graph.log.log(Level.INFO, "power", "screensaver_on", "Screensaver started ($reason)")
        Graph.bridgeEvent("screensaver", mapOf("active" to true))
        Graph.mqttEvent("screensaver", mapOf("active" to true))
    }

    fun stopScreensaver(reason: String) {
        if (!state.screensaver) return
        _ui.update { it.copy(screensaver = false) }
        lastActivityAt = System.currentTimeMillis()
        Graph.log.log(Level.INFO, "power", "screensaver_off", "Screensaver stopped ($reason)")
        Graph.bridgeEvent("screensaver", mapOf("active" to false))
        Graph.mqttEvent("screensaver", mapOf("active" to false))
    }

    fun onMotion() {
        Graph.log.statIncrement("motion")
        Graph.bridgeEvent("motion", null)
        Graph.mqttEvent("motion", null)
        if (state.screensaver && cfg.bool("motion.stopScreensaver")) stopScreensaver("motion")
        if (cfg.bool("motion.resetIdle")) lastActivityAt = System.currentTimeMillis()
    }

    fun screenOffCommand(): Boolean {
        if (Graph.lockdown.screenOff()) return true
        _ui.update { it.copy(keepScreenOn = false, dimmed = true) }
        return false
    }

    fun screenOnCommand() {
        lastActivityAt = System.currentTimeMillis()
        _ui.update { it.copy(keepScreenOn = true, dimmed = false, screensaver = false) }
        val i = Intent(context, KioskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            .putExtra(KioskActivity.EXTRA_WAKE, true)
        runCatching { context.startActivity(i) }
    }

    // ---------------------------------------------------------------- overlays

    fun showMessage(text: String, dismissible: Boolean, seconds: Int) {
        _ui.update { it.copy(message = VisitorMessage(text.take(500), dismissible, if (seconds > 0) System.currentTimeMillis() + seconds * 1000L else 0)) }
        stopScreensaver("message")
    }

    fun hideMessage() = _ui.update { it.copy(message = null) }

    fun setMaintenance(on: Boolean, text: String = "") {
        _ui.update { it.copy(maintenance = if (on) text else null) }
        Graph.log.log(Level.INFO, "maintenance", if (on) "maintenance_on" else "maintenance_off", if (on) "Maintenance mode on" else "Maintenance mode off")
        if (on) stopScreensaver("maintenance")
    }

    fun toast(text: String) = _ui.update { it.copy(toast = text, toastAt = System.currentTimeMillis()) }

    fun setSafeMode(on: Boolean) = _ui.update { it.copy(safeMode = on) }

    // ---------------------------------------------------------------- administrator

    fun onExitGesture() {
        if (state.admin != null || state.wizard) return
        lastAdminActivityAt = System.currentTimeMillis()
        Graph.log.log(Level.INFO, "kiosk", "exit_gesture", "Exit gesture recognised")
        _ui.update { it.copy(pinPrompt = true, pinSetupRequired = !Graph.secrets.isPinSet, screensaver = false, idleWarningEndsAt = 0) }
    }

    fun cancelPin() {
        _ui.update { it.copy(pinPrompt = false) }
        resumeSingleAppTile()
    }

    fun onPinAccepted() {
        lastAdminActivityAt = System.currentTimeMillis()
        Graph.log.log(Level.INFO, "kiosk", "admin_login", "Administrator signed in on the tablet")
        _ui.update { it.copy(pinPrompt = false, pinSetupRequired = false, admin = AdminScreen.OVERVIEW) }
    }

    fun onAdminActivity() {
        lastAdminActivityAt = System.currentTimeMillis()
    }

    fun openAdmin(screen: AdminScreen) {
        lastAdminActivityAt = System.currentTimeMillis()
        _ui.update { it.copy(admin = screen) }
    }

    fun closeAdmin() {
        lastActivityAt = System.currentTimeMillis()
        _ui.update { it.copy(admin = null, gestureTest = false) }
        Graph.lockdown.applyPolicies(cfg)
        resumeSingleAppTile()
    }

    fun setGestureTest(on: Boolean) = _ui.update { it.copy(gestureTest = on) }

    fun finishWizard() {
        devicePrefs.edit().putBoolean("setupDone", true).apply()
        _ui.update { it.copy(wizard = false, admin = null) }
        Graph.lockdown.applyPolicies(cfg)
        goToStart()
    }

    fun startWizard() = _ui.update { it.copy(wizard = true, admin = null) }

    /** [minutes] until the kiosk turns itself back on; 0 = until turned back on by hand. */
    fun markUnlocked(minutes: Int) {
        // The admin panel closes: whoever opens the kiosk app from the launcher must not land in it without the PIN.
        _ui.update { it.copy(unlocked = true, admin = null, reenableOffer = false, relockAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0) }
    }

    fun relock() {
        if (!state.unlocked && !Graph.lockdown.unlockedByAdmin) return
        Graph.lockdown.relock(cfg)
        _ui.update { it.copy(unlocked = false, relockAt = 0, admin = null, reenableOffer = false) }
        bringToFront()
        goToStart()
    }

    fun settingsApplied() {
        // Tile list or allow-list may have changed: keep lock task packages in sync.
        Graph.lockdown.applyPolicies(cfg)
        val s = state
        if (s.surface == Surface.SITE && cfg.tiles.none { it.id == s.siteTileId }) goToStart()
        if (s.surface == Surface.HOME && cfg.tiles.size == 1 && cfg.bool("home.autoOpenSingleTile") && s.admin == null && !s.wizard) goToStart()
    }

    fun notice(textRu: String, textEn: String) = toast(tr(textRu, textEn))
}
