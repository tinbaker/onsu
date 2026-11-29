package com.onsu

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.onsu.data.remote.YouTubeMusicSource
import com.onsu.player.AdaptiveDataSource
import com.onsu.player.YouTubeDataSource
import java.io.IOException
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Test offline cho phần nguồn nhạc YouTube.
 *
 * Toàn bộ test ở đây **không gọi mạng**: mọi request đi qua một [Interceptor]
 * giả lập server, nên không có byte nào ra khỏi máy và kết quả không phụ thuộc
 * YouTube còn sống hay không.
 *
 * Ba nhóm:
 * 1. [YouTubeMusicSource.normalizeMimeType] — hàm thuần, không cần Android.
 * 2. [AdaptiveDataSource] — chọn nguồn dữ liệu theo host.
 * 3. [YouTubeDataSource] — đọc audio bằng bounded range.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class YouTubeDataSourceTest {

    // ---------------------------------------------------------------- nhóm 1

    @Test
    fun `mime type with codecs parameter is reduced to the bare container`() {
        assertEquals(
            "audio/webm",
            YouTubeMusicSource.normalizeMimeType("audio/webm; codecs=\"opus\"")
        )
        assertEquals(
            "audio/mp4",
            YouTubeMusicSource.normalizeMimeType("audio/mp4; codecs=\"mp4a.40.2\"")
        )
    }

    @Test
    fun `mime type matching ignores case`() {
        assertEquals("audio/webm", YouTubeMusicSource.normalizeMimeType("AUDIO/WEBM; codecs=\"opus\""))
        assertEquals("audio/mp4", YouTubeMusicSource.normalizeMimeType("Audio/Mp4"))
    }

    @Test
    fun `plain container mime types are passed through`() {
        assertEquals("audio/mp4", YouTubeMusicSource.normalizeMimeType("audio/mp4"))
        assertEquals("audio/webm", YouTubeMusicSource.normalizeMimeType("audio/webm"))
    }

    @Test
    fun `unknown container keeps its type but loses the parameter list`() {
        // Nhánh else: cắt từ ';' trở đi rồi trim. "audio/ogg" không chứa webm/mp4.
        assertEquals("audio/ogg", YouTubeMusicSource.normalizeMimeType("audio/ogg; codecs=opus"))
        assertEquals("audio/mpeg", YouTubeMusicSource.normalizeMimeType("audio/mpeg ; foo=bar"))
    }

    @Test
    fun `blank mime type yields an empty string`() {
        assertEquals("", YouTubeMusicSource.normalizeMimeType(""))
        assertEquals("", YouTubeMusicSource.normalizeMimeType("   "))
    }

    @Test
    fun `video mime types are mapped onto the audio container`() {
        // Hành vi thật của code: chỉ xét chuỗi con "mp4"/"webm", không xét tiền tố.
        // Ghi lại để nếu ai đổi sang so khớp chặt hơn thì test này báo động.
        assertEquals("audio/mp4", YouTubeMusicSource.normalizeMimeType("video/mp4"))
    }

    // ---------------------------------------------------------------- nhóm 2

    @Test
    fun `googlevideo host is served by the chunked YouTube source`() {
        val fallback = RecordingDataSourceFactory()
        val server = FakeServer { ok206(it) }
        val dataSource = AdaptiveDataSource(fallback, clientWith(server))

        val total = dataSource.open(dataSpec("https://rr1---sn-a5mekn6s.googlevideo.com/videoplayback?itag=251"))

        assertEquals(1_048_576L, total)
        // Không được rơi về nguồn mặc định của Media3: nguồn đó gửi GET trần -> 403.
        assertEquals("googlevideo phải đi qua YouTubeDataSource", 0, fallback.created)
    }

    @Test
    fun `other hosts fall back to the default Media3 source`() {
        val fallback = RecordingDataSourceFactory()
        val server = FakeServer { ok206(it) }
        val dataSource = AdaptiveDataSource(fallback, clientWith(server))

        val total = dataSource.open(dataSpec("https://discoveryprovider.audius.co/v1/tracks/abc/stream"))

        assertEquals(RecordingDataSourceFactory.LENGTH, total)
        assertEquals("host lạ phải dùng nguồn mặc định", 1, fallback.created)
        // Không được chạm vào client của YouTube.
        assertTrue("không nên có request nào tới YouTube client", server.requests.isEmpty())
    }

    @Test
    fun `host routing is a suffix match so prefixes and subdomains both work`() {
        // Ghi lại hành vi thật: điều kiện là endsWith("googlevideo.com"), nên
        // subdomain khớp, còn host chỉ chứa chuỗi đó ở giữa thì không khớp.
        val fallback = RecordingDataSourceFactory()
        val dataSource = AdaptiveDataSource(fallback, clientWith(FakeServer { ok206(it) }))

        dataSource.open(dataSpec("https://googlevideo.com/videoplayback"))
        assertEquals(0, fallback.created)
        dataSource.close()

        dataSource.open(dataSpec("https://notgooglevideo.com.example.org/videoplayback"))
        assertEquals(1, fallback.created)
    }

    // ---------------------------------------------------------------- nhóm 3

    @Test
    fun `open returns the total size from the first partial response`() {
        val server = FakeServer { ok206(it) }
        val dataSource = YouTubeDataSource(clientWith(server))

        val total = dataSource.open(dataSpec(VIDEO_URL))

        assertEquals(1_048_576L, total)
        assertEquals("bytes=0-262143", server.requests.single().header("Range"))
    }

    @Test
    fun `open returns unset length when the server omits Content-Range`() {
        val server = FakeServer { request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(206)
                .message("Partial Content")
                .body(ByteArray(16).toResponseBody(AUDIO))
                .build()
        }
        val dataSource = YouTubeDataSource(clientWith(server))

        assertEquals(C.LENGTH_UNSET.toLong(), dataSource.open(dataSpec(VIDEO_URL)))
    }

    @Test
    fun `read returns the bytes of the fetched chunk`() {
        val body = ByteArray(CHUNK) { 7 }
        val server = FakeServer { ok206(it, body) }
        val dataSource = YouTubeDataSource(clientWith(server))
        dataSource.open(dataSpec(VIDEO_URL))

        val buffer = ByteArray(CHUNK)
        assertEquals(CHUNK, dataSource.read(buffer, 0, buffer.size))
        assertEquals(7.toByte(), buffer[0])
        assertEquals(7.toByte(), buffer[CHUNK - 1])
    }

    @Test
    fun `read honours the caller offset`() {
        val body = ByteArray(CHUNK) { 9 }
        val dataSource = YouTubeDataSource(clientWith(FakeServer { ok206(it, body) }))
        dataSource.open(dataSpec(VIDEO_URL))

        val buffer = ByteArray(16)
        val read = dataSource.read(buffer, offset = 4, length = 8)

        assertEquals(8, read)
        assertEquals(0.toByte(), buffer[0])
        assertEquals(9.toByte(), buffer[4])
        assertEquals(9.toByte(), buffer[11])
        assertEquals(0.toByte(), buffer[12])
    }

    @Test
    fun `consuming a chunk fetches the next one with a bounded range`() {
        val server = FakeServer { ok206(it) }
        val dataSource = YouTubeDataSource(clientWith(server))
        dataSource.open(dataSpec(VIDEO_URL))

        // Đọc hết chunk đầu (256 KiB).
        val buffer = ByteArray(CHUNK)
        assertEquals(CHUNK, dataSource.read(buffer, 0, buffer.size))
        assertEquals(1, server.requests.size)

        // Byte kế tiếp buộc phải lấy chunk mới, và range phải là bounded.
        assertEquals(1, dataSource.read(ByteArray(1), 0, 1))
        assertEquals(2, server.requests.size)
        assertEquals("bytes=262144-524287", server.requests[1].header("Range"))
    }

    @Test
    fun `every request is a bounded range and carries browser headers`() {
        val server = FakeServer { ok206(it) }
        val dataSource = YouTubeDataSource(clientWith(server))
        dataSource.open(dataSpec(VIDEO_URL))
        dataSource.read(ByteArray(CHUNK), 0, CHUNK)
        dataSource.read(ByteArray(1), 0, 1)

        assertTrue("phải có ít nhất hai request", server.requests.size >= 2)
        for (request in server.requests) {
            val range = request.header("Range").orEmpty()
            assertTrue("Range phải bounded, nhận được: $range", RANGE_PATTERN.matches(range))
            assertEquals("identity", request.header("Accept-Encoding"))
            assertEquals("https://www.youtube.com/", request.header("Referer"))
            assertEquals(YouTubeMusicSource.USER_AGENT, request.header("User-Agent"))
        }
    }

    @Test
    fun `read stops at end of input once the whole file is consumed`() {
        // File chỉ 4 byte -> tổng lấy từ Content-Range là 4.
        val server = FakeServer { request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(206)
                .message("Partial Content")
                .header("Content-Range", "bytes 0-3/4")
                .body(ByteArray(4) { 3 }.toResponseBody(AUDIO))
                .build()
        }
        val dataSource = YouTubeDataSource(clientWith(server))
        assertEquals(4L, dataSource.open(dataSpec(VIDEO_URL)))

        assertEquals(4, dataSource.read(ByteArray(8), 0, 8))
        assertEquals(C.RESULT_END_OF_INPUT, dataSource.read(ByteArray(8), 0, 8))
        // Đã hết file thì không được gọi server thêm lần nào.
        assertEquals(1, server.requests.size)
    }

    @Test
    fun `403 is reported as a refused stream`() {
        val server = FakeServer { request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(403)
                .message("Forbidden")
                .body(ByteArray(0).toResponseBody(null))
                .build()
        }
        val dataSource = YouTubeDataSource(clientWith(server))

        try {
            dataSource.open(dataSpec(VIDEO_URL))
            fail("403 phải ném IOException")
        } catch (expected: IOException) {
            assertTrue(
                "thông điệp phải nhắc 403, nhận được: ${expected.message}",
                expected.message.orEmpty().contains("403")
            )
        }
    }

    @Test
    fun `a 200 response is rejected because the server ignored the range`() {
        // 200 = server trả cả file, đúng hình dạng bị throttle -> phải từ chối.
        val server = FakeServer { request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(ByteArray(8).toResponseBody(AUDIO))
                .build()
        }
        val dataSource = YouTubeDataSource(clientWith(server))

        try {
            dataSource.open(dataSpec(VIDEO_URL))
            fail("200 phải ném IOException")
        } catch (expected: IOException) {
            assertTrue(
                "thông điệp phải nhắc HTTP 200, nhận được: ${expected.message}",
                expected.message.orEmpty().contains("Unexpected HTTP 200")
            )
        }
    }

    @Test
    fun `uri is exposed only after a source has been opened`() {
        val fallback = RecordingDataSourceFactory()
        val dataSource = AdaptiveDataSource(fallback, clientWith(FakeServer { ok206(it) }))

        assertNull("chưa open thì chưa có uri", dataSource.getUri())
        assertEquals(RecordingDataSourceFactory.LENGTH, dataSource.open(dataSpec(AUDIUS_URL)))
        assertEquals(AUDIUS_URL, dataSource.getUri()?.toString())
    }

    @Test
    fun `close resets the chunk so the next open starts from the data spec`() {
        val server = FakeServer { ok206(it) }
        val dataSource = YouTubeDataSource(clientWith(server))
        dataSource.open(dataSpec(VIDEO_URL))
        dataSource.close()

        dataSource.open(dataSpec(VIDEO_URL))

        assertEquals(2, server.requests.size)
        assertEquals("bytes=0-262143", server.requests[1].header("Range"))
    }

    // ------------------------------------------------------------- tiện ích

    /** Chạy request qua client này sẽ không bao giờ mở socket: interceptor chặn hết. */
    private fun clientWith(server: FakeServer): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(server).build()

    private fun dataSpec(url: String): DataSpec =
        DataSpec.Builder().setUri(Uri.parse(url)).build()

    /** Server giả: ghi lại request rồi trả response do test quyết định. */
    private class FakeServer(private val handler: (Request) -> Response) : Interceptor {
        val requests = mutableListOf<Request>()

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            requests.add(request)
            return handler(request)
        }
    }

    private fun ok206(request: Request, body: ByteArray = ByteArray(CHUNK)): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(206)
            .message("Partial Content")
            .header("Content-Range", "bytes 0-262143/1048576")
            .body(body.toResponseBody(AUDIO))
            .build()

    /** Factory giả: ghi lại số lần [createDataSource] được gọi. */
    private class RecordingDataSourceFactory : DataSource.Factory {
        var created = 0
            private set

        override fun createDataSource(): DataSource {
            created++
            return object : DataSource {
                private var uri: Uri? = null

                override fun addTransferListener(transferListener: TransferListener) = Unit

                override fun open(dataSpec: DataSpec): Long {
                    uri = dataSpec.uri
                    return LENGTH
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    C.RESULT_END_OF_INPUT

                override fun getUri(): Uri? = uri

                override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()

                override fun close() = Unit
            }
        }

        companion object {
            const val LENGTH = 4_242L
        }
    }

    private companion object {
        const val CHUNK = 256 * 1024
        const val VIDEO_URL =
            "https://rr1---sn-a5mekn6s.googlevideo.com/videoplayback?itag=251&mime=audio%2Fwebm"
        const val AUDIUS_URL = "https://discoveryprovider.audius.co/v1/tracks/abc/stream"
        val AUDIO = "audio/webm".toMediaType()

        /** `bytes=start-end`, KHÔNG được là range mở `bytes=start-`. */
        val RANGE_PATTERN = Regex("^bytes=\\d+-\\d+$")
    }
}
