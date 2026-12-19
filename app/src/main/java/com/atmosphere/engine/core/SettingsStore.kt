package com.atmosphere.engine.core

import android.content.Context
import android.content.SharedPreferences

class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        (context.applicationContext ?: context).getSharedPreferences(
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

    fun isRainEnabled(): Boolean = prefs.getBoolean(KEY_RAIN_ENABLED, false)

    fun rainIntensity(): Float = prefs.getFloat(KEY_RAIN_INTENSITY, 0.55f).coerceIn(0.1f, 1f)

    fun saveRain(enabled: Boolean, intensity: Float) {
        prefs.edit()
            .putBoolean(KEY_RAIN_ENABLED, enabled)
            .putFloat(KEY_RAIN_INTENSITY, intensity.coerceIn(0.1f, 1f))
            .apply()
    }

    fun loadSource(): SourceSettings {
        val typeName = prefs.getString(KEY_SOURCE_TYPE, SourceType.NONE.name)
            ?: SourceType.NONE.name
        val type = try {
            SourceType.valueOf(typeName)
        } catch (e: IllegalArgumentException) {
            SourceType.NONE
        }
        return SourceSettings(
            type = type,
            version = prefs.getLong(KEY_SOURCE_VERSION, 0L),
            fileName = prefs.getString(KEY_SOURCE_FILE, null)
        )
    }

    fun saveSource(source: SourceSettings) {
        prefs.edit()
            .putString(KEY_SOURCE_TYPE, source.type.name)
            .putLong(KEY_SOURCE_VERSION, source.version)
            .putString(KEY_SOURCE_FILE, source.fileName)
            .apply()
    }

    fun clearSource() {
        saveSource(SourceSettings())
    }

    fun loadLanguage(): String {
        return prefs.getString(KEY_LANGUAGE, LocaleHelper.SYSTEM)
            ?: LocaleHelper.SYSTEM
    }

    fun saveLanguage(language: String) {
        prefs.edit().putString(KEY_LANGUAGE, language).apply()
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
        const val KEY_SOURCE_TYPE = "source_type"
        const val KEY_SOURCE_VERSION = "source_version"
        const val KEY_SOURCE_FILE = "source_file"
        const val KEY_LANGUAGE = "language"
        const val KEY_RAIN_ENABLED = "rain_enabled"
        const val KEY_RAIN_INTENSITY = "rain_intensity"
    }
}
