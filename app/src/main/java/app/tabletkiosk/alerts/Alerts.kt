package app.tabletkiosk.alerts

import android.content.Context
import app.tabletkiosk.Graph
import app.tabletkiosk.core.isoTime
import app.tabletkiosk.core.jsonOf
import app.tabletkiosk.log.Event
import app.tabletkiosk.log.Level
import app.tabletkiosk.log.TechLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Alerts (spec 13.5): problem events that go out at once, as an MQTT event (for Home Assistant
 * automations) and as a signed webhook. Alerts raised offline are queued (up to 100).
 */
class Alerts(private val context: Context) {

    private var offlineStartedAt = 0L
    private var lowStorageAlerted = false
    @Volatile private var flushing = false

    fun start() {
        Graph.log.listener = { e -> onEvent(e) }
    }

    private fun onEvent(e: Event) {
        val c = Graph.config.current
        val enabled = when (e.code) {
            "battery_low", "battery_critical" -> c.bool("alerts.lowBattery")
            "charger_disconnected" -> c.bool("alerts.chargerDisconnected") && !Graph.state.current.plugged
            "page_error" -> c.bool("alerts.pageErrors") && e.level == "problem"
            "render_gone" -> c.bool("alerts.crashes") && e.level == "problem"
            "app_crash", "app_crash_loop", "crash_loop" -> c.bool("alerts.crashes")
            "pin_lockout", "panel_lockout", "pin_reset_adb" -> c.bool("alerts.pinLockout")
            "watch_disconnected", "protection_weakened", "device_owner_removed" -> c.bool("alerts.protectionWeakened")
            "update_failed" -> c.bool("alerts.updateFailed")
            "unexpected_shutdown" -> c.bool("alerts.unexpectedShutdown")
            "offline", "low_storage" -> true
            else -> false
        }
        if (!enabled) return
        val payload = jsonOf(
            "device" to Graph.deviceName,
            "deviceId" to Graph.deviceId,
            "code" to e.code,
            "level" to e.level,
            "message" to e.message,
            "time" to isoTime(e.ts),
            "data" to e.data,
        )
        Graph.mqttEvent("alert", mapOf("code" to e.code, "level" to e.level, "message" to e.message))
        if (c.str("alerts.webhook.url").isNotBlank()) {
            Graph.log.enqueueOutgoing(payload)
            flush()
        }
    }

    /** Called every minute by the service. */
    fun periodic() {
        val c = Graph.config.current
        val s = Graph.state.current
        val limitMin = c.int("alerts.offlineMin")
        if (s.screenOn && !s.online) {
            if (offlineStartedAt == 0L) offlineStartedAt = System.currentTimeMillis()
        } else if (s.online && offlineStartedAt > 0) {
            val duration = System.currentTimeMillis() - offlineStartedAt
            offlineStartedAt = 0
            if (limitMin > 0 && duration >= limitMin * 60_000L) {
                Graph.log.log(Level.PROBLEM, "network", "offline", "No network for ${duration / 60_000} min", mapOf("durationMs" to duration))
            }
        } else if (!s.screenOn) {
            // Sleep is not time without network (spec 9.7).
            offlineStartedAt = 0
        }
        val storageLimit = c.int("alerts.lowStorageMb")
        val low = storageLimit > 0 && s.freeStorageBytes in 1 until storageLimit * 1024L * 1024L
        if (low && !lowStorageAlerted) {
            lowStorageAlerted = true
            Graph.log.log(Level.PROBLEM, "lifecycle", "low_storage", "Low storage: ${s.freeStorageBytes / 1048576} MB free")
            Graph.browser.webView?.clearCache(true)
        } else if (!low) lowStorageAlerted = false
        if (s.online) flush()
    }

    fun flush() {
        if (flushing) return
        val url = Graph.config.current.str("alerts.webhook.url")
        if (url.isBlank() || !Graph.state.current.online) return
        flushing = true
        Graph.io.launch {
            try {
                for ((id, payload) in Graph.log.outgoing()) {
                    var sent = false
                    for (attempt in 1..3) {
                        if (post(url, payload)) { sent = true; break }
                        delay(attempt * 5_000L)
                    }
                    if (!sent) break
                    Graph.log.removeOutgoing(id)
                }
            } finally {
                flushing = false
            }
        }
    }

    private fun post(url: String, body: String): Boolean = runCatching {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(Graph.secrets.webhookSecret.toByteArray(), "HmacSHA256")) }
        val signature = mac.doFinal(body.toByteArray()).joinToString("") { "%02x".format(it) }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("X-Kiosk-Signature", "sha256=$signature")
        conn.setRequestProperty("X-Kiosk-Device", Graph.deviceId)
        conn.outputStream.use { it.write(body.toByteArray()) }
        val code = conn.responseCode
        conn.disconnect()
        code in 200..299
    }.onFailure { TechLog.w("alerts", "webhook failed", it) }.getOrDefault(false)

    @Suppress("unused")
    private fun JsonObject.str() = toString()
}
