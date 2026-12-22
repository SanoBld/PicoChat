package com.picochat.app.ui.screens.models

import com.picochat.app.data.model.recommendedModels
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.picochat.app.data.hf.HfException
import com.picochat.app.data.hf.HfService
import com.picochat.app.data.model.HfFileInfo
import com.picochat.app.data.model.HfModelSummary
import com.picochat.app.data.model.InstalledModel
import com.picochat.app.data.model.RecommendedModel
import com.picochat.app.data.model.formatBytes
import com.picochat.app.data.store.Prefs
import androidx.compose.runtime.collectAsState
import com.picochat.app.domain.DownloadState
import com.picochat.app.domain.DownloadTask
import com.picochat.app.domain.ModelManager
import com.picochat.app.l10n.Strings
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3BarAction
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3Chip
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3EmptyState
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3LinearProgress
import com.picochat.app.ui.components.M3PressCard
import com.picochat.app.ui.components.M3SearchField
import com.picochat.app.ui.components.M3SegmentTile
import com.picochat.app.ui.components.M3ShapedBox
import com.picochat.app.ui.components.M3TabSwitch
import com.picochat.app.ui.navigation.LocalBottomBarSpace
import com.picochat.app.ui.screens.settings.SettingsNote
import com.picochat.app.ui.theme.M3Switcher
import com.picochat.app.ui.theme.m3Clickable
import io.ktor.client.request.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val ListPadding: PaddingValues
    @Composable get() = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = LocalBottomBarSpace.current + 24.dp)

/** Models: what to download, what is installed, what is coming in. */
@Composable
fun ModelsScreen() {
    var tab by rememberSaveable { mutableStateOf(0) }
    val tasks by ModelManager.tasks.collectAsState()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text(
            tr("nav_models"),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
        )
        M3TabSwitch(
            labels = listOf(
                tr("tab_discover"),
                tr("tab_installed"),
                if (tasks.isEmpty()) tr("tab_downloads") else "${tr("tab_downloads")} (${tasks.size})",
            ),
            icons = listOf(Icons.Rounded.Explore, Icons.Rounded.Memory, Icons.Rounded.Download),
            selectedIndex = tab,
            onSelect = { tab = it },
        )
        M3Switcher(tab, Modifier.weight(1f)) { t ->
            when (t) {
                0 -> DiscoverTab()
                1 -> InstalledTab()
                else -> DownloadsTab()
            }
        }
    }
}

private fun errorText(e: Exception): String = if (e is HfException) tr("err_${e.kind}") else (e.message ?: tr("err_t_other"))

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun DiscoverTab() {
    val scope = rememberCoroutineScope()
    val installed by ModelManager.installed.collectAsState()
    val tasks by ModelManager.tasks.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<HfModelSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var files by remember { mutableStateOf<Map<String, List<HfFileInfo>>>(emptyMap()) }

    /** Runs a network call and shows what went wrong under the search field. */
    fun run(block: suspend () -> Unit) {
        scope.launch {
            error = ""
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = errorText(e)
            }
        }
    }

    fun search() {
        if (loading) return
        loading = true
        run {
            try {
                results = HfService.search(query)
            } finally {
                loading = false
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "rec") { SectionTitle(tr("rec_title")) }
        items(recommendedModels, key = { "rec:${it.repo}" }) { rec ->
            RecommendedCard(
                rec,
                installed = installed.any { it.repo == rec.repo },
                task = tasks.values.firstOrNull { it.repo == rec.repo },
                onDownload = { run { ModelManager.downloadDefault(rec.repo) } },
            )
        }
        item(key = "search") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle(tr("hf_popular"))
                M3SearchField(
                    hint = tr("hf_search_hint"),
                    onChanged = { query = it },
                    initial = query,
                    padding = PaddingValues(0.dp),
                    onSearch = { search() },
                )
                M3LabelButton(
                    tr("search"), onClick = { search() }, kind = M3ButtonKind.Tonal, icon = Icons.Rounded.Search,
                    expand = true, loading = loading, height = 48.dp,
                )
                if (error.isNotEmpty()) SettingsNote(Icons.Rounded.ErrorOutline, error, tone = 2)
            }
        }
        items(results, key = { "hf:${it.id}" }) { r ->
            ResultCard(
                r,
                files = files[r.id],
                onListFiles = { run { files = files + (r.id to HfService.listFiles(r.id)) } },
                modifier = Modifier.animateItem(),
            )
        }
    }
}

@Composable
private fun ResultCard(r: HfModelSummary, files: List<HfFileInfo>?, onListFiles: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    M3PressCard(modifier.animateContentSize(), onClick = if (files == null) onListFiles else null) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(r.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("${r.author} · ↓ ${r.downloads}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            if (files == null) {
                Text(tr("files_hint"), style = MaterialTheme.typography.labelLarge, color = scheme.primary, modifier = Modifier.padding(top = 4.dp))
            }
            files?.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        Text(formatBytes(f.sizeBytes), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                    if (!f.isProjector && !ModelManager.isInstalled(r.id, f.name)) {
                        M3BarAction(Icons.Rounded.Download, tr("download"), onClick = { ModelManager.download(r.id, f) })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecommendedCard(rec: RecommendedModel, installed: Boolean, task: DownloadTask?, onDownload: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val about = rec.about[Strings.lang] ?: rec.about["en"] ?: ""
    M3PressCard(Modifier.animateContentSize()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                M3ShapedBox(seed = rec.repo, size = 48.dp) {
                    Box(Modifier.fillMaxSize().background(scheme.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Memory, contentDescription = null, tint = scheme.onPrimaryContainer)
                    }
                }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(rec.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "${rec.maker} · ${rec.params} · ~${formatBytes(rec.approxMb * 1024L * 1024L)} · ${rec.minRamGb} GB RAM",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            Text(tr(rec.blurbKey), style = MaterialTheme.typography.bodyMedium)
            if (about.isNotEmpty()) Text(about, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                rec.tags.forEach { M3Chip(tr(it), selected = false, onSelected = null, compact = true) }
            }
            when {
                installed -> M3Chip(tr("tab_installed"), selected = true, onSelected = null, icon = Icons.Rounded.Check, compact = true)
                task != null -> TaskProgress(task)
                else -> M3LabelButton(tr("download"), onClick = onDownload, kind = M3ButtonKind.Tonal, icon = Icons.Rounded.Download, height = 48.dp)
            }
        }
    }
}

@Composable
private fun TaskProgress(t: DownloadTask) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        M3LinearProgress(value = t.progress, modifier = Modifier.fillMaxWidth())
        val status = when (t.state) {
            DownloadState.RUNNING -> "${formatBytes(t.doneBytes)} / ${formatBytes(t.totalBytes)} · ${formatBytes(t.bytesPerSec)}/s"
            DownloadState.PAUSED -> tr("paused")
            DownloadState.FAILED -> tr("err_${t.error}").let { if (it == "err_${t.error}") t.error else it }
        }
        Text(
            status,
            style = MaterialTheme.typography.bodySmall,
            color = if (t.state == DownloadState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun InstalledTab() {
    val scheme = MaterialTheme.colorScheme
    val installed by ModelManager.installed.collectAsState()
    var toDelete by remember { mutableStateOf<InstalledModel?>(null) }
    if (installed.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { M3EmptyState(Icons.Rounded.Memory, tr("no_installed")) }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding) {
        itemsIndexed(installed, key = { _, m -> m.id }) { i, m ->
            val active = Prefs.activeModelId.value == m.id
            M3SegmentTile(i, installed.size, Modifier.animateItem(), selected = active) {
                Row(
                    Modifier.fillMaxWidth().m3Clickable(onClick = { ModelManager.setActive(m.id) }, role = Role.RadioButton)
                        .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    M3CookieBadge(color = if (active) scheme.primary else scheme.secondaryContainer, size = 44.dp) {
                        Icon(
                            if (active) Icons.Rounded.Check else Icons.Rounded.Memory,
                            contentDescription = null,
                            tint = if (active) scheme.onPrimary else scheme.onSecondaryContainer,
                        )
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(m.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        Text("${m.quant} · ${formatBytes(m.sizeBytes)}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { toDelete = m }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = tr("delete"), tint = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    toDelete?.let { m ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(tr("delete_model_q")) },
            text = { Text(tr("delete_model_body")) },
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

@Composable
private fun DownloadsTab() {
    val tasks by ModelManager.tasks.collectAsState()
    if (tasks.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { M3EmptyState(Icons.Rounded.CloudDownload, tr("no_downloads")) }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(tasks.values.toList(), key = { it.key }) { t ->
            M3PressCard(Modifier.animateItem()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            t.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        if (t.state == DownloadState.RUNNING) {
                            M3BarAction(Icons.Rounded.Pause, tr("pause"), onClick = { ModelManager.pause(t.key) }, index = 0, groupSize = 2)
                        } else {
                            M3BarAction(Icons.Rounded.PlayArrow, tr("resume"), onClick = { ModelManager.resume(t.key) }, index = 0, groupSize = 2)
                        }
                        M3BarAction(Icons.Rounded.Close, tr("cancel"), onClick = { ModelManager.cancel(t.key) }, index = 1, groupSize = 2)
                    }
                    TaskProgress(t)
                }
            }
        }
    }
}
