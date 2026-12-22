// The model store: suggestions for this device, then Hugging Face.
// Ported from Flutter: lib/screens/_models_page.dart
package com.picochat.app.ui.screens.models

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.picochat.app.data.hf.HfService
import com.picochat.app.data.model.HfModelSummary
import com.picochat.app.data.model.RecommendedModel
import com.picochat.app.data.model.formatBytes
import com.picochat.app.data.model.recommendedModels
import com.picochat.app.domain.DeviceSpecs
import com.picochat.app.domain.DownloadState
import com.picochat.app.domain.ModelManager
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.FadeSlideIn
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3FilterGroup
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3LinearProgress
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3PressCard
import com.picochat.app.ui.components.M3SearchField
import com.picochat.app.ui.components.M3Spinner
import com.picochat.app.ui.components.WavyLoader
import com.picochat.app.ui.components.staggerDelay
import com.picochat.app.util.fixed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val sizes = listOf("cat_all", "cat_light", "cat_balanced", "cat_power")

internal fun RecommendedModel.isOfSize(category: String) = when (category) {
    "cat_light" -> approxMb <= 900
    "cat_balanced" -> approxMb in 901..1500
    "cat_power" -> approxMb > 1500
    else -> true
}

/** 1234 -> "1.2k". */
internal fun compactCount(n: Long): String = when {
    n >= 1_000_000 -> "${fixed(n / 1_000_000.0, 1)}M"
    n >= 1000 -> "${fixed(n / 1000.0, 1)}k"
    else -> "$n"
}

/** Colours of a model: always the same for one repo, always from the theme. */
internal class ModelTint(val container: Color, val accent: Color, val onAccent: Color)

internal fun tintOf(repo: String, s: ColorScheme): ModelTint = when (repo.fold(7) { h, c -> (h * 31 + c.code) and 0xFFFFF } % 3) {
    0 -> ModelTint(s.primaryContainer, s.primary, s.onPrimary)
    1 -> ModelTint(s.secondaryContainer, s.secondary, s.onSecondary)
    else -> ModelTint(s.tertiaryContainer, s.tertiary, s.onTertiary)
}

/** First letter of a model in a cookie: its icon in the store. */
@Composable
internal fun ModelBadge(name: String, tint: ModelTint, size: Dp) {
    M3CookieBadge(tint.accent, size = size) {
        Text(
            name.firstOrNull()?.uppercase() ?: "?", color = tint.onAccent, fontWeight = FontWeight.ExtraBold,
            style = if (size > 50.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
internal fun MiniTag(label: String, color: Color) {
    Text(
        label, Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 9.dp, vertical = 3.dp),
        maxLines = 1, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
    )
}

/** Get, then the progress, then installed, like the button of an app store. */
@Composable
internal fun StoreAction(repo: String, busy: Boolean = false, kind: M3ButtonKind = M3ButtonKind.Tonal, onGet: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val installed by ModelManager.installed.collectAsState()
    val tasks by ModelManager.tasks.collectAsState()
    val task = tasks.values.firstOrNull { it.repo == repo && it.state != DownloadState.FAILED }
    when {
        installed.any { it.repo == repo } -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, null, Modifier.size(20.dp), tint = s.primary)
            Text(tr("store_installed"), style = t.labelLarge, fontWeight = FontWeight.Bold, color = s.primary)
        }
        task != null -> Column(Modifier.width(92.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            val known = task.totalBytes > 0
            M3LinearProgress(Modifier.fillMaxWidth(), value = if (known) task.progress else null)
            Text(if (known) "${(task.progress * 100).roundToInt()} %" else "…", style = t.labelSmall, color = s.onSurfaceVariant)
        }
        else -> M3LabelButton(tr("store_get"), onGet, kind = kind, icon = Icons.Rounded.Download, height = 40.dp, loading = busy)
    }
}

/** Starts the download of the usual file of [model], with its vision part when [vision]. Says how it went. */
internal suspend fun installRecommended(model: RecommendedModel, vision: Boolean) {
    try {
        ModelManager.downloadDefault(model.repo)
        if (vision) ModelManager.downloadProjector(model.repo)
        M3Overlay.toast(tr("download_started"))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        M3Overlay.toast(errorText(e))
    }
}

@Composable
internal fun DiscoverTab() {
    val s = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    var size by rememberSaveable { mutableStateOf(sizes[0]) }
    var results by remember { mutableStateOf<List<HfModelSummary>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var attempt by remember { mutableStateOf(0) }
    var detail by remember { mutableStateOf<RecommendedModel?>(null) }
    var files by remember { mutableStateOf<String?>(null) }
    val store = query.isBlank()

    // Searches by itself when the typing stops. A newer search cancels this one.
    LaunchedEffect(query, attempt) {
        loading = true
        error = null
        if (results != null) delay(450)
        try {
            results = HfService.search(query)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = errorText(e)
        }
        loading = false
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = ListPadding.calculateBottomPadding())) {
        item(key = "search") { M3SearchField(tr("hf_search_hint"), { query = it }, initial = query) }
        if (store) {
            item(key = "featured") {
                Column(Modifier.animateItem()) {
                    SectionTitle(tr("store_featured"), Modifier.padding(horizontal = 14.dp))
                    M3FilterGroup(sizes, size, { size = it }, { tr(it) }, Modifier.padding(top = 6.dp))
                    ForYouCard { detail = it }
                    // A new key per size plays the entrance of the cards again.
                    key(size) {
                        LazyRow(
                            Modifier.fillMaxWidth().padding(top = 12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(recommendedModels.filter { it.isOfSize(size) }, key = { _, m -> m.repo }) { i, m ->
                                FadeSlideIn(delayMs = staggerDelay(i, 70), dx = 0.08f) { FeaturedCard(m) { detail = m } }
                            }
                        }
                    }
                    SectionTitle(tr("hf_popular"), Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp))
                }
            }
        }
        val found = results
        when {
            error != null -> item(key = "error") {
                Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    Text(error.orEmpty(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = s.error)
                    M3LabelButton(tr("retry"), { attempt++ }, kind = M3ButtonKind.Tonal, icon = Icons.Rounded.Refresh, height = 48.dp)
                }
            }
            found == null -> item(key = "wait") { WavyLoader(label = tr("searching")) }
            else -> {
                if (loading) item(key = "busy") { Box(Modifier.fillMaxWidth().padding(bottom = 10.dp), Alignment.Center) { M3Spinner(Modifier.size(32.dp), s.primary) } }
                else if (found.isEmpty()) item(key = "none") {
                    Text(tr("no_results"), Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center, color = s.onSurfaceVariant)
                }
                itemsIndexed(found, key = { _, m -> "hf:${m.id}" }) { i, m ->
                    FadeSlideIn(Modifier.animateItem().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), delayMs = staggerDelay(i)) {
                        StoreRow(if (store) i + 1 else null, m) { files = m.id }
                    }
                }
            }
        }
    }

    detail?.let { m ->
        ModelDetailSheet(m, onDismiss = { detail = null }, onChooseFile = {
            detail = null
            files = m.repo
        })
    }
    files?.let { repo -> ModelFilesSheet(repo) { files = null } }
}

/** The biggest suggestion that fits in the memory of this device. */
@Composable
private fun ForYouCard(onOpen: (RecommendedModel) -> Unit) {
    val ram = remember { DeviceSpecs.ramGb() } ?: return
    val m = DeviceSpecs.bestFor(ram) ?: return
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    M3PressCard(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp), color = s.primaryContainer, onClick = { onOpen(m) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = s.onPrimaryContainer)
            Column(Modifier.weight(1f)) {
                Text(tr("store_for_you"), style = t.labelMedium, color = s.onPrimaryContainer)
                Text(m.title, style = t.titleMedium, fontWeight = FontWeight.ExtraBold, color = s.onPrimaryContainer)
                Text(tr("store_ram", mapOf("gb" to "${ram.roundToInt()}")), style = t.bodySmall, color = s.onPrimaryContainer)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = s.onPrimaryContainer)
        }
    }
}

@Composable
private fun FeaturedCard(m: RecommendedModel, onOpen: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val tint = tintOf(m.repo, s)
    val scope = rememberCoroutineScope()
    var starting by remember { mutableStateOf(false) }
    M3PressCard(Modifier.width(264.dp), color = tint.container, onClick = onOpen) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ModelBadge(m.title, tint, 52.dp)
                Spacer(Modifier.weight(1f))
                if (m.vision) Icon(Icons.Rounded.Visibility, tr("tag_vision"), Modifier.padding(end = 8.dp).size(18.dp), tint = tint.accent)
                Text(
                    m.params, Modifier.clip(RoundedCornerShape(10.dp)).background(tint.accent.copy(alpha = 0.22f)).padding(horizontal = 10.dp, vertical = 5.dp),
                    style = t.labelMedium, fontWeight = FontWeight.ExtraBold,
                )
            }
            Text(m.title, Modifier.padding(top = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = t.titleMedium, fontWeight = FontWeight.ExtraBold)
            Text(m.maker, style = t.labelSmall, fontWeight = FontWeight.Bold, color = tint.accent)
            Text(
                tr(m.blurbKey), Modifier.padding(top = 4.dp, bottom = 8.dp), minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = t.bodySmall, color = s.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { m.tags.take(3).forEach { MiniTag(tr(it), tint.accent) } }
            Row(Modifier.padding(top = 10.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("~${formatBytes(m.approxMb * 1024L * 1024L)}", Modifier.weight(1f), style = t.labelLarge, fontWeight = FontWeight.Bold)
                StoreAction(m.repo, starting, M3ButtonKind.Filled) { // tonal would melt into the card
                    if (!starting) scope.launch {
                        starting = true
                        try {
                            installRecommended(m, vision = false)
                        } finally {
                            starting = false
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreRow(rank: Int?, m: HfModelSummary, onOpen: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    M3PressCard(color = s.surfaceContainerLow, padding = 12.dp, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (rank != null) {
                Text("$rank", Modifier.width(24.dp), textAlign = TextAlign.Center, style = t.titleSmall, fontWeight = FontWeight.ExtraBold, color = s.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
            }
            ModelBadge(m.name, tintOf(m.id, s), 44.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(m.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = t.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (m.gated) "${m.author} · ${tr("gated")}" else m.author,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = t.bodySmall, color = s.onSurfaceVariant,
                )
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Count(Icons.Rounded.Download, m.downloads)
                    Count(Icons.Rounded.Favorite, m.likes)
                }
            }
            StoreAction(m.id, onGet = onOpen)
        }
    }
}

@Composable
private fun Count(icon: ImageVector, n: Long) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(14.dp), tint = color)
        Text(compactCount(n), style = MaterialTheme.typography.bodySmall, color = color)
    }
}
