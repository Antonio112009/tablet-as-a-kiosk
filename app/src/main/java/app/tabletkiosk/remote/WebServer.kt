package app.tabletkiosk.remote

import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import app.tabletkiosk.BuildConfig
import app.tabletkiosk.Graph
import app.tabletkiosk.commands.CommandException
import app.tabletkiosk.commands.CommandSource
import app.tabletkiosk.config.Config
import app.tabletkiosk.config.Settings
import app.tabletkiosk.config.Source
import app.tabletkiosk.config.Tile
import app.tabletkiosk.core.JsonCodec
import app.tabletkiosk.core.constantTimeEquals
import app.tabletkiosk.core.jsonOf
import app.tabletkiosk.core.randomToken
import app.tabletkiosk.core.toJson
import app.tabletkiosk.log.EventQuery
import app.tabletkiosk.log.Level
import app.tabletkiosk.log.TechLog
import app.tabletkiosk.secrets.TokenLevel
import app.tabletkiosk.state.StatusReport
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private data class PanelSession(val id: String, val csrf: String, var lastSeen: Long)

private data class Caller(val level: TokenLevel, val actor: String, val viaSession: Boolean, val source: CommandSource)

private class HttpError(val status: NanoHTTPD.Response.Status, val code: String, msg: String) : Exception(msg)

/**
 * Web panel and REST API served by the tablet itself over HTTPS (spec 13.2, 13.3).
 * Off until remote access is switched on and a panel password or API token exists.
 */
class WebServer(private val context: Context) {

    private var server: Http? = null
    private val tls = Tls(context)
    private val sessions = ConcurrentHashMap<String, PanelSession>()
    private val failures = ConcurrentHashMap<String, Pair<Int, Long>>() // ip -> (fails, lockedUntil)
    private val lockLevels = ConcurrentHashMap<String, Int>()
    private val rate = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private var nsdListener: NsdManager.RegistrationListener? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile var lastError: String = ""
        private set
    val running: Boolean get() = server?.isAlive == true
    val port: Int get() = Graph.config.current.int("remote.panel.port")
    fun fingerprint(): String = runCatching { tls.fingerprint() }.getOrDefault("")

    private fun wanted(c: Config = Graph.config.current) =
        c.bool("remote.enabled") && (c.bool("remote.panel.enabled") || c.bool("remote.api.enabled"))

    @Synchronized
    fun ensureRunning() {
        if (!wanted()) { stop(); return }
        if (running) return
        runCatching {
            val s = Http(port)
            s.makeSecure(tls.serverSocketFactory(), null)
            s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
            server = s
            lastError = ""
            registerMdns()
            Graph.log.log(Level.INFO, "remote", "panel_started", "Web panel listening on port $port")
        }.onFailure {
            lastError = it.message ?: it.javaClass.simpleName
            Graph.log.log(Level.WARNING, "remote", "panel_failed", "Web panel could not start: $lastError")
        }
    }

    @Synchronized
    fun stop() {
        server?.let { runCatching { it.stop() } }
        server = null
        unregisterMdns()
    }

    fun onConfigChanged(changes: Map<String, JsonElement>) {
        if (changes.keys.any { it.startsWith("remote.") }) {
            scope.launch {
                stop()
                ensureRunning()
            }
        }
    }

    private fun registerMdns() {
        if (!Graph.config.current.bool("remote.panel.mdns")) return
        runCatching {
            val nsd = context.getSystemService(NsdManager::class.java)
            val info = NsdServiceInfo().apply {
                serviceName = Graph.deviceName
                serviceType = "_https._tcp."
                port = this@WebServer.port
                setAttribute("app", "tablet-kiosk")
            }
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            }
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
            nsdListener = l
        }
    }

    private fun unregisterMdns() {
        val l = nsdListener ?: return
        nsdListener = null
        runCatching { context.getSystemService(NsdManager::class.java).unregisterService(l) }
    }

    // ------------------------------------------------------------------ HTTP

    private inner class Http(port: Int) : NanoHTTPD(port) {
        override fun serve(session: IHTTPSession): Response = try {
            // The panel may be read in another language than the tablet's (its own switch).
            app.tabletkiosk.core.Lang.withLanguage(session.headers["x-panel-language"]) { route(session) }
        } catch (e: HttpError) {
            json(e.status, jsonOf("error" to jsonOf("code" to e.code, "message" to e.message)))
        } catch (e: CommandException) {
            json(Response.Status.BAD_REQUEST, jsonOf("error" to jsonOf("code" to e.code, "message" to e.message)))
        } catch (e: Exception) {
            TechLog.e("http", "${session.method} ${session.uri}", e)
            json(Response.Status.INTERNAL_ERROR, jsonOf("error" to jsonOf("code" to "internal", "message" to (e.message ?: "error"))))
        }.also { r ->
            secureHeaders(r)
            // NanoHTTPD 2.3.1 does not drain unread request bodies; close the connection after errors.
            if (r.status.requestStatus >= 400) r.closeConnection(true)
        }
    }

    private fun secureHeaders(r: NanoHTTPD.Response) {
        r.addHeader("X-Content-Type-Options", "nosniff")
        r.addHeader("X-Frame-Options", "DENY")
        r.addHeader("Referrer-Policy", "no-referrer")
        r.addHeader("Cache-Control", "no-store")
        r.addHeader("Content-Security-Policy", "default-src 'self'; img-src 'self' data: blob:; style-src 'self'; script-src 'self'; connect-src 'self'")
    }

    private fun ip(s: NanoHTTPD.IHTTPSession): String = s.headers["remote-addr"] ?: s.remoteIpAddress ?: "?"

    private fun route(s: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val c = Graph.config.current
        val uri = s.uri.removeSuffix("/").ifEmpty { "/" }
        val method = s.method

        // Static panel files
        if (method == NanoHTTPD.Method.GET && !uri.startsWith("/api/") && !uri.startsWith("/auth/")) {
            if (!c.bool("remote.panel.enabled")) throw HttpError(NanoHTTPD.Response.Status.NOT_FOUND, "panel_disabled", "web panel is disabled")
            return asset(if (uri == "/") "index.html" else uri.removePrefix("/"))
        }
        if (uri.startsWith("/auth/")) return auth(s, uri)
        if (uri.startsWith("/api/v1")) {
            val caller = authenticate(s)
            return api(s, uri.removePrefix("/api/v1").ifEmpty { "/" }, caller)
        }
        throw HttpError(NanoHTTPD.Response.Status.NOT_FOUND, "not_found", "not found")
    }

    private fun asset(path: String): NanoHTTPD.Response {
        if (path.contains("..")) throw HttpError(NanoHTTPD.Response.Status.NOT_FOUND, "not_found", "not found")
        val mime = when (path.substringAfterLast('.')) {
            "html" -> "text/html; charset=utf-8"
            "js" -> "application/javascript; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            else -> "application/octet-stream"
        }
        val bytes = runCatching { context.assets.open("panel/$path").use { it.readBytes() } }.getOrNull()
            ?: throw HttpError(NanoHTTPD.Response.Status.NOT_FOUND, "not_found", "not found")
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, mime, bytes.inputStream(), bytes.size.toLong())
    }

    // ------------------------------------------------------------------ auth

    private fun sessionFrom(s: NanoHTTPD.IHTTPSession): PanelSession? {
        val id = s.cookies.read("kiosk_session") ?: return null
        val ps = sessions[id] ?: return null
        val timeout = Graph.config.current.int("remote.panel.sessionTimeoutMin") * 60_000L
        if (System.currentTimeMillis() - ps.lastSeen > timeout) {
            sessions.remove(id); return null
        }
        ps.lastSeen = System.currentTimeMillis()
        return ps
    }

    private fun auth(s: NanoHTTPD.IHTTPSession, uri: String): NanoHTTPD.Response {
        val c = Graph.config.current
        if (!c.bool("remote.panel.enabled")) throw HttpError(NanoHTTPD.Response.Status.NOT_FOUND, "panel_disabled", "web panel is disabled")
        when (uri) {
            "/auth/me" -> {
                val ps = sessionFrom(s)
                return json(NanoHTTPD.Response.Status.OK, jsonOf(
                    "authenticated" to (ps != null), "csrf" to ps?.csrf, "device" to Graph.deviceName,
                    "language" to c.language, "passwordSet" to Graph.secrets.isPanelPasswordSet, "version" to BuildConfig.VERSION_NAME,
                ))
            }
            "/auth/login" -> {
                if (s.method != NanoHTTPD.Method.POST) throw HttpError(NanoHTTPD.Response.Status.METHOD_NOT_ALLOWED, "method", "POST only")
                val address = ip(s)
                val (fails, until) = failures[address] ?: (0 to 0L)
                if (until > System.currentTimeMillis()) {
                    throw HttpError(NanoHTTPD.Response.Status.TOO_MANY_REQUESTS, "locked", "too many attempts; wait ${(until - System.currentTimeMillis()) / 1000} s")
                }
                if (!Graph.secrets.isPanelPasswordSet) throw HttpError(NanoHTTPD.Response.Status.FORBIDDEN, "no_password", "set the panel password on the tablet first")
                val body = bodyJson(s)
                val password = body["password"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: ""
                if (!Graph.secrets.checkPanelPassword(password)) {
                    val n = fails + 1
                    if (n >= 5) {
                        val level = lockLevels.merge(address, 1, Int::plus) ?: 1
                        val minutes = minOf(30, 1 shl (level - 1))
                        failures[address] = 0 to (System.currentTimeMillis() + minutes * 60_000L)
                        Graph.log.log(Level.PROBLEM, "security", "panel_lockout", "Web panel login blocked for $minutes min after wrong passwords", mapOf("ip" to address))
                    } else {
                        failures[address] = n to 0L
                        Graph.log.log(Level.WARNING, "security", "panel_password_wrong", "Wrong web panel password", mapOf("ip" to address))
                    }
                    throw HttpError(NanoHTTPD.Response.Status.UNAUTHORIZED, "wrong_password", "wrong password")
                }
                failures.remove(address); lockLevels.remove(address)
                val ps = PanelSession(randomToken(24), randomToken(16), System.currentTimeMillis())
                sessions[ps.id] = ps
                Graph.log.log(Level.INFO, "remote", "panel_login", "Signed in to the web panel", mapOf("ip" to address))
                val r = json(NanoHTTPD.Response.Status.OK, jsonOf("ok" to true, "csrf" to ps.csrf))
                r.addHeader("Set-Cookie", "kiosk_session=${ps.id}; Path=/; Secure; HttpOnly; SameSite=Strict")
                return r
            }
            "/auth/logout" -> {
                sessionFrom(s)?.let { sessions.remove(it.id) }
                val r = json(NanoHTTPD.Response.Status.OK, jsonOf("ok" to true))
                r.addHeader("Set-Cookie", "kiosk_session=; Path=/; Secure; HttpOnly; SameSite=Strict; Max-Age=0")
                return r
            }
        }
        throw HttpError(NanoHTTPD.Response.Status.NOT_FOUND, "not_found", "not found")
    }

    private fun authenticate(s: NanoHTTPD.IHTTPSession): Caller {
        val c = Graph.config.current
        val bearer = s.headers["authorization"]?.takeIf { it.startsWith("Bearer ", true) }?.substring(7)?.trim()
        if (bearer != null) {
            if (!c.bool("remote.api.enabled")) throw HttpError(NanoHTTPD.Response.Status.FORBIDDEN, "api_disabled", "REST API is disabled")
            val token = Graph.secrets.findToken(bearer) ?: throw HttpError(NanoHTTPD.Response.Status.UNAUTHORIZED, "bad_token", "invalid token")
            val now = System.currentTimeMillis()
            val q = rate.getOrPut(token.id) { ArrayDeque() }
            synchronized(q) {
                while (q.isNotEmpty() && now - q.first() > 1000) q.removeFirst()
                if (q.size >= c.int("remote.api.rateLimitPerSec")) throw HttpError(NanoHTTPD.Response.Status.TOO_MANY_REQUESTS, "rate_limited", "too many requests")
                q.addLast(now)
            }
            Graph.secrets.touchToken(token.id)
            return Caller(TokenLevel.valueOf(token.level), "token:${token.name}", false, CommandSource.REST)
        }
        val ps = sessionFrom(s) ?: throw HttpError(NanoHTTPD.Response.Status.UNAUTHORIZED, "unauthenticated", "sign in first")
        if (s.method != NanoHTTPD.Method.GET) {
            val header = s.headers["x-csrf-token"] ?: ""
            if (!constantTimeEquals(header, ps.csrf)) throw HttpError(NanoHTTPD.Response.Status.FORBIDDEN, "csrf", "missing CSRF token")
        }
        return Caller(TokenLevel.ADMIN, "panel", true, CommandSource.PANEL)
    }

    private fun need(caller: Caller, level: TokenLevel) {
        if (caller.level.ordinal < level.ordinal) throw HttpError(NanoHTTPD.Response.Status.FORBIDDEN, "forbidden", "token level ${caller.level.name.lowercase()} is not enough")
    }

    // ------------------------------------------------------------------ API

    private fun api(s: NanoHTTPD.IHTTPSession, path: String, caller: Caller): NanoHTTPD.Response {
        val m = s.method
        val q = s.parameters.mapValues { it.value.firstOrNull() ?: "" }
        val ok = NanoHTTPD.Response.Status.OK
        val src = if (caller.viaSession) Source.PANEL else Source.REST
        return when {
            path == "/status" && m == NanoHTTPD.Method.GET -> { need(caller, TokenLevel.READ); json(ok, StatusReport.build(this)) }
            path == "/info" && m == NanoHTTPD.Method.GET -> { need(caller, TokenLevel.READ); json(ok, toJson(Graph.publicInfo() + ("system" to JsonCodec.encodeToJsonElement(app.tabletkiosk.state.SystemInfo.serializer(), Graph.state.systemInfo())))) }
            path == "/events" && m == NanoHTTPD.Method.GET -> {
                need(caller, TokenLevel.READ)
                val list = Graph.log.query(eventQuery(q))
                json(ok, JsonCodec.encodeToJsonElement(ListSerializer(app.tabletkiosk.log.Event.serializer()), list))
            }
            path == "/events/export" && m == NanoHTTPD.Method.GET -> {
                need(caller, TokenLevel.READ)
                val buf = java.io.StringWriter()
                val csv = q["format"] == "csv"
                if (csv) Graph.log.exportCsv(eventQuery(q), buf) else Graph.log.exportJsonLines(eventQuery(q), buf)
                download(buf.toString().toByteArray(), if (csv) "text/csv" else "application/x-ndjson", "kiosk-events.${if (csv) "csv" else "jsonl"}")
            }
            path == "/events/stream" && m == NanoHTTPD.Method.GET -> { need(caller, TokenLevel.READ); eventStream(q["level"]) }
            path == "/techlog" && m == NanoHTTPD.Method.GET -> {
                need(caller, TokenLevel.READ)
                json(ok, JsonCodec.encodeToJsonElement(ListSerializer(app.tabletkiosk.log.TechLine.serializer()), TechLog.snapshot(q["after"]?.toLongOrNull() ?: 0)))
            }
            path == "/techlog/stream" && m == NanoHTTPD.Method.GET -> { need(caller, TokenLevel.READ); techStream() }
            path == "/screenshot" && m == NanoHTTPD.Method.GET -> {
                need(caller, TokenLevel.READ)
                val png = runBlocking { withTimeoutOrNull(5000) { kotlinx.coroutines.withContext(Dispatchers.Main) { Graph.screenshot() } } }
                    ?: throw HttpError(NanoHTTPD.Response.Status.SERVICE_UNAVAILABLE, "no_screenshot", "screenshot not available (screen off or another app in front)")
                NanoHTTPD.newFixedLengthResponse(ok, "image/png", png.inputStream(), png.size.toLong())
            }
            path.startsWith("/commands/") && m == NanoHTTPD.Method.POST -> {
                val name = path.removePrefix("/commands/")
                val def = Graph.commands.def(name) ?: throw HttpError(NanoHTTPD.Response.Status.NOT_FOUND, "unknown_command", "unknown command")
                need(caller, def.restLevel)
                val params = bodyJsonOrEmpty(s)
                val r = runBlocking { Graph.commands.execute(name, params, caller.source, caller.actor) }
                r.exceptionOrNull()?.let { throw it }
                json(ok, jsonOf("ok" to true, "result" to r.getOrNull()))
            }
            path == "/settings" && m == NanoHTTPD.Method.GET -> { need(caller, TokenLevel.ADMIN); json(ok, settingsJson()) }
            path == "/settings" && (m == NanoHTTPD.Method.PATCH || m == NanoHTTPD.Method.POST) -> {
                need(caller, TokenLevel.ADMIN)
                val body = bodyJson(s)
                val r = Graph.config.update(body, src)
                if (!r.ok) json(NanoHTTPD.Response.Status.BAD_REQUEST, jsonOf("error" to jsonOf("code" to "invalid", "message" to "validation failed"), "errors" to r.errors))
                else json(ok, jsonOf("ok" to true, "applied" to r.applied.keys.toList()))
            }
            path == "/config/export" && m == NanoHTTPD.Method.GET -> {
                need(caller, TokenLevel.ADMIN)
                download(Graph.config.exportJson().toByteArray(), "application/json", "kiosk-config.json")
            }
            path == "/config/import" && m == NanoHTTPD.Method.POST -> {
                need(caller, TokenLevel.ADMIN)
                val text = bodyText(s)
                val parsed = Graph.config.parseImport(text).getOrElse { throw HttpError(NanoHTTPD.Response.Status.BAD_REQUEST, "bad_config", it.message ?: "invalid file") }
                val diff = Graph.config.diff(parsed).map { jsonOf("key" to it.key, "old" to it.old, "new" to it.new) }
                if (q["apply"] == "1") {
                    val r = Graph.config.applyImport(parsed, src, confirmedOnDevice = false)
                    if (!r.ok) json(NanoHTTPD.Response.Status.BAD_REQUEST, jsonOf("errors" to r.errors))
                    else json(ok, jsonOf("ok" to true, "applied" to r.applied.keys.toList(), "note" to "remote access switches are never changed by an import"))
                } else json(ok, jsonOf("diff" to diff))
            }
            path == "/tiles" && m == NanoHTTPD.Method.GET -> { need(caller, TokenLevel.ADMIN); json(ok, Graph.config.current.raw("tiles")) }
            path == "/tiles" && m == NanoHTTPD.Method.PUT -> {
                need(caller, TokenLevel.ADMIN)
                val arr = JsonCodec.parseToJsonElement(bodyText(s))
                val tiles = runCatching { JsonCodec.decodeFromJsonElement(ListSerializer(Tile.serializer()), arr) }
                    .getOrElse { throw HttpError(NanoHTTPD.Response.Status.BAD_REQUEST, "bad_tiles", it.message ?: "invalid") }
                val r = Graph.config.update(mapOf("tiles" to Config.tilesJson(tiles)) + app.tabletkiosk.browser.TileIcons.settingsFor(tiles, Graph.config.current), src)
                if (r.ok) app.tabletkiosk.browser.TileIcons.cleanup(context, tiles)
                if (!r.ok) json(NanoHTTPD.Response.Status.BAD_REQUEST, jsonOf("errors" to r.errors)) else json(ok, jsonOf("ok" to true))
            }
            path.startsWith("/tiles/icons/") && m == NanoHTTPD.Method.GET -> {
                need(caller, TokenLevel.READ)
                val name = path.removePrefix("/tiles/icons/")
                val f = app.tabletkiosk.browser.TileIcons.file(context, Tile(id = "", type = "site", icon = name))
                    ?: throw HttpError(NanoHTTPD.Response.Status.NOT_FOUND, "not_found", "no such icon")
                NanoHTTPD.newFixedLengthResponse(ok, "image/png", f.inputStream(), f.length())
            }
            path == "/site-info" && m == NanoHTTPD.Method.POST -> {
                // Opens a website from the tablet for a new site tile: its name, icon and whether it opens.
                need(caller, TokenLevel.ADMIN)
                val b = bodyJson(s)
                val url = (b["url"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: ""
                val tileId = (b["tileId"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: ""
                val info = runBlocking { app.tabletkiosk.browser.SiteDetector.detect(url) }
                    .getOrElse { throw HttpError(NanoHTTPD.Response.Status.BAD_REQUEST, "site_unreachable", it.message ?: "could not open the site") }
                // A fresh file name per check, so cancelling an edit never changes the saved tile's icon.
                val icon = info.icon?.let { app.tabletkiosk.browser.TileIcons.save(context, "$tileId-${randomToken(3).filter { c -> c.isLetterOrDigit() }}", it) }
                json(ok, jsonOf("openedUrl" to info.openedUrl, "finalUrl" to info.finalUrl, "title" to info.title, "icon" to icon,
                    "httpLan" to app.tabletkiosk.browser.SiteDetector.isHttpLan(info.openedUrl),
                    "httpLanAllowed" to Graph.config.current.bool("browser.allowHttpLan")))
            }
            path == "/ui/meta" && m == NanoHTTPD.Method.GET -> { need(caller, TokenLevel.READ); json(ok, app.tabletkiosk.ui.PanelMeta.build()) }
            path.startsWith("/apps/") && path.endsWith("/icon") && m == NanoHTTPD.Method.GET -> {
                need(caller, TokenLevel.READ)
                val pkg = path.removePrefix("/apps/").removeSuffix("/icon")
                val png = app.tabletkiosk.ui.PanelMeta.appIcon(context, pkg) ?: throw HttpError(NanoHTTPD.Response.Status.NOT_FOUND, "not_found", "no such app")
                val r = NanoHTTPD.newFixedLengthResponse(ok, "image/png", png.inputStream(), png.size.toLong())
                r
            }
            path == "/apps" && m == NanoHTTPD.Method.GET -> { need(caller, TokenLevel.ADMIN); json(ok, toJson(app.tabletkiosk.ui.InstalledApps.list(context, q["system"] == "1"))) }
            path == "/media" && m == NanoHTTPD.Method.GET -> { need(caller, TokenLevel.ADMIN); json(ok, toJson(Graph.media.list())) }
            path == "/media" && m == NanoHTTPD.Method.POST -> {
                need(caller, TokenLevel.ADMIN)
                val files = HashMap<String, String>()
                s.parseBody(files)
                val saved = mutableListOf<String>()
                for ((field, tmp) in files) {
                    val original = s.parameters[field]?.firstOrNull() ?: field
                    saved += Graph.media.add(File(tmp), original)
                }
                json(ok, jsonOf("ok" to true, "saved" to saved))
            }
            path.startsWith("/media/") && m == NanoHTTPD.Method.DELETE -> {
                need(caller, TokenLevel.ADMIN)
                Graph.media.delete(path.removePrefix("/media/"))
                json(ok, jsonOf("ok" to true))
            }
            path.startsWith("/media/") && m == NanoHTTPD.Method.GET -> {
                need(caller, TokenLevel.READ)
                val f = Graph.media.file(path.removePrefix("/media/")) ?: throw HttpError(NanoHTTPD.Response.Status.NOT_FOUND, "not_found", "no such file")
                NanoHTTPD.newFixedLengthResponse(ok, Graph.media.mime(f.name), f.inputStream(), f.length())
            }
            path == "/update/upload" && m == NanoHTTPD.Method.POST -> {
                need(caller, TokenLevel.ADMIN)
                if (!Graph.config.current.bool("update.panelUpload")) throw HttpError(NanoHTTPD.Response.Status.FORBIDDEN, "disabled", "updates via the panel are disabled")
                val files = HashMap<String, String>()
                s.parseBody(files)
                val tmp = files.values.firstOrNull() ?: throw HttpError(NanoHTTPD.Response.Status.BAD_REQUEST, "no_file", "no file")
                val staged = File(context.cacheDir, "upload.apk")
                File(tmp).copyTo(staged, overwrite = true)
                val version = runCatching { Graph.updater.acceptUpload(staged, q["install"] == "now") }
                    .getOrElse { throw HttpError(NanoHTTPD.Response.Status.BAD_REQUEST, "bad_apk", it.message ?: "invalid APK") }
                json(ok, jsonOf("ok" to true, "version" to version))
            }
            path == "/update/install" && m == NanoHTTPD.Method.POST -> {
                need(caller, TokenLevel.ADMIN)
                val started = runBlocking { kotlinx.coroutines.withContext(Dispatchers.Main) { Graph.updater.installDownloaded() } }
                json(ok, jsonOf("ok" to started))
            }
            path == "/update/check" && m == NanoHTTPD.Method.POST -> { need(caller, TokenLevel.CONTROL); json(ok, toJson(runBlocking { Graph.updater.checkNow() })) }
            path == "/diagnostics" && m == NanoHTTPD.Method.GET -> { need(caller, TokenLevel.ADMIN); download(diagnostics(), "application/zip", "kiosk-diagnostics-${Graph.deviceId}.zip") }
            path == "/tokens" && m == NanoHTTPD.Method.GET -> {
                need(caller, TokenLevel.ADMIN)
                json(ok, toJson(Graph.secrets.tokens().map { mapOf("id" to it.id, "name" to it.name, "level" to it.level.lowercase(), "created" to it.created, "lastUsed" to it.lastUsed) }))
            }
            path == "/tokens" && m == NanoHTTPD.Method.POST -> {
                need(caller, TokenLevel.ADMIN)
                val b = bodyJson(s)
                val name = (b["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "token"
                val level = runCatching { TokenLevel.valueOf(((b["level"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "read").uppercase()) }.getOrDefault(TokenLevel.READ)
                val (t, plain) = Graph.secrets.createToken(name, level)
                Graph.log.log(Level.WARNING, "security", "token_created", "API token \"${t.name}\" created (${level.name.lowercase()})", source = src.name.lowercase())
                json(ok, jsonOf("id" to t.id, "name" to t.name, "level" to t.level.lowercase(), "token" to plain))
            }
            path.startsWith("/tokens/") && m == NanoHTTPD.Method.DELETE -> {
                need(caller, TokenLevel.ADMIN)
                Graph.secrets.deleteToken(path.removePrefix("/tokens/"))
                Graph.log.log(Level.WARNING, "security", "token_deleted", "API token deleted", source = src.name.lowercase())
                json(ok, jsonOf("ok" to true))
            }
            path == "/pin" && m == NanoHTTPD.Method.POST -> {
                need(caller, TokenLevel.ADMIN)
                val pin = (bodyJson(s)["pin"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: ""
                if (Graph.secrets.validatePinFormat(pin) != null) throw HttpError(NanoHTTPD.Response.Status.BAD_REQUEST, "bad_pin", "PIN must be 4–12 digits and not trivial")
                Graph.secrets.setPin(pin)
                Graph.log.log(Level.WARNING, "security", "pin_changed", "PIN changed from the web panel", source = src.name.lowercase())
                json(ok, jsonOf("ok" to true))
            }
            path == "/password" && m == NanoHTTPD.Method.POST -> {
                need(caller, TokenLevel.ADMIN)
                if (!caller.viaSession) throw HttpError(NanoHTTPD.Response.Status.FORBIDDEN, "panel_only", "only from the web panel")
                val b = bodyJson(s)
                val old = (b["old"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: ""
                val new = (b["new"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: ""
                if (!Graph.secrets.checkPanelPassword(old)) throw HttpError(NanoHTTPD.Response.Status.FORBIDDEN, "wrong_password", "current password is wrong")
                if (new.length < 10) throw HttpError(NanoHTTPD.Response.Status.BAD_REQUEST, "weak", "at least 10 characters")
                Graph.secrets.setPanelPassword(new)
                sessions.clear()
                Graph.log.log(Level.WARNING, "security", "panel_password_changed", "Web panel password changed")
                json(ok, jsonOf("ok" to true))
            }
            path == "/mqtt/password" && m == NanoHTTPD.Method.POST -> {
                need(caller, TokenLevel.ADMIN)
                Graph.secrets.mqttPassword = (bodyJson(s)["password"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                Graph.mqtt.reconnect()
                json(ok, jsonOf("ok" to true))
            }
            path == "/webhook/secret" && m == NanoHTTPD.Method.POST -> {
                need(caller, TokenLevel.ADMIN)
                json(ok, jsonOf("secret" to Graph.secrets.regenerateWebhookSecret()))
            }
            path == "/tls" && m == NanoHTTPD.Method.POST -> {
                need(caller, TokenLevel.ADMIN)
                val files = HashMap<String, String>()
                s.parseBody(files)
                val file = files["file"] ?: throw HttpError(NanoHTTPD.Response.Status.BAD_REQUEST, "no_file", "no file")
                val pw = s.parameters["password"]?.firstOrNull() ?: ""
                runCatching { tls.installCustom(File(file).readBytes(), pw) }.getOrElse { throw HttpError(NanoHTTPD.Response.Status.BAD_REQUEST, "bad_cert", it.message ?: "invalid") }
                Graph.log.log(Level.WARNING, "security", "tls_custom", "Custom panel certificate installed")
                scope.launch { delay(500); stop(); ensureRunning() }
                json(ok, jsonOf("ok" to true))
            }
            path == "/stats" && m == NanoHTTPD.Method.GET -> { need(caller, TokenLevel.READ); json(ok, toJson(Graph.log.stats(q["days"]?.toIntOrNull() ?: 30))) }
            path == "/stats/export" && m == NanoHTTPD.Method.GET -> {
                need(caller, TokenLevel.READ)
                val stats = Graph.log.stats(q["days"]?.toIntOrNull() ?: 90)
                val keys = stats.values.flatMap { it.keys }.toSortedSet()
                val csv = buildString {
                    append("day,").append(keys.joinToString(",")).append('\n')
                    for ((day, values) in stats) append(day).append(',').append(keys.joinToString(",") { (values[it] ?: 0).toString() }).append('\n')
                }
                download(csv.toByteArray(), "text/csv", "kiosk-stats.csv")
            }
            path == "/openapi.json" && m == NanoHTTPD.Method.GET -> asset("openapi.json")
            else -> throw HttpError(NanoHTTPD.Response.Status.NOT_FOUND, "not_found", "no such endpoint")
        }
    }

    private fun settingsJson(): JsonObject {
        val c = Graph.config.current
        val defs = Settings.all.map { d ->
            jsonOf(
                "key" to d.key, "section" to d.section.name.lowercase(), "sectionTitle" to d.section.title.get(),
                "title" to d.title.get(), "description" to d.description?.get(),
                "type" to when (val t = d.type) {
                    app.tabletkiosk.config.SType.Bool -> "bool"
                    is app.tabletkiosk.config.SType.IntR -> "int"
                    is app.tabletkiosk.config.SType.Str -> "string"
                    is app.tabletkiosk.config.SType.Choice -> "choice"
                    app.tabletkiosk.config.SType.StrList -> "list"
                    app.tabletkiosk.config.SType.Url -> "url"
                    app.tabletkiosk.config.SType.Color -> "color"
                    app.tabletkiosk.config.SType.TimeWindow -> "window"
                    app.tabletkiosk.config.SType.Structured -> "structured"
                    else -> t.toString()
                },
                "min" to (d.type as? app.tabletkiosk.config.SType.IntR)?.min,
                "max" to (d.type as? app.tabletkiosk.config.SType.IntR)?.max,
                "zero" to (d.type as? app.tabletkiosk.config.SType.IntR)?.zeroMeans?.get(),
                "unit" to (d.type as? app.tabletkiosk.config.SType.IntR)?.unit?.get(),
                "choices" to (d.type as? app.tabletkiosk.config.SType.Choice)?.values?.map { mapOf("value" to it.first, "title" to it.second.get()) },
                "default" to d.default, "value" to c.raw(d.key),
                "fullOnly" to d.fullModeOnly, "basic" to d.basic, "ha" to d.ha.name.lowercase(),
                "available" to (!(d.fullModeOnly && !Graph.lockdown.isDeviceOwner) && !(d.lightModeOnly && Graph.lockdown.isDeviceOwner)),
            )
        }
        return jsonOf("defs" to defs, "mode" to Graph.lockdown.mode.name.lowercase())
    }

    private fun eventQuery(q: Map<String, String>) = EventQuery(
        since = q["since"]?.toLongOrNull(),
        until = q["until"]?.toLongOrNull(),
        minLevel = q["level"]?.let { l -> Level.entries.firstOrNull { it.name.equals(l, true) } },
        category = q["category"],
        text = q["q"],
        limit = q["limit"]?.toIntOrNull() ?: 500,
        afterId = q["afterId"]?.toLongOrNull(),
    )

    // ------------------------------------------------------------------ streams (Server-Sent Events)

    private fun sse(block: suspend (send: (String, String) -> Unit) -> Unit): NanoHTTPD.Response {
        val input = PipedInputStream(64 * 1024)
        val out = PipedOutputStream(input)
        val job: Job = scope.launch {
            try {
                block { event, data ->
                    val frame = "event: $event\ndata: ${data.replace("\n", "\ndata: ")}\n\n".toByteArray()
                    synchronized(out) {
                        out.write(frame)
                        out.flush()
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { out.close() }
            }
        }
        val stream = object : InputStream() {
            override fun read(): Int = input.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len)
            override fun close() { job.cancel(); input.close() }
        }
        val r = NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, "text/event-stream", stream)
        r.addHeader("X-Accel-Buffering", "no")
        return r
    }

    private fun eventStream(minLevel: String?): NanoHTTPD.Response = sse { send ->
        val min = minLevel?.let { l -> Level.entries.firstOrNull { it.name.equals(l, true) } }
        send("hello", "{}")
        val heartbeat = scope.launch { while (true) { delay(20_000); send("ping", "{}") } }
        try {
            Graph.log.events.collect { e ->
                val lvl = Level.entries.first { it.name.equals(e.level, true) }
                if (min == null || lvl.ordinal >= min.ordinal) send("event", JsonCodec.encodeToString(app.tabletkiosk.log.Event.serializer(), e))
            }
        } finally { heartbeat.cancel() }
    }

    private fun techStream(): NanoHTTPD.Response = sse { send ->
        send("hello", "{}")
        val heartbeat = scope.launch { while (true) { delay(20_000); send("ping", "{}") } }
        try {
            merge(TechLog.flow).collect { l -> send("line", JsonCodec.encodeToString(app.tabletkiosk.log.TechLine.serializer(), l)) }
        } finally { heartbeat.cancel() }
    }

    // ------------------------------------------------------------------ diagnostics (spec 15.4)

    private fun diagnostics(): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
            }
            put("status.json", StatusReport.build(this).toString())
            put("config.json", Graph.config.exportJson())
            val events = java.io.StringWriter()
            Graph.log.exportJsonLines(EventQuery(since = System.currentTimeMillis() - 7 * 86_400_000L), events)
            put("events-7d.jsonl", events.toString())
            put("techlog.txt", TechLog.snapshot().joinToString("\n") { "${app.tabletkiosk.core.isoTime(it.ts)} ${it.level} ${it.tag}: ${it.message}" })
            put("system.json", JsonCodec.encodeToString(app.tabletkiosk.state.SystemInfo.serializer(), Graph.state.systemInfo()))
            val pkgs = Graph.config.current.tiles.filter { it.isApp }.joinToString("\n") { t ->
                val info = runCatching { context.packageManager.getPackageInfo(t.packageName, 0) }.getOrNull()
                "${t.packageName} ${info?.versionName ?: "not installed"} (${info?.longVersionCode ?: ""})"
            }
            put("tile-packages.txt", pkgs)
        }
        return bos.toByteArray()
    }

    // ------------------------------------------------------------------ helpers

    private fun bodyText(s: NanoHTTPD.IHTTPSession): String {
        val len = s.headers["content-length"]?.toIntOrNull() ?: 0
        if (len <= 0) return ""
        if (len > 5_000_000) throw HttpError(NanoHTTPD.Response.Status.BAD_REQUEST, "too_large", "body too large")
        val buf = ByteArray(len)
        var read = 0
        while (read < len) {
            val n = s.inputStream.read(buf, read, len - read)
            if (n < 0) break
            read += n
        }
        return String(buf, 0, read)
    }

    private fun bodyJson(s: NanoHTTPD.IHTTPSession): JsonObject =
        runCatching { JsonCodec.parseToJsonElement(bodyText(s)).jsonObject }.getOrElse { throw HttpError(NanoHTTPD.Response.Status.BAD_REQUEST, "bad_json", "body must be a JSON object") }

    private fun bodyJsonOrEmpty(s: NanoHTTPD.IHTTPSession): JsonObject {
        val t = bodyText(s)
        if (t.isBlank()) return JsonObject(emptyMap())
        return runCatching { JsonCodec.parseToJsonElement(t).jsonObject }.getOrElse { throw HttpError(NanoHTTPD.Response.Status.BAD_REQUEST, "bad_json", "body must be a JSON object") }
    }

    private fun json(status: NanoHTTPD.Response.Status, body: JsonElement): NanoHTTPD.Response =
        NanoHTTPD.newFixedLengthResponse(status, "application/json; charset=utf-8", body.toString())

    private fun download(bytes: ByteArray, mime: String, name: String): NanoHTTPD.Response {
        val r = NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, mime, bytes.inputStream(), bytes.size.toLong())
        r.addHeader("Content-Disposition", "attachment; filename=\"$name\"")
        return r
    }

    fun shutdown() {
        stop(); scope.cancel()
    }

    @Suppress("unused")
    private fun open(intent: Intent) = context.startActivity(intent)
}
