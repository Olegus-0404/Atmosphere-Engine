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

    fun loadRain(): RainConfig {
        return RainConfig(
            enabled = prefs.getBoolean(KEY_RAIN_ENABLED, false),
            quality = RainQuality.fromOrdinal(
                prefs.getInt(KEY_RAIN_QUALITY, RainQuality.HIGH.ordinal)
            ),
            style = RainStyle.MODERN,
            renderMode = try {
                RainRenderMode.valueOf(
                    prefs.getString(KEY_RAIN_RENDER_MODE, RainRenderMode.DETAILED.name)
                        ?: RainRenderMode.DETAILED.name
                )
            } catch (_: IllegalArgumentException) {
                RainRenderMode.DETAILED
            },
            intensity = prefs.getFloat(KEY_RAIN_INTENSITY, 0.6f).coerceIn(0f, 1f),
            speed = prefs.getFloat(KEY_RAIN_SPEED, 1.0f).coerceIn(0.2f, 3f),
            dropSize = prefs.getFloat(KEY_RAIN_SIZE, 1.0f).coerceIn(0.5f, 2f),
            dropAmount = prefs.getFloat(KEY_RAIN_AMOUNT, 0.6f).coerceIn(0f, 1f),
            transparency = prefs.getFloat(
                KEY_RAIN_TRANSPARENCY,
                prefs.getFloat(KEY_RAIN_OPACITY, 0.85f)
            ).coerceIn(0f, 1f),
            refraction = prefs.getFloat(KEY_RAIN_REFRACTION, 0.85f).coerceIn(0f, 1f),
            irregularity = prefs.getFloat(KEY_RAIN_IRREGULARITY, 0.7f).coerceIn(0f, 1f),
            haze = prefs.getFloat(KEY_RAIN_HAZE, 0f).coerceIn(0f, 1f),
            shadowStrength = prefs.getFloat(KEY_RAIN_SHADOW, 1f).coerceIn(0f, 2f),
            extendedPhysics = prefs.getBoolean(KEY_RAIN_PHYSICS, false),
            spawnMode = try {
                RainSpawnMode.valueOf(
                    prefs.getString(KEY_RAIN_SPAWN_MODE, RainSpawnMode.BOTH.name)
                        ?: RainSpawnMode.BOTH.name
                )
            } catch (_: IllegalArgumentException) {
                RainSpawnMode.BOTH
            },
            invertPhysicsX = prefs.getBoolean(KEY_RAIN_INVERT_X, false),
            invertPhysicsY = prefs.getBoolean(KEY_RAIN_INVERT_Y, false),
            invertPhysicsZ = prefs.getBoolean(KEY_RAIN_INVERT_Z, false)
        )
    }

    fun saveRain(rain: RainConfig) {
        prefs.edit()
            .putBoolean(KEY_RAIN_ENABLED, rain.enabled)
            .putInt(KEY_RAIN_QUALITY, rain.quality.ordinal)
            .putString(KEY_RAIN_STYLE, RainStyle.MODERN.name)
            .putString(KEY_RAIN_RENDER_MODE, rain.renderMode.name)
            .putFloat(KEY_RAIN_INTENSITY, rain.intensity)
            .putFloat(KEY_RAIN_SPEED, rain.speed)
            .putFloat(KEY_RAIN_SIZE, rain.dropSize)
            .putFloat(KEY_RAIN_AMOUNT, rain.dropAmount)
            .putFloat(KEY_RAIN_OPACITY, rain.transparency)
            .putFloat(KEY_RAIN_TRANSPARENCY, rain.transparency)
            .putFloat(KEY_RAIN_REFRACTION, rain.refraction)
            .putFloat(KEY_RAIN_IRREGULARITY, rain.irregularity)
            .putFloat(KEY_RAIN_HAZE, rain.haze)
            .putFloat(KEY_RAIN_SHADOW, rain.shadowStrength)
            .putBoolean(KEY_RAIN_PHYSICS, rain.extendedPhysics)
            .putString(KEY_RAIN_SPAWN_MODE, rain.spawnMode.name)
            .putBoolean(KEY_RAIN_INVERT_X, rain.invertPhysicsX)
            .putBoolean(KEY_RAIN_INVERT_Y, rain.invertPhysicsY)
            .putBoolean(KEY_RAIN_INVERT_Z, rain.invertPhysicsZ)
            .apply()
    }

    fun loadMedia(): MediaConfig {
        return MediaConfig(
            soundOn = prefs.getBoolean(KEY_MEDIA_SOUND, false),
            zoom = prefs.getFloat(KEY_MEDIA_ZOOM, 1.0f).coerceIn(1f, 3f),
            offsetX = prefs.getFloat(KEY_MEDIA_X, 0f).coerceIn(-1f, 1f),
            offsetY = prefs.getFloat(KEY_MEDIA_Y, 0f).coerceIn(-1f, 1f)
        )
    }

    fun saveMedia(media: MediaConfig) {
        prefs.edit()
            .putBoolean(KEY_MEDIA_SOUND, media.soundOn)
            .putFloat(KEY_MEDIA_ZOOM, media.zoom)
            .putFloat(KEY_MEDIA_X, media.offsetX)
            .putFloat(KEY_MEDIA_Y, media.offsetY)
            .apply()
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
        const val KEY_RAIN_QUALITY = "rain_quality"
        const val KEY_RAIN_STYLE = "rain_style"
        const val KEY_RAIN_RENDER_MODE = "rain_render_mode"
        const val KEY_RAIN_INTENSITY = "rain_intensity"
        const val KEY_RAIN_SPEED = "rain_speed"
        const val KEY_RAIN_SIZE = "rain_size"
        const val KEY_RAIN_AMOUNT = "rain_amount"
        const val KEY_RAIN_OPACITY = "rain_opacity"
        const val KEY_RAIN_TRANSPARENCY = "rain_transparency"
        const val KEY_RAIN_REFRACTION = "rain_refraction"
        const val KEY_RAIN_IRREGULARITY = "rain_irregularity"
        const val KEY_RAIN_HAZE = "rain_haze"
        const val KEY_RAIN_SHADOW = "rain_shadow_strength"
        const val KEY_RAIN_PHYSICS = "rain_extended_physics"
        const val KEY_RAIN_SPAWN_MODE = "rain_spawn_mode"
        const val KEY_RAIN_INVERT_X = "rain_invert_x"
        const val KEY_RAIN_INVERT_Y = "rain_invert_y"
        const val KEY_RAIN_INVERT_Z = "rain_invert_z"
        const val KEY_MEDIA_SOUND = "media_sound"
        const val KEY_MEDIA_ZOOM = "media_zoom"
        const val KEY_MEDIA_X = "media_x"
        const val KEY_MEDIA_Y = "media_y"
    }
}
