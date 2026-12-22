package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.coerceAtLeast
import com.picochat.app.AppContainer
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.l10n.tr
import com.picochat.app.ui.navigation.NavController
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.put

private const val TOKEN_STEP = 128

/** How the assistant answers: name, system prompt, creativity, length and context. */
@Composable
fun ChatSettingsPage(nav: NavController) {
    val settings = AppContainer.instance.settings
    val name by settings.collectAsState(Prefs.userName)
    val prompt by settings.collectAsState(Prefs.systemPrompt)
    val temperature by settings.collectAsState(Prefs.temperature)
    val maxTokens by settings.collectAsState(Prefs.maxTokens)
    val context by settings.collectAsState(Prefs.contextSize)
    val length by settings.collectAsState(Prefs.answerLength)

    SettingsPageFrame(nav, tr("set_chat")) {
        SettingsSection(tr("ap_name")) {
            row { SettingField(tr("ap_name"), name, hint = tr("ap_name_hint")) { settings.put(Prefs.userName, it) } }
        }
        SettingsSection(tr("cs_system_prompt")) {
            row { SettingField(tr("cs_system_prompt"), prompt, minLines = 3) { settings.put(Prefs.systemPrompt, it) } }
        }
        SettingsSection(tr("set_chat")) {
            row {
                SettingChoiceRow(
                    icon = Icons.Rounded.Notes,
                    title = tr("answer_len"),
                    options = listOf("auto", "short", "medium", "long").map { ChoiceOption(it, tr("len_$it")) },
                    value = length,
                    onChanged = { settings.put(Prefs.answerLength, it) },
                )
            }
            row {
                SettingSliderRow(
                    icon = Icons.Rounded.Thermostat,
                    title = tr("cs_temperature"),
                    valueLabel = "${(temperature * 10).roundToInt() / 10.0}",
                    value = temperature.toFloat(),
                    min = 0f,
                    max = 1.5f,
                    divisions = 15,
                    onChanged = { settings.put(Prefs.temperature, (it * 10).roundToInt() / 10.0) },
                    onChangeEnd = {},
                )
            }
            row {
                SettingSliderRow(
                    icon = Icons.Rounded.DataUsage,
                    title = tr("cs_max_tokens"),
                    valueLabel = "$maxTokens",
                    value = maxTokens.toFloat(),
                    min = TOKEN_STEP.toFloat(),
                    max = 4096f,
                    divisions = 31,
                    onChanged = { settings.put(Prefs.maxTokens, ((it / TOKEN_STEP).roundToInt() * TOKEN_STEP).coerceAtLeast(TOKEN_STEP)) },
                    onChangeEnd = {},
                )
            }
            row {
                SettingChoiceRow(
                    icon = Icons.Rounded.Memory,
                    title = tr("set_context"),
                    options = listOf(2048, 4096, 8192).map { ChoiceOption("$it", "$it") },
                    value = "$context",
                    onChanged = { settings.put(Prefs.contextSize, it.toInt()) },
                )
            }
            row { SettingActionRow(Icons.Rounded.RestartAlt, tr("cs_reset"), onClick = { Prefs.resetChatSettings() }) }
        }
        SettingsNote(Icons.Rounded.Info, tr("cs_max_tokens_sub"), tone = 1)
    }
}
