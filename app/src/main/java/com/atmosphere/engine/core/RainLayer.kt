package com.atmosphere.engine.core

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import kotlin.math.max
import kotlin.random.Random

/**
 * Advanced rain overlay.
 * Android 13+ uses AGSL RuntimeShader for procedural rain, wet-glass beads,
 * highlights and soft streaks. Older Android versions use a lightweight Canvas fallback.
 * The layer is intentionally an overlay: true background refraction requires a
 * compositor input texture and is not claimed by this implementation.
 */
class RainLayer(private var intensity: Float = 0.55f) : Layer {
    private data class Drop(
        var x: Float,
        var y: Float,
        var length: Float,
        var speed: Float,
        var width: Float,
        var alpha: Int
    )

    private val random = Random(7319)
    private val drops = ArrayList<Drop>()
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
    }
    private val beadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.4f
    }
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF()
    private var width = 0
    private var height = 0
    private var elapsedSeconds = 0f
    private var shaderAvailable = false

    @android.annotation.TargetApi(33)
    private var rainShader: android.graphics.RuntimeShader? = null

    override val isAnimated: Boolean = true

    fun setIntensity(value: Float) {
        intensity = value.coerceIn(0.1f, 1f)
    }

    override fun onSizeChanged(width: Int, height: Int) {
        this.width = width
        this.height = height
        bounds.set(0f, 0f, width.toFloat(), height.toFloat())
        drops.clear()
        val count = (width * height / 10500f * intensity).toInt().coerceIn(55, 420)
        repeat(count) {
            drops += newDrop(random.nextFloat() * width, random.nextFloat() * height)
        }
        prepareShader()
    }

    @android.annotation.TargetApi(33)
    private fun prepareShader() {
        if (Build.VERSION.SDK_INT < 33 || width <= 0 || height <= 0) {
            shaderAvailable = false
            rainShader = null
            return
        }
        try {
            rainShader = android.graphics.RuntimeShader(AGSL).also { shader ->
                shader.setFloatUniform("resolution", width.toFloat(), height.toFloat())
                shader.setFloatUniform("intensity", intensity)
            }
            shaderPaint.shader = rainShader
            shaderAvailable = true
        } catch (_: Throwable) {
            rainShader = null
            shaderPaint.shader = null
            shaderAvailable = false
        }
    }

    private fun newDrop(x: Float, y: Float) = Drop(
        x = x,
        y = y,
        length = (10f + random.nextFloat() * 32f) * (0.7f + intensity),
        speed = 230f + random.nextFloat() * 520f,
        width = 0.8f + random.nextFloat() * 1.7f,
        alpha = 55 + random.nextInt(150)
    )

    override fun update(deltaMs: Long, config: EngineConfig) {
        if (width <= 0 || height <= 0) return
        val dt = deltaMs.coerceIn(0L, 50L) / 1000f
        elapsedSeconds += dt
        val wind = 34f + intensity * 62f
        drops.forEach { drop ->
            drop.x += wind * dt
            drop.y += drop.speed * dt
            if (drop.y > height + drop.length || drop.x > width + 45f) {
                drop.x = random.nextFloat() * width - 45f
                drop.y = -random.nextFloat() * height * 0.30f
                drop.speed = 230f + random.nextFloat() * 520f
            }
        }
    }

    override fun draw(canvas: Canvas, config: EngineConfig) {
        if (width <= 0 || height <= 0) return
        if (Build.VERSION.SDK_INT >= 33 && shaderAvailable) {
            drawShader(canvas)
        } else {
            drawCanvasFallback(canvas)
        }
    }

    @android.annotation.TargetApi(33)
    private fun drawShader(canvas: Canvas) {
        val shader = rainShader ?: return drawCanvasFallback(canvas)
        try {
            shader.setFloatUniform("time", elapsedSeconds)
            shader.setFloatUniform("intensity", intensity)
            shader.setFloatUniform("resolution", width.toFloat(), height.toFloat())
            canvas.drawRect(bounds, shaderPaint)
        } catch (_: Throwable) {
            shaderAvailable = false
            drawCanvasFallback(canvas)
        }
    }

    private fun drawCanvasFallback(canvas: Canvas) {
        drops.forEach { d ->
            fallbackPaint.alpha = d.alpha
            fallbackPaint.strokeWidth = d.width
            canvas.drawLine(d.x, d.y, d.x - d.length * 0.13f, d.y + d.length, fallbackPaint)
        }
        val beadCount = max(18, drops.size / 5).coerceAtMost(70)
        for (i in 0 until beadCount) {
            val phase = (elapsedSeconds * (0.22f + (i % 5) * 0.035f) + i * 0.173f) % 1f
            val x = ((i * 173 + 71) % max(1, width)).toFloat()
            val y = phase * (height + 90f) - 45f
            val radius = 2.4f + (i % 5) * 1.25f
            beadPaint.alpha = (65 + intensity * 100).toInt().coerceIn(0, 180)
            beadPaint.strokeWidth = 0.8f + radius * 0.12f
            canvas.drawOval(x, y, x + radius * 1.05f, y + radius * 1.75f, beadPaint)
            beadPaint.alpha = 100
            canvas.drawLine(x + radius * 0.22f, y + radius * 0.25f,
                x + radius * 0.42f, y + radius * 0.58f, beadPaint)
        }
    }

    override fun release() {
        rainShader = null
        shaderPaint.shader = null
        drops.clear()
    }

    private companion object {
        // AGSL procedural layers: diagonal rain streaks plus rounded glass beads.
        // This shader creates lighting/highlight overlays; it does not sample the
        // wallpaper beneath it, so physical refraction is reserved for a future compositor.
        const val AGSL = """
            uniform float2 resolution;
            uniform float time;
            uniform float intensity;

            float hash21(float2 p) {
                p = fract(p * float2(123.34, 456.21));
                p += dot(p, p + 45.32);
                return fract(p.x * p.y);
            }

            half4 main(float2 fragCoord) {
                float2 uv = fragCoord / max(resolution, float2(1.0));
                float2 px = fragCoord;
                float t = time;
                float rain = 0.0;
                float glint = 0.0;

                // Two scales of wind-driven rain streaks.
                for (int layer = 0; layer < 2; ++layer) {
                    float scale = layer == 0 ? 0.010 : 0.021;
                    float speed = layer == 0 ? 1.35 : 2.15;
                    float2 p = float2(px.x * scale + px.y * scale * 0.16,
                                      px.y * scale - t * speed);
                    float2 cell = floor(p);
                    float2 f = fract(p);
                    float rnd = hash21(cell + float(layer) * 19.7);
                    float x = 0.18 + rnd * 0.64;
                    float width = (layer == 0 ? 0.018 : 0.010) * (0.7 + intensity);
                    float streak = 1.0 - smoothstep(width, width * 2.8, abs(f.x - x));
                    float segment = smoothstep(0.02, 0.18, f.y) * (1.0 - smoothstep(0.70, 0.98, f.y));
                    rain += streak * segment * (layer == 0 ? 0.20 : 0.12) * (0.35 + rnd * 0.65);
                }

                // Rounded droplets attached to the virtual glass surface.
                float2 grid = float2(18.0, 29.0) * (0.75 + intensity * 0.45);
                float2 q = uv * grid;
                float2 id = floor(q);
                float2 f = fract(q) - 0.5;
                float rnd = hash21(id);
                float2 center = float2((rnd - 0.5) * 0.48, (hash21(id + 7.1) - 0.5) * 0.58);
                float2 d = f - center;
                float radius = 0.10 + hash21(id + 3.4) * 0.12;
                float ellipse = length(float2(d.x * 0.82, d.y * 1.18));
                float body = 1.0 - smoothstep(radius * 0.72, radius, ellipse);
                float rim = smoothstep(radius * 0.72, radius * 0.96, ellipse) *
                            (1.0 - smoothstep(radius * 0.96, radius * 1.12, ellipse));
                float2 lightDir = normalize(float2(-0.45, -0.75));
                float highlight = 1.0 - smoothstep(0.015, 0.060,
                    length(d - lightDir * radius * 0.43));
                float shadow = 1.0 - smoothstep(0.02, 0.11,
                    length(d + lightDir * radius * 0.42));
                glint = body * highlight * 0.30 + rim * 0.34 + body * shadow * 0.10;

                float amount = clamp(intensity, 0.0, 1.0);
                float alpha = clamp(rain * amount + glint * amount * 0.78, 0.0, 0.48);
                float3 color = float3(0.72, 0.84, 1.0) * (0.55 + glint * 1.15);
                return half4(half3(color * alpha), half(alpha));
            }
        """
    }
}
