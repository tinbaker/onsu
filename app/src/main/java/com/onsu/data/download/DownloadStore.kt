package com.onsu.data.download

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Bảng tra cứu "bài này đã có tệp trên máy hay chưa" + cách đặt tên tệp.
 *
 * Từ bản này tệp không còn nằm trong bộ nhớ riêng của app: nó được đưa vào thư mục
 * `Music/Onsu` của máy (xem [MediaStorePublisher]), nên giá trị lưu lại là `Uri`
 * (`content://…` trên Android 10+, `file://…` trên máy cũ) chứ không phải `File`.
 *
 * [uris] là bản sao trong RAM, nạp từ Room lúc khởi động
 * (`MusicRepository.refreshDownloadRegistry`) để `MediaItemBuilder` chọn được tệp
 * cục bộ mà không phải truy vấn database trên main thread.
 */
object DownloadStore {
    /** Tên thư mục con trong `Music/` của máy. */
    const val FOLDER_NAME = "Onsu"

    /** Đường dẫn tương đối dùng cho MediaStore (Android 10+). */
    const val RELATIVE_PATH = "Music/$FOLDER_NAME"

    private const val MAX_NAME_LENGTH = 80
    private const val TEMP_DIR = "onsu_download"

    private val uris = ConcurrentHashMap<String, String>()

    /** Tên tệp chỉ gồm ký tự an toàn, dùng cho tệp tạm và id lạ từ API. */
    fun sanitize(value: String): String {
        val cleaned = value.map { char ->
            // Không cho '.' để id kiểu "../../x" không tạo ra đường dẫn thoát thư mục.
            if (char.isLetterOrDigit() || char == '-' || char == '_') char else '_'
        }.joinToString("")
        return cleaned.take(MAX_NAME_LENGTH).ifBlank { "track" }
    }

    /**
     * Tên tệp hiển thị trong ứng dụng quản lý tệp: `Nghệ sĩ - Tên bài.mp3`.
     *
     * Giữ dấu tiếng Việt (người dùng đọc được), chỉ thay những ký tự hệ thống tệp
     * không cho phép.
     */
    fun fileName(artist: String, title: String, extension: String): String {
        val raw = listOf(artist.trim(), title.trim())
            .filter { it.isNotBlank() }
            .joinToString(" - ")
            .ifBlank { "Onsu" }
        val safe = raw.map { char ->
            if (char.isLetterOrDigit() || char == ' ' || char == '-' || char == '_' || char == '.') {
                char
            } else {
                '_'
            }
        }.joinToString("")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .take(MAX_NAME_LENGTH)
            .ifBlank { "Onsu" }
        return "$safe.$extension"
    }

    /** Thư mục tạm (bộ nhớ riêng) — chỉ tồn tại trong lúc tải. */
    fun cacheDirectory(context: Context): File =
        File(context.cacheDir, TEMP_DIR).apply { if (!exists()) mkdirs() }

    /**
     * Tệp của bản ghi v3 (nằm trong bộ nhớ riêng của app).
     * Chỉ dùng để chuyển những bài đã tải trước khi nâng cấp sang thư mục Music.
     */
    fun legacyFile(context: Context, fileName: String): File? {
        if (fileName.isBlank()) return null
        val base = context.getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC)
            ?: context.filesDir
        return File(File(base, LEGACY_DIR), fileName)
    }

    fun register(trackId: String, uri: String) {
        uris[trackId] = uri
    }

    /**
     * MIME thật của tệp tải về, hoặc `null` nếu MediaStore không nhận container đó.
     *
     * **Vì sao phải lọc:** `MediaStore.Audio.Media.insert()` từ chối những MIME
     * không nằm trong danh sách của nó bằng `IllegalArgumentException: Unsupported
     * MIME type` — đo trên Android 14 thì `audio/webm` bị từ chối, còn `audio/mp4`,
     * `audio/mpeg`, `audio/ogg`, `audio/flac` đều nhận. Trả `null` ở đây để nơi gọi
     * báo một câu đọc được, thay vì để ngoại lệ thô của hệ thống lọt ra UI.
     *
     * Tham số `contentType` là thứ máy chủ công bố (có thể kèm `; codecs="opus"`),
     * nên phải cắt ở dấu `;` trước khi so.
     */
    fun containerMime(contentType: String?, url: String): String? {
        val declared = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (declared in SUPPORTED_MIME) return declared

        // Máy chủ **có** nói nhưng nói một container không nhận được: trả `null`,
        // KHÔNG rơi về đuôi URL. URL của YouTube là `.../videoplayback?...` không có
        // đuôi, nhưng URL của nguồn khác có thể kết thúc bằng `.mp3` trong khi nội
        // dung thật là webm — đoán theo đuôi ở đây sẽ ghi byte webm dưới nhãn m4a/mp3,
        // tạo ra tệp trông hợp lệ nhưng hỏng khi mở bằng ứng dụng khác.
        if (declared.isNotBlank()) return null

        // Máy chủ không công bố gì: mới được đoán theo đuôi URL, và chỉ khi đuôi khớp
        // một container hỗ trợ — không đoán bừa thành mp3.
        val extension = url.substringBefore('?').substringAfterLast('.', "").lowercase()
        return SUPPORTED_EXTENSION_TO_MIME[extension]
    }

    /** Đuôi tệp tương ứng MIME đã được [containerMime] xác nhận. */
    fun extensionForContainer(mime: String): String = when (mime.lowercase()) {
        "audio/mp4" -> "m4a"
        "audio/mpeg" -> "mp3"
        "audio/ogg" -> "ogg"
        "audio/flac" -> "flac"
        else -> "m4a"
    }

    fun unregister(trackId: String) {
        uris.remove(trackId)
    }

    /** `Uri` của tệp đã tải, null nếu bài chưa được tải về máy. */
    fun uriFor(trackId: String): Uri? = uris[trackId]?.takeIf { it.isNotBlank() }?.let(Uri::parse)

    fun clear() {
        uris.clear()
    }

    fun snapshot(): Map<String, String> = HashMap(uris)

    /**
     * Container mà `MediaStore.Audio` nhận trên mọi phiên bản Android hỗ trợ.
     *
     * `audio/webm` và `audio/x-matroska` cố tình **không** có trong danh sách: đó là
     * định dạng phổ biến nhất YouTube trả về, và cũng là thứ làm mọi lần tải hỏng
     * ở bước cuối. Đã đo trực tiếp trên Android 14 (`content insert` với từng MIME).
     */
    private val SUPPORTED_MIME = setOf("audio/mp4", "audio/mpeg", "audio/ogg", "audio/flac")

    private val SUPPORTED_EXTENSION_TO_MIME = mapOf(
        "m4a" to "audio/mp4",
        "aac" to "audio/mp4",
        "mp4" to "audio/mp4",
        "mp3" to "audio/mpeg",
        "ogg" to "audio/ogg",
        "opus" to "audio/ogg",
        "flac" to "audio/flac"
    )

    private const val LEGACY_DIR = "onsu_downloads"
}
