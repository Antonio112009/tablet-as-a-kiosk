package app.tabletkiosk.browser

import app.tabletkiosk.Graph
import app.tabletkiosk.config.Config
import app.tabletkiosk.config.Source
import app.tabletkiosk.config.Tile
import app.tabletkiosk.core.tr
import app.tabletkiosk.log.Level
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Checks from the tablet whether every site tile opens (spec 15.1): each 5 minutes, right after the
 * tiles change and right after a page fails to load. The status shows one line per site tile, so a
 * fixed tile stops showing as a problem as soon as it opens, whatever the visitor is looking at.
 *
 * A local-network site that does not answer on https but does on http (Home Assistant, routers,
 * printers) is switched to http by itself; public sites are never downgraded.
 */
object TileHealth {
    data class Check(val url: String, val ok: Boolean, val reason: String?, val at: Long)

    private val _results = MutableStateFlow<Map<String, Check>>(emptyMap())
    val results: StateFlow<Map<String, Check>> = _results

    private val trigger = Channel<Unit>(Channel.CONFLATED)
    private const val PERIOD_MS = 5 * 60_000L

    fun start(scope: CoroutineScope) {
        scope.launch {
            while (isActive) {
                runCatching { checkAll() }
                withTimeoutOrNull(PERIOD_MS) { trigger.receive() }
            }
        }
    }

    /** Check again now (tiles changed, a page failed, the network came back). */
    fun checkSoon() {
        trigger.trySend(Unit)
    }

    private suspend fun checkAll() {
        if (!Graph.state.current.online) return // "no network" is shown on its own; keep the last results
        val sites = Graph.config.current.tiles.filter { it.isSite }
        val out = HashMap<String, Check>()
        for (t in sites) out[t.id] = check(t)
        _results.value = out
        for (t in sites) if (out[t.id]?.ok == true) addIconOnce(t.id)
    }

    private val iconTried = HashSet<String>()

    /** A site tile made before icons were detected (or by import) gets the site's icon once. */
    private suspend fun addIconOnce(tileId: String) {
        val t = Graph.config.current.tiles.firstOrNull { it.id == tileId } ?: return
        if (t.icon.isNotEmpty() || !iconTried.add("${t.id} ${t.url}")) return
        val png = SiteDetector.detect(t.url, tryHttp = false).getOrNull()?.icon ?: return
        val name = TileIcons.save(Graph.app, t.id, png) ?: return
        val tiles = Graph.config.current.tiles.map { if (it.id == t.id) it.copy(icon = name) else it }
        Graph.config.update(mapOf("tiles" to Config.tilesJson(tiles)), Source.SYSTEM)
    }

    private suspend fun check(t: Tile): Check {
        val now = System.currentTimeMillis()
        val first = probe(t.url)
        if (first.isSuccess) return Check(t.url, true, null, now)
        if (t.url.startsWith("https://")) {
            val http = "http://" + t.url.removePrefix("https://")
            if (probe(http).isSuccess) {
                if (SiteDetector.isHttpLan(http)) {
                    switchToHttp(t, http)
                    return Check(http, true, null, now)
                }
                return Check(t.url, false, tr(
                    "сайт работает только по http, а киоск открывает такие сайты только в локальной сети",
                    "the site only works on http, which the kiosk allows only on the local network",
                ), now)
            }
        }
        return Check(t.url, false, describe(first.exceptionOrNull()), now)
    }

    /** Any answer below 500 means the site is there (a login page or 401 included). */
    private suspend fun probe(url: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) TabletKiosk-check")
                val code = c.responseCode
                if (code >= 500) error("HTTP $code")
            } finally { c.disconnect() }
        }
    }

    fun describe(e: Throwable?): String = when {
        e is ConnectException -> tr("не удалось подключиться к сайту", "could not connect to the site")
        e is UnknownHostException -> tr("адрес сайта не найден", "site address not found")
        e is SocketTimeoutException -> tr("сайт долго не отвечает", "the site takes too long to answer")
        e is SSLException -> tr("ошибка сертификата сайта", "site certificate error")
        e?.message?.startsWith("HTTP ") == true -> tr("ошибка на стороне сайта", "error on the site's side") + " (" + e.message!!.removePrefix("HTTP ") + ")"
        else -> e?.message ?: tr("не открывается", "does not open")
    }

    private fun switchToHttp(t: Tile, http: String) {
        val cfg = Graph.config.current
        val tiles = cfg.tiles.map { if (it.id == t.id) it.copy(url = http) else it }
        val r = Graph.config.update(mapOf("tiles" to Config.tilesJson(tiles)) + TileIcons.settingsFor(tiles, cfg), Source.SYSTEM)
        if (!r.ok) return
        Graph.log.log(
            Level.WARNING, "browser", "tile_http",
            "Site tile \"${t.title}\" switched to http: https does not answer on the local network",
            mapOf("from" to t.url, "to" to http),
        )
        // The visitor may be looking at the error page of this very tile: open it again.
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (Graph.controller.state.siteTileId == t.id) Graph.controller.openTile(t.id)
        }
    }
}
