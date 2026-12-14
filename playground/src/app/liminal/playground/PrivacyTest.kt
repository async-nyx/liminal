package app.liminal.playground

import app.tubehaus.data.CardMeta
import app.tubehaus.data.SongMeta
import app.tubehaus.data.Store
import app.tubehaus.engine.Video
import app.tubehaus.ui.Restore
import app.tubehaus.ui.Screen
import app.tubehaus.ui.AppState
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Phase 3.5: each profile keeps its own history, searches and watch time; with history off or in incognito
 * nothing new is kept; a saved Settings choice survives. Headless, offline.
 * `gradlew :playground:privacyTest`; exits 1 on a difference.
 */
object PrivacyTest {
    @JvmStatic
    fun main(args: Array<String>): Unit = runBlocking {
        var failed = 0
        fun check(what: String, expected: Any?, actual: Any?) {
            if (expected == actual) println("ok   $what") else { failed++; println("FAIL $what: expected $expected, was $actual") }
        }
        withContext(Dispatchers.Main) {
            val first = newState()
            val dir = first.platform.dataDir
            val s = first.store
            fun video(id: String) = Video(id, "Title $id", "Author", "UC1", 300)
            fun watched(store: Store) = store.lib.value.hist.map { it.id }
            /** everything a person leaves behind by watching and searching */
            fun leaves(store: Store) = listOf(watched(store), store.lib.value.pos.keys.toList(), store.music.value.searches,
                store.music.value.recent.map { it.id }, store.music.value.opened.map { it.id }, store.settings.value.recentSearches,
                store.stats.value.days.values.sumOf { it.video })
            fun use(store: Store, tag: String) {
                store.savePosition(video("v$tag"), 30, 300)
                store.addWatch(video("v$tag"), 10, music = false, started = true)
                store.rememberSong(SongMeta("s$tag", "Song", "Artist"))
                store.rememberMusicSearch("words $tag")
                store.rememberCard(CardMeta("c$tag", "Card", "", "", "album"))
            }
            // the mock data's own history is put aside, so only what is done here counts
            val kid = s.addPerson("Child")
            val adult = s.addPerson("Adult")
            s.switchPerson(adult)
            use(s, "adult")
            s.settings.update { it.copy(recentSearches = listOf("words adult")) }
            val adults = leaves(s)
            s.switchPerson(kid)
            check("a new person starts with nothing", listOf(emptyList<String>(), emptyList<String>(), emptyList<String>(),
                emptyList<String>(), emptyList<String>(), emptyList<String>(), 0L), leaves(s))
            use(s, "kid")
            s.switchPerson(adult)
            check("the other person's watching is not seen", adults, leaves(s))
            s.flush()
            val reread = Store(dir)
            check("kept apart on disk", adults, leaves(reread))
            reread.switchPerson(kid)
            check("and the other's own comes back", listOf("vkid"), watched(reread))

            s.settings.update { it.copy(historyOff = true) }
            use(s, "off")
            check("history off keeps nothing new", adults, leaves(s))
            s.settings.update { it.copy(historyOff = false) }
            s.incognito.value = true
            use(s, "private")
            check("incognito keeps nothing new", adults, leaves(s))
            s.incognito.value = false

            check("PiP on leave is off unless chosen", false, s.settings.value.pipOnLeave)
            s.settings.update { it.copy(pipOnLeave = true) }
            s.flush()
            check("a saved choice stays", true, Store(dir).settings.value.pipOnLeave)

            val left = AppState(first.platform, Store(dir))
            left.go(Screen.Library)
            Restore.save(left)
            Restore.apply(AppState(first.platform, Store(dir)), bring = false)
            val later = AppState(first.platform, Store(dir))
            Restore.apply(later)
            check("a start that asked for something else uses the file up", listOf<Screen>(Screen.Home), later.stack.toList())
        }
        exitProcess(if (failed == 0) 0 else 1)
    }
}
