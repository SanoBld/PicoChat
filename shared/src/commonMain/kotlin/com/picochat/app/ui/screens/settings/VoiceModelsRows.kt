// Download rows of the offline speech recognition and of the natural voice.
// Ported from Flutter: lib/screens/settings/voice_models_rows.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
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
import com.picochat.app.l10n.Strings
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3LinearProgress
import com.picochat.app.ui.components.M3Overlay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What is on the device and what is being downloaded. */
class VoiceModelsState internal constructor() {
    internal var asr by mutableStateOf<Boolean?>(null)
    internal var voice by mutableStateOf<Boolean?>(null)
    internal var busy by mutableStateOf("") // "asr" or "voice" while downloading

    internal suspend fun check(lang: String) {
        asr = SherpaModels.hasAsr()
        voice = SherpaModels.hasVoice(lang)
    }

    internal suspend fun get(what: String, lang: String) {
        busy = what
        try {
            if (what == "asr") SherpaModels.ensureAsr() else SherpaModels.ensureVoice(lang)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            M3Overlay.toast("${tr("vm_dl_fail")}: ${e.message}")
        } finally {
            busy = ""
        }
        check(lang)
    }
}

@Composable
fun rememberVoiceModels(): VoiceModelsState {
    val state = remember { VoiceModelsState() }
    val lang = Strings.lang
    LaunchedEffect(lang) { state.check(lang) }
    return state
}

/** Adds the rows to a section of the settings. */
fun SettingsSectionScope.voiceModelsRows(state: VoiceModelsState) {
    row { VoiceModelRow(state, Icons.Rounded.Mic, tr("vm_dl_asr"), tr("vm_dl_asr_sub"), state.asr, "asr") }
    row {
        SettingSwitchRow(
            Icons.Rounded.RecordVoiceOver, tr("vm_dl_voice"), Prefs.voiceNeural.value, { Prefs.voiceNeural.set(it) },
            subtitle = tr("vm_dl_voice_sub"),
        )
    }
    if (Prefs.voiceNeural.value) {
        row { VoiceModelRow(state, Icons.Rounded.Download, tr("vm_dl_voice"), tr("vm_dl_voice_sub"), state.voice, "voice") }
    }
}

@Composable
private fun VoiceModelRow(state: VoiceModelsState, icon: ImageVector, title: String, subtitle: String, ready: Boolean?, what: String) {
    val scope = rememberCoroutineScope()
    val lang = Strings.lang
    val busy = state.busy == what
    val progress by SherpaModels.progress.collectAsState()
    SettingTile(
        title = title,
        icon = icon,
        subtitle = subtitle,
        subtitleContent = if (!busy) null else ({
            M3LinearProgress(Modifier.fillMaxWidth().padding(top = 8.dp), value = progress?.toFloat())
        }),
        trailing = when (ready) {
            null -> null
            true -> ({ Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary) })
            false -> ({
                M3LabelButton(
                    tr("vm_dl_btn"), onClick = { scope.launch { state.get(what, lang) } },
                    kind = M3ButtonKind.Tonal, enabled = state.busy.isEmpty(), loading = busy, height = 40.dp,
                )
            })
        },
    )
}
