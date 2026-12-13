package app.liminal.playground

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import app.tubehaus.engine.Caption
import app.tubehaus.engine.Stream
import app.tubehaus.ui.PlayOptions
import app.tubehaus.ui.Platform
import app.tubehaus.ui.PlayerState
import app.tubehaus.ui.VideoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okio.Path
import okio.Path.Companion.toPath

/**
 * The playground's Platform: says it is "ios" with a touch screen, so the shared screens take their
 * iPhone layouts, and keeps its files in a throwaway folder. It plays nothing: [FakePlayer] draws a
 * placeholder where the video would be. Development only; the iOS app has its own (ios/src).
 */
class PlaygroundPlatform(dir: Path) : Platform {
    override val name = "ios"
    override val dataDir: Path = dir / "data"
    override val cacheDir: Path = dir / "cache"
    override val touch = true
    override val canPip = true
    override val player = FakePlayer()
    override fun share(title: String, url: String) = false
    override fun openExternal(url: String) { println("playground: would open $url") }
    override fun saveFile(name: String, mime: String, bytes: ByteArray, done: (Boolean) -> Unit) = done(false)
    override fun openTextFile(done: (String?) -> Unit) = done(null)
    override fun setFullscreen(on: Boolean) {}
    override fun bundledText(name: String): String? =
        PlaygroundPlatform::class.java.getResourceAsStream("/$name")?.use { it.readBytes().decodeToString() }
    override fun engineVersion(): Int = app.liminal.core.ScriptPins.ENGINE_VERSION

    companion object {
        fun temp(): PlaygroundPlatform =
            PlaygroundPlatform(java.nio.file.Files.createTempDirectory("liminal-playground").toString().toPath())
    }
}

/** a player that only pretends: it moves its clock forward when "playing", so the controls and seek bar animate */
class FakePlayer : VideoPlayer {
    private val s = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = s
    override fun load(st: Stream, o: PlayOptions) {
        s.value = PlayerState(videoId = st.id, playing = true, durationMs = st.lengthSec * 1000L, positionMs = 0, heights = listOf(360, 720, 1080))
    }
    override fun play() { s.value = s.value.copy(playing = true) }
    override fun pause() { s.value = s.value.copy(playing = false) }
    override fun seekTo(ms: Long) { s.value = s.value.copy(positionMs = ms) }
    override fun setSpeed(x: Float) {}
    override fun setHeight(h: Int) {}
    override fun setCaptions(c: Caption?, translateTo: String?) {}
    override fun setLoop(on: Boolean) {}
    override fun stop() { s.value = PlayerState() }

    /** set by the playground for a still picture: a video "loaded" at [atMs] of [durationMs] */
    fun pretend(id: String, durationMs: Long, atMs: Long, playing: Boolean = true) {
        s.value = PlayerState(videoId = id, playing = playing, durationMs = durationMs, positionMs = atMs, bufferedMs = atMs + 60_000, heights = listOf(360, 720, 1080))
    }

    @Composable
    override fun View(modifier: Modifier) {
        Box(modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF0B1B3F), Color(0xFF1D5BFF), Color(0xFF16C6FF)))), contentAlignment = Alignment.Center) {
            Text("video (playground)", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        }
    }
}
