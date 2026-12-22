package com.picochat.app.util

object AppInfo {
    /** Shown in About. Written at build time from version.properties (or -PversionName). */
    const val VERSION = BuildInfo.VERSION_NAME
    const val REPO_URL = "https://github.com/SanoBld/PicoChat"
    const val HF_URL = "https://huggingface.co"
    const val LLAMA_URL = "https://github.com/ggml-org/llama.cpp"
}
