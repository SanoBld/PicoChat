// Models: the store, what is installed, the downloads and the cloud.
// Ported from Flutter: lib/screens/_models_page.dart
package com.picochat.app.ui.screens.models

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.core.M3Haptic
import com.picochat.app.data.cloud.CloudModel
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.hf.HfException
import com.picochat.app.data.model.InstalledModel
import com.picochat.app.data.model.formatBytes
import com.picochat.app.data.model.quantOf
import com.picochat.app.data.model.withoutSplit
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.DownloadState
import com.picochat.app.domain.DownloadTask
import com.picochat.app.domain.ImportResult
import com.picochat.app.domain.ModelManager
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.LogoBadge
import com.picochat.app.ui.components.M3BarAction
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3EmptyState
import com.picochat.app.ui.components.M3FilterGroup
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3PressCard
import com.picochat.app.ui.components.M3SegmentTile
import com.picochat.app.ui.components.M3TabSwitch
import com.picochat.app.ui.components.M3WavyProgress
import com.picochat.app.ui.components.makerLogo
import com.picochat.app.ui.navigation.LocalBottomBarSpace
import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.ui.screens.settings.CloudPage
import com.picochat.app.ui.screens.settings.CloudProviderLogo
import com.picochat.app.ui.screens.settings.logo
import com.picochat.app.ui.theme.M3Switcher
import com.picochat.app.ui.theme.m3Clickable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal val ListPadding: PaddingValues
    @Composable get() = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = LocalBottomBarSpace.current + 24.dp)

private const val DISCOVER = 0
private const val INSTALLED = 1
private const val DOWNLOADS = 2
private const val CLOUD = 3

/** Models: what to download, what is installed, what is coming in, and the cloud ones. */
@Composable
fun ModelsScreen() {
    var tab by rememberSaveable { mutableStateOf(DISCOVER) }
    val tasks by ModelManager.tasks.collectAsState()
    val scope = rememberCoroutineScope()
    val running = tasks.values.count { it.state == DownloadState.RUNNING }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    tr("nav_models"),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(tr("models_sub"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            M3BarAction(Icons.Rounded.FolderOpen, tr("import_gguf"), onClick = { scope.launch { importModel { tab = INSTALLED } } }, index = 0, groupSize = 1)
        }
        M3TabSwitch(
            labels = listOf(
                tr("tab_discover"),
                tr("tab_installed"),
                if (running == 0) tr("tab_downloads") else "${tr("tab_downloads")} ($running)",
                tr("cst_tab"),
            ),
            icons = listOf(Icons.Rounded.Explore, Icons.Rounded.Memory, Icons.Rounded.Download, Icons.Rounded.Cloud),
            selectedIndex = tab,
            onSelect = { tab = it },
        )
        M3Switcher(tab, Modifier.weight(1f)) { t ->
            when (t) {
                DISCOVER -> DiscoverTab(onCloud = { tab = CLOUD })
                INSTALLED -> InstalledTab(onDiscover = { tab = DISCOVER })
                DOWNLOADS -> DownloadsTab()
                else -> CloudStoreTab(currentNav())
            }
        }
    }
}

private suspend fun importModel(onDone: () -> Unit) {
    try {
        when (ModelManager.importFile()) {
            ImportResult.DONE -> {
                M3Overlay.toast(tr("import_ok"), M3Haptic.Success)
                onDone()
            }
            ImportResult.NOT_A_MODEL -> M3Overlay.toast(tr("import_bad"), M3Haptic.Error)
            ImportResult.CANCELLED -> Unit
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        M3Overlay.toast(errorText(e), M3Haptic.Error)
    }
}

/** What went wrong with Hugging Face or a download, in the language of the app. */
internal fun errorText(kind: String): String = tr("err_$kind").let { if (it == "err_$kind") tr("err_server") else it }

internal fun errorText(e: Exception): String = if (e is HfException) errorText(e.kind) else tr("err_b_other")

// ── Installed ────────────────────────────────────────────────────────────────

private fun CloudModel.passes(filter: String) = when (filter) {
    "chat" -> !info.imageOnly
    "images" -> info.image
    else -> true
}

@Composable
private fun InstalledTab(onDiscover: () -> Unit) {
    val nav = currentNav()
    val local by ModelManager.installed.collectAsState()
    val accounts by CloudStore.accounts.collectAsState()
    val cloudOn = Prefs.cloudEnabled.value
    val cloud = remember(accounts, cloudOn) { if (cloudOn) CloudStore.models() else emptyList() }
    val activeCloud = CloudStore.active()?.id
    var filter by rememberSaveable { mutableStateOf("all") }
    var toDelete by remember { mutableStateOf<InstalledModel?>(null) }
    var about by remember { mutableStateOf<InstalledModel?>(null) }

    @Composable
    fun manageCloud() = M3LabelButton(
        tr("cloud_manage"), { nav.push("settings_cloud") { n -> CloudPage(n) } },
        kind = M3ButtonKind.Tonal, icon = Icons.Rounded.Cloud, height = 48.dp,
    )

    if (local.isEmpty() && cloud.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(bottom = LocalBottomBarSpace.current),
            Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
        ) {
            M3EmptyState(Icons.Rounded.Memory, tr("no_installed"))
            M3LabelButton(tr("tab_discover"), onDiscover, icon = Icons.Rounded.Explore)
            if (cloudOn) manageCloud()
        }
        return
    }
    val files = if (filter == "images") emptyList() else local // the local models only write text
    val online = cloud.filter { it.passes(filter) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding) {
        item(key = "filter") {
            M3FilterGroup(
                listOf("all", "chat", "images"), filter, { filter = it }, { tr("cst_$it") },
                Modifier.padding(bottom = 12.dp), contentPadding = PaddingValues(),
            )
        }
        itemsIndexed(files, key = { _, m -> m.id }) { i, m ->
            ModelTile(
                i, files.size, Modifier.animateItem(),
                active = activeCloud == null && Prefs.activeModelId.value == m.id,
                title = m.displayName,
                details = listOf(m.quant, formatBytes(m.sizeBytes)),
                onClick = { ModelManager.setActive(m.id) },
                logo = makerLogo(m.displayName),
                badge = { Icon(Icons.Rounded.Smartphone, null, tint = it) },
            ) {
                IconButton(onClick = { about = m }) {
                    Icon(Icons.Rounded.Info, tr("det_about"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { toDelete = m }) {
                    Icon(Icons.Rounded.DeleteOutline, tr("delete"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (cloudOn && cloud.isNotEmpty()) {
            if (online.isNotEmpty()) item(key = "cloud") { SectionTitle(tr("cloud_section"), Modifier.padding(bottom = 8.dp)) }
            itemsIndexed(online, key = { _, m -> m.id }) { i, m ->
                ModelTile(
                    i, online.size, Modifier.animateItem(),
                    active = m.id == activeCloud,
                    title = m.displayName,
                    details = listOf(m.subtitle, if (m.info.image) tr("cloud_imagegen") else ""),
                    // A model that only makes pictures cannot hold a chat: it is picked by itself when one is asked for.
                    onClick = { if (m.info.imageOnly) M3Overlay.toast(tr("cloud_image_only"), M3Haptic.Error) else CloudStore.select(m.id) },
                    logo = makerLogo(m.info.id) ?: m.provider.logo,
                    badge = { CloudProviderLogo(m.provider, color = it) },
                ) {
                    IconButton(onClick = { CloudStore.removeModel(m.account.id, m.info.id) }) {
                        Icon(Icons.Rounded.DeleteOutline, tr("cst_remove"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (online.isEmpty() && files.isEmpty()) item(key = "none") { M3EmptyState(Icons.Rounded.Palette, tr("no_results")) }
            item(key = "manage") { Box(Modifier.padding(top = 12.dp)) { manageCloud() } }
        } else if (files.isEmpty()) {
            item(key = "none") { M3EmptyState(Icons.Rounded.Palette, tr("no_results")) }
        }
    }
    about?.let { m -> InstalledModelSheet(m) { about = null } }
    toDelete?.let { m ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(tr("delete_model_q")) },
            text = { Text(tr("delete_model_body", mapOf("name" to m.displayName, "size" to formatBytes(m.sizeBytes)))) },
            confirmButton = {
                M3DialogButtons(
                    dismissLabel = tr("cancel"),
                    onDismiss = { toDelete = null },
                    confirmLabel = tr("delete"),
                    destructive = true,
                    onConfirm = {
                        ModelManager.delete(m)
                        toDelete = null
                    },
                )
            },
        )
    }
}

/** One model of the list. A tap makes it the one that answers. */
@Composable
private fun ModelTile(
    index: Int,
    count: Int,
    modifier: Modifier,
    active: Boolean,
    title: String,
    details: List<String>,
    onClick: () -> Unit,
    logo: String?,
    badge: @Composable (tint: androidx.compose.ui.graphics.Color) -> Unit,
    trailing: @Composable () -> Unit,
) {
    val s = MaterialTheme.colorScheme
    M3SegmentTile(index, count, modifier, selected = active) {
        Row(
            Modifier.fillMaxWidth().m3Clickable(onClick = onClick, role = Role.RadioButton)
                .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (logo != null && !active) LogoBadge(logo, Icons.Rounded.Memory)
            else M3CookieBadge(color = if (active) s.primary else s.secondaryContainer, size = 44.dp) {
                if (active) Icon(Icons.Rounded.Check, null, tint = s.onPrimary) else badge(s.onSecondaryContainer)
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    (details + if (active) tr("in_use") else "").filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant,
                )
            }
            trailing()
        }
    }
}

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 6.dp, top = 12.dp, bottom = 2.dp).semantics { heading() },
    )
}

// ── Downloads ────────────────────────────────────────────────────────────────

/** Share done of a download, null while its size is not known. */
internal val DownloadTask.shownProgress: Float? get() = if (totalBytes > 0 || state != DownloadState.RUNNING) progress else null

/** Wavy line and numbers of a download. */
@Composable
internal fun TaskProgress(t: DownloadTask) {
    val s = MaterialTheme.colorScheme
    val failed = t.state == DownloadState.FAILED
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        M3WavyProgress(t.shownProgress, paused = t.state != DownloadState.RUNNING, color = if (failed) s.error else s.primary)
        val info = listOf(
            quantOf(t.fileName),
            formatBytes(t.doneBytes) + if (t.totalBytes > 0) " / ${formatBytes(t.totalBytes)}" else "",
            when {
                t.state == DownloadState.PAUSED -> tr("paused")
                t.waiting -> tr("n_reconnecting")
                t.bytesPerSec > 0 -> "${formatBytes(t.bytesPerSec)}/s"
                else -> ""
            },
        )
        Text(
            if (failed) errorText(t.error) else info.filter { it.isNotEmpty() }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = if (failed) s.error else s.onSurfaceVariant,
        )
    }
}

@Composable
private fun DownloadsTab() {
    val tasks by ModelManager.tasks.collectAsState()
    if (tasks.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(bottom = LocalBottomBarSpace.current), contentAlignment = Alignment.Center) {
            M3EmptyState(Icons.Rounded.CloudDownload, tr("no_downloads"))
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(tasks.values.toList(), key = { it.key }) { t ->
            M3PressCard(Modifier.animateItem()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            withoutSplit(t.fileName.substringAfterLast('/')).removeSuffix(".gguf"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        val buttons = if (t.isImport) 1 else 2
                        if (t.isImport) Unit // a copy cannot be paused
                        else if (t.state == DownloadState.RUNNING) {
                            M3BarAction(Icons.Rounded.Pause, tr("pause"), onClick = { ModelManager.pause(t.key) }, index = 0, groupSize = buttons)
                        } else {
                            M3BarAction(Icons.Rounded.PlayArrow, tr("resume"), onClick = { ModelManager.resume(t.key) }, index = 0, groupSize = buttons)
                        }
                        M3BarAction(Icons.Rounded.Close, tr("cancel"), onClick = { ModelManager.cancel(t.key) }, index = buttons - 1, groupSize = buttons)
                    }
                    TaskProgress(t)
                }
            }
        }
    }
}
