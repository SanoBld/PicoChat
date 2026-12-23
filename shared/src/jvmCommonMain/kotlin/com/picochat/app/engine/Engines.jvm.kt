package com.picochat.app.engine

import com.picochat.llama.LlamaBridge
import com.picochat.llama.TokenCallback

actual fun createEngine(): InferenceEngine = LlamaEngine(JniLlama)

private object JniLlama : LlamaNative {
    override fun load(path: String, projector: String?, setup: LlamaSetup): Long {
        check(LlamaBridge.isAvailable) { "Native engine not available: ${LlamaBridge.loadError}" }
        return LlamaBridge.nativeLoad(path.encodeToByteArray(), projector?.encodeToByteArray(), setup.contextSize, setup.threads, setup.gpu, setup.compress)
    }

    override fun summary(handle: Long) = LlamaBridge.nativeSummary(handle)
    override fun hasVision(handle: Long) = LlamaBridge.nativeHasVision(handle)

    override fun generate(handle: Long, prompt: LlamaPrompt, options: GenerationOptions, onText: (String) -> Boolean) =
        LlamaBridge.nativeGenerate(
            handle, prompt.roles.toBytes(), prompt.contents.toBytes(), prompt.images.toBytes(), options.temperature,
            options.sampling.topK, options.sampling.topP, options.sampling.minP, options.sampling.repeatPenalty, options.sampling.seed, options.maxTokens,
            options.side, options.eco,
            TokenCallback { onText(it.decodeToString()) },
        )

    private fun List<String>.toBytes() = map { it.encodeToByteArray() }.toTypedArray()

    override fun stop(handle: Long) = LlamaBridge.nativeStop(handle)
    override fun free(handle: Long) = LlamaBridge.nativeFree(handle)
}
