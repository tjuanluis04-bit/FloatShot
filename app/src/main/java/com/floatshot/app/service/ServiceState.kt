package com.floatshot.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Estado observable del servicio flotante (la pantalla principal lo usa para mostrar si está activo). */
object ServiceState {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    internal fun setRunning(value: Boolean) {
        _running.value = value
    }

    private val _editorVisible = MutableStateFlow(false)

    /** Hay un editor en pantalla: la burbuja se esconde para no estorbar. */
    val editorVisible: StateFlow<Boolean> = _editorVisible.asStateFlow()

    /** Contador y no booleano: al abrir un editor sobre otro, el nuevo arranca antes de que pare el viejo. */
    private var visibleEditors = 0

    internal fun onEditorStarted() {
        visibleEditors++
        _editorVisible.value = true
    }

    internal fun onEditorStopped() {
        visibleEditors = (visibleEditors - 1).coerceAtLeast(0)
        _editorVisible.value = visibleEditors > 0
    }
}
