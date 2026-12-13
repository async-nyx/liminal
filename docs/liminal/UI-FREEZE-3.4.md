# Liminal Native — Phase 3.4 UI freeze

The interface was reviewed on the desktop Playground and approved on 2026-12-13. From this checkpoint on:
no redesign, no new widgets or features, until the lag on the iPhone is fixed.

Native gate: **RED** (not yet accepted on the device). Web: AMBER, frozen.

This file supersedes the draft description in `UI-3.4-INVENTORY.md` where the two differ (for example, the
final tab bar is a floating capsule with five tabs).

## Final verification

| Check | How | Result |
|---|---|---|
| Unit and security tests | `:verify:test`, all tasks re-run | 47/47 passed |
| iOS Kotlin | `:ios:compileKotlinIosArm64` (cross-compile, no link) | passed |
| Playground | `:playground:compileKotlin` | passed |
| Cache, state, request deduplication | code review of `ScreenCache`, `ListCache`, `Pager` | 3 defects found and fixed, below |
| One shared dialog | search for `AlertDialog(` outside `CompactDialog.kt` | none left |
| Diagnostics still reachable | CI input → Info.plist → `PerfProbe` → Settings row, and the E/B/P switches | present |
| New timers or endless loops | diff search | none in app code |
| Install over the old build | new settings fields have defaults; unknown keys are ignored; no file is moved or migrated | by code review only |

## Fixed during verification

1. Leaving a page while it loaded the next part of a list counted as a failure. With lists now kept
   between visits, the list stayed cut short for up to ten minutes. A cancelled load is no longer a failure.
2. A next page asked for before a background refresh could be appended to the refreshed list. It is now
   dropped.
3. **Erase everything** left the "You" photo (`you.jpg`) on the device. It now deletes it.

The playground's tab test was not re-run after these fixes.

## Only the iPhone can show (not tested)

Frame pacing and FPS, safe areas, gestures (mini player drag, back swipe, chip slide), dragging the seek
line on the video's edge, Light/Dark on the panel, the system photo picker, the memory warning, and data
surviving the install.

## Known limits, left as they are

- The mini player is a window over the bottom right corner of the page; it can cover the last row there.
- After **Erase everything**, the Home list already in memory stays until it is refreshed or Liminal is
  closed (as before Phase 3.4).
- People (profiles) are hidden on phones. The "You" photo is one file, not one per person.

## Checkpoints

- UI freeze: tag `liminal-ui-freeze-3.4`, branch `liminal/ui-3.4`.
- Phase 3.3 (performance, before the new UI): branch `liminal/native-3.3`, commit `e523c569`.
- The frozen UI is built on top of Phase 3.3, so its test build has the recorder and switches E, B, P.
  The switches compare engine threading, blur and rendering **on the same new UI**. They do not bring back
  the old UI of the first IPA.
