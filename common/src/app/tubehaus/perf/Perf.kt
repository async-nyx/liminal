package app.tubehaus.perf

import app.tubehaus.engine.Sys
import app.tubehaus.engine.SysLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import kotlin.concurrent.Volatile
import kotlin.math.roundToInt
import kotlin.time.TimeSource

/**
 * Liminal (Phase 3.3): the performance recorder of test builds. It measures on the phone itself, since
 * there is no Mac (Instruments) to measure with:
 *
 * - every frame's time, from a display link on the main thread (PerfProbe): a frame over 1.5 times its
 *   budget (16.7 ms on an iPhone 14) is a hitch;
 * - stalls: the main thread not answering a ping for 50 ms or more, with what it was doing ([span]);
 * - once a second: CPU (all threads), memory (phys_footprint, what iOS counts), thermal state, battery,
 *   Kotlin/Native GC pauses;
 * - how often chosen code runs ([span], [count]).
 *
 * Results are grouped by what is on screen, whether a video plays and the switches in [Fix], so the
 * same build measures before and after each change. Nothing is sent anywhere: the summary and the JSON
 * export stay on the phone until the owner shares them. Only builds made with LiminalDiagnostics = YES
 * (Info.plist; the CI's "diagnostics" input) show it ([available]); a normal build never starts it.
 */
object Perf {
    /** this is a test build with the recorder (read once at start, PerfProbe.diagnosticsBuild) */
    @Volatile var available = false
        private set
    @Volatile var recording = false
    /** a heat test is on: the temperature log alone, no frame recording */
    @Volatile var heating = false
        private set

    /** what is on screen (AppState.current), and whether a video plays: set by the app while recording */
    @Volatile var screen = "Start"
    @Volatile var playing = false
    @Volatile var fullscreen = false

    /**
     * The changes Phase 3.3 measures, each one switchable at run time so the same IPA gives the "before"
     * and the "after". A normal build always uses the defaults.
     */
    object Fix {
        /** the YouTube engine (JavaScriptCore, JSON) on a thread of its own instead of the main thread */
        @Volatile var engineThread = true
        /** the blurred copy behind a song's square cover in lists (off: plain grey, as on weak TVs) */
        @Volatile var songBlur = true
        /** Compose Multiplatform's parallel rendering (encodes the GPU work off the main thread); next start */
        @Volatile var parallelRendering = false
        /** Phase 3.5: a video's streams in a JavaScript context of their own, not behind every other engine call */
        @Volatile var playLane = true
        /** A: with the screen off, play the sound's own list instead of the video's at 480p */
        @Volatile var audioOnly = true

        fun signature(): String = (if (engineThread) "E+" else "E-") + (if (songBlur) "B+" else "B-") + (if (parallelRendering) "P+" else "P-") +
            (if (playLane) "L+" else "L-") + (if (audioOnly) "A+" else "A-")
    }

    private val lock = SysLock()
    private val clock = TimeSource.Monotonic.markNow()
    /** nanoseconds since the app started (monotonic, any thread) */
    fun nanos(): Long = clock.elapsedNow().inWholeNanoseconds

    private var flagsFile: Path? = null
    private var startedAt = 0L
    private var device = ""

    // ---------------------------------------------------------------- setting up

    /** at start, before the first screen: whether this build has the recorder, and the saved switches */
    fun init(dataDir: String) {
        available = PerfProbe.diagnosticsBuild()
        if (!available) return
        val f = "$dataDir/perf-flags.txt".toPath()
        flagsFile = f
        val log = "$dataDir/perf-vitals.txt".toPath()
        vitalsFile = log
        runCatching {
            if (FileSystem.SYSTEM.exists(log)) {
                vitals.addAll(FileSystem.SYSTEM.read(log) { readUtf8() }.lines().takeLast(150))
            }
        }
        runCatching {
            if (FileSystem.SYSTEM.exists(f)) FileSystem.SYSTEM.read(f) { readUtf8() }.lines().forEach { line ->
                val (k, v) = line.split('=').let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) == "1") }
                when (k) {
                    "engineThread" -> Fix.engineThread = v
                    "songBlur" -> Fix.songBlur = v
                    "parallelRendering" -> Fix.parallelRendering = v
                    "playLane" -> Fix.playLane = v
                    "audioOnly" -> Fix.audioOnly = v
                }
            }
        }
    }

    fun saveFlags() {
        val f = flagsFile ?: return
        runCatching {
            f.parent?.let { FileSystem.SYSTEM.createDirectories(it) }
            FileSystem.SYSTEM.write(f) {
                writeUtf8("engineThread=${b(Fix.engineThread)}\nsongBlur=${b(Fix.songBlur)}\nparallelRendering=${b(Fix.parallelRendering)}\nplayLane=${b(Fix.playLane)}\naudioOnly=${b(Fix.audioOnly)}\n")
            }
        }
        mark("switches " + Fix.signature())
    }

    private fun b(v: Boolean) = if (v) "1" else "0"

    // Nothing is measured until one of these is asked for from the panel; both end by themselves (PerfProbe).

    /** frame times and stalls, with CPU and memory; ends after 30 minutes or when the app leaves the screen */
    fun start() {
        if (!available || recording) return
        stop()
        lock.run { if (startedAt == 0L) startedAt = nanos() }
        device = PerfProbe.device()
        recording = true
        PerfProbe.start(heatOnly = false)
        mark("recording on " + Fix.signature())
    }

    /** the temperature log alone, a reading every 20 s for 30 minutes, also while sound plays in the background */
    fun startHeat() {
        if (!available || heating) return
        stop()
        lock.run { if (startedAt == 0L) startedAt = nanos() }
        device = PerfProbe.device()
        heating = true
        PerfProbe.start(heatOnly = true)
        vital("— heat test started " + Fix.signature() + " —")
    }

    fun stop() {
        if (!recording && !heating) return
        mark("recording off")
        recording = false
        heating = false
        PerfProbe.stop()
        flushVitals()
    }

    /** what the player says about itself now (set by the iOS player), for [snapshot] */
    var player: (() -> String)? = null
    /** the last times only the sound was played: what was fetched for it */
    private val soundRuns = ArrayDeque<String>()

    fun soundRun(what: String) {
        if (!available) return
        lock.run { soundRuns.addLast(what); while (soundRuns.size > 3) soundRuns.removeFirst() }
        note(what)
    }

    /**
     * One reading into the temperature log when asked for, recording or not, so a run measured with the
     * recorder off (battery, idle) still has its start and end: memory, processor time and wakeups since the
     * app started, battery, heat, and what the player has fetched. No timer.
     */
    fun snapshot() {
        if (!available) return
        val device = PerfProbe.snapshot()
        val now = player?.invoke().orEmpty()
        lock.run {
            val sound = soundRuns.joinToString("") { " | $it" }
            vitals.addLast("SNAPSHOT at ${Sys.nowMs() / 1000} · $device" + (if (now.isEmpty()) "" else " | now: $now") + sound)
            while (vitals.size > 180) vitals.removeFirst()
            unsaved++
        }
        flushVitals()
    }

    /** the app left the screen: a frame recording has nothing left to see, a heat test goes on */
    fun background() {
        if (recording) stop() else flushVitals()
    }

    fun reset() = lock.run {
        groups.clear(); spans.clear(); counters.clear(); events.clear(); opens.clear(); worst.clear(); notes.clear(); vitals.clear(); costNs = 0L; unsaved = 1
        startedAt = if (recording || heating) nanos() else 0L
    }

    // ---------------------------------------------------------------- the temperature log

    private val vitals = ArrayDeque<String>()
    private var vitalsFile: Path? = null
    private var unsaved = 0
    /** time the recorder itself has spent, so its own weight shows in what it reports */
    private var costNs = 0L

    fun cost(ns: Long) { lock.run { costNs += ns } }

    /** one reading of the temperature log; written out every couple of minutes and when recording ends */
    fun vital(line: String) {
        if (!recording && !heating) return
        lock.run {
            vitals.addLast("${(nanos() / 1_000_000_000L)}s $line")
            while (vitals.size > 180) vitals.removeFirst()
            unsaved++
        }
        if (unsaved >= 6) flushVitals()
    }

    fun flushVitals() {
        if (unsaved == 0) return
        val f = vitalsFile ?: return
        val text = lock.run { unsaved = 0; vitals.joinToString("\n") }
        runCatching { FileSystem.SYSTEM.write(f) { writeUtf8(text) } }
    }

    // ---------------------------------------------------------------- what is recorded

    private const val BUCKETS = 201          // frame time in whole ms, 0..199, and 200+

    private class Group {
        val hist = IntArray(BUCKETS)
        var frames = 0L
        var hitches = 0L                     // over 1.5 x the frame's budget
        var long = 0L                        // 50 ms or more (3+ frames lost)
        var lostFrames = 0L                  // frames that should have been drawn but weren't
        var frameMsSum = 0.0
        var stalls = 0; var stallMsSum = 0.0; var stallMax = 0.0
        var seconds = 0; var cpuSum = 0.0; var cpuMax = 0.0
        var memMax = 0.0; var memSum = 0.0
        var thermalMax = 0
        var gcPauses = 0; var gcPauseSum = 0.0; var gcPauseMax = 0.0
        /** the memory by owner at the largest footprint sampled in this group */
        var peakMb = 0.0; var peak = ""
    }

    private class SpanStat {
        var n = 0L; var totalUs = 0L; var maxUs = 0L
        var mainN = 0L; var mainUs = 0L; var mainMaxUs = 0L; var mainOver16 = 0L
    }

    private val groups = LinkedHashMap<String, Group>()
    private val spans = HashMap<String, SpanStat>()
    private val counters = HashMap<String, Long>()
    private val events = ArrayDeque<JsonObject>()
    private const val KEEP_EVENTS = 4000

    /** one video being opened: milliseconds from the tap to each step */
    private class Open(val id: String, val at: Long, val tag: String) { val steps = LinkedHashMap<String, Long>() }
    private val opens = ArrayDeque<Open>()
    private const val KEEP_OPENS = 8
    /** the longest main-thread stalls: how long, when, on what screen, doing what */
    private val worst = ArrayList<Pair<Double, String>>()
    /** short facts from elsewhere (the player's access log, a download's speed) */
    private val notes = ArrayDeque<String>()
    /** the sheet between the video page and the mini player is moving (WatchSheet) */
    @Volatile var sheetMoving = false
    @Volatile private var openingSince = -1L

    /** a tap asked for [id] */
    fun openStart(id: String) {
        if (!recording) return
        lock.run {
            val now = nanos()
            openingSince = now
            opens.addLast(Open(id, now, tag()))
            while (opens.size > KEEP_OPENS) opens.removeFirst()
        }
    }

    /** [step] of opening [id] is done (the first time only) */
    fun openStep(id: String, step: String) {
        if (!recording) return
        lock.run {
            val o = opens.lastOrNull { it.id == id } ?: return@run
            if (step in o.steps) return@run
            val ms = (nanos() - o.at) / 1_000_000L
            o.steps[step] = ms
            if (step == "picture") openingSince = -1L
            event(buildJsonObject { put("t", t()); put("open", step); put("ms", ms) })
        }
    }

    fun note(what: String) {
        if (!recording) return
        lock.run {
            notes.addLast(what)
            while (notes.size > 12) notes.removeFirst()
            event(buildJsonObject { put("t", t()); put("note", what) })
        }
    }

    /** the group now: what is on screen, playing or not, full screen, the switches */
    private fun tag(): String = screen + (if (fullscreen) "+full" else "") + (if (playing) "+play" else "") +
        // the moments the user feels: a video on its way (15 s at most), the sheet moving
        (if (openingSince >= 0 && nanos() - openingSince < 15_000_000_000L) "+open" else "") + (if (sheetMoving) "+sheet" else "") +
        " " + Fix.signature()

    private fun group(): Group = groups.getOrPut(tag()) { Group() }

    private fun event(o: JsonObject) {
        events.addLast(o)
        while (events.size > KEEP_EVENTS) events.removeFirst()
    }

    private fun t(): Double = ((nanos() - startedAt) / 1_000_000L) / 1000.0

    /** a note in the timeline (a screen opened, a switch changed) */
    fun mark(what: String) {
        if (!available) return
        lock.run { event(buildJsonObject { put("t", t()); put("mark", what); put("tag", tag()) }) }
    }

    /** one frame of the display link: [ms] since the last one, [budgetMs] the screen's frame time */
    fun frame(ms: Double, budgetMs: Double) {
        if (!recording || ms <= 0.0) return
        val t0 = nanos()
        // a frame 50 ms late is the main thread held: noted with the longest work it did since the one before
        val held = longest
        longest = null; longestUs = 0L
        if (ms >= 50.0) stall(ms, held)
        lock.run {
            // the first frame after a tap: how long the app took to answer it on screen
            opens.lastOrNull()?.takeIf { "frame" !in it.steps }?.let { it.steps["frame"] = (nanos() - it.at) / 1_000_000L }
            val g = group()
            g.frames++
            g.frameMsSum += ms
            g.hist[ms.toInt().coerceIn(0, BUCKETS - 1)]++
            val budget = if (budgetMs in 4.0..50.0) budgetMs else 16.667
            if (ms > budget * 1.5) {
                g.hitches++
                g.lostFrames += (ms / budget).roundToInt() - 1
            }
            if (ms >= 50.0) {
                g.long++
                event(buildJsonObject { put("t", t()); put("frame", r1(ms)); put("tag", tag()); held?.let { put("in", it) } })
            }
            costNs += nanos() - t0
        }
    }

    private var longest: String? = null
    private var longestUs = 0L

    /** the main thread didn't answer for [ms]; [during]: the span it was in most of that time */
    fun stall(ms: Double, during: String?) {
        if (!recording) return
        lock.run {
            val g = group()
            g.stalls++; g.stallMsSum += ms; if (ms > g.stallMax) g.stallMax = ms
            worst.add(ms to "${r1(ms)} ms at ${t()} s [${tag()}] ${during ?: ""}")
            worst.sortByDescending { it.first }
            while (worst.size > 5) worst.removeAt(worst.size - 1)
            event(buildJsonObject { put("t", t()); put("stall", r1(ms)); put("tag", tag()); if (during != null) put("in", during) })
        }
    }

    /** every [seconds] of a recording: [cpu] % of one core (all threads), [memMb] phys_footprint, [thermal] 0 nominal .. 3 critical */
    fun sample(cpu: Double, memMb: Double, thermal: Int, battery: Double, gcPausesMs: List<Double>, seconds: Int) {
        if (!recording) return
        lock.run {
            val g = group()
            g.seconds += seconds; g.cpuSum += cpu * seconds; if (cpu > g.cpuMax) g.cpuMax = cpu
            g.memSum += memMb; if (memMb > g.memMax) g.memMax = memMb
            if (thermal > g.thermalMax) g.thermalMax = thermal
            for (p in gcPausesMs) { g.gcPauses++; g.gcPauseSum += p; if (p > g.gcPauseMax) g.gcPauseMax = p }
            val c = counters.toMap()
            event(buildJsonObject {
                put("t", t()); put("tag", tag()); put("cpu", r1(cpu)); put("mem", r1(memMb)); put("thermal", thermal)
                if (battery >= 0) put("battery", r1(battery * 100))
                if (gcPausesMs.isNotEmpty()) putJsonArray("gc") { gcPausesMs.forEach { add(kotlinx.serialization.json.JsonPrimitive(r1(it))) } }
                putJsonObject("counts") { c.forEach { (k, v) -> put(k, v) } }
            })
        }
    }

    /** every 10 s, off the main thread: what the footprint is made of */
    fun memorySample(footprintMb: Double, owners: String) {
        if (!recording) return
        lock.run {
            val g = group()
            if (footprintMb > g.peakMb) { g.peakMb = footprintMb; g.peak = owners }
            event(buildJsonObject { put("t", t()); put("tag", tag()); put("owners", owners) })
        }
    }

    /** the span the main thread is in now (for stalls); only spans run on the main thread set it */
    @Volatile var mainSpan: String? = null
        private set

    @PublishedApi internal fun enterMain(name: String): String? { val prev = mainSpan; mainSpan = name; return prev }
    @PublishedApi internal fun leaveMain(prev: String?) { mainSpan = prev }

    @PublishedApi internal fun endSpan(name: String, us: Long, main: Boolean) = lock.run {
        val s = spans.getOrPut(name) { SpanStat() }
        s.n++; s.totalUs += us; if (us > s.maxUs) s.maxUs = us
        if (main) {
            if (us > longestUs) { longestUs = us; longest = name }
            s.mainN++; s.mainUs += us; if (us > s.mainMaxUs) s.mainMaxUs = us
            if (us > 16_667) {
                s.mainOver16++
                event(buildJsonObject { put("t", t()); put("span", name); put("ms", r1(us / 1000.0)); put("main", true); put("tag", tag()) })
            }
        }
    }

    /** times [block], noting whether it ran on the main thread (where it delays frames) */
    inline fun <T> span(name: String, block: () -> T): T {
        if (!recording) return block()
        val main = PerfProbe.isMain()
        val prev = if (main) enterMain(name) else null
        val start = nanos()
        try {
            return block()
        } finally {
            endSpan(name, (nanos() - start) / 1000, main)
            if (main) leaveMain(prev)
        }
    }

    /** times a suspending piece of work from start to end (waiting included): how long it took, not where */
    suspend inline fun <T> timed(name: String, crossinline block: suspend () -> T): T {
        if (!recording) return block()
        val start = nanos()
        try {
            return block()
        } finally {
            endSpan("$name (wall)", (nanos() - start) / 1000, false)
        }
    }

    /** counts one more of [name] (a recomposition, a request) */
    fun count(name: String) {
        if (!recording) return
        lock.run { counters[name] = (counters[name] ?: 0L) + 1 }
    }

    // ---------------------------------------------------------------- results

    private fun r1(v: Double) = (v * 10).roundToInt() / 10.0

    private fun pct(h: IntArray, n: Long, p: Double): Int {
        if (n == 0L) return 0
        val want = (n * p).toLong().coerceAtLeast(1)
        var seen = 0L
        for (i in h.indices) { seen += h[i]; if (seen >= want) return i }
        return BUCKETS - 1
    }

    /** the summary, short enough for a screenshot: one block per group, then the spans that cost the most */
    fun summary(memory: String = ""): String = lock.run {
        val sb = StringBuilder()
        sb.append("Liminal perf · ").append(device).append(" · ").append(if (recording) "recording" else "stopped")
            .append(" · ").append(r1(t())).append(" s\n")
        sb.append("frame ms p50/p95/p99 · hitch% · lost · ≥50ms · stalls n/max · cpu avg/max · mem max · gc n/max\n")
        for ((k, g) in groups) {
            if (g.frames == 0L && g.seconds == 0) continue
            val hitchPct = if (g.frames > 0) g.hitches * 100.0 / g.frames else 0.0
            sb.append("\n[").append(k).append("] ").append(g.frames).append(" fr / ").append(g.seconds).append(" s\n")
            sb.append("  ").append(pct(g.hist, g.frames, 0.5)).append('/').append(pct(g.hist, g.frames, 0.95)).append('/')
                .append(pct(g.hist, g.frames, 0.99)).append(" ms · ").append(r1(hitchPct)).append("% · ").append(g.lostFrames)
                .append(" · ").append(g.long).append('\n')
            sb.append("  stalls ").append(g.stalls).append('/').append(r1(g.stallMax)).append(" ms · cpu ")
                .append(if (g.seconds > 0) r1(g.cpuSum / g.seconds) else 0.0).append('/').append(r1(g.cpuMax))
                .append("% · mem ").append(r1(g.memMax)).append(" MB · gc ").append(g.gcPauses).append('/').append(r1(g.gcPauseMax))
                .append(" ms · thermal ").append(g.thermalMax).append('\n')
            if (g.peak.isNotEmpty()) sb.append("  at peak: ").append(g.peak).append('\n')
        }
        if (memory.isNotEmpty()) sb.append("\nmemory now: ").append(memory).append('\n')
        if (costNs > 0 && t() > 0) sb.append("\nthe recorder's own time: ").append(r1(costNs / 1_000_000.0)).append(" ms in ").append(r1(t())).append(" s\n")
        if (vitals.isNotEmpty()) {
            sb.append("\ntemperature log and snapshots (newest last):\n")
            vitals.toList().takeLast(30).forEach { sb.append("  ").append(it).append('\n') }
        }
        if (opens.isNotEmpty()) {
            sb.append("\nopening a video, ms after the tap:\n")
            for (o in opens) {
                sb.append("  ").append(o.id.take(4)).append(':')
                o.steps.entries.sortedBy { it.value }.forEach { (k, v) -> sb.append(' ').append(k).append(' ').append(v) }
                sb.append('\n')
            }
        }
        if (worst.isNotEmpty()) { sb.append("\nlongest stalls:\n"); worst.forEach { sb.append("  ").append(it.second).append('\n') } }
        if (notes.isNotEmpty()) { sb.append("\nnotes:\n"); notes.forEach { sb.append("  ").append(it).append('\n') } }
        val top = spans.entries.filter { it.value.mainUs > 0 }.sortedByDescending { it.value.mainUs }.take(8)
        if (top.isNotEmpty()) {
            sb.append("\nmain thread: span n · total ms · max ms · >16ms\n")
            for ((name, s) in top) sb.append("  ").append(name).append(' ').append(s.mainN).append(" · ").append(r1(s.mainUs / 1000.0))
                .append(" · ").append(r1(s.mainMaxUs / 1000.0)).append(" · ").append(s.mainOver16).append('\n')
        }
        val off = spans.entries.filter { it.value.mainUs == 0L }.sortedByDescending { it.value.totalUs }.take(12)
        if (off.isNotEmpty()) {
            sb.append("\nother threads / wall: span n · avg ms · max ms\n")
            for ((name, s) in off) sb.append("  ").append(name).append(' ').append(s.n).append(" · ")
                .append(r1(s.totalUs / 1000.0 / s.n.coerceAtLeast(1))).append(" · ").append(r1(s.maxUs / 1000.0)).append('\n')
        }
        if (counters.isNotEmpty()) {
            sb.append("\ncounts: ")
            counters.entries.sortedByDescending { it.value }.take(8).forEach { (k, v) -> sb.append(k).append('=').append(v).append("  ") }
            sb.append('\n')
        }
        sb.toString()
    }

    /** everything, for the export: the groups with their frame-time histograms, the spans, the timeline */
    fun json(version: String, memory: String = ""): String = lock.run {
        buildJsonObject {
            put("app", "Liminal"); put("version", version); put("device", device); put("seconds", r1(t()))
            put("switches", Fix.signature())
            put("memoryNow", memory)
            put("metricKit", buildJsonArray { PerfProbe.system().forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            put("vitals", buildJsonArray { vitals.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            put("opens", buildJsonArray {
                opens.forEach { o -> add(buildJsonObject { put("id", o.id); put("tag", o.tag); o.steps.forEach { (k, v) -> put(k, v) } }) }
            })
            put("notes", buildJsonArray { notes.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            putJsonObject("groups") {
                for ((k, g) in groups) putJsonObject(k) {
                    put("frames", g.frames); put("hitches", g.hitches); put("lostFrames", g.lostFrames); put("over50ms", g.long)
                    put("p50", pct(g.hist, g.frames, 0.5)); put("p95", pct(g.hist, g.frames, 0.95)); put("p99", pct(g.hist, g.frames, 0.99))
                    put("meanMs", if (g.frames > 0) r1(g.frameMsSum / g.frames) else 0.0)
                    put("stalls", g.stalls); put("stallMsSum", r1(g.stallMsSum)); put("stallMax", r1(g.stallMax))
                    put("seconds", g.seconds); put("cpuAvg", if (g.seconds > 0) r1(g.cpuSum / g.seconds) else 0.0); put("cpuMax", r1(g.cpuMax))
                    put("memAvg", if (g.seconds > 0) r1(g.memSum / g.seconds) else 0.0); put("memMax", r1(g.memMax)); put("thermalMax", g.thermalMax)
                    put("peakOwners", g.peak)
                    put("gcPauses", g.gcPauses); put("gcPauseSum", r1(g.gcPauseSum)); put("gcPauseMax", r1(g.gcPauseMax))
                    putJsonArray("hist") { g.hist.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
                }
            }
            putJsonObject("spans") {
                for ((k, s) in spans) putJsonObject(k) {
                    put("n", s.n); put("totalMs", r1(s.totalUs / 1000.0)); put("maxMs", r1(s.maxUs / 1000.0))
                    put("mainN", s.mainN); put("mainMs", r1(s.mainUs / 1000.0)); put("mainMaxMs", r1(s.mainMaxUs / 1000.0)); put("mainOver16", s.mainOver16)
                }
            }
            putJsonObject("counts") { counters.forEach { (k, v) -> put(k, v) } }
            put("events", buildJsonArray { events.forEach { add(it) } })
        }.toString()
    }
}
