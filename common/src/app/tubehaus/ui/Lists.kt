package app.tubehaus.ui

import androidx.compose.ui.draw.alpha
import app.tubehaus.engine.YouTube
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.map
import androidx.compose.ui.input.key.key
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Shape
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tubehaus.engine.Channel
import app.tubehaus.engine.Item
import app.tubehaus.engine.Page
import app.tubehaus.engine.Playlist
import app.tubehaus.engine.Video
import kotlinx.coroutines.launch

@Composable
fun Busy(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp)) }
}

@Composable
fun Problem(msg: String, retry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(msg, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (retry != null) Button(onClick = retry, modifier = Modifier.padding(top = 12.dp)) { Text(tr("Try again")) }
    }
}

@Composable
fun Empty(msg: String) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 64.dp), contentAlignment = Alignment.Center) {
        Text(msg, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** the picture an item's card shows, as Thumb and the playlist row ask for it */
internal fun pictureOf(it: Item): String? = when (it) {
    is Video -> if (it.author.endsWith("- Topic") || it.author.endsWith("- 주제")) "https://i.ytimg.com/vi/" + it.id + "/mqdefault.jpg" else it.thumb
    is Playlist -> app.tubehaus.engine.imageUrl(it.thumb).ifEmpty { null }
    else -> null
}

private fun idOf(x: Any?): Any? = (x as? Item)?.id ?: (x as? app.tubehaus.engine.Comment)?.id ?: x

/** Loads a first page, then more pages as the end of the list comes into view. */
class Pager<T>(private val first: suspend () -> Page<T>, private val more: suspend (String) -> Page<T>) {
    val items = androidx.compose.runtime.mutableStateListOf<T>()
    var next by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var started = false
    private var empty = 0

    suspend fun load() {
        if (loading) return
        loading = true; error = null
        try {
            val p = first()
            items.clear(); items.addAll(p.items); next = p.next
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: tr("Something went wrong")
        } finally { loading = false; started = true }
    }

    suspend fun loadMore() {
        if (next == null && failed != null && failedMs.elapsedNow().inWholeMilliseconds > 10_000) retry()
        val t = next ?: return
        if (loading) return
        loading = true
        try {
            val p = askAgain(t)
            // Liminal 3.4: a fresh first page took the list's place meanwhile: this page belongs to the old one
            if (next != t) return
            val have = items.map(::idOf).toHashSet()
            items.addAll(p.items.filter { idOf(it) !in have })
            // a page with nothing on it but the way on (YouTube's comments do this now and then) doesn't end the
            // list; three in a row do, so a list that only ever answers with empty pages can't go round forever
            empty = if (p.items.isEmpty()) empty + 1 else 0
            next = p.next.takeIf { it != t && empty < 3 }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // the page was left mid-load: not a failure, the list asks again on return (it is kept in ListCache)
            throw e
        } catch (e: Exception) {
            // the list ends here, but the page can be asked for again ([retry])
            if (next == t) { failed = t; next = null; failedMs = kotlin.time.TimeSource.Monotonic.markNow() }
        } finally { loading = false }
    }

    private var failedMs = kotlin.time.TimeSource.Monotonic.markNow()

    /** a passing network error must not end the list: the page is asked up to three times */
    private suspend fun askAgain(t: String): Page<T> {
        var tries = 0
        while (true) {
            try {
                return more(t)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (++tries > 2) throw e
                kotlinx.coroutines.delay(1_200L * tries)
            }
        }
    }

    /** Liminal 3.4: a fresh first page loading behind the one shown (stale-while-revalidate) */
    var refreshing by mutableStateOf(false)
        private set

    /**
     * the first page again, while the list stays as it is: on success it takes the new one's place (rows the
     * grid already shows keep their place, by their keys); on failure nothing changes. True when it was replaced.
     */
    suspend fun revalidate(): Boolean {
        if (loading || refreshing) return false
        refreshing = true
        return try {
            val p = first()
            if (p.items.isNotEmpty()) { items.clear(); items.addAll(p.items); next = p.next; error = null; failed = null; empty = 0 }
            true
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false } finally { refreshing = false }
    }

    /** the next page's token when asking for it failed: a list can offer to try again */
    var failed by mutableStateOf<String?>(null)
        private set

    fun retry() { failed?.let { next = it; failed = null } }
}

@Composable
fun <T> rememberPager(key: Any?, first: suspend () -> Page<T>, more: suspend (String) -> Page<T>): Pager<T> {
    val p = remember(key) { Pager(first, more) }
    LaunchedEffect(key) { if (!p.started) p.load() }
    return p
}

/**
 * Liminal 3.4: the lists kept between visits (tabs, Home's chips, a video's comments): at most 16 kept, each fresh
 * for ten minutes; where each list was scrolled; one request per list at a time. Loads run on a scope of their
 * own, so leaving a page while it loads doesn't throw the request away: coming back finds it done.
 * [trim] is for when the system is short of memory.
 */
object ListCache {
    val pages = app.liminal.core.ScreenCache<Any, Pager<*>>(16, 10 * 60_000L) { app.tubehaus.engine.Sys.nowMs() }
    val scrolls: MutableMap<Any, Pair<Int, Int>> = Capped(48)
    /** the grids on screen now: their place is in [scrolls] only once they are left */
    internal val showing = HashMap<Any, LazyGridState>()
    /** where the lists named by text are scrolled to, those on screen included */
    fun positions(): Map<String, Pair<Int, Int>> = buildMap {
        for ((k, at) in scrolls) if (k is String) put(k, at)
        for ((k, st) in showing) if (k is String) put(k, st.firstVisibleItemIndex to st.firstVisibleItemScrollOffset)
    }
    val inflight = app.liminal.core.Inflight<Any>()
    /** when each list's last load failed: a visit within [app.liminal.core.Visit.RETRY_MS] shows the error, no new request */
    private val failedAt = HashMap<Any, Long>()
    /** network loads started from here (the playground's tab test counts them) */
    var requests = 0
        private set
    /** the same, by list */
    val requestsBy = HashMap<Any, Int>()
    fun count(key: Any) { requests++; requestsBy[key] = (requestsBy[key] ?: 0) + 1 }
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main + Quiet)

    internal fun <T> visit(key: Any, p: Pager<T>) {
        when (app.liminal.core.Visit.of(true, p.items.isNotEmpty(), p.loading || p.refreshing || inflight.busy(key), pages.isStale(key))) {
            app.liminal.core.Visit.LOAD -> if (p.error != null && !app.liminal.core.Visit.retryAllowed(failedAt[key] ?: 0L, app.tubehaus.engine.Sys.nowMs())) {
                // failed a moment ago: the page shows the error and its Try again
            } else if (inflight.begin(key)) {
                count(key)
                scope.launch {
                    try { p.load(); if (p.error == null) { pages.markFresh(key); failedAt.remove(key) } else failedAt[key] = app.tubehaus.engine.Sys.nowMs() }
                    finally { inflight.end(key) }
                }
            }
            app.liminal.core.Visit.SHOW_AND_REVALIDATE -> if (inflight.begin(key)) {
                count(key)
                scope.launch { try { if (p.revalidate()) pages.markFresh(key) } finally { inflight.end(key) } }
            }
            else -> {}
        }
    }

    /** pulled down: a fresh first page now, the list kept on screen meanwhile */
    suspend fun <T> refresh(key: Any, p: Pager<T>) {
        if (!inflight.begin(key)) return
        count(key)
        try { if (p.revalidate()) pages.markFresh(key) } finally { inflight.end(key) }
    }

    fun trim() { pages.trimTo(3); scrolls.clear() }
}

/** [rememberPager], kept in [ListCache]: back to the page shows what was loaded at once, where it was scrolled */
@Composable
fun <T> rememberCachedPager(key: Any, first: suspend () -> Page<T>, more: suspend (String) -> Page<T>): Pager<T> {
    @Suppress("UNCHECKED_CAST")
    val p = remember(key) { (ListCache.pages[key] as? Pager<T>) ?: Pager(first, more).also { ListCache.pages.put(key, it) } }
    LaunchedEffect(key) { ListCache.visit(key, p) }
    return p
}

/** a grid's scroll kept in [ListCache] under [key] */
@Composable
fun rememberCachedGridState(key: Any): LazyGridState {
    val st = remember(key) { val at = ListCache.scrolls[key]; LazyGridState(at?.first ?: 0, at?.second ?: 0) }
    DisposableEffect(key, st) {
        ListCache.showing[key] = st
        onDispose {
            ListCache.scrolls[key] = st.firstVisibleItemIndex to st.firstVisibleItemScrollOffset
            if (ListCache.showing[key] === st) ListCache.showing.remove(key)
        }
    }
    return st
}

/** [rememberPager], kept in [kept] past the page: Back to it shows what was loaded, not a new first page */
@Composable
fun <T> rememberKeptPager(kept: MutableMap<Any, Any>, key: Any, first: suspend () -> Page<T>, more: suspend (String) -> Page<T>): Pager<T> {
    @Suppress("UNCHECKED_CAST")
    val p = remember(key) { (kept[key] as? Pager<T>) ?: Pager(first, more).also { kept[key] = it } }
    LaunchedEffect(key) { if (!p.started) p.load() }
    return p
}

/** a grid's scroll kept in [kept] under [key] (as [rememberKeptPager]) */
@Composable
fun rememberKeptGridState(kept: MutableMap<Any, Any>, key: Any): LazyGridState {
    val at = kept["scroll" to key] as? Pair<*, *>
    val st = remember(key) { LazyGridState((at?.first as? Int) ?: 0, (at?.second as? Int) ?: 0) }
    DisposableEffect(st) { onDispose { kept["scroll" to key] = st.firstVisibleItemIndex to st.firstVisibleItemScrollOffset } }
    return st
}

/** A responsive list of items: one column on a phone, a grid of cards on a wide window. */
@Composable
fun ItemGrid(
    items: List<Item>,
    app: AppState,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    loading: Boolean = false,
    onEnd: (suspend () -> Unit)? = null,
    rows: Boolean = false,
    header: (@Composable () -> Unit)? = null,
    /** with rows: one column of large rows down the middle, as YouTube lists search results on a computer */
    wideRows: Boolean = false,
    /** the cards look on Home: the first video large */
    hero: Boolean = false,
    /** pulled down (touch), or its tab tapped again at the top: a fresh list */
    refresh: (suspend () -> Unit)? = null,
    /** a full-width row (a shelf) after the first [shelfAt] items */
    shelf: (@Composable () -> Unit)? = null,
    shelfAt: Int = 4,
    /** a playlist's page: a video opened plays on through the ones after it */
    playsOn: Boolean = false,
    /** with [playsOn]: the list's name, shown over it in the watch page's box */
    listName: String? = null,
) {
    PerfCount("recompose list")
    val look = LocalLook.current
    // Settings → Compact list (#342): a phone's lists of cards become rows
    val rows = rows || LocalCompact.current && app.platform.touch && !app.platform.tv &&
        app.store.settings.state.collectAsState().value.compactList
    val scope = rememberCoroutineScope { Quiet }
    if (onEnd != null) ReachEnd(state, items.size, state::seen, onEnd)
    val dismissed = app.store.taste.state.collectAsState().value.hiddenVideos.toSet()
    val own = app.ownList()
    val hideWatched = app.store.settings.state.collectAsState().value.hideWatched
    val pos = if (hideWatched && !own) app.store.lib.state.collectAsState().value.pos else emptyMap()
    val words = app.store.settings.state.collectAsState().value.blockWords
    val slop = aiSlopSet(app)
    val list = items.distinctBy { it.id }.filter { own || !(it is Video && (it.id in dismissed || hideWatched && seenToEnd(pos[it.id]) || blockedBy(words, it) || it.channelId in slop)) }
    if (app.platform.touch) PicturesAhead(app, state, list.map { it.id }, state::seen) { pictureOf(list[it]) }
    // TV: the first card takes the remote's focus when the list arrives, so the arrows work at once
    val tv = LocalPlatform.current.tv
    val first = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    if (tv) LaunchedEffect(list.isNotEmpty()) {
        if (list.isNotEmpty() && !focused) { delay(150); focused = runCatching { first.requestFocus() }.isSuccess }
    }
    val big = rows && wideRows
    // the cards already shown: those arrive once, not again each time they scroll back into view
    val seen = remember { HashSet<Any>() }
    if (list.isEmpty() && loading && header == null) { Skeleton(rows, wideRows); return }
    Refreshable(app, refresh, atTop = { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }, toTop = {
        if (state.firstVisibleItemIndex > 8) state.scrollToItem(8)
        state.animateScrollToItem(0)
    }) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    // the large rows' picture shrinks with the window, so a narrow one still leaves room for the title
    val bigThumb = when { maxWidth > 900.dp -> 360.dp; maxWidth > 640.dp -> 246.dp; else -> 168.dp }
    LazyVerticalGrid(
        columns = if (big) GridCells.Fixed(1) else if (rows) GridCells.Adaptive(560.dp) else if (tv) GridCells.Fixed(4)
            else if (look == 3 && !app.desk) GridCells.Adaptive(330.dp) else if (LocalMid.current) GridCells.Adaptive(280.dp) else GridCells.Adaptive(320.dp),
        state = state,
        // a computer: a scroll bar to drag, for those who'd rather not wheel (#371)
        modifier = Modifier.let { if (big) it.widthIn(max = 1120.dp) else it }.fillMaxSize().let { if (!app.platform.touch && !tv) it.scrollBar(state) else it },
        horizontalArrangement = Arrangement.spacedBy(if (app.desk && !rows) 16.dp else if (LocalCompact.current || look == 3) 0.dp else if (tv) 22.dp else 20.dp),
        contentPadding = PaddingValues(horizontal = if (LocalCompact.current) 0.dp else if (tv) TV_EDGE else 24.dp, vertical = if (tv) 16.dp else 8.dp),
    ) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
        // with a shelf: the first items, the shelf across, the rest
        val cut = if (shelf != null) minOf(shelfAt, list.size) else list.size
        val cell: @Composable (Int, Item) -> Unit = { i, it ->
            Box((if (tv && it.id == list[0].id) Modifier.focusRequester(first) else Modifier).arrive(it.id, i, seen).let { m -> if (it is Video && watchedDim(app, it)) m.alpha(0.45f) else m }) {
                when (it) {
                    is Video -> if (rows) VideoRow(it, app, queue = if (playsOn) after(list, i) else emptyList(), thumbWidth = if (big) bigThumb else 168.dp, big = big,
                        // all of the list in the watch page's box, the videos before this one too, under its name
                        onClick = if (playsOn) ({ app.watch(it, after(list, i), listName, before = before(list, i)) }) else null)
                        // TV: the big-screen card, which grows in a white frame when chosen
                        else if (tv) TvCard(it, app, Modifier.fillMaxWidth().padding(bottom = 30.dp))
                        else if (hero && i == 0) HeroCard(it, app)
                        // a computer: YouTube's website's card (no box), whatever the design
                        else if (look == 3 && !app.desk) BigCard(it, app)
                        else VideoCard(it, app, queue = if (playsOn) after(list, i) else emptyList(), earlier = if (playsOn) before(list, i) else emptyList())
                    is Channel -> ChannelRow(it, app)
                    is Playlist -> PlaylistRow(it, app)
                }
            }
        }
        itemsIndexed(list.take(cut), key = { _, it -> it.id }, contentType = { _, it -> kindOf(it) }, span = { i, it -> if (it is Video && !rows && !(hero && i == 0)) GridItemSpan(1) else GridItemSpan(maxLineSpan) }) { i, it -> cell(i, it) }
        if (shelf != null && (list.isNotEmpty() || shelfAt == 0)) item(key = "shelf", span = { GridItemSpan(maxLineSpan) }) { shelf() }
        itemsIndexed(list.drop(cut), key = { _, it -> it.id }, contentType = { _, it -> kindOf(it) }, span = { i, it -> if (it is Video && !rows && !(hero && i + cut == 0)) GridItemSpan(1) else GridItemSpan(maxLineSpan) }) { i, it -> cell(i + cut, it) }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }, contentType = "busy") { Busy() }
    }
    }
    }
}

/**
 * A list that can be made fresh, as YouTube's: pulled down from the top on a touch screen it reloads
 * (a spinner comes down with the finger); its tab tapped again glides it back to the top, or reloads
 * it when it is already there.
 */
@Composable
fun Refreshable(app: AppState, refresh: (suspend () -> Unit)?, atTop: () -> Boolean, toTop: suspend () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope { Quiet }
    var busy by remember { mutableStateOf(false) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val again: () -> Unit = {
        if (refresh != null && !busy) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate)
            scope.launch { busy = true; try { refresh() } finally { busy = false } }
        }
    }
    val tick = app.reselect
    val start = remember { tick }
    LaunchedEffect(tick) { if (tick != start) { if (atTop()) again() else toTop() } }
    val home = app.homeKey
    val homeStart = remember { home }
    LaunchedEffect(home) { if (home != homeStart && !atTop()) toTop() }
    if (refresh != null && app.platform.touch && !app.platform.tv) {
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(busy, again, Modifier.fillMaxSize()) { content() }
    } else content()
}

/**
 * What the web app shows while a page loads: soft grey shapes where the pictures and the lines of text
 * will be, a light sweeping across them, instead of a spinner. rows: the list form (a picture on the
 * left); wide: the one large column of search results on a computer.
 */
@Composable
fun Skeleton(rows: Boolean = false, wide: Boolean = false) {
    // Liminal 3.4: a plain spinning ring while a page loads, not grey shapes
    if (LocalLook.current == LIMINAL) {
        Box(Modifier.fillMaxSize().padding(top = 96.dp), contentAlignment = Alignment.TopCenter) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(30.dp), color = accent, strokeWidth = 2.5.dp)
        }
        return
    }
    val phone = LocalCompact.current
    val sweep by rememberInfiniteTransition().animateFloat(
        0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
    )
    val grey = MaterialTheme.colorScheme.surfaceContainer
    val light = MaterialTheme.colorScheme.surfaceContainerHighest
    fun Modifier.bone(shape: Shape = Round(6.dp)) = this.clip(shape).background(grey).drawBehind {
        val w = size.width
        val x = -0.5f * w + sweep * 2f * w
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, light, Color.Transparent), startX = x - w * 0.3f, endX = x + w * 0.3f))
    }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val big = rows && wide
        val thumb = when { !big -> 168.dp; maxWidth > 900.dp -> 360.dp; maxWidth > 640.dp -> 246.dp; else -> 168.dp }
        LazyVerticalGrid(
            columns = if (big) GridCells.Fixed(1) else if (rows) GridCells.Adaptive(560.dp) else GridCells.Adaptive(320.dp),
            modifier = Modifier.let { if (big) it.widthIn(max = 1120.dp) else it }.fillMaxSize(),
            userScrollEnabled = false,
            horizontalArrangement = Arrangement.spacedBy(if (phone) 0.dp else 20.dp),
            contentPadding = PaddingValues(horizontal = if (phone) 0.dp else 24.dp, vertical = 8.dp),
        ) {
            items(12) {
                if (rows) Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Box(Modifier.width(thumb).aspectRatio(16f / 9f).bone(Round(if (big) 18.dp else 12.dp)))
                    Column(Modifier.weight(1f).padding(start = 12.dp, top = 2.dp)) {
                        Box(Modifier.fillMaxWidth(0.9f).height(16.dp).bone())
                        Box(Modifier.padding(top = 8.dp).fillMaxWidth(0.5f).height(12.dp).bone())
                    }
                } else Column(Modifier.padding(horizontal = if (phone) 12.dp else 0.dp).padding(bottom = if (phone) 22.dp else 32.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).bone(Round(16.dp)))
                    Row(Modifier.padding(top = 12.dp, end = 12.dp)) {
                        Box(Modifier.size(36.dp).bone(CircleShape))
                        Column(Modifier.weight(1f).padding(start = 12.dp, top = 2.dp)) {
                            Box(Modifier.fillMaxWidth(0.9f).height(16.dp).bone())
                            Box(Modifier.padding(top = 8.dp).fillMaxWidth(0.6f).height(12.dp).bone())
                        }
                    }
                }
            }
        }
    }
}

/** a grey stand-in with a light sweeping across it, for what is still loading (see [Skeleton]) */
@Composable
fun Modifier.bone(shape: Shape = Round(6.dp)): Modifier {
    val sweep by rememberInfiniteTransition().animateFloat(
        0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
    )
    val grey = MaterialTheme.colorScheme.surfaceContainer
    val light = MaterialTheme.colorScheme.surfaceContainerHighest
    return this.clip(shape).background(grey).drawBehind {
        val w = size.width
        val x = -0.5f * w + sweep * 2f * w
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, light, Color.Transparent), startX = x - w * 0.3f, endX = x + w * 0.3f))
    }
}

/** a video still loading: a full-width card ([big], phones) or a row with a picture on the left */
@Composable
fun BoneVideo(big: Boolean, thumb: Dp = 168.dp) {
    if (big) Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).bone(Round(0.dp)))
        Row(Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp)) {
            Box(Modifier.size(36.dp).bone(CircleShape))
            Column(Modifier.weight(1f).padding(start = 12.dp, top = 2.dp)) {
                Box(Modifier.fillMaxWidth(0.9f).height(16.dp).bone())
                Box(Modifier.padding(top = 8.dp).fillMaxWidth(0.6f).height(12.dp).bone())
            }
        }
    } else Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        Box(Modifier.width(thumb).aspectRatio(16f / 9f).bone(Round(12.dp)))
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 2.dp)) {
            Box(Modifier.fillMaxWidth(0.9f).height(14.dp).bone())
            Box(Modifier.padding(top = 8.dp).fillMaxWidth(0.5f).height(11.dp).bone())
        }
    }
}

/** a comment still loading */
@Composable
fun BoneComment() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
        Box(Modifier.size(32.dp).bone(CircleShape))
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Box(Modifier.fillMaxWidth(0.35f).height(11.dp).bone())
            Box(Modifier.padding(top = 8.dp).fillMaxWidth(0.95f).height(13.dp).bone())
            Box(Modifier.padding(top = 6.dp).fillMaxWidth(0.7f).height(13.dp).bone())
        }
    }
}

/** the videos after the [i]th in a list, what plays on from it */
private fun after(list: List<Item>, i: Int): List<Video> = list.drop(i + 1).filterIsInstance<Video>().filter { !it.live }

/** the videos before the [i]th in a list: in the watch page's box too, as already played */
private fun before(list: List<Item>, i: Int): List<Video> = list.take(i).filterIsInstance<Video>().filter { !it.live }
