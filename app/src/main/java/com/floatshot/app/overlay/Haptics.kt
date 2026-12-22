package com.floatshot.app.overlay

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator

/** Vibración corta para dar sensación física a la burbuja y al obturador. */
class Haptics(context: Context) {
    private val vibrator: Vibrator? = context.getSystemService(Vibrator::class.java)

    @Volatile
    var enabled: Boolean = true

    /** Toque muy suave (por ejemplo al entrar en la zona de cierre). */
    fun tick() = play(TICK, 10L)

    /** Pulsación más marcada (al capturar). */
    fun click() = play(CLICK, 22L)

    private fun play(predefined: Int, fallbackMs: Long) {
        if (!enabled) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(VibrationEffect.createPredefined(predefined))
            } else {
                v.vibrate(VibrationEffect.createOneShot(fallbackMs, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

    private companion object {
        // Valores de VibrationEffect.EFFECT_TICK / EFFECT_CLICK (API 29).
        const val TICK = 2
        const val CLICK = 0
    }
}
