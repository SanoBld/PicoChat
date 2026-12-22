package com.picochat.app.core

data class SupportedLocale(
    val code: String,
    val flag: String,
    val nativeName: String,
    val englishName: String,
)

/** Display order = order in every language picker. */
val SupportedLocales: List<SupportedLocale> = listOf(
    SupportedLocale("fr", "🇫🇷", "Français", "French"),
    SupportedLocale("en", "🇬🇧", "English", "English"),
    SupportedLocale("es", "🇪🇸", "Español", "Spanish"),
    SupportedLocale("de", "🇩🇪", "Deutsch", "German"),
)

/** Falls back to English when the code is unknown (for example an old backup). */
fun supportedLocaleFor(code: String): SupportedLocale =
    SupportedLocales.firstOrNull { it.code == code } ?: SupportedLocales.first { it.code == AppConstants.DEFAULT_LOCALE }
