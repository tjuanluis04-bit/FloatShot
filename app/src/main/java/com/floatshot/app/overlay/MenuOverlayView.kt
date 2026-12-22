package com.floatshot.app.overlay

import android.content.Context
import android.graphics.PointF
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.floatshot.app.R
import com.floatshot.app.data.CaptureMode
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Menú radial que se abre al tocar la burbuja: tres botones en abanico (pantalla completa,
 * cuadrado, círculo) con su etiqueta. Un toque fuera (o en el botón central) lo cierra.
 */
internal class MenuOverlayView(
    context: Context,
    private val anchor: PointF,
    private val screenW: Int,
    private val screenH: Int,
    private val bubbleDiameterPx: Int,
    private val listener: Listener,
) : FrameLayout(context) {

    interface Listener {
        fun onPick(mode: CaptureMode)
        fun onDismiss()
    }

    private class Item(
        val container: LinearLayout,
        val label: TextView,
        val dx: Float,
        val dy: Float,
    )

    private val scrim = View(context)
    private val items = ArrayList<Item>()
    private val centerButton = ImageView(context)
    private var collapsing = false

    init {
        // Las posiciones se calculan en coordenadas absolutas: sin espejo en idiomas RTL.
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        clipChildren = false
        clipToPadding = false

        scrim.setBackgroundColor(0x80070A13.toInt())
        scrim.alpha = 0f
        scrim.setOnClickListener { if (!collapsing) listener.onDismiss() }
        addView(
            scrim,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        buildItems()
        buildCenterButton()
    }

    private fun buildItems() {
        val specs = listOf(
            Triple(CaptureMode.FULL, R.drawable.ic_fullscreen, R.string.menu_full),
            Triple(CaptureMode.SQUARE, R.drawable.ic_crop_square, R.string.menu_square),
            Triple(CaptureMode.CIRCLE, R.drawable.ic_circle_outline, R.string.menu_circle),
        )
        val centers = computeCenters()
        val buttonSize = context.dpInt(56)
        val gap = context.dpInt(10)
        val labelOnLeft = anchor.x >= screenW / 2f

        specs.forEachIndexed { index, spec ->
            val mode = spec.first
            val labelText = context.getString(spec.third)
            val center = centers[index]

            val button = ImageView(context).apply {
                setImageDrawable(context.tintedIcon(spec.second))
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                val p = context.dpInt(15)
                setPadding(p, p, p, p)
                background = accentOval()
                elevation = context.dp(8f)
            }
            val label = TextView(context).apply {
                text = labelText
                setTextColor(Pal.textPrimary)
                textSize = 13f
                maxLines = 1
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(context.dpInt(14), context.dpInt(7), context.dpInt(14), context.dpInt(7))
                background = roundRectDrawable(Pal.glass, context.dp(18f), Pal.line, context.dpInt(1))
                alpha = 0f
            }

            val container = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false
                clipToPadding = false
                contentDescription = labelText
                isClickable = true
                isFocusable = true
                val buttonParams = LinearLayout.LayoutParams(buttonSize, buttonSize)
                val labelParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                if (labelOnLeft) {
                    buttonParams.leftMargin = gap
                    addView(label, labelParams)
                    addView(button, buttonParams)
                } else {
                    buttonParams.rightMargin = gap
                    addView(button, buttonParams)
                    addView(label, labelParams)
                }
                setOnClickListener { if (!collapsing) listener.onPick(mode) }
                addPressFeedback(0.94f)
            }

            container.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val cw = container.measuredWidth
            val ch = container.measuredHeight
            val buttonCx = if (labelOnLeft) cw - buttonSize / 2f else buttonSize / 2f
            val buttonCy = ch / 2f

            addView(
                container,
                FrameLayout.LayoutParams(cw, ch).apply {
                    gravity = Gravity.TOP or Gravity.START
                    leftMargin = (center.x - buttonCx).roundToInt()
                    topMargin = (center.y - buttonCy).roundToInt()
                }
            )

            // Estado inicial: plegado sobre la burbuja.
            val dx = anchor.x - center.x
            val dy = anchor.y - center.y
            container.pivotX = buttonCx
            container.pivotY = buttonCy
            container.translationX = dx
            container.translationY = dy
            container.scaleX = 0.3f
            container.scaleY = 0.3f
            container.alpha = 0f

            items += Item(container, label, dx, dy)
        }
    }

    private fun buildCenterButton() {
        val d = bubbleDiameterPx
        centerButton.apply {
            setImageDrawable(context.tintedIcon(R.drawable.ic_close))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val p = (d * 0.28f).roundToInt()
            setPadding(p, p, p, p)
            background = accentOval()
            elevation = context.dp(8f)
            contentDescription = context.getString(R.string.menu_close)
            rotation = -90f
            setOnClickListener { listener.onDismiss() }
        }
        addView(
            centerButton,
            FrameLayout.LayoutParams(d, d).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = (anchor.x - d / 2f).roundToInt()
                topMargin = (anchor.y - d / 2f).roundToInt()
            }
        )
    }

    /**
     * Posiciones de los tres botones en un arco que apunta al interior de la pantalla.
     * Si el arco se sale por arriba o abajo, se gira hasta que todo quepa.
     */
    private fun computeCenters(): List<PointF> {
        val radius = context.dp(100f)
        val margin = context.dp(34f)
        val spread = 48.0
        val base = if (anchor.x < screenW / 2f) 0.0 else 180.0
        val offsets = doubleArrayOf(
            0.0, 12.0, -12.0, 24.0, -24.0, 36.0, -36.0, 48.0, -48.0, 60.0, -60.0, 75.0, -75.0, 90.0, -90.0
        )
        var fallback: List<PointF>? = null
        for (offset in offsets) {
            val points = (-1..1).map { i ->
                val angle = Math.toRadians(base + offset + i * spread)
                PointF(
                    (anchor.x + radius * cos(angle)).toFloat(),
                    (anchor.y + radius * sin(angle)).toFloat()
                )
            }
            if (fallback == null) fallback = points
            val fits = points.all {
                it.x >= margin && it.x <= screenW - margin && it.y >= margin && it.y <= screenH - margin
            }
            if (fits) return points.sortedBy { it.y }
        }
        return (fallback ?: emptyList())
            .map {
                PointF(
                    it.x.coerceIn(margin, screenW - margin),
                    it.y.coerceIn(margin, screenH - margin)
                )
            }
            .sortedBy { it.y }
    }

    fun expand() {
        scrim.animate().alpha(1f).setDuration(200).start()
        centerButton.animate().rotation(0f).setDuration(240)
            .setInterpolator(DecelerateInterpolator()).start()
        items.forEachIndexed { i, item ->
            item.container.animate()
                .translationX(0f).translationY(0f)
                .scaleX(1f).scaleY(1f).alpha(1f)
                .setStartDelay(i * 40L)
                .setDuration(280)
                .setInterpolator(OvershootInterpolator(1.25f))
                .start()
            item.label.animate().alpha(1f)
                .setStartDelay(140L + i * 40L)
                .setDuration(180)
                .start()
        }
    }

    fun collapse(onEnd: () -> Unit) {
        if (collapsing) return
        collapsing = true
        centerButton.animate().rotation(-90f).setDuration(160).start()
        items.forEach { item ->
            item.label.animate().alpha(0f).setStartDelay(0).setDuration(80).start()
            item.container.animate()
                .translationX(item.dx).translationY(item.dy)
                .scaleX(0.3f).scaleY(0.3f).alpha(0f)
                .setStartDelay(0)
                .setDuration(180)
                .setInterpolator(AccelerateInterpolator())
                .start()
        }
        scrim.animate().alpha(0f).setDuration(180).withEndAction(onEnd).start()
    }
}
