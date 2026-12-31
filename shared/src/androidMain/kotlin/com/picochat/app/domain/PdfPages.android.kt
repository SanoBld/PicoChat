package com.picochat.app.domain

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.picochat.app.util.AndroidContext
import java.io.File
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal actual fun openPdfPages(bytes: ByteArray): PdfPages? = runCatching {
    // The system reads a PDF from a file only.
    val file = File.createTempFile("view", ".pdf", AndroidContext.app.cacheDir).apply { writeBytes(bytes) }
    val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    file.delete() // the open descriptor keeps it until it is closed
    val renderer = PdfRenderer(descriptor)
    val lock = Mutex()
    object : PdfPages {
        private var closed = false
        override val count = renderer.pageCount

        override suspend fun page(index: Int, width: Int): ImageBitmap? = lock.withLock {
            if (closed) return null
            runCatching {
                renderer.openPage(index).use { page ->
                    val w = width.coerceIn(100, 3000)
                    val h = (w.toLong() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 6000)
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap.asImageBitmap()
                }
            }.getOrNull()
        }

        override fun close() {
            closed = true
            // A page being drawn keeps the renderer busy: it then closes with the app.
            if (lock.tryLock()) {
                runCatching { renderer.close() }
                runCatching { descriptor.close() }
                lock.unlock()
            }
        }
    }
}.getOrNull()
