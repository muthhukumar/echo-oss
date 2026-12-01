package com.muthukumar.echo.ime

import android.content.Context
import android.media.AudioManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.muthukumar.echo.engine.Key
import com.muthukumar.echo.engine.KeyType

/**
 * Key haptics and sounds with adjustable strength (0 = off). Haptics use the "tick" primitive
 * scaled to the strength when the phone supports it, otherwise a short one-shot with amplitude.
 */
class Feedback(context: Context) {
    private val vibrator: Vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private val audio = context.getSystemService(AudioManager::class.java)
    private val primitives = android.os.Build.VERSION.SDK_INT >= 30 &&
        vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)

    var hapticStrength = 40
    var soundVolume = 0

    fun key(k: Key) {
        haptic()
        if (soundVolume > 0) {
            val fx = when (k.type) {
                KeyType.BACKSPACE -> AudioManager.FX_KEYPRESS_DELETE
                KeyType.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
                KeyType.ACTION -> AudioManager.FX_KEYPRESS_RETURN
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }
            audio.playSoundEffect(fx, soundVolume / 100f)
        }
    }

    fun haptic(scale: Float = 1f) {
        if (hapticStrength <= 0 || !vibrator.hasVibrator()) return
        val s = (hapticStrength / 100f * scale).coerceIn(0.05f, 1f)
        val effect = if (primitives) {
            VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, s).compose()
        } else {
            VibrationEffect.createOneShot(12, (s * 255).toInt().coerceIn(1, 255))
        }
        vibrator.vibrate(effect)
    }

    /** A light double tick when a swiped word lands. */
    fun gestureLanded() = haptic(0.6f)
}
