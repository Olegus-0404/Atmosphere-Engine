package com.atmosphere.engine.core

import android.content.Context
import android.content.pm.PackageManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import com.atmosphere.engine.R

enum class GpuFamily(val labelRes: Int) {
    ADRENO(R.string.family_adreno),
    MALI(R.string.family_mali),
    OTHER(R.string.family_other)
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

    fun driverNote(context: Context): String {
        return when (family) {
            GpuFamily.ADRENO -> {
                val model = adrenoModel
                when {
                    model == null ->
                        context.getString(R.string.note_adreno_unknown)
                    model in 600..799 && is64Bit ->
                        context.getString(R.string.note_adreno_supported, model)
                    model >= 800 && is64Bit ->
                        context.getString(R.string.note_adreno_limited, model)
                    else ->
                        context.getString(R.string.note_adreno_unsupported, model)
                }
            }

            GpuFamily.MALI -> context.getString(R.string.note_mali)
            GpuFamily.OTHER -> context.getString(R.string.note_other)
        }
    }

    fun report(context: Context): String {
        val vulkan = when {
            vulkanVersion != null && vulkanLevel != null ->
                context.getString(
                    R.string.vulkan_with_level,
                    vulkanVersion,
                    vulkanLevel
                )
            vulkanVersion != null -> vulkanVersion
            else -> context.getString(R.string.vulkan_not_declared)
        }

        val familyText = context.getString(family.labelRes) +
            (adrenoModel?.let { " $it" } ?: "")

        return buildString {
            appendLine(context.getString(R.string.gpu_line_gpu, renderer))
            appendLine(context.getString(R.string.gpu_line_vendor, vendor))
            appendLine(context.getString(R.string.gpu_line_family, familyText))
            appendLine(context.getString(R.string.gpu_line_gles, glVersion))
            appendLine(context.getString(R.string.gpu_line_vulkan, vulkan))
            appendLine(context.getString(R.string.gpu_line_soc, soc))
            appendLine(context.getString(R.string.gpu_line_android, androidSdk))
            appendLine(
                context.getString(
                    R.string.gpu_line_abi,
                    abis.joinToString(", ")
                )
            )
            appendLine()
            append(driverNote(context))
        }
    }
}

object GpuProbe {

    /** Вызывать из фонового потока. */
    fun probe(context: Context): GpuInfo {
        val unknown = context.getString(R.string.value_unknown)
        var renderer = unknown
        var vendor = unknown
        var glVersion = unknown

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
            // Оставляем значения «не определено».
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
