package com.floatshot.app.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.floatshot.app.data.Settings
import com.floatshot.app.data.SettingsRepository
import com.floatshot.app.data.ScreenshotStore
import com.floatshot.app.data.ShotItem
import com.floatshot.app.service.ServiceState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Estado que pinta la pantalla principal. */
data class MainUiState(
    val overlayGranted: Boolean = false,
    val notificationsGranted: Boolean = true,
    val storageGranted: Boolean = true,
    val askedNotifications: Boolean = false,
    val running: Boolean = false,
    val recent: List<ShotItem> = emptyList(),
)

/** Siguiente paso del botón principal: va conduciendo al usuario hasta iniciar la burbuja. */
enum class PrimaryStep { Stop, Overlay, Notifications, Storage, Start }

fun notificationsPermissionNeeded(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

fun storagePermissionNeeded(): Boolean = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P

fun primaryStep(state: MainUiState): PrimaryStep = when {
    state.running -> PrimaryStep.Stop
    !state.overlayGranted -> PrimaryStep.Overlay
    notificationsPermissionNeeded() && !state.notificationsGranted && !state.askedNotifications ->
        PrimaryStep.Notifications
    storagePermissionNeeded() && !state.storageGranted -> PrimaryStep.Storage
    else -> PrimaryStep.Start
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(MainUiState())
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    val settings: StateFlow<Settings> = SettingsRepository.settings

    init {
        viewModelScope.launch {
            ServiceState.running.collect { running ->
                _state.update { it.copy(running = running) }
                // Si acaba de detenerse o iniciarse, puede haber capturas nuevas.
                refreshRecent()
            }
        }
        refresh()
    }

    /** Vuelve a leer permisos y capturas (se llama al volver a la app). */
    fun refresh() {
        val context = getApplication<Application>()
        val overlay = android.provider.Settings.canDrawOverlays(context)
        val notifications = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val storage = !storagePermissionNeeded() || ContextCompat.checkSelfPermission(
            context, Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        _state.update {
            it.copy(
                overlayGranted = overlay,
                notificationsGranted = notifications,
                storageGranted = storage,
            )
        }
        refreshRecent()
    }

    fun onNotificationsAsked() {
        _state.update { it.copy(askedNotifications = true) }
        refresh()
    }

    private fun refreshRecent() {
        viewModelScope.launch {
            val items = ScreenshotStore.listRecent(getApplication<Application>(), 12)
            _state.update { it.copy(recent = items) }
        }
    }

    fun updateSettings(transform: (Settings) -> Settings) {
        SettingsRepository.update(transform)
    }
}
