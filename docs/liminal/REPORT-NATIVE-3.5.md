# Liminal Native: Phase 3.5 report (performance)

Status: **Native Release Gate RED.** The changes below compile for iosArm64 and pass the security tests.
**None has been measured on the iPhone yet.** Nothing here claims an improvement.

## Reported on the iPhone 14 (3.4 diagnostics build, E on, B on, P off)

Scrolling better but not smooth; opening a video stutters and takes long to play; mini player still
hitches; footprint 650-690 MB; a GC pause up to 20 ms; one main-thread stall of 130 ms.

## Found in the code

| # | Finding | Change |
|---|---|---|
| 1 | One JavaScript context served everything, so a video's streams queued behind watch pages, comments and whole channel pages fetched for avatars (57-139 per session) | Second context and thread for `stream` (switch L); avatar fetches wait while a video opens (10 s at most) |
| 2 | The HLS master list was fetched a second time while AVPlayer was starting | The quality menu's copy waits for the first picture |
| 3 | The poster left as soon as the streams arrived, before AVPlayer had a picture: a black box | The poster stays until `AVPlayerLayer.readyForDisplay` |
| 4 | The player was read every 250 ms, also with no video; a resume point could be applied 250 ms late | 30 ms while starting, 250 ms playing, 500 ms paused or in the background, none when closed |
| 5 | The page under the video was composed from nothing at the start of every pull from the mini player | It stays composed, not drawn |
| 6 | Drag steps of the sheet were dispatched, not applied at once; the release animation could be restarted | Applied at once; a running release keeps going |
| 7 | Each avatar that arrived recomposed every card | A card reads its own channel only |
| 8 | Kotlin/Native's default GC marks with the threads stopped | `kotlin.native.binary.gc=cms` (experimental in Kotlin 2.2) |

The image memory cache is not the cause of the footprint: Coil on iOS caps it at 128 MB (25 % of a fixed
512 MB). What the footprint is made of is now measured on the phone instead of guessed.

Also found in the pre-build review and fixed:

- An engine call that was cancelled midway (a card with an avatar fetch scrolled off) had already taken
  the queued requests of other calls in the same context; those calls then waited until they timed out,
  and the cancelled call's result stayed in the context. Engine calls now run to their end
  (`NonCancellable`); the caller is still cancelled afterwards. This was there before Phase 3.5.
- The page kept composed under the mini player is only the one that was on screen, once loaded. A video
  that starts while folded composes nothing; a memory warning drops the kept page.
- The recorder walked the address space each second while its dialog was open. It now does so once per
  opening, and every 10 s off the main thread while recording.

## The second engine context

- **Created** on the first `stream` call. **Dropped** (`Engine.trim`) on a memory warning (both contexts,
  only those with no call inside), and on going to the background with nothing playing (the video's only,
  kept if it holds the TV path's prepared player script, which takes seconds to make).
- **Security:** the same loader (bundled file, pinned SHA-256), the same `answer()` with `BridgePolicy` for
  every request, no native object in either context. A static test checks there is one way to make one.
- **Shared state:** the visitor identity is behind its own mutex; Backoff's cool-down is shared on purpose;
  the diagnostic log may lose a line when two threads write at once. Neither lane's lock is held across a
  request or while taking another lock.
- **Cost, expected and not yet measured:** some MB of JavaScript heap (the "JavaScript" figure in the
  recorder), one more load of engine.js per session and after a drop (span `engine.load`), one more
  thread. An idle context has no timers, so no CPU. Two interpreters can now run at once: a higher CPU
  peak for the same work. Switch L compares.

## Rolling back the concurrent GC

`cms` is experimental in Kotlin 2.2. Roll back on a crash that the 3.4 build doesn't have, a footprint
clearly higher than without it, or no shorter pauses.

1. At once: install the kept 3.4 diagnostics IPA (f39c5e53) over the app. Data stays.
2. Then run the workflow with **concurrent_gc** unticked (`kotlin.native.binary.gc=pmcs`); to make that
   the default, remove the line from `gradle.properties`. `build-config.txt` in the artifact says which
   collector a build has.

## Edge to edge (iOS)

The iOS root padded the whole app by the safe area and painted the strips: the bands at the top and bottom.
Now it keeps only the sides and the keyboard clear.

- Top: the status bar's strip is part of the top bar; the bar slides away under it.
- Bottom: the Scaffold's bottom padding is gone. Lists add the bar's height to their content padding,
  read while laying out (`ui/EdgeToEdge.kt`); the floating capsule has nothing behind it.
- Video sheet, Now Playing, Welcome and language screens keep their own content clear.
- Full screen is unchanged; the status bar and home indicator are not hidden; no blur was added.
- Not checked: the home indicator's inset (the desktop playground has none), landscape and the keyboard.
  These need the phone.

## CI build time

Run 49123073899: the IPA job took 41 min, of which `linkReleaseFrameworkIosArm64` took 39. The workflow
now passes `-Pliminal.profilePhases=true`, so the next log shows which compiler phase costs it.

Run 49145268747 (commit 9f224d24, cms GC, diagnostics): the IPA job took 40 min, the Gradle link 37 min.
Largest phases from `link.log` (some are nested): LTO bitcode 619 s, object files 382 s, module bitcode
optimisation 360 s, devirtualisation 317 s, redundant static initialisers 195 s. The log is 236k lines,
so turn `-Xprofile-phases` off for ordinary builds.

## Search opening (reported on 9f224d24, not yet built)

The search page slid in 40 dp from the right while the keyboard rose. On touch devices it now appears in place.

## Round 2 (after round 1 on the iPhone; not yet built)

Reported: fast scrolling outruns loading and lists stall; videos open by accident; 4x only loads; the phone gets
very hot (P0); the in-app logo is wrong.

| Item | Change | On the iPhone |
|---|---|---|
| Lists stalling | Next page asked earlier by scroll speed and again while the end is in sight; a failed page is retried (it used to end the list) | NOT TESTED |
| Loading behind a fast scroll | Thumbnails of the next items fetched ahead. Compose's row prefetch stays off (it crashed on Android) | NOT TESTED |
| Accidental opens | A lift that stopped a moving list, slid over 10 dp, or landed on a replaced item opens nothing; no stream prefetch while a list moves | NOT TESTED |
| Above 2x | The rate is set and AVPlayer waits for its buffer instead of starting at once; 60 s kept ahead; after repeated stops, a message offers 2x. The cause is read from the code, not shown on a device | NOT TESTED |
| Speed sheet | Quiet keys, thin slider, colour on the chosen speed only | Desktop screenshot |
| Bottom bar | 53 dp (was 48), 4 dp lower, 90 % opaque | Desktop screenshot |
| AI video filter | The existing AiSList filter under its own heading; off by default | NOT TESTED |
| Heat | See below | NOT TESTED |
| Logo and opening animation | The user chose the app icon's folded triangle. Home, Welcome, About and the opening draw that artwork (white made transparent). Opening: under a second, still with Reduce Motion, once per process. The web app keeps its own logo | Desktop frames looked at; iOS compiles; waiting for the user's approval in the Playground; NOT TESTED on device |

### Heat and energy

No cause is proven. Found and changed: the recorder could stay on with a thread waking 100 times a second (now on
demand only, no polling, ends by itself); the engine asked 200 times a second while idle between steps; a paused
player ticked twice a second; sound in the background fetched the full picture (now 480p at most until return);
when hot or in Low Power Mode, work fetched ahead waits. The concurrent GC (round 1) is a possible contributor:
the per-thread line of the heat test shows its thread.

### Not done

The 650-690 MB footprint; offline download speed; restoring the screen after iOS ends
the app; battery and temperature over 1-2 hours; diagnostics off against on in the same conditions.

## Round 3: background audio and idle (not yet built)

Found by reading the code against the resource policy; none measured.

| Item | Change | On the iPhone |
|---|---|---|
| Sound in the background, next video | The 480p limit sat on the item playing when the app left: the next one in the queue was asked at full size. Every new item now goes through one function that applies it | NOT TESTED |
| Ambient glow | The video page asked the player for a frame every 1-2.5 s; no player here gives one. Players now say whether they can, and the others are not asked | NOT TESTED |
| AirPlay button | Its once-a-second look stops while the app is in the background | NOT TESTED |

Looked at and left as it is:

- The hidden web view (SABR) stays once made. It exists only if a video needed that way of playing, and
  releasing it safely also means dropping the prepared sessions the local server still answers from.
- Downloads left from an earlier run are cancelled at start (their titles are not saved), so a download
  does not resume after iOS ends the app.
- Footprint: the 3.4 recording shows 647 MB already on the first Home page, before any video. It is a
  baseline, not a build-up; what holds it needs the "memory by owner" lines from a 3.5 build.

## Round 4: the whole brief, task by task (not yet built)

The state of all twenty tasks, with code and tests, is in `PHASE-3.5-TASKS.md`. It supersedes the
"left as it is" notes of round 3: the hidden web view is now let go, downloads are taken up again,
and the sound alone plays with the screen off.

## Open

- Measure on the iPhone: opening timeline, scroll, mini player, memory by owner, GC.
- Stutter the display link can't see (render server, GPU): not covered by this recorder.
- Footprint reduction, after the breakdown.
- Offline download speed: AVAssetDownloadURLSession schedules the transfer; measured first.
- Restoring the screen and scroll position after iOS ends the app in the background.
- Battery and temperature over 1-2 hours.

## Vòng 5: hoàn thiện trước IPA tổng hợp

Thay đổi hiệu năng: resume download từ gói dở; chuyển audio-only ít gián đoạn hơn; đường lùi khi PiP không mở; một vòng lặp còn sót khi tạm dừng. Chi tiết ở `PHASE-3.5-TASKS.md` (07, 09, 18, 19).

### Security và privacy: kiểm tra hồi quy phần thay đổi sau bản đã push

Không làm lại audit Phase 3.0–3.2. Phạm vi: các commit sau bản đang ở repo công khai.

| Hạng mục | Kết quả |
|---|---|
| Bí mật trong mọi commit sẽ push | gitleaks: không thấy rò rỉ |
| Dữ liệu cá nhân (email, IP LAN, đường dẫn máy) | Không thấy; mọi commit dùng email noreply |
| Microphone và Speech | Chỉ mở khi đang nghe, đóng khi rời trang hoặc xuống nền; nhận dạng trên máy khi iOS hỗ trợ, nếu không thì gửi Apple (đã ghi trong câu xin quyền) |
| Khôi phục trạng thái | **Đã sửa:** có thể hiện trang tìm kiếm và video của người trước cho hồ sơ được chọn sau; vẫn ghi khi tắt lịch sử |
| JS bridge, `engine.js`, `patch.js` | Không đổi; test ghim hash và `BridgePolicy` đạt |
| SABR WebView | Thêm `release()`: gỡ message handler; tạo lại vẫn gắn navigation guard. Chưa chạy trên máy |
| Keychain | Không đổi; file khôi phục không chứa settings hay secret |
| Dependencies | Không thêm thư viện vào app |

Gói tải dở và danh sách đang tải nằm trong bộ nhớ app, có trong bản sao lưu thiết bị.

### Thời gian build CI

Lần build gần nhất: job IPA 40 phút, trong đó link release Kotlin/Native 37 phút (LTO, object files, tối ưu module, devirtualization). Cache `~/.konan` và Gradle đã bật. Cách rút ngắn đáng kể duy nhất là giảm tối ưu, làm số đo hiệu năng trên máy mất ý nghĩa, nên **không đổi workflow**. Tiết kiệm bằng cách gộp thay đổi vào một lần build.

## Trước IPA: kiểm chứng thư viện, mặc định PiP, đo lường

**Gradle dependency verification** (`gradle/verification-metadata.xml`, keyring trong repo, không gọi key server):
- Thư viện có chữ ký được kiểm bằng 17 khóa PGP, mỗi khóa chỉ cho nhóm thư viện của nó. Khóa Kotlin khớp fingerprint JetBrains công bố (`2FBA 29D0 … 9A87`, khóa con `6F538074…`); bản Kotlin/Native cho macOS do cùng khóa ký.
- 89 artifact không kiểm được chữ ký (chủ yếu `androidx`: khóa không có trên key server) được ghim SHA-256; cả 89 khớp bản tải lại từ kho phát hành và file checksum đặt cạnh.
- Giới hạn: 16 khóa còn lại lấy từ key server ở lần tạo đầu (tin lần đầu); chưa đối chiếu với trang công bố của từng dự án. File tạo trên Windows: nếu runner macOS cần thêm artifact, build sẽ dừng sớm và báo tên, không tự tin thêm.
- Thử: build strict qua; sửa một checksum thì build bị chặn.

**PiP khi rời app** mặc định tắt; lựa chọn đã lưu được giữ. **Diagnostics** thêm nút Snapshot (đọc một lần, không timer), số byte và kích thước hình của item chỉ âm thanh, Record tối đa 30 phút.
