package com.atmosphere.engine.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader

/** Нейтральный фон, пока пользователь не выбрал фото или видео. */
object DefaultBackground {

    fun create(): Bitmap {
        val width = 128
        val height = 256
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply {
            shader = LinearGradient(
                0f,
                0f,
                0f,
                height.toFloat(),
                Color.rgb(24, 28, 40),
                Color.rgb(8, 10, 16),
                Shader.TileMode.CLAMP
            )
        }
        Canvas(bitmap).drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        return bitmap
    }
}
