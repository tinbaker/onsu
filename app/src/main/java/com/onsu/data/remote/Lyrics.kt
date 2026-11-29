package com.onsu.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Một dòng lời bài hát; [timeMs] = null nghĩa là bản không đồng bộ (plain text).
 *
 * [endTimeMs] là mốc dòng kết thúc, chỉ có ở nguồn cấp (limusic `end_time_ms`, TTML
 * `end=`). Dùng để vệt chạy chữ chạy hết dòng rồi mới đứng, thay vì kéo dài vệt qua
 * cả khoảng lặng tới đầu dòng kế — kéo dài như vậy làm chữ bò rất chậm và lệch nhạc.
 */
data class LyricLine(val timeMs: Long?, val text: String, val endTimeMs: Long? = null)

/**
 * Lời bài hát đã lấy được.
 *
 * @param source tên nguồn ("youtube-timed", "limusic", "lyricsplus", ...).
 * @param synced các dòng có mốc thời gian → UI highlight theo vị trí phát.
 * @param plainText toàn bộ lời dạng văn bản (khi bản không đồng bộ; trống khi synced).
 */
data class Lyrics(
    val source: String,
    val synced: Boolean,
    val lines: List<LyricLine>,
    val plainText: String
)

/**
 * Bộ nguồn lời bài hát — 9 nguồn theo thứ tự ưu tiên của limusic (lyrics.rs:70):
 * limusic → youtube (timed) → lyricsplus → unison → boidu → lrclib → netease → qq → kugou.
 *
 * Chiến lược hai đợt để nhanh mà vẫn phủ hết nguồn:
 *  - Đợt 1 (song song): youtube-timed + limusic + lrclib — ba nguồn phổ biến nhất; có
 *    lời đồng bộ là trả ngay.
 *  - Đợt 2 (chỉ khi đợt 1 không có synced): boidu, unison, lyricsplus, netease, qq,
 *    kugou, youtube-plain — bài hiếm khi chỉ có đúng một nguồn có lời.
 *
 * LRC/TTML/KPOE parse chung qua [parseLyricsText]; netease/qq/kugou trả LRC (qq/kugou
 * base64). Mọi nguồn search-theo-tên đều đối chiếu độ dài bài (±5 giây) — trừ nguồn
 * khoá theo videoId (limusic, unison) thì nhận trực tiếp.
 */
object LyricsSource {

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private const val UA = "Onsu/1.0 (Android; BTL CO3043)"
    private const val MATCH_TOLERANCE_MS = 5000L
    private const val PROVIDER_TIMEOUT_MS = 8000L

    /**
     * Gọi tất cả nguồn. Ưu tiên chọn lời đồng bộ theo thứ tự nguồn; không nguồn nào
     * có synced thì trả plain đầu tiên. Không nguồn nào trả lời → `null` (nơi gọi
     * quyết định có cache "rỗng" hay không).
     */
    suspend fun fetch(
        videoId: String,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long
    ): Lyrics? = withContext(Dispatchers.IO) {
        coroutineScope {
            val fast = listOf(
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { youtubeTimed(videoId) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { limusic(videoId, title, artist, durationMs) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { lrclib(title, artist, album, durationMs) } },
            )
            var bestSynced: Lyrics? = null
            var firstPlain: Lyrics? = null
            for (deferred in fast) {
                val result = try {
                    deferred.await()
                } catch (error: TimeoutCancellationException) {
                    null
                } catch (error: Exception) {
                    null
                } ?: continue
                if (result.synced && bestSynced == null) bestSynced = result
                if (!result.synced && firstPlain == null) firstPlain = result
            }
            if (bestSynced != null) return@coroutineScope bestSynced

            val slow = listOf(
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { lyricsplus(title, artist, album, durationMs) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { unison(videoId) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { boidu(title, artist, album, durationMs) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { netease(title, artist, durationMs) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { qq(title, artist, durationMs) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { kugou(title, artist, durationMs) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { youtubePlain(videoId) } },
            )
            for (deferred in slow) {
                val result = try {
                    deferred.await()
                } catch (error: TimeoutCancellationException) {
                    null
                } catch (error: Exception) {
                    null
                } ?: continue
                if (result.synced && bestSynced == null) bestSynced = result
                if (!result.synced && firstPlain == null) firstPlain = result
            }
            bestSynced ?: firstPlain
        }
    }

    // ---------------------------------------------------------------- InnerTube

    /**
     * Lời đồng bộ từ chính YouTube Music (client IOS_MUSIC trả `timedLyricsData[]`
     * có mốc ms từng dòng), hai bước: /next tìm browseId lyric → /browse đọc lời.
     */
    suspend fun youtubeTimed(videoId: String): Lyrics? =
        YouTubeMusicSource.youtubeTimedLyrics(videoId)

    /** Lời plain từ YouTube Music (musicDescriptionShelfRenderer). */
    suspend fun youtubePlain(videoId: String): Lyrics? =
        YouTubeMusicSource.youtubePlainLyrics(videoId)

    // ---------------------------------------------------------------- Limusic

    /** Nguồn riêng của limusic, khoá theo videoId (lời do cộng đồng đăng lên). */
    private suspend fun limusic(videoId: String, title: String, artist: String, durationMs: Long): Lyrics? {
        val durationSecs = if (durationMs > 0) durationMs / 1000 else ""
        val url = "https://lyrics.limusic.app/v1/lyrics/$videoId" +
            "?title=${urlEncode(title)}&artist=${urlEncode(artist)}&duration=$durationSecs"
        val json = fetchJson(url) as? JSONObject ?: return null
        val linesJson = json.optJSONArray("lines") ?: return null
        val lines = mutableListOf<LyricLine>()
        var plainOnly = true
        for (i in 0 until linesJson.length()) {
            val entry = linesJson.optJSONObject(i) ?: continue
            val text = entry.optString("text")
            if (text.isBlank()) continue
            val timeMs = entry.optLong("time_ms", entry.optLong("timeMs", -1L))
            val endMs = entry.optLong("end_time_ms", entry.optLong("endTimeMs", -1L))
            if (timeMs >= 0) plainOnly = false
            lines += LyricLine(
                timeMs = if (timeMs >= 0) timeMs else null,
                text = text,
                endTimeMs = if (endMs > timeMs) endMs else null
            )
        }
        if (lines.isEmpty()) return null
        return if (plainOnly) {
            Lyrics("limusic", false, emptyList(), lines.joinToString("\n") { it.text })
        } else {
            Lyrics("limusic", true, lines, "")
        }
    }

    // ---------------------------------------------------------------- LyricsPlus

    /** KPOE/Apple Music style: lyrics[] có time (ms) + syllabus[] từng từ. */
    private suspend fun lyricsplus(title: String, artist: String, album: String?, durationMs: Long): Lyrics? {
        val url = buildString {
            append("https://lyricsplus.binimum.org/v2/lyrics/get?title=")
            append(urlEncode(searchTitle(title)))
            if (artist.isNotBlank()) append("&artist=").append(urlEncode(artist))
            if (!album.isNullOrBlank()) append("&album=").append(urlEncode(album))
            if (durationMs > 0) append("&duration=").append(durationMs / 1000)
        }
        val json = fetchJson(url) as? JSONObject ?: return null
        val lyricsArray = json.optJSONObject("data")?.optJSONArray("lyrics") ?: return null
        val lines = mutableListOf<LyricLine>()
        for (i in 0 until lyricsArray.length()) {
            val entry = lyricsArray.optJSONObject(i) ?: continue
            val timeMs = entry.optDouble("time", Double.NaN).toLong()
            if (timeMs <= 0L && i > 0) continue
            val syllabus = entry.optJSONArray("syllabus")
            val text = if (syllabus != null) {
                buildString {
                    for (j in 0 until syllabus.length()) {
                        val syl = syllabus.optJSONObject(j) ?: continue
                        append(syl.optString("text"))
                    }
                }.trim()
            } else {
                entry.optString("text").trim()
            }
            if (text.isNotBlank()) lines += LyricLine(timeMs, text)
        }
        if (lines.size < 2) return null
        // KPOE trả theo ms tuyệt đối; đối chiếu tổng thời lượng nếu biết.
        val meta = json.optJSONObject("data")?.optJSONObject("metadata")
        val total = parseTimeToMs(meta?.optString("totalDuration").orEmpty())
        if (durationMs > 0 && total > 0 && kotlin.math.abs(total - durationMs) > MATCH_TOLERANCE_MS) {
            return null
        }
        return Lyrics("lyricsplus", true, lines, "")
    }

    // ---------------------------------------------------------------- Unison

    /** `?v={videoId}` → data.lyrics dạng TTML/LRC/plain theo data.format. */
    private suspend fun unison(videoId: String): Lyrics? {
        val url = "https://unison.betterlyrics.org/lyrics?v=$videoId"
        val json = fetchJson(url) as? JSONObject ?: return null
        val data = json.optJSONObject("data") ?: return null
        val raw = data.optString("lyrics")
        if (raw.isBlank()) return null
        return parseLyricsText(raw, "unison")
    }

    // ---------------------------------------------------------------- Boidu

    /** Better Lyrics: `?s=&a=&d=&al=`; hai lần — có album rồi không album. */
    private suspend fun boidu(title: String, artist: String, album: String?, durationMs: Long): Lyrics? {
        if (durationMs <= 0) return null
        val secs = durationMs / 1000
        val urls = listOf(
            buildString {
                append("https://lyrics-api.boidu.dev/getLyrics?s=").append(urlEncode(title))
                append("&a=").append(urlEncode(artist))
                append("&d=").append(secs)
                if (!album.isNullOrBlank()) append("&al=").append(urlEncode(album))
            },
            "https://lyrics-api.boidu.dev/getLyrics?s=${urlEncode(title)}&a=${urlEncode(artist)}&d=$secs",
        )
        for (url in urls) {
            val json = fetchJson(url) ?: continue
            val raw = when {
                json is JSONObject && json.optString("syncedLyrics").isNotBlank() -> json.optString("syncedLyrics")
                json is JSONObject && json.optString("lyrics").isNotBlank() -> json.optString("lyrics")
                json is JSONObject && json.optString("lrc").isNotBlank() -> json.optString("lrc")
                json is JSONObject && json.optString("ttml").isNotBlank() -> json.optString("ttml")
                else -> null
            } ?: continue
            parseLyricsText(raw, "boidu")?.let { return it }
        }
        return null
    }

    // ---------------------------------------------------------------- LRCLIB

    /** LRCLIB: /get khớp chính xác → /search chọn synced có duration gần nhất (±5s). */
    suspend fun lrclib(title: String, artist: String, album: String?, durationMs: Long): Lyrics? {
        val secs = if (durationMs > 0) durationMs / 1000 else null
        val encodedTitle = urlEncode(title)
        val encodedArtist = urlEncode(artist)
        val encodedAlbum = album?.takeIf { it.isNotBlank() }?.let { urlEncode(it) }

        // /get là endpoint khớp CHÍNH XÁC: album sai một chữ cũng 404. Bài YouTube đa
        // số không có album tin cậy ("YouTube Music") — thử KHÔNG album trước, trượt
        // mới thử kèm album.
        val exactBase = buildString {
            append("https://lrclib.net/api/get?track_name=").append(encodedTitle)
            if (encodedArtist.isNotBlank()) append("&artist_name=").append(encodedArtist)
            if (secs != null) append("&duration=").append(secs)
        }
        (fetchJson(exactBase) as? JSONObject)?.let { return toLyrics(it, durationMs) }
        if (encodedAlbum != null) {
            (fetchJson("$exactBase&album_name=$encodedAlbum") as? JSONObject)
                ?.let { return toLyrics(it, durationMs) }
        }

        if (secs == null) return null
        val searchUrl = "https://lrclib.net/api/search?track_name=$encodedTitle" +
            (if (encodedArtist.isNotBlank()) "&artist_name=$encodedArtist" else "")
        val array = fetchJson(searchUrl) as? JSONArray ?: return null
        var best: JSONObject? = null
        var bestDelta = Long.MAX_VALUE
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("syncedLyrics").isBlank()) continue
            val delta = kotlin.math.abs((item.optDouble("duration", 0.0) * 1000).toLong() - durationMs)
            if (delta <= MATCH_TOLERANCE_MS && delta < bestDelta) {
                bestDelta = delta
                best = item
            }
        }
        return best?.let { toLyrics(it, durationMs) }
    }

    private fun toLyrics(item: JSONObject, durationMs: Long): Lyrics? {
        val syncedRaw = item.optString("syncedLyrics")
        val plain = item.optString("plainLyrics")
        if (syncedRaw.isNotBlank()) {
            val lines = parseLyricsText(syncedRaw, "lrclib")?.lines ?: emptyList()
            if (lines.isNotEmpty()) {
                return Lyrics("lrclib", true, lines, plain)
            }
        }
        if (plain.isNotBlank()) {
            return Lyrics("lrclib", false, emptyList(), plain)
        }
        return null
    }

    // ---------------------------------------------------------------- Netease

    /** Netease: POST /api/search/get (ms) rồi /api/song/lyric (lrc + translation). */
    private suspend fun netease(title: String, artist: String, durationMs: Long): Lyrics? {
        if (durationMs <= 0) return null
        val query = urlEncode("$title $artist")
        val form = "s=$query&type=1&limit=5&offset=0"
        val searchHeaders = mapOf(
            "Referer" to "https://music.163.com/",
            "Content-Type" to "application/x-www-form-urlencoded",
            "User-Agent" to UA,
        )
        val (_, _, searchBody) = fetchRaw(
            "https://music.163.com/api/search/get", searchHeaders, form.encodeToByteArray()
        )
        val songs = runCatching { JSONObject(searchBody.decodeToString()).optJSONObject("result") }
            .getOrNull()?.optJSONArray("songs") ?: return null

        var bestId: Long? = null
        var bestDelta = Long.MAX_VALUE
        for (i in 0 until songs.length()) {
            val song = songs.optJSONObject(i) ?: continue
            val delta = kotlin.math.abs(song.optLong("duration") - durationMs)
            if (delta <= MATCH_TOLERANCE_MS && delta < bestDelta) {
                bestDelta = delta
                bestId = song.optLong("id")
            }
        }
        val id = bestId ?: return null
        val (_, _, lyricBody) = fetchRaw(
            "https://music.163.com/api/song/lyric?id=$id&lv=1&kv=1&tv=-1", searchHeaders
        )
        val lyricJson = runCatching { JSONObject(lyricBody.decodeToString()) }.getOrNull() ?: return null
        val lrc = lyricJson.optJSONObject("lrc")?.optString("lyric").orEmpty()
        if (lrc.isBlank()) return null
        return parseLyricsText(lrc, "netease")
    }

    // ---------------------------------------------------------------- QQ Music

    /** QQ Music: smartbox tìm mid → single_song lấy interval (giây) → lyric base64 LRC. */
    private suspend fun qq(title: String, artist: String, durationMs: Long): Lyrics? {
        if (durationMs <= 0) return null
        val headers = mapOf("Referer" to "https://y.qq.com/", "User-Agent" to UA)
        val query = urlEncode("$title $artist")
        val (_, _, boxBody) = fetchRaw(
            "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?format=json&key=$query", headers
        )
        val box = runCatching { JSONObject(boxBody.decodeToString()) }.getOrNull() ?: return null
        val items = box.optJSONObject("data")?.optJSONArray("song")?.optJSONObject(0)
            ?.optJSONArray("itemlist") ?: return null

        val mids = mutableListOf<String>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val mid = item.optString("mid")
            if (mid.isNotBlank()) mids += mid
        }
        if (mids.isEmpty()) return null
        val (_, _, songBody) = fetchRaw(
            "https://c.y.qq.com/v8/fcg-bin/fcg_play_single_song.fcg?format=json&songmid=${mids.joinToString(",")}",
            headers
        )
        val songs = runCatching { JSONObject(songBody.decodeToString()).optJSONArray("data") }.getOrNull() ?: return null
        var bestMid: String? = null
        var bestDelta = Long.MAX_VALUE
        for (i in 0 until songs.length()) {
            val song = songs.optJSONObject(i) ?: continue
            val mid = song.optString("mid")
            val delta = kotlin.math.abs(song.optLong("interval") * 1000 - durationMs)
            if (delta <= MATCH_TOLERANCE_MS && delta < bestDelta) {
                bestDelta = delta
                bestMid = mid
            }
        }
        val mid = bestMid ?: return null
        val (_, _, lyricBody) = fetchRaw(
            "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=$mid&format=json&nobase64=1",
            headers
        )
        val lyricJson = runCatching { JSONObject(lyricBody.decodeToString()) }.getOrNull() ?: return null
        val lrc = lyricJson.optString("lyric")
        if (lrc.isBlank()) return null
        return parseLyricsText(lrc, "qq")
    }

    // ---------------------------------------------------------------- Kugou

    /** Kugou: tìm hash theo keyword → candidates[0] → download fmt=lrc (base64 LRC). */
    private suspend fun kugou(title: String, artist: String, durationMs: Long): Lyrics? {
        if (durationMs <= 0) return null
        val headers = mapOf("User-Agent" to UA)
        val keyword = urlEncode("$title $artist")
        val (_, _, searchBody) = fetchRaw(
            "https://songsearch.kugou.com/song_search_v2?keyword=$keyword&page=1&pagesize=5", headers
        )
        val lists = runCatching {
            JSONObject(searchBody.decodeToString()).optJSONObject("data")?.optJSONArray("lists")
        }.getOrNull() ?: return null
        var bestHash: String? = null
        var bestDelta = Long.MAX_VALUE
        for (i in 0 until lists.length()) {
            val item = lists.optJSONObject(i) ?: continue
            val hash = item.optString("FileHash")
            if (hash.isBlank()) continue
            val delta = kotlin.math.abs(item.optLong("Duration") * 1000 - durationMs)
            if (delta <= MATCH_TOLERANCE_MS && delta < bestDelta) {
                bestDelta = delta
                bestHash = hash
            }
        }
        val hash = bestHash ?: return null
        val (_, _, candBody) = fetchRaw(
            "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&hash=$hash", headers
        )
        val candidate = runCatching {
            JSONObject(candBody.decodeToString()).optJSONArray("candidates")?.optJSONObject(0)
        }.getOrNull() ?: return null
        val id = candidate.optString("id")
        val accessKey = candidate.optString("accesskey")
        if (id.isBlank() || accessKey.isBlank()) return null
        val (_, _, downloadBody) = fetchRaw(
            "https://lyrics.kugou.com/download?ver=1&client=pc&id=$id&accesskey=$accessKey&fmt=lrc",
            headers
        )
        val download = runCatching { JSONObject(downloadBody.decodeToString()) }.getOrNull() ?: return null
        val lrc = download.optString("content")
        if (lrc.isBlank()) return null
        return parseLyricsText(lrc, "kugou")
    }

    // ---------------------------------------------------------------- HTTP + parse

    private fun fetchRaw(
        url: String,
        headers: Map<String, String>,
        body: ByteArray? = null,
    ): Triple<Int, Map<String, List<String>>, ByteArray> {
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (body != null) {
            builder.post(body.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
        }
        return try {
            http.newCall(builder.build()).execute().use { response ->
                Triple(response.code, response.headers.toMultimap(), response.body?.bytes() ?: ByteArray(0))
            }
        } catch (error: Exception) {
            Triple(0, emptyMap(), ByteArray(0))
        }
    }

    private fun fetchJson(url: String): Any? {
        val (code, _, bodyBytes) = fetchRaw(url, mapOf("User-Agent" to UA))
        if (code !in 200..299 || bodyBytes.isEmpty()) return null
        val text = bodyBytes.decodeToString()
        if (text.isBlank()) return null
        return try {
            JSONObject(text)
        } catch (_: Exception) {
            JSONArray(text)
        }
    }

    /**
     * Parse một chuỗi lời (LRC / TTML / plain) thành [Lyrics]; không parse được thì null.
     * Thứ tự thử: LRC (có mốc thời gian) → TTML/XML (có begin=) → plain.
     */
    fun parseLyricsText(raw: String, source: String): Lyrics? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null

        val lrcLines = Lrc.parse(trimmed)
        if (lrcLines.any { it.timeMs != null }) {
            return Lyrics(source, true, lrcLines, "")
        }

        if (trimmed.contains("<p ") && trimmed.contains("begin=")) {
            val ttmlLines = parseTtml(trimmed)
            if (ttmlLines.isNotEmpty()) {
                return Lyrics(source, true, ttmlLines, "")
            }
        }

        // Plain: trả nguyên văn (UI tự giới hạn số dòng hiển thị).
        val plainText = trimmed
        return Lyrics(source, false, emptyList(), plainText)
    }

    /**
     * TTML/Apple AAML ở mức phổ biến: mỗi `<p begin="...">…</p>` là một dòng; thời gian
     * hỗ trợ H:MM:SS.mmm / MM:SS.mmm / giây lẻ; nội dung bỏ tag, tách từ cách nhau bằng
     * khoảng trắng.
     */
    private fun parseTtml(ttml: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        // Bắt cả khối thuộc tính rồi tự đọc begin/end. Viết `begin="..."[^>]*(?:end="...")?`
        // không chạy: `[^>]*` tham lam nuốt luôn phần `end=` nên nhóm thứ hai luôn rỗng.
        val pBlock = Regex("""<p\b([^>]*)>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
        val attr = Regex("""\b(begin|end)\s*=\s*"([^"]+)"""")
        for (match in pBlock.findAll(ttml)) {
            var beginRaw: String? = null
            var endRaw: String? = null
            for (a in attr.findAll(match.groupValues[1])) {
                if (a.groupValues[1] == "begin") beginRaw = a.groupValues[2] else endRaw = a.groupValues[2]
            }
            val timeMs = parseTimeToMs(beginRaw.orEmpty())
            if (timeMs <= 0L) continue
            val endMs = parseTimeToMs(endRaw.orEmpty())
            val text = match.groupValues[2]
                .replace(Regex("<[^>]+>"), " ")
                .replace("&amp;", "&").replace("&apos;", "'").replace("&#39;", "'")
                .replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isNotEmpty()) {
                lines += LyricLine(timeMs, text, if (endMs > timeMs) endMs else null)
            }
        }
        return lines.sortedBy { it.timeMs }
    }

    /** Parse thời gian: H:MM:SS.mmm / MM:SS.mmm / SS.mmm / ms trần. */
    fun parseTimeToMs(raw: String): Long {
        val text = raw.trim()
        if (text.isBlank()) return 0L
        text.toLongOrNull()?.let { return it }
        val parts = text.split(":")
        val seconds = parts.last().toDoubleOrNull() ?: return 0L
        val minutes = parts.getOrNull(parts.size - 2)?.toLongOrNull() ?: 0L
        val hours = if (parts.size >= 3) parts.first().toLongOrNull() ?: 0L else 0L
        return ((hours * 3600 + minutes * 60 + seconds) * 1000).toLong()
    }

    private fun searchTitle(title: String): String =
        title.substringBefore("|").replace(Regex("\\([^)]*\\)|\\[[^]]*]"), "").trim()

    private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

/** Parser LRC dùng chung (một dòng có thể mang nhiều mốc `[mm:ss.xx]`). */
object Lrc {
    val TIME_TAG = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")

    fun parse(lrc: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        for (raw in lrc.lineSequence()) {
            var rest = raw.trim()
            if (rest.isEmpty()) continue

            val stamps = mutableListOf<Long>()
            while (true) {
                val match = TIME_TAG.matchAt(rest, 0) ?: break
                val minutes = match.groupValues[1].toLong()
                val seconds = match.groupValues[2].toLong()
                val fraction = fractionToMs(match.groupValues[3])
                stamps += (minutes * 60 + seconds) * 1000 + fraction
                rest = rest.substring(match.value.length).trimStart()
            }
            if (stamps.isEmpty()) continue
            if (rest.isEmpty()) continue
            for (timeMs in stamps) out += LyricLine(timeMs, rest)
        }
        return out.sortedBy { it.timeMs ?: 0L }
    }

    private fun fractionToMs(digits: String): Long = when (digits.length) {
        0 -> 0L
        1 -> digits.toLong() * 100
        2 -> digits.toLong() * 10
        else -> digits.take(3).toLong()
    }
}
