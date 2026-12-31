package com.atmosphere.engine.gl

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import com.atmosphere.engine.core.RainQuality
import com.atmosphere.engine.core.RainStyle
import com.atmosphere.engine.core.RainRenderMode
import com.atmosphere.engine.core.RainSpawnMode
import com.atmosphere.engine.core.RainConfig
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Симуляция капель на стекле (CPU) и отрисовка карты высот.
 *
 * Капли ведут себя как настоящие: мелкий конденсат растёт, при достижении
 * порога капля срывается и скользит вниз рывками, собирает конденсат на
 * пути, оставляет цепочку мелких капель и сливается с другими.
 *
 * Форма каждой капли уникальна и неидеальна: у неё свои пропорции, наклон,
 * перекос и одна-две боковые «дольки». Форма медленно дышит, при срыве и
 * слиянии капля коротко деформируется, стекающая капля вытягивается в
 * каплевидную форму с хвостиком. Капли плавно появляются и растворяются.
 * Все размеры заданы в dp.
 */
class RainSimulation(private val density: Float) {

    private class Drop(var x: Float, var y: Float, var r: Float) {
        var vx = 0f
        var vy = 0f
        var alpha = 1f
        var age = 0f
        var fadeIn = 0.8f
        var fadeRate = 0f
        var phase = 0f
        var threshold = 0f
        var growth = 0f
        var running = true
        var phaseTimer = 0f
        var trailTimer = 0f
        var trailDrain = 1f

        // Индивидуальная форма.
        var aspect = 1f
        var angle = 0f
        var skew = 0f
        var drift = 0f
        var driftPhase = 0f
        var lobeAngle = 0f
        var lobeDist = 0.5f
        var lobeScale = 0.5f
        var lobe2Angle = 0f
        var lobe2Scale = 0.3f

        // Кратковременная деформация (срыв, слияние).
        var deform = 0f
        var deformPhase = 0f
    }

    private class WetTrail(
        var x: Float,
        var y: Float,
        var width: Float,
        var length: Float,
        var angle: Float,
        var skew: Float
    ) {
        var age = 0f
        var alpha = 0.78f
        var lifeTime = 12f
    }

    private val random = Random(System.nanoTime())
    private val statics = ArrayList<Drop>()
    private val sliders = ArrayList<Drop>()
    private val trails = ArrayList<Drop>()
    private val wetTrails = ArrayList<WetTrail>()
    private val fading = ArrayList<Drop>()

    private var width = 0
    private var height = 0
    private var filled = false
    private var spawnAccumulator = 0f
    private var shapeIrregularity = 0.7f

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
        wetTrails.clear()
        fading.clear()
        filled = false
        spawnAccumulator = 0f
    }

    // ------------------------------------------------------------------
    // Форма
    // ------------------------------------------------------------------

    private fun randomizeShape(d: Drop) {
        val irregular = 0.25f + shapeIrregularity * 1.35f
        var a = 1f + (random.nextFloat() - 0.5f) * 0.72f * irregular
        if (abs(a - 1f) < 0.10f * irregular) {
            a += if (a < 1f) -0.13f * irregular else 0.13f * irregular
        }
        d.aspect = a.coerceIn(0.55f, 1.55f)
        d.angle = random.nextFloat() * 3.1416f
        d.skew = (random.nextFloat() - 0.5f) * 0.95f * irregular
        d.drift = (random.nextFloat() - 0.5f) * 0.3f
        d.driftPhase = random.nextFloat() * 6.283f
        d.lobeAngle = random.nextFloat() * 6.283f
        d.lobeDist = 0.35f + random.nextFloat() * 0.4f
        d.lobeScale = 0.35f + random.nextFloat() * 0.32f
        d.lobe2Angle = d.lobeAngle + 1.8f + random.nextFloat() * 2.0f
        d.lobe2Scale = 0.22f + random.nextFloat() * 0.22f
    }

    private fun copyShape(from: Drop, to: Drop) {
        to.aspect = from.aspect
        to.angle = from.angle
        to.skew = from.skew
        to.drift = from.drift
        to.driftPhase = from.driftPhase
        to.lobeAngle = from.lobeAngle
        to.lobeDist = from.lobeDist
        to.lobeScale = from.lobeScale
        to.lobe2Angle = from.lobe2Angle
        to.lobe2Scale = from.lobe2Scale
        to.age = from.age
    }

    /** Медленное «дыхание» формы и затухание деформации. */
    private fun tick(d: Drop, dt: Float) {
        d.age += dt
        d.driftPhase += dt * 1.1f
        d.angle += d.drift * dt
        d.deform *= max(0f, 1f - dt * 3.2f)
        d.deformPhase += dt * 16f
    }

    // ------------------------------------------------------------------
    // Симуляция
    // ------------------------------------------------------------------

    fun update(
        dtIn: Float, rain: RainConfig, quality: RainQuality,
        gravityX: Float = 0f, gravityY: Float = 1f,
        shake: Float = 0f, gravityZ: Float = 0f
    ) {
        if (width <= 0 || height <= 0) return

        shapeIrregularity = rain.irregularity.coerceIn(0f, 1f)
        var gx = gravityX.coerceIn(-1f, 1f)
        var gy = gravityY.coerceIn(-1f, 1f)
        val gl = sqrt(gx * gx + gy * gy)
        if (gl < 0.12f) { gx = 0f; gy = 1f }
        else { gx /= gl; gy /= gl }
        val unit = density * rain.dropSize
        val qualityFactor = when (quality) {
            RainQuality.LOW -> 0.45f
            RainQuality.MEDIUM -> 0.65f
            RainQuality.HIGH -> 0.85f
            RainQuality.MAXIMUM -> 1f
        }
        val areaDp = (width / density) * (height / density)
        val targetStatics =
            if (rain.spawnMode == RainSpawnMode.FALLING) 0
            else (areaDp / 2200f * (0.15f + rain.dropAmount * 1.6f) * qualityFactor)
                .toInt().coerceIn(20, 520)
        val maxSliders = (8 + 40 * rain.dropAmount * qualityFactor).toInt()
        val maxTrails = (180 + 360 * qualityFactor).toInt()
        val maxRadius = 11f * unit

        if (!filled) {
            filled = true
            repeat(targetStatics) { statics += newStatic(unit, true) }
        }

        val dt = (dtIn * rain.speed).coerceIn(0f, 0.08f)
        if (dt <= 0f) return

        // 1. Конденсат растёт; достигнув порога, капля срывается вниз.
        var i = statics.size - 1
        while (i >= 0) {
            val s = statics[i]
            tick(s, dt)
            if (s.r < s.threshold) {
                s.r += s.growth * unit * dt * (0.4f + rain.intensity)
            } else if (sliders.size < maxSliders) {
                statics.removeAt(i)
                val d = Drop(s.x, s.y, s.r * 1.05f)
                copyShape(s, d)
                d.running = true
                d.phaseTimer = 0.3f + random.nextFloat() * 0.8f
                d.phase = random.nextFloat() * 6.283f
                // Срыв: капля коротко «вздрагивает».
                d.deform = 0.3f
                d.deformPhase = 0f
                sliders += d
            }
            i--
        }

        // 2. Скользящие капли: рывки, сбор конденсата, след.
        i = sliders.size - 1
        while (i >= 0) {
            val d = sliders[i]
            tick(d, dt)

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

            if (shake > 0.2f) {
                d.vx += (random.nextFloat() - 0.5f) * terminal * shake * 1.8f
                d.vy += (random.nextFloat() - 0.5f) * terminal * shake * 1.2f
                d.vy += terminal * gravityZ.coerceIn(-1f, 1f) * shake * 0.35f
                d.deform = max(d.deform, 0.18f)
            }
            if (d.running) {
                d.vx += (terminal * gx - d.vx) * min(1f, dt * 2.2f)
                d.vy += (terminal * gy - d.vy) * min(1f, dt * 2.2f)
            } else {
                d.vx *= max(0f, 1f - dt * 9f)
                d.vy *= max(0f, 1f - dt * 9f)
            }
            d.x += d.vx * dt + sin(d.phase) * abs(d.vy) * dt * 0.05f
            d.y += d.vy * dt
            d.phase += dt * 5.5f

            val movementFraction = (sqrt(d.vx*d.vx + d.vy*d.vy) / terminal).coerceIn(0f, 1f)
            d.trailDrain = max(
                0.78f,
                d.trailDrain - dt * 0.028f * movementFraction
            )

            // Собирает неподвижные капли на своём пути: они плавно впитываются.
            val reach = d.r * 0.9f
            var j = statics.size - 1
            while (j >= 0) {
                val s = statics[j]
                val dx = s.x - d.x
                val dy = s.y - d.y
                val rr = reach + s.r * 0.5f
                if (dx * dx + dy * dy < rr * rr) {
                    d.r = min(maxRadius, sqrt(d.r * d.r + 0.5f * s.r * s.r))
                    d.deform = min(0.35f, d.deform + 0.1f)
                    statics.removeAt(j)
                    s.fadeRate = 7f
                    fading += s
                }
                j--
            }

            // Непрерывная влажная дорожка за движущейся каплей.
            d.trailTimer -= dt
            if (d.trailTimer <= 0f &&
                sqrt(d.vx*d.vx + d.vy*d.vy) > 10f * density &&
                wetTrails.size < maxTrails
            ) {
                d.trailTimer = 0.018f + random.nextFloat() * 0.018f
                val lean = sin(d.phase) * 0.13f
                val speed = sqrt(d.vx * d.vx + d.vy * d.vy)
                val speedRatio = (speed / terminal).coerceIn(0f, 1f)
                wetTrails += WetTrail(
                    x = d.x - (d.vx / terminal) * d.r * 0.10f +
                        (random.nextFloat() - 0.5f) * d.r * 0.10f,
                    y = d.y - (d.vy / terminal) * d.r * (0.75f + random.nextFloat() * 0.25f),
                    width = max(d.r * (0.11f + speedRatio * 0.055f + random.nextFloat() * 0.035f), density * 0.4f),
                    length = d.r * (1.0f + speedRatio * 0.65f + random.nextFloat() * 0.35f),
                    angle = kotlin.math.atan2(-d.vx, d.vy) + lean,
                    skew = d.skew * 0.45f
                ).also {
                    it.lifeTime = 8f + random.nextFloat() * 10f
                    it.alpha = 0.62f + random.nextFloat() * 0.20f
                }
            }

            if (d.x < -d.r*4f || d.x > width+d.r*4f ||
                d.y < -d.r*4f || d.y > height+d.r*4f) sliders.removeAt(i)
            i--
        }

        // 3. Слияние скользящих капель.
        mergeSliders(maxRadius)

        // 4. Влажные дорожки постепенно распадаются на отдельные капли.
        i = wetTrails.size - 1
        while (i >= 0) {
            val w = wetTrails[i]
            w.age += dt

            if (w.age >= w.lifeTime) {
                val count = 2 + random.nextInt(3)
                repeat(count) { index ->
                    if (trails.size < maxTrails * 2) {
                        val offset = (index.toFloat() / (count - 1).coerceAtLeast(1)) - 0.5f
                        val bead = Drop(
                            w.x + (random.nextFloat() - 0.5f) * w.width * 2.4f,
                            w.y + offset * w.length * 1.4f,
                            max(density * 0.55f, w.width * (1.0f + random.nextFloat()))
                        )
                        randomizeShape(bead)
                        bead.alpha = 0.65f + random.nextFloat() * 0.25f
                        bead.fadeIn = 0.05f
                        trails += bead
                    }
                }
                wetTrails.removeAt(i)
            }
            i--
        }

        // Старые маленькие капли постепенно растворяются.
        i = trails.size - 1
        while (i >= 0) {
            val t = trails[i]
            tick(t, dt)
            t.alpha -= dt * 0.4f
            t.r *= (1f - dt * 0.12f)
            if (t.alpha <= 0.03f || t.r < 0.45f * density) trails.removeAt(i)
            i--
        }

        // 5. Исчезающие капли тают, а не пропадают мгновенно.
        i = fading.size - 1
        while (i >= 0) {
            val f = fading[i]
            tick(f, dt)
            f.alpha -= dt * f.fadeRate
            if (f.alpha <= 0.02f) fading.removeAt(i)
            i--
        }

        // 6. Новые капли конденсата появляются плавно (не больше трёх за кадр).
        var spawned = 0
        while (statics.size < targetStatics && spawned < 3) {
            statics += newStatic(unit, false)
            spawned++
        }
        var culled = 0
        while (statics.size > targetStatics * 1.2f && culled < 3) {
            val old = statics.removeAt(0)
            old.fadeRate = 1.2f
            fading += old
            culled++
        }

        // 7. Свежие капли, стекающие сверху.
        if (rain.spawnMode != RainSpawnMode.AUTO) {
            spawnAccumulator += dt * (0.15f + 1.2f * rain.intensity) *
                (0.3f + rain.dropAmount)
            while (spawnAccumulator >= 1f) {
                spawnAccumulator -= 1f
                if (sliders.size < maxSliders) {
                    val r = (3f + random.nextFloat() * 4f) * unit
                    val d = Drop(random.nextFloat() * width, -r * 2f, r)
                    randomizeShape(d)
                    d.age = 10f
                    d.running = true
                    val initialSpeed = (28f + 7f * (r / density)) * density * 0.4f
                    d.vx = initialSpeed * gx
                    d.vy = initialSpeed * gy
                    d.phaseTimer = 0.5f + random.nextFloat() * 1.5f
                    d.phase = random.nextFloat() * 6.283f
                    sliders += d
                }
            }
        } else {
            spawnAccumulator = 0f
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
        d.fadeIn = 0.9f
        d.age = if (grown) 10f else 0f
        randomizeShape(d)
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
                    a.vx = (a.vx + b.vx) * 0.5f
                    a.vy = max(a.vy, b.vy)
                    a.running = true
                    // Слияние: капля заметно вздрагивает и перенимает
                    // боковую дольку второй капли.
                    a.deform = 0.4f
                    a.deformPhase = 0f
                    a.lobeAngle = b.lobeAngle
                    a.lobeScale = max(a.lobeScale, b.lobeScale)
                    sliders.removeAt(j)
                    merged = true
                    break
                }
                j++
            }
            if (!merged) i++
        }
    }

    // ------------------------------------------------------------------
    // Карта высот
    // ------------------------------------------------------------------

    /** Рисует карту высот в ALPHA_8 битмапу. scale: пикселей экрана на пиксель карты. */
    fun paint(canvas: Canvas, scale: Int, quality: RainQuality, style: RainStyle, renderMode: RainRenderMode) {
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val inv = 1f / scale
        val detail = when (quality) {
            RainQuality.LOW -> 0
            RainQuality.MEDIUM -> 1
            RainQuality.HIGH -> 2
            RainQuality.MAXIMUM -> 3
        }

        for (s in statics) drawDrop(canvas, s, inv, detail, false, style, renderMode)
        for (f in fading) drawDrop(canvas, f, inv, detail, false, style, renderMode)
        for (w in wetTrails) drawWetTrail(canvas, w, inv)
        for (t in trails) drawDrop(canvas, t, inv, 0, false, style, renderMode)
        for (d in sliders) drawDrop(canvas, d, inv, detail, true, style, renderMode)
    }

    private fun drawWetTrail(canvas: Canvas, w: WetTrail, inv: Float) {
        val remaining = (1f - w.age / w.lifeTime).coerceIn(0f, 1f)
        val fade = remaining * remaining * w.alpha
        if (fade <= 0.01f) return

        val x = w.x * inv
        val y = w.y * inv
        val rx = w.width * inv
        val ry = w.length * inv

        // Центральная влажная дорожка и неровные края.
        blob(canvas, x, y, rx, ry, w.angle, w.skew, fade * 0.62f)
        blob(
            canvas, x - rx * 0.48f, y - ry * 0.28f,
            rx * 0.58f, ry * 0.30f,
            w.angle - 0.08f, w.skew * 0.7f, fade * 0.32f
        )
        blob(
            canvas, x + rx * 0.42f, y + ry * 0.31f,
            rx * 0.52f, ry * 0.26f,
            w.angle + 0.07f, -w.skew * 0.7f, fade * 0.30f
        )
    }

    private fun amplitude(radiusPx: Float): Float {
        return (0.35f + radiusPx / (9f * density)).coerceAtMost(1f)
    }

    private fun ramp(d: Drop): Float {
        val t = (d.age / d.fadeIn).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun drawDrop(
        canvas: Canvas,
        d: Drop,
        inv: Float,
        detail: Int,
        slider: Boolean,
        style: RainStyle,
        renderMode: RainRenderMode
    ) {
        val detailed = renderMode == RainRenderMode.DETAILED
        val fade = ramp(d) * d.alpha
        if (fade <= 0.01f) return

        val r = d.r * inv
        if (r < 0.3f) return

        val amount = amplitude(d.r) * fade
        val cx = d.x * inv
        val cy = d.y * inv

        // Площадь сохраняется, пропорции слегка «дышат».
        val breathe = 1f + (if (detailed) 0.008f else 0.05f) * sin(d.driftPhase * 1.7f)
        var aspect = (d.aspect * breathe).coerceIn(0.6f, 1.6f)
        if (detailed) aspect = 1f + (aspect - 1f) * 0.10f
        if (slider) aspect = 1f + (aspect - 1f) * if (detailed) 0.06f else 0.28f
        var rx = r * sqrt(aspect)
        var ry = r / sqrt(aspect)

        // Кратковременная деформация при срыве и слиянии.
        val squash = d.deform * sin(d.deformPhase) *
            (if (slider) 0.32f else 1f) * (if (detailed) 0.32f else 1f)
        rx *= 1f - 0.5f * squash
        ry *= 1f + squash

        var angle = d.angle
        var skew = d.skew
        var speedFraction = 0f

        if (slider) {
            val terminal = (28f + 7f * (d.r / density)) * density
            speedFraction = (sqrt(d.vx * d.vx + d.vy * d.vy) / terminal)
                .coerceIn(0f, 1f)

            // Деформация вдоль направления движения.
            val stretch = 1f + (if (detailed) 0.42f else 0.30f) * speedFraction
            ry *= stretch
            rx /= sqrt(stretch)
            val velocityAngle = kotlin.math.atan2(-d.vx, d.vy)
            val lean = sin(d.phase) * 0.045f * speedFraction
            angle = velocityAngle + lean + d.angle * (1f - speedFraction) * 0.08f
            skew = d.skew * 0.20f * (1f - speedFraction) + lean * 0.30f
        } else if (d.threshold > 0f) {
            // Крупная неподвижная капля слегка оседает под своим весом.
            val sag = (d.r / d.threshold).coerceIn(0f, 1f)
            ry *= 1f + 0.22f * sag * sag
        }

        val drainScale = sqrt(d.trailDrain)
        rx *= drainScale
        ry *= drainScale

        if (style == RainStyle.CLASSIC) {
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(angle * 57.29578f)
            bumpPaint.alpha = (amount * 255f).toInt().coerceIn(0, 255)
            canvas.drawOval(-rx, -ry, rx, ry, bumpPaint)
            canvas.restore()
        } else {
            if (slider && speedFraction > 0.12f) {
                val tailStrength = speedFraction.coerceIn(0f, 1f)
                blob(
                    canvas,
                    cx + kotlin.math.sin(angle) * ry * 0.66f,
                    cy - kotlin.math.cos(angle) * ry * 0.66f,
                    rx * (0.30f + tailStrength * 0.12f),
                    ry * (0.42f + tailStrength * 0.48f),
                    angle, skew * 0.65f,
                    amount * (0.48f + tailStrength * 0.22f),
                    if (detailed) 0.30f else 0.42f
                )
            }
            blob(
                canvas, cx, cy, rx, ry, angle, skew, amount,
                if (detailed) (0.10f + shapeIrregularity * 0.55f)
                else if (slider) 0.42f else 1f
            )
        }

        // Боковые дольки используются только в современном стиле.
        if (!detailed && style == RainStyle.MODERN && r >= 0.8f && !slider) {
            val lobeFactor = 1f - 0.35f * speedFraction
            val a1 = d.lobeAngle + d.driftPhase * 0.15f
            val s1 = d.lobeScale * r
            blob(
                canvas,
                cx + cos(a1) * d.lobeDist * r * lobeFactor,
                cy + sin(a1) * d.lobeDist * r * lobeFactor,
                s1 * sqrt(1f / aspect),
                s1 * sqrt(aspect),
                d.lobeAngle,
                -skew,
                amount * 0.8f
            )

            if (detail >= 2) {
                val a2 = d.lobe2Angle - d.driftPhase * 0.1f
                val s2 = d.lobe2Scale * r
                blob(
                    canvas,
                    cx + cos(a2) * d.lobeDist * 0.9f * r * lobeFactor,
                    cy + sin(a2) * d.lobeDist * 0.9f * r * lobeFactor,
                    s2,
                    s2 * 1.15f,
                    d.lobe2Angle,
                    skew,
                    amount * 0.7f
                )
            }
        }


    }

    private fun blob(
        canvas: Canvas,
        x: Float,
        y: Float,
        rx: Float,
        ry: Float,
        angleRad: Float,
        skew: Float,
        amount: Float,
        irregularityScale: Float = 1f
    ) {
        if (rx < 0.25f || ry < 0.25f || amount <= 0.01f) return

        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angleRad * 57.29578f)
        canvas.skew(skew, 0f)
        canvas.scale(rx, ry)

        bumpPaint.alpha = (amount * 255f).toInt().coerceIn(0, 255)

        val phase = x * 0.013f + y * 0.009f +
            angleRad * 1.7f + skew * 2.3f

        val path = Path()
        val segments = 64
        // Усиленный рельеф: ползунок заметно меняет силу неровностей.
        val irregularity = (0.45f + shapeIrregularity * 1.85f) * irregularityScale

        for (i in 0 until segments) {
            val a = (i.toFloat() / segments) * 6.2831853f

            val wave =
                1f + irregularity * (
                    0.19f * sin(a * 3f + phase) +
                    0.11f * sin(a * 5f - phase * 1.7f) +
                    0.07f * cos(a * 2f + phase * 0.7f) +
                    0.045f * sin(a * 7f + phase * 2.1f)
                )

            val px = cos(a) * wave
            val py = sin(a) * wave

            if (i == 0) path.moveTo(px, py)
            else path.lineTo(px, py)
        }

        path.close()
        canvas.drawPath(path, bumpPaint)
        canvas.restore()
    }
}
