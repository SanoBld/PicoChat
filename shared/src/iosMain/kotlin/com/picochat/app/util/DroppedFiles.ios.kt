package com.picochat.app.util

import androidx.compose.ui.draganddrop.DragAndDropEvent

actual fun DragAndDropEvent.droppedFiles(): List<LocalFile> = emptyList()

actual fun clipboardFiles(): List<LocalFile> = emptyList()
