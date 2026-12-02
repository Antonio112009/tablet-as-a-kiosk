package app.tabletkiosk.log

import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.serialization.Serializable
import java.util.ArrayDeque

@Serializable
data class TechLine(val seq: Long, val ts: Long, val level: String, val tag: String, val message: String)

/**
 * In-memory technical log of the app itself and the page console (spec 15.3): last 5000 lines.
 * The system-wide logcat is not available to an ordinary app.
 */
object TechLog {
    private const val CAPACITY = 5000
    private val lines = ArrayDeque<TechLine>(CAPACITY)
    private var seq = 0L
    private val _flow = MutableSharedFlow<TechLine>(extraBufferCapacity = 512)
    val flow: SharedFlow<TechLine> = _flow

    @Volatile
    var verboseUntil: Long = 0L
    val verbose get() = System.currentTimeMillis() < verboseUntil

    fun add(level: String, tag: String, message: String) {
        val line: TechLine
        synchronized(lines) {
            line = TechLine(++seq, System.currentTimeMillis(), level, tag, message.take(2000))
            if (lines.size >= CAPACITY) lines.removeFirst()
            lines.addLast(line)
        }
        _flow.tryEmit(line)
        when (level) {
            "E" -> Log.e("Kiosk/$tag", message)
            "W" -> Log.w("Kiosk/$tag", message)
            else -> Log.i("Kiosk/$tag", message)
        }
    }

    fun d(tag: String, message: String) {
        if (verbose) add("D", tag, message)
    }

    fun i(tag: String, message: String) = add("I", tag, message)
    fun w(tag: String, message: String, t: Throwable? = null) = add("W", tag, message + (t?.let { ": ${it.javaClass.simpleName}: ${it.message}" } ?: ""))
    fun e(tag: String, message: String, t: Throwable? = null) = add("E", tag, message + (t?.let { ": ${it.javaClass.simpleName}: ${it.message}" } ?: ""))

    fun snapshot(afterSeq: Long = 0): List<TechLine> = synchronized(lines) { lines.filter { it.seq > afterSeq } }
}
