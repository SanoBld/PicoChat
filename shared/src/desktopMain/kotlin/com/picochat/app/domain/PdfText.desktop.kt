package com.picochat.app.domain

import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper

internal actual fun pdfText(bytes: ByteArray): String = Loader.loadPDF(bytes).use { PDFTextStripper().getText(it) }
