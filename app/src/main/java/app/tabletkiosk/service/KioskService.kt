package app.tabletkiosk.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import app.tabletkiosk.Graph
import app.tabletkiosk.R
import app.tabletkiosk.core.tr
import app.tabletkiosk.log.Level
import app.tabletkiosk.log.TechLog
import app.tabletkiosk.ui.KioskActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps remote access, alerts and maintenance running (spec 13.2, 14.5).
 * Implements "sleep on battery": with the screen off and no charger the kiosk disconnects on
 * purpose and holds no wake locks (spec 9.7).
 */
class KioskService : LifecycleService() {

    override fun onCreate() {
        super.onCreate()
        Graph.init(applicationContext)
        startInForeground()
        lifecycleScope.launch {
            combine(
                Graph.state.state.map { it.screenOn to it.plugged }.distinctUntilChanged(),
                Graph.config.config.map { it.bool("power.stayConnectedInSleep") to it.bool("remote.enabled") }.distinctUntilChanged(),
            ) { (screenOn, plugged), (stay, _) -> Triple(screenOn, plugged, stay) }.collect { (screenOn, plugged, stay) ->
                val asleep = !screenOn && !plugged && !stay
                holdConnection(!screenOn && !plugged && stay)
                if (asleep) {
                    Graph.log.log(Level.INFO, "power", "sleep_disconnect", "Asleep on battery: remote access paused")
                    Graph.mqtt.goToSleep()
                    withContext(Dispatchers.IO) { Graph.server.stop() }
                } else {
                    // The first start creates the TLS certificate: never on the main thread.
                    withContext(Dispatchers.IO) { Graph.server.ensureRunning() }
                    Graph.mqtt.ensureConnected()
                    if (screenOn) Graph.maintenance.onWake()
                }
            }
        }
        lifecycleScope.launch {
            while (isActive) {
                runCatching {
                    withContext(Dispatchers.IO) { Graph.state.refreshResources() }
                    Graph.maintenance.tick()
                    Graph.alerts.periodic()
                }.onFailure { TechLog.e("service", "periodic", it) }
                delay(60_000)
            }
        }
        lifecycleScope.launch {
            // Prune the log once an hour.
            while (isActive) {
                val c = Graph.config.current
                withContext(Dispatchers.IO) {
                    runCatching { Graph.log.prune(c.int("log.retentionDays"), c.int("log.maxSizeMb"), c.int("stats.retentionDays")) }
                }
                if (TechLog.verboseUntil in 1..System.currentTimeMillis() && c.bool("log.verbose")) {
                    Graph.config.set("log.verbose", false, app.tabletkiosk.config.Source.SYSTEM)
                }
                delay(3_600_000)
            }
        }
    }

    private var wakeLock: android.os.PowerManager.WakeLock? = null
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

    /** "Stay connected while asleep" (spec 9.7): hold the CPU and Wi-Fi so MQTT keeps working. */
    @Suppress("DEPRECATION")
    private fun holdConnection(hold: Boolean) {
        if (hold) {
            if (wakeLock?.isHeld != true) {
                wakeLock = getSystemService(android.os.PowerManager::class.java)
                    .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "kiosk:stayConnected").apply { setReferenceCounted(false); acquire() }
            }
            if (wifiLock?.isHeld != true) {
                wifiLock = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
                    .createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "kiosk:stayConnected").apply { setReferenceCounted(false); acquire() }
            }
        } else {
            runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
            runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        }
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Kiosk", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        val open = PendingIntent.getActivity(this, 0, Intent(this, KioskActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_kiosk)
            .setContentTitle(tr("Киоск работает", "Kiosk is running"))
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        val types = if (Graph.lockdown.isDeviceOwner) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        runCatching { startForeground(NOTIFICATION_ID, n, types) }.recoverCatching {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        }.onFailure {
            // Not allowed right now (e.g. started from the background): stop instead of letting the
            // system kill the process for a missing startForeground call. The activity starts it again.
            TechLog.e("service", "startForeground failed", it)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onDestroy() {
        holdConnection(false)
        Graph.log.log(Level.WARNING, "lifecycle", "service_stopped", "Background service stopped")
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "kiosk"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, KioskService::class.java)) }
                .onFailure { TechLog.w("service", "could not start now; will retry from the activity", it) }
        }
    }
}

/** Starts the kiosk after boot in light mode; in full mode it is the pinned home app anyway (spec 16.1). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        Graph.init(context)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Graph.log.log(Level.INFO, "lifecycle", "update_installed", "App updated to ${Graph.state.systemInfo().appVersion}")
            Graph.mqttEvent("updateInstalled", mapOf("version" to Graph.state.systemInfo().appVersion))
        }
        KioskService.start(context)
        // Turned off "for a long time": the tablet starts as an ordinary tablet.
        if (Graph.lockdown.unlockedLong) return
        val i = Intent(context, KioskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(i) }
    }
}

/**
 * Forgotten PIN (spec 12.4). Protected by android.permission.DUMP, which the adb shell holds and
 * ordinary apps cannot obtain. It does not set a PIN; it asks for a new one at the next gesture.
 */
class PinResetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Graph.init(context)
        Graph.secrets.clearPin()
        Graph.log.log(Level.PROBLEM, "security", "pin_reset_adb", "PIN was reset from a connected computer")
        resultData = "PIN cleared: set a new one on the tablet"
    }
}
