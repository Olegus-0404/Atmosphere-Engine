package com.atmosphere.engine.core

import android.content.Context
import android.content.pm.PackageManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build

enum class GpuFamily(val label: String) {
    ADRENO("Qualcomm Adreno"),
    MALI("ARM Mali / Immortalis"),
    OTHER("Другой")
}

data class GpuInfo(
    val renderer: String,
    val vendor: String,
    val glVersion: String,
    val family: GpuFamily,
    val adrenoModel: Int?,
    val vulkanVersion: String?,
    val vulkanLevel: Int?,
    val soc: String,
    val androidSdk: Int,
    val abis: List<String>,
    val is64Bit: Boolean
) {

    fun driverNote(): String {
        return when (family) {
            GpuFamily.ADRENO -> {
                val model = adrenoModel
                when {
                    model == null ->
                        "Модель Adreno не распознана. Совместимость с Turnip " +
                            "неизвестна."
                    model in 600..799 && is64Bit ->
                        "Adreno $model относится к 6xx/7xx: для неё существует " +
                            "драйвер Turnip. Подгрузка возможна только внутри " +
                            "процесса приложения, без замены системного " +
                            "драйвера. Для этого нужна нативная часть, она " +
                            "будет добавлена отдельным шагом."
                    model >= 800 && is64Bit ->
                        "Adreno $model: поддержка Turnip для этой серии " +
                            "ограничена. Работает системный драйвер."
                    else ->
                        "Для Adreno $model Turnip не подходит. Работает " +
                            "системный драйвер."
                }
            }

            GpuFamily.MALI ->
                "На Mali загрузка собственных драйверов обычному приложению " +
                    "недоступна: рабочего аналога Turnip для неё нет. " +
                    "Используется системный драйвер. Определение GPU и " +
                    "проверка Vulkan для будущего backend сохранены."

            GpuFamily.OTHER ->
                "GPU не относится к Adreno и Mali. Используется системный " +
                    "драйвер."
        }
    }

    fun report(): String {
        val vulkan = when {
            vulkanVersion != null && vulkanLevel != null ->
                "$vulkanVersion (уровень $vulkanLevel)"
            vulkanVersion != null -> vulkanVersion
            else -> "не заявлен системой"
        }

        return buildString {
            appendLine("GPU: $renderer")
            appendLine("Производитель: $vendor")
            appendLine("Семейство: ${family.label}" +
                (adrenoModel?.let { " $it" } ?: ""))
            appendLine("OpenGL ES: $glVersion")
            appendLine("Vulkan: $vulkan")
            appendLine("SoC: $soc")
            appendLine("Android: API $androidSdk")
            appendLine("ABI: ${abis.joinToString(", ")}")
            appendLine()
            append(driverNote())
        }
    }
}

object GpuProbe {

    /** Вызывать из фонового потока. */
    fun probe(context: Context): GpuInfo {
        var renderer = "не определён"
        var vendor = "не определён"
        var glVersion = "не определена"

        try {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            if (display != EGL14.EGL_NO_DISPLAY &&
                EGL14.eglInitialize(display, version, 0, version, 1)
            ) {
                val configAttribs = intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_NONE
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val count = IntArray(1)
                EGL14.eglChooseConfig(
                    display, configAttribs, 0, configs, 0, 1, count, 0
                )

                val config = configs[0]
                if (config != null && count[0] > 0) {
                    val contextAttribs = intArrayOf(
                        EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                        EGL14.EGL_NONE
                    )
                    val eglContext = EGL14.eglCreateContext(
                        display, config, EGL14.EGL_NO_CONTEXT,
                        contextAttribs, 0
                    )
                    val surfaceAttribs = intArrayOf(
                        EGL14.EGL_WIDTH, 1,
                        EGL14.EGL_HEIGHT, 1,
                        EGL14.EGL_NONE
                    )
                    val surface = EGL14.eglCreatePbufferSurface(
                        display, config, surfaceAttribs, 0
                    )

                    if (EGL14.eglMakeCurrent(display, surface, surface, eglContext)) {
                        renderer = GLES20.glGetString(GLES20.GL_RENDERER) ?: renderer
                        vendor = GLES20.glGetString(GLES20.GL_VENDOR) ?: vendor
                        glVersion = GLES20.glGetString(GLES20.GL_VERSION) ?: glVersion
                    }

                    EGL14.eglMakeCurrent(
                        display,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT
                    )
                    EGL14.eglDestroySurface(display, surface)
                    EGL14.eglDestroyContext(display, eglContext)
                }
                // eglTerminate намеренно не вызывается: дисплей общий
                // для всего процесса.
            }
        } catch (e: Exception) {
            // Оставляем значения «не определён».
        }

        val lower = renderer.lowercase()
        val family = when {
            "adreno" in lower -> GpuFamily.ADRENO
            "mali" in lower || "immortalis" in lower -> GpuFamily.MALI
            else -> GpuFamily.OTHER
        }

        val adrenoModel = if (family == GpuFamily.ADRENO) {
            Regex("\\d{3}").find(renderer)?.value?.toIntOrNull()
        } else {
            null
        }

        var vulkanVersion: String? = null
        var vulkanLevel: Int? = null
        try {
            val features = context.packageManager.systemAvailableFeatures
            for (feature in features) {
                when (feature.name) {
                    PackageManager.FEATURE_VULKAN_HARDWARE_VERSION -> {
                        val v = feature.version
                        vulkanVersion =
                            "${v shr 22}.${(v shr 12) and 0x3ff}.${v and 0xfff}"
                    }

                    PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL ->
                        vulkanLevel = feature.version
                }
            }
        } catch (e: Exception) {
            // Vulkan не заявлен.
        }

        val soc = if (Build.VERSION.SDK_INT >= 31) {
            "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}"
        } else {
            Build.HARDWARE
        }

        return GpuInfo(
            renderer = renderer,
            vendor = vendor,
            glVersion = glVersion,
            family = family,
            adrenoModel = adrenoModel,
            vulkanVersion = vulkanVersion,
            vulkanLevel = vulkanLevel,
            soc = soc,
            androidSdk = Build.VERSION.SDK_INT,
            abis = Build.SUPPORTED_ABIS.toList(),
            is64Bit = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
        )
    }
}
