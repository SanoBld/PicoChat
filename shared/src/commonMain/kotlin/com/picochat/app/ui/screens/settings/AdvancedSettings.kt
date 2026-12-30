// Fine tuning of the local models. Only shown when the person asks for it: every value has a default that suits most models.
// settings-search: chat
// settings-tab: advanced
package com.picochat.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShortText
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import com.picochat.app.core.M3Haptic
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.DeviceMemory
import com.picochat.app.domain.ModelFit
import com.picochat.app.domain.ModelManager
import com.picochat.app.domain.Tuned
import com.picochat.app.domain.Tuning
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.util.fixed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Lengths of a conversation offered in the settings, in tokens. */
internal val contextSizes = listOf(2048, 4096, 8192, 16384, 32768, 65536, 131072)

internal fun numbers(vararg n: Int) = n.map { ChoiceOption("$it", "$it") }

/** Longest conversation the model in use can hold in the memory of this device, when it is shorter than the setting. */
@Composable
private fun shortenedContext(): Int? {
    val installed by ModelManager.installed.collectAsState()
    val model = installed.firstOrNull { it.id == Prefs.activeModelId.value }
    val wanted = Prefs.contextSize.value
    val compress = Prefs.engineKvCompress.value
    return produceState<Int?>(null, model, wanted, compress) {
        value = model?.let { m -> withContext(Dispatchers.Default) { ModelFit.context(m, wanted) }.takeIf { it < wanted } }
    }.value.takeIf { !Prefs.contextSize.isAuto }
}

@Composable
internal fun AdvancedSettings(best: Tuned?) {
    val shortened = shortenedContext()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsSection(tr("adv_writing"), footer = tr("adv_local_only")) {
            row {
                AutoSliderRow(
                    Icons.Rounded.Thermostat, tr("adv_temperature"), Prefs.temperature, best?.temperature, 0f..2f, 20, tr("adv_temperature_sub"),
                    toValue = { (it * 10).roundToInt() / 10.0 },
                ) { fixed(it, 1) }
            }
            row {
                AutoChoiceRow(
                    Icons.AutoMirrored.Rounded.ShortText, tr("cs_max_tokens"), Prefs.maxTokens,
                    listOf(256, 512, 1024, 2048, 4096, 8192), best?.maxTokens, tr("cs_max_tokens_sub"),
                )
            }
            row {
                AutoChoiceRow(
                    Icons.Rounded.Memory, tr("cs_context"), Prefs.contextSize, contextSizes, best?.contextTokens,
                    if (shortened == null) tr("cs_context_sub") else tr("adv_context_cut", mapOf("n" to "$shortened")),
                )
            }
            row { AutoChoiceRow(Icons.Rounded.TravelExplore, tr("web_sources"), Prefs.webMaxSources, listOf(3, 5, 8, 12, 20, 0), best?.webSources, tr("web_sources_sub")) { if (it == 0) "∞" else "$it" } }
            row { SettingSwitchRow(Icons.Rounded.AllInclusive, tr("unlimited"), Prefs.unlimited.value, { Prefs.unlimited.set(it) }, subtitle = tr("unlimited_sub")) }
            row {
                AutoSliderRow(
                    Icons.Rounded.PieChart, tr("adv_top_p"), Prefs.topP, best?.topP, 0.05f..1f, 19, tr("adv_top_p_sub"),
                    toValue = { (it * 100).roundToInt() / 100.0 },
                ) { fixed(it, 2) }
            }
            row {
                AutoSliderRow(
                    Icons.Rounded.FormatListNumbered, tr("adv_top_k"), Prefs.topK, best?.topK, 0f..100f, 20, tr("adv_top_k_sub"),
                    toValue = { it.roundToInt() },
                ) { if (it == 0) tr("adv_off") else "$it" }
            }
            row {
                AutoSliderRow(
                    Icons.Rounded.FilterAlt, tr("adv_min_p"), Prefs.minP, best?.minP, 0f..0.3f, 30, tr("adv_min_p_sub"),
                    toValue = { (it * 100).roundToInt() / 100.0 },
                ) { if (it == 0.0) tr("adv_off") else fixed(it, 2) }
            }
            row {
                AutoSliderRow(
                    Icons.Rounded.Repeat, tr("adv_repeat"), Prefs.repeatPenalty, best?.repeatPenalty, 1f..1.5f, 10, tr("adv_repeat_sub"),
                    toValue = { (it * 100).roundToInt() / 100.0 },
                ) { if (it <= 1.0) tr("adv_off") else fixed(it, 2) }
            }
            row {
                SettingTextRow(
                    Icons.Rounded.Casino, tr("adv_seed"), tr("adv_seed_hint"), if (Prefs.seed.value < 0) "" else "${Prefs.seed.value}",
                    onChanged = { Prefs.seed.set(it.trim().toIntOrNull()?.takeIf { n -> n >= 0 } ?: -1) },
                    numeric = true,
                )
            }
        }
        SettingsSection(tr("adv_engine"), footer = tr("adv_engine_note")) {
            row {
                SettingChoiceRow(
                    Icons.Rounded.DeveloperBoard, tr("adv_gpu"),
                    listOf("auto", "on", "off").map { ChoiceOption(it, tr("adv_gpu_$it")) }, Prefs.engineGpu.value,
                    onChanged = { Prefs.engineGpu.set(it) },
                    description = tr("adv_gpu_sub"),
                )
            }
            row {
                SettingChoiceRow(
                    Icons.Rounded.Speed, tr("adv_threads"),
                    listOf(ChoiceOption("0", tr("adv_auto"))) + numbers(1, 2, 3, 4, 6, 8, 12, 16), "${Prefs.engineThreads.value}",
                    onChanged = { Prefs.engineThreads.set(it.toInt()) },
                    description = tr("adv_threads_sub"),
                )
            }
            row {
                SettingChoiceRow(
                    Icons.Rounded.Compress, tr("adv_compress"),
                    listOf("auto", "on", "off").map { ChoiceOption(it, tr("adv_compress_$it")) }, Prefs.engineKvCompress.value,
                    onChanged = { Prefs.engineKvCompress.set(it) },
                    description = tr("adv_compress_sub"),
                )
            }
            row {
                AutoChoiceRow(
                    Icons.Rounded.Timer, tr("adv_idle"), Prefs.engineIdleMinutes, listOf(2, 5, 10, 30, 60, 0),
                    remember { Tuning.recommendedIdleMinutes(DeviceMemory.ofThisDevice()) }, tr("adv_idle_sub"),
                ) { if (it == 0) tr("adv_idle_never") else "$it min" }
            }
            row {
                SettingActionRow(Icons.Rounded.RestartAlt, tr("adv_reset"), subtitle = tr("adv_reset_sub"), onClick = {
                    Prefs.resetAdvanced()
                    M3Overlay.toast(tr("adv_reset_done"), M3Haptic.Success)
                })
            }
        }
    }
}
