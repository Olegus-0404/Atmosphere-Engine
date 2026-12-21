package com.atmosphere.engine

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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import android.widget.Toast
import com.atmosphere.engine.core.Background
import com.atmosphere.engine.core.DefaultBackgroundLayer
import com.atmosphere.engine.core.ImageLoader
import com.atmosphere.engine.core.LayerStack
import com.atmosphere.engine.core.MediaStorage
import com.atmosphere.engine.core.PhotoLayer
import com.atmosphere.engine.core.SettingsStore
import com.atmosphere.engine.core.SourceType
import com.atmosphere.engine.gl.DefaultBackground
import com.atmosphere.engine.gl.GlRenderer

class AtmosphereWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = AtmosphereEngine()

    inner class AtmosphereEngine : Engine() {

        private val handler = Handler(Looper.getMainLooper())
        private val store = SettingsStore(applicationContext)

        // Программная отрисовка: запасной вариант, если OpenGL ES недоступен.
        private val stack = LayerStack(DefaultBackgroundLayer())

        private var gl: GlRenderer? = null
        private var useCanvas = false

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
        private val sensorManager =
            getSystemService(Context.SENSOR_SERVICE) as SensorManager
        private val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        private var sensorActive = false
        private var gx = 0f
        private var gy = 1f
        private var shakeValue = 0f
        private var lastShake = 0L
        private var fx = 0f
        private var fy = 0f
        private var fz = 0f
        private var invertPhysicsX = false
        private var invertPhysicsY = false
        private var invertPhysicsZ = false
        private val sensorListener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                if (!sensorActive || event.values.size < 3) return
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                fx += (x-fx)*0.12f
                fy += (y-fy)*0.12f
                fz += (z-fz)*0.12f
                gx = (fx / 9.81f).coerceIn(-1f, 1f) *
                    if (invertPhysicsX) -1f else 1f
                gy = (fy / 9.81f).coerceIn(-1f, 1f) *
                    if (invertPhysicsY) -1f else 1f
                val gz = (fz / 9.81f).coerceIn(-1f, 1f) *
                    if (invertPhysicsZ) -1f else 1f
                val dx=x-fx; val dy=y-fy; val dz=z-fz
                val power=kotlin.math.sqrt(dx*dx+dy*dy+dz*dz)
                val now=SystemClock.uptimeMillis()
                shakeValue = if (power > 2.8f && now-lastShake > 180L) {
                    lastShake=now; 1f
                } else 0f
                gl?.setPhysics(gx, gy, gz, shakeValue)
            }
        }

        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        screenOn = false
                        updateRendering()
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

            settingsListener = store.registerListener {
                handler.post {
                    if (released) return@post
                    config = store.load()
                    pushConfig()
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

            ensureGl()?.setSurface(holder.surface, width, height)

            // Фото перезагружается под новый размер; видео не перезапускаем.
            if (sizeChanged && loadedType == SourceType.PHOTO) {
                loadedVersion = Long.MIN_VALUE
            }
            reloadSource()
            updateRendering()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            val renderer = gl
            if (renderer != null) renderer.requestRedraw() else drawFrame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            updatePhysicsSensors(true)
            stopRendering()
            gl?.setActive(false)
            gl?.destroySurfaceBlocking()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            released = true
            updatePhysicsSensors(true)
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

            gl?.release()
            gl = null
            stack.release()
            super.onDestroy()
        }

        private fun ensureGl(): GlRenderer? {
            if (useCanvas || released) return null

            var renderer = gl
            if (renderer == null) {
                renderer = GlRenderer(
                    applicationContext,
                    onFatal = { handler.post { switchToCanvas() } },
                    onVideoError = { handler.post { onVideoFailed() } }
                )
                gl = renderer
                renderer.setConfig(config, store.loadRain(), store.loadMedia())
            }
            return renderer
        }

        private fun pushConfig() {
            gl?.setConfig(config, store.loadRain(), store.loadMedia())
        }

        /** OpenGL ES недоступен: переходим на программную отрисовку. */
        private fun switchToCanvas() {
            if (useCanvas || released) return
            useCanvas = true
            gl?.release()
            gl = null
            loadedVersion = Long.MIN_VALUE
            if (surfaceW > 0 && surfaceH > 0) stack.onSizeChanged(surfaceW, surfaceH)
            reloadSource()
            updateRendering()
        }

        private fun onVideoFailed() {
            if (released) return
            Toast.makeText(
                applicationContext,
                getString(R.string.toast_video_play_failed),
                Toast.LENGTH_LONG
            ).show()
            MediaStorage.clear(applicationContext)
        }

        private fun showDefault() {
            val renderer = gl
            if (renderer != null) {
                renderer.setPhoto(DefaultBackground.create())
            } else {
                stack.setSource(DefaultBackgroundLayer())
            }
        }

        /**
         * Загружает выбранный пользователем источник в фоне. Если файл
         * пропал или повреждён, возвращается нейтральный фон, а выбор
         * сбрасывается.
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
                                val renderer = gl
                                if (renderer != null) {
                                    renderer.setPhoto(bitmap)
                                } else {
                                    stack.setSource(PhotoLayer(bitmap))
                                }
                            } else {
                                showDefault()
                                MediaStorage.clear(applicationContext)
                            }
                            updateRendering()
                        }
                    }
                }

                SourceType.VIDEO -> {
                    val file = MediaStorage.fileFor(applicationContext, source.fileName)
                    val renderer = gl

                    if (file != null && renderer != null) {
                        renderer.setVideo(file)
                    } else {
                        // Файла нет, либо видео недоступно в программном режиме.
                        showDefault()
                        if (file == null) MediaStorage.clear(applicationContext)
                    }
                    updateRendering()
                }

                SourceType.NONE -> {
                    showDefault()
                    updateRendering()
                }
            }
        }

        private fun updatePhysicsSensors(forceOff: Boolean = false) {
            val rain = store.loadRain()
            invertPhysicsX = rain.invertPhysicsX
            invertPhysicsY = rain.invertPhysicsY
            invertPhysicsZ = rain.invertPhysicsZ
            val shouldRun = !forceOff && !released && !useCanvas &&
                rain.enabled && rain.extendedPhysics && canRender()
            if (shouldRun && !sensorActive && accelerometer != null) {
                fx=0f; fy=0f; fz=0f
                sensorActive = sensorManager.registerListener(
                    sensorListener, accelerometer, SensorManager.SENSOR_DELAY_GAME
                )
            } else if (!shouldRun && sensorActive) {
                sensorManager.unregisterListener(sensorListener)
                sensorActive = false
                gx=0f; gy=1f; shakeValue=0f
                gl?.setPhysics(0f, 1f, 0f, 0f)
            }
        }

        private fun canRender(): Boolean {
            return visible &&
                screenOn &&
                powerManager.isInteractive &&
                surfaceHolder.surface.isValid
        }

        private fun updateRendering() {
            if (released) return

            val allowed = canRender()
            updatePhysicsSensors()
            val renderer = gl
            if (renderer != null) {
                renderer.setActive(allowed)
                return
            }

            if (!allowed) {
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
            if (gl != null || !canRender()) return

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
