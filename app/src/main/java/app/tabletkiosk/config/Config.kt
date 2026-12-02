package app.tabletkiosk.config

import app.tabletkiosk.core.JsonCodec
import app.tabletkiosk.core.asBool
import app.tabletkiosk.core.asInt
import app.tabletkiosk.core.asStr
import app.tabletkiosk.core.asStrList
import app.tabletkiosk.core.parseWindow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement

@Serializable
data class Tile(
    val id: String,
    val type: String, // "site" | "app"
    val title: String = "",
    val url: String = "",
    val packageName: String = "",
    val launchIntent: String = "",
    val icon: String = "",
) {
    val isSite get() = type == "site"
    val isApp get() = type == "app"
}

@Serializable
data class FreezePeriod(val startMonthDay: String, val endMonthDay: String) // "MM-DD"

/**
 * Immutable snapshot of every setting (spec 18.3 rule 1). Values are stored as JSON keyed by
 * the dotted names from appendix A; missing keys fall back to the registry default.
 */
class Config(val values: Map<String, JsonElement>) {

    fun raw(key: String): JsonElement =
        values[key] ?: Settings.byKey[key]?.default ?: error("Unknown setting $key")

    fun bool(key: String): Boolean = raw(key).asBool() ?: Settings.byKey[key]!!.default.asBool()!!
    fun int(key: String): Int = raw(key).asInt() ?: Settings.byKey[key]!!.default.asInt()!!
    fun str(key: String): String = raw(key).asStr() ?: ""
    fun list(key: String): List<String> = raw(key).asStrList() ?: emptyList()

    /** Value of a ".plugged"/".battery" pair for the current power source. */
    fun power(key: String, plugged: Boolean): Int = int("$key.${if (plugged) "plugged" else "battery"}")

    val tiles: List<Tile> by lazy {
        runCatching { JsonCodec.decodeFromJsonElement<List<Tile>>(raw("tiles")) }.getOrDefault(emptyList())
    }

    val freezePeriods: List<FreezePeriod> by lazy {
        runCatching { JsonCodec.decodeFromJsonElement<List<FreezePeriod>>(raw("maintenance.freezePeriods")) }.getOrDefault(emptyList())
    }

    val language: String get() = str("ui.language")
    val startTile: Tile? get() = tiles.firstOrNull()
    val startUrl: String get() = tiles.firstOrNull { it.isSite }?.url ?: ""
    val hasAppTiles: Boolean get() = tiles.any { it.isApp }
    val preferredWindow get() = parseWindow(str("maintenance.preferredWindow"))

    /** Every key with its effective value, defaults included, in registry order. */
    fun effective(): Map<String, JsonElement> = Settings.all.associate { it.key to raw(it.key) }

    fun isDefault(key: String): Boolean = raw(key) == Settings.byKey[key]?.default

    companion object {
        val DEFAULT = Config(emptyMap())
        fun tilesJson(tiles: List<Tile>): JsonElement = JsonCodec.encodeToJsonElement(
            kotlinx.serialization.builtins.ListSerializer(Tile.serializer()), tiles,
        )
        val EMPTY_ARRAY = JsonArray(emptyList())
    }
}
