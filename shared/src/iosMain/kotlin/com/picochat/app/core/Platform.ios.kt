@file:OptIn(ExperimentalForeignApi::class)

package com.picochat.app.core

import kotlinx.cinterop.ExperimentalForeignApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font as SkiaFont

actual object PlatformCaps {
    actual val name: String = "ios"
    actual val dynamicColor: Boolean = false
    actual val blur: Boolean = true
    actual val lowEnd: Boolean = platform.Foundation.NSProcessInfo.processInfo.physicalMemory < 3uL * 1024uL * 1024uL * 1024uL
}

actual fun platformApplyLocale(code: String) {}

actual fun platformSystemLocaleChoice(): String? = null

actual fun fontFromBytes(identity: String, data: ByteArray, weight: FontWeight, style: FontStyle): Font =
    SkiaFont(identity = identity, data = data, weight = weight, style = style)

actual fun platformKey(): String = "ios_arm64"
