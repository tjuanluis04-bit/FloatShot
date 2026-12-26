package com.floatshot.app.editor

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

// Cálculos del editor, sin dependencias de Android.

/** Cómo se coloca la imagen dentro del lienzo: escala y desplazamiento. */
data class Fit(val scale: Float, val offsetX: Float, val offsetY: Float) {
    fun toImage(x: Float, y: Float): Pt = Pt((x - offsetX) / scale, (y - offsetY) / scale)
}

/** Encaja la imagen centrada en la vista, dejando [padding] píxeles de margen. */
fun fitInside(imageWidth: Int, imageHeight: Int, viewWidth: Int, viewHeight: Int, padding: Float): Fit {
    if (imageWidth <= 0 || imageHeight <= 0) return Fit(1f, 0f, 0f)
    val availableWidth = (viewWidth - 2f * padding).coerceAtLeast(1f)
    val availableHeight = (viewHeight - 2f * padding).coerceAtLeast(1f)
    val scale = min(availableWidth / imageWidth, availableHeight / imageHeight)
    return Fit(
        scale = scale,
        offsetX = (viewWidth - imageWidth * scale) / 2f,
        offsetY = (viewHeight - imageHeight * scale) / 2f,
    )
}

/** Mantiene un punto dentro de la imagen (o del círculo, en los recortes redondos). */
fun clampToImage(point: Pt, width: Int, height: Int, circle: Boolean): Pt {
    if (!circle) {
        return Pt(point.x.coerceIn(0f, width.toFloat()), point.y.coerceIn(0f, height.toFloat()))
    }
    val centerX = width / 2f
    val centerY = height / 2f
    val radius = min(width, height) / 2f * 0.9f
    val dx = point.x - centerX
    val dy = point.y - centerY
    val distance = hypot(dx, dy)
    if (distance <= radius) return point
    return Pt(centerX + dx / distance * radius, centerY + dy / distance * radius)
}

/** Sirve para elegir un borde que contraste con el color del texto. */
fun isLightColor(argb: Int): Boolean {
    val red = (argb shr 16) and 0xFF
    val green = (argb shr 8) and 0xFF
    val blue = argb and 0xFF
    return (299 * red + 587 * green + 114 * blue) / 1000 > 150
}

/** Rectángulo en píxeles enteros; [right] y [bottom] quedan fuera. */
data class PixelBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val isEmpty: Boolean get() = right <= left || bottom <= top
}

/**
 * La zona entre dos esquinas, redondeada hacia fuera y recortada a la imagen. Al ocultar datos no
 * puede quedar ni un píxel a medias en el borde.
 */
fun pixelBox(a: Pt, b: Pt, width: Int, height: Int): PixelBox = PixelBox(
    left = floor(min(a.x, b.x)).toInt().coerceIn(0, width),
    top = floor(min(a.y, b.y)).toInt().coerceIn(0, height),
    right = ceil(max(a.x, b.x)).toInt().coerceIn(0, width),
    bottom = ceil(max(a.y, b.y)).toInt().coerceIn(0, height),
)

/** Las dos esquinas traseras de la punta de una flecha y dónde debe terminar el asta. */
data class ArrowHead(val left: Pt, val right: Pt, val shaftEnd: Pt)

fun arrowHead(start: Pt, end: Pt, width: Float): ArrowHead {
    val length = hypot(end.x - start.x, end.y - start.y)
    if (length == 0f) return ArrowHead(end, end, end)
    val ux = (end.x - start.x) / length
    val uy = (end.y - start.y) / length
    // En una flecha muy corta la punta se reduce para que aún se vea el asta.
    val head = min(width * 4.5f, length * 0.6f)
    val half = head * 0.55f
    val baseX = end.x - ux * head
    val baseY = end.y - uy * head
    return ArrowHead(
        left = Pt(baseX - uy * half, baseY + ux * half),
        right = Pt(baseX + uy * half, baseY - ux * half),
        shaftEnd = Pt(end.x - ux * head * 0.8f, end.y - uy * head * 0.8f),
    )
}

/** Si el óvalo que se arrastra es casi redondo, lo convierte en un círculo exacto. */
fun snapToCircle(start: Pt, end: Pt): Pt {
    val dx = end.x - start.x
    val dy = end.y - start.y
    val width = abs(dx)
    val height = abs(dy)
    if (abs(width - height) > max(width, height) * 0.12f) return end
    // El lado menor: el círculo nunca se sale de lo que ya cubría el óvalo.
    val side = min(width, height)
    return Pt(start.x + side * sign(dx), start.y + side * sign(dy))
}

/** ¿El arrastre es lo bastante grande para no ser un toque sin querer? Medidas en dp de pantalla. */
fun isIntentionalDrag(tool: EditorTool, dx: Float, dy: Float): Boolean =
    if (tool == EditorTool.ARROW) {
        hypot(dx, dy) >= 20f
    } else {
        max(abs(dx), abs(dy)) >= 12f && min(abs(dx), abs(dy)) >= 4f
    }

private const val OPAQUE = 0xFF000000.toInt()

/** Para las celdas sin ningún píxel visible (fuera de un recorte circular). */
private const val EMPTY_CELL = 0xFF808080.toInt()

/**
 * Promedia una franja de [height] filas en celdas de [block] píxeles y escribe en [out], a partir
 * de [offset], un color por celda. Los píxeles transparentes no cuentan y el resultado es siempre
 * opaco: así no se transparenta nada de lo que se quiere ocultar.
 */
fun averageBlocks(strip: IntArray, width: Int, height: Int, block: Int, out: IntArray, offset: Int) {
    var cell = 0
    var left = 0
    while (left < width) {
        val right = min(left + block, width)
        var weight = 0L
        var red = 0L
        var green = 0L
        var blue = 0L
        for (y in 0 until height) {
            val row = y * width
            for (x in left until right) {
                val pixel = strip[row + x]
                val alpha = pixel ushr 24
                weight += alpha
                red += ((pixel shr 16) and 0xFF) * alpha
                green += ((pixel shr 8) and 0xFF) * alpha
                blue += (pixel and 0xFF) * alpha
            }
        }
        out[offset + cell] = if (weight == 0L) {
            EMPTY_CELL
        } else {
            OPAQUE or
                ((red / weight).toInt() shl 16) or
                ((green / weight).toInt() shl 8) or
                (blue / weight).toInt()
        }
        cell++
        left = right
    }
}

/** Desenfoque de caja 3×3 sobre la rejilla de celdas, repetido [passes] veces. */
fun boxBlur(colors: IntArray, columns: Int, rows: Int, passes: Int): IntArray {
    var current = colors
    repeat(passes) {
        val next = IntArray(current.size)
        for (y in 0 until rows) {
            for (x in 0 until columns) {
                var red = 0
                var green = 0
                var blue = 0
                for (dy in -1..1) {
                    val row = (y + dy).coerceIn(0, rows - 1) * columns
                    for (dx in -1..1) {
                        val pixel = current[row + (x + dx).coerceIn(0, columns - 1)]
                        red += (pixel shr 16) and 0xFF
                        green += (pixel shr 8) and 0xFF
                        blue += pixel and 0xFF
                    }
                }
                next[y * columns + x] = OPAQUE or ((red / 9) shl 16) or ((green / 9) shl 8) or (blue / 9)
            }
        }
        current = next
    }
    return current
}
