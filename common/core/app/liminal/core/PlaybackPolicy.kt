package app.liminal.core

/**
 * Liminal Phase 3.2 (S-01): what the iOS player does when the app leaves the screen, and after an audio
 * interruption (a call, Siri, an alarm). Pure Kotlin so the rules are tested on the JVM (verify/); the
 * iOS side (IosPlayer) only carries them out.
 *
 * Background audio no longer depends on picture in picture: with PiP off (the default), the video layer
 * is detached from the player so iOS keeps the sound going (category .playback + UIBackgroundModes audio).
 */
object PlaybackPolicy {
    /** above 2x: has playback stopped to load so often, or so long, that the speed isn't being kept? */
    class SpeedStalls {
        private val stalls = ArrayDeque<Long>()
        private var told = false

        /** a new stop to load at [nowMs], above 2x; true when it is time to say so (once until [reset]) */
        fun stalled(nowMs: Long): Boolean {
            stalls.addLast(nowMs)
            while (nowMs - stalls.first() > 30_000) stalls.removeFirst()
            return !told && stalls.size >= 3 && true.also { told = true }
        }

        /** one stop has lasted long; true when it is time to say so */
        fun stuck(): Boolean = !told && true.also { told = true }

        fun reset() { stalls.clear(); told = false }
    }

    enum class Leave {
        /** nothing was playing: nothing to do */
        NOTHING,
        /** the user wants the small window, and the device can show it: iOS starts PiP itself */
        PIP,
        /** keep the sound: detach the picture so AVPlayer isn't paused with the hidden layer */
        AUDIO_ONLY,
        /** background play is off: pause */
        PAUSE,
    }

    /**
     * [pipPossible]: AVPictureInPictureController exists and says it could start now.
     * PiP is used only when the user turned it on ([pipOnLeave]), never just to keep the sound.
     */
    fun onLeave(playing: Boolean, backgroundPlay: Boolean, pipOnLeave: Boolean, pipPossible: Boolean): Leave = when {
        !playing -> Leave.NOTHING
        pipOnLeave && pipPossible -> Leave.PIP
        backgroundPlay -> Leave.AUDIO_ONLY
        else -> Leave.PAUSE
    }

    /** whether iOS may start PiP by itself when the app goes to the background */
    fun autoPip(pipOnLeave: Boolean): Boolean = pipOnLeave

    /**
     * After an interruption ends: resume only if it was playing when the interruption began, iOS says it
     * should resume (not after a call the user hung up into another app's audio), and the app may play
     * at all now (in the foreground, or background play on).
     */
    fun resumeAfterInterruption(wasPlaying: Boolean, shouldResume: Boolean, inForeground: Boolean, backgroundPlay: Boolean): Boolean =
        wasPlaying && shouldResume && (inForeground || backgroundPlay)

    /** AVAudioSessionRouteChangeReason: 2 = old device unavailable (headphones unplugged, Bluetooth gone) → pause */
    fun pauseOnRouteChange(reason: Long): Boolean = reason == 2L
}
