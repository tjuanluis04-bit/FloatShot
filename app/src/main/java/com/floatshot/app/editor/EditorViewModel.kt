package com.floatshot.app.editor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.floatshot.app.R
import com.floatshot.app.data.CaptureMode
import com.floatshot.app.data.ImageFormat
import com.floatshot.app.data.SavedShot
import com.floatshot.app.data.ScreenshotStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Cuadro de texto abierto: para uno nuevo en [at] o editando [mark]. */
data class TextRequest(val mark: TextMark?, val at: Pt)

/** Cosas que la actividad tiene que hacer una sola vez. */
sealed interface EditorEvent {
    data object Saved : EditorEvent
    data class Share(val uri: Uri, val mime: String) : EditorEvent
    data object SaveFailed : EditorEvent
    data object LoadFailed : EditorEvent
}

internal const val DEFAULT_COLOR = 0xFFFF3B30.toInt()

private const val DEFAULT_MARKER_COLOR = 0xFFFFD60A.toInt()

private const val MAX_TEXT_LENGTH = 200

/** Estado del editor. Sobrevive a los giros de pantalla. */
class EditorViewModel(app: Application) : AndroidViewModel(app) {

    val document = EditorDocument()

    /** Sube con cada cambio del documento para que la pantalla y el lienzo se redibujen. */
    var version by mutableIntStateOf(0)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var hasMarks by mutableStateOf(false)
        private set
    var image by mutableStateOf<Bitmap?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    var tool by mutableStateOf(EditorTool.PENCIL)
        private set

    /** Color del lápiz, las figuras y el texto. */
    var color by mutableIntStateOf(DEFAULT_COLOR)

    /** El resaltador recuerda su propio color. */
    private var markerColor by mutableIntStateOf(DEFAULT_MARKER_COLOR)

    /** Color de la herramienta activa. */
    val activeColor: Int get() = if (tool == EditorTool.HIGHLIGHTER) markerColor else color

    var hideStyle by mutableStateOf(HideStyle.PIXELATE)

    /** Tamaños elegidos (en dp); los que faltan usan su valor inicial. */
    private val sizes = mutableStateMapOf<SizeKind, Float>()

    fun sizeDp(kind: SizeKind): Float = sizes[kind] ?: kind.default

    var selectedId by mutableStateOf<Long?>(null)
    var textRequest by mutableStateOf<TextRequest?>(null)
        private set
    var draft by mutableStateOf(TextFieldValue(""))
        private set
    var event by mutableStateOf<EditorEvent?>(null)

    /** Píxeles de pantalla por píxel de imagen; lo actualiza el lienzo. */
    var displayScale = 1f

    var circle = false
        private set

    private var source: Uri? = null
    private var fileName = ""
    private var mode = CaptureMode.FULL
    private var savedMarks: List<Mark> = emptyList()
    private var savedCopy: SavedShot? = null

    private val density: Float get() = getApplication<Application>().resources.displayMetrics.density

    val hasUnsavedChanges: Boolean
        get() = document.marks.isNotEmpty() && document.marks != savedMarks

    fun load(uri: Uri, name: String, captureMode: CaptureMode) {
        if (source != null) return
        source = uri
        fileName = name
        mode = captureMode
        circle = captureMode == CaptureMode.CIRCLE
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
            if (bitmap == null) event = EditorEvent.LoadFailed else image = bitmap
        }
    }

    /** Llamar después de cada cambio en [document]. */
    fun changed() {
        version++
        canUndo = document.canUndo
        canRedo = document.canRedo
        hasMarks = document.marks.isNotEmpty()
        if (selectedId != null && document.find(selectedId) == null) selectedId = null
    }

    fun undo() {
        if (document.undo()) changed()
    }

    fun redo() {
        if (document.redo()) changed()
    }

    fun chooseTool(next: EditorTool) {
        tool = next
        selectedId = null
    }

    fun selectedText(): TextMark? = document.find(selectedId) as? TextMark

    fun select(text: TextMark) {
        selectedId = text.id
        color = text.color
    }

    /** Color elegido en la paleta; si hay un texto seleccionado, cambia también el suyo. */
    fun pickColor(value: Int) {
        if (tool == EditorTool.HIGHLIGHTER) {
            markerColor = value
            return
        }
        color = value
        val text = selectedText() ?: return
        if (tool == EditorTool.TEXT) {
            document.replace(text.copy(color = value))
            changed()
        }
    }

    /** Valor del deslizador (en dp): el del texto seleccionado o el de la herramienta activa. */
    fun sizeValue(): Float {
        val text = if (tool == EditorTool.TEXT) selectedText() else null
        return if (text != null) text.size * displayScale / density else sizeDp(tool.sizeKind)
    }

    fun changeSize(dp: Float) {
        sizes[tool.sizeKind] = dp
        if (tool != EditorTool.TEXT) return
        val text = selectedText() ?: return
        document.beginChange()
        document.update(text.copy(size = dp * density / displayScale))
        changed()
    }

    fun finishSizeChange() {
        document.endChange()
        changed()
    }

    // ------------------------------------------------------------------ texto

    fun requestText(at: Pt) {
        selectedId = null
        draft = TextFieldValue("")
        textRequest = TextRequest(null, at)
    }

    fun requestEdit(mark: TextMark) {
        select(mark)
        draft = TextFieldValue(mark.text, TextRange(mark.text.length))
        textRequest = TextRequest(mark, mark.center)
    }

    fun changeDraft(value: TextFieldValue) {
        if (value.text.length <= MAX_TEXT_LENGTH) draft = value
    }

    fun cancelText() {
        // Si se estaba editando, la paleta vuelve al color que tiene ese texto.
        textRequest?.mark?.let { color = it.color }
        textRequest = null
    }

    fun deleteText() {
        val mark = textRequest?.mark
        textRequest = null
        if (mark != null) {
            document.remove(mark.id)
            changed()
        }
    }

    /** «Listo»: crea o actualiza el texto. Dejarlo vacío lo elimina. */
    fun confirmText() {
        val request = textRequest ?: return
        textRequest = null
        val text = draft.text.trim()
        val existing = request.mark
        if (existing == null) {
            if (text.isEmpty()) return
            val mark = TextMark(
                id = document.newId(),
                text = text,
                color = color,
                size = sizeDp(SizeKind.TEXT) * density / displayScale,
                center = request.at,
            )
            document.add(mark)
            selectedId = mark.id
        } else if (text.isEmpty()) {
            document.remove(existing.id)
        } else {
            document.replace(existing.copy(text = text, color = color))
        }
        changed()
    }

    // ------------------------------------------------------------------ guardar

    /** Guarda una copia con las anotaciones (la original no se toca) y, si se pide, la comparte. */
    fun save(thenShare: Boolean) {
        val base = image ?: return
        val original = source ?: return
        if (busy) return
        document.endChange()
        val marks = document.marks
        val existing = if (marks == savedMarks) savedCopy else null

        if (marks.isEmpty()) {
            event = if (thenShare) EditorEvent.Share(original, mimeOf(fileName)) else EditorEvent.Saved
            return
        }
        if (existing != null) {
            event = if (thenShare) {
                EditorEvent.Share(existing.uri, mimeOf(existing.name))
            } else {
                EditorEvent.Saved
            }
            return
        }

        busy = true
        viewModelScope.launch {
            val output = withContext(Dispatchers.Default) {
                runCatching { MarkRenderer.export(base, marks) }.getOrNull()
            }
            val format = if (mimeOf(fileName) == "image/png") ImageFormat.PNG else ImageFormat.JPG
            val saved = if (output == null) {
                null
            } else {
                ScreenshotStore.save(getApplication<Application>(), output, format, mode, "_edit")
            }
            output?.recycle()
            busy = false
            if (saved == null) {
                event = EditorEvent.SaveFailed
            } else {
                savedCopy = saved
                savedMarks = marks
                event = if (thenShare) {
                    EditorEvent.Share(saved.uri, mimeOf(saved.name))
                } else {
                    EditorEvent.Saved
                }
            }
        }
    }

    private fun mimeOf(name: String): String =
        if (name.endsWith(".png", ignoreCase = true)) "image/png" else "image/jpeg"

    companion object {
        /** Colores disponibles, cada uno con su nombre para lectores de pantalla. */
        val PALETTE: List<Pair<Int, Int>> = listOf(
            0xFFFFFFFF.toInt() to R.string.color_white,
            0xFF111111.toInt() to R.string.color_black,
            DEFAULT_COLOR to R.string.color_red,
            0xFFFF9500.toInt() to R.string.color_orange,
            0xFFFFD60A.toInt() to R.string.color_yellow,
            0xFF34C759.toInt() to R.string.color_green,
            0xFF0A84FF.toInt() to R.string.color_blue,
            0xFF7C5CFF.toInt() to R.string.color_violet,
        )
    }
}
