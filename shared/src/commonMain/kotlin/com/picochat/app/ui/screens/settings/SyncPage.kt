// Sync between the person's own devices: group code, devices, what to sync.
// Ported from Flutter: lib/screens/settings/sync_page.dart, sync_widgets.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncDisabled
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.picochat.app.data.sync.ALL_CATS
import com.picochat.app.data.sync.CAT_APPEARANCE
import com.picochat.app.data.sync.CAT_CHATS
import com.picochat.app.data.sync.CAT_MEMORY
import com.picochat.app.data.sync.SyncService
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.QrCode
import com.picochat.app.ui.components.TintPill
import com.picochat.app.ui.navigation.NavController
import kotlinx.coroutines.launch

/** Icon and translation key of a category ("cat_chats", with its description in "cat_chats_sub"). */
internal fun categoryOf(cat: String): Pair<ImageVector, String> = when (cat) {
    CAT_CHATS -> Icons.Rounded.Forum to "cat_chats"
    CAT_MEMORY -> Icons.Rounded.Psychology to "cat_memory"
    CAT_APPEARANCE -> Icons.Rounded.Palette to "cat_appearance"
    else -> Icons.Rounded.Tune to "cat_behavior"
}

/** One line per category of [cats] with a tick. [counts] shows how many items each one holds. */
fun SettingsSectionScope.categoryRows(selected: Set<String>, cats: List<String> = ALL_CATS, counts: Map<String, Int>? = null, onChanged: (Set<String>) -> Unit) {
    cats.forEach { c ->
        row { CategoryRow(c, c in selected, counts?.let { it[c] ?: 0 }) { on -> onChanged(if (on) selected + c else selected - c) } }
    }
}

@Composable
internal fun CategoryRow(cat: String, checked: Boolean, count: Int?, onChecked: (Boolean) -> Unit) {
    val (icon, key) = categoryOf(cat)
    SettingTile(
        title = tr(key),
        icon = icon,
        subtitle = if (count == null) tr("${key}_sub") else "${tr("${key}_sub")} · $count",
        trailing = { Checkbox(checked, onCheckedChange = onChecked) },
        onClick = { onChecked(!checked) },
    )
}

@Composable
fun SyncPage(nav: NavController) {
    val scope = rememberCoroutineScope()
    val state by SyncService.state.collectAsState()
    val connected = state.devices.count { it.connected }
    val supported = SyncService.supported
    val configured = supported && state.enabled && state.secret.isNotEmpty()
    val on = configured && connected > 0
    var leaving by remember { mutableStateOf(false) }

    SettingsPageFrame(nav, tr("sync_title")) {
        SettingsStatusCard(
            on = on,
            title = when {
                !supported -> tr("sync_title")
                on -> tr("sync_status_on", mapOf("n" to "$connected"))
                configured -> tr("sync_status_wait")
                else -> tr("sync_status_off")
            },
            subtitle = tr(
                when {
                    !supported -> "sync_unsupported"
                    on -> "sync_status_sub_on"
                    configured -> "sync_status_sub_wait"
                    else -> "sync_status_sub_off"
                },
            ),
            iconOn = Icons.Rounded.Sync,
            iconOff = Icons.Rounded.SyncDisabled,
            pill = if (on) "$connected" else null,
        )
        if (!supported) return@SettingsPageFrame
        val note = tr("sync_note", mapOf("p" to "${state.port ?: SyncService.PORT}"))
        if (state.secret.isEmpty()) {
            SettingsSection(tr("sync_setup"), footer = note) { row { SyncPairPanel(Modifier.padding(16.dp)) } }
            return@SettingsPageFrame
        }
        SettingsSection(tr("sync_this")) {
            row {
                SettingSwitchRow(
                    Icons.Rounded.Sync, tr("sync_enable"), state.enabled, { v -> scope.launch { SyncService.setEnabled(v) } },
                    subtitle = tr("sync_enable_sub"),
                )
            }
            row { SettingTextRow(Icons.Rounded.Devices, tr("sync_name"), "", state.deviceName, { v -> scope.launch { SyncService.setName(v) } }) }
        }
        SettingsSection(tr("sync_devices")) {
            if (state.devices.isEmpty()) {
                row {
                    SettingTile(
                        title = tr("sync_waiting"), icon = Icons.Rounded.Radar,
                        subtitle = state.lastError?.let { tr("sync_error", mapOf("e" to it)) },
                    )
                }
            }
            state.devices.forEach { d ->
                row {
                    val s = MaterialTheme.colorScheme
                    SettingTile(
                        title = d.name,
                        leading = {
                            Icon(
                                if (d.connected) Icons.Rounded.CheckCircle else Icons.Rounded.Radar, null,
                                Modifier.padding(4.dp).size(24.dp), tint = if (d.connected) s.primary else s.onSurfaceVariant,
                            )
                        },
                        subtitle = tr(if (d.connected) "sync_connected" else "sync_nearby"),
                    )
                }
            }
        }
        SettingsSection(tr("sync_what")) {
            ALL_CATS.forEach { c ->
                row {
                    val (icon, key) = categoryOf(c)
                    SettingSwitchRow(icon, tr(key), c in state.cats, { v -> scope.launch { SyncService.setCategory(c, v) } }, subtitle = tr("${key}_sub"))
                }
            }
            row {
                SettingSwitchRow(
                    Icons.Rounded.Bolt, tr("sync_live"), state.live, { v -> scope.launch { SyncService.setLive(v) } },
                    subtitle = tr("sync_live_sub"),
                )
            }
        }
        SettingsSection(tr("sync_group"), footer = note) {
            row { SyncCodeCard(Modifier.padding(12.dp)) }
            row {
                SettingTextRow(
                    Icons.Rounded.Lan, tr("sync_ip"), tr("sync_ip_hint"), "",
                    onChanged = { v -> scope.launch { if (!SyncService.connectTo(v)) M3Overlay.toast(tr("sync_ip_fail")) } },
                )
            }
            row {
                SettingActionRow(
                    Icons.AutoMirrored.Rounded.Logout, tr("sync_leave"),
                    subtitle = tr("sync_leave_sub"), danger = true, onClick = { leaving = true },
                )
            }
        }
    }
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text(tr("sync_leave")) },
            text = { Text(tr("sync_leave_q")) },
            confirmButton = {
                M3DialogButtons(
                    tr("cancel"), { leaving = false },
                    tr("sync_leave"), {
                        leaving = false
                        scope.launch { SyncService.leaveGroup() }
                    },
                    destructive = true,
                )
            },
        )
    }
}

/** The group code, big, with a copy button and a QR code that opens below it. */
@Composable
fun SyncCodeCard(modifier: Modifier = Modifier) {
    val state by SyncService.state.collectAsState()
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val code = SyncService.formattedSecret
    val soft = s.onPrimaryContainer.copy(alpha = 0.8f)
    var qr by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(s.primaryContainer).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(tr("sync_code_t"), style = t.labelLarge, fontWeight = FontWeight.Bold, color = s.onPrimaryContainer)
        SelectionContainer {
            Text(
                code, style = t.titleLarge, fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp, color = s.onPrimaryContainer,
            )
        }
        Text(tr("sync_code_s"), style = t.bodySmall, color = soft)
        AnimatedVisibility(qr) {
            Column(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Always dark on white: cameras do not read an inverted code well.
                Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White).padding(14.dp)) {
                    QrCode(state.secret, Color.Black, Modifier.size(190.dp))
                }
                Text(tr("sync_qr_hint"), textAlign = TextAlign.Center, style = t.bodySmall, color = soft)
            }
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TintPill(tr("sync_copy"), Icons.Rounded.ContentCopy, s.primary, s.onPrimary) { M3Overlay.copy(code, tr("sync_copied")) }
            TintPill(
                tr(if (qr) "sync_qr_hide" else "sync_qr_show"), if (qr) Icons.Rounded.ExpandLess else Icons.Rounded.QrCode2,
                s.onPrimaryContainer.copy(alpha = 0.1f), s.onPrimaryContainer,
            ) { qr = !qr }
        }
    }
}

/** First step of sync: create a group, or join the one made on another device. Once in a group it shows the code. */
@Composable
fun SyncPairPanel(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val state by SyncService.state.collectAsState()
    if (state.secret.isNotEmpty()) return SyncCodeCard(modifier)
    var code by rememberSaveable { mutableStateOf("") }
    var joining by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(false) }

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

    fun join() = run { wrong = !SyncService.joinGroup(code) }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        M3LabelButton(tr("sync_create"), { run { SyncService.createGroup() } }, icon = Icons.Rounded.AddLink, expand = true, loading = busy && !joining)
        M3LabelButton(tr("sync_join"), { joining = !joining }, kind = M3ButtonKind.Tonal, icon = Icons.AutoMirrored.Rounded.Login, expand = true)
        AnimatedVisibility(joining) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = {
                        code = it
                        wrong = false
                    },
                    placeholder = { Text("XXXX-XXXX-XXXX-XXXX") },
                    singleLine = true,
                    isError = wrong,
                    supportingText = if (wrong) ({ Text(tr("sync_bad_code")) }) else null,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { join() }),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                M3LabelButton(tr("sync_join_go"), ::join, icon = Icons.Rounded.Check, expand = true, loading = busy, enabled = code.isNotBlank())
            }
        }
    }
}
