package app.tabletkiosk.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import app.tabletkiosk.BuildConfig
import app.tabletkiosk.Graph
import app.tabletkiosk.core.JsonCodec
import app.tabletkiosk.core.sha256Hex
import app.tabletkiosk.log.Level
import app.tabletkiosk.log.TechLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class UpdateManifest(
    val versionCode: Int,
    val versionName: String = "",
    val apkUrl: String,
    val sha256: String,
    val minSdk: Int = 0,
    val channel: String = "stable",
    val notes: String = "",
)

@Serializable
data class UpdateState(
    val lastCheck: Long = 0,
    val lastResult: String = "",
    val availableVersion: String = "",
    val availableCode: Int = 0,
    val downloaded: Boolean = false,
    val installing: Boolean = false,
)

/**
 * Self-update (spec 14.1). Cable updates are the reliable path in v1; network updates are optional
 * and may be blocked by Google's developer verification from 2027, in which case the failure is
 * logged once per file and not retried.
 */
class Updater(private val context: Context) {

    private val dir = File(context.filesDir, "updates").apply { mkdirs() }
    private val apk = File(dir, "pending.apk")
    private val prefs = context.getSharedPreferences("updater", 0)
    private val _state = MutableStateFlow(
        UpdateState(
            lastCheck = prefs.getLong("lastCheck", 0), lastResult = prefs.getString("lastResult", "") ?: "",
            downloaded = apk.exists(),
        ),
    )
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    fun hasDownloaded(): Boolean = apk.exists() && !_state.value.installing

    private fun rejected(hash: String) = prefs.getStringSet("rejected", emptySet())!!.contains(hash)
    private fun reject(hash: String) = prefs.edit().putStringSet("rejected", prefs.getStringSet("rejected", emptySet())!! + hash).apply()

    private fun setResult(text: String) {
        prefs.edit().putLong("lastCheck", System.currentTimeMillis()).putString("lastResult", text).apply()
        _state.update { it.copy(lastCheck = System.currentTimeMillis(), lastResult = text) }
    }

    suspend fun checkNow(): Map<String, Any?> = withContext(Dispatchers.IO) {
        val c = Graph.config.current
        val url = c.str("update.auto.manifestUrl")
        if (url.isBlank()) return@withContext mapOf("ok" to false, "error" to "no manifest address")
        runCatching {
            require(url.startsWith("https://")) { "manifest must be https" }
            val text = httpGet(url)
            val m = JsonCodec.decodeFromString<UpdateManifest>(text)
            if (m.channel != c.str("update.auto.channel")) {
                setResult("channel ${m.channel} skipped"); return@runCatching mapOf("ok" to true, "update" to false)
            }
            _state.update { it.copy(availableVersion = m.versionName, availableCode = m.versionCode) }
            if (m.versionCode <= BuildConfig.VERSION_CODE || m.minSdk > android.os.Build.VERSION.SDK_INT) {
                setResult("up to date"); return@runCatching mapOf("ok" to true, "update" to false)
            }
            if (rejected(m.sha256.lowercase())) {
                setResult("version ${m.versionName} was rejected earlier"); return@runCatching mapOf("ok" to true, "update" to false)
            }
            require(m.apkUrl.startsWith("https://")) { "APK must be https" }
            download(m.apkUrl, apk)
            val hash = sha256Hex(apk)
            if (!hash.equals(m.sha256, ignoreCase = true)) {
                apk.delete()
                error("checksum mismatch")
            }
            _state.update { it.copy(downloaded = true) }
            setResult("downloaded ${m.versionName}")
            Graph.log.log(Level.INFO, "maintenance", "update_downloaded", "Update ${m.versionName} downloaded")
            Graph.mqttStateChanged()
            mapOf("ok" to true, "update" to true, "version" to m.versionName)
        }.getOrElse {
            setResult("error: ${it.message}")
            Graph.log.log(Level.WARNING, "maintenance", "update_check_failed", "Update check failed: ${it.message}")
            mapOf("ok" to false, "error" to it.message)
        }
    }

    /** APK uploaded through the web panel (spec 14.1). */
    fun acceptUpload(file: File, installNow: Boolean): String {
        val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: run { file.delete(); error("not an APK") }
        require(info.packageName == context.packageName) { "APK is for another app (${info.packageName})" }
        @Suppress("DEPRECATION")
        val code = info.longVersionCode
        require(code >= BuildConfig.VERSION_CODE) { "older version ($code) cannot be installed" }
        require(!rejected(sha256Hex(file))) { "this file was rejected by the system before" }
        file.copyTo(apk, overwrite = true)
        file.delete()
        _state.update { it.copy(downloaded = true, availableVersion = info.versionName ?: "", availableCode = code.toInt()) }
        Graph.log.log(Level.INFO, "maintenance", "update_uploaded", "Update ${info.versionName} uploaded")
        if (installNow) installDownloaded()
        return info.versionName ?: code.toString()
    }

    /** Full mode installs silently; light mode asks for confirmation on the screen. */
    fun installDownloaded(): Boolean {
        if (!apk.exists()) return false
        if (_state.value.installing) return true
        val pi = context.packageManager.packageInstaller
        return runCatching {
            Graph.config.exportJson().let { File(dir, "config-before-update.json").writeText(it) }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = pi.createSession(params)
            pi.openSession(id).use { session ->
                session.openWrite("kiosk.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; session.fsync(out) }
                val intent = Intent(context, InstallResultReceiver::class.java).putExtra("hash", sha256Hex(apk))
                val sender = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                Graph.markCleanShutdown()
                session.commit(sender.intentSender)
            }
            _state.update { it.copy(installing = true) }
            Graph.log.log(Level.INFO, "maintenance", "update_installing", "Installing update")
            true
        }.getOrElse {
            Graph.log.log(Level.PROBLEM, "maintenance", "update_failed", "Update could not start: ${it.message}")
            false
        }
    }

    fun onInstallResult(status: Int, message: String?, hash: String?, confirm: Intent?) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(confirm) }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                apk.delete()
                _state.update { it.copy(installing = false, downloaded = false) }
            }
            else -> {
                _state.update { it.copy(installing = false) }
                hash?.let { reject(it) }
                apk.delete()
                _state.update { it.copy(downloaded = false) }
                setResult("install failed: $message")
                Graph.log.log(Level.PROBLEM, "maintenance", "update_failed", "Update rejected by the system: $message (status $status)")
            }
        }
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            require(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
            return conn.inputStream.bufferedReader().use { it.readText() }.take(100_000)
        } finally {
            conn.disconnect()
        }
    }

    private fun download(url: String, target: File) {
        val tmp = File(target.parentFile, "download.tmp")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        try {
            require(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
        } finally {
            conn.disconnect()
        }
        tmp.renameTo(target)
        TechLog.i("updater", "downloaded ${target.length()} bytes")
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Graph.init(context)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        Graph.updater.onInstallResult(status, msg, intent.getStringExtra("hash"), confirm)
    }
}
