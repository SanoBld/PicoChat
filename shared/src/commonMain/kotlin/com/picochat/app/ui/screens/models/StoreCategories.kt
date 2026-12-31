// The categories of the store: what one wants an AI for.
package com.picochat.app.ui.screens.models

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.model.RecommendedModel
import com.picochat.app.data.model.formatBytes
import com.picochat.app.data.model.recommendedModels
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.Abilities
import com.picochat.app.domain.SherpaModels
import com.picochat.app.domain.VoiceDownloads
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.LogoBadge
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3PressCard
import com.picochat.app.ui.components.M3WavyProgress
import com.picochat.app.ui.components.makerLogo
import com.picochat.app.ui.screens.settings.logo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class StoreCategory(val title: String, val about: String) {
    ALL("cat_all", ""),
    GENERAL("kind_general", "kind_general_about"),
    TEXT("kind_text", "kind_text_about"),
    CODE("kind_code", "kind_code_about"),
    PHOTO("kind_photo", "kind_photo_about"),
    SOUND("kind_sound", "kind_sound_about"),
    THREE_D("kind_3d", "kind_3d_about"),
}

/** The suggestions of a category, lightest first. Sound has none: its models are not chat models. */
internal fun modelsOf(category: StoreCategory): List<RecommendedModel> = recommendedModels.filter { m ->
    val billions = Abilities.billionsOf(m.params) ?: 0.0
    when (category) {
        StoreCategory.ALL -> true
        StoreCategory.GENERAL -> !m.specialist && "tag_multi" in m.tags && billions >= 2
        StoreCategory.TEXT -> !m.vision
        StoreCategory.CODE -> "tag_code" in m.tags
        StoreCategory.PHOTO -> m.vision
        StoreCategory.SOUND -> false
        StoreCategory.THREE_D -> "tag_code" in m.tags && billions >= 4
    }
}.sortedBy { it.approxMb }

internal fun LazyListScope.categoryItems(
    category: StoreCategory,
    onCloud: () -> Unit,
    onOpen: (RecommendedModel) -> Unit,
    onFiles: (String) -> Unit,
) {
    item(key = "about-${category.name}") {
        Text(
            tr(category.about), Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (category == StoreCategory.SOUND) {
        soundItems()
        return
    }
    if (category == StoreCategory.PHOTO) item(key = "read-title") { SectionTitle(tr("photo_read"), Modifier.padding(horizontal = 14.dp)) }
    items(modelsOf(category), key = { "cat:${it.repo}" }) { m ->
        SuggestionRow(m, Modifier.animateItem().padding(start = 16.dp, end = 16.dp, top = 8.dp)) { onOpen(m) }
    }
    if (category == StoreCategory.PHOTO) {
        item(key = "shelf-vision") { ShelfCarousel(Shelf.VISION, onFiles) }
        item(key = "draw") { DrawCard(onCloud) }
    }
    if (category == StoreCategory.CODE) item(key = "shelf-code") { ShelfCarousel(Shelf.CODE, onFiles) }
}

@Composable
private fun SuggestionRow(m: RecommendedModel, modifier: Modifier, onOpen: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    M3PressCard(modifier, color = s.surfaceContainerLow, padding = 12.dp, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModelBadge(m.title, tintOf(m.repo, s), 44.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(m.title, style = t.titleSmall, fontWeight = FontWeight.Bold)
                Text("${m.maker} · ~${formatBytes(m.approxMb * 1024L * 1024L)}", style = t.bodySmall, color = s.onSurfaceVariant)
            }
            StoreAction(m.repo, onGet = onOpen)
        }
    }
}

/** No model to install draws yet: the cloud ones do. */
@Composable
private fun DrawCard(onCloud: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val accounts by CloudStore.accounts.collectAsState()
    val painters = remember(accounts, Prefs.cloudEnabled.value) { if (Prefs.cloudEnabled.value) CloudStore.imageModels() else emptyList() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        SectionTitle(tr("photo_make"))
        Text(tr("photo_make_about"), Modifier.padding(horizontal = 6.dp), style = t.bodyMedium, color = s.onSurfaceVariant)
        painters.forEach { m ->
            Row(Modifier.padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                LogoBadge((makerLogo(m.info.id) ?: m.provider.logo).orEmpty(), Icons.Rounded.Cloud, 36.dp)
                Column(Modifier.weight(1f)) {
                    Text(m.displayName, style = t.titleSmall, fontWeight = FontWeight.Bold)
                    Text(m.subtitle, style = t.bodySmall, color = s.onSurfaceVariant)
                }
            }
        }
        M3LabelButton(tr("photo_make_cloud"), onCloud, kind = M3ButtonKind.Tonal, icon = Icons.Rounded.Cloud, height = 48.dp)
    }
}

private val voiceNames = listOf("fr" to "Français", "en" to "English", "es" to "Español", "de" to "Deutsch")

/** The voice models of the app: they listen and speak for every AI. */
private fun LazyListScope.soundItems() {
    if (!SherpaModels.supported) {
        item(key = "sound-none") {
            Text(tr("sound_unsupported"), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    item(key = "listen-title") { SectionTitle(tr("sound_listen"), Modifier.padding(horizontal = 14.dp)) }
    item(key = "asr") {
        VoiceRow(VoiceDownloads.ASR, Icons.Rounded.Mic, "NVIDIA Canary", tr("sound_listen_about", mapOf("size" to "150 MB")))
    }
    item(key = "speak-title") { SectionTitle(tr("sound_speak"), Modifier.padding(horizontal = 14.dp)) }
    items(voiceNames, key = { "voice:${it.first}" }) { (lang, name) ->
        VoiceRow(lang, Icons.Rounded.RecordVoiceOver, name, tr("sound_speak_about", mapOf("size" to "64 MB")))
    }
}

@Composable
private fun VoiceRow(key: String, icon: ImageVector, title: String, subtitle: String) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val tasks by VoiceDownloads.tasks.collectAsState()
    val progress by SherpaModels.progress.collectAsState()
    val task = tasks[key]
    var ready by remember { mutableStateOf<Boolean?>(null) }
    // Read again each time a download starts or ends.
    LaunchedEffect(key, task == null) { ready = withContext(Dispatchers.Default) { VoiceDownloads.isReady(key) } }
    val busy = task != null && task.state != VoiceDownloads.State.FAILED
    M3PressCard(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), color = s.surfaceContainerLow, padding = 12.dp,
        onClick = { if (ready == false && !busy) VoiceDownloads.start(key) },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = s.primary)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), Arrangement.spacedBy(2.dp)) {
                Text(title, style = t.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (task?.state == VoiceDownloads.State.FAILED) "${tr("vm_dl_fail")}: ${task.error}" else subtitle,
                    style = t.bodySmall, color = s.onSurfaceVariant,
                )
                if (busy) M3WavyProgress(progress.takeIf { task.state == VoiceDownloads.State.RUNNING }, Modifier.fillMaxWidth().padding(top = 6.dp))
            }
            when {
                ready == true -> Icon(Icons.Rounded.CheckCircle, tr("store_installed"), tint = s.primary)
                ready == false && !busy -> M3LabelButton(tr("store_get"), { VoiceDownloads.start(key) }, kind = M3ButtonKind.Tonal, icon = Icons.Rounded.Download, height = 40.dp)
            }
        }
    }
}
