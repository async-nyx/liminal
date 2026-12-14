package app.liminal.playground

import app.tubehaus.data.Store
import app.tubehaus.engine.Song
import app.tubehaus.engine.Video
import app.tubehaus.ui.AppState
import app.tubehaus.ui.ListCache
import app.tubehaus.ui.Restore
import app.tubehaus.ui.Screen
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Phase 3.5: what Restore writes on leaving comes back in a new app state: pages, scroll, the open video and
 * the song queue. Headless, offline. `gradlew :playground:restoreTest`; exits 1 on the first difference.
 */
object RestoreTest {
    @JvmStatic
    fun main(args: Array<String>): Unit = runBlocking {
        var failed = 0
        fun check(what: String, expected: Any?, actual: Any?) {
            if (expected == actual) println("ok   $what") else { failed++; println("FAIL $what: expected $expected, was $actual") }
        }
        withContext(Dispatchers.Main) {
            val first = newState()
            val platform = first.platform
            fun again() = AppState(platform, Store(platform.dataDir))
            first.go(Screen.Library)
            first.go(Screen.Channel("UC1", "A\tchannel"))
            first.watch(Video("vid1", "A title", "An author", "UC1", 300))
            ListCache.scrolls["topic:Live"] = 7 to 40
            Restore.save(first)
            ListCache.scrolls.clear()
            val second = again()
            Restore.apply(second)
            check("pages", listOf(Screen.Library, Screen.Channel("UC1", "A channel"), Screen.Watch("vid1")), second.stack.toList())
            check("scroll", 7 to 40, ListCache.scrolls["topic:Live"])
            check("video", "vid1" to "A title", second.playback.video?.let { it.id to it.title })
            val third = again()
            Restore.apply(third)
            check("used once", listOf<Screen>(Screen.Home), third.stack.toList())

            val songs = List(3) { Song("s$it", "Song $it", "Artist", album = "Album", lengthSec = 200) }
            third.playback.playSongs(songs, 1)
            third.go(Screen.NowPlaying)
            Restore.save(third)
            val fourth = again()
            Restore.apply(fourth)
            check("queue", songs, fourth.playback.songs)
            check("song", "s1" to true, fourth.playback.song?.id to fourth.playback.music)
            check("page over the queue", Screen.NowPlaying, fourth.current)

            val quiet = again()
            quiet.store.settings.update { it.copy(historyOff = true) }
            quiet.go(Screen.Library)
            quiet.go(Screen.Search("private words"))
            quiet.watch(Video("vid2", "Private", "An author", "UC1", 300))
            Restore.save(quiet)
            val after = again()
            Restore.apply(after)
            check("history off: no search, no video", listOf<Screen>(Screen.Library), after.stack.toList())
            check("history off: nothing playing", null, after.playback.video)
            quiet.store.settings.update { it.copy(historyOff = false) }

            val adult = again()
            adult.store.settings.update { it.copy(historyOff = false) }
            adult.go(Screen.Library)
            adult.watch(Video("vid3", "Grown up", "An author", "UC1", 300))
            Restore.save(adult)
            val shared = again()
            shared.store.addPerson("Child")
            shared.store.people.update { it.copy(askOnOpen = true) }
            Restore.apply(shared)
            check("asks who is watching: nothing comes back", listOf<Screen>(Screen.Home), shared.stack.toList())
            check("asks who is watching: nothing playing", null, shared.playback.video)
        }
        exitProcess(if (failed == 0) 0 else 1)
    }
}
