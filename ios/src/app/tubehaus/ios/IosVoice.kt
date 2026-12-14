package app.tubehaus.ios

import app.tubehaus.ui.VoiceProblem
import app.tubehaus.ui.VoiceSearch
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionCategoryRecord
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive
import platform.Foundation.NSLocale
import platform.Foundation.localeIdentifier
import platform.Speech.SFSpeechAudioBufferRecognitionRequest
import platform.Speech.SFSpeechRecognitionTask
import platform.Speech.SFSpeechRecognizer
import platform.Speech.SFSpeechRecognizerAuthorizationStatus
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Voice search with Apple's recognizer: on the iPhone itself where iOS has the language there, else
 * Apple's server (the permission's text says so). The microphone is open only while listening; the
 * audio session goes back to playback after.
 */
class IosVoice : VoiceSearch {
    private var engine: AVAudioEngine? = null
    private var request: SFSpeechAudioBufferRecognitionRequest? = null
    private var task: SFSpeechRecognitionTask? = null
    private val scope = MainScope()
    private var timer: Job? = null
    /** raised by every start and end: an answer for an earlier one is dropped */
    private var turn = 0
    private var words = ""
    private var heard: ((String, Boolean) -> Unit)? = null
    private var failed: ((VoiceProblem) -> Unit)? = null

    override fun start(locale: String, heard: (String, Boolean) -> Unit, failed: (VoiceProblem) -> Unit) {
        cancel()
        val mine = turn
        this.heard = heard
        this.failed = failed
        words = ""
        SFSpeechRecognizer.requestAuthorization { status ->
            main {
                if (mine != turn) return@main
                if (status != SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized) fail(VoiceProblem.Denied)
                else AVAudioSession.sharedInstance().requestRecordPermission { ok ->
                    main { if (mine == turn) { if (ok) listen(locale, mine) else fail(VoiceProblem.Denied) } }
                }
            }
        }
    }

    private fun listen(locale: String, mine: Int) {
        // a language Apple doesn't recognise has no recognizer at all
        if (SFSpeechRecognizer.supportedLocales().none { (it as? NSLocale)?.localeIdentifier?.replace('_', '-') == locale }) return fail(VoiceProblem.Unavailable)
        val recognizer = SFSpeechRecognizer(locale = NSLocale(localeIdentifier = locale))
        if (!recognizer.available) return fail(VoiceProblem.Unavailable)
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryRecord, error = null)
        session.setActive(true, error = null)
        val engine = AVAudioEngine()
        this.engine = engine
        val input = engine.inputNode
        val format = input.outputFormatForBus(0u)
        // no microphone to hear (a tap on such a format ends the app)
        if (format.sampleRate <= 0.0 || format.channelCount == 0u) return fail(VoiceProblem.Unavailable)
        val request = SFSpeechAudioBufferRecognitionRequest()
        this.request = request
        request.shouldReportPartialResults = true
        if (recognizer.supportsOnDeviceRecognition) request.requiresOnDeviceRecognition = true
        input.installTapOnBus(0u, 1024u, format) { buffer, _ -> if (buffer != null) request.appendAudioPCMBuffer(buffer) }
        engine.prepare()
        if (!engine.startAndReturnError(null)) return fail(VoiceProblem.Unavailable)
        task = recognizer.recognitionTaskWithRequest(request) { result, error ->
            val text = result?.bestTranscription?.formattedString
            val last = result?.isFinal() == true
            main {
                if (mine != turn) return@main
                if (text != null) {
                    words = text
                    if (last) return@main done()
                    heard?.invoke(text, false)
                    finishAfter(1_500)
                }
                if (error != null) done()
            }
        }
        finishAfter(7_000)
    }

    private fun finishAfter(ms: Long) {
        timer?.cancel()
        timer = scope.launch { delay(ms); finish() }
    }

    override fun finish() {
        if (heard == null) return
        // still asking for permission: nothing was heard
        if (request == null) return done()
        closeMicrophone()
        request?.endAudio()
        // the recognizer's last answer, or what there is if it doesn't come
        timer?.cancel()
        timer = scope.launch { delay(2_000); done() }
    }

    override fun cancel() {
        turn++
        timer?.cancel()
        task?.cancel()
        closeMicrophone()
        task = null
        request = null
        heard = null
        failed = null
    }

    private fun done() {
        val answer = heard
        val none = failed
        val text = words
        cancel()
        if (text.isBlank()) none?.invoke(VoiceProblem.Nothing) else answer?.invoke(text, true)
    }

    private fun fail(why: VoiceProblem) {
        val tell = failed
        cancel()
        tell?.invoke(why)
    }

    private fun closeMicrophone() {
        val e = engine ?: return
        engine = null
        e.inputNode.removeTapOnBus(0u)
        e.stop()
        val session = AVAudioSession.sharedInstance()
        session.setActive(false, withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, error = null)
        session.setCategory(AVAudioSessionCategoryPlayback, error = null)
    }

    private fun main(block: () -> Unit) = dispatch_async(dispatch_get_main_queue()) { block() }
}
