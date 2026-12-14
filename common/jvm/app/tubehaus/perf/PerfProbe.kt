package app.tubehaus.perf

/**
 * The desktop side of the performance recorder: nothing. Phase 3.3 measures on the iPhone only
 * (common/ios PerfProbe); a desktop or simulator number never stands in for the phone's.
 */
object PerfProbe {
    fun diagnosticsBuild(): Boolean = false
    fun isMain(): Boolean = false
    fun device(): String = "desktop"
    fun start(heatOnly: Boolean) {}
    fun stop() {}
    fun memory(): String = ""
    fun snapshot(): String = ""
    fun system(): List<String> = emptyList()
}
