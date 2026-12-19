package com.atmosphere.engine.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.atmosphere.engine.R

enum class AppIcon(
    val aliasName: String,
    val titleRes: Int,
    val previewRes: Int,
    val enabledByDefault: Boolean
) {
    DARK("IconDark", R.string.icon_dark, R.drawable.ic_launcher_dark, true),
    LIGHT("IconLight", R.string.icon_light, R.drawable.ic_launcher_light, false),
    GLASS("IconGlass", R.string.icon_glass, R.drawable.ic_launcher_glass, false),
    GRAFFITI("IconGraffiti", R.string.icon_graffiti, R.drawable.ic_launcher_graffiti, false)
}

object IconSwitcher {

    private const val PACKAGE_PREFIX = "com.atmosphere.engine."

    private fun component(context: Context, icon: AppIcon) =
        ComponentName(context.packageName, PACKAGE_PREFIX + icon.aliasName)

    private fun isEnabled(context: Context, icon: AppIcon): Boolean {
        val state = context.packageManager
            .getComponentEnabledSetting(component(context, icon))
        return when (state) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
            else -> icon.enabledByDefault
        }
    }

    fun current(context: Context): AppIcon {
        return AppIcon.values().firstOrNull { isEnabled(context, it) }
            ?: AppIcon.DARK
    }

    /** Возвращает true, если иконка успешно переключена. */
    fun select(context: Context, icon: AppIcon): Boolean {
        return try {
            val pm = context.packageManager

            // Сначала включаем выбранную, потом выключаем остальные,
            // чтобы у приложения всегда была хотя бы одна точка входа.
            pm.setComponentEnabledSetting(
                component(context, icon),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )

            AppIcon.values().filter { it != icon }.forEach {
                pm.setComponentEnabledSetting(
                    component(context, it),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}
