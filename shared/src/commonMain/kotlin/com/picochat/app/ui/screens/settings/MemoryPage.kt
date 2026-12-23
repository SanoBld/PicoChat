// Personal memory (facts) and the instructions given to the AI.
// Ported from Flutter: lib/screens/settings/memory_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.picochat.app.data.backup.BackupManager
import com.picochat.app.data.store.DEFAULT_SYSTEM_PROMPT
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.ImportMemorySheet
import com.picochat.app.ui.components.M3Chip
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.navigation.NavController
import kotlinx.coroutines.launch

private enum class MemoryAsk { Add, Instructions, OtherAi, Clear }

@Composable
fun MemoryPage(nav: NavController, onBack: (() -> Unit)? = { nav.pop() }) {
    val scope = rememberCoroutineScope()
    val items by MemoryStore.items.collectAsState()
    var ask by remember { mutableStateOf<MemoryAsk?>(null) }
    val prompt = Prefs.systemPrompt.value
    val own = prompt.takeIf { it.isNotBlank() && it != DEFAULT_SYSTEM_PROMPT }

    SettingsPageFrame(nav, tr("memory_title"), onBack = onBack) {
        SettingsStatusCard(
            on = Prefs.memoryEnabled.value,
            title = tr("memory_enable"),
            subtitle = tr("memory_enable_sub"),
            iconOn = Icons.Rounded.Psychology,
            iconOff = Icons.Rounded.Psychology,
            pill = "${items.size}",
        )
        SettingsSection(tr("memory_title")) {
            row { SettingSwitchRow(Icons.Rounded.Psychology, tr("memory_enable"), Prefs.memoryEnabled.value, { Prefs.memoryEnabled.set(it) }) }
            row {
                SettingChoiceRow(
                    Icons.Rounded.Numbers, tr("mem_limit"),
                    options = listOf(5, 10, 15, 25, 30, 50, 0).map { ChoiceOption("$it", if (it == 0) tr("mem_all") else "$it") },
                    value = "${Prefs.memoryLimit.value}",
                    onChanged = { Prefs.memoryLimit.set(it.toInt()) },
                    description = tr("mem_limit_sub"),
                )
            }
            row { SettingActionRow(Icons.Rounded.Tune, tr("ai_style"), subtitle = own ?: tr("inst_none"), onClick = { ask = MemoryAsk.Instructions }) }
        }
        SettingsSection("${tr("mem_section")} · ${items.size}") {
            row { SettingActionRow(Icons.Rounded.Add, tr("memory_add"), onClick = { ask = MemoryAsk.Add }) }
            if (items.isEmpty()) row { NoMemory() }
            items.forEach { m ->
                row {
                    key(m.id) {
                        val s = MaterialTheme.colorScheme
                        SettingTile(
                            title = m.text,
                            leading = {
                                M3CookieBadge(s.tertiaryContainer, size = 34.dp) {
                                    Icon(Icons.Rounded.Bookmark, null, Modifier.size(16.dp), tint = s.onTertiaryContainer)
                                }
                            },
                            trailing = { IconButton(onClick = { MemoryStore.remove(m.id) }) { Icon(Icons.Rounded.Close, tr("delete")) } },
                        )
                    }
                }
            }
        }
        SettingsSection("${tr("import")} / ${tr("export")}") {
            row { SettingActionRow(Icons.Rounded.AutoAwesome, tr("im_btn"), onClick = { ask = MemoryAsk.OtherAi }) }
            row {
                SettingActionRow(
                    Icons.Rounded.FileUpload, tr("import"),
                    onClick = { scope.launch { importFile() } },
                )
            }
            row { SettingActionRow(Icons.Rounded.FileDownload, tr("export"), onClick = { scope.launch { BackupManager.exportMemory() } }, enabled = items.isNotEmpty()) }
            if (items.isNotEmpty()) {
                row { SettingActionRow(Icons.Rounded.DeleteSweep, tr("memory_clear"), danger = true, onClick = { ask = MemoryAsk.Clear }) }
            }
        }
    }

    when (ask) {
        MemoryAsk.Add -> AddMemoryDialog { ask = null }
        MemoryAsk.Instructions -> InstructionsSheet(own.orEmpty()) { ask = null }
        MemoryAsk.OtherAi -> ImportMemorySheet { ask = null }
        MemoryAsk.Clear -> AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text(tr("memory_clear")) },
            text = { Text("${tr("mem_section")} · ${items.size}") },
            confirmButton = {
                M3DialogButtons(
                    tr("cancel"), { ask = null },
                    tr("delete"), {
                        MemoryStore.clear()
                        ask = null
                    },
                    destructive = true,
                )
            },
        )
        null -> Unit
    }
}

@Composable
private fun NoMemory() {
    val s = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        M3CookieBadge(s.surfaceContainerHighest, size = 72.dp) { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(32.dp), tint = s.primary) }
        Text(tr("memory_empty"), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant)
    }
}

@Composable
private fun AddMemoryDialog(onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Psychology, null) },
        title = { Text(tr("memory_add")) },
        text = {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 1, maxLines = 3, shape = RoundedCornerShape(20.dp))
        },
        confirmButton = {
            M3DialogButtons(
                tr("cancel"), onDismiss,
                tr("save"), {
                    MemoryStore.add(text)
                    onDismiss()
                },
                confirmEnabled = text.isNotBlank(),
            )
        },
    )
}

/** How the AI should answer, with ready-made sentences to add. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InstructionsSheet(current: String, onDismiss: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    var text by rememberSaveable { mutableStateOf(current) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = s.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("ai_style"), Modifier.weight(1f), style = t.titleLarge, fontWeight = FontWeight.ExtraBold)
                    M3Chip(tr("inst_reset"), selected = false, onSelected = { text = "" })
                }
                Text(tr("inst_sub"), style = t.bodySmall, color = s.onSurfaceVariant)
            }
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(),
                placeholder = { Text(tr("cs_system_prompt_hint")) },
                minLines = 5, maxLines = 10, shape = RoundedCornerShape(24.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..5).map { tr("inst_s$it") }.forEach { line ->
                    M3Chip(line, selected = line in text, onSelected = { add ->
                        text = if (add) (text.trim() + "\n" + line).trim() else text.replace(line, "").replace("\n\n", "\n").trim()
                    })
                }
            }
            M3DialogButtons(
                tr("cancel"), onDismiss,
                tr("save"), {
                    Prefs.systemPrompt.set(text.trim().ifEmpty { DEFAULT_SYSTEM_PROMPT })
                    onDismiss()
                },
            )
        }
    }
}

/** Reads a chat or a memory file and says how it went. Nothing is said when the person cancels. */
private suspend fun importFile() {
    try {
        if (BackupManager.importFile() != null) M3Overlay.toast(tr("imported"))
    } catch (_: BackupManager.InvalidFile) {
        M3Overlay.toast(tr("import_failed"))
    }
}
