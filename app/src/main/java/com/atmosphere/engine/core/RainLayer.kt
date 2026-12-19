package com.atmosphere.engine.core

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import kotlin.math.max
import kotlin.random.Random

/**
 * Procedural wet-glass rain layer.
 * API 33+: AGSL renders tapered rain streaks and irregular, volumetric-looking
 * droplets with rim lighting, inner shading and moving rivulets.
 * API 26-32: Canvas fallback draws tapered paths and shaded teardrop beads.
 *
 * Note: this layer is composited above the source but does not sample the source
 * texture. It creates convincing surface lighting; true optical refraction of
 * the wallpaper/video requires an off-screen source texture in the compositor.
 */
class RainLayer(private var intensity: Float = 0.62f) : Layer {
    private data class Drop(
        val x: Float,
        val y: Float,
        val rx: Float,
        val ry: Float,
        val speed: Float,
        val phase: Float,
        val alpha: Int
    )

    private val random = Random(982451653)
    private val drops = ArrayList<Drop>()
    private val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }
    private val path = Path()
    private val bounds = RectF()
    private var width = 0
    private var height = 0
    private var elapsed = 0f
    private var shaderAvailable = false

    @android.annotation.TargetApi(33)
    private var rainShader: android.graphics.RuntimeShader? = null
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override val isAnimated: Boolean = true

    fun setIntensity(value: Float) {
        intensity = value.coerceIn(0.08f, 1f)
        if (width > 0 && Build.VERSION.SDK_INT >= 33) prepareShader()
    }

    override fun onSizeChanged(width: Int, height: Int) {
        this.width = width
        this.height = height
        bounds.set(0f, 0f, width.toFloat(), height.toFloat())
        drops.clear()
        val count = (width * height / 14500f * intensity).toInt().coerceIn(65, 520)
        repeat(count) {
            drops += Drop(
                x = random.nextFloat() * width,
                y = random.nextFloat() * height,
                rx = (2.0f + random.nextFloat() * 5.2f) * (0.75f + intensity * 0.4f),
                ry = (4.0f + random.nextFloat() * 10.0f) * (0.75f + intensity * 0.4f),
                speed = 16f + random.nextFloat() * 58f,
                phase = random.nextFloat() * 6.28f,
                alpha = 55 + random.nextInt(135)
            )
        }
        if (Build.VERSION.SDK_INT >= 33) prepareShader()
    }

    @android.annotation.TargetApi(33)
    private fun prepareShader() {
        if (Build.VERSION.SDK_INT < 33 || width <= 0 || height <= 0) {
            shaderAvailable = false
            rainShader = null
            return
        }
        try {
            rainShader = android.graphics.RuntimeShader(AGSL).also {
                it.setFloatUniform("resolution", width.toFloat(), height.toFloat())
                it.setFloatUniform("intensity", intensity)
            }
            shaderPaint.shader = rainShader
            shaderAvailable = true
        } catch (_: Throwable) {
            rainShader = null
            shaderPaint.shader = null
            shaderAvailable = false
        }
    }

    override fun update(deltaMs: Long, config: EngineConfig) {
        if (width <= 0 || height <= 0) return
        elapsed += deltaMs.coerceIn(0L, 50L) / 1000f
    }

    override fun draw(canvas: Canvas, config: EngineConfig) {
        if (width <= 0 || height <= 0) return
        if (Build.VERSION.SDK_INT >= 33 && shaderAvailable) drawShader(canvas)
        else drawCanvasFallback(canvas)
    }

    @android.annotation.TargetApi(33)
    private fun drawShader(canvas: Canvas) {
        val shader = rainShader ?: return drawCanvasFallback(canvas)
        try {
            shader.setFloatUniform("time", elapsed)
            shader.setFloatUniform("intensity", intensity)
            shader.setFloatUniform("resolution", width.toFloat(), height.toFloat())
            canvas.drawRect(bounds, shaderPaint)
        } catch (_: Throwable) {
            shaderAvailable = false
            drawCanvasFallback(canvas)
        }
    }

    /** Shaded teardrop fallback; deliberately avoids the old circles-and-lines look. */
    private fun drawCanvasFallback(canvas: Canvas) {
        val wind = 0.16f
        drops.forEach { d ->
            val travel = (elapsed * d.speed + d.phase * 31f) % (height + d.ry * 5f)
            val x = (d.x + travel * wind) % width
            val y = (d.y + travel) % (height + d.ry * 5f) - d.ry * 2f
            val w = d.rx
            val h = d.ry

            // Fine, tapered rivulet trailing behind a moving bead.
            val trailLength = h * (2.0f + intensity * 2.2f)
            path.reset()
            path.moveTo(x, y - h * 0.25f)
            path.cubicTo(x - w * 0.20f, y - h * 0.9f, x + w * 0.12f, y - h * 1.8f, x + w * 0.06f, y - trailLength)
            streakPaint.shader = LinearGradientCompat.vertical(x, y - trailLength, y, d.alpha / 255f)
            streakPaint.strokeWidth = max(0.7f, w * 0.23f)
            canvas.drawPath(path, streakPaint)
            streakPaint.shader = null

            // Asymmetric water bead with a pointed upper end.
            path.reset()
            path.moveTo(x, y - h)
            path.cubicTo(x + w * 0.82f, y - h * 0.62f, x + w * 0.94f, y + h * 0.40f, x, y + h)
            path.cubicTo(x - w * 0.94f, y + h * 0.40f, x - w * 0.82f, y - h * 0.62f, x, y - h)
            path.close()
            dropPaint.shader = RadialGradient(
                x - w * 0.25f, y - h * 0.30f, max(w, h) * 1.35f,
                intArrayOf(Color.argb((d.alpha * 0.10f).toInt(), 255, 255, 255), Color.argb((d.alpha * 0.25f).toInt(), 160, 205, 235), Color.argb((d.alpha * 0.08f).toInt(), 255, 255, 255)),
                floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawPath(path, dropPaint)
            dropPaint.shader = null

            // Bright curved specular edge and a smaller secondary glint.
            highlightPaint.alpha = (d.alpha * 0.82f).toInt().coerceIn(35, 175)
            highlightPaint.strokeWidth = max(0.65f, w * 0.16f)
            path.reset()
            path.moveTo(x - w * 0.48f, y - h * 0.18f)
            path.cubicTo(x - w * 0.55f, y - h * 0.62f, x - w * 0.12f, y - h * 0.84f, x + w * 0.12f, y - h * 0.78f)
            canvas.drawPath(path, highlightPaint)
        }
    }

    override fun release() {
        rainShader = null
        shaderPaint.shader = null
        drops.clear()
    }

    private object LinearGradientCompat {
        fun vertical(x: Float, top: Float, bottom: Float, alpha: Float): Shader =
            android.graphics.LinearGradient(
                x, top, x, bottom,
                intArrayOf(Color.argb((alpha * 0.0f).toInt(), 220, 235, 255), Color.argb((alpha * 0.20f).toInt(), 205, 225, 245), Color.argb((alpha * 0.0f).toInt(), 220, 235, 255)),
                floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP
            )
    }

    private companion object {
        const val AGSL = """
            uniform float2 resolution;
            uniform float time;
            uniform float intensity;

            float hash21(float2 p) {
                p = fract(p * float2(127.1, 311.7));
                p += dot(p, p + 269.5);
                return fract(p.x * p.y);
            }

            float rainLayer(float2 p, float t, float seed, float width, float speed) {
                p.y -= t * speed;
                p.x += p.y * 0.13 + seed * 17.0;
                float2 id = floor(p);
                float2 f = fract(p);
                float r = hash21(id + seed);
                float cx = 0.18 + 0.64 * hash21(id + seed * 2.7);
                float lean = (f.y - 0.5) * (0.035 + r * 0.045);
                float dx = abs(f.x - cx - lean);
                float taper = mix(0.42, 1.0, smoothstep(0.02, 0.40, f.y)) * (1.0 - 0.28 * smoothstep(0.72, 1.0, f.y));
                float line = 1.0 - smoothstep(width * taper, width * taper + 0.012, dx);
                float ends = smoothstep(0.02, 0.16, f.y) * (1.0 - smoothstep(0.78, 0.99, f.y));
                return line * ends * (0.25 + 0.75 * r);
            }

            half4 main(float2 fragCoord) {
                float2 res = max(resolution, float2(1.0));
                float2 uv = fragCoord / res;
                float amount = clamp(intensity, 0.0, 1.0);
                float2 px = fragCoord;

                // Three depth planes: distant fine rain, mid-plane streaks, near drops.
                float farRain = rainLayer(px * 0.012, time, 3.1, 0.012, 1.25);
                float midRain = rainLayer(px * 0.020, time, 7.7, 0.018, 1.85);
                float nearRain = rainLayer(px * 0.030, time, 11.9, 0.025, 2.35);
                float rain = farRain * 0.12 + midRain * 0.19 + nearRain * 0.24;

                // Irregular droplets distributed over a virtual glass plane.
                float2 grid = float2(24.0, 38.0);
                float2 cellPos = uv * grid;
                float2 cell = floor(cellPos);
                float2 f = fract(cellPos) - 0.5;
                float rnd = hash21(cell + 4.7);
                float2 jitter = float2(hash21(cell + 1.3), hash21(cell + 8.9)) - 0.5;
                float slide = time * (0.018 + rnd * 0.045);
                float2 center = jitter * 0.42;
                center.y += sin(slide * 2.0 + rnd * 6.283) * 0.10;
                float2 q = f - center;

                float size = 0.105 + hash21(cell + 13.4) * 0.105;
                float aspect = 1.35 + hash21(cell + 22.1) * 1.05;
                float vertical = q.y / (size * aspect);
                float taper = mix(0.58, 1.0, smoothstep(-0.55, 0.28, vertical));
                float horizontal = q.x / (size * taper);
                float dist = length(float2(horizontal, vertical));
                float body = 1.0 - smoothstep(0.80, 1.02, dist);
                float rim = smoothstep(0.76, 0.91, dist) * (1.0 - smoothstep(0.98, 1.12, dist));

                // Curved meniscus, dark lower edge and a sharp upper-left reflection.
                float2 lightPoint = float2(-0.34, -0.43);
                float spec = 1.0 - smoothstep(0.055, 0.19, length((q / size) - lightPoint));
                float lowerShade = smoothstep(-0.10, 0.95, vertical) * body;
                float edgeLight = rim * (0.35 + 0.65 * smoothstep(-0.6, 0.6, -q.x / size));
                float innerCaustic = (1.0 - smoothstep(0.02, 0.12, abs(dist - 0.58))) * body;

                // Thin rivulet emerging from the lower tip of selected larger drops.
                float hasTrail = step(0.48, hash21(cell + 31.7));
                float trailX = abs(q.x / size + 0.08 * sin(q.y * 9.0 + rnd * 6.0));
                float trailY = smoothstep(0.35, 0.62, vertical) * (1.0 - smoothstep(0.65, 2.6, vertical));
                float trail = (1.0 - smoothstep(0.025, 0.075, trailX)) * trailY * hasTrail;

                float dropLight = body * (spec * 0.55 + innerCaustic * 0.14) + edgeLight * 0.72 + trail * 0.25;
                float dropShadow = lowerShade * 0.10;
                float alpha = clamp(rain * 0.52 + dropLight * 0.44 + dropShadow * 0.12, 0.0, 0.48) * amount;
                float3 waterTint = float3(0.66, 0.81, 0.98) * (0.58 + spec * 0.75 + edgeLight * 0.55);
                float3 color = waterTint * alpha;
                return half4(half3(color), half(alpha));
            }
        """
    }
}
