# Lấy nhạc từ YouTube (YouTube source)

Ghi chú học tập + tài liệu thiết kế cho việc thêm nguồn nhạc YouTube vào Onsu.
Tham khảo đối chiếu: `limusic` (Rust + Tauri, desktop YouTube Music client) — repo tham khảo cách đánh lừa
YouTube, không phải thư viện dùng được trong Kotlin.

---

> ## ⚠️ Đọc tài liệu này cùng `docs/HUONG-DAN-YOUTUBE.md`
>
> Tài liệu này (bản thiết kế ban đầu) **có một số khuyến nghị đã bị kiểm chứng là sai**
> từ IP Việt Nam. Bản đã kiểm chứng bằng request thật nằm ở
> [`docs/HUONG-DAN-YOUTUBE.md`](docs/HUONG-DAN-YOUTUBE.md), kèm công cụ chạy được
> [`tools/yt_probe.py`](tools/yt_probe.py).
>
> **Ba sai lệch quan trọng nhất so với bản này:**
>
> | Mục | Bản này (chưa kiểm chứng) | Đã kiểm chứng |
> |---|---|---|
> | Client nên dùng | `VISIONOS` (id 101) | **`ANDROID` (id 3)** cho `/player`, nhưng **để phát trọn file thì `VISIONOS` (id 101)** — xem mục 11 |
> | Nơi gọi `/player` | `music.youtube.com` | **`www.youtube.com`** |
> | Tìm kiếm | chung endpoint | `/search` chỉ dùng client `WEB_REMIX` (id 67); `ANDROID` không trả `musicCardShelfRenderer` |
>
> Ngoài ra còn một giới hạn mà bản này chưa nêu: **thiếu poToken thì mỗi video chỉ tải được
> khoảng 1MB** (đo được trên nhiều video). Chi tiết ở mục 3.3 của hướng dẫn đã kiểm chứng.
>
> **Trạng thái: đã implement, phát trọn bài, đã chạy thật trên emulator.** Nguồn YouTube
> đã nối vào Onsu (tìm kiếm + phát). Đã kiểm chứng end-to-end trên Android Emulator
> (Pixel 6, API 34) ngay trên máy này: tìm kiếm ra đúng tên/nghệ sĩ/thời lượng, và
> **bài phát tới hết** (04:54, kết thúc tự nhiên) — sau khi port cơ chế của `limusic`.
>
> - Cơ chế đã port: chuỗi client + visitorData + probe đuôi file: [`docs/HUONG-DAN-YOUTUBE.md`](docs/HUONG-DAN-YOUTUBE.md) mục 11
> - Chi tiết đo đạc + hai lỗi JSON đã sửa: [`docs/HUONG-DAN-YOUTUBE.md`](docs/HUONG-DAN-YOUTUBE.md) mục 10
> - Dựng và chạy emulator trên máy này: [`docs/TEST-EMULATOR.md`](docs/TEST-EMULATOR.md)
> - File nào đã đổi gì: [`docs/HUONG-DAN-YOUTUBE.md`](docs/HUONG-DAN-YOUTUBE.md) mục 9
> - Tự kiểm chứng cơ chế (không cần app): [`tools/yt_clients3.py`](tools/yt_clients3.py), [`tools/yt_visionos.py`](tools/yt_visionos.py)

## 1. Ý tưởng cốt lõi: không có "API nhạc YouTube" chính thức

Có **ba tầng** khác nhau, hay bị nhầm là một:

| Tầng | Là gì | Dùng được không |
|---|---|---|
| **YouTube Data API v3** | API chính thức, cần API key, quota 10.000 đơn vị/ngày | Chỉ lấy **metadata** (tìm bài, tiêu đề, art, duration). **Không cho URL audio.** |
| **InnerTube** (`/youtubei/v1/*`) | API nội bộ mà app YouTube/YouTube Music dùng | Cái này mới trả **URL stream audio**. Không cần key. Không được Google đảm bảo ổn định. |
| **yt-dlp / NewPipe / PipePipe** | Thư viện tự làm tầng InnerTube + giải cipher | NewPipe là Java/Android → tích hợp được trực tiếp. |

**Kết luận thực dụng cho đồ án:** muốn có audio thì phải gọi **InnerTube** (tự viết) hoặc dùng **NewPipe**
(thư viện Android có sẵn). YouTube Data API một mình không phát được nhạc.

---

## 2. Cơ chế InnerTube (rút từ `limusic`)

### 2.1 Một request duy nhất để lấy audio

```http
POST https://music.youtube.com/youtubei/v1/player?prettyPrint=false
content-type: application/json
x-youtube-client-name: 101
x-youtube-client-version: 0.1
x-origin: https://music.youtube.com
referer: https://music.youtube.com/
user-agent: <UA của client>
```

> **Bẫy kinh điển:** `x-youtube-client-name` là **SỐ** (`clientId`, ví dụ `101`), không phải chuỗi `"VISIONOS"`.
> Sai cái này là nhận response khác hẳn.

Body tối thiểu:

```json
{
  "context": {
    "client": {
      "clientName": "VISIONOS",
      "clientVersion": "0.1",
      "gl": "US",
      "hl": "en",
      "osName": "visionOS",
      "osVersion": "1.3.21O771",
      "deviceMake": "Apple",
      "deviceModel": "RealityDevice14,1",
      "visitorData": "Cgt..."
    },
    "thirdParty": { "embedUrl": "https://www.youtube.com/watch?v=VIDEOID" },
    "request": { "internalExperimentFlags": [], "useSsl": true },
    "user": { "lockedSafetyMode": false }
  },
  "videoId": "dQw4w9WgXcQ",
  "contentCheckOk": true,
  "racyCheckOk": true
}
```

Đối chiếu: `crates/innertube/src/endpoints.rs:50` (body `player`), `crates/innertube/src/transport.rs:16`
(base URL), `crates/innertube/src/transport.rs:614` (headers), `crates/innertube/src/models/context.rs:98` (context).

### 2.2 Vì sao phải "giả lập client"

`context.client` quyết định **hình dáng response**. Đây là bài học quan trọng nhất:

| Client | URL audio | Ghi chú |
|---|---|---|
| `WEB_REMIX` (id 67) | **cipher** — cần chạy `player.js` để giải | Chất lượng cao nhất, nhưng cần cipher + STS + PoToken |
| `VISIONOS` (id 101) | **URL trực tiếp**, không cipher | Chọn cái này cho bản đầu |
| `ANDROID_VR` (id 28) | URL trực tiếp, nhưng chỉ serve 1 MiB đầu | `limusic` đã gỡ vì lỗi |
| `IOS_MUSIC` (id 26) | URL trực tiếp, chỉ nhận `Range: bytes=0-2047` | `GET`/`HEAD`/`bytes=0-` đều 403 |

Nguồn: `crates/innertube/clients.json`, `crates/innertube/src/clients.rs:83`.

Chiến lược của `limusic`: thử `WEB_REMIX` trước, rồi fallback `VISIONOS` → `TVHTML5_SIMPLY` → rustypipe
(`clients.rs:106`).

> **Cập nhật sau khi kiểm chứng từ IP Việt Nam:** bảng trên **không còn đúng**.
> Đo cùng một videoId trên 6 client: `WEB_REMIX`, `VISIONOS`, `ANDROID_VR`, `IOS_MUSIC`,
> `TVHTML5` đều trả *"Sign in to confirm you're not a bot"* hoặc *"The page needs to be reloaded."*.
> Chỉ **`ANDROID` (clientId `3`, `clientVersion 20.10.38`, `androidSdkVersion 34`)**
> trả **URL trực tiếp, không cần giải cipher**. Và phải gọi `www.youtube.com`, không phải
> `music.youtube.com`.
>
> Như vậy vẫn né được cipher + PoToken + BotGuard, nhưng bằng client khác với bản này nêu.
> Chi tiết: `docs/HUONG-DAN-YOUTUBE.md` mục 1.2 và 3.1.

### 2.3 Lấy URL audio từ response

```text
playerResponse.streamingData.adaptiveFormats[]   <- DASH-style, ưu tiên cái này
playerResponse.streamingData.formats[]           <- progressive, chỉ dùng khi adaptive rỗng
playerResponse.streamingData.expiresInSeconds    <- dạng CHUỖI, vd "21540" (~6 giờ)
```

Mỗi phần tử trong mảng:

```json
{
  "itag": 251,
  "url": "https://rr1---sn-....googlevideo.com/videoplayback?...",
  "mimeType": "audio/webm; codecs=\"opus\"",
  "bitrate": 136544,
  "audioQuality": "AUDIO_QUALITY_MEDIUM",
  "contentLength": "3433755",
  "approxDurationMs": "213089",
  "audioChannels": 2,
  "signatureCipher": "s=...&sp=sig&url=..."
}
```

`signatureCipher` chỉ có với client web. Có nó thì `url` rỗng và phải tự giải.

**Quy tắc chọn format** (`crates/innertube/src/models/player.rs:295`) — nên port y nguyên:

1. `adaptiveFormats` trước, rỗng mới thử `formats`.
2. Audio-only = mục có **`width` null**.
3. Lọc bản lồng tiếng bằng `audioTrack.audioIsDefault` / `isAutoDubbed` (không lọc là chọn nhầm bản dub).
4. Xếp hạng: `audioQuality` (HIGH > MEDIUM > LOW) → `audioChannels` → codec `opus` > `mp4a` → `bitrate`.
5. Chế độ tiết kiệm data: lọc `bitrate <= 128000` rồi lấy cái cao nhất.

**Không hardcode itag** (140/251). Itag thay đổi theo thời gian, xếp hạng theo thuộc tính mới bền.

### 2.4 Các endpoint còn lại

| Nhu cầu | path | body |
|---|---|---|
| Tìm bài hát | `search` | `{context, query, params}` |
| Gõ gợi ý | `music/get_search_suggestions` | `{context, input}` |
| Queue / radio | `next` | `{context, videoId?, playlistId?, isAudioOnly: true}` |
| Playlist / album / artist | `browse` | `{context, browseId, params?}` |
| Trang tiếp theo | `browse` | body chỉ có `{context}`, **token nằm ở query string** |
| Like | `like/like` | `{context, target: {videoId}}` |

- `browseId`: `VL…` = playlist, `MPREb_…` = album, `UC…` = kênh nghệ sĩ.
- Lọc kết quả tìm kiếm bằng `params` base64 opaque — copy nguyên chuỗi, đừng tự sinh
  (`endpoints.rs:30`, `FILTER_SONG = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"`).
- `visitorData` ẩn danh: scrape từ `https://music.youtube.com/sw.js_data` (`transport.rs:651`).

---

## 3. Năm cái bẫy sẽ gặp (biết trước để khỏi mất 2 ngày)

1. **URL hết hạn.** `expiresInSeconds` thường ~6 giờ. Không được lưu URL vào DB rồi hôm sau phát lại → **403**.
   Phải cache kèm `expiresAt` và **re-resolve khi 403**.
2. **Range request.** Nhiều client trả URL mà `GET` thường / `HEAD` / `Range: bytes=0-` bị 403, chỉ nhận
   **bounded range** kiểu `bytes=0-2047`. `limusic` giải quyết bằng local proxy chỉ xin 4 MiB một lần
   (`src-tauri/src/audioproxy.rs:419`). Với Media3 → dùng `media3-datasource-okhttp` và đặt `User-Agent` +
   `Referer` phù hợp.
   **Đo thêm:** Range > 256KB có thể bị 403 → khi tải file tay nên quét chunk **64KB**.
3. **Bot check / IP bị đánh dấu.** Từ IP Việt Nam, hầu hết client đều bị chặn:
   `WEB_REMIX`, `VISIONOS`, `ANDROID_VR`, `IOS_MUSIC` trả *"Sign in to confirm you're not a bot"*.
   **Chỉ client `ANDROID` (id `3`) là resolve được** và trả URL trực tiếp. Vẫn nên giữ
   **chuỗi fallback client**, không được phụ thuộc 1 client (Google có thể đổi bất cứ lúc nào).
4. **Giới hạn tải ~1MB khi thiếu poToken.** Đo được: video cũ (Rick Astley) tải trọn 100%,
   còn bài Sơn Tùng / Despacito chỉ tải được 983.040–1.048.576 byte rồi 403. Giới hạn là
   **theo từng nội dung**, không theo IP, không theo kích thước chunk, không theo URL
   (resolve lại vẫn 403). Hệ quả: bài hát bị cắt sau ~1 phút nếu không có poToken.
5. **Ô nhiễm tài khoản.** Tìm kiếm lúc đang login sẽ ghi vào lịch sử YouTube của người dùng. `limusic` gửi
   request preview **ẩn danh** (không cookie) để tránh (`endpoints.rs:79`).

Về pháp lý: `limusic` **không có disclaimer ToS nào**. InnerTube là API không chính thức — với đồ án thì ổn,
cẩn thận nếu đưa lên CH chơi lớn.

---

## 4. Tích hợp vào Onsu: sửa file nào

Tin tốt: tầng nguồn nhạc của Onsu đã khá tách bạch, và Room **đã có sẵn** `source` + `sourceId`
ở cả 4 bảng chứa track (`app/src/main/java/com/onsu/data/local/entities/Entities.kt:101`) → **không cần
migration** nếu chỉ thêm enum.

| # | File | Việc cần làm |
|---|---|---|
| 1 | `data/remote/YouTubeMusicSource.kt` (mới) | `object YouTubeMusicSource` dùng OkHttp + `JSONObject` đúng style `RemoteApis.kt:23`. Thêm `interface MusicSource { suspend fun search(q); suspend fun resolveStreamUrl(id, current) }` |
| 2 | `data/models/Models.kt:3` | Thêm `YOUTUBE` vào `TrackSource` |
| 3 | `data/repository/MusicRepository.kt:51` | `fetchRemoteCatalog` → `sources: List<MusicSource>`, giữ default cũ cho 8 test không vỡ |
| 4 | `data/remote/RemoteApis.kt:131` | `resolveStreamUrl` đang `if (source == AUDIUS)` → dispatch theo `source`. **Bắt buộc**, nếu không sẽ phát lại URL YouTube đã hết hạn |
| 5 | `player/PlaybackService.kt:23` | Thêm `setDefaultRequestProperties(Referer = https://www.youtube.com/)`, UA mobile |
| 6 | `player/MediaItemBuilder.kt:13` | `setMimeType` + `setTag(videoId)`; mediaId dạng `yt_<videoId>` |
| 7 | `player/PlayerConnection.kt:227` | Nhánh `mediaId.startsWith("yt_") -> YOUTUBE` (hiện mọi bài lạ bị gán nhãn `AUDIUS`) |
| 8 | `ui/components/Components.kt:372` | Badge `"YT"` |
| 9 | `data/download/TrackDownloader.kt:145` | Chèn bước resolve **trước** `fetcher.fetch`; mở rộng `AudioFetcher.fetch` thêm `headers` |

Đường dẫn đầy đủ các file trên đều nằm dưới `app/src/main/java/com/onsu/`.

Hai bug phải xử lý kèm:

- **`.take(100)` ở `MusicRepository.kt:542`** áp cho toàn bộ remote pool → Audius trả đủ 100 bài thì **bài
  YouTube bị cắt sạch**. Phải đổi thành quota theo từng nguồn.
- **`TrackSource.valueOf(entity.source)`** ở `MusicRepository.kt:86,176,363,393` sẽ crash với tên nguồn lạ →
  bọc `runCatching`. Và `fallbackToDestructiveMigration()` (`AppDatabase.kt:177`) đang bật: thêm cột mà quên
  migration là **mất sạch thư viện**.

Không cần đụng: `LocalMusicScanner.kt`, `Daos.kt`, `MediaStorePublisher.kt`, `DownloadStore.kt`,
`QueueReconciler.kt` — tất cả source-agnostic.

**Dependency:** không phải thêm gì nếu tự viết extractor (`okhttp:4.10.0` + `org.json` đã đủ). Chỉ thêm
`androidx.media3:media3-datasource-okhttp:1.5.1` nếu muốn dùng chung client với tầng tải file.

---

## 5. Lộ trình học (mỗi bước chạy được rồi hãy qua bước sau)

1. **Hiểu request/response.** Mở Chrome DevTools → tab Network → mở `music.youtube.com` → lọc `youtubei`.
   Xem thật body của `/player` và `/search`. Cái này dạy nhiều hơn đọc tài liệu.
2. **Thử bằng curl/Postman trước khi viết Kotlin.** Lấy được `adaptiveFormats[0].url` từ command line rồi
   hãy code. Dùng `curl -I` và `curl -r 0-2047` để tự thấy vấn đề Range 403.
3. **Bước 1 — metadata:** `search` + `VISIONOS`, parse `musicResponsiveListItemRenderer` /
   `musicTwoRowItemRenderer` → dựng `Track` với `audioUrl` rỗng, `isPlayable = false`. Chỉ cần hiện được tên
   bài lên UI.
4. **Bước 2 — phát:** gọi `/player`, chọn format theo mục 2.3, đổ vào `MediaItem.Builder().setUri(...)`.
   Thêm header ở `PlaybackService.kt`. Đây là mốc "có nhạc kêu".
5. **Bước 3 — bền vững:** cache URL theo `expiresInSeconds`, bắt 403 rồi re-resolve **đúng 1 lần**
   (`limusic` cũng chỉ retry 1 lần — `src-tauri/src/state.rs:2225`).
6. **Bước 4 — tải file:** reuse `TrackDownloader` + `MediaStorePublisher` nguyên vẹn, chỉ thêm bước resolve.

### Đọc thêm theo thứ tự

- `limusic/crates/innertube/src/models/player.rs` — model response đầy đủ nhất, có test + fixture thật
  (`crates/innertube/tests/fixtures/player_web_remix_omv.json`).
- `limusic/crates/innertube/src/clients.rs:83` — chiến lược client + ghi chú đo đạc thực nghiệm.
- **Metrolist** ([mostafaalagamy/Metrolist](https://github.com/mostafaalagamy/Metrolist)) — Android/Kotlin +
  Media3, cùng đúng bài toán của Onsu. `limusic` ghi rõ trong `README.md` rằng nó port engine từ đây.
  **Đây mới là repo nên đọc để copy kiến trúc.**
- **NewPipe Extractor** (`NewPipe/NewPipe-Extractor`, Java/Android) — nếu muốn né toàn bộ phần cipher/PoToken.
- **Piped / rustypipe** — backend tự host, hữu ích nếu bị chặn IP
  (`limusic/crates/innertube/src/rustypipe_fallback.rs`).

---

## 6. Câu hỏi còn mở (cần quyết định trước khi code)

- Dùng **InnerTube tự viết** (phải bảo trì khi Google đổi API) hay **NewPipe Extractor** (nặng hơn, ít phải tự
  xử lý cipher, nhưng là dependency Java khá to)?
- Có đăng nhập tài khoản Google để lấy playlist/library người dùng không, hay chỉ search ẩn danh? Ẩn danh đơn
  giản hơn nhiều — không cần `SAPISIDHASH` (xem `limusic/crates/innertube/src/transport.rs:876`).
- YouTube có bị coi là vi phạm quy định đồ án không, hay chỉ Audius mới "được phép"?

> Lưu ý nhãn sai sẵn có: `RemoteApis.kt:143` dựng 16 bài **SoundHelix** nhưng gán nhãn `TrackSource.JAMENDO`,
> trong khi repo không có API Jamendo nào. Sửa luôn thể nếu có dịp.
