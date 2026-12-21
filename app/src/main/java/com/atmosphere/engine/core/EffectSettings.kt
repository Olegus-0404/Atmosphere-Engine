package com.atmosphere.engine.core

enum class RainQuality {
    LOW, MEDIUM, HIGH, MAXIMUM;

    fun cappedBy(global: Quality): RainQuality {
        val cap = when (global) {
            Quality.LOW -> LOW
            Quality.MEDIUM -> MEDIUM
            Quality.HIGH -> MAXIMUM
        }
        return if (ordinal <= cap.ordinal) this else cap
    }

    companion object {
        fun fromOrdinal(value: Int): RainQuality =
            entries.getOrElse(value) { HIGH }
    }
}

enum class RainStyle { CLASSIC, MODERN }

enum class RainRenderMode { SIMPLE, DETAILED }

enum class RainSpawnMode { AUTO, FALLING, BOTH }


/** Настройки эффекта дождя. Все значения реально участвуют в отрисовке. */
data class RainConfig(
    val enabled: Boolean = false,
    val quality: RainQuality = RainQuality.HIGH,
    val style: RainStyle = RainStyle.MODERN,
    val renderMode: RainRenderMode = RainRenderMode.DETAILED,
    val intensity: Float = 0.6f,
    val speed: Float = 1.0f,
    val dropSize: Float = 1.0f,
    val dropAmount: Float = 0.6f,
    /** Прозрачность стекла: 1 - фон хорошо виден сквозь каплю. */
    val transparency: Float = 0.85f,
    /** Независимая сила преломления изображения. */
    val refraction: Float = 0.85f,
    /** Неровность формы капель: 0..1. */
    val irregularity: Float = 0.7f,
    /** Мутность капель: 0 - прозрачные и чистые, 1 - матовые. */
    val haze: Float = 0.0f,
    /** Сила мягкой тени капель: 0..2. */
    val shadowStrength: Float = 1.0f,
    val extendedPhysics: Boolean = false,
    val spawnMode: RainSpawnMode = RainSpawnMode.BOTH,
    val invertPhysicsX: Boolean = false,
    val invertPhysicsY: Boolean = false,
    val invertPhysicsZ: Boolean = false
)

/** Положение и масштаб материала, а также звук видео. */
data class MediaConfig(
    val soundOn: Boolean = false,
    val zoom: Float = 1.0f,
    val offsetX: Float = 0.0f,
    val offsetY: Float = 0.0f
)
