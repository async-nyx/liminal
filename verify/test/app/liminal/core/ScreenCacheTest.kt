package app.liminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Phase 3.4: what a page keeps when you leave it, and when it asks the network again */
class ScreenCacheTest {
    private var now = 0L
    private fun cache(max: Int = 4, ttl: Long = 600_000) = ScreenCache<String, List<Int>>(max, ttl) { now }

    @Test fun leastRecentlyUsedGoesFirst() {
        val c = cache(max = 3)
        c.put("home", listOf(1)); c.put("music", listOf(2)); c.put("live", listOf(3))
        c["home"]                       // used again: now the newest
        c.put("gaming", listOf(4))      // one too many: "music" was used longest ago
        assertEquals(listOf("live", "home", "gaming"), c.keys)
        assertNull(c["music"])
        assertEquals(3, c.size)
    }

    @Test fun staleAfterItsTimeAndFreshAgainAfterARefresh() {
        val c = cache(ttl = 1000)
        c.put("home", listOf(1))
        assertFalse(c.isStale("home"))
        now += 1001
        assertTrue(c.isStale("home"))
        c.markFresh("home")
        assertFalse(c.isStale("home"))
        assertTrue(c.isStale("not kept"))
    }

    @Test fun memoryPressureKeepsOnlyTheLastUsed() {
        val c = cache(max = 10)
        for (k in listOf("a", "b", "c", "d", "e")) c.put(k, listOf(0))
        c.trimTo(2)
        assertEquals(listOf("d", "e"), c.keys)
        c.clear()
        assertEquals(0, c.size)
    }

    @Test fun oneRequestPerKeyAtATime() {
        val f = Inflight<String>()
        assertTrue(f.begin("music"))
        assertFalse(f.begin("music"))   // opened again while loading: waits
        assertTrue(f.begin("live"))     // another page: its own request
        f.end("music")
        assertTrue(f.begin("music"))    // done: a later refresh may ask again
        assertEquals(1, f.saved)
    }

    @Test fun whatAVisitDoes() {
        assertEquals(Visit.LOAD, Visit.of(kept = false, hasItems = false, loading = false, stale = true))
        assertEquals(Visit.LOAD, Visit.of(kept = true, hasItems = false, loading = false, stale = false))   // failed before
        assertEquals(Visit.WAIT, Visit.of(kept = true, hasItems = false, loading = true, stale = true))
        assertEquals(Visit.SHOW, Visit.of(kept = true, hasItems = true, loading = false, stale = false))
        assertEquals(Visit.SHOW_AND_REVALIDATE, Visit.of(kept = true, hasItems = true, loading = false, stale = true))
    }

    /**
     * Switching between five tabs 200 times, a second apart: each tab asks the network once, and again only
     * after its ten minutes are up (in the background, its list shown meanwhile); every return after the first
     * is a hit, and no more than five lists are ever kept.
     */
    @Test fun switchingTabsOverAndOver() {
        val tabs = listOf("home", "music", "podcasts", "live", "gaming")
        val c = cache(max = 5, ttl = 600_000)
        val inflight = Inflight<String>()
        var requests = 0
        var spinners = 0
        var revalidations = 0
        fun visit(tab: String) {
            val kept = c[tab]
            when (Visit.of(kept != null, !kept.isNullOrEmpty(), inflight.busy(tab), c.isStale(tab))) {
                Visit.LOAD -> { spinners++; if (inflight.begin(tab)) { requests++; c.put(tab, listOf(1, 2, 3)); inflight.end(tab) } }
                Visit.SHOW_AND_REVALIDATE -> if (inflight.begin(tab)) { requests++; revalidations++; c.markFresh(tab); inflight.end(tab) }
                Visit.WAIT, Visit.SHOW -> {}
            }
        }
        repeat(200) { i -> visit(tabs[i % tabs.size]); now += 1000 }
        assertEquals(5, spinners, "the full-page ring only the first time each tab opens")
        assertEquals(0, revalidations, "200 seconds is inside the ten minutes")
        assertEquals(5, requests)
        assertEquals(195, c.hits)
        assertTrue(c.size <= 5)
        // ten minutes later each tab refreshes once, behind what it shows
        now += 601_000
        repeat(10) { i -> visit(tabs[i % tabs.size]); now += 1000 }
        assertEquals(5, revalidations)
        assertEquals(10, requests)
        assertEquals(5, spinners)
    }
}

class RetryTest {
    @Test fun aFailedLoadWaitsBeforeTryingAgainByItself() {
        assertTrue(Visit.retryAllowed(0L, 1_000))                    // never tried
        assertFalse(Visit.retryAllowed(10_000, 10_000 + 5_000))      // failed 5 s ago: show the error
        assertTrue(Visit.retryAllowed(10_000, 10_000 + Visit.RETRY_MS))
    }
}
