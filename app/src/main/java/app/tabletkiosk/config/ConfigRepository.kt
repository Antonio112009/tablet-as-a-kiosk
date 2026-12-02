package app.tabletkiosk.config

import android.content.Context
import app.tabletkiosk.core.JsonCodec
import app.tabletkiosk.core.JsonPretty
import app.tabletkiosk.core.Lang
import app.tabletkiosk.core.asStr
import app.tabletkiosk.core.tr
import app.tabletkiosk.core.writeAtomically
import app.tabletkiosk.log.EventLog
import app.tabletkiosk.log.Level
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/** Where a change came from; recorded in the log and used for permission checks. */
enum class Source { DEVICE, PANEL, REST, MQTT, BRIDGE, SYSTEM, IMPORT }

@Serializable
data class ConfigFile(val schemaVersion: Int = ConfigRepository.SCHEMA_VERSION, val values: Map<String, JsonElement> = emptyMap())

data class UpdateResult(val applied: Map<String, JsonElement>, val errors: Map<String, String>) {
    val ok get() = errors.isEmpty()
}

data class ConfigDiff(val key: String, val old: JsonElement, val new: JsonElement)

class ConfigRepository(private val context: Context, private val log: EventLog) {

    private val dir = File(context.filesDir, "config").apply { mkdirs() }
    private val main = File(dir, "config.json")
    private val lock = Any()

    private val _config = MutableStateFlow(load())
    val config: StateFlow<Config> = _config.asStateFlow()
    val current: Config get() = _config.value

    /** Listeners that react to changes coming from outside MQTT (to republish retained values). */
    var onChanged: ((changes: Map<String, JsonElement>, source: Source) -> Unit)? = null

    init {
        Lang.isRussian = current.language != "en"
    }

    private fun load(): Config {
        val candidates = listOf(main) + (1..BACKUPS).map { File(dir, "config.bak.$it") }
        for (f in candidates) {
            if (!f.exists()) continue
            val parsed = runCatching { JsonCodec.decodeFromString<ConfigFile>(f.readText()) }.getOrNull() ?: continue
            if (f != main) {
                log.log(Level.PROBLEM, "settings", "config_restored", "Configuration restored from backup ${f.name}")
            }
            return Config(migrate(parsed).values.filterKeys { Settings.byKey.containsKey(it) })
        }
        return Config.DEFAULT
    }

    private fun migrate(file: ConfigFile): ConfigFile {
        // Schema 1 is the first version; later migrations chain here (spec 18.4).
        return file
    }

    private fun persist(cfg: Config) {
        // Rotate backups: config.json -> bak.1 -> bak.2 ...
        for (i in BACKUPS downTo 2) {
            val from = File(dir, "config.bak.${i - 1}")
            if (from.exists()) from.copyTo(File(dir, "config.bak.$i"), overwrite = true)
        }
        if (main.exists()) main.copyTo(File(dir, "config.bak.1"), overwrite = true)
        main.writeAtomically(JsonCodec.encodeToString(ConfigFile.serializer(), ConfigFile(values = cfg.values)))
    }

    /**
     * Validates [changes] as a whole and applies them atomically (spec 13.3 PATCH, 13.4 settings/set).
     * Nothing is applied if any key fails.
     */
    fun update(changes: Map<String, JsonElement>, source: Source, mqttAllowed: Set<String>? = null): UpdateResult {
        synchronized(lock) {
            val errors = linkedMapOf<String, String>()
            val normalized = linkedMapOf<String, JsonElement>()
            for ((key, value) in changes) {
                val def = Settings.byKey[key]
                if (def == null) {
                    errors[key] = tr("неизвестная настройка", "unknown setting"); continue
                }
                if (source == Source.MQTT) {
                    if (def.ha != Ha.YES || (mqttAllowed != null && key !in mqttAllowed)) {
                        errors[key] = tr("недоступно из Home Assistant", "not available from Home Assistant"); continue
                    }
                }
                if (source == Source.BRIDGE) {
                    errors[key] = tr("недоступно со страницы", "not available from the page"); continue
                }
                val v = def.normalize(value)
                def.validate(v)?.let { errors[key] = it; continue }
                normalized[key] = v
            }
            if (errors.isNotEmpty()) return UpdateResult(emptyMap(), errors)

            val old = current
            val merged = Config(old.values + normalized)
            ConfigRules.crossValidate(merged).forEach { (k, msg) -> errors[k] = msg }
            if (errors.isNotEmpty()) return UpdateResult(emptyMap(), errors)

            val actuallyChanged = normalized.filter { (k, v) -> old.raw(k) != v }
            if (actuallyChanged.isEmpty()) return UpdateResult(emptyMap(), emptyMap())

            // Values equal to the default are dropped so defaults can evolve between versions.
            val compact = merged.values.filter { (k, v) -> Settings.byKey[k]?.default != v }
            val next = Config(compact)
            persist(next)
            _config.value = next
            Lang.isRussian = next.language != "en"

            for ((k, v) in actuallyChanged) {
                log.log(
                    Level.INFO, "settings", "setting_changed", "$k changed",
                    data = mapOf("key" to k, "old" to old.raw(k).toString(), "new" to v.toString()), source = source.name.lowercase(),
                )
            }
            onChanged?.invoke(actuallyChanged, source)
            return UpdateResult(actuallyChanged, emptyMap())
        }
    }

    fun set(key: String, value: Any, source: Source = Source.DEVICE): UpdateResult =
        update(mapOf(key to app.tabletkiosk.core.toJson(value)), source)

    // ---- Export / import (spec 18.4) ----

    fun exportJson(): String = JsonPretty.encodeToString(
        JsonObject.serializer(),
        JsonObject(
            mapOf(
                "schemaVersion" to JsonPrimitive(SCHEMA_VERSION),
                "values" to JsonObject(current.values.filterKeys { it != "device.name" }),
            ),
        ),
    )

    fun parseImport(text: String): Result<Config> = runCatching {
        val file = JsonCodec.decodeFromString<ConfigFile>(text)
        require(file.schemaVersion <= SCHEMA_VERSION) { "schema ${file.schemaVersion} is newer than this app" }
        Config(migrate(file).values.filterKeys { Settings.byKey.containsKey(it) && it != "device.name" })
    }

    fun diff(other: Config): List<ConfigDiff> = Settings.all.mapNotNull { def ->
        val a = current.raw(def.key)
        val b = other.raw(def.key)
        if (a != b) ConfigDiff(def.key, a, b) else null
    }

    /**
     * Applies an imported configuration. Remote access is never switched on by an import
     * without confirmation on the tablet (spec 18.4), so those keys keep their current values
     * unless [confirmedOnDevice].
     */
    fun applyImport(other: Config, source: Source, confirmedOnDevice: Boolean): UpdateResult {
        val guarded = setOf("remote.enabled", "remote.panel.enabled", "remote.api.enabled", "mqtt.enabled")
        val changes = diff(other).associate { it.key to it.new }
            .filterKeys { confirmedOnDevice || it !in guarded }
        return update(changes, if (source == Source.MQTT) Source.IMPORT else source)
    }

    fun resetToDefaults(source: Source): UpdateResult {
        val keep = setOf("device.name", "tiles", "ui.language")
        val changes = Settings.all.filter { it.key !in keep && current.raw(it.key) != it.default }.associate { it.key to it.default }
        return update(changes, source)
    }

    fun backups(): List<File> = (1..BACKUPS).map { File(dir, "config.bak.$it") }.filter { it.exists() }

    fun displayValue(key: String): String {
        val def = Settings.byKey[key] ?: return ""
        val v = current.raw(key)
        return when (val t = def.type) {
            is SType.Choice -> t.values.firstOrNull { it.first == v.asStr() }?.second?.get() ?: v.toString()
            else -> v.asStr() ?: v.toString()
        }
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val BACKUPS = 5
    }
}

/** Rules that involve more than one setting (spec 12.1, appendix A). */
object ConfigRules {
    fun crossValidate(c: Config): Map<String, String> {
        val e = linkedMapOf<String, String>()
        if (c.int("power.criticalPercent") >= c.int("power.lowPercent")) {
            e["power.criticalPercent"] = tr("критический заряд должен быть меньше низкого", "critical level must be below the low level")
        }
        val anyGesture = c.bool("exit.taps.enabled") || c.bool("exit.hold.enabled") || c.bool("exit.swipes.enabled")
        if (!anyGesture) e["exit.taps.enabled"] = tr("нужен хотя бы один жест выхода", "at least one exit gesture is required")
        if (c.hasAppTiles && !(c.bool("exit.taps.enabled") || c.bool("exit.hold.enabled"))) {
            e["exit.hold.enabled"] = tr("при плитках-приложениях нужен угловой жест", "a corner gesture is required when app tiles exist")
        }
        when (c.str("screensaver.type")) {
            "image" -> if (c.str("screensaver.image").isBlank()) e["screensaver.type"] = tr("сначала выберите картинку", "choose an image first")
            "playlist" -> if (c.list("screensaver.playlist.items").isEmpty()) e["screensaver.type"] = tr("сначала заполните плейлист", "fill the playlist first")
            "url" -> if (c.str("screensaver.url").isBlank()) e["screensaver.type"] = tr("сначала укажите адрес", "set the address first")
        }
        for (t in c.tiles) {
            if (t.isSite && !(t.url.startsWith("https://") || t.url.startsWith("http://"))) {
                e["tiles"] = tr("у плитки «${t.title}» неверный адрес", "tile \"${t.title}\" has an invalid address")
            }
            if (t.isApp && t.packageName.isBlank()) e["tiles"] = tr("у плитки «${t.title}» не выбрано приложение", "tile \"${t.title}\" has no app")
        }
        return e
    }

}
