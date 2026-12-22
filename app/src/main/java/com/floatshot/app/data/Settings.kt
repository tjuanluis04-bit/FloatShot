package com.floatshot.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Los tres modos de captura de la app. */
enum class CaptureMode(val key: String) {
    FULL("full"),
    SQUARE("square"),
    CIRCLE("circle");

    companion object {
        fun fromKey(key: String?): CaptureMode? = entries.firstOrNull { it.key == key }
    }
}

enum class ImageFormat(val ext: String, val mime: String) {
    PNG("png", "image/png"),
    JPG("jpg", "image/jpeg")
}

data class Settings(
    val bubbleSizeDp: Int = 58,
    val bubbleOpacity: Float = 0.92f,
    val format: ImageFormat = ImageFormat.PNG,
    val sound: Boolean = true,
    val haptics: Boolean = true,
    val showPreview: Boolean = true,
) {
    companion object {
        const val MIN_BUBBLE_DP = 44
        const val MAX_BUBBLE_DP = 76
        const val MIN_OPACITY = 0.4f
    }
}

/** Posición recordada de la burbuja: lado de la pantalla y altura relativa (0..1). */
data class BubblePosition(val onRight: Boolean, val yFraction: Float)

/**
 * Ajustes persistentes. Se exponen como StateFlow para que la pantalla principal y el
 * servicio flotante reaccionen en vivo a los cambios (tamaño, opacidad, etc.).
 */
object SettingsRepository {
    private const val FILE = "floatshot_settings"

    private lateinit var prefs: SharedPreferences
    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        _settings.value = load()
    }

    fun update(transform: (Settings) -> Settings) {
        val next = transform(_settings.value)
        _settings.value = next
        if (::prefs.isInitialized) save(next)
    }

    fun bubblePosition(): BubblePosition {
        if (!::prefs.isInitialized) return BubblePosition(onRight = true, yFraction = 0.35f)
        return BubblePosition(
            onRight = prefs.getBoolean("bubble_right", true),
            yFraction = prefs.getFloat("bubble_y", 0.35f).coerceIn(0f, 1f)
        )
    }

    fun saveBubblePosition(position: BubblePosition) {
        if (!::prefs.isInitialized) return
        prefs.edit()
            .putBoolean("bubble_right", position.onRight)
            .putFloat("bubble_y", position.yFraction)
            .apply()
    }

    private fun load(): Settings {
        val d = Settings()
        val formatName = prefs.getString("format", d.format.name) ?: d.format.name
        return Settings(
            bubbleSizeDp = prefs.getInt("bubble_size", d.bubbleSizeDp)
                .coerceIn(Settings.MIN_BUBBLE_DP, Settings.MAX_BUBBLE_DP),
            bubbleOpacity = prefs.getFloat("bubble_opacity", d.bubbleOpacity)
                .coerceIn(Settings.MIN_OPACITY, 1f),
            format = runCatching { ImageFormat.valueOf(formatName) }.getOrDefault(d.format),
            sound = prefs.getBoolean("sound", d.sound),
            haptics = prefs.getBoolean("haptics", d.haptics),
            showPreview = prefs.getBoolean("show_preview", d.showPreview),
        )
    }

    private fun save(s: Settings) {
        prefs.edit()
            .putInt("bubble_size", s.bubbleSizeDp)
            .putFloat("bubble_opacity", s.bubbleOpacity)
            .putString("format", s.format.name)
            .putBoolean("sound", s.sound)
            .putBoolean("haptics", s.haptics)
            .putBoolean("show_preview", s.showPreview)
            .apply()
    }
}
