package com.floatshot.app.service

import android.app.Activity
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.MediaActionSound
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.floatshot.app.ProjectionRequestActivity
import com.floatshot.app.R
import com.floatshot.app.capture.ScreenCaptureEngine
import com.floatshot.app.capture.Shaper
import com.floatshot.app.data.BubblePosition
import com.floatshot.app.data.CaptureMode
import com.floatshot.app.data.SavedShot
import com.floatshot.app.data.ScreenshotStore
import com.floatshot.app.data.SettingsRepository
import com.floatshot.app.editor.EditorActivity
import com.floatshot.app.overlay.BubbleView
import com.floatshot.app.overlay.DismissTargetView
import com.floatshot.app.overlay.Haptics
import com.floatshot.app.overlay.MenuOverlayView
import com.floatshot.app.overlay.PreviewCardView
import com.floatshot.app.overlay.SelectionOverlayView
import com.floatshot.app.overlay.dp
import com.floatshot.app.overlay.dpInt
import com.floatshot.app.overlay.overlayLayoutParams
import com.floatshot.app.overlay.realScreenSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.min

/**
 * Servicio en primer plano que mantiene viva la captura de pantalla (MediaProjection) y
 * muestra la burbuja flotante, el menú, el selector de área y la tarjeta de vista previa.
 */
class FloatingService : Service() {

    companion object {
        const val ACTION_START = "com.floatshot.app.action.START"
        const val ACTION_STOP = "com.floatshot.app.action.STOP"
        const val ACTION_CAPTURE_FULL = "com.floatshot.app.action.CAPTURE_FULL"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"
        private const val NOTIFICATION_ID = 1001

        /** Tiempo que damos a la burbuja y al menú para desaparecer antes de capturar. */
        private const val HIDE_SETTLE_MS = 140L
        private const val FRAME_TIMEOUT_MS = 450L
        private const val PREVIEW_DURATION_MS = 4800L

        /** Lo que tarda en cerrarse el panel de notificaciones. */
        private const val SHADE_COLLAPSE_MS = 600L

        /** Inicia (o reconecta) el servicio con el permiso de captura ya concedido. */
        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, FloatingService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, FloatingService::class.java).setAction(ACTION_STOP))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var windowManager: WindowManager
    private lateinit var haptics: Haptics
    private var shutter: MediaActionSound? = null

    private var engine: ScreenCaptureEngine? = null
    private var bubble: BubbleView? = null
    private var dismissTarget: DismissTargetView? = null
    private var menu: MenuOverlayView? = null
    private var selection: SelectionOverlayView? = null
    private var pendingFrame: Bitmap? = null
    private var preview: PreviewCardView? = null

    private var started = false
    private var busy = false
    private var overDismiss = false
    private var screenW = 0
    private var screenH = 0
    private var appliedSize = -1
    private var appliedOpacity = -1f
    private var settingsJob: Job? = null
    private var editorJob: Job? = null

    // ------------------------------------------------------------------ ciclo de vida

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        haptics = Haptics(this)
        shutter = MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) }
        updateScreenSize()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            if (!started) stopSelf()
            return START_NOT_STICKY
        }
        when (intent.action) {
            ACTION_START -> handleStart(intent)
            ACTION_CAPTURE_FULL -> if (started) captureFromNotification() else stopSelf()
            ACTION_STOP -> shutdown()
            else -> if (!started) stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!started) return
        updateScreenSize()
        closeMenu(animated = false, restoreBubble = true)
        cancelSelection()
        closePreview(animated = false)
        // Se redimensiona (en vez de recrearla) para que siga por debajo de la burbuja.
        dismissTarget?.let {
            val lp = it.layoutParams as WindowManager.LayoutParams
            lp.width = screenW
            runCatching { windowManager.updateViewLayout(it, lp) }
        }
        bubble?.let {
            it.setScreenSize(screenW, screenH)
            it.placeAt(SettingsRepository.bubblePosition())
            it.scheduleDock()
        }
    }

    override fun onDestroy() {
        teardown()
        scope.cancel()
        runCatching { shutter?.release() }
        shutter = null
        super.onDestroy()
    }

    private fun handleStart(intent: Intent) {
        // Android 14+: el servicio debe estar en primer plano (tipo mediaProjection)
        // ANTES de llamar a getMediaProjection().
        try {
            startAsForeground()
        } catch (e: Exception) {
            toast(R.string.toast_projection_error)
            shutdown()
            return
        }
        started = true

        if (!android.provider.Settings.canDrawOverlays(this)) {
            toast(R.string.setup_overlay_desc)
            shutdown()
            return
        }

        ServiceState.setRunning(true)
        try {
            ensureOverlays()
        } catch (e: Exception) {
            toast(R.string.toast_projection_error)
            shutdown()
            return
        }
        observeSettings()
        observeEditor()

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val data = projectionData(intent)
        if (resultCode == Activity.RESULT_OK && data != null) {
            attachProjection(resultCode, data)
        } else {
            bubble?.reconnectNeeded = true
        }
    }

    private fun startAsForeground() {
        Notifications.ensureChannel(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, Notifications.build(this), type)
    }

    private fun projectionData(intent: Intent): Intent? =
        IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)

    private fun attachProjection(resultCode: Int, data: Intent) {
        engine?.release()
        engine = null
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val projection = manager.getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("sin permiso de captura")
            val newEngine = ScreenCaptureEngine(this, projection) { onProjectionLost() }
            if (newEngine.start()) {
                engine = newEngine
                bubble?.reconnectNeeded = false
            } else {
                toast(R.string.toast_projection_error)
                bubble?.reconnectNeeded = true
            }
        } catch (e: Exception) {
            toast(R.string.toast_projection_error)
            bubble?.reconnectNeeded = true
        }
    }

    /** El usuario detuvo el uso compartido de pantalla desde el sistema. */
    private fun onProjectionLost() {
        engine?.release()
        engine = null
        closeMenu(animated = false, restoreBubble = true)
        cancelSelection()
        bubble?.reconnectNeeded = true
        busy = false
        toast(R.string.toast_projection_lost)
    }

    private fun observeSettings() {
        if (settingsJob?.isActive == true) return
        settingsJob = scope.launch {
            SettingsRepository.settings.collect { s ->
                haptics.enabled = s.haptics
                if (s.bubbleSizeDp != appliedSize || s.bubbleOpacity != appliedOpacity) {
                    appliedSize = s.bubbleSizeDp
                    appliedOpacity = s.bubbleOpacity
                    bubble?.applySettings(s.bubbleSizeDp, s.bubbleOpacity)
                }
            }
        }
    }

    /** Mientras el editor está en pantalla la burbuja se esconde para no tapar la imagen. */
    private fun observeEditor() {
        if (editorJob?.isActive == true) return
        editorJob = scope.launch {
            ServiceState.editorVisible.collect {
                // En mitad de una captura no se toca: al terminar, restoreBubble() aplica el estado.
                if (!busy && menu == null) applyBubbleVisibility()
            }
        }
    }

    private fun applyBubbleVisibility() {
        bubble?.visibility =
            if (ServiceState.editorVisible.value) View.INVISIBLE else View.VISIBLE
    }

    private fun shutdown() {
        teardown()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun teardown() {
        settingsJob?.cancel()
        settingsJob = null
        editorJob?.cancel()
        editorJob = null
        closeMenu(animated = false, restoreBubble = false)
        cancelSelection()
        closePreview(animated = false)
        removeOverlay(bubble)
        bubble = null
        removeOverlay(dismissTarget)
        dismissTarget = null
        engine?.release()
        engine = null
        busy = false
        started = false
        ServiceState.setRunning(false)
    }

    // ------------------------------------------------------------------ ventanas flotantes

    private fun updateScreenSize() {
        val size = realScreenSize()
        screenW = size.x
        screenH = size.y
    }

    private fun removeOverlay(view: View?) {
        if (view == null) return
        runCatching { windowManager.removeView(view) }
    }

    private fun recycleLater(bitmap: Bitmap?) {
        if (bitmap == null) return
        mainHandler.postDelayed({ if (!bitmap.isRecycled) bitmap.recycle() }, 700L)
    }

    private fun createDismissTarget() {
        val target = DismissTargetView(this)
        val lp = overlayLayoutParams(screenW, dpInt(DismissTargetView.WINDOW_HEIGHT_DP)).apply {
            gravity = Gravity.BOTTOM or Gravity.LEFT
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        windowManager.addView(target, lp)
        dismissTarget = target
    }

    private fun ensureOverlays() {
        updateScreenSize()
        if (dismissTarget == null) createDismissTarget()
        if (bubble == null) {
            val s = SettingsRepository.settings.value
            val lp = overlayLayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT
            )
            val view = BubbleView(this, windowManager, lp, bubbleHost)
            view.setScreenSize(screenW, screenH)
            view.applySettings(s.bubbleSizeDp, s.bubbleOpacity)
            view.placeAt(SettingsRepository.bubblePosition())
            appliedSize = s.bubbleSizeDp
            appliedOpacity = s.bubbleOpacity
            windowManager.addView(view, lp)
            bubble = view
            view.scheduleDock()
        }
    }

    private fun restoreBubble() {
        bubble?.let {
            applyBubbleVisibility()
            it.dockEnabled = true
            it.scheduleDock()
        }
    }

    // ------------------------------------------------------------------ burbuja

    private val bubbleHost = object : BubbleView.Host {
        override fun onBubbleTap() {
            openMenu()
        }

        override fun onDragStart() {
            overDismiss = false
            dismissTarget?.show()
            haptics.tick()
        }

        override fun onDragMove(centerX: Float, centerY: Float): Boolean {
            val targetX = screenW / 2f
            val targetY = screenH - dp(DismissTargetView.CENTER_FROM_BOTTOM_DP.toFloat())
            val over = hypot(centerX - targetX, centerY - targetY) < dp(70f)
            if (over != overDismiss) {
                overDismiss = over
                dismissTarget?.setActive(over)
                if (over) haptics.tick()
            }
            return over
        }

        override fun onDragEnd(overDismiss: Boolean) {
            this@FloatingService.overDismiss = false
            dismissTarget?.hide()
            if (overDismiss) {
                haptics.click()
                // Se cierra fuera del callback táctil para no quitar la ventana mientras procesa el evento.
                mainHandler.post {
                    toast(R.string.toast_stopped)
                    shutdown()
                }
            }
        }

        override fun onPositionSettled(position: BubblePosition) {
            SettingsRepository.saveBubblePosition(position)
        }
    }

    // ------------------------------------------------------------------ menú radial

    private val menuListener = object : MenuOverlayView.Listener {
        override fun onPick(mode: CaptureMode) {
            closeMenu(animated = true, restoreBubble = false) { startCapture(mode) }
        }

        override fun onDismiss() {
            closeMenu(animated = true, restoreBubble = true)
        }
    }

    private fun openMenu() {
        val b = bubble ?: return
        if (busy || menu != null) return
        if (engine?.isActive != true) {
            reconnect()
            return
        }
        b.cancelDock()
        b.dockEnabled = false
        val center = b.revealedCenter()
        val view = MenuOverlayView(this, center, screenW, screenH, b.diameterPx(), menuListener)
        try {
            windowManager.addView(view, overlayLayoutParams(screenW, screenH))
        } catch (e: Exception) {
            b.dockEnabled = true
            return
        }
        menu = view
        b.visibility = View.INVISIBLE
        view.expand()
    }

    private fun closeMenu(animated: Boolean, restoreBubble: Boolean, after: (() -> Unit)? = null) {
        val view = menu
        if (view == null) {
            after?.invoke()
            return
        }
        menu = null
        val finish: () -> Unit = {
            removeOverlay(view)
            if (restoreBubble) restoreBubble()
            after?.invoke()
        }
        if (animated) view.collapse(finish) else finish()
    }

    /** La captura se detuvo: pide de nuevo el permiso con la actividad invisible. */
    private fun reconnect() {
        applyBubbleVisibility()
        runCatching { startActivity(ProjectionRequestActivity.intent(this, goHome = false)) }
    }

    // ------------------------------------------------------------------ captura

    private fun captureFromNotification() {
        mainHandler.postDelayed(
            { if (started) startCapture(CaptureMode.FULL) },
            SHADE_COLLAPSE_MS
        )
    }

    private fun startCapture(mode: CaptureMode) {
        if (busy) return
        val eng = engine
        if (eng == null || !eng.isActive) {
            restoreBubble()
            reconnect()
            return
        }
        busy = true
        closeMenu(animated = false, restoreBubble = false)
        closePreview(animated = false)
        bubble?.cancelDock()

        scope.launch {
            try {
                // 1. Esconder todo lo nuestro y esperar a que ya no salga en pantalla.
                bubble?.visibility = View.INVISIBLE
                val hiddenAt = System.nanoTime()
                delay(HIDE_SETTLE_MS)
                eng.awaitFrameAfter(hiddenAt, FRAME_TIMEOUT_MS)

                // 2. Congelar el fotograma actual.
                val frame = withContext(Dispatchers.Default) { eng.grabBitmap() }
                if (frame == null) {
                    restoreBubble()
                    toast(R.string.toast_capture_failed)
                    busy = false
                    return@launch
                }

                if (mode == CaptureMode.FULL) {
                    finishCapture(frame, Rect(0, 0, frame.width, frame.height), CaptureMode.FULL)
                } else {
                    showSelection(frame, mode)
                }
            } catch (e: Exception) {
                restoreBubble()
                busy = false
            }
        }
    }

    private fun showSelection(frame: Bitmap, mode: CaptureMode) {
        val view = SelectionOverlayView(
            this,
            frame,
            mode,
            object : SelectionOverlayView.Listener {
                override fun onConfirm(area: Rect, mode: CaptureMode) {
                    removeOverlay(selection)
                    selection = null
                    pendingFrame = null
                    scope.launch { finishCapture(frame, area, mode) }
                }

                override fun onCancel() {
                    cancelSelection()
                }
            }
        )
        try {
            windowManager.addView(view, overlayLayoutParams(screenW, screenH))
            selection = view
            pendingFrame = frame
        } catch (e: Exception) {
            recycleLater(frame)
            restoreBubble()
            busy = false
        }
    }

    private fun cancelSelection() {
        val view = selection
        removeOverlay(view)
        selection = null
        recycleLater(pendingFrame)
        pendingFrame = null
        if (view != null) {
            restoreBubble()
            busy = false
        }
    }

    /** Recorta, guarda en la galería y enseña la vista previa. */
    private suspend fun finishCapture(frame: Bitmap, area: Rect, mode: CaptureMode) {
        try {
            restoreBubble()
            feedback()
            val settings = SettingsRepository.settings.value

            val shaped = withContext(Dispatchers.Default) {
                Shaper.crop(frame, area, circle = mode == CaptureMode.CIRCLE)
            }
            val thumb = withContext(Dispatchers.Default) { Shaper.thumbnail(shaped, 360) }
            val saved = ScreenshotStore.save(this, shaped, settings.format, mode)

            if (shaped !== frame) shaped.recycle()
            recycleLater(frame)

            if (saved == null) {
                toast(R.string.toast_save_failed)
            } else if (settings.showPreview) {
                showPreview(saved, thumb)
            } else {
                toast(R.string.toast_saved)
            }
        } catch (e: Exception) {
            recycleLater(frame)
            toast(R.string.toast_capture_failed)
        } finally {
            busy = false
        }
    }

    private fun feedback() {
        val s = SettingsRepository.settings.value
        if (s.sound) runCatching { shutter?.play(MediaActionSound.SHUTTER_CLICK) }
        haptics.enabled = s.haptics
        haptics.click()
        bubble?.pulse()
    }

    // ------------------------------------------------------------------ vista previa

    private fun showPreview(saved: SavedShot, thumb: Bitmap) {
        closePreview(animated = false)
        val width = min(screenW - dpInt(32), dpInt(380))
        val lp = overlayLayoutParams(width, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            // La ventana llega hasta el borde físico: hay que dejar sitio a la barra de navegación.
            y = dpInt(64)
        }
        val card = PreviewCardView(
            this,
            thumb,
            saved,
            PREVIEW_DURATION_MS,
            object : PreviewCardView.Listener {
                override fun onOpen() {
                    openInGallery(saved)
                }

                override fun onEdit() {
                    preview?.dismiss(0)
                    openEditor(saved)
                }

                override fun onShare() {
                    share(saved)
                    preview?.dismiss(0)
                }

                override fun onDelete() {
                    preview?.dismiss(0)
                    scope.launch {
                        val ok = ScreenshotStore.delete(this@FloatingService, saved.uri)
                        toast(if (ok) R.string.preview_deleted else R.string.toast_save_failed)
                    }
                }

                override fun onGone(view: PreviewCardView) {
                    removeOverlay(view)
                    if (preview === view) preview = null
                }
            }
        )
        try {
            windowManager.addView(card, lp)
            preview = card
            card.start()
        } catch (e: Exception) {
            toast(R.string.toast_saved)
        }
    }

    private fun closePreview(animated: Boolean) {
        val card = preview ?: return
        if (animated) {
            card.dismiss(0)
        } else {
            preview = null
            removeOverlay(card)
        }
    }

    private fun mimeOf(shot: SavedShot): String =
        if (shot.name.endsWith(".png", ignoreCase = true)) "image/png" else "image/jpeg"

    private fun openInGallery(shot: SavedShot) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(shot.uri, mimeOf(shot))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(intent) }
    }

    private fun openEditor(shot: SavedShot) {
        try {
            // Permitido desde segundo plano porque la app tiene «mostrar sobre otras apps».
            startActivity(EditorActivity.intent(this, shot))
        } catch (e: Exception) {
            toast(R.string.editor_load_failed)
        }
    }

    private fun share(shot: SavedShot) {
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeOf(shot))
            .putExtra(Intent.EXTRA_STREAM, shot.uri as android.os.Parcelable)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, getString(R.string.share_chooser))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(chooser) }
    }

    private fun toast(@StringRes message: Int) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
