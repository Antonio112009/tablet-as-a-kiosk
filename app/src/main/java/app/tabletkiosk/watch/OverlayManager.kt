package app.tabletkiosk.watch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import app.tabletkiosk.Graph
import app.tabletkiosk.ui.ExitGestureDetector

/**
 * Invisible corner zones drawn over tile apps so the administrator can still make the exit
 * gesture there (spec 12.1). Each zone swallows touches in its corner only.
 */
class OverlayManager(private val context: Context) {

    private val wm = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val views = mutableListOf<View>()
    private val detector = ExitGestureDetector { _ ->
        hide()
        Graph.controller.expectReturn("admin")
        Graph.controller.bringToFront()
        main.postDelayed({ Graph.controller.onExitGesture() }, 300)
    }

    fun onForeground(pkg: String) = main.post {
        val cfg = Graph.config.current
        val show = pkg != context.packageName && cfg.bool("lockdown.overlayGestureZone") &&
            cfg.tiles.any { it.isApp && it.packageName == pkg } && Settings.canDrawOverlays(context)
        if (show) showZones() else hide()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showZones() {
        if (views.isNotEmpty()) return
        val cfg = Graph.config.current
        val size = (cfg.int("exit.zoneSizeDp") * context.resources.displayMetrics.density).toInt()
        val corners = buildSet {
            if (cfg.bool("exit.taps.enabled")) add(cfg.str("exit.taps.corner"))
            if (cfg.bool("exit.hold.enabled")) add(cfg.str("exit.hold.corner"))
        }
        for (corner in corners) {
            val v = View(context)
            v.setOnTouchListener { _, ev ->
                val c = Graph.config.current
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        if (c.str("exit.taps.corner") == corner) detector.overlayTap(c)
                        if (c.str("exit.hold.corner") == corner) detector.overlayHoldStart(c)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> detector.overlayHoldEnd()
                }
                true
            }
            val lp = WindowManager.LayoutParams(
                size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = when (corner) {
                    "topLeft" -> Gravity.TOP or Gravity.START
                    "topRight" -> Gravity.TOP or Gravity.END
                    "bottomLeft" -> Gravity.BOTTOM or Gravity.START
                    else -> Gravity.BOTTOM or Gravity.END
                }
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            runCatching { wm.addView(v, lp); views += v }
        }
    }

    fun hide() {
        main.post {
            views.forEach { runCatching { wm.removeView(it) } }
            views.clear()
        }
    }
}
