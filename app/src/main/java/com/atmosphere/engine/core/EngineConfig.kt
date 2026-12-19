package com.atmosphere.engine.core

import com.atmosphere.engine.R

enum class Quality(val labelRes: Int) {
    LOW(R.string.quality_low),
    MEDIUM(R.string.quality_medium),
    HIGH(R.string.quality_high);

    companion object {
        fun fromOrdinal(index: Int): Quality {
            val all = values()
            return if (index in all.indices) all[index] else HIGH
        }
    }
}

data class EngineConfig(
    val targetFps: Int = 60,
    val quality: Quality = Quality.HIGH,
    val adaptiveQuality: Boolean = true
) {
    val frameIntervalMs: Long
        get() = (1000f / targetFps.coerceIn(15, 120)).toLong().coerceAtLeast(1L)
}
