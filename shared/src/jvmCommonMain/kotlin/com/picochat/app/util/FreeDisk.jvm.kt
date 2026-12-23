package com.picochat.app.util

import java.io.File

actual fun freeDiskBytes(path: String): Long? = File(path).usableSpace.takeIf { it > 0 } // 0 also means "unknown"
