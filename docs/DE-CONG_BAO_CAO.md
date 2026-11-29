# Đề cương báo cáo BTL — app nghe nhạc Onsu

Sườn này bám theo khung trong slide của thầy (Ch.1 Giới thiệu, Ch.2 Phân tích và thiết kế,
Ch.3 Cài đặt, Ch.4 Kiểm thử) và cố tình dùng lại bộ 4 thấu kính **Component · Flow · Access ·
State** mà thầy dùng ở bài *Knowledge check: spot the UI problems*. Viết theo kiểu **báo cáo
kỹ thuật**, không viết như luận văn. Độ dài đích: **25–30 trang**.

> **Bản v2 — cập nhật tới release 1.0.3 (versionCode 4, commit `ff8e2e0`, 29/11).**
> Khác lớn nhất so với bản v1 (viết từ thời commit `a5ed270`): nguồn nhạc duy nhất giờ là
> **YouTube qua InnerTube** (Audius + SoundHelix đã bỏ), có **đăng nhập YouTube bằng cookie
> tài khoản Google**, đề xuất cá nhân hoá 2 tầng, và một vòng **kiểm thử–rà soát–sửa lỗi**
> có tài liệu đo đạc (bổ sung 2.13 và bảng trước/sau mới ở 4.6).
> Số liệu code lấy thật từ `git ls-files` ngày 29/11: **90 file Kotlin · 24.605 dòng ·
> 41 file test** (riêng mini-game: 15 file / 2.575 dòng).
> ⚠️ Các số dòng `file.kt:123` trích từ bản v1 **đã stale** sau các commit 29/11 — khi viết
> báo cáo phải đối chiếu lại rồi mới trích, hoặc ghi `(Đ)` và tra lúc viết.

Quy ước: mục nào có `(Đ)` là chỗ phải chèn số liệu/hình thật lấy từ source, không nói chung chung.

---

## Phần mở đầu (1.5 trang)

- **Lý do chọn đề tài**: nhu cầu nghe nhạc cá nhân, thư viện nhạc nằm lẫn trong máy và trên dịch vụ
  trực tuyến, các app hiện tại nặng quảng cáo.
- **Mục tiêu**: nghe nhạc trực tuyến (YouTube) và cục bộ, phát nền, tạo playlist, tải bài về máy cá
  nhân, đăng nhập để gợi ý theo gu thật, cá nhân hoá theo thể loại, **và một mini-game nhịp điệu
  chơi trên chính bài hát đang nghe**.
- **Phạm vi**: Android, Kotlin/Jetpack Compose, một nền tảng, có mạng cho nguồn online. Ghi rõ
  *không* cam kết đồng bộ đa thiết bị, phát video (chỉ audio).
- **Phương pháp**: thu thập nhu cầu → đặc tả → thiết kế → cài đặt → kiểm thử, đúng vòng đời ở
  slide Ch.1 tr.16; bổ sung vòng **thực nghiệm đo API trước khi code** (mục 2.13).
- **Bảng phân công thành viên** và tiến độ theo tuần `(Đ)` — *chờ nhóm điền*.

---

## Chương 1 — Tổng quan và cơ sở kỹ thuật (4 trang)

Viết ngắn, đủ ý, không dán "lịch sử Android".

- **1.1 Ứng dụng di động và đặc trưng**: tính tập trung vào một nhóm chức năng, phiên dùng ngắn,
  phản hồi tức thì, ràng buộc mạng không ổn định và pin hữu hạn. Ánh xạ vào Onsu: cache danh mục
  nhạc để giảm tải mạng, phát nền bằng foreground service, xin quyền đọc phương tiện đúng lúc,
  giới hạn số request lúc mở app (pre-warm chỉ 2 bài).
- **1.2 Native hay cross-platform**: dựng bảng so sánh Native (Kotlin, hợp ngữ cảnh Android, tối ưu
  Media3) với Flutter/React Native/KMP. Kết luận chọn **Native Android + Kotlin**, nêu lý do thật là
  Media3, Room, Compose đều Android-first, và bounded-range DataSource phải tự viết gắn vào Media3.
- **1.3 Kiến trúc 3 lớp** (slide Ch.1 tr.13–14) — kẻ bảng ánh xạ **tên package thật** (đã cập nhật
  sau khi bỏ Audius, thay ScoringEngine bằng AffinityModel):
  - *Presentation*: `app/src/main/java/com/onsu/ui/screens/Screens.kt`, `ui/screens/YouTubeLoginScreen.kt`,
    `ui/components/Components.kt`, `ui/theme/MusicStyles.kt`, `MainActivity.kt`, `game/ui/screens/GameScreens.kt`.
  - *Business logic / Domain*: `player/PlayerConnection.kt`, `player/PlaybackService.kt`,
    `player/QueueReconciler.kt`, `player/PreWarmPolicy.kt`, `scoring/QueueManager.kt`,
    `scoring/AffinityModel.kt`, `data/repository/MusicRepository.kt`,
    `game/engine/GameStateMachine.kt`, `game/chart/ChartGenerator.kt`.
  - *Data*: `data/remote/YouTubeMusicSource.kt` (InnerTube), `data/local/AppDatabase.kt` (Room v6),
    `data/download/TrackDownloader.kt`, `data/auth/` (GoogleAuthManager + YouTubeCredentialStore),
    `data/scanner/LocalMusicScanner.kt`, `game/chart/ChartRepository.kt`.
  - Luồng dữ liệu một chiều: UI → Repository → (Room | InnerTube | MediaStore). Với game:
    UI → `GameStateMachine` (hàm thuần) → `ChartRepository` → Room.

  Điểm đáng nói khi bảo vệ: hai module **dùng chung đúng một tầng** (`Track`, Room, Media3) nhưng
  không phụ thuộc nhau. Đây là lợi ích thật của kiến trúc 3 lớp, không phải lý thuyết suông.
- **1.4 Công nghệ sử dụng** `(Đ)`: Kotlin, Jetpack Compose và Material 3, Media3/ExoPlayer +
  MediaSessionService, Room (schema export + migration có chủ đích), OkHttp, Coil, coroutines/Flow.
  Phần riêng của Onsu (đây là điểm khác biệt so với app mẫu trong slide):
  - **YouTube InnerTube API** — API nội bộ, không chính thức; giải thích vì sao Data API v3
    không đủ (chỉ trả metadata, không trả URL audio).
  - **WebView cookie session** cho đăng nhập YouTube — giải thích trade-off với OAuth ở 3.4.
  - **Android Keystore** (AES/GCM) mã hoá cookie phiên.
  - Game: `Choreographer`, `AudioTrack` + tổng hợp PCM thuần Kotlin, `VibratorManager`.
  Lấy version thật từ `gradle/libs.versions.toml`.
- **1.5 MVP và vòng đời sản phẩm**: kể chuyện Idea → Prototype → MVP → phản hồi người dùng → phát
  hành; bản nộp là MVP gồm: nguồn YouTube + đăng nhập cookie + đề xuất cá nhân hoá + phát nền +
  tải offline + mini-game.

---

## Chương 2 — Phân tích và thiết kế (8–9 trang, chương ăn điểm)

Chương này thầy cho nhiều slide nhất nên viết kỹ nhất.

- **2.1 Khởi tạo ý tưởng** theo worksheet slide Ch.2 tr.7: Problem Statement, Target Users, App
  Category (Giải trí/Nghe nhạc), **USP** phải cụ thể và kiểm chứng được: "một app duy nhất gộp nhạc
  trong máy và toàn bộ kho YouTube, tải bài về nghe offline, gợi ý theo đúng lịch sử nghe YouTube
  của chính người dùng".
- **2.2 Persona** `(Đ)`: 1–2 persona, đủ 5 trường ở slide tr.20. Ví dụ "Nam, 21, sinh viên, nghe lúc
  đi xe buýt, tai nghe rẻ, mạng yếu, đã có tài khoản Google và lịch sử nghe YouTube sẵn".
- **2.3 Nghiên cứu thị trường và đối thủ**: khảo sát bao nhiêu người, hỏi gì `(Đ)`; bảng phân tích đối
  thủ (Spotify, YouTube Music, local player); **ma trận SWOT** 4 ô đúng slide tr.22. Điểm phân tích
  đáng viết: Onsu **dùng đúng kho nhạc của YouTube** (USP so với local player) mà **không có
  quảng cáo/đề xuất ép** (so với YouTube Music chính chủ).
- **2.4 Ưu tiên tính năng bằng ma trận Impact–Effort** `(Đ)`: vẽ 4 ô Quick Wins, Major Projects,
  Fill-ins, Thankless Tasks rồi xếp tính năng Onsu vào. Ví dụ đặt lại: offline download = Quick Win;
  đăng nhập cookie = Major Project; poToken chống bot-check = Thankless (nhưng vẫn làm nền).
- **2.5 Đặc tả yêu cầu**: bảng yêu cầu chức năng (tìm kiếm YouTube có phân trang, phát stream,
  đăng nhập cookie, đề xuất cá nhân hoá, tải bài, playlist/like, phát nền, nhạc trong máy,
  **mini-game nhịp điệu**) và yêu cầu phi chức năng, **bám 3 trụ cột** ở slide tr.2: trải nghiệm người
  dùng, an toàn và quyền riêng tư (cookie mã hoá Keystore + loại trừ khỏi backup — mục 3.7),
  mục tiêu kinh doanh (đồ án phi lợi nhuận — ghi rõ ở trụ cột ba).
- **2.6 User story MVP** `(Đ)`: 6–10 story, **giữ nguyên khuôn** "As a [user], I want [goal], so that
  [value]" như slide tr.15. Ghi rõ cái nào bắt buộc, cái nào cắt.
- **2.7 User flow**: sơ đồ tuần tự cho 3 luồng chính: *(a) phát một bài từ tìm kiếm* — bấm → resolve
  URL qua `/player` (1 round trip) → vá media item → buffer → phát, kèm đường pre-warm; *(b) đăng
  nhập cookie* — WebView → accounts.google.com → về music.youtube.com → bắt cookie → Keystore →
  request có `SAPISIDHASH`; *(c) vào game từ bài đang phát*. Mỗi mũi tên chú thích điểm người dùng
  có thể hụt.
- **2.8 Kiến trúc thông tin và điều hướng** `(Đ)`: thanh điều hướng đáy **5 mục**: Discover, Library,
  Search, Settings, Game — **chạm đúng trần ngưỡng 3–5 mục** của slide tr.24, đây là chỗ nên phân
  tích: thêm mục thứ sáu là vi phạm. Các màn `LIBRARY`, `PLAYLIST_DETAIL`, `LOCAL_MUSIC`, `PROFILE`,
  `YOUTUBE_LOGIN` cùng 4 màn `GAME_*` là màn xếp chồng, có `BackHandler` riêng (luồng back của
  onboarding làm lại khác luồng onboarding đầu — đã sửa, ghi ở 4.6). Số dòng đối chiếu lại `(Đ)`.
- **2.9 Wireframe, Mockup, Prototype** `(Đ)`: dán 3 mức cho **cùng một màn hình** (gợi ý màn Phát
  nhạc), kèm một dòng nói mục đích từng mức là cấu trúc, diện mạo, rồi cảm giác.
- **2.10 Design system và design tokens** `(Đ)`: bảng trích `ui/theme/MusicStyles.kt` cho **cả hai bộ
  token** — điểm nên khoe vì đúng tinh thần slide tr.25:

  | Token | Tối | Sáng |
  |---|---|---|
  | `bgBase` | `#0B0B0F` | `#F6F6FA` |
  | `bgSurface` | `#15151C` | `#FFFFFF` |
  | `accentPrimary` | `#7C5CFF` | `#6244E8` |
  | `stateSuccess` | `#3DD68C` | `#0E9F68` |
  | `stateWarn` | `#FFB020` | `#B87300` |
  | `stateDanger` | `#FF5C5C` | `#D93B3B` |

  Điểm cần nói: màu nhấn ở chế độ sáng **không dùng lại** `#7C5CFF` mà tối đi thành `#6244E8`. Số đo
  theo công thức WCAG 2.1 (tự tính, không chép):

  | Cặp màu | Tỷ lệ | Kết luận |
  |---|---|---|
  | `#7C5CFF` trên `#FFFFFF` | **4.35:1** | trượt 4.5:1 |
  | `#7C5CFF` trên `#F6F6FA` | **4.03:1** | trượt rõ |
  | `#6244E8` trên `#FFFFFF` | **5.98:1** | đạt AA |
  | `#6244E8` trên `#F6F6FA` | **5.55:1** | đạt AA |
  | `#7C5CFF` trên `#0B0B0F` | **4.52:1** | vừa đủ AA |

  Tức màu nhấn cũ **dùng được trên nền tối nhưng không dùng được trên nền sáng** — đây là lý do kỹ
  thuật thật của việc tách hai bộ token, không phải sở thích thẩm mỹ. Thêm thang typography, bán kính
  viền, khoảng cách 8dp, và ghi rõ kế thừa Material 3.
- **2.11 Thiết kế CSDL** `(Đ)`: ERD **10 bảng** Room trích từ `data/local/entities/Entities.kt` —
  7 bảng nhạc (`playback_session`, `liked_tracks`, `playlists`, `playlist_items`, `downloaded_tracks`,
  `taste_profile`, `users`), cộng `play_events` (v6 — log sự kiện nghe để mô hình gu học từ DB),
  cộng 2 bảng game (`game_charts`, `game_scores`). Nêu khoá ngoài, cột `ownerId` tách theo tài khoản,
  và **khoá ghép của `game_charts`** là `(songId, difficulty, chartVersion)` — chart sinh một lần rồi
  bất biến, nên điểm lịch sử luôn so sánh được. Ghi version **6** ở `AppDatabase.kt`, chuỗi migration
  1→6 với `MIGRATION_5_6` tạo `play_events` kèm 3 index — nhắc `fallbackToDestructiveMigration()` là
  rủi ro mất dữ liệu nếu quên migration.
- **2.12 Thiết kế mini-game như một hệ thống** `(Đ)` — giữ nguyên nội dung bản v1 (vẫn đúng), gồm:
  chọn control khớp dữ liệu (4 mũi tên cố định = discrete choice); 4 mức khó đến từ *nhịp độ* chứ
  không phải bóp thời gian (cửa sổ chấm ±45/100/170 ms **giống nhau ở mọi mức**); phản hồi 5 trạng
  thái Idle→Pressed→Loading→Success→Failure map thẳng slide Ch.3 tr.36–37; không báo trạng thái bằng
  màu đơn thuần (mũi tên đỏ phải có quy tắc hình học đi kèm). Lưu ý nhất quán với mục 4.5 (bàn phím
  3×3 vẫn thiếu semantics).
- **2.13 (mới — điểm nhấn phương pháp) Vòng lặp thực nghiệm "đo trước — vẽ sau"**:
  YouTube **không có API phát nhạc chính thức** — Data API v3 chỉ trả metadata. Nhóm xây script probe
  (`tools/yt_probe.py`, `tools/yt_clients3.py`) gọi thẳng InnerTube từ IP Việt Nam, đo **ma trận 13
  client** (nào trả URL trực tiếp, nào bị cap ~1 MiB, nào bị bot-check, nào cần cipher) rồi mới code
  app bám đúng hình dạng response đã đo (toàn bộ số liệu + cách chạy lại: `docs/HUONG-DAN-YOUTUBE.md`,
  Phụ lục A). Sau khi code: ~300 unit test → rà soát 4 hướng độc lập (phát / dữ liệu / UI / auth) →
  sửa 1 lỗi P0 + 9 lỗi P1 trước khi release. Trình bày như sơ đồ vòng lặp; đây là minh chứng "quy
  trình có kiểm chứng", không code theo cảm tính.

---

## Chương 3 — Cài đặt (6 trang)

- **3.1 Môi trường**: Android Studio, JDK 23, AGP 9.1.1, minSdk 24 / targetSdk 36, thiết bị test
  (emulator `onsu_api34` Android 14 + máy thật) `(Đ)`, lấy từ `app/build.gradle.kts` và
  `docs/TEST-EMULATOR.md`.
- **3.2 Tầng giao diện**: Compose và Material 3; liệt kê **đủ các giá trị của `enum AppScreen`**
  (onboarding 2 bước, MAIN/Discover, LIBRARY, PLAYLIST_DETAIL, SEARCH, LOCAL_MUSIC, SETTINGS,
  PROFILE, AUTH, **YOUTUBE_LOGIN**, 4 màn `GAME_*`) `(Đ)`. Mỗi màn một screenshot kèm chú thích.
- **3.3 Tầng nghiệp vụ, các điểm kỹ thuật đáng khoe**:
  - `data/remote/YouTubeMusicSource.kt` — toàn bộ giao tiếp InnerTube: search `WEB_REMIX` có phân
    trang (20 dòng/trang + continuation), radio `RDAMVM{videoId}`, lấy URL stream bằng client
    `VISIONOS/ANDROID/IOS`, đọc googlevideo theo **bounded range 256 KiB** qua
    `YouTubeDataSource` cắm vào Media3 (giải thích: GET trần và range mở đều bị 403, đo được),
    cache URL theo hạn dùng (giới hạn 64 entry), chấp nhận cookie xoay vòng.
  - **Đăng nhập cookie**: `YouTubeLoginScreen` (WebView mở trang chính thức của Google + hiển thị
    địa chỉ thật — chống cảm giác giả mạo), `YouTubeCredentialStore` mã hoá cookie bằng Keystore,
    request có `Authorization: SAPISIDHASH` tính đúng origin theo host. Nêu rõ trade-off: chọn
    cookie thay OAuth vì refresh-token của app chưa được Google verify chỉ sống 7 ngày, và token
    OAuth không cá nhân hoá được InnerTube. **Cookie client stream luôn ẩn danh** — gắn cookie đăng
    nhập vào client thiết-bị là 401 cho cả ba client (lỗi thật đã gặp, đo ở Phụ lục B).
  - `player/QueueReconciler.kt` là **hàm thuần** so khớp hàng đợi với ExoPlayer — nêu lý do tách ra
    để test được trên JVM.
  - `player/PlayerConnection.kt` + `PreWarmPolicy.kt`: bài vào queue **chưa có URL**, pre-warm 2 bài
    kế tiếp; URL resolve xong ghi ngược cả vào queue lẫn media item; `PlaybackService` tự cứu item
    rỗng (`FILE_NOT_FOUND` → resolve tại chỗ) và tự làm mới URL hết hạn giữa chừng — phát nền sống
    sót qua mạng chập chờn.
  - `player/PlaybackService.kt` dùng Media3 session, điều khiển từ thông báo,
    `foregroundServiceType="mediaPlayback"`.
  - `data/repository/MusicRepository.kt` gộp pool, cache, mutex chống gọi trùng;
    `scoring/QueueManager.kt` + `scoring/AffinityModel.kt` (thay ScoringEngine) chấm điểm và sắp
    hàng đợi theo sở thích.
- **3.4 Tầng dữ liệu & xác thực**: Room v6 với schema export + migration 1→6; `data/download/`
  (`TrackDownloader` + `MediaStorePublisher` ghi `Music/Onsu` qua MediaStore kèm `IS_PENDING`,
  ưu tiên container mp4 vì MediaStore từ chối webm — đo thật); `data/auth/`: GoogleAuthManager
  (Credential Manager, rơi về WebView khi thiếu cấu hình OAuth) + YouTubeCredentialStore (Keystore);
  `data/scanner/LocalMusicScanner.kt` đọc MediaStore.
- **3.5 Quyền runtime** `(Đ)`: bảng quyền trong `AndroidManifest.xml`, giải thích `READ_MEDIA_AUDIO`
  (Android 13+) so với `READ_EXTERNAL_STORAGE maxSdkVersion 32`, vì sao cần `POST_NOTIFICATIONS` +
  `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, và `VIBRATE` là quyền duy nhất của module game (quyền thường,
  không hỏi runtime).
- **3.6 Khả năng tiếp cận** `(Đ)`: đếm và phân loại `contentDescription = null` (phần lớn là icon
  trang trí cạnh text đã có nghĩa → `null` là **đúng** theo WCAG); chỉ icon mang nghĩa không có text
  mới là lỗi thật. Lỗ hổng nghiêm trọng nhất: bàn phím 3×3 của game không có semantics (mục 4.5).
  Vùng chạm 48×48dp, chữ 200%, tỷ lệ tương phản đo bằng WebAIM (bảng ở 2.10), trạng thái không chỉ
  báo bằng màu. **Số đếm phải lấy lại sau các commit 29/11** — đừng dùng số của bản v1.
- **3.7 Trạng thái hệ thống** `(Đ)`: spinner/skeleton theo thời gian chờ; trạng thái rỗng và lỗi có
  tiêu đề + mô tả + nút hành động; nhánh offline riêng; game có 4 empty state cho 4 nguyên nhân
  (`gameNoSongs` / `gameNoMatches` / `gameNoOnlineSongs` / `gameNoScores`); dark mode là một theme,
  không phải đảo màu (bảng token 2.10). Thêm trạng thái lỗi phát: banner lỗi trong queue + tự skip
  có giải thích.
- **3.8 Module game — Onsu!** `(Đ)`: **giữ nguyên toàn bộ nội dung bản v1** (vẫn chính xác): kiến
  trúc tách lớp `game/` (15 file / 2.575 dòng), `GameStateMachine` không side effect, `frameMs` tách
  state để 60 Hz không kéo recompose, `gameTap` bắt `onPress` + `nanoTime` (không `onClick` — độ trễ
  phá cửa sổ ±45 ms), `GameClock` dùng Choreographer cố tình không tái dùng PlayerConnection, chart
  sinh tất định FNV-1a + khoá `(songId, difficulty, chartVersion)`, định dạng lưu tự chế (trade-off
  có chủ đích), chấm điểm chuẩn hoá full combo = 1.000.000, rank SS–D với quy tắc ≥95%-có-MISS-rơi-A,
  `GameSoundSynth` PCM không asset, `GameHaptics` bọc interface để test. Chỉ lưu ý: đổi tên
  "Auditsu!" → "Onsu!" (đã rename thương hiệu sau bản v1).
- **3.9 Giao diện hai chế độ + đa ngôn ngữ + guest mode**: `AppThemeMode` DARK/LIGHT có migration từ
  `SYSTEM` cũ; `AppStrings.kt` 2 locale đầy đủ (kể cả game — `navGame` = "Game"/"Trò chơi"); guest
  mode không ghi hồ sơ, dữ liệu khoá theo `ownerId = guest`.

---

## Chương 4 — Kiểm thử và đánh giá (4–5 trang)

- **4.1 Kiểm thử tự động** `(Đ)`: **41 file test, ~300 `@Test`** (chạy
  `./gradlew :app:testDebugUnitTest -I roboinit.gradle` để lấy số chính xác — README ghi 299 thời
  điểm trước, đã thêm test mới). Nhóm mới đáng kể nhất:
  - `YouTubeAuthHeadersTest` — khoá chữ ký `SAPISIDHASH` theo origin (lỗi 401 thật khi đăng nhập)
    và cơ chế hấp-thu cookie xoay vòng;
  - `YouTubeDataSourceTest` / `YouTubeRadioParserTest` / `YouTubeAuthHeadersTest` — toàn bộ test
    bằng Interceptor giả lập server, **không có byte nào ra khỏi máy**;
  - `PlayEventMigrationTest` / `MigrationTest` — replay migration Room thật từ DB version cũ;
  - `PreWarmPolicyTest` — hợp đồng chọn bài pre-warm.
  Nêu rõ **giới hạn**: unit + Robolectric, chưa có Espresso/instrumented; phần cứng (rung, AudioTrack,
  Choreographer) chỉ kiểm bằng interface giả.
- **4.2 Kiểm thử thủ công**: bảng test case có mã TC, bước, kết quả mong đợi/thực tế, đạt. Bắt buộc
  có nhóm TC cho: onboarding → PAUSED (không tự phát), bấm bài → phát, skip liên tục, tải về → phát
  offline, đăng nhập → vẫn phát, đăng xuất → dọn sạch, xoay máy giữa search.
- **4.3 Kiểm thử khả năng dùng được** `(Đ)`, bám slide Ch.2 tr.34–35: moderated 5–8 bạn +
  unmoderated đo tỷ lệ hoàn thành / thời gian / tỷ lệ chạm hụt. Không bịa số.
- **4.4 Đánh giá theo heuristic Nielsen**: bảng 10 heuristic, mỗi dòng đạt/không đạt kèm dẫn chứng
  đường dẫn code hoặc ảnh. Giữ các ca của bản v1 (skeleton thiếu, xoá download không hỏi lại) —
  **kiểm tra lại từng ca sau các commit 29/11 rồi mới kết luận**.
- **4.5 Áp dụng bộ 4 thấu kính** `(Đ)`: bảng lớn 5 màn × 4 thấu kính, mỗi ô một vấn đề kèm dẫn
  chứng + một giải pháp cụ thể. Các ca của bản v1 (bàn phím 3×3 thiếu semantics; vùng chạm 40 dp;
  xoay máy mất ván game; hành động phá huỷ không chặn) — **vẫn còn tồn tại**, dùng được ngay; trích
  lại số dòng mới.
- **4.6 Kết quả và giới hạn** `(Đ)` — trình bày theo hướng **bảng trước/sau**, hai vòng:
  - *Vòng 1 (trước → sau)*: 8 lỗi chặn của `PLAN.md:25`–`:36` — **đã xử lý hết** (giữ nguyên bảng
    của bản v1: B1 playlist 1 bài → `getNextPosition()`; B2 dừng ở bài 20 → QueueReconciler; B3/B4
    phiên nghe → save/restore; B5 quét 2 lần → một hàm dùng chung; B6 lệch index → hàm thuần + test;
    B7 3.660 dòng code chết → xoá; B8 dependency thừa → dọn).
  - *Vòng 2 (29/11 — vòng "không phát được nhạc")*: triệu chứng "bấm phát không có nhạc / chết giữa
    bài / đăng nhập xong mất phát". Gốc lỗi theo nhóm + bản sửa:

    | Nhóm | Gốc lỗi | Bản sửa | Cách verify |
    |---|---|---|---|
    | Phát | URL resolve không ghi ngược queue → pre-warm không bao giờ chọn được bài; player đệm bài kế gặp URI rỗng → `ERROR_CODE_IO_FILE_NOT_FOUND` | `QueueManager.updateResolvedTrack` + mọi đường resolve ghi ngược; `prepareWhenResolvable` hoãn prepare; service tự cứu item rỗng tại chỗ | emulator: skip tức thì, tự chuyển bài 0 lỗi (bản cũ nổ đúng lỗi trong logcat) |
    | Phát | Vá media item bằng index trần khi queue đã đổi → phát sai bài, thậm chí crash | guard bounds + mediaId ở cả 4 đường vá | test + bấm nhanh 2 bài |
    | YouTube | Cookie đăng nhập bị gắn vào request lấy stream + SAPISIDHASH lệch origin → 401 cả ba client | stream client luôn ẩn danh; origin theo host; hấp-thu cookie xoay vòng | probe bảng client + test headers |
    | Tìm kiếm | Resolve toàn bộ danh sách trước khi phát → delay, bấm 2-3 lần | chỉ resolve bài được bấm | đo ~5s bấm-phát |
    | UX | Onboarding tự phát nhạc; xoay máy mất màn hình; crash key trùng search | autoPlay=false + playWhenReady gate; rememberSaveable; dedupe | emulator |
    | Auth | ownerId theo tên hiển thị → trộn thư viện; đăng xuất bị "hồi sinh" cookie | ownerId theo email; đổi thứ tự disconnect; reset session khi đổi owner | review + test |

  - *Còn tồn tại* (liệt kê thật): bàn phím 3×3 thiếu semantics; xoay máy mất ván game; vùng chạm
    40 dp; xoá download không hỏi lại; chưa có skeleton; file `.part` mồ côi khi app chết giữa lúc
    tải; client version InnerTube đóng băng (YouTube siết thì search trả rỗng lặng lẽ); Google đôi
    khi chặn WebView đăng nhập ("browser not secure"); chưa có instrumented test.
  - Câu chốt: hai vòng sửa — vòng 1 đóng 8 lỗi chặn kiến trúc, vòng 2 đóng 1 P0 + 9 P1 phát hiện
    bằng **review có phương pháp** (4 hướng độc lập) và **đo đạc** (probe + logcat), cái còn lại là
    nhận diện được chứ không phải lỗi chưa biết.

---

## Kết luận và hướng phát triển (1 trang)

- Kết luận theo từng mục tiêu ở phần mở đầu, nói rõ đạt/chưa. Nhắc mini-game là hạng mục lớn thứ
  hai, không phải phần phụ.
- Hướng phát triển:
  - *Nhạc*: OAuth đã verify (refresh token dài hạn), poToken/BotGuard phòng bot-check dài hạn, màn
    album/nghệ sĩ, lời bài hát đồng bộ, Android 13 media-resumption (`exported=true` cho
    MediaSessionService), widget, Android Auto.
  - *Game*: sinh chart từ nguồn YouTube (đã làm nền), bảng xếp hạng trực tuyến, hai người cùng máy,
    chia sẻ ảnh kết quả.
- Bài học kỹ thuật: đo API trước khi code (probe InnerTube), tách hàm thuần để test, ghi ngược state
  resolved về đúng nguồn sự thật (queue), guard index+mediaId cho mọi thao tác bất đồng bộ, cookie
  phiên phải mã hoá và loại trừ khỏi backup, luôn có đường dự phòng (cache hit → repair → skip).

## Tài liệu tham khảo

- Material Design 3 (`m3.material.io`), Apple HIG, Android Developers design, W3C WAI — đúng mục
  Further reading Ch.3 tr.48.
- Android Jetpack: Room, Media3/ExoPlayer, Compose; Kotlin coroutines.
- YouTube InnerTube: tài liệu ngược (reverse-engineering) của nhóm — `docs/HUONG-DAN-YOUTUBE.md`,
  tham chiếu kỹ thuật mở: yt-dlp, NewPipe, `ytmusicapi` (ghi đúng nguồn thật sự đọc).
- Chuẩn chấm điểm DDR ScoreV2 cho game (ghi nguồn thật), tài liệu `Choreographer`/frame pacing,
  `AudioTrack` PCM.
- Trích kiểu IEEE hoặc APA, thống nhất một kiểu.

## Phụ lục

- **A. Bảng đo đạc InnerTube**: ma trận 13 client (status, tail-probe 206/403, cipher, pot token) —
  chạy lại bằng `python tools/yt_clients3.py dQw4w9WgXcQ` (script đã commit vào repo).
- **B. Bảng lỗi P0/P1 của vòng 29/11**: triệu chứng → gốc lỗi → file:line bản sửa → cách verify
  (nguồn: `docs/HUONG-DAN-YOUTUBE.md` mục 11).
- **C. Hướng dẫn build & test**: subst P: (path tiếng Việt), JDK 23 tại `C:\onsu-tools\jdk-23`,
  SDK `C:\onsu-tools\android-sdk`, `local.properties`, lệnh test offline `-I roboinit.gradle`,
  lệnh build APK release (keystore).
- **D. Bảng ánh xạ 10 bảng Room** kèm khoá chính và mục đích — hội đồng hay hỏi "dữ liệu lưu ở đâu".
- Ảnh chụp đầy đủ, bảng test case, đoạn code chủ chốt (`player/QueueReconciler.kt`,
  `data/remote/YouTubeMusicSource.kt`, `game/engine/GameStateMachine.kt`), đính kèm
  `README-AUTH.md` + `README-YOUTUBE.md`.

---

## Ghi chú dàn dựng

- Mỗi hình có số + caption, mỗi bảng có số. Hội đồng để ý chỗ này.
- Ưu tiên ảnh từ thiết bị/emulator thật hơn ảnh dựng Figma.
- Ảnh phải phủ đủ 5 tab: Discover, Library, Search, Settings, Game. Thiếu tab nào, người đọc thấy
  ngay báo cáo không khớp sản phẩm.
- Game cần bộ ảnh riêng: Setup → Loading → Play (4 hướng và 8 hướng) → Pause → Results → Quit
  dialog, kèm **sơ đồ trạng thái `GameStateMachine`** vẽ draw.io, đừng dán code.
- Đăng nhập cần bộ ảnh riêng: màn AUTH → WebView thấy `accounts.google.com` → về app thấy tên
  tài khoản (chứng minh luồng kín).
- **Không bịa số liệu**: khảo sát, tỷ lệ tương phản, tỷ lệ hoàn thành, số test — đều phải đo được.
  Thiếu thì ghi "chưa đo" rồi đi đo.
- `PLAN.md` và `implementation_plan.md` là note nội bộ ("historical planning notes"), đừng đưa vào
  báo cáo. Chỉ mượn bảng 8 lỗi ở `PLAN.md:25`–`:36` làm cột "trước" vòng 1 của mục 4.6, và nhớ ghi
  rõ **đã sửa hết** — trích bảng lỗi cũ mà không nói kết quả là tự bôi nhọ mình.
- Số dòng `file.kt:123` phải đối chiếu lại tại thời điểm viết (các commit 29/11 đã dịch chuyển
  nhiều vị trí) — đừng trích số của bản v1.
- Chạy `git status` trước khi nộp: artifact sinh tự động (`.graphflow/`, `build/`) phải nằm trong
  `.gitignore`, đừng để lẫn vào bài nộp.
