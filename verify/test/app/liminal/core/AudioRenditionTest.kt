package app.liminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AudioRenditionTest {
    private val url = "https://manifest.googlevideo.com/api/manifest/hls_variant/x/file/index.m3u8"
    private fun row(group: String, lang: String, def: String, uri: String) =
        "#EXT-X-MEDIA:URI=\"$uri\",TYPE=AUDIO,GROUP-ID=\"$group\",LANGUAGE=\"$lang\",NAME=\"a, b\",DEFAULT=$def"

    @Test fun takesTheBestGroupOfTheOriginalLanguage() {
        val m = listOf("#EXTM3U", row("233", "en-US", "NO", "https://a/233en"), row("234", "en-US", "NO", "https://a/234en"),
            row("234", "vi", "YES", "https://a/234vi")).joinToString("\n")
        assertEquals("https://a/234en", AudioRendition.pick(m, url, "en"))
        assertEquals("https://a/234vi", AudioRendition.pick(m, url, "vi"))
    }

    @Test fun fallsBackToTheDefaultOrTheOnlyLanguage() {
        val two = listOf(row("234", "en", "NO", "https://a/en"), row("234", "vi", "YES", "https://a/vi")).joinToString("\n")
        assertEquals("https://a/vi", AudioRendition.pick(two, url, null))
        assertEquals("https://a/en", AudioRendition.pick(row("234", "en", "NO", "https://a/en"), url, "fr"))
    }

    @Test fun resolvesRelativeAddresses() {
        assertEquals("http://127.0.0.1:5/m?k=1&i=2", AudioRendition.pick(row("a", "en", "YES", "/m?k=1&i=2"), "http://127.0.0.1:5/hls?k=1", "en"))
        assertEquals(url.substringBeforeLast('/') + "/a.m3u8", AudioRendition.pick(row("a", "en", "YES", "a.m3u8"), url, "en"))
    }

    @Test fun nothingToBeSureOfMeansNone() {
        assertNull(AudioRendition.pick("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nv.m3u8", url, "en"))
        assertNull(AudioRendition.pick("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"muxed\"", url, "en"))
        assertNull(AudioRendition.pick(listOf(row("234", "en", "NO", "https://a/en"), row("234", "vi", "NO", "https://a/vi")).joinToString("\n"), url, "fr"))
    }
}
