package com.picochat.app.domain

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.PDFRenderer

internal actual fun openPdfPages(bytes: ByteArray): PdfPages? = runCatching {
    val document = Loader.loadPDF(bytes)
    val renderer = PDFRenderer(document)
    val lock = Mutex()
    object : PdfPages {
        private var closed = false
        override val count = document.numberOfPages

        override suspend fun page(index: Int, width: Int): ImageBitmap? = lock.withLock {
            if (closed) return null
            runCatching {
                val points = document.getPage(index).cropBox.width.coerceAtLeast(1f)
                renderer.renderImage(index, (width / points).coerceIn(0.2f, 5f)).toComposeImageBitmap()
            }.getOrNull()
        }

        override fun close() {
            closed = true
            runCatching { document.close() }
        }
    }
}.getOrNull()
