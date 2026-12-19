package com.atmosphere.engine.core

enum class SourceType {
    NONE,
    PHOTO,
    VIDEO
}

data class SourceSettings(
    val type: SourceType = SourceType.NONE,
    val version: Long = 0L,
    val fileName: String? = null
)
