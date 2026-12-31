package com.picochat.app.domain

import androidx.compose.ui.graphics.ImageBitmap
import com.picochat.app.core.decodeImageBitmap
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.create
import platform.PDFKit.PDFDocument
import platform.PDFKit.kPDFDisplayBoxCropBox
import platform.UIKit.UIImagePNGRepresentation
import platform.posix.memcpy

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal actual fun openPdfPages(bytes: ByteArray): PdfPages? {
    if (bytes.isEmpty()) return null
    val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
    val document = PDFDocument(data = data)
    if (document.pageCount.toInt() == 0 || document.isLocked) return null
    return object : PdfPages {
        override val count = document.pageCount.toInt()

        override suspend fun page(index: Int, width: Int): ImageBitmap? {
            val page = document.pageAtIndex(index.toULong()) ?: return null
            val ratio = page.boundsForBox(kPDFDisplayBoxCropBox).useContents { if (size.width > 0) size.height / size.width else 1.414 }
            // The size is in points: the screen of the phone draws 2 or 3 pixels for each.
            val points = width / 2.0
            val png = UIImagePNGRepresentation(page.thumbnailOfSize(CGSizeMake(points, points * ratio), kPDFDisplayBoxCropBox)) ?: return null
            val out = ByteArray(png.length.toInt())
            if (out.isEmpty()) return null
            out.usePinned { memcpy(it.addressOf(0), png.bytes, png.length) }
            return decodeImageBitmap(out)
        }

        override fun close() = Unit
    }
}
