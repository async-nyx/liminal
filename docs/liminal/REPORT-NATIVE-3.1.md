# Liminal Native — Phase 3.1 report: security hardening and project independence

Date: 2026-12-13 · Branch: `liminal/native-3.1` (local, **not pushed**) · Base: upstream `ios-app` at
`63ccbfaa25f43c389a53efee94e8e420e0c45939` · Phase 3.0 audit: `audit/AUDIT-NATIVE-3.0.md`

**Release gate — Native: RED** (unchanged; no iOS build and no real-iPhone test yet).
**Web: AMBER — FROZEN** (not touched in this phase).

## 1. Summary

- Every confirmed Phase 3.0 finding has a code fix: F-01…F-11, plus S-02 and S-03. **S-01** (background
  audio) and **S-04** (SABR WebView navigation policy) are still open. Both need an iOS build to change
  safely, and they are listed for Phase 3.2.
- The app no longer downloads or runs any code. The engine and patch are bundled and pinned by SHA-256.
  The JS bridge only reaches an allowlist. Nothing can be replaced through Files. The update channel is
  designed and off.
- Liminal is independent: its own name, logo, bundle ID and URL scheme. No upstream update, client-list,
  release, donate or community endpoints. Upstream is credited in About/Licenses, NOTICE.md and the git
  history, which is kept.
- Verification: **35/35 JVM security regression tests pass** (`:verify:test`). Scanners run, with
  results interpreted by hand. A reproducible SBOM is written. The UI compiles and renders on the JVM
  (playground).
- **Not verified:** the iOS compile and everything that happens on a device. The build host is Windows
  and the IPA must be built on macOS CI, which has not been run (needs approval). Nothing iOS-specific
  is marked PASS.

## 2. Findings: before → after

Labels: **PASS** = verified by an automated test or a check here · **FAIL** · **BLOCKED** = can't be
verified on this host · **NOT TESTED** = needs a real iPhone. "Code" means the change has been made
and reviewed.

| ID | Phase 3.0 (before) | Phase 3.1 (after) | JVM / static | iOS build | Real iPhone |
|---|---|---|---|---|---|
| **F-01** Critical | `engine.js` fetched from upstream GitHub every 6 h and executed, no signature | `Engine.kt`: download code, `UPDATE_URL`, Documents path, `update()` removed. `load()` reads only the bundled file and refuses it unless SHA-256 = `ScriptPins.ENGINE_SHA256` (`f0e1b3a0…68ca`, v12) | **PASS**: pin matches the bundled file; tampered copy rejected; no download code (`StaticChecksTest`) | BLOCKED | NOT TESTED |
| **F-02** High | `patch.js` fetched and executed the same way | `TubePatch.kt`: bundled and pinned (`a98e480b…4292`, v0, empty); `update()` removed | **PASS** (as above) | BLOCKED | NOT TESTED |
| **F-03** High | Bridge `http` = any method, URL, headers or body | `BridgePolicy.check` before every request: https only; `www.youtube.com` limited to 5 path prefixes, `suggestqueries.google.com/complete/search` GET only; strict URL parse (no userinfo, port, `%` in host, dot segments, encoded separators, `//`, non-ASCII); 9-header allowlist; Origin/Referer must be YouTube; JSON body only, ≤ 256 KB; URL ≤ 4096. A dedicated `engineClient` with no redirects, no cookies and no cache; 3xx returned without a body; refusals logged | **PASS**: allow and deny cases, bypass attempts (userinfo `@`, backslash, look-alike and sub-domain hosts, trailing dot, port, `%`-encoded host, encoded `/` and `..`, `//`, fragment tricks, private IPs, `http:`); **every URL literal in `engine.js` passes the policy** | BLOCKED | NOT TESTED (Darwin `followRedirects=false` behaviour) |
| **F-04** High | Files sharing exposed Documents; planted `engine.js` / `patch.js` won | `UIFileSharingEnabled` and `LSSupportsOpeningDocumentsInPlace` set to **false**; the code never reads scripts from Documents | **PASS** (Info.plist and code static checks) | BLOCKED (CI bundle check prepared) | NOT TESTED (CI simulator "planted files ignored" check prepared) |
| **F-05** Medium | The update switch didn't stop engine and patch downloads | No engine or patch download exists any more. App update checks are hidden and off while no Liminal release channel is configured | **PASS** (static) | BLOCKED | NOT TESTED |
| **F-06** Medium | `NSAllowsArbitraryLoads = true` | ATS: only `NSAllowsLocalNetworking`. Everything else needs HTTPS. A home server on plain http is only reachable on the local network | **PASS** (static) | BLOCKED (CI fails if it comes back) | NOT TESTED |
| **F-07** Medium | `serverPass`, `serverToken`, `serverHeaders`, `aiKey` and PINs in plaintext JSON, backed up | `SecretVault` → Swift `KeychainVault` (`AfterFirstUnlockThisDeviceOnly`, not synchronizable). `JsonFile` keeps secret fields out of the files and migrates existing values; removing a profile deletes its secrets | **PASS** (static wiring) | BLOCKED | NOT TESTED |
| **F-08** Low | PIN = fast SHA-256, no attempt limit | PBKDF2-HMAC-SHA256, 20 000 iterations, 16-byte salt; legacy hashes accepted once, then upgraded; lockout of 30 s / 60 s / 5 min / 15 min after 4 free tries; constant-time compare | **PASS**: RFC 7914 vector, JDK cross-check, lockout schedule | BLOCKED | NOT TESTED |
| **F-09** Low | HLS on 127.0.0.1 without auth; guessable key; no reply for start > end | Random 2×UUID stream key; per-process secret on caption URLs, checked in constant time; ≤ 64 headers; 416 for an invalid range; still bound to 127.0.0.1 only | **PASS** (static) | BLOCKED | NOT TESTED |
| **F-10** Low | Remote `clients.json` from upstream | Removed. `CLIENTS_URL` is empty, so no fetch; bundled client identities only | **PASS** | BLOCKED | NOT TESTED |
| **F-11** Low | No locking, wrapper hash or SHA-pinned actions | Wrapper `distributionSha256Sum` = official `0d585f69…e0e0`; every workflow action pinned to a 40-hex SHA; manual dispatch only; no secrets; `.gitattributes` keeps pinned bytes identical; reproducible SBOM. **Gradle `verification-metadata.xml` deferred** to the first macOS CI run (the iOS dependency graph only resolves on macOS) | **PASS** (static) | BLOCKED | n/a |
| S-01 | Background audio relies on auto-PiP; no AVAudioSession interruption handling | **OPEN**: recorded for Phase 3.2 (see §6). Not changed blind | — | BLOCKED | NOT TESTED |
| S-02 | Engine requests share the system cookie store | `engineClient`: `HTTPCookieStorage=null`, `HTTPShouldSetCookies=false`, `URLCache=null` | **PASS** (static) | BLOCKED | NOT TESTED |
| S-03 | Required-reason APIs possibly inside libraries | `PrivacyInfo.xcprivacy` added (no tracking, no domains, no data collected; FileTimestamp C617.1, SystemBootTime 35F9.1). CI runs `nm` on the binary and uploads the symbol list to confirm or extend the declarations | **PASS** (manifest present) | BLOCKED (symbol list on first CI run) | n/a |
| S-04 | Hidden SABR WKWebView has no navigation delegate | **OPEN**: needs a `WKNavigationDelegate` written in Kotlin/Native and tested in a debug build. Moved to Phase 3.2 | — | BLOCKED | NOT TESTED |

## 3. Other Phase 3.1 hardening

| Area | Done |
|---|---|
| Telemetry | None in the app (unchanged); privacy manifest says "no tracking, no collected data" |
| Opt-in third parties | Defaults changed: `checkUpdates=false`, `dearrow=false`, `showDislikes=false`. SponsorBlock stays on (core feature); LRCLIB lyrics only when opened |
| Logs | Bridge refusals are logged to the on-device diagnostic log as the refusal reason only; no URL, headers or bodies |
| Licences | `ios/licenses/THIRD-PARTY-NOTICES.txt` (60 KB, generated): GPL-3.0, MIT (sabr), EJS (Unlicense, meriyah ISC, astring MIT), Pretendard OFL 1.1, Apache-2.0 (Kotlin, Compose, Ktor, Okio, Coil). Shipped in the IPA and shown under Settings → **Licenses and source** |
| Playground isolation | `:ios` never depends on `:playground`; static test enforces it; `:ios` is only configured on macOS |

## 4. Verification run

| Check | Result |
|---|---|
| `:verify:test` (JBR 21, Windows) | **35/35 PASS**: Crypto 6, BridgePolicy 6, ScriptPins 3, PIN 5, UpdateChannel 3, StaticChecks 12 (incl. a new check: no private-network address, local path or private key in any text file). One static test first failed because it matched the word `secrets.` in a workflow *comment*; the test was fixed to ignore YAML comments, then passed |
| `:playground:compileKotlin` / `:playground:shots` | **PASS**: all shared UI code (including the Phase 3.1 edits) compiles on the JVM; 10 screens rendered |
| Trivy 0.77.0 fs (vuln, secret, misconfig, license) | 0 / 0 / 0. **0 packages scanned**: Gradle KTS has no lockfile, so this is *not* evidence of safety. Licences found: GPL-3.0, MIT, ISC, Apache-2.0, OFL-1.1, Unlicense |
| OSV-Scanner (source) | "No package sources found" (same reason) |
| OSV API on the declared packages (14 coordinates, including playground ones) | 0 known vulnerabilities as of 2026-12-13 (`phase31/scan/osv-declared.json`) |
| gitleaks (tree) | 1 hit, `gcp-api-key` in `common/sabr/sabr-page.js`: **false positive** (the public `GOOG_API_KEY` constant of `bgutils-js`, same as Phase 3.0). History unchanged from upstream (scanned in Phase 3.0); no new commits |
| Semgrep (kotlin, swift, javascript, secrets, github-actions) | 0 findings; 2 rule timeouts on the 1 MB `engine.js` (covered by the bridge policy instead) |
| Personal data / LAN check (all tracked and new files) | One hit: the owner's LAN address used as a *deny* example in `BridgePolicyTest.kt`, replaced with the documentation address `192.0.2.10`. Now **no** email, LAN IP, local paths, Apple ID, certificates or keys |
| iOS compile, IPA, simulator, device | **BLOCKED** (Windows host; macOS CI prepared, not run) |

Scanners only cover what they understand. These results say nothing found, not that the app is safe.

## 5. Residual risks

1. **The iOS code has never been compiled.** Swift/Kotlin glue (`KeychainVault`, `Secrets`,
   `bundledText`, `engineClient` config keys) may need fixes on the first CI run.
2. Darwin `followRedirects=false` and the cookie-less session config are configured but **NOT TESTED**
   on iOS.
3. Required-reason API declarations may need additions once CI lists the binary's symbols.
4. Gradle dependency verification metadata isn't generated yet; until then, dependencies are pinned by
   version only.
5. A 4–6 digit PIN can still be brute-forced offline by someone with the device's Keychain. The PIN only
   switches viewing profiles, as before.
6. Keychain items are tied to the signing Team ID. Re-signing with a **different** Apple Account loses the
   stored server password, token and AI key. Profiles and data stay; the user re-enters secrets.
7. The bundled engine will age. YouTube changes will need a new IPA until the signed channel is enabled.
8. S-01 and S-04 are open.
9. The upstream git history is kept, as required. It contains upstream's other platforms and the old
   update code (public, upstream-authored).

## 6. Background audio, AVAudioSession, interruptions (recorded for native acceptance)

From Phase 3.0 S-01: background audio relies on automatic PiP (`IosPlayer.kt`); the player layer
isn't detached on background, and there's no `AVAudioSession.interruptionNotification` or route-change
handling. Expected failures: audio stops when PiP is off or dismissed; no resume after a call or Siri;
playback continues to the speaker after headphones are unplugged. Planned fix (Phase 3.2, with a device):
set category `.playback` / mode `.moviePlayback` at start; detach the `AVPlayerLayer` from the player on
background when PiP isn't active, and re-attach on foreground; handle interruption began/ended
(`shouldResume`) and `oldDeviceUnavailable` route changes; test with the matrix in
`FIRST-IPA-PLAN.md` §2.

## 7. Project Independence Audit

| Item | Before (upstream) | Now | Why |
|---|---|---|---|
| Engine download | `raw.githubusercontent.com/biolend83/tubehaus/...engine.js` | **Removed** | Upstream could change app behaviour remotely |
| Patch download (TubePatch) | upstream branch | **Removed** | Same |
| `clients.json` | upstream `android-app` branch | **Removed** (`CLIENTS_URL=""`) | Upstream-controlled data |
| Release / update check | GitHub releases API of upstream | **Removed** (`RELEASES_API=""`; UI hidden) | Would point users to upstream builds |
| Ko-fi, supporters, Discord, star prompt | in-app dialogs, README | **Removed** (`Kofi.kt` deleted; dialogs and rows removed; README replaced) | Promotional, upstream-owned |
| "Source code" / "All releases" links | upstream repo | Shown only when Liminal's `SOURCE_URL` is set | Must point to Liminal's own repo |
| App name, logo, intro | TubeHaus | **Liminal**, new icon and mark | Identity |
| Bundle ID / share ext. | upstream IDs | `app.liminal.ios`, `app.liminal.ios.share` | Identity, signing |
| URL scheme | `tubehaus://` | `liminal://open` only | Identity; narrower handler |
| Framework name | TubeHausKit | `LiminalKit` | Identity |
| Lyrics User-Agent | TubeHaus | Liminal | Identity |
| UI strings | "TubeHaus" ×1719 | "Liminal" | Identity |
| CI / packaging for other platforms | android, tvOS, desktop, flatpak, snap, AltStore, fastlane, Azure, Codemagic | **Removed** (`git rm`, history kept) | Native-only repo |
| Kotlin packages `app.tubehaus.*` | — | **Kept** | Renaming 100+ files gives no security gain and makes upstream fixes harder to review |
| Data folder `tubehaus` | — | **Kept** | Changing it risks data loss for no gain |
| `notTubeHaus` protocol code, `TubeHaus-release-` matcher | — | **Kept** | Wire-protocol and asset-name compatibility; inert without a configured server or channel |
| SponsorBlock, RYD, DeArrow, LRCLIB, YouTube | third-party services | **Kept** (user features; RYD and DeArrow now opt-in) | Required functionality; not upstream-controlled |
| Copyright, GPL-3.0, upstream credit, history | — | **Kept**: About → Licenses, NOTICE.md, README, git log | Licence obligation; no hiding of origin |

Result: **no endpoint left in the app is controlled by upstream** (enforced by `StaticChecksTest`, which
fails on any upstream URL, Ko-fi or Discord in the shipped sources). Upstream can't change what an
installed Liminal does.

## 8. Playground PoC (Windows)

See `playground/README.md`. The shared Compose UI runs in an iPhone 14 frame (390×844 pt, safe areas
47/34) with offline mock data (zero network: OkHttp interceptor plus a blocking proxy; 244 requests in
the shots run, all answered locally). Home, Search, Watch, Mini player and Settings render in light
and dark. Search runs the real parser on mock InnerTube JSON. Liminal branding is checked visually.

| Measurement | Result |
|---|---|
| First `:playground:shots` (with dependency download) | 6 min 40 s |
| Per screen, cached | 5–21 s |
| Compose Hot Reload 1.0.0, manual `:playground:reload` | **Works, state kept.** Edit → visible: ~20 s on the first reload, ~15 s after. Runtime applies the change in 16–50 ms ("Resolved dirty @Composable scopes") |
| `hotRun --autoReload` | **Doesn't fire on Windows**: the recompiler log shows `'gradlew.bat' is not recognized`. Workaround: manual reload, or run from a shell with the project dir on PATH (not tried) |
| Fallback (incremental build and restart) | ~10 s compile (Phase 3.0 measurement) plus start-up |

Limits: the desktop render isn't iOS. UIKit interop (player, PiP) is replaced by a fake player, and
fonts and scroll physics differ slightly. It is for layout, theme and spacing only. It is not shipped.

## 9. CI (prepared, not pushed, not run)

`.github/workflows/ios.yml`: `workflow_dispatch` only. The actions are pinned to SHAs: checkout v7.0.1,
setup-java v6.3.0, setup-gradle v6.5.0, cache v6.1.0 (tag→SHA not peel-verified; re-check before the
first run), upload-artifact v7.0.2. No secrets.

Jobs:
- `verify`: the JVM tests;
- `ipa` (macos-15): caching, pin check, unsigned build, bundle and ATS checks, `nm` symbols, then the
  artifact `Liminal-unsigned-ipa` with SHA-256, kept 14 days;
- `simulator`, optional: checks that planted scripts are ignored.

The free tier, from official docs: standard runners, macOS included, are free in public repos. A
private repo on GitHub Free gets $12 a month of compute, about 190 macOS minutes. Signing happens on
the user's side (`INSTALL-SIDELOAD.md`): a free Apple Account allows 10 App IDs a week, 3 apps per
device, and 7-day profiles. Liminal uses 2 App IDs (app plus share extension) and needs no
entitlements, App Groups or WidgetKit.

## 10. First-IPA plan

See `FIRST-IPA-PLAN.md`: publish the repo → run CI → fix the first iOS compile → generate verification
metadata → install with a dedicated Apple Account → device acceptance matrix (including AVAudioSession)
→ gate review.

## 11. Release gate

| Gate | State | Why |
|---|---|---|
| Web | **AMBER — FROZEN** | unchanged |
| Native | **RED** | No iOS build; S-01 and S-04 open; zero device tests. Code-level hardening is done and covered by JVM tests |

## 12. Phase 3.2 proposal

1. With approval: create Liminal's public repo, push, and run CI manually. Fix the iOS compile, then
   commit `verification-metadata.xml` and the confirmed privacy-manifest reasons.
2. S-01: AVAudioSession, interruption and route handling, plus background audio without PiP.
3. S-04: a navigation policy for the SABR WebView (only YouTube and Google origins, no top-level
   navigations, no popups).
4. A first IPA to the owner's real iPhone with a dedicated Apple Account; run the acceptance matrix;
   decide on the gate.
5. Optional, separate approval: enable the signed engine channel (keypair offline, CryptoKit
   verification, staging plus self-test).

## Deliverables

| File | |
|---|---|
| `docs/liminal/REPORT-NATIVE-3.1.md` | this report |
| `docs/liminal/sbom-liminal-ios.cdx.json` | CycloneDX 1.5, 28 components; regenerated by `phase31/sbom.py`, byte-identical across runs |
| `docs/liminal/ENGINE-UPDATE-CHANNEL.md` | signed channel design |
| `docs/liminal/INSTALL-SIDELOAD.md` | Sideloadly / SideStore guide |
| `docs/liminal/FIRST-IPA-PLAN.md` | build and acceptance plan |
| `playground/README.md` | PoC guide and measurements |
| `.github/workflows/ios.yml` | prepared CI |
| `NOTICE.md`, `README.md` | attribution and licences |
| `phase31/checkpoint/` (outside repo) | patch, local commit id, SHA256SUMS, scan outputs |
