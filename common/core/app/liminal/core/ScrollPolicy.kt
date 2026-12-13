package app.liminal.core

/** What lists do while they are scrolled: how far ahead to load, when to ask again, which taps were not meant. */
object ScrollPolicy {
    /** how many items before the end the next page is asked for: two screens, and what two seconds of this speed cover */
    fun ahead(visible: Int, itemsPerSecond: Float): Int =
        (maxOf(visible, 1) * 2 + (maxOf(itemsPerSecond, 0f) * 2f).toInt()).coerceIn(MIN_AHEAD, MAX_AHEAD)

    /** pictures fetched ahead of the screen: none in a fling that passes them before they arrive */
    fun pictures(itemsPerSecond: Float, metered: Boolean): Int = when {
        itemsPerSecond > TOO_FAST -> 0
        metered -> 3
        else -> (6 + itemsPerSecond.toInt()).coerceAtMost(12)
    }

    /** still at the end with nothing new: when to ask again; null: stop until the list moves */
    fun againMs(asked: Int): Long? = if (asked in 0 until ASKS) 2_000L shl asked else null

    /**
     * A finger that went down and up without becoming a drag, on a list: was it meant to open what was under it?
     * Not when it stopped a moving list, followed one at once, slid more than a resting finger does, or the
     * item under it was replaced meanwhile.
     */
    fun accidentalTap(wasScrolling: Boolean, msSinceScroll: Long, moved: Float, restSlop: Float, itemChanged: Boolean): Boolean =
        wasScrolling || msSinceScroll < SETTLE_MS || moved > restSlop || itemChanged

    const val SETTLE_MS = 120L
    private const val MIN_AHEAD = 6
    private const val MAX_AHEAD = 30
    private const val TOO_FAST = 14f
    private const val ASKS = 4
}
