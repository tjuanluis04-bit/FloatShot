package com.floatshot.app.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import com.floatshot.app.overlay.dp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Lienzo del editor: muestra la captura encajada y recoge los gestos.
 *
 * Con el lápiz y el resaltador, un dedo traza. Con las figuras y con «Ocultar», se arrastra de una
 * esquina a otra. Con «Texto», tocar añade, arrastrar mueve, pellizcar cambia el tamaño y volver a
 * tocar un texto seleccionado lo edita.
 */
@SuppressLint("ViewConstructor")
internal class EditorCanvasView(
    context: Context,
    private val model: EditorViewModel,
) : View(context) {

    private val renderer = MarkRenderer()
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val selectionShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x99000000.toInt()
        strokeWidth = context.dp(3.5f)
    }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = context.dp(1.5f)
        pathEffect = DashPathEffect(floatArrayOf(context.dp(6f), context.dp(5f)), 0f)
    }
    private val clip = Path()
    private val margin = context.dp(12f)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var fit = Fit(1f, 0f, 0f)

    // Gesto en curso. La herramienta y sus ajustes se fijan al apoyar el dedo, así que tocar la
    // barra con otro dedo no cambia lo que se está dibujando.
    private var gestureTool = EditorTool.PENCIL
    private var pointerId = -1
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var pinched = false
    private var liveColor = 0
    private var liveWidth = 0f
    private var liveStyle = HideStyle.PIXELATE
    private var liveBlock = 1

    // Trazo a mano alzada
    private val livePoints = ArrayList<Pt>()
    private val livePath = Path()

    // Figura o zona que se está arrastrando
    private var anchor: Pt? = null
    private var corner: Pt? = null

    // Texto que se está moviendo
    private var dragged: TextMark? = null
    private var grabX = 0f
    private var grabY = 0f

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                if (model.selectedText() == null) return false
                model.document.beginChange()
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val text = model.selectedText() ?: return true
                val smallest = context.dp(10f) / fit.scale
                val largest = context.dp(160f) / fit.scale
                val size = (text.size * detector.scaleFactor).coerceIn(smallest, largest)
                model.document.update(text.copy(size = size))
                model.changed()
                invalidate()
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                model.document.endChange()
                model.changed()
            }
        }
    ).apply { isQuickScaleEnabled = false }

    /** Compose llama aquí cuando cambia algo que se ve en el lienzo. */
    fun redraw(@Suppress("UNUSED_PARAMETER") vararg state: Any?) {
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val image = model.image ?: return
        updateFit()

        canvas.save()
        canvas.translate(fit.offsetX, fit.offsetY)
        canvas.scale(fit.scale, fit.scale)
        canvas.drawBitmap(image, 0f, 0f, imagePaint)

        // Las anotaciones no se salen de la forma de la captura (igual que al exportar).
        val width = image.width.toFloat()
        val height = image.height.toFloat()
        if (model.circle) {
            clip.reset()
            clip.addCircle(width / 2f, height / 2f, minOf(width, height) / 2f, Path.Direction.CW)
            canvas.clipPath(clip)
        } else {
            canvas.clipRect(0f, 0f, width, height)
        }
        renderer.source = image
        renderer.draw(canvas, model.document.marks)
        if (livePoints.isNotEmpty()) {
            val highlight = gestureTool == EditorTool.HIGHLIGHTER
            renderer.drawStroke(canvas, livePoints, livePath, liveColor, liveWidth, highlight)
        }
        val preview = if (moved) shapeMark(0L) else null
        if (preview != null) renderer.drawMark(canvas, preview)
        canvas.restore()

        // Sobre un fondo liso el pixelado no se nota: el contorno muestra qué zona se va a ocultar.
        if (preview is HideMark) {
            outline(
                canvas,
                min(preview.start.x, preview.end.x),
                min(preview.start.y, preview.end.y),
                max(preview.start.x, preview.end.x),
                max(preview.start.y, preview.end.y),
                pad = 0f,
            )
        }
        drawSelection(canvas)
    }

    private fun drawSelection(canvas: Canvas) {
        if (model.tool != EditorTool.TEXT) return
        val text = model.selectedText() ?: return
        val bounds = renderer.textBounds(text)
        outline(canvas, bounds.left, bounds.top, bounds.right, bounds.bottom, context.dp(6f))
    }

    /** Contorno discontinuo de un rectángulo dado en coordenadas de la imagen. */
    private fun outline(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, pad: Float) {
        val rect = RectF(
            fit.offsetX + left * fit.scale - pad,
            fit.offsetY + top * fit.scale - pad,
            fit.offsetX + right * fit.scale + pad,
            fit.offsetY + bottom * fit.scale + pad,
        )
        val radius = if (pad > 0f) context.dp(8f) else 0f
        canvas.drawRoundRect(rect, radius, radius, selectionShadow)
        canvas.drawRoundRect(rect, radius, radius, selectionPaint)
    }

    private fun updateFit() {
        val image = model.image ?: return
        fit = fitInside(image.width, image.height, width, height, margin)
        model.displayScale = fit.scale
    }

    // ------------------------------------------------------------------ gestos

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (model.image == null || model.busy || model.textRequest != null) {
            // Por ejemplo, tocar «Guardar» con otro dedo a mitad de un trazo.
            if (pointerId >= 0) cancelGesture()
            return false
        }
        updateFit()
        if (event.actionMasked == MotionEvent.ACTION_DOWN) gestureTool = model.tool
        if (gestureTool == EditorTool.TEXT) scaleDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> onDown(event)

            MotionEvent.ACTION_POINTER_DOWN -> {
                // Dos dedos es pellizcar (no arrastrar ni tocar): afecta al texto bajo el primero.
                if (gestureTool == EditorTool.TEXT) {
                    pinched = true
                    dragged?.let { model.select(it) }
                }
            }

            MotionEvent.ACTION_MOVE -> onMove(event)

            MotionEvent.ACTION_POINTER_UP -> {
                // Se levanta el dedo que dibujaba y quedan otros apoyados.
                if (gestureTool != EditorTool.TEXT && event.getPointerId(event.actionIndex) == pointerId) {
                    onUp()
                }
            }

            MotionEvent.ACTION_UP -> onUp()

            MotionEvent.ACTION_CANCEL -> cancelGesture()
        }
        return true
    }

    private fun onDown(event: MotionEvent) {
        pointerId = event.getPointerId(0)
        downX = event.x
        downY = event.y
        moved = false
        pinched = false
        clearLive()
        parent?.requestDisallowInterceptTouchEvent(true)

        val point = fit.toImage(event.x, event.y)
        liveColor = model.activeColor
        // Los grosores se eligen en dp de pantalla y se guardan en píxeles de imagen.
        liveWidth = context.dp(model.sizeDp(gestureTool.sizeKind)) / fit.scale
        when (gestureTool) {
            EditorTool.PENCIL, EditorTool.HIGHLIGHTER -> addPoint(point)

            EditorTool.ARROW, EditorTool.RECTANGLE, EditorTool.ELLIPSE -> startShape(point)

            EditorTool.HIDE -> {
                liveStyle = model.hideStyle
                // El bloque se mide en la captura (como su letra), no en la vista reducida.
                liveBlock = context.dp(model.sizeDp(SizeKind.HIDE)).roundToInt().coerceAtLeast(1)
                startShape(point)
            }

            EditorTool.TEXT -> {
                dragged = renderer.textAt(model.document.marks, point, context.dp(12f) / fit.scale)
                dragged?.let {
                    grabX = it.center.x - point.x
                    grabY = it.center.y - point.y
                }
            }
        }
        invalidate()
    }

    private fun onMove(event: MotionEvent) {
        val index = event.findPointerIndex(pointerId)
        if (index < 0) return
        val x = event.getX(index)
        val y = event.getY(index)
        if (!moved && hypot(x - downX, y - downY) > touchSlop) moved = true

        when (gestureTool) {
            EditorTool.PENCIL, EditorTool.HIGHLIGHTER -> {
                if (livePoints.isEmpty()) return
                for (h in 0 until event.historySize) {
                    addPoint(fit.toImage(event.getHistoricalX(index, h), event.getHistoricalY(index, h)))
                }
                addPoint(fit.toImage(x, y))
                invalidate()
            }

            EditorTool.TEXT -> if (moved && !pinched) dragText(x, y)

            else -> stretch(x, y)
        }
    }

    private fun dragText(x: Float, y: Float) {
        val id = dragged?.id ?: return
        val image = model.image ?: return
        val text = model.document.find(id) as? TextMark ?: return
        val point = fit.toImage(x, y)
        val center = clampToImage(
            Pt(point.x + grabX, point.y + grabY), image.width, image.height, model.circle
        )
        model.select(text)
        model.document.beginChange()
        model.document.update(text.copy(center = center))
        model.changed()
        invalidate()
    }

    private fun onUp() {
        when (gestureTool) {
            EditorTool.PENCIL, EditorTool.HIGHLIGHTER -> finishStroke()
            EditorTool.TEXT -> finishTextGesture()
            else -> finishShape()
        }
    }

    private fun finishTextGesture() {
        pointerId = -1
        val text = dragged
        dragged = null
        if (pinched || (text != null && moved)) {
            model.document.endChange()
            model.changed()
        } else if (text != null) {
            if (model.selectedId == text.id) model.requestEdit(text) else model.select(text)
        } else if (!moved) {
            requestNewText()
        }
        invalidate()
    }

    private fun requestNewText() {
        val image = model.image ?: return
        val point = fit.toImage(downX, downY)
        val outside = point.x < 0f || point.y < 0f || point.x > image.width || point.y > image.height
        if (!outside) {
            model.requestText(clampToImage(point, image.width, image.height, model.circle))
        }
    }

    private fun addPoint(point: Pt) {
        if (livePoints.isEmpty()) {
            livePath.reset()
            livePath.moveTo(point.x, point.y)
        } else {
            val last = livePoints[livePoints.size - 1]
            // Puntos a menos de un píxel de pantalla no aportan nada.
            if (hypot(point.x - last.x, point.y - last.y) * fit.scale < 1f) return
            livePath.quadTo(last.x, last.y, (last.x + point.x) / 2f, (last.y + point.y) / 2f)
        }
        livePoints.add(point)
    }

    private fun finishStroke() {
        pointerId = -1
        val image = model.image
        if (image == null || livePoints.isEmpty()) return
        val points = livePoints.toList()
        livePoints.clear()
        livePath.reset()

        // Un trazo hecho por completo fuera de la imagen no se vería: no se guarda.
        val slack = liveWidth / 2f
        val visible = points.any {
            it.x >= -slack && it.y >= -slack && it.x <= image.width + slack && it.y <= image.height + slack
        }
        if (visible) {
            val highlight = gestureTool == EditorTool.HIGHLIGHTER
            model.document.add(
                StrokeMark(model.document.newId(), liveColor, liveWidth, points, highlight)
            )
            model.changed()
        }
        invalidate()
    }

    private fun startShape(point: Pt) {
        val image = model.image ?: return
        // Empezar o acabar fuera de la imagen permite llegar justo hasta el borde.
        anchor = clampToImage(point, image.width, image.height, circle = false)
        corner = anchor
    }

    private fun stretch(x: Float, y: Float) {
        val image = model.image ?: return
        val start = anchor ?: return
        val end = clampToImage(fit.toImage(x, y), image.width, image.height, circle = false)
        corner = if (gestureTool == EditorTool.ELLIPSE) snapToCircle(start, end) else end
        invalidate()
    }

    /** La figura o zona que se está arrastrando ahora mismo, si la hay. */
    private fun shapeMark(id: Long): Mark? {
        val start = anchor ?: return null
        val end = corner ?: return null
        val kind = when (gestureTool) {
            EditorTool.ARROW -> ShapeKind.ARROW
            EditorTool.RECTANGLE -> ShapeKind.RECTANGLE
            EditorTool.ELLIPSE -> ShapeKind.ELLIPSE
            EditorTool.HIDE -> return HideMark(id, liveStyle, liveBlock, start, end)
            else -> return null
        }
        return ShapeMark(id, kind, liveColor, liveWidth, start, end)
    }

    private fun finishShape() {
        pointerId = -1
        val start = anchor ?: return
        val end = corner ?: return
        val pixelsPerDp = context.dp(1f) / fit.scale
        val intentional = moved && isIntentionalDrag(
            gestureTool, (end.x - start.x) / pixelsPerDp, (end.y - start.y) / pixelsPerDp
        )
        val mark = if (intentional) shapeMark(model.document.newId()) else null
        anchor = null
        corner = null
        if (mark != null) {
            model.document.add(mark)
            model.changed()
        }
        invalidate()
    }

    private fun clearLive() {
        livePoints.clear()
        livePath.reset()
        anchor = null
        corner = null
        dragged = null
    }

    private fun cancelGesture() {
        pointerId = -1
        clearLive()
        model.document.endChange()
        model.changed()
        invalidate()
    }
}
