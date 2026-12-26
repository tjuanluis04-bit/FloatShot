package com.floatshot.app.editor

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.floatshot.app.R
import com.floatshot.app.data.CaptureMode
import com.floatshot.app.data.SavedShot
import com.floatshot.app.service.ServiceState
import com.floatshot.app.ui.theme.FloatShotTheme

/** Editor de una captura: dibujo a color y texto. Se abre desde la vista previa. */
class EditorActivity : ComponentActivity() {

    private val model: EditorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // El editor es siempre oscuro: iconos claros en las barras del sistema.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        val uri = intent.data
        if (uri == null) {
            finish()
            return
        }
        model.load(
            uri = uri,
            name = intent.getStringExtra(EXTRA_NAME).orEmpty(),
            captureMode = CaptureMode.fromKey(intent.getStringExtra(EXTRA_MODE)) ?: CaptureMode.FULL,
        )

        setContent {
            FloatShotTheme(darkTheme = true) {
                EditorScreen(model = model, onClose = { finish() }, onEvent = { handle(it) })
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ServiceState.onEditorStarted()
    }

    override fun onStop() {
        ServiceState.onEditorStopped()
        super.onStop()
    }

    private fun handle(event: EditorEvent) {
        when (event) {
            EditorEvent.Saved -> {
                if (model.hasMarks) toast(R.string.editor_saved)
                finish()
            }

            is EditorEvent.Share -> share(event.uri, event.mime)

            EditorEvent.SaveFailed -> toast(R.string.toast_save_failed)

            EditorEvent.LoadFailed -> {
                toast(R.string.editor_load_failed)
                finish()
            }
        }
    }

    private fun share(uri: Uri, mime: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri as Parcelable)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching {
            startActivity(Intent.createChooser(send, getString(R.string.share_chooser)))
        }
    }

    private fun toast(message: Int) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val EXTRA_NAME = "name"
        private const val EXTRA_MODE = "mode"

        fun intent(context: Context, shot: SavedShot): Intent =
            Intent(context, EditorActivity::class.java)
                .setData(shot.uri)
                .putExtra(EXTRA_NAME, shot.name)
                .putExtra(EXTRA_MODE, shot.mode.key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
