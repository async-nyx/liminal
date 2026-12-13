# Liminal Native — Phase 3.2 report: trusted native build

Date: 2026-12-13 · Repository: **https://github.com/async-nyx/liminal** (public; default branch
`liminal/native-3.1`) · Phase 3.1 report: `REPORT-NATIVE-3.1.md`

**Release gate — Native: RED → RED (ready for first device acceptance).** An unsigned IPA now builds
reproducibly on CI and passes every automated artifact check. Nothing has been tested on a real iPhone,
so nothing iOS-specific is PASS. **Web: AMBER — FROZEN** (not touched).

## 1. Build

| | Run 1 | Run 2 | **Run 3 (candidate)** |
|---|---|---|---|
| Run | [49080294074](https://github.com/async-nyx/liminal/actions/runs/49080294074) | [49083662440](https://github.com/async-nyx/liminal/actions/runs/49083662440) | [49086391113](https://github.com/async-nyx/liminal/actions/runs/49086391113) |
| Commit | `8cb26bad` (3.1 + CI hardening) | `8886bc2e` (+ S-01, S-04, playground) | **`b62b0edd`** (+ independence leftovers, UTF-16 check) |
| Result | success | success (incl. simulator) | **success** (verify, ipa, simulator) |
| Duration | 38 min (verify 1.3, ipa 36.8; cold cache) | 31 min (verify 0.6, ipa 29.9, simulator 16.0) | 26 min (verify 0.6, ipa 25.7, simulator 15.2; warm cache) |
| IPA SHA-256 | `4a26f5c3…4b5e` (25.9 MB) | (superseded) | **`af1631d550a1408b9ef83af94ff19902de82e1af82d9526eb2c7a673f3fd583f`** (25.9 MB) |

- **Cost:** a public repository on standard GitHub-hosted runners, which is free per GitHub Docs. No paid
  service is enabled.
- **Cache:** Gradle home, dependencies and transforms (setup-gradle), plus `~/.konan` (≈ 400 MB). The
  Release Kotlin/Native link still dominates (~25–30 min), as expected for a release-optimised link.
- **Release configuration:** `linkReleaseFrameworkIosArm64` plus `xcodebuild -configuration Release`. This
  is the build used for performance baselining.
- **Pinned:** every action is pinned by a commit SHA verified against its tag; the repo setting
  *Require actions to be pinned to a full-length commit SHA* is **on**; the default workflow token is
  **read-only**. XcodeGen 2.49.1 is downloaded and checked against the GitHub release digest. The Gradle
  wrapper is pinned by `distributionSha256Sum`, and setup-gradle validates the wrapper jar.
- **Manual only:** `workflow_dispatch`, with no push trigger and no secrets.

## 2. Artifact check (runs 1 and 3 inspected by hand on Windows; enforced in CI from run 2)

| Check | How | Result |
|---|---|---|
| IPA SHA-256 | CI `shasum` versus a local `sha256sum` of the download | **PASS** (identical) |
| Structure | `Payload/Liminal.app`; a single extension `PlugIns/LiminalShare.appex`; no widget | **PASS** |
| Name, bundle ID, scheme | `Liminal`, `app.liminal.ios`, `app.liminal.ios.share`, `liminal://` | **PASS** |
| Icon | `AppIcon60x60@2x.png`, `Assets.car` present | **PASS** (file); look on device: NOT TESTED |
| Info.plist | ATS = `NSAllowsLocalNetworking` only; `UIFileSharingEnabled` and `LSSupportsOpeningDocumentsInPlace` false; `UIBackgroundModes` = audio; iOS 16+ | **PASS** |
| Entitlements | Unsigned (`code object is not signed at all`); no `.entitlements`, `.mobileprovision` or `.p12` inside | **PASS** |
| Privacy manifest | Present, parses, tracking false, no domains, no data collected; FileTimestamp C617.1, SystemBootTime 35F9.1 | **PASS**. The binary imports `stat`, `fstat`, `lstat` → C617.1 is justified. 35F9.1 is kept (declaring an unused API is harmless; ObjC `systemUptime` calls don't show in `nm`) |
| Licences | `THIRD-PARTY-NOTICES.txt` (GPL-3.0, MIT, ISC, Unlicense, OFL, Apache-2.0), Pretendard OFL | **PASS** |
| `engine.js` / `patch.js` | SHA-256 in the IPA = `f0e1b3a0…68ca` / `a98e480b…4292` (the audited pins) | **PASS** |
| No remote code execution | No download code (static tests); no upstream code or update URL in resources or binary (ASCII + UTF-16 scan of run 3: 0 hits) | **PASS** (see §3 for the gap the first check had) |
| No playground, fixture or mock data | No file or binary string from `app.liminal.playground` or mock IDs (`liminal0001`) | **PASS** |
| Planted `Documents/engine.js` + `patch.js` | Simulator (runs 2 and 3): started with both planted | **PASS** for the engine: a planted v99 engine with no operations would have broken loading, yet title, comments and related videos still load. The patch: no "PATCHED" text appears, but this screen shows no duration badge, so the simulator evidence is weaker; it rests on the code, the static tests and `UIFileSharingEnabled=false` |

## 3. Found by inspecting the first IPA, and fixed

The CI scan used `strings`, which only reads ASCII. Kotlin/Native keeps string literals as **UTF-16**, so
a scan of those strings found what the ASCII scan missed:

| Found in the binary | What it was | Fix (commit `b62b0edd`) |
|---|---|---|
| `https://github.com/biolend83/tubehaus#disclaimer` | Settings → Disclaimer opened upstream's page | Now opens Liminal's licences screen |
| `io.github.biolend83.tubehaus.downloads` | Background download-session ID with upstream's name | `app.liminal.ios.downloads` |
| "Support on Ko-fi" and the coffee text (4 translations) | Leftover strings (the dialog was already removed) | Strings and the unused `kofiShown`/`kofiNever` fields removed |
| `biolend83`, `https://github.com/biolend83/tubehaus` | Attribution in About → Licenses | **Kept on purpose** (licence credit) |
| `raw.githubusercontent.com/theSiegs/aislist-channel-ids` | "Hide AI-made channels" list | **Kept**: off by default, data only (`UC…` IDs of 24 characters, strictly parsed), third party, disclosed in Settings |
| `api.openai.com` | AI features with a user-supplied key | **Kept**: only used if the user enters their own key |

CI now scans both ASCII and UTF-16 strings, fails on upstream endpoints, promotion or playground data, and
uploads `binary-hosts.txt` (every URL host found in the binary) with the IPA.

## 4. Repository independence and safety (before the first push)

| Check | Result |
|---|---|
| Repository | `async-nyx/liminal`, public, owned by the user's account; upstream repository not touched (its remote is never pushed to) |
| Content | Native code and docs only (common, ios, verify, playground, tools, docs); the other platforms were removed in 3.1 (history kept) |
| History | 485 upstream commits + Liminal commits; upstream authors and attribution kept, as required |
| Secrets, history (gitleaks, 485 commits) | 4 hits, all **false positives**: the public `GOOG_API_KEY` constant of `bgutils-js` (×2) and the SHA-256 of upstream's public APK signing certificate (×2). Phase 3.2 commits: none |
| Personal data | **Found and fixed before the push:** (1) the local commit carried the personal Gmail from git config → re-authored with the GitHub noreply address; (2) a test regex contained the local folder name → generalised. No LAN IP, web config, credentials, keys or certificates in the tree or in the Liminal commits. A static test now fails on private-network addresses, local user paths or private keys |
| Licence | GPL-3.0 `LICENSE`, `NOTICE.md`, in-app licences |

## 5. S-01 and S-04

| ID | Change | JVM test | iOS compile | Real iPhone |
|---|---|---|---|---|
| **S-01** background audio | `PlaybackPolicy` (common/core). The audio session becomes active only on play, so opening Liminal no longer stops other apps' audio. On background, if PiP-on-leave is off and Background play is on, the `AVPlayerLayer` is detached (Apple QA1668) so audio continues **without PiP**; if Background play is off, playback pauses. **PiP on leave is now opt-in** (default false; iOS auto-PiP follows it). Interruptions (call, Siri, alarm): resume only when iOS sets `shouldResume` and the app may play. Route change "old device unavailable" → pause. Both settings now show on iOS | **PASS** (3 tests) | **PASS** (Debug simulator run 2; Release runs 2–3) | **NOT TESTED** (acceptance §3) |
| **S-04** SABR WebView | `SabrNavPolicy` + a `WKNavigationDelegate`: the main frame can only be its own blank page; frames only from `www.youtube.com` or `www.google.com` (strict parse); new windows refused; `javaScriptCanOpenWindowsAutomatically=false`; refusals logged without the URL | **PASS** (2 tests, bypass cases) | **PASS** | **NOT TESTED** (acceptance §4) |

## 6. Playback in the CI simulator: BLOCKED by the environment

Liminal's simulator run loads the video page (title, comments, related videos come through the engine
and the bridge allowlist), and the local HLS server answers AVPlayer with the token. Google then answers
**403** to `googlevideo.com/videoplayback`, so the player shows "resource unavailable".

**A/B against upstream:** upstream's own CI run of the fork point (`63ccbfaa`, run 48943305869 in
biolend83/tubehaus) shows **the same "resource unavailable"** on the same video, with the same
403 → 502 pattern in its log. The cause is YouTube refusing GitHub's datacenter IP, not Liminal's
hardening. The engine is also not stale: upstream's `engine.js` last changed on 2026-11-30, before the
fork point. **Real playback can only be shown on the iPhone** (acceptance 2.1).

## 7. Playground

Auto Hot Reload now works on Windows. The recompiler's `cmd /c gradlew.bat` failed because
`NoDefaultCurrentDirectoryInExePath` was set; the playground's run tasks now clear it (development only).
**Save → visible: 3.8–5.0 s** (two measured runs, state kept), against 15–20 s for a manual reload.
Production is unaffected; CI still checks that no playground code ships.

## 8. Performance first

There is no measurement yet, and no claim. `PERFORMANCE-BASELINE.md` covers the rules, the metrics
(frame time, RAM, CPU, startup, playback, seek, buffering, battery, thermal), the Mac and Windows-only
methods, an optional off-by-default in-app recorder (needs approval) and the scenario script shared
with TubeHaus. No debug overlay, mock data or preview tool is in the IPA (CI-enforced).

## 9. Verification summary

| | Result |
|---|---|
| `:verify:test` | **40/40 PASS** locally; the CI `verify` job passes on every run |
| `:playground:compileKotlin` | PASS |
| iOS Kotlin/Native (Release, arm64) + Swift (Release) | **PASS** on CI (first ever compile, no code fix needed) |
| Simulator: start, planted files ignored | **PASS** |
| Simulator: playback | **BLOCKED** (YouTube 403 for the datacenter IP; same as upstream) |
| Everything on a real iPhone | **NOT TESTED** |

## 10. Open security findings and residual risks

| # | Item | Status |
|---|---|---|
| 1 | S-01 behaviour on a device (audio without PiP, interruptions) | Code done; NOT TESTED |
| 2 | S-04 on a device (SABR still works with the guard) | Code done; NOT TESTED |
| 3 | Darwin `followRedirects=false` and the cookie-less engine session | Compiles; metadata loads in the simulator (the engine works); device NOT TESTED |
| 4 | Gradle `verification-metadata.xml` (artifact checksums) | Still deferred: dependencies pinned by version, wrapper by SHA-256; generate on a macOS run in Phase 3.3 |
| 5 | Offline brute force of a 4–6 digit profile PIN from a Keychain dump | Accepted (the PIN only switches profiles) |
| 6 | Keychain secrets lost when re-signing with a different Apple Account | Documented in the install guide |
| 7 | Bundled engine ages; YouTube changes need a new IPA until the signed channel is on | Accepted for the first IPA |
| 8 | A free Apple Account's 7-day re-signing | Documented |

No security finding from Phase 3.0 is open at code level. Items 1–3 need the device.

## 11. Installation

`INSTALL-SIDELOAD.md` now also covers installing over the old app while keeping data (same bundle ID,
same Apple Account, don't delete; Export first), the official free-account limits (10 App IDs a week,
3 apps, 7 days), and that Liminal uses **2 App IDs** (app plus share extension; Sideloadly can remove the
extension). There are no App Groups, WidgetKit or entitlements, so free signing works. Claude never asks
for the Apple Account password.

## 12. Release gate

| Gate | State |
|---|---|
| Web | **AMBER — FROZEN** |
| Native | **RED**. Moves to AMBER when `ACCEPTANCE-NATIVE-1.md` sections 0–4 have no FAIL on the iPhone 14 |

## 13. Next (Phase 3.3 proposal)

1. The owner installs the run 3 IPA (dedicated Apple Account) and fills `ACCEPTANCE-NATIVE-1.md`.
2. Fix whatever the device shows; a second build; gate review.
3. Performance baseline on iPhone 14 (method chosen by the owner: borrowed Mac, or the opt-in recorder).
4. Gradle dependency verification metadata.
5. Later, with separate approval: the signed engine update channel.
