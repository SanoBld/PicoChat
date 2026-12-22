package com.picochat.app.core

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font as SkiaFont

actual object PlatformCaps {
    actual val name: String = "desktop"
    actual val dynamicColor: Boolean = true
    actual val blur: Boolean = true
    // Two cores or less, or a small Java heap: an old computer
    actual val lowEnd: Boolean = Runtime.getRuntime().availableProcessors() <= 2 || Runtime.getRuntime().maxMemory() < 768L * 1024 * 1024
}

actual fun platformApplyLocale(code: String) {}

actual fun platformSystemLocaleChoice(): String? = null

actual fun fontFromBytes(identity: String, data: ByteArray, weight: FontWeight, style: FontStyle): Font =
    SkiaFont(identity = identity, data = data, weight = weight, style = style)

actual fun platformKey(): String {
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    val cpu = if (arch.contains("aarch64") || arch.contains("arm")) "arm64" else "x64"
    val name = when {
        os.contains("win") -> "windows"
        os.contains("mac") -> "macos"
        else -> "linux"
    }
    return "${name}_$cpu"
}
