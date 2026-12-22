package com.picochat.app.util

import androidx.compose.ui.graphics.ImageBitmap

/** The picture as a PNG file, or null when the system cannot write it. */
expect fun encodePng(image: ImageBitmap): ByteArray?

/** Copies the picture itself (not its address). False when the system refuses it. */
expect fun copyImageToClipboard(bytes: ByteArray): Boolean
