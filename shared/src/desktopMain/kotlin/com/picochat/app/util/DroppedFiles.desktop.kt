package com.picochat.app.util

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.awtTransferable
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.io.File

@OptIn(ExperimentalComposeUiApi::class)
actual fun DragAndDropEvent.droppedFiles(): List<LocalFile> = awtTransferable.files()

actual fun clipboardFiles(): List<LocalFile> =
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.getContents(null)?.files() }.getOrNull().orEmpty()

private fun Transferable.files(): List<LocalFile> = runCatching {
    if (!isDataFlavorSupported(DataFlavor.javaFileListFlavor)) return emptyList()
    (getTransferData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>().filter { it.isFile }
        .map { LocalFile(it.name, it.readBytes()) }
}.getOrDefault(emptyList())
