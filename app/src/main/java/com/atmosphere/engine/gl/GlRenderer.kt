package com.atmosphere.engine.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import com.atmosphere.engine.core.EngineConfig
import com.atmosphere.engine.core.MediaConfig
import com.atmosphere.engine.core.Quality
import com.atmosphere.engine.core.RainConfig
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * Графический движок живых обоев на OpenGL ES 2.0.
 *
 * Фон (фото или видео) рисуется на всю поверхность, дождь накладывается
 * шейдером. Рендеринг идёт в отдельном потоке, источники загружаются
 * асинхронно, частота кадров ограничена, а качество эффекта подстраивается
 * под нагрузку. Если инициализация OpenGL невозможна, вызывается onFatal,
 * и сервис переходит на программную отрисовку.
 */
class GlRenderer(
    private val context: Context,
    private val onFatal: () -> Unit,
    private val onVideoError: () -> Unit
) {

    private enum class Mode { IMAGE, VIDEO }

    private class GlProgram(val id: Int, val rainSupported: Boolean) {
        private val uniforms = HashMap<String, Int>()
        fun uniform(name: String): Int =
            uniforms.getOrPut(name) { GLES20.glGetUniformLocation(id, name) }
    }

    private val thread = HandlerThread("AtmosphereGL").apply { start() }
    private val handler = Handler(thread.looper)
    private val mainHandler = Handler(Looper.getMainLooper())

    // Только главный поток.
    private var player: VideoPlayer? = null

    // --- Всё ниже используется только в GL-потоке ---
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var currentSurface: Surface? = null
    private var contextReady = false
    private var isCurrent = false
    private var failed = false
    private var hadSurface = false

    private var width = 0
    private var height = 0

    private var program2d: GlProgram? = null
    private var programOes: GlProgram? = null
    private var tex2d = 0
    private var texOes = 0
    private var maxTextureSize = 2048
    private var texW = 1
    private var texH = 1

    private var mode = Mode.IMAGE
    private var pendingPhoto: Bitmap? = null
    private var pendingVideo: File? = null
    private var surfaceTexture: SurfaceTexture? = null
    private var videoSurface: Surface? = null
    private var frameAvailable = false
    private var videoReady = false
    private var videoW = 0
    private var videoH = 0
    private val texMatrix = FloatArray(16)
    private val flipMatrix = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, -1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 1f, 0f, 1f
    )

    private var active = false
    private var drawScheduled = false
    private var lastDrawMs = 0L
    private var lastTickMs = 0L
    private var timeSeconds = 0f

    private var engineConfig = EngineConfig()
    private var rain = RainConfig()
    private var media = MediaConfig()
    private var physicsX = 0f
    private var physicsY = 1f
    private var physicsZ = 0f
    private var physicsShake = 0f
    private val governor = QualityGovernor(context)

    private var simulation: RainSimulation? = null
    private var simWidth = 0
    private var simHeight = 0
    private var heightBitmap: Bitmap? = null
    private var heightCanvas: Canvas? = null
    private var heightTex = 0
    private var heightScale = 0
    private var heightW = 1
    private var heightH = 1

    private val quad: FloatBuffer =
        ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder())
            .asFloatBuffer().apply {
                put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
                position(0)
            }

    private val drawRunnable = Runnable {
        drawScheduled = false
        if (!canDraw()) return@Runnable
        drawFrame()
        if (rain.enabled) scheduleDraw()
    }

    // ------------------------------------------------------------------
    // Публичный API (любой поток)
    // ------------------------------------------------------------------

    fun setSurface(surface: Surface, w: Int, h: Int) {
        handler.post { handleSurface(surface, w, h) }
    }

    /** Блокирующее уничтожение EGL-поверхности (до возврата из surfaceDestroyed). */
    fun destroySurfaceBlocking() {
        val latch = CountDownLatch(1)
        val posted = handler.post {
            try {
                destroyEglSurface()
            } finally {
                latch.countDown()
            }
        }
        if (posted) latch.await(500, TimeUnit.MILLISECONDS)
    }

    fun setActive(value: Boolean) {
        handler.post {
            active = value
            if (value) {
                lastTickMs = 0L
                scheduleDraw()
            } else {
                handler.removeCallbacks(drawRunnable)
                drawScheduled = false
            }
            mainHandler.post { player?.setPlaying(value) }
        }
    }

    fun setConfig(engine: EngineConfig, newRain: RainConfig, newMedia: MediaConfig) {
        handler.post {
            engineConfig = engine
            rain = newRain
            media = newMedia
            val sound = newMedia.soundOn
            mainHandler.post { player?.setSound(sound) }
            scheduleDraw()
        }
    }

    fun setPhysics(x: Float, y: Float, z: Float, shake: Float) {
        handler.post {
            physicsX = x.coerceIn(-1f, 1f)
            physicsY = y.coerceIn(-1f, 1f)
            physicsZ = z.coerceIn(-1f, 1f)
            physicsShake = shake.coerceIn(0f, 1f)
            scheduleDraw()
        }
    }

    fun requestRedraw() {
        handler.post { scheduleDraw() }
    }

    fun setPhoto(bitmap: Bitmap) {
        val posted = handler.post {
            pendingVideo = null
            pendingPhoto?.recycle()
            pendingPhoto = bitmap
            scheduleDraw()
        }
        if (!posted) bitmap.recycle()
    }

    fun setVideo(file: File) {
        handler.post {
            pendingPhoto?.recycle()
            pendingPhoto = null
            pendingVideo = file
            scheduleDraw()
        }
    }

    fun release() {
        handler.post {
            cleanup()
            thread.quitSafely()
        }
        mainHandler.post {
            player?.release()
            player = null
        }
    }

    // ------------------------------------------------------------------
    // EGL
    // ------------------------------------------------------------------

    private fun ensureContext(): Boolean {
        if (contextReady) return true
        if (failed) return false

        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) error("нет EGL-дисплея")

            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
                error("eglInitialize")
            }

            val attribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 0,
                EGL14.EGL_DEPTH_SIZE, 0,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0)
            val chosen = configs[0]
            if (chosen == null || count[0] <= 0) error("нет подходящего EGL config")
            eglConfig = chosen

            val contextAttribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE
            )
            eglContext = EGL14.eglCreateContext(
                display, chosen, EGL14.EGL_NO_CONTEXT, contextAttribs, 0
            )
            if (eglContext == EGL14.EGL_NO_CONTEXT) error("eglCreateContext")

            contextReady = true
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Не удалось создать контекст OpenGL ES", e)
            fatal()
            return false
        }
    }

    private fun createEglSurface(surface: Surface): Boolean {
        val config = eglConfig ?: return false
        val created = EGL14.eglCreateWindowSurface(
            display, config, surface, intArrayOf(EGL14.EGL_NONE), 0
        )
        if (created == null || created == EGL14.EGL_NO_SURFACE) return false
        eglSurface = created
        return true
    }

    private fun makeCurrent(): Boolean {
        isCurrent = EGL14.eglMakeCurrent(display, eglSurface, eglSurface, eglContext)
        return isCurrent
    }

    private fun destroyEglSurface() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(
                display,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT
            )
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(display, eglSurface)
            }
        }
        eglSurface = EGL14.EGL_NO_SURFACE
        currentSurface = null
        isCurrent = false
    }

    private fun handleSurface(surface: Surface, w: Int, h: Int) {
        if (failed || !ensureContext()) return

        if (eglSurface != EGL14.EGL_NO_SURFACE && surface === currentSurface) {
            width = w
            height = h
            scheduleDraw()
            return
        }

        destroyEglSurface()

        if (!createEglSurface(surface)) {
            Log.e(TAG, "Не удалось создать EGL-поверхность")
            if (!hadSurface) fatal()
            return
        }
        currentSurface = surface
        width = w
        height = h

        if (!makeCurrent()) {
            destroyEglSurface()
            if (!hadSurface) fatal()
            return
        }

        if (!ensureResources()) {
            fatal()
            return
        }

        hadSurface = true
        EGL14.eglSwapInterval(display, 1)
        scheduleDraw()
    }

    private fun fatal() {
        if (failed) return
        failed = true
        cleanup()
        mainHandler.post(onFatal)
    }

    private fun cleanup() {
        releaseVideo()
        pendingPhoto?.recycle()
        pendingPhoto = null
        pendingVideo = null

        if (isCurrent) {
            try {
                program2d?.let { GLES20.glDeleteProgram(it.id) }
                programOes?.let { GLES20.glDeleteProgram(it.id) }
                val textures = intArrayOf(tex2d, texOes, heightTex)
                GLES20.glDeleteTextures(3, textures, 0)
            } catch (e: Exception) {
                // Контекст уже потерян.
            }
        }
        program2d = null
        programOes = null
        tex2d = 0
        texOes = 0
        heightTex = 0
        heightBitmap?.recycle()
        heightBitmap = null
        heightCanvas = null
        heightScale = 0

        destroyEglSurface()
        if (display != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT) {
            EGL14.eglDestroyContext(display, eglContext)
        }
        // eglTerminate намеренно не вызывается: дисплей общий для процесса.
        eglContext = EGL14.EGL_NO_CONTEXT
        contextReady = false
    }

    // ------------------------------------------------------------------
    // Ресурсы OpenGL
    // ------------------------------------------------------------------

    private fun ensureResources(): Boolean {
        if (program2d != null) return true
        return try {
            val size = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, size, 0)
            if (size[0] > 0) maxTextureSize = size[0]

            program2d = buildProgram(false)
            uploadPhoto(DefaultBackground.create())
            true
        } catch (e: Exception) {
            Log.e(TAG, "Не удалось подготовить ресурсы OpenGL", e)
            false
        }
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw RuntimeException(log)
        }
        return shader
    }

    private fun link(vertex: String, fragment: String): Int {
        val vs = compile(GLES20.GL_VERTEX_SHADER, vertex)
        val fs = try {
            compile(GLES20.GL_FRAGMENT_SHADER, fragment)
        } catch (e: RuntimeException) {
            GLES20.glDeleteShader(vs)
            throw e
        }

        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            throw RuntimeException(log)
        }
        return program
    }

    /** Сначала пробуем шейдер с дождём, при ошибке компиляции берём упрощённый. */
    private fun buildProgram(external: Boolean): GlProgram {
        try {
            val id = link(GlShaders.VERTEX, GlShaders.fragment(external, true))
            return GlProgram(id, true)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Шейдер дождя не скомпилировался: ${e.message}")
        }
        val id = link(GlShaders.VERTEX, GlShaders.fragment(external, false))
        return GlProgram(id, false)
    }

    private fun createTexture(target: Int): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(target, ids[0])
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun uploadPhoto(source: Bitmap) {
        var bitmap = source

        if (bitmap.config != Bitmap.Config.ARGB_8888) {
            val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
            bitmap.recycle()
            if (copy == null) return
            bitmap = copy
        }

        val longest = max(bitmap.width, bitmap.height)
        if (longest > maxTextureSize) {
            val scale = maxTextureSize.toFloat() / longest
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        if (tex2d == 0) tex2d = createTexture(GLES20.GL_TEXTURE_2D)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex2d)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        texW = bitmap.width
        texH = bitmap.height
        bitmap.recycle()
    }

    private fun applyPending() {
        val photo = pendingPhoto
        if (photo != null) {
            pendingPhoto = null
            uploadPhoto(photo)
            mode = Mode.IMAGE
            releaseVideo()
        }

        val video = pendingVideo
        if (video != null) {
            pendingVideo = null
            startVideo(video)
        }
    }

    // ------------------------------------------------------------------
    // Видео
    // ------------------------------------------------------------------

    private fun startVideo(file: File) {
        releaseVideo()
        try {
            if (programOes == null) programOes = buildProgram(true)
            if (texOes == 0) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                texOes = createTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
            }

            val texture = SurfaceTexture(texOes)
            texture.setOnFrameAvailableListener({
                frameAvailable = true
                scheduleDraw()
            }, handler)
            val surface = Surface(texture)

            surfaceTexture = texture
            videoSurface = surface
            mode = Mode.VIDEO
            videoReady = false
            frameAvailable = false
            videoW = 0
            videoH = 0

            val playing = active
            val sound = media.soundOn

            mainHandler.post {
                try {
                    player?.release()
                    val created = VideoPlayer(context, object : VideoPlayer.Listener {
                        override fun onVideoSize(width: Int, height: Int) {
                            handler.post {
                                videoW = width
                                videoH = height
                                scheduleDraw()
                            }
                        }

                        override fun onError() {
                            handler.post { handleVideoFailure() }
                        }
                    })
                    player = created
                    created.start(file, surface, sound, playing)
                } catch (e: Exception) {
                    Log.e(TAG, "Не удалось запустить видео", e)
                    handler.post { handleVideoFailure() }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Не удалось подготовить видео", e)
            handleVideoFailure()
        }
    }

    private fun handleVideoFailure() {
        mode = Mode.IMAGE
        releaseVideo()
        mainHandler.post(onVideoError)
    }

    private fun releaseVideo() {
        val texture = surfaceTexture
        val surface = videoSurface
        surfaceTexture = null
        videoSurface = null
        videoReady = false
        frameAvailable = false

        mainHandler.post {
            player?.release()
            player = null
            handler.post {
                surface?.release()
                texture?.release()
            }
        }
    }

    // ------------------------------------------------------------------
    // Дождь
    // ------------------------------------------------------------------

    private fun ensureHeightmap(scale: Int): Boolean {
        val hw = (((width + scale - 1) / scale) + 3) / 4 * 4
        val hh = (height + scale - 1) / scale
        if (heightBitmap != null && heightScale == scale &&
            heightW == hw && heightH == hh
        ) {
            return true
        }
        if (hw <= 0 || hh <= 0) return false

        heightBitmap?.recycle()
        val bitmap = Bitmap.createBitmap(hw, hh, Bitmap.Config.ALPHA_8)
        heightBitmap = bitmap
        heightCanvas = Canvas(bitmap)
        heightW = hw
        heightH = hh
        heightScale = scale

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        if (heightTex == 0) heightTex = createTexture(GLES20.GL_TEXTURE_2D)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, heightTex)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        return true
    }

    private fun releaseHeightmap() {
        heightBitmap?.recycle()
        heightBitmap = null
        heightCanvas = null
        heightScale = 0
        simulation = null
    }

    private fun updateRain(dtSeconds: Float, quality: Quality) {
        val sim = simulation ?: RainSimulation(
            context.resources.displayMetrics.density
        ).also {
            simulation = it
            simWidth = 0
        }

        if (simWidth != width || simHeight != height) {
            sim.resize(width, height)
            simWidth = width
            simHeight = height
        }

        val rainQuality = rain.quality.cappedBy(quality)
        sim.update(dtSeconds, rain, rainQuality, physicsX, physicsY, physicsShake, physicsZ)
        physicsShake = 0f

        val scale = when (rainQuality) {
            com.atmosphere.engine.core.RainQuality.LOW -> 4
            com.atmosphere.engine.core.RainQuality.MEDIUM -> 3
            com.atmosphere.engine.core.RainQuality.HIGH -> 2
            com.atmosphere.engine.core.RainQuality.MAXIMUM -> 1
        }
        if (!ensureHeightmap(scale)) return

        val canvas = heightCanvas ?: return
        val bitmap = heightBitmap ?: return
        sim.paint(canvas, scale, rainQuality, rain.style, rain.renderMode)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, heightTex)
        GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    // ------------------------------------------------------------------
    // Отрисовка кадра
    // ------------------------------------------------------------------

    private fun canDraw(): Boolean {
        return active && !failed && eglSurface != EGL14.EGL_NO_SURFACE && isCurrent
    }

    private fun scheduleDraw() {
        if (drawScheduled || !canDraw()) return
        drawScheduled = true
        val wait = (lastDrawMs + engineConfig.frameIntervalMs -
            SystemClock.uptimeMillis()).coerceAtLeast(0L)
        handler.postDelayed(drawRunnable, wait)
    }

    private fun drawFrame() {
        if (!isCurrent || width <= 0 || height <= 0) return

        try {
            applyPending()
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка применения источника", e)
        }

        val now = SystemClock.uptimeMillis()
        val frameMs = if (lastTickMs == 0L) 0L else now - lastTickMs
        lastTickMs = now

        if (mode == Mode.VIDEO) {
            val texture = surfaceTexture
            if (texture != null && frameAvailable) {
                try {
                    texture.updateTexImage()
                    texture.getTransformMatrix(texMatrix)
                    videoReady = true
                } catch (e: Exception) {
                    Log.w(TAG, "updateTexImage: ${e.message}")
                }
                frameAvailable = false
            }
        }

        val oes = mode == Mode.VIDEO && videoReady && programOes != null
        val program = (if (oes) programOes else program2d) ?: return

        val rainOn = rain.enabled && program.rainSupported
        var quality = engineConfig.quality

        if (rainOn) {
            val dtMs = frameMs.coerceIn(0L, 100L)
            governor.onFrame(frameMs, engineConfig.frameIntervalMs, now)
            quality = governor.effective(
                engineConfig.quality,
                engineConfig.adaptiveQuality
            )
            timeSeconds = (timeSeconds + dtMs / 1000f * rain.speed) % 1000f
            try {
                updateRain(dtMs / 1000f, quality)
            } catch (e: Exception) {
                Log.w(TAG, "Ошибка симуляции дождя: ${e.message}")
            }
        } else if (heightBitmap != null) {
            releaseHeightmap()
        }

        // Масштаб и положение материала (cover + масштаб + смещение).
        val sourceW: Int
        val sourceH: Int
        if (oes && videoW > 0 && videoH > 0) {
            sourceW = videoW
            sourceH = videoH
        } else if (oes) {
            sourceW = width
            sourceH = height
        } else {
            sourceW = texW
            sourceH = texH
        }
        val sourceAspect = sourceW.toFloat() / sourceH
        val viewAspect = width.toFloat() / height
        var scaleX = 1f
        var scaleY = 1f
        if (viewAspect > sourceAspect) {
            scaleY = sourceAspect / viewAspect
        } else {
            scaleX = viewAspect / sourceAspect
        }
        val zoom = media.zoom.coerceAtLeast(1f)
        scaleX /= zoom
        scaleY /= zoom
        val centerX = 0.5f + media.offsetX * (1f - scaleX) * 0.5f
        val centerY = 0.5f + media.offsetY * (1f - scaleY) * 0.5f

        GLES20.glViewport(0, 0, width, height)
        GLES20.glUseProgram(program.id)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        if (oes) {
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texOes)
        } else {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex2d)
        }
        GLES20.glUniform1i(program.uniform("uTex"), 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, heightTex)
        GLES20.glUniform1i(program.uniform("uHeight"), 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

        GLES20.glUniformMatrix4fv(
            program.uniform("uTexMatrix"), 1, false,
            if (oes) texMatrix else flipMatrix, 0
        )
        GLES20.glUniform2f(program.uniform("uCropScale"), scaleX, scaleY)
        GLES20.glUniform2f(program.uniform("uScaleF"), scaleX, scaleY)
        GLES20.glUniform2f(program.uniform("uCropCenter"), centerX, centerY)
        GLES20.glUniform2f(program.uniform("uRes"), width.toFloat(), height.toFloat())

        GLES20.glUniform1f(program.uniform("uRain"), if (rainOn) 1f else 0f)
        if (rainOn) {
            val scale = max(heightScale, 1)
            GLES20.glUniform2f(
                program.uniform("uTexel"),
                1f / heightW, 1f / heightH
            )
            GLES20.glUniform2f(
                program.uniform("uHeightScale"),
                1f / (heightW * scale), 1f / (heightH * scale)
            )
            GLES20.glUniform1f(program.uniform("uTime"), timeSeconds)
            GLES20.glUniform1f(program.uniform("uIntensity"), rain.intensity)
            GLES20.glUniform1f(program.uniform("uDropSize"), rain.dropSize)
            GLES20.glUniform1f(
                program.uniform("uTransparency"), rain.transparency
            )
            GLES20.glUniform1f(program.uniform("uHaze"), rain.haze)
            GLES20.glUniform1f(
                program.uniform("uShadowStrength"), rain.shadowStrength
            )
            GLES20.glUniform1f(
                program.uniform("uDetailMode"),
                if (rain.renderMode == com.atmosphere.engine.core.RainRenderMode.DETAILED) 1f else 0f
            )
            GLES20.glUniform1f(
                program.uniform("uStrength"),
                (0.35f + rain.intensity * 0.75f) * rain.refraction
            )
            GLES20.glUniform1f(
                program.uniform("uLayers"),
                if (quality == Quality.HIGH) 2f else 1f
            )
            GLES20.glUniform1f(
                program.uniform("uBlur"),
                if (quality == Quality.HIGH) 1f else 0f
            )
        }

        val position = GLES20.glGetAttribLocation(program.id, "aPos")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(position)

        if (!EGL14.eglSwapBuffers(display, eglSurface)) {
            val error = EGL14.eglGetError()
            Log.w(TAG, "eglSwapBuffers: 0x${error.toString(16)}")
            if (error == EGL14.EGL_CONTEXT_LOST) {
                fatal()
                return
            }
            destroyEglSurface()
        }
        lastDrawMs = SystemClock.uptimeMillis()
    }

    private companion object {
        const val TAG = "AtmosphereGL"
    }
}
