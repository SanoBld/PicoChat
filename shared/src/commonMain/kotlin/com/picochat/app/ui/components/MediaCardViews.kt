package com.picochat.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.domain.Pictures
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.domain.Wav
import com.picochat.app.domain.audioError
import com.picochat.app.l10n.tr
import com.picochat.app.platform.AppShare
import com.picochat.app.platform.AudioOut
import com.picochat.app.util.Disk
import com.picochat.app.util.FilePick
import com.picochat.app.util.text
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import okio.Path.Companion.toPath

private val shape = RoundedCornerShape(22.dp)

private fun JsonObject.value(key: String) = get(key).text().orEmpty()

/** A card while it is being made, or after it failed. */
@Composable
private fun MediaWaiting(title: String, failed: Boolean, action: String, onAction: () -> Unit) {
    val s = MaterialTheme.colorScheme
    Row(
        Modifier.widthIn(max = 540.dp).fillMaxWidth().clip(shape).background(if (failed) s.errorContainer else s.surfaceContainerLow)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!failed) M3Spinner(Modifier.size(18.dp), s.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = if (failed) s.onErrorContainer else s.onSurface)
            if (failed) {
                Spacer(Modifier.height(8.dp))
                TintPill(action, Icons.Rounded.Refresh, s.error, s.onError, onAction)
            }
        }
    }
}

/** A real photo found on Wikipedia, with its page. */
@Composable
internal fun PhotoCard(d: JsonObject, onRetry: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val name = d.value("title").ifEmpty { d.value("query") }
    when (d.value("state")) {
        "done" -> {
            val url = d.value("url")
            val page = d.value("page")
            val scope = rememberCoroutineScope()
            val open = LocalUriHandler.current
            var viewing by remember { mutableStateOf(false) }
            Column(Modifier.widthIn(max = 420.dp)) {
                PicoImage(url, name, Modifier.heightIn(max = 420.dp).clip(shape).m3Clickable(onClick = { viewing = true }, shape = shape))
                Row(Modifier.padding(start = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$name · Wikipédia", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = s.onSurfaceVariant,
                    )
                    CardTool(Icons.Rounded.ContentCopy, tr("img_copy")) { scope.launch { ImageTools.copy(url) } }
                    CardTool(Icons.Rounded.Download, tr("img_save")) { scope.launch { ImageTools.save(url) } }
                    CardTool(Icons.AutoMirrored.Rounded.OpenInNew, tr("img_open_source")) { runCatching { open.openUri(page) } }
                }
            }
            if (viewing) ImageViewer(url, source = "Wikipédia", alt = name) { viewing = false }
        }
        else -> MediaWaiting(
            tr(if (d.value("state") == "error") "photo_none" else "photo_searching", mapOf("name" to name)),
            failed = d.value("state") == "error", action = tr("img_retry"), onAction = onRetry,
        )
    }
}

/** A sound file made by an offline voice: listen, save, share. */
@Composable
internal fun AudioCard(d: JsonObject, onRetry: () -> Unit) {
    val s = MaterialTheme.colorScheme
    when (d.value("state")) {
        "done" -> {
            val path = remember(d) { Pictures.pathOf(d) }
            val bytes = remember(path) { path?.let { p -> runCatching { Disk.fs.read(p.toPath()) { readByteArray() } }.getOrNull() } }
            val sound = remember(bytes) { bytes?.let(Wav::decode) }
            if (bytes == null || sound == null) {
                MediaWaiting(audioError("other"), failed = true, action = tr("img_retry"), onAction = onRetry)
                return
            }
            val scope = rememberCoroutineScope()
            var playing by remember { mutableStateOf(false) }
            DisposableEffect(Unit) { onDispose { if (playing) AudioOut.stop() } }
            Row(
                Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(shape).background(s.surfaceContainerLow).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CardTool(if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, tr(if (playing) "voice_stop" else "audio_play")) {
                    if (playing) {
                        AudioOut.stop()
                    } else {
                        scope.launch {
                            playing = true
                            try {
                                AudioOut.play(sound.first, sound.second)
                            } finally {
                                playing = false
                            }
                        }
                    }
                }
                Icon(Icons.Rounded.GraphicEq, null, Modifier.size(18.dp), tint = s.primary)
                Text(
                    "audio.wav · " + Wav.length(sound.first.size, sound.second), Modifier.weight(1f),
                    maxLines = 1, style = MaterialTheme.typography.labelLarge, color = s.onSurface,
                )
                CardTool(Icons.Rounded.Download, tr("audio_save")) {
                    scope.launch { if (FilePick.save("pico-audio.wav", bytes)) M3Overlay.toast(tr("audio_saved"), com.picochat.app.core.M3Haptic.Success) }
                }
                if (AppShare.supported) CardTool(Icons.Rounded.Share, tr("share")) { scope.launch { AppShare.file("pico-audio.wav", bytes) } }
            }
        }
        "error" -> {
            val reason = d.value("error")
            MediaWaiting(audioError(reason), failed = true, action = tr(if (reason == "voice") "audio_get_voice" else "img_retry"), onAction = onRetry)
        }
        else -> MediaWaiting(tr("audio_making"), failed = false, action = "", onAction = onRetry)
    }
}
