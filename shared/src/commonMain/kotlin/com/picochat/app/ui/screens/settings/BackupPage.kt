// Backup: pick what goes in the file (chats, memory, appearance, behaviour), and what to restore from one.
// Ported from Flutter: lib/screens/settings/backup_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.picochat.app.core.M3Haptic
import com.picochat.app.data.backup.BackupManager
import com.picochat.app.data.sync.SyncCategory
import com.picochat.app.data.sync.SyncData
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.navigation.NavController
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** A file the person chose, and how many items it holds per category. */
private class PickedBackup(val data: JsonObject, val counts: Map<String, Int>)

@Composable
fun BackupPage(nav: NavController) {
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(SyncCategory.all.toSet()) }
    var busy by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<PickedBackup?>(null) }

    fun run(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                work()
            } finally {
                busy = false
            }
        }
    }

    SettingsPageFrame(nav, tr("bk_title")) {
        SettingsSection(tr("bk_export")) {
            categoryRows(selected) { selected = it }
            row {
                M3LabelButton(
                    tr("bk_make"),
                    onClick = { run { if (BackupManager.exportSelected(selected)) M3Overlay.toast(tr("bk_done"), M3Haptic.Success) } },
                    modifier = Modifier.padding(16.dp),
                    icon = Icons.Rounded.FileDownload,
                    expand = true,
                    loading = busy,
                    enabled = selected.isNotEmpty(),
                )
            }
        }
        SettingsSection(tr("bk_import"), footer = tr("bk_note")) {
            row {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tr("bk_import_note"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    M3LabelButton(
                        tr("bk_choose"),
                        onClick = {
                            run {
                                try {
                                    val data = BackupManager.pickBackup() ?: return@run // cancelled
                                    val counts = SyncData.peek(data)
                                    if (counts.isEmpty()) M3Overlay.toast(tr("bk_invalid"), M3Haptic.Error) else picked = PickedBackup(data, counts)
                                } catch (_: BackupManager.InvalidFile) {
                                    M3Overlay.toast(tr("bk_invalid"), M3Haptic.Error)
                                }
                            }
                        },
                        kind = M3ButtonKind.Tonal,
                        icon = Icons.Rounded.FileUpload,
                        expand = true,
                        enabled = !busy,
                    )
                }
            }
        }
    }

    picked?.let { file ->
        val present = SyncCategory.all.filter { it in file.counts }
        var restore by remember(file) { mutableStateOf(present.toSet()) }
        AlertDialog(
            onDismissRequest = { picked = null },
            icon = { Icon(Icons.Rounded.SettingsBackupRestore, null) },
            title = { Text(tr("bk_pick")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    present.forEach { c ->
                        CategoryRow(c, c in restore, file.counts[c]) { on -> restore = if (on) restore + c else restore - c }
                    }
                }
            },
            confirmButton = {
                M3DialogButtons(
                    tr("cancel"), { picked = null },
                    tr("bk_restore"), {
                        picked = null
                        run {
                            BackupManager.restoreSelected(file.data, restore)
                            M3Overlay.toast(tr("bk_restored"), M3Haptic.Success)
                        }
                    },
                    confirmEnabled = restore.isNotEmpty(),
                )
            },
        )
    }
}
