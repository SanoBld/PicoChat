package com.picochat.app.util

import androidx.compose.ui.graphics.ImageBitmap

/** A picture made of ARGB pixels, row after row. Each pixel is opaque or fully transparent. */
expect fun imageFromPixels(pixels: IntArray, width: Int, height: Int): ImageBitmap
