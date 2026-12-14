package app.tubehaus.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tubehaus.engine.Sys
import app.tubehaus.perf.Perf
import kotlinx.coroutines.delay

/** what the app's memory is made of, as far as it can be told from inside (on demand: it walks the address space) */
private fun memoryNow(): String {
    val images = runCatching {
        coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE).memoryCache?.let { "images ${it.size shr 20}/${it.maxSize shr 20} MB" }
    }.getOrNull().orEmpty()
    return listOf(app.tubehaus.perf.PerfProbe.memory(), images).filter { it.isNotEmpty() }.joinToString(" · ")
}

/** counts a recomposition of the composable it is in, while the performance recorder records (test builds) */
@Composable
internal fun PerfCount(name: String) {
    if (Perf.recording) SideEffect { Perf.count(name) }
}

/**
 * Liminal (Phase 3.3): Settings → About → Performance diagnostics, in test builds only (Perf.available).
 * Record, use the app, come back: the summary is short enough for a screenshot; Export saves the whole
 * JSON through the share sheet. The switches are the changes being measured (Perf.Fix), so the same build
 * gives "before" and "after". English only: a tool for testing, not part of the app's interface.
 */
@Composable
fun PerfPanel(app: AppState, close: () -> Unit) {
    var recording by remember { mutableStateOf(Perf.recording) }
    var heating by remember { mutableStateOf(Perf.heating) }
    var tick by remember { mutableIntStateOf(0) }
    var engineThread by remember { mutableStateOf(Perf.Fix.engineThread) }
    var songBlur by remember { mutableStateOf(Perf.Fix.songBlur) }
    var parallel by remember { mutableStateOf(Perf.Fix.parallelRendering) }
    var playLane by remember { mutableStateOf(Perf.Fix.playLane) }
    var audioOnly by remember { mutableStateOf(Perf.Fix.audioOnly) }
    // the summary on screen is redrawn only while something records, and only every few seconds
    LaunchedEffect(recording, heating) { while (recording || heating) { delay(3000); tick++; recording = Perf.recording; heating = Perf.heating } }
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    CompactDialog(
        onDismissRequest = close,
        title = { Text("Performance diagnostics") },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "Test build only. Nothing is measured until you start it. Record: frames, stalls, CPU, memory, 30 minutes at most, " +
                        "ends when you leave the app. Heat test: temperature, CPU and battery every 20 s for 30 minutes, also with the " +
                        "screen off while sound plays. Snapshot: one reading now, for runs with both off. Nothing leaves the phone unless you export it.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                Row {
                    OutlinedButton(onClick = {
                        if (Perf.recording) Perf.stop() else Perf.start()
                        recording = Perf.recording; heating = Perf.heating
                    }) { Text(if (recording) "Stop" else "Record") }
                    Spacer(Modifier.padding(4.dp))
                    OutlinedButton(onClick = {
                        if (Perf.heating) Perf.stop() else Perf.startHeat()
                        recording = Perf.recording; heating = Perf.heating
                    }) { Text(if (heating) "Stop heat" else "Heat test") }
                    Spacer(Modifier.padding(4.dp))
                    OutlinedButton(onClick = { Perf.reset(); tick++ }) { Text("Clear") }
                }
                OutlinedButton(onClick = { Perf.snapshot(); tick++; app.toast("Snapshot taken") }) { Text("Snapshot") }
                Spacer(Modifier.height(8.dp))
                Toggle("Engine on its own thread", "Fix E. Off: the engine runs on the main thread, as before", engineThread) {
                    engineThread = it; Perf.Fix.engineThread = it; Perf.saveFlags()
                }
                Toggle("Blur behind song covers", "B. Off: plain grey behind a song's cover in lists", songBlur) {
                    songBlur = it; Perf.Fix.songBlur = it; Perf.saveFlags()
                }
                Toggle("Parallel rendering", "P. Compose draws its GPU work off the main thread. Takes effect after closing and reopening Liminal", parallel) {
                    parallel = it; Perf.Fix.parallelRendering = it; Perf.saveFlags()
                }
                Toggle("Own engine for the video", "L. Off: the streams wait behind every other engine call, as before", playLane) {
                    playLane = it; Perf.Fix.playLane = it; Perf.saveFlags()
                }
                Toggle("Sound only with the screen off", "A. Off: the video's list at 480p, as before", audioOnly) {
                    audioOnly = it; Perf.Fix.audioOnly = it; Perf.saveFlags()
                }
                Spacer(Modifier.height(8.dp))
                // memory is walked once per opening, not each second: the summary refreshes on the main thread
                val memory = remember(recording) { memoryNow() }
                val text = remember(tick, recording) { Perf.summary(memory) }
                Text(text, fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp)
            }
        },
        confirmButton = { DialogButton(onClick = close) { Text("Close") } },
        dismissButton = {
            DialogButton(onClick = { clip.setText(androidx.compose.ui.text.AnnotatedString(Perf.summary(memoryNow()))); app.toast("Copied") }) { Text("Copy") }
            DialogButton(onClick = {
                val name = "liminal-perf-" + Sys.nowMs() + ".json"
                app.platform.saveFile(name, "application/json", Perf.json(VERSION, memoryNow()).encodeToByteArray()) { ok -> if (ok) app.toast("Saved") }
            }) { Text("Export") }
        },
    )
}
