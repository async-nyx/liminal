package app.liminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScrollPolicyTest {
    @Test fun loadsFurtherAheadTheFasterTheScroll() {
        assertEquals(6, ScrollPolicy.ahead(1, 0f))
        assertTrue(ScrollPolicy.ahead(3, 8f) > ScrollPolicy.ahead(3, 1f))
        assertEquals(30, ScrollPolicy.ahead(6, 100f))
    }

    @Test fun picturesStopInAFlingAndShrinkOnMeteredData() {
        assertEquals(0, ScrollPolicy.pictures(30f, false))
        assertEquals(3, ScrollPolicy.pictures(2f, true))
        assertTrue(ScrollPolicy.pictures(5f, false) in 6..12)
    }

    @Test fun asksAgainAFewTimesAndThenStops() {
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L), (0..3).map { ScrollPolicy.againMs(it) })
        assertNull(ScrollPolicy.againMs(4))
    }

    @Test fun onlyAStillTapOnAStillListOpens() {
        assertFalse(ScrollPolicy.accidentalTap(false, 5_000, 3f, 8f, false))
        assertTrue(ScrollPolicy.accidentalTap(true, 5_000, 0f, 8f, false))
        assertTrue(ScrollPolicy.accidentalTap(false, 40, 0f, 8f, false))
        assertTrue(ScrollPolicy.accidentalTap(false, 5_000, 12f, 8f, false))
        assertTrue(ScrollPolicy.accidentalTap(false, 5_000, 0f, 8f, true))
    }
}
