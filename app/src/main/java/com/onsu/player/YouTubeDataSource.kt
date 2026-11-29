package com.onsu.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.onsu.data.remote.YouTubeMusicSource
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Nguồn dữ liệu đọc byte từ URL của googlevideo (nguồn YouTube).
 *
 * **Vì sao không dùng `DefaultHttpDataSource` của Media3?** Vì nó sẽ 403:
 *
 * - Ở `position == 0` nó gửi GET trần, không kèm Range — googlevideo trả 403.
 * - Khi tua, nó gửi `Range: bytes=<pos>-` (range mở) — cũng 403.
 *
 * Chỉ **bounded range** (`bytes=X-Y`) mới được phục vụ. Đó cũng là lý do
 * `limusic` dựng một proxy loopback riêng cho mpv (`audioproxy.rs`): ffmpeg
 * không chia được chunk đọc, còn ở đây thì tay được.
 *
 * Kích thước chunk 256 KiB là ngưỡng đo được: range lớn hơn bị 403.
 */
class YouTubeDataSource(
    private val client: OkHttpClient
) : DataSource {

    private var url: String = ""
    private var totalLength: Long = C.LENGTH_UNSET.toLong()
    private var position: Long = 0L
    private var chunk: ByteArray = EMPTY
    private var chunkOffset: Int = 0
    private var headers: Map<String, List<String>> = emptyMap()

    override fun addTransferListener(transferListener: TransferListener) = Unit

    override fun getUri(): Uri? = if (url.isBlank()) null else Uri.parse(url)

    override fun open(dataSpec: DataSpec): Long {
        url = dataSpec.uri.toString()
        position = dataSpec.position
        chunk = EMPTY
        chunkOffset = 0
        // Mỗi lần open là một nguồn mới: không xoá thì độ dài/header của bài trước
        // còn sót lại và Media3 tưởng bài mới cũng dài bằng thế.
        totalLength = C.LENGTH_UNSET.toLong()
        headers = emptyMap()
        fetchChunk()
        // Tổng dung lượng lấy từ Content-Range của chunk đầu: Media3 cần nó để
        // biết khi nào hết bài, và để tua. Trả về phần còn lại kể từ [position]
        // (mở giữa bài thì ngắn hơn), đúng như `DataSource.open` quy ước; và
        // tôn trọng `dataSpec.length` khi caller đã giới hạn sẵn.
        val requested = dataSpec.length
        if (requested != C.LENGTH_UNSET.toLong()) return requested
        return if (totalLength > 0L) (totalLength - position).coerceAtLeast(0L) else C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (chunkOffset >= chunk.size) {
            if (totalLength > 0L && position >= totalLength) return C.RESULT_END_OF_INPUT
            fetchChunk()
            if (chunkOffset >= chunk.size) return C.RESULT_END_OF_INPUT
        }
        val count = minOf(length, chunk.size - chunkOffset)
        System.arraycopy(chunk, chunkOffset, buffer, offset, count)
        chunkOffset += count
        position += count
        return count
    }

    override fun getResponseHeaders(): Map<String, List<String>> = headers

    override fun close() {
        chunk = EMPTY
        chunkOffset = 0
    }

    /**
     * Tải chunk kế tiếp bằng bounded range.
     *
     * Chỉ nhận 206: 200 nghĩa là server bỏ qua Range và trả cả file (đúng cái
     * hình dạng bị throttle), còn 403 nghĩa là URL bị cắt.
     */
    private fun fetchChunk() {
        val end = position + CHUNK - 1
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=" + position + "-" + end)
            .header("Accept-Encoding", "identity")
            .header("User-Agent", YouTubeMusicSource.USER_AGENT)
            .header("Referer", "https://www.youtube.com/")
            .build()

        client.newCall(request).execute().use { response ->
            headers = response.headers.toMultimap()
            if (response.code == 403) {
                throw IOException(
                    "YouTube refused this stream (403). " +
                        "The track is probably only partially available."
                )
            }
            if (response.code != 206) {
                throw IOException("Unexpected HTTP " + response.code + " while streaming from YouTube.")
            }
            val body = response.body?.bytes() ?: EMPTY
            val total = response.header("Content-Range")
                ?.substringAfter('/')
                ?.trim()
                ?.toLongOrNull()
            if (total != null && total > 0L) totalLength = total
            chunk = body
            chunkOffset = 0
        }
    }

    companion object {
        /** 256 KiB — ngưỡng range đo được; lớn hơn thì googlevideo trả 403. */
        const val CHUNK = 256 * 1024L
        private val EMPTY = ByteArray(0)
    }
}

/**
 * Chọn nguồn dữ liệu theo host của URL.
 *
 * - `*.googlevideo.com` (YouTube): [YouTubeDataSource] — bounded range.
 * - Mọi host khác (bài đã tải, `content://` trong máy): HTTP client mặc định của Media3.
 */
class AdaptiveDataSourceFactory(
    private val fallback: DataSource.Factory,
    private val chunkedClient: OkHttpClient = defaultChunkedClient()
) : DataSource.Factory {

    override fun createDataSource(): DataSource = AdaptiveDataSource(fallback, chunkedClient)

    companion object {
        fun defaultChunkedClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}

class AdaptiveDataSource(
    private val fallbackFactory: DataSource.Factory,
    private val chunkedClient: OkHttpClient
) : DataSource {

    private var active: DataSource? = null
    private val listeners = mutableListOf<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        listeners.add(transferListener)
        active?.addTransferListener(transferListener)
    }

    override fun getUri(): Uri? = active?.getUri()

    override fun open(dataSpec: DataSpec): Long {
        val host = dataSpec.uri.host.orEmpty()
        val source: DataSource = if (host.endsWith("googlevideo.com")) {
            YouTubeDataSource(chunkedClient)
        } else {
            fallbackFactory.createDataSource()
        }
        active = source
        // TransferListener được đăng ký trước lúc open, nên phải chuyển tiếp
        // sang nguồn vừa chọn — nếu không, Media3 không nhận được sự kiện transfer.
        listeners.forEach { source.addTransferListener(it) }
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getResponseHeaders(): Map<String, List<String>> =
        active?.getResponseHeaders() ?: emptyMap()

    override fun close() {
        active?.close()
        active = null
    }
}
