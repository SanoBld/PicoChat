// Android assistant: which AI answers, how to turn it on, lock screen and circle to search.
// Ported from Flutter: lib/screens/settings/assistant_page.dart
package com.picochat.app.ui.screens.settings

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
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.ModelManager
import com.picochat.app.l10n.tr
import com.picochat.app.ui.navigation.NavController

@Composable
fun AssistantPage(nav: NavController) {
    val installed by ModelManager.installed.collectAsState()
    val accounts by CloudStore.accounts.collectAsState()
    val cloud = if (Prefs.cloudEnabled.value && accounts.isNotEmpty()) CloudStore.chatModels() else emptyList()
    val options = listOf(ChoiceOption("", tr("cs_assist_same"))) +
        installed.map { ChoiceOption(it.id, it.displayName, Icons.Rounded.Smartphone) } +
        cloud.map { ChoiceOption(it.id, it.displayName, Icons.Rounded.Cloud) }
    val chosen = Prefs.assistModel.value

    SettingsPageFrame(nav, tr("set_assistant")) {
        SettingsSection(tr("cs_assistant")) {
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
