package com.picochat.llama

import java.io.File

/** Receives the generated text; return false to stop the generation. */
fun interface TokenCallback {
    fun onToken(bytes: ByteArray): Boolean
}

/**
 * Kotlin side of the llama.cpp JNI bridge (Android + desktop).
 * Android: libpicochat_llama.so comes from the :llama module.
 * Desktop: the library sits in the app resources folder (desktopApp/native-libs/<os>-<arch>).
 */
object LlamaBridge {
    private val loaded: Result<Unit> = runCatching { loadLibrary() }

    private fun loadLibrary() {
        try {
            System.loadLibrary("picochat_llama")
            return
        } catch (_: UnsatisfiedLinkError) {
            // not on the library path: try the packaged resources folder (desktop)
        }
        val dir = System.getProperty("compose.application.resources.dir") ?: error("picochat_llama not found")
        // The parts first: Windows does not look for them next to the library that needs them.
        for (name in listOf("ggml-base", "ggml", "llama", "mtmd", "picochat_llama")) {
            val file = File(dir, System.mapLibraryName(name))
            if (file.exists() || name == "picochat_llama") System.load(file.absolutePath)
        }
    }

    val isAvailable: Boolean get() = loaded.isSuccess

    /** Why the library is missing (null when it loaded). */
    val loadError: String? get() = loaded.exceptionOrNull()?.message

    @JvmStatic external fun systemInfo(): String

    /**
     * Returns a handle, or throws IllegalStateException. Strings are UTF-8 bytes. [projector]: vision model, or null.
     * [threads]: 0 = automatic. [gpu] and [compress]: -1 = automatic, 0 = off, 1 = on (see pico_llama.h).
     */
    @JvmStatic external fun nativeLoad(path: ByteArray, projector: ByteArray?, contextSize: Int, threads: Int, gpu: Int, compress: Int): Long

    /** What the engine chose for this model: layers on the graphics card, threads... */
    @JvmStatic external fun nativeSummary(handle: Long): String

    @JvmStatic external fun nativeHasVision(handle: Long): Boolean

    @JvmStatic external fun nativeGenerate(
        handle: Long,
        roles: Array<ByteArray>,
        contents: Array<ByteArray>,
        images: Array<ByteArray>,
        temperature: Float,
        topK: Int,
        topP: Float,
        minP: Float,
        repeatPenalty: Float,
        seed: Int,
        maxTokens: Int,
        side: Boolean,
        eco: Boolean,
        callback: TokenCallback,
    )

    @JvmStatic external fun nativeStop(handle: Long)

    @JvmStatic external fun nativeFree(handle: Long)

    /** Safe text for the UI: CPU features, or the reason the library did not load. */
    fun info(): String = loaded.fold(onSuccess = { systemInfo() }, onFailure = { "native library: ${it.message}" })
}
