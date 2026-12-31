package com.picochat.app.domain

import androidx.compose.ui.graphics.ImageBitmap

/** The pages of a PDF, drawn as the system (or PDFBox) draws them. Close it when done. */
internal interface PdfPages {
    val count: Int

    /** One page, [width] pixels wide. Pages are drawn one at a time. */
    suspend fun page(index: Int, width: Int): ImageBitmap?

    fun close()
}

/** Null when the file cannot be opened (damaged, or protected by a password). */
internal expect fun openPdfPages(bytes: ByteArray): PdfPages?
