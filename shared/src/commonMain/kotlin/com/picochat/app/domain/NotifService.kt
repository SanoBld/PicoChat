package com.picochat.app.domain

import androidx.compose.runtime.snapshotFlow
import com.picochat.app.core.AppVisibility
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.formatBytes
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.platform.LaunchAction
import com.picochat.app.platform.LaunchActions
import com.picochat.app.platform.NotifAction
import com.picochat.app.platform.NotifChannel
import com.picochat.app.platform.NotifId
import com.picochat.app.platform.NotificationSpec
import com.picochat.app.platform.SystemNotifications
import com.picochat.app.util.nowMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Decides which notification to show, the platform only draws it (see [SystemNotifications]):
 *  - the progress of the downloads (models and voices), which also keeps them alive in the background on Android;
 *  - a download that is ready, failed or paused;
 *  - an answer that is ready while the app is not on screen.
 */
object NotifService {
    val supported: Boolean get() = SystemNotifications.supported

    /** The progress of a download is what keeps the app alive. */
    var downloading = false
        private set

    /** One download, of a model or of a voice. */
    private data class Running(val key: String, val name: String, val progress: Float?, val detail: String, val canPause: Boolean, val waiting: Boolean = false)

    private var lastShown = 0L
    private var active = emptyMap<String, String>() // running downloads of models: key to file name
    private var pausedHere = emptySet<String>() // paused with the button of the notification

    fun hasPermission(): Boolean = supported && SystemNotifications.hasPermission()

    suspend fun requestPermission(): Boolean {
        if (!supported) return false
        Prefs.notifAsked.set(true) // asked in the introduction: not again at the first download
        return SystemNotifications.requestPermission()
    }

    internal fun attach(scope: CoroutineScope) {
        if (!supported) return
        val prefs = snapshotFlow { Prefs.notifBackground.value to Prefs.notifProgress.value }
        scope.launch {
            combine(ModelManager.tasks, SherpaModels.current, SherpaModels.progress, prefs) { tasks, voice, progress, _ ->
                tasks to voice?.let { Running(voiceKey(it), voiceName(it), progress, "", canPause = false) }
            }.collect { (tasks, voice) ->
                if ((voice != null || tasks.values.any { it.state == DownloadState.RUNNING }) && !Prefs.notifAsked.value) {
                    Prefs.notifAsked.set(true)
                    scope.launch { requestPermission() }
                }
                onChange(tasks, voice)
            }
        }
        scope.launch { SherpaModels.results.collect { (what, ok) -> voiceDone(what, ok) } }
        scope.launch {
            var answering: String? = null
            ChatService.generatingChatId.collect { now ->
                answering?.takeIf { it != now }?.let(::answerDone)
                answering = now
            }
        }
    }

    // ---- Taps and buttons

    /** The person used a button of a notification, or tapped it. The app may have just been started for it. */
    suspend fun handle(action: NotifAction, target: String) {
        AppServices.load()
        when (action) {
            NotifAction.Pause -> {
                pausedHere = pausedHere + target
                ModelManager.pause(target)
            }
            NotifAction.Resume, NotifAction.Retry -> ModelManager.resume(target)
            NotifAction.Cancel -> if (target.startsWith(VOICE)) SherpaModels.cancel() else ModelManager.cancel(target)
            NotifAction.Stop -> ChatService.stop()
            NotifAction.Chat -> {
                if (ModelManager.byId(target) != null) ModelManager.setActive(target)
                LaunchActions.post(LaunchAction.NewChat)
            }
            NotifAction.OpenChat -> if (ChatStore.get(target) != null) LaunchActions.post(LaunchAction.OpenChat(target))
        }
    }

    fun showTest() = SystemNotifications.post(
        NotificationSpec(NotifId.TEST, NotifChannel.Answer, "PicoChat", tr("n_test_body")),
    )

    // ---- Downloads

    private fun onChange(tasks: Map<String, DownloadTask>, voice: Running?) {
        val models = tasks.values.filter { it.state == DownloadState.RUNNING }
        val keys = models.map { it.key }.toSet()
        for ((key, name) in active - keys) stopped(key, name, tasks[key])
        // It runs again: "failed" or "paused" is no longer true.
        for (key in keys - active.keys) SystemNotifications.cancel(NotifId.of(key))
        val running = models.map(::running) + listOfNotNull(voice)
        val changed = keys != active.keys
        active = models.associate { it.key to it.fileName }

        val wanted = if (!BackgroundService.desktop) Prefs.notifBackground.value else Prefs.notifProgress.value
        if (running.isEmpty() || !wanted) {
            if (downloading) {
                downloading = false
                BackgroundService.refresh() // the sync or an answer may still need the service
            }
            return
        }
        // Android drops the updates of an app that sends too many.
        val now = nowMillis()
        if (downloading && !changed && now - lastShown < 1000) return
        lastShown = now
        downloading = true
        SystemNotifications.showRunning(progressSpec(running.first(), running.size))
    }

    private fun stopped(key: String, name: String, task: DownloadTask?) {
        val id = NotifId.of(key)
        when {
            ModelManager.byId(key) != null -> if (Prefs.notifDone.value) {
                SystemNotifications.post(
                    NotificationSpec(id, NotifChannel.Done, tr("n_done_title"), name, listOf(NotifAction.Chat), target = key),
                )
            }
            task?.state == DownloadState.FAILED -> if (Prefs.notifDone.value) {
                SystemNotifications.post(
                    NotificationSpec(id, NotifChannel.Done, tr("n_failed_title"), name, listOf(NotifAction.Retry), target = key),
                )
            }
            // Paused in the app: it is resumed there too.
            task?.state == DownloadState.PAUSED && key in pausedHere -> SystemNotifications.post(
                NotificationSpec(
                    id, NotifChannel.Done, tr("n_paused_title"), name, listOf(NotifAction.Resume, NotifAction.Cancel), target = key,
                ),
            )
            else -> SystemNotifications.cancel(id)
        }
        pausedHere = pausedHere - key
    }

    private fun running(t: DownloadTask): Running {
        val size = if (t.totalBytes > 0) "${formatBytes(t.doneBytes)} / ${formatBytes(t.totalBytes)}" else ""
        val speed = if (t.bytesPerSec > 0) "${formatBytes(t.bytesPerSec)}/s" else ""
        val detail = listOf(size, speed).filter { it.isNotEmpty() }.joinToString(" · ")
        return Running(t.key, t.fileName, t.progress.takeIf { t.totalBytes > 0 }, detail, canPause = !t.isImport, waiting = t.waiting)
    }

    private fun progressSpec(r: Running, count: Int): NotificationSpec {
        val percent = r.progress?.let { (it * 100).roundToInt().coerceIn(0, 100) }
        val bar = Prefs.notifProgress.value
        val body = when {
            r.waiting -> tr("n_reconnecting")
            !bar -> ""
            percent == null -> tr("n_waiting")
            else -> listOf("$percent %", r.detail).filter { it.isNotEmpty() }.joinToString(" · ")
        }
        return NotificationSpec(
            id = NotifId.RUNNING,
            channel = NotifChannel.Download,
            title = tr("n_downloading") + " " + r.name + if (count > 1) " (+${count - 1})" else "",
            body = body,
            actions = if (r.canPause) listOf(NotifAction.Pause, NotifAction.Cancel) else listOf(NotifAction.Cancel),
            target = r.key,
            ongoing = true,
            progress = if (bar) percent ?: -1 else -1,
            indeterminate = bar && percent == null,
        )
    }

    // ---- Voices

    private const val VOICE = "voice:"

    private fun voiceKey(what: String) = VOICE + what
    private fun voiceName(what: String) = tr(if (what == SherpaModels.ASR_KEY) "vm_dl_asr" else "vm_dl_voice")

    private fun voiceDone(what: String, ok: Boolean) {
        if (!Prefs.notifDone.value) return
        val title = tr(if (ok) "n_done_title" else "n_failed_title")
        SystemNotifications.post(NotificationSpec(NotifId.of(voiceKey(what)), NotifChannel.Done, title, voiceName(what)))
    }

    // ---- Answers

    private fun answerDone(chatId: String) {
        if (AppVisibility.visible.value || !Prefs.notifAnswers.value) return
        val chat = ChatStore.get(chatId) ?: return
        val answer = chat.messages.lastOrNull()?.takeIf { it.role == ChatRole.ASSISTANT && !it.failed && !it.stopped } ?: return
        val text = plainText(FileOutput.hide(answer.text)).ifEmpty { tr("n_answers") }
        SystemNotifications.post(
            NotificationSpec(
                NotifId.of(chatId), NotifChannel.Answer, chat.title.ifBlank { tr("n_answers") }, text.take(400),
                tap = NotifAction.OpenChat, target = chatId,
            ),
        )
    }

    private val mdLink = Regex("""!?\[([^\]]*)]\([^)]*\)""")
    private val mdMarks = Regex("""(\*\*|__|`|~~)""")
    private val mdLead = Regex("""(?m)^\s{0,3}(#{1,6}\s+|>\s?|[-*+]\s+)""")

    /** The system cannot draw markdown: this gives a clean text copy. */
    internal fun plainText(text: String): String =
        Citations.remove(text).replace(mdLink, "$1").replace(mdLead, "").replace(mdMarks, "").trim()
}
