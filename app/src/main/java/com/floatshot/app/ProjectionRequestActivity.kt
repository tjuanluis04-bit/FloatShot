package com.floatshot.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.floatshot.app.service.FloatingService

/**
 * Actividad invisible: muestra el diálogo del sistema para permitir la captura de pantalla
 * (MediaProjection), entrega el resultado al servicio flotante y se cierra sola.
 *
 * La usan tanto el botón "Iniciar burbuja" como la reconexión desde la propia burbuja.
 */
class ProjectionRequestActivity : ComponentActivity() {

    private var goHome = false

    private val launcher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                FloatingService.start(this, result.resultCode, data)
                if (goHome) {
                    // Al iniciar desde la app dejamos la burbuja sola sobre el escritorio.
                    runCatching {
                        startActivity(
                            Intent(Intent.ACTION_MAIN)
                                .addCategory(Intent.CATEGORY_HOME)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            } else {
                Toast.makeText(this, R.string.toast_projection_denied, Toast.LENGTH_LONG).show()
            }
            finish()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        goHome = intent.getBooleanExtra(EXTRA_GO_HOME, false)
        if (savedInstanceState != null) return

        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // Android 14+: sólo ofrece «Toda la pantalla» (sin la opción de una sola app).
                manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else {
                manager.createScreenCaptureIntent()
            }
            launcher.launch(captureIntent)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.toast_projection_error, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    companion object {
        private const val EXTRA_GO_HOME = "go_home"

        fun intent(context: Context, goHome: Boolean): Intent =
            Intent(context, ProjectionRequestActivity::class.java)
                .putExtra(EXTRA_GO_HOME, goHome)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
