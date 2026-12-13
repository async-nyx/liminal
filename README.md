# Liminal for iPhone

YouTube on your own terms, on the iPhone: no account, no tracking, no server. Search, playback,
background audio, Picture in Picture, offline downloads, SponsorBlock, Shorts hiding, a sleep timer and
a personal library. Everything stays on the device.

Liminal is an independent fork of **TubeHaus** by biolend83 (https://github.com/biolend83/tubehaus,
GPL-3.0), forked at commit `63ccbfaa25f43c389a53efee94e8e420e0c45939`. The upstream git history is
kept on purpose. See [NOTICE.md](NOTICE.md) for credits and licences.

> **Status: not released.** Native release gate: **RED**. An unsigned IPA builds on CI and passes the
> automated artifact checks; nothing has been accepted on a real iPhone yet. See `docs/liminal/`
> (REPORT-NATIVE-3.2.md, ACCEPTANCE-NATIVE-1.md).

## How Liminal differs from upstream

- **No remote code.** The YouTube engine (`ios/engine/engine.js`) and the patch file are bundled and
  pinned by SHA-256 (`common/core/.../ScriptPins.kt`). The app never downloads or runs them from
  anywhere, and they can't be swapped through Files. A Liminal-signed update channel is designed
  (`docs/liminal/ENGINE-UPDATE-CHANNEL.md`) but off.
- **A narrow JS bridge.** The engine can only reach a short list of YouTube paths, with a fixed
  header allowlist, size limits and no redirects (`BridgePolicy.kt`).
- **No upstream control.** No upstream update checks, client lists, release API, Ko-fi, Discord or
  promotional links. Upstream can't change what an installed Liminal does.
- **Hardened storage and network.** Secrets live in the Keychain (this device only, no iCloud sync).
  PINs are hashed with PBKDF2 and attempts are limited. There is no global ATS exception. The local
  HLS server listens on 127.0.0.1 and needs a token. There is a privacy manifest and no telemetry.
- Optional third-party services (DeArrow, Return YouTube Dislike, update checks) are off until you
  turn them on. SponsorBlock stays on, as before.

## Layout

| Path | What |
|---|---|
| `common/src` | Shared Compose UI and logic (package names `app.tubehaus.*` kept from upstream) |
| `common/core` | Liminal security core, pure Kotlin: bridge policy, pins, PIN hashing, update-channel rules |
| `ios/` | iOS app (Kotlin/Native + Swift shell, XcodeGen project) |
| `verify/` | JVM regression tests for the security boundaries: `./gradlew :verify:test` |
| `playground/` | Desktop UI preview for development only; never part of the IPA |
| `tools/notices.py` | Regenerates `ios/licenses/THIRD-PARTY-NOTICES.txt` |

## Building

The IPA is built on macOS by `.github/workflows/ios.yml`, which you start by hand. It builds unsigned,
then you sign it yourself when you install it. See `docs/liminal/INSTALL-SIDELOAD.md`.

## Disclaimer

Liminal is independent, free software. It is not affiliated with, endorsed by or sponsored by
YouTube, Google or the TubeHaus project. "YouTube" is a trademark of Google LLC. Downloaded videos are
for your own personal viewing; their copyright belongs to their owners. The software comes "as is",
without warranty of any kind, as the licence says.

## Licence

GPL-3.0-only (see [LICENSE](LICENSE)). Third-party components and their licences are listed in
[NOTICE.md](NOTICE.md) and inside the app under Settings → Licenses and source.
