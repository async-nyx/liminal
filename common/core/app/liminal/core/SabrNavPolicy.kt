package app.liminal.core

/**
 * Liminal Phase 3.2 (S-04): the hidden SABR WKWebView runs YouTube's BotGuard and the SABR page script.
 * It must never leave its own blank page: no top-level navigation anywhere else, no frames from other
 * sites, no app or file links. Its network reads (fetch/XHR) are not navigations and are not affected.
 */
object SabrNavPolicy {
    /** the page's address: an empty document loaded with this base URL (WebSabr.view) */
    const val PAGE = "https://www.youtube.com/tubehaus-sabr"

    private val frameHosts = setOf("www.youtube.com", "www.google.com")

    fun allow(url: String?, mainFrame: Boolean): Boolean {
        if (url == null) return false
        if (mainFrame) return url == PAGE || url == "about:blank"
        if (url == "about:blank" || url == "about:srcdoc") return true
        val u = BridgePolicy.parse(url) ?: return false
        return u.host in frameHosts
    }
}
