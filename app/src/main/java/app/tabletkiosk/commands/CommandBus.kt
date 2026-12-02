package app.tabletkiosk.commands

import app.tabletkiosk.Graph
import app.tabletkiosk.config.Source
import app.tabletkiosk.core.asBool
import app.tabletkiosk.core.asInt
import app.tabletkiosk.core.asStr
import app.tabletkiosk.core.toJson
import app.tabletkiosk.log.Level
import app.tabletkiosk.secrets.TokenLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

enum class CommandSource { DEVICE, PANEL, REST, MQTT, BRIDGE, SYSTEM }

class CommandException(val code: String, message: String) : Exception(message)

private fun onOff(p: JsonObject): Boolean =
    p["value"].asBool() ?: p["on"].asBool() ?: throw CommandException("bad_request", "value must be ON or OFF")

private val ALL_REMOTE = setOf(CommandSource.DEVICE, CommandSource.PANEL, CommandSource.REST, CommandSource.MQTT, CommandSource.SYSTEM)
private val ADMIN_ONLY = setOf(CommandSource.DEVICE, CommandSource.PANEL, CommandSource.REST, CommandSource.SYSTEM)
private val WITH_BRIDGE = ALL_REMOTE + CommandSource.BRIDGE
private val BRIDGE_ONLY = setOf(CommandSource.BRIDGE, CommandSource.DEVICE, CommandSource.SYSTEM)

data class CommandDef(
    val name: String,
    val sources: Set<CommandSource>,
    val restLevel: TokenLevel,
    /** Remote commands that change what the visitor sees are written to the log. */
    val logged: Boolean = true,
    val handler: suspend (JsonObject) -> Any?,
)

/**
 * The single catalogue of commands (spec 13.1, 18.3 rule 2). Web panel, REST, MQTT and the bridge
 * never touch subsystems directly.
 */
class CommandBus {

    private val defs: Map<String, CommandDef>

    init {
        val c = { Graph.controller }
        val list = listOf(
            CommandDef("loadUrl", ALL_REMOTE, TokenLevel.CONTROL) { p ->
                val url = p["url"].asStr() ?: throw CommandException("bad_request", "url is required")
                if (!Graph.browser.loadChecked(url)) throw CommandException("not_allowed", "address is not in the allow-list")
                true
            },
            CommandDef("loadStartUrl", ALL_REMOTE, TokenLevel.CONTROL) { c().goToStart(); true },
            CommandDef("reload", WITH_BRIDGE, TokenLevel.CONTROL) { Graph.browser.reload(); true },
            CommandDef("resetSession", WITH_BRIDGE, TokenLevel.CONTROL) { c().resetSession("command"); true },
            CommandDef("openTile", WITH_BRIDGE, TokenLevel.CONTROL) { p ->
                val id = p["id"].asStr() ?: throw CommandException("bad_request", "id is required")
                if (!c().openTile(id)) throw CommandException("not_found", "no such tile")
                true
            },
            CommandDef("home", WITH_BRIDGE, TokenLevel.CONTROL) { c().home(); true },
            CommandDef("screenOn", ALL_REMOTE, TokenLevel.CONTROL) { c().screenOnCommand(); true },
            CommandDef("screenOff", WITH_BRIDGE, TokenLevel.CONTROL) { c().screenOffCommand() },
            CommandDef("setBrightness", WITH_BRIDGE, TokenLevel.CONTROL) { p ->
                val v = p["percent"].asInt() ?: p["value"].asInt() ?: throw CommandException("bad_request", "percent is required")
                val key = "screen.brightness." + if (Graph.state.current.plugged) "plugged" else "battery"
                val r = Graph.config.set(key, v.coerceIn(1, 100), Source.SYSTEM)
                if (!r.ok) throw CommandException("invalid", r.errors.values.first())
                true
            },
            CommandDef("setVolume", WITH_BRIDGE, TokenLevel.CONTROL) { p ->
                val v = p["percent"].asInt() ?: p["value"].asInt() ?: throw CommandException("bad_request", "percent is required")
                val r = Graph.config.set("sound.volumePercent", v.coerceIn(0, 100), Source.SYSTEM)
                if (!r.ok) throw CommandException("invalid", r.errors.values.first())
                true
            },
            CommandDef("playSound", WITH_BRIDGE, TokenLevel.CONTROL) { p ->
                val url = p["url"].asStr() ?: throw CommandException("bad_request", "url is required")
                Graph.sound.play(url); true
            },
            CommandDef("stopSound", WITH_BRIDGE, TokenLevel.CONTROL) { Graph.sound.stop(); true },
            CommandDef("speak", WITH_BRIDGE, TokenLevel.CONTROL) { p ->
                val text = p["text"].asStr() ?: throw CommandException("bad_request", "text is required")
                Graph.sound.speak(text, p["lang"].asStr()); true
            },
            CommandDef("startScreensaver", WITH_BRIDGE, TokenLevel.CONTROL) { c().startScreensaver("command"); true },
            CommandDef("stopScreensaver", ALL_REMOTE, TokenLevel.CONTROL) { c().stopScreensaver("command"); true },
            CommandDef("showMessage", ALL_REMOTE, TokenLevel.CONTROL) { p ->
                val text = p["text"].asStr() ?: throw CommandException("bad_request", "text is required")
                c().showMessage(text, p["dismissible"].asBool() ?: true, p["seconds"].asInt() ?: 0); true
            },
            CommandDef("hideMessage", ALL_REMOTE, TokenLevel.CONTROL) { c().hideMessage(); true },
            // ON/OFF switches used by Home Assistant entities (spec 13.4).
            CommandDef("screenPower", ALL_REMOTE, TokenLevel.CONTROL) { p ->
                if (onOff(p)) c().screenOnCommand() else c().screenOffCommand(); true
            },
            CommandDef("screensaverPower", ALL_REMOTE, TokenLevel.CONTROL) { p ->
                if (onOff(p)) c().startScreensaver("command") else c().stopScreensaver("command"); true
            },
            CommandDef("maintenancePower", ALL_REMOTE, TokenLevel.CONTROL) { p -> c().setMaintenance(onOff(p)); true },
            CommandDef("lockKiosk", ALL_REMOTE, TokenLevel.CONTROL) { c().relock(); true },
            CommandDef("maintenanceOn", ALL_REMOTE, TokenLevel.CONTROL) { p -> c().setMaintenance(true, p["text"].asStr() ?: ""); true },
            CommandDef("maintenanceOff", ALL_REMOTE, TokenLevel.CONTROL) { c().setMaintenance(false); true },
            CommandDef("restartApp", ALL_REMOTE, TokenLevel.CONTROL) { Graph.restartApp("command"); true },
            CommandDef("rebootDevice", ALL_REMOTE, TokenLevel.CONTROL) { p ->
                if (!Graph.lockdown.isDeviceOwner) throw CommandException("not_available", "reboot requires full mode")
                Graph.log.log(Level.WARNING, "lifecycle", "reboot_requested", "Reboot requested", mapOf("reason" to (p["reason"].asStr() ?: "command")))
                Graph.lockdown.reboot()
            },
            CommandDef("checkUpdate", ALL_REMOTE, TokenLevel.CONTROL) { Graph.updater.checkNow() },
            CommandDef("installUpdate", ADMIN_ONLY + CommandSource.MQTT, TokenLevel.ADMIN) { Graph.updater.installDownloaded() },
            CommandDef("setSetting", ADMIN_ONLY, TokenLevel.ADMIN) { p ->
                val key = p["key"].asStr() ?: throw CommandException("bad_request", "key is required")
                val value = p["value"] ?: throw CommandException("bad_request", "value is required")
                val r = Graph.config.update(mapOf(key to value), Source.REST)
                if (!r.ok) throw CommandException("invalid", r.errors.entries.joinToString { "${it.key}: ${it.value}" })
                true
            },
            CommandDef("exportConfig", ADMIN_ONLY, TokenLevel.ADMIN) { Graph.config.exportJson() },
            CommandDef("changePin", ADMIN_ONLY, TokenLevel.ADMIN) { p ->
                val pin = p["pin"].asStr() ?: throw CommandException("bad_request", "pin is required")
                if (Graph.secrets.validatePinFormat(pin) != null) throw CommandException("invalid", "PIN must be 4–12 digits and not trivial")
                Graph.secrets.setPin(pin)
                Graph.log.log(Level.WARNING, "security", "pin_changed", "PIN changed")
                true
            },
            CommandDef("reportActivity", BRIDGE_ONLY, TokenLevel.CONTROL, logged = false) { c().onUserActivity(); true },
            CommandDef("setIdlePaused", BRIDGE_ONLY, TokenLevel.CONTROL) { p -> c().setIdlePaused(p["paused"].asBool() ?: true); true },
            CommandDef("log", BRIDGE_ONLY, TokenLevel.CONTROL, logged = false) { p ->
                val level = when (p["level"].asStr()?.lowercase()) {
                    "error", "problem" -> Level.PROBLEM
                    "warn", "warning" -> Level.WARNING
                    else -> Level.INFO
                }
                Graph.log.log(level, "browser", "page_log", (p["message"].asStr() ?: "").take(500), source = "bridge")
                true
            },
        )
        defs = list.associateBy { it.name }
    }

    val names: Set<String> get() = defs.keys

    fun def(name: String): CommandDef? = defs[name]

    fun allowed(name: String, source: CommandSource): Boolean = defs[name]?.sources?.contains(source) == true

    suspend fun execute(name: String, params: JsonObject, source: CommandSource, actor: String = ""): Result<JsonElement> {
        val def = defs[name] ?: return Result.failure(CommandException("unknown_command", "unknown command $name"))
        if (source !in def.sources) return Result.failure(CommandException("not_allowed", "$name is not available from ${source.name.lowercase()}"))
        if (source == CommandSource.MQTT && !Graph.config.current.bool("mqtt.commandsEnabled")) {
            return Result.failure(CommandException("not_allowed", "MQTT commands are disabled"))
        }
        return runCatching {
            val result = withContext(Dispatchers.Main.immediate) { def.handler(params) }
            if (def.logged) {
                Graph.log.log(
                    Level.INFO, "remote", "command", "Command $name", mapOf("command" to name, "actor" to actor),
                    source = source.name.lowercase(),
                )
            }
            if (result == null || result == Unit) JsonNull else toJson(result)
        }.onFailure { e ->
            if (e !is CommandException) Graph.log.log(Level.WARNING, "remote", "command_failed", "Command $name failed: ${e.message}", source = source.name.lowercase())
        }
    }
}
