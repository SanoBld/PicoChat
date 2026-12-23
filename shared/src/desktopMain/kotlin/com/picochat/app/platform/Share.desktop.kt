package com.picochat.app.platform

internal actual val shareSheet = false
internal actual suspend fun openShareSheet(path: String?, mime: String, text: String?): Boolean = false
