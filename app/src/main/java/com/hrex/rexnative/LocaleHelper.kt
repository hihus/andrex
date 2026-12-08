package com.hrex.rexnative

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

object LocaleHelper {
    const val SYSTEM = "system"
    const val CHINESE = "zh"
    const val ENGLISH = "en"

    fun wrap(base: Context, language: String): Context {
        if (language == SYSTEM || language.isBlank()) return base
        val locale = Locale.forLanguageTag(language)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}
