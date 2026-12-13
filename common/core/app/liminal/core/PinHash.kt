package app.liminal.core

/**
 * Liminal hardening (F-08): the PIN that guards a person's profile on a shared device.
 *
 * Stored as "p2$<iterations>$<salt hex>$<hash hex>" (PBKDF2-HMAC-SHA256, a 16-byte random salt per
 * PIN). The old TubeHaus format (plain SHA-256 of "tubehaus-person:<id>:<pin>") is still accepted so
 * nobody is locked out, and is replaced by the new format the first time the right PIN is typed.
 *
 * A short PIN can always be guessed offline by someone who already has the app's files; the real
 * protection is [PinGuard] (time between tries) plus keeping the hashes out of plain files on iOS
 * (data/Secrets → Keychain). A PIN separates profiles; it is not encryption.
 */
object PinHash {
    /** about 50–150 ms on a recent iPhone in plain Kotlin; called off the main thread where possible */
    const val ITERATIONS = 20_000
    private const val PREFIX = "p2$"

    fun make(id: String, pin: String, salt: ByteArray, iterations: Int = ITERATIONS): String {
        require(salt.size >= 16)
        val dk = Crypto.pbkdf2Sha256(material(id, pin), salt, iterations)
        return "$PREFIX$iterations$" + Crypto.hex(salt) + "$" + Crypto.hex(dk)
    }

    private fun material(id: String, pin: String) = "liminal-person:$id:$pin".encodeToByteArray()

    fun legacy(id: String, pin: String): String = Crypto.hex(Crypto.sha256("tubehaus-person:$id:$pin".encodeToByteArray()))

    fun isCurrent(stored: String) = stored.startsWith(PREFIX)

    fun verify(id: String, pin: String, stored: String): Boolean {
        if (!isCurrent(stored)) return Crypto.constantTimeEquals(legacy(id, pin), stored)
        val parts = stored.split('$')
        if (parts.size != 4) return false
        val iterations = parts[1].toIntOrNull()?.takeIf { it in 1..10_000_000 } ?: return false
        val salt = Crypto.unhex(parts[2])?.takeIf { it.size >= 16 } ?: return false
        val want = parts[3]
        val got = Crypto.hex(Crypto.pbkdf2Sha256(material(id, pin), salt, iterations))
        return Crypto.constantTimeEquals(got, want)
    }
}

/**
 * Time between PIN tries (F-08): the first four wrong PINs cost nothing, then the wait grows to a
 * quarter of an hour. The count is per person and kept with their profile; a right PIN clears it.
 */
object PinGuard {
    const val FREE_TRIES = 4

    /** milliseconds to wait after [failures] wrong PINs in a row */
    fun waitAfter(failures: Int): Long = when {
        failures <= FREE_TRIES -> 0L
        failures == 5 -> 30_000L
        failures == 6 -> 60_000L
        failures == 7 -> 5 * 60_000L
        else -> 15 * 60_000L
    }

    /** whether a try is allowed at [now], given the failures so far and when the last one was */
    fun allowed(failures: Int, lastFailureAt: Long, now: Long): Boolean = now - lastFailureAt >= waitAfter(failures) || now < lastFailureAt

    /** milliseconds left before the next try is allowed (0: now) */
    fun remaining(failures: Int, lastFailureAt: Long, now: Long): Long =
        if (now < lastFailureAt) 0L else maxOf(0L, waitAfter(failures) - (now - lastFailureAt))
}
