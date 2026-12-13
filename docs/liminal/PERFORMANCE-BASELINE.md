# Performance baseline plan (iPhone 14)

Status: **plan only. No measurement has been made.** Liminal makes no claim of 60 FPS, or of being
lighter than TubeHaus, until the numbers below exist from a real iPhone 14.

## Rules

- Measure first, optimise second. No optimisation without a profile that shows the cost.
- The baseline is the first IPA that passes device acceptance, before any redesign. Record its commit SHA
  and IPA SHA-256 with every result.
- Compare like with like: the same iPhone 14, iOS version, network, videos and settings, battery above 80 %,
  not charging, Low Power Mode off, 5 minutes idle before each run. Do at least 3 runs and report the median.
- TubeHaus comparison: the upstream IPA at the fork point (`63ccbfaa`) on the same phone with the same
  script. Only then can "lighter" or "faster" be claimed.
- Production builds carry no debug overlay, mock data or preview tools. Measuring tools stay outside
  the app, or behind an off-by-default switch that the owner approves separately.

## Metrics and how to get them

| Metric | With a Mac (Xcode Instruments) | Windows only |
|---|---|---|
| Frame time / hitches (scroll Home, open Watch, Mini player drag) | Instruments: Animation Hitches, Core Animation FPS | Screen recording at 60 fps → frame-diff count of dropped frames (rough) |
| Startup (cold, warm) | Instruments: App Launch | Stopwatch from a screen recording: tap → first thumbnail |
| RAM (resident, peak) | Instruments: Allocations / VM Tracker; Xcode memory gauge | Settings → General → iPhone Storage doesn't show RAM; needs the in-app recorder (below) |
| CPU (playback, scrolling) | Instruments: Time Profiler / CPU | In-app recorder |
| Playback start, seek, buffering | Instruments: os_signpost intervals | Screen recording: tap → first frame; seek → frame; count stalls |
| Battery | Instruments: Energy Log (on device) | 30-min playback test: battery % before/after, screen at fixed brightness, airplane + Wi-Fi |
| Thermal state | `ProcessInfo.thermalState` in Energy Log | In-app recorder; or note the iOS "temperature" warning |

## Optional in-app recorder (needs separate approval; not built)

If no Mac is available, a small recorder could be added behind Settings → Diagnostics. It would be **off by
default**, make no network requests and draw no overlay. It would sample:

- every 1 s: `phys_footprint` (task_vm_info), process CPU time, `thermalState`, battery level;
- per frame: a CADisplayLink measuring hitches over 16.7 ms.

It would keep 10 minutes in memory and export a JSON file through the share sheet only when the user taps
Export. It is about 150 lines of Kotlin/Native, all on-device.

## Scenario script (the same for Liminal and TubeHaus)

1. Cold start → Home is ready (thumbnails visible).
2. Scroll Home for 30 s at a steady pace.
3. Search "lofi" → open the 1st result → measure the time to the first frame.
4. Seek to 50 %, then 10 %, measuring each until playback runs again.
5. 10 minutes of 1080p playback: CPU, RAM, thermal.
6. Background (lock the screen) for 5 minutes of audio: CPU, battery.
7. Return to the app → Mini player → open Settings.
