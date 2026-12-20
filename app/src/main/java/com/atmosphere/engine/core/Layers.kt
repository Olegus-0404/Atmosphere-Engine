package com.atmosphere.engine.core

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader

/**
 * Независимый графический слой для программной (Canvas) отрисовки.
 * Используется как запасной вариант, если OpenGL ES недоступен.
 */
interface Layer {
    val isAnimated: Boolean

    fun onSizeChanged(width: Int, height: Int) {}

    fun onResume() {}

    fun onPause() {}

    fun update(deltaMs: Long, config: EngineConfig) {}

    fun draw(canvas: Canvas, config: EngineConfig)

    fun release() {}
}

/**
 * Стек слоёв: один слой-источник снизу и любое число погодных слоёв сверху.
 */
class LayerStack(initialSource: Layer) {

    private var width = 0
    private var height = 0
    private val weather = mutableListOf<Layer>()
    private var resumed = false

    var source: Layer = initialSource
        private set

    val isAnimated: Boolean
        get() = source.isAnimated || weather.any { it.isAnimated }

    fun setSource(layer: Layer) {
        if (layer === source) return
        source.onPause()
        source.release()
        source = layer
        if (width > 0 && height > 0) layer.onSizeChanged(width, height)
        if (resumed) layer.onResume()
    }

    fun addWeather(layer: Layer) {
        weather.add(layer)
        if (width > 0 && height > 0) layer.onSizeChanged(width, height)
        if (resumed) layer.onResume()
    }

    fun removeWeather(layer: Layer) {
        if (weather.remove(layer)) {
            if (resumed) layer.onPause()
            layer.release()
        }
    }

    fun onResume() {
        if (resumed) return
        resumed = true
        source.onResume()
        weather.forEach { it.onResume() }
    }

    fun onPause() {
        if (!resumed) return
        resumed = false
        source.onPause()
        weather.forEach { it.onPause() }
    }

    fun onSizeChanged(newWidth: Int, newHeight: Int) {
        width = newWidth
        height = newHeight
        source.onSizeChanged(newWidth, newHeight)
        weather.forEach { it.onSizeChanged(newWidth, newHeight) }
    }

    fun update(deltaMs: Long, config: EngineConfig) {
        source.update(deltaMs, config)
        weather.forEach { it.update(deltaMs, config) }
    }

    fun draw(canvas: Canvas, config: EngineConfig) {
        source.draw(canvas, config)
        weather.forEach { it.draw(canvas, config) }
    }

    fun release() {
        onPause()
        source.release()
        weather.forEach { it.release() }
        weather.clear()
    }
}

/**
 * Нейтральный фон, пока пользователь не выбрал фото или видео.
 */
class DefaultBackgroundLayer : Layer {

    private val paint = Paint()

    override val isAnimated: Boolean = false

    override fun onSizeChanged(width: Int, height: Int) {
        paint.shader = LinearGradient(
            0f,
            0f,
            0f,
            height.toFloat(),
            Color.rgb(24, 28, 40),
            Color.rgb(8, 10, 16),
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas, config: EngineConfig) {
        canvas.drawRect(
            0f,
            0f,
            canvas.width.toFloat(),
            canvas.height.toFloat(),
            paint
        )
    }
}
