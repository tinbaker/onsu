package com.onsu.game.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.onsu.game.engine.Grade
import kotlin.math.max

/**
 * Injectable SFX hook. Gameplay passes a fake in Compose tests, so no Android
 * audio stack is touched there.
 */
interface GameSoundPlayer {
    /** Called on every arrow press; [direction] is 0..7 (clockwise from Up). */
    fun playArrow(direction: Int)

    /** Called on every BEAT press; [grade] is null when the hit was not actionable. */
    fun playBeat(grade: Grade?)

    fun release()
}

/** Default player for the gameplay screen; released when it leaves composition. */
@Composable
fun rememberGameSoundPlayer(): GameSoundPlayer {
    val player = remember { GameSoundEffects() }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    return player
}

/**
 * Synchronous AudioTrack playback for the two synthesised PCM clips.
 *
 * Previous implementation used SoundPool + a WAV file in cacheDir and gated every
 * press behind an async `OnLoadCompleteListener` matched against sound ids. If a
 * decode failed, the callback never matched, or the ids were still 0 when it ran,
 * BOTH ready flags stayed false forever and every press was silently dropped —
 * which is exactly the "I don't hear anything" symptom. There is no load step
 * here: the PCM is written directly to an already-initialised streaming track on
 * each DOWN event, so a press always emits immediately.
 *
 * Two separate tracks let an arrow tick and a BEAT thump coexist. Volumes are
 * below unity so the effects sit under the song. Any audio-stack failure degrades
 * to silence and is logged, never to a gameplay crash.
 */
class GameSoundEffects : GameSoundPlayer {

    private val arrowTrack: AudioTrack? = createTrack()
    private val beatTrack: AudioTrack? = createTrack()
    private val arrowClips = ARROW_FREQUENCIES.map { GameSoundSynth.arrowTick(it) }
    private val beatClip = GameSoundSynth.beatHit()

    @Volatile
    private var released = false

    init {
        Log.i(TAG, "SFX initialised: arrow=${arrowTrack != null} beat=${beatTrack != null}")
    }

    override fun playArrow(direction: Int) {
        val clip = arrowClips[direction.coerceIn(0, arrowClips.lastIndex)]
        emit(arrowTrack, clip, 0.85f)
    }

    override fun playBeat(grade: Grade?) {
        // The boom is the core feedback of the whole game, so even a MISS keeps a
        // clearly audible level — it only loses a little weight, it never vanishes.
        val volume = when (grade) {
            Grade.PERFECT -> 1.00f
            Grade.GREAT -> 0.95f
            Grade.COOL -> 0.85f
            Grade.BAD -> 0.75f
            Grade.MISS -> 0.65f
            null -> 0.85f
        }
        emit(beatTrack, beatClip, volume)
    }

    override fun release() {
        released = true
        arrowTrack?.release()
        beatTrack?.release()
    }

    private fun emit(track: AudioTrack?, clip: ShortArray, volume: Float) {
        if (track == null || released) return
        try {
            track.stop()
            track.flush()
            track.setVolume(volume)
            // Start the streaming track BEFORE writing: some audio HALs silently
            // discard a buffer written while the track is still STOPPED. The clip
            // is far smaller than the track buffer, so write() never blocks the
            // main thread on the DOWN event.
            track.play()
            track.write(clip, 0, clip.size)
        } catch (error: Exception) {
            // A broken audio device must never break a judged input.
            Log.w(TAG, "Cannot emit game SFX", error)
        }
    }

    private fun createTrack(): AudioTrack? = try {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(GameSoundSynth.SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val minBytes = AudioTrack.getMinBufferSize(
            GameSoundSynth.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        // Generous buffer: write() must never block the main thread on a DOWN event.
        val bufferBytes = max(minBytes * 4, GameSoundSynth.beatClipBytes * 2)
        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (track.state == AudioTrack.STATE_INITIALIZED) {
            track
        } else {
            track.release()
            null
        }
    } catch (error: Throwable) {
        // Native/LinkageError on emulators and test runners is not fatal here.
        Log.w(TAG, "AudioTrack unavailable; game SFX will be silent", error)
        null
    }

    private companion object {
        const val TAG = "OnsuGameSfx"

        /** Pentatonic-ish pitches, one per direction (clockwise from Up). */
        val ARROW_FREQUENCIES = doubleArrayOf(
            880.0, 990.0, 1100.0, 1320.0, 1480.0, 1660.0, 660.0, 740.0
        )
    }
}
