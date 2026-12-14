package app.liminal.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RestoreCodecTest {
    @Test fun comesBackAsWritten() {
        val r = listOf(listOf("screen", "Home"), listOf("video", "id", "a title", "", "90"))
        assertEquals(r, RestoreCodec.decode(RestoreCodec.encode(1000, r), 2000))
    }

    @Test fun separatorsInsideAFieldDoNotSplitIt() {
        val back = RestoreCodec.decode(RestoreCodec.encode(1, listOf(listOf("screen", "Search", "a\tb\nc"))), 1)
        assertEquals(listOf(listOf("screen", "Search", "a b c")), back)
    }

    @Test fun oldForeignOrFutureTextIsIgnored() {
        assertNull(RestoreCodec.decode(RestoreCodec.encode(0, emptyList()), RestoreCodec.MAX_AGE_MS + 1))
        assertNull(RestoreCodec.decode(RestoreCodec.encode(5000, emptyList()), 1000))
        assertNull(RestoreCodec.decode("", 1000))
        assertNull(RestoreCodec.decode("something else\t1", 1000))
    }
}
