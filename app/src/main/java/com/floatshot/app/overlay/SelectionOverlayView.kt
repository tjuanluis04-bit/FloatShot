package com.floatshot.app.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.floatshot.app.R
import com.floatshot.app.data.CaptureMode
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pantalla de selección: muestra la captura congelada, oscurece lo que queda fuera de la
 * forma elegida (círculo o cuadrado) y permite moverla, redimensionarla, pellizcarla o
 * dibujar una nueva tocando fuera. Abajo hay una barra con cancelar, forma, bloqueo 1:1 y capturar.
 */
internal class SelectionOverlayView(
    context: Context,
    private val frozen: Bitmap,
    initialMode: CaptureMode,
    private val listener: Listener,
) : FrameLayout(context) {

    interface Listener {
        /** [area] está en píxeles de la captura congelada. */
        fun onConfirm(area: Rect, mode: CaptureMode)
        fun onCancel()
    }

    private enum class Drag { NONE, MOVE, RESIZE, CREATE }
    private enum class Corner { TL, TR, BL, BR }

    private var mode =
        if (initialMode == CaptureMode.CIRCLE) CaptureMode.CIRCLE else CaptureMode.SQUARE
    private var ratioLocked = true
    private var finished = false

    private val density = resources.displayMetrics.density
    private val minSize = 72f * density
    private val handleRadius = 9f * density
    private val handleHit = 32f * density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val sel = RectF()
    private var ready = false
    private var topInset = 0
    private var bottomInset = 0
    private var hintAlpha = 1f
    private var hintAnimator: ValueAnimator? = null

    // Estado del gesto actual
    private var drag = Drag.NONE
    private var dragCorner = Corner.BR
    private val anchorPt = PointF()
    private val startRect = RectF()
    private var downX = 0f
    private var downY = 0f
    private var grabX = 0f
    private var grabY = 0f
    private var startDist = 0f
    private var startRadius = 0f
    private var createdAny = false

    // Dibujo
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val scrimColor = 0xB3050810.toInt()
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val outlineShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f * density
        color = 0x40000000
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = Color.WHITE
    }
    private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val handleRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = Pal.violet
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE60B1020.toInt() }
    private val pillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Pal.textPrimary
        textSize = sp(12f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val shapePath = Path()
    private val srcRect = Rect(0, 0, frozen.width, frozen.height)
    private val dstRect = Rect()
    private val pillRect = RectF()

    // Barra inferior
    private val toolbar = LinearLayout(context)
    private val cancelBtn: ImageView
    private val squareBtn: ImageView
    private val circleBtn: ImageView
    private val lockBtn: ImageView
    private val confirmBtn: ImageView

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                scaleSelection(detector.scaleFactor)
                return true
            }
        }
    )

    init {
        setWillNotDraw(false)

        cancelBtn = makeButton(48, R.drawable.ic_close, ovalDrawable(Pal.glassSoft), R.string.sel_cancel) {
            if (!finished) {
                finished = true
                listener.onCancel()
            }
        }
        squareBtn = makeButton(44, R.drawable.ic_crop_square, ovalDrawable(0), R.string.sel_shape_square) {
            setMode(CaptureMode.SQUARE)
        }
        circleBtn = makeButton(44, R.drawable.ic_circle_outline, ovalDrawable(0), R.string.sel_shape_circle) {
            setMode(CaptureMode.CIRCLE)
        }
        lockBtn = makeButton(44, R.drawable.ic_lock, ovalDrawable(Pal.glassSoft), R.string.sel_lock_on) {
            toggleLock()
        }
        confirmBtn = makeButton(56, R.drawable.ic_check, accentOval(), R.string.sel_capture) { confirm() }
        buildToolbar()
        // Sin el zoom de «doble toque y arrastrar», que chocaría con dibujar un recorte nuevo.
        scaleDetector.isQuickScaleEnabled = false

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            topInset = bars.top
            bottomInset = bars.bottom
            updateToolbarMargin()
            invalidate()
            insets
        }
        alpha = 0f
    }

    // ------------------------------------------------------------------ barra de herramientas

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private fun makeButton(
        sizeDp: Int,
        iconRes: Int,
        bg: Drawable,
        descRes: Int,
        onClick: () -> Unit,
    ): ImageView = ImageView(context).apply {
        setImageDrawable(context.tintedIcon(iconRes))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = (sizeDp * 0.27f * density).roundToInt()
        setPadding(p, p, p, p)
        background = bg
        contentDescription = context.getString(descRes)
        setOnClickListener { onClick() }
        addPressFeedback()
    }

    private fun buildToolbar() {
        toolbar.orientation = LinearLayout.HORIZONTAL
        toolbar.gravity = Gravity.CENTER_VERTICAL
        toolbar.background = roundRectDrawable(Pal.glass, context.dp(36f), Pal.line, context.dpInt(1))
        toolbar.setPadding(context.dpInt(10), context.dpInt(8), context.dpInt(10), context.dpInt(8))
        toolbar.elevation = context.dp(10f)
        // Que un toque en el fondo de la barra no empiece un recorte por detrás.
        toolbar.isClickable = true

        val segment = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundRectDrawable(0x26FFFFFF, context.dp(26f))
            setPadding(context.dpInt(4), context.dpInt(4), context.dpInt(4), context.dpInt(4))
            addView(squareBtn, LinearLayout.LayoutParams(context.dpInt(44), context.dpInt(44)))
            addView(circleBtn, LinearLayout.LayoutParams(context.dpInt(44), context.dpInt(44)))
        }

        toolbar.addView(cancelBtn, LinearLayout.LayoutParams(context.dpInt(48), context.dpInt(48)))
        toolbar.addView(
            segment,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = context.dpInt(10) }
        )
        toolbar.addView(
            lockBtn,
            LinearLayout.LayoutParams(context.dpInt(44), context.dpInt(44))
                .apply { leftMargin = context.dpInt(10) }
        )
        toolbar.addView(
            confirmBtn,
            LinearLayout.LayoutParams(context.dpInt(56), context.dpInt(56))
                .apply { leftMargin = context.dpInt(14) }
        )

        addView(
            toolbar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = context.dpInt(56)
            }
        )
        refreshToolbar()
    }

    private fun updateToolbarMargin() {
        val lp = toolbar.layoutParams as FrameLayout.LayoutParams
        // Si el sistema no informa del inset, se deja sitio para una barra de 3 botones.
        lp.bottomMargin = if (bottomInset > 0) bottomInset + context.dpInt(16) else context.dpInt(56)
        toolbar.layoutParams = lp
    }

    private fun refreshToolbar() {
        val circle = mode == CaptureMode.CIRCLE
        squareBtn.background = if (!circle) accentOval() else ovalDrawable(0)
        circleBtn.background = if (circle) accentOval() else ovalDrawable(0)
        squareBtn.setImageDrawable(context.tintedIcon(R.drawable.ic_crop_square, if (!circle) Color.WHITE else Pal.textSecondary))
        circleBtn.setImageDrawable(context.tintedIcon(R.drawable.ic_circle_outline, if (circle) Color.WHITE else Pal.textSecondary))

        lockBtn.visibility = if (circle) GONE else VISIBLE
        if (ratioLocked) {
            lockBtn.setImageDrawable(context.tintedIcon(R.drawable.ic_lock, Pal.cyan))
            lockBtn.contentDescription = context.getString(R.string.sel_lock_on)
        } else {
            lockBtn.setImageDrawable(context.tintedIcon(R.drawable.ic_lock_open, Color.WHITE))
            lockBtn.contentDescription = context.getString(R.string.sel_lock_off)
        }
    }

    private fun setMode(newMode: CaptureMode) {
        if (mode == newMode) return
        mode = newMode
        if (mode == CaptureMode.CIRCLE || ratioLocked) {
            setSquare(sel.centerX(), sel.centerY(), min(sel.width(), sel.height()))
        }
        refreshToolbar()
        invalidate()
    }

    private fun toggleLock() {
        ratioLocked = !ratioLocked
        if (ratioLocked) {
            setSquare(sel.centerX(), sel.centerY(), min(sel.width(), sel.height()))
        }
        refreshToolbar()
        invalidate()
    }

    private fun confirm() {
        if (finished) return
        finished = true
        val sx = frozen.width / width.toFloat()
        val sy = frozen.height / height.toFloat()
        val area = Rect(
            (sel.left * sx).roundToInt(),
            (sel.top * sy).roundToInt(),
            (sel.right * sx).roundToInt(),
            (sel.bottom * sy).roundToInt()
        )
        listener.onConfirm(area, mode)
    }

    // ------------------------------------------------------------------ ciclo de vida

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animate().alpha(1f).setDuration(160).start()
        toolbar.translationY = context.dp(28f)
        toolbar.animate().translationY(0f).setDuration(240).start()
        // Con las animaciones del sistema desactivadas la ayuda desaparecería al instante:
        // en ese caso se queda hasta el primer toque.
        if (ValueAnimator.areAnimatorsEnabled()) {
            hintAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
                startDelay = 2800
                duration = 400
                addUpdateListener {
                    hintAlpha = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        hintAnimator?.cancel()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        dstRect.set(0, 0, w, h)
        if (!ready && w > 0 && h > 0) {
            ready = true
            setSquare(w / 2f, h * 0.42f, min(w, h) * 0.6f)
        } else {
            clampToBounds()
        }
    }

    // ------------------------------------------------------------------ geometría

    private fun setSquare(cx: Float, cy: Float, side: Float) {
        val maxSide = min(width, height).toFloat()
        val s = side.coerceIn(min(minSize, maxSide), maxSide)
        sel.set(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f)
        clampToBounds()
    }

    private fun clampToBounds() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (sel.width() > w) {
            sel.left = 0f
            sel.right = w
        }
        if (sel.height() > h) {
            sel.top = 0f
            sel.bottom = h
        }
        if (sel.left < 0f) sel.offset(-sel.left, 0f)
        if (sel.right > w) sel.offset(w - sel.right, 0f)
        if (sel.top < 0f) sel.offset(0f, -sel.top)
        if (sel.bottom > h) sel.offset(0f, h - sel.bottom)
    }

    private fun scaleSelection(factor: Float) {
        val cx = sel.centerX()
        val cy = sel.centerY()
        if (mode == CaptureMode.CIRCLE || ratioLocked) {
            setSquare(cx, cy, min(sel.width(), sel.height()) * factor)
        } else {
            val w2 = (sel.width() * factor).coerceIn(minSize, width.toFloat())
            val h2 = (sel.height() * factor).coerceIn(minSize, height.toFloat())
            sel.set(cx - w2 / 2f, cy - h2 / 2f, cx + w2 / 2f, cy + h2 / 2f)
            clampToBounds()
        }
        invalidate()
    }

    private fun handlePoints(): Array<PointF> {
        if (mode == CaptureMode.CIRCLE) {
            val k = 0.70710678f
            val r = min(sel.width(), sel.height()) / 2f
            val cx = sel.centerX()
            val cy = sel.centerY()
            return arrayOf(
                PointF(cx - r * k, cy - r * k),
                PointF(cx + r * k, cy - r * k),
                PointF(cx - r * k, cy + r * k),
                PointF(cx + r * k, cy + r * k)
            )
        }
        return arrayOf(
            PointF(sel.left, sel.top),
            PointF(sel.right, sel.top),
            PointF(sel.left, sel.bottom),
            PointF(sel.right, sel.bottom)
        )
    }

    private fun hitCorner(x: Float, y: Float): Corner? {
        val points = handlePoints()
        var best: Corner? = null
        var bestDistance = handleHit
        Corner.entries.forEachIndexed { index, corner ->
            val d = hypot(x - points[index].x, y - points[index].y)
            if (d <= bestDistance) {
                bestDistance = d
                best = corner
            }
        }
        return best
    }

    private fun isInside(x: Float, y: Float): Boolean =
        if (mode == CaptureMode.CIRCLE) {
            hypot(x - sel.centerX(), y - sel.centerY()) <= min(sel.width(), sel.height()) / 2f
        } else {
            sel.contains(x, y)
        }

    // ------------------------------------------------------------------ gestos

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        if (scaleDetector.isInProgress || event.pointerCount > 1) {
            drag = Drag.NONE
            return true
        }
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> beginDrag(x, y)
            MotionEvent.ACTION_MOVE -> updateDrag(x, y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endDrag()
        }
        return true
    }

    private fun fadeHintNow() {
        if (hintAlpha <= 0f) return
        hintAnimator?.cancel()
        hintAnimator = ValueAnimator.ofFloat(hintAlpha, 0f).apply {
            duration = 160
            addUpdateListener {
                hintAlpha = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun beginDrag(x: Float, y: Float) {
        fadeHintNow()
        startRect.set(sel)
        downX = x
        downY = y
        val corner = hitCorner(x, y)
        if (corner != null) {
            drag = Drag.RESIZE
            dragCorner = corner
            if (mode == CaptureMode.CIRCLE) {
                startDist = hypot(x - sel.centerX(), y - sel.centerY())
                startRadius = min(sel.width(), sel.height()) / 2f
            } else {
                val grabbed = when (corner) {
                    Corner.TL -> PointF(sel.left, sel.top)
                    Corner.TR -> PointF(sel.right, sel.top)
                    Corner.BL -> PointF(sel.left, sel.bottom)
                    Corner.BR -> PointF(sel.right, sel.bottom)
                }
                grabX = x - grabbed.x
                grabY = y - grabbed.y
                when (corner) {
                    Corner.TL -> anchorPt.set(sel.right, sel.bottom)
                    Corner.TR -> anchorPt.set(sel.left, sel.bottom)
                    Corner.BL -> anchorPt.set(sel.right, sel.top)
                    Corner.BR -> anchorPt.set(sel.left, sel.top)
                }
            }
        } else if (isInside(x, y)) {
            drag = Drag.MOVE
        } else {
            drag = Drag.CREATE
            createdAny = false
            anchorPt.set(x, y)
        }
    }

    private fun updateDrag(x: Float, y: Float) {
        when (drag) {
            Drag.NONE -> return

            Drag.MOVE -> {
                sel.set(startRect)
                sel.offset(x - downX, y - downY)
                clampToBounds()
            }

            Drag.RESIZE -> {
                if (mode == CaptureMode.CIRCLE) {
                    val dist = hypot(x - startRect.centerX(), y - startRect.centerY())
                    val newRadius = startRadius + (dist - startDist)
                    setSquare(startRect.centerX(), startRect.centerY(), newRadius * 2f)
                } else if (ratioLocked) {
                    squareFromAnchor(x - grabX, y - grabY)
                } else {
                    rectFromAnchor(x - grabX, y - grabY)
                }
            }

            Drag.CREATE -> {
                if (!createdAny && hypot(x - anchorPt.x, y - anchorPt.y) < touchSlop) return
                createdAny = true
                if (mode == CaptureMode.CIRCLE) {
                    val r = hypot(x - anchorPt.x, y - anchorPt.y)
                    setSquare(anchorPt.x, anchorPt.y, max(r, minSize / 2f) * 2f)
                } else if (ratioLocked) {
                    squareFromAnchor(x, y)
                } else {
                    rectFromAnchor(x, y)
                }
            }
        }
        invalidate()
    }

    private fun endDrag() {
        if (drag == Drag.CREATE && !createdAny) {
            sel.set(startRect)
        }
        drag = Drag.NONE
        invalidate()
    }

    /** Cuadrado que parte de [anchorPt] y crece hacia el punto (px, py). */
    private fun squareFromAnchor(px: Float, py: Float) {
        val dx = px - anchorPt.x
        val dy = py - anchorPt.y
        val dirX = if (dx >= 0f) 1f else -1f
        val dirY = if (dy >= 0f) 1f else -1f
        val roomX = if (dirX > 0f) width - anchorPt.x else anchorPt.x
        val roomY = if (dirY > 0f) height - anchorPt.y else anchorPt.y
        val upper = max(minSize, min(roomX, roomY))
        val s = max(abs(dx), abs(dy)).coerceIn(minSize, upper)
        val x2 = anchorPt.x + dirX * s
        val y2 = anchorPt.y + dirY * s
        sel.set(min(anchorPt.x, x2), min(anchorPt.y, y2), max(anchorPt.x, x2), max(anchorPt.y, y2))
        clampToBounds()
    }

    /** Rectángulo libre entre [anchorPt] y el punto (px, py). */
    private fun rectFromAnchor(px: Float, py: Float) {
        val cx = px.coerceIn(0f, width.toFloat())
        val cy = py.coerceIn(0f, height.toFloat())
        var l = min(anchorPt.x, cx)
        var r = max(anchorPt.x, cx)
        var t = min(anchorPt.y, cy)
        var b = max(anchorPt.y, cy)
        if (r - l < minSize) {
            if (cx >= anchorPt.x) r = l + minSize else l = r - minSize
        }
        if (b - t < minSize) {
            if (cy >= anchorPt.y) b = t + minSize else t = b - minSize
        }
        sel.set(l, t, r, b)
        clampToBounds()
    }

    // ------------------------------------------------------------------ dibujo

    override fun onDraw(canvas: Canvas) {
        canvas.drawBitmap(frozen, srcRect, dstRect, bitmapPaint)

        shapePath.reset()
        if (mode == CaptureMode.CIRCLE) {
            shapePath.addCircle(sel.centerX(), sel.centerY(), min(sel.width(), sel.height()) / 2f, Path.Direction.CW)
        } else {
            shapePath.addRect(sel, Path.Direction.CW)
        }

        // Velo oscuro con un agujero con la forma de la selección.
        val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        canvas.drawColor(scrimColor)
        canvas.drawPath(shapePath, clearPaint)
        canvas.restoreToCount(layer)

        canvas.drawPath(shapePath, outlineShadowPaint)
        canvas.drawPath(shapePath, outlinePaint)

        for (p in handlePoints()) {
            canvas.drawCircle(p.x, p.y, handleRadius, handleFill)
            canvas.drawCircle(p.x, p.y, handleRadius, handleRing)
        }

        drawSizeBadge(canvas)
        drawHint(canvas)
    }

    private fun selectionPixels(): Pair<Int, Int> {
        val w = sel.width() * frozen.width / max(1, width)
        val h = sel.height() * frozen.height / max(1, height)
        return if (mode == CaptureMode.CIRCLE) {
            val d = min(w, h).roundToInt()
            Pair(d, d)
        } else {
            Pair(w.roundToInt(), h.roundToInt())
        }
    }

    private fun drawPill(canvas: Canvas, text: String, cx: Float, cy: Float, alphaFactor: Float) {
        val padX = context.dp(12f)
        val margin = context.dp(8f)
        val pillHeight = context.dp(28f)
        val baseTextSize = pillText.textSize
        var textWidth = pillText.measureText(text)
        val maxTextWidth = width - 2f * (padX + margin)
        if (textWidth > maxTextWidth && maxTextWidth > 0f) {
            // En pantallas estrechas o con letra grande se reduce el texto para que quepa.
            pillText.textSize = baseTextSize * maxTextWidth / textWidth
            textWidth = pillText.measureText(text)
        }
        val half = textWidth / 2f + padX
        val minX = half + margin
        val maxX = width - half - margin
        // coerceIn lanza una excepción si el mínimo supera al máximo.
        val x = if (minX < maxX) cx.coerceIn(minX, maxX) else width / 2f
        pillRect.set(x - half, cy - pillHeight / 2f, x + half, cy + pillHeight / 2f)
        pillPaint.alpha = (230 * alphaFactor).roundToInt()
        pillText.alpha = (255 * alphaFactor).roundToInt()
        canvas.drawRoundRect(pillRect, pillHeight / 2f, pillHeight / 2f, pillPaint)
        val baseline = cy - (pillText.ascent() + pillText.descent()) / 2f
        canvas.drawText(text, x, baseline, pillText)
        pillText.textSize = baseTextSize
    }

    private fun drawSizeBadge(canvas: Canvas) {
        val (w, h) = selectionPixels()
        val text = context.getString(R.string.sel_dims, w, h)
        var cy = sel.top - context.dp(26f)
        if (cy < topInset + context.dp(24f)) cy = sel.bottom + context.dp(26f)
        drawPill(canvas, text, sel.centerX(), cy, 1f)
    }

    private fun drawHint(canvas: Canvas) {
        if (hintAlpha <= 0.01f) return
        drawPill(
            canvas,
            context.getString(R.string.sel_hint),
            width / 2f,
            topInset + context.dp(64f),
            hintAlpha
        )
    }
}
