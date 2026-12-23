// Optional cloud AI: on/off, accounts (Claude, Gemini, ChatGPT, OpenAI-compatible...) and what is sent with the messages.
// Ported from Flutter: lib/screens/settings/cloud_page.dart
package com.picochat.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BubbleChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Stars
import androidx.compose.material.icons.rounded.Water
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.picochat.app.data.cloud.CloudAccount
import com.picochat.app.data.cloud.CloudApi
import com.picochat.app.data.cloud.CloudModel
import com.picochat.app.data.cloud.CloudModelInfo
import com.picochat.app.data.cloud.CloudProvider
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.cloud.cloudErrorText
import com.picochat.app.data.store.BoolPref
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.BrandIcon
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3FilterGroup
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3SearchField
import com.picochat.app.ui.components.M3SegmentTile
import com.picochat.app.ui.components.M3WavyCircle
import com.picochat.app.ui.navigation.NavController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.round
import kotlin.math.roundToInt

private fun fallbackIcon(p: CloudProvider): ImageVector = when (p) {
    CloudProvider.ANTHROPIC -> Icons.Rounded.AutoAwesome
    CloudProvider.GEMINI -> Icons.Rounded.Stars
    CloudProvider.OPENAI -> Icons.Rounded.BubbleChart
    CloudProvider.MISTRAL -> Icons.Rounded.Air
    CloudProvider.DEEPSEEK -> Icons.Rounded.Water
    CloudProvider.XAI -> Icons.Rounded.Close
    CloudProvider.GROQ -> Icons.Rounded.Bolt
    CloudProvider.OPENROUTER -> Icons.Rounded.Hub
    CloudProvider.CUSTOM -> Icons.Rounded.Dns
}

private fun logoOf(p: CloudProvider): String? = when (p) {
    CloudProvider.ANTHROPIC -> "claude"
    CloudProvider.GEMINI -> "gemini"
    CloudProvider.OPENAI -> "chatgpt"
    CloudProvider.MISTRAL -> "mistral"
    CloudProvider.DEEPSEEK -> "deepseek"
    CloudProvider.XAI -> "grok"
    CloudProvider.GROQ, CloudProvider.OPENROUTER, CloudProvider.CUSTOM -> null
}

/** Brand logo of a provider, or an icon when it has none. */
@Composable
fun CloudProviderLogo(p: CloudProvider, modifier: Modifier = Modifier, size: Dp = 24.dp, color: Color = LocalContentColor.current) {
    val logo = logoOf(p)
    if (logo == null) Icon(fallbackIcon(p), null, modifier.size(size), tint = color)
    else BrandIcon("assets/icons/$logo.svg", fallbackIcon(p), modifier, size, color)
}

/** 200000 -> "200K", 1048576 -> "1M". */
internal fun shortTokens(n: Int): String = when {
    n >= 1_000_000 -> (round(n / 100_000.0) / 10).let { if (it % 1.0 == 0.0) "${it.toInt()}M" else "${it}M" }
    n >= 1000 -> "${(n / 1000.0).roundToInt()}K"
    else -> "$n"
}

internal fun describe(m: CloudModelInfo): List<String> = listOfNotNull(
    m.id.takeIf { it != m.name },
    if (m.imageOnly) null else shortTokens(m.contextTokens),
    if (m.vision) tr("cloud_vision") else null,
    if (m.image) tr("cloud_imagegen") else null,
)

// ── Main page ────────────────────────────────────────────────────────────────

@Composable
fun CloudPage(nav: NavController) {
    val accounts by CloudStore.accounts.collectAsState()
    var asking by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val on = Prefs.cloudEnabled.value

    SettingsPageFrame(nav, tr("cloud_title")) {
        SettingsNote(Icons.Rounded.Info, tr("cloud_info"), tone = 1)
        SettingsSection(tr("cloud_title")) {
            row {
                SettingSwitchRow(
                    Icons.Rounded.Cloud, tr("cloud_enable"), on,
                    { if (it) asking = true else Prefs.cloudEnabled.set(false) },
                    subtitle = tr("cloud_enable_sub"),
                )
            }
        }
        if (on) {
            SettingsSection(tr("cloud_accounts"), footer = if (accounts.isEmpty()) tr("cloud_no_accounts") else null) {
                accounts.forEach { a ->
                    row {
                        SettingTile(
                            title = a.name,
                            leading = { CloudProviderLogo(a.provider, Modifier.padding(4.dp)) },
                            subtitle = listOfNotNull(
                                a.provider.shortName,
                                tr("cloud_models_count", mapOf("n" to "${a.models.size}")),
                                if (a.ready) null else tr("cloud_key_missing_short"),
                            ).joinToString(" · "),
                            onClick = { nav.push("settings_cloud_account:${a.id}") { n -> CloudAccountPage(n, a.id) } },
                        )
                    }
                }
                row { SettingActionRow(Icons.Rounded.Add, tr("cloud_add"), onClick = { adding = true }) }
            }
            SettingsSection(tr("cloud_ctx"), footer = tr("cloud_ctx_info")) {
                row { ContextSwitch(Icons.Rounded.Psychology, "memory", Prefs.cloudCtxMemory) }
                row { ContextSwitch(Icons.Rounded.Schedule, "time", Prefs.cloudCtxTime) }
                row { ContextSwitch(Icons.Rounded.Place, "location", Prefs.cloudCtxLocation) }
                row { ContextSwitch(Icons.Rounded.AttachFile, "files", Prefs.cloudCtxFiles) }
                row { ContextSwitch(Icons.Rounded.Public, "web", Prefs.cloudCtxWeb) }
                row { ContextSwitch(Icons.Rounded.PhoneAndroid, "device", Prefs.cloudCtxDevice) }
                row {
                    SettingChoiceRow(
                        Icons.Rounded.History, tr("cloud_history"),
                        options = listOf(10, 20, 40, 80, 0).map { ChoiceOption("$it", if (it == 0) tr("cloud_hist_all") else "$it") },
                        value = "${Prefs.cloudHistory.value}",
                        onChanged = { Prefs.cloudHistory.set(it.toInt()) },
                        description = tr("cloud_history_sub"),
                    )
                }
            }
        }
    }

    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            icon = { Icon(Icons.Rounded.CloudUpload, null) },
            title = { Text(tr("cloud_enable_q")) },
            text = { Text(tr("cloud_enable_body")) },
            confirmButton = {
                M3DialogButtons(
                    tr("cancel"), { asking = false },
                    tr("cloud_enable_yes"), {
                        Prefs.cloudEnabled.set(true)
                        asking = false
                    },
                )
            },
        )
    }
    if (adding) {
        ProviderSheet(onDismiss = { adding = false }) { p ->
            adding = false
            val account = CloudAccount(provider = p)
            CloudStore.save(account)
            nav.push("settings_cloud_account:${account.id}") { n -> CloudAccountPage(n, account.id) }
        }
    }
}

@Composable
private fun ContextSwitch(icon: ImageVector, key: String, pref: BoolPref) =
    SettingSwitchRow(icon, tr("cloud_ctx_$key"), pref.value, { pref.set(it) }, subtitle = tr("cloud_ctx_${key}_sub"))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderSheet(onDismiss: () -> Unit, onPick: (CloudProvider) -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        LazyColumn(Modifier.navigationBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
            item {
                Text(
                    tr("cloud_add_pick"), Modifier.padding(start = 4.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold,
                )
            }
            itemsIndexed(CloudProvider.entries) { i, p ->
                M3SegmentTile(i, CloudProvider.entries.size) {
                    SettingTile(
                        title = p.label,
                        leading = { CloudProviderLogo(p, Modifier.padding(3.dp), size = 26.dp) },
                        subtitle = if (p == CloudProvider.CUSTOM) tr("cloud_custom_sub") else null,
                        onClick = { onPick(p) },
                    )
                }
            }
        }
    }
}

// ── One account ──────────────────────────────────────────────────────────────

@Composable
fun CloudAccountPage(nav: NavController, accountId: String) {
    val scope = rememberCoroutineScope()
    val accounts by CloudStore.accounts.collectAsState()
    val a = accounts.firstOrNull { it.id == accountId }
    var busy by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<CloudModelInfo>?>(null) }
    var removing by remember { mutableStateOf(false) }
    if (a == null) {
        // Removed here, or on another device: nothing left to show.
        LaunchedEffect(Unit) { nav.pop() }
        return
    }

    /** The latest version of the account: a slow answer must not undo a change made meanwhile. */
    fun edit(change: (CloudAccount) -> CloudAccount) {
        CloudStore.accountById(accountId)?.let { CloudStore.save(change(it)) }
    }

    fun problem(): String? = when {
        a.provider.keyRequired && a.apiKey.isBlank() -> tr("cloud_key_missing")
        a.effectiveBaseUrl.isEmpty() -> tr("cloud_url_missing")
        else -> null
    }

    fun fetch() {
        problem()?.let { return M3Overlay.toast(it) }
        busy = true
        scope.launch {
            try {
                val list = CloudApi.listModels(a)
                if (list.isEmpty()) M3Overlay.toast(tr("cloud_fetch_none")) else found = list
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                M3Overlay.toast(cloudErrorText(e))
            } finally {
                busy = false
            }
        }
    }

    fun use(m: CloudModelInfo) {
        if (m.imageOnly) return M3Overlay.toast(tr("cloud_image_only"))
        problem()?.let { return M3Overlay.toast(it) }
        CloudStore.select(CloudModel(a, m).id)
        M3Overlay.toast(tr("cloud_now_using", mapOf("name" to m.name)))
    }

    SettingsPageFrame(nav, a.name) {
        SettingsSection(a.provider.label, footer = tr("cloud_key_note")) {
            row {
                SettingTextRow(
                    Icons.Rounded.Badge, tr("cloud_acc_name"), a.provider.shortName, a.name,
                    onChanged = { v -> edit { it.copy(name = v.trim().ifEmpty { it.provider.shortName }) } },
                )
            }
            row {
                SettingTextRow(
                    Icons.Rounded.Key, tr("cloud_acc_key"), if (a.provider.keyRequired) "sk-…" else "—",
                    value = if (a.apiKey.isEmpty()) "" else "••••••••" + if (a.apiKey.length > 4) a.apiKey.takeLast(4) else "",
                    // A value that still holds dots is the masked one: the key was not changed.
                    onChanged = { v -> if ('•' !in v) edit { it.copy(apiKey = v.trim()) } },
                )
            }
            if (a.provider.keyUrl.isNotEmpty()) {
                row {
                    SettingActionRow(
                        Icons.AutoMirrored.Rounded.OpenInNew, tr("cloud_acc_get_key"),
                        onClick = { M3Overlay.openUrl(a.provider.keyUrl) },
                    )
                }
            }
            row {
                SettingTextRow(
                    Icons.Rounded.Dns, tr("cloud_acc_url"), a.provider.defaultBaseUrl.ifEmpty { "http://localhost:11434/v1" }, a.baseUrl,
                    onChanged = { v -> edit { it.copy(baseUrl = v.trim()) } },
                )
            }
        }
        SettingsSection(tr("cloud_acc_models"), footer = if (a.models.isEmpty()) tr("cloud_no_models") else null) {
            a.models.forEach { m ->
                row {
                    AccountModelRow(
                        a, m,
                        active = Prefs.activeCloud.value == CloudModel(a, m).id,
                        onUse = { use(m) },
                        onChange = { next -> edit { it.copy(models = it.models.map { x -> if (x.id == m.id) next else x }) } },
                        onDelete = { edit { it.copy(models = it.models.filterNot { x -> x.id == m.id }) } },
                    )
                }
            }
            row {
                SettingActionRow(
                    Icons.Rounded.CloudSync, tr("cloud_fetch"),
                    subtitle = tr(if (busy) "cloud_fetching" else "cloud_fetch_sub"),
                    onClick = if (busy) null else ::fetch,
                    trailing = if (busy) ({ M3WavyCircle(size = 28.dp) }) else null,
                )
            }
            row {
                SettingTextRow(
                    Icons.Rounded.Add, tr("cloud_add_manual"), tr("cloud_model_id"), "",
                    onChanged = { v ->
                        val id = v.trim()
                        if (id.isNotEmpty()) edit { if (it.models.any { m -> m.id == id }) it else it.copy(models = it.models + CloudModelInfo(id)) }
                    },
                )
            }
        }
        SettingsSection(tr("set_danger")) {
            row { SettingActionRow(Icons.Rounded.DeleteForever, tr("cloud_remove"), danger = true, onClick = { removing = true }) }
        }
    }

    found?.let { list ->
        ModelPickSheet(list, added = a.models.map { it.id }.toSet(), onDismiss = { found = null }) { picked ->
            found = null
            edit { it.copy(models = it.models + picked.filter { p -> it.models.none { m -> m.id == p.id } }) }
            M3Overlay.toast(tr("cloud_added", mapOf("n" to "${picked.size}")))
        }
    }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(tr("cloud_remove_q")) },
            text = { Text(tr("cloud_remove_body")) },
            confirmButton = {
                M3DialogButtons(
                    tr("cancel"), { removing = false },
                    tr("delete"), {
                        removing = false
                        CloudStore.remove(accountId)
                    },
                    destructive = true,
                )
            },
        )
    }
}

@Composable
private fun AccountModelRow(
    a: CloudAccount,
    m: CloudModelInfo,
    active: Boolean,
    onUse: () -> Unit,
    onChange: (CloudModelInfo) -> Unit,
    onDelete: () -> Unit,
) {
    val s = MaterialTheme.colorScheme
    SettingTile(
        title = m.name,
        leading = {
            when {
                active -> Icon(Icons.Rounded.Check, null, tint = s.primary)
                m.imageOnly -> Icon(Icons.Rounded.Palette, null, tint = s.onSurfaceVariant)
                else -> CloudProviderLogo(a.provider, color = s.onSurfaceVariant)
            }
        },
        subtitle = (describe(m) + listOfNotNull(if (active) tr("in_use") else null)).joinToString(" · "),
        trailing = {
            Row {
                IconButton(onClick = { onChange(m.copy(imageKind = if (m.image) 0 else 1)) }) {
                    Icon(if (m.image) Icons.Rounded.Palette else Icons.Outlined.Palette, tr("cloud_imagegen"), tint = if (m.image) s.primary else s.onSurfaceVariant)
                }
                IconButton(onClick = { onChange(m.copy(vision = !m.vision)) }) {
                    Icon(if (m.vision) Icons.Rounded.Image else Icons.Outlined.HideImage, tr("cloud_vision"), tint = if (m.vision) s.primary else s.onSurfaceVariant)
                }
                IconButton(onClick = onDelete) { Icon(Icons.Rounded.DeleteOutline, tr("delete"), tint = s.onSurfaceVariant) }
            }
        },
        onClick = onUse,
    )
}

// ── Model picker ─────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelPickSheet(models: List<CloudModelInfo>, added: Set<String>, onDismiss: () -> Unit, onAdd: (List<CloudModelInfo>) -> Unit) {
    val picked = remember { mutableStateListOf<String>() }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    val shown = models.filter { m ->
        (filter != "chat" || !m.imageOnly) && (filter != "images" || m.image) &&
            (query.isEmpty() || m.id.contains(query, ignoreCase = true) || m.name.contains(query, ignoreCase = true))
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("cloud_pick_title"), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
            M3SearchField(tr("cloud_pick_filter"), onChanged = { query = it.trim() })
            M3FilterGroup(
                listOf("all", "chat", "images"), filter, { filter = it }, { tr("cst_$it") },
                icon = { if (it == "images") Icons.Rounded.Palette else null },
            )
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                itemsIndexed(shown, key = { _, m -> m.id }) { i, m ->
                    val already = m.id in added
                    val toggle = { if (m.id in picked) picked.remove(m.id) else picked.add(m.id); Unit }
                    M3SegmentTile(i, shown.size, selected = m.id in picked) {
                        SettingTile(
                            title = m.name,
                            subtitle = describe(m).joinToString(" · "),
                            trailing = { Checkbox(already || m.id in picked, onCheckedChange = if (already) null else ({ toggle() }), enabled = !already) },
                            onClick = toggle,
                            enabled = !already,
                        )
                    }
                }
            }
            M3LabelButton(
                "${tr("cloud_pick_add")} (${picked.size})",
                onClick = { onAdd(models.filter { it.id in picked }) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                icon = Icons.Rounded.Add,
                expand = true,
                enabled = picked.isNotEmpty(),
            )
        }
    }
}
