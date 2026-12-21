package com.atmosphere.engine.core

/** Настройки эффекта дождя. Все значения реально участвуют в отрисовке. */
data class RainConfig(
    val enabled: Boolean = false,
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
    val haze: Float = 0.0f
)

/** Положение и масштаб материала, а также звук видео. */
data class MediaConfig(
    val soundOn: Boolean = false,
    val zoom: Float = 1.0f,
    val offsetX: Float = 0.0f,
    val offsetY: Float = 0.0f
)
