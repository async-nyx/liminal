package app.liminal.core

/**
 * What is written when the app leaves the screen, to come back to the same place after iOS has ended it:
 * the time, then one record a line, its fields split by tabs.
 */
object RestoreCodec {
    /** older than this, the app starts afresh */
    const val MAX_AGE_MS = 24 * 3600_000L
    private const val HEAD = "liminal-restore 1"

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    fun encode(savedAtMs: Long, records: List<List<String>>): String =
        (listOf("$HEAD\t$savedAtMs") + records.map { r -> r.joinToString("\t", transform = ::clean) }).joinToString("\n")

    /** null when there is nothing to restore: not ours, too old, or from the future */
    fun decode(text: String, nowMs: Long): List<List<String>>? {
        val lines = text.split('\n')
        val head = lines.first().split('\t')
        val at = head.getOrNull(1)?.toLongOrNull()
        if (head[0] != HEAD || at == null || nowMs - at !in 0..MAX_AGE_MS) return null
        return lines.drop(1).filter { it.isNotEmpty() }.map { it.split('\t') }
    }
}
