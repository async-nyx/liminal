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

## When it runs

Nothing is measured until it is started from the panel, and stable builds (`LiminalDiagnostics = NO`) never
start it. A static test keeps the panel the only caller.

| Button | Measures | Ends |
|---|---|---|
| **Record** | Frame times and stalls (display link), CPU and memory every 2 s, memory by owner every 30 s, spans and counts | Stop, leaving the app, or 30 minutes |
| **Heat test** | A temperature-log line every 20 s only | Stop or 30 minutes; goes on in the background while sound plays |
| **Snapshot** | One line, once: memory, processor time and wakeups since the start, battery, heat, what the player has fetched | Nothing runs |

Each temperature-log line: thermal state, app CPU since the last line with the four busiest threads, memory,
battery, screen. The log is written to disk every couple of minutes and on Stop. The summary also prints the
recorder's own time.

A frame of 50 ms or more counts as a stall, labelled with the longest main-thread span since the frame before.
No thread polls the main thread.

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

| **A** Sound only with the screen off (3.5) | The sound's own HLS list is played | The video's list at 480p, as before |

Also in 3.5: the temperature log ends each line with the app's **wakeups** since it started (by interrupt
/ of the package from idle: compare two lines); notes for **seek** time, the **sound only** swap and the
bytes AVPlayer fetched; a **rebuffer** count; and, in the exported file, **MetricKit**'s own payloads
(empty until iOS has collected a day).

Also noted: **heard again after** (the silence at a change to or from sound only), **no small window** (PiP was
expected and none opened), and a download **going on from the part saved** or that part being **refused**.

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
