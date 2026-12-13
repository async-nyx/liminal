# Liminal Native — Phase 3.3 report: performance investigation

Status: **Native gate RED.** The investigation and the measuring tools are done. **No number has been
measured on the iPhone yet.** This report claims no FPS figure and no improvement until the test build's
results are in the tables below.

Device under test: iPhone 14 (iPhone14,7), iOS 27.2.1, 60 Hz. Signed with a free Apple ID, bundle id
`app.liminal.ios.nx7k2` (Apple refused `app.liminal.ios` with error 409 "App ID not available").

## 1. What the user reported

On the first IPA (run 3, commit `b62b0edd`), search and playback work, but the app is "very laggy, laggier
than the Liminal web app".

## 2. Method

There is no Mac, so Instruments can't be used. Phase 3.3 therefore:

1. **Read the code** for work on the main thread, update frequencies and per-item work, and compared it
   with upstream at the fork point (`63ccbfaa`) to separate regressions from what was inherited.
2. **Built a recorder** into test builds only (`docs/liminal/PERF-DIAGNOSTICS.md`). It records frame times
   from a CADisplayLink, main-thread stalls from a watchdog, CPU, phys_footprint, thermal state, GC pauses,
   spans and recomposition counts.
3. Put every change being measured behind a **run-time switch** (`Perf.Fix`). One IPA then gives "before"
   and "after" on the same phone, so the user doesn't reinstall after each change.

## 3. Findings from the code

Each finding is marked **confirmed** (seen in the code, with the file) or **hypothesis** (plausible, to be
measured). Only the device measurements in §5 rank them.

### F1 — The YouTube engine runs on the main thread (confirmed, inherited from upstream)

- `AppState.scope` is `Dispatchers.Main` (`common/src/.../ui/AppState.kt:82`). `YouTube.*` calls
  `Engine.call` directly (`common/ios/.../engine/YouTube.kt:42`), with no `withContext`.
- `Engine.call` (`common/ios/.../engine/Engine.kt`) runs engine.js in **JavaScriptCore inside the app, which
  has no JIT on iOS** (only WebKit's own process may JIT). Each call evaluates JavaScript several times:
  `__run`, then `__take` and `__drain` on every round, then `__reply`. Each round also parses the JSON
  answer with kotlinx.serialization. All of it happened on the main thread, where Compose draws.
- It runs while the user scrolls, not only when a page opens:
  - **Channel avatars:** every card whose list came without the channel's picture calls
    `YouTube.channel(id)`, the whole channel page, from a `LaunchedEffect` (main), up to 3 at a time
    (`ui/Thumbs.kt`, `ChannelAvatars`).
  - **Press to warm:** a finger resting 90 ms on a card, for example to stop a fling, starts
    `Streams.prefetch` and `Infos.prefetch` (`ui/Components.kt`, `warmOnPress`). These are the engine's
    two heaviest answers (the player response and the watch page).
  - **Next video:** 20 s before the end of a video, `Streams.prefetch` of the next one (`ui/Playback.kt`).
- This is not a Phase 3.1/3.2 regression: upstream has the same polling and the same threading. The
  hardening added a SHA-256 of engine.js (212 KB, once per start, pure Kotlin) and a `BridgePolicy` check
  per request. Both are small next to the JavaScript and JSON work. The recorder's `engine.load` span
  measures the first.
- **Change (switch E, on by default in the test build):** `Engine.call` runs on a single thread of its own,
  `liminal-engine`. That thread uses the context one call at a time, and the existing mutex stays in place.

### F2 — The player state changes 4 times a second (confirmed; cost to be measured)

`IosPlayer` updates its `StateFlow<PlayerState>` every 250 ms with a new position. The video box
(`WatchScreen`), the player controls, the mini player, Now Playing and `Playback`'s follower all collect
the whole state, so each tick recomposes all of them. The counts `recompose video box` and
`recompose player controls` measure this. No change until they show it matters.

### F3 — The library changes every 5 s during playback (confirmed; cost to be measured)

`Playback` saves the resume point every 5 s (`Store.savePosition`), which replaces `lib`, the whole
library. Each card's `rememberWatchUi` re-checks its video. The flows use `distinctUntilChanged`, so a
card recomposes only if its own progress changed. The debounced save then serialises the whole library
off the main thread (span `store.save`). The cost is allocations, and therefore GC, rather than frames.
GC pauses are recorded.

### F4 — Blur behind every song cover in lists (confirmed; cost to be measured)

`Thumb` draws a song ("- Topic") as a blurred, 2.2× scaled copy of its cover with the sharp cover on top.
The blur is skipped only when the platform is `weak` (TVs). It never is on the iPhone. A blur is an
offscreen pass for each card, every frame it moves. **Switch B** turns it off for the measurement.

### F5 — Compose rendering on the main thread (hypothesis)

Compose Multiplatform 1.8 records and encodes each frame on the main thread unless `parallelRendering`
is set. **Switch P** turns it on (next start) for an A/B measurement. It stays off by default until measured.

### Checked and not a problem in the code

- Release build: the framework is `linkReleaseFrameworkIosArm64` and Xcode builds `Release`, so no
  debug binary ships.
- Kotlin 2.2.0 and Compose Multiplatform 1.8.2 are recent.
- Lists use `key` and `contentType` (`ui/Lists.kt`).
- Coil has a 25 % memory cache and a 150 MB disk cache, decodes off the main thread, and has a crossfade.
- `tr()`: each language map is built once, lazily. The `@Patchable` check returns at once because the
  built-in patch has no replacements.
- Ambient mode: `frame()` returns null on iOS, so it does nothing there.
- `TubePatch` and the hardening checks run once at start.

## 4. Can Rust make it faster?

**Not for what Liminal is slow at, as far as the code shows.** The costs found are:

- *where* work runs: the main thread instead of another thread;
- *how* engine.js runs: interpreted, with no JIT available to apps on iOS;
- *how often* the UI is told to redraw.

Rust doesn't change the first or the third. For the second, the fast path is to stop interpreting: either
port the hot part of engine.js (InnerTube response extraction) to Kotlin, which Kotlin/Native compiles to
native ARM64 code like Rust would, or keep the JavaScript but off the main thread (F1). Kotlin/Native
compiled code and Rust compiled code are within the same order of speed for JSON-shaped work. Rust would
add a second toolchain, a C ABI bridge, a build on the Mac CI and a new audit surface, without addressing
a measured bottleneck. **Recommendation:** no Rust now. Reconsider only if the device profile shows a pure
computation (not threading, not UI) on the critical path that Kotlin/Native can't make fast enough.

## 5. Measurements (iPhone 14) — to be filled from the test build

Baseline = switches `E-B+P-` (behaviour of run 3). After = `E+B+P-`, then optional `E+B+P+` and `E+B-P-`.

| Scenario | Switches | frame p50/p95/p99 (ms) | hitch % | stalls n / max (ms) | CPU avg/max % | mem max MB | GC pauses n / max ms |
|---|---|---|---|---|---|---|---|
| Home scroll 30 s | E-B+P- | | | | | | |
| Home scroll 30 s | E+B+P- | | | | | | |
| Search results scroll | E-B+P- | | | | | | |
| Search results scroll | E+B+P- | | | | | | |
| Watch, playing 60 s | E-B+P- | | | | | | |
| Watch, playing 60 s | E+B+P- | | | | | | |
| Mini player + Home scroll | E-B+P- | | | | | | |
| Mini player + Home scroll | E+B+P- | | | | | | |
| Full screen | E-B+P- | | | | | | |
| Full screen | E+B+P- | | | | | | |

## 6. Confirmed bottlenecks (after measurement)

To be written from §5. Only what the device numbers show goes here.

## 7. Optimisations done

| # | Change | Where | Switch | Measured effect |
|---|---|---|---|---|
| 1 | YouTube engine (JavaScriptCore + JSON) on its own thread | `Engine.kt` | E | pending |

## 8. Risks and limits

- The display link measures the **main thread's** frame pacing. A frame that the GPU drops after the main
  thread finished is not seen. Instruments would see it; this recorder can't.
- Stall labels name only instrumented spans. Other work shows as `(no span)`.
- `GC.lastGCInfo` gives the last collection per second. More than one collection a second is counted
  (`gc not seen`) without its pause.
- Running the engine on its own thread means `InnerTube`'s visitor state is read from two threads. That
  was already true of the IO thread (Sabr, Lengths). Kotlin/Native's memory model allows it, and races
  there only mean an extra visitor request.
- A free Apple ID signature lasts 7 days. Re-sign with the same Apple ID and the same bundle id
  `app.liminal.ios.nx7k2` to keep the data.

## 9. Next architecture step

To be decided from §5:

- if F1 dominates and E fixes it, the next step is to stop polling the engine (run it on completion)
  and to move response extraction from interpreted JavaScript to Kotlin;
- if Compose frames dominate (`(no span)` stalls, a high p95 with E on), the next step is narrower state
  reads (F2) and lighter cards;
- SwiftUI or UIKit rewrites are not proposed: nothing so far points at Compose Multiplatform itself.
