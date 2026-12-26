package com.floatshot.app.editor

// Modelo del editor. No depende de Android, así que se puede compilar y probar en cualquier JVM.

/** Punto en píxeles de la imagen. */
data class Pt(val x: Float, val y: Float)

/** Herramientas, en el orden en que aparecen en la barra. */
enum class EditorTool { PENCIL, HIGHLIGHTER, ARROW, RECTANGLE, ELLIPSE, TEXT, HIDE }

enum class ShapeKind { ARROW, RECTANGLE, ELLIPSE }

/** Formas de ocultar una zona. El orden coincide con el del selector de la pantalla. */
enum class HideStyle { PIXELATE, BLUR, SOLID }

/** Ajustes de tamaño (en dp). Cada familia de herramientas recuerda el suyo. */
enum class SizeKind(val default: Float, val min: Float, val max: Float) {
    PENCIL(6f, 2f, 28f),
    MARKER(18f, 8f, 40f),
    SHAPE(5f, 2f, 20f),
    TEXT(28f, 14f, 72f),

    /** Lado de cada bloque al pixelar o difuminar: el mínimo ya deja ilegible un texto normal. */
    HIDE(14f, 10f, 32f),
}

val EditorTool.sizeKind: SizeKind
    get() = when (this) {
        EditorTool.PENCIL -> SizeKind.PENCIL
        EditorTool.HIGHLIGHTER -> SizeKind.MARKER
        EditorTool.ARROW, EditorTool.RECTANGLE, EditorTool.ELLIPSE -> SizeKind.SHAPE
        EditorTool.TEXT -> SizeKind.TEXT
        EditorTool.HIDE -> SizeKind.HIDE
    }

/** Una anotación sobre la captura. Son inmutables: editar una es sustituirla por otra. */
sealed interface Mark {
    val id: Long
}

/** Trazo a mano alzada. Con [highlight] es un resaltador translúcido. */
data class StrokeMark(
    override val id: Long,
    val color: Int,
    val width: Float,
    val points: List<Pt>,
    val highlight: Boolean = false,
) : Mark

/** Flecha, rectángulo u óvalo trazado desde [start] hasta [end]. */
data class ShapeMark(
    override val id: Long,
    val kind: ShapeKind,
    val color: Int,
    val width: Float,
    val start: Pt,
    val end: Pt,
) : Mark

/** Texto centrado en [center]; puede tener varias líneas. */
data class TextMark(
    override val id: Long,
    val text: String,
    val color: Int,
    val size: Float,
    val center: Pt,
) : Mark

/** Zona oculta entre dos esquinas. [block] es el lado del bloque en píxeles de imagen. */
data class HideMark(
    override val id: Long,
    val style: HideStyle,
    val block: Int,
    val start: Pt,
    val end: Pt,
) : Mark

/** La herramienta con la que se hizo una anotación. */
val Mark.tool: EditorTool
    get() = when (this) {
        is StrokeMark -> if (highlight) EditorTool.HIGHLIGHTER else EditorTool.PENCIL
        is ShapeMark -> when (kind) {
            ShapeKind.ARROW -> EditorTool.ARROW
            ShapeKind.RECTANGLE -> EditorTool.RECTANGLE
            ShapeKind.ELLIPSE -> EditorTool.ELLIPSE
        }
        is TextMark -> EditorTool.TEXT
        is HideMark -> EditorTool.HIDE
    }

/** Anotaciones en orden de dibujo, con historial de deshacer y rehacer. */
class EditorDocument(private val historyLimit: Int = 100) {
    var marks: List<Mark> = emptyList()
        private set

    private val undoStack = ArrayDeque<List<Mark>>()
    private val redoStack = ArrayDeque<List<Mark>>()

    /** Estado anterior a un cambio continuo (arrastrar, pellizcar o mover el deslizador). */
    private var beforeGesture: List<Mark>? = null
    private var lastId = 0L

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun newId(): Long = ++lastId

    fun find(id: Long?): Mark? = marks.firstOrNull { it.id == id }

    fun add(mark: Mark) = commit(marks + mark)

    fun remove(id: Long) = commit(marks.filterNot { it.id == id })

    fun replace(mark: Mark) = commit(marks.map { if (it.id == mark.id) mark else it })

    /** Empieza un cambio continuo: todo lo que pase hasta [endChange] es un único paso de deshacer. */
    fun beginChange() {
        if (beforeGesture == null) beforeGesture = marks
    }

    /** Sustituye una anotación durante un cambio continuo, sin crear un paso por cada píxel. */
    fun update(mark: Mark) {
        marks = marks.map { if (it.id == mark.id) mark else it }
    }

    fun endChange() {
        val before = beforeGesture ?: return
        beforeGesture = null
        if (before != marks) record(before)
    }

    fun undo(): Boolean {
        endChange()
        val previous = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(marks)
        marks = previous
        return true
    }

    fun redo(): Boolean {
        endChange()
        val next = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(marks)
        marks = next
        return true
    }

    private fun commit(next: List<Mark>) {
        endChange()
        if (next == marks) return
        record(marks)
        marks = next
    }

    private fun record(previous: List<Mark>) {
        undoStack.addLast(previous)
        if (undoStack.size > historyLimit) undoStack.removeFirst()
        redoStack.clear()
    }
}
