package app.liminal.core

/** What becomes of downloads that were on their way when the app was last there. */
object DownloadResume {
    /** tries a download gets over launches before it is given up (a start may have to fetch from the beginning) */
    const val TRIES = 3

    class Plan(
        /** iOS still has the task: take it up again */
        val adopt: List<String>,
        /** the task is gone: start the download again */
        val restart: List<String>,
        /** tasks iOS holds that nothing here asked for */
        val cancel: List<String>,
        /** entries to forget: saved meanwhile, or tried too often */
        val drop: List<String>,
    )

    /** [pending]: id to the times it has been started; [live]: ids of the session's tasks; [saved]: ids already on the device */
    fun plan(pending: Map<String, Int>, live: Set<String>, saved: Set<String>): Plan {
        val adopt = pending.keys.filter { it in live && it !in saved }
        val gone = pending.keys.filter { it !in live && it !in saved }
        return Plan(
            adopt = adopt,
            restart = gone.filter { pending.getValue(it) < TRIES },
            cancel = live.filter { it !in adopt },
            drop = pending.keys.filter { it in saved } + gone.filter { pending.getValue(it) >= TRIES },
        )
    }

    /** NSURLError: timed out, connection lost, offline, roaming off, call in progress, mobile data not allowed */
    private val networkLost = setOf(-1001L, -1005L, -1009L, -1018L, -1019L, -1020L)

    /**
     * Whether a download that ended with this error is kept, with what it already fetched, for later: a lost
     * network, or NSURLErrorCancelled that was iOS's own (app swiped away). The user's cancel ends it.
     */
    fun keepAfterError(code: Long, userCancelled: Boolean): Boolean = !userCancelled && (code == -999L || code in networkLost)

    /**
     * Whether to go on from the part already on the device: there is one, its lists can be asked for again
     * from that part alone ([resumable]: no headers of our own, no lists made here), and YouTube's addresses
     * in it still have a minute to live ([expiresAt] and [nowSec] in epoch seconds).
     */
    fun fromPartial(hasPartial: Boolean, resumable: Boolean, expiresAt: Long, nowSec: Long): Boolean =
        hasPartial && resumable && nowSec < expiresAt - 60
}
