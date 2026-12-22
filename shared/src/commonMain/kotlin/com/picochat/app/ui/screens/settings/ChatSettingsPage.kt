// How the assistant answers: instructions, creativity, length, context, internet and keyboard.
// Ported from Flutter: lib/screens/settings/chat_settings_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.ShortText
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.FormatAlignLeft
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Stream
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.picochat.app.data.store.BoolPref
import com.picochat.app.data.store.DEFAULT_SYSTEM_PROMPT
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.util.fixed
import kotlin.math.roundToInt

private fun numbers(vararg n: Int) = n.map { ChoiceOption("$it", "$it") }

@Composable
fun ChatSettingsPage(nav: NavController) {
    var resetting by remember { mutableStateOf(false) }
    SettingsPageFrame(nav, tr("set_chat")) {
        SettingsSection(tr("cs_behaviour")) {
            row {
                SettingTextRow(
                    Icons.Rounded.Badge, tr("ap_name"), tr("ap_name_hint"), Prefs.userName.value,
                    onChanged = { Prefs.userName.set(it.trim()) },
                )
            }
            row {
                SettingTextRow(
                    Icons.Rounded.Psychology, tr("cs_system_prompt"), tr("cs_system_prompt_hint"), Prefs.systemPrompt.value,
                    onChanged = { Prefs.systemPrompt.set(it.trim().ifEmpty { DEFAULT_SYSTEM_PROMPT }) },
                )
            }
            row {
                val t = Prefs.temperature.value
                SettingSliderRow(
                    Icons.Rounded.Thermostat, tr("cs_temperature"), fixed(t, 1), t.toFloat(), min = 0f, max = 2f, divisions = 20,
                    onChanged = { Prefs.temperature.set((it * 10).roundToInt() / 10.0) },
                    onChangeEnd = {},
                )
            }
            row {
                SettingChoiceRow(
                    Icons.AutoMirrored.Rounded.ShortText, tr("cs_max_tokens"), numbers(256, 512, 1024, 2048, 4096), "${Prefs.maxTokens.value}",
                    onChanged = { Prefs.maxTokens.set(it.toInt()) },
                    description = tr("cs_max_tokens_sub"),
                )
            }
            switchRow(Icons.Rounded.AllInclusive, "unlimited", Prefs.unlimited)
            row {
                SettingChoiceRow(
                    Icons.Rounded.FormatAlignLeft, tr("answer_len"),
                    listOf("auto", "short", "medium", "long").map { ChoiceOption(it, tr("len_$it")) }, Prefs.answerLength.value,
                    onChanged = { Prefs.answerLength.set(it) },
                    description = tr("answer_len_sub"),
                )
            }
            row {
                SettingChoiceRow(
                    Icons.Rounded.Tune, tr("mem_limit"),
                    numbers(5, 15, 25, 30) + ChoiceOption("0", tr("mem_all")), "${Prefs.memoryLimit.value}",
                    onChanged = { Prefs.memoryLimit.set(it.toInt()) },
                    description = tr("mem_limit_sub"),
                )
            }
            row {
                SettingChoiceRow(
                    Icons.Rounded.Memory, tr("cs_context"), numbers(2048, 4096, 8192, 16384), "${Prefs.contextSize.value}",
                    onChanged = { Prefs.contextSize.set(it.toInt()) },
                    description = tr("cs_context_sub"),
                )
            }
        }
        SettingsSection(tr("cs_internet")) { switchRow(Icons.Rounded.Public, "cs_web_ask", Prefs.webAsk) }
        SettingsSection(tr("cs_developer")) { switchRow(Icons.Rounded.Terminal, "cs_dev", Prefs.devMode) }
        SettingsSection(tr("cs_interface")) {
            switchRow(Icons.Rounded.Stream, "cs_stream", Prefs.streamResponses)
            switchRow(Icons.Rounded.Title, "cs_auto_title", Prefs.autoTitle)
            switchRow(Icons.AutoMirrored.Rounded.KeyboardReturn, "cs_enter", Prefs.sendOnEnter)
        }
        SettingsSection(tr("cs_reset")) {
            row { SettingActionRow(Icons.Rounded.RestartAlt, tr("cs_reset"), subtitle = tr("cs_reset_sub"), onClick = { resetting = true }) }
        }
    }
    if (resetting) {
        AlertDialog(
            onDismissRequest = { resetting = false },
            title = { Text(tr("cs_reset")) },
            text = { Text(tr("reset_settings_body")) },
            confirmButton = {
                M3DialogButtons(
                    dismissLabel = tr("cancel"),
                    onDismiss = { resetting = false },
                    confirmLabel = tr("cs_reset"),
                    destructive = true,
                    onConfirm = {
                        Prefs.resetChatSettings()
                        resetting = false
                    },
                )
            },
        )
    }
}

/** A switch whose texts are [key] and [key]_sub. */
private fun SettingsSectionScope.switchRow(icon: ImageVector, key: String, pref: BoolPref) = row {
    SettingSwitchRow(icon, tr(key), pref.value, { pref.set(it) }, subtitle = tr("${key}_sub"))
}
