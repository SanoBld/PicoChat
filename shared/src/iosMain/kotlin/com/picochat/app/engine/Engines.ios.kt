@file:OptIn(ExperimentalForeignApi::class)

package com.picochat.app.engine

import cnames.structs.pico_llama
import com.picochat.cinterop.pico_llama_free
import com.picochat.cinterop.pico_llama_generate
import com.picochat.cinterop.pico_llama_has_vision
import com.picochat.cinterop.pico_llama_load
import com.picochat.cinterop.pico_llama_stop
import com.picochat.cinterop.pico_llama_summary
import com.picochat.cinterop.pico_load_options
import com.picochat.cinterop.pico_sampling
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toCStringArray
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong

actual fun createEngine(): InferenceEngine = LlamaEngine(CinteropLlama)

private const val ERROR_SIZE = 256

private object CinteropLlama : LlamaNative {
    private fun Long.model(): CPointer<pico_llama>? = toCPointer()

    override fun load(path: String, projector: String?, setup: LlamaSetup): Long = memScoped {
        val error = allocArray<ByteVar>(ERROR_SIZE)
        val options = alloc<pico_load_options> {
            context_size = setup.contextSize
            threads = setup.threads
            gpu = setup.gpu
            kv_compress = setup.compress
        }
        val h = pico_llama_load(path, projector, options.ptr, error, ERROR_SIZE)
        checkNotNull(h) { error.toKString() }.toLong()
    }

    override fun summary(handle: Long) = pico_llama_summary(handle.model())?.toKString().orEmpty()
    override fun hasVision(handle: Long) = pico_llama_has_vision(handle.model())

    override fun generate(handle: Long, prompt: LlamaPrompt, options: GenerationOptions, onText: (String) -> Boolean) = memScoped {
        val error = allocArray<ByteVar>(ERROR_SIZE)
        val sampling = alloc<pico_sampling> {
            temperature = options.temperature
            top_k = options.sampling.topK
            top_p = options.sampling.topP
            min_p = options.sampling.minP
            repeat_penalty = options.sampling.repeatPenalty
            seed = options.sampling.seed
        }
        val callback = StableRef.create(onText)
        try {
            val ok = pico_llama_generate(
                handle.model(), prompt.roles.toCStringArray(this), prompt.contents.toCStringArray(this), prompt.roles.size,
                prompt.images.toCStringArray(this), prompt.images.size, sampling.ptr, options.maxTokens, options.side, options.eco,
                staticCFunction { bytes, length, user ->
                    val text = bytes?.readBytes(length)?.decodeToString().orEmpty()
                    user?.asStableRef<(String) -> Boolean>()?.get()?.invoke(text) ?: false
                },
                callback.asCPointer(), error, ERROR_SIZE,
            )
            check(ok) { error.toKString() }
        } finally {
            callback.dispose()
        }
    }

    override fun stop(handle: Long) = pico_llama_stop(handle.model())
    override fun free(handle: Long) = pico_llama_free(handle.model())
}
