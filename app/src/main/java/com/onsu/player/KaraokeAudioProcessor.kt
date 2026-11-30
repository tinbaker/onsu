package com.onsu.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Trạng thái "tắt vocal" dùng chung giữa UI và audio processor.
 *
 * UI chỉ đổi cờ; processor đọc cờ trên luồng audio. Không cần gửi lệnh qua
 * MediaSession, và bật/tắt không làm dựng lại player vì định dạng ra vẫn là
 * stereo 16-bit như đầu vào.
 */
object KaraokeMode {
    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled

    fun setEnabled(value: Boolean) {
        _enabled.value = value
    }

    fun toggle() {
        _enabled.value = !_enabled.value
    }
}

/**
 * Triệt giọng hát bằng mid-side: kênh trái/phải trừ nhau.
 *
 * Giọng hát thường được đặt ở giữa (cùng biên độ ở cả hai kênh). `L - R` triệt
 * phần giữa, giữ nhạc cụ lệch kênh — đúng hiệu ứng karaoke cổ điển. Đầu ra vẫn
 * ghi vào **hai** kênh nên số kênh không đổi; nhờ vậy bật/tắt giữa bài không
 * khiến AudioSink phải cấu hình lại.
 *
 * Chỉ xử lý PCM 16-bit stereo. Bài mono hoặc định dạng khác đi qua nguyên vẹn —
 * với mono thì hai kênh bằng nhau, `L - R` sẽ ra im lặng.
 */
class KaraokeAudioProcessor : BaseAudioProcessor() {
    private var channelCount = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        channelCount = if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            inputAudioFormat.channelCount
        } else {
            0
        }
        return inputAudioFormat
    }

    override fun isActive(): Boolean = channelCount == 2

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (!KaraokeMode.enabled.value || channelCount != 2 || remaining < 2 * Short.SIZE_BYTES) {
            val output = replaceOutputBuffer(remaining)
            // Media3 có thể tái sử dụng chính buffer đầu vào làm buffer đầu ra. Khi đó
            // `put(inputBuffer)` ném "The source buffer is this buffer" (Buffer.put
            // không cho nguồn trùng đích) dù dữ liệu đã nằm sẵn trong buffer.
            if (output === inputBuffer) {
                output.position(remaining)
            } else {
                output.put(inputBuffer)
            }
            output.flip()
            return
        }

        val output = replaceOutputBuffer(remaining)
        val input = inputBuffer.order(ByteOrder.nativeOrder()).asShortBuffer()
        val out = output.order(ByteOrder.nativeOrder()).asShortBuffer()

        while (input.remaining() >= 2) {
            val left = input.get().toInt()
            val right = input.get().toInt()
            val centreRemoved = centreRemovedSample(left, right)
            out.put(centreRemoved)
            out.put(centreRemoved)
        }

        // Đánh dấu đã đọc hết đầu vào; BaseAudioProcessor không tự làm việc này khi
        // ta đọc qua view ShortBuffer. Nếu đầu ra dùng chính buffer đầu vào, vị trí
        // phải là `remaining` (không phải capacity) — nếu không Flip() sẽ đưa cả
        // phần đệm rỗng vào AudioSink.
        inputBuffer.position(if (output === inputBuffer) remaining else inputBuffer.limit())
        output.flip()
    }
}

/**
 * Mẫu karaoke: hiệu hai kênh, kẹp về biên độ 16-bit.
 *
 * Tách thành hàm thuần để test được bằng JVM — phần còn lại của processor phụ
 * thuộc AudioSink/Media3.
 */
internal fun centreRemovedSample(left: Int, right: Int): Short =
    (left - right).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

/**
 * RenderersFactory chỉ để gắn [KaraokeAudioProcessor] vào AudioSink.
 *
 * `ExoPlayer.Builder` không có setAudioSink trong Media3 1.5.1; điểm chèn đúng là
 * `DefaultRenderersFactory.buildAudioSink`.
 */
class KaraokeRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setAudioProcessors(arrayOf(KaraokeAudioProcessor()))
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .build()
}
