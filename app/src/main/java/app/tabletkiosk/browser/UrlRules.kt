package app.tabletkiosk.browser

import java.net.URI

/**
 * Allow-list matching (spec 6.2). Pattern forms: a host, a host with a "*." prefix for subdomains, or a host
 * with a path ending in "*"; each optionally with a scheme. The hosts of all site tiles are always allowed.
 */
class UrlRules(patterns: List<String>, alwaysAllowedUrls: List<String>) {

    private data class Rule(val scheme: String?, val host: String, val wildcardSub: Boolean, val pathPrefix: String?)

    private val rules: List<Rule> = (patterns + alwaysAllowedUrls.mapNotNull { hostOf(it) }).mapNotNull { parse(it) }

    private fun parse(raw: String): Rule? {
        var p = raw.trim().lowercase()
        if (p.isEmpty()) return null
        var scheme: String? = null
        Regex("^([a-z][a-z0-9+.-]*)://").find(p)?.let { scheme = it.groupValues[1]; p = p.substring(it.value.length) }
        val slash = p.indexOf('/')
        val hostPart = if (slash >= 0) p.substring(0, slash) else p
        var path = if (slash >= 0) p.substring(slash) else null
        if (path == "/" || path == "/*") path = null
        path = path?.removeSuffix("*")
        val wildcard = hostPart.startsWith("*.")
        val host = hostPart.removePrefix("*.").substringBefore(':')
        if (host.isEmpty()) return null
        return Rule(scheme, host, wildcard, path)
    }

    fun allows(url: String): Boolean {
        val uri = parseUri(url) ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        val path = uri.rawPath?.ifEmpty { "/" } ?: "/"
        return rules.any { r ->
            (r.scheme == null || r.scheme == scheme) &&
                (host == r.host || (r.wildcardSub && host.endsWith("." + r.host))) &&
                (r.pathPrefix == null || path.startsWith(r.pathPrefix) || path == r.pathPrefix.removeSuffix("/"))
        }
    }

    companion object {
        fun parseUri(url: String): URI? = runCatching { URI(url.trim()) }.getOrNull()
            ?: runCatching { URI(url.trim().replace(" ", "%20").replace("|", "%7C")) }.getOrNull()

        fun hostOf(url: String): String? = parseUri(url)?.host?.lowercase()?.takeIf { it.isNotEmpty() }

        /** "https://shop.example.com[:port]" origin of a URL, or null. */
        fun originOf(url: String): String? = runCatching {
            val u = parseUri(url) ?: return null
            val scheme = u.scheme?.lowercase() ?: return null
            val host = u.host?.lowercase() ?: return null
            if (u.port > 0) "$scheme://$host:${u.port}" else "$scheme://$host"
        }.getOrNull()

        /** Turns admin entries (full origins, bare hosts or wildcard hosts) into WebView origin rules. */
        fun originRules(entries: List<String>, fallbackUrls: List<String>): Set<String> {
            val src = entries.ifEmpty { fallbackUrls.mapNotNull { originOf(it) } }
            return src.mapNotNull { e ->
                val t = e.trim().removeSuffix("/")
                when {
                    t.isEmpty() -> null
                    t.startsWith("https://") || t.startsWith("http://") -> t.split('/').take(3).joinToString("/")
                    else -> "https://${t.substringBefore('/')}"
                }
            }.toSet()
        }

        fun isLocalNetworkHost(host: String): Boolean =
            host == "localhost" || host.endsWith(".local") || host.startsWith("10.") || host.startsWith("192.168.") ||
                Regex("""^172\.(1[6-9]|2\d|3[01])\.""").containsMatchIn(host) || host.startsWith("127.")
    }
}
