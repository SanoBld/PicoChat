package com.picochat.app.ui.screens.chat

import androidx.compose.material.icons.rounded.FolderZip
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.util.Zip
import com.picochat.app.util.FilePick
import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.ui.screens.files.openFile
import com.picochat.app.ui.screens.files.icon
import com.picochat.app.ui.screens.files.FileKind
import com.picochat.app.domain.DocStore
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.picochat.app.core.M3Haptic
import com.picochat.app.data.model.formatBytes
import com.picochat.app.domain.FileOutput
import com.picochat.app.domain.GeneratedFile
import com.picochat.app.domain.WebSearch
import com.picochat.app.l10n.tr
import com.picochat.app.platform.AppShare
import com.picochat.app.ui.components.FadeSlideIn
import com.picochat.app.ui.components.M3BarAction
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3PressCard
import com.picochat.app.ui.components.M3SegmentTile
import com.picochat.app.ui.components.MarkdownLite
import com.picochat.app.ui.components.staggerDelay
import com.picochat.app.ui.theme.m3Clickable
import io.github.vinceglb.filekit.name
import io.ktor.client.request.get
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** "bbc.com, lemonde.fr +3" */
internal fun sourcesLabel(sources: List<JsonObject>): String {
    val names = sources.map { it.field("domain") }.filter { it.isNotEmpty() }.distinct().take(2).joinToString(", ")
    return if (sources.size > 2) "$names +${sources.size - 2}" else names
}

private fun JsonObject.field(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), content = content)
    }
}

/** The web pages an answer comes from. */
@Composable
internal fun SourcesSheet(sources: List<JsonObject>, onDismiss: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    ChatSheet(onDismiss) {
        Row(Modifier.padding(start = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            M3CookieBadge(color = s.primary, size = 40.dp) { Icon(Icons.Rounded.Public, contentDescription = null, tint = s.onPrimary) }
            Text("${tr("sources_title")} · ${sources.size}", Modifier.padding(start = 12.dp), style = t.titleLarge, fontWeight = FontWeight.ExtraBold)
        }
        LazyColumn {
            itemsIndexed(sources) { i, src ->
                FadeSlideIn(delayMs = staggerDelay(i)) {
                    M3SegmentTile(i, sources.size) {
                        Row(
                            Modifier.fillMaxWidth().m3Clickable(onClick = { M3Overlay.openUrl(src.field("url")) }).padding(start = 10.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SourcePicture(src.field("url"), src.field("domain"))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(src.field("title"), style = t.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(src.field("domain"), style = t.bodySmall, fontWeight = FontWeight.SemiBold, color = s.primary, maxLines = 1)
                            }
                            Icon(Icons.Rounded.NorthEast, contentDescription = null, tint = s.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Picture of the page, or the first letter of the site while it loads or when it has none. */
@Composable
private fun SourcePicture(url: String, domain: String) {
    val s = MaterialTheme.colorScheme
    val picture by produceState<String?>(null, url) { value = WebSearch.thumb(url) }
    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
        M3CookieBadge(color = s.secondaryContainer, size = 56.dp) {
            Text(domain.take(1).uppercase().ifEmpty { "?" }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = s.onSecondaryContainer)
        }
        picture?.let {
            AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)))
        }
    }
}

/** Developer mode: everything that was sent to the AI. */
@Composable
internal fun PromptSheet(prompt: String, onDismiss: () -> Unit) {
    ChatSheet(onDismiss) {
        SheetTitle(tr("dev_prompt_title")) {
            M3BarAction(Icons.Rounded.ContentCopy, tr("copy"), onClick = { M3Overlay.copy(prompt, tr("copied")) }, index = 0, groupSize = 1)
        }
        SelectionContainer(Modifier.verticalScroll(rememberScrollState())) { CodeText(prompt) }
    }
}

@Composable
internal fun SheetTitle(title: String, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 10.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
        Text(
            title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
private fun CodeText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
}

// ── Files written by the AI ──────────────────────────────────────────────────

/** The file as the app changed it for this message, or made from its text. */
private fun bytesOf(file: GeneratedFile, message: ChatMessage): ByteArray =
    DocStore.find(message, file.name)?.let(DocStore::bytes) ?: FileOutput.bytes(file)

private suspend fun saveBytes(name: String, bytes: ByteArray) {
    if (FilePick.save(name, bytes)) M3Overlay.toast(tr("file_saved"), M3Haptic.Success)
}

/** A file of the answer: a press opens it, the buttons share and save it. */
@Composable
internal fun WrittenFileCard(file: GeneratedFile, message: ChatMessage) {
    val s = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val nav = currentNav()
    val bytes = remember(file, message.id) { bytesOf(file, message) }
    val kind = FileKind.of(file.name)
    FadeSlideIn(Modifier.padding(top = 6.dp)) {
        M3PressCard(Modifier.widthIn(max = 420.dp), color = s.secondaryContainer, padding = 10.dp, onClick = { nav.openFile(file.name, bytes, file.content) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                M3CookieBadge(color = s.secondary, size = 44.dp) {
                    Icon(kind.icon, contentDescription = null, tint = s.onSecondary, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(file.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, color = s.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${formatBytes(bytes.size.toLong())} · ${tr("viewer_open")}",
                        style = MaterialTheme.typography.bodySmall, color = s.onSecondaryContainer.copy(alpha = 0.7f),
                    )
                }
                val count = if (AppShare.supported) 2 else 1
                if (AppShare.supported) {
                    M3BarAction(Icons.Rounded.Share, tr("share"), onClick = { scope.launch { AppShare.file(file.name, bytes) } }, index = 0, groupSize = count)
                }
                M3BarAction(Icons.Rounded.Download, tr("download"), onClick = { scope.launch { saveBytes(file.name, bytes) } }, index = count - 1, groupSize = count)
            }
        }
    }
}

/** Saves all the files of an answer at once, in one archive. */
@Composable
internal fun AllFilesButton(files: List<GeneratedFile>, message: ChatMessage) {
    val scope = rememberCoroutineScope()
    M3LabelButton(
        tr("viewer_zip_all"),
        onClick = {
            scope.launch {
                val zip = Zip.pack(files.distinctBy { it.name }.map { it.name to bytesOf(it, message) })
                saveBytes("files.zip", zip)
            }
        },
        modifier = Modifier.padding(top = 8.dp), kind = M3ButtonKind.Tonal, icon = Icons.Rounded.FolderZip,
    )
}
