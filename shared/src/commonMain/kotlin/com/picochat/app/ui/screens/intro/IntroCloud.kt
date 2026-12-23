// Online AIs in the introduction: one tap on a service, its key, then the model to chat with.
package com.picochat.app.ui.screens.intro

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.data.cloud.CloudAccount
import com.picochat.app.data.cloud.CloudApi
import com.picochat.app.data.cloud.CloudModel
import com.picochat.app.data.cloud.CloudModelInfo
import com.picochat.app.data.cloud.CloudProvider
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.cloud.cloudErrorText
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3SearchField
import com.picochat.app.ui.components.M3SegmentTile
import com.picochat.app.ui.screens.settings.CloudProviderLogo
import com.picochat.app.ui.screens.settings.SettingField
import com.picochat.app.ui.screens.settings.SettingTile
import com.picochat.app.ui.screens.settings.describe
import com.picochat.app.ui.theme.m3Clickable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Every online service, with a check mark once connected. With [onLocal], the AIs of the device come first. */
@Composable
internal fun ProviderPills(onLocal: (() -> Unit)? = null) {
    val accounts by CloudStore.accounts.collectAsState()
    var open by remember { mutableStateOf<CloudProvider?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onLocal != null) {
            Pill(tr("intro_ai_local"), highlighted = false, onLocal) { Icon(Icons.Rounded.Download, null, Modifier.size(20.dp), tint = it) }
        }
        for (p in CloudProvider.entries) {
            val connected = accounts.any { it.provider == p && it.ready && it.models.isNotEmpty() }
            Pill(nameOf(p), connected, { open = p }) {
                if (connected) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = it) else CloudProviderLogo(p, size = 20.dp, color = it)
            }
        }
    }
    open?.let { p -> ConnectSheet(p) { open = null } }
}

@Composable
private fun nameOf(p: CloudProvider) = if (p == CloudProvider.CUSTOM) tr("intro_ai_server") else p.shortName

@Composable
private fun Pill(label: String, highlighted: Boolean, onClick: () -> Unit, icon: @Composable (Color) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tint = if (highlighted) scheme.onPrimary else scheme.onSurface
    Row(
        Modifier
            .m3Clickable(onClick = onClick)
            .clip(CircleShape)
            .background(if (highlighted) scheme.primary else scheme.surfaceContainerHigh)
            .heightIn(min = 44.dp)
            .padding(start = 14.dp, end = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon(tint)
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = tint)
    }
}

/** Asks the key, checks it by listing the models, then uses the one that is picked. Nothing is saved before that. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectSheet(provider: CloudProvider, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val known = remember { CloudStore.accounts.value.firstOrNull { it.provider == provider } }
    var account by remember { mutableStateOf(known ?: CloudAccount(provider = provider)) }
    var models by remember { mutableStateOf<List<CloudModelInfo>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun connect() {
        if (busy) return
        busy = true
        error = null
        val tried = account
        scope.launch {
            try {
                val list = CloudApi.listModels(tried).filterNot { it.imageOnly }
                if (list.isEmpty()) error = tr("cloud_fetch_none") else models = list
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = cloudErrorText(e)
            } finally {
                busy = false
            }
        }
    }

    fun use(m: CloudModelInfo) {
        CloudStore.save(account.copy(models = account.models.filterNot { it.id == m.id } + m))
        Prefs.cloudEnabled.set(true)
        CloudStore.select(CloudModel(account, m).id)
        M3Overlay.toast(tr("cloud_now_using", mapOf("name" to m.name)))
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        val list = models
        if (list != null) {
            PickModel(list, ::use)
        } else {
            KeyForm(account, busy, error, onChange = { account = it }, onConnect = ::connect)
        }
    }
}

@Composable
private fun KeyForm(account: CloudAccount, busy: Boolean, error: String?, onChange: (CloudAccount) -> Unit, onConnect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val p = account.provider
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            CloudProviderLogo(p, size = 32.dp, color = scheme.primary)
            Text(
                if (p == CloudProvider.CUSTOM) tr("intro_ai_server") else p.label,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold,
            )
        }
        if (p == CloudProvider.CUSTOM) {
            Text(tr("cloud_custom_sub"), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            SettingField(tr("cloud_acc_url"), account.baseUrl, hint = "http://localhost:11434/v1") { onChange(account.copy(baseUrl = it.trim())) }
        }
        SettingField(tr("cloud_acc_key"), account.apiKey, secret = true) { onChange(account.copy(apiKey = it.trim())) }
        if (p.keyUrl.isNotEmpty()) {
            M3LabelButton(
                tr("cloud_acc_get_key"), { M3Overlay.openUrl(p.keyUrl) },
                kind = M3ButtonKind.Tonal, icon = Icons.AutoMirrored.Rounded.OpenInNew, expand = true, height = 48.dp,
            )
        }
        Hint(tr("intro_ai_consent"))
        Hint(tr("cloud_key_note"))
        if (error != null) Text(error, color = scheme.error, style = MaterialTheme.typography.bodyMedium)
        M3LabelButton(tr("intro_ai_connect"), onConnect, icon = Icons.Rounded.Check, expand = true, enabled = account.ready, loading = busy)
    }
}

@Composable
private fun PickModel(models: List<CloudModelInfo>, onPick: (CloudModelInfo) -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = models.filter { query.isEmpty() || it.id.contains(query, ignoreCase = true) || it.name.contains(query, ignoreCase = true) }
    Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
        Text(tr("intro_ai_pick"), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
        Text(
            tr("intro_ai_pick_s"), Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 12.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (models.size > SEARCH_FROM) M3SearchField(tr("cloud_pick_filter"), onChanged = { query = it.trim() })
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp)) {
            itemsIndexed(shown, key = { _, m -> m.id }) { i, m ->
                M3SegmentTile(i, shown.size) {
                    SettingTile(title = m.name, subtitle = describe(m).joinToString(" · "), onClick = { onPick(m) })
                }
            }
        }
    }
}

/** Longer lists get a search field. */
private const val SEARCH_FROM = 8
