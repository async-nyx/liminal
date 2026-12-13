package app.liminal.core

/**
 * Liminal hardening (Phase 3.1, finding F-03): what the JavaScript engine (engine.js) may ask the
 * app to fetch. The engine has no native objects of its own; every network request it wants goes
 * through Engine.answer → this check → Net. A request outside these rules is refused before any
 * connection is opened, and the engine only sees an error.
 *
 * The rules are the exact set the audited engine (ENGINE_VERSION 12) uses: InnerTube, the player
 * script, the iframe API, channel feeds, the 204 probe and search suggestions. A future engine that
 * needs more must come with a reviewed change to this list (see docs/liminal/ENGINE-UPDATE-CHANNEL.md).
 *
 * Pure Kotlin (no platform code) so the same file is compiled into the iOS app and tested on the
 * JVM (verify/).
 */
object BridgePolicy {
    class Rule(val host: String, val pathPrefixes: List<String>, val methods: Set<String>)

    val RULES: List<Rule> = listOf(
        Rule(
            "www.youtube.com",
            listOf("/youtubei/v1/", "/iframe_api", "/s/player/", "/feeds/videos.xml", "/generate_204"),
            setOf("GET", "POST"),
        ),
        Rule("suggestqueries.google.com", listOf("/complete/search"), setOf("GET")),
    )

    /** request headers the engine may set (lower case); anything else is refused, never silently dropped */
    val ALLOWED_HEADERS: Set<String> = setOf(
        "user-agent", "x-youtube-client-name", "x-youtube-client-version", "x-goog-api-format-version",
        "origin", "referer", "accept-language", "content-type", "x-goog-visitor-id",
    )

    const val MAX_URL = 4096
    const val MAX_BODY = 256 * 1024
    const val MAX_HEADERS = 16
    const val MAX_HEADER_VALUE = 2048

    sealed class Verdict {
        data class Allow(val method: String, val url: String, val headers: Map<String, String>) : Verdict()
        data class Deny(val reason: String) : Verdict()
    }

    /** the parts of an https URL this policy looks at; null when it isn't a plain https URL */
    class Parsed(val host: String, val path: String)

    fun parse(url: String): Parsed? {
        if (url.length > MAX_URL) return null
        if (!url.startsWith("https://")) return null
        // no whitespace, control characters or backslashes anywhere (URL parsers disagree about them)
        if (url.any { it <= ' ' || it == '\\' || it.code == 0x7f || it.code > 0x7e }) return null
        val rest = url.substring("https://".length)
        val end = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, end)
        // no user info (https://www.youtube.com@evil.example/), no port, no percent-encoding in the host
        if (authority.isEmpty() || '@' in authority || ':' in authority || '%' in authority) return null
        val host = authority.lowercase()
        if (host.endsWith(".")) return null
        val afterHost = rest.substring(end)
        if (afterHost.startsWith("#")) return null
        val path = afterHost.substringBefore('?').substringBefore('#').ifEmpty { "/" }
        if (!path.startsWith("/")) return null
        // no dot segments or encoded separators that could walk out of an allowed prefix
        val lower = path.lowercase()
        if ("/../" in "$path/" || "/./" in "$path/" || "%2e" in lower || "%2f" in lower || "%5c" in lower || "//" in path) return null
        return Parsed(host, path)
    }

    fun check(method: String, url: String, headers: Map<String, String>, body: String?): Verdict {
        val m = method.uppercase()
        val p = parse(url) ?: return Verdict.Deny("not an allowed https URL")
        val rule = RULES.firstOrNull { it.host == p.host } ?: return Verdict.Deny("host not allowed: ${p.host}")
        if (rule.pathPrefixes.none { p.path.startsWith(it) }) return Verdict.Deny("path not allowed on ${p.host}")
        if (m !in rule.methods) return Verdict.Deny("method not allowed: $m")
        if (headers.size > MAX_HEADERS) return Verdict.Deny("too many headers")
        val clean = LinkedHashMap<String, String>()
        for ((k, v) in headers) {
            val key = k.lowercase()
            if (key !in ALLOWED_HEADERS) return Verdict.Deny("header not allowed: $k")
            if (v.length > MAX_HEADER_VALUE || v.any { it == '\r' || it == '\n' || it.code == 0 }) return Verdict.Deny("bad header value: $k")
            when (key) {
                "origin" -> if (v != "https://www.youtube.com") return Verdict.Deny("origin not allowed")
                "referer" -> if (v != "https://www.youtube.com" && !v.startsWith("https://www.youtube.com/")) return Verdict.Deny("referer not allowed")
                "content-type" -> if (!v.lowercase().startsWith("application/json")) return Verdict.Deny("content type not allowed")
            }
            clean[k] = v
        }
        when (m) {
            "GET" -> if (body != null) return Verdict.Deny("GET with a body")
            "POST" -> {
                if (body == null) return Verdict.Deny("POST without a body")
                if (body.length > MAX_BODY) return Verdict.Deny("body too large")
            }
        }
        return Verdict.Allow(m, url, clean)
    }

    /** a redirect is never followed for the engine: its target would skip this check */
    fun isRedirect(status: Int) = status in 300..399
}
