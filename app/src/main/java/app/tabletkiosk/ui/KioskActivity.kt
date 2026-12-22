package app.tabletkiosk.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.WindowManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.tabletkiosk.Graph
import app.tabletkiosk.config.Config
import app.tabletkiosk.log.Level
import app.tabletkiosk.service.KioskService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume

/**
 * The kiosk's only activity: home app, browser host, screensaver and administrator panel
 * (spec 4, 6, 8, 10, 12, 17). It handles orientation changes itself so the page is never
 * reloaded on rotation (spec 9.4).
 */
class KioskActivity : ComponentActivity() {

    private val controller get() = Graph.controller
    private val cfg: Config get() = Graph.config.current
    private val main = Handler(Looper.getMainLooper())

    private lateinit var gestures: ExitGestureDetector
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPhotoUri: Uri? = null

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val cb = pendingFileCallback
        pendingFileCallback = null
        cb?.onReceiveValue(if (ok && pendingPhotoUri != null) arrayOf(pendingPhotoUri!!) else null)
    }

    private val requestPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        Graph.log.log(Level.INFO, "kiosk", "permissions_result", "Permissions: ${result.entries.joinToString { "${it.key.substringAfterLast('.')}=${it.value}" }}")
    }

    @SuppressLint("SourceLockedOrientationActivity")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Graph.init(applicationContext)
        KioskService.start(applicationContext)
        enableEdgeToEdge()
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        gestures = ExitGestureDetector { kind ->
            Graph.log.log(Level.INFO, "kiosk", "exit_gesture_kind", "Exit gesture: ${kind.name.lowercase()}")
            controller.onExitGesture()
        }
        Graph.browser.fileChooserLauncher = { cb, params -> launchCamera(cb, params) }
        Graph.screenshotProvider = { capture() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = onBack()
        })

        setContent { KioskRoot(this) }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(controller.ui, Graph.config.config, Graph.state.state) { ui, c, s -> Triple(ui, c, s) }.collect { (ui, c, s) ->
                    applyWindow(ui, c)
                    Graph.motion.update(this@KioskActivity, ui.screensaver && s.screenOn)
                }
            }
        }
        handleIntent(intent)
        controller.goToStartIfFresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_WAKE, false) == true) {
            controller.onScreenTurnedOn()
        }
    }

    override fun onResume() {
        super.onResume()
        controller.activityVisible = true
        hideSystemBars()
        Graph.lockdown.enterLockTask(this, cfg)
        Graph.overlay.hide()
        Graph.state.setForeground(packageName)
        controller.onKioskResumed()
        // Both modes: in full mode it counts touches inside tile apps for the idle timer (spec 8.3).
        if (cfg.bool("lockdown.watchService")) Graph.lockdown.tryEnableWatchService()
    }

    override fun onPause() {
        controller.activityVisible = false
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onDestroy() {
        if (Graph.screenshotProvider != null) Graph.screenshotProvider = null
        Graph.motion.stop()
        super.onDestroy()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.hide(WindowInsetsCompat.Type.systemBars())
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun applyWindow(ui: UiState, c: Config) {
        if (ui.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Graph.power.applyWindow(this, ui.screensaver, ui.dimmed)
        val wanted = when (c.str("screen.orientation")) {
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        }
        if (requestedOrientation != wanted) requestedOrientation = wanted
    }

    // ------------------------------------------------------------------ touches

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val ui = controller.state
        val w = window.decorView.width
        val h = window.decorView.height
        val density = resources.displayMetrics.density
        if (ui.admin != null || ui.pinPrompt) controller.onAdminActivity()
        // The test screen runs its own detector against the draft settings.
        if (ui.gestureTest) return super.dispatchTouchEvent(ev)
        if (ui.admin == null && !ui.pinPrompt && !ui.wizard) gestures.onTouch(ev, w, h, density, cfg)

        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            if (ui.dimmed || !ui.keepScreenOn) {
                controller.onUserActivity()
                return true
            }
            if (ui.screensaver) {
                // The first touch only closes the screensaver (spec 10.1).
                controller.stopScreensaver("touch")
                controller.onUserActivity()
                swallowUntilUp = true
                return true
            }
            if (ui.admin == null && !ui.pinPrompt) controller.onUserActivity()
        }
        if (swallowUntilUp) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) swallowUntilUp = false
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private var swallowUntilUp = false

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        controller.onUserActivity()
        if (isBlockedVolumeKey(keyCode)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (isBlockedVolumeKey(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    /** Volume keys are held on kiosk screens in both modes (spec 9.5); full mode also blocks them system-wide. */
    private fun isBlockedVolumeKey(keyCode: Int): Boolean =
        (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            cfg.bool("lockdown.blockVolumeKeys") && controller.state.admin == null

    private fun onBack() {
        val ui = controller.state
        when {
            ui.gestureTest -> controller.setGestureTest(false)
            ui.pinPrompt -> controller.cancelPin()
            // Back goes up one screen at a time; the panel closes only from the overview.
            adminBack != null && ui.admin == AdminScreen.SETTINGS -> adminBack?.invoke()
            ui.admin != null && ui.admin != AdminScreen.OVERVIEW -> controller.openAdmin(AdminScreen.OVERVIEW)
            ui.admin != null -> controller.closeAdmin()
            ui.message?.dismissible == true -> controller.hideMessage()
            ui.surface == Surface.SITE -> {
                // Back walks the history within the session; on the start page it does nothing.
                if (!Graph.browser.goBack() && cfg.tiles.size > 1) controller.home()
            }
            ui.surface == Surface.HOME -> Unit
            else -> Unit
        }
    }

    /** Admin screens with their own navigation register a back handler. */
    var adminBack: (() -> Unit)? = null

    // ------------------------------------------------------------------ camera for upload forms

    private fun launchCamera(cb: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        val acceptsImages = params.acceptTypes.isEmpty() || params.acceptTypes.any { it.isBlank() || it.startsWith("image") }
        if (!acceptsImages) return false
        if (checkSelfPermission(Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false
        val dir = File(cacheDir, "captures").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "photo-${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = cb
        pendingPhotoUri = uri
        return runCatching { takePicture.launch(uri); true }.getOrElse { pendingFileCallback = null; false }
    }

    fun requestRuntimePermissions(perms: Array<String>) = requestPermissions.launch(perms)

    /**
     * Shares a file through the Android share sheet (Bluetooth, e-mail, messengers). Lock task would
     * block the targets, so it is lifted while the authenticated administrator shares; onResume
     * puts it back when the kiosk returns to the front.
     */
    fun shareFile(file: File, mime: String, title: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, file.name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        Graph.log.log(Level.INFO, "kiosk", "log_shared", "Log export shared by the administrator")
        Graph.lockdown.leaveLockTask(this)
        runCatching { startActivity(Intent.createChooser(send, title)) }.onFailure {
            Graph.lockdown.enterLockTask(this, cfg)
            controller.toast(it.message ?: "error")
        }
    }

    /** Saves a copy into Downloads/Kiosk, reachable over a USB cable as "Transferring files". */
    fun saveToDownloads(file: File, mime: String): String = runCatching {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(android.provider.MediaStore.Downloads.MIME_TYPE, mime)
            put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/Kiosk")
        }
        val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("no access")
        contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        app.tabletkiosk.core.tr("Сохранено: Загрузки/Kiosk/${file.name}", "Saved: Download/Kiosk/${file.name}")
    }.getOrElse { app.tabletkiosk.core.tr("Не удалось сохранить: ", "Could not save: ") + it.message }

    // ------------------------------------------------------------------ screenshot (spec 13.2)

    private suspend fun capture(): ByteArray? {
        val view = window.decorView
        if (view.width == 0 || view.height == 0 || !hasWindowFocus() && !controller.activityVisible) return null
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val result = suspendCancellableCoroutine { cont ->
            PixelCopy.request(window, bmp, { code -> cont.resume(code) }, main)
        }
        if (result != PixelCopy.SUCCESS) return null
        return withContext(Dispatchers.Default) {
            val scaled = if (bmp.width > 1280) Bitmap.createScaledBitmap(bmp, 1280, bmp.height * 1280 / bmp.width, true) else bmp
            ByteArrayOutputStream().use { out -> scaled.compress(Bitmap.CompressFormat.PNG, 100, out); out.toByteArray() }
        }
    }

    companion object {
        const val EXTRA_WAKE = "wake"
    }
}
