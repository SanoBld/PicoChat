// Sheets of the store: the details of a suggested model, and the files of a Hugging Face repo.
// Ported from Flutter: lib/screens/_models_page.dart
package com.picochat.app.ui.screens.models

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.data.hf.HfService
import com.picochat.app.data.model.HfFileInfo
import com.picochat.app.data.model.RecommendedModel
import com.picochat.app.data.model.formatBytes
import com.picochat.app.domain.DeviceSpecs
import com.picochat.app.domain.DownloadState
import com.picochat.app.domain.ModelManager
import com.picochat.app.l10n.Strings
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.FadeSlideIn
import com.picochat.app.ui.components.M3BarAction
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3LinearProgress
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.WavyLoader
import com.picochat.app.ui.components.staggerDelay
import com.picochat.app.ui.screens.settings.SettingSwitchRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** How a model that needs [minRam] GB runs with [ram] GB: "store_fits", "store_tight" or "store_toobig". */
internal fun fitKey(ram: Double, minRam: Int): String = when {
    ram >= minRam -> "store_fits"
    ram >= minRam * 0.7 -> "store_tight"
    else -> "store_toobig"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelDetailSheet(m: RecommendedModel, onDismiss: () -> Unit, onChooseFile: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val tint = tintOf(m.repo, s)
    val scope = rememberCoroutineScope()
    var vision by remember { mutableStateOf(true) }
    var starting by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = s.surfaceContainerLow) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FadeSlideIn {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    ModelBadge(m.title, tint, 56.dp)
                    Column(Modifier.weight(1f)) {
                        Text(m.title, style = t.titleLarge, fontWeight = FontWeight.ExtraBold)
                        Text(m.maker, style = t.bodyMedium, color = s.onSurfaceVariant)
                    }
                    if (m.vision) Icon(Icons.Rounded.Visibility, tr("tag_vision"), tint = tint.accent)
                }
            }
            FadeSlideIn(delayMs = 60) { Text(m.about[Strings.lang] ?: m.about["en"] ?: tr(m.blurbKey), style = t.bodyMedium) }
            FadeSlideIn(delayMs = 120) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Fact(Icons.Rounded.Memory, m.params, tr("det_size"), tint, Modifier.weight(1f))
                    Fact(Icons.Rounded.SdStorage, formatBytes(m.approxMb * 1024L * 1024L), tr("det_file"), tint, Modifier.weight(1f))
                    Fact(Icons.Rounded.DeveloperBoard, "${m.minRamGb} GB", "RAM", tint, Modifier.weight(1f))
                    Fact(Icons.AutoMirrored.Rounded.Notes, "${m.ctxK}k", tr("det_context"), tint, Modifier.weight(1f))
                }
            }
            if (m.tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.tags.forEach { MiniTag(tr(it), tint.accent) }
                }
            }
            DeviceSpecs.ramGb()?.let { ram ->
                val key = fitKey(ram, m.minRamGb)
                val color = when (key) {
                    "store_fits" -> s.primary
                    "store_tight" -> s.tertiary
                    else -> s.error
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(color.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (key == "store_fits") Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber, null, Modifier.size(20.dp), tint = color)
                    Text(tr(key), style = t.bodyMedium, fontWeight = FontWeight.Bold, color = color)
                }
            }
            if (m.vision) VisionSwitch(vision, null) { vision = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                M3LabelButton(tr("detail_choose_quant"), onChooseFile, Modifier.weight(1f), M3ButtonKind.Tonal, Icons.Rounded.Tune, expand = true, height = 48.dp)
                StoreAction(m.repo, starting, M3ButtonKind.Filled) {
                    if (!starting) scope.launch {
                        starting = true
                        try {
                            installRecommended(m, m.vision && vision)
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
private fun Fact(icon: ImageVector, value: String, label: String, tint: ModelTint, modifier: Modifier) {
    val t = MaterialTheme.typography
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(tint.container).padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.padding(bottom = 4.dp).size(18.dp), tint = tint.accent)
        Text(value, maxLines = 1, style = t.titleSmall, fontWeight = FontWeight.ExtraBold)
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = t.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Also download the part that reads images. */
@Composable
private fun VisionSwitch(on: Boolean, sizeBytes: Long?, onChange: (Boolean) -> Unit) {
    SettingSwitchRow(
        Icons.Rounded.Image, tr("detail_vision_opt"), on, onChange,
        Modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        subtitle = sizeBytes?.let { "+${formatBytes(it)}" },
    )
}

/** Every .gguf file of [repo], one download button each. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelFilesSheet(repo: String, onDismiss: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<HfFileInfo>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var vision by remember { mutableStateOf(false) }
    val installed by ModelManager.installed.collectAsState()
    val tasks by ModelManager.tasks.collectAsState()
    LaunchedEffect(repo) {
        try {
            all = HfService.listFiles(repo)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = errorText(e)
        }
    }

    fun get(f: HfFileInfo) {
        ModelManager.download(repo, f)
        M3Overlay.toast(tr("download_started"))
        if (vision) scope.launch {
            try {
                ModelManager.downloadProjector(repo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                M3Overlay.toast(errorText(e))
            }
        }
    }

    ModalBottomSheet(onDismiss, containerColor = s.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().heightIn(min = 320.dp)) {
            Row(Modifier.padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(repo, Modifier.weight(1f), style = t.titleMedium, fontWeight = FontWeight.ExtraBold)
                M3BarAction(Icons.AutoMirrored.Rounded.OpenInNew, tr("open_hf"), onClick = { M3Overlay.openUrl("${HfService.endpoint()}/$repo") }, index = 0, groupSize = 1)
            }
            Text(tr("files_hint"), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = t.bodySmall, color = s.onSurfaceVariant)
            val files = all?.filterNot { it.isProjector }
            val projector = all?.let { HfService.pickProjector(it) }
            when {
                error != null -> Text(error.orEmpty(), Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center, color = s.error)
                files == null -> WavyLoader()
                files.isEmpty() -> Text(tr("no_gguf"), Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center)
                else -> {
                    val best = HfService.pickDefault(files)
                    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 12.dp, bottom = 32.dp)) {
                        if (projector != null) item(key = "vision") { VisionSwitch(vision, projector.sizeBytes) { vision = it } }
                        itemsIndexed(files, key = { _, f -> f.name }) { i, f ->
                            val key = ModelManager.key(repo, f.name)
                            val task = tasks[key]?.takeIf { it.state != DownloadState.FAILED }
                            FadeSlideIn(delayMs = staggerDelay(i)) {
                                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                        Text(f.quant.ifEmpty { f.name }, style = t.titleSmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            if (f == best) "${formatBytes(f.sizeBytes)} · ${tr("recommended")}" else formatBytes(f.sizeBytes),
                                            style = t.bodySmall, color = if (f == best) s.primary else s.onSurfaceVariant,
                                        )
                                        Text(f.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, style = t.bodySmall, color = s.onSurfaceVariant)
                                    }
                                    when {
                                        installed.any { it.id == key } -> Icon(Icons.Rounded.CheckCircle, tr("store_installed"), Modifier.padding(end = 12.dp), tint = s.primary)
                                        task != null -> M3LinearProgress(Modifier.width(64.dp), value = if (task.totalBytes > 0) task.progress else null)
                                        else -> M3BarAction(Icons.Rounded.Download, tr("download"), onClick = { get(f) }, index = 0, groupSize = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
