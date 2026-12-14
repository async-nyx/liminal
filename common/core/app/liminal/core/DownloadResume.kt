package app.liminal.core

/** What becomes of downloads that were on their way when the app was last there. */
object DownloadResume {
    /** tries a download gets over launches before it is given up (each start may fetch from the beginning) */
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

    /** NSURLErrorCancelled: the user's own cancel ends a download; iOS cancelling it (app swiped away) keeps it for later */
    fun keepAfterError(code: Long, userCancelled: Boolean): Boolean = code == -999L && !userCancelled
}
