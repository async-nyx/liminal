package app.liminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadResumeTest {
    @Test fun takesUpLiveTasksRestartsLostOnesAndCancelsStrangers() {
        val p = DownloadResume.plan(mapOf("a" to 1, "b" to 1, "c" to 3, "d" to 1), live = setOf("a", "x"), saved = setOf("d"))
        assertEquals(listOf("a"), p.adopt)
        assertEquals(listOf("b"), p.restart)
        assertEquals(listOf("x"), p.cancel)
        assertEquals(listOf("d", "c"), p.drop)
    }

    @Test fun aSavedVideosLeftoverTaskIsCancelled() {
        assertEquals(listOf("d"), DownloadResume.plan(mapOf("d" to 1), setOf("d"), setOf("d")).cancel)
    }

    @Test fun onlyASystemCancelKeepsTheEntry() {
        assertTrue(DownloadResume.keepAfterError(-999, userCancelled = false))
        assertFalse(DownloadResume.keepAfterError(-999, userCancelled = true))
        assertFalse(DownloadResume.keepAfterError(-1100, userCancelled = false))
    }
}
