package app.liminal.core

/**
 * Liminal Phase 3.4 (cache): the rules for keeping what a page loaded, so going back to a tab or a chip shows it
 * at once instead of loading it again. Pure Kotlin so the rules are tested on the JVM (verify/); the app holds
 * one of these for its lists (AppState.pages) and only ever touches it from the main thread.
 *
 *  - at most [maxEntries] pages are kept; past that the one used longest ago goes (LRU);
 *  - a page is fresh for [ttlMs] after it loaded; a stale one is still shown at once and refreshed behind it
 *    (stale-while-revalidate): [isStale] says when, [markFresh] restarts its clock;
 *  - [trimTo] keeps only the few used last (the system is short of memory), [clear] drops everything;
 *  - [hits] and [misses] count what came from here and what had to be made anew (the playground's tab test).
 */
class ScreenCache<K, V>(val maxEntries: Int, val ttlMs: Long, private val clock: () -> Long) {
    private class Entry<V>(val value: V, var at: Long)

    // in order of use: the first entry is the one used longest ago (moved to the end on each use, by hand:
    // Kotlin/Native's LinkedHashMap has no access order)
    private val m = LinkedHashMap<K, Entry<V>>()

    var hits = 0
        private set
    var misses = 0
        private set

    val size: Int get() = m.size
    val keys: List<K> get() = m.keys.toList()

    /** the page kept under [key] (counted as a hit), or null (a miss) */
    operator fun get(key: K): V? {
        val e = m.remove(key)
        if (e == null) { misses++; return null }
        hits++
        m[key] = e
        return e.value
    }

    /** keeps [value] under [key] as just loaded, dropping the least recently used past [maxEntries] */
    fun put(key: K, value: V) {
        m.remove(key)
        m[key] = Entry(value, clock())
        trimTo(maxEntries)
    }

    /** kept under [key], without counting or reordering */
    fun has(key: K): Boolean = m.containsKey(key)

    /** older than [ttlMs] since it loaded (or not kept at all) */
    fun isStale(key: K): Boolean = m[key]?.let { clock() - it.at > ttlMs } ?: true

    /** loaded again just now */
    fun markFresh(key: K) { m[key]?.at = clock() }

    fun remove(key: K) { m.remove(key) }

    /** only the [n] used last stay */
    fun trimTo(n: Int) {
        val it = m.entries.iterator()
        while (m.size > n.coerceAtLeast(0) && it.hasNext()) { it.next(); it.remove() }
    }

    fun clear() { m.clear() }
}

/**
 * One request at a time for each key: [begin] is false while the same key is already being loaded, so a page
 * opened, left and opened again (or two lists asking for the same thing) waits for the one request already
 * on its way instead of making a second. [end] after it finishes, failed or not. [saved] counts requests not made.
 */
class Inflight<K> {
    private val going = HashSet<K>()
    var saved = 0
        private set

    fun begin(key: K): Boolean = going.add(key).also { if (!it) saved++ }
    fun end(key: K) { going.remove(key) }
    fun busy(key: K): Boolean = key in going
}

/** What a page does when it comes into view, from what is kept for it. */
enum class Visit {
    /** nothing kept (or the last try failed with nothing to show): load, with the full-page ring */
    LOAD,
    /** a load for it is already on its way: wait for that one, no second request */
    WAIT,
    /** kept and fresh: show it as it is, no request */
    SHOW,
    /** kept but older than its time: show it at once and load a fresh copy behind it */
    SHOW_AND_REVALIDATE;

    companion object {
        /** after a load failed (or began), how long before a visit may try again by itself; a pull or Try again doesn't wait */
        const val RETRY_MS = 30_000L
        fun retryAllowed(lastTry: Long, now: Long): Boolean = lastTry == 0L || now - lastTry >= RETRY_MS
        fun of(kept: Boolean, hasItems: Boolean, loading: Boolean, stale: Boolean): Visit = when {
            loading -> WAIT
            !kept || !hasItems -> LOAD
            stale -> SHOW_AND_REVALIDATE
            else -> SHOW
        }
    }
}
