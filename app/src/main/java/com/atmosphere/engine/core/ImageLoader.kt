package com.atmosphere.engine.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Декодирование изображений с уменьшением под размер экрана.
 * Возвращает null, если файл отсутствует, повреждён или не поддерживается.
 */
object ImageLoader {

    fun decodeForSurface(file: File, surfaceW: Int, surfaceH: Int): Bitmap? {
        return decode(file, max(surfaceW, surfaceH), min(surfaceW, surfaceH))
    }

    fun decodePreview(file: File, side: Int): Bitmap? {
        return decode(file, side, side)
    }

    private fun decode(file: File, minLong: Int, minShort: Int): Bitmap? {
        if (!file.isFile || file.length() == 0L) return null

        for (extra in intArrayOf(1, 2, 4)) {
            try {
                return if (Build.VERSION.SDK_INT >= 28) {
                    decodeModern(file, minLong, minShort, extra)
                } else {
                    decodeLegacy(file, minLong, minShort, extra)
                }
            } catch (e: OutOfMemoryError) {
                continue
            } catch (e: Exception) {
                return null
            }
        }
        return null
    }

    private fun sampleSize(
        width: Int,
        height: Int,
        minLong: Int,
        minShort: Int,
        extra: Int
    ): Int {
        val long = max(width, height)
        val short = min(width, height)
        var sample = 1
        if (minLong > 0 && minShort > 0) {
            while (long / (sample * 2) >= minLong &&
                short / (sample * 2) >= minShort
            ) {
                sample *= 2
            }
        }
        return sample * extra
    }

    @RequiresApi(28)
    private fun decodeModern(
        file: File,
        minLong: Int,
        minShort: Int,
        extra: Int
    ): Bitmap {
        val source = ImageDecoder.createSource(file)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val sample = sampleSize(
                info.size.width,
                info.size.height,
                minLong,
                minShort,
                extra
            )
            if (sample > 1) decoder.setTargetSampleSize(sample)
        }
    }

    private fun decodeLegacy(
        file: File,
        minLong: Int,
        minShort: Int,
        extra: Int
    ): Bitmap? {
        val path = file.absolutePath

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(
                bounds.outWidth,
                bounds.outHeight,
                minLong,
                minShort,
                extra
            )
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(path, options) ?: return null

        val orientation = try {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }

        val rotated = Bitmap.createBitmap(
            bitmap,
            0,
            0,
            bitmap.width,
            bitmap.height,
            matrix,
            true
        )
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }
}
