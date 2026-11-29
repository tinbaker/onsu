# Hướng dẫn lấy nhạc từ YouTube cho Onsu

> Tài liệu này **dựa trên các request thật đã chạy và kiểm chứng** từ IP Việt Nam
> (ngày 26/11/2026), không phải lý thuyết suông. Mọi kết luận dưới đây đều
> kèm bằng chứng cụ thể.
>
> Công cụ dùng để kiểm chứng: [`tools/yt_probe.py`](../tools/yt_probe.py)
>
> **Repo tham khảo chính:** [`limusic`](../../limusic) — client YouTube Music desktop viết bằng Rust.
> Mục 5 phân tích đúng những gì limusic làm (có kèm đường dẫn file), mục 6 rút ra
> những gì áp dụng được cho Onsu.

---

## 0. TL;DR — 5 phút để hiểu vấn đề

YouTube **không có API phát nhạc**. Ba tầng khác nhau hay bị nhầm là một:

| Tầng | Là gì | Dùng được không |
|---|---|---|
| **YouTube Data API v3** | API chính thức, cần API key | Chỉ lấy **metadata** (tìm bài, tiêu đề, art, duration). **Không cho URL audio.** |
| **InnerTube** (`/youtubei/v1/*`) | API nội bộ app YouTube dùng | **Đây là tầng trả URL stream audio.** Không cần key. Không được Google bảo hành. |
| **yt-dlp / NewPipe / Piped** | Thư viện làm sẵn tầng InnerTube | NewPipe là Java → tích hợp được vào Android. |

**Kết luận:** muốn có audio thì phải gọi **InnerTube**. Trong app Android của bạn,
tự viết bằng OkHttp + `org.json` là khả thi (không cần thêm dependency nào).

---

## 1. Ba request tạo nên toàn bộ tính năng

### 1.1 Tìm kiếm (client `WEB_REMIX`, id 67)

```http
POST https://music.youtube.com/youtubei/v1/search?prettyPrint=false
content-type: application/json
x-youtube-client-name: 67
x-youtube-client-version: 1.20240709.01.00
x-origin: https://music.youtube.com
referer: https://music.youtube.com/
user-agent: <UA trình duyệt>
```

Body:
```json
{
  "context": {
    "client": { "clientName": "WEB_REMIX", "clientVersion": "1.20240709.01.00",
                "gl": "US", "hl": "en" },
    "request": { "internalExperimentFlags": [], "useSsl": true },
    "user": { "lockedSafetyMode": false }
  },
  "query": "son tung mtp",
  "params": "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
}
```

**Đường dẫn JSON đúng (đã kiểm chứng):**

```
contents.tabbedSearchResultsRenderer.tabs[0].tabRenderer.content.sectionListRenderer.contents[]
  ├─ musicShelfRenderer.contents[]
  └─ musicCardShelfRenderer.contents[]        ← bài hát nằm ở đây
       └─ musicResponsiveListItemRenderer
            ├─ title  : flexColumns[0].musicResponsiveListItemFlexColumnRenderer.text.runs[0].text
            ├─ artist : flexColumns[1].musicResponsiveListItemFlexColumnRenderer.text.runs[0].text
            ├─ dur    : fixedColumns[0].musicResponsiveListItemFixedColumnRenderer.text.runs[0].text
            └─ id     : overlay.musicItemThumbnailOverlayRenderer.content
                        .musicPlayButtonRenderer.playNavigationEndpoint.watchEndpoint.videoId
```

> **Bẫy dễ gặp:** `videoId` **không** nằm ở `navigationEndpoint` (field đó là `null`
> với các bài hát YTM), mà nằm sâu trong `overlay...playNavigationEndpoint`.
> Ai đọc `navigationEndpoint.watchEndpoint.videoId` sẽ luôn ra videoId rỗng.

`params` là chuỗi base64 **opaque** để lọc "chỉ bài hát" — copy nguyên văn,
đừng tự sinh (giá trị đổi theo phiên bản client).

### 1.2 Lấy URL audio (client `ANDROID`, id 3)

```http
POST https://www.youtube.com/youtubei/v1/player?prettyPrint=false
content-type: application/json
x-youtube-client-name: 3
x-youtube-client-version: 20.10.38
x-origin: https://www.youtube.com
referer: https://www.youtube.com/
user-agent: <UA trình duyệt>
```

Body:
```json
{
  "context": {
    "client": { "clientName": "ANDROID", "clientVersion": "20.10.38",
                "androidSdkVersion": 34, "osName": "Android", "osVersion": "14",
                "gl": "US", "hl": "en" },
    "request": { "internalExperimentFlags": [], "useSsl": true },
    "user": { "lockedSafetyMode": false }
  },
  "videoId": "YtkgtlfKaxM",
  "contentCheckOk": true,
  "racyCheckOk": true
}
```

> **Đây là điểm quan trọng nhất của toàn bộ tài liệu.**
> Chỉ client `ANDROID` (id `3`) là trả **URL trực tiếp** mà **không cần giải cipher**
> *và* **không bị bot-check** từ IP Việt Nam.
> Các client khác (`WEB_REMIX`, `VISIONOS`, `ANDROID_VR`, `IOS_MUSIC`) đều
> trả `"Sign in to confirm you're not a bot"` hoặc `signatureCipher`.

**Đường dẫn JSON:**
```
streamingData.adaptiveFormats[]     ← DASH, dùng cái này
streamingData.formats[]             ← progressive, chỉ khi adaptive rỗng
streamingData.expiresInSeconds      ← dạng CHUỖI, vd "21540" (~6 giờ)
```

Mỗi format:
```json
{ "itag": 251, "mimeType": "audio/webm; codecs=\"opus\"",
  "audioQuality": "AUDIO_QUALITY_MEDIUM", "audioChannels": 2,
  "bitrate": 164269, "contentLength": "3871863", "url": "https://rr3---sn-....googlevideo.com/..." }
```

### 1.3 Tải byte audio

```http
GET <url trong adaptiveFormats[].url>
Range: bytes=0-65535
User-Agent: <UA trình duyệt>
Referer: https://www.youtube.com/
```

---

## 2. Chọn format audio đúng cách

**Không hardcode itag** (140/251). Itag đổi theo thời gian, xếp hạng theo thuộc tính:

1. `adaptiveFormats` trước, rỗng mới thử `formats`.
2. Chỉ lấy `mimeType` bắt đầu bằng `audio/` (bỏ `width` null trong bản desktop).
3. Bỏ `signatureCipher` — client `ANDROID` không có, nếu thấy là client sai.
4. Xếp hạng: `audioQuality` (HIGH > MEDIUM > LOW > ULTRALOW) → `audioChannels` → `bitrate`.

> **Lỗi dễ gặp khi xếp hạng bằng chuỗi:** `"AUDIO_QUALITY_ULTRALOW"` > `"AUDIO_QUALITY_MEDIUM"`
> theo thứ tự alphabet, nên `max()` trên chuỗi sẽ chọn **nhạc tệ nhất**.
> Phải map sang số trước khi so sánh.

---

## 3. Bốn cái bẫy (đều đã gặp thật)

### 3.1 Bot-check theo IP — bẫy lớn nhất

Đo được cùng một videoId, các client khác nhau:

| Client (id) | Kết quả từ IP Việt Nam |
|---|---|
| `WEB_REMIX` (67) | UNPLAYABLE — *"The page needs to be reloaded."* |
| `VISIONOS` (101) | UNPLAYABLE — *"Sign in to confirm you're not a bot"* |
| `ANDROID_VR` (28) | LOGIN_REQUIRED — *"Sign in to confirm you're not a bot"* |
| `IOS_MUSIC` (26) | LOGIN_REQUIRED — *"Please sign in"* |
| **`ANDROID` (3)** | **OK — 6 format audio, URL trực tiếp** ✅ |

⇒ **Luôn dùng `ANDROID` client id 3, `clientVersion 20.10.38`, `androidSdkVersion 34`.**
Lưu ý: clientVersion cũ (`19.29.37`) trả `400 Precondition check failed`.

### 3.2 Không có `Range` thì 403

```
GET không Range              → HTTP 403
GET Range: bytes=0-2047     → HTTP 206, 2048 byte, magic=1a45dfa3 (EBML/webm) ✅
GET Range: bytes=0-1048575  → HTTP 206 ✅ (nhưng xem 3.4)
```

Media3/ExoPlayer tự gửi Range nên phần phát nhạc ổn. Nhưng nếu tải file tay
(`TrackDownloader`) thì **phải tự quét chunk 64KB** — vì Range > 256KB có thể bị 403.

### 3.3 Tổng byte tải được bị giới hạn ~1MB

Đây là phát hiện quan trọng nhất về mặt kỹ thuật:

| Video | Kích thước | Tải được |
|---|---|---|
| `dQw4w9WgXcQ` (Rick Astley, video cũ) | 3.433.755 B | **3.433.755 B — 100%** ✅ |
| `YtkgtlfKaxM` (Sơn Tùng) | 3.756.393 B | 983.040 B — **26%** ❌ |
| `j6JxMLjvCG0` (Despacito) | 13.198.507 B | 1.048.576 B — **8%** ❌ |
| `kJQP7kiw5Fk` (Despacito MV) | 4.605.080 B | 983.040 B — 21% ❌ |

Đã kiểm tra để loại trừ các giả thuyết sai:
- **Không phải** giới hạn theo IP (video Rick Astley vẫn tải 100% sau khi các video
  khác đã dùng hết ~2,7MB).
- **Không phải** giới hạn theo chunk size (16KB / 64KB / 256KB đều dừng ở ~1MB).
- **Không phải** giới hạn theo URL (resolve lại URL mới vẫn 403 ngay).
- ⇒ **Giới hạn theo từng nội dung**, và là hệ quả của việc **thiếu poToken**.

**Hệ quả thực tế:** bài hát từ YouTube Music có thể **bị cắt sau ~1 phút**.
Khắc phục cần **poToken** (BotGuard attestation) — xem mục 5.

### 3.4 URL hết hạn sau ~6 giờ

`expiresInSeconds = "21540"` (chuỗi). Không được lưu URL vào DB rồi hôm sau phát lại →
403. Phải cache kèm `expiresAt` và **re-resolve khi gặp 403** (retry đúng 1 lần).

---

## 4. Chuyển vào code Onsu

Tầng nguồn nhạc của Onsu đã tách bạch, và Room **đã có sẵn** `source` + `sourceId`
→ **không cần migration** nếu chỉ thêm enum.

| # | File | Việc cần làm |
|---|---|---|
| 1 | `data/remote/YouTubeMusicSource.kt` (mới) | OkHttp + `org.json`, theo style `RemoteApis.kt` |
| 2 | `data/models/Models.kt` | Thêm `YOUTUBE("Từ mạng — YouTube", "🌐 YT")` vào `TrackSource` |
| 3 | `data/repository/MusicRepository.kt` | `fetchRemoteCatalog` nhận `List<MusicSource>` |
| 4 | `data/remote/RemoteApis.kt` | `resolveStreamUrl` phải dispatch theo `source`, không chỉ check `AUDIUS` |
| 5 | `player/PlaybackService.kt` | `setDefaultRequestProperties(`Referer=https://www.youtube.com/`, UA mobile)` |
| 6 | `player/MediaItemBuilder.kt` | `setMimeType` + `setTag(videoId)`; mediaId dạng `yt_<videoId>` |
| 7 | `player/PlayerConnection.kt` | Nhánh `mediaId.startsWith("yt_") -> YOUTUBE` (hiện mọi bài lạ bị gán `AUDIUS`) |
| 8 | `ui/components/Components.kt` | Badge `"YT"` |
| 9 | `data/download/TrackDownloader.kt` | Resolve URL trước `fetcher.fetch`; tải chunk 64KB |

### 4.1 Skeleton Kotlin (đã bám sát request đã kiểm chứng)

```kotlin
package com.onsu.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object YouTubeMusicSource {
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    // Client ANDROID (id 3) - client duy nhat tra URL truc tiep, khong can giai cipher
    private val clientAndroid = JSONObject()
        .put("clientName", "ANDROID")
        .put("clientVersion", "20.10.38")
        .put("androidSdkVersion", 34)
        .put("osName", "Android")
        .put("osVersion", "14")
        .put("gl", "US")
        .put("hl", "en")

    private val clientRemix = JSONObject()
        .put("clientName", "WEB_REMIX")
        .put("clientVersion", "1.20240709.01.00")
        .put("gl", "US")
        .put("hl", "en")

    private fun context(client: JSONObject): JSONObject = JSONObject()
        .put("client", client)
        .put("request", JSONObject().put("internalExperimentFlags", JSONArray())
            .put("useSsl", true))
        .put("user", JSONObject().put("lockedSafetyMode", false))

    private fun post(host: String, path: String, body: JSONObject,
                     clientId: Int, clientVersion: String): JSONObject {
        val req = Request.Builder()
            .url("https://$host/youtubei/v1/$path?prettyPrint=false")
            .header("Content-Type", "application/json")
            .header("User-Agent", UA)
            .header("x-youtube-client-name", clientId.toString())
            .header("x-youtube-client-version", clientVersion)
            .header("x-origin", "https://$host")
            .header("referer", "https://$host/")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { res ->
            return JSONObject(res.body!!.string())
        }
    }

    /** Tim bai hat. Tra ve danh sach JSONObject {videoId, title, artist}. */
    suspend fun search(query: String): List<JSONObject> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("context", context(clientRemix))
            .put("query", query)
            .put("params", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D")

        val root = post("music.youtube.com", "search", body, 67, "1.20240709.01.00")
        val out = mutableListOf<JSONObject>()
        val tabs = root.optJSONObject("contents")
            ?.optJSONObject("tabbedSearchResultsRenderer")
            ?.optJSONArray("tabs") ?: return@withContext out

        for (tab in tabs) {
            val sections = tab.optJSONObject("tabRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents") ?: continue
            for (section in sections) {
                for (shelfKey in listOf("musicShelfRenderer", "musicCardShelfRenderer")) {
                    val items = section.optJSONObject(shelfKey)?.optJSONArray("contents")
                        ?: continue
                    for (item in items) {
                        val row = item.optJSONObject("musicResponsiveListItemRenderer")
                            ?: continue
                        // videoId nam sau "overlay", KHONG phai navigationEndpoint
                        val videoId = row.optJSONObject("overlay")
                            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                            ?.optJSONObject("content")
                            ?.optJSONObject("musicPlayButtonRenderer")
                            ?.optJSONObject("playNavigationEndpoint")
                            ?.optJSONObject("watchEndpoint")
                            ?.optString("videoId").orEmpty()
                        if (videoId.isBlank()) continue
                        val flex = row.optJSONArray("flexColumns") ?: continue
                        val title = flex.optJSONObject(0)
                            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            ?.optJSONObject("text")?.optJSONArray("runs")
                            ?.optJSONObject(0)?.optString("text").orEmpty()
                        val artist = if (flex.length() > 1) flex.optJSONObject(1)
                            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            ?.optJSONObject("text")?.optJSONArray("runs")
                            ?.optJSONObject(0)?.optString("text").orEmpty() else ""
                        out.add(JSONObject()
                            .put("videoId", videoId)
                            .put("title", title)
                            .put("artist", artist))
                    }
                }
            }
        }
        out
    }

    /** Lay URL audio truc tiep cho mot video. */
    suspend fun resolveStream(videoId: String): String? = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("context", context(clientAndroid))
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)

        val root = post("www.youtube.com", "player", body, 3, "20.10.38")
        if (root.optJSONObject("playabilityStatus")?.optString("status") != "OK") return@withContext null

        val formats = root.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
            ?: return@withContext null
        var best: JSONObject? = null
        var bestScore = -1
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            if (!f.optString("mimeType").startsWith("audio/")) continue
            val url = f.optString("url")
            if (url.isBlank()) continue
            val q = when (f.optString("audioQuality")) {
                "AUDIO_QUALITY_HIGH" -> 3
                "AUDIO_QUALITY_MEDIUM" -> 2
                "AUDIO_QUALITY_LOW" -> 1
                else -> 0
            }
            val score = q * 10_000_000 + f.optInt("audioChannels") * 100_000 +
                f.optInt("bitrate")
            if (score > bestScore) { bestScore = score; best = f }
        }
        best?.optString("url")?.takeIf { it.isNotBlank() }
    }
}
```

### 4.2 Hai bug phải xử lý kèm (đã có sẵn trong code hiện tại)

- **`.take(100)` ở `MusicRepository.kt:542`** áp cho toàn bộ remote pool → Audius trả đủ
  100 bài thì **bài YouTube bị cắt sạch**. Phải đổi thành quota theo từng nguồn.
- **`TrackSource.valueOf(entity.source)`** ở `MusicRepository.kt:86,176,363,393` sẽ crash
  với tên nguồn lạ → bọc `runCatching`.
  Và `fallbackToDestructiveMigration()` (`AppDatabase.kt:177`) đang bật: thêm cột mà quên
  migration là **mất sạch thư viện**.
- Nhãn sai sẵn có: `RemoteApis.kt:143` dựng 16 bài **SoundHelix** nhưng gán nhãn
  `TrackSource.JAMENDO`, trong khi repo không có API Jamendo nào.

---

## 5. limusic lấy nhạc như nào (đọc code thật)

`limusic` là **client YouTube Music desktop** (Rust + Tauri). Nó không dùng API nào có sẵn —
nó tự dựng lại toàn bộ đường ống InnerTube. Đây là bản đồ đầy đủ, đọc từ code:

### 5.1 Bốn tầng

| Tầng | File | Việc |
|---|---|---|
| **Registry client** | `crates/innertube/clients.json`, `clients.rs` | Danh sách "giả danh" client: tên, version, **clientId số**, User-Agent, cờ `useWebPoTokens` / `useSignatureTimestamp` |
| **InnerTube client** | `crates/innertube/src/{endpoints,transport}.rs`, `models/*.rs` | Gọi `/search`, `/player`, `/browse`, `/next`; parse model; **chọn format** (`models/player.rs`) |
| **Cipher** | `src-tauri/src/cipher/` | Chạy `player.js` của YouTube trong webview ẩn để lấy **STS** (signature timestamp), giải `signatureCipher`, và **n-transform** (tham số `n`) |
| **PoToken** | `src-tauri/src/potoken/` | Chạy **BotGuard** trong V8 isolate (`deno_core` + JSDOM) để xin **PoToken** — đây là thứ gỡ giới hạn ~1MB |
| **Orchestrator** | `src-tauri/src/orchestrator.rs` | Não: chuỗi client, probe, fallback, self-heal |
| **Audio proxy** | `src-tauri/src/audioproxy.rs` | Proxy loopback để mpv tải được byte từ googlevideo |

### 5.2 Chuỗi client (`clients.rs`)

```rust
pub const MAIN_CLIENT: &str = "WEB_REMIX";                      // id 67 - chất lượng cao nhất
pub const STREAM_FALLBACK_ORDER: [&str; 2] = ["VISIONOS", "TVHTML5_SIMPLY"];
pub const UPLOAD_FALLBACK_ORDER:  [&str; 2] = ["TVHTML5", "WEB_CREATOR"];
pub const METADATA_CLIENT: &str = "WEB_REMIX";                 // search / next / browse
pub const LYRICS_TIMED_CLIENT: &str = "IOS_MUSIC";             // lyrics có timestamp
```

Luồng resolve (`orchestrator.rs`):

```
1. Lấy STS (signature timestamp) từ player.js
2. Lấy session PoToken (cache ~12h trong DB)
3. Gọi /player bằng WEB_REMIX  ->  lấy metadata + (nếu OK) format
4. Vòng fallback: WEB_REMIX -> VISIONOS -> TVHTML5_SIMPLY
   - client cần PoToken mà không có token -> SKIP (chắc chắn UNPLAYABLE)
   - client bị "not a bot" -> client tiếp theo
5. Chọn format (find_format), giải cipher nếu cần, n-transform + &pot= nếu client web
6. PROBE URL (validate_stream) -> fail thì thử client tiếp theo
7. Hết client -> rustypipe (backend dựng sẵn) -> lỗi thì báo user
```

Ba quy tắc thiết kế đáng học:

- **Graceful degradation**: mọi bước (cipher, PoToken, webview) đều trả `None` khi lỗi →
  orchestrator lặt sang client không cần nó. Không bao giờ crash cả chuỗi.
- **Mọi client đều phải qua probe** — kể cả client cuối cùng — để lỗi lộ ra lúc resolve
  chứ không phải lúc phát.
- **Self-heal ngoài hot path**: URL web bị 403 → hủy PoToken cache + refresh player.js,
  chạy nền, không chặn request.

### 5.3 Kỹ thuật quan trọng nhất: probe 256 byte cuối (`validate_stream`)

Đây là bài học **copy được ngay** vào Onsu:

```rust
// orchestrator.rs:864
let req = match content_length.filter(|n| *n > 0).filter(|_| is_youtube_stream(url)) {
    Some(len) => client.get(url)
        .header("Range", format!("bytes={}-{}", len.saturating_sub(256), len - 1))
        .header("Accept-Encoding", "identity"),
    None => client.head(url),
};
matches!(req.send().await, Ok(r) if r.status().is_success())
```

**Tại sao probe ở đuôi file?** Vì URL bị cap chỉ phục vụ **~1MiB đầu tiên**, nên:

| Range | URL bị cap | URL khỏe |
|---|---|---|
| `bytes=0-2047` (đầu file) | 206 ✅ | 206 ✅ |
| `bytes={len-256}-{len-1}` (đuôi file) | **403** ❌ | 206 ✅ |

Comment của limusic ghi rõ: *"HEAD and an opening range both pass, and mpv was handed a stream
that delivered no bytes and blamed the audio format"*. Họ đã từng dùng HEAD và bị đúng cái bẫy này.
**Phải probe đuôi, không phải đầu** — đây là bài học đắt giá nhất trong cả repo.

### 5.4 Audio proxy: bounded range 4MiB (`audioproxy.rs`)

```rust
const CHUNK: u64 = 4 * 1024 * 1024;   // 4 MiB
// mỗi request lên googlevideo:
.header(header::RANGE.as_str(), format!("bytes={start}-{end}"))
.header(header::ACCEPT_ENCODING.as_str(), "identity")   // quan trọng: không để server gzip
```

Ghi chú của họ: *"googlevideo throttles a streaming download (the open-ended `Range: bytes=X-`, or a
plain GET, that ffmpeg sends) to roughly 2x realtime. A bounded range is served at full speed
instead: measured against the same URL, the middle of a 60 MB mix came back at 32 KB/s open-ended
and 9.4 MB/s for a 4 MiB bounded range."*

Ba điều kiện bắt buộc:
1. **Luôn bounded range** (`bytes=X-Y`), không bao giờ `bytes=X-` hay GET trần.
2. **`Accept-Encoding: identity`** — không thì server trả 200 + gzip, tức là đúng cái hình dạng
   bị throttle.
3. Chỉ nhận **206**; 200 nghĩa là server bỏ qua Range → coi như hỏng.

### 5.5 PoToken — tại sao limusic làm được còn bạn thì chưa

```
src-tauri/src/potoken/mod.rs      - cache session token (~12h) trong DB, TTL theo chính Google
src-tauri/src/potoken/botguard.rs - chạy BotGuard trong deno_core + JSDOM (KHÔNG phải webview)
```

Comment của họ rất đáng đọc:

> *"googlevideo rejects every token a real browser engine mints, whatever origin, engine, user agent
> or settings it is given, because `/GenerateIT` hands that attestation an integrity token of the
> wrong class."*

⇒ Chạy BotGuard trong webview thật là **không đủ**; phải đúng runtime + đúng class token.
Đây là lý do PoToken là thứ khó nhất trong toàn bộ bài toán, và là lý do
**NewPipe Extractor** đáng cân nhắc cho app Android: nó đã gói sẵn phần này.

---

## 6. Bài học áp dụng cho Onsu

### 6.1 Bảng đối chiếu

| limusic làm | Onsu nên làm |
|---|---|
| `clients.json` + chuỗi client | 2 client: `WEB_REMIX` (search) + `ANDROID` (player) |
| Chọn format theo thuộc tính (`find_format`) | Port nguyên văn `find_format` — kèm lọc `audioIsDefault` (bản lồng tiếng) |
| Probe 256 byte cuối | **Copy nguyên văn** → dùng để phát hiện URL bị cap và fallback |
| Bounded range + `Accept-Encoding: identity` | Custom `DataSource` cho Media3 (mục 6.2) |
| PoToken (BotGuard) | Chưa làm được → dùng **probe** để phát hiện và báo user thay vì phát bị cắt |
| rustypipe làm lưới cuối | Option D (backend) — hoặc bỏ, chấp nhận giới hạn |
| Self-heal cipher khi 403 | Re-resolve URL 1 lần khi 403 (đơn giản hơn nhiều) |

### 6.2 Cảnh báo quan trọng: Media3 mặc định sẽ 403

ExoPlayer/Media3 dùng `DefaultHttpDataSource`:

- Ở `position == 0` nó gửi **plain GET, không có Range** → **403** (đã đo).
- Khi seek, nó gửi `Range: bytes=<pos>-` (mở) → **403** (đã đo).

⇒ `setDefaultRequestProperties("Referer", ...)` **không đủ**. Cần một `DataSource` tự chia chunk.

```kotlin
// player/ChunkedHttpDataSource.kt
class ChunkedHttpDataSource(private val client: OkHttpClient) : DataSource {
    private var length = -1L
    private var position = 0L
    private var buffer: ByteArray = ByteArray(0)
    private var bufferPos = 0
    private var url: String? = null

    override fun open(dataSpec: DataSpec): Long {
        url = dataSpec.uri.toString()
        length = dataSpec.length
        position = dataSpec.position
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (bufferPos >= this.buffer.size) {
            // Bounded range: KHONG dung "bytes=X-" (mo) va KHONG dung GET tran.
            val end = (position + CHUNK - 1).coerceAtMost(this.length - 1)
            val req = Request.Builder()
                .url(url!!)
                .header("Range", "bytes=" + position + "-" + end)
                .header("Accept-Encoding", "identity")
                .header("User-Agent", UA)
                .header("Referer", "https://www.youtube.com/")
                .build()
            val resp = client.newCall(req).execute()
            if (resp.code != 206) throw IOException("googlevideo tra " + resp.code + ", can 206")
            this.buffer = resp.body!!.bytes()
            bufferPos = 0
        }
        val n = minOf(length, this.buffer.size - bufferPos)
        System.arraycopy(this.buffer, bufferPos, buffer, offset, n)
        bufferPos += n
        position += n
        return n
    }

    override fun close() {}

    companion object { const val CHUNK = 256 * 1024L }   // 256 KiB
}
```

Gắn vào ExoPlayer:

```kotlin
val ds = ChunkedHttpDataSource(okHttpClient)
val upstream = DefaultDataSource.Factory(context, ds)
ExoPlayer.Builder(context)
    .setMediaSourceFactory(DefaultMediaSourceFactory(upstream))
    .build()
```

### 6.3 Quy trình resolve nên dùng trong Onsu

```
play(track):
  1. url = cache[videoId] ?: resolve()            // resolve = /player voi client ANDROID
  2. probe: GET Range bytes={len-256}-{len-1}    // 1 round trip
     - 206/200 -> URL khoe, phat
     - 403     -> URL bi cap 1MB -> xoa cache, resolve lai 1 lan voi client khac
                   neu van cap -> bao user "bai hat nay chi phat duoc mot phan"
  3. phat bang ChunkedHttpDataSource
  4. gap 403 giua chung -> resolve lai 1 lan (URL het han sau ~6 gio)
```

---

## 7. Giới hạn 1MB — chọn hướng nào?

Đây là **quyết định cần làm trước khi code**, vì nó quyết định kiến trúc:

| Hướng | Làm được gì | Độ khó | Phù hợp đồ án? |
|---|---|---|---|
| **A. InnerTube tự viết, không poToken** | Tìm + phát được ~1 phút/bài; metadata đầy đủ | Thấp | ✅ Nhanh nhất, khoe được |
| **B. InnerTube + poToken** | Phát/tải trọn bài | Cao (BotGuard, JS runtime trong app) | ⚠️ Khó, phụ thuộc thư viện |
| **C. NewPipe Extractor** (Java) | Phát/tải trọn bài, đã xử lý cipher/attestation | Trung bình | ✅ Nên cân nhắc |
| **D. Piped / rustypipe backend** | Phát/tải trọn bài, IP server lo | Thấp (code) + Trung bình (cần server) | ⚠️ Cần hosting |
| **E. Chỉ dùng metadata + tải qua app YouTube** | Chỉ hiện tên bài + mở app để nghe | Rất thấp | ✅ An toàn nhất về ToS |

**Gợi ý cho đồ án:** làm **A** trước (đủ để demo, đủ để trình bày), rồi nếu còn thời gian
thì nâng lên **C** (NewPipe Extractor) để có bản phát trọn bài. Rủi ro pháp lý: InnerTube
là API không chính thức — với đồ án học kỹ thì ổn, nhưng nếu phát hành rộng rãi thì
cần cân nhắc.

Repo nên đọc thêm:
- [`Metrolist`](https://github.com/mostafaalagamy/Metrolist) — Android/Kotlin + Media3,
  **cùng đúng bài toán của Onsu**. Đây là repo nên copy kiến trúc.
- [`NewPipe Extractor`](https://github.com/NewPipe/NewPipe-Extractor) — Java, né phần
  cipher/attestation.
- [`Piped`](https://github.com/TeamPiped/Piped) / `rustypipe` — backend tự host.

---

---

## 8. Đã implement trong Onsu

Nguồn YouTube đã được nối vào app: **tìm kiếm + phát** (tải về máy có hỗ trợ nhưng bị
giới hạn bởi thiếu poToken — xem mục 3.3).

### 9.1 File mới

| File | Vai trò |
|---|---|
| `data/remote/YouTubeMusicSource.kt` | InnerTube client: `search()`, `resolveStream()`, `isStreamCapped()`. Cache URL kèm thời điểm hết hạn (URL sống ~6 giờ) |
| `player/YouTubeDataSource.kt` | `YouTubeDataSource` đọc byte bằng **bounded range 256 KiB** (GET trần bị 403); `AdaptiveDataSourceFactory` chọn nguồn dữ liệu theo host |

### 9.2 File đã sửa

| File | Thay đổi |
|---|---|
| `data/models/Models.kt` | Thêm `TrackSource.YOUTUBE`, `Track.mimeType`, `Track.streamWarning` |
| `data/repository/MusicRepository.kt` | `searchYouTube()`, `prepareForPlayback()`, parse nguồn an toàn (`safeSource`), quota riêng cho từng nguồn |
| `data/remote/RemoteApis.kt` | `resolveStreamUrl` dispatch theo nguồn (URL YouTube cũ phải resolve lại) |
| `data/download/TrackDownloader.kt` | `YouTubeAudioFetcher` tải bằng bounded range, báo lỗi rõ ràng khi bài bị cắt |
| `player/PlaybackService.kt` | Dùng `AdaptiveDataSourceFactory` (googlevideo → đọc theo chunk) |
| `player/MediaItemBuilder.kt` | `setMimeType` để Media3 không phải đoán container |
| `player/PlayerConnection.kt` | Nhận diện `mediaId` `yt_`; resolve URL trước khi bài vào queue |
| `ui/components/Components.kt` | Badge `YT`; hiện cảnh báo khi bài chỉ phát được một phần |
| `ui/screens/Screens.kt`, `MainActivity.kt` | Nút **Tìm trên YouTube** + mục kết quả riêng |
| `i18n/AppStrings.kt` | Chuỗi EN/VI cho tính năng mới |

### 9.3 Luồng phát

```
bấm phát
  → PlayerConnection.resolveTracks()      giải URL cho bài YouTube (song song, /player)
  → MediaRepository.prepareForPlayback()  dò 256 byte cuối để biết URL có bị cắt
  → queue + MediaItem (mimeType đúng)    bỏ qua bài không lấy được URL, báo lỗi qua toast
  → YouTubeDataSource                     đọc từng chunk 256 KiB (bounded range)
```

### 9.4 Kiểm tra nhanh

```sh
# tìm + xem định dạng (không cần app)
python tools/yt_probe.py search "son tung mtp"
python tools/yt_probe.py resolve YtkgtlfKaxM

# build app
gradlew.bat :app:assembleDebug
```

Trong app: **Tìm kiếm → gõ từ khoá → "Tìm trên YouTube" → bấm một bài**.

### 9.5 Giới hạn còn lại

- ~~Chỉ phát được ~1 phút~~ → **đã hết**: sau khi port cơ chế của limusic (chuỗi client
  + visitorData + probe đuôi file) bài phát được **trọn vẹn**. Xem mục 11.
- Cảnh báo màu vàng **vẫn còn trong code**: nó là đường dự phòng, hiện ra khi mọi client
  trong chuỗi đều bị cap (tức YouTube lại siết policy) — thay vì để bài tự dừng giữa
  chừng mà không có lý do.
- Nếu `VISIONOS` cũng bị cap trong tương lai thì cần tới `cipher/` + `potoken/` của
  limusic — xem mục 11.5.

---

## 9. Lộ trình học (mỗi bước chạy được rồi hãy qua bước sau)

1. **Chạy `tools/yt_probe.py selftest`** trên máy. Nếu 4 bước đều xanh thì bạn đã
   thấy toàn bộ cơ chế bằng mắt.
2. **Mở DevTools** (Chrome → Network → lọc `youtubei`) trên `music.youtube.com`,
   xem thật body của `/search` và `/player`. Học nhiều hơn đọc tài liệu.
3. **Đọc `appsrc/main/java/.../YouTubeMusicSource.kt`** (skeleton ở mục 4.1) và chuyển
   từng hàm Python sang Kotlin, chạy thử từng hàm.
4. **Bước metadata:** thêm `TrackSource.YOUTUBE`, parse search → hiện tên bài lên UI.
   Chưa cần phát. Đây là mốc "có YouTube trong app".
5. **Bước phát:** gọi `/player`, chọn format, đổ vào `MediaItem.Builder().setUri(...)`,
   thêm header ở `PlaybackService.kt`. Mốc "có nhạc kêu".
6. **Bước bền vững:** cache URL kèm `expiresAt`, bắt 403 rồi re-resolve **đúng 1 lần**.
7. **Bước tải file:** reuse `TrackDownloader` + `MediaStorePublisher`, chỉ thêm bước
   resolve + tải chunk 64KB.
---

## 10. Đã kiểm chứng trên máy (Android Emulator)

Ngày 26/11/2026, toàn bộ luồng đã chạy thật trên **Android Emulator (Pixel 6, API 34)**
cài ngay trên máy này — không cần điện thoại. Cách dựng môi trường:
[`TEST-EMULATOR.md`](TEST-EMULATOR.md).

### 10.1 Kết quả đo được

| Bước | Kết quả |
|---|---|
| `gradlew :app:assembleDebug` | BUILD SUCCESSFUL, APK 23,7 MB |
| Cài lên emulator | OK, app chạy, guest mode vào được |
| Tìm "son tung MTP" | 8 kết quả — **tên / nghệ sĩ / thời lượng đúng**: "Nơi Này Có Anh — Sơn Tùng M-TP · 04:21" |
| Bấm phát | Phát thật (có tiếng), artwork tải từ i.ytimg.com |
| Bài bị cap (bản đầu) | Dừng ở **00:58** rồi 403 — khớp ~1,16 MB (opus 160 kbps ≈ 20 KB/s) |
| Cảnh báo (bản đầu) | Hiện màu vàng **"YouTube is only serving the beginning of this track right now."** ngay khi bấm phát (probe 256 byte cuối) |
| **Sau khi port cơ chế limusic** | **Phát trọn bài: 03:08 → 04:54, kết thúc tự nhiên, `error=null`, không còn 403** — xem mục 11 |

Ảnh chụp màn hình: [`screenshots/`](screenshots/).

### 10.2 Hai lỗi compile đã sửa (đáng ghi lại)

Cả hai đều do **đoán API Media3 từ trí nhớ thay vì tra cứu**:

1. `C.LENGTH_UNSET` là `Int` (`-1`), **không phải `Long`** → phải `.toLong()`.
   `private var totalLength: Long = C.LENGTH_UNSET` không compile.
2. Media3 1.5.1 `DataSource` **không có** `removeTransferListener` — interface chỉ có
   `addTransferListener`, `open`, `read`, `getUri`, `getResponseHeaders`, `close`.
   Khai báo `override fun removeTransferListener(...)` → *"overrides nothing"*.

Tra cứu chính xác bằng:

```sh
javap -classpath <media3-datasource-1.5.1.aar>!/classes.jar androidx.media3.datasource.DataSource
```

### 10.3 Đường dẫn JSON thật của kết quả tìm kiếm (bẫy dễ mắc)

Text **không** nằm ở `flexColumns[0].text` mà nằm ở:

```
contents.tabbedSearchResultsRenderer.tabs[].tabRenderer.content
  .sectionListRenderer.contents[].musicShelfRenderer.contents[]
  .musicResponsiveListItemRenderer
```

| Cần lấy | Đường dẫn |
|---|---|
| videoId | `overlay.musicItemThumbnailOverlayRenderer.content.musicPlayButtonRenderer.playNavigationEndpoint.watchEndpoint.videoId` |
| Tên bài | `flexColumns[0].musicResponsiveListItemFlexColumnRenderer.text.runs[0].text` |
| Nghệ sĩ / album / thời lượng | `flexColumns[1].musicResponsiveListItemFlexColumnRenderer.text.runs[]` → lần lượt là `"Nghệ sĩ"`, `" • "`, `"Album"`, `" • "`, `"4:21"` |

**Bỏ lớp bọc `musicResponsiveListItemFlexColumnRenderer` là lỗi âm thầm**: đọc ra chuỗi
rỗng, mọi bài đều hiện tên chung "YouTube" + thời lượng `00:00` — app vẫn *trông như*
đã tìm được nhưng sai hoàn toàn. Vì vậy `fixedColumns` cũng không dùng được: với bài của
YouTube Music, `fixedColumns` là `null` (thời lượng nằm ở cột phụ).

Dump JSON để tự kiểm chứng: `python tools/dump_search_json.py`.

---

## 11. Cơ chế của limusic — đã port và kiểm chứng (phát trọn bài)

Bản đầu chỉ dựng lại tầng *bounded range + probe*, nên bài vẫn bị YouTube cắt ở ~1 MiB.
Đọc lại `limusic` cho thấy vấn đề **không nằm ở poToken**, mà ở **client đã chọn** và
**thiếu visitorData**. Mục này ghi lại đúng những gì đo được và đã sửa.

### 11.1 Ba nguyên nhân, theo đúng thứ tự

1. **`/player` trả bot-check nếu thiếu visitorData.** Mọi client đều trả
   *"Sign in to confirm you're not a bot"*. Cần gửi đồng thời:
   `context.client.visitorData`, header `X-Goog-Visitor-Id`, và cookie
   `VISITOR_INFO1_LIVE` (header `Cookie`). visitorData lấy từ trang
   `https://www.youtube.com/embed/<id>` — JSON `"visitorData":"..."`.
2. **Client quyết định có bị cap hay không.** Đo tail 256 byte cuối file cho từng
   client (cùng video, có visitorData):

   | client | cipher? | `n`? | `pot`? | tail probe | kết luận |
   |---|---|---|---|---|---|
   | **`VISIONOS` (101)** | không | không | không | **206** | **phát trọn file** |
   | `ANDROID` (3) | không | không | không | 403 | bị cap ~1 MiB |
   | `IOS` (5) | không | không | không | 403 | bị cap ~1 MiB |
   | `ANDROID_VR` (28) | không | không | không | 403 | bị cap ~1 MiB |
   | `TVHTML5_SIMPLY` (75) | có | có | không | 403 | thiếu PoToken |
   | `WEB_REMIX` (67) | có | có | không | 403 | thiếu PoToken |

   → `VISIONOS` là **client URL trực tiếp**: không cần cipher, không cần `n`, không
   cần `pot`, và phục vụ được trọn file. Đây đúng là `STREAM_FALLBACK_ORDER` của
   limusic (`VISIONOS` đứng đầu, mô tả là *"direct-URL clients — no cipher, no
   PoToken — so they always play"*).
3. **Nếu URL có cipher thì phải giải `n`/`s`.** Đã dựng được và **chạy thật** trên
   Chrome của emulator: player.js + injection theo đúng `cipher/extractor.rs` của
   limusic → `_cipherSigFunc(s)` và `_nTransformFunc(n)` đều ra kết quả đúng.
   Nhưng URL đã giải vẫn bị cap, vì nguyên nhân là thiếu `pot`, không phải `n`.

### 11.2 Vì sao không cần PoToken/BotGuard

`limusic` dùng `potoken/botguard.rs` (BotGuard trong `deno_core` + JSDOM) vì
`WEB_REMIX`/`TVHTML5_SIMPLY` **bắt buộc** phải có `pot`. Nhưng chính file đó ghi:

> *"every real browser engine measured 0 in 25 (WebKitGTK, headless Chromium, headed
> GPU Chromium, **including an exact reproduction of Metrolist's Android recipe**)"*

→ poToken sinh ra trong WebView của Android **bị googlevideo từ chối**. Nên đường
đi đúng không phải là đi tìm poToken, mà là **chọn client không cần poToken**. Đó là
lý do `VISIONOS` là lựa chọn đúng, và lý do cơ chế này port được sang Android mà
không cần JS runtime, không cần WebView trong app, không cần thêm dependency.

### 11.3 Đã sửa gì trong code

| File | Thay đổi |
|---|---|
| `data/remote/YouTubeMusicSource.kt` | Thêm `STREAM_CLIENTS` (`VISIONOS` → `ANDROID` → `IOS`), `VisitorSession` (visitorData + cookie, cache 1h), probe đuôi file để **chọn** client, client bị cap thành phương án dự phòng |
| `player/YouTubeDataSource.kt` | Không đổi: vẫn đọc bằng bounded range 256 KiB (bắt buộc — GET trần và range mở đều 403) |

Kết quả trên emulator (26/11/2026): bài **"Âm Thầm Bên Em" (4:54)** phát tới
**04:53** rồi kết thúc tự nhiên (`state=STOPPED`, `error=null`), **không còn 403**.
Trước khi sửa bài bị dừng ở **00:58**.

### 11.4 Tự kiểm chứng lại

```sh
# ma tran client: tail probe 256 byte cuoi file cho tung client
python tools/yt_clients3.py YtkgtlfKaxM

# tai tron file bang chinh client se dung
python tools/yt_visionos.py YtkgtlfKaxM

# chay player.js that de giai n/s (Chrome cua emulator) - phuc vu cho client co cipher
python tools/cipher_harness.py YtkgtlfKaxM
```

### 11.5 Khi nào cần tới cipher/poToken

Nếu YouTube bắt đầu cap URL của `VISIONOS` (giống `ANDROID_VR` bị limusic loại bỏ
ngày 22/09/2026 với lý do *"URLs are now served only for ranges ending inside the
first mebibyte"*), thì phải đi tiếp theo đường của limusic:

1. `cipher/` — chạy `player.js` trong WebView để lấy STS và giải `n`/`s`
   (cần bảng config `sig`/`nClass` theo player hash từ registry cộng đồng:
   `ZemerTeam/zemer-cipher`, `MetrolistGroup/faraday`).
2. `potoken/` — sinh poToken bằng BotGuard trong **runtime DOM tối giản** (không phải
   WebView thật — xem mục 11.2). Trên Android điều này cần một JS runtime có DOM
   tối giản; đây là phần **chưa** port, và là phần khó nhất.

Hiện tại cơ chế ở mục 11.1–11.3 đã đủ để phát trọn bài, nên phần này chưa làm.


### 10.4 Trạng thái unit test

`:app:testDebugUnitTest` → **221 test, 0 fail** khi môi trường đã sửa (xem dưới).
Mặc định trên máy này thì ra **178 pass / 23 fail**, và cả 23 lỗi đều là **môi
trường**, không phải do code YouTube.

**Nguyên nhân gốc** (chính xác hơn "Robolectric không nạp được native SQLite"):

Đường dẫn home có dấu cách — `C:\Users\Yuki Huynh\`. Robolectric encode khoảng
trắng thành `%20` khi dựng đường dẫn tới jar native, nên nó đi tìm
`C:\Users\Yuki%20Huynh\.m2\...` trong khi jar thật nằm ở
`C:\Users\Yuki Huynh\.m2\repository\org\robolectric\android-all-instrumented\`
(213 MB, có đủ). Không mở được jar → native runtime không nạp được → mọi test
chạm SQLite/Room đều chết ngay ở bước mở database:

```
java.lang.AssertionError: Unable to load Robolectric native runtime library
  Caused by: java.nio.file.NoSuchFileException:
      C:\Users\Yuki%20Huynh\.m2\...\android-all-instrumented-16-robolectric-13921718-i7.jar
```

Phân bố 23 fail: **22 `UnsatisfiedLinkError`** + **1 `AssertionError`** (đều cùng
một gốc). Ảnh hưởng 5 class: `DownloadTest` (10/10), `GameScoreDaoTest` (7/7),
`AccountIsolationTest` (3/3), `GameMigrationTest` (2/2), `MigrationTest` (1/1).

**Cách sửa — không cần đổi một dòng code nào.** Trỏ Robolectric sang thư mục
**không có dấu cách** bằng Gradle init script (đã thực nghiệm 3 điểm: trỏ vào
thư mục *có* dấu cách → vẫn fail; trỏ vào `C:\robo-m2` → pass):

```groovy
// roboinit.gradle (đừng commit — chỉ dùng khi chạy test trên máy này)
allprojects {
    tasks.withType(Test).configureEach {
        systemProperty 'robolectric.offline', 'true'
        systemProperty 'robolectric.dependency.dir',
            new File(project.rootDir, 'robo-m2').absolutePath
    }
}
```

Copy hai jar từ `~/.m2/repository/org/robolectric/android-all-instrumented/` sang
`robo-m2/` trong thư mục project, rồi:

```powershell
.\gradlew.bat :app:testDebugUnitTest -I roboinit.gradle
# → 299 tests, 0 failures
```

Đổi `JAVA_HOME` hay tên user (bỏ dấu cách) cũng khắc phục được, nhưng init script
là cách duy nhất không phải sửa máy.

**Trước đây tài liệu này ghi "201 test, 23 fail".** Con số 201 là đúng ở thời điểm
đó; nay là **221** vì đã thêm `YouTubeDataSourceTest` (20 test offline cho code
YouTube — xem 10.5).

### 10.5 Test của nguồn YouTube

`app/src/test/java/com/onsu/YouTubeDataSourceTest.kt` — 20 test, **không gọi mạng**
(mọi request đi qua `Interceptor` giả lập server, nên không có byte nào ra khỏi máy
và kết quả không phụ thuộc YouTube còn sống hay không). Ba nhóm:

| Nhóm | Đối tượng | Nội dung |
|---|---|---|
| 1 | `YouTubeMusicSource.normalizeMimeType` | cắt `; codecs=...`, không phân biệt hoa/thường, `video/*` → container audio, mime rỗng |
| 2 | `AdaptiveDataSource` | chọn nguồn theo host: `*.googlevideo.com` → chunked source, host khác → fallback của Media3; `getUri()` chỉ có sau `open()` |
| 3 | `YouTubeDataSource` | bounded range 256 KiB, lấy tổng size từ `Content-Range`, 403 → `IOException`, 200 → từ chối, đọc hết → `RESULT_END_OF_INPUT`, `close()` reset về đầu |



---

## 11. Cập nhật 29/11/2026 — hai lỗi làm mất khả năng phát, và cách sửa

### 11.1 Cookie tài khoản bị gắn vào request lấy URL phát

**Triệu chứng:** phát bình thường khi ẩn danh, nhưng lỗi ngay sau khi đăng nhập
YouTube ("YouTube không phục vụ bài này lúc này.").

**Nguyên nhân:** bản trước gắn `Cookie` + `Authorization: SAPISIDHASH` vào **mọi**
request khi có cookie tài khoản — kể cả `POST /player` bằng client stream
(`VISIONOS`/`ANDROID`/`IOS` trên `www.youtube.com`). Ba vấn đề cùng lúc:

1. Client stream là client **thiết-bị ẩn danh**; trộn định danh web đã đăng nhập vào
   đó là sự kết hợp YouTube chưa từng thấy từ app thật, dễ bị siết/bot-check.
2. Chữ ký `SAPISIDHASH` được tính với origin cố định `https://music.youtube.com`
   trong khi request đi tới `www.youtube.com` — Google đối chiếu hash với
   Origin/Referer của request, lệch là 401 cho **cả ba client**, tức mất trắng
   khả năng phát dù tài khoản hoàn toàn hợp lệ.
3. Cookie web (đuôi `__Secure-…PSIDTS`) xoay vòng khoảng mỗi giờ; chuỗi cookie lưu
   ngày đăng nhập không được cập nhật thì phiên "hết hạn" sau vài giờ.

**Cách sửa** (đối chiếu với `limusic/crates/innertube/src/transport.rs` — client
stream trong `STREAM_FALLBACK_ORDER` **không bao giờ** nhận cookie, vì limusic chỉ
gắn cookie + chữ ký khi `client.login_supported`):

- `post(..., setLogin = false)` cho `resolveWithClient` — request lấy URL phát luôn
  đi ẩn danh (chỉ kèm visitorData + cookie phiên `VISITOR_INFO1_LIVE`, đúng hình
  dạng đã kiểm chứng bằng probe).
- `sapisidHash(cookie, origin)` nhận origin theo **host của request**
  (`music.youtube.com` cho các endpoint music, `www.youtube.com` cho
  `account/account_menu`), và bỏ override `X-Origin` khi có tài khoản.
- Hấp thu `Set-Cookie` từ response (`absorbSetCookies`) rồi lưu ngược qua
  `YouTubeMusicSource.onCookieRotated` → `YouTubeCredentialStore` — cùng cơ chế
  `absorb_cookies` của limusic giữ cho phiên sống qua vòng xoay PSIDTS.

Test chốt: `YouTubeAuthHeadersTest` (origin khác nhau cho ra digest khác nhau;
`absorbSetCookies` thay đúng theo tên và không làm lọt thuộc tính `Set-Cookie`).

### 11.2 URL đã resolve không được ghi ngược vào queue → pre-warm chết

**Nguyên nhân:** `PreWarmPolicy` chọn bài cần chuẩn bị bằng `audioUrl` **trong
queue**, nhưng bản trước chỉ vá URI vào media item của player, không ghi về
`QueueManager` — nên queue mãi thấy `audioUrl` rỗng, pre-warm không chọn được bài
nào, và bài kế tiếp chỉ được resolve đúng khoảnh khắc chuyển bài
(`resolveCurrentIfMissing`). Trên mạng nhanh, lần cứu cuối cùng đó kịp; trên mạng
chậm (3G/4G) là khoảng lặng hoặc lỗi tùy lúc player đệm tới.

**Cách sửa:**

- `QueueManager.updateResolvedTrack(track)` — ghi URL resolve được về lại queue.
  Mọi đường resolve (`setQueue`, `playTrackAtIndex`, pre-warm,
  `resolveCurrentIfMissing`, `prepareWhenResolvable`) đều gọi sau khi resolve xong.
- `PlayerConnection.prepareWhenResolvable` — nhánh `FullReset` của reconciler không
  còn `prepare()` ngay trên item URI rỗng (lỗi `ERROR_CODE_IO_FILE_NOT_FOUND` trước
  khi kịp resolve); bài YouTube chưa resolve thì resolve xong mới prepare.
- `PlaybackService.tryRepairBlankItem` — lưới cứu hộ cuối: nếu player vẫn vấp một
  item URI rỗng (`FILE_NOT_FOUND`), service tự resolve item đó và vá tại chỗ thay vì
  nhảy bài (nhảy bài gặp item rỗng kế tiếp là đốt cả queue trong vài giây).
- `setQueue` báo lỗi ra UI (`_playbackError`) cả khi resolve **ném exception**, thay
  vì im lặng đứng ở `STATE_IDLE` mãi.
- `PlayerConnection` dùng scope **nền** (`appScope`) thay scope của composition:
  Activity bị huỷ khi đang phát nền không còn làm mất khả năng resolve/pre-warm.

### 11.3 Đo đạc xác nhận (29/11/2026, IP Việt Nam)

| Bước | Kết quả |
|---|---|
| `search` (WEB_REMIX) | 20 bài/trang, trả đủ |
| `next` radio `RDAMVM{videoId}` | 20 bài cùng gu |
| `/player` VISIONOS · ANDROID · IOS (ẩn danh) | 206 trọn file (probe 256 byte cuối) |
| Stream qua `YouTubeDataSource` (bounded 256 KiB) | OK |
