package app.tabletkiosk.motion

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import app.tabletkiosk.Graph
import app.tabletkiosk.core.Text
import app.tabletkiosk.log.Level
import app.tabletkiosk.log.TechLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import kotlin.math.abs

enum class MotionStatus(val text: Text) {
    OFF(Text("выключено", "off")),
    WAITING(Text("ждёт заставки", "waiting for the screensaver")),
    RUNNING(Text("работает", "running")),
    PAUSED_BATTERY(Text("приостановлено: работа от батареи", "paused: on battery")),
    PAUSED_DARK(Text("приостановлено: темно", "paused: too dark")),
    PAUSED_CAMERA(Text("приостановлено: камера занята страницей", "paused: camera used by the page")),
    NO_PERMISSION(Text("нет доступа к камере", "no camera permission")),
    ERROR(Text("ошибка камеры", "camera error")),
}

/**
 * Wake on motion (spec 10.3): front camera at low resolution, frame differencing on the luma
 * plane, in memory only. Runs only while the screensaver is visible; never while the screen is
 * off, never on battery unless allowed, and steps aside when the page uses the camera.
 */
class MotionDetector(private val context: Context) {

    private val _status = MutableStateFlow(MotionStatus.OFF)
    val status: StateFlow<MotionStatus> = _status.asStateFlow()

    private val executor = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var previous: ByteArray? = null
    private var lastFrameAt = 0L
    private var lastTriggerAt = 0L
    private var lastLogAt = 0L
    @Volatile private var externalCameraUse = false
    @Volatile private var externalReleasedAt = 0L

    fun setExternalCameraUse(inUse: Boolean) {
        externalCameraUse = inUse
        if (!inUse) externalReleasedAt = System.currentTimeMillis()
        if (inUse) stop(MotionStatus.PAUSED_CAMERA)
    }

    /** Called by the activity whenever the screensaver or power state changes. */
    fun update(owner: LifecycleOwner, screensaverVisible: Boolean) {
        val cfg = Graph.config.current
        val s = Graph.state.current
        val wanted = when {
            !cfg.bool("motion.enabled") -> MotionStatus.OFF
            context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED -> MotionStatus.NO_PERMISSION
            !s.plugged && !cfg.bool("motion.onBattery") -> MotionStatus.PAUSED_BATTERY
            s.batteryPercent <= cfg.int("power.criticalPercent") && !s.plugged -> MotionStatus.PAUSED_BATTERY
            externalCameraUse || System.currentTimeMillis() - externalReleasedAt < 3000 -> MotionStatus.PAUSED_CAMERA
            !screensaverVisible || !s.screenOn -> MotionStatus.WAITING
            else -> MotionStatus.RUNNING
        }
        if (wanted == MotionStatus.RUNNING) start(owner) else stop(wanted)
    }

    private fun start(owner: LifecycleOwner) {
        if (analysis != null) return
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            runCatching {
                val p = future.get()
                provider = p
                val selector = if (p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val a = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(ResolutionStrategy(android.util.Size(320, 240), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                            .build(),
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                a.setAnalyzer(executor) { image -> analyze(image) }
                p.unbindAll()
                p.bindToLifecycle(owner, selector, a)
                analysis = a
                previous = null
                _status.value = MotionStatus.RUNNING
                TechLog.d("motion", "detector started")
            }.onFailure {
                _status.value = MotionStatus.ERROR
                TechLog.w("motion", "camera start failed", it)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun stop(newStatus: MotionStatus = MotionStatus.OFF) {
        analysis?.clearAnalyzer()
        analysis?.let { a -> runCatching { provider?.unbind(a) } }
        analysis = null
        previous = null
        _status.value = newStatus
    }

    private fun analyze(image: ImageProxy) {
        image.use {
            val cfg = Graph.config.current
            val now = System.currentTimeMillis()
            if (now - lastFrameAt < 1000L / cfg.int("motion.framesPerSec").coerceAtLeast(1)) return
            lastFrameAt = now
            val plane = it.planes[0]
            val buf = plane.buffer
            val w = it.width
            val h = it.height
            val step = 8
            val cols = w / step
            val rows = h / step
            val sample = ByteArray(cols * rows)
            var sum = 0L
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val v = buf.get(r * step * plane.rowStride + c * step * plane.pixelStride)
                    sample[r * cols + c] = v
                    sum += (v.toInt() and 0xFF)
                }
            }
            val mean = sum / sample.size.coerceAtLeast(1)
            if (cfg.bool("motion.pauseInDark") && mean < 18) {
                _status.value = MotionStatus.PAUSED_DARK
                previous = null
                return
            } else if (_status.value == MotionStatus.PAUSED_DARK) {
                _status.value = MotionStatus.RUNNING
            }
            val prev = previous
            previous = sample
            if (prev == null || prev.size != sample.size) return
            var changed = 0
            for (i in sample.indices) {
                if (abs((sample[i].toInt() and 0xFF) - (prev[i].toInt() and 0xFF)) > 25) changed++
            }
            val ratio = changed.toFloat() / sample.size
            // Sensitivity 1..5 maps to the share of changed points needed: 12% .. 1.5%.
            val threshold = floatArrayOf(0.12f, 0.07f, 0.04f, 0.025f, 0.015f)[cfg.int("motion.sensitivity").coerceIn(1, 5) - 1]
            if (ratio >= threshold && now - lastTriggerAt > cfg.int("motion.cooldownSec") * 1000L) {
                lastTriggerAt = now
                ContextCompat.getMainExecutor(context).execute {
                    if (now - lastLogAt > 60_000) {
                        lastLogAt = now
                        Graph.log.log(Level.INFO, "motion", "motion_detected", "Motion detected")
                    }
                    Graph.controller.onMotion()
                }
            }
        }
    }
}
