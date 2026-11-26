package com.onsu.game.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Haptic feedback for the rhythm game.
 *
 * Kept behind an interface for the same reason as [com.onsu.game.audio.GameSoundPlayer]:
 * Compose tests inject a fake, so no test ever touches the real vibrator.
 */
interface GameHaptics {
    /** A short, punchy tick for a BEAT press. */
    fun beatHit()
}

/** Default implementation; harmless no-op when the device has no vibrator. */
@Composable
fun rememberGameHaptics(): GameHaptics {
    val context = LocalContext.current
    return remember(context) { AndroidGameHaptics(context) }
}

/**
 * `VibrationEffect` needs API 26; minSdk is 24, so the legacy overload is kept for
 * Android 7. Anything failing here degrades to silence — a dead vibrator must never
 * break a judged input.
 */
class AndroidGameHaptics(context: Context? = null) : GameHaptics {

    private val vibrator: Vibrator? = resolveVibrator(context)

    override fun beatHit() {
        val device = vibrator ?: return
        if (!device.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                device.vibrate(
                    VibrationEffect.createOneShot(BEAT_DURATION_MS, BEAT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                device.vibrate(BEAT_DURATION_MS)
            }
        } catch (error: Throwable) {
            Log.w(TAG, "Cannot vibrate on BEAT", error)
        }
    }

    private companion object {
        const val TAG = "OnsuGameHaptics"

        /** Short enough to stay in time with a fast chart, long enough to feel. */
        const val BEAT_DURATION_MS = 38L

        /** ~78% of 255: a solid thump that does not rattle the chassis. */
        const val BEAT_AMPLITUDE = 200

        fun resolveVibrator(context: Context?): Vibrator? {
            val app = context?.applicationContext ?: return null
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val manager = app.getSystemService(VibratorManager::class.java)
                    manager?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
            } catch (error: Throwable) {
                Log.w(TAG, "Vibrator unavailable", error)
                null
            }
        }
    }
}
