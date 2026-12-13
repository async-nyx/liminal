package app.liminal.playground

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
    Window(
        onCloseRequest = ::exitApplication,
        title = "Liminal UI Playground · iPhone 14 (390×844) · development only",
        state = rememberWindowState(size = DpSize(Iphone14.width + 220.dp, Iphone14.height + 60.dp)),
    ) {
        Row(Modifier.background(Color(0xFF2B2D31)).padding(8.dp)) {
            PhoneFrame(state)
            Controls(state)
        }
    }
}

@Composable
private fun Controls(state: AppState) {
    Column(Modifier.width(200.dp).fillMaxHeight().padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Screen", color = Color.White, fontSize = 13.sp)
        for (p in Page.entries) OutlinedButton(onClick = { open(state, p) }) { Text(p.name, color = Color.White) }
        Text("Theme", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        OutlinedButton(onClick = { state.store.settings.update { it.copy(dark = 1) } }) { Text("Light", color = Color.White) }
        OutlinedButton(onClick = { state.store.settings.update { it.copy(dark = 2) } }) { Text("Dark", color = Color.White) }
        Text("Offline: ${Offline.requests} requests answered locally", color = Color(0xFF9AA0A6), fontSize = 11.sp, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 12.dp))
    }
}

