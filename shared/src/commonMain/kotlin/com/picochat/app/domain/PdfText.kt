package com.picochat.app.domain

/** Text layer of a PDF ("" for a scanned one). Throws when the file is not readable. */
internal expect fun pdfText(bytes: ByteArray): String
