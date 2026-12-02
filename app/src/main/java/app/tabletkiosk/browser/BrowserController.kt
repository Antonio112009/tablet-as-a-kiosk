package app.tabletkiosk.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import app.tabletkiosk.Graph
import app.tabletkiosk.config.Config
import app.tabletkiosk.core.tr
import app.tabletkiosk.log.Level
import app.tabletkiosk.log.TechLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream

enum class ErrorKind { OFFLINE, UNAVAILABLE }

data class BrowserError(val kind: ErrorKind, val code: String, val at: Long, val retryAt: Long)

data class BrowserState(
    val url: String = "",
    val loading: Boolean = false,
    val error: BrowserError? = null,
    val generation: Int = 0,
    val cameraInUse: Boolean = false,
    val canGoBack: Boolean = false,
)

/**
 * Kiosk browser (spec 6). The WebView itself belongs to the activity; this controller keeps the
 * state that must survive it, decides what may load and recovers from failures.
 */
class BrowserController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state.asStateFlow()

    var webView: WebView? = null
        private set
    val bridge = Bridge()

    private var pendingUrl: String? = null
    private var mainFrameFailed = false
    private var retryCount = 0
    private var retryJob: Job? = null
    private var timeoutJob: Job? = null
    private val renderCrashes = ArrayDeque<Long>()
    private var lastBlockedLog = 0L
    var fileChooserLauncher: ((ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Boolean)? = null

    private val cfg: Config get() = Graph.config.current

    /** Hung page detection (spec 6.5): a trivial script must answer within 30 s or the page reloads. */
    private fun startHangCheck() {
        scope.launch {
            while (true) {
                delay(30_000)
                val wv = webView ?: continue
                if (!cfg.bool("browser.hangCheck") || _state.value.loading || _state.value.error != null) continue
                var answered = false
                wv.evaluateJavascript("1") { answered = true }
                delay(30_000)
                if (!answered && webView === wv) {
                    Graph.log.log(Level.WARNING, "browser", "page_hung", "The page stopped responding; reloading")
                    retryNow()
                }
            }
        }
    }

    fun start() {
        startHangCheck()
        // Network came back: reload the start page if an error screen is showing (spec 6.5).
        scope.launch {
            Graph.state.state.map { it.online }.distinctUntilChanged().collect { online ->
                if (online && _state.value.error != null) {
                    TechLog.i("browser", "network back, retrying")
                    retryNow()
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun create(activityContext: Context): WebView {
        webView?.let { destroy(it) }
        val wv = WebView(activityContext)
        wv.setBackgroundColor(android.graphics.Color.WHITE)
        wv.overScrollMode = View.OVER_SCROLL_NEVER
        with(wv.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            setGeolocationEnabled(false)
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        wv.webViewClient = client
        wv.webChromeClient = chrome
        applySettings(wv, cfg)
        bridge.attach(wv, cfg)
        webView = wv
        return wv
    }

    fun applySettings(wv: WebView, c: Config = cfg) {
        with(wv.settings) {
            textZoom = 100
            setSupportZoom(c.bool("browser.pinchZoom"))
            mediaPlaybackRequiresUserGesture = !c.bool("browser.mediaAutoplay")
            val base = WebSettings.getDefaultUserAgent(context)
            val suffix = c.str("browser.userAgentSuffix").trim()
            userAgentString = if (suffix.isNotEmpty()) "$base $suffix" else base
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        wv.setInitialScale(c.int("browser.zoomPercent"))
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, c.bool("browser.thirdPartyCookies"))
        wv.isLongClickable = c.bool("browser.textSelection")
        wv.setOnLongClickListener(if (c.bool("browser.textSelection")) null else View.OnLongClickListener { true })
        wv.isHapticFeedbackEnabled = c.bool("browser.textSelection")
    }

    fun detach(wv: WebView) {
        if (webView === wv) {
            webView = null
        }
    }

    private fun destroy(wv: WebView) {
        runCatching {
            (wv.parent as? android.view.ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
    }

    // ---------------------------------------------------------------- loading

    fun rules(c: Config = cfg): UrlRules =
        UrlRules(c.list("browser.allowedUrls"), c.tiles.filter { it.isSite }.map { it.url })

    fun load(url: String) {
        if (url.isBlank()) return
        val wv = webView
        if (wv == null) {
            pendingUrl = url
            return
        }
        mainFrameFailed = false
        _state.update { it.copy(url = url, loading = true) }
        wv.loadUrl(url)
        armTimeout()
    }

    /** Remote "loadUrl": only addresses that are already allowed (spec 13.1). */
    fun loadChecked(url: String): Boolean {
        if (!rules().allows(url)) return false
        val tile = cfg.tiles.firstOrNull { it.isSite && UrlRules.hostOf(it.url) == UrlRules.hostOf(url) } ?: cfg.tiles.firstOrNull { it.isSite }
        if (tile != null && Graph.controller.state.surface != app.tabletkiosk.ui.Surface.SITE) {
            Graph.controller.openTile(tile.id)
        }
        load(url)
        return true
    }

    fun onWebViewAttached() {
        val url = pendingUrl ?: _state.value.url.takeIf { it.isNotBlank() } ?: Graph.controller.startUrlForCurrent()
        pendingUrl = null
        if (url.isNotBlank()) load(url)
    }

    fun reload() {
        val wv = webView ?: return
        if (_state.value.error != null) retryNow() else {
            _state.update { it.copy(loading = true) }
            wv.reload()
            armTimeout()
        }
        Graph.log.statIncrement("reloads")
    }

    fun goBack(): Boolean {
        val wv = webView ?: return false
        if (wv.canGoBack()) {
            wv.goBack(); return true
        }
        return false
    }

    private fun armTimeout() {
        timeoutJob?.cancel()
        val seconds = cfg.int("browser.loadTimeoutSec")
        timeoutJob = scope.launch {
            delay(seconds * 1000L)
            if (_state.value.loading) {
                webView?.stopLoading()
                fail(ErrorKind.OFFLINE, "timeout")
            }
        }
    }

    /** The visitor left the site (home screen or another tile): forget its error and stop retrying it. */
    fun leave() {
        retryJob?.cancel(); timeoutJob?.cancel()
        retryCount = 0
        _state.update { it.copy(error = null, loading = false) }
    }

    private fun fail(failKind: ErrorKind, code: String) {
        // "No connection" only when the tablet itself is offline (a timeout with Wi-Fi up is the site's fault).
        val kind = if (failKind == ErrorKind.OFFLINE && Graph.state.current.online) ErrorKind.UNAVAILABLE else failKind
        TileHealth.checkSoon()
        timeoutJob?.cancel()
        mainFrameFailed = true
        val delays = listOf(5, 10, 20, 40, 60)
        val wait = delays[retryCount.coerceAtMost(delays.lastIndex)] * 1000L
        retryCount++
        val now = System.currentTimeMillis()
        _state.update { it.copy(loading = false, error = BrowserError(kind, code, now, now + wait)) }
        Graph.log.log(
            if (retryCount >= 5) Level.PROBLEM else Level.WARNING, "browser", "page_error",
            "Page failed to load: $code", mapOf("kind" to kind.name, "attempt" to retryCount, "url" to Graph.redactUrl(_state.value.url)),
        )
        Graph.log.statIncrement("pageErrors")
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(wait)
            retryNow()
        }
    }

    fun retryNow() {
        retryJob?.cancel()
        val url = Graph.controller.startUrlForCurrent().ifBlank { _state.value.url }
        _state.update { it.copy(error = it.error) }
        load(url)
    }

    // ---------------------------------------------------------------- session reset (spec 6.6)

    fun clearSession(c: Config) {
        val wv = webView
        runCatching {
            if (c.bool("idle.clearCookies")) {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            }
            if (c.bool("idle.clearStorage")) WebStorage.getInstance().deleteAllData()
            if (c.bool("idle.clearFormData")) {
                @Suppress("DEPRECATION")
                wv?.clearFormData()
                WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
            }
            if (c.bool("idle.clearFileCache")) wv?.clearCache(true)
            wv?.clearMatches()
            wv?.setInitialScale(c.int("browser.zoomPercent"))
        }.onFailure { TechLog.w("browser", "clearSession", it) }
        releaseCamera()
        if (c.bool("idle.clearHistory")) clearHistoryAfterLoad = true
    }

    private var clearHistoryAfterLoad = false

    // ---------------------------------------------------------------- WebView callbacks

    private val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            val scheme = request.url.scheme?.lowercase()
            if (scheme == "kiosk") {
                if (bridge.originAllowed(view.url)) handleKioskLink(request.url)
                return true
            }
            if (!request.isForMainFrame && !cfg.bool("browser.strictFrames")) return false
            if (scheme != "http" && scheme != "https") {
                blocked(url, "scheme"); return true
            }
            if (scheme == "http" && !httpAllowed(request.url)) {
                blocked(url, "http"); return true
            }
            if (!rules().allows(url)) {
                blocked(url, "not_allowed"); return true
            }
            return false
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (!cfg.bool("browser.strictFrames") || request.isForMainFrame) return null
            val dest = request.requestHeaders["Sec-Fetch-Dest"]
            if (dest == "iframe" || dest == "frame") {
                if (!rules().allows(request.url.toString())) {
                    return WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
            }
            return null
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            // shouldOverrideUrlLoading is not called for POST navigations: check the allow-list here too.
            val scheme = url.substringBefore(':').lowercase()
            if ((scheme == "http" || scheme == "https") && !rules().allows(url) && !(scheme == "http" && httpAllowed(Uri.parse(url)))) {
                view.stopLoading()
                blocked(url, "post_or_redirect")
                if (view.canGoBack()) view.goBack() else retryNow()
                return
            }
            // mainFrameFailed is not reset here: the error callback may arrive before this one.
            if (_state.value.cameraInUse) releaseCamera()
            _state.update { it.copy(url = url, loading = true) }
        }

        override fun onPageFinished(view: WebView, url: String) {
            timeoutJob?.cancel()
            if (clearHistoryAfterLoad) {
                view.clearHistory(); clearHistoryAfterLoad = false
            }
            if (!mainFrameFailed) {
                if (_state.value.error != null) {
                    Graph.log.log(Level.INFO, "browser", "page_recovered", "Page loaded again after an error")
                }
                retryCount = 0
                retryJob?.cancel()
                _state.update { it.copy(url = url, loading = false, error = null, canGoBack = view.canGoBack()) }
                Graph.log.statIncrement("pageLoads")
                Graph.mqttStateChanged()
            } else {
                _state.update { it.copy(loading = false) }
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            _state.update { it.copy(url = url, canGoBack = view.canGoBack()) }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            // "No connection" only when the tablet itself is offline; a site that does not answer while
            // Wi-Fi works is "not responding" (it used to say "No connection", which misled admins).
            val offline = !Graph.state.current.online
            fail(if (offline) ErrorKind.OFFLINE else ErrorKind.UNAVAILABLE, "net_${error.errorCode}")
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            if (request.isForMainFrame && errorResponse.statusCode >= 500) fail(ErrorKind.UNAVAILABLE, "http_${errorResponse.statusCode}")
        }

        @SuppressLint("WebViewClientOnReceivedSslError")
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            Graph.log.log(Level.PROBLEM, "browser", "ssl_error", "Certificate error ${error.primaryError}", mapOf("url" to Graph.redactUrl(error.url)))
            fail(ErrorKind.UNAVAILABLE, "ssl_${error.primaryError}")
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            val now = System.currentTimeMillis()
            renderCrashes.addLast(now)
            while (renderCrashes.isNotEmpty() && now - renderCrashes.first() > 10 * 60_000) renderCrashes.removeFirst()
            Graph.log.log(
                if (renderCrashes.size > 3) Level.PROBLEM else Level.WARNING, "browser", "render_gone",
                "Page renderer stopped (crash=${detail.didCrash()})", mapOf("count10min" to renderCrashes.size),
            )
            if (webView === view) webView = null
            destroy(view)
            pendingUrl = Graph.controller.startUrlForCurrent()
            // The activity recreates the WebView when the generation changes.
            _state.update { it.copy(generation = it.generation + 1, loading = false) }
            return true
        }
    }

    private var cameraJob: Job? = null

    private fun releaseCamera() {
        cameraJob?.cancel()
        if (_state.value.cameraInUse) {
            _state.update { it.copy(cameraInUse = false) }
            Graph.motionPaused(false)
        }
    }

    private fun httpAllowed(uri: Uri): Boolean =
        cfg.bool("browser.allowHttpLan") && UrlRules.isLocalNetworkHost(uri.host ?: "")

    private fun blocked(url: String, reason: String) {
        val now = System.currentTimeMillis()
        if (now - lastBlockedLog > 2000) {
            lastBlockedLog = now
            Graph.log.log(Level.INFO, "browser", "navigation_blocked", "Blocked navigation ($reason)", mapOf("url" to Graph.redactUrl(url)))
        }
        if (cfg.bool("browser.showBlockedMessage")) {
            Graph.controller.toast(cfg.str("ui.text.blocked").ifBlank { tr("Эта страница недоступна", "This page is not available") })
        }
    }

    private fun handleKioskLink(uri: Uri) {
        when (uri.host) {
            "tile" -> uri.pathSegments.firstOrNull()?.let { Graph.controller.openTile(it) }
            "home" -> Graph.controller.home()
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            val c = cfg
            val origin = request.origin.toString().removeSuffix("/")
            val allowedOrigins = UrlRules.originRules(c.list("browser.mediaOrigins"), c.tiles.filter { it.isSite }.map { it.url })
            val originOk = allowedOrigins.any { rule -> originMatches(rule, origin) }
            val grant = request.resources.filter { r ->
                when (r) {
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> c.bool("browser.cameraEnabled") && originOk
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> c.bool("browser.microphoneEnabled") && originOk
                    else -> false
                }
            }
            if (grant.isEmpty()) {
                request.deny()
                Graph.log.log(Level.INFO, "browser", "media_denied", "Camera/microphone request denied", mapOf("origin" to origin))
            } else {
                request.grant(grant.toTypedArray())
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in grant) {
                    _state.update { it.copy(cameraInUse = true) }
                    Graph.motionPaused(true)
                    // WebView does not say when the page releases the camera: pause idle at most 10 minutes.
                    cameraJob?.cancel()
                    cameraJob = scope.launch { delay(10 * 60_000L); releaseCamera() }
                }
            }
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest) = releaseCamera()

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            callback.invoke(origin, false, false)
        }

        override fun onShowFileChooser(webView: WebView, filePathCallback: ValueCallback<Array<Uri>>, fileChooserParams: FileChooserParams): Boolean {
            if (!cfg.bool("browser.photoCapture")) return false
            return fileChooserLauncher?.invoke(filePathCallback, fileChooserParams) ?: false
        }

        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
            if (cfg.bool("log.pageConsole")) {
                val level = when (consoleMessage.messageLevel()) {
                    ConsoleMessage.MessageLevel.ERROR -> "E"
                    ConsoleMessage.MessageLevel.WARNING -> "W"
                    else -> "I"
                }
                TechLog.add(level, "console", "${consoleMessage.message()} (${consoleMessage.sourceId()?.substringAfterLast('/')}:${consoleMessage.lineNumber()})")
            }
            return true
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean = false
    }

    private fun originMatches(rule: String, origin: String): Boolean {
        if (rule == origin) return true
        val r = Uri.parse(rule)
        val o = Uri.parse(origin)
        val rh = r.host ?: return false
        val oh = o.host ?: return false
        return r.scheme == o.scheme && rh.startsWith("*.") && oh.endsWith(rh.removePrefix("*"))
    }
}
