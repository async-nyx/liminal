package app.liminal.playground

import app.tubehaus.engine.Song
import app.tubehaus.engine.Page
import app.tubehaus.ui.Pager
import app.tubehaus.ui.ListCache
import app.tubehaus.data.Meta
import app.tubehaus.data.Sub
import app.tubehaus.engine.Video
import app.tubehaus.ui.AppState
import app.tubehaus.ui.saveHomeSnap
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Mock data for the playground: invented videos and channels (no real titles, people or brands), a library
 * with subscriptions and history, and the Home feed the app shows at start (its saved snapshot). Search and
 * the related list answer from the same videos through [Offline], in YouTube's own response shape, so the
 * app's real parser reads them.
 */
object Mock {
    private val channels = listOf(
        "UCmockLofiRoom00000000001" to "Lofi Room",
        "UCmockTrailNotes000000002" to "Trail Notes",
        "UCmockKitchenLab000000003" to "Kitchen Lab",
        "UCmockCodeWalk0000000004" to "Code Walk",
        "UCmockSlowCities00000005" to "Slow Cities",
        "UCmockDeepSpace000000006" to "Deep Space Daily",
    )

    val videos: List<Video> = listOf(
        Triple("Rainy window, warm desk lamp: 2 hours of focus beats", 0, 7_212),
        Triple("Three days on a ridge trail with one small backpack", 1, 1_534),
        Triple("Crispy rice in 20 minutes, no special pan", 2, 744),
        Triple("Building a tiny search engine from scratch", 3, 2_890),
        Triple("Night tram through an old harbour town", 4, 3_605),
        Triple("What a light-year really looks like", 5, 963),
        Triple("Coffee shop ambience with soft piano", 0, 10_800),
        Triple("The quiet valley nobody hikes in winter", 1, 1_212),
        Triple("Bread that doesn't need kneading", 2, 618),
        Triple("Five refactors that made my code calmer", 3, 1_447),
        Triple("Sunrise ferry: a whole crossing in real time", 4, 4_210),
        Triple("Why Saturn's rings are disappearing", 5, 812),
    ).mapIndexed { i, (title, ch, len) ->
        val (cid, cname) = channels[ch]
        Video(
            id = "liminal%04d".format(i + 1).take(11).padEnd(11, '0'),
            title = title, author = cname, channelId = cid, lengthSec = len,
            viewsText = listOf("1.2M views", "86K views", "430K views", "12K views", "2.4M views", "640K views")[i % 6],
            views = listOf(1_200_000L, 86_000, 430_000, 12_000, 2_400_000, 640_000)[i % 6],
            publishedText = listOf("2 days ago", "1 week ago", "3 weeks ago", "5 hours ago", "1 month ago", "8 months ago")[i % 6],
        )
    }

    /** the library, settings and Home a first look needs; [dark] 1 light, 2 dark */
    fun install(app: AppState, dark: Int = 0, intro: Boolean = false) {
        app.store.settings.update { it.copy(welcomed = true, lang = "en", region = "US", dark = dark, noIntro = !intro, checkUpdates = false) }
        app.store.lib.update { lib ->
            lib.copy(
                subs = channels.associate { (id, name) -> id to Sub(name, "https://yt3.ggpht.com/$id", 0) },
                hist = videos.take(5).map { Meta(it.id, it.title, it.author, it.channelId, it.lengthSec) },
            )
        }
        runBlocking { app.saveHomeSnap(videos) }
        // the Music chip's songs: the videos, as songs (nothing is asked of YouTube)
        ListCache.pages.put("topic:Music:songs", Pager(
            { Page(videos.map { Song(it.id, it.title, it.author, it.channelId, lengthSec = it.lengthSec) }) },
            { Page(emptyList<Song>()) },
        ))
    }

    fun byId(id: String) = videos.firstOrNull { it.id == id }

    private fun renderer(v: Video, kind: String) = buildJsonObject {
        putJsonObject(kind) {
            put("videoId", v.id)
            putJsonObject("title") { putJsonArray("runs") { add(buildJsonObject { put("text", v.title) }) } }
            putJsonObject("longBylineText") {
                putJsonArray("runs") {
                    add(buildJsonObject {
                        put("text", v.author)
                        putJsonObject("navigationEndpoint") { putJsonObject("browseEndpoint") { put("browseId", v.channelId) } }
                    })
                }
            }
            putJsonObject("lengthText") { put("simpleText", "%d:%02d".format(v.lengthSec / 60, v.lengthSec % 60)) }
            putJsonObject("viewCountText") { put("simpleText", v.viewsText) }
            putJsonObject("publishedTimeText") { put("simpleText", v.publishedText) }
        }
    }

    /** a search answer in InnerTube's shape: the videos whose title or channel has a word of [query], else all */
    fun searchJson(query: String): String {
        val words = query.lowercase().split(' ').filter { it.length > 1 }
        val hits = videos.filter { v -> words.any { w -> w in v.title.lowercase() || w in v.author.lowercase() } }.ifEmpty { videos }
        return buildJsonObject {
            putJsonObject("contents") {
                put("items", JsonArray(hits.map { renderer(it, "videoRenderer") }))
            }
        }.toString()
    }

    /** a "next" answer (the list beside a video) in InnerTube's shape */
    fun nextJson(id: String): String = buildJsonObject {
        putJsonObject("contents") {
            put("secondaryResults", JsonArray(videos.filter { it.id != id }.map { renderer(it, "compactVideoRenderer") }))
        }
    }.toString()
}
