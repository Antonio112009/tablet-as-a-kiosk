package app.tabletkiosk.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.tabletkiosk.config.Tile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * What a website calls itself, found when a site tile is added: the tablet opens the address,
 * reads the page's name and its icon. It also shows at once whether the site opens from the tablet.
 */
data class SiteInfo(
    /** Address that answered: the typed one, or its http:// form when the site has no https. */
    val openedUrl: String,
    /** Address after redirects. */
    val finalUrl: String,
    /** Name for the tile: the site's own name if it gives one, else the page title. */
    val title: String?,
    /** Icon as PNG, at most 192×192. */
    val icon: ByteArray?,
)

object SiteDetector {
    private const val MAX_HTML = 512 * 1024
    private const val MAX_ICON = 1024 * 1024
    private const val UA = "Mozilla/5.0 (Linux; Android 16; Tablet) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Safari/537.36"

    /**
     * Opens [url]. A site that does not answer on https is tried on plain http, as local devices such
     * as Home Assistant often only have that; the dialog then saves the address that works.
     */
    suspend fun detect(url: String, tryHttp: Boolean = true): Result<SiteInfo> = withContext(Dispatchers.IO) {
        val first = runCatching { open(url) }
        if (first.isSuccess || !tryHttp || !url.startsWith("https://")) return@withContext first
        runCatching { open("http://" + url.removePrefix("https://")) }.recoverCatching { throw first.exceptionOrNull()!! }
    }

    private fun open(url: String): SiteInfo {
        require(url.startsWith("http://") || url.startsWith("https://")) { "only http and https" }
        val (finalUrl, bytes, type) = fetch(url, MAX_HTML)
        require(type == null || type.contains("html")) { "not a web page ($type)" }
        val html = String(bytes, charsetOf(type, bytes))
        return SiteInfo(url, finalUrl, titleOf(html), iconOf(html, finalUrl))
    }

    /** A plain-http site on the local network, which the kiosk opens only with browser.allowHttpLan. */
    fun isHttpLan(url: String): Boolean =
        url.startsWith("http://") && UrlRules.isLocalNetworkHost(UrlRules.hostOf(url) ?: "")

    // ------------------------------------------------------------------ page name

    fun titleOf(html: String): String? {
        val candidates = listOf(
            meta(html, "og:site_name"), meta(html, "application-name"), meta(html, "apple-mobile-web-app-title"),
            Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)?.groupValues?.get(1),
        )
        return candidates.firstNotNullOfOrNull { c -> c?.let { clean(it) }?.takeIf { it.isNotEmpty() } }?.let { shorten(it) }
    }

    /** "Shop — Buy things online | Example" is too long for a tile: keep the first part. */
    private fun shorten(title: String): String {
        if (title.length <= 32) return title
        val first = title.split(" | ", " — ", " – ", " - ", " · ", ": ").first().trim()
        return (if (first.length >= 3) first else title).take(60)
    }

    private fun clean(s: String): String = decodeEntities(s.replace(Regex("\\s+"), " ")).trim()

    private fun meta(html: String, name: String): String? {
        for (tag in Regex("<meta\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html)) {
            val t = tag.value
            val key = attr(t, "property") ?: attr(t, "name") ?: continue
            if (key.equals(name, true)) return attr(t, "content")
        }
        return null
    }

    private fun attr(tag: String, name: String): String? =
        Regex("\\b$name\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE).find(tag)?.let { m ->
            m.groupValues[2].ifEmpty { m.groupValues[3].ifEmpty { m.groupValues[4] } }
        }

    private fun decodeEntities(s: String): String = s
        .replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }
        .replace(Regex("&#x([0-9a-fA-F]+);")) { m -> m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value }
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&nbsp;", " ").replace("&mdash;", "—").replace("&ndash;", "–").replace("&laquo;", "«").replace("&raquo;", "»")
        .replace("&amp;", "&")

    // ------------------------------------------------------------------ icon

    /** Largest PNG/ICO/JPEG/WebP icon the page links to, else /favicon.ico. SVG icons are skipped. */
    private fun iconOf(html: String, base: String): ByteArray? {
        data class Cand(val href: String, val size: Int)
        val cands = mutableListOf<Cand>()
        for (tag in Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html)) {
            val t = tag.value
            val rel = attr(t, "rel")?.lowercase() ?: continue
            if ("icon" !in rel) continue
            val href = attr(t, "href")?.let { decodeEntities(it) } ?: continue
            if (href.endsWith(".svg", true) || attr(t, "type")?.contains("svg") == true) continue
            val size = attr(t, "sizes")?.substringBefore('x')?.toIntOrNull() ?: if ("apple-touch" in rel) 180 else 32
            cands += Cand(href, size)
        }
        val ordered = cands.sortedByDescending { it.size }.map { it.href } + "/favicon.ico"
        for (href in ordered.distinct().take(4)) {
            val abs = runCatching { URI(base).resolve(href.trim()).toString() }.getOrNull() ?: continue
            if (!abs.startsWith("http")) continue
            val bytes = runCatching { fetch(abs, MAX_ICON).second }.getOrNull() ?: continue
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            if (bmp.width < 16) continue
            return png(bmp)
        }
        return null
    }

    private fun png(src: Bitmap): ByteArray {
        val side = minOf(192, maxOf(src.width, src.height))
        val bmp = if (src.width == side && src.height == side) src else Bitmap.createScaledBitmap(src, side, side, true)
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    // ------------------------------------------------------------------ HTTP

    private fun fetch(start: String, limit: Int): Triple<String, ByteArray, String?> {
        var url = start
        repeat(6) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.setRequestProperty("User-Agent", UA)
                c.setRequestProperty("Accept-Language", "ru,en;q=0.8")
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location") ?: error("redirect without an address")
                    url = URI(url).resolve(loc).toString()
                    require(url.startsWith("http://") || url.startsWith("https://")) { "redirect to $url" }
                    return@repeat
                }
                if (code !in 200..299) error("HTTP $code")
                val bytes = c.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (out.size() < limit) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                return Triple(url, bytes, c.contentType?.lowercase())
            } finally { c.disconnect() }
        }
        error("too many redirects")
    }

    private fun charsetOf(type: String?, bytes: ByteArray): java.nio.charset.Charset {
        val name = type?.substringAfter("charset=", "")?.trim()?.trim('"')?.takeIf { it.isNotEmpty() }
            ?: Regex("<meta[^>]+charset\\s*=\\s*[\"']?([\\w-]+)", RegexOption.IGNORE_CASE)
                .find(String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1))?.groupValues?.get(1)
        return runCatching { charset(name ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)
    }
}

/** Website icons for tiles: files/tile-icons/<tile id>.png; Tile.icon holds the file name. */
object TileIcons {
    private val safeId = Regex("[A-Za-z0-9_-]{1,40}")

    private fun dir(context: Context) = File(context.filesDir, "tile-icons").apply { mkdirs() }

    /** Saves [png] for the tile and returns the name to put into Tile.icon. */
    fun save(context: Context, tileId: String, png: ByteArray): String? {
        if (!safeId.matches(tileId)) return null
        val name = "$tileId.png"
        File(dir(context), name).writeBytes(png)
        return name
    }

    fun file(context: Context, tile: Tile): File? =
        tile.icon.takeIf { it.isNotEmpty() && safeId.matches(it.removeSuffix(".png")) }
            ?.let { File(dir(context), it) }?.takeIf { it.isFile }

    /** Extra settings to save with [tiles]: plain HTTP on the local network when a tile needs it. */
    fun settingsFor(tiles: List<Tile>, cfg: app.tabletkiosk.config.Config): Map<String, kotlinx.serialization.json.JsonElement> =
        if (!cfg.bool("browser.allowHttpLan") && tiles.any { it.isSite && SiteDetector.isHttpLan(it.url) })
            mapOf("browser.allowHttpLan" to kotlinx.serialization.json.JsonPrimitive(true)) else emptyMap()

    /** Removes icons of tiles that no longer exist (or were never saved). */
    fun cleanup(context: Context, tiles: List<Tile>) {
        val keep = tiles.map { it.icon }.toSet()
        dir(context).listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }
}
