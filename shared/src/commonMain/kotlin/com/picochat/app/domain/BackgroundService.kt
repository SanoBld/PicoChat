package com.picochat.app.domain

import androidx.compose.runtime.snapshotFlow
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.platform.KeepAlive
import com.picochat.app.platform.PERCENT_NO_BAR
import com.picochat.app.util.platformName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps PicoChat working when it is not in front, only for what the person chose (Settings, Background):
 *  - Android: the foreground service of the downloads also covers the sync and an answer being written.
 *  - Windows, Linux, Mac: the close button hides the window, an icon stays near the clock (see DesktopTray).
 *  - iPhone: iOS suspends apps, so there is nothing to keep alive.
 */
object BackgroundService {
    val desktop: Boolean get() = platformName == "desktop"

    /** Set by the sync: number of connected devices, or null while the sync is not set up. */
    val syncDevices = MutableStateFlow<Int?>(null)

    private val wantSync get() = Prefs.bgSync.value && syncDevices.value != null
    private val wantAnswer get() = Prefs.bgAnswers.value && ChatService.generatingChatId.value != null

    internal fun attach(scope: CoroutineScope) {
        if (!KeepAlive.supported) return
        val prefs = snapshotFlow { Prefs.bgSync.value to Prefs.bgAnswers.value }
        scope.launch {
            combine(syncDevices, ChatService.generatingChatId, prefs) { _, _, _ -> }.collect { refresh() }
        }
    }

    internal fun refresh() {
        if (NotifService.downloading) return // its notification keeps the app alive already
        if (wantAnswer || wantSync) {
            val text = if (wantAnswer) tr("bg_answering") else tr("bg_sync_text", mapOf("n" to "${syncDevices.value ?: 0}"))
            KeepAlive.show("PicoChat", text, PERCENT_NO_BAR)
        } else {
            KeepAlive.stop()
        }
    }
}

/** Services that run as long as the app. Called once, when the settings and the models are loaded. */
object AppServices {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    fun start() {
        if (started) return
        started = true
        NotifService.attach(scope)
        BackgroundService.attach(scope)
        if (Prefs.locationEnabled.value) scope.launch { LocationService.refresh() }
    }
}
