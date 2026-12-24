package com.atmosphere.engine

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowManager
import android.widget.VideoView
import com.atmosphere.engine.core.WidgetStudioStore

data class WidgetVideoBounds(val designId: String, val bounds: Rect)

class WidgetVideoOverlayController(private val context: Context) {
    private data class Entry(val view: VideoView, val path: String, val fps: Int)

    private val manager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val entries = LinkedHashMap<String, Entry>()

    fun update(items: List<WidgetVideoBounds>) {
        val wanted = LinkedHashMap<String, Triple<WidgetVideoBounds, String, Int>>()

        items.forEach { item ->
            val design = WidgetStudioStore.get(context, item.designId) ?: return@forEach
            if (design.mediaType != "VIDEO" || design.videoMode != "AUTO") return@forEach
            val fileName = design.mediaFileName ?: return@forEach
            val file = WidgetStudioStore.fileFor(context, fileName) ?: return@forEach
            wanted[item.designId] = Triple(item, file.absolutePath, design.videoFps.coerceIn(1, 240))
        }

        (entries.keys - wanted.keys).forEach { remove(it) }

        wanted.forEach { (id, value) ->
            val (item, path, fps) = value
            val old = entries[id]
            if (old != null && (old.path != path || old.fps != fps)) remove(id)

            val current = entries[id]
            val params = layoutParams(item.bounds)

            if (current == null) {
                val view = VideoView(context)
                view.holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            holder.surface.setFrameRate(
                                fps.toFloat(),
                                Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
                            )
                        }
                    }
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                    override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
                })
                view.setOnPreparedListener { player ->
                    player.isLooping = true
                    if (!view.isPlaying) view.start()
                }
                view.setOnErrorListener { _, _, _ -> true }

                try {
                    manager.addView(view, params)
                    entries[id] = Entry(view, path, fps)
                    view.setVideoPath(path)
                } catch (_: Exception) {
                    try { view.stopPlayback() } catch (_: Exception) { }
                }
            } else {
                try {
                    manager.updateViewLayout(current.view, params)
                } catch (_: Exception) {
                    remove(id)
                }
            }
        }
    }

    private fun layoutParams(rect: Rect) = WindowManager.LayoutParams(
        rect.width().coerceAtLeast(1),
        rect.height().coerceAtLeast(1),
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        x = rect.left
        y = rect.top
    }

    private fun remove(id: String) {
        val entry = entries.remove(id) ?: return
        try { manager.removeView(entry.view) } catch (_: Exception) { }
        try { entry.view.stopPlayback() } catch (_: Exception) { }
    }

    fun release() {
        entries.keys.toList().forEach { remove(it) }
    }
}
