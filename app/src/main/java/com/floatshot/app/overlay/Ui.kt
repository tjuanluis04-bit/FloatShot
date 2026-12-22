package com.floatshot.app.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

/** Paleta de FloatShot para las vistas flotantes (idéntica a la de la app). */
internal object Pal {
    val ink900 = 0xFF070A13.toInt()
    val ink800 = 0xFF0B1020.toInt()
    val ink700 = 0xFF121A2E.toInt()
    val ink600 = 0xFF1A2440.toInt()
    val line = 0xFF26324F.toInt()
    val violet = 0xFF7C5CFF.toInt()
    val cyan = 0xFF22D3EE.toInt()
    val success = 0xFF34D399.toInt()
    val warning = 0xFFFBBF24.toInt()
    val danger = 0xFFFB7185.toInt()
    val textPrimary = 0xFFEAF0FF.toInt()
    val textSecondary = 0xFF9AA7C7.toInt()

    /** Cristal oscuro translúcido para tarjetas y barras flotantes. */
    val glass = 0xF2101828.toInt()
    val glassSoft = 0x33FFFFFF
}

internal fun Context.dp(value: Float): Float = value * resources.displayMetrics.density

internal fun Context.dpInt(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

/** Tamaño real de la pantalla en píxeles (incluye barras del sistema). */
@Suppress("DEPRECATION")
internal fun Context.realScreenSize(): Point {
    val displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    val metrics = DisplayMetrics()
    val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
    if (display != null) display.getRealMetrics(metrics) else metrics.setTo(resources.displayMetrics)
    return Point(metrics.widthPixels, metrics.heightPixels)
}

/** Parámetros base de una ventana flotante (TYPE_APPLICATION_OVERLAY, sin foco). */
internal fun overlayLayoutParams(width: Int, height: Int): WindowManager.LayoutParams {
    val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
    return WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT
    ).apply {
        // LEFT y no START: las coordenadas de la burbuja son absolutas, también en idiomas RTL.
        gravity = Gravity.TOP or Gravity.LEFT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Android 11+ recorta por defecto las ventanas a las barras del sistema. Necesitamos
            // coordenadas de pantalla completa para alinear el menú y el recorte con la captura.
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
}

/** Icono vectorial de los recursos teñido con [color]. */
internal fun Context.tintedIcon(resId: Int, color: Int = Color.WHITE): Drawable {
    val drawable = checkNotNull(ContextCompat.getDrawable(this, resId)) { "drawable $resId" }
    return drawable.mutate().also { it.setTint(color) }
}

internal fun roundRectDrawable(
    color: Int,
    radiusPx: Float,
    strokeColor: Int = 0,
    strokeWidthPx: Int = 0,
): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.RECTANGLE
    cornerRadius = radiusPx
    setColor(color)
    if (strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
}

internal fun ovalDrawable(color: Int, strokeColor: Int = 0, strokeWidthPx: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        if (strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
    }

/** Círculo con el degradado de marca (violeta → cian). */
internal fun accentOval(): GradientDrawable =
    GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Pal.violet, Pal.cyan)).apply {
        shape = GradientDrawable.OVAL
    }

/** Rectángulo redondeado con el degradado de marca. */
internal fun accentRoundRect(radiusPx: Float): GradientDrawable =
    GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Pal.violet, Pal.cyan)).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
    }

/** Pequeño rebote al pulsar: reduce la escala mientras el dedo está encima. */
internal fun View.addPressFeedback(pressedScale: Float = 0.92f) {
    setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN ->
                v.animate().scaleX(pressedScale).scaleY(pressedScale).setDuration(80).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
        }
        false
    }
}
