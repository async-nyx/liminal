# Nghiệm thu Phase 3.5 trên iPhone

Làm theo từng đợt, mỗi lần một đợt; gửi kết quả xong mới sang đợt sau. Đợt 1 không đạt thì dừng.

**Dừng ngay** nếu máy nóng bất thường (khó cầm, iOS báo nhiệt độ, hoặc Snapshot ghi `thermal 2` trở lên): tắt
video, để nguội, ghi lại đang làm bước nào.

## Ba công cụ đo (Settings → About → Performance diagnostics)

| Nút | Ghi gì | Tự dừng khi |
|---|---|---|
| **Record** | Khung hình, stall, CPU, RAM mỗi 2 giây; một dòng nhiệt độ mỗi 20 giây | Sau 30 phút, **hoặc app xuống nền / khoá máy** |
| **Heat test** | Một dòng nhiệt độ mỗi 20 giây, chạy cả khi khoá máy có tiếng | Sau **30 phút** |
| **Snapshot** | Một dòng, một lần: RAM, CPU đã dùng, wakeups, pin, nhiệt, dữ liệu player đã tải | Không chạy gì |

Đo **pin** và **zero-idle** thì không bấm Record hay Heat test, chỉ Snapshot. **Clear** xoá cả Snapshot: Export
xong mới Clear. Sau mỗi đợt có đo: **Export** rồi gửi file.

## Đợt 1. Cài và dữ liệu (5 phút)

| # | Làm | Đúng khi |
|---|---|---|
| 1.1 | Cài **đè** IPA mới, cùng Apple ID và bundle ID như lần trước. **Không xoá app.** | App mở được |
| 1.2 | Mở Library và Settings | Lịch sử, đăng ký, video đã tải, cài đặt còn như cũ |
| 1.3 | Settings → About → Performance diagnostics | Có mục này; Record và Heat test đang tắt |

## Đợt 2. Chức năng (25 phút)

| # | Làm | Đúng khi |
|---|---|---|
| 2.1 | Phát video, khoá máy 10 giây | Tiếng tiếp tục |
| 2.2 | Mở khoá | Hình trở lại đúng chỗ, không lặp hay nhảy đoạn |
| 2.3 | Đang phát, vuốt ra màn hình chính | Có tiếng, **không** tự mở PiP |
| 2.4 | Liếc sang app khác 2 giây rồi quay lại | Không ngắt quãng |
| 2.5 | Bấm nút PiP rồi ra màn hình chính | Cửa sổ nhỏ chạy |
| 2.6 | Bật **Picture in picture when leaving the app**, đang phát thì khoá máy; xong thì tắt lại | Vẫn có tiếng |
| 2.7 | Music: phát một bài, khoá máy, bấm bài kế | Chuyển được, có tiếng |
| 2.8 | Chọn tốc độ 4x trên một video dài, xem 30 giây | Chạy nhanh thật; nếu phải dừng để tải thì app báo |
| 2.9 | Kéo video xuống Mini Player, phát/dừng, đóng, mở lại | Nút ăn ngay, không mất vị trí |
| 2.10 | Controls: chạm hiện/ẩn, tua hai lần chạm, kéo thanh tua, toàn màn hình | Phản hồi ngay, không lệch |
| 2.11 | Mở bảng cài đặt video: đổi chất lượng, tốc độ, phụ đề | Áp dụng đúng, bảng đóng mượt |
| 2.12 | Bấm vài chip ở Home và Search (cả chip Music) | Đúng nội dung; Music hiện bài hát |
| 2.13 | Đặt Theme theo hệ thống, đổi sáng/tối trong Control Center | App đổi theo |
| 2.14 | Ô tìm kiếm, **không** bấm micro | Không có hộp xin quyền nào |
| 2.15 | Bấm micro, cho phép, nói một từ khoá; lần khác bấm micro rồi vuốt ra ngoài | Ra kết quả; chấm cam tắt sau khi nghe xong hoặc rời app |
| 2.16 | Tải một video dài, đến khoảng 40% thì vuốt tắt app, mở lại, vào Downloads | Ghi: chạy tiếp từ gần 40% hay từ 0% |
| 2.17 | Đang xem giữa video, vuốt tắt app, mở lại | Đúng video, đúng vị trí, đang tạm dừng |

## Đợt 3. Audio-only có thật không tải hình (10 phút, không Record)

| # | Làm | Đúng khi |
|---|---|---|
| 3.1 | **Clear**. Phát một video YouTube dài (không phải live, không phải video đã tải), khoá máy **5 phút** | Có tiếng |
| 3.2 | Mở khoá, chờ hình, **Snapshot**, Export | Dòng `sound only ended` ghi `picture 0x0` và dưới khoảng **30 KB/s** |

Hình khác `0x0` hoặc tốc độ cao hơn nhiều, hoặc không có dòng này: audio-only **không đạt**, dù vẫn nghe được.

## Đợt 4. Zero-idle, diagnostics không chạy (25 phút)

Vuốt tắt app và mở lại trước khi bắt đầu; không bấm Record hay Heat test.

| # | Làm |
|---|---|
| 4.1 | **Clear** → **Snapshot** → đóng bảng, ở Home, không chạm **10 phút** (Auto-Lock: Never) → **Snapshot** |
| 4.2 | Phát video rồi **tạm dừng**, **Snapshot**, khoá máy **10 phút**, mở khoá, **Snapshot** → Export. Đặt Auto-Lock như cũ |

Đọc hiệu giữa hai dòng: `cpu total` và `wakeups`. Máy khoá lúc tạm dừng thì gần như không được tăng.

## Đợt 5. Khung hình và RAM, chạy lâu (có Record, không khoá máy)

Auto-Lock: Never. **Clear** → **Record** → đóng bảng.

| # | Làm |
|---|---|
| 5.1 | Home cuộn 30 giây; tìm kiếm, cuộn 20 giây, mở video; tua, mini player, mở lại → **Stop**, Export |
| 5.2 | **Clear** → **Record**, **15–30 phút**: luân phiên cuộn (Home, kênh, tìm kiếm) và xem video → Export trước khi khoá máy |

Đọc: p95/p99, hitch%, stall; RAM ở dòng nhiệt độ đầu và cuối, `mem max`, `memory now`; `gc n/max`.

## Đợt 6. Nhiệt (30 phút)

| # | Làm |
|---|---|
| 6.1 | **Clear** → **Heat test**, phát video, khoá máy 30 phút, mở khoá → Export. Heat test đã tự dừng là đúng |

## Đợt 7. Pin, không Record, không Heat test

Mỗi bài 60–120 phút, rút sạc, pin đầu 80–90%, độ sáng cố định (tắt Auto-Brightness), cùng âm lượng và Wi-Fi.
**Snapshot** ngay trước và ngay sau; ghi % pin và số phút.

| # | Bài |
|---|---|
| 7.1 | Nghe nền video YouTube (audio-only), khoá máy |
| 7.2 | Tải trước, bật Airplane Mode, nghe offline, khoá máy |
| 7.3 | Xem video 720p, màn hình sáng |

## Đợt 8. So với YouTube (nếu làm được)

Lặp 7.3 bằng app YouTube: cùng video, chất lượng, độ sáng, âm lượng, mạng, thời lượng, mức pin đầu; máy nguội.
So % pin tụt. Bài nghe nền chỉ so được khi tài khoản YouTube có Premium; không có thì ghi "không so được".

## Đợt 9. Đối chứng, chỉ khi số liệu chỉ ra cần

Đổi **một** công tắc rồi lặp lại đúng bài đã thấy vấn đề.

| Công tắc | Khi nào |
|---|---|
| **E** engine riêng luồng, **L** engine riêng cho video | stall khi cuộn, mở video chậm |
| **B** blur sau bìa bài hát | GPU hoặc hitch cao ở danh sách nhạc |
| **P** parallel rendering (đóng và mở lại app) | hitch cao mà main thread không có span lớn |
| **A** audio-only | so pin và dữ liệu với danh sách 480p |
| **GC** | `gc max` cao. Không phải công tắc trong app: phải build thêm một IPA với `concurrent_gc` tắt |

Chữ ký Apple ID miễn phí hết hạn sau 7 ngày; ký lại phải dùng đúng Apple ID và bundle ID để giữ dữ liệu.
