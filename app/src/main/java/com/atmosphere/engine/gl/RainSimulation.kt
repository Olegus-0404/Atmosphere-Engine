package com.atmosphere.engine.gl

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import com.atmosphere.engine.core.Quality
import com.atmosphere.engine.core.RainConfig
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Симуляция капель на стекле (CPU) и отрисовка карты высот.
 *
 * Идея симуляции: мелкий конденсат растёт, при достижении порога капля
 * срывается и скользит вниз рывками (залипает и снова разгоняется),
 * собирает конденсат на пути, оставляет цепочку мелких капель и сливается
 * с другими скользящими каплями. Все размеры заданы в dp, поэтому на
 * любой плотности экрана капли выглядят одинаково.
 */
class RainSimulation(private val density: Float) {

    private class Drop(var x: Float, var y: Float, var r: Float) {
        var vy = 0f
        var alpha = 1f
        var phase = 0f
        var threshold = 0f
        var growth = 0f
        var running = true
        var phaseTimer = 0f
        var trailTimer = 0f
        var shapePhase = 0f
    }

    private val random = Random(System.nanoTime())
    private val statics = ArrayList<Drop>()
    private val sliders = ArrayList<Drop>()
    private val trails = ArrayList<Drop>()

    private val dropPath = Path()
    private val tailPath = Path()
    private var asymmetry = 0.55f
    private val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private var width = 0
    private var height = 0
    private var filled = false
    private var spawnAccumulator = 0f

    private val bumpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // Профиль полусферы: высота = sqrt(1 - r^2). У центра плоско,
        // к краю наклон растёт, поэтому преломление сильнее у края капли.
        shader = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(
                Color.argb(255, 255, 255, 255),
                Color.argb(239, 255, 255, 255),
                Color.argb(204, 255, 255, 255),
                Color.argb(153, 255, 255, 255),
                Color.argb(100, 255, 255, 255),
                Color.argb(0, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.35f, 0.6f, 0.8f, 0.92f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    fun resize(newWidth: Int, newHeight: Int) {
        width = newWidth
        height = newHeight
        statics.clear()
        sliders.clear()
        trails.clear()
        filled = false
        spawnAccumulator = 0f
    }

    fun update(dtIn: Float, rain: RainConfig, quality: Quality) {
        if (width <= 0 || height <= 0) return

        val unit = density * rain.dropSize
        val qualityFactor = when (quality) {
            Quality.LOW -> 0.5f
            Quality.MEDIUM -> 0.8f
            Quality.HIGH -> 1f
        }
        val areaDp = (width / density) * (height / density)
        // Нулевое значение действительно выключает капли, а не оставляет
        // минимальный набор из 20 статичных капель и 8 стекающих.
        val amount = rain.dropAmount.coerceIn(0f, 1f)
        asymmetry = rain.dropAsymmetry.coerceIn(0f, 1f)
        val targetStatics = if (amount <= 0.001f) 0 else
            (areaDp / 2200f * (0.15f + amount * 1.6f) * qualityFactor)
                .toInt().coerceIn(1, 520)
        val maxSliders = if (amount <= 0.001f) 0 else
            (40 * amount * qualityFactor).toInt().coerceAtLeast(1)
        val maxTrails = if (amount <= 0.001f) 0 else
            (120 + 240 * qualityFactor).toInt()
        val maxRadius = 11f * unit

        if (amount <= 0.001f) {
            statics.clear()
            sliders.clear()
            trails.clear()
            filled = true
            spawnAccumulator = 0f
            return
        }

        if (!filled) {
            filled = true
            repeat(targetStatics) { statics += newStatic(unit, true) }
        }

        val dt = (dtIn * rain.speed).coerceIn(0f, 0.08f)
        if (dt <= 0f) return

        // Медленная индивидуальная деформация контура каждой капли.
        for (drop in statics) drop.shapePhase += dt * 0.34f
        for (drop in sliders) drop.shapePhase += dt * 0.48f
        for (drop in trails) drop.shapePhase += dt * 0.26f

        // 1. Конденсат растёт; достигнув порога, капля срывается вниз.
        var i = statics.size - 1
        while (i >= 0) {
            val s = statics[i]
            if (s.r < s.threshold) {
                s.r += s.growth * unit * dt * (0.4f + rain.intensity)
            } else if (sliders.size < maxSliders) {
                statics.removeAt(i)
                val d = Drop(s.x, s.y, s.r * 1.05f)
                d.running = true
                d.phaseTimer = 0.3f + random.nextFloat() * 0.8f
                d.phase = random.nextFloat() * 6.283f
                d.shapePhase = random.nextFloat() * 6.2831855f
                sliders += d
            }
            i--
        }

        // 2. Скользящие капли: рывки, сбор конденсата, след.
        i = sliders.size - 1
        while (i >= 0) {
            val d = sliders[i]
            val radiusDp = d.r / density
            val terminal = (28f + 7f * radiusDp) * density

            d.phaseTimer -= dt
            if (d.phaseTimer <= 0f) {
                d.running = !d.running
                if (radiusDp > 7f && random.nextFloat() < 0.7f) d.running = true
                d.phaseTimer = if (d.running) {
                    0.5f + random.nextFloat() * 1.6f
                } else {
                    0.15f + random.nextFloat() * 1.0f
                }
            }

            if (d.running) {
                d.vy += (terminal - d.vy) * min(1f, dt * 2.2f)
            } else {
                d.vy *= max(0f, 1f - dt * 9f)
            }
            d.y += d.vy * dt
            d.phase += dt * 5.5f
            d.x += sin(d.phase) * d.vy * dt * 0.05f

            // Собирает неподвижные капли на своём пути.
            val reach = d.r * 0.9f
            var j = statics.size - 1
            while (j >= 0) {
                val s = statics[j]
                val dx = s.x - d.x
                val dy = s.y - d.y
                val rr = reach + s.r * 0.5f
                if (dx * dx + dy * dy < rr * rr) {
                    d.r = min(maxRadius, sqrt(d.r * d.r + 0.5f * s.r * s.r))
                    statics.removeAt(j)
                }
                j--
            }

            // Оставляет цепочку мелких капель.
            d.trailTimer -= dt
            if (d.trailTimer <= 0f &&
                d.vy > 10f * density &&
                trails.size < maxTrails
            ) {
                d.trailTimer = 0.03f + random.nextFloat() * 0.05f
                val t = Drop(
                    d.x + (random.nextFloat() - 0.5f) * d.r * 0.8f,
                    d.y - d.r * (0.7f + random.nextFloat() * 0.8f),
                    d.r * (0.16f + random.nextFloat() * 0.2f)
                )
                t.alpha = 0.55f + random.nextFloat() * 0.35f
                t.shapePhase = d.shapePhase + (random.nextFloat() - 0.5f) * 0.7f
                trails += t
            }

            if (d.y - d.r > height + 12f * density) sliders.removeAt(i)
            i--
        }

        // 3. Слияние скользящих капель.
        mergeSliders(maxRadius)

        // 4. Следы растворяются.
        i = trails.size - 1
        while (i >= 0) {
            val t = trails[i]
            t.alpha -= dt * 0.4f
            t.r *= (1f - dt * 0.12f)
            if (t.alpha <= 0.03f || t.r < 0.45f * density) trails.removeAt(i)
            i--
        }

        // 5. Новые капли конденсата (не больше трёх за кадр, без рывков).
        var spawned = 0
        while (statics.size < targetStatics && spawned < 3) {
            statics += newStatic(unit, false)
            spawned++
        }
        var removed = 0
        while (statics.size > targetStatics * 1.2f && removed < 3) {
            statics.removeAt(0)
            removed++
        }

        // 6. Свежие капли, стекающие сверху.
        spawnAccumulator += dt * (0.15f + 1.2f * rain.intensity) *
            (0.3f + rain.dropAmount)
        while (spawnAccumulator >= 1f) {
            spawnAccumulator -= 1f
            if (sliders.size < maxSliders) {
                val r = (3f + random.nextFloat() * 4f) * unit
                val d = Drop(random.nextFloat() * width, -r, r)
                d.running = true
                d.vy = (28f + 7f * (r / density)) * density * 0.4f
                d.phaseTimer = 0.5f + random.nextFloat() * 1.5f
                d.phase = random.nextFloat() * 6.283f
                d.shapePhase = random.nextFloat() * 6.2831855f
                sliders += d
            }
        }
    }

    private fun newStatic(unit: Float, grown: Boolean): Drop {
        val thresholdDp = 3.5f + random.nextFloat() * 4.5f
        val radiusDp = if (grown) {
            0.9f + random.nextFloat() * (thresholdDp - 0.9f) * 0.9f
        } else {
            0.9f + random.nextFloat() * 1.2f
        }
        val d = Drop(
            random.nextFloat() * width,
            random.nextFloat() * height,
            radiusDp * unit
        )
        d.threshold = thresholdDp * unit
        d.growth = 0.25f + random.nextFloat() * 0.6f
        d.shapePhase = random.nextFloat() * 6.2831855f
        return d
    }

    private fun mergeSliders(maxRadius: Float) {
        var i = 0
        while (i < sliders.size) {
            var merged = false
            var j = i + 1
            while (j < sliders.size) {
                val a = sliders[i]
                val b = sliders[j]
                val dx = a.x - b.x
                val dy = a.y - b.y
                val rr = (a.r + b.r) * 0.72f
                if (dx * dx + dy * dy < rr * rr) {
                    val areaA = a.r * a.r
                    val areaB = b.r * b.r
                    val total = areaA + areaB
                    a.x = (a.x * areaA + b.x * areaB) / total
                    a.y = (a.y * areaA + b.y * areaB) / total
                    a.r = min(maxRadius, sqrt(total))
                    a.vy = max(a.vy, b.vy)
                    a.running = true
                    sliders.removeAt(j)
                    merged = true
                    break
                }
                j++
            }
            if (!merged) i++
        }
    }

    /** Рисует карту высот в ALPHA_8 битмапу. scale: пикселей экрана на пиксель карты. */
    fun paint(canvas: Canvas, scale: Int) {
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val inv = 1f / scale

        for (s in statics) {
            bump(canvas, s.x * inv, s.y * inv, s.r * inv, 0.92f, amplitude(s.r), s.shapePhase)
        }
        for (t in trails) {
            bump(canvas, t.x * inv, t.y * inv, t.r * inv, 1.12f, amplitude(t.r) * t.alpha, t.shapePhase)
        }
        for (d in sliders) {
            val speedLimit = (28f + 7f * (d.r / density)) * density
            val speed = (d.vy / speedLimit.coerceAtLeast(1f)).coerceIn(0f, 1f)
            val x = d.x * inv
            val y = d.y * inv
            val radius = d.r * inv
            drawRunoffTail(canvas, x, y, radius, speed, amplitude(d.r) * 0.42f)
            val verticalStretch = 1.42f + speed * 1.05f
            bump(canvas, x, y, radius, verticalStretch, amplitude(d.r), d.shapePhase)
        }
    }

    /**
     * Полупрозрачная вытянутая дорожка за движущейся каплей.
     * Она сужается кверху и становится длиннее при ускорении.
     */
    private fun drawRunoffTail(
        canvas: Canvas,
        x: Float,
        y: Float,
        r: Float,
        speed: Float,
        amount: Float
    ) {
        if (r < 0.35f || amount <= 0f || speed < 0.08f) return

        val length = (1.1f + speed * 2.8f)
        val halfWidth = 0.22f + speed * 0.10f
        tailPath.reset()
        tailPath.moveTo(-halfWidth * 0.25f, -0.45f)
        tailPath.cubicTo(
            -halfWidth, -length * 0.35f,
            -halfWidth * 0.75f, -length * 0.78f,
            0f, -length
        )
        tailPath.cubicTo(
            halfWidth * 0.75f, -length * 0.78f,
            halfWidth, -length * 0.35f,
            halfWidth * 0.25f, -0.45f
        )
        tailPath.close()

        canvas.save()
        canvas.translate(x, y)
        canvas.scale(r, r)
        tailPaint.alpha = (amount * 255f).toInt().coerceIn(0, 110)
        canvas.drawPath(tailPath, tailPaint)
        canvas.restore()
    }

    private fun amplitude(radiusPx: Float): Float {
        return (0.35f + radiusPx / (9f * density)).coerceAtMost(1f)
    }

    /**
     * Органический контур линзы: мягкие волны разной частоты дают
     * асимметрию без острых углов. Фаза медленно меняется со временем.
     */
    private fun bump(
        canvas: Canvas,
        x: Float,
        y: Float,
        r: Float,
        stretch: Float,
        amount: Float,
        phase: Float
    ) {
        if (r < 0.3f || amount <= 0f) return

        val segments = 32
        val strength = asymmetry
        val points = ArrayList<Pair<Float, Float>>(segments)
        for (i in 0 until segments) {
            val angle = (i.toFloat() / segments) * 6.2831855f
            val wave = 1f +
                kotlin.math.sin(angle * 3f + phase) * (0.008f + strength * 0.075f) +
                kotlin.math.sin(angle * 5f - phase * 1.31f) * (0.004f + strength * 0.045f) +
                kotlin.math.cos(angle * 2f + phase * 0.73f) * (0.003f + strength * 0.032f)
            val px = kotlin.math.cos(angle) * wave
            val py = kotlin.math.sin(angle) * wave * stretch
            points += px to py
        }

        dropPath.reset()
        for (i in 0 until segments) {
            val a = points[i]
            val b = points[(i + 1) % segments]
            val midX = (a.first + b.first) * 0.5f
            val midY = (a.second + b.second) * 0.5f
            if (i == 0) dropPath.moveTo(midX, midY)
            dropPath.quadTo(a.first, a.second, midX, midY)
        }
        dropPath.close()

        canvas.save()
        canvas.translate(x, y)
        canvas.scale(r, r)
        bumpPaint.alpha = (amount * 255f).toInt().coerceIn(0, 255)
        canvas.drawPath(dropPath, bumpPaint)
        canvas.restore()
    }
}
