package com.atmosphere.engine.core

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

object LocaleHelper {

    const val SYSTEM = "system"
    const val RU = "ru"
    const val EN = "en"

    /** Оборачивает контекст в выбранный пользователем язык. */
    fun wrap(base: Context): Context {
        val language = SettingsStore(base).loadLanguage()
        if (language == SYSTEM) return base

        val locale = Locale(language)
        Locale.setDefault(locale)

        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}
