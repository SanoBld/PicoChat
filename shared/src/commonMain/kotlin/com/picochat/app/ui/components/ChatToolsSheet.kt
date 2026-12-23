// Bottom sheet of the chat: power, answer length, reasoning and automatic actions.
// Ported from Flutter: lib/widgets/chat_tools_sheet.dart
package com.picochat.app.ui.components

import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.ExpandCircleDown
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.ui.screens.settings.SettingSliderRow
import com.picochat.app.ui.screens.settings.SettingSwitchRow
import com.picochat.app.ui.screens.settings.SettingsSection
import com.picochat.app.ui.screens.settings.contextSizes
import kotlin.math.roundToInt

/** A ready-made balance between speed and quality. */
enum class PowerPreset(val temperature: Double, val maxTokens: Int, val context: Int, internal val icon: ImageVector) {
    Eco(0.5, 512, 2048, Icons.Rounded.Eco),
    Balanced(0.7, 1024, 4096, Icons.Rounded.Balance),
    Max(0.8, 3072, 8192, Icons.Rounded.Bolt),
    Ultra(0.6, 4096, 16384, Icons.Rounded.AutoAwesome);

    val label: String get() = tr("power_${name.lowercase()}")

    fun apply() {
        Prefs.unlimited.set(this == Ultra)
        Prefs.ultraMode.set(this == Ultra)
        Prefs.temperature.set(temperature)
        Prefs.maxTokens.set(maxTokens)
        Prefs.contextSize.set(context)
    }

    companion object {
        /** The preset that matches the current settings, or null when they were changed by hand. */
        fun current(): PowerPreset? =
            if (Prefs.ultraMode.value) Ultra
            else entries.firstOrNull {
                it != Ultra && it.temperature == Prefs.temperature.value &&
                    it.maxTokens == Prefs.maxTokens.value && it.context == Prefs.contextSize.value
            }
    }
}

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
                Text(tr("tools_power"), Modifier.padding(bottom = 14.dp), style = t.headlineSmall, fontWeight = FontWeight.ExtraBold)
                M3FilterGroup(
                    options = PowerPreset.entries,
                    selected = PowerPreset.current(),
                    onSelected = { it.apply() },
                    label = { it.label },
                    icon = { it.icon },
                    contentPadding = PaddingValues(),
                )
                AnimatedVisibility(Prefs.ultraMode.value) {
                    Text(tr("ultra_hint"), Modifier.padding(top = 10.dp), style = t.bodySmall, color = s.onSurfaceVariant)
                }
            }
            SettingsSection(tr("tools_power")) {
                row {
                    SettingSwitchRow(
                        Icons.Rounded.AllInclusive, tr("unlimited"), Prefs.unlimited.value, { Prefs.unlimited.set(it) },
                        subtitle = tr("unlimited_sub"),
                    )
                }
                row {
                    val v = Prefs.temperature.value
                    SettingSliderRow(
                        Icons.Rounded.Thermostat, tr("cs_temperature"), "${(v * 10).roundToInt() / 10.0}", v.toFloat(), 0f, 1.5f, 15,
                        onChanged = { Prefs.temperature.set((it * 10).roundToInt() / 10.0) }, onChangeEnd = {},
                    )
                }
                row {
                    val v = Prefs.maxTokens.value
                    SettingSliderRow(
                        Icons.Rounded.Straighten, tr("cs_max_tokens"), "$v", v.toFloat(), 256f, 8192f, 31,
                        onChanged = { Prefs.maxTokens.set(it.roundToInt()) }, onChangeEnd = {},
                    )
                }
                row {
                    val i = contextSizes.indexOf(Prefs.contextSize.value).coerceAtLeast(0)
                    SettingSliderRow(
                        Icons.Rounded.Memory, tr("tools_context"), "${Prefs.contextSize.value}", i.toFloat(), 0f, contextSizes.lastIndex.toFloat(), contextSizes.lastIndex,
                        onChanged = { Prefs.contextSize.set(contextSizes[it.roundToInt()]) }, onChangeEnd = {},
                    )
                }
            }
            ToolChoice(tr("answer_len"), listOf("auto", "short", "medium", "long"), Prefs.answerLength.value, { Prefs.answerLength.set(it) }) { tr("len_$it") }
            ToolChoice(tr("mem_limit"), listOf(5, 15, 30, 0), Prefs.memoryLimit.value, { Prefs.memoryLimit.set(it) }) { if (it == 0) tr("mem_all") else "$it" }
            ToolChoice(tr("tools_web_max"), listOf(5, 10, 20, 0), Prefs.webMaxSources.value, { Prefs.webMaxSources.set(it) }) { if (it == 0) "∞" else "$it" }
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
                    SettingSwitchRow(
                        Icons.Rounded.TravelExplore, tr("ctx_web_auto"), Prefs.webAuto.value, { Prefs.webAuto.set(it) },
                        subtitle = tr("ctx_web_auto_sub"),
                    )
                }
                row {
                    SettingSwitchRow(Icons.Rounded.LocationOn, tr("ctx_location"), Prefs.locationEnabled.value, {
                        Prefs.locationEnabled.set(it)
                        onLocation(it)
                    })
                }
                row { SettingSwitchRow(Icons.Rounded.Schedule, tr("ctx_time"), Prefs.contextTime.value, { Prefs.contextTime.set(it) }) }
                row { SettingSwitchRow(Icons.Rounded.Bolt, tr("ctx_auto_cmd"), Prefs.autoCommands.value, { Prefs.autoCommands.set(it) }) }
                row { SettingSwitchRow(Icons.Rounded.Quiz, tr("opt_follow_ups"), Prefs.followUps.value, { Prefs.followUps.set(it) }, subtitle = tr("opt_follow_ups_sub")) }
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
