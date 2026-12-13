package app.tubehaus.engine

import app.liminal.core.BridgePolicy
import app.liminal.core.ScriptPins
import app.tubehaus.perf.Perf

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import platform.Foundation.NSBundle
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile
import platform.JavaScriptCore.JSContext
import platform.JavaScriptCore.JSValue

/**
 * The YouTube engine lives in JavaScript (ios/engine/engine.js). This runs it in Apple's
 * JavaScriptCore and answers what it asks for: HTTP requests (through Net), and the visitor
 * identity (InnerTube, as on the other platforms).
 *
 * Liminal hardening (Phase 3.1, F-01 F-04 F-05): only the engine.js built into the app is run, and
 * only when its SHA-256 is the audited one pinned in [ScriptPins]. Nothing is downloaded from GitHub
 * and nothing is read from the app's Documents folder (Files), so neither upstream nor a file put
 * there can change what runs. A newer engine reaches the app only in a new, reviewed build (later:
 * the Liminal-signed channel, common/core UpdateChannel, not active in this build).
 *
 * The engine has no native objects in its context: it can only queue requests that [answer]
 * handles, and every HTTP request is checked by [BridgePolicy] first (F-03).
 */
object Engine {
    /**
     * One JavaScript context with its own thread. A context runs one thing at a time, so whatever else
     * the app asks YouTube (watch pages, comments, dozens of channel pages for their pictures) stood
     * between a tap and the video's streams. Phase 3.5: the streams have a lane of their own.
     */
    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private class Lane(name: String) {
        val lock = Mutex()
        var ctx: JSContext? = null
        var nextCall = 0
        /** calls inside this context now: it is only dropped with none ([trim]) */
        val running = kotlin.concurrent.AtomicInt(0)
        val thread by lazy { kotlinx.coroutines.newSingleThreadContext(name) }
    }

    /** everything but the streams (and the streams too while [Perf.Fix.playLane] is off) */
    private val browse = Lane("liminal-engine")
    /** only "stream": what the player waits for */
    private val play = Lane("liminal-engine-play")

    /** the engine in use, for Settings: its version and where it came from */
    var version = 0
        private set
    var source = ""
        private set

    private fun read(path: String): String? = NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null)
    private fun versionOf(src: String?): Int = src?.let { Regex("var ENGINE_VERSION = (\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: -1

    /** a JavaScript context with [src] loaded, or null when it doesn't load or isn't an engine */
    private fun start(src: String): JSContext? {
        val c = JSContext()
        c.evaluateScript(src)
        if (c.exception != null) return null
        val ok = c.evaluateScript("typeof OPS === 'object' && typeof __run === 'function'")?.toBool() == true
        return c.takeIf { ok && c.exception == null }
    }

    /** the built-in engine, run only when it is byte for byte the pinned, audited file */
    private fun load(): JSContext {
        val src = NSBundle.mainBundle.pathForResource(ScriptPins.ENGINE_FILE, "js")?.let(::read)
            ?: throw YtError("The YouTube engine is missing", YtError.Kind.OTHER)
        if (!ScriptPins.matches(src.encodeToByteArray(), ScriptPins.ENGINE_SHA256))
            throw YtError("The YouTube engine failed its integrity check", YtError.Kind.OTHER)
        val c = start(src) ?: throw YtError("The YouTube engine didn't start", YtError.Kind.OTHER)
        version = versionOf(src); source = "built-in"
        return c
    }

    private fun JSContext.run(js: String): String? {
        exception = null
        val v: JSValue? = evaluateScript(js)
        exception?.let { e -> throw YtError("Engine: " + (e.toObject()?.toString() ?: "error"), YtError.Kind.OTHER) }
        return v?.toObject() as? String
    }

    private fun env() = buildJsonObject {
        put("hl", InnerTube.hl)
        put("gl", InnerTube.gl)
        put("players", buildJsonArray {
            for (c in Clients.PLAYERS) add(buildJsonObject {
                put("name", c.name); put("version", c.version); put("id", c.id); put("userAgent", c.userAgent)
                putJsonObject("extra") {
                    for ((k, v) in c.extra) when (v) {
                        is Int -> put(k, v)
                        else -> put(k, v.toString())
                    }
                }
            })
        })
    }.toString()

    /** runs [op] of engine.js with [args] and returns what it gives back */
    suspend fun call(op: String, args: JsonArray): JsonElement = Perf.timed("engine.$op") {
        Perf.count("engine call")
        val lane = if (op == "stream" && Perf.Fix.playLane) play else browse
        // Phase 3.3: off the main thread. JavaScriptCore inside an app has no JIT, so engine.js runs
        // interpreted; with the JSON of each answer that is tens of milliseconds a call.
        // NonCancellable: one call's loop also answers requests other calls queued (__drain takes them all),
        // so a caller that went away midway (a card scrolled off) left those calls waiting until they
        // timed out, and its own result stayed in the context for good. The caller is still cancelled after.
        val on = if (Perf.Fix.engineThread) lane.thread + kotlinx.coroutines.NonCancellable else kotlinx.coroutines.NonCancellable
        kotlinx.coroutines.withContext(on) {
            lane.running.incrementAndGet()
            try { callHere(lane, op, args) } finally { lane.running.decrementAndGet() }
        }
    }

    /**
     * Gives memory back: drops the contexts nobody is in; the next call loads the engine again. Short of
     * memory ([warning]): both. Just gone to the background: only the video's, and not while it holds the
     * prepared player script of the TV path, which takes seconds to make again.
     */
    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class, kotlin.native.runtime.NativeRuntimeApi::class)
    fun trim(warning: Boolean) {
        for (lane in if (warning) listOf(browse, play) else listOf(play)) {
            if (lane.ctx == null) continue
            kotlinx.coroutines.GlobalScope.launch(lane.thread) {
                val dropped = lane.lock.withLock {
                    val c = lane.ctx
                    if (c == null || lane.running.value != 0 || (!warning && c.evaluateScript("!!__cipher.pre")?.toBool() == true)) false
                    else { lane.ctx = null; true }
                }
                // the context is freed with its Kotlin wrapper: collect now rather than some time later
                if (dropped) kotlin.native.runtime.GC.collect()
            }
        }
    }

    private suspend fun callHere(lane: Lane, op: String, args: JsonArray): JsonElement {
        val id = lane.lock.withLock {
            val c = Perf.span("engine.load") { lane.ctx ?: load().also { lane.ctx = it } }
            val n = ++lane.nextCall
            // strings go in as JSON string literals (valid JavaScript), so nothing crosses the bridge but text
            Perf.span("engine.js") { c.run("__run($n, ${JsonPrimitive(op)}, ${JsonPrimitive(args.toString())}, ${JsonPrimitive(env())})") }
            n
        }
        var idle = 0
        while (true) {
            Perf.count("engine poll")
            val (done, reqs) = lane.lock.withLock {
                val c = lane.ctx ?: throw YtError("The YouTube engine was reloaded", YtError.Kind.OTHER)
                val t = Perf.span("engine.js") { c.run("__take($id)") ?: "{}" }
                val d = Perf.span("engine.parse") { parse(t) }
                if (d.at("state").str != "pending") d to JsonArray(emptyList())
                else null to Perf.span("engine.js") { (parse(c.run("__drain()") ?: "[]") as? JsonArray ?: JsonArray(emptyList())) }
            }
            if (done != null) return finish(done)
            if (reqs.isEmpty()) {
                // nothing asked: the engine is between steps (or stuck); look again shortly
                if (++idle > 420) throw YtError("The YouTube engine didn't answer", YtError.Kind.OTHER)
                delay(if (idle <= 20) 5 else if (idle <= 200) 20 else 50)
                continue
            }
            idle = 0
            val answers = coroutineScope { reqs.map { r -> async { r.at("rid").str to answer(r) } }.awaitAll() }
            lane.lock.withLock {
                val c = lane.ctx ?: return@withLock
                Perf.span("engine.js") { for ((rid, a) in answers) c.run("__reply($rid, ${JsonPrimitive(a)})") }
            }
        }
    }

    private fun finish(d: JsonElement): JsonElement {
        if (d.at("state").str == "ok") return d.at("value") ?: JsonPrimitive(null as String?)
        val msg = d.at("message").str ?: "YouTube engine error"
        val kind = runCatching { YtError.Kind.valueOf(d.at("kind").str ?: "OTHER") }.getOrDefault(YtError.Kind.OTHER)
        val code = d.at("code").int ?: 0
        if (kind == YtError.Kind.NETWORK && code > 0) throw HttpError(code, msg)
        if (kind == YtError.Kind.NETWORK) throw okio.IOException(msg)
        throw YtError(msg, kind)
    }

    /** the last part of an address, without its query: what the recorder names a request by */
    private fun endpoint(url: String): String = url.substringBefore('?').substringAfterLast('/').take(24)

    /** what the app does for one thing the engine asks for; the answer as JSON */
    private suspend fun answer(r: JsonElement): String = when (r.at("kind").str) {
        "visitor" -> buildJsonObject { put("value", InnerTube.visitor()) }.toString()
        "reroll" -> buildJsonObject { put("value", InnerTube.reroll()) }.toString()
        // the TV path waits out the start ad YouTube placed before its links play (engine 10)
        "sleep" -> { kotlinx.coroutines.delay((r.at("ms").long ?: 0L).coerceIn(0L, 10_000L)); "{}" }
        "http" -> try {
            val headers = r.at("headers").obj?.mapValues { (_, v) -> v.str ?: "" } ?: emptyMap()
            when (val v = BridgePolicy.check(r.at("method").str ?: "GET", r.at("url").str ?: "", headers, r.at("body").str)) {
                is BridgePolicy.Verdict.Deny -> {
                    Diag.note("engine", "request refused: " + v.reason)
                    buildJsonObject { put("error", "refused by Liminal: " + v.reason) }.toString()
                }
                is BridgePolicy.Verdict.Allow -> {
                    val send: suspend () -> Pair<Int, String> = { Perf.timed("http " + endpoint(v.url)) { Net.engineRequest(v.method, v.url, v.headers, r.at("body").str) } }
                    // YouTube's own API: wait and retry when it says "too many requests" (Backoff)
                    val (status, body) = if (v.url.startsWith("https://www.youtube.com/youtubei/")) Backoff.retryStatus(send) else send()
                    buildJsonObject { put("status", status); put("body", body) }.toString()
                }
            }
        } catch (e: Exception) {
            buildJsonObject { put("error", e.message ?: "network error") }.toString()
        }
        else -> buildJsonObject { put("error", "unknown request") }.toString()
    }

    /** the version of the engine in use: the built-in, pinned one (there is no other) */
    fun inUse(): Int = if (version > 0) version else ScriptPins.ENGINE_VERSION
}
