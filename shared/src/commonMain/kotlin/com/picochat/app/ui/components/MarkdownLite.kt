package com.picochat.app.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Image
import com.picochat.app.ui.theme.m3Clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.model3d.Model3d
import com.picochat.app.ui.screens.files.Model3dViewer
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ViewInAr
import com.picochat.app.l10n.tr
import com.picochat.app.util.MathText

private const val LINK_TAG = "URL"

/** Small markdown text for the answers. See [MarkdownParser] for what it understands. */
@Composable
fun MarkdownLite(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    linkColor: Color = MaterialTheme.colorScheme.primary,
    /** Fades the last characters of a text being written: 1 = fully, 0 = not at all. */
    tailFade: Float = 0f,
) {
    val blocks = remember(text) { MarkdownParser.parse(MathText.simplify(text)) }
    val scheme = MaterialTheme.colorScheme
    val baseSize: TextUnit = if (style.fontSize.isSpecified) style.fontSize else 14.sp
    Column(modifier.fillMaxWidth()) {
        val ink = style.color.takeOrElse { LocalContentColor.current }
        val last = if (tailFade > 0f) blocks.indexOfLast { it !is MdBlock.Blank } else -1
        blocks.forEachIndexed { index, block ->
            @Composable
            fun line(text: String): AnnotatedString {
                val built = rememberInline(text, linkColor)
                return if (index == last) built.fadeEnd(ink, tailFade) else built
            }
            when (block) {
                is MdBlock.Blank -> Spacer(Modifier.height(6.dp))
                is MdBlock.Code -> CodeBlock(block)
                is MdBlock.Image -> MarkdownImage(block.url)
                is MdBlock.Header -> {
                    val extra = when (block.level) { 1 -> 4; 2 -> 2; else -> 1 }
                    MdText(
                        line(block.text),
                        style.copy(fontWeight = FontWeight.ExtraBold, fontSize = (baseSize.value + extra).sp),
                        Modifier.padding(top = 6.dp, bottom = 2.dp),
                    )
                }
                is MdBlock.Quote -> Box(
                    Modifier
                        .padding(bottom = 4.dp)
                        .padding(start = 0.dp),
                ) {
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxSize().background(linkColor))
                        MdText(line(block.text), style, Modifier.padding(start = 10.dp))
                    }
                }
                is MdBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = 10.dp), color = scheme.outlineVariant)
                is MdBlock.Numbered -> Row(Modifier.padding(start = 4.dp + 18.dp * block.depth, bottom = 4.dp)) {
                    Text("${block.number}.  ", style = style)
                    MdText(line(block.text), style, Modifier.weight(1f))
                }
                is MdBlock.Bullet -> Row(Modifier.padding(start = 4.dp + 18.dp * block.depth, bottom = 4.dp)) {
                    Text(
                        when (block.checked) { true -> "☑  "; false -> "☐  "; null -> if (block.depth % 2 == 0) "•  " else "◦  " },
                        style = style,
                    )
                    MdText(line(block.text), style, Modifier.weight(1f))
                }
                is MdBlock.Paragraph -> MdText(
                    line(block.text), style, Modifier.padding(bottom = 2.dp),
                )
                is MdBlock.Table -> MarkdownTable(block, style, linkColor, baseSize, scheme.outlineVariant.copy(alpha = 0.5f), scheme.surfaceContainerHighest)
            }
        }
    }
}

/** The last characters, each a little lighter than the one before. */
private fun AnnotatedString.fadeEnd(ink: Color, strength: Float): AnnotatedString {
    val count = minOf(FADED, length)
    if (count == 0) return this
    return buildAnnotatedString {
        append(this@fadeEnd)
        for (i in 0 until count) {
            val at = this@fadeEnd.length - count + i
            val gone = (i + 1f) / (count + 1)
            addStyle(SpanStyle(color = ink.copy(alpha = ink.alpha * (1 - strength * gone))), at, at + 1)
        }
    }
}

private const val FADED = 24

/** Kept while its line does not change: while an answer is written, only its last line does. */
@Composable
private fun rememberInline(line: String, linkColor: Color): AnnotatedString {
    val scheme = MaterialTheme.colorScheme
    val mark = SpanStyle(background = scheme.tertiaryContainer, color = scheme.onTertiaryContainer)
    return remember(line, linkColor, mark) { buildAnnotatedString { appendInline(MarkdownParser.inline(line), linkColor, mark) } }
}

/** Builds the styled text of one line: bold, italic, code, links, highlighted words… */
private fun AnnotatedString.Builder.appendInline(pieces: List<MdInline>, linkColor: Color, mark: SpanStyle) {
    for (seg in pieces) {
        when (seg.type) {
            MdInlineType.Plain -> append(seg.text)
            MdInlineType.Url -> {
                pushStringAnnotation(LINK_TAG, seg.url ?: seg.text)
                withStyle(
                    SpanStyle(color = linkColor, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline),
                ) { append(seg.text) }
                pop()
            }
            MdInlineType.Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(seg.text) }
            MdInlineType.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) { appendInline(seg.inside(), linkColor, mark) }
            MdInlineType.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInline(seg.inside(), linkColor, mark) }
            MdInlineType.Underline -> withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { appendInline(seg.inside(), linkColor, mark) }
            MdInlineType.Strike -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { appendInline(seg.inside(), linkColor, mark) }
            MdInlineType.Mark -> withStyle(mark) { appendInline(seg.inside(), linkColor, mark) }
        }
    }
}

/** Text where a tap on a link opens the address. */
@Composable
private fun MdText(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = text,
        style = style,
        modifier = modifier.pointerInput(text) {
            detectTapGestures { pos ->
                val result = layout ?: return@detectTapGestures
                val offset = result.getOffsetForPosition(pos)
                val hit = text.getStringAnnotations(LINK_TAG, offset, offset).firstOrNull()
                if (hit != null) M3Overlay.openUrl(MarkdownParser.cleanUrl(hit.item))
            }
        },
        onTextLayout = { layout = it },
    )
}

@Composable
private fun MarkdownTable(
    table: MdBlock.Table,
    style: TextStyle,
    linkColor: Color,
    baseSize: TextUnit,
    border: Color,
    headerBg: Color,
) {
    val cellStyle = style.copy(fontSize = (baseSize.value - 1f).sp)
    val shape = RoundedCornerShape(16.dp)
    val columns = table.header.size
    Box(Modifier.padding(top = 2.dp, bottom = 8.dp).horizontalScroll(rememberScrollState())) {
        Row(Modifier.clip(shape).border(1.dp, border, shape).height(IntrinsicSize.Min)) {
            for (c in 0 until columns) {
                Column(Modifier.width(IntrinsicSize.Max)) {
                    Box(Modifier.fillMaxWidth().background(headerBg).border(0.5.dp, border).padding(horizontal = 8.dp, vertical = 6.dp)) {
                        MdText(rememberInline(table.header[c], linkColor), cellStyle.copy(fontWeight = FontWeight.Bold))
                    }
                    for (r in table.rows) {
                        Box(Modifier.fillMaxWidth().border(0.5.dp, border).padding(horizontal = 8.dp, vertical = 6.dp)) {
                            val cell = if (c < r.size) r[c] else ""
                            MdText(rememberInline(cell, linkColor), cellStyle.copy(fontWeight = FontWeight.Normal))
                        }
                    }
                }
            }
        }
    }
}

/** Code in its own box, with the language and a copy button. It scrolls sideways. */
@Composable
private fun CodeBlock(block: MdBlock.Code) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(scheme.surfaceContainerHighest)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(block.lang, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            val model = remember(block) { Model3d.typeOfBlock(block.lang, block.text) }
            var shown by remember { mutableStateOf(false) }
            if (model != null) {
                M3LabelButton(tr("model3d_view"), onClick = { shown = true }, kind = M3ButtonKind.Tonal, icon = Icons.Rounded.ViewInAr, height = 36.dp)
                if (shown) Model3dDialog("model.$model", block.text) { shown = false }
            }
            M3PressRow(fill = false) {
                IconButton(onClick = { M3Overlay.copy(block.text, tr("copied")) }, modifier = Modifier.ownWidth().size(36.dp)) {
                    Icon(Icons.Rounded.ContentCopy, tr("copy"), Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
                }
            }
        }
        SelectionContainer {
            Text(
                block.text,
                Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                color = scheme.onSurface,
            )
        }
    }
}

/** The 3D object of a code block, on the whole screen. */
@Composable
private fun Model3dDialog(name: String, code: String, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, tr("close")) }
                Text(tr("model3d_title"), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
            }
            Model3dViewer(name, remember(code) { code.encodeToByteArray() }, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

/** A real picture inside the text. Tap it to see it full screen, pinch to zoom. */
@Composable
private fun MarkdownImage(url: String) {
    var open by remember { mutableStateOf(false) }
    // A picture is a request to a web server: with "ask before any internet use", it waits for a tap
    var allowed by remember(url) { mutableStateOf(!Prefs.webAsk.value) }
    if (!allowed) {
        M3LabelButton(
            label = tr("md_show_image"),
            onClick = { allowed = true },
            modifier = Modifier.padding(vertical = 6.dp),
            kind = M3ButtonKind.Tonal,
            icon = Icons.Rounded.Image,
        )
        return
    }
    when (val state = rememberNetImage(url, 1200)) {
        is NetImageState.Ready -> {
            val bmp = state.bitmap
            val ratio = if (bmp.height > 0) bmp.width.toFloat() / bmp.height else 1.5f
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .padding(vertical = 6.dp)
                    .fillMaxWidth()
                    .aspectRatio(ratio)
                    .clip(RoundedCornerShape(16.dp))
                    .m3Clickable(onClick = { open = true }),
            )
            if (open) FullscreenImage(bmp) { open = false }
        }
        NetImageState.Loading -> M3ImagePlaceholder(
            Modifier.padding(vertical = 6.dp).fillMaxWidth().height(160.dp).clip(RoundedCornerShape(16.dp)),
        )
        // Said, not left empty: models sometimes invent the address of a picture.
        NetImageState.Failed -> Text(
            tr("md_image_failed"), Modifier.padding(vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FullscreenImage(bitmap: androidx.compose.ui.graphics.ImageBitmap, onClose: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.87f))
                .pointerInput(Unit) { detectTapGestures { onClose() } }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        offset = if (scale <= 1f) Offset.Zero else offset + pan
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
        }
    }
}
