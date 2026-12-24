// "Cloud" tab of the model store: everything the connected providers offer for the person's own keys.
// Add a model to its account, or use it for the chats.
// Ported from Flutter: lib/screens/cloud_store_tab.dart
package com.picochat.app.ui.screens.models

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.data.cloud.CloudAccount
import com.picochat.app.data.cloud.CloudApi
import com.picochat.app.data.cloud.CloudModel
import com.picochat.app.data.cloud.CloudModelInfo
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.cloud.cloudErrorText
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.CardTool
import com.picochat.app.ui.components.LogoBadge
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3CircleButton
import com.picochat.app.ui.components.M3EmptyState
import com.picochat.app.ui.components.M3FilterGroup
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3PressCard
import com.picochat.app.ui.components.M3WavyCircle
import com.picochat.app.ui.components.makerLogo
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.screens.settings.CloudPage
import com.picochat.app.ui.screens.settings.CloudProviderLogo
import com.picochat.app.ui.screens.settings.logo
import com.picochat.app.ui.screens.settings.shortTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What one account offers. Null [models] and null [error] = still loading. */
private class Listing(val models: List<CloudModelInfo>? = null, val error: String? = null)

private val filters = listOf("all", "chat", "images", "vision", "added_only")

private fun keep(filter: String, a: CloudAccount, m: CloudModelInfo): Boolean = when (filter) {
    "chat" -> !m.imageOnly
    "images" -> m.image
    "vision" -> m.vision
    "added_only" -> a.models.any { it.id == m.id }
    else -> true
}

private fun openCloud(nav: NavController) = nav.push("settings_cloud") { n -> CloudPage(n) }

@Composable
fun CloudStoreTab(nav: NavController, modifier: Modifier = Modifier) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val scope = rememberCoroutineScope()
    val all by CloudStore.accounts.collectAsState()
    val accounts = all.filter { it.ready }
    val lists = remember { mutableStateMapOf<String, Listing>() }
    var filter by remember { mutableStateOf("all") }
    var only by remember { mutableStateOf<String?>(null) } // one account, or null = all

    suspend fun load(a: CloudAccount) {
        lists[a.id] = Listing()
        lists[a.id] = try {
            Listing(CloudApi.listModels(a))
        } catch (e: CancellationException) {
            lists.remove(a.id)
            throw e
        } catch (e: Exception) {
            Listing(error = cloudErrorText(e))
        }
    }

    // Ask again when an account appears or when its key or address changes, not when a model is added.
    accounts.forEach { a -> LaunchedEffect(a.id, a.apiKey, a.effectiveBaseUrl) { load(a) } }

    if (accounts.isEmpty()) {
        Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            M3EmptyState(Icons.Rounded.CloudOff, tr("cst_none"))
            M3LabelButton(tr("cst_add_account"), { openCloud(nav) }, icon = Icons.Rounded.Add)
        }
        return
    }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!Prefs.cloudEnabled.value) {
            item("banner") {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(s.tertiaryContainer).padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Info, null, tint = s.onTertiaryContainer)
                    Text(tr("cst_off_banner"), Modifier.weight(1f), style = t.bodyMedium, color = s.onTertiaryContainer)
                    M3LabelButton(tr("cst_open"), { openCloud(nav) }, kind = M3ButtonKind.Tonal, height = 40.dp)
                }
            }
        }
        item("filters") { M3FilterGroup(filters, filter, { filter = it }, { tr("cst_$it") }, contentPadding = PaddingValues()) }
        if (accounts.size > 1) {
            item("accounts") {
                M3FilterGroup(
                    listOf("") + accounts.map { it.id }, only.orEmpty(), { only = it.ifEmpty { null } },
                    { id -> accounts.firstOrNull { it.id == id }?.name ?: tr("cst_all") },
                    contentPadding = PaddingValues(),
                )
            }
        }
        for (a in accounts) {
            if (only != null && only != a.id && accounts.any { it.id == only }) continue
            item("head:${a.id}") {
                Row(Modifier.padding(start = 4.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CloudProviderLogo(a.provider, size = 20.dp)
                    Text(a.name, Modifier.weight(1f), style = t.titleMedium, fontWeight = FontWeight.ExtraBold)
                    CardTool(Icons.Rounded.Refresh, tr("cst_refresh")) { scope.launch { load(a) } }
                }
            }
            val listing = lists[a.id]
            val models = listing?.models
            when {
                listing?.error != null -> item("error:${a.id}") { Text(listing.error, Modifier.padding(4.dp), style = t.bodyMedium, color = s.error) }
                models == null -> item("wait:${a.id}") {
                    Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { M3WavyCircle() }
                }
                else -> items(models.filter { keep(filter, a, it) }, key = { "${a.id}/${it.id}" }) { StoreModel(a, it, Modifier.animateItem()) }
            }
        }
    }
}

@Composable
private fun StoreModel(a: CloudAccount, m: CloudModelInfo, modifier: Modifier) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val added = a.models.any { it.id == m.id }
    val id = CloudModel(a, m).id
    M3PressCard(modifier, color = s.surfaceContainerLow, radius = 24.dp, padding = 14.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // A service such as OpenRouter offers the models of many makers
            LogoBadge(makerLogo(m.id) ?: a.provider.logo.orEmpty(), Icons.Rounded.Memory, 40.dp)
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(m.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = t.titleSmall, fontWeight = FontWeight.ExtraBold)
                if (m.name != m.id) Text(m.id, maxLines = 1, overflow = TextOverflow.Ellipsis, style = t.bodySmall, color = s.onSurfaceVariant)
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!m.imageOnly) Tag("${shortTokens(m.contextTokens)} ${tr("cst_tokens")}")
                    if (m.vision) Tag(tr("cst_vision"))
                    if (m.image) Tag(tr("cst_image"))
                    if (added) Tag(tr("cst_added"))
                }
            }
            when {
                Prefs.activeCloud.value == id -> Icon(Icons.Rounded.CheckCircle, tr("in_use"), tint = s.primary)
                added && !m.imageOnly -> M3LabelButton(tr("cst_use"), { CloudStore.select(id) }, kind = M3ButtonKind.Tonal, height = 40.dp)
                added -> Icon(Icons.Rounded.Done, tr("cst_added"), tint = s.onSurfaceVariant)
                else -> M3CircleButton(
                    Icons.Rounded.Add,
                    onTap = { CloudStore.accountById(a.id)?.let { CloudStore.save(it.copy(models = it.models + m)) } },
                    tooltip = tr("cst_add"),
                )
            }
        }
    }
}

@Composable
private fun Tag(text: String) {
    val s = MaterialTheme.colorScheme
    Text(
        text,
        Modifier.clip(RoundedCornerShape(10.dp)).background(s.secondaryContainer).padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = s.onSecondaryContainer,
    )
}
