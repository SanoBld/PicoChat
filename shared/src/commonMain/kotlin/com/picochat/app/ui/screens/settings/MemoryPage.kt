// Personal memory (facts) and the personal context given to the AI.
// Ported from Flutter: lib/screens/settings/memory_page.dart
package com.picochat.app.ui.screens.settings

import com.picochat.app.data.store.MemoryItem
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3MenuAnchor
import com.picochat.app.ui.components.M3MenuItem
import com.picochat.app.ui.components.m3MenuAnchor
import com.picochat.app.ui.components.showM3Menu
import com.picochat.app.ui.theme.leaveOnOutsideTouch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.picochat.app.core.M3Haptic
import com.picochat.app.data.backup.BackupManager
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.ImportMemorySheet
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.navigation.NavController
import kotlinx.coroutines.launch

private enum class MemoryAsk { Add, Personal, OtherAi, Clear }

/** From this many memories, a search field helps. */
private const val SEARCH_FROM = 6

@Composable
fun MemoryPage(nav: NavController, onBack: (() -> Unit)? = { nav.pop() }) {
    val scope = rememberCoroutineScope()
    val items by MemoryStore.items.collectAsState()
    var ask by remember { mutableStateOf<MemoryAsk?>(null) }
    var edited by remember { mutableStateOf<MemoryItem?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = if (items.size < SEARCH_FROM || query.isBlank()) items else items.filter { it.text.contains(query.trim(), ignoreCase = true) }
    val importMenu = remember { M3MenuAnchor() }

    SettingsPageFrame(nav, tr("memory_title"), onBack = onBack) {
        val recommended by rememberRecommended()
        SettingsSection("") {
            row { SettingSwitchRow(Icons.Rounded.Psychology, tr("memory_enable"), Prefs.memoryEnabled.value, { Prefs.memoryEnabled.set(it) }) }
            row { PersonalContextRow { ask = MemoryAsk.Personal } }
        }
        // Everything that acts on the list sits above it, whatever its length.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            M3LabelButton(tr("mem_add_short"), onClick = { ask = MemoryAsk.Add }, modifier = Modifier.weight(1f), height = 44.dp)
            M3LabelButton(
                tr("import"),
                onClick = {
                    showM3Menu(
                        listOf(
                            listOf(
                                M3MenuItem(tr("mem_import_file"), Icons.Rounded.FileUpload, onTap = { scope.launch { importFile() } }),
                                M3MenuItem(tr("mem_import_ai"), Icons.Rounded.AutoAwesome, onTap = { ask = MemoryAsk.OtherAi }),
                            ),
                        ),
                        importMenu.rect,
                    )
                },
                modifier = Modifier.weight(1f).m3MenuAnchor(importMenu), kind = M3ButtonKind.Tonal, height = 44.dp,
            )
            M3LabelButton(
                tr("export"), onClick = { scope.launch { BackupManager.exportMemory() } },
                modifier = Modifier.weight(1f), kind = M3ButtonKind.Tonal, enabled = items.isNotEmpty(), height = 44.dp,
            )
        }
        if (items.size >= SEARCH_FROM) {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().leaveOnOutsideTouch(),
                placeholder = { Text(tr("mem_search")) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = if (query.isEmpty()) null else ({ IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, tr("close")) } }),
                singleLine = true, shape = RoundedCornerShape(28.dp),
            )
        }
        SettingsSection("${tr("mem_section")} · ${items.size}") {
            if (items.isEmpty()) row { NoMemory(tr("memory_empty")) } else if (shown.isEmpty()) row { NoMemory(tr("mem_none_found")) }
            shown.forEach { m ->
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
                            trailing = { IconButton(onClick = { delete(m) }) { Icon(Icons.Rounded.Close, tr("delete")) } },
                            onClick = { edited = m },
                        )
                    }
                }
            }
        }
        SettingsSection("") {
            row {
                AutoChoiceRow(Icons.Rounded.Numbers, tr("mem_limit"), Prefs.memoryLimit, listOf(5, 10, 15, 25, 30, 50, 0), recommended?.forEffort?.memories, tr("mem_limit_sub")) {
                    if (it == 0) tr("mem_all") else "$it"
                }
            }
            if (items.isNotEmpty()) {
                row { SettingActionRow(Icons.Rounded.DeleteSweep, tr("memory_clear"), danger = true, onClick = { ask = MemoryAsk.Clear }) }
            }
        }
    }

    edited?.let { m ->
        MemoryDialog(tr("mem_edit"), m.text, onSave = { MemoryStore.edit(m.id, it) }) { edited = null }
    }
    when (ask) {
        MemoryAsk.Add -> MemoryDialog(tr("memory_add"), "", onSave = { MemoryStore.add(it) }) { ask = null }
        MemoryAsk.Personal -> PersonalContextSheet { ask = null }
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

private fun delete(item: MemoryItem) {
    val index = MemoryStore.items.value.indexOfFirst { it.id == item.id }
    MemoryStore.remove(item.id)
    M3Overlay.offerUndo(tr("mem_deleted"), tr("undo")) { MemoryStore.restore(item, index) }
}

@Composable
private fun NoMemory(text: String) {
    val s = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        M3CookieBadge(s.surfaceContainerHighest, size = 72.dp) { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(32.dp), tint = s.primary) }
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant)
    }
}

/** Writes a new memory or changes one. */
@Composable
private fun MemoryDialog(title: String, current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Psychology, null) },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth().leaveOnOutsideTouch(),
                minLines = 1, maxLines = 4, shape = RoundedCornerShape(20.dp),
            )
        },
        confirmButton = {
            M3DialogButtons(
                tr("cancel"), onDismiss,
                tr("save"), {
                    onSave(text)
                    onDismiss()
                },
                confirmEnabled = text.trim().length >= 3,
            )
        },
    )
}

/** Reads a chat or a memory file and says how it went. Nothing is said when the person cancels. */
private suspend fun importFile() {
    try {
        if (BackupManager.importFile() != null) M3Overlay.toast(tr("imported"), M3Haptic.Success)
    } catch (_: BackupManager.InvalidFile) {
        M3Overlay.toast(tr("import_failed"), M3Haptic.Error)
    }
}
