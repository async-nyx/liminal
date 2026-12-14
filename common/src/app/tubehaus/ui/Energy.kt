package app.tubehaus.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * Set by the phone when it runs hot (thermal state serious or worse) or is in Low Power Mode: work nobody
 * asked for waits (pictures and streams fetched ahead, channel pictures). Quality and motion stay as they are.
 */
object Energy {
    var saving by mutableStateOf(false)
    /** the app is in the background: what only keeps the screen up to date stops asking */
    var away by mutableStateOf(false)

    /**
     * [block] now and every [everyMs] after, but only while the app is on screen and not saving power: no
     * timer is left running otherwise, and one that came due meanwhile runs on return.
     */
    suspend fun whileHere(everyMs: Long, block: suspend () -> Unit) {
        while (true) {
            snapshotFlow { !away && !saving }.first { it }
            block()
            delay(everyMs)
        }
    }
}
