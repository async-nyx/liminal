package app.tubehaus.ui

import app.tubehaus.perf.Perf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.liminal.core.DownloadResume
import app.tubehaus.data.JsonFile
import kotlinx.serialization.Serializable
import app.tubehaus.engine.Net
import app.tubehaus.engine.ServerVideo
import app.tubehaus.engine.Stream
import app.tubehaus.engine.Sys
import app.tubehaus.engine.Video
import app.tubehaus.engine.YouTube
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import platform.AVFoundation.AVAssetDownloadDelegateProtocol
import platform.AVFoundation.AVAssetDownloadTask
import platform.AVFoundation.AVAssetDownloadTaskMinimumRequiredMediaBitrateKey
import platform.AVFoundation.AVAssetDownloadURLSession
import platform.AVFoundation.AVURLAsset
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeRange
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskStateRunning
import platform.Foundation.NSURLSessionTaskStateSuspended
import platform.Foundation.NSValue
import platform.AVFoundation.CMTimeRangeValue
import platform.darwin.NSObject

/** a download on its way, kept on the device so it goes on after the app is closed */
@Serializable
data class Pending(
    val id: String, val title: String, val author: String, val channelId: String, val lengthSec: Int, val maxHeight: Int, val tries: Int = 1,
    /** what iOS had already saved when the download stopped (relative to the app's home folder) */
    val partial: String? = null,
    /** for going on from [partial]: until when its addresses work (epoch seconds), whether it can be used
     *  alone, and the variant that was being saved */
    val expiresAt: Long = 0, val resumable: Boolean = false, val minBitrate: Long? = null, val height: Int = 0,
) {
    fun video() = Video(id, title, author, channelId, lengthSec)
}

@Serializable
data class PendingIndex(val items: Map<String, Pending> = emptyMap())

/**
 * Videos saved on the iPad to watch without internet. iOS plays YouTube's HLS stream, so it is
 * saved the way Apple does it (AVAssetDownloadURLSession: a .movpkg that AVPlayer opens like the
 * stream itself), in the quality picked; Downloads and the index are the same as elsewhere.
 * The same members as the JVM Offline (common/jvm), so the shared screens use it unchanged.
 */
class Offline(private val app: AppState) {
    private val io = CoroutineScope(SupervisorJob() + Sys.IO)
    private val index = JsonFile(app.platform.dataDir / "offline-ios.json", OfflineIndex.serializer(), OfflineIndex(), io)
    val saved: StateFlow<OfflineIndex> get() = index.state

    val progress = mutableStateMapOf<String, Float>()
    val pending = mutableStateMapOf<String, Video>()
    var asking by mutableStateOf<Video?>(null)
    /** the iPad saves Apple's HLS package, which has its own tracks: no audio track or captions to pick */
    val pickTracks = false

    /** the desktop can keep downloads in a folder of its choosing; iOS keeps them where Apple puts them */
    val folder: String get() = ""
    suspend fun moveTo(path: String): Boolean = false

    private val tasks = HashMap<String, AVAssetDownloadTask>()
    /** where each finished task put its .movpkg (relative to the app's home folder) */
    private val places = HashMap<String, String>()
    private val heights = HashMap<String, Int>()
    /** when each download began, for the recorder's speed figure */
    private val began = HashMap<String, Long>()
    /** for a second try from lists made here (OfflineBridge): the stream and the height asked for */
    private val streams = HashMap<String, Stream>()
    private val asked = HashMap<String, Int>()
    private val bridged = HashSet<String>()
    /** what answers a second try's list requests: kept here while it runs, as AVFoundation holds it weakly */
    private val loaders = HashMap<String, Any>()

    private val waiting = JsonFile(app.platform.dataDir / "offline-pending.json", PendingIndex.serializer(), PendingIndex(), io)
    /** ids the user cancelled: iOS reports those the same way as tasks it cancelled itself */
    private val cancelled = HashSet<String>()
    /** downloads going on from a part saved earlier, with where it is: if iOS refuses it, they start over */
    private val goingOn = HashMap<String, String>()

    private val delegate = Delegate(this)
    private val session: AVAssetDownloadURLSession by lazy {
        val config = NSURLSessionConfiguration.backgroundSessionConfigurationWithIdentifier("app.liminal.ios.downloads")
        AVAssetDownloadURLSession.sessionWithConfiguration(config, assetDownloadDelegate = delegate, delegateQueue = NSOperationQueue.mainQueue)
    }

    init {
        // downloads left from an earlier run: taken up again where iOS still has them, else started again
        session.getAllTasksWithCompletionHandler { list ->
            val tasksThere = list.orEmpty().mapNotNull { it as? AVAssetDownloadTask }
            app.scope.launch { takeUp(tasksThere) }
        }
    }

    private fun takeUp(there: List<AVAssetDownloadTask>) {
        // a task iOS has already cancelled counts as gone: its part is picked up from what it reports
        val byId = there.filter { it.state == NSURLSessionTaskStateRunning || it.state == NSURLSessionTaskStateSuspended }.mapNotNull { t -> t.taskDescription?.let { it to t } }.toMap()
        // ids this run has started itself are left alone
        val before = waiting.value.items.filterKeys { it !in tasks && it !in pending }
        val plan = DownloadResume.plan(before.mapValues { it.value.tries }, byId.keys - tasks.keys, index.value.items.keys)
        plan.cancel.forEach { byId[it]?.cancel() }
        plan.drop.forEach(::forget)
        for (id in plan.adopt) {
            val p = before.getValue(id)
            tasks[id] = byId.getValue(id)
            pending[id] = p.video()
            progress[id] = 0f
            asked[id] = p.maxHeight
            byId.getValue(id).resume()
        }
        if (plan.restart.isEmpty()) return
        for (id in plan.restart) {
            pending[id] = before.getValue(id).video()
            progress[id] = 0f
        }
        app.scope.launch {
            // the tasks iOS cancelled while the app was away report just after the session is made, with
            // where their part is: wait for that once, so it isn't fetched again
            delay(2000)
            for (id in plan.restart) {
                if (id !in pending || id in tasks) continue
                val p = waiting.value.items[id] ?: continue
                finish(id)
                begin(p.copy(tries = p.tries + 1))
            }
        }
    }

    private fun remember(p: Pending) {
        waiting.update { it.copy(items = it.items + (p.id to p)) }
        waiting.flushNow()
    }

    private fun edit(id: String, change: (Pending) -> Pending) {
        waiting.value.items[id]?.let { remember(change(it)) }
    }

    private fun erase(rel: String?) {
        if (rel != null) NSFileManager.defaultManager.removeItemAtPath(absolute(rel), error = null)
    }

    /** from the part already saved where that can work, else from the beginning */
    private fun begin(p: Pending) {
        val v = p.video()
        val part = p.partial?.takeIf { NSFileManager.defaultManager.fileExistsAtPath(absolute(it)) }
        if (part != null && DownloadResume.fromPartial(true, p.resumable, p.expiresAt, Sys.nowMs() / 1000)) {
            progress[p.id] = 0f
            pending[p.id] = v
            cancelled -= p.id
            goingOn[p.id] = part
            asked[p.id] = p.maxHeight
            heights[p.id] = p.height
            remember(p)
            Perf.note("download ${p.id.take(4)}: going on from the part saved")
            try {
                startTask(p.id, AVURLAsset(uRL = NSURL.fileURLWithPath(absolute(part)), options = null), p.title, p.minBitrate)
                return
            } catch (e: Exception) {
                finish(p.id)
            }
        }
        erase(p.partial)
        fetch(v, p.maxHeight, p.tries)
    }

    private fun forget(id: String) {
        if (id !in waiting.value.items) return
        waiting.update { it.copy(items = it.items - id) }
        waiting.flushNow()
    }

    fun has(id: String) = id in index.value.items

    /** entries whose files are gone (deleted in Files, or the system cleared them) leave the list */
    fun prune() = io.launch {
        val gone = index.value.items.values.filter { s -> s.id !in progress && !NSFileManager.defaultManager.fileExistsAtPath(absolute(s.video.file)) }.map { it.id }
        if (gone.isNotEmpty()) index.update { it.copy(items = it.items - gone.toSet()) }
    }
    fun downloading(id: String) = id in progress

    private fun absolute(rel: String) = NSHomeDirectory() + "/" + rel

    /** a saved video as a stream: the .movpkg in place of YouTube's HLS address */
    fun stream(id: String): Stream? {
        val s = index.value.items[id] ?: return null
        val path = absolute(s.video.file)
        if (!NSFileManager.defaultManager.fileExistsAtPath(path)) return null
        return Stream(
            id = s.id, title = s.title, author = s.author, channelId = s.channelId, lengthSec = s.lengthSec, views = 0,
            description = "", keywords = emptyList(), live = false, hls = NSURL.fileURLWithPath(path).absoluteString,
            video = emptyList(), audio = emptyList(), captions = emptyList(), expiresAt = Long.MAX_VALUE, client = "offline",
        )
    }

    /** [audioOnly] a song from the music player: iOS saves the HLS stream, so the smallest picture with the sound */
    fun start(v: Video, maxHeight: Int, track: String? = null, caption: app.tubehaus.engine.Caption? = null, audioOnly: Boolean = false, h264: Boolean = false, audioKbps: Int = 0) {
        if (has(v.id) || downloading(v.id)) return
        val most = if (audioOnly) 144 else maxHeight
        val before = waiting.value.items[v.id]
        // asked for again after the network was lost: what is already saved is kept, if it is the same quality
        if (before != null && before.maxHeight == most) return begin(before.copy(tries = 1))
        erase(before?.partial)
        fetch(v, most, 1)
    }

    private fun fetch(v: Video, most: Int, tries: Int) {
        progress[v.id] = 0f
        pending[v.id] = v
        cancelled -= v.id
        remember(Pending(v.id, v.title, v.author, v.channelId, v.lengthSec, most, tries))
        app.toast(tr("Downloading: {t}").replace("{t}", v.title))
        app.scope.launch {
            try {
                val s = YouTube.stream(v.id)
                if (s.live) error(tr("Live streams can't be downloaded"))
                val hls = s.hls ?: error(tr("This video can't be downloaded"))
                val pick = variant(Net.get(hls), most)
                val headers = ServerVideo.headersFor(hls)
                val asset = AVURLAsset(uRL = NSURL(string = hls), options = headers?.let { mapOf<Any?, Any>("AVURLAssetHTTPHeaderFieldsKey" to it) })
                edit(v.id) { it.copy(expiresAt = s.expiresAt, resumable = headers == null, minBitrate = pick?.second, height = pick?.first ?: 0) }
                streams[v.id] = s
                asked[v.id] = most
                heights[v.id] = pick?.first ?: 0
                pending[v.id] = Video(v.id, s.title.ifEmpty { v.title }, s.author.ifEmpty { v.author }, s.channelId.ifEmpty { v.channelId },
                    s.lengthSec.takeIf { it > 0 } ?: v.lengthSec)
                startTask(v.id, asset, s.title.ifEmpty { v.title }, pick?.second)
            } catch (e: Exception) {
                finish(v.id)
                forget(v.id)
                app.toast(tr("Couldn't download: {e}").replace("{e}", e.message ?: e.toString()))
            }
        }
    }

    /** the variant for [maxHeight] in a master list, as (height, bitrate): its bitrate is the floor AVFoundation saves at */
    private fun variant(master: String, maxHeight: Int): Pair<Int, Long>? {
        val variants = Regex("BANDWIDTH=(\\d+)[^\\n]*RESOLUTION=\\d+x(\\d+)").findAll(master)
            .map { it.groupValues[2].toInt() to it.groupValues[1].toLong() }.toList()
        return variants.filter { it.first <= maxHeight }.maxByOrNull { it.first } ?: variants.minByOrNull { it.first }
    }

    private fun startTask(id: String, asset: AVURLAsset, title: String, minBitrate: Long?) {
        val options = minBitrate?.let { mapOf<Any?, Any>(AVAssetDownloadTaskMinimumRequiredMediaBitrateKey to NSNumber(longLong = it)) }
        val task = session.assetDownloadTaskWithURLAsset(asset, assetTitle = title, assetArtworkData = null, options = options)
            ?: error(tr("This video can't be downloaded"))
        task.taskDescription = id
        began[id] = Sys.nowMs()
        tasks[id] = task
        task.resume()
    }

    /**
     * The same video once more, from lists made here from its MP4 files (OfflineBridge). If none can
     * be made, the first error is the one shown.
     */
    private fun retryBridged(id: String, v: Video, first: NSError) {
        bridged += id
        tasks.remove(id)
        progress[id] = 0f
        val s = streams[id]
        app.scope.launch {
            val made = try {
                s?.let { OfflineBridge.make?.invoke(it) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                println("Offline: no lists of our own for $id: ${e.message}")
                null
            }
            // cancelled while the lists were made (no task to cancel, so it finished): nothing to start
            if (!downloading(id)) return@launch
            if (made == null) {
                finish(id)
                app.toast(tr("Couldn't download: {e}").replace("{e}", first.localizedDescription))
                return@launch
            }
            loaders[id] = made.loader
            val pick = variant(made.master, asked[id] ?: Int.MAX_VALUE)
            heights[id] = pick?.first ?: 0
            // lists made here are answered by this run only: a part saved from them can't be gone on from
            edit(id) { it.copy(resumable = false) }
            try {
                startTask(id, made.asset, v.title, pick?.second)
            } catch (e: Exception) {
                finish(id)
                app.toast(tr("Couldn't download: {e}").replace("{e}", e.message ?: e.toString()))
            }
        }
    }

    fun cancel(id: String) {
        cancelled += id
        // a task's own part is removed when it reports the cancel; one with no task yet is removed here
        if (tasks[id] == null) erase(waiting.value.items[id]?.partial)
        forget(id)
        tasks[id]?.cancel() ?: finish(id)
    }

    /** one file of picture and sound: the desktop does it; iOS keeps them apart (it plays them as HLS) */
    fun export(id: String, done: (String?) -> Unit) = done(null)

    fun remove(id: String) {
        val s = index.value.items[id] ?: return
        index.update { it.copy(items = it.items - id) }
        NSFileManager.defaultManager.removeItemAtPath(absolute(s.video.file), error = null)
    }

    private fun finish(id: String) {
        progress.remove(id); pending.remove(id); tasks.remove(id); places.remove(id); heights.remove(id)
        streams.remove(id); asked.remove(id); bridged.remove(id); loaders.remove(id); goingOn.remove(id)
    }

    // ---------------------------------------------------------------- from the delegate (main queue)

    internal fun loaded(id: String, f: Double) {
        if (id in progress) progress[id] = f.toFloat().coerceIn(0f, 1f)
    }

    internal fun placed(id: String, location: NSURL) {
        location.relativePath?.let { places[id] = it }
    }

    internal fun done(id: String, task: NSURLSessionTask, error: NSError?) {
        val v = pending[id] ?: waiting.value.items[id]?.video()
        if (error != null && tasks[id] != task) {
            // a task from before (cancelled when the app was swiped away): note where its part is. One
            // no longer asked for is removed, unless a newer task for the same video may be writing there
            val rel = places.remove(id)
            when {
                id in waiting.value.items && DownloadResume.keepAfterError(error.code, id in cancelled) -> edit(id) { it.copy(partial = rel ?: it.partial) }
                id !in tasks && !has(id) -> erase(rel)
            }
            return
        }
        // where this task saved: the part it went on from, if iOS names no new place
        val rel = places[id] ?: goingOn[id]
        // the network was lost, or iOS cancelled it: kept with what it fetched, for the next time
        if (error != null && DownloadResume.keepAfterError(error.code, id in cancelled)) {
            edit(id) { it.copy(partial = rel ?: it.partial) }
            if (error.code != -999L) app.toast(tr("Couldn't download: {e}").replace("{e}", error.localizedDescription))
            return finish(id)
        }
        // iOS would not go on from the saved part: from the beginning, once
        if (error != null && error.code != -999L && id in goingOn) {
            val p = waiting.value.items[id]
            erase(rel); erase(goingOn[id])
            places.remove(id)
            finish(id)
            Perf.note("download ${id.take(4)}: saved part refused (${error.code}), from the start")
            if (p != null) fetch(p.video(), p.maxHeight, p.tries)
            return
        }
        // YouTube's list failed (on some fresh uploads its H.264 and audio lists answer 404, while the
        // MP4 files are fine): once more from lists made here. Cancelled (-999) ends as before.
        if (error != null && error.code != -999L && v != null && id !in bridged && OfflineBridge.make != null) {
            erase(rel)
            places.remove(id)
            return retryBridged(id, v, error)
        }
        // finished by a task from before while a second one was under way: one copy is enough
        if (error == null) tasks[id]?.takeIf { it != task }?.cancel()
        if (error != null) erase(rel)
        // saved somewhere new: the part it went on from goes
        goingOn[id]?.takeIf { it != rel }?.let(::erase)
        if (error == null && v != null && rel != null) {
            val size = folderSize(absolute(rel))
            val file = SavedFile(itag = 0, mime = "application/x-mpegURL", codecs = "", height = heights[id] ?: 0, size = size, file = rel)
            index.update {
                it.copy(items = it.items + (id to SavedVideo(id, v.title, v.author, v.channelId, v.lengthSec, file, file.copy(size = 0, file = ""),
                    Sys.nowMs() / 1000)))
            }
            app.toast(tr("Saved for offline: {t}").replace("{t}", v.title))
            began[id]?.let { at ->
                val sec = (Sys.nowMs() - at).coerceAtLeast(1) / 1000.0
                Perf.note("download ${id.take(4)}: ${size shr 20} MB in ${sec.toInt()} s = ${(size * 8 / sec / 100_000).toInt() / 10.0} Mbit/s")
            }
        } else if (error != null && error.code != -999L) {      // -999: cancelled
            app.toast(tr("Couldn't download: {e}").replace("{e}", error.localizedDescription))
        }
        forget(id)
        finish(id)
    }

    private fun folderSize(path: String): Long {
        val fm = NSFileManager.defaultManager
        val subs = fm.subpathsOfDirectoryAtPath(path, error = null) ?: return 0
        return subs.sumOf { sub -> ((fm.attributesOfItemAtPath("$path/$sub", error = null)?.get(NSFileSize) as? NSNumber)?.longLongValue ?: 0L) }
    }
}

/** AVFoundation's callbacks for the download session; the task's description is the video id */
private class Delegate(private val offline: Offline) : NSObject(), AVAssetDownloadDelegateProtocol {
    @ObjCSignatureOverride
    override fun URLSession(
        session: NSURLSession, assetDownloadTask: AVAssetDownloadTask,
        didLoadTimeRange: CValue<CMTimeRange>, totalTimeRangesLoaded: List<*>, timeRangeExpectedToLoad: CValue<CMTimeRange>,
    ) {
        val id = assetDownloadTask.taskDescription ?: return
        val expected = timeRangeExpectedToLoad.useContents { CMTimeGetSeconds(duration.readValue()) }
        if (!(expected > 0)) return
        val loaded = totalTimeRangesLoaded.sumOf { r ->
            (r as? NSValue)?.CMTimeRangeValue?.useContents { CMTimeGetSeconds(duration.readValue()) } ?: 0.0
        }
        offline.loaded(id, loaded / expected)
    }

    @ObjCSignatureOverride
    override fun URLSession(session: NSURLSession, assetDownloadTask: AVAssetDownloadTask, didFinishDownloadingToURL: NSURL) {
        assetDownloadTask.taskDescription?.let { offline.placed(it, didFinishDownloadingToURL) }
    }

    @ObjCSignatureOverride
    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
        task.taskDescription?.let { offline.done(it, task, didCompleteWithError) }
    }
}

/**
 * Lists made on the device for a download whose YouTube HLS list failed: set by the app
 * (IosPlatform), which has HlsBridge. Null, or a null result: no second try.
 */
object OfflineBridge {
    var make: (suspend (Stream) -> Made?)? = null

    /** the asset to download, its master list, and what answers its list requests (kept while the download runs) */
    class Made(val asset: AVURLAsset, val master: String, val loader: Any)
}
