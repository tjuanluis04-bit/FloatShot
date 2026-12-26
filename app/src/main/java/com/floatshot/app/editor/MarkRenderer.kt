package com.floatshot.app.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min

/**
 * Dibuja las anotaciones en coordenadas de la imagen. Lo usan el lienzo del editor y la
 * exportación, así que lo que se ve es exactamente lo que se guarda.
 */
internal class MarkRenderer {

    private val mosaics = HashMap<String, Bitmap>()

    /** Los trazos no cambian una vez creados, así que su Path se calcula una sola vez. */
    private val paths = HashMap<Long, Path>()

    /** La captura original: de sus píxeles salen las zonas pixeladas o difuminadas. */
    var source: Bitmap? = null
        set(value) {
            if (field !== value) {
                field = value
                mosaics.clear()
            }
        }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        strokeJoin = Paint.Join.ROUND
    }

    // Para ocultar: nada de suavizar bordes, que dejaría entrever el original.
    private val pixelPaint = Paint().apply { isFilterBitmap = false }
    private val blurPaint = Paint().apply { isFilterBitmap = true }
    private val solidPaint = Paint().apply { color = Color.BLACK }

    private val box = RectF()
    private val headPath = Path()

    fun draw(canvas: Canvas, marks: List<Mark>) {
        for (mark in marks) drawMark(canvas, mark)
    }

    fun drawMark(canvas: Canvas, mark: Mark) {
        when (mark) {
            is StrokeMark -> drawStroke(
                canvas,
                mark.points,
                paths.getOrPut(mark.id) { pathOf(mark.points) },
                mark.color,
                mark.width,
                mark.highlight,
            )

            is ShapeMark -> drawShape(canvas, mark)
            is TextMark -> drawText(canvas, mark)
            is HideMark -> drawHidden(canvas, mark)
        }
    }

    fun drawStroke(
        canvas: Canvas,
        points: List<Pt>,
        path: Path,
        color: Int,
        width: Float,
        highlight: Boolean,
    ) {
        val argb = if (highlight) (color and 0x00FFFFFF) or HIGHLIGHT_ALPHA else color
        if (points.size == 1) {
            // Un toque sin arrastrar deja un punto.
            dotPaint.color = argb
            canvas.drawCircle(points[0].x, points[0].y, width / 2f, dotPaint)
        } else {
            val paint = if (highlight) markerPaint else strokePaint
            paint.color = argb
            paint.strokeWidth = width
            canvas.drawPath(path, paint)
        }
    }

    private fun drawShape(canvas: Canvas, mark: ShapeMark) {
        strokePaint.color = mark.color
        strokePaint.strokeWidth = mark.width
        box.set(
            min(mark.start.x, mark.end.x),
            min(mark.start.y, mark.end.y),
            max(mark.start.x, mark.end.x),
            max(mark.start.y, mark.end.y),
        )
        when (mark.kind) {
            ShapeKind.RECTANGLE -> canvas.drawRect(box, strokePaint)
            ShapeKind.ELLIPSE -> canvas.drawOval(box, strokePaint)
            ShapeKind.ARROW -> {
                val head = arrowHead(mark.start, mark.end, mark.width)
                canvas.drawLine(mark.start.x, mark.start.y, head.shaftEnd.x, head.shaftEnd.y, strokePaint)
                headPath.reset()
                headPath.moveTo(mark.end.x, mark.end.y)
                headPath.lineTo(head.left.x, head.left.y)
                headPath.lineTo(head.right.x, head.right.y)
                headPath.close()
                headPaint.color = mark.color
                headPaint.strokeWidth = mark.width * 0.5f
                canvas.drawPath(headPath, headPaint)
            }
        }
    }

    private fun drawHidden(canvas: Canvas, mark: HideMark) {
        val image = source ?: return
        val area = pixelBox(mark.start, mark.end, image.width, image.height)
        if (area.isEmpty) return
        val left = area.left.toFloat()
        val top = area.top.toFloat()
        val right = area.right.toFloat()
        val bottom = area.bottom.toFloat()
        if (mark.style == HideStyle.SOLID) {
            canvas.drawRect(left, top, right, bottom, solidPaint)
            return
        }
        val mosaic = mosaics.getOrPut("${mark.style}:${mark.block}") {
            mosaicOf(image, mark.block, mark.style)
        }
        canvas.save()
        canvas.clipRect(left, top, right, bottom)
        // Cada píxel del mosaico cubre un bloque de la imagen.
        box.set(0f, 0f, (mosaic.width * mark.block).toFloat(), (mosaic.height * mark.block).toFloat())
        val paint = if (mark.style == HideStyle.PIXELATE) pixelPaint else blurPaint
        canvas.drawBitmap(mosaic, null, box, paint)
        canvas.restore()
    }

    /** Versión reducida de [image]: un píxel por cada bloque, con el color medio del bloque. */
    private fun mosaicOf(image: Bitmap, block: Int, style: HideStyle): Bitmap {
        val columns = (image.width + block - 1) / block
        val rows = (image.height + block - 1) / block
        var colors = IntArray(columns * rows)
        val strip = IntArray(image.width * block)
        for (row in 0 until rows) {
            val top = row * block
            val height = min(block, image.height - top)
            image.getPixels(strip, 0, image.width, 0, top, image.width, height)
            averageBlocks(strip, image.width, height, block, colors, row * columns)
        }
        if (style == HideStyle.BLUR) colors = boxBlur(colors, columns, rows, passes = 2)
        return Bitmap.createBitmap(colors, columns, rows, Bitmap.Config.ARGB_8888)
    }

    fun textBounds(mark: TextMark): RectF {
        textPaint.textSize = mark.size
        val lines = mark.text.split('\n')
        var width = 0f
        for (line in lines) width = maxOf(width, textPaint.measureText(line))
        val height = textPaint.fontSpacing * lines.size
        return RectF(
            mark.center.x - width / 2f,
            mark.center.y - height / 2f,
            mark.center.x + width / 2f,
            mark.center.y + height / 2f,
        )
    }

    /** El texto que está bajo [point]; si hay varios, el de más arriba. */
    fun textAt(marks: List<Mark>, point: Pt, slack: Float): TextMark? {
        for (mark in marks.asReversed()) {
            if (mark !is TextMark) continue
            val b = textBounds(mark)
            val insideX = point.x >= b.left - slack && point.x <= b.right + slack
            val insideY = point.y >= b.top - slack && point.y <= b.bottom + slack
            if (insideX && insideY) return mark
        }
        return null
    }

    private fun drawText(canvas: Canvas, mark: TextMark) {
        textPaint.textSize = mark.size
        val lines = mark.text.split('\n')
        val lineHeight = textPaint.fontSpacing
        var baseline = mark.center.y - lineHeight * lines.size / 2f - textPaint.ascent()
        for (line in lines) {
            // Primero un borde que contraste, para que se lea sobre cualquier fondo.
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeWidth = mark.size * 0.14f
            textPaint.color = if (isLightColor(mark.color)) OUTLINE_DARK else OUTLINE_LIGHT
            canvas.drawText(line, mark.center.x, baseline, textPaint)

            textPaint.style = Paint.Style.FILL
            textPaint.color = mark.color
            canvas.drawText(line, mark.center.x, baseline, textPaint)
            baseline += lineHeight
        }
    }

    companion object {
        private const val OUTLINE_DARK = 0x99000000.toInt()
        private const val OUTLINE_LIGHT = 0xCCFFFFFF.toInt()
        private const val HIGHLIGHT_ALPHA = 0x66000000

        /** Curva suave que pasa por los puntos medios del trazo. */
        fun pathOf(points: List<Pt>): Path {
            val path = Path()
            if (points.isEmpty()) return path
            path.moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size) {
                val previous = points[i - 1]
                val current = points[i]
                path.quadTo(
                    previous.x,
                    previous.y,
                    (previous.x + current.x) / 2f,
                    (previous.y + current.y) / 2f,
                )
            }
            val last = points[points.size - 1]
            path.lineTo(last.x, last.y)
            return path
        }

        /**
         * Copia de [base] con las anotaciones encima. Se pintan con SRC_ATOP, es decir, sólo donde
         * la imagen es opaca: un recorte circular sigue siendo un círculo con esquinas transparentes.
         */
        fun export(base: Bitmap, marks: List<Mark>): Bitmap? {
            val out = base.copy(Bitmap.Config.ARGB_8888, true) ?: return null
            val canvas = Canvas(out)
            val onImage = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
            val layer = canvas.saveLayer(0f, 0f, out.width.toFloat(), out.height.toFloat(), onImage)
            val renderer = MarkRenderer()
            renderer.source = base
            renderer.draw(canvas, marks)
            canvas.restoreToCount(layer)
            return out
        }
    }
}
