package com.atmosphere.engine.gl

import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.atmosphere.engine.core.Quality

/**
 * Адаптивное качество. Снижает качество эффектов при просадке кадров,
 * нагреве устройства или экономии заряда и плавно возвращает его обратно.
 * Состояние датчиков читается редко (раз в 15 секунд), без постоянного опроса.
 */
class QualityGovernor(context: Context) {

    private val powerManager =
        context.getSystemService(Context.POWER_SERVICE) as PowerManager

    private var penalty = 0
    private var slowFrames = 0
    private var fastFrames = 0
    private var envPenalty = 0
    private var lastEnvCheck = 0L

    fun onFrame(frameMs: Long, intervalMs: Long, nowMs: Long) {
        if (frameMs <= 0L || frameMs > 500L) {
            slowFrames = 0
            fastFrames = 0
        } else if (frameMs > intervalMs * 1.35 + 2) {
            slowFrames++
            fastFrames = 0
        } else {
            fastFrames++
            slowFrames = 0
        }

        if (slowFrames >= 20 && penalty < 2) {
            penalty++
            slowFrames = 0
        }
        if (fastFrames >= 900 && penalty > 0) {
            penalty--
            fastFrames = 0
        }

        if (nowMs - lastEnvCheck > 15_000L) {
            lastEnvCheck = nowMs
            envPenalty = readEnvironmentPenalty()
        }
    }

    private fun readEnvironmentPenalty(): Int {
        var result = 0
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val status = powerManager.currentThermalStatus
                result = when {
                    status >= PowerManager.THERMAL_STATUS_SEVERE -> 2
                    status >= PowerManager.THERMAL_STATUS_MODERATE -> 1
                    else -> 0
                }
            }
            if (powerManager.isPowerSaveMode) result = maxOf(result, 1)
        } catch (e: Exception) {
            // Датчик недоступен: качество не меняем.
        }
        return result
    }

    fun effective(user: Quality, adaptive: Boolean): Quality {
        if (!adaptive) return user
        val level = (user.ordinal - maxOf(penalty, envPenalty)).coerceAtLeast(0)
        return Quality.fromOrdinal(level)
    }
}
