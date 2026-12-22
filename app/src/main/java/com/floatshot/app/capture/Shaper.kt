package com.floatshot.app.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.roundToInt

/** Recortes de bitmaps: rectangular (pantalla completa / cuadrado) o circular con alfa. */
object Shaper {

    /**
     * Recorta [area] de [src]. Si [circle] es true devuelve un bitmap cuadrado con el
     * círculo inscrito y las esquinas transparentes.
     *
     * Ojo: para el recorte rectangular el resultado puede ser el mismo objeto que [src]
     * cuando [area] cubre todo el bitmap, así que quien llame no debe reciclar ambos.
     */
    fun crop(src: Bitmap, area: Rect, circle: Boolean): Bitmap {
        val left = area.left.coerceIn(0, src.width - 1)
        val top = area.top.coerceIn(0, src.height - 1)
        val right = area.right.coerceIn(left + 1, src.width)
        val bottom = area.bottom.coerceIn(top + 1, src.height)
        val w = right - left
        val h = bottom - top

        if (!circle) {
            return Bitmap.createBitmap(src, left, top, w, h)
        }

        val d = minOf(w, h)
        val sx = left + (w - d) / 2
        val sy = top + (h - d) / 2
        val out = Bitmap.createBitmap(d, d, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawCircle(d / 2f, d / 2f, d / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(src, Rect(sx, sy, sx + d, sy + d), Rect(0, 0, d, d), paint)
        return out
    }

    /** Miniatura con el lado mayor limitado a [maxSidePx]. Siempre devuelve un bitmap nuevo. */
    fun thumbnail(src: Bitmap, maxSidePx: Int): Bitmap {
        val scale = maxSidePx.toFloat() / max(src.width, src.height)
        if (scale >= 1f) return src.copy(Bitmap.Config.ARGB_8888, false) ?: src
        val w = max(1, (src.width * scale).roundToInt())
        val h = max(1, (src.height * scale).roundToInt())
        return Bitmap.createScaledBitmap(src, w, h, true)
    }
}
