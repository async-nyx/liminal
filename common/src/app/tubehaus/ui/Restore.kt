package app.tubehaus.ui

import app.liminal.core.RestoreCodec
import app.tubehaus.engine.InnerTube
import app.tubehaus.engine.Song
import app.tubehaus.engine.Sys
import app.tubehaus.engine.Video
import okio.FileSystem

/**
 * The place the app was left at, written when it leaves the screen and read at a cold start: the open tab and
 * its pages, how far the lists were scrolled, and the video with its position (which comes back paused).
 * Where the app first asks who is watching nothing is brought back, and with history off or in incognito
 * no search or video is written.
 */
object Restore {
    private fun file(app: AppState) = app.platform.dataDir / "restore.txt"

    fun save(app: AppState) {
        val out = ArrayList<List<String>>()
        // with history off or in incognito, what was searched and watched is not written down here either
        val quiet = app.store.noHistory
        app.stack.filterNot { quiet && it is Screen.Search }.forEach { s -> record(s)?.let { out += listOf("screen") + it } }
        val pb = app.playback
        val v = pb.video.takeUnless { quiet }
        if (v != null && !pb.music) {
            val pos = app.player.state.value.positionMs / 1000
            out += listOf("video", v.id, v.title, v.author, v.channelId, v.lengthSec.toString(), pos.toString(), if (app.current is Screen.Watch) "page" else "mini")
        }
        if (v != null && pb.music) {
            // the songs around the one playing: enough to go on with, without writing a whole library
            val from = (pb.songAt - 50).coerceAtLeast(0)
            val pos = app.player.state.value.positionMs / 1000
            out += listOf("queue", (pb.songAt - from).toString(), pos.toString(), if (pb.radio) "radio" else "")
            pb.songs.drop(from).take(200).forEach { s ->
                out += listOf("song", s.id, s.title, s.artist, s.artistId, s.album, s.albumId, s.lengthSec.toString(), s.art)
            }
        }
        ListCache.positions().forEach { (k, at) -> out += listOf("scroll", k, at.first.toString(), at.second.toString()) }
        runCatching {
            // on a new install nothing may have been saved yet, so the folder is made here
            FileSystem.SYSTEM.createDirectories(app.platform.dataDir)
            FileSystem.SYSTEM.write(file(app)) { writeUtf8(RestoreCodec.encode(Sys.nowMs(), out)) }
        }
    }

    /**
     * Once, at every start. The file is used up either way, so one written before a change of person or of
     * the history setting can't come back later; [bring] is false when the start asked for something else.
     */
    fun apply(app: AppState, bring: Boolean = true) {
        val path = file(app)
        val text = runCatching { FileSystem.SYSTEM.read(path) { readUtf8() } }.getOrNull() ?: return
        // gone before it is used: a page that crashes the app must not come back every time
        runCatching { FileSystem.SYSTEM.delete(path) }
        if (!bring) return
        // where the app asks who is here, what was left belongs to whoever left it, not to whoever is picked
        val people = app.store.people.value
        if (people.askOnOpen && people.names.size > 1) return
        val records = RestoreCodec.decode(text, Sys.nowMs()) ?: return
        // what is asked for below is asked before the first screen sets these (ui/App.kt)
        val set = app.store.settings.value
        val lang = set.lang.ifEmpty { "en" }
        InnerTube.hl = if (lang == "zh") "zh-CN" else lang
        InnerTube.gl = InnerTube.region(set.region.ifEmpty { app.platform.deviceRegion() })
        records.filter { it[0] == "scroll" && it.size == 4 }.forEach {
            ListCache.scrolls[it[1]] = (it[2].toIntOrNull() ?: 0) to (it[3].toIntOrNull() ?: 0)
        }
        val screens = records.filter { it[0] == "screen" }.mapNotNull { screen(it.drop(1)) }
        val video = records.firstOrNull { it[0] == "video" && it.size == 8 }
        val songs = records.filter { it[0] == "song" && it.size == 9 }
            .map { Song(it[1], it[2], it[3], it[4], it[5], it[6], it[7].toIntOrNull() ?: 0, it[8]) }
        val queue = records.firstOrNull { it[0] == "queue" && it.size == 4 }
        if (screens.isNotEmpty()) {
            app.stack.clear()
            app.stack.addAll(screens.filter { it !is Screen.Watch })
            if (app.stack.isEmpty()) app.stack.add(Screen.Home)
        }
        if (video != null) {
            val v = Video(video[1], video[2], video[3], video[4], video[5].toIntOrNull() ?: 0)
            app.playback.restore(v, video[6].toLongOrNull() ?: 0)
            if (video[7] == "page") app.stack.add(Screen.Watch(v.id))
        } else if (queue != null && songs.isNotEmpty()) {
            app.playback.restoreSongs(songs, queue[1].toIntOrNull() ?: 0, queue[2].toLongOrNull() ?: 0, queue[3] == "radio")
        }
    }

    private fun record(s: Screen): List<String>? = when (s) {
        Screen.Home -> listOf("Home")
        Screen.Subs -> listOf("Subs")
        Screen.Library -> listOf("Library")
        Screen.Music -> listOf("Music")
        Screen.History -> listOf("History")
        Screen.Playlists -> listOf("Playlists")
        Screen.Downloads -> listOf("Downloads")
        Screen.NowPlaying -> listOf("NowPlaying")
        Screen.Settings -> listOf("Settings")
        is Screen.SettingsPage -> listOf("SettingsPage", s.key)
        is Screen.Topic -> listOf("Topic", s.key)
        is Screen.Search -> listOf("Search", s.query)
        is Screen.Channel -> listOf("Channel", s.id, s.name)
        is Screen.Playlist -> listOf("Playlist", s.id, s.title, s.seed)
        is Screen.Local -> listOf("Local", s.key)
        else -> null
    }

    private fun screen(f: List<String>): Screen? {
        fun a(i: Int) = f.getOrElse(i) { "" }
        return when (a(0)) {
            "Home" -> Screen.Home
            "Subs" -> Screen.Subs
            "Library" -> Screen.Library
            "Music" -> Screen.Music
            "History" -> Screen.History
            "Playlists" -> Screen.Playlists
            "Downloads" -> Screen.Downloads
            "NowPlaying" -> Screen.NowPlaying
            "Settings" -> Screen.Settings
            "SettingsPage" -> Screen.SettingsPage(a(1))
            "Topic" -> Screen.Topic(a(1))
            "Search" -> Screen.Search(a(1))
            "Channel" -> Screen.Channel(a(1), a(2))
            "Playlist" -> Screen.Playlist(a(1), a(2), a(3))
            "Local" -> Screen.Local(a(1))
            else -> null
        }
    }
}
