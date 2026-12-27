package com.atmosphere.engine

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import com.atmosphere.engine.core.WidgetStudioStore

data class WidgetVideoBounds(val designId: String, val bounds: Rect)

class WidgetVideoOverlayController(private val context: Context) {
    private data class Entry(
        val view: TextureView,
        val path: String,
        val fps: Int,
        var player: MediaPlayer? = null,
        var surface: Surface? = null,
        var firstFrameShown: Boolean = false
    )

    private val manager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val entries = LinkedHashMap<String, Entry>()

    fun update(items: List<WidgetVideoBounds>) {
        val wanted = LinkedHashMap<String, Triple<WidgetVideoBounds, String, Int>>()

        items.forEach { item ->
            if (item.bounds.width() <= 1 || item.bounds.height() <= 1) return@forEach
            val design = WidgetStudioStore.get(context, item.designId) ?: return@forEach
            if (design.mediaType != "VIDEO" || design.videoMode != "AUTO") return@forEach
            val name = design.mediaFileName ?: return@forEach
            val file = WidgetStudioStore.fileFor(context, name) ?: return@forEach
            if (!file.isFile) return@forEach
            wanted[item.designId] = Triple(item, file.absolutePath, design.videoFps.coerceIn(1, 120))
        }

        (entries.keys - wanted.keys).toList().forEach { remove(it) }

        wanted.forEach { (id, value) ->
            val (item, path, fps) = value
            val current = entries[id]
            if (current == null || current.path != path || current.fps != fps) {
                if (current != null) remove(id)
                create(id, path, fps, item.bounds)
            } else {
                try {
                    manager.updateViewLayout(current.view, layoutParams(item.bounds))
                } catch (_: Exception) {
                    remove(id)
                    create(id, path, fps, item.bounds)
                }
            }
        }
    }

    private fun create(id: String, path: String, fps: Int, bounds: Rect) {
        val texture = TextureView(context).apply {
            isOpaque = false
            alpha = 0f
        }
        val entry = Entry(texture, path, fps)
        entries[id] = entry

        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                if (entries[id] === entry) startPlayer(id, entry, surface)
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
                if (entries[id] === entry && !entry.firstFrameShown) {
                    entry.firstFrameShown = true
                    entry.view.alpha = 1f
                }
            }

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                if (entries[id] === entry) {
                    entry.view.alpha = 0f
                    entry.firstFrameShown = false
                    releasePlayer(entry)
                }
                return true
            }
        }

        try {
            manager.addView(texture, layoutParams(bounds))
            if (texture.isAvailable) {
                texture.surfaceTexture?.let { startPlayer(id, entry, it) }
            }
        } catch (_: Exception) {
            removeIfCurrent(id, entry)
        }
    }

    private fun startPlayer(id: String, entry: Entry, textureSurface: SurfaceTexture) {
        if (entries[id] !== entry || entry.player != null) return

        var surface: Surface? = null
        var player: MediaPlayer? = null
        try {
            surface = Surface(textureSurface)
            player = MediaPlayer()
            entry.surface = surface
            entry.player = player

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                surface.setFrameRate(
                    entry.fps.toFloat(),
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
                )
            }

            player.setSurface(surface)
            player.setVolume(0f, 0f)
            player.isLooping = true

            player.setOnPreparedListener { prepared ->
                if (entries[id] !== entry || entry.player !== prepared) return@setOnPreparedListener
                try {
                    prepared.isLooping = true
                    prepared.start()
                } catch (_: Exception) {
                    removeIfCurrent(id, entry)
                }
            }

            player.setOnErrorListener { failed, _, _ ->
                if (entries[id] === entry && entry.player === failed) {
                    removeIfCurrent(id, entry)
                }
                true
            }

            player.setDataSource(entry.path)
            player.prepareAsync()
        } catch (_: Exception) {
            if (entry.player === player) entry.player = null
            try { player?.reset() } catch (_: Exception) {}
            try { player?.release() } catch (_: Exception) {}
            if (entry.surface === surface) entry.surface = null
            try { surface?.release() } catch (_: Exception) {}
            removeIfCurrent(id, entry)
        }
    }

    private fun releasePlayer(entry: Entry) {
        val player = entry.player
        entry.player = null
        if (player != null) {
            try { player.setOnPreparedListener(null) } catch (_: Exception) {}
            try { player.setOnErrorListener(null) } catch (_: Exception) {}
            try { if (player.isPlaying) player.stop() } catch (_: Exception) {}
            try { player.reset() } catch (_: Exception) {}
            try { player.release() } catch (_: Exception) {}
        }
        try { entry.surface?.release() } catch (_: Exception) {}
        entry.surface = null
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

    private fun removeIfCurrent(id: String, entry: Entry) {
        if (entries[id] === entry) remove(id)
    }

    private fun remove(id: String) {
        val entry = entries.remove(id) ?: return
        try { manager.removeView(entry.view) } catch (_: Exception) {}
        releasePlayer(entry)
    }

    fun release() {
        entries.keys.toList().forEach { remove(it) }
    }
}
