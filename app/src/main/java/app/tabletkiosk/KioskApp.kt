package app.tabletkiosk

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Process
import app.tabletkiosk.alerts.Alerts
import app.tabletkiosk.browser.BrowserController
import app.tabletkiosk.commands.CommandBus
import app.tabletkiosk.config.ConfigRepository
import app.tabletkiosk.config.Source
import app.tabletkiosk.browser.TileHealth
import app.tabletkiosk.core.randomId
import app.tabletkiosk.lockdown.Lockdown
import app.tabletkiosk.log.EventLog
import app.tabletkiosk.log.Level
import app.tabletkiosk.log.TechLog
import app.tabletkiosk.maintenance.Maintenance
import app.tabletkiosk.motion.MotionDetector
import app.tabletkiosk.power.ScreenPower
import app.tabletkiosk.power.Sound
import app.tabletkiosk.remote.MqttBridge
import app.tabletkiosk.remote.WebServer
import app.tabletkiosk.secrets.SecretStore
import app.tabletkiosk.service.KioskService
import app.tabletkiosk.state.DeviceStateMonitor
import app.tabletkiosk.state.MediaLibrary
import app.tabletkiosk.watch.OverlayManager
import app.tabletkiosk.ui.KioskActivity
import app.tabletkiosk.ui.KioskController
import app.tabletkiosk.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.JsonElement
import kotlin.system.exitProcess

class KioskApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
    }

    /** Memory pressure (spec 16.3): free WebView memory; repeated warnings reload the page at the next idle moment. */
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level < android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return
        Graph.memoryWarning()
    }
}

/** Manual dependency graph; every subsystem is created once per process. */
object Graph {
    lateinit var app: Context
        private set
    lateinit var log: EventLog
        private set
    lateinit var config: ConfigRepository
        private set
    lateinit var secrets: SecretStore
        private set
    lateinit var lockdown: Lockdown
        private set
    lateinit var state: DeviceStateMonitor
        private set
    lateinit var controller: KioskController
        private set
    lateinit var browser: BrowserController
        private set
    lateinit var commands: CommandBus
        private set
    lateinit var sound: Sound
        private set
    lateinit var power: ScreenPower
        private set
    lateinit var mqtt: MqttBridge
        private set
    lateinit var server: WebServer
        private set
    lateinit var updater: Updater
        private set
    lateinit var maintenance: Maintenance
        private set
    lateinit var alerts: Alerts
        private set
    lateinit var motion: MotionDetector
        private set
    lateinit var overlay: OverlayManager
        private set
    lateinit var media: MediaLibrary
        private set

    /** Set by the visible kiosk activity; captures its own window only (spec 13.2). */
    @Volatile
    var screenshotProvider: (suspend () -> ByteArray?)? = null

    suspend fun screenshot(): ByteArray? = screenshotProvider?.invoke()

    val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var initialized = false

    lateinit var deviceId: String
        private set

    val deviceName: String
        get() = config.current.str("device.name").ifBlank { "Kiosk-${deviceId.take(4).uppercase()}" }

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        initialized = true
        app = context.applicationContext
        val prefs = app.getSharedPreferences("device", 0)
        deviceId = prefs.getString("id", null) ?: randomId(10).also { prefs.edit().putString("id", it).apply() }

        log = EventLog(app)
        TechLog.i("app", "process start")
        config = ConfigRepository(app, log)
        secrets = SecretStore(app)
        lockdown = Lockdown(app, log)
        state = DeviceStateMonitor(app)
        browser = BrowserController(app)
        controller = KioskController(app)
        commands = CommandBus()
        sound = Sound(app)
        power = ScreenPower(app)
        alerts = Alerts(app)
        mqtt = MqttBridge(app)
        server = WebServer(app)
        updater = Updater(app)
        maintenance = Maintenance(app)
        motion = MotionDetector(app)
        overlay = OverlayManager(app)
        media = MediaLibrary(app)

        state.start()
        browser.start()
        controller.start()
        power.start()
        alerts.start()
        TileHealth.start(io)

        recordStart(prefs)
        importProvisionedConfig()
        config.onChanged = { changes, source -> onConfigChanged(changes, source) }
        lockdown.applyPolicies(config.current)
        KioskService.start(app)
    }

    /** Detects a restart after a crash or an unexpected power-off (spec 13.5, 16.2). */
    private fun recordStart(prefs: android.content.SharedPreferences) {
        val cleanShutdown = prefs.getBoolean("cleanShutdown", true)
        val lastBoot = prefs.getLong("bootCount", -1)
        val bootCount = runCatching {
            android.provider.Settings.Global.getInt(app.contentResolver, android.provider.Settings.Global.BOOT_COUNT)
        }.getOrDefault(0).toLong()
        val crashes = prefs.getString("crashTimes", "")!!.split(',').mapNotNull { it.toLongOrNull() }
            .filter { System.currentTimeMillis() - it < 5 * 60_000 }
        if (bootCount != lastBoot) {
            log.log(Level.INFO, "lifecycle", "device_boot", "Tablet started")
            if (!cleanShutdown && lastBoot >= 0) {
                log.log(Level.PROBLEM, "lifecycle", "unexpected_shutdown", "The tablet was switched off unexpectedly")
            }
        } else if (!cleanShutdown) {
            log.log(Level.WARNING, "lifecycle", "app_restarted", "The app restarted after a stop")
        } else {
            log.log(Level.INFO, "lifecycle", "app_start", "App started")
        }
        prefs.edit().putLong("bootCount", bootCount).putBoolean("cleanShutdown", false).apply()
        if (crashes.size >= 3) {
            log.log(Level.PROBLEM, "lifecycle", "crash_loop", "Three crashes in five minutes: safe configuration")
            controller.setSafeMode(true)
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                log.log(Level.PROBLEM, "lifecycle", "app_crash", "Crash: ${e.javaClass.simpleName}: ${e.message}".take(500))
                val list = (crashes + System.currentTimeMillis()).takeLast(5).joinToString(",")
                prefs.edit().putString("crashTimes", list).commit()
            }
            previous?.uncaughtException(t, e)
        }
    }

    /**
     * Initial configuration pushed by tools/provision.sh over the cable (spec 5.1). Physical access
     * with an accepted debugging key is trusted, so remote-access switches may be set too.
     */
    private fun importProvisionedConfig() {
        val f = java.io.File(app.getExternalFilesDir(null) ?: return, "provision-config.json")
        if (!f.exists()) return
        val result = config.parseImport(f.readText()).map { config.applyImport(it, Source.IMPORT, confirmedOnDevice = true) }
        f.delete()
        result.onSuccess { r ->
            log.log(if (r.ok) Level.INFO else Level.WARNING, "settings", "provision_import",
                if (r.ok) "Initial configuration imported (${r.applied.size} settings)" else "Initial configuration rejected: ${r.errors}")
        }.onFailure { log.log(Level.WARNING, "settings", "provision_import", "Initial configuration unreadable: ${it.message}") }
    }

    fun markCleanShutdown() {
        app.getSharedPreferences("device", 0).edit().putBoolean("cleanShutdown", true).commit()
    }

    private fun onConfigChanged(changes: Map<String, JsonElement>, source: Source) {
        if (changes.keys.any { it.startsWith("tiles") || it.startsWith("lockdown.") || it.startsWith("maintenance.system") || it == "network.keepWifiOn" }) {
            lockdown.applyPolicies(config.current)
        }
        if (changes.containsKey("network.bluetooth")) lockdown.applyBluetooth(config.current)
        if (changes.containsKey("tiles")) {
            TileHealth.checkSoon()
            // An automatic fix (http for a local site) must not pull the visitor out of the site.
            if (source != Source.SYSTEM) controller.onTilesChanged()
        }
        if (changes.keys.any { it.startsWith("log.verbose") }) {
            TechLog.verboseUntil = if (config.current.bool("log.verbose")) System.currentTimeMillis() + 3_600_000 else 0
        }
        mqtt.onConfigChanged(changes, source)
        server.onConfigChanged(changes)
    }

    // ---- helpers used across subsystems ----

    fun bridgeEvent(name: String, data: Any?) = runCatching { browser.bridge.emit(name, data) }

    fun mqttEvent(name: String, data: Map<String, Any?>?) = runCatching { mqtt.publishEvent(name, data) }

    fun mqttStateChanged() = runCatching { mqtt.requestStatePublish() }

    fun motionPaused(paused: Boolean) = runCatching { motion.setExternalCameraUse(paused) }

    fun overlayForeground(pkg: String) = runCatching { overlay.onForeground(pkg) }

    private var memoryWarnings = ArrayDeque<Long>()

    fun memoryWarning() {
        val now = System.currentTimeMillis()
        memoryWarnings.addLast(now)
        while (memoryWarnings.isNotEmpty() && now - memoryWarnings.first() > 30 * 60_000) memoryWarnings.removeFirst()
        log.log(Level.WARNING, "lifecycle", "memory_low", "The system reports low memory")
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            browser.webView?.clearCache(false)
            if (memoryWarnings.size >= 3) {
                memoryWarnings.clear()
                controller.reloadWhenIdle()
            }
        }
    }

    /** Strips query strings from addresses written to the log (spec 15.2). */
    fun redactUrl(url: String?): String {
        if (url == null) return ""
        return if (config.current.bool("log.stripUrlQuery")) url.substringBefore('?').substringBefore('#') else url
    }

    fun publicInfo(): Map<String, Any?> {
        val sys = state.systemInfo()
        return mapOf(
            "name" to deviceName,
            "id" to deviceId,
            "appVersion" to sys.appVersion,
            "androidVersion" to sys.androidVersion,
            "model" to "${sys.manufacturer} ${sys.model}",
            "mode" to lockdown.mode.name.lowercase(),
        )
    }

    fun publicState(): Map<String, Any?> {
        val s = state.current
        val c = config.current
        return mapOf(
            "battery" to s.batteryPercent,
            "charging" to s.plugged,
            "online" to s.online,
            "network" to s.transport,
            "brightness" to c.power("screen.brightness", s.plugged),
            "screenOn" to s.screenOn,
            "language" to c.language,
        )
    }

    fun restartApp(reason: String) {
        log.log(Level.WARNING, "lifecycle", "app_restart", "Restarting the app ($reason)")
        markCleanShutdown()
        val i = Intent(app, KioskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val pi = android.app.PendingIntent.getActivity(app, 7, i, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_CANCEL_CURRENT)
        val am = app.getSystemService(android.app.AlarmManager::class.java)
        runCatching { am.set(android.app.AlarmManager.ELAPSED_REALTIME, android.os.SystemClock.elapsedRealtime() + 800, pi) }
        Process.killProcess(Process.myPid())
        exitProcess(0)
    }
}
