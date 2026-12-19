package com.atmosphere.engine.core

enum class Quality(val label: String) {
    LOW("Низкое"),
    MEDIUM("Среднее"),
    HIGH("Высокое");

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
