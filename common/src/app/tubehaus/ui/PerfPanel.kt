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
    var tick by remember { mutableIntStateOf(0) }
    var engineThread by remember { mutableStateOf(Perf.Fix.engineThread) }
    var songBlur by remember { mutableStateOf(Perf.Fix.songBlur) }
    var parallel by remember { mutableStateOf(Perf.Fix.parallelRendering) }
    LaunchedEffect(recording) { while (recording) { delay(1000); tick++ } }
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Performance diagnostics") },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "Test build only. Measures this iPhone: frame times, main-thread stalls, CPU, memory, heat, GC. " +
                        "Nothing leaves the phone unless you export it.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                Row {
                    OutlinedButton(onClick = {
                        if (Perf.recording) Perf.stop() else Perf.start()
                        recording = Perf.recording
                    }) { Text(if (recording) "Stop" else "Record") }
                    Spacer(Modifier.padding(4.dp))
                    OutlinedButton(onClick = { Perf.reset(); tick++ }) { Text("Clear") }
                }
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
                Spacer(Modifier.height(8.dp))
                val text = remember(tick, recording) { Perf.summary() }
                Text(text, fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp)
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Close") } },
        dismissButton = {
            Row {
                TextButton(onClick = { clip.setText(androidx.compose.ui.text.AnnotatedString(Perf.summary())); app.toast("Copied") }) { Text("Copy") }
                TextButton(onClick = {
                    val name = "liminal-perf-" + Sys.nowMs() + ".json"
                    app.platform.saveFile(name, "application/json", Perf.json(VERSION).encodeToByteArray()) { ok -> if (ok) app.toast("Saved") }
                }) { Text("Export") }
            }
        },
    )
}
