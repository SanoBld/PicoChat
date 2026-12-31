// A 3D object that can be turned, moved and zoomed, from the file or the code an AI wrote.
package com.picochat.app.ui.screens.files

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.picochat.app.core.M3Haptic
import com.picochat.app.domain.model3d.Mesh
import com.picochat.app.domain.model3d.Model3d
import com.picochat.app.domain.model3d.ModelError
import com.picochat.app.domain.model3d.Renderer
import com.picochat.app.domain.model3d.View3d
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3WavyCircle
import com.picochat.app.util.FilePick
import com.picochat.app.util.imageFromPixels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** File extensions [Model3dViewer] shows. */
val Model3dTypes: Set<String> get() = Model3d.types

private class Loaded(val mesh: Mesh?, val error: String = "")

/** Fills the space given by [modifier]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Model3dViewer(name: String, bytes: ByteArray, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    var loaded by remember(name, bytes) { mutableStateOf<Loaded?>(null) }
    LaunchedEffect(name, bytes) {
        loaded = withContext(Dispatchers.Default) {
            try {
                Loaded(Model3d.load(name, bytes))
            } catch (e: ModelError) {
                Loaded(null, e.message.orEmpty())
            }
        }
    }
    val mesh = loaded?.mesh
    if (mesh == null) {
        Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
            val failed = loaded
            if (failed == null) {
                M3WavyCircle()
            } else {
                Text(
                    "${tr("model3d_failed")}\n${failed.error}",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    var view by remember(mesh) { mutableStateOf(View3d()) }
    var wire by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var picture by remember(mesh) { mutableStateOf<ImageBitmap?>(null) }
    val color = scheme.primary.toArgb()
    val scope = rememberCoroutineScope()

    LaunchedEffect(mesh, color) {
        // Only the latest position is drawn; half the pixels while the finger moves.
        snapshotFlow { listOf(view, wire, moving, size) }.conflate().collect {
            val full = size
            if (full.width < 2 || full.height < 2) return@collect
            val k = minOf(1f, (if (moving) 640f else 1400f) / maxOf(full.width, full.height))
            val w = (full.width * k).roundToInt().coerceAtLeast(1)
            val h = (full.height * k).roundToInt().coerceAtLeast(1)
            val at = view
            val lines = wire
            picture = withContext(Dispatchers.Default) { imageFromPixels(Renderer.draw(mesh, at, w, h, color, lines), w, h) }
        }
    }

    Column(modifier) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .background(scheme.surfaceContainerLow)
                .onSizeChanged { size = it }
                .pointerInput(mesh) {
                    // One finger or the mouse turns the object; two fingers or the right button move and zoom it.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val down = event.changes.filter { it.pressed }
                            if (down.size >= 2) {
                                val pan = event.calculatePan()
                                view = view.copy(
                                    zoom = (view.zoom * event.calculateZoom()).coerceIn(0.2f, 20f),
                                    panX = view.panX + pan.x / this@pointerInput.size.width,
                                    panY = view.panY + pan.y / this@pointerInput.size.height,
                                )
                                moving = true
                            } else if (down.size == 1) {
                                val d = down[0].positionChange()
                                if (d.x != 0f || d.y != 0f) {
                                    moving = true
                                    val mouseOther = event.buttons.let { !it.isPrimaryPressed && down[0].type == PointerType.Mouse }
                                    view = if (mouseOther) {
                                        view.copy(panX = view.panX + d.x / this@pointerInput.size.width, panY = view.panY + d.y / this@pointerInput.size.height)
                                    } else {
                                        view.copy(yaw = view.yaw + d.x * 0.009f, pitch = (view.pitch + d.y * 0.009f).coerceIn(-1.57f, 1.57f))
                                    }
                                }
                            }
                            event.changes.forEach { if (it.positionChange().getDistance() > 0f) it.consume() }
                        } while (event.changes.any { it.pressed })
                        moving = false
                    }
                }
                .pointerInput(mesh) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull() ?: continue
                            if (e.type == PointerEventType.Scroll && c.scrollDelta.y != 0f) {
                                view = view.copy(zoom = (view.zoom * if (c.scrollDelta.y < 0) 1.15f else 1 / 1.15f).coerceIn(0.2f, 20f))
                                c.consume()
                            }
                        }
                    }
                }
                .pointerInput(mesh) { detectTapGestures(onDoubleTap = { view = View3d() }) },
        ) {
            val shown = picture
            if (shown == null) {
                M3WavyCircle(Modifier.align(Alignment.Center))
            } else {
                Image(shown, tr("model3d_title"), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            }
        }
        val b = mesh.bounds
        Text(
            listOfNotNull(
                "${measure(b[3] - b[0])} × ${measure(b[4] - b[1])} × ${measure(b[5] - b[2])}",
                "${mesh.triangles} ${tr("model3d_triangles")}",
                mesh.warnings.takeIf { it.isNotEmpty() }?.let { "${tr("model3d_ignored")} ${it.joinToString()}" },
            ).joinToString(" · "),
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            M3LabelButton(tr("model3d_reset"), onClick = { view = View3d() }, kind = M3ButtonKind.Tonal, icon = Icons.Rounded.CenterFocusStrong, height = 40.dp)
            M3LabelButton(
                tr("model3d_wire"), onClick = { wire = !wire },
                kind = if (wire) M3ButtonKind.Filled else M3ButtonKind.Tonal, icon = Icons.Rounded.GridOn, height = 40.dp,
            )
            if (!name.endsWith(".stl", ignoreCase = true)) {
                M3LabelButton(
                    tr("model3d_stl"),
                    onClick = {
                        scope.launch {
                            val stl = withContext(Dispatchers.Default) { mesh.toStl() }
                            if (FilePick.save(name.substringBeforeLast('.') + ".stl", stl)) M3Overlay.toast(tr("model3d_saved"), M3Haptic.Success)
                        }
                    },
                    kind = M3ButtonKind.Tonal, icon = Icons.Rounded.Download, height = 40.dp,
                )
            }
        }
    }
}

private fun measure(v: Float): String {
    val tenths = (v * 10).roundToInt()
    return if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
}
