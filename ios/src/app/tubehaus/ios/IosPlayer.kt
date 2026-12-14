package app.tubehaus.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import platform.AVFoundation.AVPlayerItemAccessLogEvent
import platform.AVFoundation.accessLog
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.UIKitView
import app.tubehaus.engine.Caption
import app.tubehaus.engine.Net
import app.tubehaus.engine.ServerVideo
import app.tubehaus.engine.Stream
import app.tubehaus.engine.YouTube
import app.tubehaus.ui.PlayOptions
import app.tubehaus.ui.PlayerState
import app.tubehaus.ui.VideoPlayer
import kotlinx.cinterop.useContents
import kotlinx.cinterop.CValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.setActive
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionOptionKey
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import app.liminal.core.PlaybackPolicy
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVKit.AVPictureInPictureController
import platform.AVFoundation.AVMediaCharacteristicAudible
import platform.AVFoundation.AVMediaSelectionOption
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerRateDidChangeNotification
import platform.AVFoundation.externalPlaybackActive
import platform.AVFoundation.loadValuesAsynchronouslyForKeys
import platform.AVFoundation.playable
import platform.UIKit.UIBackgroundTaskInvalid
import app.liminal.core.AudioRendition
import app.tubehaus.engine.Sys
import kotlinx.coroutines.CompletableDeferred
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.AVPlayerTimeControlStatusPlaying
import platform.AVFoundation.AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
import platform.AVFoundation.appliesMediaSelectionCriteriaAutomatically
import platform.AVFoundation.asset
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.playImmediatelyAtRate
import platform.AVFoundation.presentationSize
import platform.AVFoundation.preferredForwardBufferDuration
import platform.AVFoundation.canPlayFastForward
import platform.AVFoundation.configuredTimeOffsetFromLive
import platform.AVFoundation.automaticallyPreservesTimeOffsetFromLive
import platform.AVFoundation.preferredMaximumResolution
import platform.CoreGraphics.CGSize
import platform.AVFoundation.rate
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.mediaSelectionGroupForMediaCharacteristic
import platform.AVFoundation.seekToTime
import platform.AVFoundation.selectMediaOption
import platform.AVFoundation.timeControlStatus
import platform.CoreGraphics.CGRectEqualToRect
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSURL
import platform.QuartzCore.CATransaction
import platform.UIKit.UIColor
import platform.UIKit.UIView

/** YouTube's own HLS lists: the only ones whose MP4 streams [HlsBridge] can make lists from */
internal const val YOUTUBE_HLS = "https://manifest.googlevideo.com/"
/** the notice over the video when [IosPlayer.fallBack] plays from lists made on the device (a key of tr) */
private const val OWN_LISTS = "YouTube's stream list for this video is broken, so it plays from one made on this device"
/** how long that notice stays, from when the video starts showing */
private const val NOTICE_MS = 5000L

/**
 * The iPad's player: AVPlayer on YouTube's HLS stream (one address, every quality from 144p to
 * 4K, sound included). Captions are drawn here in Compose from the cleaned WebVTT, because
 * AVPlayer can't take a side-loaded track for HLS.
 */
class IosPlayer : VideoPlayer {
    private val st = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> get() = st

    val av = AVPlayer()
    private val scope = MainScope()
    private var stream: Stream? = null
    private var opts = PlayOptions()
    /** where to start once the item is ready (AVPlayer ignores a seek before that); -1 = done */
    private var startAt = -1L
    /** the player's picture-in-picture button (nothing happens while AVPlayer can't yet) */
    fun startPip() { picture.pip?.startPictureInPicture() }

    /** the original audio is chosen once per video, as soon as AVPlayer has read the list */
    private var audioPicked = false
    private var heightsJob: Job? = null
    /** the master list of the stream playing, read once: the quality menu and the sound-only list both come from it */
    private var master: Pair<String, String>? = null
    /** what is playing is the sound-only list, not the video's own */
    private var soundOnly = false
    private var soundJob: Job? = null
    /** the item playing the sound's own list, for what it fetched when it goes */
    private var soundOnlyItem: AVPlayerItem? = null
    /** the video whose sound-only list did not play: its full list is kept for it */
    private var soundFailed: String? = null
    /** play was asked for and not taken back: what a new item does once it is in place */
    private var wantPlaying = false
    /** for the recorder: when the last seek was asked, and whether it was waiting for data at the last look */
    private var seekAt = 0L
    private var waited = false
    private var capsJob: Job? = null
    private var cues by mutableStateOf<List<Cue>>(emptyList())
    /** Settings → caption size (%), background (% opacity) and position (0 bottom, 1 higher, 2 top) (#54) */
    private var capStyle by mutableStateOf(Triple(100, 75, 0))

    override fun setCaptionStyle(size: Int, bg: Int, pos: Int) { capStyle = Triple(size, bg, pos) }
    private var readAhead = false
    /** the lists made here after YouTube's HLS list failed (see [fallBack]) */
    private enum class Fallback { NONE, TRYING, ON, GAVE_UP }
    private var fallback = Fallback.NONE
    private var fallbackJob: Job? = null
    /** hands the made lists to AVPlayer; AVFoundation keeps only a weak reference, so it is kept here */
    private var listsLoader: HlsBridge.Lists? = null
    /** a line shown over the video for a few seconds ([NOTICE_MS]); [noticeDue]: show it once the item is ready */
    private var notice by mutableStateOf<String?>(null)
    private var noticeDue = false
    private var noticeJob: Job? = null

    /**
     * The one picture of the player (one AVPlayerLayer, one picture-in-picture controller), moved into
     * whichever place shows the video now: the video page, full screen, Shorts. A new layer and PiP
     * controller each time the video changed place piled up on the same AVPlayer and fought over it
     * (a black or misplaced picture, PiP that stopped working) after going back and forth a few times.
     */
    private val picture by lazy { PlayerView(av) }
    /** the places on screen, newest last: the newest one gets the picture */
    private val hosts = ArrayList<PlayerHost>()

    private fun place() {
        val h = hosts.lastOrNull() ?: return
        if (picture.superview !== h) h.addSubview(picture)
        if (!CGRectEqualToRect(picture.frame, h.bounds)) picture.setFrame(h.bounds)
    }

    private fun hostMoved(h: PlayerHost, onScreen: Boolean) {
        hosts.remove(h)
        if (onScreen) hosts.add(h)
        place()
        if (onScreen && stream != null) startTicking()
    }

    init {
        // sound even with the silent switch on, and the audio keeps playing with the screen locked.
        // Liminal (S-01): the session is made active only when something plays ([play]), so opening the
        // app doesn't stop another app's music
        AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryPlayback, error = null)
        observe()
        app.tubehaus.perf.Perf.player = { av.currentItem?.let { (if (soundOnly) "sound only, " else "video, ") + fetched(it) } ?: "nothing loaded" }
        // AVPlayer would pick the audio track in the device's language (an auto-dub in Dutch, say) over the original
        av.appliesMediaSelectionCriteriaAutomatically = false
    }

    private var ticker: Job? = null
    /** reads AVPlayer while there is something that changes by itself ([PlaybackPolicy.tickMs]), then stops */
    private fun startTicking() {
        ticker?.cancel()
        ticker = scope.launch {
            while (true) {
                app.tubehaus.perf.Perf.span("player.tick") { tick() }
                val s = st.value
                // a picture still to come is waited for only while something can bring it: not for a video paused out of sight
                val starting = startAt >= 0 || !s.firstFrame &&
                    (wantPlaying || hosts.isNotEmpty() || av.currentItem?.status != AVPlayerItemStatusReadyToPlay)
                delay(PlaybackPolicy.tickMs(starting, s.error != null, s.playing, s.buffering, background) ?: break)
            }
        }
    }

    private var background = false

    // Liminal (S-01): background play without picture in picture, and audio interruptions

    /** Settings → Background play, and Picture in picture when leaving the app (off by default) */
    private var backgroundPlay = true
    private var pipOnLeave = false
    /** whether it was playing when an interruption (a call, Siri, an alarm) began */
    private var playingBeforeInterruption = false
    /** the picture was taken off the player so the sound goes on in the background */
    private var detached = false

    fun setLeave(background: Boolean, pip: Boolean) {
        backgroundPlay = background
        pipOnLeave = pip
        picture.autoPip(PlaybackPolicy.autoPip(pip))
    }

    private fun observe() {
        val c = NSNotificationCenter.defaultCenter
        val q = NSOperationQueue.mainQueue
        c.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, q) { _ -> left() }
        c.addObserverForName(UIApplicationWillEnterForegroundNotification, null, q) { _ -> back() }
        c.addObserverForName(AVAudioSessionInterruptionNotification, null, q) { n -> interrupted(n?.userInfo) }
        // the picture-in-picture window and AirPlay change the rate without asking the app
        c.addObserverForName(AVPlayerRateDidChangeNotification, av, q) { _ -> if (stream != null) startTicking() }
        c.addObserverForName(AVAudioSessionRouteChangeNotification, null, q) { n ->
            val reason = (n?.userInfo?.get(AVAudioSessionRouteChangeReasonKey) as? NSNumber)?.longValue ?: 0L
            // headphones unplugged or Bluetooth gone: AVPlayer stops; the controls must say so too
            if (PlaybackPolicy.pauseOnRouteChange(reason) && st.value.playing) pause()
        }
    }

    /** the app went to the background (QA1668: a player still shown in a layer is paused by iOS) */
    private fun left() {
        background = true
        when (PlaybackPolicy.onLeave(st.value.playing, backgroundPlay, pipOnLeave, picture.pipPossible(), picture.pipActive())) {
            PlaybackPolicy.Leave.AUDIO_ONLY -> soundAlone()
            PlaybackPolicy.Leave.PAUSE -> pause()
            PlaybackPolicy.Leave.PIP -> if (backgroundPlay && st.value.playing && !picture.pipActive()) soundIfNoWindow()
            PlaybackPolicy.Leave.NOTHING -> {}
        }
    }

    /** the picture off the player and the sound going on; later the sound's own list */
    private fun soundAlone() {
        picture.detach()
        detached = true
        wantPlaying = true
        if (av.rate == 0f) go(opts.speed)
        // AirPlay shows the picture on the other screen: nothing is taken from it
        if (!av.externalPlaybackActive) { capForSound(); toSoundOnly(after = PlaybackPolicy.SOUND_ONLY_AFTER_MS) }
        startTicking()
    }

    private var pipJob: Job? = null

    /**
     * A small window was expected. Locking the screen opens none, and with the picture still on the player
     * iOS pauses it: after a moment without one, go on as sound alone.
     */
    private fun soundIfNoWindow() {
        pipJob?.cancel()
        pipJob = scope.launch {
            val ui = UIApplication.sharedApplication
            var task = UIBackgroundTaskInvalid
            fun over() { if (task != UIBackgroundTaskInvalid) { ui.endBackgroundTask(task); task = UIBackgroundTaskInvalid } }
            task = ui.beginBackgroundTaskWithExpirationHandler { over() }
            try {
                delay(PlaybackPolicy.PIP_WAIT_MS)
                // paused by the user meanwhile (lock screen, headphones): it stays paused
                if (background && wantPlaying && !picture.pipActive()) {
                    app.tubehaus.perf.Perf.note("no small window: sound alone")
                    soundAlone()
                }
                delay(1_000)
            } finally {
                over()
            }
        }
    }

    private fun back() {
        background = false
        pipJob?.cancel()
        if (detached) { picture.attach(av); detached = false }
        // a song has no picture on screen: it goes on as it is, ready or still being made so
        if (!opts.audioOnly) soundJob?.cancel()
        if (soundOnly && !opts.audioOnly) toVideo() else uncap()
        // a video still being made ready when the app came back has no item yet
        if (av.currentItem == null && !opts.audioOnly) stream?.let { putVideo(it, maxOf(0, startAt)) }
        if (stream != null) startTicking()
    }

    private fun soundOnlyFits(s: Stream): Boolean = app.tubehaus.perf.Perf.Fix.audioOnly && (detached || opts.audioOnly) && !s.live &&
        s.hls?.startsWith(YOUTUBE_HLS) == true && soundFailed != s.id && fallback == Fallback.NONE && !av.externalPlaybackActive

    /** the master list of [s], asked for once */
    private suspend fun masterOf(s: Stream): String? {
        val url = s.hls ?: return null
        master?.takeIf { it.first == url }?.let { return it.second }
        val text = runCatching { Net.get(url) }.getOrNull() ?: return null
        master = url to text
        return text
    }

    /**
     * With the screen off, only the sound's own list is played, so no picture is fetched or decoded. It is
     * made ready first and then put in at the same place; if there is none, or it cannot be read, the video's
     * list stays, asked at 480p ([capForSound]).
     */
    private fun toSoundOnly(after: Long = 0) {
        val s = stream ?: return
        if (soundOnly || !soundOnlyFits(s)) return
        soundJob?.cancel()
        soundJob = scope.launch {
            if (after > 0) {
                delay(after)
                if (stream !== s || !soundOnlyFits(s)) return@launch
            }
            val began = Sys.nowMs()
            val ui = UIApplication.sharedApplication
            // the gap between the two must not be where iOS puts the app to sleep
            var task = UIBackgroundTaskInvalid
            fun over() { if (task != UIBackgroundTaskInvalid) { ui.endBackgroundTask(task); task = UIBackgroundTaskInvalid } }
            task = ui.beginBackgroundTaskWithExpirationHandler { over() }
            try {
                val item = withTimeoutOrNull(8_000) { soundItem(s) }
                if (stream !== s || !soundOnlyFits(s)) return@launch
                if (item == null) {
                    app.tubehaus.perf.Perf.note("sound only: no list of its own, the video's stays")
                    // a new video has nothing in place yet
                    if (av.currentItem == null) putVideo(s, maxOf(0, startAt))
                    return@launch
                }
                // exactly where it was: the default lets AVPlayer go back to a piece's start and repeat it
                item.seekToTime(CMTimeMake(placeMs(), 1000), toleranceBefore = CMTimeMake(0, 1), toleranceAfter = CMTimeMake(0, 1))
                startAt = -1
                soundOnly = true
                put(item)
                soundOnlyItem = item
                if (wantPlaying) go(opts.speed) else av.pause()
                startTicking()
                app.tubehaus.perf.Perf.note("sound only: in place after ${Sys.nowMs() - began} ms")
                if (wantPlaying) heardAgain("sound only")
                delay(3_000)
            } finally {
                over()
            }
        }
    }

    /** for the recorder: how long nothing was heard after a new item took the old one's place */
    private suspend fun heardAgain(what: String) {
        if (!app.tubehaus.perf.Perf.recording) return
        val from = Sys.nowMs()
        while (av.timeControlStatus != AVPlayerTimeControlStatusPlaying) {
            if (Sys.nowMs() - from > 8_000 || !wantPlaying) return
            delay(50)
        }
        app.tubehaus.perf.Perf.note("$what: heard again after ${Sys.nowMs() - from} ms")
    }

    /** the sound's list of [s] as an item AVPlayer can start at once, or null */
    private suspend fun soundItem(s: Stream): AVPlayerItem? {
        val hls = s.hls ?: return null
        val text = masterOf(s) ?: return null
        val audio = s.audio.firstOrNull { it.audioContent == "original" } ?: s.audio.firstOrNull { it.audioDefault && it.audioLang != null }
        val url = AudioRendition.pick(text, hls, audio?.audioLang) ?: return null
        val asset = AVURLAsset(uRL = NSURL(string = url), options = null)
        val ready = CompletableDeferred<Unit>()
        asset.loadValuesAsynchronouslyForKeys(listOf("playable")) { ready.complete(Unit) }
        ready.await()
        if (!asset.playable) return null
        return AVPlayerItem(asset = asset).also { it.preferredForwardBufferDuration = ahead() }
    }

    /** where playback is (ms): the resume point while it is still to be applied */
    private fun placeMs(): Long = if (startAt >= 0 || av.currentItem == null) maxOf(0, startAt) else (secs(av.currentTime()) * 1000).toLong()

    /** back from the sound alone to the video, at the same place and the quality chosen */
    private fun toVideo() {
        soundOnly = false
        val s = stream ?: return
        putVideo(s, placeMs())
        startTicking()
        if (wantPlaying) scope.launch { heardAgain("back to video") }
    }

    /** the video's own list at [atMs]; playing goes on as it was */
    private fun putVideo(s: Stream, atMs: Long) {
        val hls = s.hls ?: return
        val item = videoItem(hls)
        limit(item, st.value.height.takeIf { it > 0 } ?: opts.maxHeight)
        item.preferredForwardBufferDuration = ahead()
        if (s.live) { item.configuredTimeOffsetFromLive = CMTimeMake(8_000, 1000); item.automaticallyPreservesTimeOffsetFromLive = true }
        else if (atMs > 0) item.seekToTime(CMTimeMake(atMs, 1000), toleranceBefore = CMTimeMake(3, 10), toleranceAfter = CMTimeMake(3, 10))
        startAt = -1
        soundOnly = false
        audioPicked = false
        put(item)
        // the poster covers the black until the picture is there
        st.update { it.copy(firstFrame = false) }
        if (wantPlaying) go(opts.speed) else av.pause()
    }

    /** from the connected server, the list and every piece need its login */
    private fun videoItem(hls: String): AVPlayerItem {
        val headers = ServerVideo.headersFor(hls)
        return if (headers == null) AVPlayerItem(uRL = NSURL(string = hls))
        else AVPlayerItem(asset = AVURLAsset(uRL = NSURL(string = hls), options = mapOf<Any?, Any>("AVURLAssetHTTPHeaderFieldsKey" to headers)))
    }

    /** the picture's size asked for before the app left, while only the sound is heard */
    private var capped: Pair<AVPlayerItem, CValue<CGSize>>? = null

    /**
     * With no picture on screen there is no use fetching a large one: the list is asked for 480p at most
     * until the app is back (YouTube's 480p carries the same sound as the higher ones). A list being read
     * far ahead is left alone, or the small picture would be what was kept.
     */
    private fun capForSound() {
        val item = av.currentItem ?: return
        if (capped != null || item.preferredForwardBufferDuration > 60.0) return
        capped = item to item.preferredMaximumResolution
        limit(item, 480)
    }

    /**
     * A new item in place of the old. One that starts while only the sound is heard (the next in the queue
     * with the screen locked) gets the same small picture as the one that was playing when the app left.
     */
    private fun put(item: AVPlayerItem) {
        endSoundRun()
        av.replaceCurrentItemWithPlayerItem(item)
        capped = null
        if (detached) capForSound()
    }

    private fun uncap() {
        val (item, was) = capped ?: return
        capped = null
        item.preferredMaximumResolution = was
    }

    private fun interrupted(info: Map<Any?, *>?) {
        val type = (info?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedLongValue ?: return
        if (type == 1uL) {
            // began: AVPlayer has stopped
            playingBeforeInterruption = st.value.playing
            wantPlaying = false
            if (playingBeforeInterruption) st.update { it.copy(playing = false) }
        } else {
            val o = (info[AVAudioSessionInterruptionOptionKey] as? NSNumber)?.unsignedLongValue ?: 0uL
            val fg = UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive
            if (PlaybackPolicy.resumeAfterInterruption(playingBeforeInterruption, (o and 1uL) != 0uL, fg, backgroundPlay)) play()
            playingBeforeInterruption = false
        }
    }

    private fun secs(t: CValue<CMTime>): Double = CMTimeGetSeconds(t).takeIf { it.isFinite() && it >= 0 } ?: 0.0

    private fun tick() {
        val item = av.currentItem ?: return
        if (!st.value.firstFrame && item.status == AVPlayerItemStatusReadyToPlay) stream?.let { app.tubehaus.perf.Perf.openStep(it.id, "ready") }
        if (startAt >= 0 && item.status == AVPlayerItemStatusReadyToPlay) {
            if (startAt > 0) av.seekToTime(CMTimeMake(startAt, 1000))
            startAt = -1
        }
        if (!audioPicked && item.status == AVPlayerItemStatusReadyToPlay) {
            audioPicked = true
            pickOriginalAudio(item)
        }
        if (noticeDue && item.status == AVPlayerItemStatusReadyToPlay) {
            noticeDue = false
            notice = app.tubehaus.ui.tr(OWN_LISTS)
            noticeJob?.cancel()
            noticeJob = scope.launch { delay(NOTICE_MS); notice = null }
        }
        val dur = secs(item.duration)
        val pos = secs(av.currentTime())
        val playing = av.timeControlStatus == AVPlayerTimeControlStatusPlaying
        val waiting = av.timeControlStatus == AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
        val ended = dur > 0 && pos >= dur - 0.4 && !playing
        if (ended && opts.loop) {
            av.seekToTime(CMTimeMake(0, 1000))
            go(opts.speed)
        }
        val itemFailed = item.status == AVPlayerItemStatusFailed
        if (itemFailed && soundOnly) {
            // the sound's list failed: the video's again, at 480p
            soundFailed = stream?.id
            val s = stream ?: return
            val at = st.value.positionMs
            soundOnly = false
            putVideo(s, at)
            capForSound()
            app.tubehaus.perf.Perf.note("sound only: its list failed, the video's stays")
            return
        }
        // the picture is on screen; or, with no layer showing it, the clock has run past where it started
        val shown = st.value.firstFrame || (startAt < 0 && item.status == AVPlayerItemStatusReadyToPlay &&
            (picture.ready() || (playing && pos * 1000 > opts.startMs + 500)))
        if (shown && !st.value.firstFrame) stream?.let { app.tubehaus.perf.Perf.openStep(it.id, "picture") }
        if (playing) stream?.let { app.tubehaus.perf.Perf.openStep(it.id, "playing") }
        if (itemFailed && fallback == Fallback.NONE) fallBack(maxOf(st.value.positionMs, startAt))
        // while the lists are being made, the failure isn't one yet (Playback would start the video over)
        val failed = itemFailed && fallback != Fallback.TRYING
        if (app.tubehaus.perf.Perf.recording) {
            if (waiting && !waited && st.value.firstFrame && seekAt == 0L) app.tubehaus.perf.Perf.count("rebuffer")
            // to within one look of the player (250 ms while playing)
            if (seekAt > 0 && playing) { app.tubehaus.perf.Perf.note("seek: playing again after ${Sys.nowMs() - seekAt} ms"); seekAt = 0 }
        }
        waited = waiting
        st.update {
            it.copy(
                playing = playing,
                buffering = waiting || (startAt >= 0 && !failed),
                positionMs = if (startAt > 0) startAt else (pos * 1000).toLong(),
                durationMs = (dur * 1000).toLong().takeIf { d -> d > 0 } ?: it.durationMs,
                ended = ended && !opts.loop,
                error = if (failed) item.error?.localizedDescription ?: "Playback failed" else null,
                firstFrame = shown,
            )
        }
    }

    /**
     * YouTube's HLS list failed (on some fresh uploads its H.264 and audio lists answer 404 while the
     * MP4 files are fine): play the same video from HLS lists made here from those files ([HlsBridge]),
     * from where it stopped, and say so once. Only for YouTube's own lists: a downloaded video or
     * the server's list has nothing else to fall back on.
     */
    private fun fallBack(atMs: Long) {
        val s = stream
        if (s == null || s.hls?.startsWith(YOUTUBE_HLS) != true) {
            fallback = Fallback.GAVE_UP
            return
        }
        fallback = Fallback.TRYING
        heightsJob?.cancel()
        fallbackJob = scope.launch {
            val lists = try {
                HlsBridge.build(s)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("IosPlayer: couldn't make HLS lists for ${s.id}: ${e.message}")
                null
            }
            if (stream !== s) return@launch
            if (lists == null) {
                fallback = Fallback.GAVE_UP
                return@launch
            }
            fallback = Fallback.ON
            val (asset, loader) = HlsBridge.asset(s.id, lists)
            listsLoader = loader
            val item = AVPlayerItem(asset = asset)
            limit(item, opts.maxHeight)
            item.preferredForwardBufferDuration = ahead()
            put(item)
            audioPicked = false
            startAt = atMs
            st.update { it.copy(heights = heights(lists.getValue(HlsBridge.MASTER))) }
            noticeDue = true
            if (opts.autoplay || atMs > 0) go(opts.speed) else av.pause()
        }
    }

    private fun clearNotice() {
        noticeJob?.cancel()
        noticeDue = false
        notice = null
    }

    /** the qualities a master list offers */
    private fun heights(master: String): List<Int> =
        Regex("RESOLUTION=\\d+x(\\d+)").findAll(master).mapNotNull { it.groupValues[1].toIntOrNull() }.distinct().sorted().toList()

    override fun load(s: Stream, o: PlayOptions) {
        stream = s
        opts = o
        fallbackJob?.cancel()
        fallback = Fallback.NONE
        listsLoader = null
        clearNotice()
        val hls = s.hls
        if (hls == null) {
            st.value = PlayerState(videoId = s.id, error = "This video has no stream the iPad can play")
            return
        }
        soundJob?.cancel()
        soundOnly = false
        wantPlaying = o.autoplay
        startAt = o.startMs
        st.value = PlayerState(videoId = s.id, buffering = true, positionMs = o.startMs, durationMs = s.lengthSec * 1000L,
            speed = o.speed, captions = o.captions, firstFrame = false)
        app.tubehaus.perf.Perf.openStep(s.id, "load")
        if (soundOnlyFits(s)) {
            // a song, or the next of the queue with the screen off: no picture is asked for at all
            endSoundRun()
            av.replaceCurrentItemWithPlayerItem(null)
            capped = null
            toSoundOnly()
        } else {
            val item = videoItem(hls)
            limit(item, o.maxHeight)
            item.preferredForwardBufferDuration = ahead(o.speed)
            // live: 8 s behind the edge (two segments), kept there
            if (s.live) { item.configuredTimeOffsetFromLive = CMTimeMake(8_000, 1000); item.automaticallyPreservesTimeOffsetFromLive = true }
            put(item)
            audioPicked = false
            if (o.autoplay) go(o.speed) else av.pause()
        }
        startTicking()
        // the qualities on offer, from the HLS master list
        heightsJob?.cancel()
        heightsJob = scope.launch {
            // AVPlayer fetches the same list to start: the quality menu's copy waits for the picture
            withTimeoutOrNull(8_000) { st.first { it.firstFrame } }
            val text = masterOf(s) ?: return@launch
            st.update { it.copy(heights = heights(text)) }
            delay(8_000)
            accessNote()
        }
        val translate = if (o.captions != null && o.captionLang != null && o.captions.lang.substringBefore('-') != o.captionLang) o.captionLang else null
        captions(o.captions, translate)
    }

    /** the picture's size (0x0: none) and what was fetched for [item]: what shows whether video data was loaded */
    private fun fetched(item: AVPlayerItem): String {
        var bytes = 0L
        var seconds = 0.0
        item.accessLog()?.events?.forEach { raw ->
            (raw as? AVPlayerItemAccessLogEvent)?.let { bytes += maxOf(0, it.numberOfBytesTransferred); seconds += maxOf(0.0, it.durationWatched) }
        }
        val size = item.presentationSize.useContents { "${width.toInt()}x${height.toInt()}" }
        val rate = if (seconds >= 1) " = ${(bytes / 1024 / seconds).toInt()} KB/s" else ""
        return "picture $size, fetched ${bytes shr 10} KB in ${seconds.toInt()} s$rate"
    }

    /** test builds: the sound-only item is about to go, so what it fetched is kept for the report */
    private fun endSoundRun() {
        val item = av.currentItem ?: return
        if (item != soundOnlyItem) return
        soundOnlyItem = null
        if (app.tubehaus.perf.Perf.available) app.tubehaus.perf.Perf.soundRun("sound only ended: " + fetched(item))
    }

    /** AVPlayer's own account of this item, for the recorder: how long it took to start, the bandwidth, the stalls */
    private fun accessNote() {
        if (!app.tubehaus.perf.Perf.recording) return
        val e = av.currentItem?.accessLog()?.events?.lastOrNull() as? AVPlayerItemAccessLogEvent ?: return
        fun mbit(v: Double) = (v / 100_000).toInt() / 10.0
        app.tubehaus.perf.Perf.note("player ${stream?.id?.take(4)}: start ${(e.startupTime * 1000).toInt()} ms, link ${mbit(e.observedBitrate)} Mbit/s, " +
            "video ${mbit(e.indicatedBitrate)} Mbit/s, stalls ${e.numberOfStalls}, dropped ${e.numberOfDroppedVideoFrames}, " +
            "fetched ${e.numberOfBytesTransferred shr 10} KB")
    }

    /** the original language's audio track (from the stream's formats), else the list's default */
    private fun pickOriginalAudio(item: AVPlayerItem) {
        val group = item.asset.mediaSelectionGroupForMediaCharacteristic(AVMediaCharacteristicAudible) ?: return
        val options = group.options.filterIsInstance<AVMediaSelectionOption>()
        if (options.size < 2) return
        val audio = stream?.audio.orEmpty()
        val lang = (audio.firstOrNull { it.audioContent == "original" } ?: audio.firstOrNull { it.audioDefault && it.audioLang != null })
            ?.audioLang?.substringBefore('-')?.lowercase()
        val pick = lang?.let { l -> options.firstOrNull { it.extendedLanguageTag?.substringBefore('-')?.lowercase() == l } }
            ?: group.defaultOption ?: return
        item.selectMediaOption(pick, inMediaSelectionGroup = group)
    }

    /** the highest quality AVPlayer may pick; 0 = no limit (it adapts to the connection) */
    private fun limit(item: AVPlayerItem, h: Int) {
        item.preferredMaximumResolution = if (h in 1..4319) CGSizeMake(h * 16.0 / 9.0, h.toDouble()) else CGSizeMake(0.0, 0.0)
    }

    override fun play() {
        if (st.value.ended) av.seekToTime(CMTimeMake(0, 1000))
        AVAudioSession.sharedInstance().setActive(true, error = null)
        wantPlaying = true
        go(opts.speed)
        st.update { it.copy(playing = true, ended = false) }
        startTicking()
    }

    override fun pause() {
        wantPlaying = false
        av.pause()
        st.update { it.copy(playing = false) }
    }

    override fun seekTo(ms: Long) {
        val to = ms.coerceAtLeast(0)
        if (startAt >= 0) startAt = to else av.seekToTime(CMTimeMake(to, 1000))
        st.update { it.copy(positionMs = to, ended = false) }
        seekAt = if (wantPlaying) Sys.nowMs() else 0L
        if (stream != null) startTicking()
    }

    override fun setSpeed(x: Float) {
        opts = opts.copy(speed = x)
        av.currentItem?.let {
            it.preferredForwardBufferDuration = ahead()
            // what this stream says it can do, for a test build's report
            if (x > 2f) app.tubehaus.perf.Perf.note("speed ${x}x, fast forward ${if (it.canPlayFastForward) "yes" else "no"}, source ${stream?.client}")
        }
        if (av.rate > 0f) av.rate = x
        st.update { it.copy(speed = x) }
    }

    /**
     * Up to 2x playback starts at once. Faster, the buffer empties as soon as it fills if AVPlayer is told to
     * start regardless, and it stops over and over: setting the rate lets it wait until it can keep going.
     */
    private fun go(speed: Float) {
        if (speed > 2f) av.rate = speed else av.playImmediatelyAtRate(speed)
    }

    /** seconds of video kept ahead; 0 lets AVPlayer choose */
    private fun ahead(speed: Float = opts.speed): Double = when {
        readAhead -> 1200.0
        speed > 2f -> 60.0
        else -> 0.0
    }

    override fun setHeight(h: Int) {
        av.currentItem?.let { limit(it, if (h == 0) opts.maxHeight else h) }
        st.update { it.copy(height = h) }
    }

    override fun setCaptions(c: Caption?, translateTo: String?) {
        st.update { it.copy(captions = c) }
        captions(c, translateTo)
    }

    private fun captions(c: Caption?, translateTo: String?) {
        capsJob?.cancel()
        cues = emptyList()
        if (c == null) return
        capsJob = scope.launch {
            val text = runCatching { Net.get(YouTube.captionUrl(c, translateTo)) }.getOrNull() ?: return@launch
            cues = parseVtt(text)
        }
    }

    override fun setLoop(on: Boolean) { opts = opts.copy(loop = on) }
    /** Fill screen: the picture covers the whole screen, its edges cut instead of black bars */
    override fun setZoom(on: Boolean) { picture.fill(on) }

    override fun setReadAhead(long: Boolean) {
        // 0 lets AVPlayer choose (a few seconds to a minute)
        readAhead = long
        av.currentItem?.preferredForwardBufferDuration = ahead()
    }

    override fun stop() {
        ticker?.cancel()
        soundJob?.cancel()
        soundOnly = false
        wantPlaying = false
        master = null
        av.pause()
        endSoundRun()
        av.replaceCurrentItemWithPlayerItem(null)
        capped = null
        heightsJob?.cancel(); capsJob?.cancel(); fallbackJob?.cancel()
        fallback = Fallback.NONE
        listsLoader = null
        clearNotice()
        stream = null
        startAt = -1
        cues = emptyList()
        st.value = PlayerState()
    }

    @Composable
    override fun View(modifier: Modifier) {
        val s by st.collectAsState()
        BoxWithConstraints(modifier.background(Color.Black)) {
            UIKitView(factory = { PlayerHost(::hostMoved) }, modifier = Modifier.fillMaxSize())
            // the poster stays until there is a picture: without it, a black box flashed between the two
            if (!s.firstFrame && s.error == null && opts.poster.isNotEmpty())
                AsyncImage(opts.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            val line = if (s.captions != null) cues.lastOrNull { s.positionMs >= it.start && s.positionMs < it.end }?.text else null
            // sized to the player like Android's (about 1/19 of its height): a fixed size was tiny on an iPad in full screen
            val (pct, bg, pos) = capStyle
            val base = (maxHeight.value / 19f).coerceIn(16f, 44f)
            val size = base * pct / 100f
            // no box: a soft shadow keeps white text readable on a bright picture
            val style = if (bg == 0) TextStyle(shadow = Shadow(Color.Black, Offset(0f, 1f), 6f)) else TextStyle.Default
            val place = when (pos) {
                2 -> Modifier.align(Alignment.TopCenter).padding(start = 24.dp, end = 24.dp, top = (base * 1.4f).dp)
                1 -> Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = (maxHeight.value * 0.2f).dp)
                else -> Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = (base * 1.4f).dp)
            }
            if (line != null) Text(
                line, color = Color.White, fontSize = size.sp, lineHeight = (size * 1.25f).sp, textAlign = TextAlign.Center, style = style,
                modifier = place.background(Color.Black.copy(alpha = bg / 100f)).padding(horizontal = (size / 2).dp, vertical = 2.dp),
            )
            // above where captions sit at the bottom, so the two don't cover each other
            notice?.let { text ->
                val small = (base * 0.7f).coerceAtLeast(13f)
                Text(
                    text, color = Color.White, fontSize = small.sp, lineHeight = (small * 1.3f).sp, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = (base * 4f).dp)
                        .background(Color(0xB3000000), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/** a place for the player's picture; it tells the player when it comes onto the screen or leaves it, and when it changes size */
private class PlayerHost(private val moved: (PlayerHost, Boolean) -> Unit) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    init {
        backgroundColor = UIColor.blackColor
        userInteractionEnabled = false
    }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        moved(this, window != null)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        // only when the size really changed: setting a frame lays things out again
        subviews.forEach { v -> (v as? UIView)?.takeIf { !CGRectEqualToRect(it.frame, bounds) }?.setFrame(bounds) }
    }
}

/**
 * The picture: an AVPlayerLayer that follows the view's size; taps go through to the controls.
 * Going to the home screen while it plays moves the video into a picture-in-picture window.
 */
private class PlayerView(player: AVPlayer) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    private val picture = AVPlayerLayer.playerLayerWithPlayer(player)
    val pip: AVPictureInPictureController? =
        if (AVPictureInPictureController.isPictureInPictureSupported()) AVPictureInPictureController(playerLayer = picture) else null

    init {
        backgroundColor = UIColor.blackColor
        userInteractionEnabled = false
        picture.videoGravity = AVLayerVideoGravityResizeAspect
        layer.addSublayer(picture)
        // Liminal (S-01): off until Settings are read; "Picture in picture when leaving the app" decides ([autoPip])
        pip?.canStartPictureInPictureAutomaticallyFromInline = false
    }

    fun ready(): Boolean = picture.readyForDisplay
    fun autoPip(on: Boolean) { pip?.canStartPictureInPictureAutomaticallyFromInline = on }
    fun pipPossible(): Boolean = pip?.pictureInPicturePossible == true
    fun pipActive(): Boolean = pip?.pictureInPictureActive == true
    /** the sound goes on in the background only with the picture taken off the player */
    fun detach() { picture.player = null }
    fun attach(p: AVPlayer) { picture.player = p }

    fun fill(on: Boolean) { picture.videoGravity = if (on) AVLayerVideoGravityResizeAspectFill else AVLayerVideoGravityResizeAspect }

    override fun layoutSubviews() {
        super.layoutSubviews()
        if (CGRectEqualToRect(picture.frame, bounds)) return
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        picture.frame = bounds
        CATransaction.commit()
    }
}

private class Cue(val start: Long, val end: Long, val text: String)

/** cues of a cleaned WebVTT (Vtt.clean: no tags, no overlaps) */
private fun parseVtt(src: String): List<Cue> {
    val out = ArrayList<Cue>()
    val rows = src.replace("\r\n", "\n").split('\n')
    var i = 0
    fun ms(t: String): Long {
        val p = t.trim().split(':')
        val (h, m, s) = if (p.size == 3) Triple(p[0].toLong(), p[1].toLong(), p[2]) else Triple(0L, p[0].toLong(), p[1])
        return (h * 3600 + m * 60) * 1000 + (s.toDouble() * 1000).toLong()
    }
    while (i < rows.size) {
        val row = rows[i]
        if ("-->" !in row) { i++; continue }
        val a = row.substringBefore("-->")
        val b = row.substringAfter("-->").trim().substringBefore(' ')
        i++
        val text = StringBuilder()
        while (i < rows.size && rows[i].isNotBlank()) { if (text.isNotEmpty()) text.append('\n'); text.append(rows[i].trim()); i++ }
        runCatching { out += Cue(ms(a), ms(b), text.toString()) }
    }
    return out
}
