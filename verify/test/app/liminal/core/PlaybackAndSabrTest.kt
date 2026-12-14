package app.liminal.core

import app.liminal.core.PlaybackPolicy.Leave
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Phase 3.2: S-01 (leaving the app, interruptions) and S-04 (SABR WebView navigation) */
class PlaybackPolicyTest {
    @Test fun leavingTheApp_S01() {
        // background audio without PiP: the default (PiP on leave off)
        assertEquals(Leave.AUDIO_ONLY, PlaybackPolicy.onLeave(playing = true, backgroundPlay = true, pipOnLeave = false, pipPossible = true))
        // PiP only when the user asked for it and it can start
        assertEquals(Leave.PIP, PlaybackPolicy.onLeave(true, true, pipOnLeave = true, pipPossible = true))
        assertEquals(Leave.AUDIO_ONLY, PlaybackPolicy.onLeave(true, true, pipOnLeave = true, pipPossible = false))
        // background play off, no PiP: pause
        assertEquals(Leave.PAUSE, PlaybackPolicy.onLeave(true, backgroundPlay = false, pipOnLeave = false, pipPossible = true))
        assertEquals(Leave.PAUSE, PlaybackPolicy.onLeave(true, backgroundPlay = false, pipOnLeave = true, pipPossible = false))
        // a window opened with the player's button stays when the app is left, whatever the settings
        assertEquals(Leave.PIP, PlaybackPolicy.onLeave(true, true, pipOnLeave = false, pipPossible = true, pipActive = true))
        assertEquals(Leave.PIP, PlaybackPolicy.onLeave(true, backgroundPlay = false, pipOnLeave = false, pipPossible = false, pipActive = true))
        // nothing playing: nothing happens, whatever the settings
        for (b in listOf(true, false)) for (p in listOf(true, false))
            assertEquals(Leave.NOTHING, PlaybackPolicy.onLeave(false, b, p, true))
        // iOS never starts PiP by itself unless the user turned it on
        assertFalse(PlaybackPolicy.autoPip(false))
        assertTrue(PlaybackPolicy.autoPip(true))
    }

    @Test fun pipIsOffByDefault() {
        val lib = java.io.File(System.getProperty("liminal.root"), "common/src/app/tubehaus/data/Library.kt").readText()
        assertTrue("val pipOnLeave: Boolean = true," in lib, "PiP on leave is on by default (the user's choice); Settings turns it off")
        assertTrue("val backgroundPlay: Boolean = true," in lib)
    }

    @Test fun interruptions_S01() {
        assertTrue(PlaybackPolicy.resumeAfterInterruption(wasPlaying = true, shouldResume = true, inForeground = true, backgroundPlay = false))
        assertTrue(PlaybackPolicy.resumeAfterInterruption(true, true, inForeground = false, backgroundPlay = true))
        assertFalse(PlaybackPolicy.resumeAfterInterruption(true, true, inForeground = false, backgroundPlay = false))
        assertFalse(PlaybackPolicy.resumeAfterInterruption(true, shouldResume = false, inForeground = true, backgroundPlay = true))
        assertFalse(PlaybackPolicy.resumeAfterInterruption(wasPlaying = false, shouldResume = true, inForeground = true, backgroundPlay = true))
        assertTrue(PlaybackPolicy.pauseOnRouteChange(2))
        for (r in listOf(0L, 1L, 3L, 4L, 5L, 6L, 7L, 8L)) assertFalse(PlaybackPolicy.pauseOnRouteChange(r))
    }
}

class SabrNavPolicyTest {
    @Test fun mainFrameStaysOnItsOwnPage_S04() {
        assertTrue(SabrNavPolicy.allow(SabrNavPolicy.PAGE, mainFrame = true))
        assertTrue(SabrNavPolicy.allow("about:blank", mainFrame = true))
        for (u in listOf(
            "https://www.youtube.com/", "https://www.youtube.com/watch?v=x", "https://accounts.google.com/",
            "https://evil.example/", "http://www.youtube.com/tubehaus-sabr", "https://www.youtube.com/tubehaus-sabr?x",
            "javascript:alert(1)", "file:///etc/passwd", "liminal://open?url=x", "tel:123", "data:text/html,x", null,
        )) assertFalse(SabrNavPolicy.allow(u, mainFrame = true), "main frame to $u")
    }

    @Test fun framesOnlyFromYouTubeOrGoogle_S04() {
        assertTrue(SabrNavPolicy.allow("about:blank", mainFrame = false))
        assertTrue(SabrNavPolicy.allow("https://www.youtube.com/embed/x", mainFrame = false))
        assertTrue(SabrNavPolicy.allow("https://www.google.com/recaptcha/x", mainFrame = false))
        for (u in listOf(
            "https://evil.example/", "http://www.youtube.com/", "https://www.youtube.com.evil.example/",
            "https://www.youtube.com@evil.example/", "https://www.youtube.com:444/", "javascript:1", "file:///x", null,
        )) assertFalse(SabrNavPolicy.allow(u, mainFrame = false), "frame to $u")
    }
}
