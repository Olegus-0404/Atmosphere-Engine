package com.atmosphere.engine

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import kotlin.math.sin

class AtmosphereWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = AtmosphereEngine()

    inner class AtmosphereEngine : Engine() {

        private val handler = Handler(Looper.getMainLooper())
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        private var visible = false
        private var running = false
        private var screenOn = true
        private var phase = 0f
        private var receiverRegistered = false

        private val powerManager =
            getSystemService(Context.POWER_SERVICE) as PowerManager

        private val keyguardManager =
            getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        screenOn = false
                        stopRendering()
                    }

                    Intent.ACTION_SCREEN_ON -> {
                        screenOn = true
                        updateRendering()
                    }

                    Intent.ACTION_USER_PRESENT -> {
                        screenOn = true
                        updateRendering()
                    }
                }
            }
        }

        private val frame = object : Runnable {
            override fun run() {
                if (!canRender()) {
                    stopRendering()
                    return
                }

                drawFrame()

                if (canRender()) {
                    handler.postDelayed(this, 33L)
                } else {
                    stopRendering()
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)

            screenOn = powerManager.isInteractive

            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }

            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(
                    screenReceiver,
                    filter,
                    Context.RECEIVER_NOT_EXPORTED
                )
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(screenReceiver, filter)
            }

            receiverRegistered = true
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            updateRendering()
        }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            updateRendering()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            stopRendering()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            stopRendering()

            if (receiverRegistered) {
                try {
                    unregisterReceiver(screenReceiver)
                } catch (_: Exception) {
                }
                receiverRegistered = false
            }

            super.onDestroy()
        }

        private fun canRender(): Boolean {
            return visible &&
                screenOn &&
                powerManager.isInteractive &&
                !keyguardManager.isKeyguardLocked &&
                surfaceHolder.surface.isValid
        }

        private fun updateRendering() {
            if (canRender()) {
                startRendering()
            } else {
                stopRendering()
            }
        }

        private fun startRendering() {
            if (running || !canRender()) return

            running = true
            handler.removeCallbacks(frame)
            handler.post(frame)
        }

        private fun stopRendering() {
            running = false
            handler.removeCallbacks(frame)
        }

        private fun drawFrame() {
            if (!canRender()) return

            val holder = surfaceHolder
            var canvas: Canvas? = null

            try {
                canvas = holder.lockCanvas()
                if (canvas != null && canRender()) {
                    renderScene(canvas)
                }
            } catch (_: Exception) {
                // Поверхность могла стать недоступной.
            } finally {
                if (canvas != null) {
                    try {
                        holder.unlockCanvasAndPost(canvas)
                    } catch (_: Exception) {
                    }
                }
            }
        }

        private fun renderScene(canvas: Canvas) {
            val w = canvas.width.toFloat()
            val h = canvas.height.toFloat()

            if (w <= 0f || h <= 0f) return

            val cx = w * 0.5f
            val cy = h * 0.48f
            val radius = w * 0.29f

            canvas.drawColor(Color.rgb(5, 9, 25))

            paint.shader = RadialGradient(
                cx,
                cy,
                w * 0.9f,
                intArrayOf(
                    Color.rgb(34, 53, 105),
                    Color.rgb(12, 20, 48),
                    Color.rgb(5, 9, 25)
                ),
                null,
                Shader.TileMode.CLAMP
            )

            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null

            // Звёзды
            paint.color = Color.WHITE

            for (i in 0 until 85) {
                val x = (i * 137.5f) % w
                val y = (i * 83.7f) % h

                val twinkle = 0.35f + 0.65f *
                    ((sin(phase + i) + 1f) / 2f)

                paint.alpha = (twinkle * 210).toInt()

                canvas.drawCircle(
                    x,
                    y,
                    if (i % 7 == 0) 2f else 1f,
                    paint
                )
            }

            paint.alpha = 255

            // Свечение планеты
            paint.shader = RadialGradient(
                cx,
                cy,
                radius * 1.8f,
                intArrayOf(
                    Color.argb(100, 100, 140, 255),
                    Color.argb(35, 90, 110, 255),
                    Color.TRANSPARENT
                ),
                null,
                Shader.TileMode.CLAMP
            )

            canvas.drawCircle(cx, cy, radius * 1.8f, paint)
            paint.shader = null

            // Планета
            paint.shader = RadialGradient(
                cx - radius * 0.35f,
                cy - radius * 0.4f,
                radius * 1.6f,
                intArrayOf(
                    Color.rgb(140, 170, 230),
                    Color.rgb(55, 83, 155),
                    Color.rgb(15, 25, 65)
                ),
                null,
                Shader.TileMode.CLAMP
            )

            canvas.drawCircle(cx, cy, radius, paint)
            paint.shader = null

            // Атмосферный контур
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = Color.argb(130, 130, 180, 255)

            canvas.drawCircle(cx, cy, radius, paint)

            paint.style = Paint.Style.FILL

            phase += 0.035f
        }
    }
}
