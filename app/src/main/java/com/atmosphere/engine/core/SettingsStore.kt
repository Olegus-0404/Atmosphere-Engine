package com.atmosphere.engine.core

import android.content.Context
import android.content.SharedPreferences

class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

    fun load(): EngineConfig {
        val fps = prefs.getInt(KEY_FPS, 60).coerceIn(15, 120)
        val quality = Quality.fromOrdinal(
            prefs.getInt(KEY_QUALITY, Quality.HIGH.ordinal)
        )
        val adaptive = prefs.getBoolean(KEY_ADAPTIVE, true)
        return EngineConfig(fps, quality, adaptive)
    }

    fun save(config: EngineConfig) {
        prefs.edit()
            .putInt(KEY_FPS, config.targetFps)
            .putInt(KEY_QUALITY, config.quality.ordinal)
            .putBoolean(KEY_ADAPTIVE, config.adaptiveQuality)
            .apply()
    }

    fun registerListener(
        onChange: () -> Unit
    ): SharedPreferences.OnSharedPreferenceChangeListener {
        val listener =
            SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                onChange()
            }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return listener
    }

    fun unregisterListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener
    ) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private companion object {
        const val PREFS_NAME = "atmosphere_settings"
        const val KEY_FPS = "target_fps"
        const val KEY_QUALITY = "quality"
        const val KEY_ADAPTIVE = "adaptive_quality"
    }
}
