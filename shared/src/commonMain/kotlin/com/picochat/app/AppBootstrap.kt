package com.picochat.app

import com.picochat.app.core.AppState
import com.picochat.app.core.LocaleManager
import com.picochat.app.data.store.CustomFontStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.SettingsStore
import com.picochat.app.domain.EcoModeController
import com.picochat.app.l10n.Strings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking

/** Loads what the first frame needs (settings, language, font). The root screen calls [start]; later calls do nothing. */
object AppBootstrap {
    private var started = false

    fun start() {
        if (started) return
        started = true
        Prefs.load()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val settings = SettingsStore()
        val state = AppState(settings, scope)
        AppContainer.install(AppContainer(scope, settings, state))
        state.init()
        runBlocking { Strings.load() }
        LocaleManager.initFromSettings()
        CustomFontStore.load(settings)
        EcoModeController.start(scope, settings, state)
    }
}
