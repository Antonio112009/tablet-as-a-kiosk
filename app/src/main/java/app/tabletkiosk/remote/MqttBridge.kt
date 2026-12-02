package app.tabletkiosk.remote

import android.content.Context
import app.tabletkiosk.BuildConfig
import app.tabletkiosk.Graph
import app.tabletkiosk.commands.CommandException
import app.tabletkiosk.commands.CommandSource
import app.tabletkiosk.config.Ha
import app.tabletkiosk.config.SType
import app.tabletkiosk.config.SettingDef
import app.tabletkiosk.config.Settings
import app.tabletkiosk.config.Source
import app.tabletkiosk.core.JsonCodec
import app.tabletkiosk.core.isoTime
import app.tabletkiosk.core.jsonOf
import app.tabletkiosk.core.toJson
import app.tabletkiosk.log.Level
import app.tabletkiosk.log.TechLog
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLSocketFactory

enum class MqttStatus { DISABLED, CONNECTING, CONNECTED, SLEEPING, ERROR }

data class MqttInfo(val status: MqttStatus = MqttStatus.DISABLED, val detail: String = "", val since: Long = 0)

/**
 * MQTT client and Home Assistant integration (spec 13.4). Home Assistant on a Raspberry Pi in the
 * same network is the main remote control path: commands, switches and parameters.
 */
class MqttBridge(private val context: Context) {

    private var client: MqttAsyncClient? = null
    private val _info = MutableStateFlow(MqttInfo())
    val info: StateFlow<MqttInfo> = _info.asStateFlow()

    private var stateJob: Job? = null
    @Volatile private var statePending = false
    @Volatile private var sleeping = false
    /** Keys changed locally while disconnected: published before subscribing so they win (last change wins). */
    private val pendingLocal = ConcurrentHashMap.newKeySet<String>()
    private var lastMotionAt = 0L

    private val cfg get() = Graph.config.current
    val base: String get() = cfg.str("mqtt.baseTopic").ifBlank { "kiosk/${Graph.deviceId}" }.trimEnd('/')
    private val haPrefix get() = cfg.str("mqtt.ha.prefix").ifBlank { "homeassistant" }.trimEnd('/')
    private val nodeId get() = "kiosk_${Graph.deviceId}"

    private fun wanted(): Boolean = cfg.bool("remote.enabled") && cfg.bool("mqtt.enabled") && cfg.str("mqtt.host").isNotBlank()

    /**
     * Every connect, disconnect and sleep runs on one single-threaded dispatcher, so there is never
     * more than one live client (two clients with one client ID would kick each other off the broker).
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val serial = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1))
    private var generation = 0
    private var retryJob: Job? = null

    fun ensureConnected() {
        sleeping = false
        serial.launch { ensureConnectedNow() }
    }

    private suspend fun ensureConnectedNow() {
        if (sleeping) return
        if (!wanted()) {
            closeClient(); _info.value = MqttInfo(MqttStatus.DISABLED); return
        }
        if (client?.isConnected == true) return
        connectNow()
    }

    private suspend fun connectNow() {
        retryJob?.cancel()
        closeClient()
        val gen = ++generation
        val c = cfg
        val scheme = if (c.bool("mqtt.tls")) "ssl" else "tcp"
        val uri = "$scheme://${c.str("mqtt.host").trim()}:${c.int("mqtt.port")}"
        val clientId = c.str("mqtt.clientId").ifBlank { "kiosk-${Graph.deviceId}" }
        _info.value = MqttInfo(MqttStatus.CONNECTING, uri, System.currentTimeMillis())
        runCatching {
            val cl = MqttAsyncClient(uri, clientId, MemoryPersistence())
            cl.setCallback(callback)
            val opts = MqttConnectOptions().apply {
                isAutomaticReconnect = true
                isCleanSession = true
                keepAliveInterval = 60
                connectionTimeout = 15
                maxReconnectDelay = 60_000
                // Home Assistant discovery publishes ~100 retained configs at once; Paho's default is 10 in flight.
                maxInflight = 500
                c.str("mqtt.username").takeIf { it.isNotBlank() }?.let { userName = it }
                Graph.secrets.mqttPassword?.let { password = it.toCharArray() }
                if (c.bool("mqtt.tls")) socketFactory = SSLSocketFactory.getDefault()
                setWill("$base/availability", "offline".toByteArray(), 1, true)
            }
            client = cl
            cl.connect(opts).waitForCompletion(20_000)
        }.onFailure {
            _info.value = MqttInfo(MqttStatus.ERROR, describe(it), System.currentTimeMillis())
            TechLog.w("mqtt", "connect failed", it)
            closeClient()
            // Paho retries by itself only after a first successful connection; retry ourselves.
            retryJob = serial.launch {
                delay(30_000)
                if (gen == generation && wanted() && !sleeping && client?.isConnected != true) connectNow()
            }
        }
    }

    private fun describe(t: Throwable): String {
        val msg = (t.cause?.message ?: t.message ?: t.javaClass.simpleName)
        return when {
            msg.contains("Not authorized", true) || msg.contains("bad user name", true) -> "auth"
            msg.contains("refused", true) || msg.contains("Unable to connect", true) -> "unreachable"
            else -> msg
        }
    }

    /** Stops the current client for good, including a connect still in progress and its auto-reconnect. */
    private fun closeClient() {
        val c = client ?: return
        client = null
        stateJob?.cancel()
        runCatching { c.setCallback(null) }
        runCatching { if (c.isConnected) c.disconnect(2000).waitForCompletion(3000) }
        runCatching { c.disconnectForcibly(500, 500) }
        runCatching { c.close(true) }
    }

    fun disconnect() {
        serial.launch { retryJob?.cancel(); closeClient() }
    }

    /** Reconnect with new credentials or settings, in order with everything else. */
    fun reconnect() {
        serial.launch { closeClient(); ensureConnectedNow() }
    }

    /** Sleep on battery (spec 9.7): say goodbye explicitly, then close the connection. */
    fun goToSleep() {
        sleeping = true
        serial.launch {
            retryJob?.cancel()
            val c = client
            if (c != null) {
                runCatching {
                    if (c.isConnected) {
                        publish("$base/state", stateJson(sleeping = true).toString(), retain = true)
                        publish("$base/sleeping", "ON", retain = true)
                        publish("$base/availability", "offline", retain = true)?.waitForCompletion(5000)
                    }
                }
            }
            // The screen may have come back on while saying goodbye: then stay connected.
            if (!sleeping) {
                ensureConnectedNow(); return@launch
            }
            closeClient()
            _info.value = MqttInfo(MqttStatus.SLEEPING, "", System.currentTimeMillis())
        }
    }

    private val callback = object : MqttCallbackExtended {
        override fun connectComplete(reconnect: Boolean, serverURI: String) {
            _info.value = MqttInfo(MqttStatus.CONNECTED, serverURI, System.currentTimeMillis())
            Graph.log.log(Level.INFO, "remote", "mqtt_connected", "Connected to the MQTT broker", mapOf("reconnect" to reconnect))
            Graph.io.launch { runCatching { onConnected() }.onFailure { TechLog.e("mqtt", "onConnected", it) } }
        }

        override fun connectionLost(cause: Throwable?) {
            if (sleeping) return
            _info.value = MqttInfo(MqttStatus.CONNECTING, cause?.message ?: "", System.currentTimeMillis())
            TechLog.w("mqtt", "connection lost", cause)
        }

        override fun messageArrived(topic: String, message: MqttMessage) {
            Graph.io.launch { runCatching { onMessage(topic, message) }.onFailure { TechLog.e("mqtt", "message $topic", it) } }
        }

        override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
    }

    private fun onConnected() {
        publish("$base/availability", "online", retain = true)
        publish("$base/sleeping", "OFF", retain = true)
        // Local changes made while offline are published first so the broker's retained value
        // does not roll them back (spec 13.4: the last change wins).
        val pending = pendingLocal.toList()
        pendingLocal.clear()
        for (key in pending) publishSettingValue(key)?.waitForCompletion(5000)
        if (cfg.bool("mqtt.ha.discovery")) publishDiscovery() else removeDiscovery()
        val cl = client ?: return
        cl.subscribe(arrayOf("$base/command/+", "$base/settings/set/+", "$base/settings/set"), intArrayOf(1, 1, 1))
        publishSettingsState()
        publishState()
        startStateLoop()
    }

    private fun startStateLoop() {
        stateJob?.cancel()
        stateJob = Graph.io.launch {
            while (client?.isConnected == true) {
                val plugged = Graph.state.current.plugged
                delay(cfg.power("mqtt.stateIntervalSec", plugged) * 1000L)
                publishState()
            }
        }
    }

    private suspend fun onMessage(topic: String, msg: MqttMessage) {
        val payload = String(msg.payload)
        when {
            topic.startsWith("$base/command/") -> {
                val name = topic.removePrefix("$base/command/")
                if (name == "result") return
                if (msg.isRetained) {
                    // A retained command would run on every reconnect (spec 13.1).
                    Graph.log.log(Level.WARNING, "remote", "mqtt_retained_command_ignored", "Ignored retained command $name")
                    return
                }
                // Clearing a retained message on the broker delivers an empty payload to live subscribers.
                // Disruptive commands therefore need a payload (Home Assistant buttons send "PRESS").
                if (payload.isEmpty() && name in DISRUPTIVE) {
                    Graph.log.log(Level.WARNING, "remote", "mqtt_empty_command_ignored", "Ignored $name with an empty payload")
                    return
                }
                val params = runCatching { JsonCodec.parseToJsonElement(payload).jsonObject }.getOrNull()
                    ?: if (payload.isBlank()) JsonObject(emptyMap()) else JsonObject(mapOf("value" to JsonPrimitive(payload), "url" to JsonPrimitive(payload), "text" to JsonPrimitive(payload)))
                val r = Graph.commands.execute(name, params, CommandSource.MQTT, "mqtt")
                publish(
                    "$base/command/result",
                    jsonOf(
                        "command" to name, "ok" to r.isSuccess, "result" to r.getOrNull(),
                        "error" to ((r.exceptionOrNull() as? CommandException)?.code ?: r.exceptionOrNull()?.message),
                        "time" to isoTime(System.currentTimeMillis()),
                    ).toString(),
                    retain = false,
                )
                publishState()
            }
            topic == "$base/settings/set" -> {
                if (msg.isRetained) return
                val obj = runCatching { JsonCodec.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return
                val r = Graph.config.update(obj, Source.MQTT, allowedKeys())
                // Keep the retained per-key values in line, or the next wake would roll this back.
                for (k in r.applied.keys) publishSettingValue(k)
                publish("$base/command/result", jsonOf("command" to "settings/set", "ok" to r.ok, "errors" to r.errors).toString(), retain = false)
                publishSettingsState()
            }
            topic.startsWith("$base/settings/set/") -> {
                val key = topic.removePrefix("$base/settings/set/")
                val def = Settings.byKey[key] ?: return
                val value = parseValue(def, payload)
                if (Graph.config.current.raw(key) == def.normalize(value)) return
                val r = Graph.config.update(mapOf(key to value), Source.MQTT, allowedKeys())
                if (!r.ok) {
                    Graph.log.log(Level.WARNING, "remote", "mqtt_setting_rejected", "Rejected $key from Home Assistant: ${r.errors[key]}")
                    publish("$base/command/result", jsonOf("command" to "settings/set/$key", "ok" to false, "errors" to r.errors).toString(), retain = false)
                    // Put the broker back in line with the tablet.
                    publishSettingValue(key)
                }
                publishSettingsState()
            }
        }
    }

    companion object {
        private val DISRUPTIVE = setOf("rebootDevice", "restartApp", "installUpdate", "resetSession")
    }

    private fun parseValue(def: SettingDef, payload: String): JsonElement =
        runCatching { JsonCodec.parseToJsonElement(payload) }.getOrNull()?.takeIf { it is JsonPrimitive || def.type == SType.StrList }
            ?: JsonPrimitive(payload)

    /** Settings available over MQTT (spec 13.4): marked "HA: yes" and in mqtt.settingsAllowed. */
    fun allowedKeys(): Set<String> {
        val list = cfg.list("mqtt.settingsAllowed")
        val haKeys = Settings.all.filter { it.ha == Ha.YES }.map { it.key }
        return if (list.contains("*")) haKeys.toSet() else haKeys.filter { it in list }.toSet()
    }

    fun onConfigChanged(changes: Map<String, JsonElement>, source: Source) {
        val reconnectKeys = setOf("remote.enabled", "mqtt.enabled", "mqtt.host", "mqtt.port", "mqtt.tls", "mqtt.username", "mqtt.clientId", "mqtt.baseTopic")
        if (changes.keys.any { it in reconnectKeys }) {
            if (client?.isConnected == true && changes.containsKey("mqtt.baseTopic")) removeDiscovery()
            reconnect()
            return
        }
        if (changes.keys.any { it.startsWith("mqtt.ha.") || it == "mqtt.settingsAllowed" || it == "device.name" }) {
            Graph.io.launch { if (client?.isConnected == true) { if (cfg.bool("mqtt.ha.discovery")) publishDiscovery() else removeDiscovery() } }
        }
        if (source != Source.MQTT) {
            val allowed = allowedKeys()
            for (k in changes.keys.filter { it in allowed }) {
                if (client?.isConnected == true) Graph.io.launch { publishSettingValue(k) } else pendingLocal += k
            }
        }
        if (changes.keys.any { it in allowedKeys() }) Graph.io.launch { publishSettingsState() }
    }

    private fun publishSettingValue(key: String) = publish("$base/settings/set/$key", settingPayload(key), retain = true)

    private fun settingPayload(key: String): String {
        val v = cfg.raw(key)
        return (v as? JsonPrimitive)?.content ?: v.toString()
    }

    private fun publish(topic: String, payload: String, retain: Boolean, qos: Int = 1): IMqttDeliveryToken? {
        val c = client ?: return null
        if (!c.isConnected) return null
        return runCatching { c.publish(topic, payload.toByteArray(), qos, retain) }.onFailure { TechLog.w("mqtt", "publish $topic", it) }.getOrNull()
    }

    fun publishEvent(name: String, data: Map<String, Any?>?) {
        if (name == "motion") lastMotionAt = System.currentTimeMillis()
        Graph.io.launch {
            publish("$base/event/$name", jsonOf("time" to isoTime(System.currentTimeMillis()), "data" to data).toString(), retain = false)
        }
        requestStatePublish()
    }

    /** Coalesces state publications triggered by bursts of changes. */
    fun requestStatePublish() {
        if (statePending || client?.isConnected != true) return
        statePending = true
        Graph.io.launch {
            delay(1000)
            statePending = false
            publishState()
        }
    }

    private fun publishSettingsState() {
        val allowed = allowedKeys()
        val obj = JsonObject(allowed.associateWith { cfg.raw(it) })
        publish("$base/settings/state", obj.toString(), retain = true)
    }

    fun stateJson(sleeping: Boolean = false): JsonObject {
        val s = Graph.state.current
        val ui = Graph.controller.state
        val upd = Graph.updater.state.value
        return jsonOf(
            "battery" to s.batteryPercent,
            "charging" to s.plugged,
            "online" to s.online,
            "ssid" to s.wifiSsid,
            "rssi" to s.wifiRssi,
            "ip" to s.ip,
            "screenOn" to s.screenOn,
            "url" to Graph.redactUrl(Graph.browser.state.value.url),
            "foreground" to s.foregroundPackage,
            "surface" to ui.surface.name.lowercase(),
            "locked" to !ui.unlocked,
            "screensaver" to ui.screensaver,
            "maintenance" to (ui.maintenance != null),
            "motion" to (System.currentTimeMillis() - lastMotionAt < 30_000),
            "sleeping" to sleeping,
            "freeStorageMb" to s.freeStorageBytes / 1_048_576,
            "appMemoryMb" to s.appMemoryBytes / 1_048_576,
            "startedAt" to isoTime(s.appStartedAt),
            "lastSeen" to isoTime(System.currentTimeMillis()),
            "appVersion" to BuildConfig.VERSION_NAME,
            "latestVersion" to (upd.availableVersion.ifBlank { BuildConfig.VERSION_NAME }),
            "mode" to Graph.lockdown.mode.name.lowercase(),
        )
    }

    private fun publishState() {
        publish("$base/state", stateJson().toString(), retain = true)
    }

    // ---------------------------------------------------------------- Home Assistant discovery

    private fun device(): JsonObject {
        val sys = Graph.state.systemInfo()
        return jsonOf(
            "identifiers" to listOf(nodeId),
            "name" to Graph.deviceName,
            "manufacturer" to "Tablet as a Kiosk",
            "model" to "${sys.manufacturer} ${sys.model}",
            "sw_version" to sys.appVersion,
        )
    }

    private data class Entity(val component: String, val objectId: String, val config: Map<String, Any?>)

    private fun entities(): List<Entity> {
        val st = "$base/state"
        val avail = listOf(mapOf("topic" to "$base/availability"))
        fun ent(component: String, id: String, name: String, extra: Map<String, Any?>, available: Boolean = true) =
            Entity(component, id, mapOf("name" to name, "unique_id" to "${nodeId}_$id", "object_id" to "${nodeId}_$id") +
                (if (available) mapOf("availability" to avail) else emptyMap()) + extra)
        fun cmd(name: String) = "$base/command/$name"
        val list = mutableListOf(
            ent("sensor", "battery", "Battery", mapOf("state_topic" to st, "value_template" to "{{ value_json.battery }}", "device_class" to "battery", "unit_of_measurement" to "%", "state_class" to "measurement")),
            ent("sensor", "wifi_signal", "Wi-Fi signal", mapOf("state_topic" to st, "value_template" to "{{ value_json.rssi }}", "device_class" to "signal_strength", "unit_of_measurement" to "dBm", "entity_category" to "diagnostic")),
            ent("sensor", "free_storage", "Free storage", mapOf("state_topic" to st, "value_template" to "{{ value_json.freeStorageMb }}", "unit_of_measurement" to "MB", "entity_category" to "diagnostic")),
            ent("sensor", "app_memory", "App memory", mapOf("state_topic" to st, "value_template" to "{{ value_json.appMemoryMb }}", "unit_of_measurement" to "MB", "entity_category" to "diagnostic")),
            ent("sensor", "started", "Kiosk started", mapOf("state_topic" to st, "value_template" to "{{ value_json.startedAt }}", "device_class" to "timestamp", "entity_category" to "diagnostic")),
            ent("sensor", "url", "Current address", mapOf("state_topic" to st, "value_template" to "{{ value_json.url }}")),
            ent("sensor", "foreground_app", "App in front", mapOf("state_topic" to st, "value_template" to "{{ value_json.foreground }}", "entity_category" to "diagnostic")),
            ent("sensor", "app_version", "App version", mapOf("state_topic" to st, "value_template" to "{{ value_json.appVersion }}", "entity_category" to "diagnostic")),
            ent("sensor", "last_seen", "Last seen", mapOf("state_topic" to st, "value_template" to "{{ value_json.lastSeen }}", "device_class" to "timestamp"), available = false),
            ent("binary_sensor", "charging", "Charging", mapOf("state_topic" to st, "value_template" to "{{ 'ON' if value_json.charging else 'OFF' }}", "device_class" to "battery_charging")),
            ent("binary_sensor", "screen", "Screen on", mapOf("state_topic" to st, "value_template" to "{{ 'ON' if value_json.screenOn else 'OFF' }}")),
            ent("binary_sensor", "locked", "Kiosk locked", mapOf("state_topic" to st, "value_template" to "{{ 'ON' if value_json.locked else 'OFF' }}", "device_class" to "lock", "payload_on" to "OFF", "payload_off" to "ON")),
            ent("binary_sensor", "online", "Network", mapOf("state_topic" to st, "value_template" to "{{ 'ON' if value_json.online else 'OFF' }}", "device_class" to "connectivity")),
            ent("binary_sensor", "motion", "Motion", mapOf("state_topic" to st, "value_template" to "{{ 'ON' if value_json.motion else 'OFF' }}", "device_class" to "motion")),
            ent("binary_sensor", "screensaver_active", "Screensaver active", mapOf("state_topic" to st, "value_template" to "{{ 'ON' if value_json.screensaver else 'OFF' }}")),
            ent("binary_sensor", "sleeping", "Sleeping", mapOf("state_topic" to "$base/sleeping"), available = false),
            ent("switch", "screen_power", "Screen", mapOf("state_topic" to st, "value_template" to "{{ 'ON' if value_json.screenOn else 'OFF' }}", "command_topic" to cmd("screenPower"), "payload_on" to "ON", "payload_off" to "OFF")),
            ent("switch", "screensaver", "Screensaver now", mapOf("state_topic" to st, "value_template" to "{{ 'ON' if value_json.screensaver else 'OFF' }}", "command_topic" to cmd("screensaverPower"), "payload_on" to "ON", "payload_off" to "OFF")),
            ent("switch", "maintenance", "Maintenance mode", mapOf("state_topic" to st, "value_template" to "{{ 'ON' if value_json.maintenance else 'OFF' }}", "command_topic" to cmd("maintenancePower"), "payload_on" to "ON", "payload_off" to "OFF")),
            ent("text", "open_url", "Open address", mapOf("command_topic" to cmd("loadUrl"), "state_topic" to st, "value_template" to "{{ value_json.url }}", "max" to 255)),
            ent("text", "message", "Message on screen", mapOf("command_topic" to cmd("showMessage"), "max" to 255)),
            ent("button", "reload", "Reload page", mapOf("command_topic" to cmd("reload"))),
            ent("button", "reset_session", "Reset session", mapOf("command_topic" to cmd("resetSession"))),
            ent("button", "home", "Home", mapOf("command_topic" to cmd("home"))),
            ent("button", "restart_app", "Restart kiosk", mapOf("command_topic" to cmd("restartApp"), "device_class" to "restart")),
            ent("button", "reboot", "Reboot tablet", mapOf("command_topic" to cmd("rebootDevice"), "device_class" to "restart")),
            ent("button", "check_update", "Check for update", mapOf("command_topic" to cmd("checkUpdate"), "entity_category" to "config")),
            ent("update", "app", "Kiosk app", mapOf("state_topic" to st, "value_template" to "{{ {'installed_version': value_json.appVersion, 'latest_version': value_json.latestVersion} | to_json }}", "command_topic" to cmd("installUpdate"), "payload_install" to "install")),
        )
        // Settings: entities in the "configuration" group, not tied to availability so they can be
        // changed while the tablet sleeps (spec 13.4).
        val allowed = allowedKeys()
        for (def in Settings.all.filter { it.key in allowed }) {
            val id = "set_" + def.key.replace('.', '_')
            val common = mapOf(
                "entity_category" to "config",
                "command_topic" to "$base/settings/set/${def.key}",
                "state_topic" to "$base/settings/state",
                "retain" to true,
                "qos" to 1,
            )
            val name = def.title.en
            when (val t = def.type) {
                SType.Bool -> list += ent("switch", id, name, common + mapOf(
                    "value_template" to "{{ 'true' if value_json['${def.key}'] else 'false' }}",
                    "payload_on" to "true", "payload_off" to "false", "state_on" to "true", "state_off" to "false",
                ), available = false)
                is SType.IntR -> list += ent("number", id, name, common + mapOf(
                    "value_template" to "{{ value_json['${def.key}'] }}",
                    "min" to (if (t.zeroMeans != null) 0 else t.min), "max" to t.max, "step" to 1, "mode" to "box",
                    "unit_of_measurement" to t.unit?.en,
                ), available = false)
                is SType.Choice -> list += ent("select", id, name, common + mapOf(
                    "value_template" to "{{ value_json['${def.key}'] }}",
                    "options" to t.values.map { it.first },
                ), available = false)
                SType.TimeWindow, is SType.Str -> list += ent("text", id, name, common + mapOf(
                    "value_template" to "{{ value_json['${def.key}'] }}", "max" to 255,
                ), available = false)
                else -> Unit
            }
        }
        return list
    }

    private fun publishDiscovery() {
        val dev = device()
        val current = entities()
        val ids = current.map { "${it.component}/${it.objectId}" }.toSet()
        // Remove entities that existed in an earlier publication but no longer do.
        val prefs = context.getSharedPreferences("mqtt", 0)
        val previous = prefs.getStringSet("discovery", emptySet()) ?: emptySet()
        for (old in previous - ids) publish("$haPrefix/${old.substringBefore('/')}/$nodeId/${old.substringAfter('/')}/config", "", retain = true)
        for (e in current) {
            val payload = JsonObject(e.config.mapValues { toJson(it.value) }.filterValues { it.toString() != "null" } + ("device" to dev))
            publish("$haPrefix/${e.component}/$nodeId/${e.objectId}/config", payload.toString(), retain = true)
        }
        prefs.edit().putStringSet("discovery", ids).apply()
    }

    private fun removeDiscovery() {
        val prefs = context.getSharedPreferences("mqtt", 0)
        val previous = prefs.getStringSet("discovery", emptySet()) ?: emptySet()
        for (old in previous) publish("$haPrefix/${old.substringBefore('/')}/$nodeId/${old.substringAfter('/')}/config", "", retain = true)
        prefs.edit().remove("discovery").apply()
    }

    /** "Test connection" button (appendix A.13): a short-lived separate connection. */
    suspend fun testConnection(host: String, port: Int, tls: Boolean, user: String, password: String?): String {
        val uri = "${if (tls) "ssl" else "tcp"}://$host:$port"
        return runCatching {
            val cl = MqttAsyncClient(uri, "kiosk-test-${Graph.deviceId}", MemoryPersistence())
            val opts = MqttConnectOptions().apply {
                isCleanSession = true; connectionTimeout = 10
                if (user.isNotBlank()) userName = user
                password?.takeIf { it.isNotEmpty() }?.let { this.password = it.toCharArray() }
                if (tls) socketFactory = SSLSocketFactory.getDefault()
            }
            cl.connect(opts).waitForCompletion(12_000)
            cl.disconnect().waitForCompletion(3000)
            cl.close()
            "ok"
        }.getOrElse { describe(it) }
    }
}
