// Bottom sheet of the chat: effort, internet, answer length, reasoning and automatic actions.
// Ported from Flutter: lib/widgets/chat_tools_sheet.dart
package com.picochat.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ExpandCircleDown
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.Effort
import com.picochat.app.l10n.tr
import com.picochat.app.ui.screens.settings.SettingSwitchRow
import com.picochat.app.ui.screens.settings.SettingsSection
import com.picochat.app.ui.screens.settings.WebMode
import com.picochat.app.ui.screens.settings.effortName

/** [onLocation] is called when the location is switched on or off, so the service can look it up or forget it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatToolsSheet(onDismiss: () -> Unit, onLocation: (Boolean) -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = s.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column {
                Text(tr("power_title"), Modifier.padding(bottom = 14.dp), style = t.headlineSmall, fontWeight = FontWeight.ExtraBold)
                EffortPicker()
                Text(
                    tr(if (Effort.chosen() == Effort.ULTRA) "ultra_hint" else "power_sub"),
                    Modifier.padding(top = 10.dp), style = t.bodySmall, color = s.onSurfaceVariant,
                )
            }
            ToolChoice(tr("web_mode"), WebMode.entries, WebMode.current(), { it.apply() }) { if (it == WebMode.AUTO) tr("auto_short") else tr(it.label) }
            ToolChoice(tr("answer_len"), listOf("auto", "short", "medium", "long"), Prefs.answerLength.value, { Prefs.answerLength.set(it) }) { tr("len_$it") }
            Column {
                ToolChoice(tr("opt_reasoning"), listOf("auto", "on", "off"), Prefs.reasoningMode.value, { Prefs.reasoningMode.set(it) }) { tr("opt_reason_$it") }
                Text(tr("opt_reason_sub"), Modifier.padding(start = 16.dp, top = 8.dp), style = t.bodySmall, color = s.onSurfaceVariant)
            }
            SettingsSection(tr("opt_show_steps")) {
                row {
                    SettingSwitchRow(
                        Icons.Rounded.Timeline, tr("opt_show_steps"), Prefs.showSteps.value, { Prefs.showSteps.set(it) },
                        subtitle = tr("opt_show_steps_sub"),
                    )
                }
                if (Prefs.showSteps.value) {
                    row { SettingSwitchRow(Icons.Rounded.ExpandCircleDown, tr("opt_steps_open"), Prefs.stepsOpen.value, { Prefs.stepsOpen.set(it) }) }
                }
            }
            SettingsSection(tr("ctx_auto")) {
                row {
                    SettingSwitchRow(Icons.Rounded.LocationOn, tr("ctx_location"), Prefs.locationEnabled.value, {
                        Prefs.locationEnabled.set(it)
                        onLocation(it)
                    })
                }
                row { SettingSwitchRow(Icons.Rounded.Schedule, tr("ctx_time"), Prefs.contextTime.value, { Prefs.contextTime.set(it) }) }
                row { SettingSwitchRow(Icons.Rounded.Bolt, tr("ctx_auto_cmd"), Prefs.autoCommands.value, { Prefs.autoCommands.set(it) }) }
                row { SettingSwitchRow(Icons.AutoMirrored.Rounded.VolumeUp, tr("tools_auto_speak"), Prefs.autoSpeak.value, { Prefs.autoSpeak.set(it) }) }
            }
        }
    }
}

@Composable
private fun <T> ToolChoice(title: String, options: List<T>, value: T, onChanged: (T) -> Unit, label: @Composable (T) -> String) {
    Column {
        Text(
            title, Modifier.padding(start = 16.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        )
        M3FilterGroup(options, value, onChanged, label, contentPadding = PaddingValues())
    }
}

/** Automatic, or an effort chosen by hand. */
@Composable
internal fun EffortPicker() = M3FilterGroup(
    options = listOf<Effort?>(null) + Effort.entries,
    selected = Effort.chosen(),
    onSelected = { it?.apply() ?: Effort.automatic() },
    label = { if (it == null) tr("auto_short") else effortName(it) },
    contentPadding = PaddingValues(),
)
