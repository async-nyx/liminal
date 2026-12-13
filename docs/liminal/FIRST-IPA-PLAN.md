# First IPA: build and acceptance plan

Status (Phase 3.2, 2026-12-13): §0 and §1 are **done**: repository published, CI green, IPA built and checked (REPORT-NATIVE-3.2.md). §2 now lives in `ACCEPTANCE-NATIVE-1.md`.

## 0. Preconditions (approval needed)

- [ ] Create Liminal's **own** GitHub repository (public, per the owner's preference) and push this
      branch. **Approval required: publishing.**
- [ ] Check the push: only native code and docs, the upstream history kept, no secrets
      (gitleaks over the tree and the history), no personal data or LAN config.

## 1. CI run (approval needed: running CI)

`.github/workflows/ios.yml` runs only on manual dispatch, with actions pinned by commit SHA:

1. `verify` (ubuntu): `:verify:test`, the 35 JVM security regression tests.
2. `ipa` (macos-15):
   - check the Gradle wrapper SHA-256 and the script pins;
   - link `LiminalKit.framework` (Kotlin/Native, with cached konan / Gradle);
   - `xcodegen`, then an unsigned `xcodebuild`;
   - bundle checks: ATS has no `NSAllowsArbitraryLoads`, file sharing is off, the privacy manifest is
     present, the notices are present, no playground classes;
   - check the `nm` required-reason symbols against `PrivacyInfo.xcprivacy`;
   - zip, `Liminal.ipa.sha256`, then upload the artifact (kept 14 days; GitHub's default would be 90).
3. `simulator` (optional input): a planted `Documents/engine.js` and `patch.js` must be ignored.

Cost: standard GitHub-hosted runners, macOS included, are **free in public repositories**
(GitHub Docs, *About billing for GitHub Actions*). In a private repository on GitHub Free, the $12 of
monthly included compute buys roughly 190 macOS minutes at $0.062/min. A private repo is therefore
possible but tight.

Expected first-run work: the iOS compile has never run (Windows host). Fix compile errors in the
Swift/Kotlin glue (`KeychainVault`, `bundledText`, `Secrets` bridging), then generate Gradle
`verification-metadata.xml` on that run and commit it.

## 2. Device acceptance (real iPhone; the owner installs)

Install with a dedicated Apple Account (`INSTALL-SIDELOAD.md`). Each line is NOT TESTED until it is
checked on the device:

| Area | Test |
|---|---|
| Search and playback | Search, open a video, quality switch, captions |
| Background audio | Lock the phone while playing; lock-screen controls; AirPods remove/insert |
| **AVAudioSession / interruptions** | Phone call, Siri, alarm, another app's audio: playback pauses and resumes correctly; route change; no silent stall after an interruption ends |
| PiP | Start PiP, go home, return |
| Offline downloads | Download, airplane mode, play |
| SponsorBlock, Shorts hidden, sleep timer, library | Each works as before |
| Security | Files app shows no Liminal folder; Settings → Engine shows the pinned version; wrong PIN ×5 → lockout timer; secrets are not in the app's JSON files (Keychain, ThisDeviceOnly: not restored onto a different device) |
| Network | Disable Wi-Fi/LAN: app works on cellular, needs no laptop or server |

## 3. Gate

The Native gate can move from RED to AMBER only after section 2 passes on a real iPhone, and to
GREEN only with the owner's sign-off.
