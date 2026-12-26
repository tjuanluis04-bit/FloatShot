package com.floatshot.app.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.floatshot.app.R
import com.floatshot.app.data.CaptureMode
import com.floatshot.app.data.SavedShot
import kotlin.math.abs

/**
 * Tarjeta que aparece tras capturar: miniatura, dimensiones y acciones (editar / compartir / eliminar).
 * Se cierra sola con una barra de progreso, o deslizándola hacia un lado. Tocarla abre la imagen.
 */
internal class PreviewCardView(
    context: Context,
    private val thumb: Bitmap,
    private val shot: SavedShot,
    private val durationMs: Long,
    private val listener: Listener,
) : FrameLayout(context) {

    interface Listener {
        fun onOpen()
        fun onEdit()
        fun onShare()
        fun onDelete()

        /** La tarjeta terminó de ocultarse: hay que quitar su ventana. */
        fun onGone(view: PreviewCardView)
    }

    private val progress = View(context)
    private var progressAnimator: ValueAnimator? = null
    private var dismissed = false
    private val autoDismiss = Runnable { dismiss(0) }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var dragging = false

    init {
        background = roundRectDrawable(Pal.glass, context.dp(22f), Pal.line, context.dpInt(1))
        clipToOutline = true

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                context.dpInt(14), context.dpInt(14), context.dpInt(14), context.dpInt(17)
            )
        }

        // Fila superior: miniatura + textos + cerrar
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val isCircle = shot.mode == CaptureMode.CIRCLE
        val corner = context.dp(14f)
        val image = ImageView(context).apply {
            setImageBitmap(thumb)
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (!isCircle) background = ColorDrawable(0x22FFFFFF)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    if (isCircle) {
                        outline.setOval(0, 0, view.width, view.height)
                    } else {
                        outline.setRoundRect(0, 0, view.width, view.height, corner)
                    }
                }
            }
            clipToOutline = true
            contentDescription = context.getString(R.string.preview_open)
        }
        row.addView(image, LinearLayout.LayoutParams(context.dpInt(68), context.dpInt(68)))

        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(
            TextView(context).apply {
                text = context.getString(R.string.preview_title)
                setTextColor(Pal.textPrimary)
                textSize = 16f
                maxLines = 1
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
        )
        texts.addView(
            TextView(context).apply {
                text = context.getString(R.string.preview_subtitle, shot.width, shot.height)
                setTextColor(Pal.textSecondary)
                textSize = 12.5f
                maxLines = 1
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dpInt(3) }
        )
        row.addView(
            texts,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = context.dpInt(14) }
        )

        val closeBtn = ImageView(context).apply {
            setImageDrawable(context.tintedIcon(R.drawable.ic_close, Pal.textSecondary))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val p = context.dpInt(8)
            setPadding(p, p, p, p)
            contentDescription = context.getString(R.string.sel_cancel)
            setOnClickListener { dismiss(0) }
            addPressFeedback()
        }
        row.addView(closeBtn, LinearLayout.LayoutParams(context.dpInt(36), context.dpInt(36)))
        content.addView(row)

        // Acciones
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(
            actionPill(R.drawable.ic_edit, R.string.preview_edit, primary = true) { listener.onEdit() },
            LinearLayout.LayoutParams(0, context.dpInt(42), 1f)
        )
        actions.addView(
            actionPill(R.drawable.ic_share, R.string.preview_share, primary = false) { listener.onShare() },
            LinearLayout.LayoutParams(0, context.dpInt(42), 1f).apply { leftMargin = context.dpInt(10) }
        )
        actions.addView(
            deleteButton { listener.onDelete() },
            LinearLayout.LayoutParams(context.dpInt(42), context.dpInt(42))
                .apply { leftMargin = context.dpInt(10) }
        )
        content.addView(
            actions,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dpInt(14) }
        )

        addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        // Barra de tiempo en el borde inferior
        progress.background = accentRoundRect(0f)
        progress.pivotX = 0f
        addView(
            progress,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, context.dpInt(3))
                .apply { gravity = Gravity.BOTTOM }
        )

        isClickable = true
        contentDescription = context.getString(R.string.preview_open)
        setOnClickListener {
            if (!dismissed) {
                listener.onOpen()
                dismiss(0)
            }
        }
    }

    private fun actionPill(
        iconRes: Int,
        textRes: Int,
        primary: Boolean,
        onClick: () -> Unit,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        background = if (primary) {
            accentRoundRect(context.dp(21f))
        } else {
            roundRectDrawable(0x14FFFFFF, context.dp(21f), Pal.line, context.dpInt(1))
        }
        val icon = ImageView(context).apply {
            setImageDrawable(context.tintedIcon(iconRes, if (primary) Color.WHITE else Pal.textPrimary))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        addView(icon, LinearLayout.LayoutParams(context.dpInt(18), context.dpInt(18)))
        addView(
            TextView(context).apply {
                text = context.getString(textRes)
                setTextColor(if (primary) Color.WHITE else Pal.textPrimary)
                textSize = 13.5f
                maxLines = 1
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = context.dpInt(8) }
        )
        isClickable = true
        contentDescription = context.getString(textRes)
        setOnClickListener { onClick() }
        addPressFeedback(0.96f)
    }

    private fun deleteButton(onClick: () -> Unit): ImageView = ImageView(context).apply {
        setImageDrawable(context.tintedIcon(R.drawable.ic_delete, Pal.danger))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        background = roundRectDrawable(0x14FFFFFF, context.dp(21f), Pal.line, context.dpInt(1))
        val p = context.dpInt(11)
        setPadding(p, p, p, p)
        contentDescription = context.getString(R.string.preview_delete)
        setOnClickListener { onClick() }
        addPressFeedback(0.92f)
    }

    // ------------------------------------------------------------------ animación y tiempo

    /** Llamar justo después de añadir la ventana: entra deslizando y arranca la cuenta atrás. */
    fun start() {
        translationY = context.dp(90f)
        alpha = 0f
        animate().translationY(0f).alpha(1f).setDuration(300)
            .setInterpolator(DecelerateInterpolator(1.6f)).start()

        // Con las animaciones del sistema desactivadas un ValueAnimator termina al instante y la
        // tarjeta no llegaría a verse: en ese caso se cuenta el tiempo sin barra de progreso.
        if (!ValueAnimator.areAnimatorsEnabled()) {
            progress.visibility = GONE
            postDelayed(autoDismiss, durationMs)
            return
        }

        progressAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = durationMs
            interpolator = LinearInterpolator()
            addUpdateListener { progress.scaleX = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    dismiss(0)
                }
            })
            start()
        }
    }

    /** [direction]: 0 = hacia abajo, -1 = izquierda, 1 = derecha. */
    fun dismiss(direction: Int) {
        if (dismissed) return
        dismissed = true
        progressAnimator?.cancel()
        val animator = animate().alpha(0f).setDuration(200)
        if (direction == 0) {
            animator.translationY(context.dp(60f))
        } else {
            animator.translationX(direction * width * 1.05f)
        }
        animator.withEndAction { listener.onGone(this) }.start()
    }

    private fun pauseTimer() {
        removeCallbacks(autoDismiss)
        progressAnimator?.takeIf { it.isRunning }?.pause()
    }

    private fun resumeTimer() {
        val animator = progressAnimator
        if (animator == null) {
            postDelayed(autoDismiss, durationMs)
        } else if (animator.isPaused) {
            animator.resume()
        }
    }

    // ------------------------------------------------------------------ gestos

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                dragging = false
                pauseTimer()
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(ev.rawX - downRawX) > touchSlop) {
                    dragging = true
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) resumeTimer()
            }
        }
        return false
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                dragging = false
                pauseTimer()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                if (!dragging && abs(dx) > touchSlop) dragging = true
                if (dragging) {
                    translationX = dx
                    alpha = (1f - abs(dx) / (width * 0.9f)).coerceIn(0.2f, 1f)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dx = ev.rawX - downRawX
                val wasDragging = dragging
                dragging = false
                if (wasDragging && ev.actionMasked == MotionEvent.ACTION_UP && abs(dx) > width * 0.33f) {
                    dismiss(if (dx > 0f) 1 else -1)
                } else {
                    animate().translationX(0f).alpha(1f).setDuration(160).start()
                    resumeTimer()
                    if (!wasDragging && ev.actionMasked == MotionEvent.ACTION_UP) performClick()
                }
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        // Si la ventana se quita desde fuera no hay que animar nada más.
        dismissed = true
        removeCallbacks(autoDismiss)
        progressAnimator?.cancel()
    }
}
