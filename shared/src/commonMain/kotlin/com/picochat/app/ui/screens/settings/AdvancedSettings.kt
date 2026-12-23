// Fine tuning of the local models. Only shown when the person asks for it: every value has a default that suits most models.
// settings-search: chat
package com.picochat.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShortText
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.dp
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.ModelFit
import com.picochat.app.domain.ModelManager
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
    }.value
}

@Composable
internal fun AdvancedSettings() {
    val shortened = shortenedContext()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsSection(tr("adv_writing"), footer = tr("adv_local_only")) {
            row {
                val t = Prefs.temperature.value
                SettingSliderRow(
                    Icons.Rounded.Thermostat, tr("adv_temperature"), fixed(t, 1), t.toFloat(), min = 0f, max = 2f, divisions = 20,
                    onChanged = { Prefs.temperature.set((it * 10).roundToInt() / 10.0) },
                    onChangeEnd = {},
                    description = tr("adv_temperature_sub"),
                )
            }
            row {
                SettingChoiceRow(
                    Icons.AutoMirrored.Rounded.ShortText, tr("cs_max_tokens"), numbers(256, 512, 1024, 2048, 4096, 8192), "${Prefs.maxTokens.value}",
                    onChanged = { Prefs.maxTokens.set(it.toInt()) },
                    description = tr("cs_max_tokens_sub"),
                )
            }
            row {
                SettingChoiceRow(
                    Icons.Rounded.Memory, tr("cs_context"), contextSizes.map { ChoiceOption("$it", "$it") }, "${Prefs.contextSize.value}",
                    onChanged = { Prefs.contextSize.set(it.toInt()) },
                    description = if (shortened == null) tr("cs_context_sub") else tr("adv_context_cut", mapOf("n" to "$shortened")),
                )
            }
            row {
                val p = Prefs.topP.value
                SettingSliderRow(
                    Icons.Rounded.PieChart, tr("adv_top_p"), fixed(p, 2), p.toFloat(), min = 0.05f, max = 1f, divisions = 19,
                    onChanged = { Prefs.topP.set((it * 100).roundToInt() / 100.0) },
                    onChangeEnd = {},
                    description = tr("adv_top_p_sub"),
                )
            }
            row {
                val k = Prefs.topK.value
                SettingSliderRow(
                    Icons.Rounded.FormatListNumbered, tr("adv_top_k"), if (k == 0) tr("adv_off") else "$k", k.toFloat(), min = 0f, max = 100f, divisions = 20,
                    onChanged = { Prefs.topK.set(it.roundToInt()) },
                    onChangeEnd = {},
                    description = tr("adv_top_k_sub"),
                )
            }
            row {
                val p = Prefs.minP.value
                SettingSliderRow(
                    Icons.Rounded.FilterAlt, tr("adv_min_p"), if (p == 0.0) tr("adv_off") else fixed(p, 2), p.toFloat(), min = 0f, max = 0.3f, divisions = 30,
                    onChanged = { Prefs.minP.set((it * 100).roundToInt() / 100.0) },
                    onChangeEnd = {},
                    description = tr("adv_min_p_sub"),
                )
            }
            row {
                val r = Prefs.repeatPenalty.value
                SettingSliderRow(
                    Icons.Rounded.Repeat, tr("adv_repeat"), if (r <= 1.0) tr("adv_off") else fixed(r, 2), r.toFloat(), min = 1f, max = 1.5f, divisions = 10,
                    onChanged = { Prefs.repeatPenalty.set((it * 100).roundToInt() / 100.0) },
                    onChangeEnd = {},
                    description = tr("adv_repeat_sub"),
                )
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
                SettingChoiceRow(
                    Icons.Rounded.Timer, tr("adv_idle"),
                    listOf(2, 5, 10, 30, 60, 0).map { ChoiceOption("$it", if (it == 0) tr("adv_idle_never") else "$it min") }, "${Prefs.engineIdleMinutes.value}",
                    onChanged = { Prefs.engineIdleMinutes.set(it.toInt()) },
                    description = tr("adv_idle_sub"),
                )
            }
            row {
                SettingActionRow(Icons.Rounded.RestartAlt, tr("adv_reset"), subtitle = tr("adv_reset_sub"), onClick = {
                    Prefs.resetAdvanced()
                    M3Overlay.toast(tr("adv_reset_done"))
                })
            }
        }
    }
}
