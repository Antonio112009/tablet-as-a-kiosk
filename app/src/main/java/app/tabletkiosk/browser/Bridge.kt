package app.tabletkiosk.browser

import android.net.Uri
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.tabletkiosk.Graph
import app.tabletkiosk.commands.CommandSource
import app.tabletkiosk.config.Config
import app.tabletkiosk.core.JsonCodec
import app.tabletkiosk.core.jsonOf
import app.tabletkiosk.core.toJson
import app.tabletkiosk.log.TechLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * `window.kiosk` for pages on the bridge allow-list (spec 7). Built on addWebMessageListener and
 * addDocumentStartJavaScript, so pages outside the list get neither the object nor the channel.
 */
class Bridge {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var replyProxy: JavaScriptReplyProxy? = null
    private var scriptHandler: ScriptHandler? = null
    private var attachedTo: WebView? = null
    private var origins: Set<String> = emptySet()
    private val logTimes = ArrayDeque<Long>()

    fun attach(wv: WebView, cfg: Config) {
        attachedTo = wv
        replyProxy = null
        if (!cfg.bool("bridge.enabled")) return
        origins = UrlRules.originRules(cfg.list("bridge.origins"), emptyList())
        if (origins.isEmpty()) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            TechLog.w("bridge", "WebView does not support the message listener; bridge disabled")
            return
        }
        runCatching {
            WebViewCompat.addWebMessageListener(wv, "kioskNative", origins) { _, message, sourceOrigin, isMainFrame, proxy ->
                handle(message, sourceOrigin, isMainFrame, proxy)
            }
            scriptHandler = WebViewCompat.addDocumentStartJavaScript(wv, SHIM, origins)
        }.onFailure { TechLog.e("bridge", "attach failed (check bridge.origins)", it) }
    }

    /** Settings changed: listeners can't be updated in place, so the activity recreates the WebView. */
    fun needsReattach(old: Config, new: Config): Boolean =
        old.bool("bridge.enabled") != new.bool("bridge.enabled") || old.list("bridge.origins") != new.list("bridge.origins")

    fun originAllowed(pageUrl: String?): Boolean {
        val origin = pageUrl?.let { UrlRules.originOf(it) } ?: return false
        return Graph.config.current.bool("bridge.enabled") && origins.any { it == origin || (it.contains("*.") && origin.endsWith(it.substringAfter("*"))) }
    }

    fun emit(name: String, data: Any?) {
        val proxy = replyProxy ?: return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        val msg = jsonOf("type" to "event", "name" to name, "data" to data).toString()
        runCatching { proxy.postMessage(msg) }
    }

    private fun handle(message: WebMessageCompat, origin: Uri, isMainFrame: Boolean, proxy: JavaScriptReplyProxy) {
        val raw = message.data ?: return
        val obj = runCatching { JsonCodec.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        val id = obj["id"]?.jsonPrimitive?.longOrNull ?: 0
        val method = obj["method"]?.jsonPrimitive?.content ?: return
        val args = obj["args"] as? JsonArray ?: JsonArray(emptyList())
        if (method == "__hello") {
            if (isMainFrame) replyProxy = proxy
            return
        }
        scope.launch {
            val result = runCatching { call(method, args, origin.toString()) }
            val reply = if (result.isSuccess) jsonOf("type" to "result", "id" to id, "ok" to true, "value" to result.getOrNull())
            else jsonOf("type" to "result", "id" to id, "ok" to false, "error" to (result.exceptionOrNull()?.message ?: "error"))
            runCatching { proxy.postMessage(reply.toString()) }
        }
    }

    private fun group(name: String) {
        if (!Graph.config.current.bool("bridge.groups.$name")) throw IllegalStateException("not_allowed")
    }

    private suspend fun call(method: String, args: JsonArray, origin: String): Any? {
        fun arg(i: Int) = args.getOrNull(i)
        val bus = Graph.commands
        suspend fun cmd(name: String, params: JsonObject = JsonObject(emptyMap())) =
            bus.execute(name, params, CommandSource.BRIDGE, origin).getOrThrow()
        return when (method) {
            "getInfo" -> { group("info"); Graph.publicInfo() }
            "getState" -> { group("info"); Graph.publicState() }
            "reportActivity" -> { group("session"); cmd("reportActivity") }
            "resetSession" -> { group("session"); cmd("resetSession") }
            "reload" -> { group("session"); cmd("reload") }
            "setIdlePaused" -> { group("session"); cmd("setIdlePaused", jsonOf("paused" to (arg(0)?.let { (it as? JsonPrimitive)?.content == "true" } ?: true))) }
            "setBrightness" -> { group("screen"); cmd("setBrightness", jsonOf("percent" to arg(0))) }
            "screenOff" -> { group("screen"); cmd("screenOff") }
            "startScreensaver" -> { group("screen"); cmd("startScreensaver") }
            "playSound" -> { group("sound"); cmd("playSound", jsonOf("url" to arg(0))) }
            "stopSound" -> { group("sound"); cmd("stopSound") }
            "setVolume" -> { group("sound"); cmd("setVolume", jsonOf("percent" to arg(0))) }
            "speak" -> { group("sound"); cmd("speak", jsonOf("text" to arg(0), "lang" to arg(1))) }
            "log" -> {
                group("log")
                val now = System.currentTimeMillis()
                while (logTimes.isNotEmpty() && now - logTimes.first() > 1000) logTimes.removeFirst()
                if (logTimes.size >= 10) throw IllegalStateException("rate_limited")
                logTimes.addLast(now)
                cmd("log", jsonOf("level" to arg(0), "message" to arg(1)))
            }
            "openTile" -> { group("tiles"); cmd("openTile", jsonOf("id" to arg(0))) }
            "home" -> { group("tiles"); cmd("home") }
            else -> throw IllegalArgumentException("unknown_method")
        }
    }

    companion object {
        private val METHODS = listOf(
            "getInfo", "getState", "reportActivity", "resetSession", "reload", "setIdlePaused", "setBrightness",
            "screenOff", "startScreensaver", "playSound", "stopSound", "setVolume", "speak", "log", "openTile", "home",
        )

        val SHIM = """
(function () {
  if (window.kiosk) return;
  var n = window.kioskNative;
  if (!n) return;
  var seq = 0, pending = {}, handlers = {};
  n.onmessage = function (ev) {
    var m; try { m = JSON.parse(ev.data); } catch (e) { return; }
    if (m.type === 'result') {
      var p = pending[m.id]; if (!p) return; delete pending[m.id];
      if (m.ok) p.resolve(m.value); else p.reject(new Error(m.error));
    } else if (m.type === 'event') {
      (handlers[m.name] || []).slice().forEach(function (h) { try { h(m.data); } catch (e) {} });
    }
  };
  function call(method, args) {
    return new Promise(function (resolve, reject) {
      var id = ++seq; pending[id] = { resolve: resolve, reject: reject };
      n.postMessage(JSON.stringify({ id: id, method: method, args: args || [] }));
    });
  }
  var api = {};
  ${METHODS.joinToString(",") { "'$it'" }.let { "[$it]" }}.forEach(function (m) {
    api[m] = function () { return call(m, Array.prototype.slice.call(arguments)); };
  });
  api.on = function (name, h) { (handlers[name] = handlers[name] || []).push(h); };
  api.off = function (name, h) { handlers[name] = (handlers[name] || []).filter(function (x) { return x !== h; }); };
  Object.defineProperty(window, 'kiosk', { value: Object.freeze(api), configurable: false });
  n.postMessage(JSON.stringify({ id: 0, method: '__hello', args: [] }));
})();
""".trimIndent()
    }
}

@Suppress("unused")
private fun Any?.toJsonValue() = toJson(this)
