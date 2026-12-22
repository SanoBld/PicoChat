package com.picochat.app.core

import android.os.Build
import android.os.LocaleList
import com.picochat.app.util.AndroidContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import java.io.File

actual object PlatformCaps {
    actual val name: String = "android"
    actual val dynamicColor: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    actual val blur: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    actual val lowEnd: Boolean by lazy {
        runCatching {
            val am = AndroidContext.app.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val mem = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            // Low-RAM flag, under 3 GB of memory, a small app heap or an old Android
            am.isLowRamDevice || mem.totalMem < 3L * 1024 * 1024 * 1024 || am.memoryClass <= 128 ||
                Build.VERSION.SDK_INT < Build.VERSION_CODES.O || Runtime.getRuntime().availableProcessors() <= 4
        }.getOrDefault(false)
    }
}

/** Android 13+: also shows the choice in the system "app languages" screen. "" = follow the system. */
actual fun platformApplyLocale(code: String) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val manager = AndroidContext.app.getSystemService(android.app.LocaleManager::class.java) ?: return
    if (manager.applicationLocales.toLanguageTags() != code) manager.applicationLocales = LocaleList.forLanguageTags(code)
}

actual fun platformSystemLocaleChoice(): String? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    val tags = AndroidContext.app.getSystemService(android.app.LocaleManager::class.java)?.applicationLocales ?: return null
    return if (tags.isEmpty) null else tags[0]?.language
}

@OptIn(ExperimentalTextApi::class)
actual fun fontFromBytes(identity: String, data: ByteArray, weight: FontWeight, style: FontStyle): Font {
    val dir = File(AndroidContext.app.cacheDir, "fonts").apply { mkdirs() }
    val file = File(dir, identity.replace(Regex("[^A-Za-z0-9._-]"), "_"))
    if (!file.exists() || file.length() != data.size.toLong()) file.writeBytes(data)
    return Font(file, weight, style)
}

actual fun platformKey(): String = when (Build.SUPPORTED_ABIS.firstOrNull()) {
    "arm64-v8a" -> "android_arm64"
    "armeabi-v7a" -> "android_arm"
    "x86_64" -> "android_x64"
    else -> "android_other"
}
