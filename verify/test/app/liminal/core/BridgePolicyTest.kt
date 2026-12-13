package app.liminal.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

class BridgePolicyTest {
    private val web = mapOf(
        "User-Agent" to "Mozilla/5.0", "X-YouTube-Client-Name" to "1", "X-YouTube-Client-Version" to "2.20251201.01.00",
        "X-Goog-Api-Format-Version" to "1", "Origin" to "https://www.youtube.com", "Referer" to "https://www.youtube.com/",
        "Accept-Language" to "en", "Content-Type" to "application/json", "X-Goog-Visitor-Id" to "CgtWaXNpdG9y",
    )

    private fun allow(m: String, u: String, h: Map<String, String> = emptyMap(), b: String? = null) =
        assertIs<BridgePolicy.Verdict.Allow>(BridgePolicy.check(m, u, h, b), "$m $u should be allowed")

    private fun deny(m: String, u: String, h: Map<String, String> = emptyMap(), b: String? = null) =
        assertIs<BridgePolicy.Verdict.Deny>(BridgePolicy.check(m, u, h, b), "$m $u $h should be refused")

    @Test fun whatTheAuditedEngineAsksIsAllowed() {
        allow("POST", "https://www.youtube.com/youtubei/v1/player?prettyPrint=false", web, "{}")
        allow("POST", "https://www.youtube.com/youtubei/v1/browse?prettyPrint=false", web, "{\"browseId\":\"FEwhat_to_watch\"}")
        allow("GET", "https://www.youtube.com/iframe_api")
        allow("GET", "https://www.youtube.com/s/player/abc123/player_ias.vflset/en_US/base.js")
        allow("GET", "https://www.youtube.com/feeds/videos.xml?channel_id=UC1234567890123456789012")
        allow("GET", "https://www.youtube.com/generate_204")
        allow("GET", "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&hl=en&q=lofi%20beats")
    }

    @Test fun everyUrlTheEngineBuildsPassesThePolicy() {
        val root = File(System.getProperty("liminal.root"))
        val src = File(root, "ios/engine/engine.js").readText()
        // every literal https URL the engine passes to get(...) or host({url: ...})
        val literals = Regex("""(?:get\(|url: )"(https://[^"]+)"""").findAll(src).map { it.groupValues[1] }.toList()
        assertTrue(literals.size >= 6, "found ${literals.size} engine URLs")
        for (u in literals) {
            val sample = u + (if (u.endsWith("=")) "x" else if (u.endsWith("/")) "x/y.js" else "")
            val post = u.contains("/youtubei/")
            val v = BridgePolicy.check(if (post) "POST" else "GET", sample, if (post) web else emptyMap(), if (post) "{}" else null)
            if (v !is BridgePolicy.Verdict.Allow) fail("engine URL $u is refused by the policy: $v")
        }
    }

    @Test fun otherHostsAndSchemesAreRefused() {
        deny("GET", "http://www.youtube.com/generate_204")
        deny("GET", "https://evil.example/generate_204")
        deny("GET", "https://youtube.com/generate_204")
        deny("GET", "https://m.youtube.com/generate_204")
        deny("GET", "https://www.youtube.com.evil.example/generate_204")
        deny("GET", "https://www.youtube.com@evil.example/generate_204")
        deny("GET", "https://www.youtube.com:8443/generate_204")
        deny("GET", "https://www.youtube.com./generate_204")
        deny("GET", "https://127.0.0.1/generate_204")
        deny("GET", "https://192.0.2.10:8443/api")
        deny("GET", "file:///etc/passwd")
        deny("GET", "data:text/plain,hi")
        deny("GET", "javascript:alert(1)")
        deny("GET", "https://www.you%74ube.com/generate_204")
        deny("GET", "https://www.youtube.com\\@evil.example/")
        deny("GET", "https://www.youtube.com/generate_204 HTTP/1.1")
    }

    @Test fun pathsOutsideThePrefixesAreRefused() {
        deny("GET", "https://www.youtube.com/")
        deny("GET", "https://www.youtube.com/watch?v=x")
        deny("GET", "https://www.youtube.com/account")
        deny("GET", "https://www.youtube.com/s/player/../../account")
        deny("GET", "https://www.youtube.com/s/player/%2e%2e/account")
        deny("GET", "https://www.youtube.com/s/player/x%2Fy")
        deny("GET", "https://www.youtube.com//evil.example/x")
        deny("GET", "https://suggestqueries.google.com/search?q=x")
        deny("GET", "https://www.youtube.com#/youtubei/v1/")
    }

    @Test fun methodsHeadersAndBodiesAreLimited() {
        deny("PUT", "https://www.youtube.com/youtubei/v1/player", web, "{}")
        deny("DELETE", "https://www.youtube.com/youtubei/v1/player", web)
        deny("POST", "https://suggestqueries.google.com/complete/search?q=x", emptyMap(), "{}")
        deny("GET", "https://www.youtube.com/generate_204", mapOf("Cookie" to "SID=stolen"))
        deny("GET", "https://www.youtube.com/generate_204", mapOf("Authorization" to "Bearer x"))
        deny("GET", "https://www.youtube.com/generate_204", mapOf("Host" to "evil.example"))
        deny("GET", "https://www.youtube.com/generate_204", mapOf("X-Forwarded-For" to "1.2.3.4"))
        deny("GET", "https://www.youtube.com/generate_204", mapOf("User-Agent" to "x\r\nCookie: a=b"))
        deny("POST", "https://www.youtube.com/youtubei/v1/player", web + ("Origin" to "https://evil.example"), "{}")
        deny("POST", "https://www.youtube.com/youtubei/v1/player", web + ("Referer" to "https://evil.example/"), "{}")
        deny("POST", "https://www.youtube.com/youtubei/v1/player", web + ("Content-Type" to "text/plain"), "{}")
        deny("GET", "https://www.youtube.com/generate_204", emptyMap(), "body")
        deny("POST", "https://www.youtube.com/youtubei/v1/player", web, null)
        deny("POST", "https://www.youtube.com/youtubei/v1/player", web, "x".repeat(BridgePolicy.MAX_BODY + 1))
        deny("GET", "https://www.youtube.com/generate_204?" + "a".repeat(BridgePolicy.MAX_URL))
        deny("GET", "https://www.youtube.com/generate_204", (1..20).associate { "X-YouTube-Client-Name" + "x".repeat(it) to "1" })
    }

    @Test fun redirectsAreNeverFollowed() {
        for (s in listOf(301, 302, 303, 307, 308)) assertTrue(BridgePolicy.isRedirect(s))
        for (s in listOf(200, 204, 404, 429)) assertTrue(!BridgePolicy.isRedirect(s))
    }
}
