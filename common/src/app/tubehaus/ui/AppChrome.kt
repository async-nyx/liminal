package app.tubehaus.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.runtime.key
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.roundToInt
import app.tubehaus.engine.YouTube
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** the official mark (LogoArt.kt), decoded once, the first time it is drawn */
@OptIn(ExperimentalEncodingApi::class)
private val logoArt: ImageBitmap by lazy {
    org.jetbrains.skia.Image.makeFromEncoded(Base64.decode(LOGO_PNG.joinToString(""))).toComposeImageBitmap()
}

/** [logoArt] as large as fits, in the middle */
private fun DrawScope.drawLogo() {
    val k = minOf(size.width / LOGO_WIDTH, size.height / LOGO_HEIGHT)
    val w = (LOGO_WIDTH * k).roundToInt()
    val h = (LOGO_HEIGHT * k).roundToInt()
    drawImage(
        logoArt, dstOffset = IntOffset(((size.width - w) / 2).roundToInt(), ((size.height - h) / 2).roundToInt()),
        dstSize = IntSize(w, h), filterQuality = FilterQuality.Medium,
    )
}

/** The Liminal mark, the app icon's folded triangle. The name is upstream's (its house), so callers don't change */
@Composable
fun HouseMark(modifier: Modifier = Modifier) {
    Canvas(modifier) { drawLogo() }
}

/** shown once per start of the app: not again on the way back from the background or when the page is rebuilt */
internal var introDone = false

/** the Playground's "Replay opening" raises it, with [introDone] back to false */
internal val introRun = mutableStateOf(0)

/**
 * The opening, under a second: the mark's ribbon draws itself around the fold, the name arrives under it letter by letter,
 * and both fade into the page, which is already loading underneath. With Reduce Motion (and on a weak TV
 * stick) nothing moves: the still mark, then the fade.
 */
@Composable
internal fun OpeningIntro(app: AppState) {
    key(introRun.value) { Opening(app) }
}

@Composable
private fun Opening(app: AppState) {
    // Settings → Display → Opening animation, off: the page at once
    if (introDone || app.store.settings.value.noIntro) return
    val still = app.platform.reduceMotion || app.platform.weak
    // milliseconds into the opening; read while drawing only, so nothing recomposes as it runs
    val t = remember { Animatable(0f) }
    var gone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (still) t.snapTo(INTRO_HOLD - 350f)
        t.animateTo(INTRO_HOLD + INTRO_FADE, tween((INTRO_HOLD + INTRO_FADE - t.value).toInt(), easing = LinearEasing))
        introDone = true
        gone = true
    }
    if (gone) return
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = 1f - ((t.value - INTRO_HOLD) / INTRO_FADE).coerceIn(0f, 1f) }.background(c.background)
            // nothing under it takes a tap while it shows
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(width = 80.dp, height = 88.dp)) {
                val drawn = if (still) 1f else FastOutSlowInEasing.transform((t.value / 460f).coerceIn(0f, 1f))
                if (drawn >= 1f) drawLogo() else if (drawn > 0f) {
                    // a sweep around the triangle's own centre, from its top left corner: along the ribbon
                    val centre = Offset(size.width / 3f, size.height / 2f)
                    val wedge = Path().apply {
                        moveTo(centre.x, centre.y)
                        arcTo(Rect(centre, size.width * 2f), -135f, 360f * drawn, false)
                        close()
                    }
                    clipPath(wedge) { drawLogo() }
                }
            }
            // the name, a letter at a time, each rising into place; all of it in before the fade starts
            Row(Modifier.padding(top = 18.dp)) {
                "Liminal".forEachIndexed { i, letter ->
                    Text(
                        letter.toString(),
                        Modifier.graphicsLayer {
                            val k = if (still) 1f else LinearOutSlowInEasing.transform(((t.value - 180f - i * 50f) / 220f).coerceIn(0f, 1f))
                            alpha = k
                            translationY = 10.dp.toPx() * (1f - k)
                        },
                        fontWeight = FontWeight.SemiBold, fontSize = 30.sp, letterSpacing = (-0.5).sp, color = c.onBackground,
                    )
                }
            }
        }
    }
}

private const val INTRO_HOLD = 720f
private const val INTRO_FADE = 220f

@Composable
fun Logo(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        // the computer: the house on its dark rounded square, as the app's icon in the taskbar and on the .exe
        val p = LocalPlatform.current
        if (!p.touch && !p.tv) Box(Modifier.size(28.dp).clip(Round(6.5.dp)).background(Color(0xFF14283F)), contentAlignment = Alignment.Center) {
            HouseMark(Modifier.fillMaxSize().padding(4.dp))
        }
        else HouseMark(Modifier.size(width = 23.dp, height = 25.dp))
        Spacer(Modifier.width(6.dp))
        if (LocalLook.current == LIMINAL) Text("Liminal", fontWeight = FontWeight.SemiBold, fontSize = 19.sp, letterSpacing = (-0.3).sp)
        else Text("Liminal", fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, letterSpacing = (-0.6).sp)
    }
}

@Composable
// page, depth: the page shown and how deep it is, without the watch sheet over it (so the bar under
// the sheet is already what it will be when the video folds away)
internal fun TopBar(app: AppState, onMenu: (() -> Unit)? = null, page: Screen = app.current, depth: Int = app.stack.size, tabs: Boolean = true) {
    // the settings read as state, so the bar is drawn again when one changes: the logo and the bell switched in
    // Settings show at once (a plain read of them waited for something else to redraw the bar)
    val set = app.store.settings.state.collectAsState().value
    val incognito = app.store.incognito.collectAsState().value
    Column {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onMenu != null) IconButton(onClick = onMenu) { Icon(Sym.Menu.fill, tr("Menu")) }
            // a computer: only on a video opened from search results (back to them); elsewhere the mouse's side
            // buttons, Alt+arrows and the side menu go back
            if (depth > 1 && (!app.desk || page is Screen.Watch && app.stack.getOrNull(app.stack.size - 2) is Screen.Search)) {
                IconButton(onClick = { app.back() }) { Icon(Sym.ArrowBack.fill, tr("Back")) }
            }
            if (!set.hideLogo) Logo(Modifier.clickable { app.go(Screen.Home) })
            // a computer: a search box in the middle of the bar, as on YouTube's website (a click opens search)
            if (!LocalCompact.current && !app.platform.touch && !app.platform.tv) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    DeskSearchBox(app, Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp))
                }
            } else {
                Spacer(Modifier.weight(1f))
                // Liminal 3.4: a phone's bar is search and settings only
                if (app.bellShown() && !(LocalCompact.current && app.platform.touch && !app.platform.tv)) NotifBell(app)
                IconButton(onClick = { app.go(Screen.Search()) }) { Icon(Sym.Search.outline, tr("Search")) }
            }
            // incognito on (#416): said in the bar on every page, a tap switches it off
            if (incognito) IconButton(onClick = { app.store.incognito.value = false; app.toast(tr("Incognito off")) }) {
                Icon(Sym.Incognito.fill, tr("Turn off incognito"), tint = MaterialTheme.colorScheme.primary)
            }
            // a computer: the bell beside the search box, as on YouTube's website
            if (!LocalCompact.current && !app.platform.touch && !app.platform.tv && app.bellShown()) NotifBell(app)
            // the person using it, with a quick switch to someone else (a TV asks who's watching instead)
            // a phone: only once there is someone to switch to (#437: an account each, a tap apart)
            if (!app.platform.tv && (!LocalCompact.current || app.store.people.state.collectAsState().value.names.size > 1)) PersonButton(app)
            if (LocalCompact.current || (onMenu != null && app.store.settings.value.railCollapsed && !app.desk)) IconButton(onClick = { app.go(Screen.Settings) }) { Icon(Sym.Settings.outline, tr("Settings")) }
        }
        // every device: Home, Subscriptions, Music, Live and More under the logo, on those pages themselves
        // with the side menu they sit beside it instead, over the page (Shell); a phone's Subscriptions is a bottom tab of its own
        if (tabs && depth == 1 && page.underHome() && !(LocalCompact.current && page == Screen.Subs)) TopTabs(app)
    }
}
