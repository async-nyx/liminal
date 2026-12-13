package app.tubehaus.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.liminal.core.ScrollPolicy
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.size.Size
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

/** when any list last stopped moving */
internal object Calm {
    private var stopped: TimeSource.Monotonic.ValueTimeMark? = null
    var scrolling = 0
    fun stoppedNow() { stopped = TimeSource.Monotonic.markNow() }
    fun msSinceScroll(): Long = stopped?.elapsedNow()?.inWholeMilliseconds ?: Long.MAX_VALUE
    /** a list is moving, or just was: a finger on it is stopping or steering it, not choosing */
    val moving: Boolean get() = scrolling > 0 || msSinceScroll() < ScrollPolicy.SETTLE_MS
}

/**
 * On every list: the tap that stops a fling, a short slide, or a tap on an item the list replaced under the
 * finger opens nothing. Only the finger's lift is taken from the item, so drags, flings and long presses are
 * as before, and a real tap acts at once.
 */
internal fun Modifier.calmTaps(state: ScrollableState, itemAt: (Offset) -> Any?): Modifier = pointerInput(state) {
    val restSlop = 10.dp.toPx()
    coroutineScope {
        launch {
            var moving = false
            try {
                snapshotFlow { state.isScrollInProgress }.distinctUntilChanged().collect {
                    if (it) { moving = true; Calm.scrolling++ } else if (moving) { moving = false; Calm.scrolling--; Calm.stoppedNow() }
                }
            } finally { if (moving) Calm.scrolling-- }
        }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val wasScrolling = state.isScrollInProgress
            val since = Calm.msSinceScroll()
            val under = itemAt(down.position)
            var moved = 0f
            while (true) {
                val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                moved = maxOf(moved, (c.position - down.position).getDistance())
                if (!c.pressed) {
                    // past the drag slop the list has taken the gesture itself
                    if (moved <= viewConfiguration.touchSlop &&
                        ScrollPolicy.accidentalTap(wasScrolling, since, moved, restSlop, itemAt(down.position) != under)) c.consume()
                    break
                }
            }
        }
    }
}

internal fun LazyListState.itemAt(p: Offset): Any? {
    val info = layoutInfo
    val at = (if (info.orientation == Orientation.Vertical) p.y else p.x) + info.viewportStartOffset
    return info.visibleItemsInfo.firstOrNull { at >= it.offset && at < it.offset + it.size }?.key
}

internal fun LazyGridState.itemAt(p: Offset): Any? {
    val info = layoutInfo
    val vertical = info.orientation == Orientation.Vertical
    val x = p.x + if (vertical) 0 else info.viewportStartOffset
    val y = p.y + if (vertical) info.viewportStartOffset else 0
    return info.visibleItemsInfo.firstOrNull {
        x >= it.offset.x && x < it.offset.x + it.size.width && y >= it.offset.y && y < it.offset.y + it.size.height
    }?.key
}

/** what a list shows now: the last item's index, how many it has, and how many are on screen */
internal data class Seen(val last: Int, val total: Int, val visible: Int, val lastKey: Any?)

internal fun LazyListState.seen(): Seen = layoutInfo.let { i ->
    Seen(i.visibleItemsInfo.lastOrNull()?.index ?: 0, i.totalItemsCount, i.visibleItemsInfo.size, i.visibleItemsInfo.lastOrNull()?.key)
}

internal fun LazyGridState.seen(): Seen = layoutInfo.let { i ->
    Seen(i.visibleItemsInfo.lastOrNull()?.index ?: 0, i.totalItemsCount, i.visibleItemsInfo.size, i.visibleItemsInfo.lastOrNull()?.key)
}

/** items passed a second, smoothed */
private class Speed {
    private var at = TimeSource.Monotonic.markNow()
    private var last = -1
    var value = 0f
        private set

    fun at(index: Int): Float {
        val ms = at.elapsedNow().inWholeMilliseconds
        if (last >= 0 && index != last && ms > 0) {
            val now = kotlin.math.abs(index - last) * 1000f / ms
            value = if (ms > 800) now else (value + now) / 2f
        } else if (ms > 800) value = 0f
        if (index != last) { last = index; at = TimeSource.Monotonic.markNow() }
        return value
    }
}

/**
 * Asks for the next page before the end is reached, sooner the faster the list moves, and again a few times
 * if the end stays in sight with nothing new (a request that failed or came back empty).
 */
@Composable
internal fun ReachEnd(state: Any, count: Int, seen: () -> Seen, onEnd: suspend () -> Unit) {
    val scope = rememberCoroutineScope { Quiet }
    val end by rememberUpdatedState(onEnd)
    val speed = remember(state) { Speed() }
    LaunchedEffect(state, count) {
        snapshotFlow(seen).let { flow ->
            flow.collectLatestNear({ it.last >= it.total - 1 - ScrollPolicy.ahead(it.visible, speed.at(it.last)) }) {
                var asked = 0
                while (true) {
                    // the load is not the list's: it goes on if the list leaves
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { end() }
                    delay(ScrollPolicy.againMs(asked++) ?: break)
                }
            }
        }
    }
}

private suspend fun kotlinx.coroutines.flow.Flow<Seen>.collectLatestNear(near: (Seen) -> Boolean, whenNear: suspend () -> Unit) {
    val flow = this
    kotlinx.coroutines.flow.flow { flow.collect { emit(near(it)) } }.distinctUntilChanged().collectLatest { if (it) whenNear() }
}

/**
 * The pictures of the items about to come into view, fetched ahead in the direction of the scroll; those
 * left behind or passed in a fling are called off. [urls] is in the list's order, [keys] its items' keys.
 */
@Composable
internal fun PicturesAhead(app: AppState, state: Any, keys: List<Any>, seen: () -> Seen, urls: (Int) -> String?) {
    if (app.store.settings.value.hideThumbs || app.platform.weak || Energy.saving) return
    val context = LocalPlatformContext.current
    val asked = remember(state) { HashMap<String, Disposable>() }
    val speed = remember(state) { Speed() }
    val nowKeys by rememberUpdatedState(keys)
    val url by rememberUpdatedState(urls)
    LaunchedEffect(state) {
        var before = 0
        try {
            snapshotFlow(seen).distinctUntilChanged().collect { s ->
                val at = nowKeys.indexOf(s.lastKey)
                if (at < 0) return@collect
                val down = at >= before
                before = at
                val n = ScrollPolicy.pictures(speed.at(s.last), app.platform.metered())
                // the next ones past the screen's edge in the scroll's direction
                val from = if (down) at + 1 else at - s.visible - n + 1
                val want = (from until from + n).mapNotNull { if (it in nowKeys.indices) url(it) else null }.toHashSet()
                asked.keys.filter { it !in want }.forEach { asked.remove(it)?.dispose() }
                for (u in want) if (u !in asked) asked[u] = SingletonImageLoader.get(context)
                    .enqueue(ImageRequest.Builder(context).data(u).size(Size.ORIGINAL).build())
            }
        } finally { asked.values.forEach { it.dispose() }; asked.clear() }
    }
}
