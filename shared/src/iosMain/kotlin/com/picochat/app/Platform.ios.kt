package com.picochat.app.util

import com.picochat.cinterop.pico_llama_system_info
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString

@OptIn(ExperimentalForeignApi::class)
actual fun nativeInfo(): String = pico_llama_system_info()?.toKString().orEmpty()

actual val platformName: String = "ios"
