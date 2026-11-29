package com.onsu.data.remote

import android.util.Log
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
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
import java.security.MessageDigest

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
     * Client `WEB`: chỉ dùng cho các endpoint thuộc tài khoản.
     *
     * `account/account_menu` là endpoint của YouTube chính, không phải của YouTube
     * Music; gọi bằng client WEB_REMIX trả về `{}` vì endpoint không tồn tại trên
     * host `music.youtube.com`.
     */
    private const val WEB_CLIENT_ID = 1
    private const val WEB_CLIENT_VERSION = "2.20240709.01.00"

    /**
     * Bộ lọc "chỉ bài hát" của YouTube.
     *
     * Đây là chuỗi base64 **opaque** — copy nguyên văn, đừng tự sinh: giá trị đổi
     * theo phiên bản client và tự sinh ra sẽ bị YouTube bỏ qua.
     */
    private const val FILTER_SONG = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"

    /**
     * Bộ lọc "video" — cover, live set, bản remix không phát hành chính thức.
     *
     * `FILTER_SONG` **không thể** trả về những bản này (chúng không phải track của
     * YouTube Music), nên nếu chỉ có một bộ lọc thì người dùng mất hẳn một nửa kho nhạc.
     * Token đã đối chiếu với limusic (`endpoints.rs:31`) và tự kiểm chứng: 20/20 dòng
     * trả về đều có `videoId` → phát được.
     */
    private const val FILTER_VIDEO = "EgWKAQIQAWoKEAkQChAFEAMQBA=="

    /**
     * Album và nghệ sĩ: **không dùng làm bộ lọc kết quả**.
     *
     * Đo thật cho thấy dòng album/artist không mang `videoId` (0/19 và 0/3) — chúng chỉ
     * có `browseId` (`MPREb_…` / `UC…`) để mở trang chi tiết. Hiển thị chúng trong danh
     * sách bài hát sẽ tạo ra những dòng bấm vào không phát được gì. Muốn có thì phải
     * làm thêm màn hình album — việc của giai đoạn sau, không phải của ô search.
     */
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    /**
     * Loại kết quả tìm kiếm.
     *
     * Chỉ có hai loại vì đây là **hai loại duy nhất phát được**: mỗi dòng kết quả phải
     * mang `videoId` thì mới đưa vào [com.onsu.scoring.QueueManager] được. Album và
     * nghệ sĩ trả về `browseId` chứ không phải `videoId`, nên chúng thuộc về một màn
     * hình chi tiết riêng — thêm vào đây sẽ chỉ tạo ra những dòng bấm không có gì xảy ra.
     */
    enum class SearchFilter(val params: String) {
        /** Track chính thức trên YouTube Music. */
        SONG(FILTER_SONG),

        /** Video tải lên: cover, live, remix — `FILTER_SONG` không trả về được. */
        VIDEO(FILTER_VIDEO)
    }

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
    // `@Volatile`: write ở `setAuthCookie` (luồng UI, không giữ sessionLock) và write
    // ở `visitorSession()` (luồng IO, giữ lock) — không có happens-before giữa hai
    // luồng nếu thiếu volatile, luồng IO có thể dùng lại phiên ẩn danh cũ sau khi
    // người dùng vừa đăng nhập/đăng xuất, đúng hỗn hợp visitorData-cũ + cookie-mới
    // khiến YouTube trả "confirm you're not a bot".
    @Volatile
    private var visitorSession: VisitorSession? = null

    /**
     * Cookie tài khoản, khi người dùng đã "Kết nối YouTube".
     *
     * Không có cookie thì mọi thứ vẫn chạy — chỉ là gợi ý không được cá nhân hoá và
     * luồng phát là của phiên ẩn danh. Có cookie thì request mang thêm header
     * `Authorization: SAPISIDHASH …` (xem [sapisidHash]) để YouTube nhận ra tài khoản.
     *
     * `@Volatile` vì nó được ghi từ luồng UI (sau khi đăng nhập) và đọc từ luồng IO
     * của OkHttp.
     */
    @Volatile
    private var authCookie: String? = null

    /**
     * Khoá cho việc ghi `authCookie` khi hấp thu cookie xoay vòng: post() chạy trên
     * nhiều luồng IO song song, hai request cùng trả `Set-Cookie` trong một nhịp thì
     * cập nhật sau phải thắng (ghép trên chuỗi mới nhất), không được ghi đè lẫn nhau.
     */
    private val cookieLock = Any()

    /**
     * Nơi lưu cookie đã xoay vòng, do MainActivity gắn (`YouTubeCredentialStore`).
     *
     * `null` thì cookie xoay vòng chỉ sống trong RAM của phiên — vẫn đủ để phiên không
     * gãy giữa chừng, chỉ là lần mở app sau phải đăng nhập lại.
     */
    @Volatile
    var onCookieRotated: ((String) -> Unit)? = null

    /**
     * Gắn (hoặc gỡ, nếu `null`) cookie tài khoản cho mọi request sau đó.
     *
     * Gọi kèm việc xoá cache phiên người xem: `visitorData` cũ thuộc về phiên ẩn danh,
     * và trộn một visitorData ẩn danh với cookie tài khoản sẽ khiến YouTube trả về
     * "Sign in to confirm you're not a bot".
     */
    fun setAuthCookie(cookie: String?) {
        authCookie = cookie?.takeIf { it.isNotBlank() }
        visitorSession = null
    }

    fun hasAuthCookie(): Boolean = authCookie != null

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
        val capped: Boolean = false,
        /** Luồng là HLS manifest (đường cứu khi progressive bị googlevideo cắt). */
        val hls: Boolean = false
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

    /**
     * Chèn một URL vào cache, giữ cho map không phình vô hạn.
     *
     * Mỗi bài được resolve thêm một entry (bài tải về thêm entry `videoId|audio/mp4`
     * nữa) và entry hết hạn chỉ bị dọn khi ngẫu nhiên được đọc tới — một phiên dài
     * duyệt hàng trăm bài sẽ tích tụ. Đủ 64 entry: dọn đám hết hạn trước; vẫn đầy
     * thì xoá sạch. Mất cache chỉ có nghĩa là resolve lại (~1 request), không phải
     * mất dữ liệu.
     */
    private fun rememberStream(cacheKey: String, stream: YouTubeStream, expiresAtMs: Long) {
        if (streamCache.size >= STREAM_CACHE_MAX) {
            val now = System.currentTimeMillis()
            streamCache.entries.removeIf { it.value.expiresAtMs <= now }
            if (streamCache.size >= STREAM_CACHE_MAX) streamCache.clear()
        }
        streamCache[cacheKey] = CachedStream(stream, expiresAtMs)
    }

    // ---- Tìm kiếm ----

    /**
     * Kho nhạc khởi tạo cho gợi ý, seed theo thể loại người dùng chọn lúc onboarding.
     *
     * **Vì sao không dùng "trending" như Audius trước đây?** Bảng trending là gu của
     * đám đông, không phải của người đang mở app — đó chính là nguồn của những gợi ý
     * vô nghĩa. Ở đây pool được dựng từ *chính* thể loại người dùng đã khai báo:
     *
     *  1. Với mỗi thể loại, tìm vài bài đại diện ([search]).
     *  2. Mỗi bài đại diện mở một **radio** (`RDAMVM`) — đây là collaborative filtering
     *     của YouTube, đã xếp hạng sẵn, và cho ra bài *cùng gu* chứ không phải cùng
     *     bảng xếp hạng.
     *
     * Không có thể loại nào (khách chưa onboarding) thì dùng một danh sách seed mặc
     * định để app vẫn có nhạc ngay lần mở đầu tiên.
     *
     * @param rotate khi true, bắt đầu từ bài seed khác — để kéo-để-làm-mới thật sự
     *   cho ra danh sách khác thay vì cùng một kết quả.
     */
    suspend fun seededPool(genres: Set<String>, rotate: Boolean = false): List<Track> =
        withContext(Dispatchers.IO) {
            val seeds = genres.mapNotNull { it.trim() }.filter { it.isNotBlank() }
                .ifEmpty { DEFAULT_SEED_GENRES }

            // Mỗi lần làm mới lệch một nhịp, để không lặp lại đúng danh sách cũ.
            val offset = if (rotate) poolRotation.getAndIncrement() else poolRotation.get()

            val collected = java.util.Collections.synchronizedList(mutableListOf<Track>())

            // Chạy song song: mỗi thể loại cần 1 search + 1 radio, tuần tự thì 5 thể loại
            // là 10 round trip — quá chậm cho lần mở app đầu tiên.
            coroutineScope {
                seeds.forEachIndexed { index, genre ->
                    launch {
                        val picked = (index + offset) % SEED_TRACKS_PER_GENRE
                        val top = search(genre, limit = SEED_TRACKS_PER_GENRE)
                        val seedTrack = top.getOrNull(picked)
                        if (seedTrack != null) {
                            collected.add(seedTrack.copy(genre = genre))
                            // Radio của bài đại diện cho ra bài cùng gu, không phải cùng bảng xếp hạng.
                            radio(seedTrack.sourceId, limit = RADIO_TRACKS_PER_SEED)
                                .forEach { collected.add(it.copy(genre = genre)) }
                        } else {
                            // Không tìm được bài đại diện: giữ kết quả search làm pool.
                            top.forEach { collected.add(it.copy(genre = genre)) }
                        }
                    }
                }
            }

            // Radio của nhiều seed hay trùng nhau; giữ bản đầu tiên (nó đã mang genre
            // của seed đã sinh ra nó).
            collected.toList().distinctBy { it.id }
        }

    /**
     * Tìm bài hát trên YouTube Music.
     *
     * Kết quả **chưa có URL phát** (`audioUrl` rỗng): URL đó chỉ lấy được từ
     * `/player`, và mỗi lần gọi là một round trip. Vì vậy việc resolve được
     * làm lúc phát ([com.onsu.data.repository.MusicRepository.prepareForPlayback]).
     *
     * @param filter loại kết quả. Chỉ [SearchFilter.SONG] và [SearchFilter.VIDEO] là
     *   phát được — xem ghi chú ở [FILTER_VIDEO].
     */
    suspend fun search(
        query: String,
        limit: Int = 12,
        filter: SearchFilter = SearchFilter.SONG
    ): List<Track> = searchPage(query, filter, limit = limit).tracks

    /**
     * Một trang kết quả tìm kiếm.
     *
     * @param continuation token để lấy trang kế; `null` khi YouTube báo hết kết quả.
     */
    data class SearchPage(val tracks: List<Track>, val continuation: String?)

    /**
     * Tìm kiếm có phân trang.
     *
     * **Vì sao cần phân trang:** YouTube trả **20 dòng mỗi trang** bất kể ta xin bao
     * nhiêu — đã đo thật bằng `tools/probe_filters.py` cho cả 5 token lọc. Trước đây
     * `search()` chỉ đọc trang đầu rồi cắt theo `limit`, nên kết quả tìm kiếm luôn
     * dừng ở 20 dòng dù người dùng cuộn xuống. Muốn nhiều hơn thì phải đi theo
     * `continuations[0].nextContinuationData.continuation` trong `musicShelfRenderer`.
     *
     * Trang 2 trở đi dùng chung endpoint `search` nhưng body chỉ có `continuation`
     * (không `query`, không `params`), và kết quả nằm ở
     * `continuationContents.musicShelfContinuation` thay vì `contents.tabs[...]`.
     */
    suspend fun searchPage(
        query: String,
        filter: SearchFilter = SearchFilter.SONG,
        continuation: String? = null,
        limit: Int = Int.MAX_VALUE
    ): SearchPage = withContext(Dispatchers.IO) {
        val isFirstPage = continuation.isNullOrBlank()
        if (isFirstPage && query.isBlank()) return@withContext SearchPage(emptyList(), null)

        val body = JSONObject().put("context", context(clientRemix()))
        if (isFirstPage) {
            body.put("query", query).put("params", filter.params)
        } else {
            body.put("continuation", continuation)
        }

        val root = post("music.youtube.com", "search", body, SEARCH_CLIENT_ID, SEARCH_CLIENT_VERSION, USER_AGENT)

        val found = mutableListOf<Track>()
        var nextToken: String? = null

        // Trang đầu: nhiều shelf lồng trong tabs (card tóm tắt + danh sách chính).
        // Trang sau: một shelf duy nhất trong `continuationContents`. Gom cả hai về
        // một danh sách shelf để phần đọc dòng chỉ viết một lần.
        val shelves: List<JSONObject> = if (isFirstPage) {
            shelvesOf(root)
        } else {
            listOfNotNull(
                root.optJSONObject("continuationContents")?.optJSONObject("musicShelfContinuation")
            )
        }

        for (shelf in shelves) {
            val items = shelf.optJSONArray("contents") ?: continue
            for (index in 0 until items.length()) {
                val row = items.optJSONObject(index)
                    ?.optJSONObject("musicResponsiveListItemRenderer")
                    ?: continue
                parseListItem(row)?.let { found.add(it) }
            }
            // Continuation của shelf chính: token đầu tiên tìm được là của danh sách
            // kết quả, vì card tóm tắt không có `continuations`.
            if (nextToken == null) {
                nextToken = shelf.optJSONArray("continuations")
                    ?.optJSONObject(0)
                    ?.optJSONObject("nextContinuationData")
                    ?.optString("continuation")
                    ?.takeIf { it.isNotBlank() }
            }
        }

        SearchPage(if (found.size > limit) found.take(limit) else found, nextToken)
    }

    /**
     * Mọi shelf có bài trong trang kết quả đầu tiên, theo đúng thứ tự YouTube trả.
     *
     * Giữ **toàn bộ** shelf chứ không chỉ cái đầu: một truy vấn có thể trả card tóm
     * tắt ("Kết quả hàng đầu") ở shelf 1 và danh sách đầy đủ ở shelf 2 — lấy mỗi
     * shelf đầu thì kết quả tìm kiếm tụt xuống còn một dòng.
     */
    private fun shelvesOf(root: JSONObject): List<JSONObject> {
        val tabs = root.optJSONObject("contents")
            ?.optJSONObject("tabbedSearchResultsRenderer")
            ?.optJSONArray("tabs")
            ?: return emptyList()

        val out = mutableListOf<JSONObject>()
        for (tabIndex in 0 until tabs.length()) {
            val sections = tabs.optJSONObject(tabIndex)
                ?.optJSONObject("tabRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents")
                ?: continue

            for (sectionIndex in 0 until sections.length()) {
                val section = sections.optJSONObject(sectionIndex) ?: continue
                for (shelfKey in listOf("musicShelfRenderer", "musicCardShelfRenderer")) {
                    val shelf = section.optJSONObject(shelfKey) ?: continue
                    if ((shelf.optJSONArray("contents")?.length() ?: 0) > 0) out.add(shelf)
                }
            }
        }
        return out
    }

    /**
     * Một dòng `musicResponsiveListItemRenderer` → [Track], hoặc `null` nếu dòng đó
     * không phát được.
     *
     * Dùng chung cho search và history: cả hai trả về cùng loại dòng. Tách ra để bố
     * cục `flexColumns` chỉ được giải thích ở **một** chỗ — trước đây search và radio
     * mỗi bên tự đoán, và chúng đoán khác nhau (radio đọc cột 1 cho duration, search
     * thì quét `lastOrNull`).
     */
    internal fun parseListItem(row: JSONObject): Track? {
        // videoId có hai đường: `playlistItemData` (ngắn, có ở mọi dòng) và overlay của
        // nút play (sâu, từng là đường duy nhất). Đọc `playlistItemData` trước vì nó ít
        // phụ thuộc bố cục hơn.
        val videoId = row.optJSONObject("playlistItemData")
            ?.optString("videoId")
            .orEmpty()
            .ifBlank {
                row.optJSONObject("overlay")
                    ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("musicPlayButtonRenderer")
                    ?.optJSONObject("playNavigationEndpoint")
                    ?.optJSONObject("watchEndpoint")
                    ?.optString("videoId")
                    .orEmpty()
            }
        if (videoId.isBlank()) return null

        // Cột flex của YouTube Music: mỗi cột bọc trong
        // "musicResponsiveListItemFlexColumnRenderer", text nằm ở "text.runs[]".
        // Cột 0 = tên bài; cột 1 = "Nghệ sĩ • Album • 4:21"; cột 2 = lượt phát (bỏ qua).
        val flex = row.optJSONArray("flexColumns")
        val title = flex?.optJSONObject(0)?.flexRuns()
            ?.optJSONObject(0)
            ?.optString("text")
            .orEmpty()

        val subtitleRuns = flex?.optJSONObject(1)?.flexRuns()
        val subtitleParts = subtitleRuns
            ?.runTexts()
            ?.filter { it.isNotBlank() && it != BULLET }
            .orEmpty()
        val artist = subtitleParts.getOrNull(0).orEmpty()
        val album = subtitleParts.getOrNull(1).orEmpty()
        val duration = subtitleParts.lastOrNull { DURATION_PATTERN.matches(it) }.orEmpty()

        return Track(
            id = "yt_" + videoId,
            title = title.ifBlank { "YouTube" },
            artist = artist.ifBlank { UNKNOWN_ARTIST },
            // browseId của run nghệ sĩ (UC…) — gộp các biến thể tên ("Sơn Tùng M-TP" /
            // "Son Tung MTP") về cùng một nghệ sĩ khi học gu. Rỗng nếu YouTube không
            // gắn endpoint.
            artistId = subtitleRuns?.artistIdAt(0).orEmpty(),
            album = album.ifBlank { "YouTube Music" },
            artworkUrl = "https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg",
            durationMs = parseDurationMs(duration),
            // Genre thật của bài không có trong kết quả search. Để rỗng thay vì bịa
            // "YouTube": tầng gọi sẽ gán genre theo ngữ cảnh lấy bài ra, đó mới là sự thật.
            genre = "",
            source = TrackSource.YOUTUBE,
            sourceId = videoId,
            audioUrl = ""
        )
    }

    // ---- Radio ----

    /**
     * Radio của một bài — "phát tiếp những bài cùng gu".
     *
     * Đây là **collaborative filtering của YouTube**, miễn phí và không cần đăng nhập:
     * `playlistId = "RDAMVM" + videoId` là toàn bộ cơ chế. YouTube trả về một danh sách
     * đã xếp hạng sẵn (cùng gu người nghe bài này), nên onsu không phải tự làm tầng
     * candidate generation — thứ mà một app sinh viên không thể làm tốt bằng Google.
     *
     * @param videoId bài seed. Để trống khi seed bằng playlist/album/artist.
     * @param playlistId mặc định `RDAMVM{videoId}`. Với artist/mood, YouTube cấp id riêng.
     */
    suspend fun radio(
        videoId: String,
        playlistId: String? = null,
        limit: Int = 20
    ): List<Track> = withContext(Dispatchers.IO) {
        if (videoId.isBlank() && playlistId.isNullOrBlank()) return@withContext emptyList()

        val body = JSONObject()
            .put("context", context(clientRemix()))
            .put("isAudioOnly", true)
            .apply {
                if (videoId.isNotBlank()) put("videoId", videoId)
                put("playlistId", playlistId ?: ("RDAMVM" + videoId))
            }

        val root = post("music.youtube.com", "next", body, SEARCH_CLIENT_ID, SEARCH_CLIENT_VERSION, USER_AGENT)
        parsePlaylistPanel(root, limit)
    }

    /**
     * Đọc `playlistPanelRenderer` — hình dạng của `/next`.
     *
     * Khác `musicResponsiveListItemRenderer` của trang search: ở đây mỗi dòng là
     * `playlistPanelVideoRenderer`, và tiêu đề / nghệ sĩ / thời lượng nằm ở các
     * `runs[]` phẳng, không chia cột.
     */
    internal fun parsePlaylistPanel(root: JSONObject, limit: Int): List<Track> {
        val items = root.optJSONObject("contents")
            ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
            ?.optJSONObject("tabbedRenderer")
            ?.optJSONObject("watchNextTabbedResultsRenderer")
            ?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicQueueRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("playlistPanelRenderer")
            ?.optJSONArray("contents")
            ?: return emptyList()

        val found = mutableListOf<Track>()
        for (index in 0 until items.length()) {
            val row = items.optJSONObject(index)?.optJSONObject("playlistPanelVideoRenderer") ?: continue
            val videoId = row.optString("videoId").orEmpty()
            if (videoId.isBlank()) continue

            val title = row.optJSONObject("title")?.runTexts()?.firstOrNull().orEmpty()
            // "longBylineText" = dòng phụ: nghệ sĩ • album • lượt nghe.
            val bylineNode = row.optJSONObject("longBylineText")
            val byline = bylineNode?.runTexts()
                ?.filter { it.isNotBlank() && it != BULLET }
                .orEmpty()
            val artist = byline.firstOrNull().orEmpty()
            val album = byline.getOrNull(1).orEmpty()
            val duration = row.optJSONObject("lengthText")?.runTexts()?.firstOrNull().orEmpty()

            found.add(
                Track(
                    id = "yt_$videoId",
                    title = title.ifBlank { "YouTube" },
                    artist = artist.ifBlank { UNKNOWN_ARTIST },
                    artistId = bylineNode?.optJSONArray("runs")?.artistIdAt(0).orEmpty(),
                    album = album.ifBlank { "YouTube Music" },
                    artworkUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    durationMs = parseDurationMs(duration),
                    // Genre do tầng gọi gán theo seed (xem `seededPool`): radio không
                    // nói bài thuộc thể loại gì, và bịa ra thì tệ hơn để rỗng.
                    genre = "",
                    source = TrackSource.YOUTUBE,
                    sourceId = videoId,
                    audioUrl = ""
                )
            )
            if (found.size >= limit) break
        }
        return found
    }

    // ---- Duyệt & gợi ý tìm kiếm ----

    /**
     * Một mục trong lưới thể loại / tâm trạng của YouTube Music.
     *
     * @param params token để mở mục đó qua [browseMoodCategory].
     */
    data class MoodTile(val title: String, val params: String)

    /**
     * Thể loại và tâm trạng YouTube Music cấp.
     *
     * Đo từ IP Việt Nam: 12 tile tâm trạng (Buồn, Lãng mạn, Tập trung…) + 26 tile thể
     * loại (Blues, Hip-hop, Indie, Jazz, Metal…). Không cần đăng nhập.
     *
     * Dùng cho màn khám phá theo thể loại — bổ sung cho `seededPool` vốn chỉ biết
     * những thể loại người dùng tự khai lúc onboarding.
     */
    suspend fun moods(): List<MoodTile> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("context", context(clientRemix()))
            .put("browseId", "FEmusic_moods_and_genres")

        val root = post("music.youtube.com", "browse", body, SEARCH_CLIENT_ID, SEARCH_CLIENT_VERSION, USER_AGENT)
        val tiles = mutableListOf<MoodTile>()
        collectMoodTiles(root, tiles)
        tiles.distinctBy { it.params }
    }

    private fun collectMoodTiles(node: Any?, out: MutableList<MoodTile>) {
        when (node) {
            is JSONObject -> {
                node.optJSONObject("musicNavigationButtonRenderer")?.let { button ->
                    val title = button.optJSONObject("buttonText")
                        ?.optJSONArray("runs")
                        ?.runTexts()
                        ?.firstOrNull()
                        .orEmpty()
                    val params = button.optJSONObject("clickCommand")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("params")
                        .orEmpty()
                    if (title.isNotBlank() && params.isNotBlank()) {
                        out.add(MoodTile(title, params))
                    }
                }
                for (key in node.keys()) collectMoodTiles(node.opt(key), out)
            }
            is JSONArray -> for (i in 0 until node.length()) collectMoodTiles(node.opt(i), out)
        }
    }

    /**
     * Mở một mục thể loại/tâm trạng.
     *
     * Lưu ý về chi phí: mục này trả **playlist** (`musicTwoRowItemRenderer`), không trả
     * bài hát — nên muốn ra nhạc phải thêm một round trip mở playlist nữa. Vì vậy đường
     * chính của app vẫn là search → radio (2 round trip cho ~12 bài); `moods` chỉ dùng
     * khi người dùng chủ động duyệt theo thể loại.
     */
    suspend fun browseMoodCategory(params: String): List<Track> = withContext(Dispatchers.IO) {
        if (params.isBlank()) return@withContext emptyList()

        val body = JSONObject()
            .put("context", context(clientRemix()))
            .put("browseId", "FEmusic_moods_and_genres_category")
            .put("params", params)

        post("music.youtube.com", "browse", body, SEARCH_CLIENT_ID, SEARCH_CLIENT_VERSION, USER_AGENT)
        // Nội dung ở đây là playlist/album, không phải track: trả rỗng thay vì bịa ra
        // Track từ một playlist id (sẽ phát sai). Đường lấy bài thật là `radio()`.
        emptyList()
    }

    /**
     * Gợi ý khi đang gõ — typeahead của ô search.
     *
     * Trả hai loại trộn lẫn: cụm từ hoàn chỉnh ("sơn tùng m-tp") và bài/album khớp.
     * Ô search chỉ cần cụm từ, nên hàm này lọc ra đúng phần đó.
     *
     * **Gửi kèm phiên đăng nhập, nhưng không ghi lịch sử tìm kiếm.** Hai điều này không
     * mâu thuẫn: `music/get_search_suggestions` là endpoint mà chính ô search của
     * YouTube Music gọi ở mỗi lần gõ khi đã đăng nhập, nên nó **không** được ghi vào
     * lịch sử tìm kiếm. Đổi lại, khi có tài khoản nó xếp hạng theo lịch sử nghe của
     * người dùng và trả lại cả những cụm từ họ từng tìm — đúng thứ làm typeahead hữu
     * ích. (limusic: `search_suggestions` gọi với `set_login = true`, `endpoints.rs:210`;
     * còn `search` mới là chỗ phải gửi ẩn danh cho các tiền tố nửa chừng, `#203`.)
     *
     * Hiện chưa có phiên đăng nhập nên lời gọi vẫn đi ẩn danh; khi P9 xong, chỉ cần
     * truyền `session` vào đây là typeahead tự có xếp hạng cá nhân hoá.
     */
    suspend fun suggestions(input: String, limit: Int = 8): List<String> = withContext(Dispatchers.IO) {
        val query = input.trim()
        if (query.isBlank()) return@withContext emptyList()

        val body = JSONObject()
            .put("context", context(clientRemix()))
            .put("input", query)

        val root = post(
            "music.youtube.com",
            "music/get_search_suggestions",
            body,
            SEARCH_CLIENT_ID,
            SEARCH_CLIENT_VERSION,
            USER_AGENT
        )

        val out = mutableListOf<String>()
        collectSuggestions(root, out)
        out.distinct().take(limit)
    }

    private fun collectSuggestions(node: Any?, out: MutableList<String>) {
        when (node) {
            is JSONObject -> {
                node.optJSONObject("searchSuggestionRenderer")?.let { suggestion ->
                    val text = suggestion.optJSONObject("suggestion")
                        ?.optJSONArray("runs")
                        ?.runTexts()
                        ?.joinToString("")
                        .orEmpty()
                    if (text.isNotBlank()) out.add(text)
                }
                for (key in node.keys()) collectSuggestions(node.opt(key), out)
            }
            is JSONArray -> for (i in 0 until node.length()) collectSuggestions(node.opt(i), out)
        }
    }

    // ---- Lịch sử nghe của tài khoản ----

    /**
     * Danh tính của tài khoản đang đăng nhập, đọc từ chính YouTube.
     *
     * Cần thiết vì luồng đăng nhập bằng WebView chỉ thu được **cookie**, không có ID
     * token như OAuth — mà giao diện vẫn phải hiện tên **và email** của người vừa
     * đăng nhập. Chỉ hiện tên thì hai tài khoản cùng tên hiển thị sẽ không phân biệt
     * được, và người dùng không biết mình đang ở tài khoản Google nào.
     *
     * **Endpoint:** `account/account_menu` trên host `www.youtube.com`, KHÔNG phải
     * `browse FEmusic_account` của music.youtube.com. Bản trước đọc `musicAccountHeaderRenderer`
     * từ trang tài khoản của YouTube Music — renderer đó chỉ có tên kênh, **không có
     * email và không có ảnh**, nên hồ sơ lưu lại luôn thiếu hai trường đó. Response
     * của `account/account_menu` có `activeAccountHeaderRenderer` chứa đủ
     * `accountName` / `email` / `accountPhoto` (đã đối chiếu với fixture của limusic).
     *
     * Trả `null` khi chưa đăng nhập hoặc khi YouTube đổi bố cục — nơi gọi sẽ dùng
     * tên dự phòng thay vì chặn luồng đăng nhập.
     */
    suspend fun accountIdentity(): AccountIdentity? = withContext(Dispatchers.IO) {
        if (authCookie == null) return@withContext null

        val body = JSONObject().put("context", context(clientWeb()))
        val root = post(
            "www.youtube.com",
            "account/account_menu",
            body,
            WEB_CLIENT_ID,
            WEB_CLIENT_VERSION,
            USER_AGENT
        )

        parseAccountIdentity(root)
    }

    /**
     * Đọc `activeAccountHeaderRenderer` trong response `account/account_menu`.
     *
     * Tách khỏi phần gọi mạng để test được bằng **response thật đã dump**: parser
     * viết theo trí nhớ về bố cục là cách chắc chắn nhất để hỏng âm thầm — nó trả
     * `null`, hồ sơ lưu lại chỉ có tên dự phòng, và người dùng thấy email trống mà
     * không ai biết tại sao.
     */
    internal fun parseAccountIdentity(root: JSONObject): AccountIdentity? {
        val header = findFirstObject(root, "activeAccountHeaderRenderer") ?: return null

        val name = header.accountText("accountName")
        val email = header.accountText("email")
        // Ảnh: thumbnail cuối là bản lớn nhất (YouTube xếp tăng dần kích thước).
        val photo = header.optJSONObject("accountPhoto")
            ?.optJSONArray("thumbnails")
            ?.let { thumbs ->
                (0 until thumbs.length())
                    .mapNotNull { thumbs.optJSONObject(it)?.optString("url")?.takeIf(String::isNotBlank) }
                    .lastOrNull()
            }

        if (name.isBlank() && email.isBlank()) return null

        return AccountIdentity(
            name = name.ifBlank { email.substringBefore('@') },
            email = email,
            photoUrl = photo
        )
    }

    /**
     * Đọc một trường text trong `activeAccountHeaderRenderer`.
     *
     * YouTube gửi mỗi trường dưới ba dạng tuỳ phiên bản client: `runs[]` (bố cục
     * hiện tại), `simpleText`, hoặc chuỗi trần. Chỉ đọc `runs` như bản trước thì một
     * lần YouTube đổi sang `simpleText` là mất luôn cả tên lẫn email.
     */
    private fun JSONObject.accountText(key: String): String {
        val value = optJSONObject(key) ?: return ""
        return value.optJSONArray("runs")?.runTexts()?.joinToString("")?.trim().orEmpty()
            .ifBlank { value.optString("simpleText").trim() }
            .ifBlank { optString(key).trim() }
    }

    /** Danh tính tối thiểu đủ để hiển thị "đang đăng nhập bằng ai". */
    data class AccountIdentity(
        val name: String,
        val email: String = "",
        val photoUrl: String? = null
    )

    /** Client `WEB` — chỉ dùng cho các endpoint thuộc tài khoản (`account/account_menu`). */
    private fun clientWeb(): JSONObject = JSONObject()
        .put("clientName", "WEB")
        .put("clientVersion", WEB_CLIENT_VERSION)
        .put("gl", regionCode())
        .put("hl", languageCode())

    /**
     * Tìm object đầu tiên có key [key] trong cây JSON.
     *
     * Dùng cho các response mà đường dẫn cố định đã đổi vài lần — tìm theo **tên
     * renderer** bền hơn đi theo đường dẫn.
     */
    internal fun findFirstObject(node: Any?, key: String): JSONObject? {
        when (node) {
            is JSONObject -> {
                node.optJSONObject(key)?.let { return it }
                for (k in node.keys()) {
                    findFirstObject(node.opt(k), key)?.let { return it }
                }
            }
            is JSONArray -> for (i in 0 until node.length()) {
                findFirstObject(node.opt(i), key)?.let { return it }
            }
        }
        return null
    }

    /**
     * Lịch sử nghe (`FEmusic_history`) — "những bài bạn vừa nghe", do YouTube trả về.
     *
     * Đây là nguồn tín hiệu **thật** cho mô hình gu, và là lý do chính phải đăng nhập:
     * các sự kiện onsu tự ghi chỉ có từ lần cài app, còn lịch sử này có từ trước đó,
     * nhiều tháng. Nhờ vậy người dùng mới cài app đã thấy gợi ý đúng gu ngay, thay vì
     * phải nghe vài chục bài để mô hình học.
     *
     * **Cần đăng nhập.** Gọi ẩn danh, YouTube trả về một `messageRenderer` mời đăng
     * nhập chứ không phải shelf nào — đã đo thật, `logged_in = 0`. Vì vậy hàm này trả
     * danh sách rỗng khi chưa có cookie, thay vì trả lỗi: "chưa kết nối tài khoản" là
     * trạng thái bình thường của app, không phải sự cố.
     *
     * Trả về danh sách **phẳng**, giữ nguyên thứ tự YouTube (mới nhất trước). Không
     * giữ cấu trúc nhóm "Hôm nay / Hôm qua" vì mô hình gu chỉ cần thứ tự, còn giao diện
     * thì hiện một danh sách liền.
     */
    suspend fun history(limit: Int = 100): List<Track> = withContext(Dispatchers.IO) {
        if (authCookie == null) return@withContext emptyList()

        val body = JSONObject()
            .put("context", context(clientRemix()))
            .put("browseId", "FEmusic_history")

        val root = post("music.youtube.com", "browse", body, SEARCH_CLIENT_ID, SEARCH_CLIENT_VERSION, USER_AGENT)

        val out = mutableListOf<Track>()
        collectShelfTracks(root, out, limit)
        out.distinctBy { it.id }
    }

    /**
     * Thu bài từ mọi `musicShelfRenderer` trong cây JSON, tối đa [limit].
     *
     * Duyệt đệ quy thay vì đi theo một đường dẫn cố định: `FEmusic_history` lồng
     * `sectionListRenderer → musicShelfRenderer` ở cấp 1, nhưng bố cục đó đã đổi vài
     * lần. Đệ quy tìm theo *tên renderer* thì bền hơn đi theo đường dẫn.
     */
    private fun collectShelfTracks(node: Any?, out: MutableList<Track>, limit: Int) {
        if (out.size >= limit) return
        when (node) {
            is JSONObject -> {
                node.optJSONObject("musicShelfRenderer")?.let { shelf ->
                    val contents = shelf.optJSONArray("contents")
                    if (contents != null) {
                        for (index in 0 until contents.length()) {
                            if (out.size >= limit) return
                            val row = contents.optJSONObject(index)
                                ?.optJSONObject("musicResponsiveListItemRenderer")
                                ?: continue
                            parseListItem(row)?.let { out.add(it) }
                        }
                    }
                }
                for (key in node.keys()) {
                    if (key == "musicShelfRenderer") continue
                    collectShelfTracks(node.opt(key), out, limit)
                }
            }
            is JSONArray -> for (index in 0 until node.length()) {
                collectShelfTracks(node.opt(index), out, limit)
            }
        }
    }

    // ---- Trang chủ YouTube Music (FEmusic_home) ----

    /**
     * Trang chủ YouTube Music — nguồn đề xuất cá nhân hoá khi đã đăng nhập.
     *
     * Đã đăng nhập: trả đúng các shelf của trang chủ YouTube Music web ("Nghe lại", "Kết hợp
     * cho bạn", radio cá nhân...) — chính là những gì người dùng thấy trên trang chủ, thay vì
     * dựng gợi ý thủ công từ thể loại seed. Chưa đăng nhập: YouTube trả shelf generic theo
     * vùng, vẫn parse được — nơi gọi quyết định có dùng hay không.
     *
     * Hai hình dạng response đều xử lý: đã đăng nhập xếp bài trong `musicShelfRenderer`
     * ([collectShelfTracks]), home ẩn danh/một số bố cục mới xếp bài trong
     * `musicResponsiveListItemRenderer` rải rác ([collectResponsiveItems]) — cùng shape mà
     * [parseListItem] đã đọc được qua probe.
     */
    suspend fun home(limit: Int = 30): List<Track> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("context", context(clientRemix()))
            .put("browseId", "FEmusic_home")

        val root = post("music.youtube.com", "browse", body, SEARCH_CLIENT_ID, SEARCH_CLIENT_VERSION, USER_AGENT)

        val out = mutableListOf<Track>()
        collectShelfTracks(root, out, limit)
        if (out.size < limit) {
            collectResponsiveItems(root, out, limit)
        }
        out.distinctBy { it.id }
    }

    /** Duyệt đệ quy mọi `musicResponsiveListItemRenderer` (hình dạng home ẩn danh). */
    private fun collectResponsiveItems(node: Any?, out: MutableList<Track>, limit: Int) {
        if (out.size >= limit) return
        when (node) {
            is JSONObject -> {
                node.optJSONObject("musicResponsiveListItemRenderer")?.let { row ->
                    parseListItem(row)?.let { item ->
                        if (out.none { t -> t.id == item.id }) out.add(item)
                    }
                }
                for (key in node.keys()) collectResponsiveItems(node.opt(key), out, limit)
            }
            is JSONArray -> for (index in 0 until node.length()) {
                collectResponsiveItems(node.opt(index), out, limit)
            }
        }
    }

    // ---- Lời bài hát (InnerTube) ----

    /**
     * Lời bài hát từ chính YouTube Music, hai bước như limusic (`lyrics.rs:791`):
     *
     * 1. `/next` (WEB_REMIX) tìm `browseId` có pageType `MUSIC_PAGE_TYPE_TRACK_LYRICS`
     *    (dạng `MPLYt…`);
     * 2. `browse` bằng client **IOS_MUSIC** (id 26) → `timedLyricsData[]` có mốc thời
     *    gian từng dòng; không có timed thì browse lại bằng WEB_REMIX đọc
     *    `musicDescriptionShelfRenderer` (lời plain, footer ghi nguồn).
     *
     * Client IOS_MUSIC gọi ẩn danh (limusic đánh dấu `loginSupported = false` cho
     * client này). Nguồn YouTube bị chặn theo vùng thì nơi gọi rơi xuống LRCLIB.
     */
    suspend fun lyrics(videoId: String): Lyrics? = withContext(Dispatchers.IO) {
        val browseId = lyricsBrowseId(videoId) ?: return@withContext null
        timedLyrics(browseId) ?: plainLyrics(browseId)
    }

    /** Lời đồng bộ từ YouTube (client IOS_MUSIC) — LyricsSource gọi vào. */
    suspend fun youtubeTimedLyrics(videoId: String): Lyrics? = timedLyrics(videoId)

    /** Lời plain từ YouTube Music — LyricsSource gọi vào. */
    suspend fun youtubePlainLyrics(videoId: String): Lyrics? = plainLyrics(videoId)

    private fun lyricsBrowseId(node: Any?): String? {
        when (node) {
            is JSONObject -> {
                val musicConfig = node.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                if (musicConfig?.optString("pageType") == "MUSIC_PAGE_TYPE_TRACK_LYRICS") {
                    val id = node.optJSONObject("browseEndpoint")
                        ?.optString("browseId").orEmpty()
                    if (id.isNotBlank()) return id
                }
                for (key in node.keys()) lyricsBrowseId(node.opt(key))?.let { return it }
            }
            is JSONArray -> for (index in 0 until node.length()) {
                lyricsBrowseId(node.opt(index))?.let { return it }
            }
        }
        return null
    }

    private suspend fun timedLyrics(browseId: String): Lyrics? = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("context", context(iosMusicClient()))
            .put("browseId", browseId)
        val root = post(
            "music.youtube.com",
            "browse",
            body,
            IOS_MUSIC_CLIENT_ID,
            IOS_MUSIC_CLIENT_VERSION,
            IOS_MUSIC_USER_AGENT,
            setLogin = false
        )
        val lines = mutableListOf<LyricLine>()
        collectTimedLines(root, lines)
        if (lines.isEmpty()) null else Lyrics("youtube-timed", true, lines, "")
    }

    /** Thu mọi `timedLyricsData` có `cueRange`; mục không có cueRange (credit) bỏ qua. */
    private fun collectTimedLines(node: Any?, out: MutableList<LyricLine>) {
        when (node) {
            is JSONObject -> {
                node.optJSONArray("timedLyricsData")?.let { entries ->
                    for (i in 0 until entries.length()) {
                        val entry = entries.optJSONObject(i) ?: continue
                        val text = entry.optString("lyricLine")
                        if (text.isBlank()) continue
                        val startMs = entry.optJSONObject("cueRange")
                            ?.optString("startTimeMilliseconds")?.toLongOrNull() ?: continue
                        out += LyricLine(startMs, text)
                    }
                }
                for (key in node.keys()) collectTimedLines(node.opt(key), out)
            }
            is JSONArray -> for (index in 0 until node.length()) {
                collectTimedLines(node.opt(index), out)
            }
        }
    }

    private suspend fun plainLyrics(browseId: String): Lyrics? = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("context", context(clientRemix()))
            .put("browseId", browseId)
        val root = post("music.youtube.com", "browse", body, SEARCH_CLIENT_ID, SEARCH_CLIENT_VERSION, USER_AGENT)
        val shelf = findFirstObject(root, "musicDescriptionShelfRenderer") ?: return@withContext null
        val text = shelf.optJSONObject("description")
            ?.optJSONArray("runs")?.runTexts()?.joinToString("").orEmpty()
        if (text.isBlank()) null else Lyrics("youtube", false, emptyList(), text)
    }

    /** Client IOS_MUSIC — bản_music iOS trả `timedLyricsData` cho endpoint browse lời bài hát. */
    private fun iosMusicClient(): JSONObject = JSONObject()
        .put("clientName", "IOS_MUSIC")
        .put("clientVersion", "7.01.05")
        .put("gl", regionCode())
        .put("hl", languageCode())
        .put("osName", "iOS")
        .put("osVersion", "18.2.22C152")
        .put("deviceMake", "Apple")
        .put("deviceModel", "iPhone16,2")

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
     * Lấy URL để **tải về máy**, ưu tiên container mà MediaStore chấp nhận.
     *
     * **Vì sao không dùng [resolveStream]?** Định dạng tốt nhất của YouTube là
     * `audio/webm` (Opus), nhưng `MediaStore.Audio` chỉ nhận mp4 / mpeg / ogg / flac —
     * `insert()` với `audio/webm` ném `IllegalArgumentException: Unsupported MIME
     * type`, nên mọi lần tải đều thất bại ở bước cuối cùng (sau khi đã tải xong
     * toàn bộ byte). Bản `audio/mp4` (AAC) có cùng nội dung, nhỏ hơn một chút và
     * MediaStore nhận.
     *
     * Vẫn rơi về webm khi bài không có bản mp4: tải được một tệp `.weba` vẫn hơn
     * không tải được gì — nơi gọi sẽ kiểm tra lại container trước khi ghi vào
     * MediaStore.
     */
    suspend fun resolveDownloadStream(videoId: String): YouTubeStream? = withContext(Dispatchers.IO) {
        resolveStream(videoId, allowCache = true, preferContainer = PREFERRED_DOWNLOAD_MIME)
    }

    /**
     * Như [resolveDownloadStream] nhưng bỏ cache — dùng khi URL vừa tải dở bị 403.
     *
     * YouTube cấp URL theo phiên và theo client; một URL đã bị từ chối giữa chừng thì
     * gọi lại chính nó chỉ nhận lại đúng URL đó. Bỏ cache để lần thử lại xin URL mới.
     */
    suspend fun refreshDownloadStream(videoId: String): YouTubeStream? = withContext(Dispatchers.IO) {
        streamCache.remove(videoId + "|" + PREFERRED_DOWNLOAD_MIME)
        resolveStream(videoId, allowCache = false, preferContainer = PREFERRED_DOWNLOAD_MIME)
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

    /**
     * @param preferContainer tiền tố MIME được ưu tiên (`"audio/mp4"` khi tải về).
     *   Không phải bộ lọc: định dạng khác vẫn được chọn khi không có bản ưu tiên.
     */
    private suspend fun resolveStream(
        videoId: String,
        allowCache: Boolean,
        preferContainer: String? = null
    ): YouTubeStream? {
        if (videoId.isBlank()) return null

        // Cache khoá theo cả container ưu tiên: cùng một video nhưng bản để nghe
        // (webm) và bản để tải (mp4) là hai URL khác nhau, dùng lẫn sẽ khiến lần
        // tải kế tiếp nhận lại URL webm vừa lấy cho trình phát.
        val cacheKey = if (preferContainer.isNullOrBlank()) videoId else videoId + "|" + preferContainer

        if (allowCache) {
            val cached = streamCache[cacheKey]
            if (cached != null && cached.expiresAtMs > System.currentTimeMillis() + RESOLVE_SKEW_MS) {
                return cached.stream
            }
        }

        val session = visitorSession()
        var fallback: YouTubeStream? = null

        for (client in STREAM_CLIENTS) {
            val candidate = resolveWithClient(videoId, client, session, preferContainer) ?: continue
            if (!candidate.capped) {
                rememberStream(
                    cacheKey,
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
            rememberStream(cacheKey, it, System.currentTimeMillis() + it.expiresInSeconds * 1000L)
        }
        return fallback
    }

    private class ClientCandidate(val stream: YouTubeStream, val capped: Boolean)

    /** Gọi `/player` bằng một client cụ thể rồi dò xem URL có bị cap không. */
    private suspend fun resolveWithClient(
        videoId: String,
        client: StreamClient,
        session: VisitorSession,
        preferContainer: String? = null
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
            session,
            // Lấy URL phát phải ẩn danh ngay cả khi đã đăng nhập: các client stream là
            // client thiết-bị, không hiểu định danh web — gắn cookie/SAPISIDHASH vào
            // đúng lúc YouTube siết là 401 cho cả ba client, tức mất trắng khả năng
            // phát dù tài khoản hoàn toàn hợp lệ. Đây cũng là lý do limusic giữ
            // `STREAM_FALLBACK_ORDER` ngoài luật login (`transport.rs`).
            setLogin = false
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
                //
                // Container ưu tiên được cộng một bậc **nhỏ hơn** một bước chất
                // lượng: bản mp4 chất lượng cao vẫn thắng bản mp4 chất lượng thấp,
                // và bản webm chất lượng cao vẫn thắng bản mp4 chất lượng thấp —
                // đúng ý "ưu tiên" chứ không phải "chỉ lấy".
                var score = qualityRank(format.optString("audioQuality")) * QUALITY_STEP +
                    format.optInt("audioChannels", 2) * CHANNEL_STEP +
                    format.optLong("bitrate", 0L)
                if (!preferContainer.isNullOrBlank() &&
                    format.optString("mimeType").startsWith(preferContainer)
                ) {
                    score += CONTAINER_BONUS
                }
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
        val hlsUrl = streaming?.optString("hlsManifestUrl").orEmpty()

        // Stream progressive bị cắt (~1 MiB đầu) nhưng client có trả HLS manifest
        // (VISIONOS/IOS trả cho phần lớn bài): chuyển sang HLS — các segment HLS
        // không chịu mức cắt của format progressive, và Media3 phát HLS nguyên bản
        // khi có module media3-exoplayer-hls. Đây là đường cứu chính cho mạng mà
        // googlevideo siết stream không poToken (thường thấy trên mạng di động).
        // Đường tải về KHÔNG dùng HLS: downloader cần byte trực tiếp của một container
        // (mp4/webm), manifest HLS không phải tệp âm thanh.
        if (capped && hlsUrl.isNotBlank() && preferContainer.isNullOrBlank()) {
            Log.w(TAG, client.key + " progressive bị cap ~1MiB — dùng HLS manifest thay thế")
            return@withContext ClientCandidate(
                YouTubeStream(
                    url = hlsUrl,
                    mimeType = HLS_MIME_TYPE,
                    sizeBytes = 0L,
                    durationMs = chosen.optString("approxDurationMs").toLongOrNull() ?: 0L,
                    expiresInSeconds = expires,
                    clientKey = client.key,
                    capped = false,
                    hls = true
                ),
                capped = false
            )
        }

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
            .put("gl", regionCode())
            .put("hl", languageCode())
            .put("userAgent", client.userAgent)
        client.extra.forEach { (key, value) -> json.put(key, value) }
        if (session.visitorData.isNotBlank()) json.put("visitorData", session.visitorData)
        return json
    }

    private fun clientRemix(): JSONObject = JSONObject()
        .put("clientName", "WEB_REMIX")
        .put("clientVersion", SEARCH_CLIENT_VERSION)
        .put("gl", regionCode())
        .put("hl", languageCode())

    /**
     * Mã vùng / ngôn ngữ gửi cho YouTube, lấy từ locale của máy.
     *
     * Trước đây hai giá trị này hard-code `US` / `en`: người dùng Việt Nam nhận catalog
     * Mỹ với tiêu đề tiếng Anh, và các bài "nhạc Việt" tìm ra lại là bản US. Đây là
     * nguyên nhân âm thầm khiến đề xuất trông lệch gu.
     *
     * YouTube nhận `hl` dạng `vi` và `gl` dạng `VN` (ISO 3166-1 alpha-2).
     */
    private fun languageCode(): String =
        java.util.Locale.getDefault().language.takeIf { it.isNotBlank() } ?: "en"

    private fun regionCode(): String =
        java.util.Locale.getDefault().country.takeIf { it.length == 2 } ?: "US"

    private fun context(client: JSONObject): JSONObject = JSONObject()
        .put("client", client)
        .put(
            "request",
            JSONObject()
                .put("internalExperimentFlags", JSONArray())
                .put("useSsl", true)
        )
        .put("user", JSONObject().put("lockedSafetyMode", false))

    /**
     * POST một endpoint InnerTube.
     *
     * @param setLogin có gắn định danh tài khoản (cookie + `Authorization: SAPISIDHASH`)
     *   hay không. **Chỉ bật cho các endpoint của tài khoản** trên `music.youtube.com`
     *   (search, next, browse, suggestions) và `account/account_menu`. Các request lấy
     *   URL phát (`/player` với client stream) phải để `false`: client stream là client
     *   thiết-bị ẩn danh — trộn cookie web đã đăng nhập vào đó vừa gây bất nhất nhận
     *   diện (chữ ký SAPISIDHASH của "web" trên client "visionOS"), vừa là lý do thật
     *   khiến bản trước phát được khi ẩn danh mà lỗi ngay sau khi đăng nhập. limusic
     *   cũng vậy: `STREAM_FALLBACK_ORDER` không bao giờ nhận cookie
     *   (`transport.rs` chỉ gắn cookie khi `client.login_supported`).
     */
    private fun post(
        host: String,
        path: String,
        body: JSONObject,
        clientId: Int,
        clientVersion: String,
        userAgent: String,
        session: VisitorSession? = null,
        setLogin: Boolean = true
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

        // Chụp lại một lần: `authCookie` là var @Volatile, đọc hai lần có thể ra hai
        // giá trị khác nhau nếu người dùng đăng xuất đúng lúc này.
        val accountCookie = if (setLogin) authCookie else null

        if (session != null) {
            if (session.visitorData.isNotBlank()) {
                builder.header("X-Goog-Visitor-Id", session.visitorData)
            }
            if (session.cookieHeader.isNotBlank() || accountCookie != null) {
                builder.header("Cookie", mergeCookies(accountCookie, session.cookieHeader))
            }
        } else if (accountCookie != null) {
            builder.header("Cookie", accountCookie)
        }

        // Có tài khoản thì phải nói rõ, nếu không YouTube coi request là của khách dù
        // cookie hợp lệ. `SAPISIDHASH` là header xác thực thật của InnerTube: cookie
        // một mình chỉ đủ để "nhận ra", còn chữ ký mới là thứ chứng minh.
        //
        // Origin trong chữ ký phải **trùng host của request**: chữ ký "music.youtube.com"
        // gửi tới www.youtube.com (hoặc ngược lại) không khớp Origin mà Google kiểm tra.
        val hash = accountCookie?.let { sapisidHash(it, "https://" + host) }
        if (hash != null) {
            builder.header("Authorization", hash)
            builder.header("X-Youtube-Bootstrap-Logged-In", "true")
            builder.header("X-Goog-AuthUser", "0")
        }

        return try {
            httpClient.newCall(builder.build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (accountCookie != null) absorbRotation(response, accountCookie)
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

    /**
     * Hấp thu cookie xoay vòng từ `Set-Cookie` của một response.
     *
     * Google xoay vòng `__Secure-1PSIDTS` / `__Secure-3PSIDTS` khoảng mỗi giờ, và các
     * giá trị cũ bị server siết dần: giữ nguyên chuỗi cookie ngày đăng nhập thì phiên
     * "hết hạn" sau vài giờ dù người dùng không hề đăng xuất. Đây là lý do limusic
     * merge **mọi** `Set-Cookie` của response vào jar rồi lưu lại (`absorb_cookies`,
     * `transport.rs`).
     *
     * Chỉ cập nhật khi `authCookie` vẫn là chuỗi đã chụp lúc gửi request — đăng xuất
     * giữa chừng thì không phục hồi cookie đã bỏ.
     */
    private fun absorbRotation(response: okhttp3.Response, captured: String) {
        val setCookies = response.headers("Set-Cookie")
        if (setCookies.isEmpty()) return
        val updated = absorbSetCookies(captured, setCookies)
        if (updated == captured) return
        synchronized(cookieLock) {
            // Nhánh CAS chặt: đăng xuất giữa chừng thì authCookie đã khác `captured`
            // — khi đó không cập nhật VÀ không lưu lại, nếu không cookie của người
            // vừa đăng xuất sẽ được ghi ngược vào Keystore, và lần mở app sau lại
            // báo "đã kết nối YouTube" với tài khoản cũ.
            if (authCookie != captured) return
            authCookie = updated
            onCookieRotated?.invoke(updated)
        }
    }

    /** Ghop chuỗi `Set-Cookie` vào chuỗi cookie hiện có, thay đúng theo tên. */
    internal fun absorbSetCookies(current: String, setCookieHeaders: List<String>): String {
        var merged = current
        for (raw in setCookieHeaders) {
            // Phần "name=value" đứng trước dấu ';' đầu tiên; các thuộc tính (Path,
            // Expires, Secure…) không thuộc header Cookie.
            val pair = raw.substringBefore(';').trim()
            val name = pair.substringBefore('=').trim()
            if (pair.isBlank() || !pair.contains('=') || name.isEmpty()) continue
            merged = (merged.split(';')
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.substringBefore('=').trim() != name } + pair)
                .joinToString("; ")
        }
        return merged
    }

    /**
     * Ghép cookie tài khoản với cookie phiên người xem.
     *
     * Hai bộ cookie được gửi trong **một** header `Cookie`. Nếu trùng tên, cookie của
     * tài khoản thắng: nó là nguồn xác thực, còn `VISITOR_INFO1_LIVE` của phiên ẩn
     * danh chỉ để YouTube biết "không phải bot".
     */
    internal fun mergeCookies(accountCookie: String?, sessionCookie: String?): String {
        val account = accountCookie.orEmpty()
            .split(';').map { it.trim() }.filter { it.isNotEmpty() }
        val session = sessionCookie.orEmpty()
            .split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (account.isEmpty()) return session.joinToString("; ")
        if (session.isEmpty()) return account.joinToString("; ")

        val accountNames = account.mapTo(HashSet()) { it.substringBefore('=').trim() }
        val merged = account + session.filter { it.substringBefore('=').trim() !in accountNames }
        return merged.joinToString("; ")
    }

    /**
     * `Authorization: SAPISIDHASH <ts>_<sha1(ts + " " + SAPISID + " " + origin)>`.
     *
     * Đây là cách InnerTube xác thực một phiên web: cookie `SAPISID` là bí mật, còn
     * hash kèm timestamp chứng minh request được ký bởi người giữ bí mật đó. Thiếu
     * header này, YouTube nhận cookie nhưng vẫn trả dữ liệu của khách.
     *
     * @param origin phải là origin của **chính request** (`https://` + host): Google
     *   đối chiếu hash với Origin/Referer mà request tự khai, lệch nhau là 401.
     *
     * Trả `null` khi không có `SAPISID` (ví dụ phiên chỉ có `SID`) — khi đó không ký
     * được, và gửi cookie trần vẫn tốt hơn không gửi gì.
     */
    internal fun sapisidHash(cookie: String, origin: String): String? {
        val sapisid = cookie.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("SAPISID=") }
            ?.substringAfter('=')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        val timestamp = System.currentTimeMillis() / 1000
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("$timestamp $sapisid $origin".toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
        return "SAPISIDHASH ${timestamp}_$digest"
    }

    private fun qualityRank(quality: String): Long = when (quality) {        "AUDIO_QUALITY_HIGH" -> 3L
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
     * `runs[]` phẳng (dùng cho `playlistPanelVideoRenderer`).
     *
     * Khác [flexRuns]: ở đây `text` là object có `runs`, không phải mảng lồng trong
     * một renderer riêng.
     */
    private fun JSONObject?.runTexts(): List<String> {
        val runs = this?.optJSONArray("runs") ?: return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until runs.length()) {
            val text = runs.optJSONObject(i)?.optString("text").orEmpty()
            if (text.isNotBlank()) out.add(text)
        }
        return out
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

    /**
     * `browseId` của run nghệ sĩ ở một cột flex.
     *
     * Mỗi run có thể mang `navigationEndpoint.browseEndpoint.browseId`; run của nghệ sĩ
     * trỏ tới `MUSIC_PAGE_TYPE_ARTIST` với id `UC…`. Trả rỗng nếu run đó không phải nghệ
     * sĩ (ví dụ run của album trỏ tới `MPRE…`, run phân cách " • ").
     */
    private fun JSONArray.artistIdAt(runIndex: Int): String {
        val endpoint = optJSONObject(runIndex)
            ?.optJSONObject("navigationEndpoint")
            ?.optJSONObject("browseEndpoint")
            ?: return ""
        val pageType = endpoint.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType")
            .orEmpty()
        if (pageType != "MUSIC_PAGE_TYPE_ARTIST") return ""
        return endpoint.optString("browseId").orEmpty()
    }

    /** Dấu phân cách giữa nghệ sĩ / album / thời lượng trong cột phụ. */
    private const val BULLET = " • "

    /** Nghệ sĩ không rõ. Đừng gán "YouTube": nó làm mọi bài trông cùng một nghệ sĩ. */
    private const val UNKNOWN_ARTIST = "Unknown artist"

    /** Thể loại dùng khi khách chưa chọn gu lúc onboarding. */
    private val DEFAULT_SEED_GENRES = listOf("nhạc việt", "pop", "lofi")

    /** Số bài search mỗi thể loại, và số bài radio lấy từ mỗi seed. */
    private const val SEED_TRACKS_PER_GENRE = 3
    private const val RADIO_TRACKS_PER_SEED = 12

    /** Xoay vòng seed để kéo-để-làm-mới cho ra danh sách khác. */
    private val poolRotation = java.util.concurrent.atomic.AtomicInteger(0)

    /** Thời lượng dạng "m:ss" hoặc "h:mm:ss". */
    private val DURATION_PATTERN = Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$")

    /** visitorData nằm trong JSON của trang embed. */
    private val VISITOR_DATA_PATTERN = Regex("\"visitorData\":\"([^\"]+)\"")

    private const val QUALITY_STEP = 10_000_000L
    private const val CHANNEL_STEP = 100_000L

    /**
     * Cộng cho container được ưu tiên khi tải về.
     *
     * Phải **nhỏ hơn** [CHANNEL_STEP] để không vượt qua một bậc chất lượng, nhưng
     * lớn hơn chênh lệch bitrate thực tế giữa hai bản cùng chất lượng (khoảng vài
     * chục kbps, tức vài chục nghìn). 90k đủ lớn để thắng bitrate mà vẫn nhỏ hơn
     * một bậc chất lượng (100k).
     */
    private const val CONTAINER_BONUS = 90_000L

    /**
     * Container mà `MediaStore.Audio` chấp nhận và ta ưu tiên khi tải về.
     *
     * Đo trên Android 14: `audio/webm` (Opus) bị từ chối với
     * `IllegalArgumentException: Unsupported MIME type`; `audio/mp4` thì nhận.
     */
    private const val PREFERRED_DOWNLOAD_MIME = "audio/mp4"

    private const val RESOLVE_SKEW_MS = 30_000L
    private const val DEFAULT_EXPIRY_SECONDS = 21_540L
    private const val TAIL_PROBE_BYTES = 256L

    /** MIME của HLS manifest — Media3 tự nhận diện khi có module media3-exoplayer-hls. */
    const val HLS_MIME_TYPE = "application/x-mpegURL"

    /** Client IOS_MUSIC (id 26) — dùng để lấy lời bài hát có mốc thời gian. */
    private const val IOS_MUSIC_CLIENT_ID = 26
    private const val IOS_MUSIC_CLIENT_VERSION = "7.01.05"
    private const val IOS_MUSIC_USER_AGENT =
        "com.google.ios.youtubemusic/7.01.05 (iPhone16,2; U; CPU iOS 18_2 like Mac OS X;)"
    private const val SESSION_TTL_MS = 60L * 60L * 1000L
    private const val SHORT_SESSION_TTL_MS = 60L * 1000L

    /** Trần entry của [streamCache] — xem [rememberStream]. */
    private const val STREAM_CACHE_MAX = 64
}
