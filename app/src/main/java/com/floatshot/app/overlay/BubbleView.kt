package com.floatshot.app.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import com.floatshot.app.R
import com.floatshot.app.data.BubblePosition
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * La burbuja flotante: se arrastra, se pega a los bordes y se esconde a medias cuando no se usa.
 * Gestiona su propia ventana (WindowManager) y avisa al servicio mediante [Host].
 */
internal class BubbleView(
    context: Context,
    private val windowManager: WindowManager,
    val params: WindowManager.LayoutParams,
    private val host: Host,
) : View(context) {

    interface Host {
        fun onBubbleTap()
        fun onDragStart()

        /** Devuelve true si el centro de la burbuja está sobre la zona de cierre. */
        fun onDragMove(centerX: Float, centerY: Float): Boolean
        fun onDragEnd(overDismiss: Boolean)
        fun onPositionSettled(position: BubblePosition)
    }

    private val density = resources.displayMetrics.density
    private val pad = 10f * density
    private var diameter = 58f * density

    private var screenW = 0
    private var screenH = 0
    private var onRight = true

    private var baseAlpha = 0.92f
    private var peeked = false
    private var pulseProgress = 0f

    /** Si es false la burbuja no se esconde a medias (por ejemplo con el menú abierto). */
    var dockEnabled = true

    /** Muestra un punto ámbar cuando la captura de pantalla debe reconectarse. */
    var reconnectNeeded = false
        set(value) {
            if (field != value) {
                field = value
                contentDescription = context.getString(
                    if (value) R.string.bubble_reconnect else R.string.bubble_cd
                )
                invalidate()
            }
        }

    private val glyph = context.tintedIcon(R.drawable.ic_center_focus)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = 0x59FFFFFF
    }
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        color = Pal.cyan
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.warning }
    private val badgeRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.ink800 }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false
    private var overDismiss = false
    private var moveAnimator: ValueAnimator? = null
    private var pulseAnimator: ValueAnimator? = null

    private val dockRunnable = Runnable { peek() }

    init {
        contentDescription = context.getString(R.string.bubble_cd)
        setOnClickListener { host.onBubbleTap() }
        alpha = baseAlpha
    }

    // ------------------------------------------------------------------ tamaño y posición

    private fun viewSizePx(): Int = (diameter + 2f * pad).roundToInt()

    private fun revealedX(size: Int): Int = if (onRight) screenW - size else 0

    private fun peekX(size: Int): Int {
        val hidden = (size * 0.40f).roundToInt()
        return if (onRight) screenW - size + hidden else -hidden
    }

    fun setScreenSize(width: Int, height: Int) {
        screenW = width
        screenH = height
    }

    /** Aplica tamaño y opacidad de los ajustes. */
    fun applySettings(sizeDp: Int, opacity: Float) {
        diameter = sizeDp * density
        baseAlpha = opacity
        requestLayout()
        val position = currentPosition()
        placeAt(position)
        animate().cancel()
        alpha = baseAlpha
        scheduleDock()
    }

    fun placeAt(position: BubblePosition) {
        val size = viewSizePx()
        onRight = position.onRight
        peeked = false
        alpha = baseAlpha
        params.x = revealedX(size)
        params.y = (position.yFraction * max(0, screenH - size)).roundToInt()
            .coerceIn(0, max(0, screenH - size))
        pushLayout()
    }

    fun currentPosition(): BubblePosition {
        val size = viewSizePx()
        val range = max(1, screenH - size)
        return BubblePosition(onRight, (params.y.toFloat() / range).coerceIn(0f, 1f))
    }

    /** Centro de la burbuja con ella totalmente visible (aunque ahora esté escondida a medias). */
    fun revealedCenter(): PointF {
        val size = viewSizePx()
        return PointF(revealedX(size) + size / 2f, params.y + size / 2f)
    }

    fun diameterPx(): Int = diameter.roundToInt()

    private fun pushLayout() {
        if (isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(this, params) }
        }
    }

    // ------------------------------------------------------------------ esconderse a medias

    fun scheduleDock() {
        removeCallbacks(dockRunnable)
        if (dockEnabled) postDelayed(dockRunnable, DOCK_DELAY_MS)
    }

    fun cancelDock() {
        removeCallbacks(dockRunnable)
    }

    private fun peek() {
        if (!dockEnabled || dragging || peeked || visibility != VISIBLE) return
        peeked = true
        animateTo(peekX(viewSizePx()), params.y, 260)
        animate().alpha(baseAlpha * 0.55f).setDuration(260).start()
    }

    private fun reveal(animated: Boolean) {
        if (!peeked) return
        peeked = false
        val target = revealedX(viewSizePx())
        if (animated) animateTo(target, params.y, 140) else {
            moveAnimator?.cancel()
            params.x = target
            pushLayout()
        }
        animate().alpha(baseAlpha).setDuration(140).start()
    }

    private fun animateTo(targetX: Int, targetY: Int, durationMs: Long, onEnd: (() -> Unit)? = null) {
        moveAnimator?.cancel()
        val fromX = params.x
        val fromY = params.y
        moveAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                val t = it.animatedValue as Float
                params.x = (fromX + (targetX - fromX) * t).roundToInt()
                params.y = (fromY + (targetY - fromY) * t).roundToInt()
                pushLayout()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) onEnd?.invoke()
                }
            })
            start()
        }
    }

    // ------------------------------------------------------------------ efecto de obturador

    /** Anillo que se expande: feedback visual al capturar. */
    fun pulse() {
        pulseAnimator?.cancel()
        pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            addUpdateListener {
                pulseProgress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    pulseProgress = 0f
                    invalidate()
                }
            })
            start()
        }
    }

    // ------------------------------------------------------------------ dibujo

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = viewSizePx()
        setMeasuredDimension(size, size)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val cx = w / 2f
        val cy = h / 2f
        val r = diameter / 2f
        shadowPaint.shader = RadialGradient(
            cx, cy + 2f * density, r * 1.45f,
            intArrayOf(0x66000000, 0x00000000),
            floatArrayOf(0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        bodyPaint.shader = LinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            Pal.violet, Pal.cyan,
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = diameter / 2f

        canvas.drawCircle(cx, cy + 2f * density, r * 1.45f, shadowPaint)
        canvas.drawCircle(cx, cy, r, bodyPaint)
        canvas.drawCircle(cx, cy, r - rimPaint.strokeWidth / 2f, rimPaint)

        val half = (diameter * 0.26f).roundToInt()
        glyph.setBounds(cx.roundToInt() - half, cy.roundToInt() - half, cx.roundToInt() + half, cy.roundToInt() + half)
        glyph.draw(canvas)

        if (pulseProgress > 0f) {
            pulsePaint.alpha = ((1f - pulseProgress) * 200f).roundToInt()
            canvas.drawCircle(cx, cy, r + pulseProgress * 14f * density, pulsePaint)
        }

        if (reconnectNeeded) {
            val bx = cx + r * 0.72f
            val by = cy - r * 0.72f
            canvas.drawCircle(bx, by, 7.5f * density, badgeRimPaint)
            canvas.drawCircle(bx, by, 5.5f * density, badgePaint)
        }
    }

    // ------------------------------------------------------------------ gestos

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelDock()
                animate().cancel()
                moveAnimator?.cancel()
                if (peeked) reveal(animated = false)
                alpha = baseAlpha
                downRawX = event.rawX
                downRawY = event.rawY
                startX = params.x
                startY = params.y
                dragging = false
                overDismiss = false
                scaleTo(0.92f, 80)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && hypot(dx, dy) > touchSlop) {
                    dragging = true
                    host.onDragStart()
                }
                if (dragging) {
                    val size = viewSizePx()
                    params.x = (startX + dx).roundToInt().coerceIn(0, max(0, screenW - size))
                    params.y = (startY + dy).roundToInt().coerceIn(0, max(0, screenH - size))
                    pushLayout()
                    overDismiss = host.onDragMove(params.x + size / 2f, params.y + size / 2f)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                scaleTo(1f, 140)
                if (dragging) {
                    dragging = false
                    val over = overDismiss && event.actionMasked == MotionEvent.ACTION_UP
                    host.onDragEnd(over)
                    if (!over) snapToEdge()
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    performClick()
                } else {
                    scheduleDock()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun scaleTo(value: Float, durationMs: Long) {
        animate().scaleX(value).scaleY(value).setDuration(durationMs).start()
    }

    private fun snapToEdge() {
        val size = viewSizePx()
        onRight = params.x + size / 2f >= screenW / 2f
        // Deja libres las barras de estado y de navegación.
        val margin = (48f * density).roundToInt()
        val targetY = params.y.coerceIn(margin, max(margin, screenH - size - margin))
        animateTo(revealedX(size), targetY, 240) {
            host.onPositionSettled(currentPosition())
            scheduleDock()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(dockRunnable)
        moveAnimator?.cancel()
        pulseAnimator?.cancel()
    }

    private companion object {
        const val DOCK_DELAY_MS = 3200L
    }
}
