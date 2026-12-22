package com.picochat.app.engine

import com.picochat.app.data.cloud.textWithContext
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.InstalledModel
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
import kotlin.concurrent.Volatile

/** llama.cpp as each platform reaches it (native/pico_llama.h): JNI on Android and desktop, cinterop on iOS. */
interface LlamaNative {
    /** Returns a handle, never 0. Throws when the library or the model cannot be loaded. */
    fun load(path: String, projector: String?, contextSize: Int): Long
    fun hasVision(handle: Long): Boolean

    /** Blocks until the answer is written. [onText] returns false to stop. */
    fun generate(handle: Long, prompt: LlamaPrompt, options: GenerationOptions, onText: (String) -> Boolean)
    fun stop(handle: Long)
    fun free(handle: Long)
}

/** [images]: file paths, they belong to the last user message. */
class LlamaPrompt(val roles: List<String>, val contents: List<String>, val images: List<String>)

/** Local engine: llama.cpp. One model at a time. */
class LlamaEngine(private val native: LlamaNative) : InferenceEngine {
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

    override suspend fun load(model: InstalledModel, contextSize: Int, projectorPath: String?) = withContext(Dispatchers.Default) {
        val wanted = contextSize to projectorPath
        if (handle != 0L && loadedModelId == model.id && loadedWith == wanted) return@withContext
        stop()
        lock.withLock {
            freeNow()
            handle = native.load(model.path, projectorPath, contextSize)
            supportsVision = native.hasVision(handle)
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
            val prompt = LlamaPrompt(
                roles = history.map { it.role.name.lowercase() },
                contents = history.map { if (it.id == lastUser?.id) it.textWithContext() else it.text },
                images = if (supportsVision) lastUser?.images.orEmpty() else emptyList(),
            )
            val job = launch(Dispatchers.Default) {
                // trySend fails once the collector is gone: that also stops the native loop
                native.generate(h, prompt, options) { trySend(it).isSuccess && !stopRequested }
            }
            try {
                job.join()
            } finally {
                if (!job.isCompleted) native.stop(h)
                withContext(NonCancellable) { job.join() }
            }
        }
    }.buffer(Channel.UNLIMITED) // a slow screen must not make trySend fail

    override fun stop() {
        stopRequested = true
        val h = handle
        if (h != 0L) native.stop(h)
    }

    override suspend fun unload() = withContext(Dispatchers.Default) {
        stop()
        lock.withLock { freeNow() }
    }

    private fun freeNow() {
        val h = handle
        handle = 0L
        loadedModelId = null
        loadedWith = null
        supportsVision = false
        if (h != 0L) native.free(h)
    }
}
