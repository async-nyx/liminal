# Liminal engine update channel — design (not active)

Status: **design only**. `UpdateChannel.ENABLED = false`, and nothing in the app calls `decide()`.
The first IPA runs only the bundled, audited `engine.js` and `patch.js`, whose SHA-256 is pinned in
`common/core/app/liminal/core/ScriptPins.kt`. This document describes how a later phase can ship engine
fixes without reinstalling, and without giving any third party, upstream included, a way to change
what the installed app runs.

## Goals

| Goal | How |
|---|---|
| Only Liminal-reviewed code runs | Detached **Ed25519** signature over the manifest bytes; public key(s) compiled into the app (`knownKeys`); verified with CryptoKit `Curve25519.Signing` |
| No rollback | `version > max(installed, highestAccepted)`; `highestAccepted` is stored apart from the file (Keychain), so deleting the file doesn't reopen old versions |
| Atomic update | Download → staging file → size + SHA-256 check (`acceptPayload`) → `rename()` over the active file; previous file kept as last-known-good |
| Compatibility | Manifest carries `minAppBuild..maxAppBuild` (CFBundleVersion) and the `BridgePolicy` revision it needs; refused if newer than the app's |
| Recovery | First run after an update must pass the engine self-test (search + player response parse). On failure: last-known-good, then the bundled pinned copy. The bundled copy can never be deleted (it is in the signed app bundle) |
| No paid server | Manifest, signature and file are static files on GitHub Releases (or Pages) of Liminal's own repository |
| Bounded | File ≤ 2 MB; manifest fetched over HTTPS only, from one fixed host, through `engineClient` (no cookies, no cache, no redirects) |

## Manifest

```json
{ "channel": "stable", "artifact": "engine", "version": 13,
  "sha256": "<64 hex>", "size": 412345,
  "minAppBuild": 1, "maxAppBuild": 99, "bridgePolicy": 1, "keyId": "liminal-2027a" }
```

Published with `engine-13.json`, `engine-13.json.sig` (raw 64-byte Ed25519 signature) and `engine-13.js`.

## What an update can never do

- Widen the JS bridge: domains, methods, headers and body limits live in `BridgePolicy.kt`, which is
  native code. A file needing more is refused (`bridgePolicy` revision) until a new app build ships.
- Reach native objects: JavaScriptCore still has no native bindings; HTTP goes through `Engine.answer`.
- Be planted through Files / iTunes sharing: `UIFileSharingEnabled` is false, and the active file
  lives in Application Support, not Documents.

## Key handling

- Private key: offline, never in CI secrets for the first versions. Signing is a manual step on the
  maintainer's machine; CI only verifies.
- Two key slots compiled in (current + next) so a key can be rotated by one app release.
- Key compromise: ship an app build that drops the key id; the bundled engine stays usable.

## Turning it on (later phase, separate approval)

1. Generate the keypair offline; compile the public key in.
2. Implement fetch + staging + self-test in `Engine.kt` (iOS), calling `UpdateChannel.decide`.
3. Flip `ENABLED`, extend `verify/` tests, test on a real iPhone, then release.
