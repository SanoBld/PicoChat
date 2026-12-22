package com.picochat.app.domain

import com.picochat.app.util.AndroidContext
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper

internal actual fun pdfText(bytes: ByteArray): String {
    PDFBoxResourceLoader.init(AndroidContext.app)
    return PDDocument.load(bytes).use { PDFTextStripper().getText(it) }
}
