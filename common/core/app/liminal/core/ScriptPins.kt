package app.liminal.core

/**
 * Liminal hardening (F-01, F-02, F-04): the JavaScript the app runs is exactly the audited copy
 * built into the app, checked against these hashes before it is evaluated. Nothing from GitHub,
 * from Files or from any other folder is loaded.
 *
 * The hashes are of the files' bytes with LF line ends (.gitattributes keeps them so on every
 * checkout). verify/ fails when ios/engine/engine.js or ios/patch/patch.js changes without a new pin
 * here, so a changed engine can't reach a build unreviewed.
 *
 * Provenance: upstream biolend83/tubehaus, branch ios-app, commit 63ccbfaa25f43c389a53efee94e8e420e0c45939
 * (audited in Phase 3.0, AUDIT-NATIVE-3.0.md).
 */
object ScriptPins {
    const val ENGINE_FILE = "engine"
    const val ENGINE_VERSION = 12
    const val ENGINE_SHA256 = "f0e1b3a0777da8b8758d9d4861bee54240cd99c65b3aa47e7457c283e81a68ca"

    const val PATCH_FILE = "patch"
    const val PATCH_VERSION = 0
    const val PATCH_SHA256 = "a98e480b9108a9d673e2de0c20a61f45b30c3f7a4c67fc11abc28da3140b4292"

    const val UPSTREAM_COMMIT = "63ccbfaa25f43c389a53efee94e8e420e0c45939"

    /** whether [bytes] are the pinned file */
    fun matches(bytes: ByteArray, sha256Hex: String): Boolean = Crypto.constantTimeEquals(Crypto.hex(Crypto.sha256(bytes)), sha256Hex)
}
