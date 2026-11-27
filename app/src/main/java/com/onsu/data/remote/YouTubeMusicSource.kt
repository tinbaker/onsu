package com.onsu.data.remote

import android.util.Log
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Nguồn nhạc YouTube, dựng trên InnerTube — API nội bộ mà app YouTube dùng.
 *
 * YouTube không có API phát nhạc công khai: Data API v3 chỉ trả metadata, còn
 * URL audio thật chỉ nằm trong response của `/youtubei/v1/player`. Hai chi tiết
 * đã kiểm chứng từ IP Việt Nam quyết định toàn bộ cách làm ở đây:
 *
 * 1. **Client quyết định hình dáng response.** `/player` trả *"Sign in to
 *    confirm you're not a bot"* nếu thiếu **visitorData**. Có nó rồi thì:
 *    **tìm kiếm** dùng `WEB_REMIX` (id 67) — chỉ client này trả
 *    `musicCardShelfRenderer` với tên/nghệ sĩ — còn **lấy URL phát** dùng
 *    `VISIONOS` (id 101), client trả **URL trực tiếp** (không cipher, không
 *    poToken) nên phục vụ được trọn file.
 *
 * 2. **Có client thì URL vẫn có thể bị giới hạn ~1 MiB.** `ANDROID` (3) và `IOS`
 *    (5) đều bị cap 1 MiB; `VISIONOS` thì không. Vì vậy [resolveStream] duyệt một
 *    chuỗi client và **kiểm chứng** từng URL bằng probe 256 byte cuối file
 *    ([isStreamCapped], cùng cách `limusic` làm trong `orchestrator.rs`).
 *
 * 3. **Mọi request byte đều là bounded range** — GET trần và `Range: bytes=X-`
 *    (range mở) đều bị googlevideo từ chối bằng 403.
 *
 * Chi tiết đo đạc và cách đối chiếu với `limusic`: `docs/HUONG-DAN-YOUTUBE.md`.
 */
object YouTubeMusicSource {

    private const val TAG = "YouTubeMusicSource"

    /**
     * User-Agent trình duyệt.
     *
     * googlevideo từ chối request không mang UA của trình duyệt, và UA của app
     * ("OnsuMusic/1.0") sẽ bị chặn — nên dùng UA thật.
     */
    const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** Client `ANDROID`: nguồn metadata (tìm kiếm / album / playlist). */
    private const val SEARCH_CLIENT_ID = 67
    private const val SEARCH_CLIENT_VERSION = "1.20240709.01.00"

    /**
     * Bộ lọc "chỉ bài hát" của YouTube.
     *
     * Đây là chuỗi base64 **opaque** — copy nguyên văn, đừng tự sinh: giá trị đổi
     * theo phiên bản client và tự sinh ra sẽ bị YouTube bỏ qua.
     */
    private const val FILTER_SONG = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"

    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * Cookie + visitorData của phiên.
     *
     * Không có phần này thì mọi client đều bị *"Sign in to confirm you're not a bot"*
     * — kể cả `VISIONOS`. Đây là mảnh ghép quan trọng nhất: **visitorData** đi
     * trong `context.client.visitorData`, header `X-Goog-Visitor-Id`, và cookie
     * `VISITOR_INFO1_LIVE` đi kèm header `Cookie`.
     */
    private data class VisitorSession(
        val visitorData: String,
        val cookieHeader: String,
        val fetchedAtMs: Long
    )

    private val sessionLock = Mutex()
    private var visitorSession: VisitorSession? = null

    /** Cookie jar tự thu cookie trong lúc warm-up phiên. */
    private class SessionCookieJar : CookieJar {
        private val store = mutableListOf<Cookie>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(store) {
                store.removeAll { old -> cookies.any { it.name == old.name && it.domain == old.domain } }
                store.addAll(cookies)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(store) { store.toList() }

        fun header(): String = synchronized(store) {
            store.joinToString("; ") { it.name + "=" + it.value }
        }
    }

    /**
     * Một identity của YouTube, dùng để lấy URL phát.
     *
     * @param directUrl `true` = URL trả về không cần giải cipher / không có tham số
     *   `n`, tức phục vụ được trọn file. `false` = URL có `signatureCipher`.
     */
    private data class StreamClient(
        val key: String,
        val clientName: String,
        val clientVersion: String,
        val clientId: Int,
        val userAgent: String,
        val directUrl: Boolean,
        val extra: Map<String, String> = emptyMap()
    )

    /**
     * Chuỗi client để lấy URL phát — cùng logic với `limusic`
     * (`STREAM_FALLBACK_ORDER`): thử client **URL trực tiếp** trước, vì nó không
     * cần cipher/PoToken nên luôn phát được; client có cipher đứng sau làm dự phòng.
     *
     * Đo từ IP Việt Nam (26/11/2026), cùng video:
     *
     * | client | tail probe (256 byte cuối) | kết luận |
     * |---|---|---|
     * | `VISIONOS` (101) | **206** | **phát trọn file** |
     * | `ANDROID` (3) | 403 | bị cap ~1 MiB |
     * | `IOS` (5) | 403 | bị cap ~1 MiB |
     * | `WEB_REMIX` (67) | 403 | URL có cipher + thiếu `pot` |
     *
     * Nếu không gửi visitorData + cookie thì `VISIONOS` cũng bị bot-check.
     */
    private val STREAM_CLIENTS = listOf(
        StreamClient(
            key = "VISIONOS",
            clientName = "VISIONOS",
            clientVersion = "0.1",
            clientId = 101,
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Version/18.0 Safari/605.1.15",
            directUrl = true,
            extra = mapOf(
                "osName" to "visionOS",
                "osVersion" to "1.3.21O771",
                "deviceMake" to "Apple",
                "deviceModel" to "RealityDevice14,1",
                "friendlyName" to "visionOS"
            )
        ),
        StreamClient(
            key = "ANDROID",
            clientName = "ANDROID",
            clientVersion = "20.10.38",
            clientId = 3,
            userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14; en_US) gzip",
            directUrl = true,
            extra = mapOf(
                "osName" to "Android",
                "osVersion" to "14",
                "androidSdkVersion" to "34"
            )
        ),
        StreamClient(
            key = "IOS",
            clientName = "IOS",
            clientVersion = "20.10.4",
            clientId = 5,
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_2 like Mac OS X;)",
            directUrl = true,
            extra = mapOf(
                "osName" to "iOS",
                "osVersion" to "18.2.22C152",
                "deviceMake" to "Apple",
                "deviceModel" to "iPhone16,2"
            )
        )
    )

    /** Một luồng audio đã resolve, kèm thời điểm hết hạn. */
    data class YouTubeStream(
        val url: String,
        val mimeType: String,
        val sizeBytes: Long,
        val durationMs: Long,
        val expiresInSeconds: Long,
        val clientKey: String = "",
        /**
         * URL chỉ phục vụ ~1 MiB đầu file (đã dò bằng tail probe lúc resolve).
         *
         * Giữ lại kết quả phép dò để tầng phát không phải dò lại lần nữa — mỗi
         * lần dò là một request, và bấm phát thì không nên tốn thêm round trip.
         */
        val capped: Boolean = false
    )

    private data class CachedStream(
        val stream: YouTubeStream,
        val expiresAtMs: Long
    )

    /**
     * Cache URL đã resolve.
     *
     * URL sống khoảng 6 giờ (`expiresInSeconds`), nên phải cache kèm thời điểm
     * hết hạn và resolve lại khi hết — lưu URL vào DB rồi phát hôm sau là 403.
     */
    private val streamCache = java.util.concurrent.ConcurrentHashMap<String, CachedStream>()

    // ---- Tìm kiếm ----

    /**
     * Tìm bài hát trên YouTube Music.
     *
     * Kết quả **chưa có URL phát** (`audioUrl` rỗng): URL đó chỉ lấy được từ
     * `/player`, và mỗi lần gọi là một round trip. Vì vậy việc resolve được
     * làm lúc phát ([com.onsu.data.repository.MusicRepository.prepareForPlayback]).
     */
    suspend fun search(query: String, limit: Int = 12): List<Track> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()

        val body = JSONObject()
            .put("context", context(clientRemix()))
            .put("query", query)
            .put("params", FILTER_SONG)

        val root = post("music.youtube.com", "search", body, SEARCH_CLIENT_ID, SEARCH_CLIENT_VERSION, USER_AGENT)

        val found = mutableListOf<Track>()

        val tabs = root.optJSONObject("contents")
            ?.optJSONObject("tabbedSearchResultsRenderer")
            ?.optJSONArray("tabs")
            ?: return@withContext found

        for (tabIndex in 0 until tabs.length()) {
            val sections = tabs.optJSONObject(tabIndex)
                ?.optJSONObject("tabRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents")
                ?: continue

            for (sectionIndex in 0 until sections.length()) {
                val section = sections.optJSONObject(sectionIndex) ?: continue
                // Bài hát nằm ở "musicCardShelfRenderer"; "musicShelfRenderer" là
                // shelf dạng danh sách. Duyệt cả hai để không phụ thuộc bố cục.
                for (shelfKey in listOf("musicShelfRenderer", "musicCardShelfRenderer")) {
                    val items = section.optJSONObject(shelfKey)?.optJSONArray("contents") ?: continue
                    for (itemIndex in 0 until items.length()) {
                        val row = items.optJSONObject(itemIndex)
                            ?.optJSONObject("musicResponsiveListItemRenderer")
                            ?: continue

                        // videoId nằm trong overlay, KHÔNG phải navigationEndpoint
                        // (field đó null với bài của YouTube Music).
                        val videoId = row.optJSONObject("overlay")
                            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                            ?.optJSONObject("content")
                            ?.optJSONObject("musicPlayButtonRenderer")
                            ?.optJSONObject("playNavigationEndpoint")
                            ?.optJSONObject("watchEndpoint")
                            ?.optString("videoId")
                            .orEmpty()
                        if (videoId.isBlank()) continue

                        // Cột flex của YouTube Music: mỗi cột bọc trong
                        // "musicResponsiveListItemFlexColumnRenderer", và text nằm ở
                        // "text.runs[]". Cột 0 = tên bài; cột 1 = "Nghệ sĩ • Album • 4:21".
                        val flex = row.optJSONArray("flexColumns")
                        val title = flex?.optJSONObject(0)?.flexRuns()
                            ?.optJSONObject(0)
                            ?.optString("text")
                            .orEmpty()

                        val subtitleParts = flex?.optJSONObject(1)?.flexRuns()
                            ?.runTexts()
                            ?.filter { it.isNotBlank() && it != BULLET }
                            .orEmpty()
                        val artist = subtitleParts.getOrNull(0).orEmpty()
                        val album = subtitleParts.getOrNull(1).orEmpty()
                        val duration = subtitleParts.lastOrNull { DURATION_PATTERN.matches(it) }.orEmpty()

                        found.add(
                            Track(
                                id = "yt_" + videoId,
                                title = title.ifBlank { "YouTube" },
                                artist = artist.ifBlank { "YouTube" },
                                album = album.ifBlank { "YouTube Music" },
                                artworkUrl = "https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg",
                                durationMs = parseDurationMs(duration),
                                genre = "YouTube",
                                source = TrackSource.YOUTUBE,
                                sourceId = videoId,
                                audioUrl = "",
                                tags = listOf("youtube")
                            )
                        )
                        if (found.size >= limit) return@withContext found
                    }
                }
            }
        }
        found
    }

    // ---- Lấy URL phát ----

    /**
     * Lấy URL audio cho một videoId.
     *
     * Duyệt [STREAM_CLIENTS] và **kiểm chứng** từng URL bằng probe 256 byte cuối
     * (giống `validate_stream` của limusic): chỉ URL phục vụ được tới cuối file
     * mới được chọn. Client bị cap vẫn được giữ lại làm phương án dự phòng, vì
     * nghe được 1 phút còn hơn không nghe được gì.
     */
    suspend fun resolveStream(videoId: String): YouTubeStream? = withContext(Dispatchers.IO) {
        resolveStream(videoId, allowCache = true)
    }

    /**
     * Như [resolveStream] nhưng bỏ qua cache — dùng khi URL đã cache bị 403 giữa
     * chừng (URL hết hạn sớm hơn `expiresInSeconds`, hoặc YouTube vừa siết policy).
     *
     * Chỉ được gọi **một lần** cho mỗi lần phát: gọi lặp lại vô hạn sẽ biến một
     * bài không phát được thành một vòng lặp request.
     */
    suspend fun refreshStream(videoId: String): YouTubeStream? = withContext(Dispatchers.IO) {
        streamCache.remove(videoId)
        resolveStream(videoId, allowCache = false)
    }

    private suspend fun resolveStream(videoId: String, allowCache: Boolean): YouTubeStream? {
        if (videoId.isBlank()) return null

        if (allowCache) {
            val cached = streamCache[videoId]
            if (cached != null && cached.expiresAtMs > System.currentTimeMillis() + RESOLVE_SKEW_MS) {
                return cached.stream
            }
        }

        val session = visitorSession()
        var fallback: YouTubeStream? = null

        for (client in STREAM_CLIENTS) {
            val candidate = resolveWithClient(videoId, client, session) ?: continue
            if (!candidate.capped) {
                streamCache[videoId] = CachedStream(
                    candidate.stream,
                    System.currentTimeMillis() + candidate.stream.expiresInSeconds * 1000L
                )
                return candidate.stream
            }
            if (fallback == null) {
                fallback = candidate.stream
                Log.w(TAG, client.key + " bị cap ~1MiB, thử client tiếp theo")
            }
        }

        fallback?.also {
            streamCache[videoId] = CachedStream(
                it,
                System.currentTimeMillis() + it.expiresInSeconds * 1000L
            )
        }
        return fallback
    }

    private class ClientCandidate(val stream: YouTubeStream, val capped: Boolean)

    /** Gọi `/player` bằng một client cụ thể rồi dò xem URL có bị cap không. */
    private suspend fun resolveWithClient(
        videoId: String,
        client: StreamClient,
        session: VisitorSession
    ): ClientCandidate? = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("context", context(clientContext(client, session)))
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)

        val root = post(
            "www.youtube.com",
            "player",
            body,
            client.clientId,
            client.clientVersion,
            client.userAgent,
            session
        )

        val status = root.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
        if (status != "OK") {
            val reason = root.optJSONObject("playabilityStatus")?.optString("reason").orEmpty()
            Log.w(TAG, client.key + " /player -> " + status + " " + reason)
            return@withContext null
        }

        val streaming = root.optJSONObject("streamingData")
        val formats = streaming?.optJSONArray("adaptiveFormats")

        var best: JSONObject? = null
        var bestScore = -1L
        if (formats != null) {
            for (i in 0 until formats.length()) {
                val format = formats.optJSONObject(i) ?: continue
                if (!format.optString("mimeType").startsWith("audio/")) continue
                val url = format.optString("url")
                if (url.isBlank()) continue

                // Xếp hạng theo thuộc tính, KHÔNG hardcode itag (itag đổi theo thời
                // gian) và KHÔNG so sánh chuỗi chất lượng theo alphabet — "ULTRALOW"
                // > "MEDIUM" theo chuỗi, nên sẽ chọn nhầm bản tệ nhất.
                val score = qualityRank(format.optString("audioQuality")) * QUALITY_STEP +
                    format.optInt("audioChannels", 2) * CHANNEL_STEP +
                    format.optLong("bitrate", 0L)
                if (score > bestScore) {
                    bestScore = score
                    best = format
                }
            }
        }

        val chosen = best ?: return@withContext null
        val expires = streaming?.optString("expiresInSeconds")?.toLongOrNull() ?: DEFAULT_EXPIRY_SECONDS
        val sizeBytes = chosen.optString("contentLength").toLongOrNull() ?: 0L
        val capped = isStreamCapped(chosen.optString("url"), sizeBytes)
        val stream = YouTubeStream(
            url = chosen.optString("url"),
            mimeType = chosen.optString("mimeType"),
            sizeBytes = sizeBytes,
            durationMs = chosen.optString("approxDurationMs").toLongOrNull() ?: 0L,
            expiresInSeconds = expires,
            clientKey = client.key,
            capped = capped
        )

        ClientCandidate(stream, capped)
    }

    /**
     * URL này có bị googlevideo giới hạn ~1 MiB đầu file không?
     *
     * Dò bằng **256 byte cuối cùng** của file, không dò đầu file: URL bị cắt vẫn
     * trả 206 cho một range ở đầu, chỉ range kết thúc sau mốc 1 MiB mới trả 403.
     * Đây cũng là cách `limusic` dò trong `orchestrator.rs` (`validate_stream`).
     */
    suspend fun isStreamCapped(url: String, sizeBytes: Long): Boolean = withContext(Dispatchers.IO) {
        if (url.isBlank() || sizeBytes <= 0L) return@withContext false

        val end = sizeBytes - 1
        val start = (sizeBytes - TAIL_PROBE_BYTES).coerceAtLeast(0L)
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=" + start + "-" + end)
            .header("Accept-Encoding", "identity")
            .header("User-Agent", USER_AGENT)
            .header("Referer", "https://www.youtube.com/")
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                // 2xx nghĩa là URL phục vụ được tới cuối file -> không bị cắt.
                !response.isSuccessful
            }
        } catch (error: Exception) {
            // Không dò được thì không kết luận là bị cắt: để player tự báo lỗi.
            Log.w(TAG, "tail probe failed: " + error.message)
            false
        }
    }

    /** MIME rút gọn để Media3 nhận container ngay, không phải đoán. */
    fun normalizeMimeType(mimeType: String): String = when {
        mimeType.contains("webm", ignoreCase = true) -> "audio/webm"
        mimeType.contains("mp4", ignoreCase = true) -> "audio/mp4"
        else -> mimeType.substringBefore(';').trim()
    }

    // ---- Nội bộ ----

    /**
     * Lấy cookie + visitorData của phiên.
     *
     * Không có nó thì YouTube trả *"Sign in to confirm you're not a bot"* cho mọi
     * client. Lấy từ trang `/embed/<id>` (JSON `"visitorData":"..."`) và cookie
     * `VISITOR_INFO1_LIVE`.
     */
    private suspend fun visitorSession(): VisitorSession = sessionLock.withLock {
        val cached = visitorSession
        if (cached != null) {
            val age = System.currentTimeMillis() - cached.fetchedAtMs
            // Phiên rỗng thì chỉ giữ một chút, để thử lại sớm; phiên đầy đủ giữ lâu.
            val ttl = if (cached.visitorData.isBlank()) SHORT_SESSION_TTL_MS else SESSION_TTL_MS
            if (age < ttl) return@withLock cached
        }

        val jar = SessionCookieJar()
        val client = OkHttpClient.Builder()
            .cookieJar(jar)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        var visitorData = ""
        try {
            val warm = Request.Builder()
                .url("https://www.youtube.com/")
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(warm).execute().use { it.body?.string() }

            val embed = Request.Builder()
                .url("https://www.youtube.com/embed/dQw4w9WgXcQ")
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(embed).execute().use { response ->
                val html = response.body?.string().orEmpty()
                val match = VISITOR_DATA_PATTERN.find(html)
                if (match != null) visitorData = match.groupValues[1]
            }
        } catch (error: Exception) {
            Log.w(TAG, "warm-up phiên thất bại: " + error.message)
        }

        val session = VisitorSession(
            visitorData = visitorData,
            cookieHeader = jar.header(),
            fetchedAtMs = System.currentTimeMillis()
        )
        visitorSession = session
        Log.i(TAG, "visitorData=" + visitorData.take(12) + "… cookie len=" + session.cookieHeader.length)
        session
    }

    private fun clientContext(client: StreamClient, session: VisitorSession): JSONObject {
        val json = JSONObject()
            .put("clientName", client.clientName)
            .put("clientVersion", client.clientVersion)
            .put("gl", "US")
            .put("hl", "en")
            .put("userAgent", client.userAgent)
        client.extra.forEach { (key, value) -> json.put(key, value) }
        if (session.visitorData.isNotBlank()) json.put("visitorData", session.visitorData)
        return json
    }

    private fun clientRemix(): JSONObject = JSONObject()
        .put("clientName", "WEB_REMIX")
        .put("clientVersion", SEARCH_CLIENT_VERSION)
        .put("gl", "US")
        .put("hl", "en")

    private fun context(client: JSONObject): JSONObject = JSONObject()
        .put("client", client)
        .put(
            "request",
            JSONObject()
                .put("internalExperimentFlags", JSONArray())
                .put("useSsl", true)
        )
        .put("user", JSONObject().put("lockedSafetyMode", false))

    private fun post(
        host: String,
        path: String,
        body: JSONObject,
        clientId: Int,
        clientVersion: String,
        userAgent: String,
        session: VisitorSession? = null
    ): JSONObject {
        val builder = Request.Builder()
            .url("https://" + host + "/youtubei/v1/" + path + "?prettyPrint=false")
            .header("Content-Type", "application/json")
            .header("User-Agent", userAgent)
            .header("x-youtube-client-name", clientId.toString())
            .header("x-youtube-client-version", clientVersion)
            .header("x-origin", "https://" + host)
            .header("referer", "https://" + host + "/")
            .header("origin", "https://" + host)
            .header("X-Youtube-Bootstrap-Logged-In", "false")
            .header("X-Goog-AuthUser", "0")
            .header("Accept-Language", "en-US,en;q=0.9")
            .post(body.toString().toRequestBody(JSON_TYPE))

        if (session != null) {
            if (session.visitorData.isNotBlank()) {
                builder.header("X-Goog-Visitor-Id", session.visitorData)
            }
            if (session.cookieHeader.isNotBlank()) {
                builder.header("Cookie", session.cookieHeader)
            }
        }

        return try {
            httpClient.newCall(builder.build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Log.w(TAG, "POST " + path + " -> HTTP " + response.code)
                    JSONObject()
                } else {
                    try {
                        JSONObject(text)
                    } catch (error: Exception) {
                        Log.w(TAG, "POST " + path + " -> malformed JSON: " + error.message)
                        JSONObject()
                    }
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "POST " + path + " failed: " + error.message)
            JSONObject()
        }
    }

    private fun qualityRank(quality: String): Long = when (quality) {
        "AUDIO_QUALITY_HIGH" -> 3L
        "AUDIO_QUALITY_MEDIUM" -> 2L
        "AUDIO_QUALITY_LOW" -> 1L
        else -> 0L
    }

    /** "3:45" -> 225000; "1:02:03" -> 3723000. */
    private fun parseDurationMs(text: String): Long {
        if (text.isBlank()) return 0L
        var total = 0L
        for (part in text.split(':')) {
            val value = part.trim().toLongOrNull() ?: return 0L
            total = total * 60 + value
        }
        return total * 1000L
    }

    /**
     * Các "run" của một cột flex: `musicResponsiveListItemFlexColumnRenderer.text.runs[]`.
     *
     * Bỏ lớp bọc `musicResponsiveListItemFlexColumnRenderer` là lỗi dễ mắc:
     * không bỏ thì đọc ra chuỗi rỗng, và mọi bài đều hiện tên chung "YouTube".
     */
    private fun JSONObject.flexRuns(): JSONArray =
        optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.optJSONArray("runs")
            ?: JSONArray()

    /** Text của từng run, bỏ run rỗng. */
    private fun JSONArray.runTexts(): List<String> {
        val out = mutableListOf<String>()
        for (i in 0 until length()) {
            val text = optJSONObject(i)?.optString("text").orEmpty()
            if (text.isNotBlank()) out.add(text)
        }
        return out
    }

    /** Dấu phân cách giữa nghệ sĩ / album / thời lượng trong cột phụ. */
    private const val BULLET = " • "

    /** Thời lượng dạng "m:ss" hoặc "h:mm:ss". */
    private val DURATION_PATTERN = Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$")

    /** visitorData nằm trong JSON của trang embed. */
    private val VISITOR_DATA_PATTERN = Regex("\"visitorData\":\"([^\"]+)\"")

    private const val QUALITY_STEP = 10_000_000L
    private const val CHANNEL_STEP = 100_000L
    private const val RESOLVE_SKEW_MS = 30_000L
    private const val DEFAULT_EXPIRY_SECONDS = 21_540L
    private const val TAIL_PROBE_BYTES = 256L
    private const val SESSION_TTL_MS = 60L * 60L * 1000L
    private const val SHORT_SESSION_TTL_MS = 60L * 1000L
}
