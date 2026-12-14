package app.tubehaus.ui

import androidx.compose.foundation.layout.fillMaxSize
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import app.tubehaus.engine.song
import app.tubehaus.engine.Song
import app.tubehaus.engine.Playlist
import app.tubehaus.engine.Page
import app.tubehaus.engine.Music
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.height

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tubehaus.engine.Item
import app.tubehaus.engine.Video
import app.tubehaus.engine.YouTube
import kotlinx.coroutines.launch

/**
 * YouTube's own topic pages, the ones its app opens from the tabs at the top (Music, Live) and from
 * "More": each is a channel of YouTube's whose first tab is one flat list of videos and playlists.
 * What they hold depends on the region (News is empty in some), so an empty page says so.
 */
val TOPICS = linkedMapOf(
    "Music" to "UC-9-kyTW8ZkZNDHQJ6FgpwQ",
    "Live" to "UC4R8DWoMoI7CAwX8_LjQHig",
    "News" to "UCYfdidRxbB8Qhf0Nx7ioOYw",
    "Sports" to "UCEgdi0XIXXZ-qJOFPf4JSKw",
    "Learning" to "UCtFRv9O2AHqOZjjynzrv-xg",
    "Gaming" to "UCOpNcN46UbXVtpKMrmU4Abg",
    "Fashion & beauty" to "UCrpQ4p1Ql_hG8rKXIKM1MOQ",
    // no channel of YouTube's for it: a search for podcasts (videos only), see [TopicScreen]
    "Podcasts" to "",
)

/**
 * Liminal 3.4: switching between Home's chips, the page slides in from the side the chip sits on: the chip
 * pressed sets [dir] (1 from the right, -1 from the left) and the page coming in takes it once.
 */
object ChipSlide {
    var dir = 0
    fun take(): Int = dir.also { dir = 0 }
    /** where a page sits in the row: Home first, then the topics */
    fun at(s: Screen): Int = when { s == Screen.Home -> 0; s is Screen.Topic && s.key in TOP_TOPICS -> TOP_TOPICS.indexOf(s.key) + 1; else -> -1 }
    fun go(app: AppState, to: Screen) {
        val from = at(app.stack.firstOrNull() ?: Screen.Home); val n = at(to)
        dir = if (from >= 0 && n >= 0 && n != from) (if (n > from) 1 else -1) else 0
        app.go(to)
    }
}

/** the topics that are tabs at the top on a phone; the rest are under "More" */
// Liminal 3.4: Home, Music, Podcasts, Live, Gaming in that order, nothing under "More"
val TOP_TOPICS = listOf("Music", "Podcasts", "Live", "Gaming")

/** the screens the phone's top tabs switch between, all under Home in the bottom bar */
fun Screen.underHome(): Boolean = this == Screen.Home || this == Screen.Subs || (this is Screen.Topic && key in TOP_TOPICS)

@Composable
fun TopicScreen(app: AppState, key: String) {
    val id = TOPICS[key] ?: return
    // Liminal: the phone's Music chip lists songs, not the topic page's playlists
    if (key == "Music" && app.platform.touch && !app.platform.tv) { MusicSongs(app, id); return }
    val scope = rememberCoroutineScope { Quiet }
    // Liminal 3.4: kept between visits (ListCache): back to a chip shows its list at once, where it was scrolled
    val ck = "topic:$key"
    val pager = if (key == "Podcasts") rememberCachedPager(ck, { YouTube.search("podcast", YouTube.Filter.VIDEOS) }, { YouTube.searchMore(it) })
        else rememberCachedPager(ck, { YouTube.channel(id, null as String?).items }, { YouTube.browseMore(it) })
    val noShorts = app.noShorts
    val items: List<Item> = pager.items.filter { !(noShorts && it is Video && it.short) && !(it is Video && it.members) }
    // a topic opened from "More" has a title above it; the top tabs already say which one is open
    val titled = key !in TOP_TOPICS || app.platform.tv
    when {
        items.isEmpty() && pager.error != null -> Problem(pager.error!!) { scope.launch { pager.load() } }
        // grey shapes while the first page comes, as on YouTube
        items.isEmpty() && (pager.loading || !pager.started) -> Skeleton()
        items.isEmpty() && pager.started && !pager.loading -> Column {
            if (titled) SectionTitle(tr(key))
            Empty(tr("YouTube shows nothing here for your region"))
        }
        else -> ItemGrid(
            items, app, state = rememberCachedGridState(ck), loading = pager.loading, onEnd = { pager.loadMore() },
            header = { if (titled) SectionTitle(tr(key)) },
            refresh = { ListCache.refresh(ck, pager) },
        )
    }
}

/** the songs of the first playlists on YouTube's Music topic page (its region's charts and picks), one from each in turn */
private suspend fun topicSongs(channel: String): List<Song> = coroutineScope {
    val shown = YouTube.channel(channel, null as String?).items.items
    val each = shown.filterIsInstance<Playlist>().take(4)
        .map { p -> async { runCatching { Music.mix(p.id) }.getOrDefault(emptyList()) } }.awaitAll()
    val mixed = (0 until (each.maxOfOrNull { it.size } ?: 0)).flatMap { i -> each.mapNotNull { it.getOrNull(i) } }
    (mixed + shown.filterIsInstance<Video>().filter { !it.live && !it.short }.map { it.song() })
        .distinctBy { it.id }.take(60).ifEmpty { Music.songsFor("top songs") }
}

/** Home's Music chip on a phone: songs, a tap plays from that one on */
@Composable
private fun MusicSongs(app: AppState, channel: String) {
    val scope = rememberCoroutineScope { Quiet }
    val pager = rememberCachedPager("topic:Music:songs", { Page(topicSongs(channel)) }, { Page(emptyList<Song>()) })
    val songs = pager.items.toList()
    val playing = app.playback.video?.id
    when {
        songs.isEmpty() && pager.error != null -> Problem(pager.error!!) { scope.launch { pager.load() } }
        songs.isEmpty() && (pager.loading || !pager.started) -> Skeleton()
        songs.isEmpty() -> Empty(tr("YouTube shows nothing here for your region"))
        else -> LazyColumn(Modifier.fillMaxSize()) {
            items(songs.size, key = { songs[it].id }) { i ->
                val song = songs[i]
                SongRow(app, song, playing = song.id == playing) { app.playback.playSongs(songs, at = i) }
            }
        }
    }
}

/**
 * The phone's tabs under the top bar, as in YouTube's app: Home, Subscriptions, Music, Live and
 * More (the other topics). With the home feed turned off (focus) only Home and Subscriptions stay.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopTabs(app: AppState, rail: Boolean = false) {
    val root = app.stack.firstOrNull() ?: Screen.Home
    val discover = !app.store.settings.value.homeOff
    // on Home itself one row for everything, as YouTube's: All and Discover (the feed),
    // then the other pages, then where the feed comes from (region, taste profile)
    val onHome = root == Screen.Home && discover && !app.store.settings.value.kids
    val screens = buildList<Pair<Screen, String>> {
        // beside the side menu, Home and Subscriptions are in the menu already: not twice (#225)
        if (!onHome && !rail) add(Screen.Home to tr("Home"))
        if (!LocalCompact.current && !rail) add(Screen.Subs to tr("Subscriptions"))
        if (discover) for (k in TOP_TOPICS) add(Screen.Topic(k) to tr(k))
    }
    var more by remember { mutableStateOf(false) }
    var newFeed by remember { mutableStateOf(false) }
    if (newFeed) FeedDialog(app, null) { newFeed = false }
    val open = screens.indexOfFirst { it.first == root }.let { if (onHome || (rail && it < 0)) -1 else it.coerceAtLeast(0) }
    if (screens.isEmpty() && !onHome && !discover) return
    // pills in a row that scrolls sideways, the open one filled (the web 1.0's tabs)
    // Liminal 3.4: plain words, only the open one on a card
    val limRow = LocalLook.current == LIMINAL && !app.platform.tv
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(horizontal = if (LocalCompact.current) 12.dp else 16.dp, vertical = 6.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(if (limRow) 2.dp else 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        val lim = limRow
        // Liminal 3.4: Home is one chip; the feed's modes stay as they were set
        // already on Home: nothing to do (it doesn't reload); pull down for a fresh one
        if (onHome && lim) LiminalTopChip(true, tr("Home")) { if (homeMode(app) != 0) HomeCtl.show(0) }
        if (onHome && !lim) {
            val mode = homeMode(app)
            Chip(mode == 0, onClick = { HomeCtl.show(0) }, label = tr("All"))
            Chip(mode == 2, onClick = { HomeCtl.show(2) }, label = tr("New to you"), icon = Sym.Bolt.outline)
            Chip(mode == 1, onClick = { HomeCtl.show(1) }, label = tr("Discover"), icon = Sym.Explore.outline)
        }
        screens.forEachIndexed { i, (s, label) -> if (lim) LiminalTopChip(i == open, label) { ChipSlide.go(app, s) } else TopTab(i == open, label) { app.go(s) } }
        if (discover && !lim) Box {
            TopTab(false, tr("More")) { more = true }
            DropdownMenu(more, onDismissRequest = { more = false }) {
                for (k in TOPICS.keys) if (k !in TOP_TOPICS) DropdownMenuItem(
                    text = { Text(tr(k)) },
                    onClick = { more = false; app.go(Screen.Topic(k)) },
                    modifier = Modifier.padding(end = 24.dp),
                )
                // your own feeds (YouTube's "custom feed"), and making one
                for (f in app.store.settings.value.feeds) DropdownMenuItem(
                    text = { Text(f.name) }, leadingIcon = { androidx.compose.material3.Icon(Sym.Feed.outline, null) },
                    onClick = { more = false; app.go(Screen.Feed(f.name)) },
                )
                DropdownMenuItem(
                    text = { Text(tr("New custom feed")) }, leadingIcon = { androidx.compose.material3.Icon(Sym.Add.outline, null) },
                    onClick = { more = false; newFeed = true },
                )
            }
        }
        // the desktop keeps the row to the pages, as YouTube's site: region and profiles are in Settings, and All again is a fresh feed
        // Liminal 3.4: a phone keeps the row to the feeds; region and taste stay as they were set
        if (onHome && (app.platform.tv || app.platform.touch && LocalLook.current != LIMINAL)) {
            // a thin line between the pages and the feed's own settings
            Box(Modifier.width(1.dp).height(22.dp).background(MaterialTheme.colorScheme.outline))
            RegionPicker(app) { HomeCtl.changed() }
            ProfilePicker(app) { HomeCtl.changed() }
            // a touch screen pulls the list down (or taps Home again) for a fresh one
            if (!app.platform.touch || app.platform.tv) Chip(false, onClick = { HomeCtl.fresh() }, label = tr("Refresh"), icon = Sym.Replay.outline)
        }
    }
}

/**
 * Liminal 3.4: one of Home's chips as plain words; the open one sits on a card (a soft accent fill that
 * deepens to the top, a hairline edge), which settles in when it is chosen rather than being there already.
 */
@Composable
internal fun LiminalTopChip(selected: Boolean, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val on = androidx.compose.animation.core.animateFloatAsState(if (selected) 1f else 0f, androidx.compose.animation.core.tween(if (Access.reduceMotion) 0 else if (selected) 220 else 120, easing = Motion.out), label = "chip")
    val a = accent
    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val down = touch.collectIsPressedAsState()
    Box(
        // no focus ring: a tapped chip kept the keyboard's focus and drew a dark 3 dp ring round its card
        Modifier.heightIn(min = 34.dp).graphicsLayer { val p = if (down.value) 0.95f else 1f; scaleX = p; scaleY = p }
            .focusProperties { canFocus = false }
            .clickable(touch, indication = null, enabled = enabled, role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick).semantics { this.selected = selected }
            .drawBehind {
                val k = on.value
                if (k > 0.01f) {
                    // the card grows out of the word a little as it comes in
                    val s = 0.9f + 0.1f * k
                    val w = size.width * s; val h = size.height * s
                    val tl = androidx.compose.ui.geometry.Offset((size.width - w) / 2, (size.height - h) / 2)
                    val sz = androidx.compose.ui.geometry.Size(w, h)
                    val r = androidx.compose.ui.geometry.CornerRadius(h / 2)
                    drawRoundRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(a.copy(alpha = 0.20f * k), a.copy(alpha = 0.09f * k)), startY = tl.y, endY = tl.y + h), tl, sz, r)
                    val line = 1.dp.toPx()
                    drawRoundRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(a.copy(alpha = 0.38f * k), a.copy(alpha = 0.10f * k)), startY = tl.y, endY = tl.y + h),
                        androidx.compose.ui.geometry.Offset(tl.x + line / 2, tl.y + line / 2), androidx.compose.ui.geometry.Size(w - line, h - line),
                        androidx.compose.ui.geometry.CornerRadius((h - line) / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(line))
                }
            }
            .padding(horizontal = 11.dp),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Text(label, fontSize = 15.sp, maxLines = 1, letterSpacing = (-0.1).sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = (if (selected) c.onSurface else c.onSurfaceVariant).copy(alpha = if (enabled) 1f else 0.4f))
    }
}

/** one of the top tabs: a pill, the open one filled with the text colour */
@Composable
private fun TopTab(selected: Boolean, label: String, onClick: () -> Unit) {
    Chip(selected, onClick = onClick, label = label, icon = null)
}
