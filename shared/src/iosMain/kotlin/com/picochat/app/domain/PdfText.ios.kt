package com.picochat.app.domain

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.PDFKit.PDFDocument

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal actual fun pdfText(bytes: ByteArray): String {
    if (bytes.isEmpty()) return ""
    val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
    return PDFDocument(data = data).string.orEmpty()
}
