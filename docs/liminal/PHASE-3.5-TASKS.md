# Phase 3.5: checklist hiệu năng và năng lượng

**Native Release Gate: RED.** Chưa push, chưa chạy CI, chưa build IPA.

| Trạng thái | Nghĩa |
|---|---|
| VERIFIED | Một test chạy đúng hành vi đó đã qua |
| IMPLEMENTED | Đã có trong code, biên dịch cho iOS được, chưa chứng minh trên iPhone |
| BLOCKED | Phải có iPhone mới xác định được; ghi rõ cần đọc số gì |

Tốc độ, nhiệt, pin, RAM không được tính là VERIFIED nếu chỉ đo trên laptop.

| # | Nhiệm vụ | Trạng thái |
|---|---|---|
| 01 | CPU workload | IMPLEMENTED, đo: BLOCKED |
| 02 | GPU workload | BLOCKED |
| 03 | RAM và allocations | BLOCKED |
| 04 | GC | BLOCKED |
| 05 | Engine lifecycle | IMPLEMENTED |
| 06 | SABR WebView lifecycle | IMPLEMENTED |
| 07 | Audio-only thật | IMPLEMENTED (chọn danh sách âm thanh: VERIFIED) |
| 08 | Nghe nền | IMPLEMENTED |
| 09 | Zero-idle | IMPLEMENTED (luật dừng của player: VERIFIED) |
| 10 | Quản lý tài nguyên thích ứng | IMPLEMENTED |
| 11 | Thermal | IMPLEMENTED, hiệu quả: BLOCKED |
| 12 | Network | IMPLEMENTED, đo: BLOCKED |
| 13 | Giải mã ảnh và cache | BLOCKED |
| 14 | Cuộn liên tục | IMPLEMENTED (luật tải trước: VERIFIED), đo: BLOCKED |
| 15 | Khởi động video | IMPLEMENTED, đo: BLOCKED |
| 16 | Seek và buffering | IMPLEMENTED (chỉ instrumentation mới) |
| 17 | Tốc độ tải | BLOCKED |
| 18 | Resume download | IMPLEMENTED (kế hoạch khôi phục: VERIFIED) |
| 19 | Khôi phục trạng thái | VERIFIED trong Playground; trên iPhone: chưa |
| 20 | Chi phí và độ phủ diagnostics | IMPLEMENTED (recorder tắt mặc định: VERIFIED) |

## 01. CPU workload
- **Hiện trạng:** bản ghi 3.4: main thread chỉ còn `player.tick`; `engine.channel` 57 lần, trung bình 248 ms (tải cả trang kênh để lấy avatar).
- **Giải pháp:** thẻ phải ở trên màn hình 600 ms mới hỏi avatar; bỏ các timer thừa (mục 09).
- **Code:** `Thumbs.kt`, `IosPlayer.kt`.
- **Test:** biên dịch. Trên máy đọc: `counts: avatar fetch`, `cpu avg/max`.

## 02. GPU workload
- **Hiện trạng:** chưa biết GPU tốn vào đâu. Ambient glow hỏi khung hình vô ích đã bỏ.
- **Giải pháp:** không sửa theo đoán. So hai công tắc B (blur bìa bài hát) và P (parallel rendering).
- **Code:** không đổi thêm; MetricKit trong file export có thời gian GPU.
- **Test:** BLOCKED. Đọc: `memory by owner` (GPU, IOSurface), `metricKit`.

## 03. RAM và allocations
- **Hiện trạng:** 647 MB ngay ở Home đầu tiên, trước khi mở video: là mức nền, không phải tích tụ. Chưa biết thành phần nào giữ.
- **Giải pháp:** khi có memory warning: bỏ list và ảnh giữ tạm, trim engine, thả WebView, gọi GC.
- **Code:** `Main.kt`.
- **Test:** BLOCKED. Đọc: `memory by owner`, `at peak`.

## 04. GC
- **Hiện trạng:** dừng tới 20 ms ở bản 3.4; bản 3.5 dùng `cms` (thử nghiệm trong Kotlin 2.2).
- **Giải pháp:** giữ `cms`, có đường lùi trong báo cáo; thêm `GC.schedule()` sau memory warning.
- **Code:** `gradle.properties` (round 1), `Main.kt`.
- **Test:** BLOCKED. Đọc: `gc n/max ms` và `stalls`.

## 05. Engine lifecycle
- **Hiện trạng:** hai context JavaScript; context video được thả khi xuống nền mà không phát.
- **Giải pháp:** giữ như round 1; master playlist chỉ đọc một lần cho mỗi video.
- **Code:** `Engine.kt` (round 1), `IosPlayer.kt`.
- **Test:** static test: mọi context đi qua loader đã kiểm hash.

## 06. SABR WebView lifecycle
- **Hiện trạng:** tạo xong thì sống mãi, kèm phiên, file tạm và một vòng quét mỗi phút.
- **Giải pháp:** thả khi memory warning hoặc xuống nền không phát, chỉ khi không có fetch, câu hỏi đang chờ, video đang mở hay tải xuống nào dùng nó. Vòng quét dừng khi hết file.
- **Code:** `Sabr.kt`, `SabrHost.kt`, `WebSabr.kt`, `Streams.kt`, `Main.kt`.
- **Test:** biên dịch. Chưa có test chạy WebView. Trên máy: ghi chú `sabr web view released`, rồi mở lại video đó.

## 07. Audio-only thật
- **Hiện trạng:** nghe nền vẫn tải video 480p; chế độ nhạc cũng tải cả hình vì player iOS bỏ qua `audioOnly`.
- **Giải pháp:** phát riêng playlist âm thanh trong HLS master, chuẩn bị xong mới đổi, giữ đúng vị trí; không có hoặc lỗi thì dùng 480p. Quay lại app thì trả video đúng chất lượng đã chọn. Không áp dụng cho live, video offline, AirPlay, SABR.
- **Code:** `AudioRendition.kt`, `IosPlayer.kt`, công tắc **A** trong diagnostics.
- **Test:** `AudioRenditionTest` (4). Trên máy: ghi chú `sound only: in place after … ms`, độ hụt tiếng, `fetched … KB`.
- **Chuyển đổi (vòng 5):** rời app thì chờ 4 giây mới đổi nguồn (liếc nhanh sang app khác không bị đổi); đổi nguồn seek chính xác nên không lặp đoạn; vẫn một player. Bật PiP (mặc định bật) mà 1,5 giây không có cửa sổ PiP (thường là khi khoá máy) thì chuyển sang chỉ nghe.
- **Rủi ro:** vẫn có thể hụt tiếng ngắn lúc đổi và lúc quay lại video; việc iOS có mở PiP khi khoá máy hay không chưa kiểm chứng trên máy. Đọc: `sound only: heard again after … ms`, `back to video: heard again after … ms`, `no small window: sound alone`.

## 08. Nghe nền
- **Hiện trạng:** video kế tiếp mất giới hạn 480p; nút AirPlay poll mỗi giây.
- **Giải pháp:** mọi item mới đi qua một chỗ áp giới hạn; dừng poll khi ở nền; video kế tiếp chỉ xin âm thanh.
- **Code:** `IosPlayer.kt`, `AirPlay.kt`, `Energy.kt`.
- **Test:** static test `aNewItemOnTheiPhoneKeepsTheSoundOnlyLimit`. Trên máy: Heat test 30 phút, khoá màn hình.

## 09. Zero-idle
- **Rà toàn app (vòng 5):** vòng lặp còn lại đều chỉ chạy khi phần giao diện của nó đang hiện, khi đang phát, hoặc khi đã cấu hình server. Đã sửa thêm: hẹn giờ "hết chương" hỏi vị trí 2,5 lần/giây kể cả lúc dừng. Micro tìm bằng giọng nói được đóng khi xuống nền.
- **Hiện trạng:** tạm dừng vẫn đọc player mỗi giây; chuông, auto-save, smart download, kiểm tra cập nhật, đồng bộ server có timer riêng.
- **Giải pháp:** player dừng hẳn khi không gì tự đổi (đổi rate, play, seek, hiện hình thì đọc lại); timer định kỳ chỉ chạy khi app ở trên màn hình và không tiết kiệm pin; không có server hay kênh cập nhật thì không hẹn giờ.
- **Code:** `PlaybackPolicy.tickMs`, `IosPlayer.kt`, `Energy.whileHere`, `Activity.kt`, `AutoSave.kt`, `Premium.kt`, `App.kt`, `ServerSync.kt`.
- **Test:** `TickPolicyTest` (2). Trên máy: `wakeups` trong temperature log, lúc pause và lúc khoá máy.

## 10. Quản lý tài nguyên thích ứng
- **Hiện trạng:** chỉ có cờ `Energy.saving`.
- **Giải pháp:** dùng lại lifecycle và cờ đó, không thêm Resource Governor. Nóng hoặc Low Power Mode: hoãn avatar, tải trước, việc định kỳ.
- **Code:** `Energy.kt`, `Main.kt`.
- **Test:** biên dịch.

## 11. Thermal
- **Hiện trạng:** máy rất nóng ở bản round 1; chưa chứng minh được nguyên nhân.
- **Giải pháp:** các mục 07, 08, 09, 10. Không giảm chất lượng ngầm.
- **Test:** BLOCKED. Heat test: `thermal`, CPU theo thread, pin, 60–120 phút.

## 12. Network
- **Hiện trạng:** master playlist tải hai, ba lần; avatar tốn cả trang kênh.
- **Giải pháp:** đọc master một lần trong app (AVPlayer vẫn tự đọc bản của nó); trì hoãn avatar; nghe nền chỉ xin âm thanh.
- **Code:** `IosPlayer.kt`, `Thumbs.kt`.
- **Test:** BLOCKED cho số đo. Đọc: `fetched … KB`, `metricKit` (byte mạng).

## 13. Giải mã ảnh và cache
- **Hiện trạng:** cache RAM bị Coil giới hạn 128 MB, đĩa 150 MB (đọc từ code); Coil giải mã theo kích thước hiển thị.
- **Giải pháp:** không đổi: chưa có bằng chứng đây là nguyên nhân RAM, giảm cache sẽ tăng giải mã lại.
- **Test:** BLOCKED. Đọc: `images x/y MB` trong `memory by owner`.

## 14. Cuộn liên tục
- **Hiện trạng:** round 2 đã tải trang sớm theo tốc độ cuộn, thử lại khi lỗi, tải trước thumbnail, chặn mở nhầm.
- **Giải pháp:** giữ nguyên; loại trùng mỗi trang là O(n), ổn với 500 mục.
- **Code:** `ScrollCalm.kt`, `ScrollPolicy.kt` (round 2).
- **Test:** `ScrollPolicyTest`. Trên máy: p95/p99, hitch%, lost khi cuộn 100–500 video.

## 15. Khởi động video
- **Hiện trạng:** round 1 đã tách engine cho stream, hoãn master playlist, giữ poster tới khi có hình.
- **Giải pháp:** không sửa thêm khi chưa có timeline trên máy.
- **Test:** BLOCKED. Đọc: `opening a video`.

## 16. Seek và buffering
- **Hiện trạng:** thanh tua chỉ seek khi thả tay (đọc code); 4x đã đổi cách chờ buffer ở round 2.
- **Giải pháp:** thêm số đo, không đổi hành vi.
- **Code:** `IosPlayer.kt`.
- **Test:** đọc: `seek: playing again after … ms` (sai số 250 ms), `counts: rebuffer`, `stalls` của AVPlayer.

## 17. Tốc độ tải
- **Hiện trạng:** `AVAssetDownloadURLSession` do iOS lên lịch; chưa có số đo.
- **Giải pháp:** không chỉnh theo đoán.
- **Test:** BLOCKED. Đọc: `download …: … Mbit/s`, so với Wi-Fi.

## 18. Resume download
- **Hiện trạng:** mở lại app là huỷ hết tải dở.
- **Giải pháp:** lưu danh sách đang tải; task iOS còn giữ thì tiếp tục. Mất task (vuốt tắt app, mất mạng) thì giữ gói `.movpkg` dở và tải tiếp từ gói đó khi địa chỉ YouTube còn hạn; iOS từ chối gói dở thì xoá và tải lại từ đầu (tối đa 3 lần mở app).
- **Giới hạn:** không tải tiếp được khi địa chỉ đã hết hạn (vài giờ), khi dùng danh sách tự dựng (HlsBridge) hoặc server cần header đăng nhập. Cách tải tiếp của Apple từ gói dở chưa có tài liệu chắc chắn: **phải nghiệm thu trên iPhone**.
- **Code:** `DownloadResume.kt`, `OfflineIos.kt`, `Main.kt`.
- **Test:** `DownloadResumeTest` (5). Trên máy: tải một video dài, đợi khoảng 40%, vuốt tắt app, mở lại và xem thanh tiến độ ở mục Tải xuống chạy tiếp từ gần 40% hay từ 0%.

## 19. Khôi phục trạng thái
- **Hiện trạng:** iOS đóng app thì quay về Home.
- **Giải pháp:** lưu khi xuống nền: tab và các trang, vị trí cuộn, video hoặc hàng đợi nhạc cùng tiến độ. Mở lại trong 24 giờ: về đúng chỗ, media ở trạng thái tạm dừng. Không khôi phục khi app hỏi "ai đang xem" (nhiều hồ sơ); đang tắt lịch sử hoặc ẩn danh thì không ghi trang tìm kiếm và video.
- **Giới hạn:** feed Home được tải mới nên vị trí cuộn chỉ gần đúng; vài trang (Stats, Album, Artist…) không khôi phục.
- **Code:** `RestoreCodec.kt`, `Restore.kt`, `Lists.kt`, `Playback.kt`, `Main.kt`.
- **Test:** `RestoreCodecTest` (3); `gradlew :playground:restoreTest` lưu rồi mở lại trong một app state mới (11 kiểm tra). Test này bắt được lỗi không ghi được file khi thư mục dữ liệu chưa có; đã sửa. Trên máy còn phải xem: iOS đóng app rồi mở lại.

## 20. Chi phí và độ phủ diagnostics
- **Hiện trạng:** recorder chỉ chạy khi bấm, tự dừng, in ra thời gian của chính nó.
- **Giải pháp:** thêm wakeups, MetricKit, seek, rebuffer, byte đã tải, công tắc A.
- **Code:** `PerfProbe.kt`, `Perf.kt`, `PerfPanel.kt`, `IosPlayer.kt`.
- **Test:** static test `theRecorderRunsOnlyWhenAskedForFromItsPanel`. Trên máy: `the recorder's own time`; so Record bật và tắt.
- **Không đo được trên máy này:** GPU time theo khung hình và stutter ở render server (cần Instruments); MetricKit chỉ có dữ liệu sau khoảng một ngày.

## Trạng thái cây mã nguồn
Phần UI (a0179c98) và phần hiệu năng đã commit trên `liminal/ui-3.4`. Trên cây cuối: `:verify:test`, cross-compile iosArm64 và `:playground:restoreTest` đều qua. Chưa link framework, chưa chạy trên simulator hay iPhone (chỉ CI làm được).

## Việc trên laptop
Không còn mục nào tôi biết là làm được mà chưa làm. Các mục BLOCKED cần iPhone. Các mục IMPLEMENTED cần iPhone để thành VERIFIED.

## Thứ tự đo khi có IPA
1. Cài đè (không xoá app), kiểm tra mở được và dữ liệu còn.
2. Chức năng: nghe nền (khoá máy, chuyển bài), mở lại app, chế độ nhạc, tải rồi vuốt tắt app.
3. Record: Home, tìm kiếm, mở video, cuộn, mini player; Export.
4. Heat test: phát khi khoá máy 30 phút; tạm dừng 10 phút (đọc `wakeups`).
5. So công tắc A, L, B, P khi số đo chỉ ra cần.
