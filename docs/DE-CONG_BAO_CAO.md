# Đề cương báo cáo BTL — Onsu (v3, bám bộ slide "Slide mới" Ch.1–Ch.4)

Cấu trúc 5 chương ánh xạ 1-1 với 4 chương slide + chương cài đặt riêng. Trích dẫn slide theo
tên mục (Ch.2 — Impact–Effort, Ch.3 — System states, Ch.4 — SOLID…), không trích số trang.
`(Đ)` = chèn số liệu/hình thật khi viết; danh sách gom ở cuối file. Đích: 25–30 trang.

Số liệu code (git, 29/11): 90 file Kotlin · 24.605 dòng · 41 file test · game 15 file/2.575 dòng.
Version công nghệ (`gradle/libs.versions.toml`): Kotlin 2.2.10, AGP 9.1.1, Compose BOM 2024.09.00,
Media3 1.5.1, Room 2.7.0, Coroutines 1.10.2, Coil 2.7.0, minSdk 24 / targetSdk 36.

---

## Phần mở đầu (1.5 trang)

- Lý do, mục tiêu, phạm vi (1 nền tảng, cần mạng cho nguồn online, không đồng bộ đa thiết bị,
  không phát video).
- Phương pháp: yêu cầu → thiết kế → cài đặt → kiểm thử; thêm vòng đo API trước khi code (2.13).
- Bảng phân công thành viên `(Đ)`.

---

## Chương 1 — Giới thiệu (3 trang) — slide Ch.1

- **1.1 Khái niệm và đặc trưng của ứng dụng di động** (slide: short-duration & focused purpose,
  responsiveness, data interaction, battery): mỗi đặc trưng một ví dụ từ Onsu — phiên nghe ngắn,
  một việc chính là phát nhạc, phản hồi tức thì khi bấm phát (resolve + pre-warm), cache danh mục
  và giới hạn request lúc mở app, foreground service tiết kiệm so với chạy nền tuỳ ý.
- **1.2 Native và cross-platform**: bảng Android (Kotlin) / iOS (Swift) / Flutter / React Native /
  KMP theo slide; kết luận chọn native — Media3, Room, Compose đều Android-first và phần lớn
  nghiệp vụ phụ thuộc nền tảng (MediaStore, foreground service, Keystore).
- **1.3 MVP lifecycle** (Idea → Prototype → MVP → User Feedback → Improvement → Production Release):
  phạm vi bản nộp là MVP nào, những gì cố tình để sau.

---

## Chương 2 — Phân tích và thiết kế (7–8 trang) — slide Ch.2 + Ch.3

- **2.1 Ba trụ cột đánh giá app** (User Experience / Security & Privacy / Business Goals): đối chiếu
  Onsu từng trụ cột — trải nghiệm (phát nền, offline, gợi ý theo gu), bảo mật (cookie mã hoá
  Keystore, loại trừ khỏi backup, quyền tối thiểu), business (đồ án phi lợi nhuận — ghi rõ).
- **2.2 Khởi tạo ý tưởng** (worksheet: Problem Statement / Target Users / App Category / USP — mỗi
  câu cụ thể, kiểm chứng được) `(Đ)`.
- **2.3 Nghiên cứu thị trường**: khảo sát + phỏng vấn `(Đ)`; **SWOT** 4 ô so với Spotify / YouTube
  Music / local player.
- **2.4 Impact–Effort matrix**: xếp feature Onsu vào Quick Wins / Major Projects / Fill-ins /
  Thankless Tasks (ví dụ: tải offline = Quick Win; đăng nhập cookie = Major Project; poToken =
  Thankless).
- **2.5 MVP user stories** đúng khuôn "As a [user], I want [goal], so that [value]" `(Đ)`.
- **2.6 User flow** 3 luồng, mỗi mũi tên ghi điểm có thể rơi: (a) bấm bài từ tìm kiếm → resolve →
  phát; (b) đăng nhập cookie; (c) vào game từ bài đang phát.
- **2.7 Persona** đủ 5 trường slide `(Đ)`.
- **2.8 Information Architecture**: bottom navigation **5 mục** (chạm trần 3–5 của slide); các màn
  xếp chồng (Playlist detail, Local music, Profile, YouTube login, 4 màn game) và BackHandler.
- **2.9 Wireframe → Mockup → Prototype**: 1 màn hình, 3 mức fidelity `(Đ)`.
- **2.10 Design system và tokens** (Colour / Type / Shape / Motion): bảng 6 token hai theme +
  bảng contrast đo theo công thức WCAG (4.5:1 chữ thường, 3:1 chữ lớn) — số đo, không suy diễn.
- **2.11 Accessibility**: touch target ≥ 48×48 dp (visual size ≠ touch size), contrast, non-colour
  cues (icon + nhãn + trạng thái), semantics (name / role / state / action — `contentDescription`,
  `Role`), text scale 200%. Tình trạng hiện tại của Onsu từng mục `(Đ)`.
- **2.12 Thiết kế CSDL**: ERD **10 bảng** Room v6 (7 bảng nhạc + `play_events` + 2 bảng game);
  `ownerId` tách dữ liệu theo tài khoản; khoá ghép `(songId, difficulty, chartVersion)`; migration
  1→6 và `fallbackToDestructiveMigration` (rủi ro đã ghi nhận).
- **2.13 Thiết kế mini-game**: control khớp dữ liệu (discrete choice 4 hướng), độ khó đến từ nhịp
  độ (cửa sổ chấm ±45/100/170 ms cố định), phản hồi 5 trạng thái Idle/Pressed/Loading/Success/
  Failure, chart tất định FNV-1a, chấm điểm chuẩn hoá full combo = 1.000.000, âm PCM không asset,
  haptics qua interface. Chi tiết đầy đủ: kế thừa mục 3.8 bản v1 (git history).

---

## Chương 3 — Kiến trúc ứng dụng (5–6 trang) — slide Ch.4

- **3.1 Ba câu hỏi kiến trúc** (code nào nằm ở đâu / ai được phụ thuộc ai / dữ liệu chảy theo hướng
  nào) và 6 lý do mobile cần kiến trúc (lifecycle, mạng bất ổn, tài nguyên, store release, đa thiết
  bị, nhóm phát triển) — mỗi lý do một ví dụ từ Onsu (xoay máy mất state → `rememberSaveable`;
  mạng yếu → resolve + pre-warm + cache; mỗi object/coroutine có đúng một owner và vòng đời).
- **3.2 Phân lớp** theo Android architecture guide (UI / Domain / Data): bảng package thật
  - UI: `ui/screens`, `ui/components`, `MainActivity`
  - State/Domain: `scoring/QueueManager`, `scoring/AffinityModel`, `player/QueueReconciler`
    (thuần Kotlin, không import Android — test JVM được)
  - Data: `data/remote/YouTubeMusicSource`, `data/repository/MusicRepository`, `data/local/` (Room),
    `data/download/`, `data/auth/`
  Quy tắc phụ thuộc: UI → state holder → data; data không import UI. Ghi nhận trung thực: Onsu
  **không** có tầng use case riêng (guide gọi là optional) — nghiệp vụ nằm trong state holder và
  repository.
- **3.3 Data & state flow (UDF)**: `StateFlow` (`queueState`, `currentIndex`, `isPlaying`,
  `currentPositionMs`) → `collectAsState` → Compose render; sự kiện đi lên qua hàm gọi
  (`playTrackAtIndex`, `toggleLike`). `QueueReconciler` là hàm thuần so khớp queue ↔ player — vai
  trò reducer. Đối chiếu bảng MVC/MVP/MVVM/MVI của slide: Onsu là **MVVM + UDF dùng StateFlow**,
  không phải MVI nghiêm ngặt (nhiều StateFlow riêng thay vì một sealed state) — ghi trade-off và
  lý do.
- **3.4 SOLID / KISS / DRY / YAGNI áp vào Onsu** — bảng: nguyên lý · vị trí trong code · nội dung:
  - SRP: `YouTubeMusicSource` chỉ InnerTube; `TrackDownloader` chỉ tải về; `QueueReconciler` chỉ
    tính hiệu chỉnh queue.
  - OCP: `AdaptiveDataSourceFactory` chọn DataSource theo host — thêm host mới không sửa player.
  - LSP/ISP: thừa kế listener của Media3; interface tách theo vai trò.
  - DIP: `PlayerConnection` nhận `trackResolver` từ ngoài (inject), test thay resolver giả;
    `GameHaptics` bọc interface.
  - KISS/DRY/YAGNI: dùng `org.json` thay thêm thư viện serialization; chart tự encode chuỗi (trade-off
    ghi trong code); không dựng layer/plugin khi chưa có yêu cầu thật.
- **3.5 Testing pyramid** (nhiều test dưới, ít trên): JVM thuần (engine, chart, scoring, policy,
  reconciler — không cần thiết bị, chạy ms) → Robolectric (Room, UI state) → kiểm thử thủ công trên
  emulator/máy thật. Số liệu từng tầng `(Đ)`.
- **3.6 Patterns liên quan áp dụng được**: offline-first / single source of truth (download vào
  MediaStore, restore session), repository + cache (pool cache + stream cache), design-to-engineering
  handoff (testTag, token tập trung `MusicStyles.kt`).

---

## Chương 4 — Cài đặt (6–7 trang)

Mỗi mục: vấn đề → thiết kế → cài đặt → dẫn chứng (ảnh/log/test). `(Đ)` ảnh từ
`docs/screenshots/` hoặc chụp mới.

- **4.1 Nguồn nhạc YouTube (InnerTube)**: vì sao Data API v3 không đủ; search `WEB_REMIX` có phân
  trang (20 dòng + continuation); radio `RDAMVM{videoId}`; stream client `VISIONOS/ANDROID/IOS`,
  đọc googlevideo theo bounded range 256 KiB qua DataSource riêng (GET trần / range mở bị 403);
  cache URL theo hạn (tối đa 64 entry). Ma trận 13 client → Phụ lục A.
- **4.2 Đăng nhập YouTube bằng cookie**: WebView mở trang chính thức Google + hiển thị host thật;
  bắt cookie khi về `music.youtube.com`; mã hoá Keystore (AES/GCM); ký request `SAPISIDHASH` đúng
  origin theo host; hấp-thu `Set-Cookie` xoay vòng; loại trừ phiên WebView khỏi backup. Trade-off
  với OAuth (refresh token 7 ngày khi chưa verify; token OAuth không cá nhân hoá InnerTube).
  Client stream luôn ẩn danh (gắn cookie là 401 — đã đo).
- **4.3 Đề xuất cá nhân hoá 2 tầng**: candidate từ radio theo thể loại đã chọn lúc onboarding;
  xếp hạng bằng `AffinityModel` học từ tỉ lệ nghe hết/bỏ/thích, lưu `play_events` (Room v6).
  Guest vẫn chạy (seed mặc định).
- **4.4 Pipeline phát**: bài vào queue chưa có URL → pre-warm 2 bài kế tiếp
  (`PreWarmPolicy` + ghi ngược URL vào queue) → URL hết hạn thì `PlaybackService` resolve lại →
  item rỗng bị vấp thì cứu tại chỗ thay vì nhảy bài → phát nền qua MediaSessionService +
  notification.
- **4.5 Tải về & offline**: ưu tiên container mp4 (MediaStore từ chối webm — đo thật), ghi
  `Music/Onsu` qua MediaStore + `IS_PENDING`, phát từ `content://` khi mất mạng.
- **4.6 Thư viện & tách dữ liệu**: like/playlist/download/history khoá `ownerId`; kết nối/
  ngắt YouTube không mất dữ liệu trước mắt; đăng xuất dọn RAM + queue + pool cache.
- **4.7 Mini-game Onsu!**: 15 file / 2.575 dòng — kiến trúc tách lớp, `GameStateMachine`, `frameMs`
  tách state tránh recompose 60 Hz, `onPress` + `nanoTime`, `GameClock` (Choreographer) cố tình
  không tái dùng PlayerConnection, chart FNV-1a bất biến theo `chartVersion`, chuẩn hoá
  1.000.000, `GameSoundSynth` PCM, `GameHaptics` qua interface, leaderboard theo `chartVersion`.
  Chi tiết đầy đủ: kế thừa mục 3.8 bản v1 (git history).
- **4.8 Đa ngôn ngữ / theme / guest**: `AppStrings` EN/VI (kể cả game), 2 bộ token DARK/LIGHT có
  migration từ `SYSTEM`, guest mode không ghi hồ sơ.

---

## Chương 5 — Kiểm thử và đánh giá (4 trang)

- **5.1 Tự động** `(Đ)`: 41 file test, số test chính xác chạy
  `./gradlew :app:testDebugUnitTest -I roboinit.gradle`. Phân tầng theo testing pyramid của Ch.3
  (mục 3.5). Nhóm mới: `YouTubeAuthHeadersTest` (SAPISIDHASH theo origin, cookie rotation),
  `YouTubeDataSourceTest`, `YouTubeRadioParserTest`, `PlayEventMigrationTest`, `PreWarmPolicyTest`.
  Test InnerTube dùng Interceptor giả — không có byte nào ra khỏi máy. Giới hạn: chưa có
  instrumented test.
- **5.2 Thủ công**: bảng TC — onboarding → PAUSED; bấm bài → phát; skip liên tục; tải về → phát
  offline; đăng nhập → vẫn phát; đăng xuất → dọn sạch; xoay máy giữa search.
- **5.3 Usability testing** `(Đ)` (moderated/unmoderated, completion rate, time-on-task, misclick).
- **5.4 Nielsen heuristics + bảng 4 thấu kính** (5 màn × Component/Flow/Access/State, mỗi ô dẫn
  chứng + giải pháp).
- **5.5 Kết quả trước/sau — hai vòng**:
  - Vòng 1: 8 lỗi chặn trong `PLAN.md:25`–`:36` — đã xử lý hết (bảng mã/lỗi/bằng chứng của v1).
  - Vòng 2 (29/11, vòng "không phát được nhạc"): bảng nhóm gốc lỗi → bản sửa → cách verify —
    phát (URL không ghi ngược queue + vá nhầm index), YouTube (cookie gắn vào stream request +
    SAPISIDHASH lệch origin), tìm kiếm (resolve cả danh sách), UX (onboarding tự phát, xoay máy
    mất state, crash key trùng), auth (ownerId theo tên, đăng xuất hồi-sinh cookie). Chi tiết đầy
    đủ: Phụ lục B.
  - Còn tồn tại: bàn phím game thiếu semantics; xoay máy mất ván game; vùng chạm 40 dp; xoá
    download không hỏi; file `.part` mồ côi; client version InnerTube đóng băng; Google có thể
    chặn WebView đăng nhập; chưa có instrumented test.

---

## Kết luận và hướng phát triển (1 trang)

- Đối chiếu từng mục tiêu ở phần mở đầu với kết quả.
- Phát triển: OAuth đã verify, poToken/BotGuard, màn album/nghệ sĩ, media-resumption
  (`exported=true`), lời bài hát, đa thiết bị.

## Tài liệu tham khảo

- Slide Ch.1–Ch.4 môn CO3043 (Phan Trần Minh Khue).
- Material Design 3, Apple HIG, Android Developers (design + accessibility), W3C WAI.
- Android Jetpack: Media3, Room, Compose; Kotlin coroutines.
- YouTube InnerTube (reverse-engineering): `docs/HUONG-DAN-YOUTUBE.md`; tham chiếu yt-dlp,
  NewPipe, ytmusicapi.
- DDR ScoreV2 (chấm điểm game).

## Phụ lục

- **A** Bảng đo 13 client InnerTube — chạy lại: `python tools/yt_clients3.py dQw4w9WgXcQ`.
- **B** Bảng lỗi P0/P1 vòng 29/11: triệu chứng → gốc lỗi → file:line bản sửa → cách verify
  (nguồn: `docs/HUONG-DAN-YOUTUBE.md` mục 11 + biên bản review).
- **C** Hướng dẫn build & test: subst `P:`, JDK 23 `C:\onsu-tools\jdk-23`, SDK
  `C:\onsu-tools\android-sdk`, `-I roboinit.gradle`, lệnh build release.
- **D** Bảng ánh xạ 10 bảng Room.
- Ảnh chụp đầy đủ, bảng TC, đoạn code chủ chốt, đính kèm `README-AUTH.md`, `README-YOUTUBE.md`.

---

## Checklist tư liệu khi viết `(Đ)`

1. Số test chính xác: `./gradlew :app:testDebugUnitTest -I roboinit.gradle`.
2. Ảnh: onboarding, Discover, search + typeahead, Now Playing, đăng nhập (thấy
   `accounts.google.com`), Library/Downloads, Game, Settings VI + theme sáng.
3. Logcat phát nền + tự chuyển bài (`state=PLAYING`, `active item id` tăng).
4. Bảng đo 13 client mới: `python tools/yt_clients3.py dQw4w9WgXcQ`.
5. Đo thời gian bấm-phát (đồng hồ + logcat).
6. Đếm lại `contentDescription = null` và số quyền trong manifest (đã đổi sau 29/11).
7. Bảng phân công + tiến độ nhóm.
