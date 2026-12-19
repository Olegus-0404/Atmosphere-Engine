package com.atmosphere.engine.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.HandlerThread
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max

/**
 * Video source for the wallpaper compositor. Frames are sampled on a worker
 * thread at a capped rate and drawn by the wallpaper surface. This avoids
 * blocking the UI/render thread, but is a compatibility implementation rather
 * than a hardware-decoded Vulkan video pipeline.
 */
class VideoLayer(private val file: File) : Layer {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = Rect()
    private val current = AtomicReference<Bitmap?>(null)
    private val thread = HandlerThread("AtmosphereVideoDecoder").apply { start() }
    private val worker = Handler(thread.looper)
    private var retriever: MediaMetadataRetriever? = null
    private var durationUs = 0L
    private var timestampUs = 0L
    private var width = 0
    private var height = 0
    @Volatile private var stopped = false
    @Volatile private var active = false
    private val bitmapLock = Any()
    override val isAnimated: Boolean = true

    override fun onSizeChanged(width: Int, height: Int) {
        this.width = width
        this.height = height
        dst.set(0, 0, width, height)
    }

    private val frameTask = object : Runnable {
        override fun run() {
            if (stopped) return
            try {
                val r = retriever ?: return
                val decoded = r.getFrameAtTime(timestampUs, MediaMetadataRetriever.OPTION_CLOSEST)
                if (decoded != null) {
                    val maxSide = max(decoded.width, decoded.height)
                    val frame = if (maxSide > 1920) {
                        val scale = 1920f / maxSide
                        val scaled = Bitmap.createScaledBitmap(
                            decoded,
                            (decoded.width * scale).toInt().coerceAtLeast(1),
                            (decoded.height * scale).toInt().coerceAtLeast(1),
                            true
                        )
                        decoded.recycle()
                        scaled
                    } else decoded
                    synchronized(bitmapLock) {
                        val old = current.getAndSet(frame)
                        if (old !== frame) old?.recycle()
                    }
                }
                timestampUs += 100_000L
                if (durationUs > 0L && timestampUs >= durationUs) timestampUs = 0L
            } catch (_: Exception) { }
            if (!stopped && active) worker.postDelayed(this, 100L)
        }
    }

    init {
        try {
            retriever = MediaMetadataRetriever().also { it.setDataSource(file.absolutePath) }
            durationUs = (retriever?.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 1L) * 1000L
        } catch (_: Exception) {
            release()
        }
    }

    override fun onResume() {
        if (stopped || active) return
        active = true
        worker.post(frameTask)
    }

    override fun onPause() {
        active = false
        worker.removeCallbacks(frameTask)
    }

    override fun draw(canvas: Canvas, config: EngineConfig) {
        synchronized(bitmapLock) {
            val bitmap = current.get() ?: return
            if (bitmap.isRecycled || width <= 0 || height <= 0) return
            val scale = max(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
            val dw = bitmap.width * scale
            val dh = bitmap.height * scale
            val left = (width - dw) / 2f
            val top = (height - dh) / 2f
            dst.set(left.toInt(), top.toInt(), (left + dw).toInt(), (top + dh).toInt())
            canvas.drawBitmap(bitmap, null, dst, paint)
        }
    }

    override fun release() {
        if (stopped) return
        stopped = true
        active = false
        worker.removeCallbacksAndMessages(null)
        try { retriever?.release() } catch (_: Exception) { }
        retriever = null
        synchronized(bitmapLock) {
            current.getAndSet(null)?.let { if (!it.isRecycled) it.recycle() }
        }
        thread.quitSafely()
    }
}
