package com.floatshot.app.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import kotlinx.coroutines.delay
import java.nio.ByteBuffer

/**
 * Motor de captura basado en MediaProjection.
 *
 * Android 14+ sólo permite crear UN VirtualDisplay por cada token de MediaProjection, así que
 * el display virtual se crea una sola vez y se mantiene vivo: el ImageReader recibe fotogramas
 * continuamente y sólo guardamos el más reciente. Al capturar convertimos ese fotograma en un
 * Bitmap (sin tener que pedir permiso otra vez).
 */
class ScreenCaptureEngine(
    context: Context,
    private val projection: MediaProjection,
    private val onProjectionStopped: () -> Unit,
) {
    private val displayManager =
        context.applicationContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val lock = Any()
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var reader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var latest: Image? = null
    private var lastFrameNanos = 0L

    private var width = 0
    private var height = 0
    private var densityDpi = 0

    @Volatile
    private var released = false

    /** true mientras el display virtual siga vivo (la proyección no se ha detenido). */
    val isActive: Boolean
        get() = !released && virtualDisplay != null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (released) return
            mainHandler.post { if (!released) onProjectionStopped() }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY || released) return
            val metrics = readDisplayMetrics() ?: return
            if (metrics.widthPixels != width || metrics.heightPixels != height ||
                metrics.densityDpi != densityDpi
            ) {
                rebuildSurface(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
            }
        }
    }

    /** Crea el display virtual. Devuelve false si Android lo rechaza. */
    fun start(): Boolean {
        val t = HandlerThread("floatshot-capture").also { it.start() }
        thread = t
        val h = Handler(t.looper)
        handler = h
        return try {
            // Android 14+: el callback debe registrarse ANTES de createVirtualDisplay.
            projection.registerCallback(projectionCallback, h)
            val metrics = readDisplayMetrics() ?: throw IllegalStateException("sin pantalla")
            synchronized(lock) {
                width = metrics.widthPixels
                height = metrics.heightPixels
                densityDpi = metrics.densityDpi
                val r = newReader()
                reader = r
                virtualDisplay = projection.createVirtualDisplay(
                    "FloatShot",
                    width,
                    height,
                    densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    r.surface,
                    null,
                    h
                )
            }
            if (virtualDisplay == null) {
                release()
                false
            } else {
                displayManager.registerDisplayListener(displayListener, h)
                true
            }
        } catch (e: Exception) {
            release()
            false
        }
    }

    /**
     * Espera (hasta [timeoutMs]) a que llegue un fotograma posterior a [sinceNanos]
     * (System.nanoTime). Sirve para asegurarnos de que la burbuja ya no sale en la imagen.
     */
    suspend fun awaitFrameAfter(sinceNanos: Long, timeoutMs: Long) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            val fresh = synchronized(lock) { lastFrameNanos >= sinceNanos }
            if (fresh) return
            delay(16)
        }
    }

    /** Convierte el último fotograma en un Bitmap opaco del tamaño real de la pantalla. */
    fun grabBitmap(): Bitmap? = synchronized(lock) {
        val image = latest ?: return null
        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val w = image.width
            val h = image.height
            val paddedWidth = rowStride / pixelStride

            val padded = Bitmap.createBitmap(paddedWidth, h, Bitmap.Config.ARGB_8888)
            buffer.rewind()
            val needed = rowStride * h
            if (buffer.remaining() >= needed) {
                padded.copyPixelsFromBuffer(buffer)
            } else {
                // Algunos dispositivos entregan la última fila sin relleno.
                val tmp = ByteBuffer.allocateDirect(needed)
                tmp.put(buffer)
                tmp.rewind()
                padded.copyPixelsFromBuffer(tmp)
            }
            val result = if (paddedWidth == w) {
                padded
            } else {
                Bitmap.createBitmap(padded, 0, 0, w, h).also { padded.recycle() }
            }
            result.setHasAlpha(false)
            result
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    fun release() {
        if (released) return
        released = true
        runCatching { displayManager.unregisterDisplayListener(displayListener) }
        synchronized(lock) {
            runCatching { latest?.close() }
            latest = null
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null
            runCatching { reader?.close() }
            reader = null
        }
        runCatching { projection.unregisterCallback(projectionCallback) }
        runCatching { projection.stop() }
        thread?.quitSafely()
        thread = null
        handler = null
    }

    // ---------------------------------------------------------------------------------

    private fun newReader(): ImageReader {
        val r = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        r.setOnImageAvailableListener({ source -> onFrame(source) }, handler)
        return r
    }

    private fun onFrame(source: ImageReader) {
        val image = try {
            source.acquireLatestImage()
        } catch (e: Exception) {
            null
        } ?: return
        synchronized(lock) {
            if (released || source !== reader) {
                image.close()
                return
            }
            latest?.close()
            latest = image
            lastFrameNanos = System.nanoTime()
        }
    }

    /** La pantalla rotó o cambió de tamaño: se redimensiona el display y se cambia el lector. */
    private fun rebuildSurface(newWidth: Int, newHeight: Int, newDpi: Int) {
        synchronized(lock) {
            if (released) return
            val old = reader
            runCatching { latest?.close() }
            latest = null
            width = newWidth
            height = newHeight
            densityDpi = newDpi
            val r = newReader()
            reader = r
            runCatching {
                virtualDisplay?.resize(newWidth, newHeight, newDpi)
                virtualDisplay?.surface = r.surface
            }
            runCatching { old?.close() }
        }
    }

    @Suppress("DEPRECATION")
    private fun readDisplayMetrics(): DisplayMetrics? {
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        val metrics = DisplayMetrics()
        display.getRealMetrics(metrics)
        return metrics
    }
}
