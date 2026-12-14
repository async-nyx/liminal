package app.tubehaus.ios

import platform.UIKit.UIAccessibilityDarkerSystemColorsStatusDidChangeNotification
import platform.UIKit.UIAccessibilityReduceTransparencyStatusDidChangeNotification
import platform.UIKit.UIAccessibilityReduceMotionStatusDidChangeNotification
import platform.UIKit.UIAccessibilityDarkerSystemColorsEnabled
import platform.UIKit.UIAccessibilityIsReduceTransparencyEnabled
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import app.tubehaus.ui.Access
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIApplicationDidReceiveMemoryWarningNotification
import app.tubehaus.data.Store
import app.tubehaus.engine.Engine
import app.tubehaus.engine.Sabr
import app.tubehaus.engine.Clients
import app.tubehaus.ui.Streams
import app.tubehaus.patch.TubePatch
import app.tubehaus.engine.Video
import app.tubehaus.engine.YouTube
import app.tubehaus.ui.Screen
import kotlinx.coroutines.launch
import app.tubehaus.ui.App
import app.tubehaus.ui.AppState
import app.tubehaus.ui.playerKey
import app.tubehaus.ui.PerfCount
import app.tubehaus.perf.Perf
import app.tubehaus.ui.Energy
import app.tubehaus.ui.Restore
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSProcessInfoPowerStateDidChangeNotification
import platform.Foundation.NSProcessInfoThermalStateDidChangeNotification
import platform.Foundation.lowPowerModeEnabled
import platform.Foundation.thermalState
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIViewController

/**
 * The app, for the Swift side (ios/app/App.swift): one Compose screen in a view controller.
 * [hideBars] is called with true in full screen, when the status bar and the home indicator should go.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, kotlin.native.runtime.NativeRuntimeApi::class)
fun MainViewController(hideBars: (Boolean) -> Unit): UIViewController {
    val platform = IosPlatform()
    // Liminal (Phase 3.3): the performance recorder of test builds, and its switches, before the first screen
    Perf.init(platform.dataDir.toString())
    platform.hideBars = hideBars
    val state = AppState(platform, Store(platform.dataDir))
    app = state
    // Phase 3.5: back where it was left, unless a link or the CI asks for something else
    Restore.apply(state, bring = shared == null && NSProcessInfo.processInfo.arguments.none { it.toString() == "-open" || it.toString() == "-stress" })
    shared?.let { shared = null; openShared(it) }
    // Control Center and the lock screen: what plays and its buttons
    MediaControls(state).start()
    // downloads that were on their way when the app last closed (made here: nothing else asks for them at start)
    if (platform.canDownload) state.offline
    val center = NSNotificationCenter.defaultCenter
    // written to disk before iOS may end the app; synced when it comes back
    // Settings → Accessibility: motion, transparency and contrast, now and when they change
    fun access() {
        Access.reduceMotion = UIAccessibilityIsReduceMotionEnabled()
        Access.reduceTransparency = UIAccessibilityIsReduceTransparencyEnabled()
        Access.highContrast = UIAccessibilityDarkerSystemColorsEnabled()
    }
    access()
    for (changed in listOf(UIAccessibilityReduceMotionStatusDidChangeNotification, UIAccessibilityReduceTransparencyStatusDidChangeNotification,
        UIAccessibilityDarkerSystemColorsStatusDidChangeNotification))
        center.addObserverForName(changed, null, NSOperationQueue.mainQueue) { _ -> access() }
    center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ ->
        // the microphone never stays open behind the app
        platform.voiceSearch.finish()
        state.store.flush()
        Restore.save(state)
        Energy.away = true
        Perf.mark("background")
        Perf.background()
        // Phase 3.5: nothing playing, so the video's engine can go until the next video
        if (!platform.player.state.value.playing) { Engine.trim(warning = false); releaseSabr(state) }
    }
    center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ ->
        Energy.away = false
        state.sync.refreshSoon()
        Perf.mark("foreground")
    }
    // Liminal 3.4: short of memory: the kept lists and pictures go (the open page and the player stay)
    center.addObserverForName(UIApplicationDidReceiveMemoryWarningNotification, null, NSOperationQueue.mainQueue) { _ ->
        state.onMemoryPressure()
        Engine.trim(warning = true)
        releaseSabr(state)
        // what was just dropped is collected now, not at the collector's next turn
        kotlin.native.runtime.GC.schedule()
        Perf.note("memory warning")
    }
    // Phase 3.5: hot or saving power, work nobody asked for waits
    val heat = {
        Energy.saving = NSProcessInfo.processInfo.thermalState.value >= 2 ||
            NSProcessInfo.processInfo.lowPowerModeEnabled
    }
    heat()
    for (name in listOf(NSProcessInfoThermalStateDidChangeNotification, NSProcessInfoPowerStateDidChangeNotification))
        center.addObserverForName(name, null, NSOperationQueue.mainQueue) { _ -> heat() }
    // Liminal (F-01, F-02, F-05): the built-in, pinned engine and patch only; nothing is fetched or
    // read from the Files folder, at start or when the app comes back
    TubePatch.load()
    // for the simulator check in CI: `-open <video id>` starts on that video
    val args = NSProcessInfo.processInfo.arguments.map { it.toString() }
    args.indexOf("-open").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }?.let { id -> state.watch(Video(id, "", "", "", 0)) }
    // `-stress`: what a person does over and over (another video, full screen on and off), for the CI's screenshots
    if ("-stress" in args) state.scope.launch {
        kotlinx.coroutines.delay(5_000)
        repeat(2) {
            for (id in listOf("jNQXAC9IVRw", "aqz-KE-bpKQ", "dQw4w9WgXcQ")) {
                state.watch(Video(id, "", "", "", 0)); kotlinx.coroutines.delay(12_000)
                state.setFull(true); kotlinx.coroutines.delay(4_000)
                state.setFull(false); kotlinx.coroutines.delay(3_000)
            }
        }
    }
    return ComposeUIViewController(configure = {
        // Phase 3.3, switch P: Compose encodes its GPU work off the main thread (measured, off by default)
        if (Perf.Fix.parallelRendering) parallelRendering = true
    }) {
        PerfCount("recompose root")
        // what is on screen, for the recorder's groups (test builds, while it records)
        if (Perf.recording || Perf.heating) {
            val now = state.current
            val full = state.fullscreen
            LaunchedEffect(now, full) {
                Perf.screen = now::class.simpleName ?: "Screen"
                Perf.fullscreen = full
                Perf.mark("screen " + Perf.screen + if (full) " full" else "")
            }
            LaunchedEffect(Unit) { platform.player.state.collect { Perf.playing = it.playing } }
        }
        val settings by state.store.settings.state.collectAsState()
        // Liminal (S-01): background play and PiP on leave follow Settings
        LaunchedEffect(settings.backgroundPlay, settings.pipOnLeave) { platform.player.setLeave(settings.backgroundPlay, settings.pipOnLeave) }
        // Phase 3.5, edge to edge: the app fills the screen. The pages keep their own text and buttons off the
        // status bar and the home indicator (ui/EdgeToEdge.kt); here only the sides (a phone on its side) and
        // the keyboard are kept clear
        val dark = when (settings.dark) { 1 -> false; 2, 3 -> true; else -> isSystemInDarkTheme() }
        // Liminal 3.4: the page's own colours (ui/Theme.kt), so the strips don't show as bands
        val edge = if (dark) Color(0xFF17161C) else Color(0xFFFBFAF7)
        // an iPad's keyboard reaches Compose only through what has the focus, and a touch focuses nothing:
        // the app holds the focus itself whenever nothing else (a search field) does
        val keys = remember { FocusRequester() }
        var focused by remember { mutableStateOf(false) }
        LaunchedEffect(focused) { if (!focused) runCatching { keys.requestFocus() } }
        Box(
            Modifier.fillMaxSize().background(edge).let {
                if (state.fullscreen) it else it.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).union(WindowInsets.ime))
            }
                .focusRequester(keys).onFocusChanged { focused = it.hasFocus }.focusable().onKeyEvent { keyboard(state, it) }
        ) {
            App(state)
        }
    }.also { platform.root = it }
}

/** the hidden web view goes when neither the video open nor a download is served through it */
private fun releaseSabr(state: AppState) {
    val client = Clients.WEB_SABR.name
    if (state.playback.stream?.client == client || state.offline.pending.isNotEmpty() || Streams.busy) return
    if (Sabr.release()) { Streams.forgetClient(client); Perf.note("sabr web view released") }
}

/**
 * An iPad's keyboard: the player's keys (space, arrows, J/K/L, F, M) where a video is on screen, as on the
 * desktop. Only what a focused search field leaves over
 */
private fun keyboard(state: AppState, e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown || e.isCtrlPressed || e.isMetaPressed || e.isAltPressed) return false
    return when {
        state.current is Screen.Shorts -> state.shortsKeys?.invoke(e.key) ?: false
        state.fullscreen || state.current is Screen.Watch -> playerKey(state, e.key, e.isShiftPressed)
        else -> false
    }
}

private var app: AppState? = null
/** a link shared before the app was there (a cold start), opened once it is */
private var shared: String? = null

/**
 * A YouTube link shared to TubeHaus (the share extension, via tubehaus://open?url=…): a video,
 * playlist or channel opens here, as on Android. Anything else is left alone.
 */
fun openShared(link: String) {
    val state = app ?: run { shared = link; return }
    state.scope.launch {
        val r = runCatching { YouTube.resolve(link) }.getOrNull() ?: return@launch
        when (r.first) {
            "video" -> state.watch(Video(r.second, ""))
            "playlist" -> state.go(Screen.Playlist(r.second))
            "channel" -> state.go(Screen.Channel(r.second))
        }
    }
}

