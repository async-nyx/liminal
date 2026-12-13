package app.liminal.core

/**
 * The Liminal-signed engine update channel: DESIGN ONLY, NOT ACTIVE in the first IPA ([ENABLED] is
 * false and nothing calls [decide] from the app). The full design is docs/liminal/ENGINE-UPDATE-CHANNEL.md.
 *
 * What it does when it is switched on in a later phase:
 *  1. fetch a small manifest (JSON) and its detached Ed25519 signature from Liminal's own release
 *     host (a static file on GitHub Releases or Pages: no paid server);
 *  2. [decide]: signature by a key built into the app, the same channel and artifact, a version above
 *     everything installed or ever accepted (no rollback), an app build inside the manifest's range,
 *     a size limit;
 *  3. download the file, check its size and SHA-256 against the manifest ([acceptPayload]);
 *  4. write it to a staging file, then rename over the active one (atomic), keeping the previous one
 *     as last-known-good; the first run must pass the engine self-test, or the last-known-good (in the
 *     end the built-in audited copy) comes back.
 *
 * Kept free of platform code so the decision logic is tested on the JVM (verify/).
 */
object UpdateChannel {
    const val ENABLED = false
    const val MAX_ARTIFACT_BYTES = 2L * 1024 * 1024

    data class Manifest(
        val channel: String,          // "stable"
        val artifact: String,         // "engine" or "patch"
        val version: Int,             // ENGINE_VERSION / PATCH_VERSION inside the file
        val sha256: String,           // of the file's bytes
        val size: Long,
        val minAppBuild: Int,         // CFBundleVersion range the file is made for
        val maxAppBuild: Int,
        val bridgePolicy: Int,        // the BridgePolicy revision it needs; must be <= the app's
        val keyId: String,            // which built-in public key signed it
    )

    /** checks a detached signature over the manifest's exact bytes (Ed25519 on iOS, through CryptoKit, when enabled) */
    fun interface Verifier {
        fun verify(keyId: String, message: ByteArray, signature: ByteArray): Boolean
    }

    sealed class Decision {
        data class Accept(val manifest: Manifest) : Decision()
        data class Reject(val reason: String) : Decision()
    }

    const val BRIDGE_POLICY_REVISION = 1

    /**
     * [highestAccepted]: the highest version ever accepted for this artifact (kept apart from the file
     * itself, so deleting the file doesn't reopen older versions); [installed]: the version running now.
     */
    fun decide(
        manifestBytes: ByteArray,
        signature: ByteArray,
        manifest: Manifest,
        expectedChannel: String,
        expectedArtifact: String,
        installed: Int,
        highestAccepted: Int,
        appBuild: Int,
        knownKeys: Set<String>,
        verifier: Verifier,
    ): Decision {
        if (!ENABLED_FOR_TESTS && !ENABLED) return Decision.Reject("channel disabled")
        if (manifest.keyId !in knownKeys) return Decision.Reject("unknown key")
        if (!verifier.verify(manifest.keyId, manifestBytes, signature)) return Decision.Reject("bad signature")
        if (manifest.channel != expectedChannel) return Decision.Reject("wrong channel")
        if (manifest.artifact != expectedArtifact) return Decision.Reject("wrong artifact")
        if (manifest.version <= maxOf(installed, highestAccepted)) return Decision.Reject("not newer (rollback refused)")
        if (appBuild < manifest.minAppBuild || appBuild > manifest.maxAppBuild) return Decision.Reject("not for this app build")
        if (manifest.bridgePolicy > BRIDGE_POLICY_REVISION) return Decision.Reject("needs a newer bridge policy")
        if (manifest.size <= 0 || manifest.size > MAX_ARTIFACT_BYTES) return Decision.Reject("bad size")
        if (manifest.sha256.length != 64 || Crypto.unhex(manifest.sha256) == null) return Decision.Reject("bad hash")
        return Decision.Accept(manifest)
    }

    /** the downloaded file is the one the signed manifest names */
    fun acceptPayload(manifest: Manifest, payload: ByteArray): Boolean =
        payload.size.toLong() == manifest.size && ScriptPins.matches(payload, manifest.sha256)

    /** only the tests in verify/ turn the decision logic on; the app never does in this phase */
    internal var ENABLED_FOR_TESTS = false
}
