package app.liminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TickPolicyTest {
    private fun tick(starting: Boolean = false, failed: Boolean = false, playing: Boolean = false, buffering: Boolean = false, background: Boolean = false) =
        PlaybackPolicy.tickMs(starting, failed, playing, buffering, background)

    @Test fun nothingWakesWhenPausedOrFailed() {
        assertNull(tick())
        assertNull(tick(background = true))
        assertNull(tick(failed = true, starting = true))
    }

    @Test fun readsWhileSomethingChangesByItself() {
        assertEquals(30, tick(starting = true))
        assertEquals(500, tick(starting = true, background = true))
        assertEquals(250, tick(playing = true))
        assertEquals(500, tick(playing = true, background = true))
        assertEquals(500, tick(buffering = true))
    }
}
