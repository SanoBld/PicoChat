// Download rows of the offline speech recognition and of the natural voice.
// Ported from Flutter: lib/screens/settings/voice_models_rows.dart
// settings-tab: voice
package com.picochat.app.ui.screens.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.SherpaModels
import com.picochat.app.domain.VoiceDownloads
import com.picochat.app.domain.VoiceService
import com.picochat.app.l10n.Strings
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3WavyProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What is on the device and what is being downloaded. */
class VoiceModelsState internal constructor(internal val lang: String) {
    internal var asr by mutableStateOf<Boolean?>(null)
    /** The speech recognition is there, but a better one exists. */
    internal var oldAsr by mutableStateOf(false)
    internal var voice by mutableStateOf<Boolean?>(null)
    /** An old voice is there, a better one exists. */
    internal var oldVoice by mutableStateOf(false)
    internal var tasks by mutableStateOf<Map<String, VoiceDownloads.Task>>(emptyMap())

    /** True once downloaded, null while the disk is being read. */
    internal fun ready(key: String): Boolean? = if (key == VoiceDownloads.ASR) asr else voice

    internal suspend fun follow() {
        VoiceDownloads.tasks.collect { now ->
            // Read first: a finished item goes from its bar to its check mark, with no button in between.
            val (latest, any, natural, spoken) = withContext(Dispatchers.Default) {
                listOf(SherpaModels.hasLatestAsr(), SherpaModels.hasAsr(), SherpaModels.hasNaturalVoice(), SherpaModels.hasVoice(lang))
            }
            asr = latest
            oldAsr = any && !latest
            voice = natural
            oldVoice = spoken && !natural
            tasks = now
        }
    }
}

@Composable
fun rememberVoiceModels(): VoiceModelsState {
    val lang = Strings.lang
    val state = remember(lang) { VoiceModelsState(lang) }
    LaunchedEffect(state) { state.follow() }
    return state
}

/** Adds the rows to a section of the settings. */
fun SettingsSectionScope.voiceModelsRows(state: VoiceModelsState) {
    row { VoiceModelRow(state, Icons.Rounded.Mic, tr("vm_dl_asr"), tr(if (state.oldAsr) "vm_dl_asr_new" else "vm_dl_asr_sub"), VoiceDownloads.ASR) }
    row {
        SettingSwitchRow(
            Icons.Rounded.RecordVoiceOver, tr("vm_dl_voice"), Prefs.voiceNeural.value, { Prefs.voiceNeural.set(it) },
            subtitle = tr("vm_dl_voice_sub"),
        )
    }
    if (Prefs.voiceNeural.value) {
        if (state.voice != true) row { VoiceModelRow(state, Icons.Rounded.Download, tr("vm_dl_voice"), tr(if (state.oldVoice) "vm_dl_voice_new" else "vm_dl_voice_sub"), state.lang) }
        if (state.voice == true) row { VoiceChoiceRow() }
    }
    row {
        SettingChoiceRow(
            Icons.Rounded.Speed, tr("vm_speed"),
            listOf("slow", "normal", "fast").map { ChoiceOption(it, tr("vm_speed_$it")) },
            value = Prefs.voiceSpeed.value, onChanged = { Prefs.voiceSpeed.set(it) },
        )
    }
    row {
        SettingSwitchRow(
            Icons.Rounded.Forum, tr("vm_barge"), Prefs.voiceBargeIn.value, { Prefs.voiceBargeIn.set(it) },
            subtitle = tr("vm_barge_sub"),
        )
    }
}

/** Choosing a voice says a sentence with it at once. */
@Composable
private fun VoiceChoiceRow() {
    val scope = rememberCoroutineScope()
    SettingChoiceRow(
        Icons.Rounded.Person, tr("vm_voice"),
        List(SherpaModels.VOICES) {
            val woman = it < SherpaModels.WOMEN
            ChoiceOption("$it", "${tr(if (woman) "vm_voice_woman" else "vm_voice_man")} ${if (woman) it + 1 else it - SherpaModels.WOMEN + 1}")
        },
        value = Prefs.voiceName.value,
        onChanged = {
            Prefs.voiceName.set(it)
            val sample = tr("vm_voice_sample")
            scope.launch {
                VoiceService.stop()
                VoiceService.speak("voice-sample", sample)
            }
        },
        description = tr("vm_voice_sub"),
    )
}

@Composable
private fun VoiceModelRow(state: VoiceModelsState, icon: ImageVector, title: String, subtitle: String, key: String) {
    val task = state.tasks[key]
    val busy = task != null && task.state != VoiceDownloads.State.FAILED
    val progress by SherpaModels.progress.collectAsState()
    SettingTile(
        title = title,
        icon = icon,
        subtitle = if (task?.state == VoiceDownloads.State.FAILED) "${tr("vm_dl_fail")}: ${task.error}" else subtitle,
        subtitleContent = if (!busy) null else ({
            val running = task.state == VoiceDownloads.State.RUNNING
            M3WavyProgress(progress.takeIf { running }, Modifier.fillMaxWidth().padding(top = 8.dp))
        }),
        trailing = when (state.ready(key)) {
            null -> null
            true -> ({ Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary) })
            false -> ({
                M3LabelButton(
                    tr("vm_dl_btn"), onClick = { VoiceDownloads.start(key) },
                    kind = M3ButtonKind.Tonal, loading = busy, height = 40.dp,
                )
            })
        },
    )
}
