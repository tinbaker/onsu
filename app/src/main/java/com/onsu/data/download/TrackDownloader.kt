package com.onsu.data.download

import android.content.Context
import android.net.Uri
import android.util.Log
import com.onsu.data.models.Track
import com.onsu.data.models.TrackSource
import com.onsu.data.remote.YouTubeMusicSource
import com.onsu.i18n.tr
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface DownloadOutcome {
    /**
     * @param uri trỏ tới tệp thật trong thư mục nhạc của máy (`content://` hoặc `file://`).
     */
    data class Success(
        val uri: Uri,
        val displayName: String,
        val fileSizeBytes: Long
    ) : DownloadOutcome

    data class Failure(val message: String) : DownloadOutcome
}

/** Lỗi có sẵn câu tiếng Việt để hiện thẳng cho người dùng. */
class DownloadException(message: String) : IOException(message)

/**
 * Máy chủ đã thu hồi URL phát giữa chừng (HTTP 403 ở chunk thứ n).
 *
 * Tách khỏi [DownloadException] vì đây là lỗi **có thể khắc phục**: URL của YouTube
 * gắn với phiên và hết hạn, nên xin URL mới rồi tải lại thường thành công. Các lỗi
 * khác (404, hết dung lượng, MediaStore từ chối container) thì thử lại chỉ tốn thời
 * gian của người dùng.
 */
class StreamRevokedException(message: String) : IOException(message)

/**
 * Tách phần "lấy byte" khỏi phần "kiểm tra / đặt tên / đưa vào thư viện máy" để test
 * được toàn bộ luồng tải mà không cần mạng.
 */
interface AudioFetcher {
    /** Ghi luồng âm thanh vào [target]; trả về `Content-Type` do máy chủ công bố. */
    suspend fun fetch(url: String, target: File, onProgress: (Float) -> Unit): String?
}

class OkHttpAudioFetcher(
    private val client: OkHttpClient = defaultClient()
) : AudioFetcher {

    override suspend fun fetch(
        url: String,
        target: File,
        onProgress: (Float) -> Unit
    ): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw DownloadException(
                    tr(
                        "The music server returned error ${response.code}. Try again later.",
                        "Máy chủ nhạc trả về lỗi ${response.code}. Thử lại sau."
                    )
                )
            }
            val body = response.body
                ?: throw DownloadException(
                    tr(
                        "The music server returned no audio data.",
                        "Máy chủ không trả về dữ liệu âm thanh."
                    )
                )

            val total = body.contentLength()
            var written = 0L
            var lastReportedPercent = -1

            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0) {
                            val percent = ((written * 100) / total).toInt()
                            // Báo theo bước 5% để không đẩy quá nhiều lần cập nhật UI.
                            if (percent != lastReportedPercent && percent % 5 == 0) {
                                lastReportedPercent = percent
                                onProgress(percent / 100f)
                            }
                        }
                    }
                    output.flush()
                }
            }

            if (written == 0L) throw DownloadException(
                tr("The downloaded file was empty. Try again later.", "Tệp tải về rỗng. Thử lại sau.")
            )
            response.header("Content-Type")
        }
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
        const val USER_AGENT = "OnsuMusic/1.0 (Android; Media3)"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}

/**
 * Tải audio từ URL của googlevideo (nguồn YouTube).
 *
 * GET trần bị 403 — phải dùng **bounded range**, giống hệt tầng phát
 * ([com.onsu.player.YouTubeDataSource]).
 *
 * Lưu ý: URL YouTube chỉ phục vụ khoảng 1 MiB đầu file khi thiếu poToken, nên
 * phần lớn bài sẽ bị cắt. Trường hợp đó báo lỗi rõ ràng thay vì lưu một tệp
 * nửa vời vào thư viện.
 */
class YouTubeAudioFetcher(
    private val client: OkHttpClient = defaultClient()
) : AudioFetcher {

    override suspend fun fetch(
        url: String,
        target: File,
        onProgress: (Float) -> Unit
    ): String? = withContext(Dispatchers.IO) {
        var position = 0L
        var total = 0L
        var contentType: String? = null
        var lastReportedPercent = -1

        target.outputStream().use { output ->
            while (true) {
                // Kẹp `end` vào byte cuối cùng của tệp. Không kẹp thì chunk cuối xin vượt
            // quá độ dài thật, và googlevideo trả 206 với `Content-Length` của khoảng
            // đã xin nhưng chỉ gửi phần có thật rồi đóng kết nối — OkHttp ném
            // `ProtocolException: unexpected end of stream`, đúng lỗi làm tải hỏng ở
            // những bài có dung lượng không chia hết cho 256 KiB.
            val end = if (total > 0L) {
                minOf(position + CHUNK - 1, total - 1)
            } else {
                position + CHUNK - 1
            }
                val request = Request.Builder()
                    .url(url)
                    .header("Range", "bytes=" + position + "-" + end)
                    .header("Accept-Encoding", "identity")
                    .header("User-Agent", YouTubeMusicSource.USER_AGENT)
                    .header("Referer", "https://www.youtube.com/")
                    .build()

                val response = client.newCall(request).execute()
                val code = response.code
                if (code == 403) {
                    response.close()
                    // 403 giữa chừng = URL bị thu hồi (hết hạn, hoặc googlevideo đổi
                    // policy cho phiên này). Nơi gọi sẽ xin URL mới và thử lại một lần.
                    throw StreamRevokedException(
                        "YouTube revoked the stream URL after $position bytes."
                    )
                }
                if (code != 206) {
                    response.close()
                    throw DownloadException(
                        tr(
                            "The music server returned error " + code + ". Try again later.",
                            "Máy chủ nhạc trả về lỗi " + code + ". Thử lại sau."
                        )
                    )
                }

                response.use { resp ->
                    if (contentType == null) contentType = resp.header("Content-Type")
                    val chunkTotal = resp.header("Content-Range")
                        ?.substringAfter('/')
                        ?.trim()
                        ?.toLongOrNull()
                    if (chunkTotal != null && chunkTotal > 0L) total = chunkTotal

                    val body = resp.body ?: throw DownloadException(
                        tr(
                            "The music server returned no audio data.",
                            "Máy chủ không trả về dữ liệu âm thanh."
                        )
                    )
                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            position += read
                            if (total > 0L) {
                                val percent = ((position * 100) / total).toInt().coerceIn(0, 100)
                                if (percent != lastReportedPercent && percent % 5 == 0) {
                                    lastReportedPercent = percent
                                    onProgress(percent / 100f)
                                }
                            }
                        }
                    }
                }

                // Không biết tổng dung lượng thì không có cách nào biết đã tải đủ:
                // dừng sau chunk đầu thay vì quay vòng vô hạn.
                if (total <= 0L) break
                if (position >= total) break
            }
        }
        contentType
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024

        /** 256 KiB — ngưỡng range đo được; range lớn hơn bị googlevideo từ chối. */
        private const val CHUNK = 256 * 1024L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}

/**
 * Tải một bài online về máy.
 *
 * Byte được ghi vào tệp tạm trong bộ nhớ riêng của app, kiểm tra xong mới đưa sang
 * thư mục `Music/Onsu` của máy qua [DownloadPublisher]. Nhờ vậy một lần tải bị ngắt
 * giữa đường không để lại tệp hỏng trong thư viện nhạc, và bản ghi Room chỉ được thêm
 * sau khi tệp đã nằm đúng chỗ.
 */
class TrackDownloader(
    private val context: Context,
    private val fetcher: AudioFetcher = OkHttpAudioFetcher(),
    private val publisher: DownloadPublisher = MediaStorePublisher(context),
    private val youTubeFetcher: AudioFetcher = YouTubeAudioFetcher()
) {
    suspend fun download(track: Track, onProgress: (Float) -> Unit = {}): DownloadOutcome {
        if (track.source == TrackSource.LOCAL) {
            return DownloadOutcome.Failure("Bài này đã nằm trong máy rồi.")
        }
        if (track.source == TrackSource.YOUTUBE) {
            return downloadYouTube(track, onProgress)
        }
        if (track.audioUrl.isBlank()) {
            return DownloadOutcome.Failure("Bài này không có đường dẫn phát trực tuyến.")
        }

        val directory = DownloadStore.cacheDirectory(context)
        val temp = File(directory, "${DownloadStore.sanitize(track.id)}.part")
        temp.delete()

        return try {
            val contentType = fetcher.fetch(track.audioUrl, temp) { onProgress(it) }

            if (!looksLikeAudio(temp)) {
                temp.delete()
                return DownloadOutcome.Failure(
                    "Máy chủ trả về dữ liệu không phải âm thanh — bài có thể đã bị gỡ."
                )
            }

            // MediaStore chỉ nhận bốn container; cái khác (webm/matroska) làm
            // `insert()` ném ngoại lệ thô.
            //
            // Ba trường hợp, ba cách xử lý khác nhau:
            //  - container nhận được  -> ghi với đúng MIME đó;
            //  - máy chủ **không nói gì** -> mặc định mp3, đúng như trước (luồng này
            //    chỉ phục vụ nguồn cũ; URL của chúng gần như luôn là mp3);
            //  - máy chủ **nói rõ** một container không nhận được -> báo lỗi. Ghi byte
            //    webm dưới nhãn `.mp3` sẽ tạo ra một tệp trông hợp lệ nhưng hỏng khi
            //    mở bằng ứng dụng khác, tệ hơn là nói thật là không lưu được.
            val declared = contentType?.substringBefore(';')?.trim().orEmpty()
            val mime = DownloadStore.containerMime(contentType, track.audioUrl)
            if (mime == null && declared.isNotBlank()) {
                temp.delete()
                return DownloadOutcome.Failure(
                    tr(
                        "This track is only served in a format Android can't save ($declared).",
                        "Bài này chỉ có ở định dạng Android không lưu được ($declared)."
                    )
                )
            }
            val container = mime ?: AUDIO_MPEG
            val extension = DownloadStore.extensionForContainer(container)
            val request = PublishRequest(
                displayName = DownloadStore.fileName(track.artist, track.title, extension),
                mimeType = container,
                title = track.title,
                artist = track.artist,
                album = track.album
            )
            val published = publisher.publish(temp, request)
            temp.delete()

            onProgress(1f)
            // Đăng ký ngay để lần phát kế tiếp đọc từ tệp trên máy; repository ghi bản
            // ghi Room tương ứng để danh sách "Đã tải" còn nguyên sau khi mở lại app.
            DownloadStore.register(track.id, published.uri.toString())
            DownloadOutcome.Success(published.uri, published.displayName, published.fileSizeBytes)
        } catch (error: CancellationException) {
            temp.delete()
            throw error
        } catch (error: Exception) {
            temp.delete()
            Log.w(TAG, "Download failed for ${track.id}: ${error.message}", error)
            DownloadOutcome.Failure(friendlyMessage(error))
        }
    }

    /**
     * Tải bài YouTube.
     *
     * URL phát của YouTube sống chừng 6 giờ và phải lấy lại từ `/player`, nên
     * không dùng `audioUrl` đã lưu — bài tìm kiếm được còn `audioUrl` rỗng.
     *
     * Dùng [YouTubeMusicSource.resolveDownloadStream] chứ không phải bản dùng cho
     * trình phát: bản đó ưu tiên `audio/mp4`, container duy nhất mà
     * `MediaStore.Audio` nhận trên Android 10+. Định dạng nghe tốt nhất của YouTube
     * là `audio/webm` (Opus), và `insert()` với MIME đó ném
     * `IllegalArgumentException: Unsupported MIME type` — lỗi xảy ra **sau khi đã
     * tải xong toàn bộ byte**, nên người dùng chỉ thấy "tải thất bại" mà không rõ vì sao.
     */
    private suspend fun downloadYouTube(
        track: Track,
        onProgress: (Float) -> Unit
    ): DownloadOutcome {
        val directory = DownloadStore.cacheDirectory(context)
        val temp = File(directory, DownloadStore.sanitize(track.id) + ".part")

        // Hai lần thử. Lần đầu dùng URL trong cache (nếu vừa phát bài này thì đã có);
        // nếu URL đó bị từ chối giữa chừng thì xin URL mới và thử lại **một** lần.
        // Không lặp vô hạn: một bài thật sự không tải được sẽ biến thành vòng request.
        for (attempt in 0..1) {
            val stream = if (attempt == 0) {
                YouTubeMusicSource.resolveDownloadStream(track.sourceId)
            } else {
                YouTubeMusicSource.refreshDownloadStream(track.sourceId)
            } ?: return DownloadOutcome.Failure(
                tr(
                    "YouTube wouldn't serve this track right now.",
                    "YouTube không phục vụ bài này lúc này."
                )
            )

            // URL bị cap chỉ phục vụ ~1 MiB đầu file. Tải tiếp chắc chắn nhận 403 sau
            // vài chunk, và người dùng chỉ thấy "tải thất bại" sau khi chờ. Nói ngay.
            if (stream.capped) {
                return DownloadOutcome.Failure(
                    tr(
                        "YouTube is only serving part of this track right now, so it can't be saved. Try again later.",
                        "YouTube hiện chỉ phục vụ một phần bài này nên không lưu được. Thử lại sau."
                    )
                )
            }

            temp.delete()
            // `null` = lỗi 403 giữa chừng, thứ có thể khắc phục bằng URL mới. Lỗi khác
            // (hết dung lượng, MediaStore từ chối container) đã thành `Failure` rồi —
            // thử lại cũng vô ích nên trả luôn.
            val outcome = fetchAndPublish(track, stream, temp, onProgress)
            if (outcome != null) return outcome
        }

        temp.delete()
        return DownloadOutcome.Failure(
            tr(
                "YouTube stopped serving this track partway through. Try again later.",
                "YouTube ngừng phục vụ bài này giữa chừng. Thử lại sau."
            )
        )
    }

    /**
     * Tải một URL đã resolve rồi đưa tệp vào thư mục nhạc.
     *
     * **Tách rõ hai giai đoạn**, vì chúng cần cách xử lý lỗi khác nhau:
     *
     *  - *Lấy byte* (`youTubeFetcher.fetch`): mọi `IOException` ở đây là lỗi mạng —
     *    kết nối bị cắt, stream bị thu hồi, gói tin hỏng. URL mới thường tải trọn, nên
     *    trả `null` để nơi gọi thử lại một lần.
     *  - *Ghi vào thư mục nhạc* (`publisher.publish`): lỗi ở đây là hết dung lượng hoặc
     *    MediaStore từ chối — thử lại chỉ tốn thời gian của người dùng, nên trả
     *    `Failure` luôn.
     *
     * Gộp hai giai đoạn vào một `try` như bản trước thì một lỗi MediaStore cũng bị coi
     * là "thử lại xem sao", và ngược lại một cú đứt mạng bị báo thành lỗi vĩnh viễn.
     *
     * @return kết quả, hoặc `null` khi lỗi nằm ở giai đoạn lấy byte (có thể thử lại).
     */
    private suspend fun fetchAndPublish(
        track: Track,
        stream: YouTubeMusicSource.YouTubeStream,
        temp: File,
        onProgress: (Float) -> Unit
    ): DownloadOutcome? {
        val contentType = try {
            youTubeFetcher.fetch(stream.url, temp) { onProgress(it) }
        } catch (error: CancellationException) {
            temp.delete()
            throw error
        } catch (error: IOException) {
            temp.delete()
            Log.w(
                TAG,
                "Fetching bytes for " + track.id + " failed (" + error.javaClass.simpleName +
                    ": " + error.message + "); will retry with a fresh URL"
            )
            return null
        }

        return try {
            if (!looksLikeAudio(temp)) {
                temp.delete()
                return DownloadOutcome.Failure(
                    "Máy chủ trả về dữ liệu không phải âm thanh — bài có thể đã bị gỡ."
                )
            }

            // Container phải là loại MediaStore nhận, không chỉ là "nghe được".
            // Kiểm ở đây (trước khi ghi vào thư mục nhạc) thì lỗi còn đọc được là
            // "định dạng này chưa hỗ trợ"; để nó ném ở `insert()` thì thông báo chỉ
            // còn là ngoại lệ thô của hệ thống.
            val detected = DownloadStore.containerMime(contentType, stream.url)
            if (detected == null) {
                temp.delete()
                return DownloadOutcome.Failure(
                    tr(
                        "YouTube only offered this track in a format Android can't save. Try another track.",
                        "YouTube chỉ có bài này ở định dạng Android không lưu được. Thử bài khác."
                    )
                )
            }

            val extension = DownloadStore.extensionForContainer(detected)
            val request = PublishRequest(
                displayName = DownloadStore.fileName(track.artist, track.title, extension),
                mimeType = detected,
                title = track.title,
                artist = track.artist,
                album = track.album
            )
            val published = publisher.publish(temp, request)
            temp.delete()

            onProgress(1f)
            DownloadStore.register(track.id, published.uri.toString())
            DownloadOutcome.Success(published.uri, published.displayName, published.fileSizeBytes)
        } catch (error: CancellationException) {
            temp.delete()
            throw error
        } catch (error: Exception) {
            temp.delete()
            Log.w(TAG, "Saving " + track.id + " failed: " + error.message, error)
            DownloadOutcome.Failure(friendlyMessage(error))
        }
    }

    private fun friendlyMessage(error: Exception): String = when (error) {
        is DownloadException -> error.message ?: tr(
            "Couldn't download this track. Try again later.",
            "Tải bài này thất bại. Thử lại sau."
        )
        is IOException -> tr(
            "Couldn't reach the music server. Check your connection and try again.",
            "Không kết nối được tới máy chủ nhạc. Kiểm tra mạng rồi thử lại."
        )
        else -> tr(
            "Couldn't download this track. Try again later.",
            "Tải bài này thất bại. Thử lại sau."
        )
    }

    /**
     * Kiểm tra tệp tải về có thật là audio, không chỉ tin mã trạng thái HTTP.
     *
     * googlevideo có thể trả JSON lỗi kèm HTTP 200 (hoặc trang HTML chặn bot), nên
     * phải xem vài byte đầu thật sự. Không có bước này, một tệp JSON vài KB sẽ được
     * lưu vào thư mục nhạc và hiện trong "Đã tải" nhưng không phát được.
     */
    private fun looksLikeAudio(file: File): Boolean {
        if (!file.exists() || file.length() < MIN_AUDIO_BYTES) return false
        val head = ByteArray(HEAD_SNIFF_BYTES)
        val read = file.inputStream().use { it.read(head) }
        if (read <= 0) return false
        val firstChar = head.take(read)
            .map { it.toInt().toChar() }
            .firstOrNull { !it.isWhitespace() }
            ?: return false
        return firstChar != '{' && firstChar != '<'
    }

    companion object {
        private const val TAG = "TrackDownloader"
        private const val MIN_AUDIO_BYTES = 1024L
        private const val HEAD_SNIFF_BYTES = 64

        /** Mặc định khi máy chủ không công bố `Content-Type` — cùng mặc định cũ. */
        private const val AUDIO_MPEG = "audio/mpeg"
    }
}
