package com.picochat.app.ui.screens.about

import androidx.compose.material.icons.Icons

/** A library, font or app that PicoChat uses. */
class OpenSourceLib(val name: String, val license: String, val url: String)

val OpenSourceLibs = listOf(
    OpenSourceLib("llama.cpp", "MIT", "https://github.com/ggml-org/llama.cpp"),
    OpenSourceLib("sherpa-onnx", "Apache-2.0", "https://github.com/k2-fsa/sherpa-onnx"),
    OpenSourceLib("NVIDIA Canary 180M Flash", "CC-BY-4.0", "https://huggingface.co/nvidia/canary-180m-flash"),
    OpenSourceLib("Kotlin", "Apache-2.0", "https://kotlinlang.org"),
    OpenSourceLib("Compose Multiplatform", "Apache-2.0", "https://github.com/JetBrains/compose-multiplatform"),
    OpenSourceLib("Material Icons", "Apache-2.0", "https://github.com/google/material-design-icons"),
    OpenSourceLib("graphics-shapes", "Apache-2.0", "https://developer.android.com/jetpack/androidx/releases/graphics"),
    OpenSourceLib("MaterialKolor", "MIT", "https://github.com/jordond/MaterialKolor"),
    OpenSourceLib("kotlinx.coroutines", "Apache-2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
    OpenSourceLib("kotlinx.serialization", "Apache-2.0", "https://github.com/Kotlin/kotlinx.serialization"),
    OpenSourceLib("kotlinx-datetime", "Apache-2.0", "https://github.com/Kotlin/kotlinx-datetime"),
    OpenSourceLib("Ktor", "Apache-2.0", "https://ktor.io"),
    OpenSourceLib("OkHttp", "Apache-2.0", "https://square.github.io/okhttp/"),
    OpenSourceLib("Okio", "Apache-2.0", "https://square.github.io/okio/"),
    OpenSourceLib("Coil", "Apache-2.0", "https://coil-kt.github.io/coil/"),
    OpenSourceLib("AndroidX", "Apache-2.0", "https://developer.android.com/jetpack/androidx"),
    OpenSourceLib("FileKit", "MIT", "https://github.com/vinceglb/FileKit"),
    OpenSourceLib("PDFBox", "Apache-2.0", "https://pdfbox.apache.org"),
    OpenSourceLib("cryptography-kotlin", "Apache-2.0", "https://github.com/whyoleg/cryptography-kotlin"),
    OpenSourceLib("JNA", "Apache-2.0", "https://github.com/java-native-access/jna"),
    OpenSourceLib("Lobe Icons", "MIT", "https://github.com/lobehub/lobe-icons"),
    OpenSourceLib("Simple Icons", "CC0-1.0", "https://github.com/simple-icons/simple-icons"),
)

/** Fonts shipped with the app. */
val OpenSourceFonts = listOf(
    OpenSourceLib("Google Sans Flex", "SIL OFL 1.1", "https://fonts.google.com/specimen/Google+Sans+Flex"),
    OpenSourceLib("Inter", "SIL OFL 1.1", "https://rsms.me/inter/"),
    OpenSourceLib("Roboto, Roboto Slab", "SIL OFL 1.1 / Apache-2.0", "https://fonts.google.com/specimen/Roboto"),
    OpenSourceLib("Open Sans", "SIL OFL 1.1", "https://fonts.google.com/specimen/Open+Sans"),
    OpenSourceLib("Space Grotesk, Space Mono", "SIL OFL 1.1", "https://fonts.google.com/specimen/Space+Grotesk"),
    OpenSourceLib("Dancing Script", "SIL OFL 1.1", "https://fonts.google.com/specimen/Dancing+Script"),
    OpenSourceLib("Mynerve, Single Day, Spirax", "SIL OFL 1.1", "https://fonts.google.com"),
    OpenSourceLib("Betania Patmos GDL", "SIL OFL 1.1", "https://fonts.google.com/specimen/Betania+Patmos+GDL"),
    OpenSourceLib("Nothing Ndot 55 / 57, NType 82", "© Nothing Technology Ltd.", "https://nothing.tech"),
)

/** Code and design taken from other open-source apps (all under GPL-3.0, like PicoChat). */
val OpenSourceCode = listOf(
    OpenSourceLib("LastStats", "GPL-3.0", "https://github.com/SanoBld/LastStats"),
    OpenSourceLib("Metrolist", "GPL-3.0", "https://github.com/MetrolistGroup/Metrolist"),
    OpenSourceLib("Tomato", "GPL-3.0", "https://github.com/nsh07/tomato"),
)
