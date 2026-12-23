package com.picochat.app.domain

import androidx.compose.runtime.snapshotFlow
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.platform.KeepAwake
import com.picochat.app.platform.NotifAction
import com.picochat.app.platform.NotifChannel
import com.picochat.app.platform.NotifId
import com.picochat.app.platform.NotificationSpec
import com.picochat.app.platform.SystemNotifications
import com.picochat.app.util.platformName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps PicoChat working when it is not in front, only for what the person chose (Settings, Background):
 *  - Android: the foreground service of the downloads also covers the sync and an answer being written.
 *  - Windows, Linux, Mac: a window closed during an answer or a download only hides, and PicoChat quits once the
 *    work is over. Or the close button always hides it (see DesktopTray).
 *  - iPhone: iOS suspends apps. It only gives about 30 seconds, the rest goes on when the app is opened again.
 */
object BackgroundService {
    val desktop: Boolean get() = platformName == "desktop"

    /** Set by the sync: number of connected devices, or null while the sync is not set up. */
    val syncDevices = MutableStateFlow<Int?>(null)

    private val _working = MutableStateFlow(false)

    /** An answer or a download is running, and the person wants it to go on out of sight. */
    val working: StateFlow<Boolean> = _working

    private var scope: CoroutineScope? = null
    private var stopping: Job? = null

    private val wantSync get() = SystemNotifications.keepsAlive && Prefs.bgSync.value && syncDevices.value != null
    private val wantAnswer get() = Prefs.bgAnswers.value && ChatService.generatingChatId.value != null

    internal fun attach(scope: CoroutineScope) {
        this.scope = scope
        val downloads = combine(
            ModelManager.tasks,
            VoiceDownloads.tasks,
            SherpaModels.current,
            snapshotFlow { Prefs.notifBackground.value },
        ) { models, voices, voice, wanted ->
            wanted && (
                voice != null || models.values.any { it.state == DownloadState.RUNNING } ||
                    voices.values.any { it.state != VoiceDownloads.State.FAILED }
                )
        }.distinctUntilChanged()
        val answer = combine(ChatService.generatingChatId, snapshotFlow { Prefs.bgAnswers.value }) { chat, wanted -> wanted && chat != null }
        scope.launch { combine(downloads, answer) { a, b -> a || b }.collect { _working.value = it } }
        scope.launch {
            combine(_working, snapshotFlow { !KeepAwake.optional || Prefs.bgAwake.value }) { work, wanted -> work && wanted }
                .distinctUntilChanged()
                .collect { KeepAwake.set(it) }
        }
        if (desktop) return
        val prefs = snapshotFlow { Prefs.bgSync.value to Prefs.bgAnswers.value }
        scope.launch {
            combine(syncDevices, ChatService.generatingChatId, prefs) { _, _, _ -> }.collect { refresh() }
        }
    }

    internal fun refresh() {
        stopping?.cancel()
        if (NotifService.downloading) return // its notification keeps the app alive already
        if (wantAnswer || wantSync) {
            SystemNotifications.showRunning(
                NotificationSpec(
                    NotifId.RUNNING, NotifChannel.Background, "PicoChat",
                    if (wantAnswer) tr("bg_answering") else tr("bg_sync_text", mapOf("n" to "${syncDevices.value ?: 0}")),
                    actions = if (wantAnswer) listOf(NotifAction.Stop) else emptyList(),
                    ongoing = true,
                ),
            )
        } else if (desktop) {
            SystemNotifications.stopRunning()
        } else {
            // Android does not let an app out of sight start its service again: it stays between two downloads.
            stopping = scope?.launch {
                delay(STOP_DELAY_MS)
                if (!NotifService.downloading && !wantAnswer && !wantSync) SystemNotifications.stopRunning()
            }
        }
    }

    private const val STOP_DELAY_MS = 2_000L
}
