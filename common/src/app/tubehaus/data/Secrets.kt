package app.tubehaus.data

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * Liminal hardening (Phase 3.1, F-07, F-08): secrets stay out of the app's JSON files.
 *
 * On iOS the Swift side installs a Keychain vault ([Secrets.vault], ios/app/KeychainVault.swift) before
 * the first file is read: items of class generic password, accessible after the first unlock on this
 * device only (never in an iCloud or computer backup, never moved to another device). The JSON files
 * then hold empty strings where the secrets were. Where no vault is installed (the desktop playground)
 * nothing changes.
 *
 * A file written by an older version still has its secrets in plain text: they are read from it, moved
 * into the vault and the file is written again without them, the first time it is loaded.
 */
interface SecretVault {
    /** the secret stored under [key], or null */
    fun read(key: String): String?
    /** stores [value] under [key] (null or "" deletes it); false when the system refused */
    fun write(key: String, value: String?): Boolean
}

object Secrets {
    /** set once by the platform at start, before the Store opens its files */
    var vault: SecretVault? = null
}

/** which fields of a file's value are secrets: [take] blanks them (and gives them), [put] fills them back */
interface SecretFields<T> {
    val names: List<String>
    fun take(v: T): Pair<T, Map<String, String>>
    fun put(v: T, secrets: Map<String, String>): T
}

/** Settings: the connected server's password, sign-in token and extra headers, and the AI service's key */
object SettingsSecrets : SecretFields<Settings> {
    override val names = listOf("serverPass", "serverToken", "serverHeaders", "aiKey")

    override fun take(v: Settings): Pair<Settings, Map<String, String>> =
        v.copy(serverPass = "", serverToken = "", serverHeaders = "", aiKey = "") to
            mapOf("serverPass" to v.serverPass, "serverToken" to v.serverToken, "serverHeaders" to v.serverHeaders, "aiKey" to v.aiKey)
                .filterValues { it.isNotEmpty() }

    override fun put(v: Settings, secrets: Map<String, String>): Settings = v.copy(
        serverPass = v.serverPass.ifEmpty { secrets["serverPass"] ?: "" },
        serverToken = v.serverToken.ifEmpty { secrets["serverToken"] ?: "" },
        serverHeaders = v.serverHeaders.ifEmpty { secrets["serverHeaders"] ?: "" },
        aiKey = v.aiKey.ifEmpty { secrets["aiKey"] ?: "" },
    )
}

/** People: the PIN hashes */
object PeopleSecrets : SecretFields<People> {
    private val pinsSer = MapSerializer(String.serializer(), String.serializer())
    override val names = listOf("pins")

    override fun take(v: People): Pair<People, Map<String, String>> =
        v.copy(pins = emptyMap()) to (if (v.pins.isEmpty()) emptyMap() else mapOf("pins" to storeJson.encodeToString(pinsSer, v.pins)))

    override fun put(v: People, secrets: Map<String, String>): People {
        if (v.pins.isNotEmpty()) return v
        val pins = secrets["pins"]?.let { runCatching { storeJson.decodeFromString(pinsSer, it) }.getOrNull() } ?: return v
        return v.copy(pins = pins)
    }
}
