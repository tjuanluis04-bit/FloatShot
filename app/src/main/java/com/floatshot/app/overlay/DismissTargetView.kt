package com.floatshot.app.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import com.floatshot.app.R

/**
 * Zona de cierre que aparece al arrastrar la burbuja (como los chat heads):
 * si sueltas la burbuja encima, se detiene el servicio.
 */
internal class DismissTargetView(context: Context) : View(context) {

    companion object {
        /** Altura de la ventana en dp. */
        const val WINDOW_HEIGHT_DP = 220

        /** Distancia del centro del objetivo al borde inferior de la pantalla, en dp. */
        const val CENTER_FROM_BOTTOM_DP = 92
    }

    private val radius = context.dp(32f)
    private val iconSize = context.dpInt(22)
    private val icon = context.tintedIcon(R.drawable.ic_close)

    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(2f)
    }

    private var activation = 0f
    private var animator: ValueAnimator? = null
    private var active = false

    init {
        alpha = 0f
        // La ventana sólo está visible mientras se arrastra: en Android 12+ una capa no táctil
        // visible bloquea los toques hacia la app que haya debajo, aunque sea transparente.
        visibility = GONE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        scrimPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0x00000000, 0x99070A13.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)

        val cx = width / 2f
        val cy = height - context.dp(CENTER_FROM_BOTTOM_DP.toFloat())
        val scale = 1f + 0.28f * activation
        val r = radius * scale

        discPaint.color = ColorUtils.blendARGB(0xE60B1020.toInt(), Pal.danger, activation)
        canvas.drawCircle(cx, cy, r, discPaint)
        ringPaint.color = ColorUtils.setAlphaComponent(0xFFFFFFFF.toInt(), (70 + 120 * activation).toInt())
        canvas.drawCircle(cx, cy, r, ringPaint)

        val half = (iconSize * scale / 2f).toInt()
        icon.setBounds(cx.toInt() - half, cy.toInt() - half, cx.toInt() + half, cy.toInt() + half)
        icon.draw(canvas)
    }

    fun show() {
        animate().cancel()
        visibility = VISIBLE
        translationY = context.dp(32f)
        animate().alpha(1f).translationY(0f).setDuration(180)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    fun hide() {
        animate().cancel()
        animate().alpha(0f).translationY(context.dp(24f)).setDuration(140)
            .withEndAction { visibility = GONE }
            .start()
        setActive(false)
    }

    /** Resalta el objetivo cuando la burbuja está encima. */
    fun setActive(value: Boolean) {
        if (value == active) return
        active = value
        animator?.cancel()
        animator = ValueAnimator.ofFloat(activation, if (value) 1f else 0f).apply {
            duration = 140
            addUpdateListener {
                activation = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }
}
