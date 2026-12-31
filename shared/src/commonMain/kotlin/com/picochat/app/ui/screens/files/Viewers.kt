package com.picochat.app.ui.screens.files

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.picochat.app.core.decodeImageBitmap
import com.picochat.app.domain.FileConvert
import com.picochat.app.domain.OfficeWriter
import com.picochat.app.domain.PdfPages
import com.picochat.app.domain.Sheet
import com.picochat.app.domain.Slide
import com.picochat.app.domain.openPdfPages
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3FilterGroup
import com.picochat.app.ui.components.M3PressCard
import com.picochat.app.ui.components.M3WavyProgress
import com.picochat.app.ui.components.MarkdownLite
import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.util.Zip
import com.picochat.app.data.model.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Widest a page of text gets: longer lines are tiring to read. */
private val PageWidth = 820.dp

@Composable
internal fun Unreadable() {
    Text(tr("viewer_unreadable"), Modifier.padding(32.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The content with − and + over it. Text grows with the zoom, other contents use the number they get. */
@Composable
private fun Zoomable(scaleText: Boolean = true, content: @Composable (Float) -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    fun step(by: Float) {
        zoom = (zoom + by).coerceIn(0.6f, 3f)
    }
    Box(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        if (scaleText) {
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * zoom)) { content(zoom) }
        } else {
            content(zoom)
        }
        Surface(
            Modifier.align(Alignment.BottomCenter).padding(12.dp), shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 4.dp,
        ) {
            Row(Modifier.padding(4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { step(-0.2f) }) { Icon(Icons.Rounded.Remove, tr("viewer_zoom_out")) }
                Text("${(zoom * 100).toInt()} %", style = MaterialTheme.typography.labelLarge)
                FilledTonalIconButton(onClick = { step(0.2f) }) { Icon(Icons.Rounded.Add, tr("viewer_zoom_in")) }
            }
        }
    }
}

// ── PDF ──────────────────────────────────────────────────────────────────────

private class Opened(val pages: PdfPages?)

@Composable
internal fun PdfViewer(bytes: ByteArray) {
    val opened by produceState<Opened?>(null, bytes) { value = withContext(Dispatchers.Default) { Opened(openPdfPages(bytes)) } }
    val pages = opened?.pages
    DisposableEffect(pages) { onDispose { pages?.close() } }
    when {
        opened == null -> M3WavyProgress(null, Modifier.padding(24.dp))
        pages == null -> Unreadable()
        else -> Zoomable(scaleText = false) { zoom ->
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val width = minOf(maxWidth - 16.dp, PageWidth) * zoom
                val pixels = with(LocalDensity.current) { width.roundToPx() }.coerceAtMost(2600)
                Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        Modifier.width(maxOf(width + 16.dp, this@BoxWithConstraints.maxWidth)),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 80.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        items(pages.count) { index -> PdfPage(pages, index, pixels, Modifier.width(width)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPage(pages: PdfPages, index: Int, pixels: Int, modifier: Modifier) {
    // The previous drawing stays while a sharper one is made.
    var last by remember(pages, index) { mutableStateOf<ImageBitmap?>(null) }
    val bitmap by produceState(last, pages, index, pixels) {
        withContext(Dispatchers.Default) { pages.page(index, pixels) }?.let {
            last = it
            value = it
        }
    }
    val image = bitmap
    if (image == null) {
        Box(modifier.aspectRatio(0.707f).background(Color.White), contentAlignment = Alignment.Center) { Text("${index + 1}", color = Color.Gray) }
    } else {
        Image(image, "${tr("viewer_page")} ${index + 1}", modifier.aspectRatio(image.width.toFloat() / image.height), contentScale = ContentScale.FillWidth)
    }
}

// ── Text documents ───────────────────────────────────────────────────────────

/** A long document in parts of a few paragraphs, cut at empty lines outside code, so only what is seen is laid out. */
internal fun parts(markdown: String): List<String> {
    val out = mutableListOf<String>()
    val part = StringBuilder()
    var lines = 0
    var code = false
    for (line in markdown.lines()) {
        if (line.trimStart().startsWith("```")) code = !code
        part.appendLine(line)
        lines++
        if (!code && lines >= 30 && line.isBlank() || lines >= 300 && !code) {
            out += part.toString().trimEnd()
            part.clear()
            lines = 0
        }
    }
    if (part.isNotBlank()) out += part.toString().trimEnd()
    return out
}

@Composable
internal fun DocumentViewer(markdown: String) {
    val cut = remember(markdown) { parts(markdown) }
    Zoomable {
        SelectionContainer {
            LazyColumn(
                Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 90.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                items(cut) { MarkdownLite(it, Modifier.widthIn(max = PageWidth).fillMaxWidth()) }
            }
        }
    }
}

// ── Code and plain text ──────────────────────────────────────────────────────

private const val MAX_LINE = 2000
private const val LINES_PER_PART = 60

@Composable
internal fun CodeViewer(text: String) {
    // A file written on one line would freeze the text layout.
    val lines = remember(text) { text.lines().flatMap { it.chunked(MAX_LINE).ifEmpty { listOf("") } } }
    val blocks = remember(lines) { lines.chunked(LINES_PER_PART) }
    val gray = MaterialTheme.colorScheme.outline
    Zoomable {
        val style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        val scroll = rememberScrollState()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, top = 8.dp, bottom = 90.dp)) {
            itemsIndexed(blocks) { i, block ->
                Row {
                    val first = i * LINES_PER_PART + 1
                    Text(
                        block.indices.joinToString("\n") { "${first + it}" }, style = style, color = gray, textAlign = TextAlign.End,
                        modifier = Modifier.width((12 + 8 * lines.size.toString().length).dp).padding(end = 10.dp),
                    )
                    SelectionContainer(Modifier.weight(1f).horizontalScroll(scroll)) {
                        Text(block.joinToString("\n"), style = style, softWrap = false, modifier = Modifier.padding(end = 16.dp))
                    }
                }
            }
        }
    }
}

// ── Workbooks ────────────────────────────────────────────────────────────────

private const val MAX_SHOWN_COLUMNS = 60

@Composable
internal fun SheetViewer(sheets: List<Sheet>) {
    var chosen by remember(sheets) { mutableIntStateOf(0) }
    val sheet = sheets.getOrNull(chosen) ?: return
    val columns = remember(sheet) { (sheet.rows.maxOfOrNull { it.size } ?: 0).coerceAtMost(MAX_SHOWN_COLUMNS) }
    val widths = remember(sheet) {
        (0 until columns).map { c -> (sheet.rows.take(200).maxOf { FileConvert.plain(it.getOrElse(c) { "" }).length } * 8 + 24).coerceIn(56, 280) }
    }
    val s = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        if (sheets.size > 1) M3FilterGroup(sheets.indices.toList(), chosen, { chosen = it }, { sheets[it].name }, Modifier.padding(vertical = 6.dp))
        Zoomable { zoom ->
            Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                @Composable
                fun cell(text: String, width: Int, header: Boolean, marked: Boolean = false, number: Boolean = false) {
                    Text(
                        text,
                        Modifier.width((width * zoom).dp).heightIn(min = (32 * zoom).dp)
                            .background(if (marked) Color(0xFFFFF200) else if (header) s.surfaceContainerHigh else Color.Transparent)
                            .border(0.5.dp, s.outlineVariant).padding(horizontal = 8.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (marked) Color.Black else s.onSurface, textAlign = if (number || header) TextAlign.Center else TextAlign.Start,
                        fontWeight = if (header) FontWeight.ExtraBold else FontWeight.Normal,
                    )
                }
                LazyColumn(Modifier.width(((widths.sum() + 48) * zoom).dp + 16.dp), contentPadding = PaddingValues(start = 8.dp, top = 8.dp, bottom = 90.dp)) {
                    // Column letters and row numbers, as in a spreadsheet.
                    stickyHeader {
                        Row(Modifier.background(s.surface)) {
                            cell("", 48, header = true)
                            widths.forEachIndexed { c, w -> cell(OfficeWriter.columnName(c), w, header = true) }
                        }
                    }
                    itemsIndexed(sheet.rows) { r, row ->
                        Row(Modifier.height(IntrinsicSize.Min)) {
                            cell("${r + 1}", 48, header = true)
                            widths.forEachIndexed { c, w ->
                                val raw = row.getOrElse(c) { "" }
                                val marked = raw.length > 4 && raw.startsWith("==") && raw.endsWith("==")
                                val value = if (marked || "**" in raw) FileConvert.plain(raw) else raw
                                cell(value, w, header = false, marked = marked, number = OfficeWriter.plainNumber.matches(value))
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── Presentations ────────────────────────────────────────────────────────────

@Composable
internal fun SlidesViewer(slides: List<Slide>) {
    Zoomable {
        SelectionContainer {
            LazyColumn(
                Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 90.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                itemsIndexed(slides) { i, slide ->
                    val cover = i == 0 && slide.lines.size <= 1
                    // As tall as a 16:9 slide at least, taller when the text needs it.
                    BoxWithConstraints(Modifier.widthIn(max = PageWidth).fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().heightIn(min = maxWidth * 9 / 16).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(22.dp),
                            verticalArrangement = if (cover) Arrangement.Center else Arrangement.spacedBy(6.dp),
                            horizontalAlignment = if (cover) Alignment.CenterHorizontally else Alignment.Start,
                        ) {
                            val navy = Color(0xFF1F3864)
                            val ink = Color(0xFF262626)
                            Text(
                                FileConvert.plain(slide.title), style = if (cover) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold, color = navy, textAlign = if (cover) TextAlign.Center else TextAlign.Start,
                            )
                            if (cover) {
                                slide.lines.forEach { Text(FileConvert.plain(it.text), color = ink, textAlign = TextAlign.Center) }
                            } else for (line in slide.lines) {
                                Row(Modifier.padding(start = (16 * line.depth).dp)) {
                                    if (line.bullet) Text("•  ", color = ink)
                                    MarkdownLite(line.text, style = MaterialTheme.typography.bodyLarge.copy(color = ink), linkColor = Color(0xFF0563C1))
                                }
                            }
                        }
                        Text("${i + 1}", Modifier.align(Alignment.BottomEnd).padding(10.dp), style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    }
                }
            }
        }
    }
}

// ── Pictures ─────────────────────────────────────────────────────────────────

@Composable
internal fun PictureViewer(bytes: ByteArray) {
    val image = remember(bytes) { decodeImageBitmap(bytes, 2600) } ?: return Unreadable()
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTransformGestures { _, pan, factor, _ ->
                zoom = (zoom * factor).coerceIn(1f, 8f)
                offset = if (zoom <= 1f) Offset.Zero else offset + pan
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            image, null,
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                translationX = offset.x
                translationY = offset.y
            },
            contentScale = ContentScale.Fit,
        )
    }
}

// ── Archives ─────────────────────────────────────────────────────────────────

private class ZipFile(val name: String, val size: Long)

@Composable
internal fun ArchiveViewer(bytes: ByteArray) {
    val nav = currentNav()
    val files by produceState<List<ZipFile>?>(null, bytes) {
        value = withContext(Dispatchers.Default) {
            runCatching { Zip.open(bytes) { zip -> zip.names.map { ZipFile(it, zip.size(it)) } } }.getOrDefault(emptyList())
        }
    }
    val list = files ?: return M3WavyProgress(null, Modifier.padding(24.dp))
    if (list.isEmpty()) return Unreadable()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(list) { file ->
            M3PressCard(Modifier.fillMaxWidth(), padding = 12.dp, onClick = {
                val inner = runCatching { Zip.open(bytes) { it.bytes(file.name) } }.getOrNull()
                if (inner != null) nav.openFile(file.name.substringAfterLast('/'), inner)
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(FileKind.of(file.name).icon, null)
                    Text(file.name, Modifier.weight(1f).padding(horizontal = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(formatBytes(file.size), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
