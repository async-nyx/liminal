package app.liminal.playground

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO

/**
 * The playground's whole network: every request the app makes (through common/jvm's Net client, into which
 * the build puts this interceptor first) is answered here, and nothing ever goes out.
 *  - video thumbnails (i.ytimg.com) and channel pictures (yt3.ggpht.com): a generated picture, the same for
 *    the same id, so screens look filled in;
 *  - YouTube's search and "next" (the list beside a video): [Mock]'s videos in InnerTube's shape;
 *  - everything else: 503 "offline", which the screens show as their usual no-connection state.
 */
object Offline : Interceptor {
    @Volatile var requests = 0
        private set
    private val cache = ConcurrentHashMap<String, ByteArray>()

    override fun intercept(chain: Interceptor.Chain): Response {
        requests++
        val req = chain.request()
        val host = req.url.host
        val b = Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
        return when {
            host == "i.ytimg.com" || host.endsWith(".ytimg.com") -> {
                val id = req.url.pathSegments.getOrNull(1) ?: "x"
                b.code(200).message("OK").body(picture(id, 480, 270, round = false).toResponseBody("image/png".toMediaType())).build()
            }
            host.endsWith("ggpht.com") || host.endsWith("googleusercontent.com") ->
                b.code(200).message("OK").body(picture(req.url.encodedPath, 176, 176, round = true).toResponseBody("image/png".toMediaType())).build()
            host == "www.youtube.com" && req.url.encodedPath.endsWith("/youtubei/v1/search") -> {
                val body = req.body?.let { rb -> okio.Buffer().also { rb.writeTo(it) }.readUtf8() } ?: ""
                val q = Regex("\"query\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1) ?: ""
                b.code(200).message("OK").body(Mock.searchJson(q).toResponseBody("application/json".toMediaType())).build()
            }
            host == "www.youtube.com" && req.url.encodedPath.endsWith("/youtubei/v1/next") -> {
                val body = req.body?.let { rb -> okio.Buffer().also { rb.writeTo(it) }.readUtf8() } ?: ""
                val id = Regex("\"videoId\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1) ?: ""
                b.code(200).message("OK").body(Mock.nextJson(id).toResponseBody("application/json".toMediaType())).build()
            }
            else -> b.code(503).message("Offline (playground)").body("offline".toResponseBody("text/plain".toMediaType())).build()
        }
    }

    private val palette = listOf(
        0x1D5BFF to 0x16C6FF, 0x7C3AED to 0xEC4899, 0x0F766E to 0x22D3EE, 0xEA580C to 0xFACC15,
        0x334155 to 0x94A3B8, 0x16A34A to 0xA3E635, 0xBE123C to 0xFB7185, 0x1E293B to 0x6366F1,
    )

    private fun picture(key: String, w: Int, h: Int, round: Boolean): ByteArray = cache.getOrPut("$key/$w/$h/$round") {
        val (a, c) = palette[Math.floorMod(key.hashCode(), palette.size)]
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.paint = GradientPaint(0f, h.toFloat(), Color(a), w.toFloat(), 0f, Color(c))
        if (round) g.fillOval(0, 0, w, h) else g.fillRect(0, 0, w, h)
        if (!round) {
            // a soft play mark, so a thumbnail reads as one
            g.color = Color(255, 255, 255, 150)
            val s = h / 5
            g.fillPolygon(intArrayOf(w / 2 - s / 2, w / 2 - s / 2, w / 2 + s / 2 + s / 4), intArrayOf(h / 2 - s / 2, h / 2 + s / 2, h / 2), 3)
        }
        g.dispose()
        ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }
}
