// How the assistant answers: instructions, power, creativity, length, internet and keyboard. The fine tuning is in AdvancedSettings.kt.
// Ported from Flutter: lib/screens/settings/chat_settings_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.FormatAlignLeft
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stream
import androidx.compose.material.icons.rounded.Terminal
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
import com.picochat.app.ui.components.PowerPreset
import com.picochat.app.ui.navigation.NavController
import kotlin.math.abs

/** Creativity in words. The exact number is in the advanced settings. */
internal enum class WritingStyle(val temperature: Double, val label: String) {
    PRECISE(0.3, "style_precise"),
    BALANCED(0.7, "style_balanced"),
    CREATIVE(1.1, "style_creative");

    companion object {
        /** The closest one: the power presets and the advanced settings use values in between. */
        fun current(): WritingStyle = entries.minBy { abs(it.temperature - Prefs.temperature.value) }
    }
}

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
                val preset = PowerPreset.current()
                SettingChoiceRow(
                    Icons.Rounded.Speed, tr("power_title"),
                    PowerPreset.entries.map { ChoiceOption(it.name, it.label, it.icon) } +
                        if (preset == null) listOf(ChoiceOption("", tr("power_custom"))) else emptyList(),
                    preset?.name.orEmpty(),
                    onChanged = { id -> PowerPreset.entries.firstOrNull { it.name == id }?.apply() },
                    description = tr("power_sub"),
                )
            }
            row {
                val style = WritingStyle.current()
                SettingChoiceRow(
                    Icons.Rounded.Palette, tr("cs_temperature"),
                    WritingStyle.entries.map { ChoiceOption(it.name, tr(it.label)) },
                    style.name,
                    onChanged = { Prefs.temperature.set(WritingStyle.valueOf(it).temperature) },
                    description = tr("style_sub"),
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
                    Icons.Rounded.History, tr("mem_limit"),
                    numbers(5, 15, 25, 30) + ChoiceOption("0", tr("mem_all")), "${Prefs.memoryLimit.value}",
                    onChanged = { Prefs.memoryLimit.set(it.toInt()) },
                    description = tr("mem_limit_sub"),
                )
            }
        }
        SettingsSection(tr("adv_title")) { switchRow(Icons.Rounded.Tune, "adv_show", Prefs.advancedSettings) }
        AnimatedVisibility(Prefs.advancedSettings.value) { AdvancedSettings() }
        SettingsSection(tr("cs_internet")) { switchRow(Icons.Rounded.Public, "cs_web_ask", Prefs.webAsk) }
        SettingsSection(tr("cs_developer")) { switchRow(Icons.Rounded.Terminal, "cs_dev", Prefs.devMode) }
        SettingsSection(tr("cs_interface")) {
            switchRow(Icons.Rounded.Stream, "cs_stream", Prefs.streamResponses)
            switchRow(Icons.Rounded.Title, "cs_auto_title", Prefs.autoTitle)
            switchRow(Icons.Rounded.Quiz, "opt_follow_ups", Prefs.followUps)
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
