// Pictures in answers: copy, save, open the source, and a full-screen viewer with pinch, wheel and double-tap zoom.
// Ported from Flutter: lib/widgets/image_viewer.dart
package com.picochat.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.SubcomposeAsyncImage
import com.picochat.app.core.M3Haptic
import com.picochat.app.l10n.tr
import com.picochat.app.ui.theme.AppTooltip
import com.picochat.app.ui.theme.M3Motion
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.util.Http
import com.picochat.app.util.FilePick
import com.picochat.app.util.copyImageToClipboard
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import kotlin.io.encoding.Base64
import kotlin.math.min

/** What can be done with a picture: a web address, a "data:" address or a file of the device. */
object ImageTools {
    fun isWeb(url: String) = url.startsWith("http://") || url.startsWith("https://")

    /** Site of the picture without "www.", shown as its source. */
    fun host(url: String): String =
        if (!isWeb(url)) "Pico AI" else url.substringAfter("://").substringBefore('/').substringBefore(':').removePrefix("www.")

    /** What the image loader understands: base64 pictures are decoded here. */
    internal fun model(url: String): Any? = if (url.startsWith("data:")) dataBytes(url) else url

    private fun dataBytes(url: String): ByteArray? = runCatching { Base64.Mime.decode(url.substringAfter(',')) }.getOrNull()

    private suspend fun bytes(url: String): ByteArray? = try {
        when {
            url.startsWith("data:") -> dataBytes(url)
            isWeb(url) -> Http.api.get(url).let { if (it.status.isSuccess()) it.body<ByteArray>() else null }
            else -> FileSystem.SYSTEM.read(url.toPath()) { readByteArray() }
        }?.takeIf { it.isNotEmpty() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Extension from the first bytes of the file. */
    internal fun extension(b: ByteArray): String = when {
        b.size < 4 -> "jpg"
        b[0] == 0x89.toByte() && b[1] == 0x50.toByte() -> "png"
        b[0] == 0x47.toByte() && b[1] == 0x49.toByte() -> "gif"
        b[0] == 0x52.toByte() && b[1] == 0x49.toByte() -> "webp"
        else -> "jpg"
    }

    /** Copies the picture itself where the system allows it, else its address. */
    suspend fun copy(url: String) {
        val b = bytes(url)
        when {
            b != null && copyImageToClipboard(b) -> M3Overlay.toast(tr("img_copied"), M3Haptic.Success)
            isWeb(url) -> M3Overlay.copy(url, tr("img_copied_link"))
            else -> M3Overlay.toast(tr("img_failed"), M3Haptic.Error)
        }
    }

    suspend fun save(url: String) {
        val b = bytes(url)
        if (b == null) M3Overlay.toast(tr("img_failed"), M3Haptic.Error)
        else if (FilePick.save("pico-image.${extension(b)}", b)) M3Overlay.toast(tr("img_saved"), M3Haptic.Success)
    }
}

/** A picture with a loader while it comes and a clear sign when it cannot be shown. */
@Composable
fun PicoImage(url: String, description: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Fit) {
    val s = MaterialTheme.colorScheme
    SubcomposeAsyncImage(
        model = remember(url) { ImageTools.model(url) },
        contentDescription = description,
        modifier = modifier,
        contentScale = contentScale,
        loading = {
            Box(Modifier.fillMaxWidth().height(220.dp).background(s.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                M3WavyCircle(size = 40.dp)
            }
        },
        error = {
            Box(Modifier.fillMaxWidth().height(220.dp).background(s.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.BrokenImage, tr("img_failed"), Modifier.size(32.dp), tint = s.onSurfaceVariant)
            }
        },
    )
}

private const val MAX_SCALE = 6f

@Composable
fun ImageViewer(url: String, source: String = "", alt: String = "", onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val scope = rememberCoroutineScope()
        val shown = remember { Animatable(0f) }
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) } // from the centre
        var box by remember { mutableStateOf(IntSize.Zero) }
        var picture by remember { mutableStateOf(Size.Unspecified) }
        val focus = remember { FocusRequester() }

        fun close() {
            scope.launch {
                shown.animateTo(0f, M3Motion.effectsDefault())
                onDismiss()
            }
        }

        /** Zooms around [at] (from the centre) and keeps the picture on the screen. */
        fun zoomTo(next: Float, at: Offset, pan: Offset = Offset.Zero) {
            val z = next.coerceIn(1f, MAX_SCALE)
            val moved = at - (at - offset) * (z / scale) + pan
            val mx = box.width * (z - 1) / 2
            val my = box.height * (z - 1) / 2
            scale = z
            offset = Offset(moved.x.coerceIn(-mx, mx), moved.y.coerceIn(-my, my))
        }

        fun toggleZoom(at: Offset) {
            val goal = if (scale > 1.05f) 1f else 2.5f
            scope.launch { animate(scale, goal, animationSpec = M3Motion.spatialDefault()) { v, _ -> zoomTo(v, at) } }
        }

        fun onPicture(at: Offset): Boolean {
            if (picture == Size.Unspecified || picture.minDimension <= 0f) return false
            val k = min(box.width / picture.width, box.height / picture.height) * scale
            val centre = Offset(box.width / 2f, box.height / 2f) + offset
            return Rect(centre, 0f).let {
                Rect(it.left - picture.width * k / 2, it.top - picture.height * k / 2, it.right + picture.width * k / 2, it.bottom + picture.height * k / 2)
            }.contains(at)
        }

        LaunchedEffect(Unit) {
            focus.requestFocus()
            shown.animateTo(1f, M3Motion.spatialDefault())
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = shown.value.coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = 0.94f))
                .onSizeChanged { box = it }
                .focusRequester(focus)
                .focusable()
                .onKeyEvent { if (it.key == Key.Escape) { close(); true } else false }
                .pointerInput(Unit) {
                    detectTransformGestures { at, pan, zoom, _ -> zoomTo(scale * zoom, at - box.toSize().run { Offset(width / 2, height / 2) }, pan) }
                }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull() ?: continue
                            if (e.type == PointerEventType.Scroll && c.scrollDelta.y != 0f) {
                                zoomTo(scale * if (c.scrollDelta.y < 0) 1.15f else 1 / 1.15f, c.position - Offset(box.width / 2f, box.height / 2f))
                                c.consume()
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { toggleZoom(it - Offset(box.width / 2f, box.height / 2f)) },
                        // A tap on the dark margins closes, or first goes back to the whole picture.
                        onTap = { if (!onPicture(it)) if (scale > 1.05f) toggleZoom(Offset.Zero) else close() },
                    )
                },
        ) {
            SubcomposeAsyncImage(
                model = remember(url) { ImageTools.model(url) },
                contentDescription = alt.ifEmpty { null },
                contentScale = ContentScale.Fit,
                onSuccess = { picture = it.painter.intrinsicSize },
                loading = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { M3WavyCircle(color = Color.White) } },
                error = {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Outlined.BrokenImage, null, Modifier.size(40.dp), tint = Color.White.copy(alpha = 0.7f))
                        Text(tr("img_failed"), color = Color.White.copy(alpha = 0.7f))
                    }
                },
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val pop = 0.92f + 0.08f * shown.value
                    scaleX = scale * pop
                    scaleY = scale * pop
                    translationX = offset.x
                    translationY = offset.y
                },
            )
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().safeDrawingPadding().padding(start = 12.dp, top = 8.dp, end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ViewerButton(Icons.Rounded.Close, tr("img_close")) { close() }
                Spacer(Modifier.weight(1f))
                ViewerButton(Icons.Rounded.ContentCopy, tr("img_copy")) { scope.launch { ImageTools.copy(url) } }
                ViewerButton(Icons.Rounded.Download, tr("img_save")) { scope.launch { ImageTools.save(url) } }
                if (ImageTools.isWeb(url)) ViewerButton(Icons.AutoMirrored.Rounded.OpenInNew, tr("img_open_source")) { M3Overlay.openUrl(url) }
            }
            val from = source.ifEmpty { ImageTools.host(url) }
            Text(
                listOfNotNull(alt.ifEmpty { null }, if (from.isEmpty()) null else "${tr("img_source")} : $from").joinToString(" · "),
                Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.7f),
            )
        }
    }
}

@Composable
private fun ViewerButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    AppTooltip(label) {
        Box(
            Modifier.size(48.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).m3Clickable(onClick = onClick, shape = CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, label, Modifier.size(22.dp), tint = Color.White) }
    }
}
