package com.onsu.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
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
 * **Vì sao implement thẳng `AudioProcessor` thay vì `BaseAudioProcessor`:**
 * bản trước dựa vào `replaceOutputBuffer`, và Media3 có lúc trả lại chính buffer
 * đầu vào làm buffer ra. Khi bật karaoke, việc ghi đè in-place + flip sai vị trí
 * làm pipeline không có dữ liệu để hút → player đứng im. Ở đây processor sở hữu
 * buffer riêng, `getOutput()` chỉ trả một lần, nên hợp đồng rõ ràng.
 */
class KaraokeAudioProcessor : AudioProcessor {

    private var outputFormat = AudioProcessor.AudioFormat.NOT_SET
    private var scratch: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var output: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded = false

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        outputFormat = if (
            inputAudioFormat.encoding == C.ENCODING_PCM_16BIT &&
            inputAudioFormat.channelCount == 2
        ) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
        scratch = AudioProcessor.EMPTY_BUFFER
        output = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
        return outputFormat
    }

    override fun isActive(): Boolean = outputFormat != AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        if (scratch.capacity() < remaining) {
            scratch = ByteBuffer.allocateDirect(remaining).order(ByteOrder.nativeOrder())
        } else {
            scratch.clear()
        }
        scratch.order(ByteOrder.nativeOrder())

        if (!KaraokeMode.enabled.value) {
            scratch.put(inputBuffer)
        } else {
            val input = inputBuffer.order(ByteOrder.nativeOrder())
            while (input.remaining() >= 2 * Short.SIZE_BYTES) {
                val left = input.short.toInt()
                val right = input.short.toInt()
                val centreRemoved = centreRemovedSample(left, right)
                scratch.putShort(centreRemoved)
                scratch.putShort(centreRemoved)
            }
            if (input.hasRemaining()) {
                scratch.put(input)
            }
        }

        inputBuffer.position(inputBuffer.limit())
        scratch.flip()
        output = scratch
    }

    override fun queueEndOfStream() {
        inputEnded = true
    }

    override fun getOutput(): ByteBuffer {
        val result = output
        output = AudioProcessor.EMPTY_BUFFER
        return result
    }

    override fun isEnded(): Boolean = inputEnded && output === AudioProcessor.EMPTY_BUFFER

    override fun flush() {
        output = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
    }

    override fun reset() {
        outputFormat = AudioProcessor.AudioFormat.NOT_SET
        scratch = AudioProcessor.EMPTY_BUFFER
        output = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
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
