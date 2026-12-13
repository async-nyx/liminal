# Performance diagnostics (Phase 3.3)

A recorder built into **test builds only**. It measures Liminal on the iPhone itself, because there is no
Mac with Instruments. Desktop, playground and simulator numbers are never used in place of the phone's.

## Which builds have it

- CI: *Actions → Liminal iOS (unsigned IPA) → Run workflow* with **diagnostics** ticked. That build's
  `Info.plist` has `LiminalDiagnostics = YES`, and the CI checks the value matches the input.
- A normal build has `LiminalDiagnostics = NO`. The Settings row is hidden and the recorder never starts:
  no display link, no watchdog, no sampling.
- The data stays on the phone. Nothing is sent anywhere. **Copy** puts the summary on the clipboard, and
  **Export** saves a JSON file through the share sheet. Only you choose where that file goes.

## What it measures

| Measure | How | Cost while recording |
|---|---|---|
| Frame time, hitches | A `CADisplayLink` on the main run loop. The time between two calls is the frame the user saw. A frame longer than 1.5× the budget (16.7 ms at 60 Hz) is a hitch. | One callback per frame |
| Main-thread stalls | A background watchdog pings the main thread every 10 ms. No answer for 50 ms or more is a stall, labelled with the span the main thread was in. | One main-queue block per 10 ms |
| CPU | `getrusage(RUSAGE_SELF)` once a second, as % of one core, all threads together | One call per second |
| Memory | `task_vm_info.phys_footprint` once a second. This is the number iOS's memory limit (jetsam) uses. | One call per second |
| Thermal, battery | `NSProcessInfo.thermalState` (0 nominal … 3 critical), `UIDevice.batteryLevel` | One read per second |
| GC | Kotlin/Native `GC.lastGCInfo` once a second: the pause of the last collection | One read per second |
| Spans | `Perf.span` around engine JavaScript, JSON parsing, the player tick and store saves. Each span records whether it ran on the main thread. | Two clock reads per span |
| Counts | Recompositions of the root, lists, cards, the video box and the player controls. Also engine calls and polls, avatar fetches, and prefetches started by a press. | One map update each |

Results are grouped by **screen + full screen + playing + switches**, for example
`Home E+B+P-` or `Watch+play E-B+P-`. The same build can therefore compare "before" and "after".

## The switches (Perf.Fix)

| Switch | On | Off (as before Phase 3.3) |
|---|---|---|
| **E** Engine on its own thread | JavaScriptCore and the JSON of each answer run on the thread `liminal-engine` | They run on the caller's thread, which is the main thread |
| **B** Blur behind song covers | The blurred copy behind a song's square cover in lists | Plain grey (as on weak TVs) |
| **P** Parallel rendering | Compose Multiplatform encodes the GPU work off the main thread. Applies after closing and reopening the app. | Compose's default |

| **L** Own engine for the video (3.5) | The streams are asked in a second JavaScript context with its own thread | They wait behind every other engine call |

Phase 3.5 also adds to the summary: **opening a video** (milliseconds from the tap to the first UI frame,
streams, details, AVPlayer load, ready, first picture, playing), the five **longest stalls** with what the
main thread was in, **memory by owner** (Kotlin, JavaScript, GPU, IOSurface, malloc, images), AVPlayer's
access log and offline download speed. Frames are grouped apart while a video is on its way (`+open`) and
while the sheet between the page and the mini player moves (`+sheet`). WebKit's and the media server's
memory are other processes and are not in these figures.

The switches are saved in the app's data folder (`perf-flags.txt`) and only exist in test builds.

## Test script (iPhone 14)

Before you start: battery above 50 %, not too hot, Low Power Mode off, Wi-Fi on, the same Wi-Fi for every run.

1. Settings → About → **Performance diagnostics** → **Clear** → **Record** → Close.
2. **Pass 1 (as before):** turn E off, B on, P off. Close the dialog.
   1. Home: scroll steadily down for 30 s, then back up.
   2. Search "lofi", scroll the results for 20 s, then open the first video.
   3. Let it play for 60 s. Drag the video down to the mini player, scroll Home for 20 s, then open the video again.
   4. Full screen for 20 s, then leave full screen.
3. Settings → Performance diagnostics → **Copy** (or take screenshots of the summary).
4. **Pass 2 (fixes):** turn E on, then repeat the steps in 2.
5. Optional **pass 3:** turn P on, close Liminal fully (swipe it away), open it again, Record, and repeat the steps in 2.
6. **Export** → save the JSON file, or send it to yourself.

The summary has one block per group:

```
[Home E+B+P-] 1800 fr / 30 s
  10/33/58 ms · 12.3% · 340 · 21        frame p50/p95/p99 · hitch% · lost frames · frames ≥ 50 ms
  stalls 9/412 ms · cpu 85/160% · mem 310 MB · gc 4/6.2 ms · thermal 1
```

Then come the main-thread spans that cost the most, and the counts.

## Reading it

- A **p95 over 16 ms**, or a **hitch % over 5 %**, is visible jank. A **stall over 100 ms** is a visible freeze.
- A span with a large **main total** that runs on the main thread is the work that drops frames.
- `(no span)` stalls are main-thread work that is not instrumented yet: Compose itself, layout or text.
  These are the next thing to look at.
- CPU above 100 % means several threads are busy, which costs heat and battery even when the frames are fine.
