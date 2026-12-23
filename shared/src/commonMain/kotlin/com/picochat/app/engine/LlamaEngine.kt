package com.picochat.app.engine

import com.picochat.app.AppContainer
import com.picochat.app.data.cloud.textWithContext
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.InstalledModel
import com.picochat.app.data.store.Prefs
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
    fun load(path: String, projector: String?, setup: LlamaSetup): Long

    /** What the engine chose for this model, for the developer mode and the tests. */
    fun summary(handle: Long): String
    fun hasVision(handle: Long): Boolean

    /** Blocks until the answer is written. [onText] returns false to stop. */
    fun generate(handle: Long, prompt: LlamaPrompt, options: GenerationOptions, onText: (String) -> Boolean)
    fun stop(handle: Long)
    fun free(handle: Long)
}

/** [threads]: 0 = automatic. [gpu] and [compress]: -1 = automatic, 0 = off, 1 = on (native/pico_llama.h). */
data class LlamaSetup(val contextSize: Int, val threads: Int = 0, val gpu: Int = AUTO, val compress: Int = AUTO) {
    companion object {
        const val AUTO = -1
        const val OFF = 0

        /** The choices made in the settings. */
        fun from(contextSize: Int) =
            LlamaSetup(contextSize, Prefs.engineThreads.value.coerceIn(0, 64), choice(Prefs.engineGpu.value), choice(Prefs.engineKvCompress.value))

        private fun choice(value: String) = when (value) {
            "on" -> 1
            "off" -> OFF
            else -> AUTO
        }
    }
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
    private var loadedWith: Pair<LlamaSetup, String?>? = null

    /** See [LlamaNative.summary]. */
    @Volatile
    var summary = ""
        private set

    @Volatile
    private var stopRequested = false

    override suspend fun load(model: InstalledModel, contextSize: Int, projectorPath: String?) = withContext(Dispatchers.Default) {
        val setup = GpuGuard.check(LlamaSetup.from(contextSize))
        val wanted = setup to projectorPath
        if (handle != 0L && loadedModelId == model.id && loadedWith == wanted) return@withContext
        stop()
        lock.withLock {
            freeNow()
            handle = GpuGuard.watch(setup) { native.load(model.path, projectorPath, setup) }
            summary = native.summary(handle)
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
            val eco = AppContainer.instanceOrNull?.state?.ecoModeActive?.value == true
            val job = launch(Dispatchers.Default) {
                // trySend fails once the collector is gone: that also stops the native loop
                native.generate(h, prompt, options.copy(eco = eco)) { trySend(it).isSuccess && !stopRequested }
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
