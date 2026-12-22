package com.picochat.app.core

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight

/** What the running platform can do. */
expect object PlatformCaps {
    /** "android", "desktop" or "ios". */
    val name: String
    /** Colours taken from the wallpaper (Android 12 and later). */
    val dynamicColor: Boolean
    /** Soft blur effects are drawn. */
    val blur: Boolean
    /** Modest hardware (little memory or few cores): the heavy effects start off on a first launch. */
    val lowEnd: Boolean
}

/** Applies the language to the system side (per-app language of Android 13+). "" = follow the system. */
expect fun platformApplyLocale(code: String)

/** Language the person picked in the system "app languages" screen (Android only), else null. */
expect fun platformSystemLocaleChoice(): String?

/** Builds a font from the bytes of a .ttf or .otf file. */
expect fun fontFromBytes(identity: String, data: ByteArray, weight: FontWeight, style: FontStyle): Font

/** "android_arm64", "windows_x64", "macos_arm64", "linux_x64", "ios_arm64"... Used to pick the right download. */
expect fun platformKey(): String
