// How the assistant answers: recommended values, effort, creativity, length, internet and keyboard. The fine tuning is in AdvancedSettings.kt.
// Ported from Flutter: lib/screens/settings/chat_settings_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.runtime.MutableState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.FormatAlignLeft
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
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
import com.picochat.app.ui.navigation.NavController
import kotlin.math.abs

/** Creativity in words. The exact number is in the advanced settings. */
internal enum class WritingStyle(val temperature: Double, val label: String) {
    PRECISE(0.3, "style_precise"),
    BALANCED(0.7, "style_balanced"),
    CREATIVE(1.1, "style_creative");

    companion object {
        /** The closest one: the advanced settings and other versions use values in between. */
        fun current(): WritingStyle = entries.minBy { abs(it.temperature - Prefs.temperature.value) }
    }
}

@Composable
fun ChatSettingsPage(nav: NavController, tab: MutableState<String> = remember { SettingsTabs.start("chat") }) {
    var resetting by remember { mutableStateOf(false) }
    val recommended by rememberRecommended()
    val best = recommended?.forEffort
    SettingsPageFrame(nav, tr("set_chat"), tabs = "chat", tab = tab) {
        // settings-tab: answers
        if (tab.value == "answers") {
            RecommendedSection(recommended)
            SettingsSection(tr("cs_behaviour")) {
                row { EffortRow(best) }
                row {
                    SettingChoiceRow(
                        Icons.Rounded.Lightbulb, tr("opt_reasoning"),
                        listOf(autoOption()) + listOf("on", "off").map { ChoiceOption(it, tr("opt_reason_$it")) }, Prefs.reasoningMode.value,
                        onChanged = { Prefs.reasoningMode.set(it) },
                        description = tr("opt_reason_sub"),
                    )
                }
                row {
                    SettingChoiceRow(
                        Icons.Rounded.Palette, tr("cs_temperature"),
                        listOf(autoOption()) + WritingStyle.entries.map { ChoiceOption(it.name, tr(it.label)) },
                        if (Prefs.temperature.isAuto) "auto" else WritingStyle.current().name,
                        onChanged = { id -> WritingStyle.entries.firstOrNull { it.name == id }?.let { Prefs.temperature.set(it.temperature) } ?: Prefs.temperature.resetToDefault() },
                        description = tr("style_sub"),
                    )
                }
                row {
                    SettingChoiceRow(
                        Icons.Rounded.FormatAlignLeft, tr("answer_len"),
                        listOf(autoOption()) + listOf("short", "medium", "long").map { ChoiceOption(it, tr("len_$it")) }, Prefs.answerLength.value,
                        onChanged = { Prefs.answerLength.set(it) },
                        description = tr("answer_len_sub"),
                    )
                }
                row { AutoChoiceRow(Icons.Rounded.History, tr("mem_limit"), Prefs.memoryLimit, listOf(5, 15, 30, 0), best?.memories, tr("mem_limit_sub")) { if (it == 0) tr("mem_all") else "$it" } }
                row { AutoChoiceRow(Icons.Rounded.Quiz, tr("opt_follow_ups"), Prefs.followUps, listOf(true, false), best?.followUps, tr("opt_follow_ups_sub")) { tr(if (it) "opt_yes" else "opt_no") } }
            }
        }
        // settings-tab: talk
        if (tab.value == "talk") {
            SettingsSection(tr("cs_tools")) {
                row { WebModeRow() }
                switchRow(Icons.Rounded.Shield, "cs_web_ask", Prefs.webAsk)
                switchRow(Icons.Rounded.Bolt, "ctx_auto_cmd", Prefs.autoCommands)
                switchRow(Icons.Rounded.Campaign, "set_ai_say", Prefs.sayActions)
            }
            SettingsSection(tr("cs_personal")) {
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
            }
            SettingsSection(tr("cs_interface")) {
                switchRow(Icons.Rounded.Stream, "cs_stream", Prefs.streamResponses)
                switchRow(Icons.Rounded.Title, "cs_auto_title", Prefs.autoTitle)
                switchRow(Icons.AutoMirrored.Rounded.KeyboardReturn, "cs_enter", Prefs.sendOnEnter)
                row { SettingSwitchRow(Icons.AutoMirrored.Rounded.VolumeUp, tr("tools_auto_speak"), Prefs.autoSpeak.value, { Prefs.autoSpeak.set(it) }) }
            }
        }
        // settings-tab: advanced
        if (tab.value == "advanced") {
            SettingsSection(tr("adv_title")) { switchRow(Icons.Rounded.Tune, "adv_show", Prefs.advancedSettings) }
            AnimatedVisibility(Prefs.advancedSettings.value) { AdvancedSettings(best) }
            SettingsSection(tr("cs_developer")) { switchRow(Icons.Rounded.Terminal, "cs_dev", Prefs.devMode) }
            SettingsSection(tr("cs_reset")) {
                row { SettingActionRow(Icons.Rounded.RestartAlt, tr("cs_reset"), subtitle = tr("cs_reset_sub"), onClick = { resetting = true }) }
            }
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
