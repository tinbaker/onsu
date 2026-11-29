# Đề cương báo cáo BTL — app nghe nhạc Onsu

Sườn này bám theo khung 3 chương trong slide của thầy (Ch.1 Giới thiệu, Ch.2 Quy trình thiết kế,
Ch.3 Thiết kế app) và cố tình dùng lại bộ 4 thấu kính **Component · Flow · Access · State** mà thầy
dùng ở bài *Knowledge check: spot the UI problems*. Viết theo kiểu **báo cáo kỹ thuật**, không viết
như luận văn. Độ dài đích: 25–30 trang.

Cập nhật theo commit `a5ed270` (*feat(game): Auditsu! rhythm mode, new launcher icon, two-mode theme*):
module game là **chức năng lớn thứ hai** của app — 15 file, **2.568 dòng Kotlin** trong
`app/src/main/java/com/onsu/game/` (commit đó đụng 67 file, +7.586 dòng, nhưng con số 7.586 là của cả
commit gồm launcher icon, theme, test và tài liệu — đừng dùng nó để nói về riêng game). 126/201 unit
test thuộc về game, thêm 2 bảng Room và 4 màn `GAME_*` trong `AppScreen`. Bỏ qua nó trong báo cáo là
mất gần một nửa khối lượng thực tế của nhóm.

Quy ước: mục nào có `(Đ)` là chỗ phải chèn số liệu/hình thật lấy từ source, không nói chung chung.

---

## Phần mở đầu (1.5 trang)

- **Lý do chọn đề tài**: nhu cầu nghe nhạc cá nhân, thư viện nhạc nằm lẫn trong máy và trên dịch vụ
  trực tuyến, các app hiện tại nặng quảng cáo.
- **Mục tiêu**: nghe nhạc cục bộ và trực tuyến, phát nền, tạo playlist, tải bài về máy cá nhân,
  đăng nhập Google, cá nhân hoá theo thể loại, **và một mini-game nhịp điệu chơi trên chính bài hát
  đang nghe**.
- **Phạm vi**: Android, Kotlin/Jetpack Compose, một nền tảng, có mạng. Ghi rõ *không* cam kết đồng bộ
  đa thiết bị.
- **Phương pháp**: thu thập nhu cầu → đặc tả → thiết kế → cài đặt → kiểm thử, đúng vòng đời ở
  slide Ch.1 tr.16.
- **Bảng phân công thành viên** và tiến độ theo tuần.

---

## Chương 1 — Tổng quan và cơ sở kỹ thuật (4 trang)

Viết ngắn, đủ ý, không dán "lịch sử Android".

- **1.1 Ứng dụng di động và đặc trưng**: tính tập trung vào một nhóm chức năng, phiên dùng ngắn,
  phản hồi tức thì, ràng buộc mạng không ổn định và pin hữu hạn. Ánh xạ vào Onsu: cache danh mục
  nhạc để giảm tải mạng, phát nền bằng foreground service, xin quyền đọc phương tiện đúng lúc.
- **1.2 Native hay cross-platform**: dựng bảng so sánh Native (Kotlin, hợp ngữ cảnh Android, tối ưu
  Media3) với Flutter/React Native/KMP. Kết luận chọn **Native Android + Kotlin**, nêu lý do thật là
  Media3, Room, Compose đều Android-first.
- **1.3 Kiến trúc 3 lớp** (slide Ch.1 tr.13–14) — kẻ bảng ánh xạ **tên package thật**:
  - *Presentation*: `app/src/main/java/com/onsu/ui/screens/Screens.kt`, `ui/components/Components.kt`,
    `ui/theme/MusicStyles.kt`, `MainActivity.kt`, `game/ui/screens/GameScreens.kt`.
  - *Business logic / Domain*: `player/QueueManager.kt`, `player/QueueReconciler.kt`,
    `scoring/ScoringEngine.kt`, `player/PlayerConnection.kt`, `data/repository/MusicRepository.kt`,
    `game/engine/GameStateMachine.kt`, `game/engine/ScoreCalculator.kt`, `game/chart/ChartGenerator.kt`.
  - *Data*: `data/local/AppDatabase.kt` (Room), `data/remote/RemoteApis.kt` (Audius),
    `data/download/TrackDownloader.kt`, `data/auth/GoogleAuthManager.kt`,
    `data/scanner/LocalMusicScanner.kt`, `game/chart/ChartRepository.kt`.
  - Sơ đồ luồng dữ liệu một chiều: UI → Repository → (Room | Audius | MediaStore). Với game:
    UI → `GameStateMachine` (hàm thuần) → `ChartRepository` → Room.

  Điểm đáng nói khi bảo vệ: hai module **dùng chung đúng một tầng** (`Track`, Room, Media3) nhưng
  không phụ thuộc nhau. Đây là lợi ích thật của kiến trúc 3 lớp, không phải lý thuyết suông.
- **1.4 Công nghệ sử dụng** `(Đ)`: Kotlin, Jetpack Compose và Material 3, Media3/ExoPlayer, Room,
  OkHttp, Coil, coroutines/Flow, Firebase. Thêm phần game: `Choreographer` cho vòng lặp khung hình,
  `AudioTrack` + tổng hợp PCM thuần Kotlin cho hiệu ứng âm, `VibratorManager` cho phản hồi rung.
  Lấy version thật từ `gradle/libs.versions.toml`.
- **1.5 MVP và vòng đời sản phẩm**: kể chuyện Idea → Prototype → MVP → phản hồi người dùng → phát
  hành; nói rõ bản nộp là MVP gồm những gì.

---

## Chương 2 — Phân tích và thiết kế (8–9 trang, chương ăn điểm)

Chương này thầy cho nhiều slide nhất nên viết kỹ nhất.

- **2.1 Khởi tạo ý tưởng** theo worksheet slide Ch.2 tr.7: Problem Statement, Target Users, App
  Category (Giải trí/Nghe nhạc), **USP** phải cụ thể và kiểm chứng được, ví dụ "một app duy nhất gộp
  nhạc trong máy và nguồn trực tuyến, tải bài về nghe offline mà không cần tài khoản trả phí".
- **2.2 Persona** `(Đ)`: 1–2 persona, đủ 5 trường ở slide tr.20 (nhân khẩu học, mục tiêu, điểm đau,
  hành vi dùng, bối cảnh dùng). Ví dụ "Nam, 21, sinh viên, nghe lúc đi xe buýt, tai nghe rẻ, mạng yếu".
- **2.3 Nghiên cứu thị trường và đối thủ**: khảo sát bao nhiêu người, hỏi gì `(Đ)`; bảng phân tích đối
  thủ (Spotify, YouTube Music, local player); **ma trận SWOT** 4 ô đúng slide tr.22.
- **2.4 Ưu tiên tính năng bằng ma trận Impact–Effort** `(Đ)`: vẽ 4 ô Quick Wins, Major Projects,
  Fill-ins, Thankless Tasks rồi xếp tính năng Onsu vào. Nhắc quy tắc dọn hết Quick Wins trước.
- **2.5 Đặc tả yêu cầu**: bảng yêu cầu chức năng (đăng nhập, quét nhạc máy, phát, playlist, tải bài,
  tìm kiếm, cá nhân hoá, **mini-game nhịp điệu**) và yêu cầu phi chức năng, **bám 3 trụ cột** ở
  slide tr.2: trải nghiệm người
  dùng, an toàn và quyền riêng tư, mục tiêu kinh doanh. Đồ án phi lợi nhuận thì ghi rõ ở trụ cột ba.
- **2.6 User story MVP** `(Đ)`: 6–10 story, **giữ nguyên khuôn** "As a [user], I want [goal], so that
  [value]" như slide tr.15. Ghi rõ cái nào bắt buộc, cái nào cắt.
- **2.7 User flow**: sơ đồ tuần tự cho 3 luồng chính là *phát một bài trực tuyến*, *tải bài về máy*
  và *vào game từ bài đang phát*. Mỗi mũi tên chú thích luôn điểm người dùng có thể hụt.
  Luồng game (bám `AppScreen` ở `MainActivity.kt:124`): tab Game → `GAME_SETUP` (chọn bài + độ khó)
  → `GAME_LOADING` → `GAME_PLAY` → `GAME_RESULTS`. Điểm hụt đã biết: chọn bài mà danh mục trực tuyến
  đang rỗng thì danh sách chỉ còn nhạc máy — chính là lỗi được ghi ở đầu `game/GameSongPool.kt`.
- **2.8 Kiến trúc thông tin và điều hướng** `(Đ)`: mô tả thanh điều hướng đáy và **liệt kê đúng số
  mục thật** — app đang có **5 mục**: Discover, Library, Search, Settings, Game
  (`MainActivity.kt:922`–`:988`, 5 `NavigationBarItem`). Con số 5 **chạm đúng trần ngưỡng 3–5 mục** mà thầy dạy ở slide
  tr.24, nên đây là chỗ nên phân tích: thêm mục thứ sáu là vi phạm, và đây chính là lý do game phải
  gộp vào thanh điều hướng thay vì mở màn riêng. Các màn `LIBRARY`, `PLAYLIST_DETAIL`, `LOCAL_MUSIC`,
  `PROFILE` cùng 4 màn `GAME_*` là màn hình xếp chồng, có `BackHandler` ở `MainActivity.kt:875`.
- **2.9 Wireframe, Mockup, Prototype** `(Đ)`: dán 3 mức cho **cùng một màn hình** (gợi ý màn Phát
  nhạc), kèm một dòng nói mục đích từng mức là cấu trúc, diện mạo, rồi cảm giác.
- **2.10 Design system và design tokens** `(Đ)`: bảng trích `ui/theme/MusicStyles.kt` cho **cả hai bộ
  token**, đây là điểm nên khoe vì đúng tinh thần slide tr.25:

  | Token | Tối (`MusicStyles.kt:57`–`:69`) | Sáng (`:74`–`:85`) |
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
- **2.11 Thiết kế CSDL** `(Đ)`: ERD **9 bảng** Room trích từ `data/local/entities/Entities.kt` —
  7 bảng nhạc (`playback_session`, `liked_tracks`, `playlists`, `playlist_items`, `downloaded_tracks`,
  `taste_profile`, `users`) cộng 2 bảng game (`game_charts`, `game_scores`). Nêu khoá ngoài, cột
  `ownerId` tách theo tài khoản, và **khoá ghép của `game_charts`** là `(songId, difficulty,
  chartVersion)` — đây là điểm thiết kế hay: chart sinh một lần rồi bất biến, nên điểm số lịch sử
  luôn so sánh được. Ghi version `5` ở `data/local/AppDatabase.kt:40`, `MIGRATION_4_5` ở `:185`, và
  nhắc `fallbackToDestructiveMigration()` ở `:217` là rủi ro mất dữ liệu nếu quên migration.
- **2.12 Thiết kế mini-game như một hệ thống** `(Đ)` — dùng đúng ngôn ngữ của thầy về *component
  system* và *system states*:
  - **Chọn control khớp dữ liệu** (Ch.3 tr.8): thay vì bắt người chơi gõ, mỗi phách là **4 mũi tên
    cố định** (`game/chart/Difficulty.kt`), tức bài toán *discrete choice* chứ không phải free text.
  - **Bốn mức độ khó** EASY/NORMAL/EXPERT/ASIAN. Nêu bảng tham số thật: `slotMs` 5000/5000/4000/4000,
    số mũi tên mỗi cụm 4/5/7/7, số hướng 4/4/4/**8**, tỉ lệ mũi tên ngược 0/0/10%/30%. Cửa sổ chấm
    **giống nhau ở mọi mức** (±45/100/170 ms) — nên độ khó đến từ *nhịp độ*, không phải từ việc bóp
    thời gian, đây là quyết định thiết kế cần giải thích trong báo cáo.
  - **Phản hồi năm trạng thái** (Ch.3 tr.36–37) map thẳng vào game: *Idle* (mũi tên chờ) → *Pressed*
    (rung + tiếng bấm) → *Loading* (`GAME_LOADING`) → *Success* (`PHRASE_RESULT`) → *Failure*
    (`MISS`, mất combo). Đây là ví dụ đẹp nhất trong cả app để chứng minh mục 04 của Ch.3.
  - **Không báo trạng thái bằng màu đơn thuần** (Ch.3 tr.32–33): mũi tên ngược (đỏ) phải được trả
    lời bằng hướng **đối diện**, tức có quy tắc hình học đi kèm chứ không chỉ đổi màu.
  - **Tiếp cận**: hai chỗ `contentDescription = null` trong `GameScreens.kt` (`:442`, `:613`) đều là
    icon trang trí nằm cạnh tiêu đề bài hát đã có text, nên **đúng**, không phải lỗi. Nhưng đừng kết
    luận "game đã tiếp cận tốt": bàn phím 3×3 ở `Components.kt:1268`–`:1305` không có semantics nào,
    là lỗ hổng thật và được phân tích ở mục 4.5. Ghi cả hai mặt này thì mục 2.12 và 4.5 mới nhất quán.

---

## Chương 3 — Cài đặt (6 trang)

- **3.1 Môi trường**: Android Studio, JDK, AGP, minSdk và targetSdk, thiết bị test `(Đ)`, lấy từ
  `app/build.gradle.kts`.
- **3.2 Tầng giao diện**: Compose và Material 3; liệt kê **đủ 14 giá trị** của `enum AppScreen`
  (`MainActivity.kt:124`–`:139`): ONBOARDING_SEEDS, ONBOARDING_FOLDER, MAIN, LIBRARY, PLAYLIST_DETAIL,
  SEARCH, LOCAL_MUSIC, SETTINGS, PROFILE, AUTH, **GAME_SETUP, GAME_LOADING, GAME_PLAY, GAME_RESULTS**.
  Mỗi màn một screenshot kèm chú thích. Đừng chỉ liệt kê 10 màn đầu rồi bỏ nhóm `GAME_*` — người đọc
  sẽ đối chiếu với ảnh và thấy thiếu.
- **3.3 Tầng nghiệp vụ, điểm kỹ thuật đáng khoe nhất**:
  - `scoring/ScoringEngine.kt` chấm điểm và sắp hàng đợi theo sở thích.
  - `player/QueueReconciler.kt` là **hàm thuần** so khớp hàng đợi với ExoPlayer, nêu lý do tách ra để
    test được.
  - `player/PlayerConnection.kt` và `player/PlaybackService.kt` dùng Media3 session, điều khiển từ
    thông báo, `foregroundServiceType="mediaPlayback"`.
  - `data/repository/MusicRepository.kt` gộp pool cục bộ và trực tuyến, cache, mutex chống gọi trùng.
- **3.4 Tầng dữ liệu**: Room; Audius qua OkHttp với **3 discovery provider dự phòng** ở
  `data/remote/RemoteApis.kt:17` và danh mục SoundHelix làm bộ đệm khi mạng yếu;
  `data/download/TrackDownloader.kt` cùng `MediaStorePublisher.kt` ghi bài vào `Music/Onsu` qua
  MediaStore kèm `IS_PENDING`; `data/auth/` dùng Google Sign-In và mã OTP qua Supabase;
  `data/scanner/LocalMusicScanner.kt` đọc MediaStore.
- **3.5 Quyền runtime** `(Đ)`: bảng **9 quyền** trong `app/src/main/AndroidManifest.xml`, giải thích
  `READ_MEDIA_AUDIO` cho Android 13 trở lên so với `READ_EXTERNAL_STORAGE maxSdkVersion 32`, và vì
  sao cần `POST_NOTIFICATIONS` cùng `FOREGROUND_SERVICE_MEDIA_PLAYBACK`. Nhớ nhắc `VIBRATE`: đây là
  quyền duy nhất sinh ra từ module game, và nó là quyền thường (không hỏi runtime) nên không làm
  phiền người dùng — chi tiết nhỏ nhưng chứng minh nhóm cân nhắc chi phí quyền.
- **3.6 Khả năng tiếp cận** `(Đ)`, rất hợp tinh thần Ch.3:
  - Đếm số thật và phân loại, đừng đếm thô: `contentDescription = null` xuất hiện **26 lần** trong
    `ui/screens/Screens.kt`, **10 lần** trong `ui/components/Components.kt`, **2 lần** trong
    `game/ui/screens/GameScreens.kt`. Phần lớn là **icon trang trí đặt cạnh text đã có nghĩa** (mũi
    tên `ChevronRight`, `Folder`, `MusicNote` cạnh tiêu đề) nên `null` là **đúng** theo WCAG — đặt
    description cho chúng sẽ khiến TalkBack đọc trùng. Chỉ những icon **mang nghĩa mà không có text
    đi kèm** mới là lỗi thật. Kết luận trung thực này đáng giá hơn một con số to.
  - Lỗ hổng tiếp cận nghiêm trọng nhất nằm ở phần game và đã phân tích ở mục 4.5: bàn phím 3×3 ở
    `Components.kt:1268`–`:1305` không có semantics. Đây là chỗ nên dành 3–4 dòng, vì nó ảnh hưởng
    trực tiếp đến việc **có chơi được hay không**, không chỉ là thiếu nhãn.
  - Vùng chạm tối thiểu 48×48dp theo slide tr.26–27, kiểm cỡ chữ lớn nhất ở mức 200% theo tr.29.
  - **Đo** tỷ số tương phản bằng WebAIM cho từng cặp màu thật, trình bày dạng bảng đạt và không đạt
    ngưỡng 4.5:1 cùng 3:1. Đừng bịa số.
  - Trạng thái không chỉ báo bằng màu theo tr.33; app đã có `StateSuccess`, `StateWarn`, `StateDanger`
    kèm chữ.
  - Dùng `semantics` và `Role` cho điều khiển; kiểm phản hồi bằng TalkBack.
- **3.7 Trạng thái hệ thống** `(Đ)`, khớp mục 04 của Ch.3:
  - Phản hồi 5 trạng thái Idle, Pressed, Loading, Success, Failure theo tr.36–37; app đã dùng
    `CircularProgressIndicator` ở `ui/screens/Screens.kt:447`, `ui/screens/Screens.kt:555`,
    `ui/screens/Screens.kt:1710` và `PullToRefreshBox` ở `ui/screens/Screens.kt:459`,
    `ui/screens/Screens.kt:513`.
  - Chọn spinner hay skeleton theo thời gian chờ theo tr.38–39; app đang dùng spinner, nêu lý do.
  - **Trạng thái rỗng và lỗi**: mô tả màn hàng đợi trống có tiêu đề, mô tả và nút hành động, tag
    `main_empty_state` ở `ui/screens/Screens.kt:430`; nhánh offline có empty state riêng
    (`WifiOff` + thông điệp) và phần game có `gameNoSongs` / `gameNoMatches` / `gameNoOnlineSongs`
    (`GameScreens.kt:334`–`:339`) cùng `gameNoScores` cho bảng điểm trống (`:1114`). Bốn nhánh rỗng
    khác nhau cho bốn nguyên nhân khác nhau — đây đúng là điều Ch.3 tr.40 yêu cầu.
  - Chế độ tối: chứng minh "dark mode là một theme, không phải đảo màu" theo tr.42–43 bằng bảng màu
    sáng và tối trong `ui/theme/MusicStyles.kt`.
- **3.8 Module game — Auditsu!** `(Đ)`, viết thành mục riêng vì đây là khối lượng lớn nhất của commit
  mới: **15 file, 2.568 dòng Kotlin** trong `game/` (trong đó `GameScreens.kt` 1.237 dòng). Đừng dùng
  con số +7.586 của commit — nó gồm cả launcher icon, theme, test và tài liệu.
  - **Kiến trúc tách lớp**: `game/chart/` (sinh và lưu chart), `game/engine/` (máy trạng thái, chấm
    điểm, xếp hạng), `game/timing/` (đồng hồ), `game/audio/` (âm thanh), `game/haptics/` (rung),
    `game/ui/` (màn hình). Toàn bộ `engine`, `chart`, `audio/GameSoundSynth` là **hàm thuần, không
    phụ thuộc Android** → test được trên JVM thường, đây là điểm kỹ thuật đáng khoe nhất.
  - **`GameStateMachine`** (295 dòng) là máy trạng thái không có side effect, nhận `elapsedMs` từ
    ngoài vào. Vòng đời: `IDLE → ARROWS → BEAT_SWEEP → PHRASE_RESULT → …  → FINISHED`, có nhánh
    `MISS` khi sai, hết giờ hoặc hết chỗ. Vẽ sơ đồ trạng thái này vào báo cáo.
  - **Bốn màn và cách chúng nối vào** (`AppScreen`): `GAME_SETUP` → `GAME_LOADING` → `GAME_PLAY` →
    `GAME_RESULTS`, tất cả **ẩn bottom nav** (`MainActivity.kt:894`–`:899` chỉ hiện nav khi không
    thuộc nhóm này) để người chơi không bấm nhầm sang tab khác giữa ván. Chỉ `GAME_SETUP` nằm dưới
    tab Game; ba màn còn lại là màn xếp chồng.
  - **Giữ nhịp bằng một State riêng**: `frameMs` là `State<Double>` được **chỉ một** composable
    `LiveBeatBar` đọc, nên thanh nhịp chạy 60 Hz mà bàn phím, hàng mũi tên và HUD **không recompose**
    theo từng khung hình (`GameScreens.kt:680`–`:682`). Đây là chi tiết tối ưu đáng nêu vì nó giải
    thích tại sao game không giật trên máy yếu.
  - **Âm thanh dùng `onPress`, không dùng `onClick`**: `Modifier.gameTap` bắt `detectTapGestures`
    `onPress` và đọc `System.nanoTime()` **ngay trong sự kiện xuống** (`Components.kt:1151`–`:1158`).
    Dùng `onClick` sẽ cộng thêm độ trễ nhận dạng chạm, đủ để phá cửa sổ ±45 ms. Giải thích được điều
    này là điểm cộng lớn khi bảo vệ.
  - **`GameClock`** dùng `Choreographer` + `System.nanoTime()`, **cố tình không dùng**
    `PlayerConnection` (vì nó poll 250 ms, quá thô cho cửa sổ ±45 ms). Tạm dừng là *re-anchor* đồng
    hồ chứ không cộng dồn delta → không bị trôi. Đây là câu trả lời rất tốt nếu hội đồng hỏi "sao
    không tái dùng code player".
  - **Sinh chart tất định**: `ChartGenerator` băm `songId|difficulty|CHART_VERSION` bằng FNV-1a 64
    bit → cùng bài, cùng độ khó luôn ra cùng chart. `CHART_VERSION = 4`, số cụm 12–240 theo độ dài
    bài. Chart được **lưu vào Room ngay lần đầu** nên đổi metadata file về sau không làm điểm cũ
    mất tính so sánh.
  - **Định dạng lưu chart tự chế**: chuỗi `v4;4000;190;0,7R,2,5@900;...` encode/decode thủ công, lý do
    ghi rõ trong code là *"no serialization library is available on this project's classpath"*. Nêu
    đây như một trade-off có ý thức.
  - **Chấm điểm kiểu DDR/ScoreV2**: hệ số combo `1 + min(combo,10)×0.1`, chuẩn hoá sao cho **full
    combo hoàn hảo = đúng 1.000.000** bất kể bài dài hay ngắn. Giải thích vì sao một bài 12 cụm và
    bài 240 cụm vẫn so sánh được. Có cả `liveScore()` cho HUD chạy dần từ 0 lên.
  - **Xếp hạng SS/S/A/B/C/D** với quy tắc *"≥95% mà có MISS thì rơi xuống A"* (`GameRank.kt`).
  - **Âm thanh tổng hợp tại chỗ**: `GameSoundSynth` sinh PCM 16-bit mono 44.1 kHz bằng sin/exp/tanh,
    không có file asset nào. Nêu lợi ích: APK nhẹ, kết quả giống nhau mọi thiết bị, test được trên JVM.
  - **Phản hồi rung**: `GameHaptics` bọc sau interface để test inject fake, không bao giờ chạm
    vibrator thật.
  - **Bảng điểm theo bài**: `game_scores` + `GameScoreDao.topScores()` lọc theo `chartVersion` hiện
    hành, nên điểm của chart cũ vẫn còn nhưng không còn tranh hạng.
- **3.9 Chế độ giao diện hai chế độ**: `AppThemeMode` (DARK/LIGHT) trong `settings/AppPreferences.kt`,
  có **migration từ giá trị `SYSTEM` cũ** sang DARK/LIGHT dựa theo `uiMode` lúc nâng cấp
  (`AppPreferences.kt:38`). Đây là ví dụ tốt về "state phải phục hồi được", đúng tinh thần Ch.3.
- **3.10 Đa ngôn ngữ**: `i18n/AppStrings.kt` tách chuỗi Việt và Anh, nêu cách chọn ngôn ngữ. Nhấn
  mạnh: **game cũng được dịch đầy đủ** (`navGame` = "Game" / "Trò chơi", `AppStrings.kt:430` và
  `:652`) chứ không phải chuỗi hardcode — chi tiết nhỏ nhưng thể hiện tính nhất quán.

---

## Chương 4 — Kiểm thử và đánh giá (4–5 trang)

- **4.1 Kiểm thử tự động** `(Đ)`: **30 file test, 201 `@Test`** trong `app/src/test/java/com/onsu/`,
  trong đó **126 test (63%) thuộc `com/onsu/game/`** — con số này nên đưa lên đầu mục để chứng minh
  khối lượng kiểm thử, đừng chỉ liệt kê tên file.
  - Nhóm nghe nhạc: `QueueScoringTest` (17), `QueueReconcilerTest` (8), `DownloadTest` (10),
    `LocalAudioTest` (10), `GoogleIdTokenParserTest` (5), `AccountIsolationTest` (3),
    `MigrationTest` (1), `BottomOverscrollRefreshTest` (5).
  - Nhóm game: `GameStateMachineTest` (16), `ChartGeneratorTest` (16), `GameSetupFlowTest` (14),
    `ScoreCalculatorTest` (12), `PinnedRandomTest` (11), `GameScoreRankTest` (8),
    `GameResultsRankUiTest` (8), `GameClockTest` (7), `GameSoundSynthTest` (7), `GameSongPoolTest` (7),
    `GameScoreDaoTest` (7), `JudgmentTest` (6), `GameInputTapTest` (4), `GameMigrationTest` (2).
  - Ba ca đáng kể trong báo cáo: `GameStateMachineTest` phủ toàn bộ chuyển trạng thái mà không cần
    thiết bị; `GameInputTapTest` khoá lại đúng lỗi `pointerInput` đóng băng `enabled` ở lần compose
    đầu (xem `Components.kt:1141`–`:1148`); `AccountIsolationTest` chứng minh dữ liệu tách theo tài
    khoản. Dán lệnh `./gradlew test` và ảnh báo cáo HTML.
  - Nêu rõ **giới hạn**: đây là unit + Robolectric, chưa có Espresso/instrumented test trên thiết bị
    thật, nên phần cứng (rung, `AudioTrack`, `Choreographer`) chỉ được kiểm bằng interface giả.
- **4.2 Kiểm thử thủ công**: bảng test case có mã TC, bước, kết quả mong đợi, kết quả thực tế, đạt.
  Bắt buộc có nhóm TC cho game: chọn bài → chọn độ khó → start → pause → thoát giữa ván → replay →
  xoay màn hình giữa ván.
- **4.3 Kiểm thử khả năng dùng được** `(Đ)`, bám slide Ch.2 tr.34–35:
  - Moderated với 5–8 bạn, mô tả phiên và câu hỏi "bạn vừa chờ điều gì ở đây".
  - Unmoderated: giao cùng nhiệm vụ qua công cụ, đo **tỷ lệ hoàn thành**, **thời gian làm bài**,
    **tỷ lệ chạm hụt**.
  - Cho số liệu thật, kèm ảnh heatmap nếu có.
- **4.4 Đánh giá theo heuristic Nielsen**: bảng 10 heuristic, mỗi dòng ghi *đạt / không đạt* kèm minh
  chứng là đường dẫn code hoặc ảnh chụp. Hai ca nên chọn vì có bằng chứng rõ:
  - *Hiện trạng hệ thống (#1)* — không đạt một phần: toàn bộ app **không có skeleton** (đếm được 0
    lần xuất hiện `skeleton`/`shimmer` trong `app/src/main`), chỉ có `CircularProgressIndicator`.
  - *Phòng lỗi (#5)* — không đạt: `toggleDownload()` xoá bản tải **ngay khi chạm**, chỉ báo bằng
    toast sau khi xoá xong (`MainActivity.kt:432`–`:441`), không có bước xác nhận.
  - Đối chiếu nội bộ cho thấy nhóm đã biết làm đúng: `GameQuitDialog` (`GameScreens.kt:1200`) có hỏi
    lại trước khi bỏ ván. Cùng là hành động phá huỷ mà hai chỗ xử lý khác nhau — nêu sự thiếu nhất
    quán này, hội đồng sẽ đánh giá cao vì nó chứng minh nhóm tự soi lại mình.
- **4.5 Áp dụng bộ 4 thấu kính** `(Đ)`, mục này trùng format bài *Knowledge check* của thầy nên rất
  nên có: lập **một bảng lớn 5 màn × 4 thấu kính**, mỗi ô một vấn đề kèm *dẫn chứng* và *một giải
  pháp cụ thể*. Bốn vấn đề dưới đây đã kiểm chứng trực tiếp trong source, dùng được ngay:
  - *Access* — **bàn phím 3×3 không tồn tại với TalkBack**. `DirectionPad` vẽ mũi tên bằng
    `Text("↑")` xoay và bắt chạm bằng `Modifier.gameTap` (`pointerInput` + `detectTapGestures`,
    `Components.kt:1151`, `:1268`–`:1305`). Không có `contentDescription`, không có `Role.Button`,
    không có hành vi `onClick` trong semantics → trình đọc màn hình bỏ qua cả 9 phím, người khiếm thị
    **không thể chơi**. Giải pháp: `Modifier.semantics { contentDescription = ...; role = Role.Button; onClick { ...; true } }`.
  - *Component* — **vùng chạm dưới 48 dp**. `GameSourceFilterRow` đặt `.height(40.dp)`
    (`GameScreens.kt:555`); `DifficultySegmented` cao `48.dp` nhưng trừ `padding(4.dp)` nên vùng chạm
    thực chỉ còn 40 dp (`Components.kt:1180`, `:1183`). Cả hai vi phạm ngưỡng 48 dp ở Ch.3 tr.26 —
    trích đúng số đo, đừng nói chung chung.
  - *State* — **xoay màn hình giữa ván là mất cả ván**. `gameChart` chỉ nằm trong `remember`; manifest
    không khai báo `configChanges`, nên khi activity bị tạo lại, `MainActivity.kt:1280`–`:1282` đẩy
    người chơi về `GAME_SETUP` kèm comment *"Process death / rotation lost the in-memory chart"*.
    Giải pháp: giữ chart trong `ViewModel`/`SavedStateHandle`, hoặc khoá dọc trong lúc chơi.
  - *Flow* — **hành động phá huỷ chạy ngay, không có bước chặn** (xem 4.4, `MainActivity.kt:432`).
  - Ghi chú trình bày: mỗi vấn đề nên có ảnh chụp hoặc trích code 5–8 dòng; đừng mô tả bằng lời.
- **4.6 Kết quả và giới hạn** `(Đ)`: đây là mục ăn điểm nhất của chương, làm theo hướng **bảng
  trước/sau** thay vì khoe "app chạy được".
  - *Trước*: `PLAN.md` §0.2 (`:25`–`:36`) ghi 8 lỗi xếp theo mức chặn. Đã kiểm chứng lại từng lỗi
    trên commit `a5ed270` và **cả 8 đều đã xử lý** — dùng đúng bảng này làm cột "trước":

    | Mã | Lỗi gốc | Bằng chứng đã sửa |
    |---|---|---|
    | B1 | Playlist chỉ giữ 1 bài | `addTrackToPlaylist()` gọi `dao.getNextPosition()` thay vì hằng `0` |
    | B2 | Hết 20 bài là dừng phát | `QueueReconciler.kt` nối queue ↔ player, có `QueueReconcilerTest` (8 test) |
    | B3 | Không lưu được phiên nghe | `savePlaybackSession()` ở `MainActivity.kt:848`, chạy trong `appScope` |
    | B4 | Restore session bỏ dở | `restorePlaybackSession()` ở `MainActivity.kt:776` |
    | B5 | Quét MediaStore + Audius 2 lần | `refreshLocalAudio()` nay là một hàm dùng chung, chỉ gọi khi có quyền hoặc khi vào tab Local (`MainActivity.kt:529`, `:679`, `:683`) |
    | B6 | `syncQueue` lệch index | tách thành hàm thuần, có test |
    | B7 | ~3.660 dòng code chết `com.example` | thư mục đã xoá |
    | B8 | Dependency thừa | `app/build.gradle.kts` đã dọn retrofit/moshi/media3-ui/firebase-ai |

  - *Sau*: bảng chỉ số đạt được, đều là số đếm được từ repo — 9 bảng Room ở DB version 5, 5 tab điều
    hướng, 14 màn hình, 201 `@Test` trên 30 file, 2 bộ design token, 2 ngôn ngữ.
  - *Còn tồn tại* (liệt kê thật, không giấu — mỗi dòng đã có dẫn chứng ở 4.4/4.5): `DirectionPad`
    không có semantics cho TalkBack; xoay màn hình giữa ván làm mất ván; hai vùng chạm chỉ 40 dp; xoá
    bản tải không hỏi lại; toàn app không có skeleton; chưa có UI xoá playlist dù repository đã có
    `deletePlaylist()`; chưa có instrumented test.
  - Câu chốt nên viết: nhóm không chỉ liệt kê lỗi mà **đóng được cả 8 lỗi chặn**, và cái còn lại là
    vấn đề thiết kế đã nhận diện được chứ không phải lỗi chưa biết.

---

## Kết luận và hướng phát triển (1 trang)

- Kết luận theo từng mục tiêu đã nêu ở phần mở đầu, nói rõ cái nào đạt, cái nào chưa. Nhớ nhắc mục
  tiêu **mini-game** vì nó là hạng mục lớn thứ hai của sản phẩm, không phải phần phụ.
- Hướng phát triển, chia hai nhóm cho gọn:
  - *Cho phần nhạc*: nguồn YouTube đã nghiên cứu sẵn ở `README-YOUTUBE.md` (InnerTube + client
    `VISIONOS`), lời bài hát đồng bộ, đồng bộ đa thiết bị, widget, Android Auto.
  - *Cho phần game*: sinh chart từ chính nguồn YouTube vừa thêm, bảng xếp hạng trực tuyến thay cho
    bảng điểm cục bộ, chế độ hai người cùng thiết bị, chia sẻ ảnh kết quả.
- Bài học kỹ thuật: tách hàm thuần để test (nhờ vậy 126 test game chạy được trên JVM, không cần
  thiết bị), cache URL theo hạn dùng, luôn có nguồn dự phòng, và **dùng chung tầng dữ liệu mà không
  buộc hai module phụ thuộc nhau**.

## Tài liệu tham khảo

- Material Design 3 ở `m3.material.io`, Apple HIG, Android Developers ở `developer.android.com/design`,
  W3C WAI ở `w3.org/WAI`, đúng mục Further reading ở Ch.3 tr.48.
- Android Jetpack gồm Room và Media3/ExoPlayer, Kotlin cùng Compose, RFC 6749 và OpenID Connect cho
  Google Sign-In.
- Riêng cho game, trích thêm: tài liệu `Choreographer` và *frame pacing* của Android, hướng dẫn
  `AudioTrack` cho PCM thô, và chuẩn chấm điểm **DDR ScoreV2** (nêu nguồn bạn thật sự đọc, đừng trích
  chung chung "theo tài liệu").
- Bài báo khoa học đã dùng thì trích theo IEEE hoặc APA, thống nhất một kiểu.

## Phụ lục

- Ảnh chụp màn hình đầy đủ, bảng test case, các đoạn code chủ chốt ở `player/QueueReconciler.kt`,
  `scoring/ScoringEngine.kt`, `data/download/TrackDownloader.kt`, `game/engine/GameStateMachine.kt`,
  `game/chart/ChartGenerator.kt`, kèm hướng dẫn chạy dự án và cấu hình `.env`. Đính kèm
  `README-AUTH.md` và `README-YOUTUBE.md`.
- Nên có thêm **bảng ánh xạ 9 bảng Room** (`playback_session`, `liked_tracks`, `playlists`,
  `playlist_items`, `downloaded_tracks`, `taste_profile`, `users`, `game_charts`, `game_scores`) kèm
  khoá chính và mục đích — hội đồng hay hỏi "dữ liệu lưu ở đâu".

---

## Ghi chú dàn dựng

- Mỗi hình phải có số và caption, mỗi bảng có số. Hội đồng rất để ý chỗ này.
- Ưu tiên ảnh chụp từ thiết bị thật hơn ảnh dựng trong Figma.
- Ảnh chụp **phải phủ cả 5 tab**, không chỉ 3 tab nhạc: Discover, Library, Search, Settings, **Game**.
  Thiếu tab Game là người đọc thấy ngay báo cáo không khớp sản phẩm.
- Game cần bộ ảnh riêng: Setup (2 bước) → Loading → Play (4 hướng và 8 hướng) → Pause → Results →
  Quit dialog. Kèm **sơ đồ trạng thái `GameStateMachine`** vẽ lại bằng draw.io, đừng dán code.
- Đừng chụp màn hình **giữa** ván bằng cách xoay máy — sẽ mất ván và ảnh sẽ là màn Setup.
- **Không bịa số liệu**: khảo sát, tỷ lệ tương phản, tỷ lệ hoàn thành nhiệm vụ đều phải là số đo được.
  Thiếu thì ghi "chưa đo" rồi đi đo.
- Trước khi nộp, chạy `git status` trong repo: `.graphflow/` là thư mục sinh tự động, thêm vào
  `.gitignore` chứ đừng để lẫn vào bài nộp.
- `PLAN.md` và `implementation_plan.md` là note nội bộ vì README gọi chúng là "historical planning
  notes", đừng đưa vào báo cáo. Chỉ mượn bảng 8 lỗi ở `PLAN.md:25`–`:36` làm cột "trước" cho mục
  4.6, và nhớ ghi rõ **đã sửa hết** — trích lại một bảng lỗi đã cũ mà không nói kết quả là tự bôi
  nhọ mình.
