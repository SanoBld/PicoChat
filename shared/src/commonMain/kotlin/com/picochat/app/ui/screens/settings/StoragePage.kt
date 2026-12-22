package com.picochat.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FormatPaint
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.picochat.app.core.tx
import com.picochat.app.data.model.formatBytes
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.domain.ModelManager
import com.picochat.app.domain.ResetManager
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.navigation.NavController

private enum class Confirm(val titleKey: String) {
    CHATS("st_clear_chats"),
    APPEARANCE("reset_appearance"),
    ALL("reset_all"),
}

/** Space used, clean-up and reset. */
@Composable
fun StoragePage(nav: NavController) {
    val installed by ModelManager.installed.collectAsState()
    val chats by ChatStore.chats.collectAsState()
    var confirm by remember { mutableStateOf<Confirm?>(null) }

    SettingsPageFrame(nav, tr("set_storage")) {
        SettingsSection(tr("set_storage"), footer = tr("set_storage_sub")) {
            row {
                SettingTile(
                    title = tr("nav_models"),
                    icon = Icons.Rounded.Memory,
                    trailing = { ValuePill("${installed.size} · ${formatBytes(installed.sumOf { it.sizeBytes })}") },
                )
            }
            row {
                SettingTile(
                    title = tr("nav_chats"),
                    icon = Icons.Rounded.Forum,
                    trailing = { ValuePill("${chats.size}") },
                )
            }
        }
        SettingsSection(tx("set_grp_data")) {
            row {
                SettingActionRow(
                    icon = Icons.Rounded.CleaningServices,
                    title = tr("st_clear_partials"),
                    subtitle = tr("st_clear_partials_sub"),
                    onClick = { ModelManager.clearPartials() },
                )
            }
            row {
                SettingActionRow(
                    icon = Icons.Rounded.DeleteSweep,
                    title = tr("st_clear_chats"),
                    danger = true,
                    enabled = chats.isNotEmpty(),
                    onClick = { confirm = Confirm.CHATS },
                )
            }
        }
        SettingsSection(tr("set_danger")) {
            row {
                SettingActionRow(
                    icon = Icons.Rounded.FormatPaint,
                    title = tr("reset_appearance"),
                    subtitle = tr("reset_appearance_sub"),
                    onClick = { confirm = Confirm.APPEARANCE },
                )
            }
            row {
                SettingActionRow(
                    icon = Icons.Rounded.DeleteForever,
                    title = tr("reset_all"),
                    subtitle = tr("reset_all_sub"),
                    danger = true,
                    onClick = { confirm = Confirm.ALL },
                )
            }
        }
    }

    confirm?.let { ConfirmDialog(it) { confirm = null } }
}

@Composable
private fun ConfirmDialog(what: Confirm, onDismiss: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(what.titleKey)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    when (what) {
                        Confirm.CHATS -> tr("st_clear_chats_q")
                        Confirm.APPEARANCE -> tr("reset_settings_body")
                        Confirm.ALL -> tr("reset_all_1") + "\n\n" + tr("reset_all_2")
                    },
                )
                if (what == Confirm.ALL) {
                    Text(tr("reset_all_3"), style = MaterialTheme.typography.labelLarge)
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = it },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            M3DialogButtons(
                dismissLabel = tr("cancel"),
                onDismiss = onDismiss,
                confirmLabel = if (what == Confirm.APPEARANCE) tr("inst_reset") else tr("delete"),
                confirmEnabled = what != Confirm.ALL || typed == "RESET",
                destructive = what != Confirm.APPEARANCE,
                onConfirm = {
                    when (what) {
                        Confirm.CHATS -> ResetManager.eraseChats()
                        Confirm.APPEARANCE -> Prefs.resetAppearance()
                        Confirm.ALL -> ResetManager.resetAll()
                    }
                    onDismiss()
                },
            )
        },
    )
}
