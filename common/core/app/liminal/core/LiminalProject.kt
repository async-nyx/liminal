package app.liminal.core

/**
 * Who Liminal is, in one place (Phase 3.1, project independence).
 *
 * Liminal is a fork of TubeHaus, managed independently: nothing here points the app at a service
 * upstream controls. Liminal's own endpoints stay empty, which turns the feature off, until the
 * owner creates and approves Liminal's own repository and release channel.
 * Credit to the original project is kept, as GPL-3.0 requires, in About → Licenses and source
 * (ui/Licenses.kt) and in NOTICE.md.
 */
object LiminalProject {
    const val NAME = "Liminal"
    const val LICENSE = "GPL-3.0-only"

    /** Liminal's own source repository; "" until publishing it is approved */
    const val SOURCE_URL = ""
    /** Liminal's own GitHub Releases API (…/releases?per_page=30); "" = the app never checks for updates */
    const val RELEASES_API = ""
    /** Liminal's own (later: signed) InnerTube client list; "" = only the list built into the app */
    const val CLIENTS_URL = ""

    /** the project Liminal is forked from: credited, never contacted by the app */
    const val UPSTREAM_NAME = "TubeHaus"
    const val UPSTREAM_AUTHOR = "biolend83"
    const val UPSTREAM_URL = "https://github.com/biolend83/tubehaus"
    const val UPSTREAM_COMMIT = ScriptPins.UPSTREAM_COMMIT

    val updatesConfigured: Boolean get() = RELEASES_API.isNotEmpty()
}
