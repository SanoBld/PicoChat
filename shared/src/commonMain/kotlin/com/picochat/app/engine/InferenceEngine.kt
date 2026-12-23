package com.picochat.app.engine

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.InstalledModel
import kotlinx.coroutines.flow.Flow

data class GenerationOptions(
    val temperature: Float = 0.7f,
    val maxTokens: Int = 1024,
    /** A question outside the conversation (a title...): what the local engine keeps of the conversation stays ready. */
    val side: Boolean = false,
    /** Battery saver: half of the processor cores. Set by the local engine itself. */
    val eco: Boolean = false,
)

/** The seam between the chat and whatever produces the answer (local llama.cpp, demo, cloud). */
interface InferenceEngine {
    val name: String
    /** True when answers are fake (no real engine available). */
    val isPlaceholder: Boolean
    val loadedModelId: String?
    /** True when the loaded model can read images. */
    val supportsVision: Boolean get() = false

    /** [projectorPath]: vision projector (mmproj) of the model, null for a text model. */
    suspend fun load(model: InstalledModel, contextSize: Int, projectorPath: String? = null)

    /** Streams the answer piece by piece. [history] starts with the system message. */
    fun generate(history: List<ChatMessage>, options: GenerationOptions): Flow<String>

    /** Asks the running generation to end (the flow then completes normally). */
    fun stop()

    suspend fun unload()
}

/** Platform engine: llama.cpp everywhere. */
expect fun createEngine(): InferenceEngine
