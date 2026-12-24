package com.atmosphere.engine

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Surface
import android.view.SurfaceHolder
import android.view.WindowManager
import android.widget.VideoView
import com.atmosphere.engine.core.WidgetStudioStore

class WidgetVideoActivity : Activity() {
    private var video: VideoView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.setBackgroundColor(Color.BLACK)

        val id = intent.getStringExtra(EXTRA_DESIGN_ID) ?: run { finish(); return }
        val design = WidgetStudioStore.get(this, id) ?: run { finish(); return }
        val fileName = design.mediaFileName ?: run { finish(); return }
        val file = WidgetStudioStore.fileFor(this, fileName) ?: run { finish(); return }

        val view = VideoView(this)
        video = view
        view.setBackgroundColor(Color.BLACK)

        val fps = design.videoFps.coerceIn(1, 240)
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

        setContentView(view)
        view.setOnPreparedListener { player ->
            player.isLooping = true
            view.start()
        }
        view.setOnErrorListener { _, _, _ -> finish(); true }
        view.setVideoPath(file.absolutePath)
    }

    override fun onPause() {
        video?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        video?.stopPlayback()
        video = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_DESIGN_ID = "widget_video_design_id"
    }
}
