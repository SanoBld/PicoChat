// Android assistant: which AI answers, how to turn it on, lock screen and circle to search.
// Ported from Flutter: lib/screens/settings/assistant_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.runtime.MutableState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assistant
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.core.AppVisibility
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.ModelManager
import com.picochat.app.l10n.tr
import com.picochat.app.platform.AssistantRole
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.makerLogo
import com.picochat.app.ui.navigation.NavController

@Composable
fun AssistantPage(nav: NavController, tab: MutableState<String> = remember { SettingsTabs.start("assistant") }) {
    val installed by ModelManager.installed.collectAsState()
    val accounts by CloudStore.accounts.collectAsState()
    val cloud = if (Prefs.cloudEnabled.value && accounts.isNotEmpty()) CloudStore.chatModels() else emptyList()
    val options = listOf(ChoiceOption("", tr("cs_assist_same"))) +
        installed.map { ChoiceOption(it.id, it.displayName, Icons.Rounded.Smartphone, makerLogo(it.displayName)) } +
        cloud.map { ChoiceOption(it.id, it.displayName, Icons.Rounded.Cloud, makerLogo(it.info.id) ?: it.provider.logo) }
    val voice = rememberVoiceModels()
    val chosen = Prefs.assistModel.value
    // Read again when the person comes back from the Android settings
    val visible by AppVisibility.visible.collectAsState()
    val held = remember(visible) { AssistantRole.held() }

    SettingsPageFrame(nav, tr("set_assistant"), tabs = "assistant", tab = tab) {
        // settings-tab: assistant
        if (tab.value == "assistant") {
            if (AssistantRole.supported) {
                SettingsSection(tr("as_role"), footer = tr("as_role_foot")) {
                    row {
                        SettingTile(
                            title = tr(if (held) "as_role_on" else "as_role_off"),
                            icon = if (held) Icons.Rounded.CheckCircle else Icons.Rounded.Assistant,
                            subtitle = tr(if (held) "as_role_on_sub" else "as_role_off_sub"),
                            trailing = {
                                M3LabelButton(
                                    tr(if (held) "as_role_change" else "as_role_choose"), AssistantRole::openSettings,
                                    kind = if (held) M3ButtonKind.Tonal else M3ButtonKind.Filled, height = 40.dp,
                                )
                            },
                        )
                    }
                }
            }
            SettingsSection(tr("cs_assistant")) {
                row {
                    SettingSwitchRow(
                        Icons.Rounded.RecordVoiceOver, tr("as_talk"), Prefs.assistTalk.value, { Prefs.assistTalk.set(it) },
                        subtitle = tr("as_talk_sub"),
                    )
                }
                row {
                    SettingChoiceRow(
                        Icons.Rounded.Assistant, tr("cs_assist_model"), options,
                        // A model that was deleted since: the assistant uses the one of the app.
                        value = if (options.any { it.id == chosen }) chosen else "",
                        onChanged = { Prefs.assistModel.set(it) },
                        description = tr("cs_assist_model_sub"),
                    )
                }
            }
            SettingsSection(tr("as_howto")) {
                (1..3).forEach { n -> row { Step(n, tr("as_s$n")) } }
            }
            SettingsSection(tr("set_assistant")) {
                row { SettingTile(title = tr("as_lens_t"), icon = Icons.Rounded.Gesture, subtitle = tr("as_lens_s")) }
                row { SettingTile(title = tr("as_lock_t"), icon = Icons.Rounded.Lock, subtitle = tr("as_lock_s")) }
                row { SettingTile(title = tr("as_hist_t"), icon = Icons.Rounded.History, subtitle = tr("as_hist_s")) }
            }
        }
        // settings-tab: voice
        if (tab.value == "voice") SettingsSection(tr("voice_section")) { voiceModelsRows(voice) }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    val s = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).background(s.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Text("$n", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold, color = s.onPrimaryContainer)
        }
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}
