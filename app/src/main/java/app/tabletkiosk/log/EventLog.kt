package app.tabletkiosk.log

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import app.tabletkiosk.core.JsonCodec
import app.tabletkiosk.core.dayKey
import app.tabletkiosk.core.isoTime
import app.tabletkiosk.core.toJson
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.Writer

enum class Level { INFO, WARNING, PROBLEM }

@Serializable
data class Event(
    val id: Long,
    val ts: Long,
    val level: String,
    val category: String,
    val code: String,
    val message: String,
    val data: JsonElement? = null,
    val source: String,
)

data class EventQuery(
    val since: Long? = null,
    val until: Long? = null,
    val minLevel: Level? = null,
    val category: String? = null,
    val text: String? = null,
    val limit: Int = 500,
    val afterId: Long? = null,
)

/**
 * Persistent event journal (spec 15.2). Never receives PINs, passwords, tokens or visitor input:
 * callers pass only codes and short descriptions.
 */
class EventLog(context: Context) {

    private val db = Db(context)
    private val _events = MutableSharedFlow<Event>(extraBufferCapacity = 256)
    val events: SharedFlow<Event> = _events

    /** Hook used by the alert engine; set once during startup. */
    @Volatile
    var listener: ((Event) -> Unit)? = null

    fun log(
        level: Level,
        category: String,
        code: String,
        message: String,
        data: Map<String, Any?>? = null,
        source: String = "tablet",
    ): Event {
        val ts = System.currentTimeMillis()
        val dataJson = data?.let { toJson(it) }
        val values = ContentValues().apply {
            put("ts", ts)
            put("level", level.name.lowercase())
            put("category", category)
            put("code", code)
            put("message", message.take(1000))
            put("data", dataJson?.toString())
            put("source", source)
        }
        val id = runCatching { db.writableDatabase.insert("events", null, values) }.getOrDefault(-1L)
        val event = Event(id, ts, level.name.lowercase(), category, code, message.take(1000), dataJson, source)
        _events.tryEmit(event)
        TechLog.add(if (level == Level.INFO) "I" else if (level == Level.WARNING) "W" else "E", "event", "$category/$code: $message")
        runCatching { listener?.invoke(event) }.onFailure { Log.w("EventLog", "listener failed", it) }
        return event
    }

    fun query(q: EventQuery): List<Event> {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()
        q.since?.let { where += "ts >= ?"; args += it.toString() }
        q.until?.let { where += "ts <= ?"; args += it.toString() }
        q.afterId?.let { where += "id > ?"; args += it.toString() }
        q.category?.takeIf { it.isNotBlank() }?.let { where += "category = ?"; args += it }
        q.minLevel?.let {
            val levels = Level.entries.filter { l -> l.ordinal >= it.ordinal }.map { l -> "'${l.name.lowercase()}'" }
            where += "level IN (${levels.joinToString(",")})"
        }
        q.text?.takeIf { it.isNotBlank() }?.let { where += "(message LIKE ? OR code LIKE ?)"; args += "%$it%"; args += "%$it%" }
        val sql = buildString {
            append("SELECT id, ts, level, category, code, message, data, source FROM events")
            if (where.isNotEmpty()) append(" WHERE ").append(where.joinToString(" AND "))
            append(" ORDER BY id DESC LIMIT ").append(q.limit.coerceIn(1, 100_000))
        }
        return db.readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        Event(
                            id = c.getLong(0), ts = c.getLong(1), level = c.getString(2), category = c.getString(3),
                            code = c.getString(4), message = c.getString(5),
                            data = c.getString(6)?.let { runCatching { JsonCodec.parseToJsonElement(it) }.getOrNull() },
                            source = c.getString(7),
                        ),
                    )
                }
            }
        }
    }

    fun exportJsonLines(q: EventQuery, out: Writer) {
        for (e in query(q.copy(limit = 100_000)).asReversed()) {
            out.write(JsonCodec.encodeToString(Event.serializer(), e)); out.write("\n")
        }
    }

    fun exportCsv(q: EventQuery, out: Writer) {
        out.write("id,time,level,category,code,message,source\n")
        for (e in query(q.copy(limit = 100_000)).asReversed()) {
            val cells = listOf(e.id.toString(), isoTime(e.ts), e.level, e.category, e.code, e.message, e.source)
            out.write(cells.joinToString(",") { "\"" + it.replace("\"", "\"\"") + "\"" }); out.write("\n")
        }
    }

    /** Applies retention by age and by database size (spec 15.2). */
    fun prune(retentionDays: Int, maxSizeMb: Int, statsRetentionDays: Int) {
        val w = db.writableDatabase
        val cutoff = System.currentTimeMillis() - retentionDays * 86_400_000L
        w.delete("events", "ts < ?", arrayOf(cutoff.toString()))
        w.delete("stats", "day < ?", arrayOf(dayKey(System.currentTimeMillis() - statsRetentionDays * 86_400_000L)))
        val maxBytes = maxSizeMb * 1024L * 1024L
        var guard = 0
        while (sizeBytes() > maxBytes && guard++ < 20) {
            w.execSQL("DELETE FROM events WHERE id IN (SELECT id FROM events ORDER BY id ASC LIMIT 5000)")
            w.execSQL("VACUUM")
        }
    }

    fun sizeBytes(): Long = db.databaseFile?.length() ?: 0L

    fun count(): Long = db.readableDatabase.rawQuery("SELECT COUNT(*) FROM events", null).use { c -> if (c.moveToFirst()) c.getLong(0) else 0 }

    // ---- statistics (spec 15.5) ----

    fun statIncrement(key: String, by: Long = 1) {
        runCatching {
            db.writableDatabase.execSQL(
                "INSERT INTO stats(day, key, value) VALUES(?, ?, ?) ON CONFLICT(day, key) DO UPDATE SET value = value + excluded.value",
                arrayOf<Any>(dayKey(), key, by),
            )
        }
    }

    fun stats(days: Int): Map<String, Map<String, Long>> {
        val from = dayKey(System.currentTimeMillis() - days * 86_400_000L)
        val result = sortedMapOf<String, MutableMap<String, Long>>()
        db.readableDatabase.rawQuery("SELECT day, key, value FROM stats WHERE day >= ? ORDER BY day", arrayOf(from)).use { c ->
            while (c.moveToNext()) result.getOrPut(c.getString(0)) { sortedMapOf() }[c.getString(1)] = c.getLong(2)
        }
        return result
    }

    // ---- outgoing alert queue (spec 13.5: up to 100 queued while offline) ----

    fun enqueueOutgoing(payload: JsonObject) {
        val w = db.writableDatabase
        w.insert("outbox", null, ContentValues().apply { put("ts", System.currentTimeMillis()); put("payload", payload.toString()) })
        w.execSQL("DELETE FROM outbox WHERE id NOT IN (SELECT id FROM outbox ORDER BY id DESC LIMIT 100)")
    }

    fun outgoing(): List<Pair<Long, String>> =
        db.readableDatabase.rawQuery("SELECT id, payload FROM outbox ORDER BY id ASC LIMIT 100", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) }
        }

    fun removeOutgoing(id: Long) {
        db.writableDatabase.delete("outbox", "id = ?", arrayOf(id.toString()))
    }

    private class Db(context: Context) : SQLiteOpenHelper(context, "kiosk.db", null, 1) {
        val databaseFile get() = runCatching { java.io.File(readableDatabase.path) }.getOrNull()

        override fun onConfigure(db: SQLiteDatabase) {
            db.enableWriteAheadLogging()
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE events(
                    id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, level TEXT NOT NULL,
                    category TEXT NOT NULL, code TEXT NOT NULL, message TEXT NOT NULL, data TEXT, source TEXT NOT NULL)""",
            )
            db.execSQL("CREATE INDEX events_ts ON events(ts)")
            db.execSQL("CREATE TABLE stats(day TEXT NOT NULL, key TEXT NOT NULL, value INTEGER NOT NULL, PRIMARY KEY(day, key))")
            db.execSQL("CREATE TABLE outbox(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, payload TEXT NOT NULL)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
