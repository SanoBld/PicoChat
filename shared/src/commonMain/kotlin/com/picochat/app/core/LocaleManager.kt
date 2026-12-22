package com.picochat.app.core

import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.Strings
import com.picochat.app.util.systemLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Holds the app language. The root screen is rebuilt when [code] changes, so
 * every screen reads fresh strings through [L].
 */
object LocaleManager {
    private val _code = MutableStateFlow(AppConstants.DEFAULT_LOCALE)
    val code: StateFlow<String> = _code

    /** Loads the strings of [code] without touching the system. */
    fun init(code: String) {
        val safe = supportedLocaleFor(code).code
        StringTable.load(safe)
        Strings.setLanguage(safe)
        _code.value = safe
    }

    /** Language of the settings, else the one of the system ("" = follow it). */
    fun initFromSettings() {
        // Picked in the system "app languages" screen (Android 13+): it wins over the saved one
        systemChoice()?.let { if (it != Prefs.locale.value) Prefs.locale.set(it) }
        init(Prefs.locale.value.ifEmpty { systemLanguage() })
    }

    /** Switches language everywhere and saves it. [code] "" = follow the system. */
    fun apply(code: String) {
        Prefs.locale.set(code)
        platformApplyLocale(code)
        init(code.ifEmpty { systemLanguage() })
    }

    /** Language chosen in the system "app languages" screen, if it is one we support. */
    fun systemChoice(): String? = platformSystemLocaleChoice()?.takeIf { c -> SupportedLocales.any { it.code == c } }
}
