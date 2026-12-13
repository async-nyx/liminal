# Phase 3.4: UI redesign inventory

Branch `liminal/ui-3.4`, from the Phase 3.3 checkpoint `e523c569`. UI commits stay here. Performance
work stays on `liminal/native-3.3`, so before/after numbers compare the same UI.

## Design system today (`ui/Theme.kt`)

| Area | Today | Problem for 3.4 |
|---|---|---|
| Looks | 3 looks selected in Settings → Design: Classic (teal), Liminal 1.5 (blue), YouTube (red). The accent changes per look | Three identities and no Liminal one. Every colour read goes through `LocalLook` |
| Theme modes | System, Light, Dark, Black (AMOLED), plus "when it's dark" for System | Fine. Keep System / Light / Dark / Black |
| Colours | 3 light and 3 dark schemes. Rows sit in grey boxes (`surfaceContainer`) | Boxes instead of separators add overdraw and visual weight |
| Corners | 12–24 dp, scaled by a Corners setting (0–2×). Pill tabs, pill buttons, pill search | Too round. Phones don't need a corner setting |
| Type | Pretendard. Titles ExtraBold with negative tracking; Settings title 26–30 sp | Too heavy for a minimal iOS feel |
| Motion | M3 tokens: 150 / 250 / 350 ms | Fine. Audit only the animations that run often |
| Effects | `Brush` / `blur` / `shadow` in 23 UI files: Ambient mode, Neon frame, song-cover blur, glass looks | Against the rules: no gradient, neon, glow or heavy blur |
| Tab bar | Floating rounded bar: Home, **Shorts**, Subscriptions, Music, Library | Shorts must go. Make it a flat bar |
| Top bar | Logo, bell, search, settings, and a back arrow on inner pages | Settings and Watch repeat a header |

## Settings today (`ui/SettingsScreen.kt`, 1,104 lines)

There are 12 categories, shown as pills plus one long list. iOS shows about **105 rows**: around 120 rows
in total, minus the ones only for Windows, Android or TV.

| Category | Rows on iOS (main ones) |
|---|---|
| Display & theme | Theme, When it's dark, Design, Corners, Compact list, Big cards under the video, Text size, Hide tabs while scrolling, Floating mini player, Title under mini player, Search box at the bottom, Hide system bars, Tab bar, Beside the video, Neon frame, Music tab, Logo in top bar, Opening animation |
| Language & region | Language, Region |
| Player & playback | Pause/Stop when leaving the video, Full screen picture, Default speed, Remember speed per channel, Autoplay, Chapters as Next/Previous (+2 timings), Tap to pause, Captions (+size, background, position), Double-tap to skip, Swipe to seek, Swipe brightness/volume, Vibration, Full screen when sideways, Cast button, Video at a glance, Nearby devices, Sync library / phrase / allowed devices, Most replayed, Moments from comments, Progress line, Ambient mode, Theater mode, Only the video, Background play, PiP when leaving, Keep playing after swipe away, Read further ahead, 4 player buttons |
| Quality | Quality, Quality on mobile data, Frame rate, Video codec, Sound quality |
| Music | Loudness matching, Equalizer, Sound only for music, Lyrics position, Clear music history |
| Feeds & focus | Calm mode, Hide thumbnails, Hide comments, Hide watched, Home opens on, Turn off home feed, Fade watched, Group feeds, Hide bell, Turn off subscription feed, Only my groups, Shorts from same channel, Hide Shorts, Hide AI-made channels, Hide related, Under the video |
| Home page | Your interests, Focused Home, Continue watching, one switch per Home row |
| Integrations | SponsorBlock (+categories, highlight), DeArrow (+thumbnails), Show dislikes, AI assistant (address, key, model) |
| Wellbeing | Watch time, Break reminder, Daily reminder, Kids mode |
| Your data | Pause history, Don't learn, What Liminal learned, Import, Google Takeout, Manage subscriptions, Export, Clear history, Erase everything, People on this device (+PIN), Liminal server |
| About | Check for updates, Check now, YouTube engine, Copy error log, What's new, Licenses and source, Disclaimer, Performance diagnostics (test builds only) |

## How settings will be removed

Only rows are hidden. `Settings` (the data model), saved files, defaults and import/export stay as they
are, so an install over the existing app keeps every value. Security rows are not touched: Export, Erase,
PIN, Kids mode, server, engine, licences.

## Settings kept (user's choice, 2026-12-13: "Light/Dark only, minimum settings")

`KEEP` in `SettingsScreen.kt`. Phones and the Playground show only these rows; a TV keeps the old list.

| Group | Rows |
|---|---|
| Display | Theme: **Light / Dark** (an older "follow the system" or "black" shows as what it looks like) |
| Language | Language |
| Playback | Autoplay, Captions, Background play, Picture in picture when leaving the app |
| Quality | Quality |
| Integrations | SponsorBlock |
| Your data | Pause watch history, Import, Export, Clear watch history, Erase everything, Liminal server |
| About | YouTube engine, Copy error log, Liminal version, Licenses and source, Disclaimer, Performance diagnostics (test builds) |

Hidden from the UI but still working with their saved values: People/PIN and Kids mode (a Kids lock
still guards Settings), Region, and all the other rows. Switches show their name only; rows are flat with
hairlines.

## Done in this draft (`d2343351`)

- Design tokens: one look `LIMINAL` on phones. Neutral greys, blue `#1D5BFF` (dark `#5B8CFF`) from the
  logo, corners ×0.6, lighter type (Bold page titles, SemiBold names, no tight tracking).
- Settings: about 20 rows, with no search box or category pills.
- Tab bar: flat, full width, with a hairline on top, no capsule, shadow or spring animation. Shorts is gone
  from phones: no tab and none in lists (`AppState.noShorts`).
- Checks: iOS Kotlin cross-compile OK; `:verify:test` 40/40.
