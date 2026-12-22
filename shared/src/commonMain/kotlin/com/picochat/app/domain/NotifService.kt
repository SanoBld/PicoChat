package com.picochat.app.domain

import androidx.compose.runtime.snapshotFlow
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.platform.KeepAlive
import com.picochat.app.platform.PERCENT_NO_BAR
import com.picochat.app.platform.PERCENT_UNKNOWN
import com.picochat.app.util.nowMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Android: keeps the model downloads alive in the background (foreground service) with a progress
 * notification, then tells when a model is ready or failed.
 */
object NotifService {
    val supported: Boolean get() = KeepAlive.supported

    /** A download uses the foreground service. */
    var downloading = false
        private set

    private var lastShown = 0L
    private var active = emptyMap<String, String>() // running downloads: key to file name

    /** Asks the Android 13+ notification permission. */
    suspend fun requestPermission(): Boolean = KeepAlive.requestNotifications()

    internal fun attach(scope: CoroutineScope) {
        if (!supported) return
        val prefs = snapshotFlow { Prefs.notifBackground.value to Prefs.notifProgress.value }
        scope.launch {
            combine(ModelManager.tasks, prefs) { tasks, _ -> tasks }.collect(::onChange)
        }
    }

    private fun onChange(tasks: Map<String, DownloadTask>) {
        val running = tasks.values.filter { it.state == DownloadState.RUNNING }
        for ((key, name) in active - running.map { it.key }.toSet()) {
            if (!Prefs.notifDone.value) continue
            if (ModelManager.installed.value.any { it.id == key }) {
                KeepAlive.done(tr("n_done_title"), name)
            } else if (tasks[key]?.state == DownloadState.FAILED) {
                KeepAlive.done(tr("n_failed_title"), name)
            }
        }
        val changed = running.map { it.key }.toSet() != active.keys
        active = running.associate { it.key to it.fileName }

        if (running.isEmpty() || !Prefs.notifBackground.value) {
            if (downloading) {
                downloading = false
                BackgroundService.refresh() // the sync or an answer may still need the service
            }
            return
        }
        val now = nowMillis()
        if (downloading && !changed && now - lastShown < 1000) return
        lastShown = now
        downloading = true
        val t = running.first()
        KeepAlive.show(title(t, running.size), text(t), percent(t))
    }

    private fun title(t: DownloadTask, count: Int) =
        tr("n_downloading") + " " + t.fileName + if (count > 1) " (+${count - 1})" else ""

    private fun text(t: DownloadTask): String {
        if (!Prefs.notifProgress.value) return ""
        if (t.totalBytes <= 0) return tr("n_waiting")
        val speed = (t.bytesPerSec / 104857.6).roundToInt() / 10.0
        return "${(t.progress * 100).roundToInt()} %" + if (t.bytesPerSec > 0) " · $speed MB/s" else ""
    }

    private fun percent(t: DownloadTask) = when {
        !Prefs.notifProgress.value -> PERCENT_NO_BAR
        t.totalBytes <= 0 -> PERCENT_UNKNOWN
        else -> (t.progress * 100).roundToInt()
    }
}
