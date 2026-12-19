package com.atmosphere.engine.core

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.max
import kotlin.random.Random

/** Первый погодный слой: процедурные дождевые штрихи и капли на стекле. */
class RainLayer(private var intensity: Float = 0.55f) : Layer {
    private data class Drop(var x: Float, var y: Float, var length: Float, var speed: Float, var width: Float, var alpha: Int)
    private val random = Random(7319)
    private val drops = ArrayList<Drop>()
    private val rainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeCap = Paint.Cap.ROUND }
    private val beadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 1.4f }
    private var width = 0
    private var height = 0
    private var elapsed = 0L
    override val isAnimated: Boolean = true

    fun setIntensity(value: Float) { intensity = value.coerceIn(0.1f, 1f) }

    override fun onSizeChanged(width: Int, height: Int) {
        this.width = width
        this.height = height
        drops.clear()
        val count = (width * height / 15000f * intensity).toInt().coerceIn(35, 260)
        repeat(count) {
            drops += newDrop(random.nextFloat() * width, random.nextFloat() * height)
        }
    }

    private fun newDrop(x: Float, y: Float) = Drop(
        x, y,
        (7f + random.nextFloat() * 22f) * (0.65f + intensity),
        180f + random.nextFloat() * 420f,
        0.8f + random.nextFloat() * 1.4f,
        (65 + random.nextInt(130))
    )

    override fun update(deltaMs: Long, config: EngineConfig) {
        if (width <= 0 || height <= 0) return
        elapsed += deltaMs
        val dt = deltaMs.coerceIn(0L, 50L) / 1000f
        val wind = 24f
        drops.forEach { drop ->
            drop.x += wind * dt
            drop.y += drop.speed * dt
            if (drop.y > height + drop.length || drop.x > width + 20f) {
                drop.x = random.nextFloat() * width - 30f
                drop.y = -random.nextFloat() * height * 0.25f
                drop.speed = 180f + random.nextFloat() * 420f
            }
        }
    }

    override fun draw(canvas: Canvas, config: EngineConfig) {
        if (width <= 0 || height <= 0) return
        drops.forEach { d ->
            rainPaint.alpha = d.alpha
            rainPaint.strokeWidth = d.width
            canvas.drawLine(d.x, d.y, d.x - d.length * 0.10f, d.y + d.length, rainPaint)
        }
        // Небольшие капли на переднем стекле; количество ограничено качеством.
        val beadCount = (drops.size / 7).coerceAtMost(38)
        beadPaint.alpha = 42
        for (i in 0 until beadCount) {
            val phase = (elapsed / 30L + i * 97L) % 1000L
            val x = ((i * 173 + 71) % max(1, width)).toFloat()
            val y = ((phase * (height + 80L) / 1000L) - 30L).toFloat()
            val radius = 2.0f + (i % 4) * 1.1f
            canvas.drawOval(x, y, x + radius * 1.1f, y + radius * 2.0f, beadPaint)
        }
    }
}
