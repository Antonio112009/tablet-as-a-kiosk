package app.tabletkiosk.lockdown

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.app.admin.FreezePeriod
import android.app.admin.SystemUpdatePolicy
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.os.UserManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import app.tabletkiosk.config.Config
import app.tabletkiosk.core.Text
import app.tabletkiosk.core.tr
import app.tabletkiosk.log.EventLog
import app.tabletkiosk.log.Level
import app.tabletkiosk.log.TechLog
import app.tabletkiosk.ui.KioskActivity
import app.tabletkiosk.watch.WatchService
import java.time.MonthDay

enum class LockMode { FULL, LIGHT }

enum class CapState { OK, WARN, PROBLEM, NOT_AVAILABLE }

data class Capability(val id: String, val title: Text, val state: CapState, val detail: Text? = null, val fixable: Boolean = false)

/**
 * Both lockdown modes behind one object (spec 4, 18.3 rule 3). Callers ask [mode] and
 * [capabilities] instead of checking Device Owner status themselves.
 */
class Lockdown(private val context: Context, private val log: EventLog) {

    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    val admin = ComponentName(context, AdminReceiver::class.java)
    private val home = ComponentName(context, KioskActivity::class.java)

    val isDeviceOwner: Boolean get() = dpm.isDeviceOwnerApp(context.packageName)
    val mode: LockMode get() = if (isDeviceOwner) LockMode.FULL else LockMode.LIGHT

    private val prefs = context.getSharedPreferences("lockdown", Context.MODE_PRIVATE)

    /**
     * Set while the administrator has left the kiosk (spec 12.3). A long exit ("until I turn it back
     * on") is remembered across restarts and reboots; a timed one ends with a reboot.
     */
    @Volatile
    var unlockedByAdmin: Boolean = prefs.getBoolean("unlockedLong", false)

    /** The kiosk was turned off "for a long time", until turned back on by hand. */
    val unlockedLong: Boolean get() = unlockedByAdmin && prefs.getBoolean("unlockedLong", false)

    private val restrictionMap = listOf(
        "lockdown.blockSafeBoot" to UserManager.DISALLOW_SAFE_BOOT,
        "lockdown.blockFactoryReset" to UserManager.DISALLOW_FACTORY_RESET,
        "lockdown.blockUsbTransfer" to UserManager.DISALLOW_USB_FILE_TRANSFER,
        "lockdown.blockExternalMedia" to UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA,
        "lockdown.blockAddUsers" to UserManager.DISALLOW_ADD_USER,
        "lockdown.blockDebugging" to UserManager.DISALLOW_DEBUGGING_FEATURES,
        "lockdown.blockVolumeKeys" to UserManager.DISALLOW_ADJUST_VOLUME,
        "lockdown.blockWifiConfig" to UserManager.DISALLOW_CONFIG_WIFI,
        "lockdown.blockBluetoothConfig" to UserManager.DISALLOW_CONFIG_BLUETOOTH,
    )

    /** Packages allowed inside lock task: the kiosk, tile apps and helpers (spec 8.2). */
    fun allowedPackages(cfg: Config): Set<String> =
        buildSet {
            add(context.packageName)
            cfg.tiles.filter { it.isApp }.forEach { add(it.packageName) }
            addAll(cfg.list("lockdown.helperPackages"))
        }

    /** Applies every Device Owner policy that follows from [cfg]. Idempotent. */
    fun applyPolicies(cfg: Config) {
        if (!isDeviceOwner) return
        runCatching {
            dpm.setLockTaskPackages(admin, allowedPackages(cfg).toTypedArray())
            val features = if (cfg.bool("lockdown.showPowerMenu")) DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS
            else DevicePolicyManager.LOCK_TASK_FEATURE_NONE
            dpm.setLockTaskFeatures(admin, features)

            if (!unlockedByAdmin) {
                // The tablet's launcher may still be pinned from an exit that ended with a reboot.
                systemLauncher()?.let { runCatching { dpm.clearPackagePersistentPreferredActivities(admin, it.packageName) } }
                dpm.addPersistentPreferredActivity(admin, homeFilter(), home)
            }
            for ((key, restriction) in restrictionMap) {
                // While the administrator is out of the kiosk the restrictions that would get in
                // their way (Wi-Fi, volume) are lifted; protection against tampering stays.
                val wanted = cfg.bool(key) && !(unlockedByAdmin && restriction in RELAXED_WHEN_UNLOCKED)
                if (wanted) dpm.addUserRestriction(admin, restriction) else dpm.clearUserRestriction(admin, restriction)
            }
            dpm.setStatusBarDisabled(admin, !unlockedByAdmin)
            runCatching { dpm.setKeyguardDisabled(admin, true) }
            dpm.setUninstallBlocked(admin, context.packageName, true)

            // Location only so Android reveals the Wi-Fi network name for the status screen; it is never given to pages.
            for (perm in listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES)) {
                runCatching {
                    dpm.setPermissionGrantState(admin, context.packageName, perm, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
                }
            }

            val hidden = cfg.list("lockdown.hiddenPackages").toSet()
            for (pkg in (hidden + previouslyHidden())) {
                runCatching { dpm.setApplicationHidden(admin, pkg, pkg in hidden) }
            }
            rememberHidden(hidden)

            applySystemUpdatePolicy(cfg)
            applyAutoRotate(cfg)
        }.onFailure { TechLog.e("lockdown", "applyPolicies failed", it) }
        if (cfg.bool("network.keepWifiOn")) ensureWifiOn()
    }

    private fun previouslyHidden(): Set<String> =
        context.getSharedPreferences("lockdown", 0).getStringSet("hidden", emptySet()) ?: emptySet()

    private fun rememberHidden(set: Set<String>) =
        context.getSharedPreferences("lockdown", 0).edit().putStringSet("hidden", set).apply()

    private fun applySystemUpdatePolicy(cfg: Config) {
        val window = cfg.str("maintenance.systemUpdateWindow").let { app.tabletkiosk.core.parseWindow(it) }
        val policy = when (cfg.str("maintenance.systemUpdates")) {
            "windowed" -> window?.let { SystemUpdatePolicy.createWindowedInstallPolicy(it.first, it.second) }
            "postpone" -> SystemUpdatePolicy.createPostponeInstallPolicy()
            else -> null
        }
        runCatching {
            if (policy != null) {
                val periods = cfg.freezePeriods.mapNotNull { p ->
                    runCatching {
                        FreezePeriod(MonthDay.parse("--${p.startMonthDay}"), MonthDay.parse("--${p.endMonthDay}"))
                    }.getOrNull()
                }
                if (periods.isNotEmpty()) policy.setFreezePeriods(periods)
            }
            dpm.setSystemUpdatePolicy(admin, policy)
        }.onFailure { TechLog.w("lockdown", "system update policy rejected", it) }
    }

    private fun applyAutoRotate(cfg: Config) {
        if (!cfg.bool("screen.forceAutoRotate") || cfg.str("screen.orientation") != "auto") return
        if (Settings.System.canWrite(context)) {
            runCatching { Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) }
        }
    }

    @Suppress("DEPRECATION")
    fun ensureWifiOn() {
        if (!isDeviceOwner) return
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        if (!wifi.isWifiEnabled) {
            if (wifi.setWifiEnabled(true)) log.log(Level.WARNING, "network", "wifi_reenabled", "Wi-Fi was off and has been switched back on")
        }
    }

    @Suppress("DEPRECATION", "MissingPermission")
    fun applyBluetooth(cfg: Config) {
        if (!isDeviceOwner) return
        val adapter = context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter ?: return
        runCatching {
            when (cfg.str("network.bluetooth")) {
                "keepOn" -> if (!adapter.isEnabled) adapter.enable()
                "keepOff" -> if (adapter.isEnabled) adapter.disable()
            }
        }
    }

    // ---- lock task ----

    fun isInLockTask(): Boolean =
        context.getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE

    fun enterLockTask(activity: Activity, cfg: Config) {
        if (unlockedByAdmin) return
        val pinning = mode == LockMode.LIGHT && cfg.bool("lockdown.screenPinning")
        // Right after "dpm set-device-owner" the process may have started before it was the owner and
        // never allow-listed itself; startLockTask would then fall back to user-visible screen pinning
        // (seen on a Galaxy Tab A11). Apply the policies first.
        if (mode == LockMode.FULL && !dpm.isLockTaskPermitted(context.packageName)) applyPolicies(cfg)
        if (mode == LockMode.FULL || pinning) {
            if (!isInLockTask()) runCatching { activity.startLockTask() }.onFailure { TechLog.w("lockdown", "startLockTask failed", it) }
        }
    }

    fun leaveLockTask(activity: Activity) {
        if (isInLockTask()) runCatching { activity.stopLockTask() }
    }

    /** Opens the tablet's own desktop (while the kiosk is turned off). */
    fun openDesktop() {
        val launcher = systemLauncher() ?: return
        runCatching {
            context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(launcher)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun homeFilter() = IntentFilter(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT)
    }

    /** The tablet's own launcher (One UI Home on a Samsung), not the kiosk and not the boot-time fallback. */
    fun systemLauncher(): ComponentName? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .map { it.activityInfo }
            .filter { it.packageName != context.packageName && !it.name.endsWith("FallbackHome") }
            .sortedByDescending { (it.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0 }
            .firstOrNull()?.let { ComponentName(it.packageName, it.name) }
    }

    /**
     * Administrator leaves the kiosk (spec 12.3). The kiosk is the tablet's home screen, so without more
     * the Home button would lead straight back into it: while unlocked, the tablet's own launcher is the
     * home screen, and it is opened right away.
     */
    fun unlock(activity: Activity, cfg: Config, long: Boolean = false) {
        unlockedByAdmin = true
        prefs.edit().putBoolean("unlockedLong", long).apply()
        leaveLockTask(activity)
        if (isDeviceOwner) {
            runCatching { dpm.clearPackagePersistentPreferredActivities(admin, context.packageName) }
            applyPolicies(cfg)
            systemLauncher()?.let { launcher ->
                runCatching { dpm.addPersistentPreferredActivity(admin, homeFilter(), launcher) }
                // Note: the kiosk cannot ask the launcher to put its icon on the desktop: Android sends such
                // requests to the HOME role holder, which is the kiosk itself. The icon is in the app list.
                runCatching {
                    activity.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(launcher)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
        log.log(Level.WARNING, "kiosk", "kiosk_unlocked", "Administrator left the kiosk")
    }

    fun relock(cfg: Config) {
        if (!unlockedByAdmin) return
        unlockedByAdmin = false
        prefs.edit().remove("unlockedLong").apply()
        applyPolicies(cfg) // takes the home screen back from the tablet's launcher
        log.log(Level.INFO, "kiosk", "kiosk_locked", "Kiosk locked again")
    }

    // ---- power ----

    fun screenOff(): Boolean = if (isDeviceOwner) runCatching { dpm.lockNow(); true }.getOrDefault(false) else false

    fun reboot(): Boolean = if (isDeviceOwner) runCatching { dpm.reboot(admin); true }.getOrElse {
        TechLog.e("lockdown", "reboot failed", it); false
    } else false

    /** System brightness for every app (full mode); the kiosk window also sets its own. */
    fun setSystemBrightness(percent: Int, auto: Boolean) {
        if (!isDeviceOwner) return
        runCatching {
            dpm.setSystemSetting(admin, Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (auto) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC.toString() else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL.toString())
            if (!auto) dpm.setSystemSetting(admin, Settings.System.SCREEN_BRIGHTNESS, (percent * 255 / 100).coerceIn(1, 255).toString())
        }
    }

    /** System screen-off timeout, used when a tile app is in front and the kiosk window is not. */
    fun setSystemScreenTimeout(seconds: Int) {
        val ms = if (seconds <= 0) Int.MAX_VALUE else seconds * 1000
        runCatching {
            if (isDeviceOwner) dpm.setSystemSetting(admin, Settings.System.SCREEN_OFF_TIMEOUT, ms.toString())
            else if (Settings.System.canWrite(context)) Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, ms)
        }
    }

    // ---- light mode helpers ----

    fun isDefaultHome(): Boolean {
        val rm = context.getSystemService(RoleManager::class.java)
        return rm.isRoleAvailable(RoleManager.ROLE_HOME) && rm.isRoleHeld(RoleManager.ROLE_HOME)
    }

    fun homeRoleIntent(): Intent? {
        val rm = context.getSystemService(RoleManager::class.java)
        return if (rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) rm.createRequestRoleIntent(RoleManager.ROLE_HOME) else null
    }

    fun isWatchServiceEnabled(): Boolean {
        val am = context.getSystemService(AccessibilityManager::class.java)
        val ours = ComponentName(context, WatchService::class.java).flattenToString()
        return am.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.id == ours || it.id.endsWith(WatchService::class.java.simpleName) }
    }

    /**
     * With WRITE_SECURE_SETTINGS (granted by tools/provision.sh) the kiosk can switch its own
     * watch service on without the restricted-settings dialog (spec 21.5).
     */
    fun tryEnableWatchService(): Boolean {
        if (isWatchServiceEnabled()) return true
        if (context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) return false
        return runCatching {
            val cr = context.contentResolver
            val ours = ComponentName(context, WatchService::class.java).flattenToString()
            val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val list = current.split(':').filter { it.isNotBlank() }.toMutableSet().apply { add(ours) }
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.joinToString(":"))
            Settings.Secure.putString(cr, Settings.Secure.ACCESSIBILITY_ENABLED, "1")
            true
        }.getOrDefault(false)
    }

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    fun isIgnoringBatteryOptimizations(): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    private fun hasPermission(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Rows of the "Protection" and "Permissions" blocks of the status screen (spec 15.1). */
    fun capabilities(cfg: Config): List<Capability> {
        val full = isDeviceOwner
        val list = mutableListOf<Capability>()
        list += Capability(
            "deviceOwner", Text("Владелец устройства", "Device owner"),
            if (full) CapState.OK else CapState.WARN,
            if (full) Text("полный режим", "full mode") else Text("облегчённый режим: блокировка слабее", "light mode: weaker lockdown"),
        )
        list += Capability(
            "home", Text("Домашний экран", "Home screen"),
            if (full || isDefaultHome()) CapState.OK else CapState.PROBLEM,
            if (full) Text("закреплён политикой", "pinned by policy") else if (isDefaultHome()) null
            else Text("киоск не назначен домашним экраном", "the kiosk is not the home app"),
            fixable = !full && !isDefaultHome(),
        )
        val inLock = isInLockTask()
        list += Capability(
            "lockTask", Text("Блокировка приложений (lock task)", "App lock (lock task)"),
            when {
                unlockedByAdmin -> CapState.WARN
                full && inLock -> CapState.OK
                full -> CapState.WARN
                cfg.bool("lockdown.screenPinning") -> if (inLock) CapState.OK else CapState.WARN
                else -> CapState.NOT_AVAILABLE
            },
            when {
                unlockedByAdmin -> Text("администратор вышел из киоска", "administrator left the kiosk")
                !full && !cfg.bool("lockdown.screenPinning") -> Text("только в полном режиме", "full mode only")
                else -> null
            },
        )
        val watch = isWatchServiceEnabled()
        list += Capability(
            "watch", Text("Служба наблюдения", "Watch service"),
            when {
                !cfg.bool("lockdown.watchService") -> CapState.NOT_AVAILABLE
                watch -> CapState.OK
                full -> CapState.WARN
                else -> CapState.PROBLEM
            },
            if (!watch && cfg.bool("lockdown.watchService")) Text("не включена в системе", "not enabled in the system") else null,
            fixable = !watch && cfg.bool("lockdown.watchService"),
        )
        list += Capability(
            "overlay", Text("Наложение поверх окон", "Draw over other apps"),
            if (canDrawOverlays()) CapState.OK else if (cfg.hasAppTiles) CapState.PROBLEM else CapState.WARN,
            if (!canDrawOverlays()) Text("нет жеста выхода поверх приложений и возврата из фона", "no exit gesture over apps, no return from background") else null,
            fixable = !canDrawOverlays(),
        )
        if (full) {
            val um = context.getSystemService(UserManager::class.java)
            val restrictions = um.userRestrictions
            for ((key, r) in restrictionMap) {
                if (!cfg.bool(key)) continue
                val on = restrictions.getBoolean(r)
                list += Capability("restriction:$key", Text("Запрет: $r", "Restriction: $r"), if (on || unlockedByAdmin) CapState.OK else CapState.WARN)
            }
        }
        list += Capability(
            "battery", Text("Без ограничений батареи", "Unrestricted battery use"),
            if (isIgnoringBatteryOptimizations()) CapState.OK else CapState.WARN,
            if (!isIgnoringBatteryOptimizations()) Text("система может усыпить киоск в фоне", "the system may put the kiosk to sleep in the background") else null,
            fixable = !isIgnoringBatteryOptimizations(),
        )
        list += Capability("perm:camera", Text("Камера", "Camera"), if (hasPermission(Manifest.permission.CAMERA)) CapState.OK else CapState.WARN, fixable = !hasPermission(Manifest.permission.CAMERA))
        list += Capability("perm:mic", Text("Микрофон", "Microphone"), if (hasPermission(Manifest.permission.RECORD_AUDIO)) CapState.OK else CapState.WARN, fixable = !hasPermission(Manifest.permission.RECORD_AUDIO))
        list += Capability(
            "perm:writeSettings", Text("Запись системных настроек", "Write system settings"),
            if (Settings.System.canWrite(context)) CapState.OK else CapState.WARN,
            if (!Settings.System.canWrite(context)) Text("нет автоповорота и тайм-аута экрана для приложений", "no auto-rotate and app screen timeout") else null,
            fixable = !Settings.System.canWrite(context),
        )
        return list
    }

    /** Removes every restriction and the Device Owner status (spec 4.1, "Снять управление устройством"). */
    @Suppress("DEPRECATION")
    fun removeDeviceOwner(activity: Activity?) {
        if (!isDeviceOwner) return
        log.log(Level.PROBLEM, "kiosk", "device_owner_removed", tr("Управление устройством снято", "Device management removed"))
        runCatching {
            activity?.let { leaveLockTask(it) }
            dpm.setLockTaskPackages(admin, emptyArray())
            dpm.clearPackagePersistentPreferredActivities(admin, context.packageName)
            for ((_, r) in restrictionMap) dpm.clearUserRestriction(admin, r)
            dpm.setStatusBarDisabled(admin, false)
            runCatching { dpm.setKeyguardDisabled(admin, false) }
            dpm.setUninstallBlocked(admin, context.packageName, false)
            for (pkg in previouslyHidden()) runCatching { dpm.setApplicationHidden(admin, pkg, false) }
            dpm.setSystemUpdatePolicy(admin, null)
            dpm.clearDeviceOwnerApp(context.packageName)
        }.onFailure { TechLog.e("lockdown", "removeDeviceOwner failed", it) }
    }

    companion object {
        private val RELAXED_WHEN_UNLOCKED = setOf(UserManager.DISALLOW_CONFIG_WIFI, UserManager.DISALLOW_ADJUST_VOLUME, UserManager.DISALLOW_CONFIG_BLUETOOTH)
    }
}
