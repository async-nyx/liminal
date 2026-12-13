package app.tubehaus.ui

import app.tubehaus.perf.Perf
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tubehaus.engine.Video
import app.tubehaus.engine.YouTube
import kotlinx.coroutines.launch

/** Liminal 3.4: the mini player is the video alone, this wide, in the bottom right corner sitting on the tabs */
private val MINI_W = 208.dp
private val MINI_SIDE = 8.dp
private val MINI_GAP = 0.dp
private val MINI_R = 10.dp

/**
 * Phones: the video page as a sheet over the app, as in YouTube's app. The page under it
 * stays where it was. Pull the video down and it shrinks toward the bottom, following the finger, into
 * the mini player above the tabs; let go and it settles the way it was flung. Tap the mini player or
 * pull it up and it grows back; swipe it sideways and it closes.
 *
 * The video is laid out each frame at its in-between size (not scaled as a picture), so the video
 * surface underneath, a native view on every system, follows it exactly.
 */
@Composable
fun WatchSheet(app: AppState, expanded: Boolean, barPx: Int) {
    val pb = app.playback
    val v = pb.video ?: return
    val scope = rememberCoroutineScope { Quiet }
    // 0: the whole page; 1: the mini player
    val f = remember { Animatable(if (expanded) 0f else 1f) }
    var held by remember { mutableStateOf(false) }
    val settle = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.9f, stiffness = 420f)
    // a release already on its way there keeps going, with the finger's speed
    LaunchedEffect(expanded) {
        val to = if (expanded) 0f else 1f
        if (!held && !(f.isRunning && f.targetValue == to)) f.animateTo(to, settle)
    }
    // the recorder measures the frames of this movement on their own (emits only when it starts and ends)
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { f.value > 0.005f && f.value < 0.995f }.collect { Perf.sheetMoving = it }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { Perf.sheetMoving = false } }
    // the mini player swiped sideways
    val swipe = remember(v.id) { Animatable(0f) }
    val list = remember(v.id) { listState() }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val d = androidx.compose.ui.platform.LocalDensity.current
    // edge to edge: the sheet's background runs under the status bar, the video starts below it
    val top = androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(d)
    val nav = androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(d)
    val full by remember { androidx.compose.runtime.derivedStateOf { f.value < 0.02f } }
    val mini by remember { androidx.compose.runtime.derivedStateOf { f.value > 0.98f } }
    val edgeBack = app.platform.name == "ios" && expanded && !app.fullscreen
    BoxWithConstraints(Modifier.fillMaxSize().then(if (edgeBack) Modifier.edgeSwipe({ held = true; scope.launch { f.snapTo(it) } }) { go ->
        held = false
        if (go) app.back(hooks = false) else scope.launch { f.animateTo(0f, settle) }
    } else Modifier)) {
        val w = constraints.maxWidth.toFloat()
        val miniW = with(d) { MINI_W.toPx() }.coerceAtMost(w * 0.62f)
        val miniH = miniW * 9f / 16f
        // a 4:3 video fills the phone's width with a taller box, as YouTube's app (#222), a wider film a flatter one
        // without black bars above and below (#327); upright ones keep 16:9
        val frame = pb.stream?.video?.firstOrNull { it.width > 0 && it.height > 0 }
        val ratio = frame?.let { s -> (s.width.toFloat() / s.height).takeIf { it >= 1f }?.coerceAtLeast(4f / 3f) } ?: (16f / 9f)
        val videoH = w / ratio
        val side = with(d) { MINI_SIDE.toPx() }
        val radius = with(d) { MINI_R.toPx() }
        val miniTop = constraints.maxHeight - maxOf(barPx, nav) - miniH - with(d) { MINI_GAP.toPx() }
        val miniLeft = w - side - miniW
        val range = (miniTop - top).coerceAtLeast(1f)
        val fling = with(d) { 900.dp.toPx() }

        fun land(velocity: Float, at: Float = f.value) {
            held = false
            val toMini = when {
                velocity > fling -> true
                velocity < -fling -> false
                else -> at > 0.5f
            }
            scope.launch { f.animateTo(if (toMini) 1f else 0f, settle, initialVelocity = velocity / range) }
            if (toMini == (app.current is Screen.Watch)) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureEnd)
            if (toMini && app.current is Screen.Watch) app.back(hooks = false)
            else if (!toMini && app.current !is Screen.Watch) app.go(Screen.Watch(v.id))
        }

        /**
         * One handler for the whole sheet, so a drag that starts on the open page and ends in the
         * mini player (or the other way) is one gesture: up and down the sheet follows the finger;
         * sideways, from the mini player only, it slides away and closes
         */
        fun Modifier.drag(): Modifier = pointerInput(range, v.id) {
            val track = androidx.compose.ui.input.pointer.util.VelocityTracker()
            var acc = Offset.Zero
            var sideways: Boolean? = null
            var fromMini = false
            // where the finger has put the sheet and the mini player sideways: each step snaps to these,
            // so none is lost when one is cut short
            var at = 0f
            var sx = 0f
            detectDragGestures(
                onDragStart = { acc = Offset.Zero; sideways = null; fromMini = f.value > 0.98f; at = f.value; sx = swipe.value; track.resetTracking() },
                onDrag = { ch, delta ->
                    ch.consume()
                    acc += delta
                    var step = delta
                    if (sideways == null) {
                        sideways = fromMini && kotlin.math.abs(acc.x) > kotlin.math.abs(acc.y)
                        if (sideways == false) held = true
                        // the first step comes without the slop the finger already went: put it back, so the video stays under the finger
                        val n = delta.getDistance()
                        if (ch.type != androidx.compose.ui.input.pointer.PointerType.Mouse && n > 0f) step += delta / n * viewConfiguration.touchSlop
                    }
                    track.addPosition(ch.uptimeMillis, acc)
                    if (sideways == true) {
                        sx += step.x
                        val to = sx
                        // at once, so the frame being drawn has the finger's newest place
                        scope.launch(start = CoroutineStart.UNDISPATCHED) { swipe.snapTo(to) }
                    } else {
                        at = (at + step.y / range).coerceIn(0f, 1f)
                        val to = at
                        scope.launch(start = CoroutineStart.UNDISPATCHED) { f.snapTo(to) }
                    }
                },
                onDragCancel = { if (sideways == true) scope.launch { swipe.animateTo(0f) } else land(0f, at) },
                onDragEnd = {
                    val vel = track.calculateVelocity()
                    when {
                        sideways == true -> scope.launch {
                            if (kotlin.math.abs(sx) > w * 0.35f || kotlin.math.abs(vel.x) > fling) {
                                val dir = if (sx + vel.x * 0.1f > 0) 1f else -1f
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate)
                                swipe.animateTo(dir * w, tween(Motion.SHORT, easing = Motion.emphasizedOut), initialVelocity = vel.x)
                                pb.close()
                            } else swipe.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 600f), initialVelocity = vel.x)
                        }
                        // pushed up on the open page: full screen, as before (#64)
                        !fromMini && at < 0.01f && acc.y < -60.dp.toPx() -> { held = false; app.setFull(true) }
                        else -> land(vel.y, at)
                    }
                },
            )
        }

        val c = MaterialTheme.colorScheme
        val fade = { 1f - kotlin.math.abs(swipe.value) / w * 0.9f }
        // the page behind the video: fades as the sheet folds away, and holds the touches while open
        if (!mini) Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = (1f - f.value * 1.15f).coerceIn(0f, 1f) }.background(c.background)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            if (LocalLook.current == 3) Backdrop(v.thumb, Modifier.fillMaxWidth().height(560.dp))
        }
        // what is under the video: comes along down and fades out early
        // Folded away it stays composed but isn't drawn or touched: composing the whole page again at the
        // start of each pull from the mini player dropped frames right under the finger. Only the page that
        // was on screen, once loaded: a video that starts while folded (the next one) composes nothing and
        // asks for nothing until it is opened, and short of memory the kept page goes.
        var opened by remember(app.memoryTrims) { mutableStateOf<String?>(null) }
        if (!mini) androidx.compose.runtime.SideEffect { opened = v.id }
        if (!mini || (opened == v.id && pb.details != null)) Box(
            Modifier.fillMaxSize().layout { m, c ->
                val p = m.measure(c)
                layout(p.width, p.height) { if (!mini) p.place(0, 0) }
            }.padding(top = with(d) { (top + videoH).toDp() })
                .graphicsLayer { translationY = f.value * range; alpha = (1f - f.value * 2.5f).coerceIn(0f, 1f) },
        ) { PhoneBody(app, v, list) }
        // the video: its size and place for this frame, worked out while laying out (nothing recomposes)
        val box = Modifier.layout { m, _ ->
            val k = f.value
            val bw = (w + (miniW - w) * k).toInt().coerceAtLeast(1)
            val bh = (videoH + (miniH - videoH) * k).toInt().coerceAtLeast(1)
            val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(bw, bh))
            layout(p.width, p.height) {
                // toward the bottom right corner, its corners rounding as it folds into the small window
                p.placeWithLayer((miniLeft * k).toInt(), (top + (miniTop - top) * k).toInt()) {
                    translationX = swipe.value; alpha = fade()
                    if (k > 0f) { shape = androidx.compose.foundation.shape.RoundedCornerShape(radius * k); clip = true }
                }
            }
        }
        Box(box.drag()) {
            PlayerBox(app, sheet = Modifier.fillMaxSize(), controls = full)
            // folded away: the picture is the mini player (a tap opens it), its pause and close buttons on it
            if (!full) Box(Modifier.fillMaxSize().clickable(enabled = mini) { app.go(Screen.Watch(v.id)) })
            if (!full) MiniButtons(app, Modifier.fillMaxSize().graphicsLayer { alpha = ((f.value - 0.6f) / 0.4f).coerceIn(0f, 1f) }, enabled = mini)
        }
    }
}

/**
 * The mini player's buttons over the picture, as round dark spots: pause or play at the top left, close at the
 * top right, and a thin progress line along the bottom. The line reads the clock while drawing, so the clock
 * ticking redraws the line only; the buttons recompose only when playing turns on or off.
 */
@Composable
private fun MiniButtons(app: AppState, modifier: Modifier, enabled: Boolean) {
    val st = app.player.state.collectAsState()
    val playing by remember { androidx.compose.runtime.derivedStateOf { st.value.playing } }
    Box(modifier.drawBehind {
        val s = st.value
        if (s.durationMs > 0) {
            val h = 2.dp.toPx()
            drawRect(androidx.compose.ui.graphics.Color(0x55FFFFFF), topLeft = Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width, h))
            drawRect(Red, topLeft = Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width * (s.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f), h))
        }
    }) {
        MiniSpot(if (playing) Sym.Pause.fill else Sym.PlayArrow.fill, tr(if (playing) "Pause" else "Play"), Modifier.align(Alignment.TopStart), enabled) {
            if (playing) app.player.pause() else app.player.play()
        }
        MiniSpot(Sym.Close.fill, tr("Close"), Modifier.align(Alignment.TopEnd), enabled) { app.playback.close() }
    }
}

/** a 44 pt touch area with a 34 pt dark round spot and a white icon */
@Composable
private fun MiniSpot(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    Box(modifier.size(44.dp).clickable(enabled = enabled, interactionSource = null, indication = null, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(34.dp).background(androidx.compose.ui.graphics.Color(0x8C000000), androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

/** Under the video on a phone: the details, the comments' card, what's next; comments and transcript slide up over it. */
@Composable
private fun PhoneBody(app: AppState, v: Video, list: androidx.compose.foundation.lazy.LazyListState) {
    val pb = app.playback
    val set = app.store.settings.value
    val token = pb.details?.commentsToken?.takeIf { !set.hideComments }
    var commentsOpen by remember(v.id) { mutableStateOf(false) }
    var transcriptOpen by remember(v.id) { mutableStateOf(false) }
    // the description too slides up over the space under the video, which stays in sight and playing
    var descOpen by remember(v.id) { mutableStateOf(false) }
    val hasCaptions = !pb.stream?.captions.isNullOrEmpty()
    LaunchedEffect(pb.transcriptAsked) {
        if (!pb.transcriptAsked) return@LaunchedEffect
        pb.transcriptAsked = false
        commentsOpen = false; descOpen = false; transcriptOpen = true
    }
    // Back closes an open panel before it folds the video away; only while the video page is in
    // front (folded into the mini player, its panels are put away and Back is the page's)
    val front = app.current is Screen.Watch
    LaunchedEffect(front) { if (!front) { commentsOpen = false; transcriptOpen = false; descOpen = false } }
    BackHook(app, front && (commentsOpen || transcriptOpen || descOpen)) { commentsOpen = false; transcriptOpen = false; descOpen = false }
    // rows with a small picture fit three or four videos on a screen; big cards with the YouTube look or when asked
    val cards = set.relatedCards || LocalLook.current == 4
    Box(Modifier.fillMaxSize().riseIn(v.id)) {
        // the last rows clear of the navigation bar, which the page runs under
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues()) {
            item { PlayerNotes(app) }
            under(app, v, openDescription = { commentsOpen = false; transcriptOpen = false; descOpen = true })
            if (token != null) item { CommentsTeaser(token, app.playback.details?.commentsCount.orEmpty().takeIf { !app.store.settings.value.calm }.orEmpty()) { commentsOpen = true } }
            related(app, big = cards, thumb = 160.dp, heading = !cards)
        }
        androidx.compose.animation.AnimatedVisibility(
            commentsOpen && token != null,
            enter = androidx.compose.animation.slideInVertically(tween(Motion.MEDIUM, easing = Motion.emphasizedIn)) { it } +
                androidx.compose.animation.fadeIn(tween(Motion.SHORT)),
            exit = androidx.compose.animation.slideOutVertically(tween(Motion.SHORT + 50, easing = Motion.emphasizedOut)) { it } +
                androidx.compose.animation.fadeOut(tween(Motion.SHORT + 50)),
        ) {
            PullDown({ commentsOpen = false }) { grip -> if (token != null) CommentsPanel(app, token, handle = grip) { commentsOpen = false } }
        }
        androidx.compose.animation.AnimatedVisibility(
            transcriptOpen && hasCaptions,
            enter = androidx.compose.animation.slideInVertically(tween(Motion.MEDIUM, easing = Motion.emphasizedIn)) { it } +
                androidx.compose.animation.fadeIn(tween(Motion.SHORT)),
            exit = androidx.compose.animation.slideOutVertically(tween(Motion.SHORT + 50, easing = Motion.emphasizedOut)) { it } +
                androidx.compose.animation.fadeOut(tween(Motion.SHORT + 50)),
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
                TranscriptPanel(app) { transcriptOpen = false }
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            descOpen,
            enter = androidx.compose.animation.slideInVertically(tween(Motion.MEDIUM, easing = Motion.emphasizedIn)) { it } +
                androidx.compose.animation.fadeIn(tween(Motion.SHORT)),
            exit = androidx.compose.animation.slideOutVertically(tween(Motion.SHORT + 50, easing = Motion.emphasizedOut)) { it } +
                androidx.compose.animation.fadeOut(tween(Motion.SHORT + 50)),
        ) {
            PullDown({ descOpen = false }) { grip -> DescriptionPanel(app, v, grip) { descOpen = false } }
        }
    }
}

/** A panel over the space under the video that its top pulls down: it follows the finger and closes past a quarter (or flung). */
@Composable
internal fun PullDown(onClose: () -> Unit, content: @Composable (grip: Modifier) -> Unit) {
    val scope = rememberCoroutineScope { Quiet }
    val down = remember { Animatable(0f) }
    var tall by remember { mutableStateOf(1f) }
    val grip = Modifier.pointerInput(Unit) {
        val track = androidx.compose.ui.input.pointer.util.VelocityTracker()
        var acc = 0f
        detectVerticalDragGestures(
            onDragStart = { acc = 0f; track.resetTracking() },
            onVerticalDrag = { ch, dy ->
                ch.consume(); acc += dy; track.addPosition(ch.uptimeMillis, Offset(0f, acc))
                scope.launch { down.snapTo((down.value + dy).coerceAtLeast(0f)) }
            },
            onDragCancel = { scope.launch { down.animateTo(0f) } },
            onDragEnd = {
                val vy = track.calculateVelocity().y
                scope.launch {
                    if (down.value > tall * 0.25f || vy > 900.dp.toPx()) { onClose(); delay(400); down.snapTo(0f) }
                    else down.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 500f), initialVelocity = vy)
                }
            },
        )
    }
    Box(Modifier.fillMaxSize().onSizeChanged { tall = it.height.toFloat().coerceAtLeast(1f) }
        .graphicsLayer { translationY = down.value }.background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
        content(grip)
    }
}
