# First native acceptance: iPhone 14 checklist

Fill one row per test, using **PASS / FAIL / BLOCKED / NOT TESTED**, a short note and a screenshot or
recording where it helps. Every row starts as NOT TESTED. Nothing becomes PASS without a real iPhone.

Build under test: commit `________` · IPA SHA-256 `________` · iOS `____` · date `____`

## 0. Before installing

| # | Check | Result | Note |
|---|---|---|---|
| 0.1 | The IPA's SHA-256 equals `Liminal.ipa.sha256` from the CI run | NOT TESTED | |
| 0.2 | Signed with a dedicated Apple Account (not the personal one) | NOT TESTED | |
| 0.3 | Settings → Data → Export done, if this is an update | NOT TESTED | |

## 1. Identity and safety

| # | Check | Result | Note |
|---|---|---|---|
| 1.1 | Home-screen name "Liminal", Liminal icon | NOT TESTED | |
| 1.2 | Files app → On My iPhone: **no** Liminal folder | NOT TESTED | |
| 1.3 | Settings → YouTube engine: "Version 12, built into this version…", never "updated" | NOT TESTED | |
| 1.4 | Settings → Licenses and source: GPL-3.0, TubeHaus credit, notices open | NOT TESTED | |
| 1.5 | No Ko-fi, Discord or upstream links anywhere; Disclaimer opens the licences screen | NOT TESTED | |
| 1.6 | Wrong profile PIN 5×: a wait message, and the timer grows | NOT TESTED | |
| 1.7 | Share → Liminal from Safari or the YouTube app opens the video | NOT TESTED | |

## 2. Core features

| # | Check | Result | Note |
|---|---|---|---|
| 2.1 | Search, then open a result: plays | NOT TESTED | |
| 2.2 | Quality change, captions on/off | NOT TESTED | |
| 2.3 | SponsorBlock skips a sponsor segment | NOT TESTED | |
| 2.4 | Shorts hidden where set | NOT TESTED | |
| 2.5 | Sleep timer stops playback | NOT TESTED | |
| 2.6 | Library: subscribe, history, playlist survive an app restart | NOT TESTED | |
| 2.7 | Offline download, then airplane mode: plays | NOT TESTED | |
| 2.8 | Works on cellular with no laptop, server or Docker | NOT TESTED | |

## 3. Background audio and interruptions (S-01)

Defaults: Background play **on**, "Picture in picture when leaving the app" **off**.

| # | Check | Result | Note |
|---|---|---|---|
| 3.1 | Opening Liminal does **not** stop music already playing in another app (until you press play) | NOT TESTED | |
| 3.2 | Playing, press Home: **audio continues, no PiP window** | NOT TESTED | |
| 3.3 | Playing, lock the screen: audio continues; lock-screen controls play/pause/seek | NOT TESTED | |
| 3.4 | Return to the app: the picture is back and in sync, not black | NOT TESTED | |
| 3.5 | Background play **off**, press Home: playback pauses | NOT TESTED | |
| 3.6 | PiP on leave **on**, press Home: a PiP window appears; closing it with ✕ stops it | NOT TESTED | |
| 3.7 | Incoming call while playing → decline or end: playback resumes by itself | NOT TESTED | |
| 3.8 | Siri while playing: pauses, then resumes after Siri | NOT TESTED | |
| 3.9 | Alarm or timer goes off: pauses; after dismissing, resumes or stays paused (note which) | NOT TESTED | |
| 3.10 | Another app starts audio: Liminal pauses and does **not** restart by itself | NOT TESTED | |
| 3.11 | Headphones or AirPods removed: pauses; the play button shows paused | NOT TESTED | |
| 3.12 | 10 minutes of background audio with the screen locked: no silent stop | NOT TESTED | |

## 4. SABR WebView (S-04)

| # | Check | Result | Note |
|---|---|---|---|
| 4.1 | Videos that need SABR still play (try 5 different videos) | NOT TESTED | |
| 4.2 | Settings → Copy error log: no repeated "sabr: navigation refused" after playing | NOT TESTED | |

## 5. Performance (record only, no target yet; see PERFORMANCE-BASELINE.md)

| # | Measurement | Value | Note |
|---|---|---|---|
| 5.1 | Cold start → Home thumbnails (s) | | |
| 5.2 | Tap a result → first frame (s) | | |
| 5.3 | Seek to 50 % → playing (s) | | |
| 5.4 | Home scroll: visible stutter? (yes/no) | | |
| 5.5 | Battery drop over 30 min of 1080p playback (%) | | |
| 5.6 | Phone warm, hot, or iOS temperature warning? | | |

## Gate

Native can move to **AMBER** only when sections 0–4 have no FAIL. Any S-01 or S-04 FAIL keeps it **RED**.
**GREEN** needs the owner's sign-off after a second build passes.
