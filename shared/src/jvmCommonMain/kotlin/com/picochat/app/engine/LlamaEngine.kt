package com.picochat.app.engine

import com.picochat.app.data.cloud.textWithContext
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.InstalledModel
import com.picochat.llama.LlamaBridge
import com.picochat.llama.TokenCallback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Local engine: llama.cpp through the JNI bridge. One model at a time. */
class LlamaEngine : InferenceEngine {
    override val name = "llama.cpp"
    override val isPlaceholder = false

    @Volatile
    override var loadedModelId: String? = null
        private set

    @Volatile
    override var supportsVision = false
        private set

    private val lock = Mutex() // the model is never freed while it writes an answer

    @Volatile
    private var handle = 0L
    private var loadedWith: Pair<Int, String?>? = null

    @Volatile
    private var stopRequested = false

    override suspend fun load(model: InstalledModel, contextSize: Int, projectorPath: String?) = withContext(Dispatchers.IO) {
        val wanted = contextSize to projectorPath
        if (handle != 0L && loadedModelId == model.id && loadedWith == wanted) return@withContext
        stop()
        lock.withLock {
            freeNow()
            check(LlamaBridge.isAvailable) { "Native engine not available: ${LlamaBridge.loadError}" }
            handle = LlamaBridge.nativeLoad(model.path.encodeToByteArray(), projectorPath?.encodeToByteArray(), contextSize, 0)
            supportsVision = LlamaBridge.nativeHasVision(handle)
            loadedModelId = model.id
            loadedWith = wanted
        }
    }

    override fun generate(history: List<ChatMessage>, options: GenerationOptions): Flow<String> = channelFlow {
        lock.withLock {
            val h = handle
            check(h != 0L) { "No model loaded" }
            stopRequested = false
            val lastUser = history.lastOrNull { it.role == ChatRole.USER }
            val roles = history.map { it.role.name.lowercase().encodeToByteArray() }.toTypedArray()
            val contents = history.map { (if (it.id == lastUser?.id) it.textWithContext() else it.text).encodeToByteArray() }.toTypedArray()
            val images = if (supportsVision) lastUser?.images.orEmpty() else emptyList()
            val pictures = images.map { it.encodeToByteArray() }.toTypedArray()
            val job = launch(Dispatchers.IO) {
                LlamaBridge.nativeGenerate(h, roles, contents, pictures, options.temperature, options.maxTokens, TokenCallback { bytes ->
                    // trySend fails once the collector is gone: that also stops the native loop
                    trySend(bytes.decodeToString()).isSuccess && !stopRequested
                })
            }
            try {
                job.join()
            } finally {
                if (!job.isCompleted) LlamaBridge.nativeStop(h)
                withContext(NonCancellable) { job.join() }
            }
        }
    }.buffer(Channel.UNLIMITED) // a slow screen must not make trySend fail

    override fun stop() {
        stopRequested = true
        val h = handle
        if (h != 0L) LlamaBridge.nativeStop(h)
    }

    override suspend fun unload() = withContext(Dispatchers.IO) {
        stop()
        lock.withLock { freeNow() }
    }

    private fun freeNow() {
        val h = handle
        handle = 0L
        loadedModelId = null
        loadedWith = null
        supportsVision = false
        if (h != 0L) LlamaBridge.nativeFree(h)
    }
}
