package com.picochat.app.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.picochat.app.AppContainer
import com.picochat.app.core.text
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3EmptyState
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.navigation.NavController
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.put

/** What the assistant remembers: on or off, how much, and the list itself. */
@Composable
fun MemoryPage(nav: NavController) {
    val settings = AppContainer.instance.settings
    val enabled by settings.collectAsState(Prefs.memoryEnabled)
    val limit by settings.collectAsState(Prefs.memoryLimit)
    val items by MemoryStore.items.collectFlowAsState()
    var text by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }

    SettingsPageFrame(nav, tr("memory_title")) {
        SettingsSection(tr("memory_title")) {
            row {
                SettingSwitchRow(
                    Icons.Rounded.Psychology, tr("memory_enable"), enabled,
                    { settings.put(Prefs.memoryEnabled, it) },
                    subtitle = tr("memory_enable_sub"),
                )
            }
            row {
                SettingChoiceRow(
                    icon = Icons.Rounded.FormatListNumbered,
                    title = tr("mem_limit"),
                    description = tr("mem_limit_sub"),
                    options = listOf(10, 25, 50, 0).map { ChoiceOption("$it", if (it == 0) tr("mem_all") else "$it") },
                    value = "$limit",
                    onChanged = { settings.put(Prefs.memoryLimit, it.toInt()) },
                )
            }
        }
        SettingsSection(tr("memory_add")) {
            row {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                    SettingField(tr("memory_add"), text) { text = it }
                    M3LabelButton(
                        label = tr("memory_add"),
                        onClick = { if (MemoryStore.add(text)) text = "" },
                        modifier = Modifier.padding(end = 16.dp, bottom = 14.dp),
                        icon = Icons.Rounded.Add,
                        enabled = text.isNotBlank(),
                        height = 48.dp,
                    )
                }
            }
        }
        SettingsSection(tr("mem_section")) {
            if (items.isEmpty()) {
                row { M3EmptyState(Icons.Rounded.Psychology, tr("memory_empty")) }
            }
            for (m in items) {
                row {
                    SettingTile(
                        title = m.text,
                        trailing = {
                            IconButton(onClick = { MemoryStore.remove(m.id) }) { Icon(Icons.Rounded.Close, contentDescription = tr("delete")) }
                        },
                    )
                }
            }
            if (items.isNotEmpty()) {
                row {
                    SettingActionRow(Icons.Rounded.DeleteSweep, tr("memory_clear"), danger = true, onClick = { confirm = true })
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(tr("memory_clear")) },
            confirmButton = {
                M3DialogButtons(
                    dismissLabel = tr("cancel"),
                    onDismiss = { confirm = false },
                    confirmLabel = tr("delete"),
                    destructive = true,
                    onConfirm = { MemoryStore.clear(); confirm = false },
                )
            },
        )
    }
}
