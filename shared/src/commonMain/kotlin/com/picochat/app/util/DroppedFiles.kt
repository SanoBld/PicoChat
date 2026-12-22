package com.picochat.app.util

import androidx.compose.ui.draganddrop.DragAndDropEvent

/** A file dropped on the window or copied in the file manager. */
class LocalFile(val name: String, val bytes: ByteArray)

/** Files of a drop on the chat. Empty when the drop holds none, or on platforms without file drops. */
expect fun DragAndDropEvent.droppedFiles(): List<LocalFile>

/** Files copied in the file manager, for Ctrl+V in the message field. Empty on phones. */
expect fun clipboardFiles(): List<LocalFile>
