package app.tabletkiosk.ui

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import app.tabletkiosk.config.Config
import kotlin.math.abs
import kotlin.math.hypot

enum class GestureKind { TAPS, HOLD, SWIPES }

/**
 * Exit gestures (spec 12.1). Fed with every touch of the kiosk window from
 * Activity.dispatchTouchEvent without consuming anything, so the page still gets its touches.
 */
class ExitGestureDetector(private val onDetected: (GestureKind) -> Unit) {

    /** Live feedback for the "Test gesture" screen. */
    var onProgress: ((GestureKind, Int, Int) -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())
    private val tapTimes = ArrayDeque<Long>()
    private val swipeTimes = ArrayDeque<Long>()

    private var holdRunnable: Runnable? = null
    private var holdStartX = 0f
    private var holdStartY = 0f

    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var swipeMaxPointers = 0
    private var swipeStartAt = 0L

    fun onTouch(ev: MotionEvent, width: Int, height: Int, density: Float, cfg: Config, swipesAllowed: Boolean = true) {
        val zone = cfg.int("exit.zoneSizeDp") * density
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = ev.x
                val y = ev.y
                if (cfg.bool("exit.taps.enabled") && inCorner(cfg.str("exit.taps.corner"), x, y, width, height, zone)) {
                    registerTap(cfg)
                }
                if (cfg.bool("exit.hold.enabled") && inCorner(cfg.str("exit.hold.corner"), x, y, width, height, zone)) {
                    startHold(cfg, x, y)
                }
                swipeStartX = x; swipeStartY = y; swipeMaxPointers = 1; swipeStartAt = ev.eventTime
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                swipeMaxPointers = maxOf(swipeMaxPointers, ev.pointerCount)
                cancelHold()
            }
            MotionEvent.ACTION_MOVE -> {
                if (holdRunnable != null && hypot(ev.x - holdStartX, ev.y - holdStartY) > 24 * density) cancelHold()
            }
            MotionEvent.ACTION_UP -> {
                cancelHold()
                if (swipesAllowed && cfg.bool("exit.swipes.enabled")) checkSwipe(ev, width, height, cfg)
            }
            MotionEvent.ACTION_CANCEL -> cancelHold()
        }
    }

    /** Taps coming from the corner overlay drawn over other apps. */
    fun overlayTap(cfg: Config) {
        if (cfg.bool("exit.taps.enabled")) registerTap(cfg)
    }

    fun overlayHoldStart(cfg: Config) {
        if (cfg.bool("exit.hold.enabled")) startHold(cfg, 0f, 0f)
    }

    fun overlayHoldEnd() = cancelHold()

    private fun registerTap(cfg: Config) {
        val now = System.currentTimeMillis()
        val window = cfg.int("exit.taps.windowSec") * 1000L
        tapTimes.addLast(now)
        while (tapTimes.isNotEmpty() && now - tapTimes.first() > window) tapTimes.removeFirst()
        val needed = cfg.int("exit.taps.count")
        onProgress?.invoke(GestureKind.TAPS, tapTimes.size, needed)
        if (tapTimes.size >= needed) {
            tapTimes.clear()
            onDetected(GestureKind.TAPS)
        }
    }

    private fun startHold(cfg: Config, x: Float, y: Float) {
        cancelHold()
        holdStartX = x; holdStartY = y
        val seconds = cfg.int("exit.hold.seconds")
        onProgress?.invoke(GestureKind.HOLD, 0, seconds)
        val r = Runnable {
            holdRunnable = null
            onDetected(GestureKind.HOLD)
        }
        holdRunnable = r
        handler.postDelayed(r, seconds * 1000L)
    }

    private fun cancelHold() {
        holdRunnable?.let { handler.removeCallbacks(it) }
        holdRunnable = null
    }

    private fun checkSwipe(ev: MotionEvent, width: Int, height: Int, cfg: Config) {
        val fingers = cfg.int("exit.swipes.fingers")
        if (swipeMaxPointers != fingers) return
        if (ev.eventTime - swipeStartAt > 1500) return
        val dx = ev.x - swipeStartX
        val dy = ev.y - swipeStartY
        val dir = cfg.str("exit.swipes.direction")
        val ok = when (dir) {
            "right" -> dx > width * 0.25f && abs(dy) < abs(dx) / 2
            "left" -> -dx > width * 0.25f && abs(dy) < abs(dx) / 2
            "down" -> dy > height * 0.25f && abs(dx) < abs(dy) / 2
            "up" -> -dy > height * 0.25f && abs(dx) < abs(dy) / 2
            else -> false
        }
        if (!ok) return
        val now = System.currentTimeMillis()
        val window = cfg.int("exit.swipes.windowSec") * 1000L
        swipeTimes.addLast(now)
        while (swipeTimes.isNotEmpty() && now - swipeTimes.first() > window) swipeTimes.removeFirst()
        val needed = cfg.int("exit.swipes.count")
        onProgress?.invoke(GestureKind.SWIPES, swipeTimes.size, needed)
        if (swipeTimes.size >= needed) {
            swipeTimes.clear()
            onDetected(GestureKind.SWIPES)
        }
    }

    companion object {
        fun inCorner(corner: String, x: Float, y: Float, w: Int, h: Int, zone: Float): Boolean = when (corner) {
            "topLeft" -> x <= zone && y <= zone
            "topRight" -> x >= w - zone && y <= zone
            "bottomLeft" -> x <= zone && y >= h - zone
            "bottomRight" -> x >= w - zone && y >= h - zone
            else -> false
        }
    }
}
