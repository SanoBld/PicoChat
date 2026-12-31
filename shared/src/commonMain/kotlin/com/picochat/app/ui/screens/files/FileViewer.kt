package com.picochat.app.ui.screens.files

import com.picochat.app.ui.components.showM3Menu
import com.picochat.app.ui.components.m3MenuAnchor
import com.picochat.app.ui.components.M3MenuItem
import com.picochat.app.ui.components.M3MenuAnchor
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.picochat.app.domain.FileConvert
import com.picochat.app.domain.Attachments
import com.picochat.app.l10n.tr
import com.picochat.app.platform.AppShare
import com.picochat.app.ui.components.M3BarAction
import com.picochat.app.core.M3Haptic
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3WavyProgress
import com.picochat.app.ui.components.PageScaffold
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.util.FilePick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How a file is shown. */
internal enum class FileKind {
    Pdf, Document, Sheet, Slides, Archive, Picture, Code, Text;

    companion object {
        private val code = ("json xml html htm svg yaml yml toml py js jsx ts tsx java kt kts swift c cpp cc h hpp cs go rs rb php lua r sql css scss vue " +
            "svelte dart sh bat ps1 gradle tex ini cfg conf env gitignore scad obj stl ply off gltf").split(' ')

        fun of(name: String): FileKind = when (val ext = name.substringAfterLast('.', "").lowercase()) {
            "pdf" -> Pdf
            "docx", "odt", "rtf", "epub", "md", "markdown" -> Document
            "xlsx", "ods", "csv", "tsv" -> Sheet
            "pptx", "odp" -> Slides
            "zip" -> Archive
            "png", "jpg", "jpeg", "webp", "gif", "bmp" -> Picture
            else -> if (ext in code) Code else Text
        }
    }
}

internal val FileKind.icon: ImageVector
    get() = when (this) {
        FileKind.Pdf -> Icons.Rounded.PictureAsPdf
        FileKind.Document -> Icons.Rounded.Description
        FileKind.Sheet -> Icons.Rounded.TableChart
        FileKind.Slides -> Icons.Rounded.Slideshow
        FileKind.Archive -> Icons.Rounded.FolderZip
        FileKind.Picture -> Icons.Rounded.Image
        FileKind.Code -> Icons.Rounded.Code
        FileKind.Text -> Icons.AutoMirrored.Rounded.InsertDriveFile
    }

/**
 * Shows a file on a page of its own. The one way to open a file from anywhere in the app.
 * [source]: the text it was made from, when the AI wrote it: it says more than what can be read back.
 */
fun NavController.openFile(name: String, bytes: ByteArray, source: String? = null) {
    push("viewer:$name:${bytes.size}:${bytes.contentHashCode()}") { nav -> FileViewerPage(name, bytes, source) { nav.pop() } }
}

/** What the file says, as the viewers and "copy" need it. Null when it cannot be read. */
internal fun textOf(name: String, kind: FileKind, bytes: ByteArray, source: String?): String? = source ?: when (kind) {
    FileKind.Picture, FileKind.Archive -> null
    FileKind.Pdf -> Attachments.read(name, bytes)
    FileKind.Document, FileKind.Sheet, FileKind.Slides -> {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in listOf("md", "markdown", "csv", "tsv")) bytes.decodeToString() else Attachments.read(name, bytes)
    }
    // Bytes that are not text have no place here.
    else -> bytes.decodeToString().takeIf { text -> text.take(4000).count { it == '\u0000' || it == '\uFFFD' } < 5 }
}

private class Content(val text: String?)

@Composable
private fun FileViewerPage(name: String, bytes: ByteArray, source: String?, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val kind = remember(name) { FileKind.of(name) }
    var showSource by remember { mutableStateOf(false) }
    val content by produceState<Content?>(null, bytes) {
        // The pages of a PDF are drawn, its text is only read to copy it.
        value = withContext(Dispatchers.Default) { Content(textOf(name, kind, bytes, source)) }
    }
    val text = content?.text
    val is3d = remember(name) { name.substringAfterLast('.', "").lowercase() in Model3dTypes }
    val hasSource = kind == FileKind.Document || kind == FileKind.Sheet || kind == FileKind.Slides || (is3d && text != null)
    val anchor = remember { M3MenuAnchor() }
    val menu = {
        val items = buildList {
            if (hasSource && text != null) {
                add(M3MenuItem(tr(if (showSource) "viewer_rendered" else "viewer_source"), Icons.Rounded.Visibility, onTap = { showSource = !showSource }))
            }
            if (text != null) add(M3MenuItem(tr("copy"), Icons.Rounded.ContentCopy, onTap = { M3Overlay.copy(text, tr("copied")) }))
            if (AppShare.supported) add(M3MenuItem(tr("share"), Icons.Rounded.Share, onTap = { scope.launch { AppShare.file(name, bytes) } }))
            add(M3MenuItem(tr("download"), Icons.Rounded.Download, onTap = {
                scope.launch { if (FilePick.save(name, bytes)) M3Overlay.toast(tr("file_saved"), M3Haptic.Success) }
            }))
        }
        showM3Menu(listOf(items), anchor = anchor.rect)
    }
    // One button for everything: the name of the file keeps the room.
    PageScaffold(
        title = name,
        onBack = onBack,
        compact = true,
        actionCount = 1,
        actions = { M3BarAction(Icons.Rounded.MoreVert, tr("more"), onClick = menu, modifier = Modifier.m3MenuAnchor(anchor), index = 1, groupSize = 2) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            val read = content
            when {
                is3d && !showSource -> Model3dViewer(name, bytes, Modifier.fillMaxSize())
                kind == FileKind.Pdf -> PdfViewer(bytes)
                kind == FileKind.Picture -> PictureViewer(bytes)
                kind == FileKind.Archive -> ArchiveViewer(bytes)
                read == null -> Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.Center) { M3WavyProgress(null) }
                read.text == null -> Unreadable()
                showSource || kind == FileKind.Code -> CodeViewer(read.text)
                kind == FileKind.Sheet -> SheetViewer(remember(read.text) { FileConvert.sheets(read.text) })
                kind == FileKind.Slides -> SlidesViewer(remember(read.text) { FileConvert.slides(read.text, name.substringBeforeLast('.')) })
                kind == FileKind.Document -> DocumentViewer(read.text)
                else -> CodeViewer(read.text)
            }
        }
    }
}
