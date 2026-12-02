package app.tabletkiosk.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val JsonCodec: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    prettyPrint = false
}

val JsonPretty: Json = Json(JsonCodec) { prettyPrint = true }

fun JsonElement?.asBool(): Boolean? = (this as? JsonPrimitive)?.let { p ->
    p.booleanOrNull ?: when (p.contentOrNull?.lowercase()) {
        "on", "true", "1", "yes" -> true
        "off", "false", "0", "no" -> false
        else -> null
    }
}

fun JsonElement?.asInt(): Int? = (this as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.trim()?.toDoubleOrNull()?.toInt() }

fun JsonElement?.asStr(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

fun JsonElement?.asStrList(): List<String>? = (this as? JsonArray)?.mapNotNull { it.asStr() }

fun jsonOf(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(pairs.associate { (k, v) -> k to toJson(v) })

fun toJson(v: Any?): JsonElement = when (v) {
    null -> JsonNull
    is JsonElement -> v
    is Boolean -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is String -> JsonPrimitive(v)
    is Enum<*> -> JsonPrimitive(v.name)
    is Map<*, *> -> JsonObject(v.entries.associate { (k, value) -> k.toString() to toJson(value) })
    is Iterable<*> -> JsonArray(v.map { toJson(it) })
    is Array<*> -> JsonArray(v.map { toJson(it) })
    else -> JsonPrimitive(v.toString())
}

private val random = SecureRandom()

fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

fun randomToken(bytes: Int = 24): String =
    randomBytes(bytes).joinToString("") { "%02x".format(it) }

fun randomId(len: Int = 8): String {
    val alphabet = "abcdefghjkmnpqrstuvwxyz23456789"
    return (1..len).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
}

fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

fun sha256Hex(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            md.update(buf, 0, n)
        }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
}

fun constantTimeEquals(a: String, b: String): Boolean =
    MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

/** Writes through a temp file and a rename so a crash never leaves a half-written file. */
fun File.writeAtomically(text: String) {
    parentFile?.mkdirs()
    val tmp = File(parentFile, "$name.tmp")
    tmp.outputStream().use { out ->
        out.write(text.toByteArray())
        out.fd.sync()
    }
    if (!tmp.renameTo(this)) {
        delete()
        tmp.renameTo(this)
    }
}

private val isoFormat = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US) }
private val shortFormat = ThreadLocal.withInitial { SimpleDateFormat("dd.MM HH:mm:ss", Locale.US) }
private val dayFormat = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd", Locale.US) }

fun isoTime(ms: Long): String = isoFormat.get()!!.format(Date(ms))
fun shortTime(ms: Long): String = shortFormat.get()!!.format(Date(ms))
fun dayKey(ms: Long = System.currentTimeMillis()): String = dayFormat.get()!!.format(Date(ms))

fun formatDuration(ms: Long): String {
    val s = ms / 1000
    val d = s / 86400
    val h = (s % 86400) / 3600
    val m = (s % 3600) / 60
    return when {
        d > 0 -> tr("${d} д ${h} ч", "${d}d ${h}h")
        h > 0 -> tr("${h} ч ${m} мин", "${h}h ${m}m")
        m > 0 -> tr("${m} мин ${s % 60} с", "${m}m ${s % 60}s")
        else -> tr("${s} с", "${s}s")
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}

/** Parses "HH:MM-HH:MM"; returns minutes of day for start and end. */
fun parseWindow(s: String): Pair<Int, Int>? {
    val m = Regex("""^(\d{1,2}):(\d{2})-(\d{1,2}):(\d{2})$""").matchEntire(s.trim()) ?: return null
    val (h1, m1, h2, m2) = m.destructured
    val a = h1.toInt() * 60 + m1.toInt()
    val b = h2.toInt() * 60 + m2.toInt()
    if (h1.toInt() > 23 || h2.toInt() > 23 || m1.toInt() > 59 || m2.toInt() > 59) return null
    return a to b
}

fun inWindow(window: Pair<Int, Int>, minuteOfDay: Int): Boolean {
    val (a, b) = window
    return if (a <= b) minuteOfDay in a until b else minuteOfDay >= a || minuteOfDay < b
}
