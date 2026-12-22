package com.floatshot.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.floatshot.app.service.FloatingService

/**
 * Actividad sin interfaz para la acción «Capturar pantalla» de la notificación.
 *
 * Un PendingIntent que arranca el servicio directamente deja abierto el panel de notificaciones,
 * que saldría en la captura. Al abrir una actividad, Android cierra el panel.
 */
class CaptureShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startService(
            Intent(this, FloatingService::class.java)
                .setAction(FloatingService.ACTION_CAPTURE_FULL)
        )
        finish()
    }
}
