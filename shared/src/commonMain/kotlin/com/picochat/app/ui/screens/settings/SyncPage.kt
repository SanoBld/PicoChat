// Sync between the person's own devices: group code, devices, what to sync.
// Ported from Flutter: lib/screens/settings/sync_page.dart, sync_widgets.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.runtime.MutableState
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
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LaptopWindows
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncDisabled
import androidx.compose.material.icons.rounded.TabletAndroid
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.picochat.app.core.M3Haptic
import com.picochat.app.data.sync.SyncCategory
import com.picochat.app.data.sync.SyncConfig
import com.picochat.app.data.sync.SyncDevice
import com.picochat.app.data.sync.SyncDirection
import com.picochat.app.data.sync.SyncKind
import com.picochat.app.data.sync.SyncService
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.QrCode
import com.picochat.app.ui.components.TintPill
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.util.nowMillis
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Icon and translation key of a category ("cat_chats", with its description in "cat_chats_sub"). */
internal fun categoryOf(cat: String): Pair<ImageVector, String> = when (cat) {
    SyncCategory.CHATS -> Icons.Rounded.Forum to "cat_chats"
    SyncCategory.MEMORY -> Icons.Rounded.Psychology to "cat_memory"
    SyncCategory.APPEARANCE -> Icons.Rounded.Palette to "cat_appearance"
    else -> Icons.Rounded.Tune to "cat_behavior"
}

// settings-tab: content
/** One line per category of [cats] with a tick. [counts] shows how many items each one holds. */
fun SettingsSectionScope.categoryRows(selected: Set<String>, cats: List<String> = SyncCategory.all, counts: Map<String, Int>? = null, onChanged: (Set<String>) -> Unit) {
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

private fun kindIcon(kind: String): ImageVector = when (kind) {
    SyncKind.PHONE -> Icons.Rounded.Smartphone
    SyncKind.TABLET -> Icons.Rounded.TabletAndroid
    SyncKind.LAPTOP -> Icons.Rounded.LaptopWindows
    SyncKind.COMPUTER -> Icons.Rounded.DesktopWindows
    else -> Icons.Rounded.Devices
}

/** Minutes before the access closes by itself, null when it does not. */
@Composable
private fun minutesLeft(until: Long): Int? {
    if (until <= 0L) return null
    var now by remember(until) { mutableStateOf(nowMillis()) }
    LaunchedEffect(until) {
        while (true) {
            now = nowMillis()
            delay(5.seconds)
        }
    }
    return ((until - now + 59_999) / 60_000).toInt().coerceAtLeast(1)
}

// settings-tab: -
@Composable
fun SyncPage(nav: NavController, tab: MutableState<String> = remember { SettingsTabs.start("sync") }) {
    val state by SyncService.config.collectAsState()
    if (state.secret.isEmpty()) return SettingsPageFrame(nav, tr("sync_title")) {
        SyncStatus(state, 0)
        SettingsSection(tr("sync_setup"), footer = tr("sync_note", mapOf("p" to "${SyncService.PORT}"))) { row { SyncPairPanel(Modifier.padding(16.dp)) } }
    }
    val scope = rememberCoroutineScope()
    val devices by SyncService.devices.collectAsState()
    val port by SyncService.port.collectAsState()
    var leaving by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    val left = minutesLeft(state.openUntil)

    SettingsPageFrame(nav, tr("sync_title"), tabs = "sync", tab = tab) {
        SyncStatus(state, devices.count { it.connected })
        // settings-tab: devices
        if (tab.value == "devices") {
            SettingsSection("") {
                row {
                    SettingSwitchRow(
                        Icons.Rounded.Sync, tr("sync_enable"), state.enabled, { v -> scope.launch { SyncService.setEnabled(v) } },
                        subtitle = tr("sync_enable_sub"),
                    )
                }
                if (!state.enabled) return@SettingsSection
                row {
                    SettingSwitchRow(
                        if (state.open) Icons.Rounded.LockOpen else Icons.Rounded.Lock, tr("sync_open"), state.open,
                        { v -> scope.launch { SyncService.setOpen(v) } },
                        subtitle = when {
                            !state.open -> tr("sync_open_off")
                            left != null -> tr("sync_open_left", mapOf("n" to "$left"))
                            else -> tr("sync_open_on")
                        },
                    )
                }
                if (state.open) row { SyncCodeCard(Modifier.padding(12.dp)) }
            }
            SyncDevicesSection(state, devices) { removing = it }
        }
        // settings-tab: content
        if (tab.value == "content") {
            SettingsSection(tr("sync_what")) {
                SyncCategory.all.forEach { c ->
                    row {
                        val (icon, key) = categoryOf(c)
                        SettingSwitchRow(icon, tr(key), c in state.categories, { v -> SyncService.setCategory(c, v) }, subtitle = tr("${key}_sub"))
                    }
                }
            }
            SyncCustomSection(state)
        }
        // settings-tab: network
        if (tab.value == "network") {
            SettingsSection(tr("sync_group"), footer = tr("sync_note", mapOf("p" to "${port ?: SyncService.PORT}"))) {
                if (state.enabled && state.open) {
                    row {
                        SettingTextRow(
                            Icons.Rounded.Lan, tr("sync_ip"), tr("sync_ip_hint"), "",
                            onChanged = { v -> scope.launch { if (!SyncService.connectTo(v)) M3Overlay.toast(tr("sync_ip_fail"), M3Haptic.Error) } },
                        )
                    }
                }
                row {
                    SettingActionRow(
                        Icons.AutoMirrored.Rounded.Logout, tr("sync_leave"),
                        subtitle = tr("sync_leave_sub"), danger = true, onClick = { leaving = true },
                    )
                }
            }
        }
    }
    if (leaving) {
        SyncConfirm(tr("sync_leave"), tr("sync_leave_q"), tr("sync_leave"), { leaving = false }) { scope.launch { SyncService.leaveGroup() } }
    }
    removing?.let { id ->
        val name = state.known[id]?.name ?: devices.firstOrNull { it.id == id }?.name.orEmpty()
        SyncConfirm(tr("sync_remove_t", mapOf("name" to name)), tr("sync_remove_q"), tr("sync_remove"), { removing = null }) { scope.launch { SyncService.removeDevice(id) } }
    }
}

// settings-tab: devices
@Composable
private fun SyncStatus(state: SyncConfig, connected: Int) {
    val configured = state.enabled && state.secret.isNotEmpty()
    val on = configured && connected > 0
    SettingsStatusCard(
        on = on,
        title = when {
            on -> tr("sync_status_on", mapOf("n" to "$connected"))
            !configured -> tr("sync_status_off")
            !state.open -> tr("sync_status_closed")
            else -> tr("sync_status_wait")
        },
        subtitle = tr(
            when {
                on -> "sync_status_sub_on"
                state.secret.isEmpty() -> "sync_status_sub_off"
                !configured -> "sync_status_sub_paused"
                !state.open -> if (state.known.isEmpty()) "sync_status_sub_closed0" else "sync_status_sub_closed"
                else -> "sync_status_sub_wait"
            },
        ),
        iconOn = Icons.Rounded.Sync,
        iconOff = if (configured && !state.open) Icons.Rounded.Lock else Icons.Rounded.SyncDisabled,
        pill = if (on) "$connected" else null,
    )
}

/** Connected devices, then the known ones that are away, then those taken out. */
@Composable
private fun SyncDevicesSection(state: SyncConfig, devices: List<SyncDevice>, onRemove: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val lastError by SyncService.lastError.collectAsState()
    val refusedBy by SyncService.refusedBy.collectAsState()
    val s = MaterialTheme.colorScheme
    val away = state.known.filterKeys { id -> devices.none { it.id == id } }.toList().sortedBy { it.second.name }
    val removed = state.removed.filterValues { it.out }.toList().sortedBy { it.second.name }

    @Composable
    fun Device(name: String, kind: String, status: String, connected: Boolean, id: String) = SettingTile(
        title = name,
        leading = { Icon(kindIcon(kind), null, Modifier.padding(4.dp).size(24.dp), tint = if (connected) s.primary else s.onSurfaceVariant) },
        subtitle = status,
        trailing = { Icon(Icons.Rounded.LinkOff, tr("sync_remove"), tint = s.onSurfaceVariant) },
        onClick = { onRemove(id) },
    )

    SettingsSection(tr("sync_devices")) {
        refusedBy?.let { name ->
            row { SettingTile(title = tr("sync_refused", mapOf("name" to name)), icon = Icons.Rounded.Lock, subtitle = tr("sync_refused_sub")) }
        }
        if (devices.isEmpty() && away.isEmpty() && refusedBy == null) {
            row {
                SettingTile(
                    title = tr("sync_waiting"), icon = Icons.Rounded.Devices,
                    subtitle = lastError?.let { tr("sync_error", mapOf("e" to it)) },
                )
            }
        }
        devices.forEach { d ->
            row { Device(d.name, state.known[d.id]?.kind.orEmpty(), tr(if (d.connected) "sync_connected" else "sync_nearby"), d.connected, d.id) }
        }
        away.forEach { (id, m) -> row { Device(m.name, m.kind, tr("sync_away"), false, id) } }
        removed.forEach { (id, m) ->
            row {
                SettingTile(
                    title = m.name, icon = Icons.Rounded.Block, subtitle = tr("sync_removed"),
                    trailing = { TintPill(tr("sync_allow"), Icons.Rounded.AddLink, s.secondaryContainer, s.onSecondaryContainer) { scope.launch { SyncService.allowDevice(id) } } },
                )
            }
        }
    }
}

// settings-tab: content
@Composable
private fun SyncCustomSection(state: SyncConfig) {
    val scope = rememberCoroutineScope()
    SettingsSection(tr("sync_custom")) {
        row { SettingTextRow(Icons.Rounded.Edit, tr("sync_name"), "", state.deviceName, SyncService::setName) }
        row {
            SettingChoiceRow(
                kindIcon(state.kind), tr("sync_kind"), SyncKind.all.map { ChoiceOption(it, tr("sync_kind_$it"), kindIcon(it)) },
                state.kind, SyncService::setKind,
            )
        }
        row {
            SettingChoiceRow(
                Icons.Rounded.SwapVert, tr("sync_dir"),
                listOf(SyncDirection.BOTH, SyncDirection.RECEIVE, SyncDirection.SEND).map { ChoiceOption(it, tr("sync_dir_$it")) },
                state.direction, SyncService::setDirection, description = tr("sync_dir_${state.direction}_sub"),
            )
        }
        if (SyncCategory.CHATS in state.categories) {
            row {
                SettingChoiceRow(
                    Icons.Rounded.DateRange, tr("sync_days"), listOf(0, 30, 7).map { ChoiceOption("$it", tr("sync_days_$it")) },
                    "${state.chatDays}", { SyncService.setChatDays(it.toInt()) },
                )
            }
            row { SettingSwitchRow(Icons.Rounded.Bolt, tr("sync_live"), state.live, SyncService::setLive, subtitle = tr("sync_live_sub")) }
        }
        row {
            SettingSwitchRow(
                Icons.Rounded.Timer, tr("sync_autoclose"), state.autoClose, { v -> scope.launch { SyncService.setAutoClose(v) } },
                subtitle = tr("sync_autoclose_sub", mapOf("n" to "${SyncService.AUTO_CLOSE_MINUTES}")),
            )
        }
    }
}

// settings-tab: devices
@Composable
private fun SyncConfirm(title: String, text: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            M3DialogButtons(
                tr("cancel"), onClose,
                action, {
                    onClose()
                    onConfirm()
                },
                destructive = true,
            )
        },
    )
}

/** The group code, big, with a copy button and a QR code that opens below it. */
@Composable
fun SyncCodeCard(modifier: Modifier = Modifier) {
    val state by SyncService.config.collectAsState()
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val code = remember(state.secret) { SyncService.formattedSecret() }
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
    val state by SyncService.config.collectAsState()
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
