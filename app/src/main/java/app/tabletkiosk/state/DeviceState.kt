package app.tabletkiosk.state

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.webkit.WebView
import app.tabletkiosk.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import java.net.Inet4Address

@Serializable
data class DeviceSnapshot(
    val batteryPercent: Int = 100,
    val charging: Boolean = false,
    val plugged: Boolean = false,
    val batteryTempC: Float = 0f,
    val online: Boolean = false,
    val validated: Boolean = false,
    val transport: String = "none",
    val wifiSsid: String = "",
    val wifiRssi: Int = 0,
    val ip: String = "",
    val lastOfflineAt: Long = 0,
    val offlineSince: Long = 0,
    val screenOn: Boolean = true,
    val foregroundPackage: String = "",
    val freeStorageBytes: Long = 0,
    val totalStorageBytes: Long = 0,
    val appMemoryBytes: Long = 0,
    val deviceAvailMemBytes: Long = 0,
    val lowMemory: Boolean = false,
    val bootElapsedMs: Long = 0,
    val appStartedAt: Long = 0,
)

@Serializable
data class SystemInfo(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdk: Int,
    val securityPatch: String,
    val webViewVersion: String,
    val appVersion: String,
    val appVersionCode: Int,
)

/** Single source for device state (spec 18.3 rule 4): read by status, REST, MQTT and the bridge. */
class DeviceStateMonitor(private val context: Context) {

    private val _state = MutableStateFlow(DeviceSnapshot(appStartedAt = System.currentTimeMillis()))
    val state: StateFlow<DeviceSnapshot> = _state.asStateFlow()
    val current: DeviceSnapshot get() = _state.value

    private val cm = context.getSystemService(ConnectivityManager::class.java)

    fun start() {
        context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { updateBattery(it) }
        context.registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF)
        })
        val pm = context.getSystemService(PowerManager::class.java)
        _state.update { it.copy(screenOn = pm.isInteractive) }
        cm.registerNetworkCallback(
            NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
            netCallback,
        )
        cm.registerDefaultNetworkCallback(defaultCallback)
        refreshResources()
    }

    fun setForeground(pkg: String) {
        if (pkg.isNotBlank() && pkg != _state.value.foregroundPackage) _state.update { it.copy(foregroundPackage = pkg) }
    }

    fun refreshResources() {
        val stat = StatFs(context.filesDir.absolutePath)
        val am = context.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val rt = Runtime.getRuntime()
        val pss = runCatching {
            am.getProcessMemoryInfo(intArrayOf(android.os.Process.myPid())).firstOrNull()?.totalPss?.toLong()?.times(1024)
        }.getOrNull() ?: (rt.totalMemory() - rt.freeMemory())
        _state.update {
            it.copy(
                freeStorageBytes = stat.availableBytes,
                totalStorageBytes = stat.totalBytes,
                appMemoryBytes = pss,
                deviceAvailMemBytes = mi.availMem,
                lowMemory = mi.lowMemory,
                bootElapsedMs = SystemClock.elapsedRealtime(),
            )
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = updateBattery(intent)
    }

    private fun updateBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val temp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else _state.value.batteryPercent
        _state.update {
            it.copy(
                batteryPercent = percent,
                charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
                plugged = plugged,
                batteryTempC = temp,
            )
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            _state.update { it.copy(screenOn = intent.action == Intent.ACTION_SCREEN_ON) }
        }
    }

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = refreshNetwork()
        override fun onLost(network: Network) = refreshNetwork()
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = refreshNetwork()
    }

    private val defaultCallback = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
        override fun onAvailable(network: Network) = refreshNetwork()
        override fun onLost(network: Network) = refreshNetwork()
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            lastWifiInfo = caps.transportInfo as? WifiInfo
            refreshNetwork()
        }
    }

    @Volatile
    private var lastWifiInfo: WifiInfo? = null

    @SuppressLint("MissingPermission")
    fun refreshNetwork() {
        val net = cm.activeNetwork
        val caps = net?.let { cm.getNetworkCapabilities(it) }
        val online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val transport = when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            else -> "other"
        }
        val ip = net?.let { cm.getLinkProperties(it) }?.linkAddresses
            ?.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }?.address?.hostAddress ?: ""
        val wifi = lastWifiInfo
        val ssid = wifi?.ssid?.trim('"')?.takeIf { it != WifiManagerUnknownSsid } ?: ""
        val now = System.currentTimeMillis()
        _state.update {
            it.copy(
                online = online,
                validated = validated,
                transport = transport,
                ip = ip,
                wifiSsid = if (transport == "wifi") ssid else "",
                wifiRssi = if (transport == "wifi") wifi?.rssi ?: 0 else 0,
                lastOfflineAt = if (it.online && !online) now else it.lastOfflineAt,
                offlineSince = if (online) 0 else if (it.offlineSince == 0L) now else it.offlineSince,
            )
        }
    }

    fun systemInfo(): SystemInfo = SystemInfo(
        manufacturer = Build.MANUFACTURER,
        model = Build.MODEL,
        androidVersion = Build.VERSION.RELEASE,
        sdk = Build.VERSION.SDK_INT,
        securityPatch = Build.VERSION.SECURITY_PATCH,
        webViewVersion = WebView.getCurrentWebViewPackage()?.versionName ?: "?",
        appVersion = BuildConfig.VERSION_NAME,
        appVersionCode = BuildConfig.VERSION_CODE,
    )

    companion object {
        private const val WifiManagerUnknownSsid = "<unknown ssid>"
    }
}
