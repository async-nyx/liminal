package app.liminal.playground

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.tubehaus.data.Store
import app.tubehaus.ui.AppState
import app.tubehaus.ui.Screen

/** the screens the playground opens directly (Phase 3.1 scope: Home, Search, Watch, Mini Player, Settings) */
enum class Page { Home, Search, Watch, Mini, Settings }

/** opens [page] in [state] with the mock data: the same calls a person's taps make */
fun open(state: AppState, page: Page) {
    val player = state.platform.player as FakePlayer
    when (page) {
        Page.Home -> { state.playback.close(); state.go(Screen.Home) }
        Page.Search -> { state.playback.close(); state.go(Screen.Search("focus beats")) }
        Page.Watch -> { val v = Mock.videos[0]; state.watch(v, Mock.videos.drop(1)); player.pretend(v.id, v.lengthSec * 1000L, 754_000) }
        Page.Mini -> { val v = Mock.videos[1]; state.watch(v, Mock.videos.drop(2)); player.pretend(v.id, v.lengthSec * 1000L, 312_000); state.go(Screen.Home) }
        Page.Settings -> { state.playback.close(); state.go(Screen.Settings) }
    }
}

/** the player's states to look at (Phase 3.4B): the same fields the real loading sets, no network */
enum class PlayerMock { Playing, Paused, Loading, Error, Fullscreen }

/** Playback's stream and loading are read-only outside it; the playground sets their state holders directly */
@Suppress("UNCHECKED_CAST")
private fun <T> Any.poke(name: String, value: T) {
    val f = this::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }
    (f.get(this) as androidx.compose.runtime.MutableState<T>).value = value
}

fun mockPlayer(state: AppState, m: PlayerMock) {
    val pb = state.playback
    val v = pb.video ?: Mock.videos[0].also { state.watch(it, Mock.videos.drop(1)) }
    val player = state.platform.player as FakePlayer
    if (state.current !is Screen.Watch) state.go(Screen.Watch(v.id))
    if (m != PlayerMock.Fullscreen && state.fullscreen) state.setFull(false)
    when (m) {
        PlayerMock.Loading -> { pb.error = null; pb.poke("loading", true) }
        PlayerMock.Error -> { pb.poke("loading", false); pb.error = "This video isn't available here (playground)." }
        else -> {
            pb.error = null
            pb.poke("stream", app.tubehaus.engine.Stream(
                v.id, v.title, v.author, v.channelId, v.lengthSec, v.views, "", emptyList(), false, null,
                listOf(
                    app.tubehaus.engine.Format(22, "", "video/mp4", "avc1", width = 1920, height = 1080),
                    app.tubehaus.engine.Format(248, "", "video/webm", "vp9", width = 1920, height = 1080),
                ),
                listOf(app.tubehaus.engine.Format(140, "", "audio/mp4", "mp4a.40.2")),
                listOf(app.tubehaus.engine.Caption("en", "English", "", false)), Long.MAX_VALUE, "playground",
            ))
            pb.poke("loading", false)
            player.pretend(v.id, v.lengthSec * 1000L, 754_000, playing = m != PlayerMock.Paused)
            if (m == PlayerMock.Fullscreen) state.setFull(true)
        }
    }
}

fun newState(dark: Int = 0, intro: Boolean = false): AppState {
    // belt and braces: no proxy-less connection can leave the process either (the Offline interceptor answers first)
    java.net.ProxySelector.setDefault(object : java.net.ProxySelector() {
        override fun select(uri: java.net.URI?) = listOf(java.net.Proxy(java.net.Proxy.Type.SOCKS, java.net.InetSocketAddress("127.0.0.1", 9)))
        override fun connectFailed(uri: java.net.URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) {}
    })
    val platform = PlaygroundPlatform.temp()
    return AppState(platform, Store(platform.dataDir)).also { Mock.install(it, dark, intro) }
}

/**
 * The playground window: the phone on the left, buttons on the right for the screen and the theme.
 * With ./gradlew :playground:hotRunJvm, an edit to any composable in common/src shows here when saved.
 */
fun main() = application {
    val state = remember { newState(dark = 1) }
    // the phone in a window of its own, exactly the phone's size and with no title bar: sheets, menus and
    // dialogs open over the whole window on a computer, so here they cover the phone and nothing beside it
    // (in one window with the buttons they spread past the phone, which an iPhone never does)
    val at = androidx.compose.ui.window.WindowPosition(androidx.compose.ui.Alignment.Center)
    Window(
        onCloseRequest = ::exitApplication,
        title = "Liminal UI Playground · iPhone 14 (390×844) · development only",
        // see-through around the phone's rounded corners: no dark edge left at the window's corners
        undecorated = true, transparent = true, resizable = false,
        state = rememberWindowState(size = DpSize(Iphone14.width, Iphone14.height), position = at),
    ) {
        Box {
            PhoneFrame(state)
            // the status bar's strip moves the window (there is no title bar)
            WindowDraggableArea(Modifier.fillMaxWidth().height(Iphone14.safeTop))
        }
    }
    Window(
        onCloseRequest = ::exitApplication,
        title = "Liminal Playground · controls",
        state = rememberWindowState(size = DpSize(260.dp, Iphone14.height)),
    ) {
        Box(Modifier.background(Color(0xFF2B2D31)).padding(8.dp)) { Controls(state) }
    }
}

/** the app's opening once more, as at a cold start; [still] as with iOS's Reduce Motion on */
private fun replayOpening(state: AppState, still: Boolean) {
    app.tubehaus.ui.Access.reduceMotion = still
    state.store.settings.update { it.copy(noIntro = false) }
    app.tubehaus.ui.introDone = false
    app.tubehaus.ui.introRun.value++
}

@Composable
private fun Controls(state: AppState) {
    Column(Modifier.width(200.dp).fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Screen", color = Color.White, fontSize = 13.sp)
        for (p in Page.entries) OutlinedButton(onClick = { open(state, p) }) { Text(p.name, color = Color.White) }
        Text("Player", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        for (m in PlayerMock.entries) OutlinedButton(onClick = { mockPlayer(state, m) }) { Text(m.name, color = Color.White, fontSize = 12.sp) }
        Text("Cache", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        OutlinedButton(onClick = { TabTest.run(state) }) { Text("Tab test", color = Color.White, fontSize = 12.sp) }
        OutlinedButton(onClick = { state.onMemoryPressure() }) { Text("Memory warning", color = Color.White, fontSize = 12.sp) }
        if (TabTest.report.isNotEmpty()) Text(TabTest.report, color = Color(0xFFDADCE0), fontSize = 11.sp, lineHeight = 15.sp)
        Text("Opening", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        OutlinedButton(onClick = { replayOpening(state, still = false) }) { Text("Replay", color = Color.White) }
        OutlinedButton(onClick = { replayOpening(state, still = true) }) { Text("Reduce motion", color = Color.White, fontSize = 12.sp) }
        Text("Theme", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        OutlinedButton(onClick = { state.store.settings.update { it.copy(dark = 1) } }) { Text("Light", color = Color.White) }
        OutlinedButton(onClick = { state.store.settings.update { it.copy(dark = 2) } }) { Text("Dark", color = Color.White) }
        OutlinedButton(onClick = { state.store.settings.update { it.copy(dark = 0) } }) { Text("System", color = Color.White) }
        // as iOS's larger text (Dynamic Type) would draw the app
        Text("Accessibility", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        val a = app.tubehaus.ui.Access
        OutlinedButton(onClick = { a.reduceTransparency = !a.reduceTransparency }) { Text("Transparency " + if (a.reduceTransparency) "off" else "on", color = Color.White, fontSize = 12.sp) }
        OutlinedButton(onClick = { a.highContrast = !a.highContrast }) { Text("Contrast " + if (a.highContrast) "high" else "normal", color = Color.White, fontSize = 12.sp) }
        Text("Text size", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        for (k in listOf(1f, 1.25f, 1.6f)) OutlinedButton(onClick = { state.store.settings.update { it.copy(textScale = k) } }) { Text("${(k * 100).toInt()}%", color = Color.White) }
        Text("Offline: ${Offline.requests} requests answered locally", color = Color(0xFF9AA0A6), fontSize = 11.sp, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 12.dp))
    }
}

