// Ported from LastStats: ui/screens/settings/UpdateHistoryPage.kt
// settings-search: updates
package com.picochat.app.ui.screens.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.core.IoDispatcher
import com.picochat.app.data.update.Releases
import com.picochat.app.data.update.UpdateInfo
import com.picochat.app.l10n.tr
import com.picochat.app.platform.AppInstaller
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3EmptyState
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3WavyCircle
import com.picochat.app.ui.components.MarkdownLite
import com.picochat.app.ui.components.PageScaffold
import com.picochat.app.ui.navigation.LocalBottomBarSpace
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.util.AppInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** Every version published, the newest first: a tap opens what changed. */
@Composable
fun UpdateHistoryPage(nav: NavController) {
    var releases by remember { mutableStateOf<List<UpdateInfo>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(attempt) {
        failed = false
        try {
            releases = withContext(IoDispatcher) { Releases.fetchAll(AppInstaller.kind()) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }

    PageScaffold(title = tr("upd_history"), onBack = { nav.pop() }) { pad ->
        val list = releases
        Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.TopCenter) {
            when {
                failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    M3EmptyState(Icons.Rounded.CloudOff, tr("upd_failed"))
                    M3LabelButton(tr("retry"), onClick = { attempt++ }, kind = M3ButtonKind.Tonal, height = 48.dp)
                }
                list == null -> M3WavyCircle(Modifier.padding(48.dp))
                list.isEmpty() -> M3EmptyState(Icons.Rounded.Schedule, tr("upd_none") + "\n" + tr("upd_none_sub"))
                else -> LazyColumn(
                    Modifier.widthIn(max = 760.dp).fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 24.dp + LocalBottomBarSpace.current),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(list, key = { it.version }) { ReleaseCard(it, latest = it === list.first()) }
                }
            }
        }
    }
}

@Composable
private fun ReleaseCard(r: UpdateInfo, latest: Boolean) {
    val s = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    var open by rememberSaveable(r.version) { mutableStateOf(latest) }
    Column(Modifier.fillMaxWidth().clip(shape).background(s.surfaceContainer).animateContentSize()) {
        Row(Modifier.fillMaxWidth().m3Clickable(onClick = { open = !open }, shape = shape).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("v${r.version}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = s.onSurface)
                    if (r.version == AppInfo.VERSION) ReleaseTag(tr("upd_installed"), s.primary)
                    else if (latest) ReleaseTag(tr("upd_latest"), s.tertiary)
                    if (r.isBeta) ReleaseTag(tr("upd_beta"), s.secondary)
                }
                r.publishedAt?.let { Text(releaseDate(it), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant) }
            }
            Spacer(Modifier.width(8.dp))
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = s.onSurfaceVariant)
        }
        if (open) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                MarkdownLite(
                    text = r.notes.ifEmpty { tr("upd_no_notes") },
                    style = MaterialTheme.typography.bodyMedium.copy(color = s.onSurface),
                )
                Spacer(Modifier.height(8.dp))
                M3LabelButton(
                    tr("upd_page"), onClick = { M3Overlay.openUrl(r.pageUrl) },
                    icon = Icons.Rounded.OpenInNew, kind = M3ButtonKind.Text, height = 40.dp,
                )
            }
        }
    }
}

@Composable
internal fun ReleaseTag(label: String, color: Color) = Text(
    label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = color,
    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp),
)
