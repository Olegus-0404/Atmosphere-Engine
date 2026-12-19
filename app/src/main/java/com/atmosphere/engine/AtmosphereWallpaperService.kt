package com.atmosphere.engine

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import com.atmosphere.engine.core.Background
import com.atmosphere.engine.core.DefaultBackgroundLayer
import com.atmosphere.engine.core.ImageLoader
import com.atmosphere.engine.core.LayerStack
import com.atmosphere.engine.core.MediaStorage
import com.atmosphere.engine.core.PhotoLayer
import com.atmosphere.engine.core.VideoLayer
import com.atmosphere.engine.core.RainLayer
import com.atmosphere.engine.core.SettingsStore
import com.atmosphere.engine.core.SourceType

class AtmosphereWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = AtmosphereEngine()

    inner class AtmosphereEngine : Engine() {

        private val handler = Handler(Looper.getMainLooper())
        private val store = SettingsStore(applicationContext)
        private val stack = LayerStack(DefaultBackgroundLayer())
        private val rainLayer = RainLayer(store.rainIntensity())
        private var rainAdded = false

        private var config = store.load()
        private var settingsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

        private var visible = false
        private var running = false
        private var screenOn = true
        private var receiverRegistered = false
        private var released = false
        private var lastFrameMs = 0L

        private var surfaceW = 0
        private var surfaceH = 0
        private var loadedVersion = Long.MIN_VALUE
        private var loadedType = SourceType.NONE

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

                    Intent.ACTION_SCREEN_ON,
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

                val start = SystemClock.uptimeMillis()
                val delta = if (lastFrameMs == 0L) 0L else start - lastFrameMs
                lastFrameMs = start

                stack.update(delta.coerceAtMost(100L), config)
                drawFrame()

                if (!running) return

                if (stack.isAnimated && canRender()) {
                    val spent = SystemClock.uptimeMillis() - start
                    handler.postDelayed(
                        this,
                        (config.frameIntervalMs - spent).coerceAtLeast(1L)
                    )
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

            if (store.isRainEnabled()) {
                stack.addWeather(rainLayer)
                rainAdded = true
            }

            settingsListener = store.registerListener {
                handler.post {
                    if (released) return@post
                    config = store.load()
                    rainLayer.setIntensity(store.rainIntensity())
                    if (store.isRainEnabled() && !rainAdded) {
                        stack.addWeather(rainLayer)
                        rainAdded = true
                    } else if (!store.isRainEnabled() && rainAdded) {
                        stack.removeWeather(rainLayer)
                        rainAdded = false
                    }
                    reloadSource()
                    updateRendering()
                }
            }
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

            val sizeChanged = width != surfaceW || height != surfaceH
            surfaceW = width
            surfaceH = height
            stack.onSizeChanged(width, height)

            if (sizeChanged) {
                // Размер поверхности изменился: перезагружаем источник
                // с подходящим разрешением.
                loadedVersion = Long.MIN_VALUE
            }
            reloadSource()
            updateRendering()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            drawFrame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            stopRendering()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            released = true
            stopRendering()

            settingsListener?.let { store.unregisterListener(it) }
            settingsListener = null

            if (receiverRegistered) {
                try {
                    unregisterReceiver(screenReceiver)
                } catch (_: Exception) {
                }
                receiverRegistered = false
            }

            stack.release()
            super.onDestroy()
        }

        /**
         * Загружает выбранный пользователем источник в фоне и подставляет
         * его в стек слоёв. Если файл пропал или повреждён, возвращается
         * нейтральный фон, а выбор сбрасывается.
         */
        private fun reloadSource() {
            if (released || surfaceW <= 0 || surfaceH <= 0) return

            val source = store.loadSource()
            if (source.version == loadedVersion && source.type == loadedType) return

            loadedVersion = source.version
            loadedType = source.type

            when (source.type) {
                SourceType.PHOTO -> {
                    val file = MediaStorage.fileFor(applicationContext, source.fileName)
                    val width = surfaceW
                    val height = surfaceH
                    val requested = source.version

                    Background.run {
                        val bitmap = file?.let {
                            ImageLoader.decodeForSurface(it, width, height)
                        }

                        Background.post {
                            if (released || requested != loadedVersion) {
                                bitmap?.recycle()
                                return@post
                            }

                            if (bitmap != null) {
                                stack.setSource(PhotoLayer(bitmap))
                            } else {
                                stack.setSource(DefaultBackgroundLayer())
                                MediaStorage.clear(applicationContext)
                            }
                            updateRendering()
                        }
                    }
                }

                SourceType.VIDEO -> {
                    val file = MediaStorage.fileFor(applicationContext, source.fileName)
                    if (file != null) {
                        stack.setSource(VideoLayer(file))
                    } else {
                        stack.setSource(DefaultBackgroundLayer())
                        MediaStorage.clear(applicationContext)
                    }
                    updateRendering()
                }

                SourceType.NONE -> {
                    stack.setSource(DefaultBackgroundLayer())
                    updateRendering()
                }
            }
        }

        private fun canRender(): Boolean {
            return visible &&
                screenOn &&
                powerManager.isInteractive &&
                !keyguardManager.isKeyguardLocked &&
                surfaceHolder.surface.isValid
        }

        private fun updateRendering() {
            if (!canRender()) {
                stopRendering()
                return
            }

            if (stack.isAnimated) {
                startRendering()
            } else {
                stopRendering()
                drawFrame()
            }
        }

        private fun startRendering() {
            if (running || !canRender()) return

            running = true
            stack.onResume()
            lastFrameMs = 0L
            handler.removeCallbacks(frame)
            handler.post(frame)
        }

        private fun stopRendering() {
            running = false
            handler.removeCallbacks(frame)
            stack.onPause()
        }

        private fun drawFrame() {
            if (!canRender()) return

            val holder = surfaceHolder
            var canvas: Canvas? = null

            try {
                canvas = holder.lockCanvas()
                if (canvas != null && canRender()) {
                    stack.draw(canvas, config)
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
    }
}
