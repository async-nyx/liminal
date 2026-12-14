package app.liminal.core

/**
 * The sound-only list inside an HLS master list (`#EXT-X-MEDIA:TYPE=AUDIO` with an address of its own), for
 * playing with the screen off without fetching any picture. Null when there is none to be sure of: the
 * caller keeps the full list then, asked at a small size.
 */
object AudioRendition {
    private val attribute = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")

    private class Row(val group: String, val lang: String, val isDefault: Boolean, val uri: String)

    private fun rows(master: String): List<Row> = master.lineSequence()
        .filter { it.startsWith("#EXT-X-MEDIA:") }
        .mapNotNull { line ->
            val a = attribute.findAll(line.substringAfter(':')).associate { it.groupValues[1] to it.groupValues[2].removeSurrounding("\"") }
            val uri = a["URI"]
            if (a["TYPE"] != "AUDIO" || uri.isNullOrEmpty()) null
            else Row(a["GROUP-ID"].orEmpty(), a["LANGUAGE"].orEmpty().substringBefore('-').lowercase(), a["DEFAULT"] == "YES", uri)
        }.toList()

    /**
     * [lang]: the language the video is heard in (its original track), or null. The best group of that
     * language; without one, of the list's default; with a single language, of that.
     */
    fun pick(master: String, masterUrl: String, lang: String?): String? {
        val all = rows(master)
        if (all.isEmpty()) return null
        val want = lang?.substringBefore('-')?.lowercase()
        val same = all.filter { want != null && it.lang == want }
            .ifEmpty { all.filter { it.isDefault } }
            .ifEmpty { if (all.map { it.lang }.distinct().size == 1) all else emptyList() }
        // YouTube's groups are numbers, the higher the better (233 is the small one, 234 the full one)
        val best = same.withIndex().maxByOrNull { (i, r) -> (r.group.toIntOrNull() ?: 0) * 1000 + i }?.value ?: return null
        return resolve(masterUrl, best.uri)
    }

    private fun resolve(base: String, uri: String): String = when {
        "://" in uri -> uri
        uri.startsWith("/") -> base.substringBefore("://") + "://" + base.substringAfter("://").substringBefore('/') + uri
        else -> base.substringBefore('?').substringBeforeLast('/') + "/" + uri
    }
}
