package app.liminal.playground

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.tubehaus.ui.AppState
import app.tubehaus.ui.ChipSlide
import app.tubehaus.ui.ListCache
import app.tubehaus.ui.Screen
import app.tubehaus.ui.TOP_TOPICS
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Phase 3.4 (cache): Home's five chips, switched [rounds] times each with the real taps' call, a little apart so
 * every page is drawn. Reports the requests the lists made (by list), what reached the network, the cache's hits,
 * whether each list's scroll survived, and the memory in use before and after. Playground only.
 */
object TabTest {
    var report by mutableStateOf("")
        private set

    private fun key(s: Screen) = if (s == Screen.Home) "home:0" else "topic:" + (s as Screen.Topic).key

    private fun used(): Long {
        val rt = Runtime.getRuntime()
        repeat(2) { System.gc(); Thread.sleep(80) }
        return (rt.totalMemory() - rt.freeMemory()) shr 20
    }

    fun run(state: AppState, rounds: Int = 50) = ListCache.scope.launch {
        val tabs = listOf(Screen.Home) + TOP_TOPICS.map { Screen.Topic(it) }
        report = "Running ${rounds * tabs.size} switches…"
        // each tab opened once first: their first loads are not what is being measured
        for (t in tabs) { ChipSlide.go(state, t); delay(700) }
        ChipSlide.go(state, Screen.Home); delay(400)
        val mem0 = used()
        val net0 = Offline.requests
        val req0 = ListCache.requests
        val by0 = HashMap(ListCache.requestsBy)
        val h0 = ListCache.pages.hits
        val m0 = ListCache.pages.misses
        val scroll0 = tabs.associate { key(it) to ListCache.scrolls[key(it)] }
        val t0 = System.nanoTime()
        repeat(rounds) { for (t in tabs) { ChipSlide.go(state, t); delay(120) } }
        ChipSlide.go(state, Screen.Home)
        delay(800)
        val ms = (System.nanoTime() - t0) / 1_000_000
        val mem1 = used()
        val scroll1 = tabs.associate { key(it) to ListCache.scrolls[key(it)] }
        report = buildString {
            appendLine("${rounds * tabs.size} switches in ${ms / 1000.0} s")
            appendLine("List loads: ${ListCache.requests - req0}")
            for (t in tabs) {
                val k = key(t).removePrefix("topic:").removeSuffix(":0")
                val n = (ListCache.requestsBy[if (t == Screen.Home) "home" else key(t)] ?: 0) - (by0[if (t == Screen.Home) "home" else key(t)] ?: 0)
                appendLine("  $k: $n")
            }
            appendLine("  home (more at the end): ${(ListCache.requestsBy["home+more"] ?: 0) - (by0["home+more"] ?: 0)}")
            appendLine("Network: ${Offline.requests - net0} requests")
            appendLine("Cache hits ${ListCache.pages.hits - h0}, misses ${ListCache.pages.misses - m0}, kept ${ListCache.pages.size}")
            val kept = scroll0.all { (k, v) -> v == null || scroll1[k] == v }
            appendLine("Scroll kept: " + if (kept) "yes" else "NO " + scroll0 + " → " + scroll1)
            append("Memory: $mem0 → $mem1 MB")
        }
    }
}
