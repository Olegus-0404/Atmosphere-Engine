package com.atmosphere.engine.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.max

/**
 * Слой-источник: фотография, растянутая по экрану с обрезкой
 * по центру (center crop).
 */
class PhotoLayer(private var bitmap: Bitmap?) : Layer {

    override val isAnimated: Boolean = false

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    private val dst = Rect()
    private var ready = false

    override fun onSizeChanged(width: Int, height: Int) {
        val bmp = bitmap ?: return
        if (width <= 0 || height <= 0) return

        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        val scale = max(width / bw, height / bh)
        val srcW = width / scale
        val srcH = height / scale
        val left = (bw - srcW) / 2f
        val top = (bh - srcH) / 2f

        src.set(
            left.toInt().coerceAtLeast(0),
            top.toInt().coerceAtLeast(0),
            (left + srcW).toInt().coerceAtMost(bmp.width),
            (top + srcH).toInt().coerceAtMost(bmp.height)
        )
        dst.set(0, 0, width, height)
        ready = true
    }

    override fun draw(canvas: Canvas, config: EngineConfig) {
        val bmp = bitmap ?: return
        if (!ready || bmp.isRecycled) return
        canvas.drawBitmap(bmp, src, dst, paint)
    }

    override fun release() {
        ready = false
        bitmap?.recycle()
        bitmap = null
    }
}
